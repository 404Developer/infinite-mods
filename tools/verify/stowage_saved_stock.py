"""Use trusted local Stowage previews to test .4 saves with changed item providers."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZipFile

from stowage_previews import inspect, require


CASES = (
    (200, "none"),       # Previously only part of a newly legal stack was visible.
    (50, "none"),
    (5, "none"),
    (1, "none"),         # A one-at-a-time extraction must remain possible.
    (100, "partner"),    # Includes an empty front with a missing lock sample.
    (50, "partner"),
    (200, "partner"),
    (100, "base"),       # Missing main stack, compacting base and carried cargo.
    (5, "base"),
    (100, "middle"),     # A missing intermediate form invalidates the old price.
)
ENTRY = "com.hytaleinfinite.stowage.CheckSavedStock"


def classpath(archive, destination, server, identity, previous):
    destination.mkdir()
    parts = []
    with ZipFile(archive) as pack:
        manifest = json.loads(pack.read("pack.json"))
        require(manifest["id"] == identity, "Use the same preview family for both builds")
        if previous:
            require(manifest["version"] == "0.0.10-stowage.4", "Use preview .4 for the original save")
        for key in ("infinite-api", "stowage", "glyph"):
            mod, = (mod for mod in manifest["mods"] if mod["id"] == key)
            path = mod["source"]["path"]
            data = pack.read(path)
            require(len(data) == mod["size"] and hashlib.sha256(data).hexdigest() == mod["hashes"]["sha256"],
                    f"{archive.name} contains an unexpected {key} JAR")
            local = destination / (key + ".jar")
            local.write_bytes(data)
            parts.append(str(local))
    return os.pathsep.join([*parts, str(server)])


def check(java, root, cp, phase, limit=100, missing="none"):
    process = subprocess.run([java, "--enable-native-access=ALL-UNNAMED", "-cp", cp, ENTRY,
                              phase, str(limit), missing], cwd=root, stdout=subprocess.PIPE,
                             stderr=subprocess.STDOUT, text=True, errors="replace", timeout=120)
    expected = 12 if phase == "volumes" else 7
    if process.returncode or f"PASS {phase} {expected}" not in process.stdout.splitlines():
        raise RuntimeError(f"{phase} / {limit} / {missing}\n{process.stdout}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("previous", type=Path, help="Trusted local .4 .infpack")
    parser.add_argument("current", type=Path, help="Test build .infpack next to its .zip")
    parser.add_argument("server", type=Path, help="Matching HytaleServer.jar")
    args = parser.parse_args()
    home = os.environ.get("JAVA_HOME")
    java = str(Path(home, "bin", "java")) if home else "java"
    javac = str(Path(home, "bin", "javac")) if home else "javac"
    identity, version, _, _ = inspect(args.current)
    server = args.server.resolve(strict=True)
    source = Path(__file__).with_name("CheckSavedStock.java").resolve(strict=True)
    with TemporaryDirectory(prefix="stowage-save-") as scratch:
        root = Path(scratch)
        old = classpath(args.previous, root / "previous", server, identity, True)
        new = classpath(args.current, root / "current", server, identity, False)
        classes = root / "classes"
        subprocess.run([javac, "-proc:none", "-encoding", "UTF-8", "-cp", new, "-d", str(classes), str(source)],
                       check=True, cwd=root)
        check(java, root, str(classes) + os.pathsep + old, "seed")
        cp = str(classes) + os.pathsep + new
        check(java, root, cp, "volumes")
        print("Checked 12 fluid configurations both boxed and placed", flush=True)
        for limit, missing in CASES:
            check(java, root, cp, "drop", limit, missing)
            check(java, root, cp, "restore")
            print(f"Restored seven examples after MaxStack {limit} / missing {missing}", flush=True)
        print(f"{identity} .4 to {version} / {7 * len(CASES)} item cases and 12 fluid configurations")


if __name__ == "__main__":
    main()
