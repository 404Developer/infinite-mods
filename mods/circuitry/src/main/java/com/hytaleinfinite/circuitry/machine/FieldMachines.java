package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine.Kind;
import com.hytaleinfinite.circuitry.machine.FieldMachine.Status;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;

/** Drives the four field heads on the world thread, including jobs spanning tick or chunk boundaries. */
public final class FieldMachines {
    public static final String BREAKER = "Circuitry_Block_Breaker";
    public static final String PLACER = "Circuitry_Block_Placer";
    public static final String CUTTER = "Circuitry_Tree_Cutter";
    public static final String FERTILIZER = "Circuitry_Fertilizer";
    private static final Set<String> MACHINES = Set.of(BREAKER, PLACER, CUTTER, FERTILIZER);
    private static ComponentType<ChunkStore, FieldMachine> type;

    private FieldMachines() {}

    public static void setup(JavaPlugin plugin) {
        FieldGantry.setup(plugin);
        type = plugin.getChunkStoreRegistry().registerComponent(FieldMachine.class, FieldMachine.ID, FieldMachine.CODEC);
        for (var id : MACHINES) CarriedComponent.register(id, type);
        EnergyLookup.registerComponent(type);
        ItemLookup.registerComponent(type);
        FluidLookup.registerComponent(type);
        Inspector.register(FieldMachines::inspect);
        for (String id : MACHINES) {
            SignalInputs.register(id);
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                var machine = BlockEntities.get(type, world, x, y, z);
                if (machine == null) {
                    return null;
                }
                return switch (kind) {
                    case ITEMS -> SignalReadings.inventory(machine.inputSlots() == 0 ? machine.output() : machine.input());
                    case ACTIVITY -> new SignalReadings.Reading(kind, machine.working() ? 1 : 0, 1);
                    case PROGRESS -> MachineReadings.progress(machine.progressShare());
                    default -> null;
                };
            });
        }
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new BlockConfigSync<>(type) {});
        registry.registerSystem(new KeepEnergy<>(type, MACHINES, FieldMachine::restoreEnergy) {
            @Override protected long restoreCapacity(FieldMachine block, EnergyStorage storage) {
                return block.portableCapacity();
            }
        });
        registry.registerSystem(new ScatterOnBreak<>(type, FieldMachine::contents, true) {});
        plugin.getEntityStoreRegistry().registerSystem(new FieldDrops());
        var machines = new PlacedBlockTracker<>(type, MACHINES) {
            @Override protected void installed(FieldMachine machine, ItemStack stack, UUID builder) {
                if (machine.builder == null) machine.builder = builder;
            }
        };
        registry.registerSystem(machines);
        WorldTicks.register(world -> {
            long[] positions = machines.positions(world);
            Arrays.sort(positions);
            for (long pos : positions) {
                tick(world, pos);
            }
            FieldGantry.of(world).sweep();
        });
    }

    @Nullable
    public static FieldMachine at(World world, int x, int y, int z) {
        long base = Blocks.base(world, x, y, z);
        return type == null ? null : BlockEntities.get(type, world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
    }

    static Direction front(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
    }

    /** Lateral attachments mount on the outer frames. The rear face stays on the controller. */
    static int socketReach(Kind kind, Direction front, Direction side) {
        return kind == Kind.BREAKER && side.axis() != front.axis() ? 2 : 1;
    }

    private static void tick(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var m = BlockEntities.get(type, world, x, y, z);
        if (m == null) {
            return;
        }
        String idle = Assemblies.idleState(world, x, y, z);
        boolean changed = m.beginTick();
        if (m.kind() != Kind.CUTTER) {
            m.fit(UpgradeRack.field(world, pos, m));
        }
        Direction facing = front(world, x, y, z);
        if (m.kind() == Kind.CUTTER && !m.tree.isEmpty()) {
            var root = FieldWork.block(world, BlockPos.offset(pos, facing));
            if (root != null && !root.isUnknown() && !TreeSurvey.trunk(root.getId())) {
                m.tree = "";
                m.clearJob();
                changed = true;
            }
        }
        if (idle == null || m.gated() || SignalInputs.level(world, x, y, z) > 0) {
            m.status = Status.PAUSED;
            m.wait = 0;
            m.frameWait = 0;
        } else if (!plotReady(world, pos, facing, m, false)) {
            m.status = Status.FRAME;
            m.wait = 0;
        } else {
            changed |= drive(world, pos, facing, m);
        }
        if (BlockEntities.get(type, world, x, y, z) != m) return;
        if (idle != null) changed |= m.chargeBurst(1.0 / Math.max(1, world.getTps()));
        if (m.framed()) FieldGantry.of(world).update(world, pos, m);
        if (changed) {
            BlockEntities.markChanged(world, x, y, z);
        }
        if (idle != null) {
            Blocks.setState(world, x, y, z, m.working() ? PoweredMachines.WORKING : idle);
        }
    }

    /** The player opts in with Area. Removing a marker never switches back to unmarked terrain work. */
    private static boolean plotReady(World world, long pos, Direction front, FieldMachine m, boolean contact) {
        if (m.kind() == Kind.CUTTER) {
            return true;
        }
        int start = 1;
        var anchor = FieldWork.block(world, BlockPos.offset(pos, start * front.dx, 0, start * front.dz));
        boolean marker = anchor != null && WorkArea.MARKER.equals(Blocks.withoutState(anchor).getId());
        if (marker != m.marker) {
            m.marker = marker;
            m.frameWait = 0;
        }
        if (!m.framed()) {
            return !m.marker;
        }
        // A large idle frame can have 252 markers. Check it five times a second and again at contact.
        if (!contact && m.area != null && m.frameWait > 0) {
            m.frameWait--;
            return m.area.valid();
        }
        m.frameWait = Math.max(0, world.getTps() / 5 - 1);
        m.extended = false;
        for (var socket : m.sockets()) m.extended |= socket.range();
        var area = WorkArea.find(world, pos, front, start, m.extended ? WorkArea.LIMIT : WorkArea.STANDARD);
        m.area = area;
        if (!area.valid()) {
            return false;
        }
        m.cursor = Math.floorMod(m.cursor, area.count());
        return true;
    }

    private static boolean drive(World world, long pos, Direction facing, FieldMachine m) {
        if (m.kind() == Kind.PLACER && !m.takes(m.input().getItemStack((short) 0))) {
            m.status = Status.NEED_ITEM;
            return false;
        }
        if (m.kind() == Kind.FERTILIZER && m.inlet().amount() < FieldMachine.DOSE) {
            m.status = Status.NEED_WATER;
            return false;
        }
        if (m.getAmount() == 0 || m.kind() == Kind.CUTTER && m.getAmount() < 100) {
            m.status = Status.NO_ENERGY;
            return false;
        }
        if (m.wait > 0) {
            m.wait--;
            return false;
        }
        boolean changed = false;
        double seconds = 1d / Math.max(1, world.getTps());
        double budget = seconds * m.speedFactor(seconds);
        // A Quarry can finish more than one block in a tick. Keep only unused time from
        // successful strokes. Bound the work even for a full rack of boosted fittings.
        for (int strokes = 0; strokes < 32; strokes++) {
            if (m.job == null) {
                var next = FieldWork.find(world, pos, facing, m);
                if (next == null) {
                    changed |= !m.target.isEmpty();
                    m.clearJob();
                    m.status = Status.IDLE;
                    m.wait = m.kind() == Kind.CUTTER ? world.getTps() - 1 : m.squares() > FieldWork.scanLimit(m) ? 0 : 5;
                    return changed;
                }
                // A serialized or previously blocked job cannot prove that this is the same live fixture.
                String key = next.key(m.quarry());
                if (m.digDepth() > 0 && next.at().source() != null || !m.target.equals(key)) {
                    m.progress = 0;
                    m.target = key;
                    changed = true;
                }
                m.job = next;
                if (!FieldDrops.room(m, next)) {
                    heldDrop(m);
                    return changed || m.squares() > 1;
                }
            }
            var job = m.job;
            if (!job.matches(world, m)) {
                m.clearJob();
                m.status = Status.IDLE;
                return true;
            }
            if (m.getAmount() < m.cost(job.cost())) {
                m.status = Status.NO_ENERGY;
                return changed;
            }
            m.status = Status.WORKING;
            double remaining = (1 - m.progress) * job.seconds();
            m.progress = Math.min(1, m.progress + budget / job.seconds());
            if (m.progress < 1 - 1e-8 || !finish(world, pos, facing, m, job)) return true;
            budget -= remaining;
            changed = true;
            if (!m.quarry() || budget <= 1e-9 || m.getAmount() == 0) break;
            // A native observer may have changed the head, signal or mount after a successful cut.
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            if (at(world, x, y, z) != m || front(world, x, y, z) != facing || m.gated()
                    || !Assemblies.isReady(world, x, y, z) || SignalInputs.level(world, x, y, z) > 0
                    || !m.stillFitted(world, pos) || !plotReady(world, pos, facing, m, true)) break;
        }
        return changed;
    }

    static boolean ready(World world, long pos, Direction facing, FieldMachine m, FieldWork.Job job, @Nullable UUID owner) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return m.job == job && at(world, x, y, z) == m && Objects.equals(owner, m.builder)
            && front(world, x, y, z) == facing && Assemblies.isReady(world, x, y, z)
            && !m.gated() && SignalInputs.level(world, x, y, z) == 0 && m.getAmount() >= m.cost(job.cost())
            && plotReady(world, pos, facing, m, true) && m.stillFitted(world, pos);
    }

    private static boolean finish(World world, long pos, Direction facing, FieldMachine m, FieldWork.Job job) {
        // Rebuild the same square immediately before contact. This also rechecks the entire tree,
        // permission settings, floor, occupants and supply after a pause, rotation or reload.
        if (m.framed() && !plotReady(world, pos, facing, m, true)) {
            m.status = Status.FRAME;
            return false;
        }
        var owner = m.builder;
        var payer = m.kind() == Kind.PLACER ? FieldWork.Payer.read(world, pos, m) : null;
        if (!job.equals(FieldWork.plan(world, pos, facing, m, m.cursor))) {
            // A claim can change after the initial survey, before even the native contact.
            if (m.job != job || at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != m) return false;
            if (Objects.equals(owner, m.builder)) advance(m);
            m.clearJob();
            m.status = Status.IDLE;
            return false;
        }
        if (!FieldDrops.room(m, job)) {
            heldDrop(m);
            return false;
        }
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        boolean contact = FieldContacts.needed(m), approved = true;
        var settled = new java.util.ArrayList<Runnable>();
        // A Placer must consult native listeners after reserving its stock. Changing the
        // inlet can itself trigger listeners, even on the very last item in the stack.
        if (contact && payer == null) {
            approved = FieldContacts.approved(world, m, job, settled);
            if (at(world, x, y, z) != m || m.job != job) return false;
            approved = approved && (!m.framed() || plotReady(world, pos, facing, m, true))
                && job.equals(FieldWork.plan(world, pos, facing, m, m.cursor));
        }
        // Both native events and the final plan's policy callbacks can change the payer or its output.
        if (at(world, x, y, z) != m || m.job != job) return false;
        if (!approved || !ready(world, pos, facing, m, job, owner) || contact && !FieldDrops.room(m, job)) {
            // A veto concerns this contact. Check the next square independently on the next pass.
            if (!approved && Objects.equals(owner, m.builder)) advance(m);
            m.clearJob();
            m.status = Status.IDLE;
            m.wait = Math.max(1, world.getTps() / 4);
            return false;
        }
        boolean cutting = m.kind() == Kind.BREAKER || m.kind() == Kind.CUTTER;
        int spent = cutting ? m.cut(job.cost(), () -> FieldWork.finish(world, pos, m, job, payer, settled))
            : FieldWork.finish(world, pos, m, job, payer, settled);
        if (spent > 0) {
            if (!cutting) m.pay(job);
            if (at(world, x, y, z) != m || m.job != job) {
                // The approved edit succeeded, but a replacement or new job owns the cursor.
                settled.forEach(Runnable::run);
                return false;
            }
            // A fully boosted job may start and finish in one tick. Show contact before clearing the target.
            if (m.framed()) FieldGantry.of(world).update(world, pos, m);
            advance(m);
        } else {
            if (at(world, x, y, z) != m || m.job != job) return false;
            if (payer != null && Objects.equals(owner, m.builder)) advance(m);
            m.status = Status.IDLE;
        }
        m.clearJob();
        if (spent > 0) settled.forEach(Runnable::run);
        else if (payer != null) m.wait = Math.max(1, world.getTps() / 4);
        return spent > 0;
    }

    private static void advance(FieldMachine m) {
        int count = m.squares();
        if (count > 1) m.cursor = (m.cursor + 1) % count;
    }

    /** Another square may stack into the remaining space. Keep the old progress only if the
     * next survey returns to the very same job. Its original block still obstructs its column. */
    private static void heldDrop(FieldMachine m) {
        m.status = Status.FULL;
        m.job = null;
        m.wait = 5;
        advance(m);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var m = BlockEntities.get(type, world, x, y, z);
        if (m == null || !Assemblies.isReady(world, x, y, z)) {
            return;
        }
        Direction facing = front(world, x, y, z);
        String side = facing.name().toLowerCase(Locale.ROOT);
        if (m.kind() == Kind.CUTTER) {
            lines.add("Tree directly " + side + " of the drum");
        } else if (m.framed()) {
            if (m.frameState() == WorkArea.State.READY) {
                lines.add("Marked plot " + m.plotWidth() + " × " + m.plotDepth() + " " + side + " of the head");
            }
            lines.add("Outer border limit " + (m.extended ? WorkArea.LIMIT : WorkArea.STANDARD) + " · press Area to leave frame mode");
        } else {
            lines.add("Plot " + m.size() + " × " + m.size() + " " + side + " of the head, at the same height");
            lines.add("For a larger plot, touch a rectangle of Area Markers to the head and press Area");
        }
        String collect = m.allFaces() ? " · collect on any face" : " · collect below";
        lines.add(switch (m.kind()) {
            case BREAKER -> (m.crops() ? m.uproot() ? "Uproot ripe crops" : "Pick ripe crops"
                : m.digDepth() == 0 ? "Exposed stone and soil" : "Mining blocks · " + m.digDepth() + " layers · "
                    + (m.clearLiquids() ? "discard liquid" : "keep liquid")) + collect;
            case CUTTER -> "Leafy trunk at drum height" + collect;
            case PLACER -> (m.bridge() ? "Bridge · span gaps with self-supporting blocks" : "Grounded · place above solid support")
                + (m.allFaces() ? " · supplies in or out on any face" : " · feed from above");
            case FERTILIZER -> (m.slurry() ? "Mineral slurry " : "Water ") + Format.number(m.inlet().amount())
                + " / 4,000 mB" + (m.allFaces() ? " · supplies in or out on any face" : " · fertilizer above")
                + " · strength ×" + m.strength();
        });
        if (m.slots() > 0) lines.add("Modules " + m.usedSlots() + " / " + m.slots() + " · speed ×" + Format.number((float) m.speedFactor()));
        m.burst.inspect(lines);
        if (m.kind() == Kind.BREAKER && m.crops()) {
            inspectFilters(m, lines);
        } else if (m.kind() == Kind.BREAKER && m.digDepth() > 0) {
            lines.add("Recover empty machines with default settings · remove parts and close the screen first");
        } else if (m.kind() == Kind.PLACER) {
            lines.add("Use solid ground for fixtures and new machines, including batteries and Pulverizers");
        }
        lines.add(switch (m.status()) {
            case IDLE -> "No suitable target";
            case NO_ENERGY -> m.job == null ? "Needs power" : "Needs " + Format.number(m.cost(m.job.cost())) + " E";
            case NEED_ITEM -> "Load seeds, saplings or a placeable block";
            case NEED_WATER -> "Needs " + FieldMachine.DOSE + " mB water or mineral slurry per use";
            case PAUSED -> "Paused by a signal";
            case FRAME -> !m.framed() ? "Choose Area to work inside the markers" : switch (m.frameState()) {
                case TOO_LARGE -> m.extended ? "Reduce the border to 128 blocks per side"
                    : m.kind() == Kind.BREAKER ? "Fit a Range Module to the outside of either frame, the back of the controller or an extender"
                    : "Fit a Range Module to the left, right, back or an extender";
                case UNLOADED -> "Waiting for the entire marked plot to load";
                default -> "Complete the rectangular border against the head";
            };
            case FULL -> "Clear the output for the next harvest";
            case WORKING -> "Working " + Math.round(m.progressShare() * 100) + "%"
                + (m.job == null ? "" : " · " + Format.number(m.cost(m.job.cost())) + " E on completion");
        });
    }

    /** Show what can actually pass when several modules share the same breaker. */
    private static void inspectFilters(FieldMachine machine, List<String> lines) {
        var names = new LinkedHashSet<String>();
        for (var entry : machine.sockets()) if (entry.harvest())
            names.add(HarvestCrops.name(HarvestCrops.selected(entry.module())));
        if (!names.isEmpty()) {
            String allowed = names.contains(HarvestCrops.ALL) ? HarvestCrops.ALL : String.join(" or ", names);
            lines.add("Harvest filter · " + allowed + " · press F on a module to choose");
        }
    }
}
