import sys
import base64
import json
import tempfile
import unittest
from pathlib import Path

SDK = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SDK / "community"))
from catalog import check, entry_from_zip, index_for, serialize
from catalog_signature import SIGNED_NAME, sign, verify_envelope
from remrss_mod import openssl

ASSETS = SDK.parents[1] / "android/app/src/androidTest/assets/platform/mods"


class CommunityCatalogueTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        (self.root / "entries").mkdir()
        self.packages = {}
        self.items = []
        for name in ("no-script-info", "generic-counter"):
            zip_path = ASSETS / f"{name}.zip"
            url = f"https://github.com/example/mod/releases/download/v1.0.0/{name}.zip"
            self.items.append(entry_from_zip(zip_path, url, name, 2027))
            self.packages[url] = zip_path.read_bytes()

    def write_index(self):
        for item in self.items:
            (self.root / "entries" / f"{item['id']}.json").write_bytes(serialize(item))
        index = self.root / "index.json"
        index.write_bytes(serialize(index_for(self.root)))
        return index

    def test_accepts_existing_signed_packages_and_rejects_swapped_bytes(self):
        self.write_index()
        check(self.root, None, lambda url, _: self.packages[url])
        self.packages[self.items[0]["downloadUrl"]] = self.packages[self.items[1]["downloadUrl"]]
        with self.assertRaisesRegex(ValueError, "reviewed ZIP"):
            check(self.root, None, lambda url, _: self.packages[url])

    def test_same_version_cannot_change_asset_and_withdrawal_retains_id(self):
        baseline = self.root / "baseline.json"
        baseline.write_bytes(self.write_index().read_bytes())
        old_url = self.items[0]["downloadUrl"]
        self.items[0]["downloadUrl"] = old_url.replace("example/", "different/")
        self.write_index()
        with self.assertRaisesRegex(ValueError, "higher versionCode"):
            check(self.root, baseline)
        self.items[0]["downloadUrl"] = old_url
        self.items[0]["withdrawn"] = True
        self.write_index()
        check(self.root, baseline, lambda *_: self.fail("unchanged or withdrawn ZIP was fetched"))

    def test_directory_links_cannot_use_an_unversioned_or_foreign_asset(self):
        for link in (
            "https://github.com/example/mod/releases/download/latest/info.zip",
            "https://github.com/example/mod/releases/latest/download/info.zip",
            "https://example.com/example/mod/releases/download/v1/info.zip",
        ):
            with self.subTest(link=link), self.assertRaisesRegex(ValueError, "versioned GitHub Release"):
                entry_from_zip(ASSETS / "no-script-info.zip", link, "Info", 2027)

    def test_signed_index_binds_payload_and_monotonic_sequence(self):
        reviewed = self.write_index().read_bytes()
        private_key = self.root / "test-private.pem"
        public_key = self.root / "test-public.pem"
        private_key.write_bytes(openssl("genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048"))
        public_key.write_bytes(openssl("pkey", "-in", private_key, "-pubout"))
        bundle = self.root / SIGNED_NAME
        first = sign(self.root, private_key, public_key)
        second = sign(self.root, private_key, public_key)
        self.assertGreater(second, first)
        self.assertEqual((reviewed, second), verify_envelope(bundle, public_key))
        original = json.loads(bundle.read_bytes())
        for key, value in (("payload", base64.b64encode(b"{}").decode("ascii")), ("sequence", first)):
            bundle.write_bytes(serialize(dict(original, **{key: value})))
            with self.subTest(key=key), self.assertRaises(ValueError):
                verify_envelope(bundle, public_key)


if __name__ == "__main__":
    unittest.main()
