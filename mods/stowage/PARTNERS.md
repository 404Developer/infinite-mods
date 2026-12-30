# Stowage with the Infinite family

Stowage needs Infinite API. The examples below use optional partner mods. You can build the sections independently. Use the same build of each installed mod and the API. The examples describe the unreleased development build on Hytale 0.8.3.

## A delivery bench with Kinetic and Circuitry

Lock a `Stowage_Drawer` to an example of the item you want to collect. Point the arrows along the following line and put a `Kinetic_Chute` immediately above the drawer.

```text
Kinetic Item Vault → Duct Fan → Duct Section → Duct Cover → Item Filter → Filtered Funnel → Drawer
```

1. Join two `Kinetic_Item_Vault` sections for 40 slots. Feed the `Circuitry_Duct_Fan` from the vault in item mode and set it to **Always**.
2. Teach the `Circuitry_Item_Filter` a sample with exact metadata matching. Set `Kinetic_Filtered_Funnel` to collect into the drawer in exact batches of four.
3. Send three matching items through the chute and four through the duct. The drawer should hold seven. The trial leaves five copper bars with different metadata in the vault.

For parcel orders, put a `Kinetic_Packager` against a drawer and another against a `Stowage_Store_Controller` that sees the same drawer. Pair a `Kinetic_Stock_Link` above each packager. Both links together offer eleven labelled bars from a stock of eleven. Ordering twelve fails without taking any. Ordering seven produces **one** parcel and leaves **four** in the drawer. These figures survive restart.

A working drawer is tied to its position. A Kinetic workshop move fails with the original stock, lock and active port intact. Inspect the store with a Probe for the packing instruction. Unlink or split a pair first where necessary. Open **Controls → Pack up** with `Stowage_Packing_Tape` or `Stowage_Reinforced_Tape`. Travel Trunks pack without tape. Place the resulting item at its destination. See [Workshop](WORKSHOP.md) for store controls.

## Two liquids and one charging face

Use a separate fan line for each service. In both examples the fan points east and the destination receives from the west.

| Source | Fan setting | Destination |
| --- | --- | --- |
| `Circuitry_Fluid_Tank` | Fluid, Always | `Stowage_Fluid_Drawer_2` |
| `Circuitry_Battery`, east set to Export | Power, Always | Placed `Stowage_Iron_Pack` with `Stowage_Energy_Cell` |

Select the first fluid cell with water in it and choose **Lock type**. Repeat for lava in the second cell. Empty both cells. Their locks still reject the wrong liquid. The locks do the filtering at the receiving end of the duct. Run water and lava through the same line **one batch at a time**.

The trial sends 825 mB water followed by 775 mB lava. The drawer screen and Probe show those amounts in separate 16,000 mB cells. A `Circuitry_Machine_Reader` facing the drawer reads 1,600 of 32,000 mB as 5% and outputs 1 of 15.

### Continuous liquid lines

Place a `Circuitry_Fluid_Pipe` between two dual Fluid Drawers. Put water and lava in separate cells in the source. Prime and lock the corresponding cells at the destination. Use the wrench on the source end to pull. The receiving end delivers. The pipe rotates between supplying cells after a successful transfer. A normal pull face shares **500 mB per stroke** between all its cells. A matching partly filled cell gets priority over an unused cell in the same receiver. The limits for a boosted line are separate.

For a dedicated inlet use **Side** and **Only cell** on the receiving drawer. **All cells** reopens that face to both types. You can close the pipe end, reverse it to delivery, or use **Pause ports** on the store. A denied pump, pipe contact or store blocks transfer across that connection. A Circuitry Fluid Tank also tries to empty directly into the block below, independently of a pipe or drawer puller. Clear both contacts before expecting gravity flow. [Moving liquid stores](COLUMNS.md) explains packing, locks, side restrictions and hand containers.

A `Circuitry_Fluid_Pump` over still water collects 1,000 mB per stroke for 512 E. Use a `Signals_Lever` against the pump to pause the motor. On restart a pump with a signal driver waits for its first reading, including a zero, so it cannot spend energy while its stop lever is loading. Without a driver it can start immediately. The pipe can still take liquid already in the pump. Close the line as well if you need to keep that liquid in place.

### Power

For the battery, open **Fittings** on the pack, select the cell and cycle its side. With **Down** selected, all 930 E stay in the battery. Select **West** to take the charge. The east face remains closed. With the cell selected, click a `Circuitry_Utility_Pack` in cargo to transfer the 930 E into it. **Lift pack into inventory** closes the world ports and keeps the charged item. Replacing the pack and supplying another 930 E refills the cell for the restart check.

## Signals and a Glyph status cable

Put a `Signals_Hopper` above a locked iron drawer. Face a `Signals_Comparator` away from the drawer. On the west side install an east-facing Machine Reader. Its west output and the Comparator read **0, 8 and 15** at empty, half full and full. The other five Reader faces stay silent. At full capacity another iron bar waits in the Hopper.

For a selected alarm, fill one of two equal item fronts and leave the other empty. Open **Controls → Fittings** and fit `Stowage_Drawer_Signal`. Start it and switch the front. A directly connected Comparator and Lamp respond to the selected front. The full front gives 15, the empty one gives 0 and pausing the fitting returns the direct signal to 8. A controller touching the drawer stays at 8 throughout. For a liquid bank, select the reader’s **Fluid** measurement on a controller to include all accessible reservoirs.

Put a `Glyph_Terminal` with the drawer in front and `Signals_Bundled_Wire` on its right. Save this as `startup.lua` on the terminal.

```lua
local drawer = assert(peripheral.wrap("front"))
local last = -1
while true do
    local set = drawer.getItemDetail(1) and 32769 or 32768
    if set ~= last then
        rs.setBundledOutput("right", set)
        print("mask "..set)
        last = set
    end
    sleep(0.1)
end
```

This program assigns white to the first slot's occupancy and holds black on as a reference. It writes the whole mask on the right, so reserve that output for this program. The trial measures all 16 channels, including the return to empty. Only white changes. The mapping belongs to the program.

## From Rootstock crops to a print run

Lock a drawer to the crop's essence. Put its seeds in a chest beside the same controller. Bind a `Stowage_Return_Tag` to the controller. Fit `Stowage_Deposit` and `Stowage_Restock` to an Iron Pack and set a target of three of those seeds. Preview both operations and confirm once. A bonus seed already in the pack counts towards the three. Other bonus drops remain in the pack.

The family trial plants all 117 base crops, checks their seed and reprocessing entries and the Kinetic seed mapping, advances maturity, then harvests through Circuitry's crop picker logic. Each harvest pays once. For each crop the test saves the actual essence in its own locked drawer and the restocked pack in a native chest. It reopens all 117 pairs after restart. The test accelerates growth and supplies the starting seeds.

For a shared row, put a `Kinetic_Seed_Wheel` in your active slot and Nature seeds in the next slot. Use it on the centre of five suitable beds. Each new plant takes one seed. A second pass over occupied plants costs nothing. Set each player’s pack to six seeds and bind their tags to the same controller. If one player confirms while the other is reviewing, the second player must check the new figures before confirming again. A full locked drawer leaves the unstowed harvest with its owner. A revoked claim also invalidates a pending transfer.

Six extra harvests supply the `Rootstock_Grafting_Bench`. Choose **Produce** and pay the following recipes.

| Payment | Output |
| --- | --- |
| 3 `Rootstock_Nature_Essence` and 1 `Rootstock_Wood_Essence` | 8 `Glyph_Paper` |
| 1 `Rootstock_Nature_Essence` and 1 `Rootstock_Charcoal_Essence` | 3 `Glyph_Ink` |

The test selects the live recipes, checks preview and insufficient payment, feeds the bench through its port and saves the paid products.

## Cases, mounted equipment and shared stock

* Open `Glyph_Field_Case` with Secondary. The 27 native slots and mounted cases refuse new portable storage. If an old case contains a pack, take it out by hand before fitting the case to a Rover or vehicle. A Rover itself can carry a case, so treat it as portable equipment too.
* A `Circuitry_Carry_Case`, Kinetic Toolbox, ordinary Stowage pack or store also refuses portable payloads. This includes taped stores, packed Travel Trunks, sealed liquid stores and Column Cases. A pack with `Stowage_Nesting` may hold distinct Stowage child packs one level deep. It rejects its own identity, repeated children, grandchildren and foreign cases.
* Previously accepted sealed cisterns with the original single-key metadata can still be withdrawn from old Stowage saves. New deposits are blocked. Carrying a packed store removes its world ports. The test breaks and replaces a Carry Case containing four marked bars and a cistern containing 511 mB lava, then checks both after restart.
* Hold a `Stowage_Linking_Tool` and press **Use** on an empty `Stowage_Echo_Drawer`. Choose **New primary** and **Copy code**. Press **Use** on a second empty Echo drawer and choose **Join**. See [Networks](NETWORKS.md) for ownership and range.

Two Echo drawers on the same frequency expose one stock. Sending from one to the other through a filter or collecting funnel leaves the quantity and revision unchanged. The trial checks both Glyph transfer directions through Item Filters and two independent routes around the pair, a Circuitry item pipe into a Kinetic funnel and an industrial duct. Separate receivers then take seven items each in turn, with a measured refill between transfers. Both Echo drawers reopen on the same final seven items.

## Repeating the checks

Use JDK 25 and matching Hytale 0.8.3 server and assets. From the repository root, run each selection separately.

```powershell
.\gradlew.bat :stowage:check
.\gradlew.bat selfTest -PkineticTest=stowage
.\gradlew.bat selfTest -PkineticTest=stowageFamily
.\gradlew.bat selfTest -PkineticTest=glyph
```

Only the family selection loads [PartnerTests](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/PartnerTests.java). Its three decks exercise [machines](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/PartnerMachines.java), [crops](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/PartnerCrops.java) and [portable cases](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/PartnerCases.java). Each server selection saves a disposable world, exits, then reopens it with the same jars. The standalone selection uses only API, Stowage and the test runner.

### Continuous transfer checks on Hytale 0.8.3

The focused two-boot run passed **373 checks before shutdown and 20 on restart** with the installed 0.8.3 server and assets. It used an isolated world and unchanged jars. The corresponding Gradle pass ran 8,201 Stowage inventory checks and validated item visuals, translations, particles and the UI atlas.

* [FlowTrials](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/FlowTrials.java) keeps one pipe pulling from water and lava cells over restart. Across the two drawers the measured totals remain 1,502,094 mB water and 1,502,180 mB lava. The trial changes intake selection, closes a connection, reverses the mode and revokes access. On a separate four-way drawer, a puller returns to normal capacity during intake. A Circuitry Tank with 9,213 mB keeps 1,213 mB once gravity fills a Field Cistern.
* The same run checks a directly selected item front against a Comparator, Lamp and controller. A liquid drawer has conflicting West and East cell selections. It admits no unsided contact, while its North controller measures 16,000 of 32,000 mB.
* [PumpCycle](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/PumpCycle.java) uses 4,219 E in two charges. The eight strokes leave 123 E and exactly 14,017 mB including the initial 6,017 mB. A denied pipe contact leaves the paid water in the pump. A saved lever stops the motor until released after restart.
* [SharedHarvest](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/SharedHarvest.java) takes five paid seeds from seventeen, leaves the beds on their ordinary clock initially and then advances any remaining growth one legal stage at a time. The test uses live harvest rolls, including any bonus seeds, and checks a full harvest inventory, a full destination, a revoked claim and two competing confirmations. Both packs return with six seeds. The shared chest retains one packet per bonus seed and the locked drawer receives the measured essence exactly once. Natural ripening time and a particular bonus frequency are outside this test.

### Earlier evidence on Hytale 0.8.3

The development run used isolated loopback ports, matching installed assets, wiring audits and unchanged jars on both boots. Each server exited successfully. The counts cover each whole suite, including its existing checks. Crop bonuses can change the number of assertions.

| Selection | First boot | After restart |
| --- | ---: | ---: |
| Stowage alone with API | 2,019 | 283 |
| Stowage with the family | 4,321 | 563 |
| Glyph's own tests, including Field Cases on vehicles | 733 | 51 |

The offline suite passed 6,721 inventory checks. A separate server trial triggered the registered Secondary interaction twice. The 27-slot native window refused an Iron Pack and kept five copper bars across closing and reopening.

These are headless checks using real server components, inventory filters, scripted Glyph computers and simulated player actions. Client rendering and dragging items in the native Field Case window still need a graphical client. Third-party bags and the optional Lattice crops are outside these trials.
