"""Expose the same paid refit controls on existing kits and fittings. Never author a new bill here."""
import json

from infinite_art.model import write_json


def interactions(resources):
    items = resources / "Server/Item/Items/Infinite"
    kits = {f"Stowage_{grade}_Kit" for grade in ("Copper", "Iron", "Gold", "Cobalt", "Adamantite")}
    work = {"Stowage_Portable_Anvil", "Stowage_Portable_Smithy"}
    for path in sorted(items.glob("Stowage_*.json")):
        item = json.loads(path.read_text(encoding="utf-8"))
        controls = item.get("Interactions", {})
        if path.stem in work:
            controls.setdefault("Secondary", dict(RequireNewClick=True, Interactions=[dict(Type="StowageUseFitting")]))
        if path.stem not in kits and not any(
                action.get("Type") == "StowageUseFitting"
                for action in controls.get("Secondary", {}).get("Interactions", []) if isinstance(action, dict)):
            continue
        primary = dict(RequireNewClick=True, Interactions=[dict(Type="StowageOpenRefit")])
        if controls.setdefault("Primary", primary) != primary:
            raise ValueError(f"Occupied primary control on {path.stem}")
        item["Interactions"] = controls
        write_json(path, item)
