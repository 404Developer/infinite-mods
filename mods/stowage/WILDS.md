# Stowage field kit

These are development features for the Hytale 0.8.3 server. They use the same six pack tiers, sockets and stock as the workshop. Open your held, worn or first carried pack with **P**, or use an already placed pack. Choose **Field kit** at the bottom right of the outer pack.

## Craft and equip

Make one fitting at a Workbench under Tinkering. Click it in your inventory while viewing the pack, or use Secondary on a placed pack. The carrier grades share a socket role.

| Fitting | Recipe | Space |
| --- | --- | --- |
| `Stowage_Bedroll` | Blank Fitting, 2 light leather, 8 fibre | One socket |
| `Stowage_Creature_Carrier` | Blank Fitting, 3 iron bars, 3 light leather | One socket and the last 9 cargo slots |
| `Stowage_Advanced_Creature_Carrier` | Creature Carrier, 4 gold bars, 3 blue crystals | One socket and the last 18 cargo slots |

Clear the required tail slots and their guards before installing a carrier. It must leave at least one usable slot. This cost adds to the space taken by a reservoir or energy cell. Removing an empty carrier restores the slots. Pausing does not release the reservation.

## Camp

1. Place the fitted pack on a flat, dry area. Allow a north–south strip of two blocks beside it, three blocks of headroom and a separate two-block-high exit alongside the head.
2. Open the placed pack, choose **Field kit → Deploy bedroll**, close the page and use the unrolled mat during sleep hours. The server controls sleep, multiplayer time progression, dismount and the exit search. The mat leaves your respawn points alone.
3. Wake or dismount, reopen the pack and choose **Fold bedroll**. You can then lift the pack or remove the fitting.

Deploying uses the actual Bedroll block, paired with the pack by a fresh serial. It checks the ground, fluids, obstructions, occupants, placement events and permissions for both cells. A sleeper prevents folding. A deployed pack cannot be lifted, broken or stripped of its active roll. A disconnected sleeper no longer occupies the mat. Other visitors with access to both the mat and pack may sleep in it. After a normal restart the mat stays deployed and can be used again.

## Carry a creature

Aim at a wild creature within five blocks, open the active carried pack with **P** and choose **Field kit → Catch creature**. Aim at dry, solid ground in the same world and choose **Release**. Keep the destination clear over a 3 × 3 area with three blocks of clearance. Stand outside this space. Carry only one creature per pack.

| Grade | Eligible server roles |
| --- | --- |
| Basic | `Bunny`, `Rabbit`, `Chicken`, `Cow`, `Pig`, `Sheep`, `Goat`, `Mouse`, `Squirrel` |
| Advanced | All basic roles plus `Spider`, `Spider_Cave`, `Scorpion`, `Rat` and `Bear_Grizzly` |

Capture is limited to these roles. Players, bosses, other roles, mounted creatures, passengers, reserved, dying, invulnerable or despawning creatures, known companions, storage inventories and creatures carrying equipment or items are excluded. Unrecognised saved components or data that cannot round-trip through the native holder codec also block capture. A claim can refuse capture or any cell of the release space.

Individual animals vary in size. The whole body must fit inside the release
area with room to spare. A particularly large grizzly can be too big even
for an Advanced Creature Carrier. Leave that animal where it is and look
for a smaller one.

The server unloads the creature and saves its serialisable entity components, including the original UUID. The fitting holds a single-use receipt bound to this pack, keeper and world. Release relocates the creature and its leash point, then loads the holder. Only the keeper or an authorised operator can do this. Copying the shell cannot release a second animal. A blocked release keeps the creature in the carrier.

An occupied carrier cannot be removed, paused, nested inside another pack or bound to a channel. You can still place and lift the whole pack, use the remaining cargo or upgrade it. An occupied dropped pack receives the same despawn and damage protection as a pack with Protection. Player death follows the world's inventory rules.

## Lists, load and recovery

- Click a socket in **Field kit** to pause or enable that fitting. **O** still toggles the first socket. Active bedrolls and occupied carriers stay enabled.
- Select one of four personal templates with the arrows. Enter a name of up to 20 characters, then **Save list + guards**. Confirm to overwrite. **Apply template** takes a second click before replacing the packing list and protected slots. Oversized guards refuse the whole operation. Templates store no spendable items, identities, fittings or creatures.
- The field panel gives the pack UUID, carried count, movement percentage and the creature's role and keeper prefix. Item descriptions and the placed pack inspector also show the current roll and carrier status.
- Carry up to two packs at full speed. Three reduce walking, running, crouching and sprint multipliers to 90%, four to 80%. Stowage refuses lifts, operator recovery, interactive pickup and automatic walk-over pickup above four. When players overlap a drop, step away if one of you is full. The server waits until the drop can safely go to any possible recipient. One level of nested packs counts too. Other inventory systems may still insert more. There is no automatic eviction. Each additional pack reduces ground speed by another ten percentage points, down to 50%. Returning below the threshold restores the latest base multipliers, including changes made while carrying the load.
- **Recover drop** requires `stowage.wilds.recover` and an open pack. The operator must be within five blocks of the loose item, have inventory space and pass local use permissions. It transfers an actual dropped pack to the operator. No past inventory is recreated.
- **Rescue animal** requires the same permission and two clicks on a carried occupied pack. It releases for the keeper subject to the same world and clearance checks, or clears an already retired receipt. If the original is still live in the world, aim at it within five blocks and obtain use permission there. Stowage checks the creature’s UUID and role before retirement. These actions are logged.

## Backups and failure handling

Back up the Stowage plugin data directory, including `Carriers/*.bson`, alongside the world and player saves. Each animal UUID has one versioned record. A release retains a small retirement record. A new capture of the same creature uses a fresh receipt. The archive is local to this server. No world is force-loaded.

The server writes and flushes a temporary file and atomically replaces the animal record. It claims the record before changing whether an entity is live. A server crash cannot atomically save the entity store, player inventory and archive together. Missing, malformed, incompatible or interrupted records stop release. If restoration was interrupted and the original creature is present, an operator can point at that animal and use **Rescue animal** twice to retire the matching receipt without spawning anything. A locked claim with no visible original stays locked. Keep the original pack and coordinated backups for inspection. Never delete or duplicate an archive to unblock a receipt.

## Evidence

- `WildsChecks` runs with `:stowage:check`. It covers both reservation costs across all canvas and tier variants, protected and occupied slots, active receipts, nesting and channel restrictions, template round trips and malformed archives.
- `WildsTests` and `WildsFinds` use real server pack pages, a temporary bed mount, a disconnect, inventory and passenger exclusions, a chicken and spider, a generated stash, a rare equipped scout, player death, permission changes and a second server start. These fixtures choose winning coordinates and a winning NPC UUID deterministically. [The additional surveys](PERSONAL.md) check every outcome in two fresh worlds without choosing winners. Production rolls give eligible zone and portal stash locations one chance in 32. Eligible unarmoured scouts have one chance in 128 on spawn.
- The [carrier trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageCarriers.java) uses all fourteen roles. Each animal first wore an independent add-on bag, which prevented capture. After removing that item, the trial saved each creature in its own placed pack. The next boot returned each original UUID once. Copies of the receipts failed. A separate maximum-size grizzly remained in the world. The native server stores effects by ID, so the same cave spider immunities can appear in either order on reload. [The inventory checks](src/inventoryChecks/java/com/hytaleinfinite/stowage/WildsChecks.java) still require the same effect values, other fields and unrelated array order across encoding.
- Only a non-empty stash whose original loot table has been consumed can receive a pack in a free slot. Scouts are Trork Unarmed, Hunter and Sentry, and Outlander Hunter, Peon and Stalker. A rare scout wears a Field Pack with fibre and a Bedroll. On death the original chest-slot item is removed and dropped once. The world stash variant contains fibre.
- In [two fresh Overworlds](PERSONAL.md#natural-terrain), 22 out of 623 eligible natural stashes awarded a pack. All 709 observed containers retained their contents and pack identities across restart. These worlds used ordinary loot spawners with automatic NPC spawning off.
- The automated fixture exercises native server state. Visual alignment of the sleeping pose, movement feel, client key conflicts and content supplied by other mods need a client playthrough.

### Verified on 0.8.3

The standalone 151-recipe build passed 5,045 offline checks and 1,573 checks on the first server boot plus 248 on the second. A separate focused run passed 98 plus 9, including lifting the loaded pack and releasing the same captured spider after the restart. The standard restart check decodes the saved holder without moving stock. The extra two checks in the focused run use a returning player. These counts describe that build while other fitting work was in progress.
