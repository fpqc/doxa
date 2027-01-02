//! Standalone, already-authenticated account operations. Never dispatch this
//! protocol from a forced command, a device grant or a JSON command.
use super::*;
use std::fs::File;
use std::io::{BufRead, Write};

pub(crate) fn run(mode: &str, input: &mut impl BufRead, out: &mut impl Write) -> Result<()> {
    unsafe { libc::alarm(60) };
    let result = transaction(mode, input, out);
    unsafe { libc::alarm(0) };
    if let Err(Fault(code)) = result {
        out.write_all(match code {
            "BUSY" => b"B",
            "LIMIT" => b"F",
            "SECTION" => b"M",
            "CONFLICT" => b"C",
            "UNSAFE_PATH" | "BAD_JSON" | "DENIED" => b"U",
            _ => b"I",
        })?;
    }
    out.flush()?;
    Ok(())
}

fn field(input: &mut impl BufRead) -> Result<String> {
    let mut line = Vec::new();
    input.take(4097).read_until(b'\n', &mut line)?;
    ensure(
        line.pop() == Some(b'\n') && !line.is_empty() && line.is_ascii(),
        "BAD_JSON",
    )?;
    String::from_utf8(line).map_err(|_| Fault("BAD_JSON"))
}

fn hex_digest(s: &str) -> bool {
    s.len() == 64
        && s.bytes()
            .all(|x| x.is_ascii_digit() || (b'a'..=b'f').contains(&x))
}

struct Library {
    path: String,
    root: Dir,
    lock: File,
    marker: String,
}

impl Library {
    fn open(input: &mut impl BufRead) -> Result<Self> {
        let path = field(input)?;
        safe(&path)?;
        let expected = field(input)?;
        let marker = field(input)?;
        ensure(hex_digest(&marker), "BAD_JSON")?;
        let root = Dir::root(&path)?;
        ensure(root.identity()? == expected, "CONFLICT")?;
        let lock = root.lock(false)?;
        Ok(Self {
            path,
            root,
            lock,
            marker,
        })
    }

    fn recheck(&self) -> Result<()> {
        let root = Dir::root(&self.path)?;
        ensure(root.identity()? == self.root.identity()?, "CONFLICT")?;
        let now = root.file("lock")?.metadata()?;
        let prior = self.lock.metadata()?;
        ensure(
            now.dev() == prior.dev() && now.ino() == prior.ino(),
            "CONFLICT",
        )
    }
}

fn home_path() -> Result<String> {
    let path = std::env::current_dir()?;
    ensure(
        std::env::var_os("HOME").as_deref() == Some(path.as_os_str()),
        "UNSAFE_PATH",
    )?;
    path.into_os_string()
        .into_string()
        .map_err(|_| Fault("UNSAFE_PATH"))
}

fn home(path: &str) -> Result<Dir> {
    let dir = Dir::root(path)?;
    let meta = dir.metadata()?;
    ensure(
        meta.uid() == unsafe { libc::geteuid() } && meta.mode() & 0o022 == 0,
        "UNSAFE_PATH",
    )?;
    Ok(dir)
}

fn account(home: &Dir) -> Result<Dir> {
    let ssh = home.sub(".ssh")?;
    check_private(&ssh.metadata()?, 0o700)?;
    Ok(ssh)
}

fn snapshot(ssh: &Dir) -> Result<Snapshot> {
    load(ssh).map_err(|e| {
        if e.0 == "BAD_JSON" {
            Fault("CONFLICT")
        } else {
            e
        }
    })
}

// Optional for account-only operations. If present the entire section must
// validate, including the binding, marker positions and body digest.
fn managed_range(file: &Snapshot, expected: Option<&str>) -> Result<std::ops::Range<usize>> {
    let marker = expected.or_else(|| {
        let start = file
            .bytes
            .split(|b| *b == b'\n')
            .find(|s| s.starts_with(BEGIN.as_bytes()))?;
        std::str::from_utf8(start.get(BEGIN.len()..BEGIN.len() + 64)?)
            .ok()
            .filter(|s| hex_digest(s))
    });
    match file
        .section(marker.unwrap_or(""))
        .map_err(|_| Fault("SECTION"))?
    {
        Some(s) if marker.is_some() => Ok(s.before.len()..file.bytes.len() - s.after.len()),
        None if expected.is_none() => Ok(0..0),
        _ => Err(Fault("SECTION")),
    }
}

fn has(row: &[u8], bytes: &[u8]) -> bool {
    row.windows(bytes.len()).any(|window| window == bytes)
}

fn locate(
    data: &[u8],
    managed: &std::ops::Range<usize>,
    tag: &str,
    blob: &str,
    line: &[u8],
) -> Result<Option<std::ops::Range<usize>>> {
    let mut found = None;
    let mut offset = 0;
    for row in data.split_inclusive(|c| *c == b'\n') {
        let prefix = line
            .strip_suffix(format!(" {tag}\n").as_bytes())
            .ok_or(Fault("CONFLICT"))?;
        if row
            .strip_prefix(prefix)
            .is_some_and(|s| s.is_empty() || s[0].is_ascii_whitespace())
        {
            ensure(found.is_none() && !managed.contains(&offset), "CONFLICT")?;
            found = Some(offset..offset + row.len());
        } else {
            ensure(!has(row, &blob.as_bytes()[..blob.len() - 2]), "CONFLICT")?;
        }
        offset += row.len();
    }
    Ok(found)
}

fn ssh_field<'a>(rest: &mut &'a [u8]) -> Result<&'a [u8]> {
    let (size, bytes) = rest.split_first_chunk::<4>().ok_or(Fault("BAD_JSON"))?;
    let (head, tail) = bytes
        .split_at_checked(u32::from_be_bytes(*size) as usize)
        .ok_or(Fault("BAD_JSON"))?;
    *rest = tail;
    Ok(head)
}

fn setup_type(blob: &str) -> Result<&'static str> {
    let raw = Base64::decode_vec(blob).map_err(|_| Fault("BAD_JSON"))?;
    ensure(Base64::encode_string(&raw) == blob, "BAD_JSON")?;
    let mut rest = raw.as_slice();
    match ssh_field(&mut rest)? {
        b"ecdsa-sha2-nistp256" => {
            fingerprint(blob)?;
            Ok("ecdsa-sha2-nistp256")
        }
        b"ssh-rsa" => {
            for _ in 0..2 {
                let n = ssh_field(&mut rest)?;
                ensure(
                    !n.is_empty()
                        && n[0] < 128
                        && (n[0] != 0 || n.get(1).is_some_and(|b| *b >= 128)),
                    "BAD_JSON",
                )?;
            }
            ensure(rest.is_empty(), "BAD_JSON")?;
            Ok("ssh-rsa")
        }
        _ => Err(Fault("BAD_JSON")),
    }
}

struct SetupLine<'a> {
    range: std::ops::Range<usize>,
    comment: &'a [u8],
    digest: String,
}

// Match only one ordinary, unrestricted line. Any other reference, including
// commented-out, option-prefixed or managed lines, makes the choice ambiguous.
fn setup_line<'a>(
    data: &'a [u8],
    managed: &std::ops::Range<usize>,
    blob: &str,
) -> Result<SetupLine<'a>> {
    let kind = setup_type(blob)?;
    let mut offset = 0;
    let mut found = None;
    for row in data.split_inclusive(|c| *c == b'\n') {
        let end = offset + row.len();
        if has(row, &blob.as_bytes()[..blob.len() - 2]) {
            ensure(
                found.is_none() && !managed.contains(&offset) && row.len() <= 8192,
                "CONFLICT",
            )?;
            let text = std::str::from_utf8(row.strip_suffix(b"\n").unwrap_or(row))
                .map_err(|_| Fault("CONFLICT"))?;
            let text = text.trim_start_matches([' ', '\t']);
            let (algorithm, tail) = text.split_once([' ', '\t']).ok_or(Fault("CONFLICT"))?;
            let tail = tail.trim_start_matches([' ', '\t']);
            let (key, comment) = tail.split_once([' ', '\t']).unwrap_or((tail, ""));
            let comment = comment.trim_start_matches([' ', '\t']);
            let lower = comment.to_ascii_lowercase();
            ensure(
                algorithm == kind
                    && key == blob
                    && comment.len() <= 4096
                    && !comment.chars().any(char::is_control)
                    && ![
                        "doxa-full-",
                        "doxa-admin-",
                        "doxa-device-",
                        "doxa-invite-",
                        "doxa-managed-",
                    ]
                    .iter()
                    .any(|mark| lower.contains(mark))
                    && !comment.contains(blob),
                "CONFLICT",
            )?;
            found = Some(SetupLine {
                range: offset..end,
                comment: comment.as_bytes(),
                digest: digest(row),
            });
        }
        offset = end;
    }
    found.ok_or(Fault("CONFLICT"))
}

fn transaction(mode: &str, input: &mut impl BufRead, out: &mut impl Write) -> Result<()> {
    ensure(std::env::var_os("SSH_ORIGINAL_COMMAND").is_none(), "DENIED")?;
    // The CLI fixes the operation. No stdin field may switch to a bootstrap
    // or removal path. Take the library lock before the account lock.
    let library = match mode {
        "admin" | "owner" | "companion" => Some(Library::open(input)?),
        "bootstrap" | "remove-owner" | "remove-promoted" | "inspect-setup" | "remove-setup" => None,
        _ => return Err(Fault("DENIED")),
    };
    let id = field(input)?;
    v4(&json!(id))?;
    let blob = field(input)?;
    let fp = fingerprint(&blob)?;
    let path = home_path()?;
    let mut options = String::from("restrict");
    let mut marker = library.as_ref().map(|l| l.marker.as_str());
    let mut first = false;
    let tag = match mode {
        "companion" => {
            let l = library.as_ref().ok_or(Fault("DENIED"))?;
            safe(&path)?;
            ensure(field(input)? == path, "CONFLICT")?;
            let profile = field(input)?;
            v4(&json!(profile))?;
            options.push_str(&format!(",command=\"{path}{SUFFIX} --root {} --profile {profile} --grant {id} --fingerprint {fp}\"", l.path));
            first = !l.root.exists("links")?;
            format!("doxa-device-{id}")
        }
        "admin" | "remove-promoted" => format!("doxa-admin-{id}"),
        _ => format!("doxa-full-{id}"),
    };
    let line = format!("{options} ecdsa-sha2-nistp256 {blob} {tag}\n");
    ensure(line.len() <= 8192, "LIMIT")?;
    let setup = if matches!(mode, "inspect-setup" | "remove-setup") {
        let supplied = field(input)?;
        ensure(supplied != blob, "CONFLICT")?;
        Some(supplied)
    } else {
        None
    };
    let approval = if mode == "remove-setup" {
        let supplied = field(input)?;
        ensure(hex_digest(&supplied), "BAD_JSON")?;
        Some(supplied)
    } else {
        None
    };

    let may_create = matches!(mode, "bootstrap" | "companion");
    let account_home = home(&path)?;
    let mut ssh = None;
    let prior = match account(&account_home).and_then(|d| {
        d.lock_operation()?;
        ssh = Some(d);
        snapshot(ssh.as_ref().unwrap())
    }) {
        Ok(file) => Some(file),
        Err(Fault("NOT_FOUND")) if may_create => None,
        Err(Fault("NOT_FOUND")) => return Err(Fault("SECTION")),
        Err(e) => return Err(e),
    };
    let old = prior
        .as_ref()
        .map(|p| p.bytes.as_slice())
        .unwrap_or_default();
    if first && !has(old, b"# BEGIN DOXA") {
        marker = None;
    }
    let managed = match prior.as_ref() {
        Some(file) => managed_range(file, marker)?,
        None if marker.is_none() => 0..0,
        None => return Err(Fault("SECTION")),
    };
    let found = locate(old, &managed, &tag, &blob, line.as_bytes())?;
    let mut updated = old.to_vec();
    if let Some(setup) = setup {
        ensure(found.is_some(), "CONFLICT")?;
        let matched = setup_line(old, &managed, &setup)?;
        if let Some(expected) = approval {
            ensure(expected == matched.digest, "CONFLICT")?;
            updated.drain(matched.range);
        } else {
            ensure(input.read(&mut [0])? == 0, "BAD_JSON")?;
            write!(
                out,
                "I{}\n{}\n",
                matched.digest,
                Base64::encode_string(matched.comment)
            )?;
            return Ok(());
        }
    } else if matches!(mode, "remove-owner" | "remove-promoted") {
        let range = found.ok_or(Fault("CONFLICT"))?;
        updated.drain(range);
    } else if found.is_none() {
        updated.splice(..0, line.bytes());
    }
    ensure(updated.len() <= MAX, "LIMIT")?;
    out.write_all(b"R")?;
    out.flush()?;
    let mut decision = Vec::new();
    input.take(2).read_to_end(&mut decision)?;
    ensure(decision == b"Y", "CONFLICT")?;
    unsafe { libc::alarm(0) };

    let recheck_home = || -> Result<Dir> {
        let current = home(&home_path()?)?;
        ensure(current.identity()? == account_home.identity()?, "CONFLICT")?;
        if let Some(l) = &library {
            l.recheck()?;
        }
        Ok(current)
    };
    let current = recheck_home()?;
    let ssh = match ssh {
        Some(d) => d,
        None => {
            let d = current.mkdir(".ssh")?;
            check_private(&d.metadata()?, 0o700)?;
            d.lock_operation()?;
            d
        }
    };
    ensure(
        ssh.identity()? == account(&current)?.identity()?,
        "CONFLICT",
    )?;
    let prior = match prior {
        Some(file) => file,
        None => {
            let f = ssh.create(KEYS)?;
            f.sync_all()?;
            ssh.sync()?;
            let file = snapshot(&ssh)?;
            ensure(
                file.inode == f.metadata()?.ino() && file.bytes.is_empty(),
                "CONFLICT",
            )?;
            file
        }
    };
    let current = || -> Result<Snapshot> {
        let live = account(&recheck_home()?)?;
        ensure(live.identity()? == ssh.identity()?, "CONFLICT")?;
        snapshot(&live)
    };
    if updated != prior.bytes {
        ssh.replace_managed_keys(&updated, || ensure(current()? == prior, "CONFLICT"))?;
    } else {
        ensure(current()? == prior, "CONFLICT")?;
        ssh.sync()?;
    }
    ensure(current()?.bytes == updated, "INDETERMINATE")?;
    out.write_all(b"K")?;
    Ok(())
}
