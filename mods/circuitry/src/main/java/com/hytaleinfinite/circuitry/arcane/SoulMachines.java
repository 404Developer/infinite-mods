package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.spawning.SpawnTestResult;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.arcane.SoulMachine.*;

/** Collect one soul per death. A blocked cage never pays for a creature it did not spawn. */
public final class SoulMachines {
    private static ComponentType<ChunkStore, SoulMachine> type;
    private static BlockTracker tracker;
    static final Set<String> BLOCKS = Set.of(CRUCIBLE, INFUSER, BEACON);

    private SoulMachines() {}

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(SoulMachine.class, "CircuitrySouls", SoulMachine.CODEC);
        EnergyLookup.registerComponent(type);
        ItemLookup.registerComponent(type);
        Inspector.register(SoulMachines::inspect);
        plugin.getCodecRegistry(Interaction.CODEC).register("CircuitryCaptureMob", MobContainer.class, MobContainer.CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register("CircuitryPickBloom", Harvest.class, Harvest.CODEC);
        plugin.getEntityStoreRegistry().registerSystem(new Deaths());
        GlyphEffects.setup(plugin);
        for (var id : BLOCKS) {
            CarriedComponent.register(id, type);
            SignalInputs.register(id);
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                var station = at(world, x, y, z);
                if (station == null) return null;
                return switch (kind) {
                    case PROGRESS -> {
                        if (station.kind() == Kind.INFUSER) {
                            yield new SignalReadings.Reading(kind, station.progress(), station.steps());
                        }
                        boolean beacon = station.kind() == Kind.BEACON;
                        int limit = station.capacity();
                        int souls = Math.min(limit, station.souls());
                        int level = limit <= 0 || beacon && station.sample() == null ? 0
                            : (beacon ? 15 : 16) * souls / limit;
                        yield new SignalReadings.Reading(kind, souls, limit, level);
                    }
                    case ACTIVITY -> station.capacity() > 0
                        ? new SignalReadings.Reading(kind, Math.min(station.souls(), station.capacity()), station.capacity())
                        : new SignalReadings.Reading(kind, station.working() ? 1 : 0, 1);
                    case ITEMS -> SignalReadings.inventory(station.input());
                    default -> null;
                };
            }, id.equals(INFUSER) ? SignalReadings.Kind.AUTO : SignalReadings.Kind.PROGRESS);
        }
    }

    static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new BlockConfigSync<>(type) {});
        registry.registerSystem(new KeepEnergy<>(type, BLOCKS, SoulMachine::setEnergy) {});
        registry.registerSystem(new ScatterOnBreak<>(type, SoulMachine::contents, true) {});
        tracker = new BlockTracker(type) {};
        registry.registerSystem(tracker);
        WorldTicks.register(world -> {
            long[] positions = tracker.positions(world);
            for (long pos : positions) tick(world, pos, positions);
        });
    }

    @Nullable public static SoulMachine at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Nullable private static SoulMachine at(World world, long pos) {
        return at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** Enumerate only loaded soul stations during a refinery blast. */
    public static long[] positions(World world) {
        return tracker == null ? new long[0] : tracker.positions(world);
    }

    private static final class Deaths extends DeathSystems.OnDeathSystem {
        @Override @Nonnull public Query<EntityStore> getQuery() {
            return Query.and(TransformComponent.getComponentType(),
                Query.or(NPCComponent.getComponentType(), PlayerRef.getComponentType()));
        }

        @Override public void onComponentAdded(@Nonnull Ref<EntityStore> ref, @Nonnull DeathComponent death,
                                                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commands) {
            if (death.getDeathInfo() == null || death.getDeathCause() == null) return;
            var world = store.getExternalData().getWorld();
            var position = new Vector3d(commands.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            if (commands.getComponent(ref, NPCComponent.getComponentType()) != null) {
                GlyphEffects.kill(death.getDeathInfo(), commands);
            }
            world.execute(() -> collect(world, position));
        }
    }

    public static boolean collect(World world, Vector3d origin) {
        if (tracker == null || !world.isInThread() || !origin.isFinite()) return false;
        double best = 23 * 23;
        long target = 0;
        SoulMachine collector = null;
        for (long pos : tracker.positions(world)) {
            double d = origin.distanceSquared(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
            if (d > best || d == best && collector != null && pos > target) continue;
            var machine = at(world, pos);
            if (machine == null || !machine.receptive()) continue;
            best = d;
            collector = machine;
            target = pos;
        }
        if (collector == null || !collector.collect()) return false;
        int x = BlockPos.x(target), y = BlockPos.y(target), z = BlockPos.z(target);
        BlockEntities.markChanged(world, x, y, z);
        if (!world.getPlayerRefs().isEmpty()) {
            var to = new Vector3d(x + .5, y + .8, z + .5);
            for (int i = 0; i <= 4; i++) ParticleUtil.spawnParticleEffect("Circuitry_Rune_Glint",
                new Vector3d(origin).lerp(to, i / 4.0), world.getEntityStore().getStore());
        }
        return true;
    }

    private record Source(long pos, int distance, SoulMachine crucible, int stock, long revision) {
        boolean available(World world, SoulMachine target) {
            return at(world, pos) == crucible && revision == crucible.revision() && stock == crucible.souls()
                && crucible.canLendTo(target) && SignalInputs.level(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) == 0;
        }
    }

    private static final Comparator<Source> NEAREST = Comparator.comparingInt(Source::distance).thenComparingLong(Source::pos);
    private static final Comparator<Source> FULLEST = Comparator.comparingInt(Source::stock).reversed().thenComparing(NEAREST);

    private static boolean permitted(World world, SoulMachine infuser, long pos, ItemStack target) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.type(world, x, y, z);
        return type != null && MachinePermissions.check(new MachinePermissions.Contact(world, infuser.ownerId(),
            x, y, z, Direction.UP, MachinePermissions.Kind.USE, INFUSER, type, target, "Soul"))
            != MachinePermissions.Decision.DENY;
    }

    /** Every member needs a live, charged and permitted link. Only one supplies each
     * paid step. Group draws from the fullest to keep the smaller stores participating. */
    private static boolean drain(World world, SoulMachine infuser, int x, int y, int z, long[] positions, int minimum) {
        infuser.available = 0;
        if (!infuser.owned()) return false;
        var target = infuser.input().getItemStack((short) 0);
        if (ItemStack.isEmpty(target)) return false;
        var sources = new ArrayList<Source>();
        for (long pos : positions) {
            int distance = Math.abs(x - BlockPos.x(pos)) + Math.abs(y - BlockPos.y(pos)) + Math.abs(z - BlockPos.z(pos));
            if (distance >= 16) continue;
            var donor = at(world, pos);
            if (donor != null && donor.canLendTo(infuser)) {
                sources.add(new Source(pos, distance, donor, donor.souls(), donor.revision()));
            }
        }
        var owner = infuser.ownerId();
        long revision = infuser.revision();
        int step = infuser.progress();
        long energy = infuser.getAmount();
        boolean group = infuser.grouped();
        if (MachinePermissions.registered()) {
            if (!permitted(world, infuser, BlockPos.pack(x, y, z), target)) return false;
            sources.removeIf(source -> !permitted(world, infuser, source.pos, target));
        }
        // A policy can revoke an earlier link, close the group or replace either endpoint.
        sources.removeIf(source -> !source.available(world, infuser));
        if (infuser != at(world, x, y, z) || !infuser.owner(owner) || !infuser.running()
                || revision != infuser.revision() || step != infuser.progress() || energy != infuser.getAmount()
                || !target.equals(infuser.input().getItemStack((short) 0)) || !infuser.output().isEmpty()
                || SignalInputs.level(world, x, y, z) != 0) return false;
        infuser.available = sources.size();
        if (sources.size() < minimum) return false;
        var chosen = java.util.Collections.min(sources, group ? FULLEST : NEAREST);
        if (!chosen.crucible.supply()) return false;
        if (chosen.stock == 1) infuser.available--;
        BlockEntities.markChanged(world, BlockPos.x(chosen.pos), BlockPos.y(chosen.pos), BlockPos.z(chosen.pos));
        return true;
    }

    private static void tick(World world, long pos, long[] positions) {
        var machine = at(world, pos);
        if (machine == null) return;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (machine.kind() == Kind.BLOOM) {
            if ((world.getTick() + Long.hashCode(pos)) % (Math.max(1, world.getTps()) * 30L) != 0) return;
            growBloom(world, x, y, z, 1, false);
            return;
        }
        boolean changed = machine.begin(SignalInputs.level(world, x, y, z) > 0);
        if (machine.overloadTicks() > 60) {
            if (SoulOverload.detonate(world, x, y, z, machine)) return;
            machine.vent();
        } else if (machine.overloadTicks() > 0 && machine.overloadTicks() % 5 == 0 && !world.getPlayerRefs().isEmpty()) {
            ParticleUtil.spawnParticleEffect("Circuitry_Mining_Impact", new Vector3d(x + .5, y + 1, z + .5),
                world.getEntityStore().getStore());
            ChargeStations.sound(world, "Transfer", x + .5, y + .5, z + .5, .5f, .7f + machine.overloadTicks() / 50f);
        }
        machine.clock += 20;
        int rate = Math.max(1, world.getTps());
        int period = switch (machine.kind()) { case INFUSER -> 5; case BEACON -> 4; default -> 1; };
        if (machine.clock >= period * rate) {
            machine.clock %= period * rate;
            if (machine.kind() == Kind.BEACON) {
                if (machine.capturing() && !machine.paused) {
                    machine.assembled = false;
                    changed |= capture(world, x, y, z, machine);
                } else if (machine.running() && !machine.paused) {
                    int price = machine.cost();
                    var outcome = project(world, x, y, z, machine);
                    machine.spawning(outcome, price);
                    changed |= outcome == State.DONE;
                } else machine.assembled = false;
                if (machine != at(world, pos)) return;
            } else {
                changed |= machine.advance(required -> drain(world, machine, x, y, z, positions, required));
                if (machine != at(world, pos)) return;
            }
        }
        if (changed) {
            BlockEntities.markChanged(world, x, y, z);
            if ((machine.state() == State.DONE || machine.state() == State.VENT) && !world.getPlayerRefs().isEmpty()
                    && (machine.flash == 8 || machine.flash == 14)) {
                ParticleUtil.spawnParticleEffect("Circuitry_Hatchery_Bloom", new Vector3d(x + .5, y + .9, z + .5),
                    world.getEntityStore().getStore());
                ChargeStations.sound(world, "Transfer", x + .5, y + .5, z + .5, .5f, .9f);
            }
        }
        Blocks.setState(world, x, y, z, machine.working() ? "Working" : Blocks.DEFAULT_STATE);
    }

    private static boolean capture(World world, int x, int y, int z, SoulMachine machine) {
        if (machine.ownerId() == null || !ItemStack.isEmpty(machine.input().getItemStack((short) 0))
                || world.getWorldConfig().isAllNPCFrozen()) return false;
        Ref<EntityStore> owner = null;
        for (var player : world.getPlayerRefs()) {
            if (machine.owner(player.getUuid())) {
                owner = ChargeStations.live(world, player);
                if (owner == null) return false;
                break;
            }
        }
        var store = world.getEntityStore().getStore();
        for (var ref : Creatures.touching(world, new Vector3d(x, y + .8, z), new Vector3d(x + 1, y + 1.2, z + 1))) {
            if (!ref.isValid() || store.getComponent(ref, NPCComponent.getComponentType()) == null) continue;
            var body = store.getComponent(ref, TransformComponent.getComponentType());
            if (body == null) continue;
            var feet = body.getPosition();
            if (feet.x < x || feet.x >= x + 1 || feet.z < z || feet.z >= z + 1 || feet.y < y + .8 || feet.y > y + 1.2) continue;
            var id = machine.ownerId();
            var imprint = MobContainer.take(world, ref, id, owner, null, false, () ->
                machine == at(world, x, y, z) && machine.owner(id) && machine.capturing() && !machine.bound()
                    && ItemStack.isEmpty(machine.input().getItemStack((short) 0)) && !world.getWorldConfig().isAllNPCFrozen()
                    && SignalInputs.level(world, x, y, z) == 0);
            if (imprint == null) continue;
            machine.bind(imprint);
            ChargeStations.sound(world, "Transfer", x + .5, y + .5, z + .5, .65f, .8f);
            return true;
        }
        return false;
    }

    public static boolean cage(World world, int x, int y, int z, MobContainer.Imprint sample) {
        int w = sample.width(), h = sample.height();
        if (w < 1 || w > 16 || h < 1 || h > 16 || y < h) return false;
        for (int dx = 0; dx < w; dx++) {
            for (int dy = 1; dy <= h; dy++) {
                for (int dz = 0; dz < w; dz++) {
                    var block = Blocks.type(world, x + dx - w / 2, y - dy, z + dz - w / 2);
                    if (block == null || !CAGE.equals(block.getId())) return false;
                }
            }
        }
        return true;
    }

    /** Native spawn validation checks the role's new random roll. A saved adult can be larger. */
    private static boolean room(World world, Vector3d feet, @Nullable Box saved, double half, int height) {
        var low = new Vector3d(feet).sub(half, 0, half);
        var high = new Vector3d(feet).add(half, height, half);
        if (saved != null) {
            var body = new Box(saved).offset(feet);
            if (!body.min.isFinite() || !body.max.isFinite()) return false;
            low.min(body.min);
            high.max(body.max);
            for (int x = (int) Math.floor(body.min.x); x < body.max.x; x++) {
                for (int z = (int) Math.floor(body.min.z); z < body.max.z; z++) {
                    for (int y = (int) Math.floor(body.min.y); y < body.max.y; y++) {
                        var block = Blocks.type(world, x, y, z);
                        if (block == null || Blocks.reservedPart(block)) return false;
                        if (!Blocks.isClear(block)) {
                            for (var box : Blocks.boxes(world, x, y, z)) {
                                if (body.isIntersecting(box.offset(x, y, z))) return false;
                            }
                        }
                    }
                }
            }
        }
        return Creatures.touching(world, low, high).isEmpty();
    }

    private static State project(World world, int x, int y, int z, SoulMachine machine) {
        var sample = machine.sample();
        machine.assembled = sample != null && cage(world, x, y, z, sample);
        if (sample == null) return State.WAITING;
        if (!machine.assembled) return State.CAGE;
        if (machine.souls() < sample.price()) return State.NO_SOULS;
        var rules = world.getWorldConfig();
        var npc = NPCPlugin.get();
        if (!rules.isSpawningNPC() || rules.isAllNPCFrozen() || npc == null || !npc.hasRoleName(sample.role())) return State.BLOCKED;
        var store = world.getEntityStore().getStore();
        var random = ThreadLocalRandom.current();
        var model = sample.traits() == null ? null : sample.traits().reproductionModel();
        var shape = model == null ? null : model.getBoundingBox();
        double half = Math.max(.45, sample.width() / 4.0);
        long start = machine.revision();
        for (int attempt = 0; attempt < 10; attempt++) {
            int bx = attempt == 0 ? x : x + random.nextInt(-4, 5);
            int bz = attempt == 0 ? z : z + random.nextInt(-4, 5);
            for (int by = y + 3; by > y - 6 && by > 1; by--) {
                var floor = Blocks.type(world, bx, by - 1, bz);
                if (floor == null || Blocks.isClear(floor) || !BlockMotion.clear(world, BlockPos.pack(bx, by, bz))) continue;
                var feet = new Vector3d(bx + .5, by + .01, bz + .5);
                if (!room(world, feet, shape, half, sample.height())) continue;
                if (MachinePermissions.registered()) {
                    var owner = machine.ownerId();
                    var decision = MachinePermissions.check(new MachinePermissions.Contact(world, owner, bx, by, bz,
                        Direction.DOWN, MachinePermissions.Kind.USE, BEACON,
                        Blocks.type(world, bx, by, bz), ItemStack.EMPTY, sample.role()));
                    // A claim listener may stop the job, exchange the sample or move another creature here.
                    if (machine != at(world, x, y, z) || !machine.running() || !machine.owner(owner)
                            || machine.revision() != start) return State.IDLE;
                    if (machine.sample() != sample) return State.WAITING;
                    if (machine.souls() < sample.price()) return State.NO_SOULS;
                    if (SignalInputs.level(world, x, y, z) > 0) return State.PAUSED;
                    if (!rules.isSpawningNPC() || rules.isAllNPCFrozen()) return State.BLOCKED;
                    if (decision == MachinePermissions.Decision.DENY) continue;
                    if (!cage(world, x, y, z, sample)) {
                        machine.assembled = false;
                        return State.CAGE;
                    }
                    if (Blocks.type(world, bx, by - 1, bz) != floor || !BlockMotion.clear(world, BlockPos.pack(bx, by, bz))
                            || !room(world, feet, shape, half, sample.height())) continue;
                }
                if (npc.spawnNPCWithSpaceValidation(store, sample.role(), null, feet, new Rotation3f(),
                        (role, ref, entities) -> MobTraits.spawned(sample.traits(), model, role, ref, entities))
                        == SpawnTestResult.TEST_OK) {
                    return State.DONE;
                }
                break;
            }
        }
        return State.NO_SPACE;
    }

    public static boolean growBloom(World world, int x, int y, int z, int stages, boolean simulate) {
        if (!world.isInThread() || y < 1 || stages < 1) return false;
        var bloom = at(world, x, y, z);
        if (bloom == null || bloom.kind() != Kind.BLOOM || bloom.progress() >= 7) return false;
        var soil = Blocks.type(world, x, y - 1, z);
        if (soil == null || !soil.getId().startsWith("Soil_")) return false;
        if (simulate) return true;
        int goal = Math.min(7, bloom.progress() + Math.min(7, stages));
        if (!Blocks.setState(world, x, y, z, "Stage" + goal)) return false;
        while (bloom.progress() < goal) bloom.grow();
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    public static boolean harvest(World world, int x, int y, int z, PlayerRef player) {
        var ref = world.isInThread() ? ChargeStations.live(world, player) : null;
        if (ref == null) return false;
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        var flower = at(world, x, y, z);
        var block = Blocks.type(world, x, y, z);
        if (flower == null || flower.kind() != Kind.BLOOM || flower.progress() != 7 || body == null || block == null
                || body.getPosition().distanceSquared(x + .5, y + .5, z + .5) > 36
                || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()) return false;
        var event = new BreakBlockEvent(world.getChunkStore(), null, new Vector3i(x, y, z), block);
        BlockBreaks.consult(ref, event);
        if (event.isCancelled() || event.getBlockType() != block || event.getChunkGrid() != world.getChunkStore()
                || !new Vector3i(x, y, z).equals(event.getTargetBlock()) || flower != at(world, x, y, z)
                || block != Blocks.type(world, x, y, z) || !Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE)
                || !flower.pick()) return false;
        BlockEntities.markChanged(world, x, y, z);
        collect(world, new Vector3d(x + .5, y + .5, z + .5));
        DroppedItems.drop(world, x + .5, y + .5, z + .5, new ItemStack(BLOOM, ThreadLocalRandom.current().nextInt(1, 3)));
        return true;
    }

    /** Native breaks call listeners before removing the plant. Settle once on its old
     * component after all vetoes and the actual removal, never on a replacement flower. */
    static void breakBloom(World world, BreakBlockEvent event, int x, int y, int z) {
        var flower = at(world, x, y, z);
        var block = Blocks.type(world, x, y, z);
        if (flower == null || flower.kind() != Kind.BLOOM || flower.progress() != 7 || block != event.getBlockType()) return;
        world.execute(() -> {
            if (!event.isCancelled() && event.getChunkGrid() == world.getChunkStore() && event.getBlockType() == block
                    && new Vector3i(x, y, z).equals(event.getTargetBlock()) && Blocks.type(world, x, y, z) == BlockType.EMPTY
                    && at(world, x, y, z) == null && flower.pick()) {
                collect(world, new Vector3d(x + .5, y + .5, z + .5));
            }
        });
    }

    public static final class Harvest extends SimpleInstantInteraction {
        public static final BuilderCodec<Harvest> CODEC = BuilderCodec
            .builder(Harvest.class, Harvest::new, SimpleInstantInteraction.CODEC)
            .documentation("Collect a ripe Soul Bloom and leave the roots to regrow.").build();

        @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

        @Override protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                                          @Nonnull CooldownHandler cooldown) {
            var commands = context.getCommandBuffer();
            var ref = context.getEntity();
            var target = context.getTargetBlock();
            context.getState().state = InteractionState.Failed;
            int grid = context.getTargetChunkGridNetworkId();
            if (commands == null || ref == null || target == null
                || grid != InteractionContext.INVALID_TARGET_CHUNK_GRID && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) return;
            var player = commands.getComponent(ref, PlayerRef.getComponentType());
            if (player == null) return;
            int x = target.x, y = target.y, z = target.z;
            var world = commands.getExternalData().getWorld();
            world.execute(() -> harvest(world, x, y, z, player));
            context.getState().state = InteractionState.Finished;
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var machine = at(world, x, y, z);
        if (machine == null) return;
        if (machine.kind() == Kind.BLOOM) {
            lines.add(machine.progress() == 7 ? "F · Harvest" : "Growth · " + machine.progress() + " / 7 · plant on soil");
            return;
        }
        lines.add(machine.state().title);
        lines.add(!machine.pipes() ? "Pipes closed · owner can enable with F"
            : machine.itemFaces().all() ? "Item pipes · all faces" : "Item pipes · split faces");
        if (machine.capacity() > 0) lines.add("Souls · " + machine.souls() + " / " + machine.capacity());
        if (machine.kind() == Kind.CRUCIBLE) lines.add("20 E/t per soul over 50 · keep power steady");
        if (machine.kind() == Kind.INFUSER) {
            lines.add(machine.grouped() ? "Charged crucibles · " + machine.sources() + " · draws from the fullest"
                : "Draws from the nearest charged Soul Crucible");
            lines.add("Range 15 · add the distances along all three axes");
        }
        if (machine.capturing()) lines.add("Capture armed · the next creature on top will die");
        var sample = machine.sample();
        if (sample != null) lines.add(sample.role() + " · cage " + sample.dimensions() + " below");
    }
}
