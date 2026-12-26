use super::wire::*;
use serde_json::Value;
use std::io::{self, Read};

struct Pieces<'a>(&'a [u8], usize);
impl Read for Pieces<'_> {
    fn read(&mut self, b: &mut [u8]) -> io::Result<usize> {
        let n = b.len().min(self.1);
        self.0.read(&mut b[..n])
    }
}
#[test]
fn sha256() {
    let big = vec![b'a'; 1_000_000];
    for (data, h) in [
        (
            &b""[..],
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
        ),
        (
            b"abc",
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        ),
        (
            b"abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq",
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
        ),
        (
            &big,
            "cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0",
        ),
    ] {
        for k in [1, 7, 63, 64, 65, 65536] {
            assert_eq!(
                transfer(Pieces(data, k), io::sink()).unwrap(),
                (h.into(), data.len() as u64)
            )
        }
    }
}
#[test]
fn golden() {
    let vectors: Value = serde_json::from_str(include_str!("../canonical-vectors.json")).unwrap();
    for row in vectors.as_array().unwrap() {
        let b = row["canonical"].as_str().unwrap().as_bytes();
        assert_eq!(canonical(&parse(b).unwrap()), b);
        assert_eq!(digest(b), row["sha256"]);
        let bytes = [&(b.len() as u32).to_be_bytes()[..], b].concat();
        assert_eq!(canonical(&frame(&mut Pieces(&bytes, 1)).unwrap()), b);
        for n in 0..bytes.len() {
            assert!(frame(&mut &bytes[..n]).is_err())
        }
    }
}
#[test]
fn bad() {
    for b in [
        r#"{"a":{"b":0,"\u0062":1}}"#,
        "-0",
        "1.0",
        "1e3",
        "9007199254740992",
        "-9007199254740992",
        "{}{}",
        "{} ",
        r#""\ud800""#,
        "[",
        r#"{"z":1,"a":2}"#,
    ] {
        assert!(parse(b.as_bytes()).is_err(), "{b}")
    }
    assert!(parse(&[255]).is_err());
    assert!(parse(format!("{}{}", "[".repeat(33), "]".repeat(33)).as_bytes()).is_err());
    assert!(frame(&mut &u32::MAX.to_be_bytes()[..]).is_err());
}
