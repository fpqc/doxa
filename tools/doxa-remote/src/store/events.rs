use super::*;
use std::collections::BTreeMap;
const CAP: usize = 4 * 1024 * 1024;
pub(super) fn v7(v: &V) -> Result<&str> {
    let s = uuid(v)?;
    ensure(s.as_bytes()[14] == b'7', "BAD_JSON")?;
    Ok(s)
}
pub(super) fn device(v: &V) -> Result<&str> {
    let s = uuid(v)?;
    ensure(s.as_bytes()[14] == b'4', "BAD_JSON")?;
    Ok(s)
}
fn locator(v: &V) -> Result<()> {
    ensure(v.as_object().is_some_and(|o| !o.is_empty()), "BAD_JSON")
}
pub(super) fn position_valid(v: &V, id: &str, h: &str, g: &str, dev: &str) -> Result<u64> {
    fields(
        v,
        &[
            "schema",
            "libraryId",
            "bookHash",
            "generationId",
            "deviceId",
            "sequence",
            "updatedAtMillis",
            "locator",
            "format",
            "page",
            "fraction",
        ],
    )?;
    ensure(
        v["schema"] == 3
            && v["libraryId"] == id
            && v["bookHash"] == h
            && v["generationId"] == g
            && v["deviceId"] == dev,
        "CONFLICT",
    )?;
    ensure(canonical(v).len() <= 16384, "LIMIT")?;
    number(&v["updatedAtMillis"])?;
    locator(&v["locator"])?;
    ensure(!string(&v["format"])?.is_empty(), "BAD_JSON")?;
    if let Some(p) = v.get("page") {
        number(p)?;
    }
    if let Some(p) = v.get("fraction") {
        let s = string(p)?;
        ensure(
            s == "0"
                || s == "1"
                || s.strip_prefix("0.")
                    .is_some_and(|t| !t.is_empty() && t.bytes().all(|b| b.is_ascii_digit())),
            "BAD_JSON",
        )?;
    }
    let n = number(&v["sequence"])?;
    ensure(n > 0, "BAD_JSON")?;
    Ok(n)
}
pub(super) fn position(root: &Dir, id: &str, a: &V) -> Result<V> {
    fields(a, &["position", "previousSequence"])?;
    let v = &a["position"];
    let h = sha(&v["bookHash"])?;
    let g = v7(&v["generationId"])?;
    let dev = device(&v["deviceId"])?;
    let rec = lifecycle::live(root, id, h, g)?;
    let n = position_valid(v, id, h, g, dev)?;
    ensure(v["format"] == rec["format"], "CONFLICT")?;
    let d = root.descend(&["sidecars", h, g, dev], true)?;
    let bytes = canonical(v);
    let result = json!({"sequence":n,"sha256":digest(&bytes)});
    let mut seq = 0;
    if d.exists("position.json")? {
        let old = d.json("position.json")?;
        seq = position_valid(&old, id, h, g, dev)?;
        if seq == n {
            ensure(old == *v, "CONFLICT")?;
            d.sync()?;
            return Ok(result);
        }
    }
    ensure(seq == number(&a["previousSequence"])? && n > seq, "STALE")?;
    d.replace_position(&bytes)?;
    Ok(result)
}

#[derive(Default)]
pub(super) struct Index {
    // Book-wide structural evidence only. No clocks or merge winners.
    ids: BTreeMap<String, (String, String, String)>,
    refs: Vec<(String, String, String)>,
    items: BTreeMap<String, u64>,
    entries: Vec<V>,
}
impl Index {
    fn event(&mut self, row: &V, env: &V, n: u64) -> Result<()> {
        fields(row, &["event", "digest"])?;
        let e = &row["event"];
        let b = canonical(e);
        ensure(b.len() <= 256 * 1024, "LIMIT")?;
        ensure(row["digest"] == digest(&b), "HASH_MISMATCH")?;
        self.event_body(e, env, n, sha(&row["digest"])?)
    }

    pub(super) fn event_body(&mut self, e: &V, env: &V, n: u64, hash: &str) -> Result<()> {
        fields(
            e,
            &[
                "schema",
                "libraryId",
                "bookHash",
                "generationId",
                "deviceId",
                "eventId",
                "sequence",
                "kind",
                "itemId",
                "createdAtMillis",
                "updatedAtMillis",
                "payload",
            ],
        )?;
        for k in [
            "schema",
            "libraryId",
            "bookHash",
            "generationId",
            "deviceId",
        ] {
            ensure(e[k] == env[k], "CONFLICT")?;
        }
        let key = v7(&e["eventId"])?;
        let item = v7(&e["itemId"])?;
        let created = number(&e["createdAtMillis"])?;
        ensure(
            number(&e["updatedAtMillis"])? >= created && e["sequence"] == n,
            "CONFLICT",
        )?;
        ensure(
            *self.items.entry(item.into()).or_insert(created) == created,
            "CONFLICT",
        )?;
        let kind = string(&e["kind"])?;
        ensure(
            self.ids
                .insert(key.into(), (item.into(), kind.into(), hash.into()))
                .is_none(),
            "CONFLICT",
        )?;
        let p = &e["payload"];
        match kind {
            "bookmark" | "highlight" | "annotation" => {
                fields(p, &["action", "fields", "deletedAtMillis"])?;
                match string(&p["action"])? {
                    "create" | "edit" => {
                        let state = &p["fields"];
                        ensure(
                            p.get("deletedAtMillis").is_none()
                                && state.as_object().is_some_and(|s| !s.is_empty()),
                            "BAD_JSON",
                        )?;
                        if p["action"] == "create" || state.get("locator").is_some() {
                            locator(&state["locator"])?;
                        }
                    }
                    "delete" => ensure(
                        p["deletedAtMillis"] == e["updatedAtMillis"] && p.get("fields").is_none(),
                        "BAD_JSON",
                    )?,
                    _ => return Err(Fault("BAD_JSON")),
                }
            }
            "note" => {
                fields(
                    p,
                    &["versionId", "text", "supersedes", "parentId", "replyId"],
                )?;
                ensure(
                    p["versionId"] == key
                        && p.get("text").is_some_and(|v| v.is_null() || v.is_string()),
                    "BAD_JSON",
                )?;
                for k in ["parentId", "replyId"] {
                    if let Some(v) = p.get(k) {
                        v7(v)?;
                    }
                }
                let mut prev = "";
                for v in p["supersedes"].as_array().ok_or(Fault("BAD_JSON"))? {
                    let r = v7(v)?;
                    ensure(r > prev && r != key, "CONFLICT")?;
                    prev = r;
                    ensure(self.refs.len() < 262144, "LIMIT")?;
                    self.refs.push((item.into(), key.into(), r.into()));
                }
            }
            "metadata" => {
                fields(p, &["origin", "fields"])?;
                ensure(
                    matches!(p["origin"].as_str(), Some("user" | "reextracted")),
                    "BAD_JSON",
                )?;
                let m = &p["fields"];
                fields(
                    m,
                    &[
                        "title",
                        "authors",
                        "language",
                        "series",
                        "seriesIndex",
                        "description",
                    ],
                )?;
                ensure(!m.as_object().unwrap().is_empty(), "BAD_JSON")?;
                for (k, v) in m.as_object().unwrap() {
                    ensure(
                        v.is_null()
                            || if k == "authors" {
                                v.as_array().is_some_and(|a| a.iter().all(V::is_string))
                            } else {
                                v.is_string()
                            },
                        "BAD_JSON",
                    )?;
                }
            }
            "visibility" => {
                fields(p, &["hidden"])?;
                ensure(p["hidden"].is_boolean(), "BAD_JSON")?;
            }
            "provenance" => {
                fields(p, &["kind", "id"])?;
                for k in ["kind", "id"] {
                    ensure((1..=4096).contains(&string(&p[k])?.len()), "BAD_JSON")?;
                }
            }
            _ => return Err(Fault("BAD_JSON")),
        }
        Ok(())
    }
    pub(super) fn references(&self) -> Result<()> {
        // Reject self-sustaining supersession cycles without recursive traversal.
        let mut inbound = BTreeMap::<&str, usize>::new();
        let mut edges = BTreeMap::<&str, Vec<&str>>::new();
        for (item, key, r) in &self.refs {
            inbound.entry(key).or_default();
            *inbound.entry(r).or_default() += 1;
            edges.entry(key).or_default().push(r);
            ensure(
                self.ids
                    .get(r)
                    .is_some_and(|(i, k, _)| i == item && k == "note"),
                "CONFLICT",
            )?;
        }
        let mut ready: Vec<_> = inbound
            .iter()
            .filter_map(|(&k, &n)| (n == 0).then_some(k))
            .collect();
        let mut visited = 0;
        while let Some(k) = ready.pop() {
            visited += 1;
            if let Some(parents) = edges.get(k) {
                for r in parents {
                    let count = inbound.get_mut(r).ok_or(Fault("CONFLICT"))?;
                    *count -= 1;
                    if *count == 0 {
                        ready.push(*r);
                    }
                }
            }
        }
        ensure(visited == inbound.len(), "CONFLICT")
    }
}

#[derive(Default)]
struct Stream {
    ordinal: u64,
    sequence: u64,
    sealed: V,
    tail: V,
    batch: Vec<V>,
    bytes: usize,
}
fn decode(d: &Dir, k: &str) -> Result<V> {
    let mut bytes = Vec::new();
    d.file(k)?.take(CAP as u64 + 1).read_to_end(&mut bytes)?;
    parse_limit(&bytes, CAP)
}
fn descriptor(env: &V) -> Result<V> {
    let hash = digest(&canonical(env));
    let n = number(&env["ordinal"])?;
    let first = number(&env["firstSequence"])?;
    let last = number(&env["lastSequence"])?;
    let sealed = env["kind"] == "sealed";
    let key = if sealed {
        format!("{n}-{hash}.json")
    } else {
        format!("{first}-{last}-{hash}.json")
    };
    Ok(
        json!({"kind":env["kind"],"deviceId":env["deviceId"],"ordinal":n,"firstSequence":first,"lastSequence":last,"sha256":hash,"name":key,"previousSealed":env["previousSealed"],"previousBatch":env["previousBatch"]}),
    )
}
impl Stream {
    fn accept(&mut self, idx: &mut Index, env: &V, dev: &str) -> Result<V> {
        fields(
            env,
            &[
                "schema",
                "libraryId",
                "generationId",
                "bookHash",
                "deviceId",
                "ordinal",
                "firstSequence",
                "lastSequence",
                "kind",
                "previousSealed",
                "previousBatch",
                "events",
            ],
        )?;
        ensure(
            env["schema"] == 3
                && env["deviceId"] == dev
                && env["ordinal"] == self.ordinal
                && env.get("previousSealed") == Some(&self.sealed)
                && env.get("previousBatch") == Some(&self.tail),
            "CONFLICT",
        )?;
        let events = env["events"].as_array().ok_or(Fault("BAD_JSON"))?;
        ensure(!events.is_empty() && events.len() <= 512, "LIMIT")?;
        let info = descriptor(env)?;
        let first = number(&env["firstSequence"])?;
        let last = number(&env["lastSequence"])?;
        ensure(
            first > 0 && first + events.len() as u64 == last + 1,
            "CONFLICT",
        )?;
        match string(&env["kind"])? {
            "batch" => {
                ensure(first == self.sequence + 1, "STALE")?;
                ensure(self.batch.len() + events.len() <= 512, "LIMIT")?;
                for row in events {
                    self.sequence += 1;
                    idx.event(row, env, self.sequence)?;
                    self.bytes += canonical(row).len() + 1;
                    ensure(self.bytes <= CAP, "LIMIT")?;
                    self.batch.push(row.clone());
                }
                self.tail = info["sha256"].clone();
                // A complete seal including its final batch commitment must fit.
                let mut seal = env.clone();
                seal["kind"] = json!("sealed");
                seal["firstSequence"] = json!(last + 1 - self.batch.len() as u64);
                seal["previousBatch"] = self.tail.clone();
                seal["events"] = json!([]);
                ensure(canonical(&seal).len() + self.bytes - 1 <= CAP, "LIMIT")?;
            }
            "sealed" => {
                ensure(events == &self.batch && last == self.sequence, "CONFLICT")?;
                self.sealed = info["sha256"].clone();
                self.ordinal += 1;
                self.tail = V::Null;
                self.batch.clear();
                self.bytes = 0;
            }
            _ => return Err(Fault("BAD_JSON")),
        }
        idx.entries.push(info.clone());
        Ok(info)
    }
}
fn binding(v: &V, id: &str, h: &str, g: &str) -> Result<()> {
    ensure(
        v["libraryId"] == id && v["bookHash"] == h && v["generationId"] == g,
        "CONFLICT",
    )
}
fn index(root: &Dir, id: &str, h: &str, g: &str, target: &str) -> Result<(Index, Stream)> {
    lifecycle::readable(root, id, h, g)?;
    let mut idx = Index::default();
    let mut selected = Stream::default();
    let book = match root.descend(&["sidecars", h, g], false) {
        Err(Fault("NOT_FOUND")) => return Ok((idx, selected)),
        r => r?,
    };
    let mut devices = book.entries()?.take(4097).collect::<Result<Vec<_>>>()?;
    ensure(devices.len() <= 4096, "LIMIT")?;
    devices.sort();
    for dev in devices {
        device(&json!(dev))?;
        let d = book.sub(&dev)?;
        let mut state = Stream::default();
        let mut ordered = BTreeMap::new();
        for kind in ["tails", "sealed"] {
            if !d.exists(kind)? {
                continue;
            }
            let area = d.sub(kind)?;
            for e in area.entries()? {
                let k = e?;
                if kind == "sealed" {
                    let ord = k
                        .split('-')
                        .next()
                        .unwrap()
                        .parse::<u64>()
                        .map_err(|_| Fault("CONFLICT"))?;
                    ensure(ordered.insert((ord, u64::MAX), k).is_none(), "CONFLICT")?;
                } else {
                    let ord = k.parse::<u64>().map_err(|_| Fault("CONFLICT"))?;
                    ensure(ord.to_string() == k, "CONFLICT")?;
                    for f in area.sub(&k)?.entries()? {
                        let file = f?;
                        let n = file
                            .split('-')
                            .next()
                            .unwrap()
                            .parse::<u64>()
                            .map_err(|_| Fault("CONFLICT"))?;
                        ensure(
                            n <= SAFE && ordered.insert((ord, n), file).is_none(),
                            "CONFLICT",
                        )?;
                    }
                }
            }
        }
        for ((ord, n), k) in ordered {
            let sealed = n == u64::MAX;
            let dir = if sealed {
                d.sub("sealed")?
            } else {
                d.descend(&["tails", &ord.to_string()], false)?
            };
            let env = decode(&dir, &k)?;
            binding(&env, id, h, g)?;
            let info = state.accept(&mut idx, &env, &dev)?;
            ensure(
                info["name"] == k && info["ordinal"] == ord && (env["kind"] == "sealed") == sealed,
                "CONFLICT",
            )?;
        }
        if dev == target {
            selected = state;
        }
    }
    idx.references()?;
    Ok((idx, selected))
}

fn location(root: &Dir, h: &str, g: &str, info: &V, create: bool) -> Result<Dir> {
    let d = root.descend(&["sidecars", h, g, device(&info["deviceId"])?], create)?;
    if info["kind"] == "sealed" {
        d.descend(&["sealed"], create)
    } else {
        d.descend(&["tails", &number(&info["ordinal"])?.to_string()], create)
    }
}
pub(super) fn append(root: &Dir, id: &str, op: &str, a: &V, cmd: &str) -> Result<V> {
    fields(a, &["scope", "finalizeOnly"])?;
    let s = &a["scope"];
    fields(
        s,
        &[
            "action",
            "sha256",
            "generationId",
            "deviceId",
            "segmentDigest",
            "expectedRevision",
        ],
    )?;
    let h = sha(&s["sha256"])?;
    let g = v7(&s["generationId"])?;
    let dev = device(&s["deviceId"])?;
    let hash = sha(&s["segmentDigest"])?;
    let n = number(&s["expectedRevision"])?;
    let rev = root.revision()?;
    ensure(n % 2 == 0 && s["action"] == "append", "BAD_JSON")?;
    let inspect = cmd == "status";
    let finalize = cmd == "commit";
    let (mut idx, mut stream) = index(root, id, h, g, dev)?;
    let found = idx
        .entries
        .iter()
        .find(|v| v["sha256"] == hash && v["deviceId"] == dev)
        .cloned();
    let ops = root.sub("operations")?;
    if inspect && !ops.exists(op)? {
        return Ok(json!({"state":"absent"}));
    }
    let j = ops.sub(op)?;
    if !inspect {
        j.lock_operation()?;
    }
    let intent = json!({"libraryId":id,"operationId":op,"scope":s});
    let begun = j.exists("intent.json")?;
    if begun {
        ensure(j.json("intent.json")? == intent, "CONFLICT")?;
    }
    let proof = |state: &str| json!({"state":state,"operationId":op,"scopeDigest":digest(&canonical(s)),"segmentDigest":hash});
    if j.exists("receipt.json")? {
        let v = j.json("receipt.json")?;
        let mut unused = proof("aborted");
        unused["beforeDirty"] = json!(true);
        if begun && v == unused {
            return Ok(v);
        }
        ensure(
            begun && (v == proof("aborted") || (found.is_some() && v == proof("complete"))),
            "CONFLICT",
        )?;
        if rev >= n + 2 || v["state"] == "aborted" && rev == n {
            return Ok(v);
        }
    }
    if inspect {
        return Ok(proof(if found.is_some() {
            "published"
        } else if j.exists("segment.verified")? {
            "verified"
        } else {
            "staging"
        }));
    }
    let staging = root.sub("staging")?;
    if finalize {
        if begun && rev == n && a["finalizeOnly"] == true && found.is_none() {
            let mut v = proof("aborted");
            v["beforeDirty"] = json!(true);
            receipt(&j, &v)?;
            return Ok(v);
        }
        ensure(
            a["finalizeOnly"] == true && begun && rev == n + 1,
            "INDETERMINATE",
        )?;
        unique_intent(&ops, op, n)?;
        if let Some(info) = found {
            location(root, h, g, &info, false)?.sync()?;
            staging.sub(op)?.sync()?;
        } else {
            let d = staging.sub(op)?;
            let env = decode(&d, "segment")?;
            ensure(digest(&canonical(&env)) == hash, "INDETERMINATE")?;
            binding(&env, id, h, g)?;
            stream.accept(&mut idx, &env, dev)?;
            idx.references()?;
            let v = proof("aborted");
            receipt(&j, &v)?;
            root.advance(n + 1)?;
            return Ok(v);
        }
    } else {
        ensure(rev % 2 == 0, "BUSY")?;
        if found.is_some() {
            return Ok(proof("complete"));
        }
        ensure(rev == n, "STALE")?;
        let d = staging.sub(op)?;
        let m = j.json("segment.verified")?;
        ensure(
            m["sha256"] == hash && m["kind"] == "segment" && d.entries()?.count() == 1,
            "CONFLICT",
        )?;
        let env = decode(&d, "segment")?;
        binding(&env, id, h, g)?;
        ensure(digest(&canonical(&env)) == hash, "HASH_MISMATCH")?;
        let info = stream.accept(&mut idx, &env, dev)?;
        idx.references()?;
        let target = location(root, h, g, &info, true)?;
        unique_intent(&ops, op, n)?;
        if !begun {
            j.put("intent.json", &canonical(&intent))?;
        }
        root.advance(n)?;
        point(if info["kind"] == "sealed" {
            "seal"
        } else {
            "batch"
        })?;
        d.publish("segment", &target, string(&info["name"])?)?;
        point("event-published")?;
    }
    let v = proof("complete");
    receipt(&j, &v)?;
    root.advance(n + 1)?;
    Ok(v)
}
pub(super) fn list(root: &Dir, id: &str, a: &V) -> Result<V> {
    fields(
        a,
        &[
            "sha256",
            "generationId",
            "deviceId",
            "afterSequence",
            "positions",
            "cursor",
            "revision",
        ],
    )?;
    let h = sha(&a["sha256"])?;
    let g = v7(&a["generationId"])?;
    let dev = a.get("deviceId").map(device).transpose()?.unwrap_or("");
    let rev = root.revision()?;
    let after = a.get("afterSequence").map(number).transpose()?.unwrap_or(0);
    // A device can have a position without ever creating an annotation.
    let positions = match a.get("positions") {
        None => false,
        Some(V::Bool(v)) => *v,
        _ => return Err(Fault("BAD_JSON")),
    };
    let rows = if positions {
        lifecycle::readable(root, id, h, g)?;
        let mut rows = Vec::new();
        match root.descend(&["sidecars", h, g], false) {
            Ok(book) => {
                let mut devices = book.entries()?.take(4097).collect::<Result<Vec<_>>>()?;
                ensure(devices.len() <= 4096, "LIMIT")?;
                devices.sort();
                for name in devices {
                    device(&json!(name))?;
                    let d = book.sub(&name)?;
                    if d.exists("position.json")? {
                        let value = d.json("position.json")?;
                        let n = position_valid(&value, id, h, g, &name)?;
                        let bytes = canonical(&value);
                        rows.push(json!({"deviceId":name,"kind":"position","lastSequence":n,"sha256":digest(&bytes),"length":bytes.len()}));
                    }
                }
            }
            Err(Fault("NOT_FOUND")) => {}
            Err(e) => return Err(e),
        }
        rows
    } else {
        index(root, id, h, g, dev)?.0.entries
    };
    let tag = digest(&canonical(&json!([id, h, g, dev, after, rev, positions])));
    let mut offset = 0usize;
    if let Some(v) = a.get("cursor") {
        ensure(a["revision"] == rev, "STALE")?;
        let token = string(v)?;
        ensure(token.len() <= 1024, "LIMIT")?;
        let (key, pos) = token.split_once(':').ok_or(Fault("BAD_JSON"))?;
        ensure(key == tag, "STALE")?;
        offset = pos.parse().map_err(|_| Fault("BAD_JSON"))?;
    }
    let mut entries = Vec::new();
    let mut bytes = 0;
    let mut more = false;
    let mut skip = offset;
    for e in rows {
        if (!dev.is_empty() && e["deviceId"] != dev) || number(&e["lastSequence"])? <= after {
            continue;
        }
        if skip > 0 {
            skip -= 1;
            continue;
        }
        bytes += canonical(&e).len();
        if entries.len() == 128 || bytes > MAX - 2048 {
            more = true;
            break;
        }
        entries.push(e);
    }
    ensure(skip == 0, "STALE")?;
    let next = more.then(|| format!("{tag}:{}", offset + entries.len()));
    Ok(json!({"entries":entries,"revision":rev,"cursor":next,"final":!more}))
}
pub(super) fn read(root: &Dir, id: &str, a: &V) -> Result<File> {
    let h = sha(&a["sha256"])?;
    let g = v7(&a["generationId"])?;
    let dev = device(&a["deviceId"])?;
    if a["kind"] == "position" {
        fields(a, &["kind", "sha256", "generationId", "deviceId"])?;
        lifecycle::readable(root, id, h, g)?;
        let d = root.descend(&["sidecars", h, g, dev], false)?;
        position_valid(&d.json("position.json")?, id, h, g, dev)?;
        return d.file("position.json");
    }
    fields(
        a,
        &[
            "kind",
            "sha256",
            "generationId",
            "deviceId",
            "segmentDigest",
        ],
    )?;
    let hash = sha(&a["segmentDigest"])?;
    let (idx, _) = index(root, id, h, g, dev)?;
    let info = idx
        .entries
        .iter()
        .find(|v| v["sha256"] == hash && v["deviceId"] == dev)
        .ok_or(Fault("NOT_FOUND"))?;
    location(root, h, g, info, false)?.file(string(&info["name"])?)
}
