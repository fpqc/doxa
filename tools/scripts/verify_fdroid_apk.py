"""Offline release gate. Never signs or modifies either input."""
import argparse
import filecmp
from pathlib import Path
import re
import subprocess
import tempfile

from fdroid_recipe import SIGNER


def verify(signed, unsigned, expected_signer=SIGNER):
    # Use the exact copier and exclusion policy from fdroidserver.common.verify_apks.
    from fdroidserver import common

    def certificate(apk):
        result = subprocess.run(["apksigner", "verify", "--print-certs", str(apk)],
                                check=True, capture_output=True, text=True)
        signers = re.findall(r"^(?:Signer #\d+|V3\.0 Signer:) certificate SHA-256 digest: ([0-9a-f]+)$",
                             result.stdout, re.MULTILINE)
        if signers != [expected_signer]:
            raise ValueError("Expected exactly the pinned Libre signing certificate")

    certificate(signed)
    if common.apksigcopier.extract_v2_sig(str(unsigned), expected=False) is not None:
        raise ValueError("Expected an independent unsigned rebuild")
    with tempfile.TemporaryDirectory() as tmp:
        copied = Path(tmp) / "reconstructed.apk"
        common.apksigcopier.do_copy(str(signed), str(unsigned), str(copied), v1_only=None,
                                    exclude=common.apksigcopier.exclude_meta)
        if not filecmp.cmp(signed, copied, shallow=False):
            raise ValueError("Signature copy did not reproduce the signed APK. "
                             "Compare unsigned builds and check signer alignment settings.")
        certificate(copied)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("signed", type=Path, help="project-signed Libre APK")
    parser.add_argument("unsigned", type=Path, help="unsigned APK from an independent fdroid build")
    args = parser.parse_args()
    if args.signed.samefile(args.unsigned):
        parser.error("Supply two separate artifacts")
    verify(args.signed, args.unsigned)
    print("Exact APK match after F-Droid signature copy. Verified signer:", SIGNER)
