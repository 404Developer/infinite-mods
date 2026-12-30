# Stowage and Lattice compatibility playtest

**Use a fresh workshop.** Both development builds require the same Infinite API
0.10.0. Older preview .4 builds used two different APIs labelled 0.9.0.
Mixing these can prevent the server from starting. Breaking a fitted store
in .4 after a definition or stack limit changes can destroy contents.
Stop the old server and back up the entire save and plugin data before
making a disposable copy for any migration test.

In Hytale: Infinite, open **Library → Browse modpacks**. Under **Install from elsewhere**,
choose **From a .infpack file…**. Selecting `Infinite-Stowage-Lattice-playtest.infpack`
installs it immediately. Choose **Go play**, check **Stowage + Lattice** shows **8/8 mods**
and press **Play**. Use a fresh test world on Hytale 0.8.3. To update an existing
preview, close the game, back up its test world and choose **Instance → Update from file…**
with the new combined archive.

The combined build includes Lattice 0.1.0 from `feature/lattice` at `4b724e0d8` and
Stowage from `feature/stowage`, with compatibility changes in
[feature/stowage-lattice](https://github.com/404Developer/infinite-mods/tree/feature/stowage-lattice).
Keep the combined and standalone test installations separate. The official
pack has not changed.

## Check the client and machine slots

Pair `Infinite-Stowage-Lattice-playtest.infpack` with the matching
`Infinite-Stowage-Lattice-playtest.zip`. Keep the eight jars together so the
companion mods on the client and server match.

Open a terminal and check each navigation button for missing icons. Try a
Circuitry machine, a Glyph screen and a native dropdown before checking
the client log for `Texture atlas rejected image`. The previous build lost
all 31 Lattice menu textures to the shared atlas. This build passed the jar
pixel comparison. It needs a fresh client check.

Offer a stack to a single-item machine socket. Only one should enter.
An occupied socket should accept zero. If an add-on combines this tray
with an item inventory, try moving a portable store into the pocket.
It should stay at its source. Confirm ordinary cargo still moves.
The [automated inventory trial](https://github.com/404Developer/infinite-mods/blob/feature/stowage-lattice/mods/stowage/src/inventoryChecks/java/com/hytaleinfinite/stowage/PortableChecks.java)
covers both the direct slot and port paths.

## Try a small powered workshop

1. Mount a Storage Bus on a Store Controller serving a Drawer with seven
   copper bars and a Field Chest with four more. Connect another bus straight
   to the drawer on the same powered network. Check the terminal shows eleven.
   Disconnect both buses. All eleven should still be in the original stores.
2. Set a locked copper drawer to higher priority than an item cell. Leave room
   for 40 bars in the drawer and insert 48 through the network. Eight should
   reach the cell. A withdrawal of ten empties the cell and takes two more
   from the drawer.
3. Load a placed pack with five copper and three iron. Use a filtered Import
   Bus for copper and an Export Bus into an empty barrel. Leave both running.
   The barrel should hold five copper and the pack should keep three iron.
4. Use a Pattern Terminal, Pattern Provider, Assembler, Crafting Terminal and a
   1K crafting processor. Encode one Stowage Blank Fitting. Put two Fibre in
   an item cell and one copper bar in a locked drawer. An insertion-only bus
   leaves the order waiting without charging for Fibre. Cancel it. Switch to
   two-way, request again and cancel the paid order once. Check all ingredients
   return. Pause another paid order, restart and resume. Expect one fitting.
5. Try a four-reservoir fluid drawer with lava in the first tank and water in
   another. Leave 250 mB of room for water. A filtered Import Bus should move
   only 250 mB from a 1,000 mB source.

6. Set the drawer and empty drive to equal priority. Empty the locked
   drawer and insert one matching item. The empty drawer should take it.
   Repeat with a second matching item. The drive should still be empty.
7. Try a Storage Bus facing a blank Interface on the same network. Connect
   both around the side with Glass Cable. The terminal must count the
   underlying items only once.
8. Fill the export barrel. Check the pending payment in the drive before
   and after making room. Only the amount accepted should leave the drive.
9. Place an Iron Pack and fit Extreme Stack. With 9,001 copper in the pack,
   compare the terminal and the ordinary face. Expect a catalogue total of
   9,001 and up to 25 copper per native withdrawal. After restart, check that
   withdrawing the full amount once exhausts the same balance.

Record the .infpack filename, active filters, power, before and after quantities and
any errors. Real client rendering, multiplayer races and large networks need
separate checks. Back up the test save before changing builds.

## Reproduce the server checks

Run `./gradlew checkMods selfTest -PkineticTest=stowageLattice` with a JDK 25
installation and the matching server and assets. The test-only plugin runs in
a disposable world and reopens it. It is excluded from both player and server archives. For details see
[the test source](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageLatticeTests.java)
and [the compatibility table](../../docs/stowage/compatibility.md).
