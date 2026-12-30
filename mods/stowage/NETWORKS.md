# Stowage networks

Development build for Hytale 0.8.3. All the items below are Workbench recipes in Tinkering. Their asset names start with `Stowage_`.

## Connect a workshop

1. Place a `Store_Controller`. By default it discovers touching stores immediately. Hold a `Linking_Tool` and use Secondary on the controller. Choose **Select controller**. The mark travels with this tool.
2. Use Secondary on another store and choose **Link**. The tool shows the placement coordinates and current binding. For a drawer wall, set **First corner** at one drawer and **Link region** at the opposite drawer. Press again after checking the number. The inclusive box can contain up to 4,096 blocks. A protected or out-of-range drawer cancels the whole edit. Confirmation scans the area again. If a drawer was added, removed or changed, review the new selection before confirming.
3. Use **Unlink** or **Unlink region** before assigning the drawer to another controller. Unlinked stores stay isolated until you choose **Allow discovery** or link them again. Unlinking a region skips unmarked drawers.
4. Use **Inspect** to highlight accessible stores for eight seconds. **Clear selection** on a controller removes the marker and first corner from the tool. These marks and the selected controller identify places. They confer no permissions.

The default drawer radius is eight blocks along each axis. Choose **Fit range** with one `Range_Fitting` in your hotbar or storage to reach 64. This extends explicit marks on item drawers, limited barrels, compacting drawers, Echo and fluid drawers. A controller holds up to 256 marks. **Recover range** needs room in your inventory. Unlink distant drawers before recovering the last fitting. Older controllers retain up to three paid fittings. Recover any extras one at a time without losing reach.

**Use adjacent only** keeps the six immediate neighbours, direct marks and marked wall links. Existing controllers retain their saved choice. **Discover connected** follows touching chests, barrels, trunks and general storage through a wall. The envelope extends 15 blocks along each axis from the controller. Place a `Store_Connector` in the chain to reach across a single empty block in a straight line. A solid obstruction blocks the route. Place and mark a `Wall_Link` next to a separate group to start another chain. The wall link fits against a wall. It uses the same 15-block envelope. Only explicitly marked drawers and immediate drawer neighbours join this route. Controllers and automation ports do not extend it.

[Server settings](SERVER.md#controller-discovery-and-reach) can change both radii and the initial discovery choice. A range reduction keeps every mark, fitting and stored payment. Out-of-range marks come back online when in range again.

Physical paths are cached. Changing a watched placement or its links invalidates affected routes. Each stock operation rechecks the installations, live permissions, relevant sides and any air gap. Unloaded stores are unavailable. Replacing a controller at the same coordinates does not take over old marks.

## Use ports

Mark each port with the Linking Tool as above. Each port is an entrance to its own controller. Nothing is stored in the port.

| Asset suffix | Item and fluid access | Personal use |
| --- | --- | --- |
| `Store_Input` | Insert | Link settings |
| `Store_Output` | Extract | Link settings |
| `Store_IO` | Both ways | Link settings |
| `Store_Access` | Both ways | Open the controller nearby, including Return Tags |

Choose a world face on the Linking Tool screen and cycle **Port** through both ways, output, input and closed. The built-in direction and live claim still apply. An input configured for output closes that face. The other faces keep their own settings. The controller and a direct drawer expose the same underlying storage identity. Stock callers can inspect each accessible member separately through `stockSources` and `stockInputs`. Multiple routes to the same drawer still count once. Fluid drawer cells are separate views of their original tank.

Open **Controls** at the controller or an access point. **Stow held** offers the held stack, including new types. **Stow matches** checks ordinary supplies in storage and keeps the hotbar intact. Both favour a locked sample, then a matching stack or remembered slot. Only a transfer that allows new types can start a new front. Higher drawer priority goes first within a rank. Ties keep the saved link order and fixed traversal order for neighbours. Equipment, packs and fittings are excluded from automatic deposits.

### Choose priority and apply group settings

Open the Linking Tool on an item or fluid drawer. Use **Priority −** and **Priority +** to change its number. **Step** cycles through powers of ten from 1 to 1,000,000. **Reset priority** restores zero. The number applies to the whole drawer. It survives unlinking and a controller change. A higher number also puts the drawer earlier in stock and fluid port lists. Choosing priority on a shared drawer changes only the physical route, never the shared contents.

For example, a locked Copper Bar drawer at zero receives bars before a matching unlocked drawer at ten. Lock both and the ten goes first. An armed port can dispose of matching excess only after ordinary compatible space runs out. A pipe holding an old tank handle must still respect newly available space. Use all the tank views for routing multiple liquids. A single-port pipe sees only the first accessible cell.

Use Secondary with the Linking Tool at the controller. **Group sample locks** locks every sampled, unlocked local drawer front. If all sampled fronts are already locked, it unlocks them and disarms their overflow settings. A compacting drawer has one shared lock across its forms. Empty, unlocked fronts have no sample to lock. Change Echo and other shared sample locks at the shared inventory.

**Group / counts**, **samples**, **locks**, **tiers**, **upgrades** and **fill** hide the selected display category across loaded stores. If that category is already hidden everywhere, the same button shows it again. This changes the category mask on each physical store. Individual front settings are retained.

Read the proposed change and number of affected fronts or stores. Press the same button again to confirm. Unavailable branches are skipped. A newly denied edit, stock change or membership change cancels the review. The operation applies once to the current members. New arrivals keep their own settings.

### Make a return trip

Hold a `Return_Tag` at the controller or either linked access point and choose **Bind**. The binding identifies the controller. With a pack fitted for Deposit, Restock or both, choose **Stow**, **Restock** or **Both** to preview. The pack keeps its requested quantity before offering surplus to existing matches. Equipment and protected slots stay put. Confirm within six blocks of the same entrance.

Another player, a machine or a craft taking items can change the available stock. Confirmation checks the entrance and controller, the members, their versions, the bound tag and selected pack. A stale confirmation transfers nothing and refreshes the quote. Review the new quantities before pressing again. A successful quote can pay out only once.

## Share one inventory

A `Link_Key` pairs two identical empty chests, barrels, item drawers, limited barrels or placed packs. Remove fittings, pairings, sample locks and slot plans first. Packs need the same tier and colour and no protected slots or restock targets. Use Secondary on the first store with the key, choose **New primary** and **Copy code**. Use Secondary with that key on the matching empty second store and choose **Join**.

For an `Echo_Drawer`, hold a Linking Tool and open the drawer with Use. Create a primary and copy its frequency. Repeat at another Echo drawer and choose **Join**. Up to 64 Echo endpoints can share a frequency, including across worlds on the same server. A saved frequency is separate from the tool's selected controller. Only the owner can use a copied code to add a view or change group membership. A player's ability to use a physical store still follows local permissions.

Open a linked store normally to see the shared inventory. Click a stack to transfer or right-click for one. Use **Next front** for divided stores. A linked pack opens the same inventory while carried. Only placed packs expose an automation port. Normal pack fittings, nesting, dyeing, pickup and Return Tag service are unavailable on a linked pack. Detach it first. One shared tray cannot be fitted or upgraded independently through one of its views.

**Clear tool** erases the code from the tool. Empty a group before detaching or resetting it. Detach secondary views before the primary. **Reset channel** on the primary retires the entire empty group after confirmation. At a retired endpoint use **Clear retired**. Breaking a linked store gives back its endpoint shell. The shell carries a reference and the original store settings. Replacing it reconnects to the same stock under a new placement identity. Protect a primary shell as carefully as the stored items.

An Echo channel holds 128 native stacks of one item. Existing 32-stack Echo saves retain their exact count. The server checks shared payments synchronously. Eligible single-channel changes use the journal between checkpoints. See [recovery, file formats and timings](SHARED.md) before moving or restoring a save. Ordinary unshared transfers stay local.

The server keeps the shared inventories in the Stowage plugin data folder. **Stop the server and back up that entire folder, all worlds, all player data and all other plugin data together.** Keep a clean copy before upgrading or testing recovery. Use one server process per save, on a filesystem that supports atomic file replacement in the same directory.

| File | What to expect |
| --- | --- |
| `Channels.bson` | The shared inventories and their views. A version 1 bank upgrades to version 2 on its first successful change. Opening a menu does not migrate it. |
| `Channels.bson.receipt` | A version 2 bank requires this file even after a clean stop. It records checksums of the ledger and its session state. It contains no items and cannot rebuild the ledger. |
| `Channels.bson.session` | IDs of channels modified since startup or still awaiting recovery. This file can be absent after a clean shutdown. |
| `Channels.bson.journal` | Ordered changes after the last checkpoint. Preserve this and any archived `.held` files with the full backup. |

A preview belongs to one ledger revision. Adding or removing a view invalidates older previews even if quantities stay the same. Each shared checkout verifies the saved bytes and prepares the files before requesting payment. A rejected inventory payment rolls back the edit. An uncertain outcome suspends transfers for recovery. Never use a file synchroniser or another server to edit a live bank. A checksum cannot detect the replacement of the entire save with a consistent older copy.

### Interrupted shared saves

The server saves inventories and the channel ledger separately. Before writing to a channel for the first time in a session, Stowage records its ID in `Channels.bson.session`. This small file holds identifiers only. It is normal to see it while playing. A clean shutdown clears the IDs written by that session. A transfer that cannot save its ledger does not request payment.

If a server stops abruptly, uncertain transfers stay closed while other channels can keep working. A later clean shutdown preserves unresolved holds. Follow the [operator recovery procedure](SHARED.md#when-a-view-says-needs-recovery) before deciding whether to restore a complete backup. A damaged marker, unreadable ledger or missing or mismatched version 2 receipt closes the bank. If a running server loses a file or detects an external change, even previously connected ports stop trading. An unavailable view cannot be reset or forgotten as a retired link.

1. Stop the server and preserve the whole interrupted save, including the entire plugin folder and any temporary files.
2. In a separate instance restore the complete backup from a clean shutdown. Use the same mod versions, world and player saves and plugin directories. Restore whole directories so the interrupted session marker cannot be left over in the restored copy.
3. Check the primary view and a second endpoint. Compare counts and player inventories with the backup before reopening the world to players.

Do not delete or edit the marker or receipt to reopen stock. Neither file can tell you whether the other end of a transfer was saved. Restoring the ledger alone could duplicate a paid item or lose it. A backup restores the state at its timestamp, including inventories and any world changes.

[Recovery checks](../../mods/stowage/src/inventoryChecks/java/com/hytaleinfinite/stowage/ChannelRecoveryChecks.java) exercise 64 views, competing withdrawals, a retired view, rejected payments, a failed disk write, an interrupted checkout, a damaged marker and restoration. The interruption test reopens a ledger without its shutdown callback. It does not simulate an operating system or hardware failure.

[File fault tests](src/inventoryChecks/java/com/hytaleinfinite/stowage/ChannelFaultChecks.java) cover short writes, failed replacements, interrupted rollback, duplicate marker IDs, file loss and size limits. Stowage checks existing files and proposed writes. The ledger limit is one sixteenth of the JVM maximum heap, capped at 2,147,483,639 bytes. The marker limit is one 128th of the heap, capped at 64 MiB. A file above the limit is refused. Check the heap before moving a large save to a smaller server. Never truncate a save to fit.

### Reproduce an interrupted save

Run `gradlew.bat selfTest -PkineticTest=stowageRecovery` with JDK 25 and a
matching 0.8.3 installation. The [six-boot test](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageRecovery.java)
creates two Void worlds with a shared chest, a pair of packs and two
Echo drawers on different world threads. It keeps the first stopped save
and works on two separate copies under `build/selftest-server`. Only the
disposable child server on the first copy is forcibly stopped. Keep that
test separate from any live instance.

1. The original save has ten Copper Bars in the Echo channel, twelve in
   the chest and twelve in the shared pack.
2. The worlds exchange one bar in each direction over 256 rounds. On the
   last remote withdrawal the Echo stock falls from ten to seven. The
   parent process stops this server before a clean shutdown.
3. Both Echo drawers refuse transfers on the next two boots. One unrelated
   chest withdrawal still works. The next boot sees eleven in that chest
   and twelve in the pack. Its marker still names just the interrupted ID.
4. A fresh copy of the stopped backup has ten, twelve and twelve again.
   Withdrawing one from the remote Echo leaves nine on both sides through
   another restart. No manual edits to the ledger or marker are involved.

### Test a damaged shared save

Run `gradlew.bat selfTest -PkineticTest=stowageFileFaults` with the same setup.
This separate four-boot test creates its own stopped backup and a disposable
copy. It accepts no path to a player save. The test driver briefly removes
the session marker, substitutes an older ledger of exactly the same size,
then truncates the receipt. It restores the original file between faults.

1. **Seed** saves ten Copper Bars in the Echo, twelve in the chest and twelve
   in the pack. **Probe** spends one from the pack before the first fault.
2. During each fault, existing ports and fresh lookups refuse transfers.
   Expect three suspension messages in `stowageFileFaultsProbe.log`. The
   driver checks the affected file was left untouched before restoring it.
3. After repair, one more withdrawal from each group leaves nine, eleven and
   ten bars. **Blocked** starts without the receipt. Expect one load error
   in `stowageFileFaultsBlocked.log`. The paid ledger must remain unchanged.
4. **Settled** reopens the matching files and checks all three balances
   again. Look for the phase logs and `stowageFileFaults.worlds.txt` under
   `build/selftest-server`.

Both tests independently compare the receipt with the ledger and session
after each boot where a receipt is present. Neither test establishes recovery
from a partial backup or failed hardware. For a real incident, follow
[interrupted shared saves](#interrupted-shared-saves).

## Inspect and recover

Use Secondary with a Linking Tool to inspect individual fronts, toggle a sample lock or hide and restore counts, samples, lock indicators, tier names, fittings and fill information. The tool reveals the details while respecting claims. These options change labels. They do not protect items, hide accessible inventory grids or alter stock counts reported to permitted machines.

**Inspect** normally highlights accessible placements for eight seconds. The permission `stowage.network.inspect` adds a short placement ID and revision to that result. Operators with the recovery permission can also see those diagnostics. A Linking Tool or Link Key temporarily reveals readouts in an open physical store. Removing it restores the display choices. Individual front settings remain saved when the tool hides an entire category.

Use **Port** on a fluid drawer or cistern to configure world-face access. Each section in a column can narrow the available directions. A controller or access point cannot widen the limits on the original tank. [Column Cases](COLUMNS.md) preserve those choices across moves.

Breaking a controller clears its binding on loaded stores. Breaking an endpoint retires its matching mark on a loaded controller. A detached store stays isolated from discovery. If one end was unloaded, load both positions and use **Prune missing links** at the controller or **Clear orphan** at the store. A player who can edit that block can repair a stale mark or link to a replacement controller. A live link must be removed normally. An unloaded position never proves a break. The permission `stowage.network.recover` still grants extended inspection.

## Verification

With JDK 25 and matching Hytale 0.8.3 server and assets, the network build
passed 13,839 inventory checks and the dedicated controller trial passed
1,378 checks before shutdown and 366 after restart. This was a loopback
server with simulated Adventure players. It exercised the page events and
server-side transactions. Visual checks on a live client are separate.

### Test a route across a chunk boundary

Run `gradlew.bat selfTest -PkineticTest=stowageRoutes` on a matching 0.8.3
installation. This [two-boot trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageRoutes.java)
needs only the API and Stowage gameplay jars. It checks the Linking Tool
and Return Tag menus with simulated players. Separate inventory slots
let the test hold many Return Tag previews open at once.

* One neighbour is visible at first. Connected discovery reaches the first
  fifteen barrels, leaving the sixteenth private.
* Placing a third drawer after reviewing two cancels the edit. Denying
  the middle drawer on the next attempt changes no links. Reviewing all
  three with permission links the group.
* With one free space in the first locked drawer, two existing Copper Bars
  in the middle drawer and an empty lock at the far end, inserting 25 bars
  pays one at the first lock and 24 at the last. The middle two stay put.
  An input, output and access point keep their own directions.
* On reload, denying an intermediate barrel blocks the later members.
  Unloading the far section leaves just two drawers visible. Querying the
  controller repeatedly leaves that section unloaded. Old views cannot
  write after it returns. The catalogue changes its revision on both
  transitions.
* All 64 pending Restock previews see 15 Copper Ore. Only the first
  confirmation transfers stock. Retrying each request delivers nothing.
  The one ore beyond the 15-block boundary stays where it was.

### Check paid reach and physical settings

The [mixed installation](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/RouteControls.java) runs in the same two boots. It places separate water and item drawers, two Echo endpoints and controllers in non-contiguous chunks. Check these results in the trial logs.

* A revoked edit right or a delivery during a group review cancels the entire reviewed change.
* Filling the preferred, armed drawer still leaves room in its neighbour. An old pipe cannot dispose of the next item or mB while that space remains available.
* A controller admits a marked drawer at 64 blocks and refuses one at 65. Both directions of a saved link survive an absent chunk. Recovery and pruning leave the chunk unloaded.
* A replacement controller cannot inherit the original binding. An editor without operator permissions can clear a proven orphan or re-link it directly.
* Selecting another Echo shell changes which endpoint supplies the stock. Both views still report the same 13 Copper Ore, including after restart.

### Check overlapping controllers

The same command runs [RouteBoundaries](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/RouteBoundaries.java).
Use these counts to check a workshop with more than one entrance.

* **Review the whole wall.** A transfer into the overlapping area cancels
  a pending display change. A fresh review hides the count category on
  240 stores, including all 224 shared between the two controllers.
  The 16 outside the western view remain visible after restart.

* **Count each barrel once.** Two controllers can each reach 240 barrels.
  They share 224, leaving 256 distinct barrels across the two views.
  Twelve Restock previews each request four of the five Copper Ore tagged
  `Origin=Ridge`. Only one succeeds. Its pack returns all four once,
  leaving five again.
* **Check both editors.** Two players mark the same 64 drawers for
  different controllers. Denying one drawer cancels the entire edit.
  After a fresh review, the first editor links all 64. The second
  editor's old preview links none.
* **Retry a two-way transfer.** The pack starts with seven Copper Bars and
  three tagged Copper Ore. **Both** shows **5 in** and **4 out**. Withdrawing
  one ordinary Copper Ore from the drawer before confirmation cancels
  both parts of the transfer. Return that ore and preview again. Confirming
  twice leaves two bars, four ordinary ore and all three tagged ore in
  the pack, including after restart.
* **Unload the middle of a route.** Both ends of a 92-store route stay
  loaded while its connecting section is absent. Reads leave that section
  unloaded. After an explicit reload, both controllers see all 92 stores.
  Old offers still fail. Fresh ones work.

For add-ons, request `stockInputs(sample)` again when a priority fills.
An offer for tagged ore only accepts that variant. On a route with several
stores, a divided drawer with one space left on its locked front takes
one bar. The next locked drawer takes the other 24 before an empty front
can claim them. Recheck permissions during callbacks and discard old
offers after a link changes.

### Reconnect two viewers

The same command runs [two headless player sessions](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageSessions.java).
One viewer searches for torches while the other empties the result and
puts new stock in the same slot. With screen updates still unacknowledged,
the old click leaves all five replacements in place. After acknowledgement
the five reach the first player's hotbar. The second player has six.

The search, selected tab, sort order and inventories survive a reconnection
and a server restart. Two players then request one torch and a stack from
the same four torches. The test checks every item. Placing a new
chest at the same coordinates leaves the private override on the old chest.
Use the [two-player check](PLAYTEST.txt) to repeat with real clients.

### Range migration

A four-boot trial on a disposable Hytale 0.8.3 world began with the preview .4
jars. One controller had never changed its adjacent-only setting. A second
followed a five-barrel chain, held three paid fittings and had a drawer ten
blocks away containing 17 Copper Ore.

The upgraded server used a wall radius of 4, drawer radius of 3 and fitted
radius of 6. The distant drawer went offline. Pruning retired zero links.
Recovering two spare fittings succeeded and recovering the last was refused.
One returned fitting extended a new network from three to six blocks.

Reducing the drawer radii to one and two left both networks' marks intact.
Restoring the default drawer radii brought the marked drawers back. Withdrawing
the 17 Copper Ore emptied the original drawer exactly. The old, untouched
controller remained adjacent-only through both changes to the discovery default.

### Earlier workshop trials

The strict standalone workshop on the installed Hytale 0.8.3 server and assets passed 1,455 checks before shutdown and 239 after restart. The full family pass ran 1,534 and 265. The isolated network fixture also passed in both configurations. These are development results from successive builds.

- [NetworkTests](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/NetworkTests.java) covers the tool, connected and marked walls, blocked gaps, disconnected controllers, paid range, sided item and fluid access, two access points, hidden samples, protected edits, reserved stock, reach and reset.
- [NetworkRangeTests](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/NetworkRangeTests.java) uses two Adventure player sessions. A 16 by 16 wall at radius 32 fits exactly. A drawer at 33 without a fitting, a second fitting and a 257th link are refused. When the second player links one drawer during a region preview, the older preview cannot spend the other 255. Removing the links allows the one paid fitting to be returned. Relinking spends it again and retains 256 distinct sources through restart.
- [ChannelRecoveryChecks](src/inventoryChecks/java/com/hytaleinfinite/stowage/ChannelRecoveryChecks.java) opens the same Echo inventory through 64 endpoints. Eight competing edits to the same seven paid items settle once. The checks include a blocked disk write, an interrupted session, a damaged marker and restoration of the matching backup.
- [ChannelTests](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/ChannelTests.java) moves a loaded Echo shell between two live worlds, rejects another player's copied frequency, removes a primary chest, carries and replaces a linked pack and reopens the saved balances.
- [NetworkFamilyTests](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/NetworkFamilyTests.java) uses a Signals hopper, a filtered Circuitry pipe, a Glyph Link Port and terminal, and a Rover taking stock during an open Restock preview.
- [ChannelChecks](src/inventoryChecks/java/com/hytaleinfinite/stowage/ChannelChecks.java) exercises failed payment rollback, reload, stale snapshots, owner checks, reset and pack capacities. [NetworkChecks](src/inventoryChecks/java/com/hytaleinfinite/stowage/NetworkChecks.java) checks link codecs and deterministic routing. The [two-world recovery trial](#reproduce-an-interrupted-save) also covers an abrupt process stop.

A competing stock withdrawal exercises the reservation boundary in the local suite. The local fixture does not run a Lattice crafting processor. Its storage bus and crafting checks belong to the optional Lattice suite.
