# Infinite Stowage

**Unreleased workshop build** for Hytale 0.8.x. The plugin ID is `Infinite:Stowage`.
Build it with Infinite API **0.10.0**. No other Infinite mod is required to play.
The published 0.9.0 API is missing required methods. Each older .4 preview also
bundled a different development API under that number. Never mix their jars.

**Preview .4 can lose stored items.** Test only in disposable worlds. If a mod was
removed or a stack size changed, leave storage untouched. Stop the server, back up
the worlds, players and plugin data together and restore the matching definitions.
Read the [safety and parity review](../../docs/stowage/parity.md) before testing.
The current [server settings](SERVER.md) cover carry rules, capacity and transfer rates.
For an interrupted link or Echo payment, see [shared storage recovery](SHARED.md).

See the [family workshop](PARTNERS.md) for Kinetic, Circuitry, Signals, Rootstock and Glyph.
The [add-on guide](INTEROP.md) covers independent providers, optional fittings, recipes and save recovery.

For a separate test instance, run `./gradlew stowagePlaytest` from the repository root with JDK 25.
Open **Hytale: Infinite → Library → Browse modpacks → From a .infpack file…** and choose the preview from
`build/stowage-test`. Select its new instance, press **Play** and start a fresh world on Hytale 0.8.3.
Let Infinite handle the official sign-in window if it appears.

| Branch | File to import | Included |
| --- | --- | --- |
| `feature/stowage` | `Infinite-Stowage-playtest.infpack` | Six family mods and Stowage |
| `feature/stowage-lattice` | `Infinite-Stowage-Lattice-playtest.infpack` | All seven plus Lattice |

Each preview has its own pack ID. To update the same preview, back up its test world and choose
**Update from file…** in its instance settings. The task leaves installed mods and saves alone.
The dedicated server ZIP has the same base name as the launcher archive.
Keep both files from the same build. See the [playtest instructions](PLAYTEST.txt)
for checksums, co-op steps and recovery.

## Open and equip a pack

**I** opens the held pack, then the worn pack, then the first pack in the hotbar or pockets.
**L** pauses or enables the first socket. The other six **Toggle Fitting** actions start unbound in Controls. Assign keys to the ones you use. Give each key a deliberate press.
Choose **All packs** to preview a carried bag or stash loose supplies in it. In Move, right-click a pack in your belt or pockets to open it directly.
Hold a pack and press Secondary to open it without a shortcut. A Return Tag still opens the worn pack with Primary.
The tooltip shows its name, slot use, fittings, gauges and the first three stacks. A third-party display override takes precedence.

In **Fittings**, set [Body and Trim](APPEARANCE.md#wear-two-colours) independently. Check the bill, then press **Apply**.
Madder, Saffron and Indigo each take one common flower of the corresponding colour. Amber takes red and yellow,
Fern takes blue and yellow, and Heather takes red and blue. Choosing Original for both shows **Wash**.
Pay one Fibre per washed surface. Carry or wear the pack to edit it. Its hardware, identity, contents and settings survive. Matching colours are free.

**Sort and search** opens a private view of the carried, worn, inner or placed pack.
Type a name, item ID, `@source` or `#tag`. A match always points back to its original slot.
Click a result and choose **Take stack** or **Take one**. Right-click takes one directly.
Choose **Sort by** to cycle through name, source, count and tag. **Sort pack** covers all pages.
Protected, skipped, remembered and service positions stay in place, as do nested packs.
**Remember sample** gives returning supplies a preferred position. The teal sample left in an
empty slot has no inventory value. **Skip in sort** keeps a slot fixed without protecting it
from transfers. Clear these settings before fitting equipment that needs those last rows.

An active **Tool Selector** checks the server's aim on a primary mouse press. It compares
effective gathering power for blocks and basic attack damage for creatures, then remaining
condition. An exact tie keeps the current tool. **Y** requests the same comparison on the active pack.
Hold a tool or select an empty hotbar slot. To choose manually, press **I**, choose the selector in **Fittings** and
right-click a tool in cargo. Protected slots, broken items and filters are respected. The advanced version adds the wider filter set.
The server tests cover hand selection. First-hit timing in the graphical client remains a playtest check.

| Fitting | Standard | Advanced | Cost to the grid |
| --- | --- | --- | --- |
| Reservoir | 8,000 mB | 32,000 mB | Last nine slots |
| Energy Cell | 100,000 E, up to 1,024 E per transfer | 500,000 E, up to 4,096 E per transfer | Last nine slots |

Clear and unprotect the last row before installing each unit. Select it under **Fittings**, then click a single
compatible bucket, canister or rechargeable tool in cargo, your hotbar or your pockets. The result returns to the same slot.
Right-click an unprotected cargo slot to choose it for **Automatic** service. Each fitting starts on slot one.
For containers choose **Input** to empty them into the tank or **Output** to fill them. Pick a world face for pipes
or cables. Only a placed pack exposes those connections. A supported charging station can also charge the pack as an item.
Read the cyan Reservoir gauge on the left of the grid and the amber Energy Cell gauge on the right. Both
show exact amounts and update during live pipe and cable transfers. A placed pack displays the fitted units
on its pockets. Empty the fitting before pausing or removing it. See [personal packs](PERSONAL.md) for the service order and transfer limits.

## Link a storage wall

The original controller starts with its six neighbours. Use **Secondary** with a Linking Tool on a controller,
select it and choose **Discover connected** for larger walls. A Store Connector bridges a one-block gap.
Use a Wall Link for a separate group. Select a drawer or use the region controls to mark several. Each Range Fitting
extends the starting eight-block drawer radius by eight. A store can belong to only one controller at a time.
Use Store Input for deliveries, Store Output for collection, Store IO for both and Store Access for local players.
These are views over the linked storage. They have no extra stock. Use the Linking Tool to check a target before unlinking it.

## First trip home

At the Workbench, open **Tinkering**. Make a Field Pack, a Field Chest and a Drawer.
Place a Store Controller between the two stores. Each store must touch one of its six faces.
The controller uses the loaded, permitted neighbours directly and holds no stock of its own.

1. **Mark the drawer.** Hold copper ore, use the empty Drawer and open **Controls** to lock its sample.
   The sample is a label. It costs nothing, contributes nothing to stock and survives at zero.
   An occupied drawer takes its sample from its contents. Use the same button to unlock it.
2. **Put supplies away.** Use a store and click an inventory slot to put a stack in.
   Click a store slot to take it back. Right-click moves one. The Field Chest holds 27 stacks.
   In **Controls**, **Stow like** takes matching supplies from ordinary storage, leaving the hotbar alone.
3. **Pack for the road.** Hold the Field Pack and press **Secondary**. In **Move**, click items
   to transfer them, a fitting to install it or an occupied socket to remove its fitting.
   Pickup collects new additions to ordinary storage that match cargo or the packing list.
   It skips open custom screens, equipment and protected slots. It does not attract drops.
4. **Upgrade in place.** Click an Iron Kit in **Move**. The loaded pack keeps its identity,
   contents, list, fittings and protection. Remove Pickup and fit Deposit and Restock.
   **Protect** toggles a gold mark on a pack slot, even an empty one. It prevents automatic
   transfers in either direction. Manual moves remain available.
5. **Set the list.** Select **Set list**, then a supply in the pack or your inventory.
   Adjust its target with **−1**, **+1**, **16** or **Max**. Click an entry to edit it,
   or right-click it to remove it. The list holds nine exact variants, each up to a native stack.
6. **Come home.** Hold the Return Tag and use the controller. Select **Bind held Return Tag here**.
   Choose **Stow**, **Restock** or **Both**, review all pages and **Confirm transfer**.
   The controller looks for a worn pack first, then checks the hotbar and ordinary storage. Keep the tag
   in hand. Changing packs, stores or permissions invalidates the preview. Select the action again.

Stow sends surplus to locked drawers first, then matching stores. It leaves unfamiliar supplies
in the pack. Restock takes only the shortfall. Protected cargo counts towards your reserve.
The same actions work at a single Stowage store without a tag. A held pack takes priority there.
The tag binds to a controller's identity, so a replacement at the same coordinates needs rebinding.

### Try a partial transfer

For copper that stacks to 25, the drawer holds 800. Start at 760. Take 25 and 23 copper,
three torches and a protected pickaxe in the Iron Pack. Set a target of 16 torches.
Put 16 torches in the chest and select **Both**.

| Cargo | Preview | After confirmation |
| --- | --- | --- |
| Copper | Store 40, leave 8 because the drawer is full | 800 in the drawer, 8 in the pack |
| Torches | Collect 13 | 3 in the chest, 16 in the pack |
| Pickaxe | Keep it | Same pack slot and condition |

Confirming the same list again moves nothing. With another stack limit, leave 40 spaces in
the drawer and split the carried 48 across legal stacks.

## Expand the workshop

The [item catalogue](../../docs/stowage/variants.md) lists all 216 IDs, inventory icons and recipes.
Higher packs need a kit. Chests, barrels, divided barrels and Travel Trunks also have direct recipes.
Use a kit of any higher tier to skip grades. A paired chest costs one kit per half.

| Tier | Pack slots | Pack sockets | Chest, barrel or trunk slots | Cistern per section |
| --- | ---: | ---: | ---: | ---: |
| Field | 27 | 1 | 27 | 8,000 mB |
| Copper | 45 | 1 | 45 | 12,000 mB |
| Iron | 54 | 2 | 54 | 16,000 mB |
| Gold | 81 | 3 | 81 | 32,000 mB |
| Cobalt | 108 | 5 | 108 | 64,000 mB |
| Adamantite | 120 | 7 | 132 | 128,000 mB |

### Carry, wear and place a pack

- Equip a pack in the chest armour slot. It gives no armour and occupies the same slot as a chest piece.
  Press **Primary** with a Return Tag to open it. With several packs, a held pack takes priority,
  then the worn pack, the first pack on the hotbar and finally the first one in ordinary storage.
- **Refill matching hotbar stacks** still tops up existing stacks from unprotected cargo.
  To replenish an exhausted slot automatically, open **Fittings**, select Refill and click
  a supply to add its sample. A positive sample starts automatic checks every five ticks.
  A packing-list entry alone sets the target quantity. Unlisted supplies use a native stack.
  Each pack tries the matching stack, the last slot used for that variant, then a spare slot.
  A placed pack can also supply a permitted player within three blocks.
- On **Advanced Refill**, right-click a sample to cycle through automatic placement,
  hotbar 1–9, pockets (P) and the active hand (H). A different item already in that
  slot stays there. Click a sample normally to clear it. Pause the fitting while
  preparing an exact Return Tag quote or changing several rules together.
- Press **Primary** with the pack itself to place it. Use the block to edit it. Pipes can use
  unprotected cargo while it is placed. Select **Lift pack into inventory** with room to spare,
  or break it to recover a single pack. Lift it before applying a kit.

### Organise and move stores

In **Controls**, select the world face and cycle the port through both ways, output only, input
only or closed. Name a store, or search a general tray by item ID or localised name. Combine
words with `@source` for a mod or ID prefix and `#tag` for a tag or category. For example,
`@stowage #tools kit` finds kits in this mod's tool category. Each result must match every term.
**Clear search** restores the full view. **Sort** rearranges the whole tray by name, source,
count or tag. Tag order uses the first tag key alphabetically, falling back to category.

- **Chests** need clear lids. Place two matching chests side by side facing the same way,
  choose **Join chest** and search or sort through both halves in one grid. **Other half**
  puts the second tray first. Fittings and [Store Card layouts](WORKSHOP.md#copy-tray-settings-with-a-store-card)
  belong to the selected half. **Split pair** keeps each half's stock.
- **Barrels** work under a solid roof. **Turn** changes the orientation. Choose oak or cedar
  and an inset or flat head. Divided barrels and item drawers have one to four independent fronts.
  Aim at a front or select it in the screen. Its lock, sample icon, count and fill display are independent.
- **Travel Trunks** open in the hand with **Primary**. Right-click another carried trunk
  to switch views. To stash supplies from **All packs**, select the supplies, then the trunk.
  Place a trunk to use its ports and break it to carry the contents away.
- For other stores, split any pair, unlink the store, hold tape and choose **Pack up**.
  The Reinforced Tape recipe yields four seals. Breaking a plain, unconfigured store can
  drop up to 27 stacks separately. A larger or customised store keeps its contents together.
  If the contents cannot be read safely, keep the recovery item and back up the worlds,
  players and plugin data together before restoring the missing definitions.
- To [upgrade a packed store or fit a carried pack](REFITTING.md), hold the kit or fitting
  and press **Primary**. Select the destination in your belt or pockets and review the cost.
  At a placed store **Secondary** previews a kit upgrade or installs a compatible fitting immediately.

### Use the drawer front

Stand in front of the store. Aim at a compartment and press **Use** with an empty hand to open
that part of the menu. This also works on a divided Fluid Drawer. You can
still select the compartment on screen.

In Adventure mode you can move items directly on an item drawer, press or
limited barrel within six blocks, including [floor and ceiling faces](WORKSHOP.md#using-a-drawer-face).
Hit the front empty-handed for one item or crouch and hit for a stack.
Use the wood with an ordinary stack to start or top up a front. Repeat
within 300 ms to store matching supplies from pockets and hotbar.
**Crouch + Use** puts in or takes a stack, or one item at the pull.
Locks, claims and available space still apply. Surplus stays in your hand.

Use the menu for tools, shared stores and Echo channels.
The shortcut cannot move liquids. Check **Controls** for the count and fill
settings. A locked empty compartment can still show its sample and zero.
The fill bar has eight segments. Only a full compartment lights the last one.

The small labels on the block are display models. They cannot be picked up.
Keep the front clear and look at it from within twelve blocks. Very large
walls draw the nearest and most directly viewed panels first. A claim can
hide labels for everyone watching. The menu still checks individual access.

### Convert a small chest

Close a small Hytale furniture chest and press **Secondary** on it with a Field Kit
or a higher tier kit. Choose **Chest** or **Barrel**, check the old slots and the new
capacity, then select **Confirm conversion**. The kit sets the new tier. One kit
converts the chest in place and keeps its facing, empty gaps and exact item data.

Only plain, single-block furniture chests with up to 27 slots qualify. Remove portable
storage first. If another player changes the stock, reopen the preview. A container with
extra components, unopened loot or an active viewer cannot be converted. For a compatible
third-party inventory, use a Return Tag to transfer stock without replacing the block.
See the [additional eligible chests](WORKSHOP.md#converting-a-native-chest) for the Christmas, Dungeon and Goblin variants.

### Save personal settings

Open **Settings** on an item store or controller. Name your preset, choose the sort order
and where to take items first. Enable **Remember search** or **Remember open tab** to
return to the same search or to Controls or Transfers. The sort preference takes effect
when you press **Sort**. Sorting changes the physical tray for everyone.

- **Use here** saves a personal override for this store. **Use defaults** removes it.
  A packed store gets a new identity when placed again.
- **Set my default** applies wherever you have no override. Each player has room for 64
  store records. Older search and tab history makes way for explicit overrides first.
  If all 64 slots hold overrides, **Use here** offers to reuse the oldest one. Check
  its preset name and choose **Replace oldest** to confirm, or go back to keep it.
- Hold a **Store Card** and select **Write card**. Replacing an existing preset takes a
  second click. Another player can **Read card** to preview it, then choose **Use here**
  or **Set my default**. Your typed search, inventory, store identity and permissions stay private.
- **Save slots** and **Import slots** copy a [tray layout](WORKSHOP.md#copy-tray-settings-with-a-store-card)
  separately on the same card. Check the destination before confirming. This replaces
  reservations, samples, sort exclusions and display position without moving any items.

### Decorate a store

Hold a **Finishing Brush** and use a **Finishing Bench**. Pick **Body** and **Trim**
separately, then **Save to brush** for free. Each surface has nine choices including the
original material. For example, choose **Body**, **Mix dyes**, **Indigo** and **Saffron**
to make Fern, then select **Trim** and **Blackwood**. You can also pick Fern directly.

Press **Secondary** on a store with the saved brush. A joined chest includes both halves.
At a controller, choose between **Linked stores** and **Controller only**. Check the target,
number of changed surfaces and supplies before selecting **Apply finish**. Use **Refresh**
if the workshop changes. Only changed surfaces cost materials from your hotbar and inventory.

| Choice | Cost per changed surface |
| --- | --- |
| Original | One fibre. **Wash both** selects Original for both surfaces at the bench. |
| Lightwood or Blackwood | One matching plank |
| Madder, Saffron or Indigo | One common red, yellow or blue flower respectively |
| Amber, Fern or Heather | Red and yellow, blue and yellow or red and blue common flowers respectively |

### Store liquids

Stack up to five matching cisterns vertically. A column fills from the bottom and drains from the top.
Use [Upgrade bank](COLUMNS.md#upgrade-a-working-cistern) with one higher-tier kit per section.
The column shares its Stack, Pump, Experience Pump and Disposal fittings.
Breaking a section returns the liquid in that section. Placing it back joins compatible neighbours.
Different liquids stay separate. Fluid Drawers divide 32,000 mB evenly across one, two or four cells.
In Adventure mode, **Use** a cistern with a supported container to exchange one measure.
Use **Crouch + Use** to choose **Pour** or **Fill** manually. Select a cell first on a Fluid Drawer.
Lock a filled drawer to remember the liquid after draining it.

Hold packing tape and open the vessel. **Pack column** spends one tape per section.
**Pack drawer** uses one for the entire drawer. Use **Secondary** with the resulting
[Column Case](COLUMNS.md) on a solid support, check the preview and press **Deploy**.
Reconnect the new placements after the move. The case keeps the order, contents, names,
finishes and port settings. A Linking Tool lets you configure the six world faces.

### Fit and configure a module

Open **Fittings** on a pack, chest, barrel or placed Travel Trunk. Each chest half has its own sockets. Click a fitting in your inventory to install it on a store. You can also use Secondary with the fitting on a suitable store or placed pack. On the pack's normal Move screen, click a fitting to install it or an occupied socket to remove it. On the store's Fittings screen, right-click an occupied socket to remove it.

Select a socket to pause, enable or move its fitting. Paused fittings keep their settings and occupy their socket. An Input Filter checks incoming items. An Output Filter checks automation and supply transfers. Select an item to copy a sample without consuming it. Click the sample to clear it. **Restore default filter** clears the list and restores the fitting's usual behaviour.

Ordinary filters take nine samples. Advanced filters take sixteen. Refill takes six or twelve, Tool Selector eight and Consumable four or eight. A ninth sample from an older eight-slot fitting still works until cleared. Cycle through default, exact stack, item type and existing stock. Advanced filters can also compare category, source mod, item data, wear or shared tags. An empty allow list blocks everything and an empty deny list permits everything. A default Pickup uses matching stock or a pack's packing list. A Magnet looks up to four blocks away, or eight with the advanced fitting.

Rename a pack in **Fittings**. Empty the name to restore the tier name. A Nesting fitting allows a single level of inner packs. In Move, click a pack to insert it, right-click its cargo slot to open it and choose **Outer pack** to return. Nesting sets the order of [automatic work and cargo sharing](PERSONAL.md#pick-up-supplies). Remove the inner packs before pausing or removing Nesting. Protect an inner slot to keep its pack out of automatic work.

A Protection fitting prevents ordinary damage and breaking while placed. Use **Lift** to recover the pack. A dropped fitted pack receives invulnerability and loses its despawn timer. This does not change the world's death rules.

### Compact a tray

A **Compactor** turns four Fibre into one Fibre Bale. **Advanced Compactor**
also packs nine copper, iron or gold bars into a bundle and nine bundles into
a crate. The material keeps its remainder. **Unpack one** reverses one step
when the output fits. These are separate items in the tray. A compacting
drawer instead stores one balance that can be withdrawn in multiple forms.

In **Compaction settings**, choose hand deposits, automated intake or
**Manual only**. **Compact now** processes matching stock already in the
tray. Protected, fixed and remembered slots are excluded. Custom item data
stays on the original item. Under **Common filters** select the ingredients.

The advanced press also offers **Allow 4 bales to felt**. This is an
irreversible recipe. It starts off. Enabling it allows four Fibre Bales to
become one Pressed Felt, a component used to make a Compactor.
Packing-list transfers bypass both processing and disposal. Restocking nine
bars leaves nine usable bars in the pack even if its Compactor is on.

### Link slots with Compression

A **Compression** fitting in a chest, regular barrel or Travel Trunk links
two or three consecutive slots. A single balance pays for every form.
Remove any Compactor first. The two fittings process stock differently
and cannot share a tray.

1. Place a copper bar in an unreserved slot. Leave the next two slots
   empty or fill them with plain copper bars, bundles or crates. Clear
   remembered items, sort exclusions and displays from those slots.
2. In **Fittings**, select Compression and click the first cargo slot.
   The marked slots now show how much of each form you could withdraw.
   A slot with no complete unit shows a sample with a tooltip.
3. Return to the inventory. From 100 bars, take a crate, a bundle and
   one loose bar. That leaves nine bars, enough for one bundle.
4. Empty the group, then click any of its slots in Compression settings
   to release it. Release all groups before removing the fitting.

For a limited barrel, start at a stocked front with at least one following
front. In **Fittings** select Compression and click a stocked slot. Each
price takes one entire front. A two-front Copper run offers bars and bundles.
A third front adds crates. Existing stacks must all belong to the chain,
and each type lock must agree with the form on that front. A fourth front
can still hold a separate material. Upgrading the barrel keeps its balance
and the same front numbers.

Fibre and its bale use two slots at four to one. Copper, iron and gold
use three at nine to one per step. You can link different materials on
the same tray. A group can span pages. The upper limit is the sum of the
normal or fitted stack sizes at their respective prices, capped at
2,147,483,647 base units. An automated catalogue lists the base units once.
Insertion accepts the other forms at the same price. When a partner
recipe disappears or changes, restore its original definition to use
the saved balance again.

### Change the stack limit

Craft each fitting at a Workbench under Tinkering. Choose **Fittings** and
click the new module to install it. Fit up to two per chest half, barrel or
Travel Trunk, three per pack, or as many as there are sockets on a limited
barrel. A paused fitting still takes up a socket. With no room for another
stack fitting, a different one replaces the first and returns it to you.
Each front retains its own stock.

| Host | Multipliers |
| --- | --- |
| Chest, barrel or Travel Trunk | ×2, ×3, ×4, ×8, ×16, ×32 |
| Carried or placed pack | ×1.5, ×2, ×4, ×8, ×16 |
| Both | Extreme, ÷8, ÷16, ÷32 |

Multiply all active factors before rounding down to whole items, with at least one item per slot.
Two ×1.5 fittings and a ×2 fitting give 112 copper from a base of 25. For comparison,
a normal stack of 25 copper becomes 37 at ×1.5 or three at ÷8. Extreme
supports 2,147,483,647 stackable items per slot, with the same maximum
per limited barrel front. Tools and other unique items stay single. The
grid shows the balance. A normal click or pipe takes at most a native
stack and a right-click takes one.

To pause, remove or replace the fitting, first make sure every slot fits
its new limit. If there is too much in any slot the edit is refused. Try
moving the excess to a different tray. Lifting a pack, packing a barrel
or upgrading the host preserves its full balance.

### Issue a private supply

![Creative Supply](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Creative_Supply.png)
![Infinite Supply](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Infinite_Supply.png)

Neither fitting has a crafting recipe. Issue the item on a test server only
when its players are meant to have an unlimited source.

| Fitting | Who can use it |
| --- | --- |
| `Stowage_Creative_Supply` | A Creative operator with root permission and `stowage.supply.creative` access |
| `Stowage_Infinite_Supply` | An Adventure player with `stowage.supply.survival` access and the issued fitting |

1. Fit one variant in an outer pack or compatible store. The two share a socket
   role. They cannot be stacked or installed in a nested pack.
2. In **Fittings**, select it and click a plain, stackable item in cargo. One
   physical item becomes the seed. Protected slots, special data, equipment,
   containers and fittings are excluded.
3. **Take one** or **Take stack** delivers copies directly to your inventory.
   The fitting checks the active player again on every request. A changed
   permission, blocked claim or stale screen can prevent delivery.
4. **Return seed to cargo** releases the original once. Make room and check
   the input filter first. Remove the fitting after returning its seed.

A broken fitted store packs the original seed with the fitting. A Creative
operator can explicitly [enable machine copies](WORKSHOP.md#machine-copies)
at a placed pack or store. Paid orders, Return Tags and catalogues still
see only the ordinary stock. The Adventure fitting stays manual and its
recipe remains disabled pending an economy review.

A server can give `stowage.supply.survival` to one player or to a group.
A group grant applies only to its members. Removing the grant takes effect
on an open screen too. A claim denial still wins. The
[permission trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageSupplyTests.java)
checks grant, withdrawal and restart with test accounts.

### Listen to a Field Reel

![Reel Player](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Reel_Player.png)
![Advanced Reel Player](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Advanced_Reel_Player.png)
![Rain on Canvas](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Field_Reel_Rain.png)
![Hearth Embers](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Field_Reel_Hearth.png)
![Pebble Shore](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Field_Reel_Shore.png)

1. Craft a Reel Player and a reel in the Workbench's Tinkering category.
   Choose rain falling on canvas, embers in a hearth or waves on pebbles.
2. Install it in an outer pack or a store with a free fitting slot. Put the reel in
   unprotected cargo. In **Fittings**, choose the player and click the cargo reel.
   The basic player takes one reel. The advanced player takes up to twelve.
3. Click a loaded reel to choose a starting point. **Play** changes to **Pause**,
   then **Resume**. Stop playback, restart the track or change repeat between
   off, all and one. The advanced player adds skip and shuffle.
4. Right-click a loaded reel to return it to cargo. Leave a free slot and check
   your input filter. Empty the player before removing it.

Only the listener hears the effects. Each sound lasts about 0.6 seconds and a
sound already sent can finish after you press Stop. Walking more than ten blocks
from a placed host, losing access or disconnecting ends the session. The server
saves the reels, start slot, repeat and shuffle. After a restart press Play again.
See [optional media registration](../../docs/standard.md#field-reels).

A recording supplied by another mod stops when its registration ends.
If it is replaced, press Play again to start that version. A valid reel
item can still be ejected when its recording is unavailable.

### Food, portable trades and experience

Fit a service and select its socket. The service button opens a preview with
costs and any returned containers. Select **Confirm** to apply the current offer.
Personal automation takes a second opt-in. Food uses missing health on this
game build. Experience exchange requires a compatible provider such as Rootstock.
See [recipes, consent, limits and examples](SERVICES.md).

### Make a batch in storage

Choose **Fittings → Recipes** on a fitted chest, barrel, Travel Trunk or pack.
The Crafting Grid can remember an ingredient choice, find missing materials
and add them to a pack's list. The Stonecutter makes one batch at a time.
Furnaces, Smokers and Blast Furnaces can run once or repeat on automatic
fittings. Check the input cell when two recipes have the same product. The
ore, dust and crushed forms of silver can have different fuel costs.

See [recipes, returns and restart behaviour](PROCESSING.md).

### Camp and creature care

Open **Field kit** in the outer pack to manage a deployed Bedroll, carry
a creature, inspect the weight of your packs or save a list and its
protected slots. See [the field kit](WILDS.md) for eligible creatures,
space, permissions, recovery and the two ways to find a stocked pack.

### Review a disposal rule

Fit **Disposal** or **Advanced Disposal**. Both start disarmed. Copy a
stackable sample to the allow list. A deny list, a default or existing-stock
rule, a filled bucket, gear or portable storage cannot be armed. Choose
**Deletion settings**. Choose **Manual** for hand deposits, **Collector** for
Pickup and Magnet, or **Ports** for automation. You can combine sources.
**Overflow only** keeps what fits. **Discard all matches** destroys the selected
incoming items even if the tray has room and switches **Ports** off. Selecting
**Ports** always switches back to **Overflow only**.

Choose **Review rule** to see the comparison, source and samples. Choose the
separate **Confirm deletion** button to arm it. A second click on the review
button cancels. Changing a filter, changing a source or installing the fitting
elsewhere disarms it. Stock already in the tray stays put. A direct manual
deposit reports the amounts discarded and stored. Bulk menu commands and the
Return Tag do not enable Stowage disposal. A reviewed **Ports** rule also
applies to placed packs and controller inputs. An existing approval for
manual deposits or collectors never enables a pipe. See the [drawer controls](WORKSHOP.md#utility-sockets)
for item and liquid drawer overflow.

### Move supplies on a timer

Fit a **Hopper** in an ordinary store. It starts by pulling one item from above
and pushing one down every 30 ticks. In **Transfer settings**, cycle the world
face and choose **Off**, **Pull in** or **Push out**. The basic model uses top
and bottom, batches of one or four, and intervals of 30 or 100 ticks. The
advanced model adds four horizontal faces, 16 or 64 items and a 10-tick setting.
Each pulse attempts one outgoing batch before one incoming batch.

A **Pump** starts with its sides closed. In a pack, fit a Reservoir too.
Use [Transfer settings → Hand and world](PERSONAL.md#pump-a-bucket-or-a-source) for buckets and liquid sources.
A freshly installed Advanced Pump drains held containers by default. Both grades start with world transfers off.
Choose an intake to fill it or an outlet to drain it. In a chest, barrel or
placed Travel Trunk, set an intake and a different outlet between two tanks.
The store relays the liquid directly. Use 250 or 500 mB per pulse. An advanced
pump adds 1,000 and 4,000 mB and the 10-tick interval.

Advanced models accept a sample on each selected face. Click an item for a
hopper or a filled container for a pump. **Common filters** still apply on
every side. The store's port settings and claims can also refuse a transfer.
**Close all sides** keeps the samples. On a pack, use **Stop all pumping** to turn off hands, sources and faces together.

See [drawer fittings and tray controls](WORKSHOP.md) for the separate bulk storage options.

## First trip ingredients

| ID | Ingredients | Use |
| --- | --- | --- |
| `Stowage_Field_Chest` | 8 planks, 2 fibre | General storage |
| `Stowage_Drawer` | 6 planks, 1 copper bar | 32 stacks of one exact variant |
| `Stowage_Store_Controller` | 4 planks, 2 iron bars, 2 copper bars | Connect six touching stores or opt into wider links |
| `Stowage_Field_Pack` | 4 light leather, 6 fibre | 27 slots, one fitting |
| `Stowage_Iron_Kit` | 4 iron bars, 2 light leather | Upgrade an open Field Pack |
| `Stowage_Iron_Pack` | Apply the Iron Kit | 54 slots, two distinct fittings |
| `Stowage_Pickup` | 2 iron bars, 2 fibre | Collect matching additions |
| `Stowage_Deposit` | 1 copper bar, 1 light leather | Stow surplus |
| `Stowage_Restock` | 1 iron bar, 1 light leather | Refill supplies on the list |
| `Stowage_Return_Tag` | 2 copper bars, 1 fibre | Bind locally and preview transfers |

## A stock alarm with Glyph

Use a Link Port and a Display to show when a controller holds fewer than ten
copper bars. The [stock alarm guide](GLYPH.md) includes a complete Lua example,
paged variant counts, ordinary transfers and operator controls.

## Other inventories

Hold the Return Tag and use **Secondary** on a compatible inventory. Click one pack stack
to preview Deposit into matching stock, or one list entry to preview Restock from the
available output. Confirm once per stack. The tag keeps its controller binding.
The face must permit access and the provider must identify its backing inventory.
Redirects and unidentifiable placements are excluded. A short deposit returns the difference
to the pack. If an inventory changes during a transfer, check ordinary storage and the ground nearby.

For integrations, resolve a fresh [Infinite item port](../../docs/standard.md#moving-items) with
`ItemLookup.find` on the world thread. Use the actual face, preview batches with `canInsertAll`
and check `previewInsertFrom` for overlapping stores. Respect the actual amount accepted.
Use `outputsOnly()` when collecting products. Carried packs expose no automation port.

For liquids, `FluidLookup.findAll` exposes the individual drawer cells. Single-port access
starts at cell one on south, up or down, two on east, three on north and four on west,
wrapping for smaller drawers. Use `FluidLookup.identity` to count a cistern column once.
Resolve a fresh port after a split, a join, a permission change or a block replacement.

[StockView](src/main/java/com/hytaleinfinite/stowage/StockView.java) gives a read-only snapshot
for a player UUID or an unattended caller. Merge overlapping routes by world and member UUID,
then by exact variant. Recheck access and revisions before use. A snapshot cannot reserve stock.
With the API and Kinetic builds from this branch, a Stock Link can see a drawer directly
and through a multi-store controller without counting it twice. The ledger queries
`ItemPort.stockSources()` and withdraws each allocation through the original route.
On older builds, connect either the controller or its members to avoid counting stock twice.
Lattice is optional. An [integrated development branch](../../docs/stowage/compatibility.md#digital-storage-trials) tests real buses, priority, canonical stock, shared tanks and a crafting order paid by a locked drawer and a cell. Larger networks and competing requests remain under test.

## Verification

Use JDK 25 at the repository root. Run `python tools/art/stowage.py` with Pillow and NumPy
to regenerate the original models, textures, inventory icons, screen, recipes and English text.
The last three commands require matching game and server assets.

```sh
./gradlew :stowage:build
./gradlew checkItemVisuals checkUiAtlas checkUiTranslations checkParticles
python tools/art/stowage_catalogue.py --check
./gradlew checkMods
./gradlew selfTest -PkineticTest=stowage
./gradlew selfTest -PkineticTest=stowageFamily
```

The build includes [offline inventory checks](src/inventoryChecks/java/com/hytaleinfinite/stowage/InventoryChecks.java).
Both [server trials](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageTests.java)
use two simulated players and reopen the saved workshop. The family trial also runs a Glyph Rover,
a Circuitry Item Pipe, overlapping Kinetic Stock Links and partner item checks.
See the [development notes](../../docs/stowage/development.md)
for the Windows Field Pack results and [preview menu checks](PLAYTEST.txt).
Additional client and multiplayer trials remain on the [roadmap](../../docs/roadmap.md).
