package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Aim at a real support and approach from the side so Dig hits the fixture, never the ceiling. */
record CeilingFixtureTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone";
    private static final UUID OTHER = new UUID(1, 716);

    private enum Lane {
        ACCEPTOR("Acceptor_Module"), SPEED("Speed_Module"), FILTER("Item_Filter"), BOOSTER("Pipe_Booster"),
        PANEL("Industrial_Light"), HANGING("Hanging_Light"), STATUS("Status_Beacon"), WARNING("Warning_Beacon"),
        DOOR("Hangar_Door"), COVER("Duct_Cover"), FAN("Duct_Fan"), FRAME("Duct_Frame"), SECTION("Duct_Section"),
        SWITCH("Industrial_Switch"), WALL("Industrial_Light"), FOREIGN("Warning_Beacon"), SAMPLE("Item_Filter"),
        BATTERY("Battery"), LINE("Item_Pipe");

        final String id;
        Lane(String name) { id = "Circuitry_" + name; }
        boolean wall() { return this == WALL || this == LINE; }

        String host() {
            return switch (this) {
                case ACCEPTOR, FILTER, SAMPLE -> "Circuitry_Pulverizer";
                case SPEED -> "Circuitry_Powered_Furnace";
                case BOOSTER -> "Circuitry_Item_Pipe";
                default -> STONE;
            };
        }
    }

    private int px(Lane lane) { return x + 2 + lane.ordinal() % 5 * 6; }
    private int pz(Lane lane) { return z + 2 + lane.ordinal() / 5 * 7; }
    private Vector3i at(Lane lane) { return new Vector3i(px(lane), y, pz(lane)); }
    private Vector3i pad(Lane lane) { return lane.wall() ? at(lane).add(-1, 0, 0) : at(lane).add(0, 1, 0); }
    private FieldMachine head(Lane lane) { return FieldMachines.at(world, px(lane), y, pz(lane) - 1); }

    void run(PretendPlayer visitor, Runnable next) {
        var lanes = List.of(Lane.values());
        for (var lane : lanes) {
            var host = pad(lane);
            test.place(host.x, host.y, host.z, lane.host(), Direction.UP);
            visitor.stand(px(lane) + .5, y, pz(lane) + 2.5);
            test.expect(visitor.place(new ItemStack(FieldMachines.BREAKER), at(lane).add(0, 0, -1), RotationTuple.NONE),
                "install the owner's side-on Breaker for " + lane);
        }
        test.later(7, () -> {
            var catalogue = new ConstructionCatalogueTests(test, world, x, z);
            for (var lane : lanes) {
                var host = pad(lane);
                var rig = catalogue.new Rig(lane.ordinal(), lane.id, y);
                rig.frame(host.x, host.y, host.z);
                rig.frame(px(lane), y, pz(lane) - 1);
                if (head(lane).crops()) head(lane).toggleCrops();
                head(lane).cycleMode();
            }
            test.when(() -> lanes.stream().allMatch(this::ready), 8 * world.getTps(), () -> install(visitor, next));
        });
    }

    private boolean ready(Lane lane) {
        var host = pad(lane);
        return Assemblies.isReady(world, host.x, host.y, host.z) && Assemblies.isReady(world, px(lane), y, pz(lane) - 1);
    }

    private void install(PretendPlayer visitor, Runnable next) {
        var actor = visitor.ref().getReference();
        var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
        var old = new Rotation3f(head.getRotation());
        try {
            for (var lane : Lane.values()) {
                var host = pad(lane);
                if (lane.wall()) visitor.stand(px(lane) + 3.75, y - .55, pz(lane) + .5);
                else visitor.stand(px(lane) + 2.5, y - 3.1, pz(lane) + 1.5);
                head.setRotation(Rotation3f.lookAt(BlockHit.eye(actor.getStore(), actor),
                    new Vector3d(host.x + .5, host.y + .5, host.z + .5)));
                var turn = lane == Lane.BATTERY ? RotationTuple.get(Blocks.rotationFacing(Direction.DOWN)) : RotationTuple.NONE;
                test.expect(ready(lane) && host.equals(KineticPlacement.clicked(world, actor.getStore(), actor, at(lane)))
                        && visitor.place(new ItemStack(lane.id), at(lane), turn),
                    "aim at the live support and pay for " + lane);
            }
        } finally {
            head.setRotation(old);
            visitor.stand(x + .5, y, z + .5);
        }
        test.later(world.getTps(), () -> start(visitor, next));
    }

    private void mounts(UUID owner) {
        for (var lane : Lane.values()) {
            var block = Blocks.type(world, px(lane), y, pz(lane));
            var turn = Blocks.rotation(world, px(lane), y, pz(lane));
            int sign = lane == Lane.FILTER || lane == Lane.BOOSTER || lane == Lane.SAMPLE ? 1 : -1;
            var pos = BlockPos.pack(px(lane), y, pz(lane));
            var host = pad(lane);
            test.expect(lane.id.equals(Blocks.withoutState(block).getId())
                    && (lane == Lane.LINE || host.equals(at(lane).add(Blocks.rotate(turn, 0, sign, 0))))
                    && Blocks.spaces(world, px(lane), y, pz(lane)).length == (lane == Lane.DOOR ? 3 : 1),
                "native mounting orientation and full footprint for " + lane);
            if (lane == Lane.FRAME || lane == Lane.SECTION || lane == Lane.LINE || lane == Lane.BATTERY) continue;
            var fixture = FieldFixtures.player(world, pos, block, owner);
            test.expect(fixture != null && fixture.supports().equals(List.of(BlockPos.pack(host.x, host.y, host.z)))
                    && FieldFixtures.player(world, pos, block, OTHER) == null && FieldFixtures.player(world, pos, block, null) == null,
                "only the owner can recover " + lane + " with the clicked support");
        }
    }

    private void start(PretendPlayer visitor, Runnable next) {
        var owner = visitor.ref().getUuid();
        mounts(owner);
        long furnace = BlockPos.pack(px(Lane.SPEED), y + 1, pz(Lane.SPEED));
        var frame = Assemblies.parts(world, furnace).clone();
        test.expect(frame.length > 0 && ready(Lane.SPEED), "the Speed module is under a complete furnace");
        // An unrelated ceiling still blocks a wall lamp. A second fitting into a suspended fan
        // and a horizontal pipe run without a ceiling must each independently stop a stroke.
        test.place(px(Lane.WALL), y + 1, pz(Lane.WALL), STONE, Direction.UP);
        test.place(px(Lane.FAN), y - 1, pz(Lane.FAN), Lane.FILTER.id, Direction.UP);
        test.place(px(Lane.LINE) + 1, y, pz(Lane.LINE), Lane.LINE.id, Direction.UP);
        var sample = ItemFilter.at(world, px(Lane.SAMPLE), y, pz(Lane.SAMPLE));
        test.expect(sample != null && sample.remember(new ItemStack(STONE)), "record a filter sample");
        var foreign = BlockModule.getBlockEntity(world, px(Lane.FOREIGN), y, pz(Lane.FOREIGN));
        var stamp = PlacedByInteractionComponent.getComponentType();
        foreign.getStore().putComponent(foreign, stamp, new PlacedByInteractionComponent(OTHER));
        visitor.stand(px(Lane.PANEL) + .5, y, pz(Lane.PANEL) + .5);
        var denied = EnumSet.noneOf(Lane.class);
        var guard = MachinePermissions.register(c -> {
            if (c.world() == world && owner.equals(c.builder()) && FieldMachines.BREAKER.equals(c.action())) {
                for (var lane : List.of(Lane.ACCEPTOR, Lane.FRAME, Lane.DOOR)) {
                    if (c.x() == px(lane) && c.z() == pz(lane) && (lane == Lane.DOOR
                            ? c.kind() == MachinePermissions.Kind.BREAK && c.y() == y - 2
                            : c.kind() == MachinePermissions.Kind.USE && c.y() == y + 1)) {
                        denied.add(lane);
                        return MachinePermissions.Decision.DENY;
                    }
                }
            }
            return MachinePermissions.Decision.PASS;
        });
        var change = BreakGuard.observe(world, at(Lane.HANGING),
            () -> test.place(px(Lane.HANGING), y + 1, pz(Lane.HANGING), "Rock_Basalt", Direction.UP));
        CanisterTests.FORBID.set(pad(Lane.BOOSTER));
        for (var lane : Lane.values()) head(lane).setEnergy(5240);
        test.later(4 * world.getTps(), () -> {
            CanisterTests.FORBID.remove();
            guard.close();
            change.close();
            test.expect(denied.size() == 3 && owner.equals(change.actor()), "consult each support and the last suspended door cell");
            for (var lane : List.of(Lane.ACCEPTOR, Lane.FRAME, Lane.DOOR, Lane.BOOSTER, Lane.PANEL, Lane.HANGING, Lane.FAN,
                    Lane.WALL, Lane.FOREIGN, Lane.SAMPLE, Lane.BATTERY, Lane.LINE)) check(lane, false);
            visitor.stand(x + .5, y, z + .5);
            test.place(px(Lane.WALL), y + 1, pz(Lane.WALL), "air", Direction.UP);
            test.place(px(Lane.FAN), y - 1, pz(Lane.FAN), "air", Direction.UP);
            test.place(px(Lane.LINE) + 1, y, pz(Lane.LINE), "air", Direction.UP);
            test.later(4 * world.getTps(), () -> {
                for (var lane : Lane.values()) {
                    check(lane, lane != Lane.FOREIGN && lane != Lane.SAMPLE && lane != Lane.BATTERY);
                }
                test.expect(foreign.isValid() && OTHER.equals(foreign.getStore().getComponent(foreign, stamp).getWhoPlacedUuid())
                        && sample == ItemFilter.at(world, px(Lane.SAMPLE), y, pz(Lane.SAMPLE))
                        && Containers.stacks(sample.samples()).equals(List.of(new ItemStack(STONE))),
                    "retain the original foreign owner and the filter's recorded sample");
                test.expect(Arrays.equals(frame, Assemblies.parts(world, furnace)) && ready(Lane.SPEED),
                    "the original furnace assembly is intact");
                for (var lane : Lane.values()) head(lane).setEnergy(0);
                next.run();
            });
        });
    }

    private void check(Lane lane, boolean recovered) {
        int a = px(lane), b = pz(lane);
        var host = pad(lane);
        String expected = lane == Lane.HANGING ? "Rock_Basalt" : lane.host();
        String support = Blocks.withoutState(Blocks.type(world, host.x, host.y, host.z)).getId();
        boolean intact = expected.equals(support);
        for (int dy = 0; dy >= (lane == Lane.DOOR ? -2 : 0); dy--) {
            var block = Blocks.type(world, a, y + dy, b);
            intact &= recovered ? block == BlockType.EMPTY && BlockModule.getBlockEntity(world, a, y + dy, b) == null
                : lane.id.equals(Blocks.withoutState(block).getId()) && Blocks.base(world, a, y + dy, b) == BlockPos.pack(a, y, b);
        }
        var output = Containers.stacks(head(lane).output());
        var loose = DroppedItems.within(world, new Vector3d(a - 2, y - 3, b - 1), new Vector3d(a + 3, y + 3, b + 2));
        test.expect(intact && head(lane).getAmount() == (recovered ? 0 : 5240) && loose.isEmpty()
                && (recovered ? output.equals(List.of(new ItemStack(lane.id))) : output.isEmpty()),
            (recovered ? "recover once " : "leave protected ") + lane + " under " + support + " · "
                + head(lane).getAmount() + " E, output " + output + ", loose " + loose.size());
    }
}
