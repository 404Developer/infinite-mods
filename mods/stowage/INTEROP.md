# Stowage and other mods

[Stowage workshop](README.md) · [Compatibility trials](../../docs/stowage/compatibility.md) · [Infinite API](../../docs/standard.md)

## Connect an inventory

Use the public Infinite API for ordinary transfers. Only an add-on that supplies
Stowage fittings, compaction or finishing designs needs a Stowage dependency.
Register the provider during setup and undo the registration at shutdown. The
[small test plugin](../../tools/interop/src/main/java/example/interop/Interop.java)
has a compile-time dependency on the API alone. Its [rotating bench](../../tools/interop/src/main/java/example/interop/Bench.java)
stores items, liquid and energy even with Stowage absent.

The test provider registers brine in setup with
`FluidContainers.register("Trial:Brine","Brine")`. A tank can keep an opaque
liquid ID. For a digital catalogue or a sample canister, register a stable
key and display name or use a supported game fluid. The [combined Lattice
trial](https://github.com/404Developer/infinite-mods/blob/b61ab14de79bde1c2ec74e7fade1faec1c3ebfe1/docs/stowage/network-trials.md#an-independent-item-and-fluid-provider)
left an unregistered liquid at its source. Once registered, brine reached
the matching tank and resumed moving when the owner lifted a claim.

* Resolve the **world face** touching the pipe. A closed face can return no
  port. Use the lookup on the world thread and recheck before a transfer. A
  component that rotates in place can keep its data while changing its sockets.
  Saved liquid connections check both the component and the local face.
* Preview first. Respect the accepted count and recover any remainder at the
  source. Reject the same physical stock through two paths. Use
  `ItemPort.stockSources()` for catalogues and `storageKey` for identity.
  Preserve metadata, durability and the source item's own stack limit.
* Use `FluidLookup.findAll` for several reservoirs. Compare identities even
  when one side used `find`. Use `FluidLookup.move` for a measured exchange.
  An energy receiver can request payment through `EnergyLookup.payment`.
* Use `MachinePermissions` for the player or automated caller. A cached port
  does not grant access. A dynamic stock stamp needs another read before use.
  Keep the catalogue read-only. See the [Glyph example](GLYPH.md).
* Mark a portable inventory with the `Infinite` tag value `PortableStorage`
  and check `Containers.holdsItems` on every insertion path. A foreign
  container also needs its own nesting guard. An arbitrary private inventory
  hidden in another mod's data has no universal detection mechanism.

When another mod owns the item and a tag is unavailable, a bridge can use the
following declarations in its existing registration scope.

```java
registrations.record(() -> {
    Containers.registerPortable("Trial_Satchel");
    Containers.registerPortable("Trial_Harness", "TrialPocket");
});
```

The Satchel is always portable. A Harness becomes portable only when the
`TrialPocket` field is present at the top of its metadata. The API does not
decode the value. An empty pocket still counts. A bare Harness is equipment.
Keep the bridge installed while these items are in use. Call
`registrations.close()` during shutdown. Declarations from other bridges or an
asset tag still apply. This interface only identifies portable storage.
It gives no permission to open, mount or modify the item.

## Pay for stored units

Use [the API 0.10.0 payment rules](../../docs/standard.md#counted-stock-and-refunds)
when writing a stock ledger, refund or recipe reservation. The two workshops share
one API. Ordinary pipes still respect an armed overflow fitting. A matching offer of
seven copper to a barrel with two spaces can therefore clear all seven from a pipe.
Through `StockTransfer.insert` the same offer credits two. The caller keeps five.
Use the same scope on both the simulated and the actual transfer.

For a tank use `StockTransfer.preserve(tank::amount)` for the count and wrap the
fluid quote and payment too. This keeps a machine's Creative sample private. Use
the [reservation hook](../../docs/standard.md#liquid-payments) for a tank with
an output-only face or old stock above its current limit. Recheck access on the
original face. A successful direct transfer reports only the final accepted mB.

## Recognise a native inventory

A partner may attach a native `ItemStackItemContainer` to an item that
normally has no slots. The travel rules check the **actual stack**. An
empty attached inventory counts. `Containers.holdsItems(stack)` also
recognises a packed block, a fitted Rover and other portable shells. A
bridge should declare its own opaque data as shown above.

* `Containers.hasAttachedInventory(stack)` checks a native configuration,
  a native inventory envelope or a bridge declaration. Stowage uses it
  to refuse a second inventory attached to a shell it already manages.
* `Containers.isPortableSlot(container, slot)` follows the slot through
  a combined inventory. `ContainerPort` can put a whole pack into the
  ordinary side of that inventory. It cannot put the pack into a pocket.
  Moving or swapping in the opposite direction follows the same rule.
* A bridge can register while a player is looking at a packing list.
  Refresh the view and preview the trip again. Removing the bridge does
  not revive a quote from before it was registered.
* A stack accepted as ordinary cargo may later become a carrier. Where
  the original stack can still be read safely, withdraw it manually.
  It cannot be copied as a filter sample or consumed as a machine input.
  If an item definition is missing, follow [Recovery](#recovery).

The [independent dock](../../tools/interop/src/main/java/example/interop/PocketDock.java)
and [I09 trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/PortablePartnerTests.java)
check the native container, mixed slots, late declarations and the original
durability and contents after removal. The dock belongs to the test mod.

## Offer a fitting, a conversion or a finish

Compile this part against Stowage. Use your own namespace and supply the item
assets, recipes and translations. Load this class only when Stowage is present.
For each registration keep the returned handle and call `close()` on shutdown.
If setup fails, close the handles you already obtained.

```java
var filter = FittingProviders.register(new FittingProviders.Definition(
    "Trial:Input", "Trial_Filter", FittingProviders.Role.INPUT, true,
    Set.of(FittingProviders.Host.PACK, FittingProviders.Host.BARREL)));

var bundle = Compaction.register(new Compaction.Recipe(
    "Trial:Bundle", List.of("Trial_Pearl", "Trial_Bundle"), List.of(4)));

var finish = FinishPresets.register("Trial:Quayside", "Quayside",
    new Finish(Finish.Shade.Red, Finish.Shade.Blue),
    "Trial_Pearl", Set.of("Stowage_Field_Cistern"));
```

* **Fittings.** The item must have a stack limit of one and cannot itself be
  portable storage. Choose `INPUT`, `OUTPUT`, `PICKUP` or `MAGNET`, the
  advanced flag, and permitted hosts from `PACK`, `CHEST`, `BARREL`,
  `TRUNK` and `LIMITED`. Normal socket and conflict rules still apply.
  The saved definition includes its ID, item, role, grade and hosts. Reusing
  the ID for another definition cannot change a fitted filter. Restore the
  original provider to regain access. Avoid changing a live definition until
  the affected fittings have been removed in game.
* **Compaction.** Register two or three distinct forms, smallest first, with
  one whole-number ratio from 2 to 1,000 per step. Overlapping registrations are refused.
  The test deposits three bundles of four and one loose pearl. Removing the
  recipe or registering a price of five leaves 13 base units accessible. After
  taking three loose pearls and restoring the original ratio, ten remain.
  They can supply two whole bundles with two loose pearls left over.
  Closing a retired registration twice leaves any later replacement active.
  A change of recipe, portable inventory rule or fitting registration also
  expires earlier catalogue observations.
  Stowage also recognises direct reversible recipes with exactly one plain input
  and one plain output at a common crafting bench. Both directions must agree
  on the price. The server checks the actual recipe outputs, including the
  Farming Bench exchange of 100 Life Essence for one Concentrated Life Essence.
  No extra cost, processing time, knowledge unlock, tier upgrade, chance roll
  or by-product may be required. A fork, cycle or fourth form stops discovery.
  Explicit registrations have priority. An incompatible replacement cannot
  redeem an earlier drawer balance at a different price.
* **Finishes.** Specify exact block IDs, a valid ingredient and a supported
  design. The offer is available while the ingredient and provider exist.
  A quote belongs to one registration. Review the cost again after a reload.
  A finished block keeps its built-in visual state if the offer is removed.

## Try a partner press and a timed hopper

The [pearl workshop](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/PearlWorkshop.java)
uses two separate barrels. In a Gold Barrel, install Stack 4, Advanced
Compactor and Advanced Hopper. Select the Hopper socket, take pearls from
above and send only bundles down. Set 16 items per batch and ten ticks
between attempts. Leave seven copper ore in front of 343 pearls above
the machine. A pass over the wrong sample must leave it alone.

Four pearls make a bundle. The bench below has four slots of 17. Once
it fills, the barrel must hold 17 bundles and three loose pearls. Reopen
the world and withdraw seven bundles from the bench. The Hopper must fill
exactly those seven spaces, leaving ten bundles and three loose pearls
in the barrel. The seven copper ore stay in their source throughout.

In an Iron Barrel, use Stack 4 and Compression. Select Compression before
clicking the first of the two slots. Seventeen loose pearls and two bundles
are 25 base units. A controller can add 315 more. A second request for
bundles through a port cannot spend the same balance again. Withdrawing 17
bundles through the second slot by hand costs 68 base units. Taking 270
pearls by controller leaves two. A deposit of 33 bundles on the direct
port brings the shared total to 134. Check that quantity again on reload.

## Register and withdraw a recording

The [reel trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/ReelPartnerTests.java)
uses a tagged partner item and the original Rain and Hearth effects.
Changing its registration stops the current recording. The listener must
press Play again to hear the replacement. A second player nearby receives
no playback packets. Closing the registration leaves both the original
item and its spare recoverable. This checks the server events. Listen to
timing, volume and transitions on a client before signing off the sound.

## Charge an item from another mod

Use `Rechargeable.register` during setup and undo the registration at shutdown.
Return null for a stack you do not own. Report the charge, capacity and maximum
intake per step. The writer receives the **new total**. Return a single updated
stack with the same capacity, correct total and all unrelated data preserved.
Only update the copy. A preview, filter or permission check can still refuse it.

The [test add-on](../../tools/interop/src/main/java/example/interop/Interop.java)
recognises a metered lens and ignores a plain one with the same item ID.
[The live trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/PartnerChargeTests.java)
puts that lens and a brine canister in one Gold Pack. The first automatic
service pulse handles only the canister. A claim blocks both fittings and
all four existing machine connections, including halfway through charging.

| Balance | Start | Received in 100 rounds | Supplied in 100 rounds | Paid to the lens | Left in the pack |
| --- | ---: | ---: | ---: | ---: | ---: |
| Brine | 1,000 mB | 7,300 mB | 4,200 mB | 0 mB | 4,100 mB |
| Cell | 512 E | 27,100 E | 8,900 E | 12,037 E | 6,675 E |

The lens accepts at most 137 E per pulse and keeps its serial number.
[Seven refused responses](src/inventoryChecks/java/com/hytaleinfinite/stowage/UnitChecks.java)
cover failures in the two lookups and writer, a missing item, an extra item,
a changed capacity and a short credit.

## Test a full Armoury

The [Armoury trial](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/ArmouryPartnerTests.java)
fills 4,096 slots through alternating local and controller ports. Each Harness
has a different serial and name, plus wear, a maker and a nested plate with
its own charge. The cabinet rejects a 4,097th piece. Two ports can preview the
same serial. Only the first withdrawal can take it. The test returns the exact
piece, reopens the world, compares all 4,096 items and repeats the withdrawals.
A tagged Bag, a registered Satchel and a Harness with an active pocket all stay
outside. Use the test plugin only in a disposable world.

## Reproduce the tests

Use JDK 25 and matching Hytale 0.8.3 server files and assets. On Windows use
`gradlew.bat`. Run from the repository root. On a non-standard installation
also supply `-Phytale.home` with the directory containing `Server` and
`Assets.zip`.

```sh
./gradlew :stowage:check selfTest -PkineticTest=stowageInterop
./gradlew selfTest -PkineticTest=stowageMigration "-PstowageBaseline=/path/to/pack-0.0.10-jars"
```

The first suite boots API, Stowage, the independent plugin and the test driver
twice. It uses a native chest and furnace, two metadata variants of a 17-stack
item, 725 mB of a named liquid, an equipment item, claims, a recipe reader and
the registrations above. It changes a sealed bench while earlier handles
still exist. It also changes a provider's definition while a filter is fitted.
The fixture is only for tests. Its assets and driver stay out of the playtest ZIP.

[Six timed drawer trials](../../tools/selftest/src/main/java/com/hytaleinfinite/selftest/DrawerPartnerTests.java)
use independent item and liquid ports. A sealed bench stops the pusher.
A second drawer accepts five pearls into 539 of 544 available spaces. Both
drivers stop when full. After a restart the tests make room for five and four
pearls and 203 and 220 mB of brine. Each destination receives exactly its
available space. Spring and Drip refill to 32,000 mB and leave both catalysts
at 1,000 mB. These checks exercise actual server ticks and a test provider.
Try the third-party machine and its permissions in your own test world too.

[Capacity checks](src/inventoryChecks/java/com/hytaleinfinite/stowage/RackMatrixChecks.java)
cover the empty rack and every legal ordered arrangement of the six grades.
There are 343 arrangements across four item and three liquid layouts, plus 87
across two compacting layouts. That makes 2,575 combinations. The checks fill
the compartments, save and reload them, withdraw stock and reject reductions
which would lose contents.

The second suite needs the six original Infinite 0.9.0 jars from **pack 0.0.10**.
It checks their [SHA-256 digests](../../tools/selftest/pack-0.0.10.sha256)
before seeding a disposable world. Supply the jars in a separate directory.
The test creates its own saves under `build/selftest-server`. It never needs
access to a player's save. Read `stowageMigration.worlds.txt` and the
`stowageMigration*.log` files in that directory.

1. Seed native chests on the six released jars. Copy the world and upgrade
   the copy. Save each stamped sample in a pack and a barrel, then reopen.
2. Make one fresh copy per optional partner. Remove that partner, check
   access to its unresolved items and the availability of dependent recipes,
   then restore the partner on that same copy. Inspect the quantities and
   metadata again. The optional combined build also exercises Lattice.
3. Reopen another copy of the original backup with the original jars.
   Compare the untouched seed and upgrade snapshot against the saved digests.

## Recovery

Stop the server and back up the **whole save**, including player data,
worlds, mod data and configuration, with the exact jars used to make it.
Test changes on a copy. Missing item definitions can make a store or pack
unavailable. Do not replace the item with a fallback, discard the storage
block or overwrite the only good save. Restore the same provider and
definition on a copy and check stock before continuing. To roll back an
upgrade, restore the complete matching backup and its original jars.
Opening an upgraded save on old jars is outside the tested recovery path.
