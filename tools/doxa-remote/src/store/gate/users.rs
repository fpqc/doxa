//! User records are the sole source of restricted permissions. All mutations
//! run under the same publication lock as grants, journals and handoffs.
use super::*;
use std::collections::BTreeMap;

pub(super) fn valid_role(role: &V) -> bool {
    matches!(role.as_str(), Some("guest" | "friend" | "manager"))
}

fn name(profile: &V) -> Result<String> {
    Ok(format!("{}.json", v4(profile)?))
}

pub(super) fn user(root: &Dir, h: &V, profile: &V) -> Result<V> {
    let u = root.sub("users")?.json(&name(profile)?)?;
    fields(
        &u,
        &[
            "libraryId",
            "profileId",
            "displayName",
            "role",
            "status",
            "accessRevision",
        ],
    )?;
    enroll::label(&u["displayName"])?;
    ensure(
        u["libraryId"] == h["libraryId"]
            && profile != &h["libraryId"]
            && u["profileId"] == *profile
            && valid_role(&u["role"])
            && number(&u["accessRevision"])? > 0
            && matches!(u["status"].as_str(), Some("active" | "pending" | "revoked"))
            && (profile != &h["ownerProfileId"]
                || (u["role"] == "manager" && u["status"] == "active")),
        "DENIED",
    )?;
    Ok(u)
}

pub(super) fn ensure_owner(root: &Dir, h: &V) -> Result<()> {
    let profile = &h["ownerProfileId"];
    let file = name(profile)?;
    if h["access"] == "personal" {
        let dir = root.dir("users")?;
        if !dir.exists(&file)? {
            dir.put(
                &file,
                &canonical(&json!({"libraryId":h["libraryId"],"profileId":profile,
               "displayName":"Owner","role":"manager","status":"active","accessRevision":1})),
            )?;
        }
    }
    user(root, h, profile)?;
    Ok(())
}

// The admin receipt reserves the UUID before the pending user can appear.
// A missing record after a completed assignment is damage, never an invitation to recreate it.
pub(super) fn prepare(root: &Dir, h: &V, r: &V, granted: bool) -> Result<()> {
    let p = &r["profileId"];
    let file = name(p)?;
    let dir = root.sub("users")?;
    let pending = json!({"libraryId":h["libraryId"],"profileId":p,"displayName":r["displayName"],
        "role":r["role"],"status":"pending","accessRevision":1});
    if !dir.exists(&file)? {
        ensure(!granted && r["state"] == "approved", "CONFLICT")?;
        dir.put(&file, &canonical(&pending))?;
        point("assign-user")?;
    }
    let u = user(root, h, p)?;
    ensure(
        u["accessRevision"] == 1 && u["role"] == r["role"] && u["displayName"] == r["displayName"],
        "STALE",
    )?;
    if u["status"] == "active" {
        return ensure(granted, "CONFLICT");
    }
    ensure(u == pending && r["state"] == "approved", "DENIED")?;
    if u["role"] != "guest" {
        root.sub("profiles")?.dir(v4(p)?)?.dir("books")?;
    }
    Ok(())
}

pub(super) fn activate(root: &Dir, h: &V, p: &V) -> Result<()> {
    let mut u = user(root, h, p)?;
    if u["status"] == "pending" {
        u["status"] = json!("active");
        root.sub("users")?.replace_user(v4(p)?, &canonical(&u))?;
        point("assign-active")?;
    }
    Ok(())
}

pub(super) fn page(root: &Dir, path: &str, id: &str, h: &V, a: &V) -> Result<V> {
    roster_page(root, path, id, h, a, false, None)
}

pub(super) fn roster_page(
    root: &Dir,
    path: &str,
    id: &str,
    h: &V,
    a: &V,
    users: bool,
    own: Option<&Grant>,
) -> Result<V> {
    fields(a, &["cursor", "rosterDigest"])?;
    let mut all = BTreeMap::new();
    if root.exists("users")? {
        for f in root.sub("users")?.entries()? {
            let f = f?;
            if f.starts_with(".pending-") || f == "changes" {
                continue;
            }
            let p = f.strip_suffix(".json").ok_or(Fault("CONFLICT"))?;
            if own.is_some_and(|g| g.key["profileId"] != p) {
                continue;
            }
            let mut u = user(root, h, &json!(p))?;
            u["isOwner"] = json!(h["ownerProfileId"] == p);
            u["deviceCount"] = json!(0);
            u.as_object_mut().unwrap().remove("libraryId");
            all.insert(p.to_owned(), u);
        }
        ensure(
            all.contains_key(string(
                own.map(|g| &g.key["profileId"])
                    .unwrap_or(&h["ownerProfileId"]),
            )?),
            "DENIED",
        )?;
    }
    let mut devices = vec![];
    if root.exists("grants")? {
        for row in roster(root, path, id, h)? {
            let mut k = row["key"].clone();
            if own.is_some_and(|g| g.key["profileId"] != k["profileId"]) {
                continue;
            }
            let u = all
                .get_mut(string(&k["profileId"])?)
                .ok_or(Fault("DENIED"))?;
            k["revoked"] = json!(row["revoked"] == true || u["status"] != "active");
            if k["revoked"] == false {
                u["deviceCount"] = json!(number(&u["deviceCount"])? + 1);
            }
            for field in ["role", "accessRevision", "isOwner"] {
                k[field] = u[field].clone();
            }
            for field in ["label", "issuer", "enrolledAtMillis"] {
                k[field] = row[field].clone();
            }
            devices.push(k);
        }
    }
    let people = all.into_values().collect::<Vec<_>>();
    let token = if own.is_some() {
        digest(&canonical(&json!(devices)))
    } else {
        digest(&canonical(&json!({"users":people,"devices":devices})))
    };
    let (rows, key) = if users {
        (people, "profileId")
    } else {
        (devices, "grantId")
    };
    let start = if let Some(cursor) = a.get("cursor") {
        ensure(a["rosterDigest"] == token, "STALE")?;
        v4(cursor)?;
        rows.iter()
            .position(|v| v[key] == *cursor)
            .ok_or(Fault("STALE"))?
            + 1
    } else {
        fields(a, &[])?;
        0
    };
    let end = (start + 64).min(rows.len());
    let mut result = if let Some(g) = own {
        g.authorize(root, id)?
    } else {
        summary(root, h, None)?
    };
    result["entries"] = json!(&rows[start..end]);
    result["rosterDigest"] = json!(token);
    result["cursor"] = if end == rows.len() {
        V::Null
    } else {
        rows[end - 1][key].clone()
    };
    Ok(result)
}

pub(super) fn revoke(
    root: &Dir,
    path: &str,
    id: &str,
    h: &V,
    a: &V,
    actor: Option<&Grant>,
) -> Result<V> {
    let grants = root.sub("grants")?;
    let mut row = grants.json(&filename(a)?)?;
    check_row(root, path, id, h, &row)?;
    let k = &row["key"];
    ensure(
        k["grantId"] == a["grantId"] && k["fingerprint"] == a["fingerprint"],
        "DENIED",
    )?;
    if let Some(g) = actor {
        ensure(
            g.personal() && k["profileId"] == g.key["profileId"] && *k != g.key,
            "DENIED",
        )?;
    }
    if row["revoked"] != true {
        row["revoked"] = json!(true);
        grants.replace_grant(v4(&a["grantId"])?, &canonical(&row))?;
        point("device-revoked")?;
    }
    enroll::revoked(root, path, id, h, &row["key"])?;
    Ok(row)
}

pub(super) fn devices(g: &Grant, q: &V) -> Result<V> {
    fields(
        q,
        &[
            "protocol",
            "requestId",
            "root",
            "command",
            "libraryId",
            "args",
        ],
    )?;
    let root = Dir::root(g.path())?;
    let id = uuid(&q["libraryId"])?;
    let edit = q["command"] == "revoke device";
    let _lock = root.lock(edit)?;
    let auth = g.authorize(&root, id)?;
    ensure(g.personal(), "DENIED")?;
    let h = library_header(&root, id)?;
    let a = &q["args"];
    if edit {
        fields(a, &["grantId", "fingerprint", "confirmed"])?;
        ensure(a["confirmed"] == true, "DENIED")?;
        revoke(&root, g.path(), id, &h, a, Some(g))?;
        Ok(auth)
    } else {
        roster_page(&root, g.path(), id, &h, a, false, Some(g))
    }
}

// Preserve the original intent while atomically recording completion. A lost response
// can be retried without ever rolling back a newer permission.
fn journal(dir: &Dir, retry: Option<(&str, &V)>) -> Result<V> {
    let mut changes = BTreeMap::new();
    for f in dir.entries()? {
        let f = f?;
        if f.starts_with(".pending-") {
            continue;
        }
        let op = f.strip_suffix(".json").ok_or(Fault("CONFLICT"))?;
        let tx = dir.json(&f)?;
        ensure(v4(&tx["args"]["operationId"])? == op, "CONFLICT")?;
        if tx["complete"] != true {
            let pending = v4(&tx["args"]["profileId"])?;
            ensure(
                retry.is_some_and(|(allowed, profile)| allowed == op || profile != pending),
                "INDETERMINATE",
            )?;
        }
        changes.insert(f, digest(&canonical(&tx)));
    }
    Ok(json!(changes))
}
pub(super) fn history(root: &Dir) -> Result<V> {
    let dir = root.sub("users")?;
    if dir.exists("changes")? {
        journal(&dir.sub("changes")?, None)
    } else {
        Ok(json!({}))
    }
}

pub(super) fn change(root: &Dir, path: &str, id: &str, h: &V, cmd: &str, a: &V) -> Result<V> {
    let revoke = cmd == "revoke user";
    let mut names = vec![
        "operationId",
        "profileId",
        "expectedAccessRevision",
        "confirmed",
    ];
    if !revoke {
        names.push("role");
        ensure(valid_role(&a["role"]), "DENIED")?;
    }
    fields(a, &names)?;
    let op = v4(&a["operationId"])?;
    let p = &a["profileId"];
    ensure(
        h["access"] == "gated" && p != &h["ownerProfileId"] && a["confirmed"] == true,
        "DENIED",
    )?;
    let current = user(root, h, p)?;
    let dir = root.sub("users")?;
    let log = dir.dir("changes")?;
    let file = format!("{op}.json");
    let mut tx = if log.exists(&file)? {
        let t = log.json(&file)?;
        ensure(
            t["libraryId"] == id && t["command"] == cmd && t["args"] == *a,
            "CONFLICT",
        )?;
        if t["complete"] == true {
            return summary(root, h, None);
        }
        t
    } else {
        ensure(
            current["status"] == "active"
                && a["expectedAccessRevision"] == current["accessRevision"],
            "STALE",
        )?;
        json!({"command":cmd,"args":a,"libraryId":id,"before":current,"complete":false})
    };
    journal(&log, Some((op, p)))?;
    let before = &tx["before"];
    ensure(
        before["status"] == "active"
            && before["profileId"] == *p
            && before["libraryId"] == id
            && before["accessRevision"] == a["expectedAccessRevision"],
        "CONFLICT",
    )?;
    let mut next = before.clone();
    next["accessRevision"] = json!(
        number(&a["expectedAccessRevision"])?
            .checked_add(1)
            .ok_or(Fault("LIMIT"))?
    );
    if revoke {
        next["status"] = json!("revoked");
    } else {
        ensure(before["role"] != a["role"], "CONFLICT")?;
        next["role"] = a["role"].clone();
    }
    if !log.exists(&file)? {
        log.put(&file, &canonical(&tx))?;
    }
    point("permission-intent")?;
    if current == *before {
        if !revoke && before["role"] == "guest" {
            root.sub("profiles")?.dir(v4(p)?)?.dir("books")?;
        }
        dir.replace_user(v4(p)?, &canonical(&next))?;
    } else {
        ensure(current == next, "STALE")?;
        dir.sync()?;
    }
    point("permission-published")?;
    if revoke {
        for row in roster(root, path, id, h)? {
            if row["key"]["profileId"] == *p {
                enroll::revoked(root, path, id, h, &row["key"])?;
            }
        }
    }
    tx["complete"] = json!(true);
    log.replace_user(op, &canonical(&tx))?;
    point("permission-receipt")?;
    summary(root, h, None)
}
