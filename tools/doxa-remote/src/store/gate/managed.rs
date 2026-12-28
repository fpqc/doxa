//! Exclusive Doxa key file. The administrator configures sshd to consult this
//! file separately and opts in under the gate's library lock. No caller may
//! supply a path, key options or comment, even through the administrative API.
use super::*;
use base64ct::{Base64, Base64Unpadded, Encoding};
use sha2::{Digest, Sha256};
use std::cell::RefCell;

const SUFFIX: &str = "/.local/lib/doxa-remote/gate";
const KEYS: &str = "doxa_authorized_keys";
const MARKER: &str = "# doxa-managed-v1 ";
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
    marker: String,
    // Detect changes between operations on a single handle, including a
    // replacement whose contents are otherwise valid.
    previous: RefCell<Snapshot>,
}

#[derive(PartialEq)]
struct Snapshot {
    inode: u64,
    bytes: String,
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
        bytes: String::from_utf8(bytes).map_err(|_| Fault("BAD_JSON"))?,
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
        marker: format!("{MARKER}{binding} "),
        previous: RefCell::new(prior),
    };
    if provision && !file.previous.borrow().bytes.starts_with(MARKER) {
        let original = file.previous.borrow().bytes.clone();
        ensure(
            (original.is_empty() || original.ends_with('\n'))
                && original.lines().all(|s| {
                    let line = s.trim_start_matches([' ', '\t']);
                    line.is_empty() || (line.starts_with('#') && !line.starts_with(MARKER))
                }),
            "CONFLICT",
        )?;
        file.publish(&original)?;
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
        let (header, body) = previous.bytes.split_once('\n').ok_or(Fault("DENIED"))?;
        // This digest detects external edits. The account's access controls
        // and the gate roster are the authorization boundary.
        ensure(
            header.strip_prefix(&self.marker) == Some(digest(body.as_bytes()).as_str())
                && (body.is_empty() || body.ends_with('\n')),
            "CONFLICT",
        )?;
        Ok(body.into())
    }

    fn publish(&self, body: &str) -> Result<()> {
        let updated = format!("{}{}\n{body}", self.marker, digest(body.as_bytes()));
        ensure(updated.len() <= MAX, "LIMIT")?;
        self.unchanged()?;
        self.ssh.replace_managed_keys(updated.as_bytes())?;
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
        let role = string(&key["role"])?;
        let (flag, mark) = if temporary {
            ensure(role == "owner", "DENIED")?;
            ("invite", "invite")
        } else {
            ("grant", "device")
        };
        let line = format!(
            "restrict,command=\"{}{SUFFIX} --root {} --profile {profile} --role {role} --{flag} {id} --fingerprint {fp}\" ecdsa-sha2-nistp256 {blob} doxa-{mark}-{id}\n",
            self.home, self.path
        );
        ensure(line.len() < 8192, "LIMIT")?;
        Ok(line)
    }

    fn inspect(&self, key: &V, blob: &str, temporary: bool) -> Result<(String, String, bool)> {
        let line = self.line(key, blob, temporary)?;
        let id = v4(&key["grantId"])?;
        let body = self.body()?;
        let mut found = false;
        for prior in body.split_inclusive('\n') {
            if prior == line {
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

    pub(super) fn add(&self, key: &V, blob: &str, temporary: bool) -> Result<()> {
        let (mut body, line, found) = self.inspect(key, blob, temporary)?;
        // The server owner still has to exclude any other configured key
        // sources. Reject a duplicate in the default file when present.
        if self.ssh.exists("authorized_keys")? {
            let mut bytes = Vec::new();
            self.ssh
                .file("authorized_keys")?
                .take(1024 * 1024 + 1)
                .read_to_end(&mut bytes)?;
            ensure(bytes.len() <= 1024 * 1024, "LIMIT")?;
            let needle = blob.trim_end_matches('=').as_bytes();
            ensure(
                !bytes.windows(needle.len()).any(|v| v == needle),
                "CONFLICT",
            )?;
        }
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
        json!({"role":"owner","profileId":"20000000-0000-4000-8000-000000000001",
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
        assert!(saved.contains("# handler comment\n\nrestrict,command=\""));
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
        assert!(f.open(LIBRARY, true).is_err());
        assert_eq!(fs::read_to_string(f.file()).unwrap(), changed);
    }

    #[test]
    fn reject_unsafe_files_options_and_duplicate_ordinary_keys() {
        let f = Fixture::new();
        fs::set_permissions(f.file(), fs::Permissions::from_mode(0o644)).unwrap();
        assert!(f.open(LIBRARY, true).is_err());
        fs::set_permissions(f.file(), fs::Permissions::from_mode(0o600)).unwrap();
        let ordinary = f.0.join(".ssh/authorized_keys");
        let login = format!("ecdsa-sha2-nistp256 {A} login\n");
        fs::write(&ordinary, &login).unwrap();
        fs::write(f.file(), &login).unwrap();
        assert!(f.open(LIBRARY, true).is_err());
        fs::write(f.file(), "").unwrap();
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
}
