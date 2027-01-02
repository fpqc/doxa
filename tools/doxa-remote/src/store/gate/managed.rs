//! One opt-in section of the account's regular authorized_keys. Keep the first
//! owner and setup keys outside it. Only the helper writes inside the section.
//! No caller supplies a path, SSH options or comments.
pub(super) mod transaction;
use super::*;
use base64ct::{Base64, Base64Unpadded, Encoding};
use sha2::{Digest, Sha256};
use std::cell::RefCell;

const SUFFIX: &str = "/.local/lib/doxa-remote/gate";
const KEYS: &str = "authorized_keys";
const BEGIN: &str = "# BEGIN DOXA MANAGED KEYS v1 ";
const END: &str = "# END DOXA MANAGED KEYS v1 ";
const PREFIX: &[u8] = b"\0\0\0\x13ecdsa-sha2-nistp256\0\0\0\x08nistp256\0\0\0\x41";

pub(super) fn fingerprint(blob: &str) -> Result<String> {
    ensure(blob.len() == 140, "BAD_JSON")?;
    let mut bytes = [0; 104];
    let raw = Base64::decode(blob, &mut bytes).map_err(|_| Fault("BAD_JSON"))?;
    ensure(
        raw.len() == 104 && raw.starts_with(PREFIX) && Base64::encode_string(raw) == blob,
        "BAD_JSON",
    )?;
    let point = &raw[PREFIX.len()..];
    ensure(
        point[0] == 4 && p256::PublicKey::from_sec1_bytes(point).is_ok(),
        "BAD_JSON",
    )?;
    Ok(format!(
        "SHA256:{}",
        Base64Unpadded::encode_string(&Sha256::digest(raw))
    ))
}

pub(super) struct Managed {
    ssh: Dir,
    home: String,
    path: String,
    binding: String,
    // Detect changes between operations on a single handle, including a
    // replacement whose contents are otherwise valid.
    previous: RefCell<Snapshot>,
}

#[derive(PartialEq)]
struct Snapshot {
    inode: u64,
    changed: (i64, i64),
    bytes: Vec<u8>,
}

// Only the bounded, generated section is text. Ordinary lines are opaque bytes.
struct Section<'a> {
    before: &'a [u8],
    body: &'a str,
    after: &'a [u8],
}

// Reconstruct the original v1 machine tag from the forced command. This keeps
// pre-label receipts valid while excluding only the SSH comment from identity.
pub(super) fn canonical_keys(body: &str) -> String {
    let mut out = String::new();
    for row in body.split_inclusive('\n') {
        if row.starts_with("restrict,command=\"")
            && let Some((cmd, key)) = row.split_once("\" ecdsa-sha2-nistp256 ")
            && let Some(blob) = key.split_ascii_whitespace().next()
            && key.starts_with(blob)
            && fingerprint(blob).is_ok()
            && let Some((before, _)) = cmd.rsplit_once(" --fingerprint ")
            && let Some((flags, id)) = before.rsplit_once(' ')
            && let Some(mark) = if flags.ends_with(" --grant") {
                Some("device")
            } else if flags.ends_with(" --invite") {
                Some("invite")
            } else {
                None
            }
            && row.ends_with('\n')
        {
            out.push_str(&format!(
                "{cmd}\" ecdsa-sha2-nistp256 {blob} doxa-{mark}-{id}\n"
            ));
        } else {
            out.push_str(row);
        }
    }
    out
}

impl Snapshot {
    fn section(&self, binding: &str) -> Result<Option<Section<'_>>> {
        let mut start = None;
        let mut section = None;
        let mut offset = 0;
        for line in self.bytes.split_inclusive(|b| *b == b'\n') {
            let end = offset + line.len();
            let trimmed = line.trim_ascii_start();
            if trimmed.starts_with(b"# BEGIN DOXA")
                || trimmed.starts_with(b"# END DOXA")
                || trimmed.starts_with(b"# doxa-managed-")
            {
                ensure(section.is_none(), "CONFLICT")?;
                if let Some((begin, pos)) = start {
                    let raw = &self.bytes[pos..offset];
                    let body = std::str::from_utf8(raw).map_err(|_| Fault("CONFLICT"))?;
                    let header = format!(
                        "{BEGIN}{binding} {}\n",
                        digest(canonical_keys(body).as_bytes())
                    );
                    ensure(
                        &self.bytes[begin..pos] == header.as_bytes()
                            && line == format!("{END}{binding}\n").as_bytes(),
                        "CONFLICT",
                    )?;
                    section = Some(Section {
                        before: &self.bytes[..begin],
                        body,
                        after: &self.bytes[end..],
                    });
                    start = None;
                } else {
                    ensure(line.starts_with(BEGIN.as_bytes()), "CONFLICT")?;
                    start = Some((offset, end));
                }
            }
            offset = end;
        }
        ensure(start.is_none(), "CONFLICT")?;
        Ok(section)
    }
}

fn check_private(meta: &std::fs::Metadata, mode: u32) -> Result<()> {
    ensure(
        meta.uid() == unsafe { libc::geteuid() } && meta.mode() & 0o7777 == mode,
        "UNSAFE_PATH",
    )
}

fn load(ssh: &Dir) -> Result<Snapshot> {
    let file = ssh.file(KEYS)?;
    let meta = file.metadata()?;
    check_private(&meta, 0o600)?;
    let mut bytes = Vec::new();
    file.take(MAX as u64 + 1).read_to_end(&mut bytes)?;
    ensure(bytes.len() <= MAX, "LIMIT")?;
    ensure(!bytes.contains(&0), "BAD_JSON")?;
    Ok(Snapshot {
        inode: meta.ino(),
        changed: (meta.ctime(), meta.ctime_nsec()),
        bytes,
    })
}

pub(super) fn open(root: &Dir, path: &str, id: &str, provision: bool) -> Result<Managed> {
    let executable = std::env::current_exe()?;
    let home = executable
        .to_str()
        .and_then(|p| p.strip_suffix(SUFFIX))
        .ok_or(Fault("UNSAFE_PATH"))?;
    open_at(home, root, path, id, provision)
}

fn ssh_dir(home: &str) -> Result<Dir> {
    safe(home)?;
    let account = Dir::root(home)?;
    let meta = account.metadata()?;
    ensure(
        meta.uid() == unsafe { libc::geteuid() } && meta.mode() & 0o022 == 0,
        "UNSAFE_PATH",
    )?;
    let ssh = account.sub(".ssh")?;
    check_private(&ssh.metadata()?, 0o700)?;
    Ok(ssh)
}

fn open_at(home: &str, root: &Dir, path: &str, id: &str, provision: bool) -> Result<Managed> {
    safe(path)?;
    let ssh = ssh_dir(home)?;
    // The directory is stable across atomic file replacement. This lock is
    // account-wide, always acquired after the library lock.
    ssh.lock_operation()?;
    let prior = load(&ssh)?;
    let binding = digest(&canonical(&json!([id, path, root.identity()?])));
    let file = Managed {
        ssh,
        home: home.into(),
        path: path.into(),
        binding,
        previous: RefCell::new(prior),
    };
    let missing = file.previous.borrow().section(&file.binding)?.is_none();
    if missing {
        ensure(provision, "DENIED")?;
        // Once enabled, never silently replace a lost section or forget live grants.
        ensure(!root.exists("links")?, "CONFLICT")?;
        file.publish("")?;
    }
    file.body()?;
    Ok(file)
}

impl Managed {
    fn unchanged(&self) -> Result<()> {
        let current = ssh_dir(&self.home)?;
        ensure(
            current.identity()? == self.ssh.identity()?
                && load(&current)? == *self.previous.borrow(),
            "CONFLICT",
        )
    }

    pub(super) fn body(&self) -> Result<String> {
        self.unchanged()?;
        let previous = self.previous.borrow();
        Ok(previous
            .section(&self.binding)?
            .ok_or(Fault("DENIED"))?
            .body
            .to_owned())
    }

    fn publish(&self, body: &str) -> Result<()> {
        let updated = {
            let snapshot = self.previous.borrow();
            // Prepend on initial opt-in. Even a final line with no newline is untouched.
            let section = snapshot.section(&self.binding)?.unwrap_or(Section {
                before: &[],
                body: "",
                after: &snapshot.bytes,
            });
            let block = format!(
                "{BEGIN}{} {}\n{body}{END}{}\n",
                self.binding,
                digest(canonical_keys(body).as_bytes()),
                self.binding
            );
            [section.before, block.as_bytes(), section.after].concat()
        };
        ensure(updated.len() <= MAX, "LIMIT")?;
        self.unchanged()?;
        // Recheck after syncing the staged bytes, immediately before rename.
        // Other tools must still respect the exclusive editing window.
        self.ssh
            .replace_managed_keys(&updated, || self.unchanged())?;
        let after = load(&self.ssh)?;
        ensure(after.bytes == updated, "INDETERMINATE")?;
        self.previous.replace(after);
        self.unchanged()
    }

    fn line(&self, key: &V, blob: &str, temporary: bool) -> Result<String> {
        validate_key(key)?;
        let fp = fingerprint(blob)?;
        ensure(key["fingerprint"] == fp, "DENIED")?;
        let id = v4(&key["grantId"])?;
        let profile = v4(&key["profileId"])?;

        let (flag, mark) = if temporary {
            ("invite", "invite")
        } else {
            ("grant", "device")
        };
        let line = format!(
            "restrict,command=\"{}{SUFFIX} --root {} --profile {profile} --{flag} {id} --fingerprint {fp}\" ecdsa-sha2-nistp256 {blob} doxa-{mark}-{id}\n",
            self.home, self.path
        );
        ensure(line.len() < 8192, "LIMIT")?;
        Ok(line)
    }

    fn inspect(&self, key: &V, blob: &str, temporary: bool) -> Result<(String, String, bool)> {
        let mut line = self.line(key, blob, temporary)?;
        let id = v4(&key["grantId"])?;
        self.unchanged()?;
        let previous = self.previous.borrow();
        let section = previous.section(&self.binding)?.ok_or(Fault("DENIED"))?;
        let needle = blob.trim_end_matches('=').as_bytes();
        for outside in [section.before, section.after] {
            for foreign in outside.split(|b| *b == b'\n') {
                if !foreign.trim_ascii_start().starts_with(b"#") {
                    ensure(
                        !foreign.windows(needle.len()).any(|v| v == needle),
                        "CONFLICT",
                    )?;
                }
            }
        }
        let body = section.body.to_owned();
        let mut found = false;
        for prior in body.split_inclusive('\n') {
            if canonical_keys(prior) == line {
                line = prior.to_owned();
                ensure(!found, "CONFLICT")?;
                found = true;
            } else if !prior.trim_start().starts_with('#') {
                ensure(
                    !prior.contains(blob.trim_end_matches('=')) && !prior.contains(id),
                    "CONFLICT",
                )?;
            }
        }
        Ok((body, line, found))
    }

    pub(super) fn contains(&self, key: &V, blob: &str, temporary: bool) -> Result<bool> {
        Ok(self.inspect(key, blob, temporary)?.2)
    }

    pub(super) fn add_device(&self, key: &V, blob: &str, person: &str, device: &str) -> Result<()> {
        let (mut body, line, found) = self.inspect(key, blob, false)?;
        if !found {
            let clean = |s: &str| {
                s.chars()
                    .map(|c| {
                        if c.is_alphanumeric() || " ._-".contains(c) {
                            c
                        } else {
                            '_'
                        }
                    })
                    .collect::<String>()
            };
            body.push_str(&format!(
                "{} Doxa: {} - {}\n",
                line.trim_end(),
                clean(person),
                clean(device)
            ));
            self.publish(&body)?;
        }
        Ok(())
    }

    pub(super) fn add(&self, key: &V, blob: &str, temporary: bool) -> Result<()> {
        let (mut body, line, found) = self.inspect(key, blob, temporary)?;
        if !found {
            body.push_str(&line);
            self.publish(&body)?;
        }
        Ok(())
    }

    pub(super) fn remove(&self, key: &V, blob: &str, temporary: bool) -> Result<()> {
        let (body, line, found) = self.inspect(key, blob, temporary)?;
        if found {
            let rest: String = body.split_inclusive('\n').filter(|s| *s != line).collect();
            self.publish(&rest)?;
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::{
        fs,
        os::unix::fs::{PermissionsExt, symlink},
        path::PathBuf,
    };

    // Disposable OpenSSH public keys and ssh-keygen -lf fingerprints.
    const A: &str = "AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBD1rguI6BrupidFCxoi+gHytpsxWSvrJk/vrB2rkDwT3aHLEa7tNQDzOo1inCgaobB/h/UIb4/b9xdAkOTggAW4=";
    const B: &str = "AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBAsMYofifZEeaMkMTs3ijm4iHEoeayrPeOSvOgPXDaYK88p165ruRFzCSFnz6TfHUt+nVrwUyimmbTNA6frLAcc=";
    const LIBRARY: &str = "10000000-0000-4000-8000-000000000001";
    const TEMP: &str = "10000000-0000-4000-8000-000000000002";
    const DEVICE: &str = "10000000-0000-4000-8000-000000000003";

    fn key(blob: &str, id: &str) -> V {
        json!({"profileId":"20000000-0000-4000-8000-000000000001",
            "grantId":id,"fingerprint": fingerprint(blob).unwrap()})
    }

    struct Fixture(PathBuf);
    impl Fixture {
        fn new() -> Self {
            let mut random = [0; 16];
            File::open("/dev/urandom")
                .unwrap()
                .read_exact(&mut random)
                .unwrap();
            let dir = std::env::temp_dir().join(format!("doxa-managed-{}", digest(&random)));
            fs::create_dir(&dir).unwrap();
            let f = Self(dir);
            fs::set_permissions(&f.0, fs::Permissions::from_mode(0o700)).unwrap();
            fs::create_dir(f.0.join("books")).unwrap();
            fs::create_dir(f.0.join(".ssh")).unwrap();
            fs::set_permissions(f.0.join(".ssh"), fs::Permissions::from_mode(0o700)).unwrap();
            fs::write(f.file(), b"# handler comment\n\n").unwrap();
            fs::set_permissions(f.file(), fs::Permissions::from_mode(0o600)).unwrap();
            f
        }
        fn file(&self) -> PathBuf {
            self.0.join(".ssh").join(KEYS)
        }
        fn open(&self, id: &str, provision: bool) -> Result<Managed> {
            let home = self.0.to_str().unwrap();
            let path = format!("{home}/books");
            open_at(home, &Dir::root(&path)?, &path, id, provision)
        }
    }
    impl Drop for Fixture {
        fn drop(&mut self) {
            fs::remove_dir_all(&self.0).unwrap();
        }
    }

    #[test]
    fn requires_canonical_ssh_key_and_valid_uncompressed_point() {
        assert_eq!(
            fingerprint(A).unwrap(),
            "SHA256:qa/uQSJna7rJHKgT1wGFZuRxL9YXyWcwiKfHD5lvKeU"
        );
        assert_eq!(
            fingerprint(B).unwrap(),
            "SHA256:79aV/MbCHcFdP/mGB8YK/lZWiRuSQxxTf4CXoaeTbZE"
        );
        assert!(fingerprint(&format!("{A}\n")).is_err());
        assert!(fingerprint(A.trim_end_matches('=')).is_err());
        let raw = Base64::decode_vec(A).unwrap();
        for i in [3, 7, 26, 32, 38, 39] {
            let mut bad = raw.clone();
            bad[i] ^= 1;
            assert!(fingerprint(&Base64::encode_string(&bad)).is_err());
        }
        let mut bad = raw.clone();
        bad[40..].fill(0);
        assert!(fingerprint(&Base64::encode_string(&bad)).is_err());
    }

    #[test]
    fn account_bound_retries_preserve_unrelated_bytes_and_isolate_invites() {
        let f = Fixture::new();
        assert!(f.open(LIBRARY, false).is_err());
        let file = f.open(LIBRARY, true).unwrap();
        assert!(matches!(f.open(LIBRARY, true), Err(Fault("BUSY"))));
        let pending = key(A, TEMP);
        let permanent = key(B, DEVICE);
        file.add(&pending, A, true).unwrap();
        let first = fs::read(f.file()).unwrap();
        file.add(&pending, A, true).unwrap();
        assert_eq!(fs::read(f.file()).unwrap(), first);
        assert!(file.contains(&pending, A, true).unwrap());
        assert!(file.add(&key(A, DEVICE), A, false).is_err());
        assert!(file.add(&pending, A, false).is_err());
        assert!(file.add(&permanent, A, false).is_err());
        file.add(&permanent, B, false).unwrap();
        assert!(file.remove(&permanent, B, true).is_err());
        file.remove(&pending, A, true).unwrap();
        file.remove(&pending, A, true).unwrap();
        assert!(file.contains(&permanent, B, false).unwrap());
        assert!(!file.contains(&pending, A, true).unwrap());
        let saved = fs::read_to_string(f.file()).unwrap();
        assert!(saved.ends_with("# handler comment\n\n"));
        assert!(saved.contains("\nrestrict,command=\""));
        assert!(saved.contains(&format!(" --grant {DEVICE} ")));
        assert!(!saved.contains(A));
        drop(file);
        assert!(f.open(DEVICE, true).is_err());
        let file = f.open(LIBRARY, false).unwrap();
        assert!(file.contains(&permanent, B, false).unwrap());
        let changed = format!("{saved}# external\n");
        fs::write(f.file(), &changed).unwrap();
        assert!(file.add(&pending, A, true).is_err());
        drop(file);
        // A new operation accepts an ordinary edit outside the section.
        f.open(LIBRARY, true)
            .unwrap()
            .add(&pending, A, true)
            .unwrap();
        assert!(
            fs::read_to_string(f.file())
                .unwrap()
                .ends_with("# handler comment\n\n# external\n")
        );
    }

    #[test]
    fn reject_unsafe_files_options_and_duplicate_ordinary_keys() {
        let f = Fixture::new();
        fs::set_permissions(f.file(), fs::Permissions::from_mode(0o644)).unwrap();
        assert!(f.open(LIBRARY, true).is_err());
        fs::set_permissions(f.file(), fs::Permissions::from_mode(0o600)).unwrap();
        let ordinary = f.0.join("other");
        let login = format!("ecdsa-sha2-nistp256 {A} login\n");
        fs::write(&ordinary, &login).unwrap();
        fs::write(f.file(), &login).unwrap();
        let file = f.open(LIBRARY, true).unwrap();
        let saved = fs::read(f.file()).unwrap();
        assert!(file.add(&key(A, TEMP), A, true).is_err());
        let mut injected = key(B, DEVICE);
        injected["role"] = json!("owner\",command=\"extra");
        assert!(file.add(&injected, B, false).is_err());
        assert_eq!(fs::read(f.file()).unwrap(), saved);
        drop(file);
        fs::remove_file(f.file()).unwrap();
        symlink(&ordinary, f.file()).unwrap();
        assert!(f.open(LIBRARY, true).is_err());
        assert_eq!(fs::read_to_string(&ordinary).unwrap(), login);
    }

    #[test]
    fn only_managed_bytes_change_and_loss_never_resets_enrollment() {
        let f = Fixture::new();
        let ordinary = b"# existing comment\xff\r\n# no trailing newline";
        fs::write(f.file(), ordinary).unwrap();
        drop(f.open(LIBRARY, true).unwrap());
        let empty = fs::read(f.file()).unwrap();
        assert!(empty.starts_with(BEGIN.as_bytes()) && empty.ends_with(ordinary));
        let before = format!("ecdsa-sha2-nistp256 {A} first owner\n  # disabled {B}\n");
        let initial = [before.as_bytes(), &empty].concat();
        fs::write(f.file(), &initial).unwrap();
        let file = f.open(LIBRARY, false).unwrap();
        assert!(file.add(&key(A, DEVICE), A, false).is_err());
        file.add(&key(B, TEMP), B, true).unwrap();
        let current = fs::read(f.file()).unwrap();
        assert!(current.starts_with(before.as_bytes()) && current.ends_with(ordinary));
        file.remove(&key(B, TEMP), B, true).unwrap();
        assert_eq!(fs::read(f.file()).unwrap(), initial);
        drop(file);
        fs::create_dir(f.0.join("books/links")).unwrap();
        fs::write(f.file(), ordinary).unwrap();
        assert!(f.open(LIBRARY, true).is_err());
        assert_eq!(fs::read(f.file()).unwrap(), ordinary);
    }

    #[test]
    fn malformed_duplicate_and_altered_sections_are_never_repaired() {
        let f = Fixture::new();
        drop(f.open(LIBRARY, true).unwrap());
        let original = fs::read_to_string(f.file()).unwrap();
        let header = original.lines().next().unwrap();
        for bad in [
            format!("{original}{original}"),
            format!("{header}\n"),
            format!("{header}\n{original}"),
            format!(" {original}"),
            original.replace(BEGIN, "# BEGIN DOXA MANAGED KEYS v2 "),
            original.replace(END, "# foreign line\n# END DOXA MANAGED KEYS v1 "),
            original.replace(END, "# END DOXA MANAGED KEYS v1 broken"),
            original.split_once('\n').unwrap().1.into(),
        ] {
            fs::write(f.file(), &bad).unwrap();
            assert!(f.open(LIBRARY, true).is_err());
            assert_eq!(fs::read_to_string(f.file()).unwrap(), bad);
        }
    }

    #[test]
    fn full_file_and_same_bytes_on_another_inode_stop_publication() {
        let f = Fixture::new();
        let data = vec![b'#'; MAX];
        fs::write(f.file(), &data).unwrap();
        assert!(f.open(LIBRARY, true).is_err());
        assert_eq!(fs::read(f.file()).unwrap(), data);
        fs::write(f.file(), "").unwrap();
        let file = f.open(LIBRARY, true).unwrap();
        let new = f.0.join("copy");
        fs::copy(f.file(), &new).unwrap();
        fs::rename(&new, f.file()).unwrap();
        assert!(file.add(&key(B, TEMP), B, true).is_err());
        drop(file);
        fs::hard_link(f.file(), f.0.join("another")).unwrap();
        assert!(f.open(LIBRARY, true).is_err());
    }
}
