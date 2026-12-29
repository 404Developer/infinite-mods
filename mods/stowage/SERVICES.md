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

1. Choose **Fittings**, then select the installed socket. Feeding, Consumables and Experience accept the usual allow or deny filters. Click a sample in cargo, pockets or on the belt. A basic filter holds four samples and its advanced version holds nine.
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

## Portable trades · B07

* **Repair** consumes one chosen kit. Cycle between Iron, Crude, Rare and Goblin. The maximum durability penalty uses the Hytale kit rate of 10%, 20%, 15% or 0% respectively, scaled by the damaged fraction of the item's base durability. The preview gives the exact new maximum. A repair with no gain spends nothing.
* **Rename** takes one fibre. Enter 1–28 characters. The existing item data and description stay with the gear.
* **Combine** spends one plain matching donor and adds its remaining durability up to the target's current maximum. Click the target, then right-click the desired donor. Otherwise the first eligible donor is shown in the preview. Excess durability is lost.
* **Smithy** upgrades a standard tool, weapon or armour piece along Copper → Iron → Thorium → Cobalt → Adamantite where a matching recipe exists. It consumes the base item and the full live crafting bill. A custom display name and the remaining durability fraction carry over. Modified maximum durability, enchantments or other special metadata block this operation.

Field through Iron packs provide smithy tier 1, Gold tier 2 and Cobalt or Adamantite tier 3. The smithy checks actual Workbench, Weapon Bench and Armour Bench recipes, tier access, known recipes and Memories. It accepts unambiguous single-output recipes with fixed item costs and no heat, fuel or special augment requirement. Work is immediate on confirmation. All unused materials remain in cargo.

## Experience · U10

The Experience Pump needs exactly one compatible provider. Rootstock supplies its real personal reserve, level curve, 1,200-point capsules and Mending enchantment. A solo installation offers no invented XP. The ordinary liquid pump and reservoir retain their own fluid rules.

Enter a target level from 0 to 999. **Store surplus XP** fills a capsule down to the target. **Draw XP to target** uses a charged capsule to reach it. **Balance to level** chooses the direction each time. **Mend with surplus XP** spends personal points above the target on eligible Mending gear in cargo. Rootstock restores up to two durability per point and rounds the final point up.

One operation changes one eligible vessel or piece of equipment in its original slot, so a completely full inventory is fine. A locked limited barrel must accept the resulting vessel. Missing providers, stale account balances, unsupported or altered containers and unchanged targets spend nothing. The pump does not treat ordinary fluids as XP.

### Provider integration

Implement `com.hytaleinfinite.api.entity.ExperienceProvider` in the progression mod. Register the instance on start and run the returned removal callback on shutdown. Use a stable, unique provider name. A saved automatic transfer only runs for its original provider. Implement the personal point lookup and level thresholds, exact vessel inspection and replacement, and a non-mutating repair preview. Return no offer for unsupported items. All operations run on the player's world thread.

The provider's `exchange` must check the expected balance, reserve the replacement and invoke the synchronous host commit once. Roll back the reserve on rejection or exception. Rootstock's `PersonalExperience` implements the contract against `EssenceUse.Reserve` and rejects recursive exchanges. Both the normal Rootstock Mending path and the pump preserve maximum durability.

## Verification on Hytale 0.8.3

`ServiceChecks` exercises the real item codecs with fixture items. It covers level bounds, filters, poison exclusions, Unicode control characters, kit penalties and the JSON player save format. JSON can return small long integers as 32-bit values. The reader widens the known guard masks, unit balance and packed revision without modifying the saved item. Missing fields and fractional masks still fail validation.

`ServiceTests` uses two connected headless players, real custom page events, inventory slots, a claim provider, stocked barrels and the installed server and assets. It covers cancelling a preview, all three anvil actions, recipe access and payment, guarded food, multi-effect meals, permissioned poison, automatic antidote and immunity, stamina, cooldowns, a full bottle return, denied automation, missing and real providers, failed XP commits, Mending and actual player storage after restart.

The 205-item full family run passed 1,802 live checks and 288 restart checks. Focused runs with explicit donor selection, the saved provider name and the automatic cure case passed 54 live and 5 restart checks standalone and 75 live and 8 restart checks with companions. The family fixture accounts for all 1,200 points after restart, with 1,141 in the carried capsule, 28 in the barrel, 27 in personal XP and 4 spent to restore 7 durability. The latest offline suite passed 6,190 checks. Visual checks covered the generated models and assets. These tests do not assess the screen's appearance in a graphical client.
