use serde::de::{DeserializeSeed, Deserializer, Error, MapAccess, SeqAccess, Visitor};
use serde_json::{Map, Value as V};
use sha2::{Digest, Sha256};
use std::{
    fmt,
    io::{Read, Write},
};
pub type Result<T> = std::result::Result<T, Fault>;
#[derive(Debug)]
pub struct Fault(pub &'static str);
impl From<std::io::Error> for Fault {
    fn from(e: std::io::Error) -> Self {
        Self(match e.raw_os_error() {
            Some(libc::ENOENT) => "NOT_FOUND",
            Some(libc::ENOSPC) => "NO_SPACE",
            Some(libc::EXDEV | libc::ELOOP | libc::ENOTDIR) => "UNSAFE_PATH",
            Some(libc::EEXIST) => "CONFLICT",
            Some(libc::EACCES | libc::EPERM) => "DENIED",
            Some(libc::ENOSYS | libc::EOPNOTSUPP) => "UNSUPPORTED_FS",
            _ => "IO",
        })
    }
}
pub fn ensure(ok: bool, code: &'static str) -> Result<()> {
    if ok { Ok(()) } else { Err(Fault(code)) }
}
pub fn digest(b: &[u8]) -> String {
    hex_bytes(&Sha256::digest(b))
}
fn hex_bytes(bytes: &[u8]) -> String {
    use std::fmt::Write;
    let mut s = String::with_capacity(bytes.len() * 2);
    for byte in bytes {
        write!(&mut s, "{byte:02x}").unwrap();
    }
    s
}
pub const MAX: usize = 65536;
pub const SAFE: u64 = 9007199254740991;
pub fn transfer(mut r: impl Read, mut w: impl Write) -> Result<(String, u64)> {
    let mut h = Sha256::new();
    let mut n = 0;
    let mut buf = [0; 65536];
    loop {
        let k = r.read(&mut buf)?;
        if k == 0 {
            break;
        }
        n += k as u64;
        ensure(n <= SAFE, "LIMIT")?;
        h.update(&buf[..k]);
        w.write_all(&buf[..k])?;
    }
    Ok((hex_bytes(&h.finalize()), n))
}

// Reject duplicates while consuming tokens, before any map can overwrite a key.
#[derive(Clone, Copy)]
struct Level(u8);
impl<'de> DeserializeSeed<'de> for Level {
    type Value = V;
    fn deserialize<D: Deserializer<'de>>(self, d: D) -> std::result::Result<V, D::Error> {
        d.deserialize_any(self)
    }
}
impl<'de> Visitor<'de> for Level {
    type Value = V;
    fn expecting(&self, f: &mut fmt::Formatter) -> fmt::Result {
        f.write_str("bounded JSON")
    }
    fn visit_map<A: MapAccess<'de>>(self, mut a: A) -> std::result::Result<V, A::Error> {
        if self.0 >= 32 {
            return Err(A::Error::custom("depth"));
        }
        let mut m = Map::new();
        while let Some(k) = a.next_key::<String>()? {
            if m.contains_key(&k) {
                return Err(A::Error::custom("duplicate"));
            }
            m.insert(k, a.next_value_seed(Level(self.0 + 1))?);
        }
        Ok(V::Object(m))
    }
    fn visit_seq<A: SeqAccess<'de>>(self, mut a: A) -> std::result::Result<V, A::Error> {
        if self.0 >= 32 {
            return Err(A::Error::custom("depth"));
        }
        let mut v = vec![];
        while let Some(x) = a.next_element_seed(Level(self.0 + 1))? {
            v.push(x)
        }
        Ok(V::Array(v))
    }
    fn visit_unit<E: Error>(self) -> std::result::Result<V, E> {
        Ok(V::Null)
    }
    fn visit_bool<E: Error>(self, b: bool) -> std::result::Result<V, E> {
        Ok(b.into())
    }
    fn visit_str<E: Error>(self, s: &str) -> std::result::Result<V, E> {
        Ok(s.into())
    }
    fn visit_i64<E: Error>(self, n: i64) -> std::result::Result<V, E> {
        if n.unsigned_abs() > SAFE {
            Err(E::custom("range"))
        } else {
            Ok(n.into())
        }
    }
    fn visit_u64<E: Error>(self, n: u64) -> std::result::Result<V, E> {
        if n > SAFE {
            Err(E::custom("range"))
        } else {
            Ok(n.into())
        }
    }
}
pub fn canonical(v: &V) -> Vec<u8> {
    fn encode(v: &V, o: &mut Vec<u8>) {
        match v {
            V::Object(m) => {
                o.push(b'{');
                let mut keys: Vec<_> = m.keys().collect();
                keys.sort_by(|a, b| a.encode_utf16().cmp(b.encode_utf16()));
                for (i, k) in keys.into_iter().enumerate() {
                    if i > 0 {
                        o.push(b',')
                    }
                    serde_json::to_writer(&mut *o, k).unwrap();
                    o.push(b':');
                    encode(&m[k], o)
                }
                o.push(b'}')
            }
            V::Array(a) => {
                o.push(b'[');
                for (i, x) in a.iter().enumerate() {
                    if i > 0 {
                        o.push(b',')
                    }
                    encode(x, o)
                }
                o.push(b']')
            }
            _ => serde_json::to_writer(o, v).unwrap(),
        }
    }
    let mut o = Vec::new();
    encode(v, &mut o);
    o
}
pub fn parse(b: &[u8]) -> Result<V> {
    parse_limit(b, MAX)
}
pub fn parse_limit(b: &[u8], limit: usize) -> Result<V> {
    parse_at(b, limit, 0)
}
// A detached payload is still nested one level inside its logical envelope.
pub fn parse_payload(b: &[u8], limit: usize) -> Result<V> {
    parse_at(b, limit, 1)
}
fn parse_at(b: &[u8], limit: usize, depth: u8) -> Result<V> {
    ensure(b.len() <= limit, "LIMIT")?;
    let v = Level(depth)
        .deserialize(&mut serde_json::Deserializer::from_slice(b))
        .map_err(|_| Fault("BAD_JSON"))?;
    ensure(canonical(&v) == b, "BAD_JSON")?;
    Ok(v)
}
pub fn frame(r: &mut impl Read) -> Result<V> {
    let mut len = [0; 4];
    r.read_exact(&mut len).map_err(|_| Fault("BAD_FRAME"))?;
    let n = u32::from_be_bytes(len) as usize;
    ensure(n > 0 && n <= MAX, "LIMIT")?;
    let mut b = vec![0; n];
    r.read_exact(&mut b).map_err(|_| Fault("BAD_FRAME"))?;
    parse(&b)
}
pub fn fields(v: &V, allowed: &[&str]) -> Result<()> {
    ensure(
        v.as_object()
            .is_some_and(|m| m.keys().all(|k| allowed.contains(&k.as_str()))),
        "BAD_JSON",
    )
}
pub fn string(v: &V) -> Result<&str> {
    v.as_str().ok_or(Fault("BAD_JSON"))
}
pub fn number(v: &V) -> Result<u64> {
    v.as_u64().ok_or(Fault("BAD_JSON"))
}
pub fn sha(v: &V) -> Result<&str> {
    let s = string(v)?;
    ensure(s.len() == 64 && s.bytes().all(hex), "BAD_JSON")?;
    Ok(s)
}
fn hex(b: u8) -> bool {
    b.is_ascii_hexdigit() && !b.is_ascii_uppercase()
}
pub fn uuid(v: &V) -> Result<&str> {
    let s = string(v)?;
    let b = s.as_bytes();
    ensure(
        b.len() == 36
            && b.iter().enumerate().all(|(i, &c)| {
                if matches!(i, 8 | 13 | 18 | 23) {
                    c == b'-'
                } else {
                    hex(c)
                }
            })
            && matches!(b[14], b'4' | b'7')
            && matches!(b[19], b'8' | b'9' | b'a' | b'b'),
        "BAD_JSON",
    )?;
    Ok(s)
}
