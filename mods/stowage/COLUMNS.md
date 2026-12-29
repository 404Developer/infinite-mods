# Moving and finishing liquid stores

![Field Cistern](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Field_Cistern.png)
![Packing Tape](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Packing_Tape.png)
![Column Case](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Column_Case.png)
![Fluid Drawer](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Fluid_Drawer_4.png)

## Move a column intact

1. Stack matching cisterns vertically. A Field Cistern holds 8,000 mB. Three can hold 24,000 mB. Pouring 19,555 mB fills the lower two sections and leaves 3,555 mB at the top.
2. Use a section to open it. Enter a label of up to 30 characters and press **Rename**. Each section keeps its own label. Use the Linking Tool to unlink any marked sections first.
3. Hold **Packing Tape** (`Stowage_Packing_Tape`) or **Reinforced Tape** (`Stowage_Reinforced_Tape`). Carry one plain tape of that same kind per section. Payment starts in the active slot, then uses matching rolls in your hotbar and pockets. Check the section count under **Pack column**. Press **Confirm packing** to collect one **Column Case** (`Stowage_Column_Case`). Closing the preview costs nothing.
4. Hold the case and use **Secondary** on a solid support. The preview starts one block above the support and builds upwards. Clear the destination and choose **Refresh preview** if needed. **Deploy** consumes the case once. There is no further tape cost.
5. Reconnect the relocated stores with the Linking Tool. A new placement has a fresh identity. A port kept from the old installation cannot draw from the new one.

The case is the result of packing. There is no empty case recipe. It does not stack or fit inside another Stowage inventory. If your inventory has no room when packing, collect the item dropped at your feet.

| Vessel | Capacity per placed block | Packing rule |
| --- | ---: | --- |
| Field, Copper, Iron cisterns | 8,000 / 12,000 / 16,000 mB | One tape per section |
| Gold, Cobalt, Adamantite cisterns | 32,000 / 64,000 / 128,000 mB | One tape per section |
| Fluid Drawer, two-way, four-way | 32,000 mB split evenly before fittings | **Pack drawer** uses one tape for the whole block |

A column shares one compatible liquid across its loaded sections. Filling works upwards and draining works downwards. A different tier or an incompatible liquid ends the run. Breaking a middle section gives its own shell with exactly that section's contents. The sections above and below keep their own balances. Replacing the shell rejoins compatible neighbours. The case also keeps section order, facing, finish, world-face settings, display choices and isolation. A fluid drawer keeps separate cells, empty type locks, capacity fittings and the utility with its settings.

The player must stay within six blocks of the selected section or support. The whole source and both adjoining ends must be loaded to pack a column. All destination cells must be loaded and vacant, with no liquid, obstruction or occupant. The move respects world rules, live permissions and native break or placement vetoes. It rechecks the quote after payment. A rejected placement returns the case. A rejected lift restores removed sections and refunds the tape. If another system occupies a removed section during rollback, its sealed shell is returned separately. Stock changes invalidate a quote even if a pipe immediately restores the original quantity. A case exceeding the server metadata limit is refused before payment. Split a very tall column first.

## Faces, labels and inspection

Use **Secondary** with a Linking Tool (`Stowage_Linking_Tool`). Choose the world face and cycle **Port** through both directions, output, input and closed. Each physical section remembers its own restrictions. A column combines them on that face. An unsided caller receives the intersection of the six faces. Controller routes and drawer pushers or pullers also respect these settings. A cached view checks the live placements and permissions on every use.

**Counts**, **Samples**, **Locks**, **Tiers**, **Upgrades** and **Fill** change public readouts. A hidden fill level also hides the bar. Open a store with a Linking Tool or Link Key in hand to read hidden details. These switches do not grant ownership or change what an authorised inventory or stock interface can access. The [network guide](NETWORKS.md) explains inspection, operator permissions and orphan recovery.

## Finish one section or a group

Save a design at the Finishing Bench, then use **Secondary** with a Finishing Brush on a store. The cistern's pillars, sill and cap take the body finish. Its hoops and bindings take the trim. The reservoir glass and scale remain readable. The six tiers accept the two-colour palette and all eleven plank families in the installed 0.8.3 assets.

* At a cistern, choose **Whole column** or **This section**.
* At a controller, switch between **Linked stores** and **Controller only**. Linked stores include accessible connected trays, linked liquid banks, Wall Links, connectors and bound entrances. A column reached more than once is charged once per physical section.
* At a bound Store Access, Store Input, Store Output, Store I/O or Wall Link, switch between **This block** and **Linked stores**. An unbound shell or connector can still be finished individually.
* Check the changed surface count, materials and skipped hosts before pressing **Apply finish**. A matching surface is free. A changed link, denied placement, missing section or stale receipt cancels the edit. The [workshop guide](WORKSHOP.md) covers timber frames, washing and barrel inlays.

## Optional paid presets

An add-on can offer an existing render state through `com.hytaleinfinite.stowage.FinishPresets`. Keep one registration per namespaced ID and close it when the provider unloads. The example uses a hypothetical add-on item.

```java
var harbour = FinishPresets.register(
    "Example:Harbour", "Harbour",
    new Finish(Finish.Shade.Blue, Finish.Shade.Red),
    "Example_Pearl",
    Set.of("Stowage_Field_Cistern", "Stowage_Store_Access")
);
// During shutdown
harbour.close();
```

Choose **Add-ons** at the bench. **Previous** and **Next** cycle registered presets. The host button cycles exact allowed block IDs. **Save to brush** records the preset ID, ingredient and render state. The standard preview charges one plain matching ingredient per changed surface. Named or modified ingredients, equipment, nested items and unavailable ingredients cannot pay. Missing ingredients remove the offer from the palette. A regional preset must target tiered barrels. Duplicate IDs are rejected.

An old preview expires when its registration closes, even if the same definition immediately returns. Previously painted blocks keep their built-in colour or timber state with the provider absent. An unresolved brush keeps its data and cannot spend supplies or silently change design. Restore a compatible registration to use it again.

## Verification

[ColumnChecks](src/inventoryChecks/java/com/hytaleinfinite/stowage/ColumnChecks.java) covers schema guards, independent balances, edited records, type locks, fresh identities and side gates. [FinishChecks](src/inventoryChecks/java/com/hytaleinfinite/stowage/FinishChecks.java) covers collisions, missing assets, host validation, payment and registration lifetimes.

[ColumnTests](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/ColumnTests.java) drives two players through real server pages. It covers changed stock, simultaneous offers, a native veto, lost access during payment, rollback after a physical change at either end, a saved and unloaded chunk section, rejoining, sealed and deployed stock across restart, the additional plain chest conversions, paid group finishes, provider withdrawal and operator recovery. [FrameTests](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/FrameTests.java) checks timber states on all six tiers and network shells.

The maximum-size test fills all four cells of a Max drawer to 2,147,483,647 mB each and checks a 64-bit case total of 8,589,934,588 mB. The manifest allows at most 512 physical sections, subject to world height and the server's item metadata limit. Per-cell quantities and capacities retain their existing integer format.

A clean generator run reproduced all 1,430 generated resource files byte for byte in the tested jar. Each cistern tier references 89 finish states in addition to its natural shape. The case uses a carried item icon. Finish textures use block assets, keeping the UI atlas at 66,700,776 of 67,108,864 pixels. The headless trials cover server interactions, UI data, permission changes and clean saves. They do not establish client rendering, mouse targeting or recovery from a process crash during a world edit.

### Recorded results

The isolated 0.8.3 trials used the installed server and matching assets, normal validation and an unchanged set of mod jars across each restart. Each boot exited successfully.

| Trial | First boot | Restart |
| --- | ---: | ---: |
| Focused liquid, finishing and operator checks | 172 | 18 |
| All Stowage checks with Infinite API alone | 2,017 | 281 |
| All Stowage checks with the full Infinite family | 2,116 | 310 |

The separate Gradle run passed 6,691 inventory checks and the carried visuals, translations, particle and UI atlas checks. These are development results for this milestone. External Glyph and Lattice integration suites are separate.
