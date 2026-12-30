# Pack colours and frame pieces

## Wear two colours

Open a carried or worn pack and choose **Fittings**. Click **Body** for the cloth or **Trim** for the binding and harness. Each click advances that swatch and updates the combined bill. **Apply** spends only the ingredients for the surfaces that will change. Close the panel to abandon an unconfirmed choice. Lift a placed pack before changing its colours.

| Iron Pack | Madder body | Indigo trim | Both |
| --- | --- | --- | --- |
| ![Original Iron Pack](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Iron_Pack.png) | ![Madder cloth](src/main/resources/Common/Icons/ItemsGenerated/Stowage_Iron_Red_Pack.png) | ![Original cloth with Indigo binding](src/main/resources/Common/Icons/ItemsGenerated/Canvas/Stowage_Iron_Pack_TrimBlue.png) | ![Madder cloth with Indigo binding](src/main/resources/Common/Icons/ItemsGenerated/Canvas/Stowage_Iron_Red_Pack_TrimBlue.png) |

| Swatch | Cost for one changed surface |
| --- | --- |
| Original | 1 Fibre |
| Madder | 1 common red flower |
| Saffron | 1 common yellow flower |
| Indigo | 1 common blue flower |
| Amber | 1 common red and 1 common yellow flower |
| Fern | 1 common yellow and 1 common blue flower |
| Heather | 1 common red and 1 common blue flower |

For example, a plain pack with Amber cloth and Heather binding needs two red flowers, one yellow and one blue. Use plain materials from your hotbar or inventory. A labelled flower stays with you. If one ingredient is missing, the whole order waits.

To wash just the cloth, set **Body** to **Original**, leave **Trim** as it is and confirm. Selecting **Original** on both shows **Wash**. You pay one Fibre for each surface actually washed. Reapplying the same colours is free.

All six tiers have 49 combinations. The pack keeps its name, contents, protected slots, fittings and identity through colouring, upgrading, equipping and placement. Use the normal Workbench recipe for a Field Pack and the existing kits to upgrade it.

## Frame a drawer

1. Hold a **Finishing Brush** at a **Finishing Bench**. Choose **Timber frames** and then **Frame pieces**.
2. Cycle **Sides**, **Front** and **Dividers** independently through Lightwood, Blackwood and Redwood. The preview starts with Lightwood sides, a Redwood face and Blackwood dividers. **Back to one timber** returns to the eleven whole-frame timbers.
3. **Save** puts the design on the brush for free. Use **Secondary** on a store to inspect the quote. **Apply** takes one matching plank per changed part. For example, switching just Blackwood dividers to Redwood takes one Redwood plank. A remembered sample, lock or filled compartment stays in place.
4. For a wash, save the bench's **Wash** design and apply it at the store. Each changed piece takes one Fibre.

The three-piece design works on normal, liquid, compacting and Echo drawers, limited barrels, the Armoury, controller, access and I/O blocks, connectors and Wall Links. The front of a liquid drawer is the frame around its gauge. Its glass, markings and taps stay legible. Use a whole frame or body and trim for a chest or free-standing cistern.

The **Barrel inlay** palette remains separate for general barrels. The staves, head, lower hoop, centre hoop, upper hoop, clinches and badge each take Lightwood or Blackwood. **Reverse all** swaps the two timbers on the seven pieces. Both barrel profiles support all 128 patterns.

## Paint a route

The controller opens on **Linked stores**. It keeps its own finish until you select **Controller only**. A bound access point can also reach the group. Painting an unbound one grants no connection. A divided drawer is one physical frame, even with several contents. The quote skips incompatible shapes and lists the number skipped.

Use **Refresh** after changing the route or its stock. The brush checks the loaded blocks, access, current hand and materials before committing. A failed payment or a revoked claim during payment leaves the group unchanged. Returned materials may go into the main inventory.

## Save and asset details

The original 42 pack IDs retain their original trim. A new trim uses a native item state, for example `*Stowage_Iron_Red_Pack_State_TrimBlue`. Each state inherits the original pack's equipment model and uses the same cloth texture on its folded placement. No dye adds a Workbench output. Old brush and store finish codes remain valid. `Panels_LRB` records the initials of the side, front and divider timbers in that order.

These are original painted models with a bounded palette. The 42 compatible block shapes share 27 additional textures. Eleven woods independently selectable on every one of seven barrel pieces would need 19,487,171 states for just one profile in this representation. In a local 0.8.3 encoder probe, even an empty indexed block used 281 bytes. That single palette would exceed the 1,677,721,600-byte block packet limit before model or texture names. The three drawer timbers are a design choice that keeps the download small.

## Verification on Hytale 0.8.3

* The generator checks that changing trim leaves the canvas and unrelated faces alone, preserves worn and folded texture coordinates and produces distinct icons and skins. It checks each panel's correspondence to the old finish for pricing.
* `CanvasChecks` exercises all 294 shells against every body and trim choice. `FinishChecks` checks brush codes, costs, malformed plans, packing and filled liquid drawers.
* `AppearanceTests` and `PanelTests` exercise the menus on a disposable server. They cover a kit on a loaded pack, reconnect while worn, a one-sided wash, placement, recovery, a stale port, short payment, a permission change during payment and persistence through a second boot.
* The complete family run passed 14,555 checks on the first boot and 939 on the second. A further focused run passed 549 and 8. It turned a loaded drawer, both presses and a filled liquid drawer through all 64 native rotation tuples, and checked the four horizontal orientations on the Armoury, controller and access point. The upward-facing drawers retained their finishes on restart.
* The strict family login passed 2,259 checks across 52 asset packets. All 294 shells kept their portable storage tag even when empty. Only the plain Field Pack appeared as a recipe output. The block packet used 436,937,760 bytes and items used 11,707,342 bytes. Across all 52 packets, the total increased by 1,411,905 bytes. The menu atlas used 17,573,051 of 25,165,824 pixels, unchanged.

### Trim loading across restarts

An earlier development build sometimes loaded a trim before the matching
folded block. The server then logged a missing parent, which could leave
that appearance without its usual interaction and collision settings.
The generator now writes the complete placed block for every trim, including
its own paid identity, solid material, non-air group and Use action. The
game can resolve the built-in base before loading any pack. Worn attachments
continue to come from the matching item.

One comparison boot used 126 old and 126 revised definitions. Only the old
half logged missing parents, one per definition. Both corrected builds passed
strict asset loading. The seven-mod login passed 2,553 checks, including
rotation, interaction, gathering and hitboxes for all 294 pack appearances.

The checks cover server behaviour, converted assets and generated previews. Connected-client appearance, fit on different avatars and input feel still need a visual pass.
