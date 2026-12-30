# Stowage and Lattice network trials

The combined `feature/stowage-lattice` branch exercises the real Storage Bus,
a crafting processor and a live Stowage wall in a disposable Hytale 0.8.3
world. These automated checks use the integrated build and scripted players.
For a multiplayer check, see [Two players and the last copper bar](#two-players-and-the-last-copper-bar).

## Development builds with API 0.10.0

**A05 · paid storage.** An operator can allow a fitting to destroy physical
overflow. A Storage Bus still owes every unit it accepts. The bus uses
`StockTransfer` when it checks space and when it moves stock. A Creative
machine grant cannot make a sample available to the network.

Run `./gradlew selfTest -PkineticTest=stowageLattice` against matching 0.8.3
assets. `StowageLatticeTests` installs the fittings through the workshop menu,
reads the warning and confirms it. The trial exercises these cases with an
online bus and checks the same balances again after restart.

| Test | Result |
| --- | --- |
| `privateStock` | A full barrel held 675 copper. Its physical face offered to take another. The bus refused both the quote and the payment for item 676. |
| `paidLiquid` | A drawer held 31,998 of 32,000 mB. Previewing seven left it untouched. Paying deposited two. A second offer returned zero while the ordinary pipe still quoted seven. |
| `suppliedLiquid` | A permitted machine drew seven from a 1,234 mB sample without depleting it. The bus saw zero and refused payment. Revoking the grant stopped machine output. The original sample survived restart. |

These checks are separate from a Lattice Void Card. They also leave ordinary,
explicitly armed pipe disposal available outside paid transfers.

**A06 · tunnels and Quantum Links.** A tunnel outlet cannot take liquid back.
The source tank now holds the offer until the receiver answers, then pays only
what arrived. Tanks without that reservation, including Kinetic tanks, get any
refusal back on their own face. An older tank that can only be drained still
uses the ordinary fallback and logs any loss. A request sent to another world
keeps the paid-stock rule, so a Creative sample stays out of the counts there.

`StowageExchangeTests` runs at the end of `stowageLattice`, on two world threads
and again after restart.

| Source | Offer refused | Two of seven accepted | After restart |
| --- | --- | --- | --- |
| Cistern through a Quantum Link | 41 mB kept | 39 mB left | 37 mB left |
| Kinetic tank through a local tunnel | 41 mB kept | 39 mB left | 35 mB left |
| Kinetic tank through a Quantum Link | 39 mB kept | 37 mB left | 33 mB left |

## Preview .4

The [216-item workshop](https://github.com/404Developer/infinite-mods/tree/21d9f249ce38e3784c78fa2941dbb3278e2e3122)
passed **3,032 checks** on the first boot and **1,939 after restart**.
The SHA-256 digest of each of the eight player jars matched both the
Hytale: Infinite client archive and the dedicated server ZIP for
`0.0.10-stowage.4`. The test driver stays out of both packages.

The [crafting trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageLatticeTests.java)
reserved the drawer's last copper bar and two Fibre from the cell. A player's
open Restock preview changed from **1 out** to **0 out** on confirmation.
Confirming again left the pack empty. The suspended job survived a server
restart and produced one Blank Fitting on resumption.

In all 18 rounds of the [four-way trial](#contention-at-three-wall-sizes),
exactly one of the Return Tag, Circuitry pipe, Glyph Rover and Lattice
processor received or reserved the last bar. Each consumer won when given
the first turn. A permission change after preview blocked both the tag
and the bus until access returned. The catalogue reflected all 300 edits
on each wall of 1, 64 and 256 stores on both boots, 1,800 edits in total.

The [independent provider trial](#an-independent-item-and-fluid-provider)
used the same eight jars with the test driver and Trial:Interop. It passed
**2,627 checks** and **2,413 after restart**. A private inventory could
not enter another portable store in either direction. Separately, the
filter kept 13 South pearls in a pack and held 17 North pearls in a cell
until the receiving bench reopened. The 17 arrived once. The hopper
finished 2,048 deliveries with none waiting.

Run the two boots in this checkout with JDK 25 and matching game assets.

```
./gradlew selfTest -PkineticTest=stowageLattice
```

The `stowageLatticeFreeze.log` and `stowageLatticeResume.log` files under `build/selftest-server` contain the results. Compare the jar list in `stowageLattice.jars.sha256` before comparing results across installations.

## Two players and the last copper bar

This is a manual check for the [eight-mod workshop](../../mods/lattice/STOWAGE-TEST.md).
Use Hytale: Infinite on both PCs and the matching server ZIP in a disposable
world with saving and simulation enabled. Start with empty inventories on
the network. Disconnect other machines that could move the ingredients.

1. Connect one empty Drawer to a Store Controller. Put a two-way
   Storage Bus on the controller. On the powered Lattice network, use a
   Pattern Terminal to encode one Blank Fitting. Load the pattern into the
   Pattern Provider beside the Assembler. Include a Crafting Terminal, a
   1K crafting processor and a drive with an item cell.
2. Player one fits Restock into an Iron Pack and uses **Set list** to request
   one copper bar. Move the sample bar into the drawer and lock the drawer
   to copper. Leave the pack empty. Put exactly two Fibre in the cell.
   Check the terminal sees one bar and two Fibre in total.
3. Player one holds the Return Tag, uses the controller and chooses
   **Bind held Return Tag here** and **Restock**. Leave the preview open
   at **1 out**. Player two orders one Blank Fitting. Wait until the
   processor has taken the ingredients or the fitting has arrived.
4. Player one selects **Confirm transfer**. Expect **Things changed** and
   **0 out**. Trying again must leave the pack empty. Let the order finish.
   Check for one Blank Fitting, no copper and no Fibre after a restart.
5. Reset the ingredients and remove the previous output. Reverse the order
   by confirming Restock before placing the craft request. The bar should
   be in the pack. The cell should retain both Fibre. Cancel any waiting
   order and check that no fitting or extra bar appears.

With a compatible claims provider, try a third round. Return the bar from
the pack to the drawer. Open the **1 out** preview again. Before confirming,
deny player one and the machines access to the drawer. Leave the controller
accessible. The pack should stay empty and the terminal should lose sight
of the bar.
Restore access and check that the original bar is still in the drawer.
Record the provider, the order of actions, the preview message and the
balances at each destination. A scripted denial in the
[server trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageContentionTests.java)
does not verify a particular claims mod.

## An independent item and fluid provider

At [804b7f212](https://github.com/404Developer/infinite-mods/commit/804b7f212b832ccae10c93d66fc6d282d43c30e6)
the combined 216-item build passed 3,029 checks and 1,939 after restart.
The following [additional test](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/LatticePartnerTests.java)
used the same eight player jars, verified by SHA-256, together with the
test driver and [Trial:Interop](../../tools/interop/src/main/java/example/interop/Interop.java).
Neither test jar belongs in a playtest installation.

```
./gradlew selfTest -PkineticTest=stowageLatticeInterop
```

The two boots passed 225 and 73 checks. Look in `build/selftest-server`
for `stowageLatticeInteropFreeze.log`, `stowageLatticeInteropResume.log`
and `stowageLatticeInterop.jars.sha256`.

| Trial | Result |
| --- | --- |
| A01 · Armoury | Two Interfaces, a controller and a direct bus exposed 32 harnesses with individual serial numbers. Two routes could quote one harness. Only one withdrawal succeeded. A new portable-storage declaration stopped a pending insertion. |
| A02 · Equal priority | Two drawers each gained 17 matching pearls before the barrel received the final 11. Each drawer held 544 after restart. Neither accepted the other maker's pearls. |
| A03 · Import and export | A placed pack kept 13 South pearls. A stopped bench left 17 North pearls in the cell. Opening the bench with the wrong filter still held the delivery. Restoring the North filter after restart delivered all 17 once. |
| A05 · Recipe change | Sixteen bundles plus three loose pearls bought 67 base units. Removing the provider and registering a five-for-one replacement did not reprice the stock. Three left in base form. The original four-for-one recipe recovered 16 bundles. Two quotes after restart yielded one payment of 64 pearls. |
| A06 · Add-on liquid | The drawer accepted 350 mB of brine from a 1,250 mB bench. A withdrawal made room for 725 mB. A live claim paused the refill. After the claim lifted and the server restarted, 8,000 mB remained in the drawer and 175 mB at the bench. The other three cells kept their water and lava. |

**For add-on authors.** An opaque fluid ID can be held in a tank without
being a valid Lattice resource. Register a stable key during setup with
`FluidContainers.register("Trial:Brine", "Brine")`. Without registration
or a supported game asset the test bus left the 1,250 mB at its source.
These results cover the test provider and the combined branch. A separate
content pack still needs its own compatibility test.

## Contention at three wall sizes

The [contested transfer trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageContentionTests.java)
on the same player jars as the live link trial below passed as part of
3,029 checks and 1,939 on restart. At each of 1, 64 and 256 physical stores,
six rounds put the last bar within reach of a Return Tag, a pipe, a Rover and
a Lattice crafting CPU. Each had a turn to win. A claim change during a
pending transfer denied access at the far end of the route. Every round
checked the remaining physical items and the recipients.

Each size also had 300 quiet frames and 300 alternating edits on both boots.
All 1,800 edits reached the catalogue. At 256 stores the busy frame time at
the 95th percentile was 33.71 ms on the first boot and 34.69 ms on reload.
Mean world-thread CPU time rose from 3.49 to 5.05 ms and from 0.63 to
1.93 ms respectively. These are local observations on a headless server.
They are useful for comparing changes on the same machine and do not
measure a player's frame rate.

## Removing a live link and recovering a save

[The eight-mod playtest](https://github.com/404Developer/infinite-mods/commit/918c8b774b2dc56605b8c7cf4f5e88d435578a0b)
passed the 18-boot migration with the six published 0.0.10 jars as a baseline.
The upgraded world was copied separately for each provider removal. After
removing Lattice and restoring it on the same copy, a stamped Basic Card
kept its identity. The final boot used a copy of the original world with the
original mods. See [recovery](../../mods/stowage/INTEROP.md#recovery).

The [live link trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageLatticeRoutes.java)
on those player jars passed as part of 1,772 checks followed by 859 on restart.
A Linking Tool added a Drawer with seven copper to a powered storage bus via
a controller. Both withdrawal and insertion were previewed. Unlinking through
the tool closed the earlier source and destination handles. Neither the cached
handles nor the grid could move the seven, which remained available locally.
Linking again restored the offer. Denying the controller after preview blocked
the next payment. Permitting it let one withdrawal take three. Both the
restarted grid and the local Drawer showed four.

## Repeated routes in the 216-item workshop

The [216-item build](https://github.com/404Developer/infinite-mods/commit/9f5583bbad1a5da0b02df43bed88ef39a5b640aa) combines
[Stowage](https://github.com/404Developer/infinite-mods/commit/396889fd1109287175b06228110e5995065ee5f7) and
[Lattice](https://github.com/404Developer/infinite-mods/commit/4b724e0d8744f428bef2fb580218601b732157e7).
The expanded trial on that code passed 1,755 checks before shutdown and 858
after restart on matching 0.8.3 files. The [second workshop](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageLatticeRoutes.java)
is in the same save. Each row uses a separate powered grid.

* **Armoury and Interfaces.** One direct bus, one controller path and two
  Interfaces on the same grid report both tools once. Each iron pick keeps its
  maker, attachment and durability. A claim introduced between preview and
  withdrawal hides both variants. Removing the direct bus leaves the other
  path usable and the old connection cannot withdraw anything.
* **Equal priority.** In a pair of independent chests, reserving the eighth
  slot of the second chest draws three copper there before the empty chest
  or item cell. Removing all three keeps the reservation and shows zero
  stock. The second boot repeats the deposit and withdrawal.
* **Blocked export.** The barrel has 675 copper at shutdown and the drive
  holds another three. After restart a withdrawal of 673 leaves room for
  the three. The barrel ends with five and the drive is empty. The three
  iron in the source pack stay put throughout.
* **Four reservoirs.** Two buses on adjacent faces report 2,640 mB of
  water and 1,960 mB of lava. Taking 1,250 mB of water through one side
  and returning it through the other restores the original amounts. A
  claim can veto the operation after preview. An unpowered bus cannot
  withdraw liquid. Both balances survive reconnection and restart.
* **Optional crops.** The [Rootstock trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageLatticeFarm.java)
  grows the seven additional Lattice crops separately from the 117 base
  harvests. Locked drawers receive the correct essence. Each returning
  pack holds three seeds. A controller and direct bus count each harvest
  once on both boots.

These observations cover scripted server actions. A populated multiplayer
server and graphical clients still need separate checks.

## Processing and private fittings

The [215-item workshop](https://github.com/404Developer/infinite-mods/commit/340a7821cb1903d2705d527186ecb24c53f26089) also passed the [combined trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageLatticeTests.java). It completed 1,535 checks on the first boot and 811 on the second with all eight jars and strict 0.8.3 validation. Lattice's separate scale suite passed 287 checks.

- **A04**. After the suspended fitting order settled, a Cookingbench pattern consumed one flour from a locked drawer and two eggs and a filled tankard from the cell. The drive received one dough and one empty tankard. Neither locked ingredient drawer accepted the products.
- **A05**. Each private supply fitting took a copper seed from a two-item barrel. Each bus could extract the remaining paid copper exactly once. Neither exposed its seed after permission removal or restart. Another barrel had a confirmed rule for deliberate disposal. The bus filled 675 real spaces. Both previewing and offering the next copper returned zero. After restart, all 675 remained.

## Transactions

- A mounted compression group holds one bar and one crate. The catalogue quotes 82 bars. The 81-unit preview leaves it unchanged. Payment leaves one, with 64 separate torches untouched. Neither a crate nor a bundle appears as additional spendable stock.
- [The boundary trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageBoundaryTests.java) stores 19 copper through a controller into a drawer over a section boundary. After a real restart, the test unloads the remote section. Old handles and both bus directions fail. Further queries leave the section asleep. Explicitly loading it restores 19 and the original handle stays expired.
- [The contention trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageContentionTests.java) creates three separate connected walls. One copper bar remains after the player gets a Restock quote. A pipe, a Lua Rover, the player and an assembler then attempt to take it. Staggering the first action varies the order. The CPU won at one store, the pack at 64 and the pipe at 256. On each wall a second round let the pipe move first. All three bars reached the receiving barrel. A repeated confirmation never paid twice. A waiting CPU kept no Fibre and a paid cancellation refunded only its own ingredients.

An earlier wrench click hit the end beside the receiving barrel. That test could show the Rover collecting a bar, but could not demonstrate four-way competition. The corrected test points towards the controller and checks the flow at both ends of the pipe.

## Cost of observing a wall in the 205-item build

The 205-item workshop, based on [Stowage 87aece2](https://github.com/404Developer/infinite-mods/commit/87aece213f744cce49777eda8327226d2c6cdc38) and [Lattice 4b724e0](https://github.com/404Developer/infinite-mods/commit/4b724e0d8744f428bef2fb580218601b732157e7), passed 1,500 checks on the first boot and 797 on the second. The separate Lattice workshop also passed 4,214 and 3,237 checks before the merge of the 205-item Stowage build.

Each wall ran for 120 idle tick intervals and 120 edits, repeated after restart. Every busy interval includes inserting or withdrawing one iron bar and asking the bus for a fresh count. The server saw all 720 changes. The [control world](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageControlClock.java) kept an empty Void section active in the same server process. Only complete intervals within the measured window count towards the control.

The tables show times in milliseconds. Wall time includes normal tick pacing, other mods and concurrent work on this host. CPU time is the mean time on each world's tick thread. The encoded BSON size covers the controller and its cabinets. It excludes chunks, companion machines and filesystem overhead.

| Start | Stores | Idle tick p50 / p95 | Busy tick p50 / p95 | Mean CPU idle / busy | Catalogue p50 / p95 | Idle / busy member checks | BSON bytes |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| First | 1 | 33.278 / 34.586 | 33.361 / 34.448 | 5.339 / 5.078 | 0.202 / 0.313 | 32 / 932 | 551 |
| First | 64 | 33.318 / 34.256 | 33.339 / 34.718 | 4.167 / 5.599 | 0.498 / 0.796 | 32 / 146,252 | 16,679 |
| First | 256 | 33.358 / 37.767 | 33.409 / 36.540 | 3.646 / 5.078 | 1.394 / 4.648 | 32 / 676,172 | 65,831 |
| Reload | 1 | 33.618 / 35.294 | 33.491 / 35.262 | 1.432 / 2.604 | 0.275 / 0.433 | 0 / 900 | 551 |
| Reload | 64 | 33.670 / 34.999 | 33.458 / 34.911 | 0.911 / 2.214 | 0.537 / 0.810 | 0 / 146,220 | 16,679 |
| Reload | 256 | 33.643 / 35.134 | 33.531 / 34.845 | 1.563 / 2.865 | 1.486 / 2.197 | 0 / 676,140 | 65,831 |

| Empty control | Concurrent wall | Idle tick p50 / p95 | Busy tick p50 / p95 | Mean CPU idle / busy | Intervals idle / busy |
| --- | ---: | ---: | ---: | ---: | ---: |
| First | 1 | 33.483 / 34.664 | 33.538 / 34.591 | 1.059 / 0.794 | 118 / 118 |
| First | 64 | 33.565 / 34.617 | 33.515 / 34.667 | 1.059 / 0.530 | 118 / 118 |
| First | 256 | 33.721 / 37.640 | 33.769 / 41.959 | 0.935 / 0.673 | 117 / 116 |
| Reload | 1 | 33.624 / 34.722 | 33.619 / 34.689 | 0.935 / 1.444 | 117 / 119 |
| Reload | 64 | 33.551 / 34.573 | 33.478 / 34.570 | 0.788 / 1.050 | 119 / 119 |
| Reload | 256 | 33.493 / 35.380 | 33.505 / 34.819 | 0.788 / 1.050 | 119 / 119 |

The 256-store wall's first idle p95 was 37.767 ms alongside 37.640 ms in the control. After restart those measurements were 35.134 ms and 35.380 ms. The previous 64.222 ms spike did not recur. These figures do not establish the cause of a single slow tick.

Before the controller changes, 256 stores needed 2,560 member permission calls in 40 idle ticks and 1,536 after restart. The current pipe asks only for the first authorised face. The idle run needed 32 member checks in 120 ticks at each wall size. With the pipe removed after restart, none were needed. The storage bus uses a change stamp to avoid idle catalogue scans. Dynamic routes and active reads still check the live path, including any claims, shared channel or fluid endpoint. A transfer always requires fresh permission. Deep routes with active claim providers remain a useful case for longer profiling on a populated server.

See the [full compatibility plan](compatibility.md).
