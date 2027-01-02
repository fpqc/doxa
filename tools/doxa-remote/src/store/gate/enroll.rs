//! Same-user and owner-sponsored reader links. Always lock the library before the dedicated account key file.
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

// Direct admin recovery/assignment receipts have no invitation key.
fn ticket(r: &V) -> bool {
    r["issuer"] != "admin" || r["autoConfirm"] == true
}

fn eligible(root: &Dir, h: &V, grants: &[V], r: &V) -> Result<bool> {
    let sponsor = r["issuer"] == "admin";
    if !sponsor && !active(grants, &r["issuer"]) {
        return Ok(false);
    }
    if sponsor && r["createProfile"] == true {
        let p = v4(&r["profileId"])?;
        if !root.sub("users")?.exists(&format!("{p}.json"))? {
            return Ok(!root.sub("profiles")?.exists(p)?
                && !grants.iter().any(|g| g["key"]["profileId"] == *p));
        }
        // Only this receipt can reserve the UUID. A crash can leave the user pending.
        let u = user(root, h, &r["profileId"])?;
        return Ok(r["state"] == "approved"
            && u["status"] == "pending"
            && u["displayName"] == r["displayName"]
            && u["role"] == r["role"]
            && u["accessRevision"] == r["accessRevision"]);
    }
    let u = user(root, h, &r["profileId"])?;
    Ok(u["status"] == "active"
        && (if sponsor {
            u["displayName"] == r["displayName"]
        } else {
            u["role"] != "guest"
        })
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
    ensure(
        r.get("autoConfirm").is_none() || (r["autoConfirm"] == true && state != "pending"),
        "CONFLICT",
    )?;
    if !ticket(r) {
        ensure(
            (matches!(state, "approved" | "confirmed")
                || (state == "cancelled" && r.get("expectedAccessRevision").is_some()))
                && r["candidate"]["key"]["grantId"] == r["invitationId"],
            "CONFLICT",
        )?;
    } else {
        if r["issuer"] == "admin" {
            label(&r["displayName"])?;
            ensure(
                r["profileId"] != h["ownerProfileId"]
                    && r["createProfile"].is_boolean()
                    && (r["createProfile"] != true || r["accessRevision"] == 1),
                "CONFLICT",
            )?;
        } else {
            validate_key(&r["issuer"])?;
            ensure(
                r["issuer"]["profileId"] == r["profileId"]
                    && r.get("createProfile").is_none()
                    && r["role"] != "guest",
                "CONFLICT",
            )?;
        }
        ensure(
            bound(h, &r["temporary"])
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
        if !ticket(r) && r.get("createProfile").is_some() {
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
    if r["autoConfirm"] == true {
        response["autoConfirm"] = json!(true);
        if r["issuer"] == "admin" {
            response["issuerId"] = json!("admin");
        }
    }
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
            if !ticket(r) {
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
                    if r["createProfile"] == true
                        && user(self.root, self.h, &r["profileId"])?["status"] == "pending"
                    {
                        users::prepare(self.root, self.h, r, true)?;
                        users::activate(self.root, self.h, &r["profileId"])?;
                    }
                    save(&self.dir, r, "confirmed")?;
                } else if !eligible(self.root, self.h, &self.grants, r)? {
                    // A role change can invalidate an interrupted publication
                    // after key installation but before grant publication.
                    if r["autoConfirm"] == true && r["state"] == "approved" {
                        self.keys.remove(
                            &r["candidate"]["key"],
                            string(&r["candidate"]["publicKey"])?,
                            false,
                        )?;
                    }
                    save(&self.dir, r, "cancelled")?;
                } else if !(r["autoConfirm"] == true && r["state"] == "approved")
                    && (time >= number(&r["expiresAtMillis"])?
                        || time < number(&r["createdAtMillis"])?)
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
            if ticket(r) {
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
        r["profileId"] = if ticket(&r) {
            r["temporary"]["profileId"].clone()
        } else {
            r["candidate"]["key"]["profileId"].clone()
        };
        r["schema"] = json!(4);
        r["updatedAtMillis"] = r["createdAtMillis"].clone();
        let name = format!("{}.json", v4(&r["invitationId"])?);
        check_binding(&r, self.h, self.path, &name)?;
        self.dir.put(&name, &canonical(&r))?;
        Ok(r)
    }

    fn invite(&self, actor: &V, a: &V) -> Result<V> {
        if a["autoConfirm"] == true {
            fields(a, &["invitationId", "approved", "publicKey", "autoConfirm"])?;
        } else {
            fields(a, &["invitationId", "approved", "publicKey"])?;
        }
        ensure(a["approved"] == true, "DENIED")?;
        let id = &a["invitationId"];
        let u = user(self.root, self.h, &actor["profileId"])?;
        ensure(u["status"] == "active" && u["role"] != "guest", "DENIED")?;
        let temp = key(&actor["profileId"], id, &a["publicKey"])?;
        let blob = string(&a["publicKey"])?;
        let r = if let Some(old) = self.find(id) {
            ensure(
                old["issuer"] == *actor
                    && old.get("autoConfirm") == a.get("autoConfirm")
                    && old["temporary"] == temp
                    && old["state"] == "issued",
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
            let mut proposed = json!({"invitationId":id,"issuer":actor,"state":"issued","accessRevision":u["accessRevision"],"role":u["role"],"isOwner":u["profileId"]==self.h["ownerProfileId"],
                "temporary":temp,"temporaryKey":blob,"createdAtMillis":time,"expiresAtMillis":time+TTL});
            if a["autoConfirm"] == true {
                proposed["autoConfirm"] = json!(true);
            }
            self.create(proposed)?
        };
        point("link-intent")?;
        self.keys.add(&temp, blob, true)?;
        point("link-temporary")?;
        result(&r)
    }

    // Only the owner admin channel can select another user. New profiles
    // are reserved by their receipt and materialize only after redemption.
    fn invite_reader(&self, a: &V) -> Result<V> {
        let mut names = vec![
            "invitationId",
            "approved",
            "publicKey",
            "profileId",
            "createProfile",
            "role",
            "displayName",
        ];
        let new = a["createProfile"] == true;
        if !new {
            names.push("expectedAccessRevision");
        }
        fields(a, &names)?;
        let p = &a["profileId"];
        let profile = v4(p)?;
        let id = &a["invitationId"];
        let temp = key(p, id, &a["publicKey"])?;
        let blob = string(&a["publicKey"])?;
        let display = label(&a["displayName"])?;
        ensure(
            a["approved"] == true
                && a["createProfile"].is_boolean()
                && users::valid_role(&a["role"])
                && p != &self.h["ownerProfileId"]
                && bound(self.h, &temp),
            "DENIED",
        )?;
        let revision = if new {
            ensure(
                !self.root.sub("users")?.exists(&format!("{profile}.json"))?
                    && !self.root.sub("profiles")?.exists(profile)?
                    && !self
                        .receipts
                        .iter()
                        .any(|r| r["profileId"] == *p && r["invitationId"] != *id),
                "CONFLICT",
            )?;
            1
        } else {
            let u = user(self.root, self.h, p)?;
            ensure(u["status"] == "active", "DENIED")?;
            ensure(
                u["accessRevision"] == a["expectedAccessRevision"]
                    && u["role"] == a["role"]
                    && u["displayName"] == display,
                "STALE",
            )?;
            if u["role"] != "guest" {
                self.root
                    .sub("profiles")?
                    .descend(&[profile, "books"], false)?;
            }
            number(&u["accessRevision"])?
        };
        let r = if let Some(old) = self.find(id) {
            ensure(
                old["issuer"] == "admin"
                    && old["autoConfirm"] == true
                    && old["temporary"] == temp
                    && old["state"] == "issued"
                    && old["createProfile"] == new
                    && old["role"] == a["role"]
                    && old["accessRevision"] == revision
                    && old["displayName"] == display,
                "CONFLICT",
            )?;
            old
        } else {
            ensure(devices(&self.grants, p) < LIMIT, "LIMIT")?;
            ensure(
                !self.receipts.iter().any(|r| {
                    r["profileId"] == *p && r["issuer"] == "admin" && ticket(r) && in_progress(r)
                }),
                "BUSY",
            )?;
            self.available(&temp, None)?;
            ensure(!self.keys.contains(&temp, blob, true)?, "CONFLICT")?;
            let time = now()?;
            self.create(
                json!({"invitationId":id,"issuer":"admin","state":"issued","autoConfirm":true,
                "displayName":display,"createProfile":new,"role":a["role"],"isOwner":false,
                "accessRevision":revision,"temporary":temp,"temporaryKey":blob,
                "createdAtMillis":time,"expiresAtMillis":time+TTL}),
            )?
        };
        point("link-intent")?;
        self.keys.add(&temp, blob, true)?;
        point("link-temporary")?;
        result(&r)
    }

    fn enroll(&self, actor: &V, a: &V, mut r: V) -> Result<V> {
        ensure(r["temporary"] == *actor && ticket(&r), "DENIED")?;
        let blob = string(&r["temporaryKey"])?.to_owned();
        if r["state"] != "issued" {
            // Even an already-authenticated second channel cannot submit twice.
            if r["state"] == "pending" {
                save(&self.dir, &mut r, "disputed")?;
            }
            return Err(Fault("DENIED"));
        }
        ensure(
            eligible(self.root, self.h, &self.grants, &r)?
                && self.keys.contains(actor, &blob, true)?,
            "DENIED",
        )?;
        let claim = (|| {
            fields(a, &["invitationId", "grantId", "publicKey", "label"])?;
            let c = candidate(&actor["profileId"], a)?;
            ensure(bound(self.h, &c["key"]), "DENIED")?;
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
                // The issuer alone chooses preauthorization. The first valid claim
                // fixes the permanent key durably before any publication steps.
                let time = now()?;
                if time < number(&r["createdAtMillis"])? || time >= number(&r["expiresAtMillis"])? {
                    save(&self.dir, &mut r, "expired")?;
                    self.keys.remove(actor, &blob, true)?;
                    return Err(Fault("DENIED"));
                }
                r["candidate"] = c;
                let state = if r["autoConfirm"] == true {
                    "approved"
                } else {
                    "pending"
                };
                save(&self.dir, &mut r, state)?;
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
        if r["state"] == "approved" {
            self.publish(&mut r)?;
        }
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
            if ticket(r) {
                ensure(devices(&self.grants, &r["profileId"]) < LIMIT, "LIMIT")?;
                ensure(
                    eligible(self.root, self.h, &self.grants, r)?
                        && (r["autoConfirm"] == true || now()? < number(&r["expiresAtMillis"])?),
                    "DENIED",
                )?;
            }
            if ticket(r) && r["createProfile"] == true {
                ensure(self.root.revision()? % 2 == 0, "BUSY")?;
                users::prepare(self.root, self.h, r, false)?;
            }
            if r["state"] == "pending" {
                ensure(!self.keys.contains(&k, &blob, false)?, "CONFLICT")?;
                save(&self.dir, r, "approved")?;
            }
            point("link-approved")?;
            let person = user(self.root, self.h, &k["profileId"])?;
            self.keys.add_device(
                &k,
                &blob,
                label(&person["displayName"])?,
                label(&r["candidate"]["label"])?,
            )?;
            point("link-key")?;
            if ticket(r) {
                ensure(
                    eligible(self.root, self.h, &self.grants, r)?
                        && (r["autoConfirm"] == true || now()? < number(&r["expiresAtMillis"])?),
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
                !ticket(&old)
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
    if cmd == "invitations" {
        ensure(!g.invitation, "DENIED")?;
        return recent(&root, g.path(), id, &h, &g.key, a);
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
    review(&links, &g.key, cmd, a)
}

// Use normal link maintenance, but never resume publication just to display history.
fn recent(root: &Dir, path: &str, id: &str, h: &V, issuer: &V, a: &V) -> Result<V> {
    fields(a, &[])?;
    let mut rows = Vec::new();
    if root.exists("links")? {
        let links = Links::open(root, path, id, h, false)?;
        for r in &links.receipts {
            if !ticket(r) || r["issuer"] != *issuer {
                continue;
            }
            let mut row = json!({
                "invitationId": r["invitationId"], "profileId": r["profileId"],
                "createdAtMillis": r["createdAtMillis"], "expiresAtMillis": r["expiresAtMillis"],
                "state": r["state"], "role": r["role"]
            });
            if issuer == "admin" {
                row["displayName"] = r["displayName"].clone();
            }
            if r["state"] == "confirmed" {
                row["grantId"] = r["candidate"]["key"]["grantId"].clone();
            }
            rows.push(row);
        }
    }
    rows.sort_unstable_by(|a, b| {
        b["createdAtMillis"]
            .as_u64()
            .cmp(&a["createdAtMillis"].as_u64())
            .then_with(|| b["invitationId"].as_str().cmp(&a["invitationId"].as_str()))
    });
    rows.truncate(50);
    let issuer_id = if issuer == "admin" {
        issuer
    } else {
        &issuer["grantId"]
    };
    Ok(json!({"libraryId":id,"rootId":h["rootId"],"issuerId":issuer_id,"entries":rows}))
}

fn review(links: &Links, issuer: &V, cmd: &str, a: &V) -> Result<V> {
    let mut r = links.find(&a["invitationId"]).ok_or(Fault("DENIED"))?;
    ensure(ticket(&r) && r["issuer"] == *issuer, "DENIED")?;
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
    if matches!(cmd, "assign" | "invite reader") {
        ensure(root.revision()? % 2 == 0, "BUSY")?;
    }
    if cmd == "enable links" {
        fields(a, &["profileId", "exclusive"])?;
        ensure(a["exclusive"] == true, "DENIED")?;
        Links::open(root, path, id, h, true)?;
        return summary(root, h, None);
    }
    if cmd == "reader invitations" {
        return recent(root, path, id, h, &json!("admin"), a);
    }
    let links = Links::open(root, path, id, h, false)?;
    match cmd {
        "invite reader" => links.invite_reader(a),
        "reader invitation" => review(&links, &json!("admin"), "invitation", a),
        "cancel reader" => review(&links, &json!("admin"), "cancel", a),
        "assign" | "recover" => links.provision(a, cmd == "assign"),
        _ => Err(Fault("DENIED")),
    }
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
        digest(managed::canonical_keys(&keys.body()?).as_bytes())
    ])))))
}
