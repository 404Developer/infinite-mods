# Stowage · workshop development build

[Approved design](README.md) · [Gameplay coverage](coverage.md) · [Compatibility trials](compatibility.md)

**29 December 2026 · Unreleased**

The `feature/stowage` branches in `infinite-mods` and [infinite-docs](https://github.com/404Developer/infinite-docs/blob/feature/stowage/Stowage.md) track the expanded workshop. Use the seven jars built together when testing with companion mods. The published pack remains Hytale: Infinite 0.0.10 with six Infinite 0.9.0 jars. Stowage's local jar version follows that library baseline. It does not reserve a release number.

## What is in the jar

The [catalogue](variants.md) lists the current definitions and acquisition paths. This workshop snapshot contains 193 items, 110 placeable items and 152 Workbench recipes. Five upgraded packs and 36 coloured packs come from modifying a loaded shell. See [equipment and controls](../../mods/stowage/README.md#open-and-equip-a-pack), [linked storage](../../mods/stowage/README.md#link-a-storage-wall) and [the bulk workshop](../../mods/stowage/WORKSHOP.md).

- **Store families** include six grades each of chest, barrel and Travel Trunk, 24 divided barrels, four drawer layouts, two compacting drawers, the Armoury and the Store Controller.
- **Nine liquid blocks** include six cisterns and three Fluid Drawers. Each drawer has a total of 32,000 mB, divided equally across its cells.
- **Six wearable pack tiers** have 27 to 120 slots and seven canvas choices. Each mounted Reservoir or Energy Cell trades nine slots for a separately metered resource. Only placed packs expose network ports. Lift the pack before upgrading.
- **The Finishing Bench** saves designs to a brush. Choose timber or colour and preview the cost of changing each surface. See [finishing and material options](../../mods/stowage/WORKSHOP.md).
- **Echo Drawers and Link Keys** connect multiple views to one saved tray. See [shared storage](../../mods/stowage/NETWORKS.md) for permissions, access points, linking, recovery and backups.
- **Fittings** have separate roles for general stores, drawers and packs. The [fittings guide](../../mods/stowage/README.md#fit-and-configure-a-module) covers installation and the nesting order.

- **[Compression](../../mods/stowage/README.md#link-slots-with-compression)** links successive slots for the different forms of one stock balance. Removing a partner recipe suspends access until the original prices return.
- **Stack fittings** change the capacity of general stores and packs. See [stack limits and replacements](../../mods/stowage/README.md#change-the-stack-limit) for host restrictions and rounding.
- **The [field kit](../../mods/stowage/WILDS.md)** adds bedrolls, two creature carriers, encounters, individual fitting toggles and saved packing lists.

### Supplies for the first trip

These ten original items still support the first workshop trial. Use the [item definitions](../../mods/stowage/src/main/resources/Server/Item/Items/Infinite) and [English descriptions](../../mods/stowage/src/main/resources/Server/Languages/en-US/stowage.lang) when changing the guide.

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

### Extend the trial

1. Join two matching chests with clear lids. Put different supplies in each, hold two higher kits and upgrade the pair. Split it and check both balances. Search a tray by name, sort it, turn a barrel, choose a cedar flat top and close one port. Pack a divided barrel and check each front after placing it again.
2. Wear a Copper Pack and use **Primary** on a Return Tag. Fit Refill, upgrade to Adamantite and top up three hotbar torches to 16. Protect slots 65 and 120. Unequip the pack, place it with **Primary** and try a pipe. Lift it and check that the old port stops immediately. Break and replace another loaded pack and restart the world.
3. Fill three stacked Field Cisterns with 19,000 mB. Lift the middle section. The other two should have 8,000 and 3,000 mB. Put the section back to restore all 19,000. Transfer 250 mB and verify a balance of 18,750. Use the fourth cell of a Fluid Drawer and keep its lock after draining it.
4. [Convert a small chest](../../mods/stowage/README.md#convert-a-small-chest) with **Secondary** on each tier kit. Leave the first slot empty and put an item with metadata in the last slot. Check the same position after conversion. Try changing stock during preview, nesting a pack and revoking placement permission before confirming. Each attempt should leave the kit unspent.
5. [Share a preset](../../mods/stowage/README.md#save-personal-settings) with a second player. Choose a name, remember Controls and a search, then take the matching stack into the hotbar first. Check the other player's view before and after reading the card and applying their own default. The typed search should stay private.
6. [Finish the workshop](../../mods/stowage/README.md#decorate-a-store) with a Fern body and Blackwood trim. Start with a joined chest, upgrade both halves, then brush the other stores through a controller. Count materials per changed surface. Wash a drawer, restore its finish, pack and move it. Reopen the world and check the joins, brush, lock, stock and colours.

The [pack codec](../../mods/stowage/src/main/java/com/hytaleinfinite/stowage/Pack.java) reads earlier Field and Iron saves and writes version 2 on the next edit. The second protection word starts at slot 65. The tests cover preserved marks, independence from slot 1, mismatched shells, unknown data and invalid slots. Keep a backup and use a separate save for development builds.

## Interfaces for other mods

Use the [Infinite item API](../../api/src/main/java/com/hytaleinfinite/api/item/ItemPort.java) on the world thread. Resolve the actual face through `ItemLookup`. Simulate a batch with `canInsertAll` and a transfer with `previewInsertFrom`. Honour the actual amount committed. The controller contributes no extra stock. A direct drawer and the controller may overlap.

Use the matching development builds of API, Kinetic and Circuitry when testing overlapping stock links. On this branch, `ItemPort.stockSources()` returns the permitted physical sources for the current operation. A single inventory returns itself. Count the returned sources once per physical inventory, preserving any filters and face permissions. Omit the parent total. For example, a controller exposing seven copper in a drawer and four in a chest still offers eleven when a second link points directly at the drawer. Requesting twelve in all-or-nothing mode must leave both stores untouched.

Use a one-item sample plus a separate amount for counted stock. Add the `long` balances from `visitStock`, keep each request within the positive `int` range and check `bulkStock` before asking for more than a native stack. Placed packs exclude protected slots, equipment and disallowed variants. A screen's quantity includes its reserve. Ordinary pipes and player withdrawals receive only native stacks.

For a native chest or another provider, use **Secondary** with the Return Tag on an accessible face. Select a pack slot to stow or a list entry to restock. The [external inventory screen](../../mods/stowage/src/main/java/com/hytaleinfinite/stowage/PortPage.java) previews one stack at a time. It rechecks the face, placement, reach, player inventory and available amount before committing. It needs a stable storage identity or a live block entity. It does not make that inventory a controller member.

On this branch, [`Containers.holdsItems`](../../api/src/main/java/com/hytaleinfinite/api/item/Containers.java) recognises native containers, a sealed store with `StowageStore` metadata and a custom inventory marked with `"Tags": {"Infinite": ["PortableStorage"]}`. Mark both empty and filled bags to let other mods prevent nesting. Use the matching development API for that check. A tag gives no access to the bag's contents.

Only a plain, closed `Furniture_*_Chest_Small` with native storage and no additional components qualifies for in-place conversion. A successful conversion invalidates the old chest port. Resolve the replacement through `ItemLookup`. A Store Card carries a name and options only. Changing a finish preserves the physical member ID. Neither feature confers inventory access or changes automation permissions.

Resolve [liquid ports](../../api/src/main/java/com/hytaleinfinite/api/fluid/FluidLookup.java) on the world thread. The loaded sections in a compatible cistern column share a storage identity. Check permissions across the whole column. Call `findAll` for separate Fluid Drawer cells and respect the quantity each port actually accepts. Resolve a new port after a split or join.

[StockView](../../mods/stowage/src/main/java/com/hytaleinfinite/stowage/StockView.java) is a read-only Stowage snapshot. Query it only when Stowage is available. Use the actor for a player operation and the automation context for a machine. Treat a missing view as inaccessible. Merge by world and **member ID**, then by item variant. Adding totals by endpoint counts overlapping views twice. Each balance uses a one-item example and a separate quantity. Recheck permissions, identity and revision before any action.

The [Lattice branch](https://github.com/404Developer/infinite-mods/commit/4b724e0d8744f428bef2fb580218601b732157e7) is the pack's Applied Energistics 2 project. See the [A01–A08 trials](compatibility.md#digital-storage-trials) for the exact partner-side changes under test. A snapshot grants no transfer rights or reservation.

## Verification and handover

From the repository root with JDK 25, run the following checks. The first three commands need no game installation. The playtest task assembles a separate ZIP in `build/stowage-test` with [installation instructions](../../mods/stowage/PLAYTEST.txt), licences and checksums for the player jars. Use a matching 0.8.x server and game assets for the last three.

```powershell
.\gradlew.bat build
.\gradlew.bat checkItemVisuals checkUiTranslations checkUiAtlas checkParticles
.\gradlew.bat stowagePlaytest
.\gradlew.bat checkMods
.\gradlew.bat selfTest -PkineticTest=stowage
.\gradlew.bat selfTest -PkineticTest=stowageFamily
```

| Check | Evidence and remaining work |
| --- | --- |
| Compilation and inventory | The repository targets Hytale 0.8.3. The manifest range remains `^0.8.0`. The [isolated suite](../../mods/stowage/src/inventoryChecks/java/com/hytaleinfinite/stowage/InventoryChecks.java) passed 5,302 checks including consecutive slot groups, stack fittings and the field kit. |
| Asset checks | Regeneration matched 1,236 resources and 204 previews byte for byte at `28aecb123`. The build now checks the UI images after processing. Reusing 14 byte-identical frames in Kinetic preserves the same pictures during each return stroke. The seven-mod build uses 66,700,776 of 67,108,864 pixels. With Lattice the total was 66,824,168 pixels. |
| Kinetic regression | After the change to overlapping stock views, the existing `stock` suite passed 1,081 checks in a disposable diagnostic world. Repeat `.\gradlew.bat selfTest -PkineticTest=stock` with matching assets. |
| API and Stowage diagnostic | 975 checks passed before shutdown and 210 on reboot. The [workshop trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageTests.java) exercised the 40 copper deposit, 13 torch withdrawal, protected pickaxe, tag binding, stale and repeated requests, simulated claim denial, empty lock, stock identity, signal output, inspector and block replacement. It also checked native chest restocking and a provider accepting three of eight offered items. |
| Every placeable variant | Both suites placed and reopened [47 stores and controllers](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StoreTests.java), [six packs and nine liquid blocks](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageTravelTests.java) and the Finishing Bench. Checks include a paired upgrade, a rotated cedar barrel, a taped three-way barrel, a dropped trunk, a worn upgrade and a lifted pack whose previous pipe no longer worked. A second pack kept seven torches after breaking, placing and restarting. A split column recovered all 19,000 mB, then delivered exactly 250 mB to the partly filled drawer. |
| Native conversion | [Six conversions](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageKitTests.java) alternated chest and barrel, one per tier. The original port expired and the exact item variant survived reboot. The trial rejected an open chest, changed contents, a nested pack and a placement veto. A claim change after the kit was taken and the native tray emptied returned the kit and restored the last slot with its original data. |
| Personal settings | [Two viewers](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageSettingsTests.java) shared a tray. Only one reopened the remembered search and withdrew into the hotbar. The second previewed the Store Card and applied it as a default. The card survived restart. Combined source, category and name selectors still picked the correct stack after a tag sort. Personal preference persistence has a codec test. Reconnecting a real player remains open. |
| Finishing | The [finishing trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/FinishTests.java) resolved 80 additional colour combinations on each of 77 shapes and states. Two simulated players tested separate body and trim costs, mixing, washing, a stale quote, a controller group, a rotated barrel and a moved drawer. A packed chest rejoined a plain neighbour and both upgraded to Copper. Their different finishes, stock and join survived restart. |
| Seven-mod diagnostic | 1,028 checks passed before shutdown and 236 on reboot. Two Kinetic Stock Links counted eleven copper through overlapping views. An order for twelve left the stores alone and an order for eleven emptied them once. Two simulated players competed to confirm a transfer. A Glyph Rover took one copper from the drawer and a Circuitry Item Pipe returned it. Kinetic Cogwheel, Circuitry Core Silicon, Signals Lever, Rootstock Imperium Ingot and Glyph Paper went in through the controller and came out once through the chest after restart. Simulated inserts rejected Glyph Field Case, Circuitry Carry Case and Kinetic Toolbox. |
| Seven-mod strict workshop | All seven jars in checkpoint `9b45ce5aa` passed 1,387 checks and 258 after restart. The [pack utility trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/PackUnitTests.java) charged a Circuitry drill by 512 E, retained 988 E, moved the drill to its low-charge model and kept 1,750 mB of water. Lifting the pack invalidated open ports. Both resources and the face settings survived replacement and restart. |
| Integrated Lattice branch | At `b1528a205` with 178 Stowage items, 275 checks passed on first boot and 36 on reload. After a cancellation, a new order reserved one copper bar from a drawer and two Fibre from a cell, survived interruption and produced one Blank Fitting. See the [specific trial conditions](compatibility.md#digital-storage-trials). |
| Playtest ZIP | Generate the seven-mod archive with `stowagePlaytest` in the Stowage checkout. Use a separate archive built from the combined branch for Lattice. Always retain the checksum file and test only one set of jars at a time. |
| Server validation | Matching Hytale 0.8.3 server and assets passed strict validation with seven mods and separately with Lattice. The [controller workshop](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/NetworkTests.java) with API and Stowage passed 1,309 checks and 229 after restart. This run preceded the dedicated pack utility tests. |
| Stack and field kit workshop | All seven jars at [28aecb123](https://github.com/404Developer/infinite-mods/commit/28aecb123445689a09ac5f673324dc0d3ee73475) passed 1,676 checks and 277 after restart. The [stack trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageScaleTests.java) retained 2,147,483,718 copper and a placed pack's 20 units across reboot. A list for nine bars kept nine bars with an Advanced Compactor active. |
| Consecutive slot groups | The [world test](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageCompressionTests.java) joins 19 bars and nine bundles. A crate, bundle and bar cost 91. Eight more bundles bring the underlying stock back to 81. The catalogue must never offer additional crates or bundles. |
| Stack fittings | [Slot checks](../../mods/stowage/src/inventoryChecks/java/com/hytaleinfinite/stowage/StackChecks.java) cover every multiplier, overflow into another slot, occupied reductions, exact samples, guarded reserves, counted stock, direct conversions and two full Extreme slots. |
| Field kit | The [server trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/WildsTests.java) ran with API and Stowage using the 151-recipe set. The full workshop passed 1,573 checks and 248 after restart. See [scope and restrictions](../../mods/stowage/WILDS.md#evidence). |
| Automatic compaction | The 1,475-check standalone workshop passed 241 restart checks. A barrel accepted 17 Fibre, produced four bales and one loose Fibre, unpacked a bale and used the separate irreversible option to make one Pressed Felt. Nineteen copper bars gave two bundles and one bar. |
| Reviewed disposal | [StowageIntakeTests](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageIntakeTests.java) passed in the 1,465-check standalone workshop with 240 restart checks. Of seven copper, the user discarded one manually and sent six through a port. Those six and three torches survived restart. The seven-mod checkpoint `9e4baddc8` passed 1,543 checks and 266 on reload. |
| Directional fittings | [MachineFeedTests](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/MachineFeedTests.java) passed in a strict 1,419-check two-mod workshop with 238 reload checks. A hopper moved four copper and left two torches. A barrel relayed 250 mB and left 750 mB. A placed pack received two 250 mB pulses. |
| Shared storage | A strict family run at `33feae103` passed 1,533 checks with 265 after restart. It included paid transfers through a second shared endpoint, a Signals Hopper, a filtered Circuitry pipe and a Glyph Rover competing with a Restock preview. See the [network notes](../../mods/stowage/NETWORKS.md). |
| Real clients | Open. Test physical keys, slot feedback, labels after rotation, disconnects, death, two players opening the same store, a pipe and a Glyph Rover. |
| Field Guide | The [unreleased workshop guide](https://github.com/404Developer/infinite-docs/blob/feature/stowage/Stowage.md) and [mod author notes](https://github.com/404Developer/infinite-docs/blob/feature/stowage/Stowage-API.md) track each handover. Run `node tools/stowage.js --check ../infinite-mods` in `infinite-docs` after updating definitions, artwork or acquisition paths. |
| Release | No deployment. Repeat the [release baseline checks](README.md#delivery-through-switchyard) at handover. Keep Launcher Worker on hold until an accepted candidate is ready. |

The earlier diagnostic rows used a disposable loopback world with older game assets. They document the earlier milestone. All current acceptance runs use the matching installation with strict validation. The family trial powers down the Rover after the pipe returns the copper. A transfer in progress during restart needs its own accounting for items in transit.
