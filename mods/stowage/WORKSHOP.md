# Stowage workshop

These controls are for the unreleased physical stores. Place a store, use it and choose **Controls**. The selected tray belongs to the viewer. A paired chest has two separate trays. Use **Other half** to switch between them.

See [Moving and finishing liquid stores](COLUMNS.md) for the Column Case, cisterns and add-on finishes.

## Tray layout and pocket moves

Choose **Slots + moves** on a chest, barrel or placed Travel Trunk. Select a slot in the grid. The slot number follows the physical inventory even during a search.

| Control | Behaviour |
| --- | --- |
| Reserve | Locks the slot to its exact contents or a sample in your hand. With neither, it protects an empty space. A gold line marks a reservation. |
| Remember | Keeps a one-item example after withdrawal. Matching items favour these slots. A teal line marks the sample. Other items may use an unreserved slot. |
| Release and Forget sample | Release the reservation before clearing its sample. The example cannot be taken out or counted as stock. |
| Skip in sort | Leaves the selected slot untouched during sorting. A red line marks the exclusion. Reserved slots also stay in place. |
| Display slot and Turn display | Shows this slot on the front, falling back to its remembered sample when empty. Each turn rotates the item by a quarter turn. Select the same slot again to remove the display. |

Search by translated name or item ID. Use `@source` for an asset pack or item prefix and `#tag` for a tag or category. Multiple terms must all match. Cycle **Sort by** through name, source, count and tag, then press **Sort**. A search changes the displayed slots. Sorting still acts on the whole tray.

Use **Stow all**, **Stow matching**, **Take all** or **Take matching** to move ordinary supplies between your pockets and the whole selected tray or drawer front. These actions skip equipment, the hotbar, protected supplies and incompatible items. A matching deposit can follow a remembered sample. A matching withdrawal needs a matching item in your pockets. Manual stack and single-item clicks remain available outside this panel.

Slot rules belong to the physical tray. They follow a tier upgrade or tape move. Changing a sample never moves stock or grants permission.

## Compacting drawers

The two-front and three-front presses share a single store of base items. Each front shows an alternative withdrawal, and every front accepts any valid input for that press. Choose a front and take a stack, or right-click for one. A type lock applies to the whole press.

| Form | Base units | Front |
| --- | ---: | --- |
| Copper, iron or gold bar | 1 | 1 |
| Bundle of nine bars | 9 | 2 |
| Crate of nine bundles | 81 | 3, three-front press only |

For example, 82 bars show as 82 bars, nine bundles or one crate. Taking a crate leaves one bar. Pipes and controllers offer only the base unit. The extra forms never add stock to the catalogue. A press holds 32 native stacks of the base material before fittings.

Add-ons can call `Compaction.register(new Compaction.Recipe("mod:chain", List.of("Base", "Middle", "Top"), List.of(4, 9)))` and close the returned registration on unload. The order runs from smallest to largest. Each ratio is an exact integer from 2 to 64. A form belongs to one chain. Only plain, safe, stackable items qualify. If that chain changes or disappears, old stock can still be recovered in base units.

## Armoury

The Armoury accepts up to 4,096 separate unstackable weapons, armour pieces and tools, including through external ports. Each keeps its native stack data, condition and identity. Use search or click individual pieces. Pocket moves exclude equipment.

## Capacity

On an item drawer or press, open **Controls → Fittings**. On a fluid drawer, use the fitting row below the reservoirs. Hold a capacity fitting to install it. Click an occupied socket to remove it. Removal or reduction fails if any compartment would overflow.

Standard item and liquid drawers have four capacity sockets. A press has three. Each ×8, ×16, ×24 or ×32 fitting multiplies each compartment's original capacity, including liquid volumes. **Max** provides 2,147,483,647 base units or mB per compartment. **Single** limits a compartment to one native stack or 1,000 mB. Max and Single each require an otherwise empty capacity rack. Products saturate at the same upper limit. Fitted quantities remain compact in saves. The representative stack is included in the total.

The Workbench Tinkering category contains all three stores, the compressed metal forms and the fittings.

| Item | Registered IDs |
| --- | --- |
| Press | `Stowage_Compacting_Drawer_2`, `Stowage_Compacting_Drawer_3` |
| Equipment cabinet | `Stowage_Armoury` |
| Compressed forms | `Stowage_<metal>_Bundle`, `Stowage_<metal>_Crate` with Copper, Iron or Gold |
| Capacity | `Stowage_Capacity_<size>` with 8, 16, 24, 32, Max or Single |

## Utility socket

A Signal fitting on a drawer sets the signal level from the chosen
front. A controller measures the whole accessible route. A read-only
stock query lists each available variant once. An output filter can hide
a stock line. That hidden stock also stays out of Return Tag shortage
checks, so a blocked supply does not cause a misleading **Pack full** hint.

Each item, compacting or fluid drawer has one utility socket alongside capacity sockets. Hold a plain utility and press **Fit held utility**. Press its name to recover it. The fitting starts paused. Choose the front, world side (initially Up) and interval of 30, 100 or 10 server ticks. **Run once** uses the same permissions as a scheduled operation. **Start** and **Pause** control ongoing work in loaded chunks. Input and output restrictions still apply to the selected item face.

* `Stowage_Drawer_Pusher` and `Stowage_Drawer_Puller` move up to 16 items or 250 mB to or from the neighbour. On compacting drawers the selected form is used. Receivers can decline or accept less. A direct drawer and its own controller cannot feed each other.
* `Stowage_Drawer_Collector` gathers up to 16 loose items from the single adjacent block. `Stowage_Drawer_Signal` sends one front's fill level to signal readers when enabled. Stock and total fill still describe the whole drawer.
* `Stowage_Drawer_Spring` creates up to 250 mB of water. `Stowage_Drawer_Drip` creates up to 25 mB of lava. Each needs the corresponding source on the selected side. An accessible tank with a full bucket also works. These sources are catalysts and stay in place.
* `Stowage_Drawer_Obsidian` grows one `Stowage_Obsidian` per operation in an ordinary item drawer. Place water on the selected side and lava opposite. This glass also has a Workbench recipe and is used for the Max fitting.
* `Stowage_Drawer_Overflow` requires a full locked front, matching plain supplies in hand and explicit confirmation within 150 ticks. Only the held stack is discarded. `Stowage_Drawer_Provider` requires Creative mode for installation and use. Request up to one stack of a locked plain sample. Both are manual only. Neither changes the behaviour of external ports.

On a fluid drawer, **Front** chooses which reservoir the fitting works on. **Side** in the fitting row chooses its neighbour. The **Side** and **Only cell** buttons above the transfer row limit access from machines, including a running liquid fitting. For a puller, the chosen front must be available on its intake side. **Pause ports** suspends liquid transfers without removing the fitting or changing its interval.

You can return a capacity fitting during a transfer if the contents still fit. If the level has changed, review the new amount and retry. A full smaller cell leaves the excess in the source. Pause ports first on a fast line. The [liquid guide](COLUMNS.md) covers existing pipe connections and moving the entire bank.

In the [family transfer trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/FlowTrials.java), a four-way Fluid Drawer starts with 6,899 mB of lava and an ×8 fitting. Its puller faces 3,301 mB above. An access denial stops intake. After permission returns the player recovers one fitting while the puller is running. The cell stops at 8,000 mB and 2,200 mB remains above. A different drawer with more than its base limit refuses removal and keeps its Max fitting.

## Frames and seven-piece barrels

Open the **Finishing Bench** with a **Finishing Brush**. **Timber frames** offers the eleven plank families available in the local game assets. A single choice coordinates the body and trim. On an untreated frame, this costs two matching planks. The original independent body and trim palette still includes Lightwood and Blackwood, the six flower colours, dye mixing and washing.

Use **Barrel inlay** on a tiered general barrel. Switch each of its seven pieces between Lightwood and Blackwood, or choose **Reverse all**. The preview shows staves, head, lower hoop, centre hoop, upper hoop, clinches and badge. These two timbers allow all 128 patterns on both inset and flat profiles. Each new or changed region takes one matching plank. Washing a regional design takes fibre for the changed pieces. Existing body and trim finishes are compared on the same regions.

Save for free. Use **Secondary** to preview on a store, including normal, fluid and compacting drawers. **Apply** checks the quote again and spends only the listed changes. A controller or a bound entrance can coat the accessible physical group, including connected cisterns and liquid drawers. Barrel inlays skip incompatible shapes and show the number skipped. If the contents or permissions change before payment, refresh the quote. Filled, locked and fitted liquid drawers retain their frame when picked up.

## Converting a native chest

Hold a Field or higher tier kit and use **Secondary** on a closed small furniture chest. Check the shown contents, choose chest or barrel and confirm **Convert**. Keep the original inventory unchanged and leave room for a chest lid. The conversion uses one kit. A special drop table, extra components, a multi-block footprint or incompatible contents can prevent conversion.

In addition to the standard `Furniture_*_Chest_Small` types, the 0.8.3 trial covers `Furniture_Christmas_Chest_Small_Green`, `Furniture_Christmas_Chest_Small_Red`, `Furniture_Christmas_Chest_Small_RedDotted`, `Furniture_Christmas_Chest_Small_White`, `Furniture_Dungeon_Chest_Epic` and `Furniture_Goblin_ChestStolen_Small`. Each kept its own stock after a paid conversion and restart. Unlink marked stores and split chest pairs before packing.

## Verification and limits

The [current checks](INTEROP.md#reproduce-the-tests) exercise 2,575 capacity
combinations. [An add-on Armoury](INTEROP.md#test-a-full-armoury) uses distinct
serials and attachments in all 4,096 slots. A separate trial covers item and
liquid automation, a sealed destination and timer recovery after restart.

The Stowage inventory checks exercise custom recipes and their removal during withdrawal, exact item data, 4,096 individual tools, all seven inlay switches across 128 patterns, oversized metadata and four full Max fronts. Those fronts preserve 8,589,934,588 units across a sealed round trip.

The two-player server trials exercise paid installation, rejected claims, stale previews, partial and full destinations, manual disposal and Creative supply, distinct fluid views, reorientation, breaking and replacing loaded stores, stale ports and restart. The offline suite passed 3,385 checks.

Using the installed Hytale 0.8.3 server and matching game assets, both isolated loopback trials passed with normal server validation. Each trial used the same mod jars across both boots.

| Trial | First boot | After restart |
| --- | ---: | ---: |
| Infinite API and Stowage | 1,217 | 226 |
| Full Infinite mod family | 1,270 | 252 |

These historical workshop trials exclude connected-client appearance and optional Lattice integration. [Later trials](COLUMNS.md) include access points, wider groups and cistern finishes.
