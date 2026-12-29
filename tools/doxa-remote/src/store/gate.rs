//! Server-side v4 authority. Only the SSH administrator chooses the gate's argv.
use super::*;
mod enroll;
mod handoff;
mod managed;
use std::os::unix::fs::MetadataExt;

pub struct Grant {
    path: String,
    key: V,
    invitation: bool,
}

fn v4(id: &V) -> Result<&str> {
    let s = uuid(id)?;
    ensure(s.as_bytes()[14] == b'4', "BAD_JSON")?;
    Ok(s)
}

fn validate_key(key: &V) -> Result<()> {
    fields(key, &["profileId", "grantId", "role", "fingerprint"])?;
    ensure(v4(&key["profileId"])? != v4(&key["grantId"])?, "DENIED")?;
    ensure(
        matches!(
            key["role"].as_str(),
            Some("owner" | "guest" | "friend" | "manager")
        ),
        "DENIED",
    )?;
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

// Only the owner role can bind the original owner profile.
fn bound(h: &V, k: &V) -> bool {
    k["profileId"] != h["libraryId"]
        && ((k["role"] == "owner") == (h["ownerProfileId"] == k["profileId"]))
}

impl Grant {
    pub(super) fn shared_writer(&self) -> bool {
        matches!(self.key["role"].as_str(), Some("owner" | "manager"))
    }

    pub(super) fn personal(&self) -> bool {
        matches!(
            self.key["role"].as_str(),
            Some("owner" | "manager" | "friend")
        )
    }

    pub fn parse(cli: &[String]) -> Result<Self> {
        let [r, path, p, profile, role_flag, role, g, id, f, fp] = cli else {
            return Err(Fault("DENIED"));
        };
        ensure(
            r == "--root"
                && p == "--profile"
                && role_flag == "--role"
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
        let key = json!({"profileId":profile,"role":role,"grantId":id,"fingerprint":fp});
        validate_key(&key)?;
        ensure(g != "--invite" || role == "owner", "DENIED")?;
        Ok(Self {
            path: path.clone(),
            key,
            invitation: g == "--invite",
        })
    }
    pub fn path(&self) -> &str {
        &self.path
    }

    // Enrollment keys must never reach the normal grant dispatcher, even on a reused channel.
    pub fn enrollment(&self, q: &V) -> Result<Option<V>> {
        let cmd = string(&q["command"])?;
        if self.invitation {
            ensure(cmd == "enroll", "DENIED")?;
        } else if !matches!(cmd, "invite" | "invitation" | "confirm" | "cancel") {
            return Ok(None);
        }
        ensure(self.key["role"] == "owner", "DENIED")?;
        enroll::run(self, q).map(Some)
    }
    pub fn authorize(&self, root: &Dir, id: &str) -> Result<V> {
        ensure(!self.invitation, "DENIED")?;
        let header = library_header(root, id)?;
        ensure(
            header["access"] == "gated" && bound(&header, &self.key),
            "DENIED",
        )?;
        let expected = entry(root, &self.path, id, &header, &self.key)?;
        let actual = root.sub("grants")?.json(&filename(&self.key)?)?;
        ensure(actual == expected, "DENIED")?;
        // Validate only this grant's profile. Public readers need no personal directory.
        if self.personal() {
            root.descend(&["profiles", v4(&self.key["profileId"])?, "books"], false)?;
        }
        summary(root, &header, Some(&actual))
    }

    pub(super) fn bind_operation(&self, root: &Dir, op: &str) -> Result<()> {
        ensure(self.shared_writer(), "DENIED")?;
        root.sub("operations")?
            .mkdir(op)?
            .put("issuer.json", &canonical(&self.key))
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
        ensure(ops.sub(op)?.json("issuer.json")? == self.key, "DENIED")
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

fn entry(root: &Dir, path: &str, id: &str, h: &V, key: &V) -> Result<V> {
    validate_key(key)?;
    let origin = if h["access"] == "personal" {
        json!(gate_id()?)
    } else {
        authority(h).clone()
    };
    Ok(
        json!({"libraryId":id,"root":path,"rootId":root.identity()?,"gateId":origin,
        "key":key,"revoked":false}),
    )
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
    root.descend(&["profiles", v4(&h["ownerProfileId"])?, "books"], false)?;
    Ok(h)
}

fn library_header(root: &Dir, id: &str) -> Result<V> {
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
        keys.extend(["gateId", "rootId"]);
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
            ensure(h["gateId"] == gate_id()?, "DENIED")?;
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
    let mut v = json!({"schema":4,"protocol":"1.0","libraryId":h["libraryId"],
        "profileId":h["ownerProfileId"],"access":h["access"],"revision":root.revision()?,"rootId":root.identity()?});
    if h["access"] == "fallback" {
        for k in ["gateId", "handoffId", "rosterDigest"] {
            v[k] = h[k].clone();
        }
    }
    if let Some(g) = grant {
        for k in ["profileId", "grantId", "role", "fingerprint"] {
            v[k] = g["key"][k].clone();
        }
        v["active"] = json!(g["revoked"] == false && h["access"] == "gated");
    }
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
        let mut expected = entry(root, path, id, h, key)?;
        if row["revoked"] == true {
            expected["revoked"] = json!(true);
        }
        ensure(
            row == expected && seen.insert(string(&key["fingerprint"])?.to_owned()),
            "CONFLICT",
        )?;
        rows.push(row);
    }
    rows.sort_unstable_by_key(|g| g["key"]["grantId"].as_str().unwrap_or_default().to_owned());
    Ok(rows)
}

// A Full-access session can inspect existing devices without possessing their public keys.
// Never return local paths or grant records to a restricted connection.
fn page(root: &Dir, path: &str, id: &str, h: &V, args: &V) -> Result<V> {
    fields(args, &["cursor", "rosterDigest"])?;
    let all = if root.exists("grants")? {
        roster(root, path, id, h)?
    } else {
        Vec::new()
    };
    let mut rows = Vec::new();
    for item in all {
        let mut key = item["key"].clone();
        key["revoked"] = item["revoked"].clone();
        rows.push(key);
    }
    let full = V::Array(rows);
    let token = digest(&canonical(&full));
    let rows = full.as_array().ok_or(Fault("BAD_JSON"))?;
    let start = if let Some(cursor) = args.get("cursor") {
        ensure(args["rosterDigest"] == token, "STALE")?;
        v4(cursor)?;
        rows.iter()
            .position(|v| v["grantId"] == *cursor)
            .ok_or(Fault("STALE"))?
            + 1
    } else {
        fields(args, &[])?;
        0
    };
    let end = (start + 64).min(rows.len());
    let mut result = summary(root, h, None)?;
    result["entries"] = json!(&rows[start..end]);
    result["rosterDigest"] = json!(token);
    result["cursor"] = if end == rows.len() {
        V::Null
    } else {
        rows[end - 1]["grantId"].clone()
    };
    Ok(result)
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
                && g["key"]["role"] == "owner"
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
    ensure(root.sub("staging")?.entries()?.next().is_none(), "BUSY")?;
    let ops = root.sub("operations")?;
    for op in ops.entries()? {
        let op = op?;
        uuid(&json!(op))?;
        let journal = ops.sub(&op)?;
        // 3.1 admits only completed shared publications at handoff. A
        // filename by itself cannot prove that a write was acknowledged.
        let intent = journal.json("intent.json")?;
        let scope = &intent["scope"];
        validate_scope(scope)?;
        ensure(
            scope["action"] == "publish"
                && intent["libraryId"] == id
                && intent["operationId"] == op
                && number(&scope["expectedRevision"])? + 2 <= rev
                && journal.json("receipt.json")? == proof(scope, id, &op, "complete"),
            "INDETERMINATE",
        )?;
    }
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
    let _lock = root.lock(!matches!(cmd, "inspect" | "roster"))?;
    let mut h = inspect(&root, id)?;
    if matches!(
        cmd,
        "activate"
            | "grant"
            | "revoke"
            | "roster"
            | "enable links"
            | "recover"
            | "assign"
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
            matches!(cmd, "inspect" | "roster" | "reactivate" | "withdraw"),
            "DENIED",
        )?;
    }
    match cmd {
        "withdraw" | "reactivate" => return handoff::change(&root, path, id, &mut h, cmd, a),
        "init" => ensure(
            h["access"] == "personal"
                && h["ownerProfileId"] == a["profileId"]
                && root.revision()? == 0,
            "CONFLICT",
        )?,
        "inspect" => fields(a, &[])?,
        "enable links" | "recover" | "assign" => return enroll::admin(&root, path, id, &h, cmd, a),
        "roster" => return page(&root, path, id, &h, a),
        "activate" => activate(&root, path, id, &mut h, a)?,
        "grant" => {
            let grant = entry(&root, path, id, &h, a)?;
            ensure(
                a["role"] == "owner"
                    && a["profileId"] == h["ownerProfileId"]
                    && root.revision()? % 2 == 0,
                "DENIED",
            )?;
            let grants = root.dir("grants")?;
            let existing = roster(&root, path, id, &h)?;
            for old in existing {
                if old == grant {
                    return summary(&root, &h, Some(&grant));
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
            let grants = root.sub("grants")?;
            let file = filename(a)?;
            let mut row = grants.json(&file)?;
            let key = &row["key"];
            let expected = entry(&root, path, id, &h, key)?;
            ensure(
                bound(&h, key)
                    && key["grantId"] == a["grantId"]
                    && key["fingerprint"] == a["fingerprint"],
                "DENIED",
            )?;
            if row["revoked"] != true {
                ensure(row == expected, "CONFLICT")?;
                row["revoked"] = json!(true);
                grants.replace_grant(v4(&a["grantId"])?, &canonical(&row))?;
            }
            enroll::revoked(&root, path, id, &h, &row["key"])?;
            return summary(&root, &h, Some(&row));
        }
        _ => return Err(Fault("DENIED")),
    }
    summary(&root, &h, None)
}
