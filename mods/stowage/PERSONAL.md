# Personal packs in Stowage

These controls are for the Hytale 0.8.3 development build. [The first trip](README.md#first-trip-home) covers the Workbench, lifting and the Return Tag. [Field kit](WILDS.md) covers camping, carrying animals, personal templates and recovery.

## Wear and select a pack

Equip a pack in the chest armour slot. A breastplate or a Circuitry Utility Pack uses that same slot. Move the existing item somewhere safe first. **P** opens the pack in your hand, then the one you wear, then the first pack in your hotbar or pockets. **Secondary** opens a held pack. **O** pauses or resumes the first fitting when it can safely change state. All three keyboard actions, including **Y** below, can be rebound.

| Tier | Cargo slots before fittings | Sockets |
| --- | ---: | ---: |
| Field | 27 | 1 |
| Copper | 45 | 1 |
| Iron | 54 | 2 |
| Gold | 81 | 3 |
| Cobalt | 108 | 5 |
| Adamantite | 120 | 7 |

In **Move**, click a higher kit in your inventory to upgrade a loaded, worn pack. In **Fittings**, enter a name, save it and cycle **Canvas** to choose a colour. **Dye** spends one common flower for red, yellow or blue. Orange, green and violet each use the two corresponding primaries. **Wash** on Original costs one Fibre. Applying the current colour costs nothing. The name, preview, cargo and identity stay with the pack.

For example, `Stowage_Cobalt_Blue_Pack` uses the Cobalt model and blue texture. All tiers use `Stowage_<tier>_Pack` for natural canvas and `Stowage_<tier>_<colour>_Pack` for dyes. Colour changes do not grant space.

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

A carried **Pickup** acts after an ordinary storage addition while no custom page is open. It can take the new quantity from two consecutive additions to a stack without sweeping the amount already there. A moved or replaced source cancels pending work. Direct hotbar additions and equipment are excluded.

Fit **Nesting** in the outer pack, insert the child with a deliberate click, then right-click its slot to edit it. **Outer pack** returns to the parent. Select Nesting in **Fittings** to give the child first choice. Each participating pack needs its own Pickup rule and obeys its filters. Protection on the child slot stops automatic access. Only one nested level is supported.

A placed pack with Pickup can collect a matching drop at contact range, up to 1.25 blocks from its centre. A **Magnet** reaches four blocks and the advanced version eight. Magnets work while carried or placed. A fresh drop must finish its pickup delay. Access to the source and to a placed host is checked. Each collector tries one successful stack per ten-tick pulse.

The four-pack limit counts the worn pack and the children of carried packs. Interactive pickup, walking over drops, lifting and operator recovery all check this limit. Two drops reaching the last free place together can occupy it only once. A deferred drop stays in the world with its own normal expiry rules. If a full player is standing next to you, ask them to move clear. The game can offer the same drop to several players and Stowage waits until all possible recipients have room. Other mods, commands or inventory transfers can still put you over the limit. Ground speed then follows the [load rules](WILDS.md).

## Charge a tool or move liquid

Fit a **Reservoir** or **Energy Cell**. Each takes the last nine cargo slots, so clear and unprotect them first. A selected service slot must also fit in the remaining cargo space.

1. Open **Fittings** and choose the unit. Left-click a **single** compatible tool or container in your hotbar, pockets or cargo. A successful operation changes that item in its own slot. A manual click is a deliberate transfer. It can still work when automated flow is off.
2. Right-click an unprotected cargo slot to choose it for automatic service. Toggle the service button to **Automatic**. The two units can have different slots. Each new installation starts on slot one in manual mode.
3. For automatic bucket service, choose **Input** to empty a filled container into the reservoir or **Output** to fill it. Both and Off leave automatic container service idle. For a cell, Off suspends automatic charging. The item provider can accept less energy than the cell offers.
4. Automatic service tries the fitted units in socket order, completing at most one operation per ten-tick pulse. A protected slot, a stacked item, a blocked output or an unacceptable replacement prevents that operation. Move a busy socket later to give another unit priority.
5. To pump, place the pack, choose the reservoir face and flow, then open **Pump** and enable the adjacent face in its transfer settings. For a cistern above the pack, choose the top face and **Pull in**. The pump starts closed. A denied or disconnected neighbour supplies nothing. Lifting the pack invalidates its old world ports.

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
