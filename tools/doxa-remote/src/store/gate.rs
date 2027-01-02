//! Server-side v4 authority. Only the SSH administrator chooses the gate's argv.
use super::*;
mod enroll;
mod handoff;
mod managed;
pub(crate) use managed::transaction::run as key_transaction;
mod users;
use users::{page, revoke, roster_page, user};
const MODEL: &str = "users-v1";
use std::os::unix::fs::MetadataExt;

pub struct Grant {
    path: String,
    key: V,
    invitation: bool,
    expected_access: Option<u64>,
    // One command per process. Pin the first live decision through delayed publication.
    access: std::cell::OnceCell<(String, u64)>,
}

fn v4(id: &V) -> Result<&str> {
    let s = uuid(id)?;
    ensure(s.as_bytes()[14] == b'4', "BAD_JSON")?;
    Ok(s)
}

fn validate_key(key: &V) -> Result<()> {
    fields(key, &["profileId", "grantId", "fingerprint"])?;
    ensure(v4(&key["profileId"])? != v4(&key["grantId"])?, "DENIED")?;
    let fp = string(&key["fingerprint"])?
        .strip_prefix("SHA256:")
        .ok_or(Fault("BAD_JSON"))?;
    ensure(
        fp.len() == 43
            && fp
                .bytes()
                .all(|b| b.is_ascii_alphanumeric() || b"+/".contains(&b))
            && b"AEIMQUYcgkosw048".contains(&fp.as_bytes()[42]),
        "BAD_JSON",
    )
}

// Bind the actual running executable. Reinstalling at this path cannot silently revive grants.
fn gate_id() -> Result<String> {
    let path = std::env::current_exe()?;
    ensure(path.ends_with(".local/lib/doxa-remote/gate"), "DENIED")?;
    let m = std::fs::metadata("/proc/self/exe")?;
    let current = std::fs::symlink_metadata(&path)?;
    ensure(
        current.is_file()
            && current.dev() == m.dev()
            && current.ino() == m.ino()
            && m.nlink() == 1
            && m.mode() & 0o022 == 0,
        "DENIED",
    )?;
    Ok(digest(&canonical(&json!([
        path.to_str().ok_or(Fault("UNSAFE_PATH"))?,
        m.dev().to_string(),
        m.ino().to_string(),
        m.ctime(),
        m.ctime_nsec()
    ]))))
}

fn safe(path: &str) -> Result<()> {
    ensure(
        path.bytes()
            .all(|c| c.is_ascii_alphanumeric() || b"/._-".contains(&c)),
        "UNSAFE_PATH",
    )
}

fn bound(h: &V, k: &V) -> bool {
    k["profileId"] != h["libraryId"] && k["grantId"] != h["libraryId"]
}

impl Grant {
    pub(super) fn shared_writer(&self) -> bool {
        self.access.get().is_some_and(|(role, _)| role == "manager")
    }
    pub(super) fn personal(&self) -> bool {
        self.access
            .get()
            .is_some_and(|(role, _)| matches!(role.as_str(), "manager" | "friend"))
    }
    fn issuer(&self) -> Result<V> {
        let (_, revision) = self.access.get().ok_or(Fault("DENIED"))?;
        Ok(json!({"key":self.key,"accessRevision":revision}))
    }

    pub fn parse(cli: &[String]) -> Result<Self> {
        let [r, path, p, profile, g, id, f, fp] = cli else {
            return Err(Fault("DENIED"));
        };
        ensure(
            r == "--root"
                && p == "--profile"
                && matches!(g.as_str(), "--grant" | "--invite")
                && f == "--fingerprint",
            "DENIED",
        )?;
        if let Some(original) = std::env::var_os("SSH_ORIGINAL_COMMAND") {
            ensure(original == "false", "DENIED")?;
        } else {
            ensure(std::env::var_os("SSH_CONNECTION").is_none(), "DENIED")?;
        }
        safe(path)?;
        let key = json!({"profileId":profile,"grantId":id,"fingerprint":fp});
        validate_key(&key)?;

        Ok(Self {
            path: path.clone(),
            key,
            invitation: g == "--invite",
            expected_access: None,
            access: Default::default(),
        })
    }
    // Bind queued writes to the authority observed by the sending device.
    // An invitation key instead uses its immutable issuer receipt.
    pub fn bind_request(&mut self, q: &mut V) -> Result<()> {
        if matches!(
            string(&q["command"])?,
            "replace"
                | "stage"
                | "commit"
                | "delete"
                | "invite"
                | "invitations"
                | "invitation"
                | "confirm"
                | "cancel"
                | "revoke device"
        ) {
            self.expected_access = Some(number(&q["expectedAccessRevision"])?);
            q.as_object_mut()
                .ok_or(Fault("BAD_JSON"))?
                .remove("expectedAccessRevision");
        }
        Ok(())
    }

    pub fn path(&self) -> &str {
        &self.path
    }

    // Enrollment keys must never reach the normal grant dispatcher, even on a reused channel.
    pub fn enrollment(&self, q: &V) -> Result<Option<V>> {
        let cmd = string(&q["command"])?;
        if self.invitation {
            ensure(cmd == "enroll", "DENIED")?;
        } else if matches!(cmd, "devices" | "revoke device") {
            return users::devices(self, q).map(Some);
        } else if !matches!(
            cmd,
            "invite" | "invitations" | "invitation" | "confirm" | "cancel"
        ) {
            return Ok(None);
        }

        enroll::run(self, q).map(Some)
    }
    pub fn authorize(&self, root: &Dir, id: &str) -> Result<V> {
        ensure(!self.invitation, "DENIED")?;
        let header = library_header(root, id)?;
        ensure(
            header["access"] == "gated" && bound(&header, &self.key),
            "DENIED",
        )?;
        let actual = root.sub("grants")?.json(&filename(&self.key)?)?;
        ensure(
            actual["key"] == self.key && actual["revoked"] == false,
            "DENIED",
        )?;
        check_row(root, &self.path, id, &header, &actual)?;
        let u = user(root, &header, &self.key["profileId"])?;
        ensure(u["status"] == "active", "DENIED")?;
        let decision = (
            string(&u["role"])?.to_owned(),
            number(&u["accessRevision"])?,
        );
        if let Some(expected) = self.expected_access {
            ensure(expected == decision.1, "ACCESS_CHANGED")?;
        }
        ensure(
            self.access.get_or_init(|| decision.clone()) == &decision,
            "DENIED",
        )?;
        // Validate only this grant's profile. Public readers need no personal directory.
        if self.personal() {
            root.descend(&["profiles", v4(&self.key["profileId"])?, "books"], false)?;
        }
        device_summary(root, &header, &actual, &u)
    }

    fn bind_operation(&self, root: &Dir, op: &str) -> Result<()> {
        ensure(self.shared_writer(), "DENIED")?;
        root.sub("operations")?
            .mkdir(op)?
            .put("issuer.json", &canonical(&self.issuer()?))
    }

    // A delete has no uploaded parts. Publish its issuer and intent together
    // under the publication lock. A crash before rename leaves only a staged
    // leftover, never an empty or issuer-only journal that blocks status.
    pub(super) fn bind_delete(&self, root: &Dir, op: &str, intent: &V) -> Result<()> {
        ensure(self.shared_writer(), "DENIED")?;
        let staging = root.sub("staging")?;
        let mut nonce = [0; 16];
        File::open("/dev/urandom")?.read_exact(&mut nonce)?;
        let name = format!(".pending-{:032x}", u128::from_le_bytes(nonce));
        let staged = staging.mkdir(&name)?;
        staged.put("issuer.json", &canonical(&self.issuer()?))?;
        staged.put("intent.json", &canonical(intent))?;
        point("delete-journal")?;
        staging.publish(&name, &root.sub("operations")?, op)
    }

    // An operation remains bound to its issuing grant even after a lost reply.
    pub fn operation(&self, root: &Dir, op: &str, cmd: &str) -> Result<()> {
        let ops = root.sub("operations")?;
        if !ops.exists(op)? {
            if matches!(cmd, "status" | "delete") && !root.sub("staging")?.exists(op)? {
                return Ok(());
            }
            ensure(
                cmd == "stage" && !root.sub("staging")?.exists(op)?,
                "DENIED",
            )?;
            return self.bind_operation(root, op);
        }
        ensure(
            ops.sub(op)?.json("issuer.json")? == self.issuer()?,
            "DENIED",
        )
    }
}

fn filename(key: &V) -> Result<String> {
    Ok(format!("{}.json", v4(&key["grantId"])?))
}

// The first gate identity remains the immutable origin of grants and
// receipts. Only the separate current gate identity authorizes execution.
fn authority(h: &V) -> &V {
    h.get("authorityId").unwrap_or(&h["gateId"])
}

fn entry(
    root: &Dir,
    path: &str,
    id: &str,
    h: &V,
    key: &V,
    label: &V,
    issuer: &V,
    time: u64,
) -> Result<V> {
    validate_key(key)?;
    let origin = if h["access"] == "personal" {
        json!(gate_id()?)
    } else {
        authority(h).clone()
    };
    Ok(
        json!({"libraryId":id,"root":path,"rootId":root.identity()?,"gateId":origin,
        "key":key,"revoked":false,"label":label,"issuer":issuer,"enrolledAtMillis":time}),
    )
}

fn check_row(root: &Dir, path: &str, id: &str, h: &V, row: &V) -> Result<()> {
    enroll::label(&row["label"])?;
    if row["issuer"] != "admin" {
        v4(&row["issuer"])?;
    }
    let mut expected = entry(
        root,
        path,
        id,
        h,
        &row["key"],
        &row["label"],
        &row["issuer"],
        number(&row["enrolledAtMillis"])?,
    )?;
    ensure(row["revoked"].is_boolean(), "DENIED")?;
    expected["revoked"] = row["revoked"].clone();
    ensure(*row == expected && bound(h, &row["key"]), "DENIED")
}

fn initialize(root: &Dir, id: &str, profile: &V) -> Result<()> {
    let owner = v4(profile)?;
    ensure(owner != id && root.entries()?.next().is_none(), "CONFLICT")?;
    sync(&root.create("lock")?)?;
    let _lock = root.lock(true)?;
    for name in DIRS {
        root.mkdir(name)?;
    }
    root.mkdir("profiles")?.mkdir(owner)?.mkdir("books")?;
    sync(&root.create("revision")?)?;
    root.put(
        "library.json",
        &canonical(&json!({"schema":4,"encoding":1,"layout":"bundle1",
        "libraryId":id,"ownerProfileId":owner,"createdAtMillis":now()?,"access":"personal"})),
    )
}

fn inspect(root: &Dir, id: &str) -> Result<V> {
    let h = library_header(root, id)?;
    if h["access"] != "personal" {
        user(root, &h, &h["ownerProfileId"])?;
    }
    root.descend(&["profiles", v4(&h["ownerProfileId"])?, "books"], false)?;
    Ok(h)
}

fn library_header(root: &Dir, id: &str) -> Result<V> {
    checked_header(root, id, None)
}

// Only the full SSH repair path may name the exact former installation.
fn checked_header(root: &Dir, id: &str, previous: Option<&V>) -> Result<V> {
    let h = root.json("library.json")?;
    ensure(
        h["schema"] == 4 && h["encoding"] == 1 && h["layout"] == "bundle1",
        "UNSUPPORTED_SCHEMA",
    )?;
    let mut keys = vec![
        "schema",
        "encoding",
        "layout",
        "libraryId",
        "ownerProfileId",
        "createdAtMillis",
        "access",
    ];
    if matches!(h["access"].as_str(), Some("gated" | "fallback")) {
        keys.extend(["gateId", "rootId", "accessModel"]);
        ensure(h["accessModel"] == MODEL, "UNSUPPORTED_SCHEMA")?;
        root.sub("users")?;
        sha(&h["gateId"])?;
        ensure(h["rootId"] == root.identity()?, "DENIED")?;
        if h.get("authorityId").is_some() || h.get("lastHandoffId").is_some() {
            keys.extend(["authorityId", "lastHandoffId"]);
            sha(&h["authorityId"])?;
            v4(&h["lastHandoffId"])?;
        }
        if h["access"] == "fallback" {
            keys.extend(["handoffId", "rosterDigest"]);
            v4(&h["handoffId"])?;
            sha(&h["rosterDigest"])?;
        } else {
            if let Some(expected) = previous {
                ensure(
                    h["gateId"] == *expected && h["gateId"] != gate_id()?,
                    "STALE",
                )?;
            } else {
                ensure(h["gateId"] == gate_id()?, "DENIED")?;
            }
        }
        root.sub("grants")?;
    } else {
        ensure(h["access"] == "personal", "DENIED")?;
    }
    fields(&h, &keys)?;
    number(&h["createdAtMillis"])?;
    let profile = v4(&h["ownerProfileId"])?;
    ensure(h["libraryId"] == id && profile != id, "WRONG_LIBRARY")?;
    for name in DIRS {
        root.sub(name)?;
    }
    root.revision()?;
    Ok(h)
}
fn summary(root: &Dir, h: &V, grant: Option<&V>) -> Result<V> {
    // Additive implementation features, never a substitute for checking the caller's grant.
    let mut v = json!({"schema":4,"protocol":"1.0","accessModel":MODEL,"libraryId":h["libraryId"],
        "features":["library-v4","profiles-v1","owner-recovery-v1","owner-handoff-v1","owner-repair-v1"],
        "profileId":h["ownerProfileId"],"access":h["access"],"revision":root.revision()?,"rootId":root.identity()?});
    if h["access"] == "fallback" {
        for k in ["gateId", "handoffId", "rosterDigest"] {
            v[k] = h[k].clone();
        }
    }
    if let Some(g) = grant {
        let u = user(root, h, &g["key"]["profileId"])?;
        return device_summary(root, h, g, &u);
    }
    Ok(v)
}

fn device_summary(root: &Dir, h: &V, g: &V, u: &V) -> Result<V> {
    let mut v = summary(root, h, None)?;
    for k in ["profileId", "grantId", "fingerprint"] {
        v[k] = g["key"][k].clone();
    }
    v["role"] = u["role"].clone();
    v["accessRevision"] = u["accessRevision"].clone();
    v["isOwner"] = json!(u["profileId"] == h["ownerProfileId"]);
    v["active"] = json!(g["revoked"] == false && u["status"] == "active" && h["access"] == "gated");
    Ok(v)
}

fn roster(root: &Dir, path: &str, id: &str, h: &V) -> Result<Vec<V>> {
    let grants = root.sub("grants")?;
    let mut seen = std::collections::HashSet::new();
    let mut rows = Vec::new();
    for name in grants.entries()? {
        let name = name?;
        if name.starts_with(".pending-") {
            continue;
        }
        let row = grants.json(&name)?;
        let key = &row["key"];
        ensure(filename(key)? == name && bound(h, key), "DENIED")?;
        check_row(root, path, id, h, &row)?;
        ensure(
            seen.insert(string(&key["fingerprint"])?.to_owned()),
            "CONFLICT",
        )?;
        rows.push(row);
    }
    rows.sort_unstable_by_key(|g| g["key"]["grantId"].as_str().unwrap_or_default().to_owned());
    Ok(rows)
}

fn activate(root: &Dir, path: &str, id: &str, h: &mut V, a: &V) -> Result<()> {
    fields(
        a,
        &[
            "profileId",
            "exclusive",
            "expectedRevision",
            "grantId",
            "fingerprint",
        ],
    )?;
    ensure(
        a["exclusive"] == true && a["profileId"] == h["ownerProfileId"],
        "DENIED",
    )?;
    let rev = number(&a["expectedRevision"])?;
    ensure(rev % 2 == 0 && rev == root.revision()?, "STALE")?;
    let grants = roster(root, path, id, h)?;
    ensure(
        grants.iter().any(|g| {
            g["revoked"] == false
                && g["key"]["profileId"] == h["ownerProfileId"]
                && g["key"]["grantId"] == a["grantId"]
                && g["key"]["fingerprint"] == a["fingerprint"]
        }),
        "STALE",
    )?;
    let live = grants.iter().filter(|g| g["revoked"] == false).count();
    ensure(live > 0 && (h["access"] == "gated" || live == 1), "DENIED")?;
    if h["access"] == "gated" {
        // A retry may follow the rename but precede either directory sync.
        root.sync()?;
        if root.exists("handoffs")? {
            root.sub("handoffs")?.sync()?;
        }
        return Ok(());
    }
    root.lock_operation()?;
    handoff::settled(root, id, rev)?;
    users::ensure_owner(root, h)?;
    h["accessModel"] = json!(MODEL);
    h["access"] = json!("gated");
    h["rootId"] = json!(root.identity()?);
    h["gateId"] = json!(gate_id()?);
    // Even the first access switch must leave the strict fallback root clean.
    root.dir("handoffs")?;
    ensure(rev == root.revision()?, "STALE")?;
    root.switch_access(&canonical(h))
}

// Administrative requests never enter the restricted dispatcher.
pub fn admin(q: &V) -> Result<V> {
    ensure(std::env::var_os("SSH_ORIGINAL_COMMAND").is_none(), "DENIED")?;
    gate_id()?;
    fields(
        q,
        &[
            "command",
            "protocol",
            "requestId",
            "expectedRootId",
            "libraryId",
            "root",
            "args",
        ],
    )?;
    let id = uuid(&q["libraryId"])?;
    let path = string(&q["root"])?;
    safe(path)?;
    let root = Dir::root(path)?;
    let cmd = string(&q["command"])?;
    let a = &q["args"];
    if cmd == "init" {
        fields(a, &["profileId"])?;
        initialize(&root, id, &a["profileId"])?;
    }
    let _lock = root.lock(!matches!(cmd, "inspect" | "roster" | "users"))?;
    let mut h = if cmd == "repair" {
        let h = checked_header(&root, id, Some(&a["previousGate"]))?;
        ensure(h["access"] == "gated", "DENIED")?;
        user(&root, &h, &h["ownerProfileId"])?;
        root.descend(&["profiles", v4(&h["ownerProfileId"])?, "books"], false)?;
        h
    } else {
        inspect(&root, id)?
    };
    if matches!(
        cmd,
        "activate"
            | "repair"
            | "grant"
            | "revoke"
            | "users"
            | "change permission"
            | "revoke user"
            | "roster"
            | "enable links"
            | "recover"
            | "assign"
            | "invite reader"
            | "reader invitations"
            | "reader invitation"
            | "cancel reader"
            | "withdraw"
            | "reactivate"
    ) {
        ensure(q["expectedRootId"] == root.identity()?, "STALE")?;
    } else {
        ensure(q.get("expectedRootId").is_none(), "BAD_JSON")?;
    }
    for name in root.entries()? {
        let name = name?;
        ensure(
            DIRS.contains(&name.as_str())
                || matches!(
                    name.as_str(),
                    "profiles"
                        | "grants"
                        | "users"
                        | "links"
                        | "handoffs"
                        | "catalog"
                        | "library.json"
                        | "lock"
                        | "revision"
                )
                || name.starts_with(".pending-"),
            "CONFLICT",
        )?;
    }
    if h["access"] == "fallback" {
        ensure(
            matches!(
                cmd,
                "inspect" | "roster" | "users" | "reactivate" | "withdraw"
            ),
            "DENIED",
        )?;
    }
    match cmd {
        "repair" => {
            fields(
                a,
                &[
                    "profileId",
                    "previousGate",
                    "expectedRevision",
                    "exclusive",
                    "confirmed",
                    "handoffId",
                ],
            )?;
            let mut args = a.clone();
            args.as_object_mut()
                .ok_or(Fault("BAD_JSON"))?
                .remove("previousGate");
            args["rosterDigest"] =
                users::page(&root, path, id, &h, &json!({}))?["rosterDigest"].clone();
            // Use the same drain, history validation and durable receipt as a normal withdrawal.
            return handoff::change(&root, path, id, &mut h, "withdraw", &args);
        }
        "withdraw" | "reactivate" => return handoff::change(&root, path, id, &mut h, cmd, a),
        "init" => ensure(
            h["access"] == "personal"
                && h["ownerProfileId"] == a["profileId"]
                && root.revision()? == 0,
            "CONFLICT",
        )?,
        "inspect" => fields(a, &[])?,
        "enable links" | "recover" | "assign" | "invite reader" | "reader invitations"
        | "reader invitation" | "cancel reader" => {
            return enroll::admin(&root, path, id, &h, cmd, a);
        }
        "roster" => return page(&root, path, id, &h, a),
        "users" => return roster_page(&root, path, id, &h, a, true, None),
        "change permission" | "revoke user" => return users::change(&root, path, id, &h, cmd, a),
        "activate" => activate(&root, path, id, &mut h, a)?,
        "grant" => {
            let grant = entry(
                &root,
                path,
                id,
                &h,
                a,
                &json!("Owner device"),
                &json!("admin"),
                now()?,
            )?;
            ensure(
                a["profileId"] == h["ownerProfileId"] && root.revision()? % 2 == 0,
                "DENIED",
            )?;
            users::ensure_owner(&root, &h)?;
            let grants = root.dir("grants")?;
            let existing = roster(&root, path, id, &h)?;
            for old in existing {
                if old["key"] == *a && old["revoked"] == false && old["issuer"] == "admin" {
                    return summary(&root, &h, Some(&old));
                }
                ensure(
                    (h["access"] == "gated" || old["revoked"] == true)
                        && old["key"]["fingerprint"] != a["fingerprint"]
                        && old["key"]["grantId"] != a["grantId"],
                    "CONFLICT",
                )?;
            }
            grants.put(&filename(a)?, &canonical(&grant))?;
            return summary(&root, &h, Some(&grant));
        }
        "revoke" => {
            fields(a, &["grantId", "fingerprint"])?;
            let row = revoke(&root, path, id, &h, a, None)?;
            return summary(&root, &h, Some(&row));
        }
        _ => return Err(Fault("DENIED")),
    }
    summary(&root, &h, None)
}
