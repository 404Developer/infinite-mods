package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.TankPage;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.mobile.TankPlacement;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** Rebuild square tanks after edits or chunk changes. Leave idle tanks alone. */
public final class KineticTanks extends BlockTracker {
    private static final int WIDTH = 3;

    static final class Changes {
        final LongOpenHashSet draw = new LongOpenHashSet();
        final List<KineticTank> creative = new ArrayList<>();
        final Set<TankVolume> boilers = Collections.newSetFromMap(new WeakHashMap<>());
        boolean rebuild;
        boolean incompatible;
    }

    private final WorldCache<Changes> changes = new WorldCache<>();

    private KineticTanks() {
        super(KineticTank.type);
    }

    public static void setup(JavaPlugin plugin) {
        KineticTank.type = plugin.getChunkStoreRegistry().registerComponent(
            KineticTank.class, KineticTank.ID, KineticTank.CODEC);
        FluidLookup.registerComponent(KineticTank.type);
        TankPage.register(KineticTank.CREATIVE, KineticTank.type, true);
        CreativeVessel.register(plugin);
        TankUse.register(plugin);
        Inspector.register(KineticTanks::inspect);
        WrenchInteraction.register((world, buffer, player, pos) -> {
            var tank = KineticTank.at(world, pos.x, pos.y, pos.z);
            if (tank == null) {
                return false;
            }
            var movement = buffer.getComponent(player, MovementStatesComponent.getComponentType());
            var states = movement == null ? null : movement.getMovementStates();
            var ref = buffer.getComponent(player, PlayerRef.getComponentType());
            if (tank.volume == null || tank.volume.capacity() == 0
                || !tank.volume.wrench(states != null && states.crouching, ref == null ? null : ref.getUuid())) {
                return false;
            }
            if (tank.creative && ref != null) {
                ref.sendMessage(Message.raw("Creative Fluid Tank · " + FluidContainers.name(tank.mode())));
            }
            return true;
        });
    }

    public static void start(JavaPlugin plugin) {
        KineticTanks tanks = new KineticTanks();
        plugin.getChunkStoreRegistry().registerSystem(tanks);
        BlockMotion.registerFitting("Kinetic_Fluid_Tank", tanks::capture);
        BlockMotion.registerFitting(KineticTank.CREATIVE, tanks::capture);
        WorldTicks.register(tanks::tick);
    }

    private BlockMotion.Settings capture(World world, long pos) {
        var tank = KineticTank.at(world, x(pos), y(pos), z(pos));
        if (tank == null) return null;
        KineticTank saved = tank.clone();
        return (target, cell) -> {
            var placed = KineticTank.at(target, x(cell), y(cell), z(cell));
            var edits = changes.get(target);
            if (placed == null || edits == null || placed.creative != saved.creative) return false;
            placed.selection = saved.selection;
            placed.sample = saved.sample;
            placed.covered = saved.covered;
            placed.share.set(saved.share.fluid(), saved.share.amount());
            if (placed.creative && (placed.trays != null || saved.trays != null)) {
                placed.exchange().restore(saved.trays);
            }
            // A sliding column may keep an identical block in the middle of the move.
            // Break its old port even if no block change event was needed at that cell.
            TankVolume.reset(placed, edits);
            edits.rebuild = true;
            BlockEntities.markChanged(target, x(cell), y(cell), z(cell));
            return true;
        };
    }

    public static boolean wrench(World world, int x, int y, int z) {
        return wrench(world, x, y, z, false);
    }

    public static boolean wrench(World world, int x, int y, int z, boolean alternate) {
        KineticTank tank = KineticTank.at(world, x, y, z);
        if (tank == null || tank.volume == null || tank.volume.capacity() == 0) {
            return false;
        }
        return tank.volume.wrench(alternate, null);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        KineticTank tank = KineticTank.at(world, x, y, z);
        if (tank == null || tank.volume == null) {
            return;
        }
        TankVolume volume = tank.volume;
        if (tank.creative) {
            if (tank.awaitingSample()) {
                lines.add("Learn · waiting for a pipe or container to deliver a liquid");
                lines.add("The first delivery sets the supply. Later deliveries are discarded.");
            } else {
                lines.add(volume.canExtract() ? "Unlimited " + FluidContainers.name(volume.fluid()) : "Drain · accepts any fluid");
                lines.add(!volume.canExtract() ? "Crouch and wrench here to learn the next delivery."
                    : tank.sample.isEmpty() ? "Use a filled canister to set a supply that also drains."
                    : "Sampled supply · also drains all incoming fluids");
            }
            lines.add("Use the Infinite Wrench to cycle fluids. Crouch to switch groups.");
        } else {
            String id = volume.amount() == 0 ? "Empty" : FluidContainers.name(volume.fluid());
            lines.add(id + " · " + Format.number(volume.amount()) + " / " + Format.number(volume.capacity()) + " mB");
            var boiler = volume.boiler;
            if (boiler != null) {
                lines.add("Boiler level " + boiler.level() + " · " + boiler.engines() + " engine(s) · "
                    + Format.number(boiler.supply()) + " SU");
                if (boiler.freshFeed()) lines.add(volume.amount() >= volume.capacity()
                    ? "Continuous feed · Drain some water to make room" : "Continuous feed · Only incoming water makes steam");
                lines.add(boiler.wrongFluid() ? "Drain this tank and supply water."
                    : "Pressure " + boiler.pressure() * 25 + "% · " + Format.number(boiler.consumption()) + " mB/s");
            }
            int target = KineticTank.sections(volume) * KineticTank.capacityPerSection();
            if (volume.amount() > target) lines.add("Drain below " + Format.number(target) + " mB before refilling.");
            lines.add(volume.width + " × " + volume.width + " · " + volume.height() + " high");
            lines.add("Use the Infinite Wrench to " + (tank.covered ? "reveal" : "cover") + " the windows.");
        }
    }

    @Override
    public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityAdded(ref, reason, store, buffer);
        var pos = BlockEntities.position(ref, buffer);
        KineticTank tank = buffer.getComponent(ref, KineticTank.type);
        if (pos == null || tank == null) {
            return;
        }
        tank.position = BlockPos.pack(pos.x, pos.y, pos.z);
        tank.info = buffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
        if (tank.creative) {
            if (CreativeVessel.restore(buffer.getExternalData().getWorld(), tank, reason)) tank.info.markNeedsSaving(buffer);
        } else if (tank.storedAmount() == 0) {
            var world = buffer.getExternalData().getWorld();
            var stored = KineticTank.stored(TankPlacement.claim(world, tank.position, KineticTank.BLOCK));
            if (stored != null) tank.restoreShare(stored);
        }
        Changes edits = changes.computeIfAbsent(buffer.getExternalData().getWorld(), ignored -> new Changes());
        edits.rebuild = true;
        // Neighbouring pipes may look for a port before the first tick.
        TankVolume.join(new ArrayList<>(List.of(tank)), 1, edits);
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityRemove(ref, reason, store, buffer);
        KineticTank tank = buffer.getComponent(ref, KineticTank.type);
        if (tank != null && tank.volume != null) {
            boolean broken = reason == RemoveReason.REMOVE
                && !StorageTransfer.moving(buffer.getExternalData().getWorld(), tank.position);
            if (broken && tank.creative && tank.trays != null) {
                var at = BlockEntities.position(ref, buffer);
                if (at != null) ScatterOnBreak.release(buffer.getExternalData().getWorld(), at, tank.trays.contents());
            }
            tank.volume.detach(tank, broken, buffer);
            tank.info = null;
            Changes edits = changes.get(buffer.getExternalData().getWorld());
            edits.rebuild = true;
            edits.draw.remove(tank.position);
        }
    }

    private void tick(World world) {
        Changes edits = changes.get(world);
        if (edits == null) {
            return;
        }
        if (edits.rebuild) {
            edits.rebuild = false;
            edits.incompatible = false;
            connect(world, edits);
        }
        if (!edits.creative.isEmpty()) {
            int steps = WorldTicks.steps(world.getTick(), world.getTps(), 20);
            for (var tank : edits.creative) {
                if (tank.trays == null || tank.volume == null) continue;
                for (int i = 0; i < steps && tank.trays.step(tank.volume); i++) {
                    tank.info.markNeedsSaving();
                }
            }
        }
        if (!edits.boilers.isEmpty()) {
            // Allow one complete firing interval even on worlds ticking faster than the boiler.
            long before = world.getTick() - Math.max(1, Math.ceilDiv(world.getTps(), 20));
            edits.boilers.removeIf(volume -> volume.expired(before));
        }
        if (!edits.draw.isEmpty()) {
            long[] draw = edits.draw.toLongArray();
            edits.draw.clear();
            for (long pos : draw) {
                KineticTank tank = KineticTank.at(world, x(pos), y(pos), z(pos));
                if (tank != null) {
                    Blocks.setState(world, x(pos), y(pos), z(pos), tank.state());
                }
            }
        }
    }

    // A stable origin and width selection make loading order irrelevant to the final shape.
    private void connect(World world, Changes edits) {
        edits.creative.clear();
        long[] positions = positions(world);
        LongArrays.quickSort(positions, (a, b) -> {
            int dy = Integer.compare(y(a), y(b));
            int dx = Integer.compare(x(a), x(b));
            return dy != 0 ? dy : dx != 0 ? dx : Integer.compare(z(a), z(b));
        });
        var free = new Long2ObjectOpenHashMap<KineticTank>();
        for (long pos : positions) {
            KineticTank tank = KineticTank.at(world, x(pos), y(pos), z(pos));
            if (tank == null) continue;
            // Restoring a component in place keeps the block entity and skips onEntityAdded.
            if (tank.info == null) {
                var ref = BlockModule.getBlockEntity(world, x(pos), y(pos), z(pos));
                if (ref == null || !ref.isValid()) continue;
                tank.info = ref.getStore().getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
                if (tank.info == null) continue;
                tank.position = pos;
            }
            if (tank.creative) edits.creative.add(tank);
            free.put(pos, tank);
        }
        for (long pos : positions) {
            KineticTank bottom = free.get(pos);
            if (bottom == null) {
                continue;
            }
            int width = 1;
            int size = 0;
            for (int w = 1; w <= WIDTH; w++) {
                int height = height(free, bottom, w, edits);
                if (height == 0) {
                    break;
                }
                if (w * w * height >= size) {
                    width = w;
                    size = w * w * height;
                }
            }
            List<KineticTank> tank = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                tank.add(free.remove(BlockPos.offset(pos, i % width, i / (width * width), i / width % width)));
            }
            TankVolume.join(tank, width, edits);
        }
    }

    private static int height(Long2ObjectOpenHashMap<KineticTank> free, KineticTank bottom, int width, Changes edits) {
        String id = "";
        int limit = KineticSettings.current().tankHeight();
        for (int h = 0; h < limit; h++) {
            for (int dx = 0; dx < width; dx++) {
                for (int dz = 0; dz < width; dz++) {
                    KineticTank tank = free.get(BlockPos.offset(bottom.position, dx, h, dz));
                    if (tank == null || tank.creative != bottom.creative) {
                        return h;
                    }
                    if (tank.share.amount() > 0) {
                        if (!id.isEmpty() && !id.equals(tank.share.fluid())) {
                            edits.incompatible = true;
                            return h;
                        }
                        id = tank.share.fluid();
                    }
                }
            }
        }
        return limit;
    }
}
