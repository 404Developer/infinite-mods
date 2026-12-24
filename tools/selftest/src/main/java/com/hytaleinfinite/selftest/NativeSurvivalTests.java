package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.portals.components.PortalDevice;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Real paid arms above a native water cell or a dry portal pad. All lanes are in the same prepared column. */
final class NativeSurvivalTests {
    private static final String PAD = "Portal_Device", TRAP = "Tool_Fishing_Trap";
    private enum Lane {
        VETO, LOADING, LINKED, OPENED, COPY, FOREIGN, PAD_RETURN,
        CLAIM, DRY, PROGRESS, BAIT, CATCH, GENERATION, EXECUTIONS, CLOCK, SWAP, TRAP_RETURN
    }

    private static volatile NativeSurvivalTests active;
    private final EnumMap<Lane, Rig> lanes = new EnumMap<>(Lane.class);
    private final SelfTest test;
    private final World world;
    private boolean veto, claim;
    private Instant first;

    NativeSurvivalTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        for (var lane : Lane.values()) {
            lanes.put(lane, survey.new Rig(lane.ordinal(), lane.ordinal() <= Lane.PAD_RETURN.ordinal() ? PAD : TRAP, 276));
        }
    }

    static void veto(World world, PlaceBlockEvent event) {
        var trial = active;
        if (trial == null || trial.world != world) return;
        var r = trial.lanes.get(Lane.VETO);
        var cell = event.getTargetBlock();
        if (cell != null && cell.y == r.py && Math.abs(cell.x - r.px) + Math.abs(cell.z - r.pz) == 1) {
            trial.veto = true;
            event.setCancelled(true);
        }
    }

    private static Vector3i site(Rig r) { return new Vector3i(r.px, r.py, r.pz); }

    private FarmingBlock trap(Lane lane) {
        var r = lanes.get(lane);
        return BlockEntities.get(FarmingBlock.getComponentType(), world, r.px, r.py, r.pz);
    }

    private PortalDevice pad(Lane lane) {
        var r = lanes.get(lane);
        return BlockEntities.get(PortalDevice.getComponentType(), world, r.px, r.py, r.pz);
    }

    private Instant now() {
        return world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
    }

    void run(PretendPlayer visitor, Runnable next) {
        lanes.forEach((lane, rig) -> rig.build(visitor, lane != Lane.FOREIGN));
        test.later(6, () -> lanes.values().forEach(Rig::frame));
        test.when(() -> lanes.values().stream().allMatch(Rig::ready), 8 * world.getTps(), () -> offer(visitor, next));
    }

    private void offer(PretendPlayer visitor, Runnable next) {
        var probe = lanes.get(Lane.CLAIM);
        var policy = MachinePermissions.register(contact -> {
            if (contact.world() != world || contact.kind() != MachinePermissions.Kind.USE || contact.x() != probe.px
                    || contact.z() != probe.pz || contact.y() != probe.py - 1) return MachinePermissions.Decision.PASS;
            claim = visitor.ref().getUuid().equals(contact.builder());
            return MachinePermissions.Decision.DENY;
        });
        active = this;
        var soft = BlockType.getAssetMap().getAsset(TRAP).getGathering().getSoft();
        var drops = BlockHarvestUtils.getDrops(BlockType.getAssetMap().getAsset(TRAP), 1, soft.getItemId(), soft.getDropListId());
        test.expect(drops.equals(List.of(new ItemStack(TRAP))), "a hand pickup has no carried time, bait or catch");
        test.expect(!probe.placer().takes(new ItemStack(TRAP).withMetadata("LastTickGameTime", Codec.INSTANT, now()))
                && !probe.placer().takes(new ItemStack(PAD).withMetadata("DestinationWorld", Codec.UUID_STRING, UUID.randomUUID())),
            "stock cannot install a forged fishing clock or portal link");
        lanes.values().forEach(Rig::supply);
        var dry = lanes.get(Lane.DRY);
        Fluids.set(world, dry.px, dry.py - 1, dry.pz, null, 0);
        test.later(2 * world.getTps(), () -> {
            active = null;
            policy.close();
            test.expect(veto && claim, "an outer portal cell and the water beneath a trap each received a veto · " + veto + " " + claim);
            for (var lane : List.of(Lane.VETO, Lane.CLAIM, Lane.DRY)) {
                var r = lanes.get(lane);
                test.expect(Blocks.type(world, r.px, r.py, r.pz) == BlockType.EMPTY && r.placer().getAmount() == 400
                        && Containers.stacks(r.placer().input()).equals(List.of(new ItemStack(r.id))),
                    "no charge, stock or site lost on " + lane);
                r.placer().setEnergy(0);
            }
            for (var entry : lanes.entrySet()) {
                var lane = entry.getKey();
                if (lane == Lane.VETO || lane == Lane.CLAIM || lane == Lane.DRY) continue;
                var r = entry.getValue();
                if (!test.expect(r.placer().getAmount() == 0 && r.placer().input().isEmpty()
                        && (PAD.equals(r.id) ? pad(lane) != null : trap(lane) != null),
                        "400 E places one real device in " + lane + " · " + r.placer().status() + " " + r.placer().getAmount()
                            + " E at " + site(r) + " " + Blocks.type(world, r.px, r.py, r.pz).getId())) {
                    next.run();
                    return;
                }
            }
            attempts(visitor, next);
        });
    }

    private void replace(Lane lane, PortalDevice replacement) {
        var r = lanes.get(lane);
        var ref = BlockModule.getBlockEntity(world, r.px, r.py, r.pz);
        ref.getStore().replaceComponent(ref, PortalDevice.getComponentType(), replacement);
    }

    @SuppressWarnings("unchecked")
    private <T extends Component<ChunkStore>> void save(ComponentType<ChunkStore, T> type, Rig r, UUID owner) {
        var ref = BlockModule.getBlockEntity(world, r.px, r.py, r.pz);
        var tag = ref.getStore().getComponent(ref, type);
        if (!test.expect(tag != null, "placement evidence on " + r.id)) return;
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var saved = codec.encode((T) tag.cloneSerializable(), new ExtraInfo()).asDocument();
        var restored = codec.decode(saved, new ExtraInfo());
        var copied = codec.encode((T) tag.clone(), new ExtraInfo()).asDocument();
        test.expect(saved.equals(codec.encode(restored, new ExtraInfo())) && owner.toString().equals(saved.getString("Builder").getValue())
                && !copied.containsKey("Builder") && (PAD.equals(r.id) ? !saved.containsKey("Started")
                    : first.equals(Codec.INSTANT.decode(saved.get("Started"), new ExtraInfo()))),
            "save retains ownership and the native start only on the original " + r.id);
    }

    private void attempts(PretendPlayer visitor, Runnable next) {
        var water = lanes.get(Lane.TRAP_RETURN);
        var original = trap(Lane.TRAP_RETURN);
        first = original.getLastTickGameTime();
        var restored = FarmingBlock.CODEC.decode(FarmingBlock.CODEC.encode(original, new ExtraInfo()), new ExtraInfo());
        if (!test.expect(first != null && first.equals(restored.getLastTickGameTime()) && restored.getGrowthProgress() == 0
                && restored.getGeneration() == 0 && restored.getExecutions() == 0 && "Default".equals(restored.getCurrentStageSet())
                && Fluids.level(world, water.px, water.py - 1, water.pz) > 0,
                "native unbaited initialization and stored clock survive a save " + restored)) {
            next.run();
            return;
        }
        var type = ChunkStore.REGISTRY.getData().getComponentType("CircuitryFixtureOrigin");
        save(type, water, visitor.ref().getUuid());
        save(type, lanes.get(Lane.PAD_RETURN), visitor.ref().getUuid());

        // Use a fictitious unloaded identity, never the server's own world, as the destination.
        var linked = PortalDevice.CODEC.encode(pad(Lane.LINKED), new ExtraInfo()).asDocument();
        linked.put("DestinationWorld", Codec.UUID_BINARY.encode(UUID.randomUUID(), new ExtraInfo()));
        replace(Lane.LINKED, PortalDevice.CODEC.decode(linked, new ExtraInfo()));
        replace(Lane.OPENED, new PortalDevice(pad(Lane.OPENED).getConfig(), PAD));
        replace(Lane.COPY, (PortalDevice) pad(Lane.COPY).clone());
        trap(Lane.PROGRESS).setGrowthProgress(.01f);
        trap(Lane.BAIT).setCurrentStageSet("Baited");
        var mature = lanes.get(Lane.CATCH);
        test.expect(Blocks.setState(world, mature.px, mature.py, mature.pz, "StageFinal"), "native full trap state");
        trap(Lane.GENERATION).setGeneration(1);
        trap(Lane.EXECUTIONS).setExecutions(1);
        trap(Lane.CLOCK).setLastTickGameTime(trap(Lane.CLOCK).getLastTickGameTime().plusSeconds(1));
        var swap = lanes.get(Lane.SWAP);
        var ref = BlockModule.getBlockEntity(world, swap.px, swap.py, swap.pz);
        ref.getStore().replaceComponent(ref, FarmingBlock.getComponentType(), restored);

        var pending = new CompletableFuture<Void>();
        var guard = BreakGuard.observe(world, site(lanes.get(Lane.LOADING)), () -> pad(Lane.LOADING).setPendingWorld(pending));
        lanes.forEach((lane, rig) -> {
            if (lane != Lane.VETO && lane != Lane.CLAIM && lane != Lane.DRY) rig.breaker().setEnergy(5240);
        });
        test.later(4 * world.getTps(), () -> {
            guard.close();
            test.expect(visitor.ref().getUuid().equals(guard.actor()) && pad(Lane.LOADING) != null && pad(Lane.LOADING).isLoadingWorld(),
                "a future started inside the native break hook aborts the authorized cut");
            for (var entry : lanes.entrySet()) {
                var lane = entry.getKey();
                if (lane == Lane.VETO || lane == Lane.CLAIM || lane == Lane.DRY) continue;
                var r = entry.getValue();
                if (lane == Lane.PAD_RETURN || lane == Lane.TRAP_RETURN) {
                    r.finish();
                    continue;
                }
                var live = Blocks.withoutState(Blocks.type(world, r.px, r.py, r.pz));
                test.expect(live != null && r.id.equals(live.getId()) && r.breaker().getAmount() == 5240
                        && r.breaker().output().isEmpty() && DroppedItems.within(world,
                            new Vector3d(r.px - 1, r.py - 1, r.pz - 1), new Vector3d(r.px + 2, r.py + 1, r.pz + 2)).isEmpty(),
                    "leave protected device and full energy with no loose stack or tray copy on " + lane);
                r.breaker().setEnergy(0);
            }
            pending.cancel(false);
            reinstall(visitor, water, next);
        });
    }

    private void reinstall(PretendPlayer visitor, Rig r, Runnable next) {
        var bin = r.breaker().output();
        var stack = bin.getItemStack((short) 0);
        var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
        if (!test.expect(new ItemStack(TRAP).equals(stack) && bin.removeItemStackFromSlot((short) 0, 1).succeeded()
                && port != null && port.insert(stack, false) == 1, "move that same plain trap into the Placer")) {
            next.run();
            return;
        }
        var offered = now();
        r.placer().setEnergy(400);
        test.later(2 * world.getTps(), () -> {
            var plant = trap(Lane.TRAP_RETURN);
            test.expect(plant != null && plant.getLastTickGameTime() != null && !plant.getLastTickGameTime().isBefore(offered)
                    && plant.getGrowthProgress() == 0 && r.placer().getAmount() == 0 && r.placer().input().isEmpty()
                    && bin.isEmpty() && Fluids.level(world, r.px, r.py - 1, r.pz) > 0,
                "a second paid placement starts anew, keeps its water and carries no elapsed time or duplicate");
            r.breaker().setEnergy(5240);
            test.later(4 * world.getTps(), () -> {
                r.finish();
                placeByHand(visitor, r, next);
            });
        });
    }

    private void placeByHand(PretendPlayer visitor, Rig r, Runnable next) {
        var bin = r.breaker().output();
        var stack = bin.getItemStack((short) 0);
        if (!test.expect(new ItemStack(TRAP).equals(stack) && bin.removeItemStackFromSlot((short) 0, 1).succeeded(),
                "one plain trap ready to place by hand")) {
            next.run();
            return;
        }
        var start = now();
        if (!test.expect(visitor.place(stack, site(r), RotationTuple.NONE)
                && trap(Lane.TRAP_RETURN) != null && start.equals(trap(Lane.TRAP_RETURN).getLastTickGameTime())
                && !start.isBefore(first) && bin.isEmpty(), "reinstall by hand begins at the current native time")) {
            next.run();
            return;
        }
        // The native placement wakes farming. By the first stroke this trap has earned progress.
        r.breaker().setEnergy(5240);
        test.later(4 * world.getTps(), () -> {
            var plant = trap(Lane.TRAP_RETURN);
            test.expect(plant != null && plant.getLastTickGameTime().isAfter(start) && plant.getGrowthProgress() > 0
                    && visitor.ref().getUuid().equals(HandFixtureTests.owner(world, r))
                    && r.breaker().getAmount() == 5240 && bin.isEmpty() && Fluids.level(world, r.px, r.py - 1, r.pz) > 0,
                "Dig leaves the owner's hand-placed trap, first earned progress, water and energy intact");
            next.run();
        });
    }
}
