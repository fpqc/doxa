use super::*;
use std::collections::BTreeMap;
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
#[derive(Default)]
pub(super) struct Index {
    // Book-wide structural evidence only. No clocks or merge winners.
    ids: BTreeMap<String, (String, String, String)>,
    refs: Vec<(String, String, String)>,
    items: BTreeMap<String, u64>,
}
impl Index {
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
