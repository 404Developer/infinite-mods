# Stowage and Lattice compatibility playtest

Use a fresh test world and a matching Hytale 0.8.3 installation. Follow the
installation steps in README.txt with **all eight jars in this ZIP**. The
combined build includes Lattice 0.1.0 from `feature/lattice` at `4b724e0d8` and
Stowage from `feature/stowage`, with compatibility changes in
[feature/stowage-lattice](https://github.com/404Developer/infinite-mods/tree/feature/stowage-lattice).
Keep the combined and standalone test installations separate. The official
pack has not changed.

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

Record the ZIP name, active filters, power, before and after quantities and
any errors. Real client rendering, multiplayer races and large networks need
separate checks. Back up the test save before changing builds.

## Reproduce the server checks

Run `./gradlew checkMods selfTest -PkineticTest=stowageLattice` with a JDK 25
installation and the matching server and assets. The test-only plugin runs in
a disposable world and reopens it. It is excluded from the ZIP. For details see
[the test source](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageLatticeTests.java)
and [the compatibility table](../../docs/stowage/compatibility.md).
