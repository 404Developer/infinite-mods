# Stowage

**Hytale: Infinite · Approved design · 28 December 2026 · In development**

**Preview .4 has a confirmed risk of lost items.** Read the
[safety warning, decisions and revised plan](parity.md) before testing.

Carry the workshop on your back. Come home, use the brass tag and put everything back where it belongs.

![A Stowage workshop with a wall of one, two and four-way drawers, a controller, a water tank, a field pack and a chest](workshop.png)

[Development build](development.md) · [Item and recipe list](variants.md) · [Nine-page visual review](Stowage.pdf) · [Gameplay checklist](coverage.md) · [Compatibility plan](compatibility.md) · [Six tiers](tiers.png) · [Art prompts](art-brief.md)

## The decision

**Stowage** (`Infinite:Stowage`, `mods/stowage`) covers both cargo on the move and goods put away at home. Its mark is a brass luggage tag with clipped corners and a square hole.

Build one optional mod with the matching Infinite API as its only required mod. Give the three families a common inventory screen, upgrade system and controller. Preserve the differences players rely on, from the third compartment on a limited barrel to the separate capacity and utility sockets on a drawer.

## How it fits the current pack

[Hytale: Infinite 0.0.10](https://github.com/404Developer/hytale-infinite/blob/46f3360b18a03665658cec9bad68e4cdad76d44d/packs/hytale-infinite/pack.json) ships the six [Infinite 0.9.0 jars](https://github.com/404Developer/infinite-mods/releases/tag/v0.9.0) for Hytale 0.8.x. Glyph joins API, Kinetic, Circuitry, Signals and Rootstock. **Travel Trunk** is the new name for Stowage's portable box. Glyph already has a Field Case for Rovers, and Circuitry has a Carry Case.

- **In the workshop**, a Rootstock harvest can pass through a Kinetic funnel into a locked drawer. A Circuitry pipe takes surplus, Signals reads fullness and a Glyph Terminal can show low stock on a Display. Each integration works independently of the others.
- **With Lattice**, the pack's Applied Energistics 2 project, a player should be able to connect one storage bus to a controller, browse the permitted drawer wall, use its contents for autocrafting and keep everything in place when power goes off. Lattice handles priorities and crafting. Stowage holds the physical goods. Lattice is an optional integration outside [pack 0.0.10](https://github.com/404Developer/infinite-docs/blob/6402a7c28f983fba07dc331dd768d4d37574f914/README.md#glyph). The [combined test branch](https://github.com/404Developer/infinite-mods/tree/114209113e5237182964e021d331704ff3bedc46) uses the actual Lattice Storage Bus and crafting CPU. Its changes are still under test.
- **For other mod authors**, use the standard sided ports for transfers and the [stock catalogue](compatibility.md#stock-above-a-native-stack) for counted inventory. Support third-party item variants, fluids, filters, equipment, recipes and claims without requiring the full pack.

The [18 compatibility checks](compatibility.md) supplement the [45 gameplay groups](coverage.md). These are targets to verify. A simulated partner can exercise the interface during development. Only tests with the real mods establish compatibility.

**Development status.** The [workshop build on `feature/stowage`](development.md) has 216 item definitions including 110 placeable items. Its 172 Workbench recipes include a Field Kit for small chest conversion, a Store Card for personal settings and a Finishing Bench and Brush for body and trim. The illustrations here are design studies. See the [actual icons and recipes](variants.md) and [workshop trial](development.md#the-workshop-trial) for current controls, working limits and test results. Neither Stowage nor Lattice ships in pack 0.0.10.

## The first trip home

1. **Set out.** At the Workbench, make a Field Pack from leather and cloth, and a chest and drawer from timber. Fit a pickup filter to the pack. Mark a drawer for copper and lock its sample so the label survives when it empties.
2. **Come home.** Upgrade the loaded pack to Iron and swap the pickup fitting for Deposit and Restock. Bind a **Return Tag** to the Store Controller and save a packing list. Use that controller or its access point in person to preview the transfer.
3. **Turn the tag.** Choose **Stow**, **Restock** or **Both**. Stow sends eligible surplus to matching stores. Restock fills only the missing amount on the list. Keep protected slots and equipment untouched. Show what will stay behind and why.
4. **Get back out.** Confirm once. A full drawer, missing supply or unloaded store leaves a visible remainder. Running the same list again moves nothing until the contents change.

| Example with Both selected | Before | Transfer | After |
| --- | ---: | --- | ---: |
| Copper ore, no reserve | 48 | 40 into the last drawer space | 8 in pack |
| Torches, target 16 | 3 | 13 from the workshop chest | 16 in pack |
| Pickaxe, protected | 1 | None | 1 in pack |

The **Return Tag** is Stowage's own addition. It uses the pack's existing fittings and respects the store's locks. Each action also works on ordinary compatible containers. A starter pack can do one at a time. The tag never grants remote access.

**Proposed controls.** Use **F** to open a store or a placed pack. Crouch and use **F** with an empty hand to recover a placed pack. Aim at a drawer compartment to select it. Use the held stack to deposit, an empty hand to withdraw and crouch for a full stack. Keep the tool's break action separate. Test these gestures alongside a labelled menu before fixing the bindings.

## Art direction

![Six pieces in the same family, a chest, pack, drawer, barrel, controller and tank](collection.png)

**A joiner's workshop fitted out for an expedition.** Honey oak and forged corners give the cabinets weight. A plum canvas flap and broad leather straps make a pack look soft enough to wear. The same brass punch sits on the chest catch, pack buckle and controller. The three little lamps on the controller tell you where to unload.

| Material | Starting swatch | Job |
| --- | --- | --- |
| Oiled oak | `#B87333` | Warm carcasses, end grain and staggered plank seams |
| Plum canvas | `#593858` | Stowage's signature colour on a flap, strap or recessed panel |
| Brass | `#D4AF37` | Handles, moving parts and the square-punched tag |
| Graphite | `#2B2E33` | Hinges, brackets and the deep outline around a slot |
| Ivory | `#F2E9D6` | Bedrolls, measure marks and legible counts |
| Teal and amber | `#3CB4C4` / `#FFB02E` | Connected and needs attention, each paired with a shape or message |

- **Read across a room.** A chest has a split lid. An upright barrel has hoops. A Travel Trunk has a sliding shell. A pack has side pouches. Show its bedroll when fitted. Drawer fronts are flat enough to tile without dark gaps. Give every compartment a large item sample, a brass pull and independent count and level options.
- **Read at arm's length.** A remembered empty slot shows a hollow sample. A closed catch marks a filter lock. A broken line marks a lost connection. Give the Probe the exact contents, tier and reason a transfer stopped. Use a warning stripe and plain wording before any deliberate destruction.
- **Use the pack's art tools.** Rebuild the concepts as stepped boxes at 32 texels per block edge. Use fixed colour ramps, a bright top edge, shaded seams and no solid patch wider than 8 × 8 texels. Test models, held views, icons and hitboxes together in the [existing pipeline](https://github.com/404Developer/infinite-mods/blob/8e7fccecc2dcba3f9ca8cf0865a257498f248bdd/tools/art/build.py). Check the silhouettes at hotbar size and the fronts on a full wall. The paintings never become textures.
- **Make the screen feel like the object.** Keep search, sorting and transfers above the grid, module tabs down the right, and the player's inventory below. A tag-shaped tab opens the packing list. Show a single relevant module at a time. On a small screen, page through large stores and keep the hotbar and selected tab visible. Use the pack's normal slot controls, labelled buttons and keyboard focus.

## Six recognisable tiers

![Field, Copper, Iron, Gold, Cobalt and Adamantite chest and pack hardware](tiers.png)

The braces get heavier as the tier rises. The wood, dye and brass buckle stay visible. Use a tier name and a distinct brace profile as well as colour. Field means wood for a store and leather for a pack. Cobalt and Adamantite are the proposed local substitutes for the two highest reference tiers. Check ingredient availability in a world with just API and Stowage before fixing recipes.

| Tier | Chest, barrel or trunk slots | Store sockets | Pack slots | Pack sockets | Tank per block |
| --- | ---: | ---: | ---: | ---: | ---: |
| Field | 27 | 1 | 27 | 1 | 8,000 mB |
| Copper | 45 | 1 | 45 | 1 | 12,000 mB |
| Iron | 54 | 2 | 54 | 2 | 16,000 mB |
| Gold | 81 | 3 | 81 | 3 | 32,000 mB |
| Cobalt | 108 | 4 | 108 | 5 | 64,000 mB |
| Adamantite | 132 | 5 | 120 | 7 | 128,000 mB |

The starting values follow the [storage defaults](https://github.com/P3pp3rF1y/SophisticatedStorage/blob/2d8748cf2f58b44175626df83a89798000d88e7a/src/main/java/net/p3pp3rf1y/sophisticatedstorage/Config.java) and [pack defaults](https://github.com/P3pp3rF1y/SophisticatedBackpacks/blob/5682c5613c89a7efdc5a7aa9845a796174bb5367/src/main/java/net/p3pp3rf1y/sophisticatedbackpacks/Config.java). A tank takes the store socket count. Limited barrels and drawers have [their own rules](coverage.md#bulk-capacity). Measure storage in native stacks so a change in a Hytale item's stack limit is visible in the guide.

## What counts as a match

Aim for **one test for each player action, block variant and upgrade behaviour**. The [coverage checklist](coverage.md) groups the current targets by family. Split the groups into individual cases before implementation. Keep the original player outcomes wherever Hytale supports them. Record any platform difference, its test and the decision to accept it. An unresolved difference stays open.

The licences for [Sophisticated Storage](https://github.com/P3pp3rF1y/SophisticatedStorage/blob/2d8748cf2f58b44175626df83a89798000d88e7a/LICENSE.md), [Sophisticated Backpacks](https://github.com/P3pp3rF1y/SophisticatedBackpacks/blob/5682c5613c89a7efdc5a7aa9845a796174bb5367/LICENSE.md) and their [shared core](https://github.com/P3pp3rF1y/SophisticatedCore/blob/cca8d9e9cf6f08b2f95c0978fb5fececeb4726bd/LICENSE.md) require permission for direct adaptations. [Functional Storage](https://github.com/Buuz135/FunctionalStorage/blob/11edb40deec2714e1aa2aca3f0a699b9cc29efd7/LICENSE) uses MIT. Work from observable player behaviour and write original Hytale code, art, sounds, text and layouts throughout. No third-party mod files go into the pack. Keep credit links with the checklist. A literal port of the restricted projects would require the author's permission.

## Delivery through Switchyard

**Shared release baseline.** This review uses [mods `8e7fccecc`](https://github.com/404Developer/infinite-mods/blob/8e7fccecc2dcba3f9ca8cf0865a257498f248bdd/README.md), [guide `6402a7c`](https://github.com/404Developer/infinite-docs/blob/6402a7c28f983fba07dc331dd768d4d37574f914/README.md) and [launcher `46f3360`](https://github.com/404Developer/hytale-infinite/blob/46f3360b18a03665658cec9bad68e4cdad76d44d/packs/hytale-infinite/pack.json). Development began on separate mod and guide branches after checking the release, manifest and active work. Recheck at each handover and before packaging. If another release lands, record the new revisions, reconcile overlapping changes and rerun affected tests and guide examples. Preserve other contributors' work. No push to `main` without asking.

| Step | Worker · infinite-mods | Playable proof | Docs Worker · infinite-docs |
| --- | --- | --- | --- |
| 0 · Verify | Check current releases and agree the storage interface with the AE2-style project. Test a worn pack, drawer targeting, claims, save migration and shared identity. | Connect a third-party test inventory and one controller. Read the same drawer through two paths without double counting. | Start an unreleased chapter, the compatibility table and a short guide for mod authors. |
| 1 · First trip | One chest, one drawer, one two-socket pack, a controller and the Return Tag. Add a basic pickup option and swap modules at home. | Reproduce the table above. Two players, a pipe, a Glyph Rover and a restart leave precisely the expected contents. | Write the first-trip lesson from the test build, with the recipe, illustration and a full-drawer example. |
| 2 · Stores | Finish chest pairs, barrels, limited barrels, Travel Trunks, tank columns, tier kits, packing and decoration. Finish common inventory settings. | Move a decorated store, rejoin it, upgrade it and reload. Preserve third-party items, fluids, filters and finishes. | Import variants and recipes. Add tier comparisons, packing rules and a decorating walkthrough. |
| 3 · Packs | Finish all pack tiers, carrying, placing, gear and travel modules, creature handling, linked packs and loot. | Exercise wear, drop, death, reconnect, full inventory, nesting and two viewers. Test Glyph and Circuitry cases, armour and third-party bags for loops. | Document the controls, module conflicts, equipment compatibility, bedroll and recovery. |
| 4 · Bulk stores | Finish item and fluid drawers, framing, compression, shared channels, armoury, capacity and utility fittings. | Reverse a compression cycle, preserve tool data, transfer a named fluid and safely remove a capacity upgrade. | Add the drawer guide, capacity tables, compatible materials and an overflow warning. |
| 5 · Networks | Finish both linking modes, directional ports, shared storage, routing, Glyph stock queries and external storage access. | Test bus priority, duplicate views, fluid drawers, crafting reservations, claims and power loss. Run A01–A08 against the real partner when available. | Add a storage bus walkthrough, a Glyph Display example and troubleshooting. Identify the exact tested versions. |
| 6 · Pack trials | Test API plus Stowage, each integration independently, the current full pack and the optional network build separately. | Upgrade a copy of a 0.0.10 world and a copy of the latest pack if it has advanced. Test fresh worlds, performance, multiplayer and rollback. | Reconcile counts, version labels and compatibility evidence. Run guide tests, build and browser checks on the candidate. |

**At every step**, Worker updates the local checklist, README and roadmap as features land, and the API standard if a public contract changes. Send Docs Worker the revision or readable worktree, affected case IDs, item IDs, recipes, control changes, icons, model renders, test results and known gaps through Switchyard. Docs Worker updates the Field Guide and returns the guide revision and checks. A step stays open until the matching pages and tests agree. Use unreleased labels until the pack actually includes the feature.

**Only after the candidate is accepted**, Launcher Worker in `hytale-infinite` checks the latest published pack and chooses the next free version. **0.0.11** is illustrative if 0.0.10 is still current. No version is reserved. Use matching release jars, stable IDs, sizes and hashes. Keep Glyph and any later additions. Include the AE2-style project only if separately approved and tested. Derive the count from the final manifest. Update the pack index, news and upgrade notes. Validate with `infinite-pack`, build a test pack, verify a clean install and an upgrade with existing worlds, settings and optional choices, and test rollback on a backup. Hold publication for release approval. Leave all three repositories' main branches untouched until authorised.
