import hashlib
import io
import json
from pathlib import Path
import unittest
import zipfile

import check_libre_apk as check


def header(arch):
    bits, machine = arch
    return b"\x7fELF" + bytes([bits, 1]) + bytes(12) + machine.to_bytes(2, "little")


class LibreApkTest(unittest.TestCase):
    def setUp(self):
        self.files = {
            f"lib/{abi}/{lib}": header(arch)
            for abi, arch in (("arm64-v8a", check.ARM64), ("armeabi-v7a", check.ARM32))
            for lib in check.ANDROID_LIBRARIES
        }
        self.files[check.HELPER_DIR + "NOTICES"] = b"licenses"
        self.manifest = dict(schema=4, protocol="1.0", minProtocol="1.0", maxProtocol="1.0",
                             sourceRevision="a" * 40, sourceDigest="b" * 64, version="0.1.0", targets={})
        for name, arch in check.HELPERS.items():
            data = header(arch)
            self.files[check.HELPER_DIR + name] = data
            self.manifest["targets"][name] = dict(target=name, architecture=name.split("-")[0],
                                                  length=len(data), sha256=hashlib.sha256(data).hexdigest())

    def inspect(self, duplicate=False):
        with zipfile.ZipFile(io.BytesIO(), "w") as apk:
            for name, data in self.files.items():
                apk.writestr(name, data)
            name = check.HELPER_DIR + "manifest.json"
            apk.writestr(name, json.dumps(self.manifest))
            if duplicate:
                with self.assertWarns(UserWarning):
                    apk.writestr(name, b"{}")
            check.check_native_files(apk)
            check.check_helpers(apk)

    def test_packaged_notices(self):
        licenses = Path(__file__).resolve().parents[2] / "docs/licensing"
        files = {"assets/licensing/" + f.relative_to(licenses).as_posix(): f.read_bytes()
                 for f in licenses.rglob("*") if f.is_file()}
        files[check.HELPER_DIR + "NOTICES"] = b"helper notices"
        for case in ("valid", "missing", "modified"):
            with self.subTest(case=case), zipfile.ZipFile(io.BytesIO(), "w") as apk:
                for name, data in files.items():
                    if case == "missing" and name.endswith("/LGPL-3.0.txt"):
                        continue
                    if case == "modified" and name.endswith("/office/NOTICES.txt"):
                        data = b"out of date"
                    apk.writestr(name, data)
                if case == "valid":
                    check.check_notices(apk)
                else:
                    with self.assertRaisesRegex(ValueError, "Missing notice|Changed notice"):
                        check.check_notices(apk)

    def test_expected_files(self):
        self.inspect()

    def test_review_new_native_code_including_assets(self):
        for name in ("lib/arm64-v8a/new.so", "assets/unlisted"):
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, "Review new native"):
                self.files[name] = header(check.ARM64)
                self.inspect()
            del self.files[name]

    def test_library_missing_from_one_abi(self):
        del self.files["lib/armeabi-v7a/libmobi.so"]
        with self.assertRaisesRegex(ValueError, "Missing native"):
            self.inspect()

    def test_wrong_elf_machine(self):
        self.files["lib/arm64-v8a/libpdfium.so"] = header(check.X64)
        with self.assertRaisesRegex(ValueError, "Wrong ELF"):
            self.inspect()

    def test_duplicate_entry(self):
        with self.assertRaisesRegex(ValueError, "Duplicate APK"):
            self.inspect(duplicate=True)

    def test_corrupt_helper(self):
        self.files[check.HELPER_DIR + "armv7-unknown-linux-musleabihf"] += b"!"
        with self.assertRaisesRegex(ValueError, "Wrong helper length"):
            self.inspect()

    def test_helper_digest_mismatch(self):
        self.manifest["targets"]["x86_64-unknown-linux-musl"]["sha256"] = "f" * 64
        with self.assertRaisesRegex(ValueError, "Helper digest mismatch"):
            self.inspect()

    def test_mislabeled_helper(self):
        self.manifest["targets"]["aarch64-unknown-linux-musl"]["architecture"] = "x86_64"
        with self.assertRaisesRegex(ValueError, "Wrong helper architecture"):
            self.inspect()

    def test_rejects_legacy_and_unknown_helper_schemas(self):
        for schema in (3, 5):
            with self.subTest(schema=schema):
                self.manifest["schema"] = schema
                with self.assertRaisesRegex(ValueError, "Unsupported helper"):
                    self.inspect()

    def test_unsupported_protocol(self):
        self.manifest["minProtocol"] = "2.0"
        with self.assertRaisesRegex(ValueError, "Unsupported helper"):
            self.inspect()


if __name__ == "__main__":
    unittest.main()
