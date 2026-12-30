# Stowage · workshop development build

[Approved design](README.md) · [Gameplay coverage](coverage.md) · [Compatibility trials](compatibility.md)

**30 December 2026 · Unreleased**

**Hold preview .4 for disposable tests only.** Breaking a fitted store after an item
definition changes can lose most of its contents. The
[safety review and acceptance tests](parity.md) take precedence over the historical
test results below. Keep the published API and the two .4 copies separate. Both new
development builds use the same Infinite API 0.10.0.

The `feature/stowage` branches in `infinite-mods` and [infinite-docs](https://github.com/404Developer/infinite-docs/blob/feature/stowage/Stowage.md) track the expanded workshop. Use the seven jars built together when testing with companion mods. The published pack remains Hytale: Infinite 0.0.10 with six Infinite 0.9.0 jars. Stowage's local jar version follows that library baseline. It does not reserve a release number.

## What is in the jar

The [catalogue](variants.md) lists the current definitions and acquisition paths. This workshop snapshot contains 216 items, 110 placeable items and 172 Workbench recipes. Packing a cistern column or Fluid Drawer produces a [Column Case](../../mods/stowage/COLUMNS.md). The two [supply fittings](../../mods/stowage/README.md#issue-a-private-supply) are server-issued. Five upgraded packs and 36 coloured packs come from modifying a loaded shell. See [equipment and controls](../../mods/stowage/README.md#open-and-equip-a-pack), [linked storage](../../mods/stowage/README.md#link-a-storage-wall) and [the bulk workshop](../../mods/stowage/WORKSHOP.md).

- **Store families** include six grades each of chest, barrel and Travel Trunk, 24 divided barrels, four drawer layouts, two compacting drawers, the Armoury and the Store Controller.
- **Nine liquid blocks** include six cisterns and three Fluid Drawers. Each drawer has a total of 32,000 mB, divided equally across its cells.
- [**Pack controls and protection**](../../mods/stowage/PERSONAL.md) cover selecting a tool against a live target, personal filters, energy and liquid exchange, and the four-pack limit. Slot protection, the physical Protection fitting and death rules are separate. A pack on the ground may have to wait for a nearby player at the limit to move clear.
- **Six wearable pack tiers** have 27 to 120 slots and seven canvas choices. Each mounted Reservoir or Energy Cell trades nine slots for a separately metered resource. Only placed packs expose network ports. Lift the pack before upgrading.
- **The Finishing Bench** saves designs to a brush. Choose timber or colour and preview the cost of changing each surface. See [finishing and material options](../../mods/stowage/WORKSHOP.md).
- **Echo Drawers and Link Keys** connect multiple views to one saved tray. See [shared storage](../../mods/stowage/NETWORKS.md) for permissions, access points, linking, recovery and backups.
- **Fittings** have separate roles for general stores, drawers and packs. The [fittings guide](../../mods/stowage/README.md#fit-and-configure-a-module) covers installation and the nesting order.

- **[Compression](../../mods/stowage/README.md#link-slots-with-compression)** links successive slots for the different forms of one stock balance. Removing a partner recipe suspends access until the original prices return.
- **[Personal services](../../mods/stowage/SERVICES.md)** add feeding, consumables, a portable anvil and smithy, and experience exchange with a compatible provider.
- **[Eight processing fittings](../../mods/stowage/PROCESSING.md)** save a recipe, pin materials and prepare costs for one batch. Furnaces, Smokers and Blast Furnaces offer automatic variants. Placed stations stop progressing while their section is unloaded.
- **[Reel Players](../../mods/stowage/README.md#listen-to-a-field-reel)** hold one or twelve physical reels. They send the listener short, private sound effects. The [generator](../../tools/sound/stowage.py) synthesises all three environments from scratch.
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
3. Fill three stacked Field Cisterns with 19,000 mB. Lift the middle section. The other two should have 8,000 and 3,000 mB. Put the section back to restore all 19,000. Transfer 250 mB and verify a balance of 18,750. Use the fourth cell of a Fluid Drawer and keep its lock after draining it. Pack the column with three tapes, preview the new position on solid ground and deploy. Reconnect it and check the same balance and port directions.
4. [Convert a small chest](../../mods/stowage/README.md#convert-a-small-chest) with **Secondary** on each tier kit. Leave the first slot empty and put an item with metadata in the last slot. Check the same position after conversion. Try changing stock during preview, nesting a pack and revoking placement permission before confirming. Each attempt should leave the kit unspent.
5. [Share a preset](../../mods/stowage/README.md#save-personal-settings) with a second player. Choose a name, remember Controls and a search, then take the matching stack into the hotbar first. Check the other player's view before and after reading the card and applying their own default. The typed search should stay private.
6. [Finish the workshop](../../mods/stowage/README.md#decorate-a-store) with a Fern body and Blackwood trim. Start with a joined chest, upgrade both halves, then brush the other stores through a controller. Count materials per changed surface. Wash a drawer, restore its finish, pack and move it. Reopen the world and check the joins, brush, lock, stock and colours.

The [pack codec](../../mods/stowage/src/main/java/com/hytaleinfinite/stowage/Pack.java) reads earlier Field and Iron saves and writes version 2 on the next edit. The second protection word starts at slot 65. The tests cover preserved marks, independence from slot 1, mismatched shells, unknown data and invalid slots. Keep a backup and use a separate save for development builds.

## Interfaces for other mods

The [family workshop](../../mods/stowage/PARTNERS.md) covers the five pack companions. See [Stowage and other mods](../../mods/stowage/INTEROP.md) for independent providers, host and filter definitions, compaction prices, finish presets and recovery. The six original pack jars are needed only for the migration test.

Use the [Infinite item API](../../api/src/main/java/com/hytaleinfinite/api/item/ItemPort.java) on the world thread. Resolve the actual face through `ItemLookup`. Simulate a batch with `canInsertAll` and a transfer with `previewInsertFrom`. Honour the actual amount committed. The controller contributes no extra stock. A direct drawer and the controller may overlap.

Use the matching development builds of API, Kinetic and Circuitry when testing overlapping stock links. On this branch, `ItemPort.stockSources()` returns the permitted physical sources for the current operation. A single inventory returns itself. Count the returned sources once per physical inventory, preserving any filters and face permissions. Omit the parent total. For example, a controller exposing seven copper in a drawer and four in a chest still offers eleven when a second link points directly at the drawer. Requesting twelve in all-or-nothing mode must leave both stores untouched.

Use a one-item sample plus a separate amount for counted stock. Add the `long` balances from `visitStock`, keep each request within the positive `int` range and check `bulkStock` before asking for more than a native stack. Placed packs exclude protected slots, equipment and disallowed variants. A screen's quantity includes its reserve. Ordinary pipes and player withdrawals receive only native stacks.

For a native chest or another provider, use **Secondary** with the Return Tag on an accessible face. Select a pack slot to stow or a list entry to restock. The [external inventory screen](../../mods/stowage/src/main/java/com/hytaleinfinite/stowage/PortPage.java) previews one stack at a time. It rechecks the face, placement, reach, player inventory and available amount before committing. It needs a stable storage identity or a live block entity. It does not make that inventory a controller member.

On this branch, [`Containers.holdsItems`](../../api/src/main/java/com/hytaleinfinite/api/item/Containers.java) recognises native containers, a sealed store with `StowageStore` metadata and a custom inventory marked with `"Tags": {"Infinite": ["PortableStorage"]}`. Mark both empty and filled bags to let other mods prevent nesting. Use the matching development API for that check. A tag gives no access to the bag's contents.

A closed, single-block furniture chest with plain native storage can qualify for [in-place conversion](../../mods/stowage/WORKSHOP.md#converting-a-native-chest). The allowlist includes six 0.8.3 variants with other naming patterns. Special drops, occupied lids, active viewers or extra components can prevent conversion. A successful conversion invalidates the old chest port. Resolve the replacement through `ItemLookup`. A Store Card carries a name and options only. Changing a finish preserves the physical member ID. Neither feature confers inventory access or changes automation permissions.

Resolve [liquid ports](../../api/src/main/java/com/hytaleinfinite/api/fluid/FluidLookup.java) on the world thread. The loaded sections in a compatible cistern column share a storage identity. Check permissions across the whole column. Call `findAll` for separate Fluid Drawer cells and respect the quantity each port actually accepts. Resolve a new port after a split or join.

[StockView](../../mods/stowage/src/main/java/com/hytaleinfinite/stowage/StockView.java) is a read-only Stowage snapshot. Query it only when Stowage is available. Use the actor for a player operation and the automation context for a machine. Treat a missing view as inaccessible. Merge by world and **member ID**, then by item variant. Adding totals by endpoint counts overlapping views twice. Each balance uses a one-item example and a separate quantity. Recheck permissions, identity and revision before any action.

The [Lattice branch](https://github.com/404Developer/infinite-mods/commit/4b724e0d8744f428bef2fb580218601b732157e7) is the pack's Applied Energistics 2 project. See the [A01–A08 trials](compatibility.md#digital-storage-trials) for the exact partner-side changes under test. A snapshot grants no transfer rights or reservation.

## Testing the launcher preview

The [seven-mod baseline](https://github.com/404Developer/infinite-mods/tree/cd6b7453a04f47a809a9ed87c602383ad4e34856) and [eight-mod baseline with Lattice](https://github.com/404Developer/infinite-mods/tree/c3d9c8994e16f3dc67fae111f72d7312dd8b9353) use separate instance IDs. Version `0.0.10-stowage.3` was tested on Windows. The subsequent `.4` build is held for the [save defects](parity.md). The released instance stays on 0.0.10.

For a new instance choose **Library → Browse modpacks → Install from elsewhere → From a .infpack file…** in Hytale: Infinite. Choosing the archive installs it immediately. Choose **Go play** and check **7/7 mods** or **8/8 mods** before pressing **Play**. For an existing preview, close the game, back up the test world and choose **Instance → Update from file…** for the same variant. The local upgrade trial kept a save, a custom configuration and the original game folders in both variants. Reapplying the same archive changed no jars. An update using the other pack ID was refused.

### Checking the two unpublished builds

Keep the seven-mod and Lattice workspaces separate. Build each with JDK 25 and
`./gradlew stowagePlaytest checkMods`. Each result contains a Hytale: Infinite
installation archive and the matching server ZIP. Leave the pair together.
The following check reads the two pairs without installing them. Adjust the
two paths for your checkouts.

```powershell
py -B tools/verify/test_stowage_previews.py
$seven = "build/stowage-test/Infinite-Stowage-playtest.infpack"
$eight = "../stowage-lattice/build/stowage-test/Infinite-Stowage-Lattice-playtest.infpack"
py -B tools/verify/stowage_previews.py $seven $eight --version 0.0.10-stowage.5-dev
```

The check covers the identities and counts, the mod manifests, the API floor,
all files in both bundles and each server checksum. It compares the actual
Infinite API and Stowage JARs across both builds. A matching version string
alone can hide a binary difference. Run `checkApiLinkage` on each build for
the independent method and field checks. These checks do not enrol a pack in
an update feed or change the published pack.

The local `0.0.10-stowage.5-dev` rehearsal passed on the seven- and eight-mod
trees. The two server ZIPs matched all 15 JARs in the respective launcher
archives. Both copies of Infinite API 0.10.0 had SHA-256
`da353925b906e8a157ff7fe66e746b7769c4bdbd39fbf93ee6476d6a1729f4ab`.
Both Stowage copies had SHA-256
`e65b677df3207bb0a683bf590b47c65fe4ce47c84e86466d41bc33a1080b5767`.
This identifies the rehearsal build only.

The offline Hytale: Infinite installer used isolated instance folders for
each variant, first for a fresh installation and then for a preview .4
update. It enabled the expected seven and eight mods on 0.8.3, required no
manual downloads, restored the original folders after handover, retained
the test save and settings markers and refused the other preview's ID.
This tests the launcher's file handling. The separate server migration
suite checks actual world contents. Neither run starts a graphical client.

### Verify stock across preview versions

Use two trusted **local** installer archives from the same family. The new
archive must have its matching server ZIP alongside it. Set `JAVA_HOME` to
JDK 25. For example, in the seven-mod checkout with preview .4 archived in
its own folder, run the following.

```powershell
$old = "build/stowage-test/0.0.10-stowage.4/Infinite-Stowage-playtest.infpack"
$new = "build/stowage-test/Infinite-Stowage-playtest.infpack"
$server = "$env:APPDATA/Hytale/install/release/package/game/latest/Server/HytaleServer.jar"
py -B tools/verify/stowage_saved_stock.py $old $new $server
```

Use the matching 0.8.3 server. The [runner](../../tools/verify/stowage_saved_stock.py)
loads the two sets of JARs in separate JVMs. The [fixture](../../tools/verify/CheckSavedStock.java)
uses the original codecs and test item definitions. Files live in a temporary
directory. No player or world is needed.

Each preview family passed 70 item cases. A drawer, an empty locked front with
a second balance, a chest, a divided barrel, a press, a compressed chest and
an Iron Pack went through ten changes of stack limits or available items.
The test checks .4 shells as well as loose blocks saved or broken under the
new definitions. Each affected block yields one sealed store. Restoring the
definitions recovers the exact paid stock, including the 50,000-item drawer.

Each family also passed 12 liquid configurations. The older JARs filled and
locked every cell on one-, two- and four-front drawers with each capacity
fitting. Both placed and packed copies retained their previous volumes.
Deposits resumed only after the level fell below the smaller limit.

### Preview .4

Build each variant in its own checkout with JDK 25 and `./gradlew stowagePlaytest`. Each pair under `build/stowage-test` contains the same jars. The launcher takes the `.infpack`. The server takes the matching `.zip` and includes `SHA256SUMS.txt`.

| Build | Filename before the extension | Inventory checks | Packaged menu images |
| --- | --- | ---: | ---: |
| [API, five companion mods and Stowage](https://github.com/404Developer/infinite-mods/tree/9400c9f98d6139c12179e93551735d422aa71248) | `Infinite-Stowage-playtest` | 10,289 | 1,797 |
| [Same family with Lattice](https://github.com/404Developer/infinite-mods/tree/a6238bbee928defee080c474f0e5f7653cc2d73a) | `Infinite-Stowage-Lattice-playtest` | 10,293 | 1,828 |

Both builds passed strict asset validation on Hytale 0.8.3. The seven-mod login and Creative hub suite passed 239 checks. The eight-mod suite passed 240. Both encoded and decoded 52 packets. Every packaged jar matched its login run and its dedicated server archive by SHA-256.

Each server trial reopened its own disposable save on the second boot. The first two runs used only the API and Stowage player jars from the seven-mod preview. The other runs used every player jar in their respective previews. We matched the SHA-256 digest of each tested player jar to both the `.4` launcher archive and the dedicated server ZIP. The test driver and independent provider stay out of both packages.

| Workshop | Gradle command | First boot | After restart |
| --- | --- | ---: | ---: |
| [API and Stowage alone](https://github.com/404Developer/infinite-mods/tree/e27a1dd7ec0386cda9539988ebb124012835e019) | `./gradlew selfTest -PkineticTest=stowage` | 3,530 | 312 |
| [API and Stowage with an independent provider](https://github.com/404Developer/infinite-mods/blob/c26d0a8174c815e40e033f5ba469da4e2ebc12d6/tools/selftest/src/main/java/com/hytaleinfinite/selftest/ServiceTrials.java) | `./gradlew selfTest -PkineticTest=stowageInterop` | 4,484 | 373 |
| [Seven mods](https://github.com/404Developer/infinite-mods/tree/c26d0a8174c815e40e033f5ba469da4e2ebc12d6) | `./gradlew selfTest -PkineticTest=stowageFamily` | 13,187 | 617 |
| [Eight mods with Lattice](https://github.com/404Developer/infinite-mods/tree/21d9f249ce38e3784c78fa2941dbb3278e2e3122) | `./gradlew selfTest -PkineticTest=stowageLattice` | 3,032 | 1,939 |
| [Eight mods with an independent provider](https://github.com/404Developer/infinite-mods/blob/4a8183b325e4c7fae1d145c76096d71c43dd4b5d/docs/stowage/network-trials.md#preview-4) | `./gradlew selfTest -PkineticTest=stowageLatticeInterop` | 2,627 | 2,413 |

For a single player, [check a Rootstock transfer after restart](../../mods/stowage/SERVICES.md#check-a-rootstock-transfer-after-restart) in the seven-mod preview. A full capsule should account for 1,200 XP across the capsule, player, cistern and pack. Use Rootstock's rate of 10 mB per point. The independent add-on trial uses 7 mB per point.

For a multiplayer workshop, try [two players and the last copper bar](https://github.com/404Developer/infinite-mods/blob/4a8183b325e4c7fae1d145c76096d71c43dd4b5d/docs/stowage/network-trials.md#two-players-and-the-last-copper-bar). When the Lattice processor has paid for a Blank Fitting, the other player's Restock confirmation should refresh from **1 out** to **0 out**. The scripted trial accounted for the last bar in all 18 races at 1, 64 and 256 stores. A real two-player session remains open.

In two disposable launcher instances, a fresh installation of the previous preview followed by an update to `.4` replaced six jars in each variant. Rootstock was unchanged in both variants and Lattice was unchanged in the combined build. Both updates kept the saved game and custom configuration. The launcher restored the original folders, rejected a different pack ID and made no further changes on reapplying the correct archive.

The combined branch adds four checks for [mixed inventory slots](https://github.com/404Developer/infinite-mods/blob/a6238bbee928defee080c474f0e5f7653cc2d73a/mods/stowage/src/inventoryChecks/java/com/hytaleinfinite/stowage/PortableChecks.java). A one-item machine socket accepts one unit in a preview and the same one on payment. A neighbouring item pocket cannot accept another bag.

The [native inventory changes](../../mods/stowage/INTEROP.md#recognise-a-native-inventory) also passed the family workshop with 13,185 checks and 617 on restart, and the independent partner workshop with 4,481 and 373. Those trials used the same 26 changed source files before the final texture packaging change. In a separate copied-save trial the test provider was removed and restored, with 138 and 140 checks respectively. The unavailable pack retained its original contents. Rollback to an untouched copy passed 105 checks.

### Creative hub regression

In Crossroads, Hytale can process player input while chunk simulation is off. The first preview waited for a simulation step after clicking a pack slot. The [menu handler](../../api/src/main/java/com/hytaleinfinite/api/ui/BlockScreen.java) now queues work on the owning world thread for open pages with pending input. Machines remain stopped. The slot backgrounds use native panels and only allocated fitting sockets are drawn.

In the [previous Lattice preview](https://github.com/404Developer/infinite-mods/tree/de02f0827302dc068fc13d983f0fe5ca6c96587c) on a Windows client, **Secondary** opened the Field Pack in Crossroads. All 27 cargo slots, nine list entries and one socket appeared without missing sprites. A right-click moved one of 64 empty Field Chests, leaving 63 in the hotbar. Fittings, Back, Close and reopening worked. The slot count remained correct. An empty socket still showed blank buttons, and the previous Open Pack and Toggle Fitting keys conflicted with the player list and Creative mode. **Y** correctly asked for a Tool Selector. Crossroads has player saving disabled. Use a separate world with player saving enabled when testing persistence.

Preview `.3` hides controls until they apply. An empty fitting socket shows how to install a fitting. Install one by clicking it in the inventory or hotbar. Choose **Back**, then click its socket to remove it from a pack. Use **I** for Open Pack, **L** for Toggle Fitting and **Y** for Select Tool. Check saved bindings under Controls if the new defaults do not take effect. On the Windows client, the updated eight-mod preview repeated the one-and-63 transfer in Creative and installed Pickup through the empty socket's instructions. In Adventure, **L** paused Pickup. Dragging the loaded Field Pack into **Chest** showed the straps and backpack on the rotating player. The tooltip showed a stored chest and one fitting. With the stack selected, **I** reopened the worn pack. The screen still showed one chest inside, 63 outside and Pickup paused. Clicking the stack copied a sample without taking an item. **Enable** restored Pickup and retained **Exact stack**. Very short key taps could be missed. A deliberate press worked. Creative key bindings and a physical tool swap still need testing.

The [hub trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/HubMenuTests.java) runs after the asset checks in `stowageLogin`. It first reads the packaged layout to check which controls the client would draw without an update. In a disposable Creative world it disables simulation, opens a Field Pack, moves one of eight chests and rejects a second click from an unacknowledged view. The next fresh click leaves two chests in the pack and six in the hotbar. The test exercises all three advertised actions, installs and removes Pickup and checks the instructions and item counts again. All 239 login and hub checks passed with seven mods. The Lattice build passed all 240. Each build passed 10,237 isolated inventory checks. The standalone API and Stowage workshop also passed 3,530 checks and another 312 after restart.

### Shared menu textures

The Windows client accepted the Stowage menu in preview `.3`. Its log also reported 1,616 rejected images across the pack, including 115 Hytale controls and all 31 Lattice menu textures. The previous budget counted only mod images. The game and the mods share the same texture atlas.

Preview `.4` ships [pixel-doubled menu art](../../build-logic/src/main/kotlin/infinite/gradle/PackMenuTextures.kt) at its logical size. Every group of four pixels must have identical colour and alpha before it can be replaced by one. This compacted 1,504 panels and retained 33 high-detail textures at their authored resolution. The build also pads 153 held Glyph Rover textures to 128 × 96 without moving any pixels. The item check now includes generated appearances.

Run `python -m unittest test_menu_textures test_glyph_screens.RoverTest.test_packaged_held_rovers` from `tools/art` after building the jars. The family budget is now 25,165,824 pixels. The seven-mod build uses 17,573,051. With Lattice the total is 17,696,443. The jar comparisons passed on both variants. The [client checks](../../mods/stowage/PLAYTEST.txt) in the next set of test worlds are still needed to verify the logs, icons and button appearance in the new build.

## Verification and handover

From the repository root with JDK 25, run the following checks. The first three commands need no game installation. The playtest task writes an importable `.infpack` in `build/stowage-test` and a matching dedicated server ZIP. Follow the [installation instructions](../../mods/stowage/PLAYTEST.txt) to create a separate instance in Hytale: Infinite. Use matching 0.8.3 server and game assets for the remaining commands. The
[recovery test](../../mods/stowage/NETWORKS.md#reproduce-an-interrupted-save) deliberately interrupts its own disposable server.
The [file fault test](../../mods/stowage/NETWORKS.md#test-a-damaged-shared-save) uses a separate disposable copy. It checks that a missing marker, a substituted ledger and a truncated or missing receipt prevent transfers.
Individual Stowage boots have a 20-minute timeout. Use `-PselfTestTimeoutMinutes` to change it.

```powershell
.\gradlew.bat build
.\gradlew.bat checkItemVisuals checkUiTranslations checkUiAtlas checkParticles
.\gradlew.bat stowagePlaytest
.\gradlew.bat checkMods
.\gradlew.bat selfTest -PkineticTest=stowageLogin
.\gradlew.bat selfTest -PkineticTest=stowage
.\gradlew.bat selfTest -PkineticTest=stowageFamily
.\gradlew.bat selfTest -PkineticTest=stowageInterop
.\gradlew.bat selfTest -PkineticTest=stowageRecovery
.\gradlew.bat selfTest -PkineticTest=stowageFileFaults
.\gradlew.bat selfTest -PkineticTest=stowageRoutes
.\gradlew.bat selfTest -PkineticTest=stowageSurvey
.\gradlew.bat selfTest -PkineticTest=stowageCarriers
```

The [Field Guide](https://github.com/404Developer/infinite-docs/tree/cfcf9ad0add4137aa21446af7b1337dcd3d710dd) for [the seven-mod checkpoint](https://github.com/404Developer/infinite-mods/tree/a96807f756b2bfbc0dfcb29e91e27f734567d7bb) passed 454 automated tests, 564 browser layouts and 145 accessibility checks. The [optional Lattice build](compatibility.md#digital-storage-trials) uses a separate set of eight jars.

| Check | Evidence and remaining work |
| --- | --- |
| Shared files | [Version 2 channel recovery](../../mods/stowage/NETWORKS.md#interrupted-shared-saves) runs the six-boot interruption, quarantine and restored-copy checks with two Void worlds. A separate native version 1 seed migrated on first payment. An additional fault trial checked missing, truncated and substituted files while the server was running. Counts, port availability and original bytes were checked before and after repair. Full ledger rewrites are synchronous and can stall a busy world. |
| Physical fronts | The [front trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/FrontTests.java) targets the pull and panel, checks rotation, locks at zero, claim changes and removal, then exercises 256 four-way drawers. A viewer is assigned at most 24 panels. Shared world limits are 64 panels and 512 display entities. New panels use at most 72 parts per batch. Plain trays without a selected display skip observer checks. In the Lattice run, all three wall sizes recorded 80 idle contacts over 300 ticks and zero on restart. Check the [client exercise](../../mods/stowage/PLAYTEST.txt) for readability and hit alignment. |
| Creature carriers | The [role trial](../../mods/stowage/WILDS.md#evidence) passed 303 checks and 143 after restart on matching 0.8.3 files. It includes a serialised third-party bag, all fourteen supported roles, copied receipts and a maximum-size grizzly. |
| Trail equipment | [The pack trials](../../mods/stowage/PERSONAL.md#what-the-server-checks) check all 42 tier and canvas combinations, native damage, timed expiry, access while worn, reconnects and a contested creature release. In two seeded worlds, four of 256 eligible chests held packs. Nine of 512 scouts wore one, with nine original drops accounted for. A separate [natural survey](../../mods/stowage/PERSONAL.md#natural-terrain) recorded 22 distinct packs among 623 eligible stashes in 2,048 chunk columns. Every surveyed container retained its stack types, quantities and pack IDs after restart. Natural scout populations remain unmeasured. |
| Kinetic recipe guide | The [guide and order checks](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageRecipeTests.java) exercise 196 recipe views for the 172 bills with 475 ingredient entries. The complete set produces 175 items, including four Reinforced Tape. They also check English and French searches, ingredient alternatives and two competing orders for one parcel. |
| Workbench payments | [Craft every registered recipe](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageWorkbenchTests.java) on a native Workbench in Adventure mode. Check the registry against the generated list, withhold one unit of the last ingredient, then pay the full bill. All 172 bills returned their expected products. A taped Drawer with seven copper could not be spent on an Echo Drawer. |
| Pump and pack updates | On matching 0.8.3 files, the API and Stowage workshop passed 3,391 checks and 307 after restart. The seven-mod workshop passed 6,112 and 608. The latter includes a paid pump held by a lever before shutdown and after restart. The independent [charging trial](../../mods/stowage/INTEROP.md#charge-an-item-from-another-mod) uses a separate test add-on. |
| Live liquids and harvests | [Active transfer checks](../../mods/stowage/COLUMNS.md#active-transfer-checks) cover paused ports, individual cell selectors, two liquids on one pipe, switching claims and unloading a working column. The [shared harvest](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/SharedHarvest.java) uses a real seed wheel and contested stock. |
| Route boundaries | The [controller trial](../../mods/stowage/NETWORKS.md#test-a-route-across-a-chunk-boundary), [two-session trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageSessions.java), and [placed pack gauges](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageMeters.java) passed 118 checks and 266 after restart. Liquid and charge transfers kept the open pack usable. An external cargo change closed it. A side change retired cached handles. Lifting removed both fitting badges. One viewer waited for a screen update while a second changed the stock. Their private settings and separate inventories survived reconnection. A stale area review and a denied claim both left the original links intact. Of 64 pending Return Tag previews, only one claim on the 15 reachable ore succeeded. |
| Companion mods and upgrades | [The test plugin](../../mods/stowage/INTEROP.md#reproduce-the-tests) exercises sealed ports, interrupted registrations, all 2,575 drawer capacity arrangements and automated transfers across a restart. [The family trial](../../mods/stowage/PARTNERS.md) covers real machines, equipment, pipes and permissions. For a save upgrade start with copies of the exact 0.0.10 jars. |
| Compilation and inventory | The repository targets Hytale 0.8.3. The manifest range remains `^0.8.0`. The [isolated suite](../../mods/stowage/src/inventoryChecks/java/com/hytaleinfinite/stowage/InventoryChecks.java) passed 6,691 checks on the 216-item column build. |
| Glyph and Stowage | At [04b238a72](https://github.com/404Developer/infinite-mods/commit/04b238a72ffaa7b2fa18634b6eccc1b5f643f621), the seven-mod workshop passed 1,975 checks and 297 on restart. A Terminal paged the visible stock and a Display showed LOW 9. The Rover remained powered holding one copper at shutdown, delivered it once on restart and left all eleven bars accounted for. With the API and Stowage alone, 1,835 and 265 passed. [Reproduce the trials](compatibility.md). |
| Column Cases | [Column tests](../../mods/stowage/COLUMNS.md) exercised physical moves, interrupted payments, two independent viewers, recovery, per-face limits, paid finishes and a four-cell case containing 8,589,934,588 mB. Before integration with the Glyph catalogue, the standalone workshop passed 2,017 and 281 on restart. The seven-mod workshop passed 2,116 and 310. Both used matching 0.8.3 files. |
| Asset checks | Regeneration matched 1,289 workshop resources, 217 previews and all 48 audio assets byte for byte for the 205-item build. The build now checks the UI images after processing. Reusing 14 byte-identical frames in Kinetic preserves the same pictures during each return stroke. These older builds used nearly the entire allowance of 67,108,864 pixels. The [menu check](#shared-menu-textures) explains why the allowance changed. |
| Processing workshop | [340a7821c](https://github.com/404Developer/infinite-mods/commit/340a7821cb1903d2705d527186ecb24c53f26089) passed the build, strict asset validation, 1,833 solo checks and 263 after restart. The seven-mod workshop passed 1,932 and 292. Regenerating the visual assets matched 1,330 resources and 227 previews byte for byte. |
| Kinetic regression | After the change to overlapping stock views, the existing `stock` suite passed 1,081 checks in a disposable diagnostic world. Repeat `.\gradlew.bat selfTest -PkineticTest=stock` with matching assets. |
| API and Stowage diagnostic | 975 checks passed before shutdown and 210 on reboot. The [workshop trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageTests.java) exercised the 40 copper deposit, 13 torch withdrawal, protected pickaxe, tag binding, stale and repeated requests, simulated claim denial, empty lock, stock identity, signal output, inspector and block replacement. It also checked native chest restocking and a provider accepting three of eight offered items. |
| Every placeable variant | Both suites placed and reopened [47 stores and controllers](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StoreTests.java), [six packs and nine liquid blocks](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageTravelTests.java) and the Finishing Bench. Checks include a paired upgrade, a rotated cedar barrel, a taped three-way barrel, a dropped trunk, a worn upgrade and a lifted pack whose previous pipe no longer worked. A second pack kept seven torches after breaking, placing and restarting. A split column recovered all 19,000 mB, then delivered exactly 250 mB to the partly filled drawer. |
| Native conversion | [Six conversions](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageKitTests.java) alternated chest and barrel, one per tier. The original port expired and the exact item variant survived reboot. The trial rejected an open chest, changed contents, a nested pack and a placement veto. A claim change after the kit was taken and the native tray emptied returned the kit and restored the last slot with its original data. |
| Personal settings | [Two viewers](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageSettingsTests.java) shared a tray. Only one reopened the remembered search and withdrew into the hotbar. The second previewed the Store Card and applied it as a default. The card survived restart. Combined source, category and name selectors still picked the correct stack after a tag sort. Personal preference persistence has a codec test. Reconnecting a real player remains open. |
| Finishing | The [finishing trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/FinishTests.java) resolved 80 additional colour combinations on each of 77 shapes and states. Two simulated players tested separate body and trim costs, mixing, washing, a stale quote, a controller group, a rotated barrel and a moved drawer. A packed chest rejoined a plain neighbour and both upgraded to Copper. Their different finishes, stock and join survived restart. |
| Seven-mod diagnostic | 1,028 checks passed before shutdown and 236 on reboot. Two Kinetic Stock Links counted eleven copper through overlapping views. An order for twelve left the stores alone and an order for eleven emptied them once. Two simulated players competed to confirm a transfer. A Glyph Rover took one copper from the drawer and a Circuitry Item Pipe returned it. Kinetic Cogwheel, Circuitry Core Silicon, Signals Lever, Rootstock Imperium Ingot and Glyph Paper went in through the controller and came out once through the chest after restart. Simulated inserts rejected Glyph Field Case, Circuitry Carry Case and Kinetic Toolbox. |
| Seven-mod strict workshop | All seven jars in checkpoint `9b45ce5aa` passed 1,387 checks and 258 after restart. The [pack utility trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/PackUnitTests.java) charged a Circuitry drill by 512 E, retained 988 E, moved the drill to its low-charge model and kept 1,750 mB of water. Lifting the pack invalidated open ports. Both resources and the face settings survived replacement and restart. |
| Independent Lattice provider | The [combined test branch](https://github.com/404Developer/infinite-mods/blob/b61ab14de79bde1c2ec74e7fade1faec1c3ebfe1/docs/stowage/network-trials.md#an-independent-item-and-fluid-provider) checked 32 harnesses with distinct serial numbers, a changing recipe, exact item filtering, 17-item stack sizes and a registered fluid. The test add-on stays outside the playtest archive. |
| Integrated Lattice branch | At `66cc27991` with 192 Stowage items, 296 checks passed on first boot and 40 on reload. They include routing ties, an export to a full barrel, 9,001 copper in a placed pack, a suspended job and a stale Return Tag preview. See the [specific trial conditions](compatibility.md#digital-storage-trials). |
| Launcher installation | Import `Infinite-Stowage-playtest.infpack` from this branch or `Infinite-Stowage-Lattice-playtest.infpack` from the combined checkout. The [Infinite installer](https://github.com/404Developer/hytale-infinite/tree/46f3360b18a03665658cec9bad68e4cdad76d44d) accepted both offline with no warnings. Its world rules enabled seven and eight mods respectively. Isolated folder handover restored the original test files, preserved a save through an update and refused a switch between pack IDs. The published pack remains separate. |
| Client login data | The earlier eight-mod build exceeded Hytale’s 1,677,721,600-byte block packet limit. The visual states now refer back to their family without repeating every sibling. Hytale 0.8.3 encoded and decoded 52 asset packets on each branch. The seven-mod block packet measured 435,743,205 bytes and the eight-mod one 452,655,838 bytes. The [Creative hub trial](#creative-hub-regression) checks input and counts after this step. |
| Server validation | Matching Hytale 0.8.3 server and assets passed strict validation with seven mods and separately with Lattice. The [controller workshop](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/NetworkTests.java) with API and Stowage passed 1,309 checks and 229 after restart. This run preceded the dedicated pack utility tests. |
| Stack and field kit workshop | All seven jars at [28aecb123](https://github.com/404Developer/infinite-mods/commit/28aecb123445689a09ac5f673324dc0d3ee73475) passed 1,676 checks and 277 after restart. The [stack trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageScaleTests.java) retained 2,147,483,718 copper and a placed pack's 20 units across reboot. A list for nine bars kept nine bars with an Advanced Compactor active. |
| Infinite supply | The [supply trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageSupplyTests.java) checked an Adventure grant, Creative operator status, privilege removal with the screen open, a second user, a denied claim, protected slots and extraction through the controller. The 207-item workshop passed 1,743 checks alone and 260 after restart. With companions it passed 1,842 and 289. |
| Retained recipes and processing | The [processing trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/ProcessingTests.java) checked a retained material choice, full cargo, a cancelled recipe, competing viewers, fuel, returned charcoal, a loaded job at restart and a second section unloaded with a timer running. Companion dust recipes for silver had different costs from ore. The test checks the chosen ingredient before accepting the quote. |
| Reels and personal services | [Reel checks](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageReelTests.java) exercise private playback, pause, resume, skipping, shuffle, repeat, ejection and leaving range. See [service evidence](../../mods/stowage/SERVICES.md#verification-on-hytale-083) for trades, feeding and personal experience. The first combined standalone workshop passed 1,703 checks and 259 after restart. The seven-mod build passed 1,802 live checks and 288 on reload with 205 Stowage items. All 6,190 isolated checks passed. |
| Consecutive slot groups | The [world test](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageCompressionTests.java) joins 19 bars and nine bundles. A crate, bundle and bar cost 91. Eight more bundles bring the underlying stock back to 81. The catalogue must never offer additional crates or bundles. |
| Stack fittings | [Slot checks](../../mods/stowage/src/inventoryChecks/java/com/hytaleinfinite/stowage/StackChecks.java) cover every multiplier, overflow into another slot, occupied reductions, exact samples, guarded reserves, counted stock, direct conversions and two full Extreme slots. |
| Field kit | The [server trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/WildsTests.java) ran with API and Stowage using the 151-recipe set. The full workshop passed 1,573 checks and 248 after restart. See [scope and restrictions](../../mods/stowage/WILDS.md#evidence). |
| Automatic compaction | The 1,475-check standalone workshop passed 241 restart checks. A barrel accepted 17 Fibre, produced four bales and one loose Fibre, unpacked a bale and used the separate irreversible option to make one Pressed Felt. Nineteen copper bars gave two bundles and one bar. |
| Reviewed disposal | [StowageIntakeTests](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageIntakeTests.java) passed in the 1,465-check standalone workshop with 240 restart checks. Of seven copper, the user discarded one manually and sent six through a port. Those six and three torches survived restart. The seven-mod checkpoint `9e4baddc8` passed 1,543 checks and 266 on reload. |
| Directional fittings | [MachineFeedTests](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/MachineFeedTests.java) passed in a strict 1,419-check two-mod workshop with 238 reload checks. A hopper moved four copper and left two torches. A barrel relayed 250 mB and left 750 mB. A placed pack received two 250 mB pulses. |
| Shared storage | A strict family run at `33feae103` passed 1,533 checks with 265 after restart. It included paid transfers through a second shared endpoint, a Signals Hopper, a filtered Circuitry pipe and a Glyph Rover competing with a Restock preview. See the [network notes](../../mods/stowage/NETWORKS.md). |
| Independent inventory | The [bench fixture](../../tools/interop/src/main/java/example/interop/Bench.java) rotates and exposes item, liquid and energy ports. The [trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageInteropTests.java) exchanges stock in both directions and rechecks attachments, filters, claims, equipment, recipes and a native furnace output after storage operations. |
| Family workshop | [Partner machines](../../mods/stowage/PARTNERS.md) move actual variants between a vault, ducts, funnel and drawer. The crop trial includes every base harvest. Portable cases, active Echo aliases and a Rover test both accepting and refusing items. The [seven-mod preview .2](https://github.com/404Developer/infinite-mods/tree/1cb569335bde7e9c74d3e42c2cf17f5cd57e380d) passed 13,181 checks and 617 on restart. The [powered Lattice trial](https://github.com/404Developer/infinite-mods/tree/de02f0827302dc068fc13d983f0fe5ca6c96587c) passed 3,032 checks and 1,939 on restart. |
| Save copies | [Upgrade and removal trials](../../mods/stowage/INTEROP.md#reproduce-the-tests) seed native inventories on published pack 0.0.10, upgrade the copy, reopen it, disable each companion on its own branch of that copy, restore and recheck. Rollback uses the unmodified pre-upgrade backup. |
| Real clients | [Windows sessions](#creative-hub-regression) verified the Creative transfer on `.2` and `.3`, plus the worn Field Pack, Pickup, filter samples and Adventure shortcuts I and L on `.3`. Check `.4` menu textures, tool selection, rotated labels, disconnects, death, two players sharing a store, a pipe and a Glyph Rover. |
| Field Guide | The [unreleased workshop guide](https://github.com/404Developer/infinite-docs/blob/feature/stowage/Stowage.md) and [mod author notes](https://github.com/404Developer/infinite-docs/blob/feature/stowage/Stowage-API.md) track each handover. Run `node tools/stowage.js --check ../infinite-mods` in `infinite-docs` after updating definitions, artwork or acquisition paths. |
| Release | No deployment. Repeat the [release baseline checks](README.md#delivery-through-switchyard) at handover. Keep Launcher Worker on hold until an accepted candidate is ready. |

The earlier diagnostic rows used a disposable loopback world with older game assets. They document the earlier milestone. All current acceptance runs use the matching installation with strict validation. The family trial powers down the Rover after the pipe returns the copper. A transfer in progress during restart needs its own accounting for items in transit.
