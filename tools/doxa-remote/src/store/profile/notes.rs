//! Storage only. All queue reconciliation and choice of facts stay on the
//! client. A single revision and digest cover the complete sorted history.
use super::*;

const TARGET: usize = 16 * 1024;
const CHUNK_MAX: usize = TARGET + 256 * 1024;
const SEALS_MAX: usize = 512;
const HEAD_MAX: usize = 64 * 1024;

#[derive(Default)]
pub(super) struct Layout {
    hashes: Vec<V>,
    ids: BTreeSet<String>,
}

fn ordered(rows: &[V]) -> Result<()> {
    let mut previous = "";
    for row in rows {
        let id = v7(&row["eventId"])?;
        ensure(id > previous, "CONFLICT")?;
        previous = id;
    }
    Ok(())
}

fn sort(rows: &mut [V]) {
    rows.sort_unstable_by(|a, b| a["eventId"].as_str().cmp(&b["eventId"].as_str()));
}

fn name(hash: &str) -> String {
    format!("notes-{hash}.json")
}

impl Layout {
    pub(super) fn open(dir: &Dir, file: &mut V, bytes: &mut Vec<u8>, cap: usize) -> Result<Self> {
        let Some(sealed) = file.as_object_mut().and_then(|o| o.remove("sealed")) else {
            // An existing ordinary envelope is valid up to its logical cap.
            return Ok(Self::default());
        };
        ensure(bytes.len() <= HEAD_MAX, "LIMIT")?;
        let V::Array(hashes) = sealed else {
            return Err(Fault("BAD_JSON"));
        };
        ensure(!hashes.is_empty() && hashes.len() <= SEALS_MAX, "LIMIT")?;
        let mut seen = BTreeSet::new();
        let mut ids = BTreeSet::new();
        let mut size = canonical(&file["payload"]).len();
        ensure(size < TARGET, "LIMIT")?;
        let rows = file["payload"].as_array_mut().ok_or(Fault("BAD_JSON"))?;
        ordered(rows)?;
        // Joining two arrays removes a closing and opening bracket, then
        // adds one comma only when both arrays are nonempty.
        if rows.is_empty() {
            size -= 1;
        }
        for value in &hashes {
            let hash = sha(value)?;
            ensure(seen.insert(hash), "CONFLICT")?;
            let mut raw = Vec::new();
            dir.file(&name(hash))?
                .take(CHUNK_MAX as u64 + 1)
                .read_to_end(&mut raw)?;
            ensure((TARGET..=CHUNK_MAX).contains(&raw.len()), "LIMIT")?;
            size += raw.len() - 1;
            ensure(size <= cap, "LIMIT")?;
            ensure(digest(&raw) == hash, "HASH_MISMATCH")?;
            let V::Array(chunk) = parse_payload(&raw, CHUNK_MAX)? else {
                return Err(Fault("BAD_JSON"));
            };
            ordered(&chunk)?;
            let last = chunk.last().ok_or(Fault("BAD_JSON"))?;
            ensure(raw.len() - canonical(last).len() - 1 < TARGET, "CONFLICT")?;
            for row in chunk {
                ensure(ids.insert(v7(&row["eventId"])?.to_owned()), "CONFLICT")?;
                rows.push(row);
            }
        }
        // The caller validates the full envelope, including cross-chunk
        // duplicates, version links, identities, digest and event sizes.
        sort(rows);
        *bytes = canonical(file);
        ensure(bytes.len() <= cap, "LIMIT")?;
        Ok(Self { hashes, ids })
    }

    pub(super) fn seal(mut self, dir: &Dir, mut file: V) -> Result<Vec<u8>> {
        let V::Array(rows) = file["payload"].take() else {
            return Err(Fault("BAD_JSON"));
        };
        let mut tail = Vec::new();
        let mut size = 2;
        for row in rows {
            // The full append-only check already proved that every sealed
            // event is present with its original bytes.
            if self.ids.contains(v7(&row["eventId"])?) {
                continue;
            }
            size += canonical(&row).len() + usize::from(!tail.is_empty());
            tail.push(row);
            if size >= TARGET {
                ensure(self.hashes.len() < SEALS_MAX && size <= CHUNK_MAX, "LIMIT")?;
                let chunk = canonical(&V::Array(std::mem::take(&mut tail)));
                let hash = digest(&chunk);
                put_chunk(dir, &hash, &chunk)?;
                self.hashes.push(V::String(hash));
                size = 2;
            }
        }
        file["payload"] = V::Array(tail);
        if !self.hashes.is_empty() {
            file["sealed"] = V::Array(self.hashes);
        }
        let head = canonical(&file);
        ensure(head.len() <= HEAD_MAX, "LIMIT")?;
        Ok(head)
    }
}

fn put_chunk(dir: &Dir, hash: &str, bytes: &[u8]) -> Result<()> {
    let target = name(hash);
    if dir.exists(&target)? {
        check_file(&dir.file(&target)?, hash, bytes.len() as u64)?;
        return dir.sync();
    }
    let (tmp, mut file) = temporary(dir)?;
    let result = (|| {
        write(&mut file, bytes)?;
        sync(&file)?;
        check_file(&dir.file(&tmp)?, hash, bytes.len() as u64)?;
        dir.publish(&tmp, dir, &target)
    })();
    if result.is_err() && dir.exists(&tmp).unwrap_or(false) {
        let _ = dir.unlink_confirmed(&tmp);
    }
    result
}

pub(super) fn expand(proposal: &mut V, old: &mut Stored, cap: usize) -> Result<()> {
    let payload = &mut proposal["payload"];
    ensure(
        old.bytes.len() + canonical(payload).len() - 1 <= cap,
        "LIMIT",
    )?;
    let rows = payload.as_array_mut().ok_or(Fault("BAD_JSON"))?;
    ordered(rows)?;
    rows.append(old.rows.as_array_mut().ok_or(Fault("BAD_JSON"))?);
    sort(rows);
    ordered(rows)?;
    let hash = digest(&canonical(payload));
    proposal["payloadDigest"] = V::String(hash);
    Ok(())
}
