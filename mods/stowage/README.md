# Infinite Stowage

**Unreleased workshop build** for Hytale 0.8.x. The plugin ID is `Infinite:Stowage`.
It needs Infinite API 0.9.0. Use the API built from this branch for recognition of portable
storage by other mods. No other Infinite mod is required to play.

## First trip home

At the Workbench, open **Tinkering**. Make a Field Pack, a Field Chest and a Drawer.
Place a Store Controller between the two stores. Each store must touch one of its six faces.
The controller uses the loaded, permitted neighbours directly and holds no stock of its own.

1. **Mark the drawer.** Hold copper ore, use the empty Drawer and select **Lock sample**.
   The sample is a label. It costs nothing, contributes nothing to stock and survives at zero.
   An occupied drawer takes its sample from its contents. Use the same button to unlock it.
2. **Put supplies away.** Use a store and click an inventory slot to put a stack in.
   Click a store slot to take it back. Right-click moves one. The Field Chest holds 27 stacks.
   **Store matching stacks** takes matching supplies from ordinary storage, leaving the hotbar alone.
3. **Pack for the road.** Hold the Field Pack and press **Secondary**. In **Move**, click items
   to transfer them, a fitting to install it or an occupied socket to remove its fitting.
   Pickup collects new additions to ordinary storage that match cargo or the packing list.
   It skips open custom screens, equipment and protected slots. It does not attract drops.
4. **Upgrade in place.** Click an Iron Kit in **Move**. The loaded pack keeps its identity,
   contents, list, fittings and protection. Remove Pickup and fit Deposit and Restock.
   **Protect** toggles a gold mark on a pack slot, even an empty one. It prevents automatic
   transfers in either direction. Manual moves remain available.
5. **Set the list.** Select **Set list**, then a supply in the pack or your inventory.
   Adjust its target with **−1**, **+1**, **16** or **Max**. Click an entry to edit it,
   or right-click it to remove it. The list holds nine exact variants, each up to a native stack.
6. **Come home.** Hold the Return Tag and use the controller. Select **Bind held Return Tag here**.
   Choose **Stow**, **Restock** or **Both**, review all pages and **Confirm transfer**.
   The controller uses the first pack in hotbar order, then ordinary storage. Keep the tag
   in hand. Changing packs, stores or permissions invalidates the preview. Select the action again.

Stow sends surplus to locked drawers first, then matching stores. It leaves unfamiliar supplies
in the pack. Restock takes only the shortfall. Protected cargo counts towards your reserve.
The same actions work at a single Stowage store without a tag. A held pack takes priority there.
The tag binds to a controller's identity, so a replacement at the same coordinates needs rebinding.

### Try a partial transfer

For copper that stacks to 25, the drawer holds 800. Start at 760. Take 25 and 23 copper,
three torches and a protected pickaxe in the Iron Pack. Set a target of 16 torches.
Put 16 torches in the chest and select **Both**.

| Cargo | Preview | After confirmation |
| --- | --- | --- |
| Copper | Store 40, leave 8 because the drawer is full | 800 in the drawer, 8 in the pack |
| Torches | Collect 13 | 3 in the chest, 16 in the pack |
| Pickaxe | Keep it | Same pack slot and condition |

Confirming the same list again moves nothing. With another stack limit, leave 40 spaces in
the drawer and split the carried 48 across legal stacks.

## Items

| ID | Ingredients | Use |
| --- | --- | --- |
| `Stowage_Field_Chest` | 8 planks, 2 fibre | General storage |
| `Stowage_Drawer` | 6 planks, 1 copper bar | 32 stacks of one exact variant |
| `Stowage_Store_Controller` | 4 planks, 2 iron bars, 2 copper bars | Connect up to six touching stores |
| `Stowage_Field_Pack` | 4 light leather, 6 fibre | 27 slots, one fitting |
| `Stowage_Iron_Kit` | 4 iron bars, 2 light leather | Upgrade an open Field Pack |
| `Stowage_Iron_Pack` | Apply the Iron Kit | 54 slots, two distinct fittings |
| `Stowage_Pickup` | 2 iron bars, 2 fibre | Collect matching additions |
| `Stowage_Deposit` | 1 copper bar, 1 light leather | Stow surplus |
| `Stowage_Restock` | 1 iron bar, 1 light leather | Refill supplies on the list |
| `Stowage_Return_Tag` | 2 copper bars, 1 fibre | Bind locally and preview transfers |

## Other inventories

Hold the Return Tag and use **Secondary** on a compatible inventory. Click one pack stack
to preview Deposit into matching stock, or one list entry to preview Restock from the
available output. Confirm once per stack. The tag keeps its controller binding.
The face must permit access and the provider must identify its backing inventory.
Redirects and unidentifiable placements are excluded. A short deposit returns the difference
to the pack. If an inventory changes during a transfer, check ordinary storage and the ground nearby.

For integrations, resolve a fresh [Infinite item port](../../docs/standard.md#moving-items) with
`ItemLookup.find` on the world thread. Use the actual face, preview batches with `canInsertAll`
and check `previewInsertFrom` for overlapping stores. Respect the actual amount accepted.
Use `outputsOnly()` when collecting products. Carried packs expose no automation port.

[StockView](src/main/java/com/hytaleinfinite/stowage/StockView.java) gives a read-only snapshot
for a player UUID or an unattended caller. Merge overlapping routes by world and member UUID,
then by exact variant. Recheck access and revisions before use. A snapshot cannot reserve stock.
With the API and Kinetic builds from this branch, a Stock Link can see a drawer directly
and through a multi-store controller without counting it twice. The ledger queries
`ItemPort.stockSources()` and withdraws each allocation through the original route.
On older builds, connect either the controller or its members to avoid counting stock twice.
Lattice is optional. Its real bus, crafting and power-loss behaviour still require a partner build.

## Verification

Use JDK 25 at the repository root. Run `python tools/art/stowage.py` with Pillow and NumPy
to regenerate the original models, textures, inventory icons, screen, recipes and English text.
The last three commands require matching game and server assets.

```sh
./gradlew :stowage:build
./gradlew checkItemVisuals checkUiAtlas checkUiTranslations
./gradlew checkMods
./gradlew selfTest -PkineticTest=stowage
./gradlew selfTest -PkineticTest=stowageFamily
```

The first build includes [offline inventory checks](src/inventoryChecks/java/com/hytaleinfinite/stowage/InventoryChecks.java).
Both [server trials](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageTests.java)
use two simulated players and reopen the saved workshop. The family trial also runs a Glyph Rover,
a Circuitry Item Pipe, overlapping Kinetic Stock Links and partner item checks.
See the [development notes](../../docs/stowage/development.md)
for evidence and remaining validation. Wearing and placing a pack, linked access points,
remote transfers, further tiers and paired stores remain on the [roadmap](../../docs/roadmap.md).
