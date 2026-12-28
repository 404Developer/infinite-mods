# Stowage · first development build

[Approved design](README.md) · [Gameplay coverage](coverage.md) · [Compatibility trials](compatibility.md)

**28 December 2026 · Unreleased**

The `feature/stowage` branches in `infinite-mods` and `infinite-docs` track the first trip home. The published pack remains Hytale: Infinite 0.0.10 with six Infinite 0.9.0 jars. Stowage's local jar version follows that library baseline. It does not reserve a release number.

## What is in the jar

These are the actual inventory icons. Nine recipes use the **Tinkering** category at the Workbench. The Iron Pack is an in-place upgrade. Check the [item definitions](../../mods/stowage/src/main/resources/Server/Item/Items/Infinite) and [English descriptions](../../mods/stowage/src/main/resources/Server/Languages/en-US/stowage.lang) when changing the guide.

| Icon | Item ID | Scope | Ingredients or upgrade | Behaviour to check |
| --- | --- | --- | --- | --- |
| ![Field Chest](../../mods/stowage/src/main/resources/Common/Icons/ItemsGenerated/Stowage_Field_Chest.png) | `Stowage_Field_Chest` | S01 · C01 | 8 wood planks, 2 fibre | 27 slots. Move one item or a stack. Store matching supplies from ordinary inventory. |
| ![Drawer](../../mods/stowage/src/main/resources/Common/Icons/ItemsGenerated/Stowage_Drawer.png) | `Stowage_Drawer` | F01 | 6 wood planks, 1 copper bar | 32 stacks of one exact variant. Lock the sample and empty the drawer. The sample must remain without contributing to stock. |
| ![Store Controller](../../mods/stowage/src/main/resources/Common/Icons/ItemsGenerated/Stowage_Store_Controller.png) | `Stowage_Store_Controller` | N01 · N03 · N04 | 4 wood planks, 2 iron bars, 2 copper bars | Use permitted chests and drawers touching any of its six faces. No extra inventory or chain through another controller. |
| ![Field Pack](../../mods/stowage/src/main/resources/Common/Icons/ItemsGenerated/Stowage_Field_Pack.png) | `Stowage_Field_Pack` | B01 | 4 light leather, 6 fibre | 27 slots, one socket and up to nine packing list entries. Open with Secondary. |
| ![Iron Kit](../../mods/stowage/src/main/resources/Common/Icons/ItemsGenerated/Stowage_Iron_Kit.png) | `Stowage_Iron_Kit` | B01 · U01 | 4 iron bars, 2 light leather | Click the kit in the open pack. Consume it once and keep the pack identity, cargo, list, fitted module and protections. |
| ![Iron Pack](../../mods/stowage/src/main/resources/Common/Icons/ItemsGenerated/Stowage_Iron_Pack.png) | `Stowage_Iron_Pack` | B01 | Apply an Iron Kit to a Field Pack | 54 slots, two different fittings. Check slots on both pages. |
| ![Pickup](../../mods/stowage/src/main/resources/Common/Icons/ItemsGenerated/Stowage_Pickup.png) | `Stowage_Pickup` | U02 | 2 iron bars, 2 fibre | Collect new matching additions to ordinary storage when the pack already has the item or lists it. Leave previous stock alone. |
| ![Deposit](../../mods/stowage/src/main/resources/Common/Icons/ItemsGenerated/Stowage_Deposit.png) | `Stowage_Deposit` | B02 | 1 copper bar, 1 light leather | Stow eligible surplus. A locked drawer takes priority over other matching stores. |
| ![Restock](../../mods/stowage/src/main/resources/Common/Icons/ItemsGenerated/Stowage_Restock.png) | `Stowage_Restock` | B02 | 1 iron bar, 1 light leather | Take only the missing amount, subject to permitted stock and pack space. |
| ![Return Tag](../../mods/stowage/src/main/resources/Common/Icons/ItemsGenerated/Stowage_Return_Tag.png) | `Stowage_Return_Tag` | N06 | 2 copper bars, 1 fibre | Bind in person. Preview an action, change the backing stock and verify that the old preview cannot settle. Secondary on a compatible outside inventory previews one stack. |

## The workshop trial

1. Place the Store Controller between a Drawer and a Field Chest so each shares a face with it. Lock the copper sample, leave space for exactly 40 more and put 16 torches in the chest. Allow for native stack limits. For example, with a limit of 25, load the drawer with 760 copper and carry 25 plus 23.
2. Hold the Field Pack and use **Secondary**. In **Move**, click to transfer a stack or right-click for one. Try Pickup with a matching sample, then remove it by clicking its socket. Apply the Iron Kit to the loaded pack. Fit Deposit and Restock.
3. Carry 48 copper, three torches and a pickaxe in the pack. Use **Set list** to select the torches and choose **16**. Use **Protect** on the pickaxe slot. Carry only one pack for this example.
4. Hold the Return Tag and use the controller. Select **Bind held Return Tag here**, then **Both**. Before confirmation, check that the drawer, chest and pack are unchanged. **Confirm transfer** should leave eight copper, 16 torches and the protected pickaxe in the pack. The drawer is full and the chest has three torches. A repeat should move nothing.
5. Try a stale preview after a competing pull or a claim change. Reopen the same world and check all balances, the surviving empty drawer sample, the tag binding and the protected slot. Verify that a port obtained before block replacement no longer transfers anything.

The carried pack uses the hotbar or ordinary inventory. Wearing or placing it, remote access, multi-compartment drawers, a wider network, tanks and the higher tiers remain on the [checklist](coverage.md). The full groups remain open.

Before introducing the 81-slot Gold Pack, migrate the current 64-bit protected-slot field to a format that covers every slot. Prove that existing marks survive the migration and that protecting slot 65 leaves slot 1 unchanged.

## Interfaces for other mods

Use the [Infinite item API](../../api/src/main/java/com/hytaleinfinite/api/item/ItemPort.java) on the world thread. Resolve the actual face through `ItemLookup`. Simulate a batch with `canInsertAll` and a transfer with `previewInsertFrom`. Honour the actual amount committed. The controller contributes no extra stock. A direct drawer and the controller may overlap.

Use the matching development builds of API, Kinetic and Circuitry when testing overlapping stock links. On this branch, `ItemPort.stockSources()` returns the permitted physical sources for the current operation. A single inventory returns itself. Count the returned sources once per physical inventory, preserving any filters and face permissions. Omit the parent total. For example, a controller exposing seven copper in a drawer and four in a chest still offers eleven when a second link points directly at the drawer. Requesting twelve in all-or-nothing mode must leave both stores untouched.

For a native chest or another provider, use **Secondary** with the Return Tag on an accessible face. Select a pack slot to stow or a list entry to restock. The [external inventory screen](../../mods/stowage/src/main/java/com/hytaleinfinite/stowage/PortPage.java) previews one stack at a time. It rechecks the face, placement, reach, player inventory and available amount before committing. It needs a stable storage identity or a live block entity. It does not make that inventory a controller member.

On this branch, [`Containers.holdsItems`](../../api/src/main/java/com/hytaleinfinite/api/item/Containers.java) recognises native containers and a custom inventory marked with `"Tags": {"Infinite": ["PortableStorage"]}`. Mark both empty and filled bags to let other mods prevent nesting. Use the matching development API for that check. A tag gives no access to the bag's contents.

[StockView](../../mods/stowage/src/main/java/com/hytaleinfinite/stowage/StockView.java) is a read-only Stowage snapshot. Query it only when Stowage is available. Use the actor for a player operation and the automation context for a machine. Treat a missing view as inaccessible. Merge by world and **member ID**, then by item variant. Adding totals by endpoint counts overlapping views twice. Each balance uses a one-item example and a separate quantity. Recheck permissions, identity and revision before any action.

Lattice is the pack's Applied Energistics 2 project. Its bus, crafting reservations, power-loss behaviour and priorities still need the real partner build. A snapshot grants no transfer rights or reservation. The [A01–A08 tests](compatibility.md#digital-storage-trials) remain open. Keep the catalogue local until both projects agree a public API.

## Verification and handover

From the repository root with JDK 25, run the following checks. The first two commands need no game installation. Use a matching 0.8.x server and game assets for the last three.

```powershell
.\gradlew.bat build
.\gradlew.bat checkItemVisuals checkUiTranslations checkUiAtlas checkParticles
.\gradlew.bat checkMods
.\gradlew.bat selfTest -PkineticTest=stowage
.\gradlew.bat selfTest -PkineticTest=stowageFamily
```

| Check | Evidence and remaining work |
| --- | --- |
| Compilation and inventory | The repository builds with Hytale 0.8.3. The previous 0.8.0 Maven artefact returned HTTP 404. The manifest range remains `^0.8.0`. Run `:stowage:checkInventory` alone for [67 isolated checks](../../mods/stowage/src/inventoryChecks/java/com/hytaleinfinite/stowage/InventoryChecks.java). They use real inventory codecs and synthetic item definitions. |
| Asset checks | Item visuals, translations, UI atlas and particles pass. Menu art is close to the pack's internal budget. Recheck it when adding images. |
| Kinetic regression | After the change to overlapping stock views, the existing `stock` suite passed 1,081 checks in a disposable diagnostic world. Repeat `.\gradlew.bat selfTest -PkineticTest=stock` with matching assets. |
| First trip in a diagnostic world | With API and Stowage, 123 checks passed before shutdown and 21 on reboot. The [workshop trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageTests.java) exercises the 40 copper deposit, 13 torch withdrawal, protected pickaxe, tag binding, stale and repeated requests, simulated claim denial, empty lock, stock identity, signal output, inspector and block replacement. It also checks native chest restocking and a provider that accepts only three of the eight items it quoted. |
| Current family in a diagnostic world | All seven development jars loaded together. The expanded trial passed 174 checks before shutdown and 47 on reboot. Two Kinetic Stock Links correctly counted eleven copper through overlapping views. An order for twelve left the stores alone and an order for eleven emptied them once. Two simulated players set up the trip through the menu and competed to confirm it. A Glyph Rover took one copper from the drawer and a Circuitry Item Pipe returned it. Kinetic Cogwheel, Circuitry Core Silicon, Signals Lever, Rootstock Imperium Ingot and Glyph Paper went in through the controller and came out once through the chest after restart. Simulated inserts rejected Glyph Field Case, Circuitry Carry Case and Kinetic Toolbox. |
| Server validation | **Blocked on matching assets.** The installed game is 0.7.7. The 0.8.3 server rejects those assets with exit 6 even in an empty test folder. The 0.7.7 server lacks the inventory metadata validation class required by Infinite API. `checkMods` now fails on a non-zero server exit even when the logs contain no Infinite-specific error. |
| Real clients | Open. Test physical keys, slot feedback, labels after rotation, disconnects, death, two players opening the same store, a pipe and a Glyph Rover. |
| Field Guide | Local `infinite-docs` revision `2a1ba0c` includes the workshop, recipes, controls, compatibility table and mod author notes. The guide build passed 370 automated tests, 444 browser layout checks and 115 automated accessibility checks. The ten item definitions, recipes, names, descriptions, stack limits and icons match the development jar. |
| Release | No deployment. Repeat the [release baseline checks](README.md#delivery-through-switchyard) at handover. Keep Launcher Worker on hold until an accepted candidate is ready. |

Each diagnostic run used a fresh loopback-only void world on server 0.8.3, with validation failures tolerated for the older assets. Both Stowage trials reopened their original worlds with the same jars. The family trial powers down the Rover once the pipe returns the copper. An earlier run left its startup program enabled and saw an inconsistent stock reading on reload. Test an actively transferring workshop separately, accounting for items in transit. Repeat the normal Gradle trials with matching assets and strict validation before treating them as release evidence.
