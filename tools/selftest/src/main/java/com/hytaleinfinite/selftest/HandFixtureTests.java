package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** The native placement transaction records its own builder on the live block entity. */
record HandFixtureTests(SelfTest test, World world, int x, int y, int z) {
    static boolean place(PretendPlayer player, int x, int y, int z, String id, RotationTuple turn) {
        player.stand(x + .5, y, z + 3.5);
        return player.place(new ItemStack(id), new Vector3i(x, y, z), turn);
    }

    private static RotationTuple turn(Rig rig) {
        return rig.host == null ? RotationTuple.NONE : ModulePlacement.rotation(Direction.WEST);
    }

    static boolean place(PretendPlayer player, Rig rig) {
        return place(player, rig.px, rig.py, rig.pz, rig.id, turn(rig));
    }

    static UUID owner(World world, Rig rig) {
        var marker = BlockEntities.get(PlacedByInteractionComponent.getComponentType(), world, rig.px, rig.py, rig.pz);
        return marker == null ? null : marker.getWhoPlacedUuid();
    }

    private void changeOwner(Rig rig, UUID id) {
        var ref = BlockModule.getBlockEntity(world, rig.px, rig.py, rig.pz);
        ref.getStore().putComponent(ref, PlacedByInteractionComponent.getComponentType(), new PlacedByInteractionComponent(id));
    }

    void run(PretendPlayer player, Runnable next) {
        var catalogue = new ConstructionCatalogueTests(test, world, x, z);
        var rigs = new ArrayList<Rig>();
        for (var device : ConstructionFixtureTests.DEVICES) {
            var rig = catalogue.new Rig(rigs.size(), "Circuitry_" + device, y);
            rigs.add(rig);
            rig.build(player);
        }
        test.later(6, () -> {
            rigs.forEach(Rig::frame);
            test.when(() -> rigs.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> {
                for (var rig : rigs) {
                    test.expect(rig.ready() && place(player, rig), "hotbar pays for disconnected " + rig.id);
                }
                player.stand(x + .5, y, z + .5);
                test.later(world.getTps(), () -> recover(rigs, player.ref().getUuid(), next));
            });
        });
    }

    private void recover(List<Rig> rigs, UUID builder, Runnable next) {
        for (var rig : rigs) {
            var block = Blocks.withoutState(Blocks.type(world, rig.px, rig.py, rig.pz));
            test.expect(block != null && rig.id.equals(block.getId())
                    && turn(rig).equals(Blocks.rotation(world, rig.px, rig.py, rig.pz)),
                "native orientation and support for " + rig.id);
        }
        var battery = rigs.stream().filter(r -> r.id.equals("Circuitry_Battery")).findFirst().orElseThrow();
        var tank = rigs.stream().filter(r -> r.id.equals("Circuitry_Fluid_Tank")).findFirst().orElseThrow();
        if (!test.expect(builder.equals(owner(world, battery)) && builder.equals(owner(world, tank)),
                "both hand-placed stores have the native builder marker")) {
            next.run();
            return;
        }
        var other = new UUID(1, 715);
        changeOwner(tank, other);
        var atContact = BreakGuard.observe(world, new Vector3i(battery.px, y, battery.pz),
            () -> changeOwner(battery, other));
        for (var rig : rigs) rig.breaker().setEnergy(5240);
        test.later(4 * world.getTps(), () -> {
            atContact.close();
            test.expect(builder.equals(atContact.actor()), "the owner reaches the battery before the native owner changes");
            for (var rig : List.of(battery, tank)) {
                test.expect(other.equals(owner(world, rig)) && rig.breaker().getAmount() == 5240
                        && rig.breaker().output().isEmpty() && clear(rig),
                    "a foreign native builder preserves the target, power and empty output for " + rig.id);
                if (other.equals(owner(world, rig))) changeOwner(rig, builder);
            }
            test.later(4 * world.getTps(), () -> {
                for (var rig : rigs) {
                    var drops = Containers.stacks(rig.breaker().output());
                    test.expect(Blocks.type(world, rig.px, y, rig.pz) == BlockType.EMPTY && rig.breaker().getAmount() == 0
                            && drops.equals(List.of(new ItemStack(rig.id))) && clear(rig),
                        "the owner's Breaker recovers one hand-placed " + rig.id + " · " + rig.breaker().status() + " " + drops);
                }
                next.run();
            });
        });
    }

    private boolean clear(Rig rig) {
        return DroppedItems.within(world, new Vector3d(rig.px - 1, y - 2, rig.pz - 1),
            new Vector3d(rig.px + 2, y + 5, rig.pz + 2)).isEmpty();
    }
}
