use super::*;
use std::collections::BTreeMap;

// Walk forward from the first generation. A missing link or a fork is never
// resolved by comparing timestamps or sorting UUIDs.
#[derive(Default)]
pub(super) struct Chain {
    pub retired: BTreeMap<String, V>,
    pub head: V,
}
pub(super) fn chain(root: &Dir, id: &str, h: &str) -> Result<Chain> {
    let mut result = Chain::default();
    let life = root.sub("lifecycle")?;
    if !life.exists(h)? {
        return Ok(result);
    }
    let d = life.sub(h)?;
    let mut links = BTreeMap::new();
    for e in d.entries()? {
        let k = e?;
        if k.starts_with(".pending-") {
            continue;
        }
        let t = d.json(&k)?;
        let hash = digest(&canonical(&t));
        fields(
            &t,
            &[
                "libraryId",
                "sha256",
                "generationId",
                "operationId",
                "eventId",
                "deviceId",
                "recordDigest",
                "acceptedAtMillis",
                "predecessorTombstoneDigest",
            ],
        )?;
        ensure(
            k == format!("{hash}.json") && t["libraryId"] == id && t["sha256"] == h,
            "CONFLICT",
        )?;
        for key in ["operationId", "eventId", "deviceId", "generationId"] {
            uuid(&t[key])?;
        }
        number(&t["acceptedAtMillis"])?;
        sha(&t["recordDigest"])?;
        let pred = t
            .get("predecessorTombstoneDigest")
            .ok_or(Fault("CONFLICT"))?;
        if !pred.is_null() {
            sha(pred)?;
        }
        ensure(
            links.insert(canonical(pred), (hash, t)).is_none(),
            "CONFLICT",
        )?;
    }
    while let Some((hash, t)) = links.remove(&canonical(&result.head)) {
        ensure(
            result
                .retired
                .insert(uuid(&t["generationId"])?.into(), t)
                .is_none(),
            "CONFLICT",
        )?;
        result.head = json!(hash);
    }
    ensure(links.is_empty(), "CONFLICT")?;
    Ok(result)
}
pub(super) fn current(root: &Dir, h: &str, c: &Chain) -> Result<Option<String>> {
    let objects = root.sub("objects")?;
    let prefix = format!("{h}.");
    let mut active = None;
    for k in objects.entries()? {
        let key = k?;
        let Some(g) = key.strip_prefix(&prefix) else {
            continue;
        };
        let g = g.to_owned();
        if c.retired.contains_key(&g) {
            continue;
        }
        uuid(&json!(g))?;
        let d = objects.sub(&key)?;
        if let Ok(rec) = d.json("record.json") {
            ensure(
                rec.get("predecessorTombstoneDigest") == Some(&c.head),
                "CONFLICT",
            )?;
        }
        ensure(active.replace(g).is_none(), "CONFLICT")?;
    }
    Ok(active)
}
pub(super) fn live(root: &Dir, id: &str, h: &str, g: &str) -> Result<V> {
    let c = chain(root, id, h)?;
    ensure(!c.retired.contains_key(g), "TOMBSTONED")?;
    ensure(current(root, h, &c)?.as_deref() == Some(g), "CONFLICT")?;
    let d = root.descend(&["objects", &format!("{h}.{g}")], false)?;
    let rec = d.json("record.json")?;
    validate_record(&rec, id, h, g)?;
    ensure(
        rec["predecessorTombstoneDigest"] == c.head
            && d.file("content")?.metadata()?.len() == number(&rec["length"])?,
        "CONFLICT",
    )?;
    Ok(rec)
}

// Exceptional path only. Never infer membership from a catalog or a bare object.
pub(super) fn membership(root: &Dir, id: &str, h: &str, g: &str) -> Result<V> {
    let c = chain(root, id, h)?;
    ensure(
        current(root, h, &c)?.as_deref() == Some(g) && !c.retired.contains_key(g),
        "CONFLICT",
    )?;
    let d = root.descend(&["objects", &format!("{h}.{g}")], false)?;
    ensure(
        d.json("record.json")
            .and_then(|r| validate_record(&r, id, h, g))
            .is_err(),
        "CONFLICT",
    )?;
    let ops = root.sub("operations")?;
    let mut found = None;
    let rev = root.revision()?;
    ensure(rev % 2 == 0, "BUSY")?;
    for name in ops.entries()? {
        let op = name?;
        if uuid(&json!(op)).is_err() {
            continue;
        }
        let j = ops.sub(&op)?;
        if !j.exists("intent.json")? {
            continue;
        }
        let intent = j.json("intent.json")?;
        let a = &intent["scope"];
        if a["action"] != "publish" || a["sha256"] != h || a["generationId"] != g {
            continue;
        }
        ensure(
            found.is_none() && intent == json!({"libraryId":id,"operationId":op,"scope":a}),
            "CONFLICT",
        )?;
        validate_scope(a)?;
        ensure(
            a["predecessorTombstoneDigest"] == c.head && number(&a["expectedRevision"])? < rev,
            "CONFLICT",
        )?;
        let mut expected = proof(a, id, &op, "complete");
        if j.exists("receipt.json")? {
            ensure(j.json("receipt.json")? == expected, "CONFLICT")?;
        } else {
            expected["state"] = json!("missingReceipt");
        }
        found = Some(expected);
    }
    let evidence = found.ok_or(Fault("NOT_FOUND"))?;
    check_file(&d.file("content")?, h, number(&evidence["length"])?)?;
    Ok(evidence)
}

pub(super) fn readable(root: &Dir, id: &str, h: &str, g: &str) -> Result<()> {
    if live(root, id, h, g).is_err() {
        ensure(
            membership(root, id, h, g)?["state"] == "complete",
            "CONFLICT",
        )?;
    }
    Ok(())
}

fn recognized(parts: &[&str]) -> bool {
    let decimal = |s: &str| s.parse::<u64>().is_ok_and(|n| n.to_string() == s);
    let hashed = |s: &str, count: usize| {
        let Some(s) = s.strip_suffix(".json") else {
            return false;
        };
        let mut fields = s.split('-');
        (0..count).all(|_| fields.next().is_some_and(decimal))
            && fields.next().is_some_and(|x| sha(&json!(x)).is_ok())
            && fields.next().is_none()
    };
    match parts {
        ["objects", "record.json" | "content" | "cover"] => true,
        ["sidecars", dev, rest @ ..] if uuid(&json!(dev)).is_ok() => match rest {
            ["position.json"] => true,
            ["sealed", k] => hashed(k, 1),
            ["tails", ord, k] => decimal(ord) && hashed(k, 2),
            _ => false,
        },
        _ => false,
    }
}
fn walk(d: &Dir, path: &str, out: &mut BTreeMap<String, V>) -> Result<()> {
    ensure(path.split('/').count() <= 5, "UNSAFE_PATH")?;
    for e in d.entries()? {
        let name = e?;
        let p = format!("{path}/{name}");
        if recognized(&p.split('/').collect::<Vec<_>>()) {
            let (hash, n) = transfer(d.file(&name)?, io::sink())?;
            ensure(out.len() < 65536, "LIMIT")?;
            out.insert(p, json!({"sha256":hash,"length":n}));
        } else {
            walk(&d.sub(&name)?, &p, out)?;
        }
    }
    Ok(())
}
// Gated stores have one shared metadata envelope per generation. The manifest
// names its logical part, never a client-selected path or a profile directory.
const METADATA: &str = "sidecars/metadata.json";
fn inventory(root: &Dir, h: &str, g: &str, gated: bool) -> Result<BTreeMap<String, V>> {
    let mut map = BTreeMap::new();
    for ns in ["objects", "sidecars"] {
        if gated && ns == "sidecars" {
            let sidecars = root.sub(ns)?;
            let name = format!("{h}.{g}.json");
            if sidecars.exists(&name)? {
                let (hash, n) = transfer(sidecars.file(&name)?, io::sink())?;
                map.insert(METADATA.to_owned(), json!({"sha256":hash,"length":n}));
            }
            continue;
        }
        let dir = if ns == "objects" {
            root.descend(&[ns, &format!("{h}.{g}")], false)
        } else {
            root.descend(&[ns, h, g], false)
        };
        match dir {
            Ok(d) => walk(&d, ns, &mut map)?,
            Err(Fault("NOT_FOUND")) => {}
            Err(e) => return Err(e),
        }
    }
    Ok(map)
}
fn remove(root: &Dir, h: &str, g: &str, paths: &BTreeMap<String, V>) -> Result<()> {
    for (path, v) in paths {
        let mut p: Vec<_> = path.split('/').collect();
        let mut file = p.pop().ok_or(Fault("BAD_JSON"))?;
        let key = format!("{h}.{g}");
        let metadata;
        if path == METADATA {
            metadata = format!("{key}.json");
            file = &metadata;
        } else if p[0] == "objects" {
            p.insert(1, &key);
        } else {
            p.splice(1..1, [h, g]);
        }
        let d = root.descend(&p, false)?;
        check_file(&d.file(file)?, sha(&v["sha256"])?, number(&v["length"])?)?;
        d.unlink_confirmed(file)?;
    }
    Ok(())
}
pub(super) fn destructive(
    root: &Dir,
    id: &str,
    op: &str,
    a: &V,
    cmd: &str,
    grant: Option<&gate::Grant>,
) -> Result<V> {
    if grant.is_some() {
        // Four shared parts at most, so the complete scope always fits inline.
        match cmd {
            "delete" => fields(a, &["scope", "confirmation"])?,
            "status" => fields(a, &["scope"])?,
            "commit" if a["finalizeOnly"] == true => fields(a, &["scope", "finalizeOnly"])?,
            _ => return Err(Fault("DENIED")),
        }
        ensure(
            a["scope"]["action"] == "delete" && a["scope"]["retained"] == json!([]),
            "DENIED",
        )?;
        let local = a["scope"]["localEffects"]
            .as_array()
            .ok_or(Fault("BAD_JSON"))?;
        ensure(
            local.len() <= 1 && local.iter().all(|v| sha(v).is_ok()),
            "BAD_JSON",
        )?;
        ensure(!root.sub("staging")?.exists(op)?, "CONFLICT")?;
    } else {
        fields(
            a,
            &["scope", "manifestDigest", "confirmation", "finalizeOnly"],
        )?;
    }
    let staged;
    let scope = if let Some(v) = a.get("manifestDigest") {
        ensure(a.get("scope").is_none(), "BAD_JSON")?;
        let hash = sha(v)?;
        let j = root.descend(&["operations", op], false)?;
        ensure(j.json("manifest.verified")?["sha256"] == hash, "CONFLICT")?;
        let mut b = Vec::new();
        let limit = 16 * 1024 * 1024;
        root.descend(&["staging", op], false)?
            .file("manifest")?
            .take(limit + 1)
            .read_to_end(&mut b)?;
        ensure(digest(&b) == hash, "HASH_MISMATCH")?;
        staged = parse_limit(&b, limit as usize)?;
        &staged
    } else {
        &a["scope"]
    };
    fields(
        scope,
        &[
            "libraryId",
            "rootId",
            "operationId",
            "action",
            "sha256",
            "generationId",
            "recordDigest",
            "expectedRevision",
            "files",
            "localEffects",
            "retained",
            "tombstone",
        ],
    )?;
    let h = sha(&scope["sha256"])?;
    let g = uuid(&scope["generationId"])?;
    let expected = number(&scope["expectedRevision"])?;
    let rev = root.revision()?;
    let deleting = scope["action"] == "delete";
    ensure(deleting || scope["action"] == "cleanup", "BAD_JSON")?;
    ensure(
        scope["libraryId"] == id
            && scope["operationId"] == op
            && scope["rootId"] == root.identity()?,
        "CONFLICT",
    )?;
    let hash = digest(&canonical(scope));
    if grant.is_some() && cmd == "delete" {
        ensure(a["confirmation"] == hash, "CONFIRM_REQUIRED")?;
    }
    let ops = root.sub("operations")?;
    let inspect = cmd == "status";
    let finalize = cmd == "commit";
    // Retain only the immutable binding, never a second copy of user data.
    let intent = json!({"operationId":op,"libraryId":id,"scope":{"action":scope["action"],"expectedRevision":expected,"sha256":h,"generationId":g,"manifestDigest":hash}});
    if ops.exists(op)? {
        let j = ops.sub(op)?;
        if j.exists("intent.json")? {
            ensure(j.json("intent.json")? == intent, "CONFLICT")?;
            if j.exists("receipt.json")?
                && (rev >= expected + 2 || j.json("receipt.json")?["beforeDirty"] == true)
            {
                let v = j.json("receipt.json")?;
                ensure(v["scopeDigest"] == hash, "CONFLICT")?;
                return Ok(v);
            }
        } else {
            let marker = if grant.is_some() {
                "issuer.json"
            } else {
                "manifest.verified"
            };
            ensure(
                !inspect && !finalize && j.entries()?.all(|k| k.is_ok_and(|name| name == marker)),
                "CONFLICT",
            )?;
        }
    } else if inspect {
        return Ok(json!({"state":"absent"}));
    }
    let c = chain(root, id, h)?;
    let t = &scope["tombstone"];
    let retired = c.retired.get(g);
    let files = inventory(root, h, g, grant.is_some())?;
    // Recheck the issuing device after hashing the generation and before any
    // journal, fence, or revision change, including a recovery-only command.
    if let Some(grant) = grant {
        grant.authorize(root, id)?;
    }
    let approved = scope["files"].as_object().ok_or(Fault("BAD_JSON"))?;
    // Recovery retires exactly one damaged generation. No path is approved for unlink.
    let retain = deleting && scope["retained"] == json!(["generation"]);
    let same = if retain {
        approved.is_empty() && scope["localEffects"] == json!([])
    } else {
        files.len() == approved.len() && files.iter().all(|(p, v)| approved.get(p) == Some(v))
    };
    let committed = if deleting {
        retired == Some(t)
    } else {
        files.is_empty()
    };
    if inspect {
        return Ok(
            json!({"state":if committed{"published"}else{"indeterminate"},"scopeDigest":hash}),
        );
    }
    if finalize {
        if rev == expected && a["finalizeOnly"] == true && !committed {
            let j = ops.sub(op)?;
            ensure(j.json("intent.json")? == intent, "INDETERMINATE")?;
            if !same {
                // Gated metadata can advance independently while the revision is
                // still clean. Only abort the original intent. Never extend its
                // confirmation to the new metadata or enter the unlink path.
                ensure(
                    grant.is_some()
                        && deleting
                        && !retain
                        && rev % 2 == 0
                        && retired.is_none()
                        && files.contains_key(METADATA)
                        && files
                            .iter()
                            .all(|(p, v)| p == METADATA || approved.get(p) == Some(v))
                        && approved
                            .keys()
                            .all(|p| p == METADATA || files.contains_key(p)),
                    "INDETERMINATE",
                )?;
                let record = live(root, id, h, g)?;
                ensure(
                    digest(&canonical(&record)) == scope["recordDigest"],
                    "CONFLICT",
                )?;
            }
            let v =
                json!({"state":"aborted","operationId":op,"scopeDigest":hash,"beforeDirty":true});
            receipt(&j, &v)?;
            return Ok(v);
        }
        ensure(
            a["finalizeOnly"] == true
                && rev == expected + 1
                && ops.sub(op)?.json("intent.json")? == intent,
            "INDETERMINATE",
        )?;
        unique_intent(&ops, op, expected)?;
        ensure(
            // Retirement preserves the complete generation. Finalization only reconciles
            // the exact fence and receipt and must never enter the unlink path.
            ((retain && same) || files.iter().all(|(p, v)| approved.get(p) == Some(v)))
                && (if deleting {
                    committed || (retired.is_none() && same)
                } else {
                    retired == Some(t)
                }),
            "INDETERMINATE",
        )?;
        if deleting && committed {
            root.descend(&["lifecycle", h], false)?.sync()?;
        }
    } else {
        ensure(
            cmd == scope["action"] && a["confirmation"] == hash,
            "CONFIRM_REQUIRED",
        )?;
        ensure(expected == rev && rev % 2 == 0, "STALE")?;
        ensure(
            scope["localEffects"].is_array()
                && (retain || scope["retained"] == json!([]))
                && same
                && !files.is_empty(),
            "CONFLICT",
        )?;
        let record = sha(&scope["recordDigest"])?;
        if deleting {
            if retain {
                let evidence = membership(root, id, h, g)?;
                ensure(
                    evidence["state"] == "missingReceipt" && evidence["recordDigest"] == record,
                    "CONFLICT",
                )?;
            } else {
                let rec = live(root, id, h, g)?;
                if grant.is_some() {
                    let cover = rec
                        .get("cover")
                        .map(|c| json!({"sha256":c["sha256"],"length":c["length"]}));
                    ensure(files.get("objects/cover") == cover.as_ref(), "CONFLICT")?;
                }
                ensure(
                    digest(&canonical(&rec)) == record && files["objects/content"]["sha256"] == h,
                    "CONFLICT",
                )?;
            }
            fields(
                t,
                &[
                    "libraryId",
                    "generationId",
                    "sha256",
                    "operationId",
                    "recordDigest",
                    "deviceId",
                    "eventId",
                    "acceptedAtMillis",
                    "predecessorTombstoneDigest",
                ],
            )?;
            ensure(
                t["libraryId"] == id
                    && t["sha256"] == h
                    && t["generationId"] == g
                    && t["operationId"] == op
                    && t["recordDigest"] == record
                    && t.get("predecessorTombstoneDigest") == Some(&c.head),
                "CONFLICT",
            )?;
            number(&t["acceptedAtMillis"])?;
            uuid(&t["deviceId"])?;
            uuid(&t["eventId"])?;
        } else {
            let dead = retired.ok_or(Fault("CONFLICT"))?;
            ensure(dead["recordDigest"] == record && t == dead, "CONFLICT")?;
        }
        unique_intent(&ops, op, expected)?;
        // Invalid or stale confirmations must leave no journal. The root
        // lock spans this check, issuer binding, and the entire deletion.
        if let Some(grant) = grant
            && !ops.exists(op)?
        {
            grant.bind_delete(root, op, &intent)?;
        }
        let j = ops.dir(op)?;
        j.lock_operation()?;
        if grant.is_some() {
            // Stage drops the publication lock before it receives bytes. Check
            // again under the operation lock before reserving this operation.
            ensure(!root.sub("staging")?.exists(op)?, "CONFLICT")?;
        }
        if !j.exists("intent.json")? {
            j.put("intent.json", &canonical(&intent))?;
        }
        root.advance(expected)?;
        if deleting {
            let d = root.descend(&["lifecycle", h], true)?;
            let bytes = canonical(t);
            point("tombstone")?;
            d.put(&format!("{}.json", digest(&bytes)), &bytes)?;
            ensure(
                chain(root, id, h)?.retired.get(g) == Some(t),
                "INDETERMINATE",
            )?;
            point("tombstoned")?;
        }
        // Partial failure never rolls back the retirement. Explicit cleanup must
        // enumerate remaining names again and obtain a new confirmation.
        if !retain && remove(root, h, g, &files).is_err() {
            return finish(root, op, expected, &hash, "removalPending");
        }
    }
    let state = if finalize && deleting && !committed {
        "aborted"
    } else if retain {
        "retained"
    } else if finalize && !files.is_empty() {
        "removalPending"
    } else if deleting {
        "tombstoned"
    } else {
        "complete"
    };
    finish(root, op, expected, &hash, state)
}
fn finish(root: &Dir, op: &str, n: u64, hash: &str, state: &str) -> Result<V> {
    let proof = json!({"operationId":op,"scopeDigest":hash,"state":state});
    receipt(&root.descend(&["operations", op], false)?, &proof)?;
    root.advance(n + 1)?;
    Ok(proof)
}
