"""Regression tests for the paired, offline Stowage workshop archives."""

from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile, ZipInfo

import stowage_previews as previews


class PreviewTests(unittest.TestCase):
    def setUp(self):
        scratch = TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.folder = Path(scratch.name)

    def fixture(self, lattice=False, api=b"compatible", floor=None, incorrect=False):
        key = previews.BASE_ID + ("-lattice" if lattice else "")
        path = self.folder / (key + ".infpack")
        mods = previews.BASE_MODS | ({"lattice"} if lattice else set())
        entries, sums = [], []
        with ZipFile(path, "w") as game, ZipFile(path.with_suffix(".zip"), "w") as server:
            for filename in ["README.txt", "LICENSE", "LICENSE-ASSETS.md"] + (["STOWAGE-TEST.md"] if lattice else []):
                game.writestr(filename, "shared")
                server.writestr(filename, "shared")
            for mod in sorted(mods):
                name = "API" if mod == "infinite-api" else mod.title()
                version = previews.API_VERSION if name == "API" else "0.1.0"
                meta = {"Group": "Infinite", "Name": name, "Version": version}
                if name != "API":
                    meta["Dependencies"] = {"Infinite:API": floor or ">=" + previews.API_VERSION}
                payload = BytesIO()
                with ZipFile(payload, "w") as jar:
                    # Fix ZIP timestamps so identical fixtures compare across a clock boundary.
                    jar.writestr(ZipInfo("manifest.json"), json.dumps(meta))
                    if name == "API":
                        jar.writestr(ZipInfo("api.data"), api)
                binary = payload.getvalue()
                filename = f"Infinite-{name}-{version}.jar"
                digest = sha256(binary).hexdigest()
                entries.append({"id": mod, "hashes": {"sha256": digest}, "size": len(binary),
                                "source": {"type": "file", "path": "mods/" + filename}})
                game.writestr("mods/" + filename, binary)
                server.writestr("Mods/" + filename, b"wrong" if incorrect and name == "Stowage" else binary)
                sums.append(f"{digest}  Mods/{filename}")
            server.writestr("SHA256SUMS.txt", "\n".join(sums))
            game.writestr("branding/icon.png", b"\x89PNG\r\n\x1a\n")
            game.writestr("pack.json", json.dumps({
                "formatVersion": 1, "id": key, "version": "0.0.10-stowage.test",
                "game": {"patchline": "release", "minVersion": "0.8.3"},
                "branding": {"icon": "branding/icon.png"}, "mods": entries,
            }))
        return path

    def test_two_builds(self):
        a = previews.inspect(self.fixture())
        b = previews.inspect(self.fixture(True))
        previews.compare(a, b)
        self.assertEqual((len(a[3]), len(b[3])), (7, 8))

    def test_same_api_label_different_bytes(self):
        a = previews.inspect(self.fixture())
        b = previews.inspect(self.fixture(True, api=b"incompatible"))
        with self.assertRaisesRegex(ValueError, "Different infinite-api"):
            previews.compare(a, b)

    def test_minimum(self):
        with self.assertRaisesRegex(ValueError, "declares API"):
            previews.inspect(self.fixture(floor=">=0.9.0"))

    def test_server_mismatch(self):
        with self.assertRaisesRegex(ValueError, "Server differs"):
            previews.inspect(self.fixture(incorrect=True))

    def test_duplicate_input(self):
        a = previews.inspect(self.fixture())
        with self.assertRaisesRegex(ValueError, "one standalone"):
            previews.compare(a, a)

    def test_stale_preview(self):
        with self.assertRaisesRegex(ValueError, "Expected"):
            previews.inspect(self.fixture(), "0.0.10-stowage.another")


if __name__ == "__main__":
    unittest.main()
