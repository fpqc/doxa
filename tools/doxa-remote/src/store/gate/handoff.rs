//! Exclusive transition between the active gate and full-owner SFTP.
//! A header replacement is the only authority switch. The administrator
//! must separately close external SFTP writers and remove all installations.
use super::*;

// A clean revision alone can't prove a crash didn't strand an intent.
// Check the shared ledger without ever enumerating private profiles.
pub(super) fn settled(root: &Dir, id: &str, rev: u64) -> Result<()> {
    ensure(root.sub("staging")?.entries()?.next().is_none(), "BUSY")?;
    let ops = root.sub("operations")?;
    // An operation consumes one pair of revision bytes. Count each even
    // predecessor exactly once, independent of directory enumeration order.
    let mut seen = std::collections::BTreeSet::new();
    for name in ops.entries()? {
        let name = name?;
        uuid(&json!(name))?;
        let dir = ops.sub(&name)?;
        dir.lock_operation()?;
        ensure(
            dir.exists("intent.json")? && dir.exists("receipt.json")?,
            "INDETERMINATE",
        )?;
        let intent = dir.json("intent.json")?;
        let receipt = dir.json("receipt.json")?;
        let scope = &intent["scope"];
        let n = number(&scope["expectedRevision"])?;
        ensure(
            intent == json!({"libraryId":id,"operationId":name,"scope":scope})
                && n % 2 == 0
                && n <= rev,
            "INDETERMINATE",
        )?;
        match scope["action"].as_str() {
            Some("publish") => {
                validate_scope(scope)?;
                ensure(
                    receipt == proof(scope, id, &name, "complete"),
                    "INDETERMINATE",
                )?;
            }
            Some("delete") => {
                let h = sha(&scope["sha256"])?;
                let g = uuid(&scope["generationId"])?;
                let hash = sha(&scope["manifestDigest"])?;
                fields(
                    scope,
                    &[
                        "action",
                        "expectedRevision",
                        "sha256",
                        "generationId",
                        "manifestDigest",
                    ],
                )?;
                let state = string(&receipt["state"])?;
                let expected = json!({"operationId":name,"scopeDigest":hash,"state":state});
                if state == "aborted" && receipt["beforeDirty"] == true {
                    // A cancellation before advancing the revision consumed no slot.
                    let mut unused = expected;
                    unused["beforeDirty"] = json!(true);
                    ensure(receipt == unused, "INDETERMINATE")?;
                    continue;
                }
                ensure(receipt == expected, "INDETERMINATE")?;
                // Personal SFTP reports "complete" where the gate reports
                // "tombstoned". Both require the exact operation's fence.
                if matches!(state, "tombstoned" | "complete") {
                    let chain = lifecycle::chain(root, id, h)?;
                    let retired = chain.retired.get(g).ok_or(Fault("INDETERMINATE"))?;
                    ensure(retired["operationId"] == name, "INDETERMINATE")?;
                } else {
                    ensure(state == "aborted", "INDETERMINATE")?;
                }
            }
            _ => return Err(Fault("INDETERMINATE")),
        }
        ensure(n < rev && seen.insert(n), "INDETERMINATE")?;
    }
    ensure(seen.len() as u64 == rev / 2, "INDETERMINATE")
}

// Freeze the exact reviewed roster and enrollment history. Never send
// enrollment receipts or key material back in the handoff summary.
fn evidence(root: &Dir, path: &str, id: &str, h: &V, a: &V) -> Result<V> {
    let digest = &a["rosterDigest"];
    sha(digest)?;
    let list = page(root, path, id, h, &json!({}))?;
    ensure(list["rosterDigest"] == *digest, "STALE")?;
    let links = enroll::history(root, path, id, h)?;
    let changes = users::history(root)?;
    let history = crate::wire::digest(&canonical(&json!([links, changes])));
    Ok(json!({
        "schema":4, "libraryId":id, "rootId":h["rootId"], "ownerProfileId":h["ownerProfileId"],
        "gateId":h["gateId"], "authorityId":authority(h), "prior":h["lastHandoffId"],
        "handoffId":a["handoffId"], "rosterDigest":digest, "historyDigest":history
    }))
}

pub(super) fn change(root: &Dir, path: &str, id: &str, h: &mut V, cmd: &str, a: &V) -> Result<V> {
    fields(
        a,
        &[
            "profileId",
            "expectedRevision",
            "exclusive",
            "confirmed",
            "handoffId",
            "rosterDigest",
        ],
    )?;
    let token = v4(&a["handoffId"])?;
    ensure(token != id && h["ownerProfileId"] != token, "DENIED")?;
    ensure(
        a["confirmed"] == true
            && a["exclusive"] == true
            && a["profileId"] == h["ownerProfileId"]
            && h["access"] != "personal",
        "DENIED",
    )?;
    // The outer exclusive publication lock blocks new admissions. This
    // lease also drains writers that released it to receive a stream.
    root.lock_operation()?;
    let rev = number(&a["expectedRevision"])?;
    ensure(rev % 2 == 0 && root.revision()? == rev, "STALE")?;
    let withdraw = cmd == "withdraw";
    let paused = h["access"] == "fallback";
    if !withdraw && !paused {
        // A lost reactivation response is retryable only on the same gate.
        ensure(
            h["lastHandoffId"] == token
                && page(root, path, id, h, &json!({}))?["rosterDigest"] == a["rosterDigest"],
            "STALE",
        )?;
        root.sync()?;
        root.sub("handoffs")?.sync()?;
        return summary(root, h, None);
    }
    if paused {
        ensure(
            h["handoffId"] == token && h["rosterDigest"] == a["rosterDigest"],
            "STALE",
        )?;
    }
    settled(root, id, rev)?;
    let evidence = evidence(root, path, id, h, a)?;
    let name = format!("{token}.json");
    if !paused {
        let receipts = root.dir("handoffs")?;
        let record = json!({"evidence":evidence,"revision":rev});
        if receipts.exists(&name)? {
            ensure(receipts.json(&name)? == record, "STALE")?;
        } else {
            receipts.put(&name, &canonical(&record))?;
        }
        point("withdraw-evidence")?;
        h["access"] = json!("fallback");
        h["handoffId"] = json!(token);
        h["rosterDigest"] = a["rosterDigest"].clone();
    } else {
        let record = root.sub("handoffs")?.json(&name)?;
        let start = number(&record["revision"])?;
        ensure(
            record["evidence"] == evidence && start % 2 == 0 && start <= rev,
            "STALE",
        )?;
        if withdraw {
            ensure(start == rev, "STALE")?;
            root.sync()?;
            root.sub("handoffs")?.sync()?;
            return summary(root, h, None);
        }
        h["authorityId"] = authority(h).clone();
        h["gateId"] = json!(gate_id()?);
        h["access"] = json!("gated");
        h["lastHandoffId"] = json!(token);
        let map = h.as_object_mut().ok_or(Fault("BAD_JSON"))?;
        map.remove("handoffId");
        map.remove("rosterDigest");
    }
    ensure(root.revision()? == rev, "STALE")?;
    point("handoff-switch")?;
    root.switch_access(&canonical(h))?;
    point("handoff-switched")?;
    summary(root, h, None)
}
