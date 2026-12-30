# Stowage · block and upgrade checklist

Read the [safety and parity review](parity.md) alongside this checklist. Each of the
45 groups has a worked example. Several still have differences in capacity, controls,
defaults or automation. The review records decisions and tests against a second set
of reference revisions, preserving the original targets below.

[Approved design](README.md) · [Trial results](development.md) · [Registered variants and recipes](variants.md) · [18 compatibility checks](compatibility.md) · **45 gameplay groups**

The [workshop trial](development.md#the-workshop-trial) and the subsequent local [review builds](parity.md#local-verification-after-4) have different results. The archived .4 packages predate the safety fixes. Use disposable worlds only. Each group remains open until its variants and controls have evidence. The [item catalogue](variants.md) maps IDs and upgrade paths to groups.

The [family workshop](../../mods/stowage/PARTNERS.md) and [add-on tests](../../mods/stowage/INTEROP.md) cover tools, portable storage, machine permissions and recovery on disposable save copies. A headless inventory check cannot show what a player sees on a physical client.

| Groups | Working on the development branch | Still to check or build |
| --- | --- | --- |
| S01–S04, S06, C01, C03, F01 | Six tiers, divided barrels, chest pairs, clearance, loaded conversions including six more native chest variants, packing, names, multi-term search, sorting, slot reservations, remembered samples, sort exclusions, [drawer front displays and transfers](../../mods/stowage/README.md#use-the-drawer-front), inspection, operator recovery and pocket transfers | Physical client checks, reconnects and wider provider trials |
| S07, F03 | Paid brush previews, body and trim, 11 timbers, washing, barrel inlays, [three-piece frames](../../mods/stowage/APPEARANCE.md#frame-a-drawer), network entrances, cisterns, linked groups and paid add-on presets | Physical client appearance, mixed builds and third-party material checks |
| C02 | Per-player defaults, store overrides, search and tab memory, withdrawal priority, named Store Cards with import preview and replacement confirmation | Real clients, reconnects, long-running save upgrades and translated labels |
| S05, F02 | Six cistern sizes, [packed columns](../../mods/stowage/COLUMNS.md), one, two and four liquid cells, partial container exchange, side selection, pausing, type locks, live Circuitry transfers across unload and restart | More pipe and container providers and physical client placement |
| F04, F06–F08 | Two and three forms of one compacted balance, Armoury, item and liquid capacity fittings, nine drawer utilities | Extended third-party automation, unusual recipes and mixed-client checks |
| B01–B06, U01, U02 | Six pack tiers, six dyes and washing, wearing, placing, lifting, loaded upgrades, slot protection, naming, nested editor, filters, collectors, protection, targeted tool selection, tank and cell with [live gauges and placed fittings](../../mods/stowage/PERSONAL.md) | [Windows client checks](development.md#creative-hub-regression) covered a Creative transfer, the worn Field Pack model, Adventure I and L and a copied filter. Check a tool swap, other pack tiers, a second player's view, more equipment providers beyond the [independent lens](../../mods/stowage/INTEROP.md#charge-an-item-from-another-mod) and further pump pairings |
| N01–N06, F05 | Connected routes, range fittings, separate groups, directional relays, shared chests and packs, Echo frequencies, [interrupted saves and file recovery](../../mods/stowage/NETWORKS.md#interrupted-shared-saves), local Return Tag and a separate one-stack external transfer | Longer mixed traffic on populated servers, access checks during reload and real clients |
| B08–B10 | Bedroll, [two creature carriers across fourteen roles](../../mods/stowage/WILDS.md#evidence), paired receipts, personal templates, movement limits, stash and scout finds, operator recovery and death checks | Physical clients, further creature types, modded equipment, natural scout populations and wider biome coverage |
| U09 | Eleven stack fittings, direct replacements, signed integer limits, ordinary one-stack and counted transfers, filters and protected reserves | External catalogue races, mixed builds and physical client counts |
| U04 | Disarmed by default, separate manual, collector and port controls, overflow-only or all matches, review and explicit confirmation. Ports can only take matching overflow. Withdrawal-only stock refuses disposal. | Physical clients, unusual third-party items and translations |
| U05 | Verified reversible pairs from the live recipe catalogue, explicit chains, separate hand and automation triggers, optional one-way felt and material filters | Recipe packs, physical clients and combined fittings |
| B07, U03 | Portable anvil and smithy, feeding based on health, potions, antidote, returned bottles, filters and personal automation | Real client handling, compatibility beyond the reviewed foods, effects and equipment |
| U11 | Separate creative and survival permissions, paid single-item seeds, manual deliveries, packed recovery and catalogue isolation | Keep the survival recipe disabled pending an economy decision. Test on a real permission provider and client. |
| U08 | One or twelve physical reels, pause, resume, restart, skip, shuffle, repeat, three original soundscapes and partner registration | In-game listening with a graphical client and partner content |
| U07 | [Retained crafting recipes](../../mods/stowage/PROCESSING.md), chosen ingredients, packing, stonecutting, six manual or automatic heat fittings, fuel returns, cancellation and saved progress | Physical client, recipe add-ons, any provider that awards crafting experience |
| U06, U10 | Consecutive two- and three-form groups, directional hoppers and pumps, per-face samples, speed and batch settings, reservoir service, relay between tanks and personal experience exchange with Rootstock | Catalogue interactions with compressed groups, more experience providers beyond the [liquid trial](../../mods/stowage/SERVICES.md) and long-running transfers |

The [pack trials](../../mods/stowage/PERSONAL.md#what-the-server-checks) cover active Protection against damage and timed expiry, dropped and placed cases, travel through a reconnect, and two seeded surveys and [two more on natural terrain](../../mods/stowage/PERSONAL.md#natural-terrain). In particular, slot protection alone does not guard a pack on the ground.

The native Workbench craft trial covers all 172 registered bills, including a one-unit short payment on each. [Drawer fittings](../../mods/stowage/INTEROP.md#reproduce-the-tests) cover 2,575 valid socket and layout combinations. [Linked stores](../../mods/stowage/NETWORKS.md#verification) cover two editors working at the 256-link limit and a separate 64-view recovery trial. [Lattice](compatibility.md#digital-storage-trials) has its own branch for the powered storage bus and crafting trials.

These groups are the starting scope for Worker and Docs Worker. Before building a family, expand its rows into one entry per registered variant, recipe path, interaction, setting and upgrade grade. For each entry keep the reference revision, local item ID, expected outcome, verified difference if any, automated test or manual evidence, and Field Guide link. Use **Open**, **Verified**, **Adapted** or **Blocked**. An adaptation needs a recorded decision. Never count an unavailable dependency as passing.

## Reference snapshots

The branches below are the default branches inspected for this proposal. Freeze the revisions to keep changes upstream from silently changing the target.

| Key | Behaviour source | Cross-check |
| --- | --- | --- |
| S | [Sophisticated Storage · 1.21.x · 2d8748c](https://github.com/P3pp3rF1y/SophisticatedStorage/blob/2d8748cf2f58b44175626df83a89798000d88e7a/src/main/resources/assets/sophisticatedstorage/lang/en_us.json) | [Player interactions](https://www.curseforge.com/minecraft/mc-mods/sophisticated-storage) and [tier settings](https://github.com/P3pp3rF1y/SophisticatedStorage/blob/2d8748cf2f58b44175626df83a89798000d88e7a/src/main/java/net/p3pp3rf1y/sophisticatedstorage/Config.java) |
| B | [Sophisticated Backpacks · 1.21.x · 5682c56](https://github.com/P3pp3rF1y/SophisticatedBackpacks/blob/5682c5613c89a7efdc5a7aa9845a796174bb5367/src/main/resources/assets/sophisticatedbackpacks/lang/en_us.json) | [Player interactions](https://www.curseforge.com/minecraft/mc-mods/sophisticated-backpacks) and [pack settings](https://github.com/P3pp3rF1y/SophisticatedBackpacks/blob/5682c5613c89a7efdc5a7aa9845a796174bb5367/src/main/java/net/p3pp3rf1y/sophisticatedbackpacks/Config.java) |
| F | [Functional Storage · 1.21 · 11edb40](https://github.com/Buuz135/FunctionalStorage/blob/11edb40deec2714e1aa2aca3f0a699b9cc29efd7/src/generated/resources/assets/functionalstorage/lang/en_us.json) | [Drawer types and fittings](https://github.com/Buuz135/FunctionalStorage/blob/11edb40deec2714e1aa2aca3f0a699b9cc29efd7/src/main/java/com/buuz135/functionalstorage/FunctionalStorage.java), [tuning](https://github.com/Buuz135/FunctionalStorage/blob/11edb40deec2714e1aa2aca3f0a699b9cc29efd7/src/main/java/com/buuz135/functionalstorage/block/config/FunctionalStorageConfig.java) and [linking](https://github.com/Buuz135/FunctionalStorage/tree/11edb40deec2714e1aa2aca3f0a699b9cc29efd7#how-to-use) |
| C | [Sophisticated Core · 1.21.x · cca8d9e](https://github.com/P3pp3rF1y/SophisticatedCore/blob/cca8d9e9cf6f08b2f95c0978fb5fececeb4726bd/src/main/resources/assets/sophisticatedcore/lang/en_us.json) | Shared settings and behaviours behind S and B. No fourth gameplay mod to install. |

Use the lists to identify player tasks. Read the [original-work and licence notes](README.md#what-counts-as-a-match) before implementation. The names below are working names for Infinite. These are gameplay goals, with proposed Hytale controls and materials.

## Stores and shared controls

| ID | Target | What to demonstrate |
| --- | --- | --- |
| S01 | Chest and double chest | Join and split a matching pair, test lid clearance, concurrent viewers, automation on either half and upgrading both halves. Retain names and contents when split. |
| S02 | Barrel | Choose a timber, upright or sideways placement, inset or flat top. Open under a solid block. Check front decoration and remembered orientation. |
| S03 | Divided barrel | Make all four layouts at all six tiers. Target a compartment to put in or take out one item or a stack. Keep count, sample, fill gauge and lock independent. |
| S04 | Travel Trunk | A portable rigid box keeps its contents on breaking. Stash from inventory, place it and connect a pipe. Reject self-storage and indirect nesting loops. Leave Glyph Field Cases and Circuitry Carry Cases distinct. Test I09 in both directions. |
| S05 | Cistern | Stack compatible single-fluid tanks into columns. Place, collect, dispense, fill from containers, drain, pump, show volume, split or pack a column. No loss at the join or when a middle block goes. |
| S06 | Tier kits and packing | Convert eligible plain containers. Offer every direct and skipped grade, crafting and in-place upgrades. Support standard and reinforced tape, safe packing, unpacking and automatic packing for large drops. Unlink before moving. |
| S07 | Finishing Bench and brush | Preview body and trim, dye mixing and washing. Offer timber sets, seven barrel material regions and framed finishes. Apply a saved brush to one store or a network, charging only for changes made. |
| C01 | Inventory screen | Name, search by item or mod, sort by name, source, count or tag, reserve slots, remember samples, exclude slots from sorting and rotate selected display items. Test full and matching transfers both ways. |
| C02 | Preferences and presets | Per-player defaults and per-store overrides. Remember search and the open tab, choose transfer priority, save, name, import, export and restore compatible presets. Reject oversized templates without overwriting settings. |
| C03 | Tools and inspection | Link, unlink, lock filters, hide or reveal counts, samples, locks, tiers, upgrades and fill. Holding a tool reveals hidden details. Give operators diagnostic and recovery tools with permissions. A sample lock never grants ownership. |

### Bulk capacity

Initial targets from the [limited barrel settings](https://github.com/P3pp3rF1y/SophisticatedStorage/blob/2d8748cf2f58b44175626df83a89798000d88e7a/src/main/java/net/p3pp3rf1y/sophisticatedstorage/Config.java), [drawer types](https://github.com/Buuz135/FunctionalStorage/blob/11edb40deec2714e1aa2aca3f0a699b9cc29efd7/src/main/java/com/buuz135/functionalstorage/FunctionalStorage.java) and [fluid sizing](https://github.com/Buuz135/FunctionalStorage/blob/11edb40deec2714e1aa2aca3f0a699b9cc29efd7/src/main/java/com/buuz135/functionalstorage/block/tile/FluidDrawerTile.java). Each value applies to **one compartment**. A stack is that item's normal Hytale stack size.

| Divided barrel | Field | Copper | Iron | Gold | Cobalt | Adamantite |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 compartment | 32 | 53 | 64 | 96 | 128 | 160 |
| 2 compartments | 16 | 27 | 32 | 48 | 64 | 80 |
| 3 compartments | 10 | 17 | 20 | 30 | 40 | 50 |
| 4 compartments | 8 | 13 | 16 | 24 | 32 | 40 |

**Drawers** start at 32, 16 or 8 stacks per compartment for one, two or four fronts. Fluid drawers start at 32,000, 16,000 or 8,000 mB per compartment. Divided barrels gain space through tier kits and take store modules. Drawers gain space through removable fittings. Keep these routes distinct.

| ID | Target | What to demonstrate |
| --- | --- | --- |
| F01 | Item drawers | Single, two horizontal and four square fronts. Each has a sample and count. Deposit from hand, deposit all matches, withdraw one or a stack, lock at zero and toggle amount, icon, upgrades and fill modes. |
| F02 | Fluid drawers | The same three layouts with isolated reservoirs. Transfer via canisters and pipes. Reject mixing and preserve a locked empty type. |
| F03 | Framed variants | Match materials on normal, fluid and both compacting drawers, controller and access point. Make every supported wood available. Check finishes on all rotations. |
| F04 | Compacting drawers | Offer two or three reversible forms of one balance. With a 9 to 1 recipe, 82 base items show one top form, nine middle or 82 base. Withdrawing the top leaves one base item. Respect custom recipes and reject ambiguous cycles. |
| F05 | Echo Drawer | Copy, set or clear a channel with the linking tool. Two endpoints share one balance. Guard changes to a non-empty channel, separate private groups and test a cross-world reconnect. |
| F06 | Armoury Cabinet | Store up to 4,096 eligible unstackable pieces through external ports. Keep each tool's durability, upgrades, name and other data. Enforce the item allow list. |
| F07 | Capacity fittings | Four capacity sockets on standard and fluid drawers, three on compacting, none on Echo. Test ×8, ×16, ×24, ×32, maximum, single-stack reduction, combinations, fluid factors and incompatible items. |
| F08 | Utility fittings | Test collection, directional push and pull, chosen-slot signal output, filtered overflow disposal, creative supply and the water, lava drip and obsidian generators. Check configurable rates, eligibility, capacity and full destinations. |

Confirm each drawer's utility slots, permitted combinations, deny lists, generator rates and range multipliers against the [drawer rules](https://github.com/Buuz135/FunctionalStorage/blob/11edb40deec2714e1aa2aca3f0a699b9cc29efd7/src/main/java/com/buuz135/functionalstorage/block/tile/ControllableDrawerTile.java) and [fitting rules](https://github.com/Buuz135/FunctionalStorage/blob/11edb40deec2714e1aa2aca3f0a699b9cc29efd7/src/main/java/com/buuz135/functionalstorage/item/StorageUpgradeItem.java). In the Infinite balance pass, flag renewable lava, free obsidian and infinite supply explicitly. Keep destructive and creative behaviour off by default pending review.

## Packs

Treat a pack as a single object throughout its life. In particular, a pack linked to a second endpoint still has exactly one inventory. Use the [player guide](https://www.curseforge.com/minecraft/mc-mods/sophisticated-backpacks) and the [pinned pack catalogue](https://github.com/P3pp3rF1y/SophisticatedBackpacks/blob/5682c5613c89a7efdc5a7aa9845a796174bb5367/src/main/resources/assets/sophisticatedbackpacks/lang/en_us.json) together. Recent sleeping and capture items appear in the catalogue.

| ID | Target | What to demonstrate |
| --- | --- | --- |
| B01 | Field Pack | Carry, equip, open in hand, open while worn, preview, stash from inventory, place, automate and recover. Test all six tiers, naming, dyes, washing, tooltips and appearance on a player. Test with armour, Circuitry's Utility Pack and other equipment providers. Expose ports only while placed and permitted. |
| B02 | Deposit, Restock and Refill | Basic and advanced filters. Move pack to container, container to pack or pack to hotbar. Restrict to matching contents, respect slot targets and test a full destination. |
| B03 | Nesting | Permit one nested level with the fitting. Open a child, return to its parent, configure upgrade order, honour child filters and reject cycles through cases or linked endpoints. |
| B04 | Protection | Protect a fitted dropped or placed pack from fire, destruction and despawning. Separate recovery from death rules. Removing protection restores normal behaviour. |
| B05 | Tool selection | Choose a tool or weapon from the current target. Advanced filtering and manual swap. Preserve equipment, durability, hotbar and selected slot. |
| B06 | Reservoir and cell | Trade grid space for visible side tanks and energy storage. Support container slots, direct transfers, charging, pumping and correct refusal on removal while full. Persist both resources across placement. |
| B07 | Portable trades | Repair, rename and combine at the anvil tab. Use the smithing tab to upgrade equipment. Validate material costs, recipe access and return leftovers on close. |
| B08 | Bedroll | Deploy the roll and pack, check safe sleeping and waking, block pickup while occupied, recover after a disconnect and prevent removal of an active fitting. |
| B09 | Creature carrier | Basic passive and advanced hostile capture. Reserve a suitable area of slots. Check ownership, exclusions, available release space and one live entity across restarts. Exclude players, bosses, mounts with passengers and inventories. |
| B10 | Discovery and management | Test world loot, rare equipped creature drops, carrying limits and slowdown, quick toggles, named templates, inspection and operator recovery. Preserve unique ownership on death or disconnect. |

## Upgrade families

Offer the same module wherever the reference permits it. A grade, a conversion recipe and an advanced mode each need a case. Use the [S upgrade list](https://github.com/P3pp3rF1y/SophisticatedStorage/blob/2d8748cf2f58b44175626df83a89798000d88e7a/src/main/resources/assets/sophisticatedstorage/lang/en_us.json), [B upgrade list](https://github.com/P3pp3rF1y/SophisticatedBackpacks/blob/5682c5613c89a7efdc5a7aa9845a796174bb5367/src/main/resources/assets/sophisticatedbackpacks/lang/en_us.json) and [shared settings](https://github.com/P3pp3rF1y/SophisticatedCore/blob/cca8d9e9cf6f08b2f95c0978fb5fececeb4726bd/src/main/resources/assets/sophisticatedcore/lang/en_us.json) to check host restrictions and defaults.

| ID | Hosts | Target and distinguishing tests |
| --- | --- | --- |
| U01 | S, B | Blank fitting, insertion through a screen or in the world, socket order, toggles, incompatibility and safe removal. Reject a replacement that strands stock or leaves an active job. |
| U02 | S, B | Contact pickup, ranged magnet, and input/output filters. Compare worn and placed behaviour. Basic and advanced allow and deny lists, item, category, source mod, item data, durability, tags and existing contents. |
| U03 | S, B | Feed when eligible and use consumables on selected conditions. Test hunger or health equivalents, beneficial and harmful effects, potions, cures, multiple effects, containers and cooldowns. |
| U04 | S, B | Filtered deletion, overflow-only, manual insertion and automation settings. Show the exact matching rule before enabling. Never let the Return Tag silently discard items. |
| U05 | S, B | Compact eligible recipes on insertion. Test four and nine inputs, manual and automatic triggers, reversible recipes by default and a separate explicit choice for irreversible ones. |
| U06 | S | Compression across consecutive slots lets players withdraw any valid form from one balance. Reject mismatched chains and conflicting compaction. A directional hopper fitting adds above/below and advanced per-face filters, transfer speed and batch controls. |
| U07 | S, B | Crafting grid with retained recipe, packing assistance and stonecutting. Smelting, smoking and blasting each get manual and automatic variants. Verify fuel, outputs, remainders, experience where available and restart during a job. |
| U08 | S, B | Basic and advanced player for compatible audio items. Test one versus twelve slots, play, pause or stop, skip, shuffle and repeat using authorised test media. Ship no borrowed recordings. |
| U09 | S, B | Stack upgrades and direct conversions. Stores use ×2, ×3, ×4, ×8, ×16 and ×32. Packs use ×1.5, ×2, ×4, ×8 and ×16. Both have an extreme tier and ÷8, ÷16, ÷32 reductions. Test rounding, ordinary stack withdrawals and numeric limits. |
| U10 | S, B | Pump in both directions, containers, eligible neighbours, advanced side and fluid filters, and experience transfer with level targets, drain, refill and gear repair where supported. Check compatible tanks first. |
| U11 | S, B | Separate operator-only and survival infinite supply. Test seeding, breaking, extraction and authority on every path. Leave the survival recipe disabled until its economy is accepted. |

## One controller with two ways to link

The [connected block system](https://www.curseforge.com/minecraft/mc-mods/sophisticated-storage) and [tool-linked drawers](https://github.com/Buuz135/FunctionalStorage/tree/11edb40deec2714e1aa2aca3f0a699b9cc29efd7#how-to-use) have different reach and discovery rules. Keep both in one **Store Controller**. Show separate counts for connected blocks, marked drawers and unavailable stores. A controller indexes its members. Items stay in their containers.

| ID | Target | What to demonstrate |
| --- | --- | --- |
| N01 | Connected stores | Discover adjacent chests, cases and barrels within the 15-block envelope. Add direct links, gap connectors and a wall-mounted link for a separate group. Rebuild only on relevant changes. Never claim a neighbour through an input or output. |
| N02 | Marked drawers | Select a controller with the Linking Tool. Add and remove a single drawer or a region, show highlights and enforce an initial eight-block radius with range fittings. Refuse a second controller until explicitly unlinked. |
| N03 | Ports | Distinguish insert-only, extract-only, two-way and remote controller access blocks. Test a feed from a hopper, a filtered pipe, a Glyph Link Port, a storage bus, a second access point and a disconnected controller. Preserve the fast insertion path. |
| N04 | Routing | Deposit a held stack or all matches. Apply local routing after the external network selects this store. Prefer a dedicated locked sample, then an existing match or remembered slot, then permitted unassigned capacity only for actions that allow it. Use stable tie-breaking. Never reserve a new type during match-only or use a disposal route as fallback. |
| N05 | Shared stores | A link key pairs compatible empty stores or packs, including a clear/reset and primary endpoint rules. Keep shared storage distinct from the controller index. Track Echo frequencies separately. Deleting one view must leave the balance intact. |
| N06 | Return Tag | Local preview and confirmation for Stow, Restock and Both. Reserve requested amounts first. Recheck permission, reach, quantities and storage version before committing. Refresh a stale preview. Race a craft reservation and a Rover. Retrying must never repeat a transfer. |

## Recorded differences

Each decision covers the stated interaction only. The [review](parity.md#scope-and-decisions) identifies the source revisions and the five choices made with the pack owner. Test names refer to the local source tree on Hytale 0.8.3. The other developer is checking the graphical client in disposable worlds through Hytale: Infinite.

| Row and status | Reason and decision | How to check |
| --- | --- | --- |
| B01 · **Adapted** · inventory clicks | The vanilla `MoveItemStack` and `SmartMoveItemStack` messages identify a move or transfer. Neither carries a secondary-button field. `InventoryActionType` covers transfer and sort operations. Interpreting a move as a secondary click would change ordinary inventory swaps. Use **All packs** in the [pack screen](../../mods/stowage/PERSONAL.md) for exact slots, a one-item click and direct opening. | Inspect the three 0.8.3 packet types. `StowageBrowseTests` sends real custom-page button and grid events. Nine bars offered, three accepted, six retained. Replacing a source refuses payment. A direct gesture on the vanilla inventory is still open if a suitable hook appears. |
| B01, B05, B10 · **Verified** · server input | Preserve the working I, L and Y controls. A player can bind the other six sockets separately. A targeted press and Y use the same weapon and tool selection. | `PackShortcutTests` decodes all nine actions. `GearTests` and `TrailGear` cover actual server events. Test the physical first hit, rebinding and key conflicts in game. |
| F03, S07 · **Adapted** · finishes | Full frames offer all eleven timbers. Mixed drawer frames offer three woods on three independent regions. Barrel inlays use two woods on seven regions. A literal eleven-way choice for seven pieces needs 19,487,171 states for a single profile. Even an empty encoded block takes 277 bytes plus four index bytes. At least 5,475,895,051 bytes would exceed the 1,677,721,600 byte block update limit before real names, geometry or textures. | [Appearance evidence](../../mods/stowage/APPEARANCE.md) covers the size measurement, 294 pack appearances, 42 framed bases, 27 combinations, rotations and preservation of paid settings. `PanelTests` includes the original pose as well as the rotations listed by Hytale. Arbitrary external material textures stay open. |
| F08, U04 · **Adapted** · destructive transfers | D2 requires one warning and confirmation per fitting. Ordinary stock takes priority over deletion. Ports remain separately disabled until explicitly armed. Moving the fitting or changing destructive settings requires fresh consent. A priced order or Return Tag transfer must still represent real stock. | `DisposalChecks`, `BulkTests`, `StowageIntakeTests` and `BalanceChecks.armedExcess` exercise changing terms, controller overflow and withdrawal-only balances. See [drawer controls](../../mods/stowage/WORKSHOP.md). |
| U03 · **Adapted** · food and conditions | The server's `DefaultEntityStatTypes` exposes health, oxygen, stamina, mana, signature energy and ammo. It has no standard hunger stat. Use health thresholds for food and [specific potion conditions](../../mods/stowage/SERVICES.md#personal-potion-rules) for restorative effects. Use the game's falling state and recent uncancelled block damage for movement triggers. Dangerous food requires explicit manual permission. | `ServiceChecks` round-trips the rules and the old single-condition record. `StowagePotionTests` uses a 70% threshold, a cancelled quote and a separate poison cure with the other potion on cooldown. |
| U07, U10 · **Adapted** · recipes and XP | Use Hytale's Campfire definitions for smoking and tier-two Furnace timings for blasting. XP services require a provider. Its own exchange rate and progression supply the value. Without a provider the transaction stays closed. | [Processing](../../mods/stowage/PROCESSING.md) and [services](../../mods/stowage/SERVICES.md) document the verified recipes. `ServiceTrials` checks both Rootstock and the independent Trial rate, including a cancelled craft. |
| N05, F05 · **Adapted** · interrupted writes | D1 requires strict accounting. Reopen a verified channel automatically. Hold a payment whose other side cannot be proven. An administrator can revalidate a previously unreadable channel after restoring missing definitions. | [Shared recovery](../../mods/stowage/SHARED.md) lists the operator commands, backup boundary, kill and file-fault trials. A valid journal cannot prove the state of an independently saved inventory. |

## Platform decisions to prove early

These are proposed ways to preserve a player outcome if a capability is missing. Validate with the target server and a real client. Document the actual result before closing a row.

| Open question | First choice | If the test fails |
| --- | --- | --- |
| Pack display and keys | Visible back attachment and configurable open, stash and swap controls | Test a carried active pack and a labelled Use menu. Never silently unequip armour or consume a reserved shortcut. |
| Four target areas and live counts | Choose a quadrant by hit position. Draw item and quantity on the face. | Try a four-way selection screen with a precise Probe count. Record the difference in world readability. |
| Experience, sleep and creatures | Use real player progression, safe rest and persistent creature data where available | Leave the affected feature open for a gameplay decision. Do not invent a currency or fake a successful capture. |
| Materials, finishes and portable stations | Enumerate available Hytale woods, materials, ingredients and workstation recipes. Preserve the two dye channels. | List missing variants, propose local ingredients and a tested palette. Keep player choices saved across upgrades. |
| External integrations | Follow the [pack and third-party trials](compatibility.md#pack-and-third-party-trials) and [digital storage trials](compatibility.md#digital-storage-trials) for the AE2-style project. | Document absent hosts and test native alternatives for optional Minecraft integrations such as Curios, Chipped, Sawmill and Create. Keep host simulations distinct from verified compatibility. |
| Extreme capacities and shared channels | Persist large counts with bounds checks, use ordinary stacks at ports and keep a single authoritative record per store | Reject unsafe transitions and show the limit in the UI. Never simulate cross-world sharing with copied inventories. |

## Acceptance checks

1. **Record and recover.** Use versioned saves, stable storage identities and server-authoritative transfers. Test disconnect, crash recovery, chunk unload, two simultaneous withdrawals, interrupted packing, placement rollback, and hand-off from inventory to world. A transfer preview must cause no changes. Check conservation of item data, quantities, fluids, energy and upgrades.
2. **Use Infinite's contracts.** Follow the [API 0.10.0 standard](../standard.md) and the [port and catalogue plan](compatibility.md#use-the-existing-ports-first). Exercise `storageKey`, `previewInsertFrom`, reservoir identity, ledger registration, sided signals, the Probe and `BlockScreen`. Keep independent trays distinct when they share a block. Count a drawer once through its face, two access points and a controller.
3. **Exercise real builds.** Start with API and Stowage. Run I01–I10 for native and third-party content, Kinetic, Circuitry, Signals, Rootstock and Glyph. Run A01–A08 for the optional digital network. Record the producer and consumer versions and repeat affected checks when a release changes. Keep missing providers marked open.
4. **Measure and compare.** Test an idle wall and a busy network of 1, 64 and 256 stores, including unloaded boundaries. Record tick times, updates and save size against a control world, then repeat after restart. Idle controllers must never scan the whole world or force-load distant chunks.
5. **Gate the handover.** Worker runs `gradlew.bat build`, `gradlew.bat checkMods` and `gradlew.bat selfTest`, followed by real-client equipment, label, UI and multiplayer checks. Docs Worker checks generated IDs, recipes, search, links and guide examples, then runs `npm test`, `npm run build` and `npm run test:browser`. Record failures as open. Only a verified, accepted candidate proceeds to [packaging](README.md#delivery-through-switchyard).
