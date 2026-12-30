# Personal packs in Stowage

These controls are for the Hytale 0.8.3 development build. [The first trip](README.md#first-trip-home) covers the Workbench, lifting and the Return Tag. [Field kit](WILDS.md) covers camping, carrying animals, personal templates and recovery.

## Wear and select a pack

Equip a pack in the chest armour slot. A breastplate or a Circuitry Utility Pack uses that same slot. Move the existing item somewhere safe first. **I** opens the pack in your hand, then the one you wear, then the first pack in your hotbar or pockets. **Secondary** opens a held pack. **L** pauses or resumes the first fitting when it can safely change state. Rebind these keys and **Y** in Controls. **Toggle Fitting 2** through **Toggle Fitting 7** start unbound. Each affects only its own socket in the active pack.

In a carried pack's Move view, right-click a pack in your belt or pockets to open it. To keep several bags in view, choose **All packs**.

1. Click another pack or **Choose worn pack** to preview its cargo on the left. Use the page arrows to inspect later slots.
2. Click a supply in your belt or pockets to select the stack, or right-click for one. Click the destination pack or choose **Stash in the pack on display**. Only the quantity that fits leaves your inventory. A changed supply cancels the transfer.
3. Choose **Clear selection** to cancel or **Open displayed pack** to return to normal editing. Equipment, kits, fittings and sealed cargo cannot be quick-stashed. Use a linked pack in hand.

| Tier | Cargo slots before fittings | Sockets |
| --- | ---: | ---: |
| Field | 27 | 1 |
| Copper | 45 | 1 |
| Iron | 54 | 2 |
| Gold | 81 | 3 |
| Cobalt | 108 | 5 |
| Adamantite | 120 | 7 |

In **Move**, click a higher kit in your inventory to upgrade a loaded, worn pack. In **Fittings**, enter a name and save it. Cycle **Body** and **Trim** independently. Check the cost before pressing **Apply**. Select Original for both to **Wash** the pack. The name, preview, cargo and identity stay with it.

Each changed surface costs one common flower for red, yellow or blue. Orange, green and violet each use the two corresponding primaries. Returning a surface to Original costs one Fibre. A blue body with red trim costs one blue and one red flower on a natural pack. Change only the trim to green and you pay one blue and one yellow flower. Matching colours cost nothing.

For example, `Stowage_Cobalt_Blue_Pack` uses the Cobalt model and blue texture. All tiers use `Stowage_<tier>_Pack` for natural canvas and `Stowage_<tier>_<colour>_Pack` for dyes. A coloured trim uses a native state of this same item. Seven body colours and seven trim choices on six tiers give 294 appearances. Colour changes do not grant space.

## Choose tools and plan a return

With a **Tool Selector**, aim at a block or creature within six blocks and press **Y**. Choose an empty hotbar slot or hold a tool or weapon the pack can accept. Ordinary supplies stay in your hand. A block uses effective gathering power. A creature uses the first eligible weapon in cargo order. An already suitable weapon stays equipped if it passes the selector rule. The advanced selector can therefore swap out a different weapon when you specify an exact sample. To pick one yourself, open **Fittings**, select the selector and right-click the tool in cargo.

- **Deposit** sends surplus to matching stores, starting with locked drawers. Space in an unfamiliar chest alone does not make it a match. **Restock** collects a shortfall against the packing list. Use **Both**, review the figures and confirm. A full destination can still supply items in the opposite direction.
- **Refill** tops up stacks already on the hotbar. A packing-list target caps each stack. Unlisted stacks can grow to their normal limit. Repeating the action with no shortfall costs nothing.
- A fitting's rules work together with the applicable **Input Filter** or **Output Filter**. An output rule can keep stone in your pack even when Deposit and Refill both allow it. A protected cargo slot is skipped.
- Click a fitting in **Move** to install it. In **Fittings**, select the occupied socket to configure, pause or change its position. Basic and advanced grades of a role share one installation limit. Remove a pack fitting by clicking its installed socket back in **Move**. Empty active units and resolve any outstanding job, deployment or occupant first.

## Pick up supplies

Move drawer capacity and utility fittings by hand. Pickup, Magnet, Refill
and Return Tags leave them alone. They still stack in manual storage.
An older packing list can show a fitting. Right-click it to remove the
request without spending the fitting. An old disposal rule that names
one of these fittings is disarmed when loaded.

A carried **Pickup** can take newly added supplies from ordinary storage when no custom page is open. A moved or replaced source cancels pending work. Direct hotbar additions and equipment are excluded. When there is no ordinary space for a matching drop, a pack can also collect it at contact range. Automatic collectors check the held pack, worn pack, remaining hotbar packs and pocket packs in that order. A pack opened for editing stays open after its own magnet collects a drop.

Fit **Nesting** in the outer pack, insert the child with a deliberate click, then right-click its slot to edit it. **Outer pack** returns to the parent. Select **Child packs first** or **Parent pack first** in Nesting. Only one nested level is supported.

Child fittings can collect, refill, select tools and continue authorised work orders. The parent can also put collected supplies in child cargo and draw from it for Refill. An installed child Pickup keeps its own rule. The outer input and output filters apply when supplies cross the boundary. Protect the slot holding a child to exclude the entire bag from automatic work. The [server settings](SERVER.md) let a host switch child fittings and cargo sharing off independently.

A placed pack with Pickup can collect a matching drop at contact range, up to 1.25 blocks from its centre. A **Magnet** reaches four blocks and the advanced version eight. Magnets work while carried or placed. A fresh drop must finish its pickup delay. Access to the source and to a placed host is checked. Each collector tries one successful stack per ten-tick pulse.

Carrying limits and movement penalties are off by default. Servers can [enable either setting](SERVER.md#carrying-packs). A reduced limit never evicts existing packs. Unaccepted drops stay in the world with their usual expiry rules.

## Charge a tool or move liquid

Fit a **Reservoir** or **Energy Cell**. Each takes the last nine cargo slots, so clear and unprotect them first. A selected service slot must also fit in the remaining cargo space.

1. Open **Fittings** and choose the unit. Left-click a **single** compatible tool or container in your hotbar, pockets or cargo. A successful operation changes that item in its own slot. A manual click is a deliberate transfer. It can still work when automated flow is off.
2. Right-click an unprotected cargo slot to choose it for automatic service. Toggle the service button to **Automatic**. The two units can have different slots. Each new installation starts on slot one in manual mode.
3. For automatic bucket service, choose **Input** to empty a filled container into the reservoir or **Output** to fill it. Both and Off leave automatic container service idle. For a cell, Off suspends automatic charging. The item provider can accept less energy than the cell offers.
4. Automatic service tries the fitted units in socket order, completing at most one operation per ten-tick pulse. A protected slot, a stacked item, a blocked output or an unacceptable replacement prevents that operation. Move a busy socket later to give another unit priority.
5. To pump through a port, place the pack, choose the reservoir face and flow, then open **Pump** and enable the adjacent face in **Transfer settings**. For a cistern above the pack, choose the top face and **Pull in**. All neighbour faces start closed. A denied or disconnected neighbour supplies nothing. Lifting the pack invalidates its old world ports.

### Pump a bucket or a source

Fit a Reservoir and a Pump. Select the Pump in **Fittings**, then choose **Transfer settings → Hand and world**. The two switches are independent. The reservoir must allow the direction of flow and the common liquid filter still applies.

- **Drain hand** empties a held container into the pack. **Fill hand** does the reverse. Carry the pack or crouch and aim at a placed pack from within three blocks. The pump checks every three ticks. Move a returned container out of your hand before offering it again.
- A freshly fitted **Advanced Pump** starts on Drain hand. A basic Pump starts with hand transfers off. Older saves without these options start with both off. Removing and reinstalling a configured pump keeps the selected modes.
- **Take sources** draws one complete 1,000 mB measure from a loaded source every twenty ticks. Choose a radius of one to four blocks. Finite sources disappear. Renewable water can supply repeated measures. Flowing liquid stays put.
- **Pour nearby** spends 1,000 mB to make one source in an empty adjacent cell beside or below you or the placed pack. **World off** is the default. Check nearby builds and protection rules before enabling either world mode.
- **Stop all pumping** switches off hand and world transfers and closes neighbour faces. Automatic reservoir service for an internal slot is a separate setting.

In a strict 0.8.3 trial, a callback replaced the bucket before payment, leaving the replacement untouched. The same pack then drained and filled one bucket, respected denied source removal and placement, and drew the one permitted source back. The player kept a full bucket. After a restart the placed pack still held exactly 1,000 mB.

| Fitting | Capacity | Limit |
| --- | ---: | --- |
| `Stowage_Reservoir` | 8,000 mB | One liquid at a time |
| `Stowage_Advanced_Reservoir` | 32,000 mB | One liquid at a time |
| `Stowage_Energy_Cell` | 100,000 E | 1,024 E per transfer |
| `Stowage_Advanced_Energy_Cell` | 500,000 E | 4,096 E per transfer |

Read the active Reservoir in cyan on the left and the active Energy Cell in amber on the right of the cargo grid. Each gauge gives an exact amount. The first of ten marks lights even for a trace. The last lights only when full. On a placed pack the readings update while a pipe or cable transfers liquid or energy. An automated cargo change still closes the page to prevent an old click moving a different stack.

A placed pack displays a small model of each installed unit on its pockets. These badges cannot be collected and show the type of fitting. Check the gauges or the item preview for balances. Changing the face or flow retires the previous connection, even if you later return to the same settings. A machine must look up the port again. Empty a unit before pausing or removing it. The server verifies a provider's replacement item and credited energy before spending charge. If an add-on refuses the item, throws during service or reports the wrong amount, the cell and tool stay unchanged. Other packs can still charge. See the [independent equipment trial](INTEROP.md#charge-an-item-from-another-mod).

## Protection and interruptions

**Protection** (`Stowage_Protection`) guards the physical pack. A dropped pack with this fitting active rejects incoming native damage events and sheds its despawn timer, including a timer attached later or after loading. An occupied creature carrier also guards a loose pack. A guarded placed pack refuses block damage and ordinary breaking. Use **Lift**. Removing Protection restores ordinary behaviour unless a separate safeguard still applies. A slot guard only protects the contents of that slot against automatic transfers.

The server's dropped items have no ordinary living health pool. A permitted Fire damage event alone does not imply that a plain pack burns up. Placement tests also put fire in the pack's cell. World death rules still apply. Forced entity deletion, void loss, administrative block replacement and independent save rollbacks remain outside these guarantees.

If a creature transfer is interrupted, preserve the receipt and the coordinated world, player and carrier backups. A failed capture attempts to restore the original holder. Once the original has returned, replaying its receipt cannot produce another creature. An operator with `stowage.wilds.recover` can confirm the original live creature using **Field kit → Rescue animal** twice. See [backup and recovery](WILDS.md#backups-and-failure-handling) for locked claims and unavailable records.

## What the server checks

The inventory suite checks slot limits, stale permissions and interrupted exchanges. If a source slot is taken mid-transfer, it checks that only the original empty bucket or the paid full one is recovered.

The dedicated server trials use simulated input packets, live equipment, native item entities, NPCs, block interactions and two boots of the same disposable save. They do not inspect a physical client's rendering, camera, key layout, animations or latency.

| Trial | What it exercises |
| --- | --- |
| `TrailCanvas` | All 42 chest-slot definitions, expected model and texture paths, then a named pack holding eleven copper bars through six dyes, washing and all five upgrades while worn. |
| `TrailTrip` | Five simultaneous fitting rules. A full matching chest supplies seven copper bars. Freeing seven iron spaces admits exactly seven. Two refill clicks together move five copper bars onto a stack of two. |
| `TrailGear` | Simultaneous arrivals, external speed multipliers of 1.25 and 1.5, an occupied chest slot, a live Chicken target and a filtered sword in hotbar slot seven. Two additions of two and four bars take a child from two to eight while leaving three in pockets. Vetoed placement, retry and lift retain one original. A denied ranged pickup stays loose, a six-block advanced magnet succeeds and a placed contact collector rejects a different item. |
| `TrailJourney` | A listener moves the pack during native unload and load of a Pig. Capture rolls back, retry succeeds, a player disconnects inside another pack's child and reconnects with both original packs and thirteen copper bars. The release leaves one live UUID. Replay and unauthorised recovery fail before permitted retirement. |
| `TrailTests` | Native Physical and Fire damage, live fire fluid, forced expiry, block damage and break, fitting removal and one ordinary break drop. A protected drop with seven bars and a placed pack with nine remain after restart. |
| `TrailService` | Direct bucket exchange, chosen service slots and a blocked then permitted pump. Two buckets and three 250 mB transfers leave 2,750 mB on reload. With Circuitry, a drill takes 512 E directly and a second takes three automatic transfers of 512 E. Alone, Stowage retains the original 2,048 E. |
| `WildsTests` and `ServiceTests` | Native sleep, occupancy and disconnect, death with a loaded nested pack, and anvil donor selection with a second eligible sword earlier in cargo. |

### Stash and scout surveys

`TrailFinds` creates two fresh void worlds and feeds real zone loot spawners and Trork Unarmed NPCs fixed, unselected locations and UUIDs. It checks every result against the production decision, applies lethal damage to the equipped scouts, accounts for the original worn drops and verifies the chests and collected items on the next boot.

| Roll seed | Packs in 128 generated chests | Equipped scouts among 256 | Original drops collected |
| ---: | ---: | ---: | ---: |
| 20261230 | 2 | 5 | 5 |
| 20261231 | 2 | 4 | 4 |

These are repeatable sample results. Eligible loot rolls have a one-in-32 chance and eligible scouts occupy one of 128 low UUID hash values. The inventory checks also exercise 131,072 seeded loot decisions and all 128 hash values. These fixtures do not measure natural terrain or creature populations.

### Natural terrain

The [terrain survey](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageSurvey.java)
uses Hytale's Default generator with native block spawners. Each run starts with a
fresh seed and selects the same size square around the server's spawn point
before observing any loot. It visits 32 × 32 chunk columns from y=0 to 319.
It never places containers or adds items.

| Hytale 0.8.3 seed | Native containers | Eligible stashes with room | Field Packs | Checks before and after restart |
| --- | ---: | ---: | ---: | ---: |
| 1798597021323 | 360 | 328 | 10 | 1,768 and 1,297 |
| 1798597129259 | 349 | 295 | 12 | 1,750 and 1,258 |

Each find held three Fibre. The survey reopened the same positions after
restart and compared slot numbers, item types, quantities and pack UUIDs.
The observed counts are samples. A one-in-32 roll applies to eligible
locations, so the number of packs per biome or play session will vary.
Automatic NPC spawning was off in these runs.

Run this from the repository root with a matching Hytale installation.
Omit the final option for a fresh seed. The server chooses a spawn point
for a test player, so use the logged column coordinates when comparing runs.

```powershell
.\gradlew.bat selfTest -PkineticTest=stowageSurvey -PstowageSeed=1798597021323
```
