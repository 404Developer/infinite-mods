package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.PlacementSupport;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.EnumMap;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Spiral Roots are ordinary paid decoration but have no direct native harvest. */
final class SpiralRootTests {
    static final String ID = "Wood_Spiral_Roots";
    private static final String STONE = "Rock_Stone";
    private enum Lane { FREE, MISSING, CLAIM, SITE, LATE, MACHINE, OCCUPIED }
    private final EnumMap<Lane, Rig> lanes = new EnumMap<>(Lane.class);
    private final World world;
    private final SelfTest test;
    private final Rig unbound, hand;
    private boolean ceilingDenied, siteDenied, changed;

    SpiralRootTests(ConstructionCatalogueTests survey) {
        world = survey.world();
        test = survey.test();
        for (var lane : Lane.values()) lanes.put(lane, survey.new Rig(lane.ordinal(), ID, 300));
        unbound = survey.new Rig(8, ID, 300);
        hand = survey.new Rig(9, ID, 300);
    }

    private FieldMachine upper(Rig r) { return FieldMachines.at(world, r.px, r.py + 5, r.pz - 1); }
    private void ceiling(Rig r, String id) { test.place(r.px, r.py + 1, r.pz, id, Direction.UP); }
    private BlockType target(Rig r) { return Blocks.type(world, r.px, r.py, r.pz); }

    private List<ItemStack> loose(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 2), new Vector3d(r.px + 3, r.py + 4, r.pz + 3))
            .stream().map(ref -> ref.getStore().getComponent(ref, ItemComponent.getComponentType()).getItemStack()).toList();
    }

    private boolean retained(Rig r) {
        return r.placer().getAmount() == 400 && Containers.stacks(r.placer().input()).equals(List.of(new ItemStack(ID)));
    }

    private boolean paid(Rig r) {
        var block = target(r);
        return block == BlockType.getAssetMap().getAsset(ID) && block.getGathering() == null
            && r.placer().getAmount() == 0 && r.placer().input().isEmpty() && loose(r).isEmpty()
            && STONE.equals(Blocks.type(world, r.px, r.py + 1, r.pz).getId())
            && PlacementSupport.valid(world, BlockPos.pack(r.px, r.py, r.pz), block, Blocks.rotation(world, r.px, r.py, r.pz));
    }

    void run(PretendPlayer visitor, Runnable next) {
        for (var r : lanes.values()) r.build(visitor);
        ceiling(hand, STONE);
        test.expect(visitor.place(new ItemStack(ID), new Vector3i(hand.px, hand.py, hand.pz), RotationTuple.NONE),
            "a real player pays for native Spiral Roots hanging from stone");
        test.place(unbound.px, unbound.py, unbound.pz - unbound.reach, FieldMachines.PLACER, Direction.UP);
        test.later(6, () -> {
            for (var r : lanes.values()) {
                r.frame();
                r.backing(BlockType.getAssetMap().getAsset(ID));
            }
            test.when(() -> lanes.values().stream().allMatch(r -> r.ready() && Assemblies.isReady(world, r.px + 2, r.py, r.pz)),
                8 * world.getTps(), () -> offer(visitor, next));
        });
    }

    private boolean cell(MachinePermissions.Contact event, Lane lane, int dy) {
        var r = lanes.get(lane);
        return event.x() == r.px && event.y() == r.py + dy && event.z() == r.pz;
    }

    private boolean offer(Rig r) {
        var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
        if (port == null || port.insert(new ItemStack(ID), false) != 1) return false;
        r.placer().setEnergy(400);
        return true;
    }

    private void offer(PretendPlayer visitor, Runnable next) {
        var free = lanes.get(Lane.FREE);
        test.expect(!unbound.placer().takes(new ItemStack(ID))
            && !free.placer().takes(new ItemStack(ID).withMetadata("Custom", Codec.INTEGER, 1)),
            "Spiral Roots require a bound head and ordinary stock");
        var machine = lanes.get(Lane.MACHINE);
        ceiling(machine, "air");
        var cap = new Vector3i(machine.px, machine.py + 1, machine.pz);
        if (!test.expect(visitor.place(new ItemStack("Circuitry_Battery"), cap, RotationTuple.NONE),
                "install a battery above the guarded root site")) {
            next.run();
            return;
        }
        var ref = BlockModule.getBlockEntity(world, cap.x, cap.y, cap.z);
        var marker = PlacedByInteractionComponent.getComponentType();
        var owner = new UUID(5, 870);
        ref.getStore().putComponent(ref, marker, new PlacedByInteractionComponent(owner));
        var missing = lanes.get(Lane.MISSING);
        ceiling(missing, "air");
        missing.placer().toggleBridge();
        var actor = visitor.ref().getReference();
        var start = new Vector3d(actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition());
        var occupied = lanes.get(Lane.OCCUPIED);
        visitor.stand(occupied.px + .5, occupied.py - 1, occupied.pz + .5);
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world) return MachinePermissions.Decision.PASS;
            if (c.kind() == MachinePermissions.Kind.USE && cell(c, Lane.CLAIM, 1)) {
                ceilingDenied = visitor.ref().getUuid().equals(c.builder());
                return MachinePermissions.Decision.DENY;
            }
            if (c.kind() == MachinePermissions.Kind.PLACE && cell(c, Lane.SITE, 0)) {
                siteDenied = visitor.ref().getUuid().equals(c.builder());
                return MachinePermissions.Decision.DENY;
            }
            if (c.kind() == MachinePermissions.Kind.PLACE && cell(c, Lane.LATE, 0) && !changed) {
                changed = true;
                ceiling(lanes.get(Lane.LATE), "air");
            }
            return MachinePermissions.Decision.PASS;
        });
        boolean all = true;
        for (var entry : lanes.entrySet()) all &= test.expect(offer(entry.getValue()), "a powered Placer accepts Spiral Roots · " + entry.getKey());
        boolean ready = all;
        test.later(3 * world.getTps(), () -> {
            policy.close();
            visitor.stand(start.x, start.y, start.z);
            if (!ready) {
                next.run();
                return;
            }
            test.expect(paid(free), "one Spiral Roots item and 400 E install a supported hanging root without a pop");
            test.expect(ceilingDenied && siteDenied && changed, "the builder requests both root and ceiling permissions");
            test.expect(ref.isValid() && owner.equals(ref.getStore().getComponent(ref, marker).getWhoPlacedUuid()),
                "the machine and its builder are unchanged");
            for (var lane : Lane.values()) if (lane != Lane.FREE) {
                var r = lanes.get(lane);
                test.expect(target(r) == BlockType.EMPTY && retained(r) && loose(r).isEmpty(),
                    "no loose roots, placement or debit on rejected site · " + lane);
            }
            for (var lane : List.of(Lane.MISSING, Lane.LATE)) ceiling(lanes.get(lane), STONE);
            test.later(3 * world.getTps(), () -> resist(visitor, next));
        });
    }

    private void resist(PretendPlayer visitor, Runnable next) {
        for (var lane : Lane.values()) if (lane != Lane.MACHINE) {
            var r = lanes.get(lane);
            if (!test.expect(paid(r), "restored permissions and support allow exactly one paid placement · " + lane)) {
                next.run();
                return;
            }
            r.breaker().setEnergy(5240);
            upper(r).setEnergy(5240);
        }
        var free = lanes.get(Lane.FREE);
        test.expect(offer(free), "queue a second root for the same occupied position");
        test.later(5 * world.getTps(), () -> {
            for (var lane : Lane.values()) if (lane != Lane.MACHINE) {
                var r = lanes.get(lane);
                test.expect(ID.equals(target(r).getId()) && STONE.equals(Blocks.type(world, r.px, r.py + 1, r.pz).getId())
                        && loose(r).isEmpty() && (lane == Lane.FREE ? retained(r) : paid(r))
                        && r.breaker().getAmount() == 5240 && r.breaker().output().isEmpty()
                        && upper(r).getAmount() == 5240 && upper(r).output().isEmpty(),
                    "neither direct Dig nor Dig through the ceiling can detach or duplicate the root · " + lane);
            }
            detach(visitor, free, next);
        });
    }

    private boolean hit(PretendPlayer visitor, Vector3i pos, String name) {
        var actor = visitor.ref().getReference();
        var bar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var slot = bar.getActiveSlot();
        var before = bar.getActiveItem();
        var tool = new ItemStack(name);
        bar.getInventory().setItemStackForSlot(slot, tool, false);
        try {
            return BlockHarvestUtils.performBlockDamage(actor, actor, new Vector3i(pos), tool, tool.getItem().getTool(), null,
                false, 1f, 0, false, Blocks.sectionRef(world, pos.x, pos.y, pos.z), actor.getStore(), world.getChunkStore().getStore());
        } finally {
            bar.getInventory().setItemStackForSlot(slot, before, false);
        }
    }

    private void detach(PretendPlayer visitor, Rig r, Runnable next) {
        r.breaker().setEnergy(0);
        upper(r).setEnergy(0);
        var actor = visitor.ref().getReference();
        var start = new Vector3d(actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition());
        visitor.stand(r.px + .5, r.py, r.pz + 4.5);
        var root = new Vector3i(r.px, r.py, r.pz);
        var ceiling = new Vector3i(root).add(0, 1, 0);
        test.expect(!hit(visitor, root, "Tool_Hatchet_Iron") && ID.equals(target(r).getId()) && target(r) == target(hand)
                && loose(r).isEmpty() && loose(hand).isEmpty(), "a direct tool cannot harvest supported native Spiral Roots");
        // Catch only what the game drops when the builder explicitly mines the ceiling.
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
            if (dx != 0 || dz != 0) test.place(r.px + dx, r.py - 1, r.pz + dz, STONE, Direction.UP);
        try (var guard = BreakGuard.protect(world, ceiling)) {
            for (int i = 0; i < 4; i++) hit(visitor, ceiling, "Tool_Pickaxe_Iron");
            test.expect(guard.denied() > 0 && visitor.ref().getUuid().equals(guard.actor())
                    && ID.equals(target(r).getId()) && STONE.equals(Blocks.type(world, ceiling.x, ceiling.y, ceiling.z).getId()),
                "a native claim keeps both the ceiling and roots intact");
        }
        for (int i = 0; i < 4; i++) if (hit(visitor, ceiling, "Tool_Pickaxe_Iron")) break;
        visitor.stand(start.x, start.y, start.z);
        test.later(3 * world.getTps(), () -> {
            var drops = loose(r);
            test.expect(target(r) == BlockType.EMPTY && Blocks.type(world, ceiling.x, ceiling.y, ceiling.z) == BlockType.EMPTY
                    && retained(r) && r.breaker().output().isEmpty() && upper(r).output().isEmpty()
                    && drops.size() == 2 && drops.contains(new ItemStack(ID)) && drops.contains(new ItemStack("Rock_Stone_Cobble")),
                "losing support drops exactly one Spiral Roots with the cobble and never spends the queued replacement · " + drops);
            next.run();
        });
    }
}
