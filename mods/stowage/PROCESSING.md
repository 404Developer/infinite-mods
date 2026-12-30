# Processing in Stowage

Make a batch from the cargo of a chest, barrel, limited barrel, Travel Trunk or pack. Each fitting remembers one recipe and its material choices. A paired chest uses the selected half. A placed pack uses its own contents. Controllers, shared channels, drawer hardware and the Armoury cannot run these jobs.

Start a pack order before nesting it. A running job can continue inside an unprotected child when the server allows [nested fittings](SERVER.md). It pays for materials and credits products inside that child. Protect its slot in the parent to suspend work without spending fuel. Take the child out to edit the job.

## Build and install

Craft the fittings under **Workbench → Tinkering**. Use an empty fitting socket on the host. Open **Fittings** and click the item in your inventory, or use Secondary with the fitting on a compatible block. Select the socket and choose **Recipes**. A manual and an automatic version occupy the same role, so you can install only one of that pair.

| Fitting | Item ID | Recipe | What it does |
| --- | --- | --- | --- |
| ![Crafting Grid](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Crafting_Grid.png) | `Stowage_Crafting_Grid` | Blank Fitting, Workbench, 2 light leather | One Fieldcraft or tier-one Workbench batch |
| ![Stonecutter](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Stonecutter.png) | `Stowage_Stonecutter` | Blank Fitting, Builder’s Workbench, 3 iron bars | One stone product from Builders |
| ![Furnace](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Furnace.png) | `Stowage_Furnace` | Blank Fitting, Furnace, 2 copper bars | One timed tier-one Furnace batch |
| ![Smoker](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Smoker.png) | `Stowage_Smoker` | Blank Fitting, Campfire, 2 iron bars | One timed Campfire batch |
| ![Blast Furnace](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Blast_Furnace.png) | `Stowage_Blast_Furnace` | Stowage Furnace fitting, 5 bars each of copper, iron, thorium and cobalt | One ore-to-bar batch at tier-two Furnace speed |
| ![Automatic Furnace](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Automatic_Furnace.png) | `Stowage_Automatic_Furnace` | Stowage Furnace fitting, 2 gold bars, 1 blue crystal | Once or repeat smelting |
| ![Automatic Smoker](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Automatic_Smoker.png) | `Stowage_Automatic_Smoker` | Stowage Smoker fitting, 2 gold bars, 1 blue crystal | Once or repeat cooking |
| ![Automatic Blast Furnace](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Automatic_Blast_Furnace.png) | `Stowage_Automatic_Blast_Furnace` | Stowage Blast Furnace fitting, 2 gold bars, 1 blue crystal | Once or repeat ore-to-bar smelting |

## Keep a recipe

1. Type part of a product or material identifier in **Find**, for example `bench builders`, `stone brick stairs` or `ore copper`. Spaces and underscores work alike. Use **<** and **>** to page through the matches. Clicking a plain sample in cargo, storage or the hotbar finds recipes using that item.
2. Read the ingredients and quantities in the nine cells on the left. The cells follow the native recipe’s ingredient order. Each is a sample and can stand for a resource group. The right side shows the products and any returns.
3. To insist on a particular wood, stone or other material, click its cell, then click a matching item. This saves the recipe with that material pinned. Right-click the cell to release the pin. With no pin the fitting may mix acceptable materials from several slots.
4. Press **Keep grid** to remember the current recipe. The fitting keeps its choices when removed. **Clear grid** forgets the recipe and pins. Your chosen fuel and previously paid heat stay with the fitting.

For example, start with two oak trunks in a pack. Put another four trunks and three rocks in your storage. Find `bench builders` with the Crafting Grid, pin the trunk cell to oak and choose **Pack missing**. Check the seven-item delivery and confirm. **Make once** and a second click to confirm turn the six trunks and three rocks into one Builder’s Workbench.

**Pack missing** takes only the shortfall for one batch, including fuel. The complete delivery must fit. Storage supplies the costs. Equipment and hotbar samples are never taken. On packs, **Add to list** sets ordinary packing targets for a batch, retaining any higher targets. It moves no stock. Choose specific samples first if the suggested resource example is unsuitable. A list has nine entries and each target must fit one native stack.

## Fire and time

Several recipes can make the same bar. With Circuitry and Kinetic installed, searching for `bar silver` also finds recipes for dust and crushed silver. Click a silver ore sample or type `ore silver` to select the four-second ore recipe. Check the left grid and time before confirming.

Right-click a valid fuel sample to change the default charcoal. The host must contain the selected fuel. **Make once** starts one quoted batch after confirmation. For timed work, stay in the same world within eight blocks of the station or keep the pack with you. Closing the page is fine.

The .4 preview runs carried jobs in the active outer pack only. In the local revision each eligible carried pack can work. A nested pack also needs an active nesting fitting, an unprotected slot and `NestedFittings` enabled on the server. Each job pays from its own inventory. Protecting an inner smoker suspends it. In the two-boot test it resumed after release and spent two fish and one stick for two meals.

**Repeat** on the three automatic fittings asks for confirmation. It can wait for the selected materials, fuel or an output space. A placed station can repeat without the player present. **Stop** cancels the unfinished batch and keeps its recipe. Pause in **Fittings** to suspend the order with its time intact. During a job, the saved fitting must be in its original host. If you move it to another host, stop and start again.

| Example with sticks | Time on the installed 0.8.3 data | First batch from cold |
| --- | --- | --- |
| Copper ore in a Furnace | 10 seconds | 3 sticks, 1 copper bar, 1 charcoal returned, 2 seconds of heat left |
| Copper ore in a Blast Furnace | 7 seconds | 2 sticks, 1 copper bar, 1 charcoal returned, 1 second left |
| Raw fish in a Smoker | 2 seconds | 1 stick, 1 grilled fish, 2 seconds left for a second fish |

The server reads each fuel’s quality, the bench’s tier modifier and its extra-output rules. Two eligible sticks give a charcoal return. Charcoal used as fuel does not earn more charcoal. Heat and the count towards a return carry across batches. Progress uses half-second pulses and rounds the finish up to a pulse. For example, tier-two silver takes 2.8 seconds of fuel and finishes after three loaded seconds. A newly confirmed job starts timing at the next pulse. There is no offline catch-up.

## What can stop a batch

- A protected, reserved, excluded or compressed slot is unavailable. Use ordinary unmodified materials. Tools, weapons, armour, fitted items, payloads and nested bags cannot supply ingredients. Input and output filters still apply. The fire fitting’s own filter tests ingredients, with fuel chosen separately.
- All inputs, fuel, returns and products must fit one local transaction. Until delivery, the contents stay in their normal slots and other permitted users and ports can move them. A missing input, an extra return that will not fit, an unavailable host or a revoked claim stalls progress. Supply the missing material or make space and the fitting will retry.
- A placed repeat order needs the owner’s permission and machine access on the whole block, with both directions open on all sides. A manual order uses player access. The fitting does not pull from connected stores or bypass another machine’s ports.
- A recipe or fuel definition change can invalidate the recorded price. Stop and reselect the recipe. Stale previews are checked again before payment. The final exchange saves the fitting, remaining heat and cargo together.

## Hytale 0.8.3 compatibility

The grid covers Fieldcraft and ordinary tier-one Workbench recipes with up to nine ingredient entries. Stonecutting uses the Builders bench’s crafting and structural recipes for `Rock_` products. The smoker uses Campfire recipes. The blast fitting restricts the tier-two Furnace to one `Ore_` input producing an `Ingredient_Bar_` item. The installed game has no separate native smoker or blast bench.

Only deterministic recipes with a primary product first and up to six declared products are offered. The full return display has ten slots. Special heat flags, explicit fuel ingredients, augment requirements, input metadata, invalid stock, oversized products and probabilistic yields are excluded. Fires require positive processing time. The upper bound is ten minutes per batch. Knowledge and memory requirements are checked for the player. Repeat work requires an unrestricted recipe.

Manual completion fires Hytale’s cancellable `CraftRecipeEvent.Pre` before payment and one `CraftRecipeEvent.Post` afterwards. Compatible mods can use the successful event for progression. Repeat orders grant no player events. The installed recipe data supplies no experience award and Rootstock’s account provider defines no crafting tariff. Stowage awards no invented points. The [Experience Pump](SERVICES.md) remains separate.

### Recipe add-ons and progression

Add a deterministic recipe to a supported native bench with a normal primary result and explicit costs. The grid reads the server's recipe data. Only plain, eligible ingredients count. A custom item with the same ID but extra data is left alone. Manual jobs deliver a single completed batch per event, including jobs that had to wait for heat. A listener can veto the pre-event. A progression provider should award points only on the successful post-event. It decides which recipes pay and how much.

The independent [Trial add-on](../../tools/interop/src/main/java/example/interop/Lessons.java) exercises this path on 0.8.3. Its Workbench recipe makes one `Trial_Lens` from three `Trial_Pearl`. With a `Trial_Stopper` in the last belt slot the craft is cancelled. Remove it and use the **Crafting Grid**, search for **trial lens**, then confirm one batch. The add-on awards 211 points once. A fourth pearl marked by its maker remains intact. These items and this tariff exist only in the interoperability test mod.

## Verification on Hytale 0.8.3

The inventory suite exercises saved orders on all six pack tiers, role conflicts, stopped and repeating orders, malformed metadata and ingredient rejection. The two-player processing trial uses real custom page events and sided item ports. It checks retained samples and packing, a cancelled cut, two simultaneous quotes for one brick, protected stock, nesting, a closed side, claim revocation, a full host, heat carry-over, fuel returns and exact material balances. A separate section is saved and unloaded during a placed-pack job. A second server boot checks the saved progress of a loaded automatic furnace and the final bar and charcoal.

The [full service pass](SERVICES.md#full-server-results) includes the independent add-on's 3,623 first-boot checks and 348 restart checks. The veto kept three plain pearls and awarded zero points. The retry produced one lens, preserved the marked ingredient and left exactly one award in the saved account. The in-flight furnace also completed through restart with each installation.

The isolated processing run passed 83 checks on the first boot and three on the second. The 213-item processing build passed 1,793 checks alone and 262 after restart. With all five companions, the repeat passed 1,892 and 291 after selecting the silver recipe by input. Both runs used the same Stowage jar and matching 0.8.3 assets. These headless trials exercise menus and server transactions. The rendered client still needs checking.

The expanded Gradle inventory suite passed 8,093 checks. Carried visuals, translations, particles and the UI atlas passed. The page reuses the existing slot image, leaving the atlas at 66,700,776 of 67,108,864 pixels. The eight item models, textures and icons come from [the processing generator](../../tools/art/stowage_processing.py).
