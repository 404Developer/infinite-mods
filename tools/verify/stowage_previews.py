"""Compare the Hytale: Infinite Stowage install files with their server bundles."""

import argparse
import hashlib
import io
import json
from pathlib import Path
from zipfile import BadZipFile, ZipFile


BASE_ID = "hytale-infinite-stowage"
BASE_MODS = {"infinite-api", "stowage", "circuitry", "glyph", "kinetic", "rootstock", "signals"}
API_VERSION = "0.10.0"


def require(truth, reason):
    if not truth:
        raise ValueError(reason)


def entries(archive):
    names = archive.namelist()
    require(len(names) == len(set(n.casefold() for n in names)), "Duplicate archive entry")
    for name in names:
        require(not name.startswith("/") and "\\" not in name and ":" not in name
                and ".." not in name.split("/"), f"Unexpected archive path {name}")
    return {n for n in names if not n.endswith("/")}


def jar_metadata(mod, binary):
    with ZipFile(io.BytesIO(binary)) as jar:
        entries(jar)
        meta = json.loads(jar.read("manifest.json"))
    name = meta["Name"]
    version = meta["Version"]
    require(meta["Group"] == "Infinite", f"Wrong group for {name}")
    require(mod["id"] == ("infinite-api" if name == "API" else name.lower()), f"Wrong id for {name}")
    require(mod["source"] == {"type": "file", "path": f"mods/Infinite-{name}-{version}.jar"},
            f"Wrong name, version or source for {name}")
    if name == "API":
        require(version == API_VERSION, f"Expected API {API_VERSION}, found {version}")
    else:
        floor = meta["Dependencies"].get("Infinite:API")
        require(floor == f">={API_VERSION}", f"{name} declares API {floor}")
    return version


def inspect(launcher, expected_version=None):
    """Do not extract or run anything. Read both versions of each JAR."""
    with ZipFile(launcher) as pack, ZipFile(launcher.with_suffix(".zip")) as server:
        manifest = json.loads(pack.read("pack.json"))
        identity, version = manifest["id"], manifest["version"]
        require(identity in (BASE_ID, BASE_ID + "-lattice"), f"Unexpected pack id {identity}")
        require(manifest["formatVersion"] == 1 and "-stowage." in version, "Expected a workshop preview")
        if expected_version:
            require(version == expected_version, f"Expected {expected_version}, found {version}")
        combined = identity.endswith("-lattice")
        game = manifest["game"]
        require(game["patchline"] == "release" and game["minVersion"], "Missing release game requirement")
        require(manifest["branding"]["icon"] == "branding/icon.png"
                and pack.read("branding/icon.png").startswith(b"\x89PNG\r\n\x1a\n"), "Missing preview icon")
        common = {"README.txt", "LICENSE", "LICENSE-ASSETS.md"}
        if combined:
            common.add("STOWAGE-TEST.md")
        for name in common:
            require(pack.read(name) == server.read(name), f"Different {name} files")

        checksums = {}
        for line in server.read("SHA256SUMS.txt").decode().splitlines():
            digest, path = line.split()
            require(path not in checksums, f"Duplicate server checksum for {path}")
            checksums[path] = digest
        hashes = {}
        paths = set()
        for mod in manifest["mods"]:
            key = mod["id"]
            require(key not in hashes, f"Duplicate mod {key}")
            path = mod["source"]["path"]
            binary = pack.read(path)
            jar_metadata(mod, binary)
            checksum = hashlib.sha256(binary).hexdigest()
            require(mod["size"] == len(binary) and mod["hashes"]["sha256"] == checksum,
                    f"Wrong launcher size or hash for {key}")
            dedicated = "Mods/" + path.removeprefix("mods/")
            require(checksums.pop(dedicated, None) == checksum and server.read(dedicated) == binary,
                    f"Server differs for {key}")
            hashes[key] = checksum
            paths.add(path)

        expected = BASE_MODS | ({"lattice"} if combined else set())
        require(set(hashes) == expected, f"Unexpected or missing mods {set(hashes) ^ expected}")
        require(not checksums, "Unlisted server checksums")
        require(entries(pack) == common | {"pack.json", "branding/icon.png"} | paths,
                "Unexpected or missing launcher files")
        require(entries(server) == common | {"SHA256SUMS.txt"} | {"M" + name[1:] for name in paths},
                "Unexpected or missing server files")
        return identity, version, game, hashes


def compare(first, second):
    require(first[0] != second[0], "Supply one standalone and one Lattice preview")
    require(first[1] == second[1], "Preview versions differ")
    require(first[2] == second[2], "Game requirements differ")
    for key in ("infinite-api", "stowage"):
        require(first[3][key] == second[3][key], f"Different {key} JARs across the two previews")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("preview", type=Path, help="A .infpack file next to its matching .zip")
    parser.add_argument("partner", type=Path, nargs="?", help="The other preview for a cross-build check")
    parser.add_argument("--version", help="Require this exact workshop version")
    args = parser.parse_args()
    try:
        results = []
        for path in (args.preview, args.partner):
            if path is None:
                continue
            result = inspect(path, args.version)
            results.append(result)
            identity, version, game, hashes = result
            print(f"{identity} {version} / Hytale {game['minVersion']} / {len(hashes)} matching JARs")
            print(f"  Infinite API {API_VERSION} / SHA-256 {hashes['infinite-api']}")
        if len(results) == 2:
            compare(*results)
            print("API and Stowage are byte-identical in both builds.")
    except (OSError, BadZipFile, ValueError, TypeError, KeyError) as exc:
        parser.error(str(exc))


if __name__ == "__main__":
    main()
