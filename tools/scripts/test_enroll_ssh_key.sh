#!/bin/sh
# Run as an unprivileged user with OpenSSH installed. Never use a real key file.
set -eu
umask 077
script=$(cd "$(dirname "$0")" && pwd)/enroll_ssh_key.sh
tmp=/tmp/doxa-enroll-$$
mkdir "$tmp"
trap 'rm -rf "$tmp"' EXIT
HOME=$tmp
export HOME
cd "$HOME"
mkdir bin
for tool in id wc ls mkdir tail; do ln -s "$(command -v "$tool")" bin/; done
ln -s "$(command -v "${AWK:-awk}")" bin/awk
shell=${1:-/bin/sh}
run() {
    printf '%s\n' "$1" | PATH="$HOME/bin" "$shell" "$script" "$2" "$3" >log 2>&1
}
accept() { run yes "$1" "$2" || { cat log; exit 1; }; }
reject() {
    if run yes "$1" "$2"; then cat log; echo "Unexpectedly accepted $2"; exit 1; fi
    grep -F "$3" log >/dev/null || { cat log; exit 1; }
}

grant=12345678-1234-4321-8345-0123456789ab
profile=65432109-4321-4321-8123-123456789abc
for name in full owner sftp admin; do ssh-keygen -q -t ecdsa -b 256 -N '' -f "$name"; done
ssh-keygen -q -t rsa -b 2048 -N '' -f rsa
pub() { awk '{ print $1, $2 }' "$1.pub"; }
fingerprint=$(ssh-keygen -E sha256 -lf owner.pub | awk '{print $2}')
printf 'restrict %s doxa-full-%s Doxa: reader - Pixel_11 - libre - release - Owner\n' "$(pub full)" "$grant" >setup.pub
printf 'restrict %s doxa-admin-%s\n' "$(pub admin)" "$grant" >second.pub
printf 'restrict %s doxa-full-%s\n' "$(pub rsa)" "$profile" >imported.pub
printf 'restrict,command="internal-sftp" %s doxa-device-%s\n' "$(pub sftp)" "$profile" >files.pub
printf 'restrict,command="%s/.local/lib/doxa-remote/gate --root %s/Books --profile %s --grant %s --fingerprint %s" %s doxa-device-%s\n' \
    "$HOME" "$HOME" "$profile" "$grant" "$fingerprint" "$(pub owner)" "$grant" >reading.pub
for key in setup reading files imported second; do ssh-keygen -E sha256 -lf "$key.pub" >/dev/null; done

keys=.ssh/authorized_keys
if run no setup setup.pub; then exit 1; fi
[ ! -e .ssh ]
reject reading setup.pub 'Wrong key'
reject setup reading.pub 'Wrong key'
reject sftp reading.pub 'Wrong key'
reject reading files.pub 'Wrong key'
sed 's/--grant/--role manager --grant/' reading.pub >wrong.pub
reject reading wrong.pub 'Wrong key'
sed 's|/Books|/../Books|' reading.pub >wrong.pub
reject reading wrong.pub 'Wrong key'
cat setup.pub reading.pub >two.pub
reject setup two.pub 'one complete'
printf '%s' "$(cat setup.pub)" >short.pub
reject setup short.pub 'one complete'
[ ! -e .ssh ]
accept setup setup.pub
accept setup setup.pub
cmp setup.pub "$keys"
sed "s/doxa-admin-/doxa-full-/" second.pub >label.pub
accept setup label.pub
cat setup.pub label.pub >expected
cmp expected "$keys"
binding=$(printf '%064d' 0)
begin="# BEGIN DOXA MANAGED KEYS v1 $binding e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
end="# END DOXA MANAGED KEYS v1 $binding"
printf '%s\n%s\n%s\n# keep me' "$begin" "$end" "$(cat setup.pub)" >"$keys"
cp "$keys" expected
printf '\n' >>expected
cat reading.pub files.pub second.pub imported.pub >>expected
accept reading reading.pub
accept reading reading.pub
accept sftp files.pub
accept setup second.pub
accept setup imported.pub
cmp expected "$keys"
[ "$(ssh-keygen -E sha256 -lf "$keys" | wc -l)" -eq 5 ]
sed "s/$grant/$profile/" setup.pub >duplicate.pub
accept setup duplicate.pub
sed 's/^restrict /restrict,command="false" /' setup.pub >changed-options.pub
cp "$keys" backup
cat changed-options.pub >"$keys"
reject setup setup.pub 'Conflicting'
cat backup >"$keys"
cmp expected "$keys"
printf '%s\n' "$begin" >"$keys"
reject setup setup.pub 'Conflicting'
printf '%s\n%s\n%s\n' "$begin" "$(cat setup.pub)" "$end" >"$keys"
reject setup setup.pub 'Conflicting'
awk 'BEGIN { for (i=0;i<8192;i++) print "#123456" }' >"$keys"
reject setup setup.pub 'exceed 64 KiB'
chmod 644 "$keys"
reject setup setup.pub '600'
chmod 600 "$keys"
ln "$keys" saved
reject setup setup.pub '600'
rm "$keys"
ln -s ../saved "$keys"
reject setup setup.pub '600'
[ "$(wc -c < saved)" -eq 65536 ]
mv .ssh original
ln -s original .ssh
reject setup setup.pub '700'
printf '%s\n' "Manual enrollment passed with $shell and ${AWK:-awk}"
