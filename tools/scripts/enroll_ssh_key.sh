#!/bin/sh
# Manual setup only. Keep Doxa and other key editors idle until this finishes.
set -eu
umask 077
LC_ALL=C
export LC_ALL
fail() { printf '%s\n' "$*" >&2; exit 1; }

[ "$#" -eq 2 ] || fail "Usage: sh $0 setup|reading|sftp path/to/key.pub"
role=$1
key=$2
case $role in
    setup) access='Full access. This phone can run commands as your account.' ;;
    reading) access='Owner device. This phone can manage books through Cloud Librarian.' ;;
    sftp) access='SFTP device. This phone can change files accessible to this account.' ;;
    *) fail 'Choose setup, reading or sftp.' ;;
esac

# The operator checks the fingerprint with OpenSSH. Never evaluate the entry.
# Display and append the same line we checked.
[ -f "$key" ] && [ ! -L "$key" ] || fail 'Use a regular public key file exported by Doxa.'
size=$(wc -c < "$key")
[ "$size" -le 8192 ] && IFS= read -r line < "$key" &&
    [ "$size" -eq "$((${#line} + 1))" ] || fail 'Export one complete .pub line from Doxa.'
printf '%s\n' "$line" | awk -v role="$role" '
    function uuid(s, a) {
        return s !~ /[^0-9a-f-]/ && split(s,a,"-")==5 && length(a[1])==8 &&
            length(a[2])==4 && length(a[3])==4 && length(a[4])==4 && length(a[5])==12
    }
    function path(s) {
        return length(s)<=4096 && s ~ /^\/[a-zA-Z0-9._\/-]+$/ && s !~ /\/\/|\/$|\/\.\.?(\/|$)/
    }
    {
        if (NF < 4 || /[^ -~]|^ |  | $/) exit 1
        if (role!="reading" && match($0, / Doxa: [A-Za-z0-9._ -]+$/)) {
            if (RLENGTH > 177) exit 1
            $0=substr($0,1,RSTART-1)
        }
        algo=$(NF-2); blob=$(NF-1); label=$NF
        ec=(algo=="ecdsa-sha2-nistp256" && length(blob)==140 && blob ~ /^[A-Za-z0-9+\/]+=$/)
        rsa=(algo=="ssh-rsa" && blob ~ /^[A-Za-z0-9+\/]+=?=?$/ && length(blob)%4==0)
        if (role=="setup")
            exit !(NF==4 && $1=="restrict" && (ec || rsa) &&
                sub(/^doxa-(full|admin)-/,"",label) && uuid(label))
        if (!ec || !sub(/^doxa-device-/,"",label) || !uuid(label)) exit 1
        if (role=="sftp") exit !(NF==4 && $1=="restrict,command=\"internal-sftp\"")
        home=ENVIRON["HOME"]
        exit !(NF==12 && path(home) && $1=="restrict,command=\"" home "/.local/lib/doxa-remote/gate" &&
            $2=="--root" && path($3) && $4=="--profile" && uuid($5) && $6=="--grant" &&
            $7==label && $8=="--fingerprint" &&
            length($9)==51 && $9 ~ /^SHA256:[A-Za-z0-9+\/]+"$/)
    }
' || fail 'Wrong key or restrictions. Check the role, SSH home directory and original Doxa export.'

uid=$(id -u)
[ "$uid" != 0 ] || fail 'Sign in as the library account without sudo.'
case $HOME in /*) ;; *) fail 'Use an absolute home directory.' ;; esac
cd -P "$HOME"
[ "$(pwd -P)" = "$HOME" ] && ls -nd . | awk -v uid="$uid" '
    NR==1 { ok=($3==uid && $1 !~ /^.....w|^........w/) } END { exit !ok }
' || fail 'Use the real home directory owned by this account, writable only by this account.'

printf '%s\n' "$access" "Destination: $HOME/.ssh/authorized_keys" "$line"
printf '%s' 'Checked the fingerprint and restrictions against your phone? Type yes to add this key: '
IFS= read -r answer && [ "$answer" = yes ] || fail 'Cancelled. No keys changed.'

# Inspect the numeric owner, permission bits and link count only.
private_path() {
    [ ! -L "$1" ] && ls -nd "$1" | awk -v uid="$uid" -v mode="$2" '
        NR==1 { ok=($3==uid && substr($1,1,10)==mode && (mode ~ /^d/ || $2==1)) }
        END { exit !ok }
    '
}
if [ ! -e .ssh ]; then mkdir .ssh || fail 'Check the .ssh directory.'; fi
private_path .ssh drwx------ || fail 'Check .ssh ownership and permissions (700). Do not use a link.'
file=.ssh/authorized_keys
if [ ! -e "$file" ]; then
    [ ! -L "$file" ] && (set -C; : > "$file") || fail 'Check the authorized_keys path.'
fi
private_path "$file" -rw------- || fail 'Use your own regular authorized_keys file (600) without links.'
old=$(wc -c < "$file")
[ "$old" -le 65536 ] || fail 'The key file exceeds the 64 KiB limit. Review it manually.'

# Manual keys stay outside the managed section. Never rewrite old lines.
state=$(entry="$line" awk '
    BEGIN {
        original=ENVIRON["entry"]
        sub(/ Doxa: [A-Za-z0-9._ -]+$/, "", original)
        n=split(original,fields," ")
        prefix=substr(original,1,length(original)-length(fields[n])-1)
        blob=fields[n-1]; sub(/=+$/, "", blob)
    }
    /^[[:space:]]*# (BEGIN DOXA|END DOXA|doxa-managed-)/ {
        if (!marks && /^# BEGIN DOXA MANAGED KEYS v1 / && NF==8 &&
            length($7)==64 && length($8)==64 && ($7 $8) !~ /[^0-9a-f]/) binding=$7
        else if (marks!=1 || $0!="# END DOXA MANAGED KEYS v1 " binding) exit 1
        marks++
    }
    ($0==prefix || index($0,prefix " ")==1 || index($0,prefix "\t")==1) { if (marks==1 || seen++) exit 1; next }
    index($0,blob) { exit 1 }
    END { if (marks==1) exit 1; print seen ? "listed" : "new" }
' "$file") || fail 'Conflicting key or Doxa markers. Check authorized_keys before retrying.'
if [ "$state" = listed ]; then printf '%s\n' 'Already listed. No changes.'; exit 0; fi
separator=''
if [ "$old" -gt 0 ] && [ "$(tail -c 1 "$file" | wc -l)" -eq 0 ]; then
    separator='
'
fi
[ "$((old + size + ${#separator}))" -le 65536 ] || fail 'Adding this key would exceed 64 KiB.'
printf '%s%s\n' "$separator" "$line" >> "$file" || fail 'Write failed. Inspect authorized_keys before retrying.'
printf '%s\n' 'Key added. Test the connection in Doxa before closing this terminal.'
