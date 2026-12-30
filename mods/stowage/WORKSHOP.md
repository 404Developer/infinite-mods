# Stowage workshop

These controls are for the unreleased physical stores. Place a store, use it and choose **Controls**. A paired chest has one paged inventory. Search reaches both halves. **Other half** puts that half first and selects it for fittings, labels and slot rules. Each viewer has an independent selection. Splitting keeps each half's physical contents.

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

### Copy tray settings with a Store Card

Hold the card and open **Settings** at a chest, ordinary barrel or Travel Trunk.
Choose **Save slots** and confirm. You can keep a personal preset on the same
card using **Write card**. At the destination, select **Import slots** and
review the warning before replacing the tray's rules. Reservations, remembered
samples, sort exclusions and the display position travel together.

These settings affect everyone using that tray. They grant no access and carry
no stock. Existing items stay put. Import to a smaller tray succeeds only if
all configured positions still exist. Conflicting reservations, linked slots,
a changed tray or a replaced card stop the operation. A Store Card cannot
carry another card as a sample.

## Using a drawer face

You can place the front of an item drawer, press, fluid drawer, Echo Drawer or limited barrel towards any of the six faces. The pull, label, lock, fill strip and compartment selector turn with the model. Keep the space in front clear. A ceiling drawer needs a clear space underneath.

In Adventure mode, get within six blocks and aim at the compartment you want on an item drawer, press or limited barrel.

| Action | Result |
| --- | --- |
| Hit the front with an empty hand | Take one item. Crouch for up to one native stack. Use a tool or strike the back to dismantle the block. |
| Use the wood with an ordinary stack | Deposit the held stack into an empty or matching front. |
| Use the wood again within 300 ms | Deposit exact matches from pockets and hotbar into that front. Keep the same active slot. A different front, stack, placement or revised balance ends the gesture. |
| Crouch + Use | Put in the held stack or take a stack with an empty hand. Aim at the brass pull for just one. |
| Use with an empty hand outside the repeat window | Open the selected compartment. Use the menu for shared storage or liquid transfers. |

The shortcut respects permissions, real free space and the current lock. It never confirms overflow disposal. It skips equipment, protected hardware, carried packs and different item data. A tool in hand keeps its usual breaking action.

## Compacting drawers

The two-front and three-front presses share a single store of base items. Each front shows an alternative withdrawal, and every front accepts any valid input for that press. Choose a front and take a stack, or right-click for one. A type lock applies to the whole press.

| Form | Base units | Front |
| --- | ---: | --- |
| Copper, iron or gold bar | 1 | 1 |
| Bundle of nine bars | 9 | 2 |
| Crate of nine bundles | 81 | 3, three-front press only |

For example, 82 bars show as 82 bars, nine bundles or one crate. Taking a crate leaves one bar. Unfiltered pipes take base items first. A pipe or puller that asks for a specific bundle or crate can take complete forms through a drawer or a controller. A transfer of four bundles debits exactly 36 bars. Queries, orders and catalogues count the base balance once. A changed recipe or claim cancels a stale selection. A two-form press holds 4,608 base units and a three-form press holds 41,472. These limits are independent of an item’s native stack size.

Add-ons can call `Compaction.register(new Compaction.Recipe("mod:chain", List.of("Base", "Middle", "Top"), List.of(4, 9)))` and close the returned registration on unload. The order runs from smallest to largest. Each ratio is an exact integer from 2 to 1,000. A form belongs to one chain. Only plain, safe, stackable items qualify. If that chain changes or disappears, old stock can still be recovered in base units.

## Armoury

The Armoury accepts up to 4,096 separate unstackable weapons, armour pieces and tools, including through external ports. Each keeps its native stack data, condition and identity. Use search or click individual pieces. Pocket moves exclude equipment.

## Capacity

On an item drawer or press, open **Controls → Fittings**. On a fluid drawer, use the fitting row below the reservoirs. Hold a capacity fitting to install it. Click an occupied socket to remove it. Removal or reduction fails if any compartment would overflow.

Standard item and liquid drawers have four capacity sockets. A press has three. By default the ×8, ×16, ×24 and ×32 fittings multiply item capacity by those amounts. In a fluid drawer they give ×4, ×8, ×12 and ×16 respectively. Existing excess can be withdrawn and blocks new deposits until space becomes available. **Max** provides 2,147,483,647 base units or mB per compartment. **Single** limits a compartment to one native stack or 1,000 mB. Max and Single each require an otherwise empty capacity rack. Products saturate at the same upper limit. Fitted quantities remain compact in saves. The representative stack is included in the total.

The Workbench Tinkering category contains all three stores, the compressed metal forms and the fittings.

| Item | Registered IDs |
| --- | --- |
| Press | `Stowage_Compacting_Drawer_2`, `Stowage_Compacting_Drawer_3` |
| Equipment cabinet | `Stowage_Armoury` |
| Compressed forms | `Stowage_<metal>_Bundle`, `Stowage_<metal>_Crate` with Copper, Iron or Gold |
| Capacity | `Stowage_Capacity_<size>` with 8, 16, 24, 32, Max or Single |

## Utility sockets

A Signal fitting on a drawer sets the signal level from the chosen
front. A controller measures the whole accessible route. A read-only
stock query lists each available variant once. An output filter can hide
a stock line. That hidden stock also stays out of Return Tag shortage
checks, so a blocked supply does not cause a misleading **Pack full** hint.

Each item, compacting or fluid drawer has three utility sockets alongside its capacity sockets. **Slot 1 / 3** cycles through them. An older drawer keeps its original utility in slot one. Hold a plain utility and press **Fit held utility**. Press its name to recover it. The fitting starts paused. Choose the front, world side (initially Up) and interval of 4, 10, 30 or 100 server ticks. **Run once** uses the same permissions as a scheduled operation. **Start** and **Pause** control ongoing work in loaded chunks. Input and output restrictions still apply to the selected item face. With several signal utilities the strongest enabled reading wins.

* `Stowage_Drawer_Pusher` and `Stowage_Drawer_Puller` move up to 4 items or 500 mB by default to or from the neighbour. On compacting drawers the selected form is used. Receivers can decline or accept less. A direct drawer and its own controller cannot feed each other.
* `Stowage_Drawer_Collector` gathers up to 4 loose items by default from the single adjacent block. `Stowage_Drawer_Signal` sends one front's fill level to signal readers when enabled. Stock and total fill still describe the whole drawer.
* `Stowage_Drawer_Spring` creates up to 250 mB of water. `Stowage_Drawer_Drip` creates up to 25 mB of lava. Each needs the corresponding source on the selected side. An accessible tank with a full bucket also works. These sources are catalysts and stay in place.
* `Stowage_Drawer_Obsidian` grows one `Stowage_Obsidian` per operation in an ordinary item drawer. Place water on the selected side and lava opposite. This glass also has a Workbench recipe and is used for the Max fitting.
* `Stowage_Drawer_Overflow` can occupy one socket per drawer. At a full locked item front, **Discard surplus** and **Confirm discard** destroy the matching stack in your hand only. Confirm within 150 ticks.
* **Automatic disposal permanently destroys matching overflow.** Lock a plain supply or a filled liquid cell, select that front on the fitting and press **Arm overflow**. Read the warning and choose **Confirm loss** within 150 ticks. A controller checks its available stores before discarding excess. If the selected cell has space for 2 mB of a 7 mB delivery, it keeps 2 mB and destroys 5 mB. Switching fronts, unlocking the sample, disarming or removing the fitting cancels consent. Packing the complete drawer keeps its settings. Older manual fittings stay disarmed.
* `Stowage_Drawer_Provider` lets Creative operators request a stack of a locked plain sample, or enable [machine copies](#machine-copies) from a stocked item or liquid front.

On a fluid drawer, **Front** chooses which reservoir the fitting works on. **Side** in the fitting row chooses its neighbour. The **Side** and **Only cell** buttons above the transfer row limit access from machines, including a running liquid fitting. For a puller, the chosen front must be available on its intake side. **Pause ports** suspends liquid transfers without removing the fitting or changing its interval.

You can return a capacity fitting during a transfer if the contents still fit. If the level has changed, review the new amount and retry. A full smaller cell leaves the excess in the source. Pause ports first on a fast line. The [liquid guide](COLUMNS.md) covers existing pipe connections and moving the entire bank.

In the [family transfer trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/FlowTrials.java), a four-way Fluid Drawer starts with 6,899 mB of lava and an ×8 fitting. Its puller faces 3,301 mB above. An access denial stops intake. After permission returns the player recovers one fitting while the puller is running. The cell stops at 8,000 mB and 2,200 mB remains above. A different drawer with more than its base limit refuses removal and keeps its Max fitting.

## Machine copies

**Enabling this feature can create unlimited items or liquid.** Only trusted Creative operators with root permission and `stowage.supply.creative` can enable it. Anyone can craft a Drawer Provider at Workbench Tinkering with three planks and three Copper Bars. The Creative Supply and the separate manual Adventure fitting `Stowage_Infinite_Supply` have no recipes.

* **Drawer Provider** — Fit `Stowage_Drawer_Provider` in a utility socket. Store a plain stackable item or supported liquid, lock the front and select it with **Front**. A press needs enough material to make at least one of the selected form. Press **Vend to pipes**, check the sample and press **Allow copies** within 150 ticks. One Provider authorises one form. An item or liquid Pusher on another socket can use the same front.
* **Creative Supply** — Fit `Stowage_Creative_Supply` on a placed pack or compatible physical store. Select it under **Fittings** and click a plain item in cargo to set one paid seed aside. Press **Vend to pipes** and then **Confirm machine copies**. This selects the seed as the machine output for this placement. Other cargo is still available through the paid stock interface. A carried fitting can deliver to its holder manually.
* **Stop** — Choose **Stop vending** to restore ordinary paid machine output. Unlocking a drawer, changing its selected Provider front or removing its Provider also stops vending. Returning a Creative Supply seed releases the original into cargo.

Only a connected machine with an open outlet and permission can request a copy. Authorisation depends on the approving player remaining online, in this world and in Creative mode with current permissions. Loss of the operator's Use or edit claim, a blocked machine claim, a revoked permission or an unavailable sample suspends copies. The mode survives packing or restarting, but the live grant does not. Stop the old mode and confirm again to resume. Check connected pipes before restoring normal paid output.

An armed drawer reserves its front from paid orders, including all forms of a press. You can still take paid stock by hand. The numbers and signals on the block describe real contents. A pipe stroke from a fluid drawer can copy at most its current measured volume. Player container transfers still debit actual liquid. Progression liquids are excluded and no exact balance exchange is available on a vending cell. An ordinary drawer beside the reserved front keeps its own paid stock.

## Frames and seven-piece barrels

Open the **Finishing Bench** with a **Finishing Brush**. **Timber frames** offers the eleven plank families available in the local game assets. A single choice coordinates the body and trim. On an untreated frame, this costs two matching planks. The original independent body and trim palette still includes Lightwood and Blackwood, the six flower colours, dye mixing and washing.

Use **Barrel inlay** on a tiered general barrel. Switch each of its seven pieces between Lightwood and Blackwood, or choose **Reverse all**. The preview shows staves, head, lower hoop, centre hoop, upper hoop, clinches and badge. These two timbers allow all 128 patterns on both inset and flat profiles. Each new or changed region takes one matching plank. Washing a regional design takes fibre for the changed pieces. Existing body and trim finishes are compared on the same regions.

Save for free. Use **Secondary** to preview on a store, including normal, fluid and compacting drawers. **Apply** checks the quote again and spends only the listed changes. A controller or a bound entrance can coat the accessible physical group, including connected cisterns and liquid drawers. Barrel inlays skip incompatible shapes and show the number skipped. If the contents or permissions change before payment, refresh the quote. Filled, locked and fitted liquid drawers retain their frame when picked up.

## Converting a native chest

Hold a Field or higher tier kit and use **Secondary** on a closed small furniture chest. Check the shown contents, choose chest or barrel and confirm **Convert**. Keep the original inventory unchanged and leave room for a chest lid. The conversion uses one kit. A special drop table, extra components, a multi-block footprint or incompatible contents can prevent conversion.

In addition to the standard `Furniture_*_Chest_Small` types, the 0.8.3 trial covers `Furniture_Christmas_Chest_Small_Green`, `Furniture_Christmas_Chest_Small_Red`, `Furniture_Christmas_Chest_Small_RedDotted`, `Furniture_Christmas_Chest_Small_White`, `Furniture_Dungeon_Chest_Epic` and `Furniture_Goblin_ChestStolen_Small`. Each kept its own stock after a paid conversion and restart. Unlink marked stores and split chest pairs before packing.

## Verification and limits

### Drawer hands and machine output

The [front trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/FrontTests.java) places floor and ceiling drawers with paid items. It exercises the server's block damage handler and checks that a pickaxe and a cancelled hit leave stock untouched. The fourth compartment of the floor drawer receives 27 copper items, pays out one and reopens with 26. A stress test places 256 drawers. Two viewers see 42 complete fronts using 504 of the 512 display entities available. The test checks that static labels stay in place.

The [machine trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/VendingTests.java) runs in the same test stage. It distinguishes a paid transfer of four bundles, costing 36 copper bars, from a Pusher delivering four copies and leaving all 82 bars in the press. A timed liquid Pusher delivers 500, 500 and 249 mB at four-tick intervals and stops when the destination is full. Four Circuitry pipes deliver five bundles, 677 mB and three bars each from the Iron Barrel and Iron Pack. The operator then fills a canister from the armed drawer. This spends 1,000 of its 1,234 mB. A pipe requesting 500 mB can now copy only 234 mB. Pouring the canister back restores the original measure.

The final focused runs used the matching Hytale 0.8.3 server and assets with normal validation. The standalone trial passed 279 checks and 14 after restart. With Circuitry it passed 304 and 17. The offline suite passed 29,628 checks. These tests exercise placement, targeting, menu actions, physical display entities and persisted state. Connected-client input timing, placement previews and the appearance of the labels still need a visual check.

### Earlier workshop trials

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
