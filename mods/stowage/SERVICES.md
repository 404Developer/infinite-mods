# Stowage services

These unreleased fittings use the Workbench's Tinkering category. Install them from your inventory in the outer pack or in a store's **Fittings** screen. A service that works in a store can also be mounted with Secondary on the block. The anvil and smithy go in packs, including placed packs.

| ID | Where to use it | Materials |
| --- | --- | --- |
| `Stowage_Feeding` | Pack or store | Blank Fitting, 2 light leather, 4 fibre |
| `Stowage_Advanced_Feeding` | Pack or store | Feeding, 2 gold bars, 1 blue crystal |
| `Stowage_Consumable` | Pack or store | Blank Fitting, 2 copper bars, 1 empty potion bottle |
| `Stowage_Advanced_Consumable` | Pack or store | Consumable, 2 gold bars, 1 blue crystal |
| `Stowage_Portable_Anvil` | Pack | Blank Fitting, 6 iron bars, 1 light leather |
| `Stowage_Portable_Smithy` | Pack | Blank Fitting, 4 iron bars, 3 gold bars, 1 light leather |
| `Stowage_Experience_Pump` | Pack or store | Blank Fitting, 3 copper bars, 2 blue crystals, 2 gold bars |

## Using a service

1. Choose **Fittings**, then select the installed socket. Feeding, Consumables and Experience accept the usual allow or deny filters. Click a sample in cargo, pockets or on the belt. Feeding and Experience use nine samples on a basic filter and sixteen on an advanced filter where available. Consumables use four and eight respectively. An older ninth sample can still be removed.
2. Press the button named for the service beside **Back**. Use the top button to cycle conditions or operations. Select a cargo slot, or leave the first eligible slot selected for food, potions or experience.
3. Choose **Preview**. The row shows the input, the result or returned container, then any costs. **Confirm** rebuilds the quote against live stock, effects, access and costs. A changed quote needs another confirmation. Closing a preview leaves all the items in place.

Only the selected physical tray or outer pack pays. No borrowing from a paired half, controller route, shared channel, nested bag, player equipment or nearby player. Protected and remembered slots, sort exclusions and compression groups are skipped. The host's input and output filters still apply.

**Enable auto** requires a second click. It saves the current mode and level for the player, fitting identity and host. It uses eligible matching cargo across that host, regardless of a slot selected for a manual preview. Close the screen to start. Automation checks once a second in Adventure mode, while carrying the active pack or within three blocks of the authorised placement. Open custom pages, a blocked lid, a denied claim, a paused fitting or a missing host stop work. An automatic store also requires open automation sides.

Each player can enable one host per service. Choose **Stop auto** or **Stop other host** to clear that service before changing the automatic settings. Turning over a pack or moving a fitting to a different host cannot transfer personal consent.

## Feeding and consumables · U03

Hytale 0.8.3 has no default hunger meter. Feeding uses health below 50% or 75%, with a 95% option on Advanced Feeding. Stand up in Adventure mode. The fitting checks the actual food effects before charging. Bread and other simple foods apply the native instant heal. Grilled fish, cooked wildmeat, cooked vegetables, kebabs, salads and pies can also give regeneration and their meat or fruit and vegetable buff. Reviewed fruits and corn give raw regeneration. Existing food buffs are retained. Unrecognised items and modified servings are skipped.

Consumables can respond to health below 50%, stamina below 40%, or poison. Advanced Consumable adds 75% and 95% health and 70% stamina. Health potions apply instant healing and regeneration. Stamina potions use their native instant effect. Antidote removes ordinary and stacked poison and applies immunity. A lesser or small potion returns a small empty bottle. Other potions and antidote return an ordinary empty bottle. If the bottle cannot fit, no dose is taken.

All fitted doses share a three-second delay per player. Health and stamina potions additionally wait 15 and 30 seconds respectively. A manual native potion attempt reserves its category for that time plus two seconds for drinking, even if interrupted. The fitting prevents a native drink of the same category during its own potion cooldown.

**Poison myself** on Advanced Feeding requires the explicit permission `stowage.services.harmful`, a clicked slot containing a glowing mushroom, a warning and a second deliberate click. It applies two seconds of poison to the user. It is never automatic. Decorative potions and unknown consumable scripts are unsupported.

### Personal potion rules

Select **Consumables** and cycle the top button to **Item conditions**. Start with matching, unprotected stock. Choose a potion in cargo, then cycle the condition on the left. The small bottle icons show the items on your list. Click an icon to check its rule. After stopping auto, choose **Never** or right-click the icon to remove it even after the last dose has gone.

- **Health below** starts at 75%. Use **−** and **+** to change it in five-point steps between 5% and 100%. The condition uses a strict comparison.
- Other triggers include sprinting, being under water, burning, falling far, mining and a negative effect. For an antidote with **Negative effect**, only a recognised poison qualifies.
- **Always** can spend every matching dose, one per cooldown. Keep it off unless you want that behaviour.

Choose **Preview** for a one-off dose. To save the list for automatic use, choose **Enable auto** and confirm. Rules apply to you and this fitting only. They never grant permission to another viewer. Stop automatic use before replacing a list. A separate common filter, a protected slot, a full inventory with no room for a bottle, or a revoked claim can still block a dose. The original single-condition choices remain available.

Each rule names a plain restorative potion or antidote. Basic fittings accept four rules and advanced fittings eight. A rule can also name an add-on serving that meets the requirements below. Harmful food and arbitrary item scripts stay outside this list.

### Add-on servings

A server add-on can register its own plain consumable through `com.hytaleinfinite.api.entity.ServiceDose`. It declares the item, one **FOOD**, **HEALTH** or **STAMINA** use, a named native restorative effect and optionally one empty container. The item must be consumable and unmodified. The effect must increase the relevant stat, last at most 0.2 seconds and have no damage calculator, debuff flag or separate stat modifiers. An ambiguous registration, missing effect, missing container or unrecognised script cannot authorise a dose. Unregister on shutdown with the returned callback.

For automatic use, put an add-on sample on the fitting's **Exact stack** or **Item type** allow list before enabling it. A broad filter cannot authorise an automatic add-on dose. For manual use, preview the matching item in the ordinary way. Before confirming, make room for the empty vessel even if another matching potion remains in the stack. The same health or stamina cooldown applies to the add-on and native potions. If you change your mind after reconnecting, open **Consumables** and choose **Stop auto**.

## Filtered disposal · U04

On a Disposal or Advanced Disposal fitting choose an allow list and one or more intake sources. **Manual** covers hand deposits, **Collector** covers Pickup and Magnet, and **Ports** covers machines and controllers on stores or placed packs. **Overflow only** keeps everything that can fit. **Discard all matches** can delete an entire matching delivery even in an empty host. Selecting that mode switches **Ports** off. Enabling **Ports** switches back to overflow only. Review the comparison, samples, source and scope, then use the separate **Confirm deletion** control. A second review click cancels. Changing settings or moving the fitting disarms it.

**Deletion is permanent.** A manual deposit reports how many units it discarded and stored. If there are two spaces in a stack and you offer seven matching items on overflow, five are destroyed. A custom stack needs an identical sample, even when using a broader comparison. Otherwise it goes through ordinary storage and any excess stays at the source. Durable gear, non-stackable items, recognised containers, filled measures and unresolved items are ineligible. The Return Tag and bulk menu commands do not use Stowage disposal. Existing hand and collector permissions never arm a port. Expect a permanent loss warning before confirming a new port rule.

## Portable trades · B07

* **Repair** consumes one chosen kit. Cycle between Iron, Crude, Rare and Goblin. The maximum durability penalty uses the Hytale kit rate of 10%, 20%, 15% or 0% respectively, scaled by the damaged fraction of the item's base durability. The preview gives the exact new maximum. A repair with no gain spends nothing.
* **Rename** takes one fibre. Enter 1–28 characters. The existing item data and description stay with the gear.
* **Combine** spends one plain matching donor and adds its remaining durability up to the target's current maximum. Click the target, then right-click the desired donor. Otherwise the first eligible donor is shown in the preview. Excess durability is lost.
* **Smithy** upgrades a standard tool, weapon or armour piece along Copper → Iron → Thorium → Cobalt → Adamantite where a matching recipe exists. It consumes the base item and the full live crafting bill. A custom display name and the remaining durability fraction carry over. Modified maximum durability, enchantments or other special metadata block this operation.

Field through Iron packs provide smithy tier 1, Gold tier 2 and Cobalt or Adamantite tier 3. The smithy checks actual Workbench, Weapon Bench and Armour Bench recipes, tier access, known recipes and Memories. It accepts unambiguous single-output recipes with fixed item costs and no heat, fuel or special augment requirement. Work is immediate on confirmation. All unused materials remain in cargo.

## Experience · U10

The Experience Pump needs exactly one compatible provider. Rootstock supplies its real personal reserve, level curve, 1,200-point capsules and Mending enchantment. A solo installation offers no invented XP. The ordinary liquid pump and reservoir retain their own fluid rules.

Enter a target level from 0 to 999. **Store surplus XP** fills a capsule down to the target. **Draw XP to target** uses a charged capsule to reach it. **Balance to level** chooses the direction each time. **Mend with surplus XP** spends personal points above the target on eligible Mending gear in cargo. Rootstock restores up to two durability per point and rounds the final point up.

In these four item modes, one operation changes one eligible vessel or piece of equipment in its original slot, so a completely full inventory is fine. A locked limited barrel must accept the resulting vessel. Missing providers, stale account balances, unsupported or altered containers and unchanged targets spend nothing. The pump does not treat ordinary fluids as XP.

### Liquid experience

With a compatible progression mod, cycle the Experience Pump past the four item modes. Clear any item filter first. The target field still takes a **level**. The preview shows personal points before and after, the provider's rate and the exact volume change.

| Operation | Effect |
| --- | --- |
| **Store XP in tank** | Deposit personal points above the level target. |
| **Draw XP from tank** | Spend the matching liquid up to the level target. |
| **Balance XP with tank** | Choose the direction from the current balance each time. |

A pack uses its fitted **Reservoir** first, including when placed. A paused, closed or incompatible fitted reservoir blocks the operation. A placed pack without a reservoir, or a local store, can use the **single tank directly underneath**. The host's bottom and tank's top must permit the transfer, with access for both the player and automation. A connected Stowage cistern column counts as one tank. The pump checks all its members and loaded ends. A tank with ordinary insertion and extraction alone cannot be charged against a player account.

One confirmation or automatic pulse moves at most 1,000 mB, rounded down to whole points. Partial space and fractional balances remain in the tank. Rootstock uses **10 mB per point**. For example, drawing from 0 to level 10 takes 1,600 mB in two operations. Water, another provider's liquid and earlier rates cannot pay. Only one progression provider may be active. A missing provider leaves stored liquid alone.

**Enable auto** asks for confirmation and remembers the specific account provider, rate, tank identity, host, fitting and target. It stops transferring on lost access or replacement of a tank or column member. Use **Stop other host** to clear an old binding before connecting a replacement. Preview again after a change to the volume, target or host. Moving liquid through ordinary pipes never awards personal points by itself.

### Check a Rootstock transfer after restart

Use the seven-mod preview in Hytale: Infinite and an Adventure test world with saving and simulation enabled. Start with zero personal XP and one **Full Experience Capsule** in an Iron Pack. Fit an Experience Pump and an empty Reservoir in the pack. Fit a second Experience Pump in an Iron Barrel directly above an empty Field Cistern. Leave the pumps on their default filters and keep other machines disconnected.

Choose **Fittings**, select the pump and open **Experience**. Enter a level as the target. For each manual transfer, select **Preview**, check the amounts and select **Confirm** once. The table shows the expected balances after each step.

| Action | Personal XP | Cistern | Reservoir |
| --- | ---: | ---: | ---: |
| In the pack, select the capsule and **Draw XP to target** at level 10. | 160 | 0 mB | 0 mB |
| At the barrel, **Store XP in tank** at level 0. | 60 | 1,000 mB | 0 mB |
| Repeat the same deposit with a fresh preview. | 0 | 1,600 mB | 0 mB |
| At the barrel, **Draw XP from tank** at level 10 just once. | 100 | 600 mB | 0 mB |
| Select **Balance XP with tank** at level 5. Choose **Enable auto**, then **Confirm auto**. Close the screen and stay within three blocks until the balance settles. | 55 | 1,050 mB | 0 mB |
| Choose **Stop auto** at the barrel. In the pack, **Store XP in tank** at level 3. | 27 | 1,050 mB | 280 mB |

Place the pack, restart the test server normally and recheck the last row. The capsule should still hold 1,040 XP. At 10 mB per point the cistern holds 105 XP and the pack holds 28 XP in liquid. Together with your 27 personal XP, that accounts for all 1,200 points. If the totals differ, record all four balances before trying another transfer.

### Provider integration

Implement `com.hytaleinfinite.api.entity.ExperienceProvider` in the progression mod. Register the instance on start and run the returned removal callback on shutdown. Use a stable, unique provider name. A saved automatic transfer only runs for its original provider. Implement the personal point lookup and level thresholds, exact vessel inspection and replacement, and a non-mutating repair preview. Return no offer for unsupported items. All operations run on the player's world thread.

The provider's `exchange` must check the expected balance, reserve the replacement and invoke the synchronous host commit once. Roll back the reserve on rejection or exception. Rootstock's `PersonalExperience` implements the contract against `EssenceUse.Reserve` and rejects recursive exchanges. Both the normal Rootstock Mending path and the pump preserve maximum durability.

Liquid support is optional. Return an `ExperienceProvider.Liquid` using the provider's exact stable name and 1–1,000 mB per point. The ID is `InfiniteXP:<provider>:<rate>`. Register only an economy your server controls. A mod that supplies that liquid for free would also supply free experience. No ordinary item, water or currency is registered as a substitute. A different conversion rate yields a different liquid ID.

A compatible tank implements `FluidPort.balance(actor)` and `exchange(actor, expected, fluid, after)`. Supply a persistent physical identity and the exact liquid, amount and capacity. Allocate a fresh identity on placement, including when cloning a block template. Recheck all four values, direction, actor and permission at commit. Return false without mutation if any part fails. Do not implement this with two partial transfers. The provider reserves points and rolls back on refusal. This is a synchronous world-thread contract. A graceful restart is covered. There is no crash journal spanning arbitrary third-party player and chunk files.

See the [independent provider](../../tools/interop/src/main/java/example/interop/Lessons.java), [trial tank](../../tools/interop/src/main/java/example/interop/Bench.java) and [native reserve bridge](../rootstock/src/main/java/com/hytaleinfinite/rootstock/PersonalExperience.java). The Trial items and their deliberately different seven-mB rate are test fixtures.

## Verification on Hytale 0.8.3

`ServiceChecks` exercises the real item codecs with fixture items. It covers level bounds, filters, poison exclusions, Unicode control characters, kit penalties and the JSON player save format. JSON can return small long integers as 32-bit values. The reader widens the known guard masks, unit balance and packed revision without modifying the saved item. Missing fields and fractional masks still fail validation.

`ServiceTests` uses two connected headless players, real custom page events, inventory slots, a claim provider, stocked barrels and the installed server and assets. It covers cancelling a preview, all three anvil actions, recipe access and payment, guarded food, multi-effect meals, permissioned poison, automatic antidote and immunity, stamina, cooldowns, a full bottle return, denied automation, missing and real providers, failed XP commits, Mending and actual player storage after restart.

The original family fixture accounts for all 1,200 points after restart, with 1,141 in the carried capsule, 28 in the barrel, 27 in personal XP and four spent to restore seven durability.

`ServiceTrials` uses a separate account and reopens it after the server restarts. It tests a full container return, a rejected negative effect, the native interaction chain start in each cooldown direction, activation and revocation, access denied between preview and payment, a changed level, a replaced tank, ordinary water, a foreign currency and a stopped add-on port. The independent recipe uses the real pre- and post-craft events. The pearl overflow test keeps 17 in a full barrel and leaves the custom item with its owner.

| Account | Starting stock | Personal points | Tank below the barrel | Pack reservoir | Other stock |
| --- | --- | ---: | ---: | ---: | --- |
| Rootstock | 1,200 points in one capsule | 27 | 1,050 mB | 280 mB | 1,040 points left in the capsule |
| Trial | One award of 211 points | 30 | 777 mB | 140 mB | No capsule |

The 1,250 mB Trial tank accepts 994 mB and then 252 mB. The remaining four mB of space cannot accept a seven-mB point. Drawing and balancing leave the amounts in the table. A stopped binding is checked in player storage again after disconnecting.

The local inventory suite passed 8,093 checks, including registration lifetimes, capacity calculations, locked empty cells, split or reordered banks and marked collector overflow. The server trials exercise real custom page events with headless clients. They do not establish graphical layout, translations in other languages or the client's drinking animation.

### Full server results

See the [preview .4 results and commands](../../docs/stowage/development.md#preview-4) for the packaged builds. With API and Stowage alone the pump refused payment and the tank stayed empty. With Rootstock or the independent provider the [service tests](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/ServiceTrials.java) checked the saved account and both tanks again after restart.

The table below records the earlier tests before [integration of the service changes](https://github.com/404Developer/infinite-mods/commit/ac85405ecda1ab5c5d0ed5a41baae3c708bddd39). All three isolated 0.8.3 installations used the same Stowage jar for that pass. The counts include the wider Stowage suite. Each second boot reopened the first boot's world and player data with the same set of jars. Each process exited successfully with strict asset and plugin validation.

| Installation | First boot | Restart |
| --- | ---: | ---: |
| Standalone with Infinite API | 3,385 | 306 |
| Family with Rootstock, Circuitry, Kinetic, Signals and Glyph | 5,725 | 586 |
| Independent Trial add-on | 3,623 | 348 |
