mod events;
pub mod gate;
mod lifecycle;
mod profile;
use crate::{disk::*, wire::*};
use serde_json::{Value as V, json};
use std::{
    fs::File,
    io::{self, Read},
    time::{SystemTime, UNIX_EPOCH},
};
const DIRS: [&str; 5] = ["objects", "operations", "lifecycle", "sidecars", "staging"];
fn now() -> Result<u64> {
    Ok(SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_err(|_| Fault("IO"))?
        .as_millis() as u64)
}
fn init(root: &Dir, id: &str) -> Result<()> {
    if !root.exists("library.json")? {
        ensure(root.entries()?.next().is_none(), "CONFLICT")?;
        // The exclusive lock creation elects the sole initializer; never adopt unknown entries.
        sync(&root.create("lock")?)?;
        let _lock = root.lock(true)?;
        for d in DIRS {
            root.mkdir(d)?;
        }
        sync(&root.create("revision")?)?;
        root.put(
            "library.json",
            &canonical(&json!({"libraryId":id,"schema":3,"layout":"bundle1","encoding":1,"createdAtMillis":now()?})),
        )?;
    }
    Ok(())
}
fn bind(root: &Dir, id: &str) -> Result<()> {
    let v = root.json("library.json")?;
    fields(
        &v,
        &[
            "libraryId",
            "encoding",
            "schema",
            "createdAtMillis",
            "layout",
        ],
    )?;
    ensure(
        v["layout"] == "bundle1" && v["schema"] == 3 && v["encoding"] == 1,
        "UNSUPPORTED_SCHEMA",
    )?;
    number(&v["createdAtMillis"])?;
    ensure(v["libraryId"] == id, "WRONG_LIBRARY")?;
    for d in DIRS {
        root.sub(d)?;
    }
    root.revision()?;
    Ok(())
}
fn part(k: &V) -> Result<&'static str> {
    match string(k)? {
        "content" => Ok("content"),
        "record" => Ok("record.json"),
        "cover" => Ok("cover"),
        _ => Err(Fault("BAD_JSON")),
    }
}
fn check_file(f: &File, h: &str, n: u64) -> Result<()> {
    point("verify")?;
    ensure(f.metadata()?.len() == n, "INCOMPLETE")?;
    ensure(
        transfer(f, io::sink())? == (h.to_owned(), n),
        "HASH_MISMATCH",
    )?;
    point("verified")
}
fn stage(root: &Dir, op: &str, a: &V, r: &mut impl Read) -> Result<V> {
    fields(a, &["kind", "length", "sha256"])?;
    let k = if a["kind"] == "segment" {
        "segment"
    } else if a["kind"] == "catalog" {
        "catalog"
    } else if a["kind"] == "manifest" {
        "manifest"
    } else {
        part(&a["kind"])?
    };
    let n = number(&a["length"])?;
    let h = sha(&a["sha256"])?;
    ensure(k != "segment" || n <= 4 * 1024 * 1024, "LIMIT")?;
    ensure(k != "manifest" || n <= 16 * 1024 * 1024, "LIMIT")?;
    ensure(k != "record.json" || n <= MAX as u64, "LIMIT")?;
    let (journal, d, filename) = if k == "catalog" {
        ensure((1..=CATALOG_MAX).contains(&n), "LIMIT")?;
        (None, root.dir("catalog")?, format!(".pending-{op}"))
    } else {
        let journal = root.sub("operations")?.dir(op)?;
        journal.lock_operation()?;
        ensure(
            !journal.exists("intent.json")? && !journal.exists("receipt.json")?,
            "CONFLICT",
        )?;
        (Some(journal), root.sub("staging")?.dir(op)?, k.to_owned())
    };
    let mut f = d.create(&filename)?;
    let mut left = n;
    let mut b = [0; 65536];
    while left > 0 {
        let cap = left.min(b.len() as u64) as usize;
        let count = r.read(&mut b[..cap])?;
        ensure(count > 0, "INCOMPLETE")?;
        write(&mut f, &b[..count])?;
        left -= count as u64;
    }
    ensure(r.read(&mut b[..1])? == 0, "BAD_FRAME")?;
    sync(&f)?;
    d.sync()?;
    check_file(&d.file(&filename)?, h, n)?;
    if let Some(journal) = journal {
        journal.put(&format!("{k}.verified"), &canonical(a))?;
    } else {
        d.publish(&filename, &d, &format!(".ready-{op}"))?;
    }
    Ok(json!({"length":n,"sha256":h}))
}
const CATALOG_MAX: u64 = 32 * 1024 * 1024;

// The client owns projection. Only bind the blob to a clean revision and verify
// its staged bytes. Cache replacement never changes the authoritative counter.
fn commit_catalog(root: &Dir, op: &str, a: &V, rev: u64) -> Result<V> {
    fields(a, &["kind", "expectedRevision", "sha256", "length"])?;
    ensure(
        rev % 2 == 0 && number(&a["expectedRevision"])? == rev,
        "STALE",
    )?;
    let n = number(&a["length"])?;
    ensure((1..=CATALOG_MAX).contains(&n), "LIMIT")?;
    let h = sha(&a["sha256"])?;
    let dir = root.sub("catalog")?;
    let ready = format!(".ready-{op}");
    if dir.exists(&ready)? {
        check_file(&dir.file(&ready)?, h, n)?;
        ensure(root.revision()? == rev, "STALE")?;
        dir.replace_catalog(op)?;
    } else {
        check_file(&dir.file("current")?, h, n)?;
    }
    Ok(json!({"revision":rev,"sha256":h,"length":n}))
}
fn validate_record(v: &V, id: &str, h: &str, g: &str) -> Result<()> {
    fields(
        v,
        &[
            "schema",
            "libraryId",
            "generationId",
            "sha256",
            "length",
            "format",
            "originalFilename",
            "importedAtMillis",
            "provenance",
            "metadata",
            "extractionStatus",
            "predecessorTombstoneDigest",
            "cover",
            "transform",
            "parentSha256",
            "parentGenerationId",
        ],
    )?;
    ensure(
        v["schema"] == 3 && v["libraryId"] == id && v["generationId"] == g && v["sha256"] == h,
        "CONFLICT",
    )?;
    ensure(uuid(&v["generationId"])?.as_bytes()[14] == b'7', "BAD_JSON")?;
    number(&v["length"])?;
    number(&v["importedAtMillis"])?;
    for s in [
        &v["originalFilename"],
        &v["format"],
        &v["provenance"]["kind"],
        &v["provenance"]["id"],
    ] {
        let t = string(s)?;
        ensure(
            !t.is_empty() && t.len() <= 4096 && !t.chars().any(char::is_control),
            "BAD_JSON",
        )?;
    }
    fields(&v["provenance"], &["kind", "id"])?;
    ensure(
        v["metadata"].is_object() || v["extractionStatus"].is_string(),
        "BAD_JSON",
    )?;
    ensure(v.get("predecessorTombstoneDigest").is_some(), "BAD_JSON")?;
    if !v["predecessorTombstoneDigest"].is_null() {
        sha(&v["predecessorTombstoneDigest"])?;
    }
    if let Some(c) = v.get("cover") {
        fields(c, &["sha256", "length", "mimeType"])?;
        sha(&c["sha256"])?;
        number(&c["length"])?;
        string(&c["mimeType"])?;
    }
    Ok(())
}
fn fence(root: &Dir, id: &str, h: &str, g: &str) -> Result<Option<V>> {
    Ok(lifecycle::chain(root, id, h)?.retired.remove(g))
}
fn verified(d: &Dir, id: &str, h: &str, g: &str, a: &V) -> Result<V> {
    let rec = d.json("record.json")?;
    validate_record(&rec, id, h, g)?;
    ensure(
        digest(&canonical(&rec)) == a["recordDigest"]
            && rec["length"] == a["length"]
            && rec["predecessorTombstoneDigest"] == a["predecessorTombstoneDigest"],
        "CONFLICT",
    )?;
    check_file(&d.file("content")?, h, number(&rec["length"])?)?;
    if let Some(c) = rec.get("cover") {
        check_file(&d.file("cover")?, sha(&c["sha256"])?, number(&c["length"])?)?;
    }
    for e in d.entries()? {
        let name = e?;
        ensure(
            matches!(name.as_str(), "content" | "record.json")
                || (name == "cover" && rec.get("cover").is_some()),
            "CONFLICT",
        )?;
    }
    Ok(rec)
}
fn proof(a: &V, id: &str, op: &str, state: &str) -> V {
    json!({"operationId":op,"libraryId":id,"sha256":a["sha256"],"generationId":a["generationId"],"recordDigest":a["recordDigest"],"length":a["length"],"predecessorTombstoneDigest":a["predecessorTombstoneDigest"],"scopeDigest":digest(&canonical(a)),"state":state})
}
fn receipt(j: &Dir, v: &V) -> Result<()> {
    point("receipt")?;
    if j.exists("receipt.json")? {
        ensure(j.json("receipt.json")? == *v, "INDETERMINATE")?;
        sync(&j.file("receipt.json")?)?;
        j.sync()?;
    } else {
        j.put("receipt.json", &canonical(v))?;
    }
    point("receipted")
}
fn validate_scope(a: &V) -> Result<()> {
    fields(
        a,
        &[
            "sha256",
            "generationId",
            "length",
            "recordDigest",
            "expectedRevision",
            "predecessorTombstoneDigest",
            "action",
        ],
    )?;
    sha(&a["sha256"])?;
    sha(&a["recordDigest"])?;
    uuid(&a["generationId"])?;
    number(&a["length"])?;
    ensure(
        a.get("predecessorTombstoneDigest")
            .is_some_and(|v| v.is_null() || sha(v).is_ok())
            && number(&a["expectedRevision"])? % 2 == 0
            && matches!(a["action"].as_str(), Some("publish" | "delete")),
        "CONFLICT",
    )
}
fn unique_intent(ops: &Dir, op: &str, n: u64) -> Result<()> {
    for e in ops.entries()? {
        let k = e?;
        if k == op {
            continue;
        }
        let d = ops.sub(&k)?;
        if d.exists("intent.json")? && !d.exists("receipt.json")? {
            ensure(
                d.json("intent.json")?["scope"]["expectedRevision"] != n,
                "INDETERMINATE",
            )?;
        }
    }
    Ok(())
}

fn transaction(
    root: &Dir,
    id: &str,
    op: &str,
    a: &V,
    finalize: bool,
    status: bool,
    grant: Option<&gate::Grant>,
) -> Result<V> {
    validate_scope(a)?;
    let h = sha(&a["sha256"])?;
    let g = uuid(&a["generationId"])?;
    let n = number(&a["expectedRevision"])?;
    let rev = root.revision()?;
    ensure(status || finalize || rev % 2 == 0, "BUSY")?;
    let ops = root.sub("operations")?;
    let stages = root.sub("staging")?;
    let objects = root.sub("objects")?;
    let intent = json!({"libraryId":id,"operationId":op,"scope":a});
    let chain = lifecycle::chain(root, id, h)?;
    let dead = chain.retired.get(g).cloned();
    if dead.is_none() {
        ensure(chain.head == a["predecessorTombstoneDigest"], "CONFLICT")?;
    }
    let deleting = a["action"] == "delete";
    if dead.is_some() && !deleting {
        return Err(Fault("TOMBSTONED"));
    }
    if !ops.exists(op)? {
        ensure(status, "NOT_FOUND")?;
        return Ok(json!({"state":if stages.exists(op)?{"staging"}else{"absent"}}));
    }
    let j = ops.sub(op)?;
    if !status {
        j.lock_operation()?;
    }
    let begun = j.exists("intent.json")?;
    if begun {
        ensure(j.json("intent.json")? == intent, "CONFLICT")?;
    }
    // A second uploader may have chosen a different generation for identical
    // bytes. Acknowledge the winner without publishing a second directory.
    let existing = lifecycle::current(root, h, &chain)?;
    if let Some(winner) = existing.as_deref().filter(|x| *x != g) {
        // Ordinary first uploads deduplicate. Two explicit successors to a
        // deletion fence must not silently adopt one another's generation.
        ensure(chain.head.is_null(), "CONFLICT")?;
        ensure(!begun && !finalize && !deleting && rev % 2 == 0, "CONFLICT")?;
        let candidate = stages.sub(op)?;
        verified(&candidate, id, h, g, a)?;
        markers(&j, &candidate)?;
        let d = objects.sub(&format!("{h}.{winner}"))?;
        let rec = d.json("record.json")?;
        let mut actual = a.clone();
        actual["recordDigest"] = json!(digest(&canonical(&rec)));
        verified(&d, id, h, winner, &actual)?;
        let mut result = proof(a, id, op, "duplicate");
        result["existingGenerationId"] = json!(winner);
        result["existingRecordDigest"] = actual["recordDigest"].clone();
        if j.exists("receipt.json")? {
            ensure(j.json("receipt.json")? == result, "CONFLICT")?;
        } else if status {
            return Ok(json!({"state":"verified"}));
        } else {
            receipt(&j, &result)?;
        }
        return Ok(result);
    }
    let published = if deleting {
        objects.exists(&format!("{h}.{g}"))?
    } else {
        existing.is_some()
    };
    let completed = j.exists("receipt.json")?;
    if completed || finalize || deleting {
        ensure(begun, "INDETERMINATE")?;
    }
    let mut unused = proof(a, id, op, "aborted");
    unused["beforeDirty"] = json!(true);
    if completed && j.json("receipt.json")? == unused {
        return Ok(unused);
    }
    let outcome = if let Some(t) = dead {
        ensure(
            t["operationId"] == op && t["recordDigest"] == a["recordDigest"],
            "INDETERMINATE",
        )?;
        if published {
            "removalPending"
        } else {
            "tombstoned"
        }
    } else if published {
        let d = objects.sub(&format!("{h}.{g}"))?;
        verified(&d, id, h, g, a)?;
        if deleting { "aborted" } else { "complete" }
    } else {
        ensure(!deleting, "INDETERMINATE")?;
        "aborted"
    };
    let proof = proof(a, id, op, outcome);
    if completed {
        ensure(j.json("receipt.json")? == proof, "INDETERMINATE")?;
    }
    if completed && rev >= n + 2 {
        if !status {
            sync(&root.file("revision")?)?;
            root.sync()?;
        }
        return Ok(proof);
    }
    if status {
        let state = if rev == n + 1 && begun {
            match outcome {
                "complete" => "published",
                "aborted" => "indeterminate",
                x => x,
            }
        } else if published {
            "published"
        } else if stages.exists(op)? {
            let d = stages.sub(op)?;
            if verified(&d, id, h, g, a).is_ok() && markers(&j, &d).is_ok() {
                "verified"
            } else {
                "staging"
            }
        } else {
            "indeterminate"
        };
        return Ok(json!({"state":state,"revision":rev,"scopeDigest":proof["scopeDigest"]}));
    }
    if finalize {
        // A crash after writing intent but before dirtying the token can
        // abandon a complete stage. Close that intent without changing revision.
        if rev == n && !deleting && !published {
            let d = stages.sub(op)?;
            verified(&d, id, h, g, a)?;
            markers(&j, &d)?;
            receipt(&j, &unused)?;
            return Ok(unused);
        }
        ensure(rev == n + 1, "STALE")?;
        unique_intent(&ops, op, n)?;
        if !deleting && published {
            objects.sync()?;
            stages.sync()?;
        }
        if !deleting && !published {
            // A missing destination alone does not prove the rename never happened.
            let d = stages.sub(op)?;
            verified(&d, id, h, g, a)?;
            markers(&j, &d)?;
        }
        if deleting && outcome == "aborted" {
            return Err(Fault("INDETERMINATE"));
        }
        if deleting {
            root.sub("lifecycle")?.sub(h)?.sync()?;
        }
    } else {
        ensure(!deleting && !completed, "CONFLICT")?;
        if published {
            return Ok(
                json!({"state":"published","duplicate":true,"sha256":h,"length":a["length"]}),
            );
        }
        ensure(rev == n, "STALE")?;
        let d = stages.sub(op)?;
        let record = verified(&d, id, h, g, a)?;
        markers(&j, &d)?;
        ensure(
            record.get("transform").is_none()
                && record.get("parentSha256").is_none()
                && record.get("parentGenerationId").is_none(),
            "BAD_JSON",
        )?;

        d.sync()?;
        stages.sync()?;
        objects.sync()?;
        unique_intent(&ops, op, n)?;
        // The command holds the publication lock. Check gate withdrawal after
        // the potentially long verification, before making an intent durable.
        if let Some(g) = grant {
            g.authorize(root, id)?;
        }
        if !begun {
            j.put("intent.json", &canonical(&intent))?;
        }
        sync(&j.file("intent.json")?)?;
        j.sync()?;
        ops.sync()?;
        root.advance(n)?;
        stages.publish(op, &objects, &format!("{h}.{g}"))?;
    }
    let result = if finalize {
        proof
    } else {
        self::proof(a, id, op, "complete")
    };
    receipt(&j, &result)?;
    root.advance(n + 1)?;
    Ok(result)
}
fn markers(j: &Dir, d: &Dir) -> Result<()> {
    for e in d.entries()? {
        let k = e?;
        let m = j.json(&format!("{k}.verified"))?;
        ensure(part(&m["kind"])? == k, "CONFLICT")?;
        // verified() already hashed the complete stage against its record.
        // Bind the EOF markers to those exact digests without a second book read.
        let rec = d.json("record.json")?;
        let expected = match k.as_str() {
            "record.json" => digest(&canonical(&rec)),
            "content" => sha(&rec["sha256"])?.to_string(),
            "cover" => sha(&rec["cover"]["sha256"])?.to_string(),
            _ => return Err(Fault("CONFLICT")),
        };
        ensure(
            m["sha256"] == expected && d.file(&k)?.metadata()?.len() == number(&m["length"])?,
            "CONFLICT",
        )?;
    }
    Ok(())
}
fn has_files(d: &Dir, depth: u8) -> Result<bool> {
    ensure(depth < 6, "LIMIT")?;
    for e in d.entries()? {
        let k = e?;
        if d.file(&k).is_ok() || has_files(&d.sub(&k)?, depth + 1)? {
            return Ok(true);
        }
    }
    Ok(false)
}
fn inventory(root: &Dir, id: &str, a: &V, request: &V, grant: Option<&gate::Grant>) -> Result<V> {
    let gated = grant.is_some();
    let public = grant.is_some_and(|g| !g.shared_writer());
    fields(a, &["cursor", "revision", "records", "stream"])?;
    let stream = a["stream"] == true;
    ensure(
        a.get("stream").is_none() || (stream && a["records"] == true && a.get("cursor").is_none()),
        "BAD_JSON",
    )?;
    let records = match a.get("records") {
        None => false,
        Some(V::Bool(v)) => *v,
        _ => return Err(Fault("BAD_JSON")),
    };
    let rev = root.revision()?;
    ensure(rev % 2 == 0, "BUSY")?;
    let cursor = if let Some(c) = a.get("cursor") {
        ensure(number(&a["revision"])? == rev, "STALE")?;
        string(c)?
    } else {
        ""
    };
    ensure(cursor.len() <= 1024, "LIMIT")?;
    // Index names once. Keep rows small until their output page is ready.
    let mut keys = std::collections::BTreeMap::new();
    let mut add = |key: String, v: V| -> Result<()> {
        if key.as_str() > cursor && (!public || v["kind"] == "object") {
            keys.insert(key, v);
            ensure(keys.len() <= 100_000, "LIMIT")?;
        }
        Ok(())
    };
    let objects = root.sub("objects")?;
    let mut groups = std::collections::BTreeMap::<String, Vec<String>>::new();
    for e in objects.entries()? {
        let name = e?;
        let (h, g) = name.split_once('.').ok_or(Fault("UNSUPPORTED_SCHEMA"))?;
        sha(&json!(h))?;
        uuid(&json!(g))?;
        groups.entry(h.into()).or_default().push(g.into());
        ensure(groups.len() <= 100_000, "LIMIT")?;
    }
    let life = root.sub("lifecycle")?;
    for e in life.entries()? {
        let h = e?;
        sha(&json!(h))?;
        groups.entry(h).or_default();
    }
    let sidecars = root.sub("sidecars")?;
    if !public {
        let stages = root.sub("staging")?;
        for e in stages.entries()? {
            let op = e?;
            if uuid(&json!(op)).is_ok() && stages.sub(&op)?.entries()?.next().is_none() {
                continue;
            }
            add(
                format!("staging/{op}"),
                json!({"kind":"leftover","entryDigest":digest(op.as_bytes())}),
            )?;
        }
    }
    for (h, gens) in groups {
        let chain = match lifecycle::chain(root, id, &h) {
            Ok(c) => c,
            Err(Fault("CONFLICT")) => {
                add(
                    format!("conflict/{h}"),
                    json!({"kind":"conflict","sha256":h}),
                )?;
                continue;
            }
            Err(e) => return Err(e),
        };
        if life.exists(&h)? {
            for e in life.sub(&h)?.entries()? {
                let name = e?;
                if name.starts_with(".pending-") {
                    add(format!("lifecycle/{h}/{name}"), json!({"kind":"leftover"}))?;
                }
            }
        }
        for (g, t) in &chain.retired {
            let hash = digest(&canonical(t));
            add(
                format!("lifecycle/{h}/{hash}.json"),
                json!({"kind":"lifecycle","sha256":h,"digest":hash,"head":chain.head == hash}),
            )?;
            if gated {
                let name = format!("{h}.{g}.json");
                if sidecars.exists(&name)? {
                    add(
                        format!("sidecars/{name}"),
                        json!({"kind":"leftover","sha256":h,"generationId":g}),
                    )?;
                }
                continue;
            }
            match root.descend(&["sidecars", &h, g], false) {
                Ok(side) if has_files(&side, 0)? => add(
                    format!("sidecars/{h}/{g}"),
                    json!({"kind":"leftover","sha256":h,"generationId":g}),
                )?,
                Ok(_) | Err(Fault("NOT_FOUND")) => {}
                Err(e) => return Err(e),
            }
        }
        if gens
            .iter()
            .filter(|g| !chain.retired.contains_key(*g))
            .count()
            > 1
        {
            ensure(records, "CONFLICT")?;
            add(
                format!("conflict/{h}"),
                json!({"kind":"conflict","sha256":h}),
            )?;
            continue;
        }
        for g in gens {
            let key = format!("objects/{h}.{g}");
            let obj = objects.sub(&format!("{h}.{g}"))?;
            if chain.retired.contains_key(&g) {
                if obj.entries()?.next().is_some() {
                    add(key, json!({"kind":"leftover","sha256":h,"generationId":g}))?;
                }
                continue;
            }
            let rec = obj.json("record.json");
            if let Ok(ref r) = rec {
                if r.get("predecessorTombstoneDigest") != Some(&chain.head) {
                    add(
                        format!("conflict/{h}"),
                        json!({"kind":"conflict","sha256":h}),
                    )?;
                    continue;
                }
            }
            let kind = if !obj.exists("content")? {
                "missingContent"
            } else {
                obj.file("content")?;
                match rec.and_then(|r| validate_record(&r, id, &h, &g)) {
                    Ok(()) => "object",
                    Err(Fault("NOT_FOUND")) => "missingRecord",
                    Err(_) => "malformedRecord",
                }
            };
            add(key, json!({"kind":kind,"sha256":h,"generationId":g}))?;
        }
    }
    let mut page = Vec::new();
    let mut last = String::new();
    let mut bytes = 0;
    let mut sent = 0usize;
    for (key, mut row) in keys {
        if gated && row["kind"] == "object" {
            let h = sha(&row["sha256"])?;
            let g = uuid(&row["generationId"])?;
            row["hasMetadata"] = json!(sidecars.exists(&format!("{h}.{g}.json"))?);
        }
        if records && row["kind"] == "object" {
            let h = sha(&row["sha256"])?;
            let g = uuid(&row["generationId"])?;
            let rec = objects.sub(&format!("{h}.{g}"))?.json("record.json")?;
            let present = !gated && sidecars.exists(h)?;
            row["sidecars"] = json!(present);
            row["record"] = rec;
        }
        let mut cost = canonical(&row).len() + 1;
        if cost > 60000 {
            row.as_object_mut()
                .ok_or(Fault("BAD_JSON"))?
                .remove("record");
            cost = canonical(&row).len() + 1;
        }
        if page.len() == 128 || bytes + cost > 60000 {
            ensure(root.revision()? == rev, "STALE")?;
            let part = json!({"entries":page,"cursor":last,"final":false,"revision":rev});
            if !stream {
                return Ok(part);
            }
            let frame =
                canonical(&json!({"protocol":"1.0","requestId":request,"ok":true,"result":part}));
            sent += frame.len();
            ensure(frame.len() <= MAX && sent <= 64 * 1024 * 1024, "LIMIT")?;
            use std::io::Write;
            let mut out = io::stdout().lock();
            out.write_all(&(frame.len() as u32).to_be_bytes())?;
            out.write_all(&frame)?;
            page.clear();
            bytes = 0;
        }
        last = key;
        page.push(row);
        bytes += cost;
    }
    ensure(root.revision()? == rev, "STALE")?;
    Ok(json!({"entries":page,"cursor":null,"final":true,"revision":rev}))
}
// A profile read can reconstruct one bounded envelope from immutable files.
type Reply = (V, Option<Box<dyn Read>>);
pub fn run(q: &V, r: &mut impl Read, readonly: bool, grant: Option<&gate::Grant>) -> Result<Reply> {
    let cmd = string(&q["command"])?;
    let a = &q["args"];
    ensure(a.is_object(), "BAD_JSON")?;
    if let Some(g) = grant {
        if cmd == "replace" || (cmd == "read" && profile::known(&a["kind"])) {
            fields(
                q,
                &[
                    "protocol",
                    "requestId",
                    "command",
                    "root",
                    "libraryId",
                    "args",
                ],
            )?;
            let root = Dir::root(g.path())?;
            if cmd == "replace" {
                root.writer_lease()?;
            }
            return profile::run(&root, uuid(&q["libraryId"])?, g, a, r, cmd == "replace");
        }
    } else if matches!(cmd, "version" | "capabilities") {
        fields(q, &["command", "protocol", "requestId", "args"])?;
        fields(a, &[])?;
        let mut operations = vec![
            "version",
            "capabilities",
            "status",
            "hash",
            "read",
            "stat",
            "scan",
            "list",
            "event list",
        ];
        if !readonly {
            operations.extend([
                "init",
                "stage",
                "commit",
                "event append",
                "delete",
                "cleanup",
            ]);
        }
        return Ok((
            json!({"version":env!("CARGO_PKG_VERSION"),"buildId":option_env!("DOXA_BUILD").unwrap_or("development"),"arch":std::env::consts::ARCH,"schema":3,"protocol":"1.0","timeMillis":now()?,"readOnly":readonly,"maxHeader":MAX,"operations":operations}),
            None,
        ));
    }
    let mutation = matches!(
        cmd,
        "init" | "stage" | "commit" | "event append" | "delete" | "cleanup"
    );
    if readonly {
        ensure(
            matches!(
                cmd,
                "stat" | "hash" | "scan" | "list" | "read" | "event list" | "status"
            ),
            "READ_ONLY",
        )?;
    }
    let mut allowed = vec![
        "protocol",
        "requestId",
        "command",
        "args",
        "libraryId",
        "root",
    ];
    let op = if mutation || cmd == "status" {
        allowed.push("operationId");
        uuid(&q["operationId"])?
    } else {
        ""
    };
    fields(q, &allowed)?;
    let id = uuid(&q["libraryId"])?;
    let root = Dir::root(string(&q["root"])?)?;
    // Grant changes serialize with publication. Do not hold the library lock
    // across incoming stage bytes. A revoked stage can never be committed.
    let _lock;
    let mut auth = V::Null;
    if let Some(g) = grant {
        let lock = root.lock(mutation)?;
        let caps = g.authorize(&root, id)?;
        let writer = g.shared_writer();
        let allowed = match cmd {
            "stat" | "capabilities" | "list" | "scan" => true,
            "read" => part(&a["kind"]).is_ok(),
            "hash" if a.get("stageId").is_none() => {
                part(&a["kind"]).is_ok() || (writer && a["kind"] == "membership")
            }
            "stage" | "hash" => writer && part(&a["kind"]).is_ok(),
            "delete" | "commit" | "status" if writer => {
                let scope = &a["scope"];
                let destructive = scope["action"] == "delete" && scope["files"].is_object();
                a.get("kind").is_none()
                    && a.get("position").is_none()
                    && a.get("manifestDigest").is_none()
                    && if destructive {
                        cmd != "commit" || a["finalizeOnly"] == true
                    } else {
                        cmd != "delete"
                            && scope["action"] == "publish"
                            && scope.get("files").is_none()
                    }
            }
            _ => false,
        };
        ensure(allowed, "DENIED")?;

        if cmd == "capabilities" {
            fields(a, &[])?;
            return Ok((caps, None));
        }
        auth = caps;
        if cmd == "stage" {
            root.writer_lease()?;
            ensure(root.revision()? % 2 == 0, "BUSY")?;
        }
        if !op.is_empty() {
            g.operation(&root, op, cmd)?;
        }
        if let Some(stage) = a.get("stageId") {
            ensure(cmd == "hash", "DENIED")?;
            g.operation(&root, uuid(stage)?, cmd)?;
        }
        _lock = if cmd == "stage" { None } else { Some(lock) };
    } else {
        if cmd == "init" {
            fields(a, &[])?;
            init(&root, id)?;
        }
        bind(&root, id)?;
        _lock = if cmd == "stage" {
            None
        } else {
            Some(root.lock(mutation)?)
        };
    }
    let rev = root.revision()?;
    let mut raw = None;
    let value = match cmd {
        "stat" | "init" => {
            fields(a, &[])?;
            let mut answer = json!({"libraryId":id,"revision":rev,"rootId":root.identity()?});
            if grant.is_some() {
                for k in ["accessRevision", "role", "isOwner", "accessModel"] {
                    answer[k] = auth[k].clone();
                }
            }
            answer
        }
        "stage" => {
            ensure(rev % 2 == 0, "BUSY")?;
            stage(&root, op, a, r)?
        }
        "event list" => {
            ensure(rev % 2 == 0, "BUSY")?;
            events::list(&root, id, a)?
        }
        "event append" => events::append(&root, id, op, a, cmd)?,
        "delete" | "cleanup" => lifecycle::destructive(&root, id, op, a, cmd, grant)?,
        "commit" if a["kind"] == "catalog" => commit_catalog(&root, op, a, rev)?,
        "commit" if a.get("position").is_some() => {
            ensure(rev % 2 == 0, "BUSY")?;
            events::position(&root, id, a)?
        }
        "commit" | "status" if a["scope"]["action"] == "append" => {
            events::append(&root, id, op, a, cmd)?
        }
        "commit" | "status"
            if a["scope"].get("files").is_some() || a.get("manifestDigest").is_some() =>
        {
            lifecycle::destructive(&root, id, op, a, cmd, grant)?
        }
        "commit" | "status" => {
            fields(a, &["scope", "finalizeOnly"])?;
            let finalize = match a.get("finalizeOnly") {
                Some(V::Bool(b)) => *b,
                None => false,
                _ => return Err(Fault("BAD_JSON")),
            };
            transaction(&root, id, op, &a["scope"], finalize, cmd == "status", grant)?
        }
        "list" | "scan" => inventory(&root, id, a, &q["requestId"], grant)?,
        "hash" if a["kind"] == "membership" => {
            fields(a, &["kind", "sha256", "generationId"])?;
            lifecycle::membership(&root, id, sha(&a["sha256"])?, uuid(&a["generationId"])?)?
        }
        "hash" | "read" => {
            ensure(rev % 2 == 0, "BUSY")?;
            let mut f = if a["kind"] == "catalog" {
                fields(a, &["kind", "slot", "expectedRevision"])?;
                ensure(number(&a["expectedRevision"])? == rev, "STALE")?;
                let slot = string(&a["slot"])?;
                ensure(matches!(slot, "current" | "alternate"), "BAD_JSON")?;
                let f = root.sub("catalog")?.file(slot)?;
                ensure(f.metadata()?.len() <= CATALOG_MAX, "LIMIT")?;
                f
            } else if matches!(a["kind"].as_str(), Some("segment" | "position")) {
                events::read(&root, id, a)?
            } else {
                let k = part(&a["kind"])?;
                let d = if cmd == "hash" && a.get("stageId").is_some() {
                    fields(a, &["stageId", "kind"])?;
                    root.sub("staging")?.sub(uuid(&a["stageId"])?)?
                } else {
                    fields(a, &["sha256", "generationId", "kind"])?;
                    let h = sha(&a["sha256"])?;
                    let g = uuid(&a["generationId"])?;
                    if grant.is_some_and(|v| !v.shared_writer()) {
                        let live = lifecycle::live(&root, id, h, g)?;
                        ensure(k != "cover" || live.get("cover").is_some(), "NOT_FOUND")?;
                    } else {
                        ensure(fence(&root, id, h, g)?.is_none(), "TOMBSTONED")?;
                        let c = lifecycle::chain(&root, id, h)?;
                        ensure(
                            lifecycle::current(&root, h, &c)?.as_deref() == Some(g),
                            "CONFLICT",
                        )?;
                    }
                    root.descend(&["objects", &format!("{h}.{g}")], false)?
                };
                d.file(k)?
            };
            let (h, n) = transfer(&f, io::sink())?;
            if cmd == "read" {
                use std::io::Seek;
                f.rewind()?;
                raw = Some(Box::new(f) as Box<dyn Read>);
            }
            json!({"sha256":h,"length":n})
        }
        _ => return Err(Fault("BAD_JSON")),
    };
    Ok((value, raw))
}
