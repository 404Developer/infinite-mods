# Stowage safety and parity plan

**30 December 2026 · Unreleased · Release blocked**

**Preview .4 can lose items when fitted storage breaks.** Use only disposable test
worlds. If an item provider was removed or stack sizes changed, leave the affected
storage alone. Stop the server, take a complete copy of the worlds, player data and
plugin directories together, and restore the matching definitions before opening,
moving or breaking storage. Trial any recovery on a copy. A missing balance after
an earlier destructive break may require a matching pre-break backup.

[Design](README.md) · [45 gameplay groups](coverage.md) · [Registered variants](variants.md) ·
[18 integration trials](compatibility.md) · [Earlier workshop results](development.md)

## Scope and decisions

The audit covers `feature/stowage` at `8c89c75c3` and the combined build at
`d752b7631`. The latter includes Lattice at `4b724e0d8`. Pack 0.0.10 and its six
released mods are unchanged. Both .4 previews are historical evidence. Keep their
jars separate from each other and from the released pack. A worked example for
each gameplay group establishes breadth. It cannot establish 1:1 behaviour.

| Decision | Approved behaviour | Test required |
| --- | --- | --- |
| D1 · Save integrity | Keep strict accounting. Reopen provably safe channels. Flag only uncertain transfers for operator recovery. | Stop between each payment and save boundary. Neither endpoint can replay an acknowledged transfer. An unaffected channel must open. |
| D2 · Destruction | Arm overflow once per installed fitting after a clear warning. Existing fittings start safe. | No deletion in simulation, on missing settings or before consent. Verify insertion via player, collector, controller, pipe and fluid routes. Clear consent on replacement. |
| D3 · Carrying | Slowdown and the four-pack pickup limit default to off. Servers can opt into each separately. | Carry and collect five packs with defaults. Test each option alone and together, a reconnect and removal of the setting. Never drop existing packs when rules change. |
| D4 · Quantities | Match reference values, including reductions. Existing excess stays available for withdrawal. | Load every old maximum from a copy. Allow extraction and refuse additions to an overfull balance until there is room. Check counts after a second save. |
| D5 · API | Both builds use the same Infinite API 0.10.0. | Verify identical API hashes, compiled references, dependency floors, real server load and rejection with published API 0.9.0. |

Use the mechanics as behavioural targets. Write original Hytale implementations,
models, icons, names and interface text. The [original-work rules](README.md#what-counts-as-a-match)
apply. Preserve the [design snapshots](coverage.md#reference-snapshots) for comparisons.
This review also checks these pinned revisions.

| Project | Source reviewed | What to compare |
| --- | --- | --- |
| Functional Storage | [11edb40](https://github.com/Buuz135/FunctionalStorage/tree/11edb40deec2714e1aa2aca3f0a699b9cc29efd7/src/main/java/com/buuz135/functionalstorage) | Drawer limits, storage handlers, configuration tool and linking |
| Sophisticated Storage | [f76d315](https://github.com/P3pp3rF1y/SophisticatedStorage/tree/f76d315a66b83e41019d0078e2c10a479b5da02d/src/main/java/net/p3pp3rf1y/sophisticatedstorage) | Tank sockets, stack groups and controller behaviour |
| Sophisticated Backpacks | [96d71b4](https://github.com/P3pp3rF1y/SophisticatedBackpacks/tree/96d71b4c64aa433663bd2fe6e79f2d4d45582c0b/src/main/java/net/p3pp3rf1y/sophisticatedbackpacks) | Carried ticks, pre-pickup handling, attack hooks and fitting defaults |
| Sophisticated Core | [3b2ba4e](https://github.com/P3pp3rF1y/SophisticatedCore/tree/3b2ba4ebbf225c6fb1bcb25957d21826f5d86bd1/src/main/java/net/p3pp3rf1y/sophisticatedcore) | Shared upgrades, connected storage and interactions |

## 1 · Stop destructive breaks and API failures

### 1A and 1B · Reproduced on .4

These are controlled JVM tests using the actual packaged classes, Hytale 0.8.3
codecs, synthetic item definitions and the drop calculation. They do not simulate
a client swinging a tool. Keep these results separate from the live break trials.

| Fixture | Change before decoding | Observed result |
| --- | --- | --- |
| Two-front drawer, ×32 capacity, 10,000 copper | Max stack 100 → 200 or 50, or remove the other item definition | 100 copper loose, 9,900 missing |
| Chest and two-front limited barrel, ×32 stacks, 10,000 copper each | Same three cases | 400 copper loose from each, 9,600 missing from each |
| Capacity drawer, 50,000 copper | Remove the sample of a locked empty front | 502 loose drops |
| Iron Pack, ×16 stacks, 1,600 units | Max stack 100 → 200 or 50 | Data remained inside the item, but opening failed |

A changed visible stack invalidated `BulkBalance` or `StackSpace`. `Cabinet` then
exposed only the display stacks to `Packed.drops` when sealing failed. A healthy
control sealed normally. Restoring the missing definition before breaking also
recovered the balance. Passing the original 10,289 checks did not cover this fault.

1. Use the saved paid quantity as the authority. Rebuild only the visible projection
   for a recognised item with a valid historical record. Preserve variant metadata,
   reserves, locks, compressed prices, paid fittings and identity. Quarantine
   contradictory or corrupt records. Never create a new balance from untrusted data.
2. Apply D4 independently to every affected balance. Test fitted and formerly fitted
   drawers, both compacting layouts, compression, chests, limited barrels, packs,
   carried trunks, shared stores and cisterns. Include a missing item on another
   front, an empty lock, a missing recipe, mixed variants and values near the
   signed integer limit.
3. For an unavailable definition, preserve the original record across load, save,
   unload and restart. Refuse removal or return a single recoverable sealed item.
   Check size limits before allowing removal. Never fall back to a handful of
   display stacks, zero drops on a removed block, or millions of entities.
4. Test actual player breaks, indirect removal, packing, placement, controller
   views and restored providers on disposable copies. A single payment must yield
   a single recovery. Compare exact items, metadata, fluids and remaining space
   before and after. Reject malformed shells and replay attempts without rewards.

### 1C · One API for both builds

The released 0.9.0 jar was verified against the [pack checksums](../../tools/selftest/pack-0.0.10.sha256).
With that jar first, `InventoryChecks` failed in `Pack.read` at
`Containers.hasAttachedInventory`. The first static scan counted distinct missing
class and member names. It is a diagnostic, not a count of failing gameplay actions.

| Consumer | Seven-mod .4 against released API | Eight-mod .4 against released API | Eight-mod .4 against seven-mod .4 API |
| --- | ---: | ---: | ---: |
| Circuitry | 10 | 16 | 0 |
| Glyph | 0 | 0 | 0 |
| Kinetic | 1 | 14 | 13 |
| Lattice | — | 51 | 31 |
| Rootstock | 10 | 10 | 0 |
| Signals | 0 | 1 | 1 |
| Stowage | 63 | 63 | 0 |

The combined build had even declared a 0.6.0 minimum for Lattice. Check the entire
family with `./gradlew checkApiLinkage`. Check manifests and real method, field,
constructor and method-handle descriptors against the declared floor. Starting
both servers with the correct API must succeed. Starting with the released API
must fail at dependency resolution. The historical migration probe alone needs
the old API on its seed and rollback boots.

## 2 · Keep shared storage paid and links repairable

### 1D and 1E · Durability and latency

A local benchmark of .4 used a fresh ledger per size, 20 warm-ups and 150 single-item
edits. These timings cover the caller's synchronous path on this PC. Reopening
without a clean close left the touched channel held on three successive boots.

| Channels | Ledger | Mean | Median | p95 | Maximum |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 0.5 KiB | 14.2 ms | 14.3 ms | 15.4 ms | 17.1 ms |
| 16 | 185.6 KiB | 14.2 ms | 14.2 ms | 15.7 ms | 16.6 ms |
| 64 | 778.1 KiB | 19.3 ms | 18.1 ms | 20.0 ms | 192.8 ms |

`ChannelSession.exchange` currently replaces, flushes and checks the full ledger.
A single active channel can already be costly. The hold protects against a ledger
and player or machine being saved on opposite sides of a payment.

1. Measure validation, encoding, disk time and world-thread time separately. Test
   old ledger and receipt versions, one active bank, 64 banks and mixed worlds.
2. Use ordered, bounded durable records and compact verified checkpoints. Include
   the channel identity, operation ID, expected revision and both sides of the
   payment. A writer may handle immutable bytes off-thread. Only the owning world
   may change game objects. Never acknowledge a successful synchronous port
   transfer from a queued, unpaid edit. If an endpoint cannot participate in an
   asynchronous reservation, keep the safe synchronous path or refuse it.
3. Reconcile the durable state with both endpoints. Reopen only provable balances.
   An operator must see the affected IDs, outstanding receipts, proposed action
   and backup requirements. Deny replay and blind unlocks. Keep a stopped-server
   restore for unresolved external payment records.
4. Target under 1 ms on the calling thread for one item at 64 channels. Report
   p50, p95, maximum and total time to durable completion too. Do not treat an
   enqueue time or a rejected transfer as the measured result. D1 takes priority.
   Test saturation, two simultaneous worlds, interrupted writes, partial or
   replaced files, restarts, repeated recovery and cross-file rollback.

### 1F and 1G · Linked blocks and smaller defects

The following risks came from code inspection. Reproduce each with a targeted
fixture, then keep it as a regression. The status of each stays open until tested.

| Area | Work and pass condition |
| --- | --- |
| N01–N04 · `Linking` and `NetworkPage` | Remove both records on an actual break. Prune only loaded, provably stale identities. Let a player with edit rights repair an orphan without operator powers. Never unlink on unload or steal a live replacement. Test both break orders, chunk boundaries, denied claims and reused positions. |
| U01 · `Collectors` and `StorePage` | Keep a carried page open when its own magnet edits cargo. An actual replacement must close it. Route to all eligible limited fronts and rotate the scan beyond 24 rejected drops. Exercise a valid 25th drop, full trays and two magnets competing for one item. |
| S03 · `Cabinet` | Make the Compactor work in its valid limited-barrel layouts or disallow misleading installation while preserving paid fittings. Separately test Compression and its contiguous slot requirements. |
| F02 · `Cistern.drops` | Prove the invalid-state removal guard with interrupted columns and unavailable providers. Preserve the only copy of the liquid and fittings. |
| S01–S04 and S07 | On a light, untaped break keep naming, finish, locks, saved samples and sort exclusions. Verify paid parts and contents are returned exactly once at 0, 1, 27 and 28 occupied slots. |

## 3 · Player actions and automation

| Order | Group | Work and evidence required |
| ---: | --- | --- |
| 7 | B02 | Run Refill every five ticks. Remember an emptied target, support explicit advanced targets and preserve the manual action. Exercise a competing move, wrong metadata, an occupied slot and an empty hand. |
| 8 | B05 | Check server-side block-hit and creature-hit events for an authoritative pre-action swap. Rank by effective tool or weapon, condition and filter. Keep the manual shortcut. Test damage on the first strike, vetoed actions, ties and multiplayer. |
| 9 | U04 and F08 | Apply D2 to matching overflow from ordinary inserts, collectors, pipes, controllers and fluid handlers. Preview must distinguish stored, destroyed and returned quantities. No deletion on refused inputs, stale quotes, mismatched types or a simulated transfer. |
| 10 | U09 | Combine up to two stack fittings per ordinary store or Travel Trunk, three per pack and available sockets on limited barrels. Multiply with overflow checks before clamping. Reject removal that would strand stock. Preserve old one-fitting saves. |
| 11 | B01, C01 and C02 | Bring the store search, sorting, excluded slots and remembered samples into carried and placed packs. Keep filtered indices stable and preserve packing lists, nested inventory identity and protected slots. Test every page, empty results and a competing collector. |
| 12 | F08, U01 and B03 | Allow three utility slots per ordinary drawer subject to compatible combinations. Tick each eligible carried pack once, with deterministic ordering, shared cooldowns and a bounded nesting policy. One ground item pays at most once. Test duplicate identities, equipped and unequipped cases and a full player inventory. |

## 4 · Values, tiers and networks

Apply D4 before shrinking any capacity. A fitting multiplier and a maximum item
count use different units. Check integer limits with a stock view, a manual
withdrawal, a pipe and both Lattice buses.

| Order | Group | Target and guard |
| ---: | --- | --- |
| 13 | F02 and F07 | Fluid fittings ×4, ×8, ×12 and ×16. Keep the existing item multipliers. Accept old filled cells without truncation. |
| 13 | F04 and F05 | Echo capacity 128 native stacks. Two-form compacting limit 4,608 base items and three-form limit 41,472 at base multiplier 8. Expose valid forms to automation from a single balance. Do not count convertible units twice. |
| 13 | U01–U05, B02 and B05 | Use the relevant fitting's own defaults. Ordinary filter grids have 9 or 16 entries, Refill 6 or 12, Tool Swapper 8, conditional potions 4 or 8. Test save migration, editing and clearing every position. |
| 14 | S05 | Tank sockets by tier 1, 1, 2, 3, 4 and 5. Retain 8, 12, 16, 32, 64 and 128 buckets per section. Upgrade a filled column in place with a preview, payment, claim checks and rollback. Test held containers, pipes and packed columns. |
| 15 | N01, N02 and N04 | Give drawers priority and the controller group-wide locks and display toggles. Distinguish a touching-store search of radius 15 from the marked-drawer base range of 8. One top fitting should reach 64. Check first discovery, overlap, cycles, gaps, blocked chunks, claims and a crowded network. |
| 16 | B10 and server settings | Provide a documented server configuration for carrying, limits, multipliers, rates and ranges with startup validation. Reject invalid values and keep old saves readable. Implement D3 independently of the capacity work. |

Leave the matched store and pack sizes, ordinary socket tables, divided-barrel
capacities, base tank volumes, drawer base stacks, item multipliers and individual
stack-fitting values intact. Check these controls when revising shared arithmetic.

## 5 · Resolve the remaining comparisons

**Source** means the corresponding reference behaviour is present in the reviewed
code. **Probe** means the precise behaviour or a possible Hytale restriction still
needs a controlled comparison. Neither status closes the gameplay row.

| Group | Evidence and next test |
| --- | --- |
| F01, F03 | **Source** · `ItemControllableDrawerTile` handles click extraction, a larger crouched extraction and a 300 ms inventory deposit window. `Drawer` supports vertical placement. Test a non-destructive hit, quick deposit, all six orientations, frame alignment and claim checks. Keep crouch and menu controls available. |
| F04, F08, U11 | **Source** · `CompactingInventoryHandler` has per-form limits. Functional Storage's push and pull defaults are 500 mB per operation. **Probe** · verify actual cadence, full destinations, simulated extracts and creative vending through a pipe. Preserve creative permissions and keep infinite sources out of paid counts. |
| S01, S03, S05, S07 | **Probe** · compare both halves in a single chest menu, slot mapping across split, limited-barrel compression, bucket interaction, material regions and dye fidelity. Require a recorded client or server constraint for each departure. |
| C02 and N01 | **Source** · `ControllerBlockEntityBase` searches adjacent directions. Test default discovery and connected paths through unloaded or unauthorised neighbours. **Probe** · compare Store Card persistence of reservations and sort exclusions, including import into a smaller tray. |
| B01, B03, B06 and U01 | **Source** · `BackpackItem` has inventory ticks and slot interactions. `CommonEventHandler` receives pickup before insertion. `PumpUpgradeWrapper` includes hand and world handling. **Probe** · test inventory-click stashing and opening, a full inventory, world liquid permissions, held containers, nested fitting combinations and two independent dye channels. |
| B05 and B10 | **Source** · `ToolSwapperUpgradeWrapper` responds to block and creature actions. **Probe** · inspect event order and cancellation in Hytale and test separate hotkeys for each fitting, including remaps and conflicts. |
| U03, U04 | **Source** · `AlchemyUpgradeWrapper` supports conditional effects. `VoidUpgradeWrapper` includes liquid matching. Compare condition thresholds, returned containers, mixed effects, every insert route and disarming on replacement. |
| U05 and U06 | **Probe** · audit reversible N:1 recipes from actual registered definitions as well as explicit partner chains. Reject ambiguous, lossy and recursive recipes. Test provider removal and restoration, partial-unit withdrawal and counted stock on Lattice. |

## Local verification after .4

These results describe unreleased development snapshots. They do not change
either downloadable .4 preview or clear it for use on a live save.

| Area | Repeated check and result | Still needed |
| --- | --- | --- |
| D5 · Dependency floor | After adding `FluidStore.limitedInput`, both API 0.10.0 jars matched SHA-256 `da353925b906e8a157ff7fe66e746b7769c4bdbd39fbf93ee6476d6a1729f4ab`. All development consumers passed `checkApiLinkage`. Strict Hytale 0.8.3 loaded each family and rejected an old 0.9.0 API beside the new Stowage with the minimum version in the message. | Recheck packaged instances together before sharing a build. |
| 1A and 1B · Changed definitions | A separate JVM harness created saves with the archived .4 classes. All 60 old balances survived changed or missing definitions, a second save and restoration. | Keep the permanent component and interrupted-save tests. Verify player breaks on a disposable client world. |
| D3 and 1F · Carrying and links | The standalone test with only slowdown enabled passed 3,565 checks and 312 on restart. With both rules enabled the seven-mod test passed 13,222 and 617. Breaking a controller left its linked tank isolated with all 315 mB. | Repeat after final integration. See the [server options](../../mods/stowage/SERVER.md). |
| 1G and 7 · Intake | A limited-barrel press can make room by spending its inputs. Locked or unavailable outputs preserve all inputs. A world trial with two Refill packs kept the menu open, restored an exhausted hotbar slot, refused an occupied target and respected pause. | Check remaps and the physical layout with the test clients. |
| 10 and 13 · Fitting arithmetic | Inventory trials compared all 1,331 three-factor products with exact integer arithmetic. They covered one final rounding step, clipped ceilings and loaded removal. All 12 ordinary liquid fitting and drawer layout combinations recovered their old full quantities. | Repeat the machine, controller and Lattice suites with the new quantities. |

The [workshop](../../mods/stowage/WORKSHOP.md) and [pack controls](../../mods/stowage/README.md)
describe local controls. The approved destruction rule in D2 stays a separate gate.

### Ongoing regression runs

| Area | Observed result | Further checks |
| --- | --- | --- |
| D3 and D4 | The pickup limit alone passed 3,576 standalone checks and 312 after restart. Stowage, Lattice and the independent provider passed 2,627 and 2,413 with the revised liquid factors and three utility sockets. | Recheck subsequent behaviour on the same variants. |
| D2 and F08 | The seven-mod family trial filled a paid store before destroying five of seven matching arrivals. It required a separate warning for pipe intake and checked locked liquid and item drawers and three paid utilities. A late hand replacement failed the first payment and succeeded after redrawing. | Corrected the stale two-cell ×4 expectation to 32,000 mB. The repeat passed 13,298 and 619 checks after restart. Recheck the same controller rules with new partner routes. |
| B01 and B05 | The standalone server passed 3,637 checks and 314 on restart. The independent add-on trial passed 4,592 and 375. Pack search and sorting preserved a real item in slot 120, including placement and reload. The mouse handler selected a pickaxe on a primary press and ignored releases, off-target presses and denied claims. | Check first-strike timing with a client. |
| A01–A08 | With these pack changes the full Lattice suite passed 3,032 checks and 1,939 on restart. The extra provider passed 2,627 and 2,413 including 640 overlapping orders, 2,048 deliveries and exact fluid accounting. | Run again after changing controller routes and cisterns. |
| D1 · Crash recovery | Across 64 channels a separate repeat of the reviewer's transfer benchmark averaged 0.5 ms per warm single-item transfer. The old average was 19.3 ms. The uncertain account stayed locked over three boots. See [shared storage](../../mods/stowage/SHARED.md) for full and interrupted writes. | Include cold edits and two-world contention separately when measuring throughput. |
| S05 · Cisterns | An overfull 16,000 mB section stayed withdrawal-only after detachment. The server returned both kits on a late veto, upgraded the paid bank and retained 128,000 mB of water on restart. Direct Use moved a bucket in each direction. Trial supplied seven XP at 7 mB per point. The independent suite passed 4,638 and 377 checks. See [cistern controls](../../mods/stowage/COLUMNS.md). | Check physical input, finish rendering and pump direction on a client. |
| C02 · Store Cards | The seven-mod family build with tank and slot controls passed 13,354 checks and 622 on restart. A concurrent delivery invalidated the import and the fresh confirmation kept eight torches and two later copper. No samples became items. | Check card sharing and feedback between physical clients. |
| N01, N02 and N04 | Route trials passed 1,378 checks and 366 on restart. In a separate four-boot .4 migration, one fitting reached 64, two spare fittings returned individually and the original 17 ore paid out once. Existing isolated and adjacent controllers kept their choices. | Repeat on the merged set of local changes. |
| S01 and S03 | Linked halves passed the standalone workshop with 3,697 checks and 317 on restart. The next build passed 3,703 and 318, including a limited barrel holding 100 copper, a crate withdrawal worth 81, a paid tier upgrade, a bundle worth nine and a restart balance of ten. | Test the paired view with two clients. |
| U05 and U06 | The seven-mod family passed 13,471 and 630. A real Farming Bench recipe priced 101 Life Essence as one concentrated item with one left. A temporary bridge could neither redeem nor reprice the stock. The original price and balance returned on reload. | Exercise further mod-provided recipe pairs. |
| A01–A08 · network changes | The older fixture disabled the new connected default. Checking the default before mounting the bus restored all 64 and 256 members. The strict combined run passed 3,035 and 1,939. The route suite still tests switching discovery off and on. | Repeat after the other local changes. |
| F01, F04, F08 and U11 | Both focused server runs passed with 29,628 offline checks. Standalone passed 279 and 14, Circuitry passed 304 and 17. A filtered Puller paid 36 of 82 base bars for four bundles. Separate strokes moved 500, 500 and 249 mB. See [drawer controls](../../mods/stowage/WORKSHOP.md). | Review the physical face, repeat-click interval and selection outlines on a client. |
| B01, B03, B05 and B10 | All packs opened a second bag in pockets, stashed three of nine bars and refused a stale supply. Independent hotkeys address seven sockets. An inner Refill restored eight torches while open and stopped when protected. A protected smoker stayed idle and cooked two fish after release. Standalone passed 3,982 + 328. The separate Trial run before All packs passed 4,923 + 389. | Check physical remapping, pressing a key in another mod's screen and exact inventory gesture feel in the client. |
| B06 · Pumps | The standalone suite passed 4,036 + 332. The held container and the source block were checked separately. An output bucket stayed full on a second pulse, a finite source supplied one bucket, and protected targets stayed unchanged. See [personal equipment](../../mods/stowage/PERSONAL.md). | Check crouch and aim beside a placed pack with a client. |
| A01–A08 · Pumps and nested stock | The eight-mod suite passed 3,036 + 1,939. Lattice with the independent provider passed 2,627 + 2,413. The contested work included 640 competing orders. | Repeat after the new colour and service changes. |
| B01, F03 and S07 · Separate colours and frames | The focused server passed 549 + 8 and the matching family passed 14,555 + 939. All 294 pack states retained the portable tag. Login passed 2,259 checks. All 64 rotation tuples were exercised for drawers and presses. See [appearance and charges](../../mods/stowage/APPEARANCE.md). | Review avatar shape, finishes and face selection in a client. |
| S05 and U03 · Adjacent tanks and potion lists | The seven-mod workshop passed 14,570 + 940. The independent provider passed 5,548 + 399. A 1 mB change invalidated a bank upgrade. The retry paid one kit and retained 130,499 mB. The same fitted pack separately paid for healing and an antidote. | The standalone follow-up also cleared a stopped rule with an empty slot and cancelled previews when the player stopped sprinting, left water, stopped burning, landed or stopped mining. Check the feedback in a client. |
| D4 · Conservation | Before and after restoring a changed or missing item, all 60 cases loaded from the original .4 jars recovered the paid quantity. The separate pack 0.0.10 migration passed 6,100 checks over 16 server boots, including partner removal and restoration. Both rollback snapshots retained their original hashes. | The Lattice repeat passed 6,553 checks over 18 boots, including explicit Lattice removal, restoration and rollback. Test future third-party changes on copies. |

### Combined check on 30 December

Both builds used the same API and Stowage jars. Counts are before and after a restart.

| Area | Result | Still open |
| --- | --- | --- |
| A06 and U11 · Tunnels and Quantum Links | A refused delivery returned all its liquid, including from a Kinetic tank without reservations. Creative samples stayed out of paid stock across worlds. `stowageLattice` passed 3,075 + 1,957. | Check with two clients in different worlds. |
| 1A and 1B · Original reproductions | Every fitted drawer, chest and limited barrel sealed its contents after a stack size change or a missing provider. The pack opened with all 1,600 units. | Repeat a real break on a client. |
| N05 · Recovery command | Signals now refuses `/stowagerecovery` in a Command Relay. | None. |
| Signals dispenser with Lattice | **Fixed.** In open space Signals pours and scoops, and keeps the bucket among its supplies. Lattice takes over only for a tank, or when an Import Bus or Storage Bus collects from below. Its pours now spread. `signalsDevices` passed all 2,037 with Lattice, and the bucket crafting loop passed before and after a restart. | Check the flow on a client. |

## Evidence and handover

- **Worker** implements and regression-tests each change using original assets and
  code. Planner checks the seven- and eight-mod variants, API linkage, migration,
  documentation accuracy and independent failure cases. Preserve old test inputs.
- **Docs Worker** updates the illustrated guides, controls, API notes, searchable
  coverage and tests at each handover. Record the tested source revision, item IDs,
  affected save format, expected and actual results, limitations and guide link.
  Published catalogue totals stay unchanged until an authorised release.
- Mark an intentional difference **Adapted** only after recording its decision,
  reproducible platform evidence and an equivalent route. D2 is an explicit
  safety choice. An untested Hytale event hook stays **Open**, not **Blocked**.
- Use strict Hytale 0.8.3 checks, the standalone, family, independent add-on,
  Lattice, migration, recovery and file-fault suites, plus the [partner matrix](compatibility.md).
  The other developer owns remaining in-game validation using disposable worlds
  through **Hytale: Infinite**. Record mixed-player, rendering and timing results separately.
- Keep both preview identities distinct. Hand off to **Launcher Worker** only
  after the safety gates, parity checklist and release decision. No push, merge,
  versioned pack release or deployment follows automatically from this plan.
