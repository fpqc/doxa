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
    let result = (|| {
        if cli == ["--version"] {
            return Ok((
                json!({"version":env!("CARGO_PKG_VERSION"),"protocol":"1.0","arch":std::env::consts::ARCH}),
                None,
            ));
        }
        ensure(cli.is_empty() || cli == ["--read-only"], "DENIED")?;
        unsafe {
            libc::alarm(300);
        }
        let q = frame(&mut input)?;
        uuid(&q["requestId"])?;
        rid = q["requestId"].clone();
        ensure(q["protocol"] == "1.0", "UNSUPPORTED_VERSION")?;
        if q["command"] != "stage" {
            ensure(input.read(&mut [0])? == 0, "BAD_FRAME")?;
            unsafe {
                libc::alarm(0);
            }
        }
        store::run(&q, &mut input, !cli.is_empty())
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
