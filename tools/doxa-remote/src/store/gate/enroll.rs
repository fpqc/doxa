//! Same-user links. Always lock the library before the dedicated account key file.
use super::*;
const TTL: u64 = 600_000;
const HOUR: u64 = 3_600_000;
const LIMIT: usize = 5;

fn key(profile: &V, grant: &V, blob: &V) -> Result<V> {
    let fp = managed::fingerprint(string(blob)?)?;
    let k = json!({"profileId":profile,"grantId":grant,"fingerprint":fp});
    validate_key(&k)?;
    Ok(k)
}

pub(super) fn label(v: &V) -> Result<&str> {
    let s = string(v)?;
    ensure(
        s.len() <= 64 && !s.trim().is_empty() && !s.chars().any(char::is_control),
        "BAD_JSON",
    )?;
    Ok(s)
}

fn candidate(profile: &V, args: &V) -> Result<V> {
    Ok(
        json!({"key":key(profile,&args["grantId"],&args["publicKey"])?,
 "publicKey":args["publicKey"],"label":label(&args["label"])?}),
    )
}

fn collision(a: &V, b: &V) -> bool {
    a["grantId"] == b["grantId"] || a["fingerprint"] == b["fingerprint"]
}

fn active(rows: &[V], key: &V) -> bool {
    rows.iter()
        .any(|r| r["key"] == *key && r["revoked"] == false)
}

fn devices(rows: &[V], profile: &V) -> usize {
    rows.iter()
        .filter(|r| r["revoked"] == false && r["key"]["profileId"] == *profile)
        .count()
}

fn eligible(root: &Dir, h: &V, r: &V) -> Result<bool> {
    let u = user(root, h, &r["profileId"])?;
    Ok(u["status"] == "active"
        && u["role"] != "guest"
        && u["role"] == r["role"]
        && u["accessRevision"] == r["accessRevision"])
}

fn in_progress(r: &V) -> bool {
    matches!(r["state"].as_str(), Some("issued" | "pending" | "approved"))
}

fn check_binding(r: &V, h: &V, path: &str, name: &str) -> Result<()> {
    ensure(
        r["schema"] == 4
            && r["libraryId"] == h["libraryId"]
            && r["rootId"] == h["rootId"]
            && r["root"] == path
            && &r["gateId"] == authority(h)
            && name == format!("{}.json", v4(&r["invitationId"])?),
        "CONFLICT",
    )?;
    let state = string(&r["state"])?;
    ensure(
        matches!(
            state,
            "issued" | "pending" | "approved" | "confirmed" | "disputed" | "cancelled" | "expired"
        ),
        "CONFLICT",
    )?;
    let created = number(&r["createdAtMillis"])?;
    if r["issuer"] == "admin" {
        ensure(
            (matches!(state, "approved" | "confirmed")
                || (state == "cancelled" && r.get("expectedAccessRevision").is_some()))
                && r["candidate"]["key"]["grantId"] == r["invitationId"],
            "CONFLICT",
        )?;
    } else {
        validate_key(&r["issuer"])?;
        ensure(
            r["issuer"]["profileId"] == r["profileId"]
                && users::valid_role(&r["role"])
                && number(&r["accessRevision"])? > 0
                && r["isOwner"] == (r["profileId"] == h["ownerProfileId"])
                && Some(number(&r["expiresAtMillis"])?) == created.checked_add(TTL)
                && r["temporary"] == key(&r["profileId"], &r["invitationId"], &r["temporaryKey"])?,
            "CONFLICT",
        )?;
    }
    if !r["candidate"].is_null() || matches!(state, "pending" | "approved" | "confirmed") {
        let c = &r["candidate"];
        label(&c["label"])?;
        let expected = key(&r["profileId"], &c["key"]["grantId"], &c["publicKey"])?;
        if r["issuer"] == "admin" && r.get("createProfile").is_some() {
            ensure(
                r["createProfile"] == true
                    && r["profileId"] != h["ownerProfileId"]
                    && users::valid_role(&r["role"]),
                "CONFLICT",
            )?;
            label(&r["displayName"])?;
        }
        ensure(bound(h, &expected) && c["key"] == expected, "CONFLICT")?;
    }
    Ok(())
}

fn save(links: &Dir, r: &mut V, state: &str) -> Result<()> {
    let id = v4(&r["invitationId"])?.to_owned();
    r["state"] = json!(state);
    r["updatedAtMillis"] = json!(now()?);
    links.replace_link(&id, &canonical(r))
}

fn result(r: &V) -> Result<V> {
    let mut response = json!({
        "libraryId":r["libraryId"],"rootId":r["rootId"],"profileId":r["profileId"],
        "role":r["role"],"isOwner":r["isOwner"],"accessRevision":r["accessRevision"],"accessModel":MODEL,"issuerId":r["issuer"]["grantId"],"invitationId":r["invitationId"],
        "expiresAtMillis":r["expiresAtMillis"],"temporaryFingerprint":r["temporary"]["fingerprint"],
        "state":r["state"]
    });
    if let Some(candidate) = r.get("candidate") {
        response["grantId"] = candidate["key"]["grantId"].clone();
        response["fingerprint"] = candidate["key"]["fingerprint"].clone();
        response["label"] = candidate["label"].clone();
    }
    Ok(response)
}

struct Links<'a> {
    root: &'a Dir,
    path: &'a str,
    id: &'a str,
    h: &'a V,
    dir: Dir,
    keys: managed::Managed,
    grants: Vec<V>,
    receipts: Vec<V>,
}

impl<'a> Links<'a> {
    fn open(root: &'a Dir, path: &'a str, id: &'a str, h: &'a V, provision: bool) -> Result<Self> {
        ensure(h["access"] == "gated", "DENIED")?;
        let keys = managed::open(root, path, id, provision)?;
        let dir = if provision {
            root.dir("links")?
        } else {
            root.sub("links")?
        };
        let grants = roster(root, path, id, h)?;
        let mut receipts = Vec::new();
        for name in dir.entries()? {
            let name = name?;
            if name.starts_with(".pending-") {
                continue;
            }
            let r = dir.json(&name)?;
            check_binding(&r, h, path, &name)?;
            receipts.push(r);
        }
        let mut links = Self {
            root,
            path,
            id,
            h,
            keys,
            dir,
            grants,
            receipts,
        };
        links.maintain()?;
        Ok(links)
    }

    // A durable non-issued state always denies redemption, even if sshd retained the old line.
    fn maintain(&mut self) -> Result<()> {
        let time = now()?;
        for r in &mut self.receipts {
            // Revocation can follow publication before its receipt is finalized.
            // The exact validated roster row proves historical publication only.
            if r["state"] == "approved"
                && self
                    .grants
                    .iter()
                    .any(|row| row["revoked"] == true && row["key"] == r["candidate"]["key"])
            {
                save(&self.dir, r, "confirmed")?;
            }
            if r["issuer"] == "admin" {
                // Recovery for a reader is conditional on the reviewed user revision.
                // A durable grant proves publication even if its receipt was lost.
                if r["state"] == "approved" && r.get("expectedAccessRevision").is_some() {
                    let u = user(self.root, self.h, &r["profileId"])?;
                    if active(&self.grants, &r["candidate"]["key"]) {
                        save(&self.dir, r, "confirmed")?;
                    } else if u["status"] != "active"
                        || u["accessRevision"] != r["expectedAccessRevision"]
                    {
                        save(&self.dir, r, "cancelled")?;
                    }
                }
                continue;
            }
            if in_progress(r) {
                if r["state"] == "approved" && active(&self.grants, &r["candidate"]["key"]) {
                    save(&self.dir, r, "confirmed")?;
                } else if !active(&self.grants, &r["issuer"]) || !eligible(self.root, self.h, r)? {
                    save(&self.dir, r, "cancelled")?;
                } else if time >= number(&r["expiresAtMillis"])?
                    || time < number(&r["createdAtMillis"])?
                {
                    save(&self.dir, r, "expired")?;
                }
            }
            if r["state"] != "issued" {
                self.keys
                    .remove(&r["temporary"], string(&r["temporaryKey"])?, true)?;
            }
        }
        Ok(())
    }

    fn available(&self, key: &V, except: Option<&V>) -> Result<()> {
        ensure(
            !self.grants.iter().any(|r| collision(&r["key"], key)),
            "CONFLICT",
        )?;
        for r in &self.receipts {
            if r["issuer"] != "admin" {
                ensure(!collision(&r["temporary"], key), "CONFLICT")?;
            }
            if Some(&r["invitationId"]) != except && in_progress(r) && !r["candidate"].is_null() {
                ensure(!collision(&r["candidate"]["key"], key), "CONFLICT")?;
            }
        }
        Ok(())
    }

    fn find(&self, id: &V) -> Option<V> {
        self.receipts
            .iter()
            .find(|r| r["invitationId"] == *id)
            .cloned()
    }

    fn create(&self, mut r: V) -> Result<V> {
        r["libraryId"] = json!(self.id);
        r["root"] = json!(self.path);
        r["gateId"] = authority(self.h).clone();
        r["rootId"] = self.h["rootId"].clone();
        r["profileId"] = if r["issuer"] == "admin" {
            r["candidate"]["key"]["profileId"].clone()
        } else {
            r["issuer"]["profileId"].clone()
        };
        r["schema"] = json!(4);
        r["updatedAtMillis"] = r["createdAtMillis"].clone();
        let name = format!("{}.json", v4(&r["invitationId"])?);
        check_binding(&r, self.h, self.path, &name)?;
        self.dir.put(&name, &canonical(&r))?;
        Ok(r)
    }

    fn invite(&self, actor: &V, a: &V) -> Result<V> {
        fields(a, &["invitationId", "approved", "publicKey"])?;
        ensure(a["approved"] == true, "DENIED")?;
        let id = &a["invitationId"];
        let u = user(self.root, self.h, &actor["profileId"])?;
        ensure(u["status"] == "active" && u["role"] != "guest", "DENIED")?;
        let temp = key(&actor["profileId"], id, &a["publicKey"])?;
        let blob = string(&a["publicKey"])?;
        let r = if let Some(old) = self.find(id) {
            ensure(
                old["issuer"] == *actor && old["temporary"] == temp && old["state"] == "issued",
                "CONFLICT",
            )?;
            old
        } else {
            let time = now()?;
            let mut starts = 0;
            for prior in &self.receipts {
                if prior["issuer"] == "admin" || prior["profileId"] != actor["profileId"] {
                    continue;
                }
                ensure(!in_progress(prior) || prior["issuer"] != *actor, "BUSY")?;
                if number(&prior["createdAtMillis"])? + HOUR > time {
                    starts += 1;
                }
            }
            ensure(
                starts < LIMIT && devices(&self.grants, &actor["profileId"]) < LIMIT,
                "LIMIT",
            )?;
            self.available(&temp, None)?;
            ensure(!self.keys.contains(&temp, blob, true)?, "CONFLICT")?;
            self.create(json!({"invitationId":id,"issuer":actor,"state":"issued","accessRevision":u["accessRevision"],"role":u["role"],"isOwner":u["profileId"]==self.h["ownerProfileId"],
                "temporary":temp,"temporaryKey":blob,"createdAtMillis":time,"expiresAtMillis":time+TTL}))?
        };
        point("link-intent")?;
        self.keys.add(&temp, blob, true)?;
        point("link-temporary")?;
        result(&r)
    }

    fn enroll(&self, actor: &V, a: &V, mut r: V) -> Result<V> {
        ensure(r["temporary"] == *actor && r["issuer"] != "admin", "DENIED")?;
        let blob = string(&r["temporaryKey"])?.to_owned();
        if r["state"] != "issued" {
            // Even an already-authenticated second channel cannot submit twice.
            if r["state"] == "pending" {
                save(&self.dir, &mut r, "disputed")?;
            }
            return Err(Fault("DENIED"));
        }
        ensure(
            eligible(self.root, self.h, &r)?
                && active(&self.grants, &r["issuer"])
                && self.keys.contains(actor, &blob, true)?,
            "DENIED",
        )?;
        let claim = (|| {
            fields(a, &["invitationId", "grantId", "publicKey", "label"])?;
            let c = candidate(&actor["profileId"], a)?;
            self.available(&c["key"], None)?;
            ensure(devices(&self.grants, &r["profileId"]) < LIMIT, "LIMIT")?;
            ensure(
                !self
                    .keys
                    .contains(&c["key"], string(&c["publicKey"])?, false)?,
                "CONFLICT",
            )?;
            Ok(c)
        })();
        match claim {
            Ok(c) => {
                r["candidate"] = c;
                save(&self.dir, &mut r, "pending")?;
            }
            Err(e) => {
                save(&self.dir, &mut r, "disputed")?;
                self.keys.remove(actor, &blob, true)?;
                return Err(e);
            }
        }
        point("link-consumed")?;
        self.keys.remove(actor, &blob, true)?;
        point("link-cleaned")?;
        result(&r)
    }

    // The receipt records explicit approval before the permanent SSH line.
    // Only the final roster publication gives that line any library access.
    fn publish(&self, r: &mut V) -> Result<V> {
        let k = r["candidate"]["key"].clone();
        let issuer = if r["issuer"] == "admin" {
            json!("admin")
        } else {
            r["issuer"]["grantId"].clone()
        };
        let row = entry(
            self.root,
            self.path,
            self.id,
            self.h,
            &k,
            &r["candidate"]["label"],
            &issuer,
            number(&r["createdAtMillis"])?,
        )?;
        let blob = string(&r["candidate"]["publicKey"])?.to_owned();
        if active(&self.grants, &k) {
            ensure(
                matches!(r["state"].as_str(), Some("confirmed" | "approved"))
                    && self.keys.contains(&k, &blob, false)?,
                "CONFLICT",
            )?;
        } else {
            ensure(
                matches!(r["state"].as_str(), Some("pending" | "approved")),
                "DENIED",
            )?;
            self.available(&k, Some(&r["invitationId"]))?;
            if r["issuer"] != "admin" {
                ensure(devices(&self.grants, &r["profileId"]) < LIMIT, "LIMIT")?;
                ensure(
                    eligible(self.root, self.h, r)?
                        && active(&self.grants, &r["issuer"])
                        && now()? < number(&r["expiresAtMillis"])?,
                    "DENIED",
                )?;
            }
            if r["state"] == "pending" {
                ensure(!self.keys.contains(&k, &blob, false)?, "CONFLICT")?;
                save(&self.dir, r, "approved")?;
            }
            point("link-approved")?;
            self.keys.add(&k, &blob, false)?;
            point("link-key")?;
            if r["issuer"] != "admin" {
                ensure(
                    eligible(self.root, self.h, r)? && now()? < number(&r["expiresAtMillis"])?,
                    "DENIED",
                )?;
            }
            self.root
                .sub("grants")?
                .put(&filename(&k)?, &canonical(&row))?;
            point("link-grant")?;
        }
        if r["createProfile"] == true {
            users::activate(self.root, self.h, &r["profileId"])?;
        }
        if r["state"] != "confirmed" {
            save(&self.dir, r, "confirmed")?;
        }
        point("link-final")?;
        Ok(row)
    }

    fn provision(&self, a: &V, assign: bool) -> Result<V> {
        let mut names = vec![
            "grantId",
            "publicKey",
            "profileId",
            "label",
            "fingerprint",
            "confirmed",
        ];
        if assign {
            names.extend(["role", "createProfile", "displayName"]);
        } else if a["profileId"] != self.h["ownerProfileId"] {
            names.push("expectedAccessRevision");
        }
        fields(a, &names)?;
        let c = candidate(&a["profileId"], a)?;
        let profile = v4(&a["profileId"])?;
        ensure(bound(self.h, &c["key"]), "DENIED")?;
        let profiles = self.root.sub("profiles")?;
        let known = self.root.sub("users")?.exists(&format!("{profile}.json"))?;
        if assign {
            ensure(
                a["createProfile"] == true
                    && users::valid_role(&a["role"])
                    && a["profileId"] != self.h["ownerProfileId"],
                "DENIED",
            )?;
            label(&a["displayName"])?;
        } else {
            let u = user(self.root, self.h, &a["profileId"])?;
            ensure(u["status"] == "active", "DENIED")?;
            if a["profileId"] != self.h["ownerProfileId"] {
                ensure(a["expectedAccessRevision"] == u["accessRevision"], "STALE")?;
            }
            if u["role"] != "guest" {
                profiles.descend(&[profile, "books"], false)?;
            }
        }
        ensure(
            a["confirmed"] == true && c["key"]["fingerprint"] == a["fingerprint"],
            "DENIED",
        )?;
        let mut receipt = if let Some(old) = self.find(&a["grantId"]) {
            ensure(
                old["issuer"] == "admin"
                    && old["candidate"] == c
                    && old.get("expectedAccessRevision") == a.get("expectedAccessRevision")
                    && old.get("createProfile") == a.get("createProfile")
                    && old["role"] == a["role"]
                    && old["displayName"] == a["displayName"],
                "CONFLICT",
            )?;
            old
        } else {
            self.available(&c["key"], None)?;
            ensure(
                !self
                    .keys
                    .contains(&c["key"], string(&c["publicKey"])?, false)?,
                "CONFLICT",
            )?;
            if assign {
                ensure(
                    !known
                        && !profiles.exists(profile)?
                        && !self.receipts.iter().any(|r| r["profileId"] == profile),
                    "CONFLICT",
                )?;
            }
            let mut r = json!({"invitationId":a["grantId"],"state":"approved",
                "issuer":"admin","candidate":c,"createdAtMillis":now()?});
            if assign {
                r["createProfile"] = json!(true);
                r["role"] = a["role"].clone();
                r["displayName"] = a["displayName"].clone();
            } else if let Some(revision) = a.get("expectedAccessRevision") {
                r["expectedAccessRevision"] = revision.clone();
            }
            self.create(r)?
        };
        // Resume only the exact approved creation. Never reinitialize a
        // previously visible profile, including one with only revoked keys.
        if assign {
            point("assign-approved")?;
            users::prepare(
                self.root,
                self.h,
                &receipt,
                self.grants.iter().any(|g| g["key"] == c["key"]),
            )?;
            point("assign-profile")?;
        }
        let grant = self.publish(&mut receipt)?;
        summary(self.root, self.h, Some(&grant))
    }
}

pub(super) fn run(g: &Grant, q: &V) -> Result<V> {
    fields(
        q,
        &[
            "command",
            "protocol",
            "requestId",
            "libraryId",
            "root",
            "args",
        ],
    )?;
    let root = Dir::root(g.path())?;
    let id = uuid(&q["libraryId"])?;
    let _lock = root.lock(true)?;
    let h = library_header(&root, id)?;
    let a = &q["args"];
    let cmd = string(&q["command"])?;
    ensure(h["access"] == "gated", "DENIED")?;
    if !g.invitation {
        g.authorize(&root, id)?;
        ensure(g.personal(), "DENIED")?;
    }
    let invitation = &a["invitationId"];
    v4(invitation)?;
    ensure(!g.invitation || g.key["grantId"] == *invitation, "DENIED")?;
    let links = Links::open(&root, g.path(), id, &h, false)?;
    if g.invitation {
        let r = links.find(invitation).ok_or(Fault("DENIED"))?;
        return links.enroll(&g.key, a, r);
    }
    if cmd == "invite" {
        return links.invite(&g.key, a);
    }
    let mut r = links.find(invitation).ok_or(Fault("DENIED"))?;
    ensure(r["issuer"] == g.key, "DENIED")?;
    match cmd {
        "invitation" => {
            fields(a, &["invitationId"])?;
            // Finish an interrupted, already approved publication under the same grant.
            if r["state"] == "approved" {
                links.publish(&mut r)?;
            }
        }
        "confirm" => {
            fields(a, &["invitationId", "grantId", "fingerprint", "confirmed"])?;
            ensure(
                a["confirmed"] == true && !r["candidate"].is_null(),
                "DENIED",
            )?;
            if r["candidate"]["key"]["grantId"] != a["grantId"]
                || r["candidate"]["key"]["fingerprint"] != a["fingerprint"]
            {
                if r["state"] == "pending" {
                    save(&links.dir, &mut r, "disputed")?;
                }
                return Err(Fault("CONFLICT"));
            }
            links.publish(&mut r)?;
        }
        "cancel" => {
            fields(a, &["invitationId"])?;
            ensure(
                !matches!(r["state"].as_str(), Some("confirmed" | "approved")),
                "CONFLICT",
            )?;
            if in_progress(&r) {
                save(&links.dir, &mut r, "cancelled")?;
            }
            links
                .keys
                .remove(&r["temporary"], string(&r["temporaryKey"])?, true)?;
        }
        _ => return Err(Fault("DENIED")),
    }
    result(&r)
}

pub(super) fn admin(root: &Dir, path: &str, id: &str, h: &V, cmd: &str, a: &V) -> Result<V> {
    ensure(
        h["access"] == "gated" && (cmd != "enable links" || a["profileId"] == h["ownerProfileId"]),
        "DENIED",
    )?;
    if cmd == "assign" {
        ensure(root.revision()? % 2 == 0, "BUSY")?;
    }
    if cmd == "enable links" {
        fields(a, &["profileId", "exclusive"])?;
        ensure(a["exclusive"] == true, "DENIED")?;
        Links::open(root, path, id, h, true)?;
        return summary(root, h, None);
    }
    Links::open(root, path, id, h, false)?.provision(a, cmd == "assign")
}

pub(super) fn revoked(root: &Dir, path: &str, id: &str, h: &V, k: &V) -> Result<()> {
    if !root.exists("links")? {
        return Ok(());
    }
    // Roster denial already took effect. Retrying a revoke retries exact-line cleanup.
    let links = Links::open(root, path, id, h, false)?;
    for r in &links.receipts {
        if r["candidate"]["key"] == *k
            && matches!(r["state"].as_str(), Some("confirmed" | "approved"))
        {
            links
                .keys
                .remove(k, string(&r["candidate"]["publicKey"])?, false)?;
        }
    }
    Ok(())
}

// Read-only handoff preflight. Do not change an invitation or credential
// as a side effect of verifying the handoff.
pub(super) fn history(root: &Dir, path: &str, id: &str, h: &V) -> Result<V> {
    if !root.exists("links")? {
        return Ok(json!(digest(b"null")));
    }
    let keys = managed::open(root, path, id, false)?;
    let links = root.sub("links")?;
    let mut receipts = std::collections::BTreeMap::new();
    for name in links.entries()? {
        let name = name?;
        ensure(!name.starts_with(".pending-"), "INDETERMINATE")?;
        let r = links.json(&name)?;
        check_binding(&r, h, path, &name)?;
        ensure(!in_progress(&r), "BUSY")?;
        if r["state"] == "confirmed" {
            let k = &r["candidate"]["key"];
            let row = root.sub("grants")?.json(&filename(k)?)?;
            ensure(
                row["key"] == *k
                    && keys.contains(k, string(&r["candidate"]["publicKey"])?, false)?
                        == (row["revoked"] == false
                            && user(root, h, &k["profileId"])?["status"] == "active"),
                "CONFLICT",
            )?;
        }
        receipts.insert(name, digest(&canonical(&r)));
    }
    Ok(json!(digest(&canonical(&json!([
        receipts,
        digest(keys.body()?.as_bytes())
    ])))))
}
