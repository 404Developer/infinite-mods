# Stowage · compatibility plan

[Design review](README.md) · [Gameplay coverage](coverage.md) · **18 integration checks with server evidence**

The [development build](development.md#interfaces-for-other-mods) exposes sided item ports, liquid ports and a read-only catalogue of physical stores. A placed pack can transfer eligible cargo. Lifting it closes the port. The partner trials below cover more than those interfaces. A simulated consumer can test identity and variant handling. Only a run with the actual partner can close its trial.

The [Field Guide checklist](https://github.com/404Developer/infinite-docs/blob/feature/stowage/Stowage-Coverage.md) separates the tested server behaviour from open acceptance checks. I03, I09 and I10 include an independent test provider. Those trials cannot certify a different add-on or server policy.

The [workshop runs](development.md#verification-and-handover) include conversion, lifting, packing, automation and reboot. The current installation has matching Hytale 0.8.3 assets. The integrated Lattice test uses a separate checkout. The table below records remaining work on each partner.

## What players should be able to do

Put one storage bus against the Store Controller. A network terminal should see the permitted contents of the drawer wall, supply a crafting job and return the output. Disconnect the cable and open the same drawers by hand. No migration, no second copy of the items and no power requirement for the drawers.

**Release checked.** [Pack 0.0.10](https://github.com/404Developer/hytale-infinite/blob/46f3360b18a03665658cec9bad68e4cdad76d44d/packs/hytale-infinite/pack.json) ships [Infinite 0.9.0](https://github.com/404Developer/infinite-mods/releases/tag/v0.9.0) for Hytale 0.8.x. The [Field Guide](https://github.com/404Developer/infinite-docs/blob/6402a7c28f983fba07dc331dd768d4d37574f914/README.md) lists API, Kinetic, Circuitry, Signals, Rootstock and Glyph. The new Stowage design calls its portable box the **Travel Trunk** to distinguish it from Glyph's 27-slot [Field Case](https://github.com/404Developer/infinite-mods/blob/8e7fccecc2dcba3f9ca8cf0865a257498f248bdd/mods/glyph/README.md#L163-L175) and Circuitry's Carry Case.

**Lattice is the pack's Applied Energistics 2 project.** The [development branch at 4b724e0d8](https://github.com/404Developer/infinite-mods/commit/4b724e0d8744f428bef2fb580218601b732157e7) contains Lattice 0.1.0. Testing uses a separate combined branch with partner-side changes. The released pack remains unchanged.

## Use the existing ports first

| Surface | What Worker should expose | Limits and checks |
| --- | --- | --- |
| Containers and machines | Both provide and discover sided [item ports](https://github.com/404Developer/infinite-mods/blob/8e7fccecc2dcba3f9ca8cf0865a257498f248bdd/api/src/main/java/com/hytaleinfinite/api/item/ItemPort.java) through [ItemLookup](https://github.com/404Developer/infinite-mods/blob/8e7fccecc2dcba3f9ca8cf0865a257498f248bdd/api/src/main/java/com/hytaleinfinite/api/item/ItemLookup.java). Support native chests, processing benches and third-party providers. | Query the actual face after rotation. A whole-block lookup must respect protections. Generic pulls use `outputsOnly()`. Simulate in order with `canInsertAll` where supported and use `previewInsertFrom` for dependent trays. Commit only what fits. |
| Liquids and energy | Use [FluidPorts](https://github.com/404Developer/infinite-mods/blob/8e7fccecc2dcba3f9ca8cf0865a257498f248bdd/api/src/main/java/com/hytaleinfinite/api/fluid/FluidPorts.java) for every accessible reservoir, [FluidLookup.findAll](https://github.com/404Developer/infinite-mods/blob/8e7fccecc2dcba3f9ca8cf0865a257498f248bdd/api/src/main/java/com/hytaleinfinite/api/fluid/FluidLookup.java) for shared faces and the standard energy interfaces for battery fittings. | Keep the preferred single port for simpler pipes. Preserve fluid IDs, mB and per-face direction. Compare reservoir identity, refuse self-transfer and never draw charge from a pack in a player's inventory via a block port. |
| Stock identity | Honour `storageBase`, the 0.9.0 `storageKey` and [parcel storage registration](https://github.com/404Developer/infinite-mods/blob/8e7fccecc2dcba3f9ca8cf0865a257498f248bdd/api/src/main/java/com/hytaleinfinite/api/item/ParcelHandlers.java). Distinct compartments can share coordinates. Two views of one tray share a key. | These local keys help with a transfer. Use persistent store and compartment identities for a network, shared Echo channels and save recovery. An aggregate and its individual members can overlap. Deduplicate at member level without broadening permissions. |
| Lua and automation | Let Glyph discover ordinary item, fluid and energy devices. Use its [optional peripheral extension](https://github.com/404Developer/infinite-mods/blob/8e7fccecc2dcba3f9ca8cf0865a257498f248bdd/mods/glyph/README.md#L317-L329) for a paged, read-only stock list when needed. | [Glyph's generic inventory](https://github.com/404Developer/infinite-mods/blob/8e7fccecc2dcba3f9ca8cf0865a257498f248bdd/mods/glyph/src/main/java/com/hytaleinfinite/glyph/Inventory.java) sees the next output of a port-only machine. Never advertise the entire drawer wall through that one slot. Respect operator settings and claims, and close registrations when the mod unloads. |

### Counted storage in the development builds

Both workshops require **Infinite API 0.10.0**. The released 0.9.0 jar lacks the interfaces used here. Keep the .4 previews separate from the current builds. A searchable terminal uses `ItemPort.stockSources()`, `stockInputs`, `visitStock` and `stockStamp` to discover members, read balances and follow changes. See [counted stock and refunds](../standard.md#counted-stock-and-refunds) for the difference between a paid receipt and a pipe accepting overflow.

- **Discover.** Query a loaded block face with a caller and access context. Return a stable store identity, member identities, supported operations and revision. A drawer exposes itself. A controller or access point exposes its permitted members. Carried or worn packs stay private. A placed pack can opt into automation.
- **List.** Page through exact item variants and fluid IDs. Use wide integer quantities internally and bounded transfers at the game boundary. Separate visible, extractable, reserved and available capacity. A remembered sample with zero items can accept a deposit but supplies no stock. Hide filters, module slots, private contents and virtual samples from crafting.
- **Transfer.** Check the bus filter, face, claim, owner, slot rules and current revision for every attempt. A simulation cannot change stock, mark a sample or run a module. Recheck on the owning world thread, report the actual quantity moved and keep the remainder at its source. Cancel stale requests and prevent duplicate commits after retries.
- **Refresh.** Publish changes after a successful transfer, hand edit, upgrade, link, access change, placement, unload or removal. Batch changes by revision. On a gap, rescan the affected pages. Release watchers on disconnect. No full-wall scan each tick and no forced chunk loads.
- **Keep ownership clear.** Stowage maintains the physical stores and local routing. The network mod owns bus selection, power, priorities, cells, terminals and crafting jobs. Reject routes back into the originating network. Other mods can implement the same public interface without depending on Stowage internals.

### Stock above a native stack

The [stack trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageScaleTests.java) stores 97 copper at a 25-item native limit. An ordinary pipe takes 25 and a lower-capacity fitting refuses to replace the installed one with 72 still present. After switching to Extreme, a right-click takes one. A counted insertion of another 2,147,483,647 must leave 2,147,483,718 in the catalogue. Exercise the same requests through the actual partner network before marking a network trial verified.

The separate placed pack test counts only unprotected slots. Verify 90 in, a counted 45 out and another 25 by ordinary pipe. The resulting 20 should remain after restart. With a Compactor fitted in a second pack, a packing list for nine bars must leave the exact nine bars in that pack after a repeated confirmation.

A [Compression group](../../mods/stowage/README.md#link-slots-with-compression) consumes consecutive physical slots. It exposes only its lowest form to automated extraction and catalogue enumeration. The other views on the screen are alternative prices. For a registered recipe, keep its ID, ordered forms and ratios stable. If they change, the old group stays frozen until the provider restores them. The [partner tests](../../mods/stowage/src/inventoryChecks/java/com/hytaleinfinite/stowage/CompressionChecks.java) remove a conversion and change its price before restoring it.

## Pack and third-party trials

**Reproduce the evidence.** [Family workshop](../../mods/stowage/PARTNERS.md) covers the five pack companions. [Add-on trials](../../mods/stowage/INTEROP.md) use a separately compiled plugin plus native inventories. [Migration](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageMigration.java) exercises fully separate save copies. Treat those results as evidence for the named providers only.

**29 December 2026 · Hytale 0.8.3.** In the [workshop](development.md#verification-and-handover), all five companion mods supplied items that survived a restart. A Glyph Rover removed one copper and a Circuitry Item Pipe returned it. Overlapping Kinetic Stock Links counted seven copper in a drawer and four in a chest once. An order for twelve moved nothing. An order for eleven emptied both stores. The trial also checked denied access, a full drawer signal and nesting exclusions. A [Rootstock experience trial](../../mods/stowage/SERVICES.md#verification-on-hytale-083) accounted for all 1,200 points across two vessels, a player's account and a repair. These observations cover part of the wider trials below.

| ID | Build or partner | Required result |
| --- | --- | --- |
| I01 | API and Stowage alone | Start a fresh world. Craft, fill, dye, upgrade, pack and reopen every base family. No missing classes, dead recipes, optional materials or inaccessible controls. |
| I02 | Native game and third-party ports | Try a native chest and furnace, then an independent test mod using only public item, fluid and energy interfaces. Push and pull both ways where allowed. Rotate, close a face and replace the block. Old handles stop working. |
| I03 | Third-party content and add-ons | Store foreign items with two different data variants and a custom fluid. Retain names, durability, attachments and nonstandard stack limits. Match filters by ID, source, tag and exact variant. Allow add-ons to supply reversible recipes, finishes and module definitions with namespaced IDs and explicit host restrictions. |
| I04 | Kinetic | Feed a drawer via chute and funnel. Connect two Stock Links to overlapping views. One parcel request withdraws once. Test a moving build and a vault. Where relocation is unsafe, refuse the move intact and explain why. |
| I05 | Circuitry | Pipe items and two different fluids through filtered ducts. Charge a fitted cell through the allowed side. Compare the Machine Reader, Probe and GUI during a partial fill. Test the Utility Pack and Carry Case beside Stowage equipment. |
| I06 | Signals | Check Hopper, Comparator and per-face outputs at empty, partial and full capacity. Test the optional bundled channel mapping with Glyph. Changing one channel must leave the others alone. |
| I07 | Rootstock | Feed harvested essence to a locked sample and return exactly the requested seeds. Verify the pack's 117 crops and the seven optional [Lattice crops](https://github.com/404Developer/infinite-docs/blob/6402a7c28f983fba07dc331dd768d4d37574f914/README.md#rootstock) separately. Retain the Glyph Paper and Ink recipes. |
| I08 | Glyph Terminal and Rover | Discover the controller over a Link Port. List distinct variants, move stock using permitted push and pull methods, read fluid amounts and display a low-stock alert. Test Rover deposit and collection. A denied operation moves zero. Aim two ports at the same slot and check they cannot move stock into itself. |
| I09 | Portable and nested inventories | Check Glyph Field Case, Circuitry Carry Case, Stowage Travel Trunk, backpacks, packed blocks and third-party bags in both directions. Withhold automatic access while carried. Reject unknown nested stores, self-reference, recursive mounts and loops through shared channels. Preserve ordinary cargo. |
| I10 | Server rules and optional mods | Test a claims provider, a recipe viewer and an equipment add-on when available. Check denied users, automated callers, filters and read-only modes. On a copied save, disable and re-enable each optional provider. Preserve unresolved item data and suppress unavailable recipes. If a save cannot be loaded losslessly, block the unsafe operation and document recovery. |

### Portable storage and saves

The [I09 trial](../../mods/stowage/INTEROP.md#recognise-a-native-inventory)
uses an independent dock with a native item inventory. The same combined
view must accept a whole pack in ordinary storage and refuse it inside
the docked bag. The test also changes a bridge declaration between preview
and payment. A stale Return Tag must leave both original items intact.

The [combined branch](https://github.com/404Developer/infinite-mods/tree/a6238bbee928defee080c474f0e5f7653cc2d73a) applies the Lattice intake limit to the machine part of a mixed inventory, including direct moves to a specific slot. The [workshop evidence](development.md#preview-4) records both builds.

For I03, I09 and I10 the test-only partner exercises the development interfaces.
The result applies to the tested declarations and inventory formats.
Repeat the relevant checks with the actual add-ons and claim rules on the
target server before declaring those combinations supported.

### Reproduce a single companion

With matching Hytale 0.8.3 files, run `./gradlew selfTest -PkineticTest=stowageGlyph`.
Replace `stowageGlyph` with `stowageKinetic`, `stowageRootstock`, `stowageSignals` or
`stowageCircuitry`. Each test reopens its own disposable world with the same
jars. The manifest beside the log identifies the exact files. The ordinary
`stowage` and `stowageFamily` suites still cover the minimal and complete
workshops. Each single-companion trial includes an item round trip through a
controller. A successful boot by itself cannot establish every interaction.

[The Glyph trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageGlyphTests.java)
uses actual Lua, two remote inventory paths, a Display and a Rover. It checks
two different pickaxe durabilities, eleven bars split between two stores, a
four-bar push, a two-bar pull, a claim change while the wrapper is held and
a 1,750 mB water reading. Try the [stock alarm](../../mods/stowage/GLYPH.md).
The `stowageGlyphRestricted` suite disables generic listing for both boots.

## Digital storage trials

**30 December 2026 · 216-item workshop.** The [optional Lattice branch](https://github.com/404Developer/infinite-mods/tree/114209113e5237182964e021d331704ff3bedc46) combines Stowage `a96807f75` with Lattice `4b724e0d8` and the integration changes. The strict Hytale 0.8.3 server run passed 3,029 checks and 1,939 on restart. The [trial report](https://github.com/404Developer/infinite-mods/blob/114209113e5237182964e021d331704ff3bedc46/docs/stowage/network-trials.md) covers saved recipes, overlapping buses, liquid faces, permissions and competing requests. All 18 races accounted for the last bar. On each of the 1, 64 and 256 store networks the pipe, Rover, Return Tag and CPU each took a turn to win. A claim change blocked further access. All 1,800 catalogue edits across the two boots were observed.

**Earlier evidence.** [The live link trial](https://github.com/404Developer/infinite-mods/tree/f2c1db4e4af63fe4e9bcb2c696bdf329cb131fa9) passed 1,772 checks and 859 on restart. Unlinking one marked Drawer blocked both directions of a quoted transfer. Relinking and withdrawing three of seven copper left four locally and in the catalogue after restart. In the 18-boot migration, removal and restoration of Lattice used their own copy of the upgraded save.

**29 December 2026 · combined branch tests.** The [extended trial](https://github.com/404Developer/infinite-mods/blob/66cc2799195fd451a42b45df352bf7e9aeed01ef/tools/selftest/src/main/java/com/hytaleinfinite/selftest/StowageLatticeTests.java) at `66cc27991` passed 296 checks and 40 after restart on Hytale 0.8.3. It uses real powered Lattice networks with Stowage `28aecb123`. The separate `feature/stowage-lattice` branch contains changes to how Lattice reads and withdraws stock. The results apply to that combination.

| Trial | Partial evidence |
| --- | --- |
| A01 | The controller and direct drawer originally displayed 18 instead of 11. The corrected network counted seven copper in a drawer and four in a chest once. More buses reached both halves of a pair, two Echo taps, an Armoury and a placed Iron Pack. The pack supplied a counted catalogue of 9,001 copper while its ordinary stack stayed at 25. |
| A02 | A high-priority drawer accepted 40 of 48 copper and the cell accepted eight. A ten-item withdrawal emptied the cell and left 798 in the drawer. At equal priority, an existing match and an empty drawer locked to the sample both took precedence over the cell. |
| A03 | An Import Bus took five copper from a placed pack, leaving three iron. An Export Bus sent exactly five copper to a barrel. A full barrel kept the next three copper on the drive until space opened. A same-network Interface and bus returned no duplicate stock. |
| A04 | An insertion-only bus left an unpaid order waiting. Two-way access allowed a paid order to reserve one copper bar from the drawer and two Fibre from a cell. A competing order failed. Cancellation restored the inputs once. A new paid order was suspended and resumed across restart, producing one Blank Fitting. Its reservation through a Store Controller invalidated a player's Return Tag preview. Confirming twice refreshed the requested bar to zero and left the pack empty. |
| A05 | One copper crate and one bar yielded 82 canonical units. The network exposed only the bars. Withdrawing 81 left one after reboot. Nine requests for nine each on a second drawer also left one. |
| A06 | A powered Import Bus took 250 mB from a cistern holding 1,000 mB. The water reservoir rose from 7,750 to 8,000 mB and the cistern retained 750 mB. The three other cells held 24,000 mB of lava throughout. Two buses on one column saw 9,000 mB and only 7,000 mB free. |
| A07 | The network lost sight of stock under a denied claim. Cutting power or removing a storage bus left 64 torches available locally. A replacement bus restored access while the retired handle remained invalid. |

The API resolves each member with `stockSources()` and `stockInputs(sample)`. Keep each view's permissions and apply the bus filter before counting. Use `visitStock` for exact balances, `insertStock` and `extractStock` for counted transfers, and `FluidLookup.storageKey` when multiple taps reach a single bank. Large offers require explicit `bulkStock()` support. Always charge for the amount actually transferred.

Run A01–A08 with Stowage and **Lattice** together. Keep separate results for any test substitute. The recorded checks cover part of these scenarios. The full trials remain open.

Use the [AE2 storage bus](https://guide.appliedenergistics.org/1.21/items-blocks-machines/storage_bus/), [import, export and priority rules](https://guide.appliedenergistics.org/1.21.1/ae2-mechanics/import-export-storage/) and [autocrafting guide](https://guide.appliedenergistics.org/1.21.1/ae2-mechanics/autocrafting/) as player-behaviour references. Confirm the host's actual terminology and available features at integration time.

| ID | Test | Expected behaviour |
| --- | --- | --- |
| A01 | Mount external stock | Connect a storage bus to one drawer, then to a controller and two access points that include it. The terminal reports the same 64 items once. Disconnect all buses. All 64 stay in the drawer. Repeat for a paired chest, barrel, armoury, placed pack and Echo endpoints. |
| A02 | Route by priority | Give a locked copper drawer higher priority than a cell. With 40 places free, insert 48 copper. The drawer gains 40 and the cell eight. Withdraw ten. The cell supplies eight and the drawer two. Equal priority prefers existing or designated matches. Stowage chooses only among eligible local members. |
| A03 | Move through buses | Import from a placed pack into network storage. Export only filtered supplies to an input face. Test read-only, write-only and two-way access, empty locked drawers, full receivers and an interface feeding itself. A storage bus alone never drains the store. |
| A04 | Craft from physical stock | Request a recipe with inputs in a drawer and a cell. Reserve only extractable quantities, account for competing jobs, consume exactly once and return output and by-products through allowed routes. Cancel, interrupt and restart a job. Release reservations or recover in-flight goods without a second debit. |
| A05 | Compact and share | A balance of 82 units in a 9-to-1 chain can satisfy one request for 81 or nine for nine, leaving one. Never promise all forms simultaneously. Expose one base unit to a simple host. Exclude creative, infinite and destructive paths from ordinary network stock and overflow. |
| A06 | Transfer liquids | Mount a four-reservoir fluid drawer and a connected cistern. Select water while lava is first. A request for 1,000 mB with 250 mB free moves 250 and leaves 750 at source. Reaching one tank through two faces adds no capacity. |
| A07 | Lose power or access | Cut power, unlink a member, revoke a claim, unload a chunk and replace an endpoint. Remove stale entries, reject stale writes and keep local permitted access. Restore the network and check balances and permissions after a restart. |
| A08 | Race and scale | While a player uses the Return Tag, have a pipe, a Glyph script and a crafting job request the last stack. At most one stack leaves. Repeat with 1, 64 and 256 stores. Record idle and busy tick costs, catalogue updates and save size. No periodic full inventory scans. |

## Evidence and handover

**Worker** should run I01–I10 against the applicable builds at each milestone. Use a minimal second mod to exercise the public interface independently. Start A01–A08 with a test double while the network is under development. Retest on the actual partner build and record both revisions, configuration, world type, steps, before and after quantities, test evidence and remaining differences. A test double can verify the interface only.

**Docs Worker** should publish a compatibility table by tested version in the unreleased chapter. Label each row **Planned**, **Test double only**, **Verified**, **Limited** or **Blocked**. Include an illustrated drawer wall with a bus, a Glyph stock display, a priority example and advice for unavailable stock. Distinguish shipped mods from optional ones. Keep a short author guide for third-party port registration and catalogue access.

**Launcher Worker** should verify the then-current pack plus Stowage, and separately test a candidate with the network mod when available. An absent optional partner leaves those checks open. Claim compatibility only for a tested pairing. If both ship together, require real integration results before accepting that bundle. Keep existing worlds, optional choices and rollback covered by the [release plan](README.md#delivery-through-switchyard).
