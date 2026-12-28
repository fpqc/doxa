//! Gate-only, whole-file conditional writes. Publication shares the revocation
//! and lifecycle lock, but never advances the shared object inventory token.
use super::*;
use events::{device, v7};
use std::collections::{BTreeMap, BTreeSet};
use std::io::Seek;

fn limit(kind: &str) -> Result<usize> {
    match kind {
        "progress" => Ok(256 * 1024),
        "notes" | "metadata" | "bookshelves" => Ok(8 * 1024 * 1024),
        "ink" => Ok(32 * 1024 * 1024),
        "visibility" => Ok(1024 * 1024),
        _ => Err(Fault("DENIED")),
    }
}

pub(super) fn known(v: &V) -> bool {
    v.as_str().is_some_and(|s| limit(s).is_ok())
}

struct Address<'a> {
    library: &'a str,
    profile: &'a str,
    kind: &'a str,
    hash: &'a str,
    generation: &'a str,
    cap: usize,
}

impl Address<'_> {
    fn live(&self, root: &Dir) -> Result<V> {
        ensure(root.revision()? % 2 == 0, "BUSY")?;
        if self.kind == "bookshelves" {
            return Ok(V::Null);
        }
        let record = lifecycle::live(root, self.library, self.hash, self.generation)?;
        Ok(record["format"].clone())
    }

    fn directory(&self, root: &Dir, create: bool) -> Result<Dir> {
        if self.kind == "metadata" {
            return root.sub("sidecars");
        }
        let profile = root.descend(&["profiles", self.profile], false)?;
        if self.kind == "bookshelves" {
            return Ok(profile);
        }
        profile
            .sub("books")?
            .descend(&[self.hash, self.generation], create)
    }

    fn name(&self) -> String {
        if self.kind == "metadata" {
            format!("{}.{}.json", self.hash, self.generation)
        } else {
            format!("{}.json", self.kind)
        }
    }

    fn validate(&self, bytes: &[u8], format: &V) -> Result<Snapshot> {
        let file = parse_limit(bytes, self.cap)?;
        let mut keys = vec![
            "schema",
            "libraryId",
            "revision",
            "kind",
            "payload",
            "payloadDigest",
        ];
        if self.kind != "metadata" {
            keys.push("profileId");
            ensure(file["profileId"] == self.profile, "DENIED")?;
        }
        if self.kind != "bookshelves" {
            keys.extend(["bookHash", "generationId"]);
            ensure(
                file["bookHash"] == self.hash && file["generationId"] == self.generation,
                "CONFLICT",
            )?;
        }
        fields(&file, &keys)?;
        ensure(file["schema"] == 4, "UNSUPPORTED_SCHEMA")?;
        ensure(
            file["libraryId"] == self.library && file["kind"] == self.kind,
            "CONFLICT",
        )?;
        let revision = number(&file["revision"])?;
        let rows = file["payload"].as_array().ok_or(Fault("BAD_JSON"))?;
        ensure(revision > 0 && !rows.is_empty(), "BAD_JSON")?;
        let payload_digest = digest(&canonical(&file["payload"]));
        ensure(file["payloadDigest"] == payload_digest, "HASH_MISMATCH")?;

        let mut history = BTreeMap::new();
        let mut memberships = BTreeMap::new();
        let mut created = BTreeSet::new();
        let mut index = events::Index::default();
        let mut previous = "";
        for row in rows {
            let dev = device(&row["deviceId"])?;
            let sequence = number(&row["sequence"])?;
            ensure(sequence > 0, "BAD_JSON")?;
            let bytes = canonical(row);
            let hash = digest(&bytes);
            let key = match self.kind {
                "progress" => {
                    events::position_valid(row, self.library, self.hash, self.generation, dev)?;
                    ensure(row["format"] == *format, "CONFLICT")?;
                    dev
                }
                "bookshelves" => {
                    let event = v7(&row["eventId"])?;
                    if let Some(book) = shelf_event(row, &mut created)? {
                        memberships.insert(event.to_owned(), book);
                    }
                    event
                }
                _ => {
                    ensure(bytes.len() <= 256 * 1024, "LIMIT")?;
                    validate_kind(self.kind, row)?;
                    let env = json!({"schema":3,"libraryId":self.library,"bookHash":self.hash,
                        "generationId":self.generation,"deviceId":dev});
                    index.event_body(row, &env, sequence, &hash)?;
                    v7(&row["eventId"])?
                }
            };
            // Match Kotlin's canonical union order, including unique keys.
            ensure(key > previous, "CONFLICT")?;
            previous = key;
            history.insert(key.to_owned(), (sequence, hash));
        }
        index.references()?;
        Ok(Snapshot {
            revision,
            payload_digest,
            history,
            memberships,
        })
    }

    fn load(&self, dir: &Dir, format: &V) -> Result<Option<(File, V, Snapshot)>> {
        let name = self.name();
        if !dir.exists(&name)? {
            return Ok(None);
        }
        let mut file = dir.file(&name)?;
        let mut bytes = Vec::new();
        (&mut file)
            .take(self.cap as u64 + 1)
            .read_to_end(&mut bytes)?;
        let snapshot = self.validate(&bytes, format)?;
        file.rewind()?;
        Ok(Some((
            file,
            json!({"length":bytes.len(),"sha256":digest(&bytes)}),
            snapshot,
        )))
    }
}

fn validate_kind(kind: &str, row: &V) -> Result<()> {
    let allowed = match (kind, string(&row["kind"])?) {
        ("metadata", "metadata")
        | ("visibility", "visibility")
        | ("notes", "bookmark" | "highlight" | "note") => true,
        ("notes" | "ink", "annotation") => {
            let payload = &row["payload"];
            match payload["fields"].get("kind") {
                Some(k) if kind == "ink" => k == "INK",
                Some(k) => matches!(k.as_str(), Some("TEXT" | "HIGHLIGHT")),
                None => payload["action"] != "create",
            }
        }
        _ => false,
    };
    ensure(allowed, "CONFLICT")
}

fn shelf_event<'a>(
    row: &'a V,
    created: &mut BTreeSet<&'a str>,
) -> Result<Option<(String, String)>> {
    let mut keys = vec![
        "eventId",
        "deviceId",
        "sequence",
        "acceptedAtMillis",
        "shelfId",
        "action",
    ];
    let shelf = v7(&row["shelfId"])?;
    number(&row["acceptedAtMillis"])?;
    let action = string(&row["action"])?;
    if matches!(action, "create" | "rename") {
        keys.push("name");
        // Match Kotlin Char.isWhitespace, including the four ASCII separators.
        ensure(
            string(&row["name"])?.chars().any(|c| {
                !(matches!(c, '\u{1c}'..='\u{1f}') || (c.is_whitespace() && c != '\u{85}'))
            }),
            "BAD_JSON",
        )?;
    }
    if matches!(action, "create" | "move") {
        keys.push("order");
        ensure(row["order"].as_i64().is_some(), "BAD_JSON")?;
    }
    let mut book = None;
    match action {
        "create" => ensure(created.insert(shelf), "CONFLICT")?,
        "rename" | "move" | "delete" => {}
        "add" | "remove" => {
            keys.extend(["bookHash", "generationId"]);
            book = Some((
                sha(&row["bookHash"])?.to_owned(),
                v7(&row["generationId"])?.to_owned(),
            ));
        }
        _ => return Err(Fault("BAD_JSON")),
    }
    fields(row, &keys)?;
    Ok(book)
}

struct Snapshot {
    revision: u64,
    payload_digest: String,
    // Keys are immutable event IDs, except for replaceable per-device progress.
    history: BTreeMap<String, (u64, String)>,
    memberships: BTreeMap<String, (String, String)>,
}

impl Snapshot {
    fn check_update(
        &self,
        previous: Option<&Self>,
        address: &Address<'_>,
        root: &Dir,
    ) -> Result<()> {
        if let Some(old) = previous {
            for (id, prior) in &old.history {
                let current = self.history.get(id).ok_or(Fault("CONFLICT"))?;
                ensure(
                    current == prior || (address.kind == "progress" && current.0 > prior.0),
                    "CONFLICT",
                )?;
            }
        }
        // Old shelf facts must outlive the book. Only new membership writes
        // need proof of a still-live generation.
        let mut checked = BTreeSet::new();
        for (id, book) in &self.memberships {
            if !previous.is_some_and(|old| old.history.contains_key(id)) && checked.insert(book) {
                lifecycle::live(root, address.library, &book.0, &book.1)?;
            }
        }
        Ok(())
    }
}

pub(super) fn run(
    root: &Dir,
    library: &str,
    grant: &gate::Grant,
    args: &V,
    input: &mut impl Read,
    replace: bool,
) -> Result<(V, Option<File>)> {
    let kind = string(&args["kind"])?;
    // The caller never supplies a profile. Public metadata is the only
    // shared envelope, and only library writers may replace it.
    ensure(
        if kind == "metadata" {
            !replace || grant.shared_writer()
        } else {
            grant.personal()
        },
        "DENIED",
    )?;
    let cap = limit(kind)?;
    let mut keys = vec!["kind"];
    let (hash, generation) = if kind == "bookshelves" {
        ("", "")
    } else {
        keys.extend(["bookHash", "generationId"]);
        (sha(&args["bookHash"])?, v7(&args["generationId"])?)
    };
    if replace {
        keys.extend(["expectedRevision", "expectedDigest", "length", "sha256"]);
    }
    fields(args, &keys)?;
    let lock = root.lock(replace)?;
    let authorization = grant.authorize(root, library)?;
    let profile = uuid(&authorization["profileId"])?;
    let address = Address {
        library,
        profile,
        kind,
        hash,
        generation,
        cap,
    };
    let format = address.live(root)?;

    if !replace {
        let existing = match address.directory(root, false) {
            Ok(dir) => address.load(&dir, &format)?,
            Err(Fault("NOT_FOUND")) => None,
            Err(err) => return Err(err),
        };
        return Ok(match existing {
            Some((file, header, _)) => (header, Some(file)),
            None => (json!({"length":0,"sha256":digest(&[])}), None),
        });
    }

    let expected = number(&args["expectedRevision"])?;
    let prior = args.get("expectedDigest").ok_or(Fault("BAD_JSON"))?;
    if expected == 0 {
        ensure(prior.is_null(), "BAD_JSON")?;
    } else {
        sha(prior)?;
    }
    let length = number(&args["length"])?;
    ensure(length > 0 && length <= cap as u64, "LIMIT")?;
    let declared = sha(&args["sha256"])?;
    let dir = address.directory(root, true)?;
    let mut random = [0; 16];
    File::open("/dev/urandom")?.read_exact(&mut random)?;
    let tmp = format!(".pending-{:032x}", u128::from_le_bytes(random));
    let mut stage = dir.create(&tmp)?;
    drop(lock);

    let result = (|| {
        // No publication lock while the peer sends a potentially large file.
        let (received, n) = transfer((&mut *input).take(length), &mut stage)?;
        ensure(n == length && input.read(&mut [0])? == 0, "BAD_FRAME")?;
        unsafe {
            libc::alarm(0);
        }
        ensure(received == declared, "HASH_MISMATCH")?;
        sync(&stage)?;
        let next = {
            let mut bytes = Vec::with_capacity(length as usize);
            dir.file(&tmp)?.take(length + 1).read_to_end(&mut bytes)?;
            ensure(
                bytes.len() as u64 == length && digest(&bytes) == declared,
                "HASH_MISMATCH",
            )?;
            address.validate(&bytes, &format)?
        };

        let _publication = root.lock(true)?;
        ensure(
            grant.authorize(root, library)?["profileId"] == profile,
            "DENIED",
        )?;
        ensure(address.live(root)? == format, "CONFLICT")?;
        ensure(
            address.directory(root, false)?.identity()? == dir.identity()?,
            "CONFLICT",
        )?;
        let previous = address
            .load(&dir, &format)?
            .map(|(_, _, snapshot)| snapshot);
        match &previous {
            Some(old) => ensure(
                old.revision == expected && prior.as_str() == Some(old.payload_digest.as_str()),
                "STALE",
            )?,
            None => ensure(expected == 0, "STALE")?,
        }
        ensure(next.revision == expected + 1, "STALE")?;
        next.check_update(previous.as_ref(), &address, root)?;
        let name = address.name();
        if previous.is_some() {
            dir.replace_profile(&tmp, &name)?;
        } else {
            dir.publish(&tmp, &dir, &name)?;
        }
        Ok((json!({"length":length,"sha256":received}), None))
    })();
    // Only the unique unpublished temporary file of this invocation is ours.
    // A failed directory sync after rename must never roll back the target.
    if result.is_err() && dir.exists(&tmp).unwrap_or(false) {
        let _ = dir.unlink_confirmed(&tmp);
    }
    result
}
