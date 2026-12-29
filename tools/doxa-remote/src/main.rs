mod disk;
mod store;
#[cfg(test)]
mod vectors;
mod wire;
use serde_json::{Value as V, json};
use std::io::{self, Read, Write};
use wire::*;
fn serve() -> Result<bool> {
    let mut input = io::stdin().lock();
    let mut rid = V::Null;
    let cli = std::env::args().skip(1).collect::<Vec<_>>();
    if let [flag, mode] = cli.as_slice()
        && flag == "--key-transaction"
    {
        store::gate::key_transaction(mode, &mut input, &mut io::stdout().lock())?;
        return Ok(true);
    }
    let result = (|| {
        if cli == ["--version"] {
            return Ok((
                json!({"version":env!("CARGO_PKG_VERSION"),"protocol":"1.0","arch":std::env::consts::ARCH}),
                None,
            ));
        }
        let admin = cli == ["--admin"];
        let mut grant = None;
        let (fixed, readonly) = match cli.as_slice() {
            _ if admin => (None, false),
            [_, _, _, _, _, _, _, _] => {
                grant = Some(store::gate::Grant::parse(&cli)?);
                (None, false)
            }
            [] => (None, false),
            [ro] if ro == "--read-only" => (None, true),
            [flag, path] if flag == "--root" => (Some(path), false),
            [flag, path, ro] if flag == "--root" && ro == "--read-only" => (Some(path), true),
            _ => return Err(Fault("DENIED")),
        };
        unsafe {
            libc::alarm(300);
        }
        let mut q = frame(&mut input)?;
        uuid(&q["requestId"])?;
        rid = q["requestId"].clone();
        ensure(q["protocol"] == "1.0", "UNSUPPORTED_VERSION")?;
        if q["command"] != "stage" && !(grant.is_some() && q["command"] == "replace") {
            ensure(input.read(&mut [0])? == 0, "BAD_FRAME")?;
            unsafe {
                libc::alarm(0);
            }
        }
        // Never interpret SSH_ORIGINAL_COMMAND or accept a substitute binding.
        if let Some(root) = fixed {
            ensure(q.get("root").is_none(), "DENIED")?;
            ensure(
                root.bytes()
                    .all(|b| b.is_ascii_alphanumeric() || b"/._-".contains(&b)),
                "UNSAFE_PATH",
            )?;
            if !matches!(q["command"].as_str(), Some("version" | "capabilities")) {
                q["root"] = json!(root);
            }
        }
        if admin {
            return store::gate::admin(&q).map(|v| (v, None));
        }
        if let Some(g) = &mut grant {
            ensure(q.get("root").is_none(), "DENIED")?;
            q["root"] = json!(g.path());
            g.bind_request(&mut q)?;
            if let Some(reply) = g.enrollment(&q)? {
                return Ok((reply, None));
            }
        }
        store::run(&q, &mut input, readonly, grant.as_ref())
    })();
    let ok = result.is_ok();
    let (mut v, body) = match result {
        Ok((v, b)) => (json!({"ok":true,"result":v}), b),
        Err(Fault(code)) => (
            json!({"ok":false,"code":code,"retry":matches!(code,"BUSY"|"IO"|"STALE")}),
            None,
        ),
    };
    v["protocol"] = json!("1.0");
    v["requestId"] = rid;
    let b = canonical(&v);
    ensure(b.len() <= MAX, "LIMIT")?;
    disk::point("response")?;
    let mut out = io::stdout().lock();
    out.write_all(&(b.len() as u32).to_be_bytes())?;
    out.write_all(&b)?;
    if let Some(f) = body {
        let n = number(&v["result"]["length"])?;
        ensure(io::copy(&mut f.take(n), &mut out)? == n, "INCOMPLETE")?;
    }
    out.flush()?;
    disk::point("responded")?;
    Ok(ok)
}
fn main() {
    // A vanished channel must never terminate a verified commit.
    unsafe {
        libc::umask(0o077);
        libc::signal(libc::SIGHUP, libc::SIG_IGN);
        libc::signal(libc::SIGPIPE, libc::SIG_IGN);
    }
    if !matches!(serve(), Ok(true)) {
        std::process::exit(1)
    }
}
