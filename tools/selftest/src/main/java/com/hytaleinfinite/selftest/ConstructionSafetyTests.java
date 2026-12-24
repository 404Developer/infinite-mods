package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.meta.state.RespawnBlock;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.circuitry.transport.PipeBooster;
import com.hytaleinfinite.circuitry.ui.PulverizerPage;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A new installation may start accruing state between the two strokes, even during a native callback. */
final class ConstructionSafetyTests {
    private final SelfTest test;
    private final World world;
    private final List<Rig> trunks, charges, rigs;
    private final Rig filter, booster, station, returns, socket, archive, foreign, peer, painted, assigned, tilled, light;

    ConstructionSafetyTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        var stock = List.of("Cable", "Fluid_Pipe", "Item_Pipe", "Fission_Charge", "Nova_Charge",
            "Item_Filter", "Pipe_Booster", "Transmission_Terminal", "Large_Generator", "Speed_Module",
            "Grand_Archive", "Block_Placer", "Pipe_Booster");
        rigs = new java.util.ArrayList<>();
        for (String id : stock) rigs.add(survey.new Rig(126 + rigs.size(), "Circuitry_" + id));
        rigs.add(painted = survey.new Rig(126 + rigs.size(), "Circuitry_Pulverizer"));
        rigs.add(assigned = survey.new Rig(126 + rigs.size(), "Furniture_Desert_Bed"));
        rigs.add(tilled = survey.new Rig(126 + rigs.size(), "Soil_Dirt_Tilled"));
        rigs.add(light = survey.new Rig(126 + rigs.size(), "Kinetic_Riveted_Strip_Light"));
        trunks = rigs.subList(0, 3);
        charges = rigs.subList(3, 5);
        filter = rigs.get(5);
        booster = rigs.get(6);
        station = rigs.get(7);
        returns = rigs.get(8);
        socket = rigs.get(9);
        archive = rigs.get(10);
        foreign = rigs.get(11);
        peer = rigs.get(12);
    }

    private void adjacent(Rig rig, String id) {
        test.place(rig.px + 1, rig.py, rig.pz, id, Direction.UP);
    }

    private boolean unchanged(Rig rig) {
        var base = Blocks.withoutState(Blocks.type(world, rig.px, rig.py + (rig == archive ? 2 : 0), rig.pz));
        return base != null && rig.id.equals(base.getId()) && rig.breaker().getAmount() == 5240
            && rig.breaker().output().isEmpty();
    }

    private void retained(Rig rig) {
        test.expect(Blocks.type(world, rig.px, rig.py, rig.pz) == BlockType.EMPTY
                && rig.placer().getAmount() == 400 && new ItemStack(rig.id).equals(rig.placer().input().getItemStack((short) 0)),
            "a protected, unsupported or powered location keeps the full offer of " + rig.id);
    }

    /** Reuse the painted rig after testing its finish. Only the guard should prevent this second Dig. */
    private void rollers(PretendPlayer visitor) {
        int x = painted.px, y = painted.py, z = painted.pz;
        painted.breaker().setEnergy(0);
        test.expect(Blocks.setFinish(world, x, y, z, ""), "remove the test finish from the installed Pulverizer");
        var actor = visitor.ref().getReference();
        var start = new Vector3d(actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition());
        visitor.stand(x - 1.5, y, z + .5);
        visitor.open(PulverizerPage.open(visitor.ref(), BlockModule.getBlockEntity(world, x, y, z)));
        int gap = Math.max(8, world.getTps() / 2);
        test.later(gap, () -> visitor.click("Rollers"));
        test.later(2 * gap, () -> visitor.click("Rollers"));
        test.later(3 * gap, () -> {
            test.expect("Exposed!".equals(visitor.text("RollersText")), "the Placer records the real builder for roller access");
            visitor.dismiss();
            visitor.stand(start.x, start.y, start.z);
            painted.breaker().setEnergy(5240);
        });
    }

    void run(PretendPlayer visitor, Runnable next) {
        for (var rig : rigs) rig.build(visitor, rig != foreign);
        trunks.forEach(rig -> adjacent(rig, rig.id));
        charges.forEach(rig -> adjacent(rig, "Signals_Constant"));
        adjacent(filter, "Furniture_Crude_Chest_Small");
        adjacent(booster, "Circuitry_Fluid_Pipe");
        adjacent(peer, "Circuitry_Item_Pipe");
        test.place(station.px + 2, station.py, station.pz, Transmission.POLE, Direction.UP);
        test.later(6, () -> {
            rigs.forEach(Rig::frame);
            station.frame(station.px + 2, station.py, station.pz);
        });
        test.when(() -> rigs.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> offer(visitor, next));
    }

    private void offer(PretendPlayer visitor, Runnable next) {
        var pad = new AtomicBoolean();
        var crown = new AtomicBoolean();
        var claim = MachinePermissions.register(contact -> {
            if (contact.world() != world) return MachinePermissions.Decision.PASS;
            boolean own = visitor.ref().getUuid().equals(contact.builder());
            if (contact.kind() == MachinePermissions.Kind.USE && contact.y() == socket.py && contact.x() == socket.px - 1
                    && contact.z() == socket.pz) pad.set(own);
            else if (contact.kind() == MachinePermissions.Kind.PLACE && contact.y() == archive.py + 3
                    && contact.x() == archive.px + 1 && contact.z() == archive.pz) crown.set(own);
            else return MachinePermissions.Decision.PASS;
            return MachinePermissions.Decision.DENY;
        });
        rigs.forEach(Rig::supply);
        test.later(2 * world.getTps(), () -> {
            claim.close();
            test.expect(pad.get() && crown.get(), "the mounting socket and generated Archive cell consult the builder's permissions");
            retained(socket);
            retained(archive);
            for (var rig : charges) {
                retained(rig);
                rig.placer().setEnergy(0);
                rig.placer().input().clear();
            }
        });
        test.later(4 * world.getTps(), () -> dig(visitor, next));
    }

    private void dig(PretendPlayer visitor, Runnable next) {
        for (var rig : trunks) {
            String joined = rig == trunks.getFirst() ? EnergyCable.state(EnergyCable.bit(Direction.WEST), false, false)
                : "Pipe" + (1 << Direction.WEST.ordinal());
            var side = Blocks.state(world, rig.px + 1, rig.py, rig.pz);
            test.expect(joined.equals(side), "placing " + rig.id + " joins its neighbour · " + side);
        }
        var generator = Generators.at(world, returns.px, returns.py, returns.pz);
        var bed = BlockEntities.get(RespawnBlock.getComponentType(), world, assigned.px, assigned.py, assigned.pz);
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, tilled.px, tilled.py, tilled.pz);
        test.expect(bed != null && soil != null, "the Placer installed a native bed and a dry tilled patch");
        if (bed != null) bed.setOwnerUUID(visitor.ref().getUuid());
        if (soil != null) soil.setFertilized(true);
        var can = new ItemStack("Infinite_Canister");
        generator.returns().setItemStackForSlot((short) 0, can, false);
        var cell = BlockPos.pack(station.px, station.py, station.pz);
        test.expect(Transmission.link(world, cell, BlockPos.offset(cell, 2, 0, 0)), "link the installed terminal before Dig");
        var battery = PipeBooster.at(world, booster.px, booster.py, booster.pz);
        test.expect(battery.insert(70, false) == 70, "store booster charge after installation");
        var changed = new AtomicBoolean();
        var event = BreakGuard.observe(world, new Vector3i(filter.px, filter.py, filter.pz), () ->
            changed.set(ItemFilter.at(world, filter.px, filter.py, filter.pz).remember(new ItemStack("Rock_Stone"))));
        for (var rig : rigs) if (!charges.contains(rig) && rig != archive) rig.startDig();
        test.expect(Blocks.setFinish(world, painted.px, painted.py, painted.pz, "Lagoon"), "paint the fresh Pulverizer before Dig");
        test.expect(Blocks.setState(world, light.px, light.py, light.pz, "Manual"), "latch the installed strip light before Dig");
        test.later(4 * world.getTps(), () -> {
            event.close();
            test.expect(changed.get() && unchanged(filter)
                    && !ItemFilter.at(world, filter.px, filter.py, filter.pz).samples().isEmpty(),
                "a filter edited inside the native break event retains its new sample");
            test.expect(unchanged(booster) && battery.getAmount() == 70, "a connected charged booster stays in place");
            test.expect(unchanged(returns) && can.equals(generator.returns().getItemStack((short) 0)),
                "a return canister alone prevents generator recovery");
            test.expect(unchanged(station), "a live transmission link prevents terminal recovery");
            test.expect(unchanged(foreign), "an unbound Breaker cannot take another builder's new Placer");
            test.expect(unchanged(painted) && "Lagoon".equals(Blocks.finish(world, painted.px, painted.py, painted.pz)),
                "Dig cannot discard the paint on an otherwise pristine machine");
            rollers(visitor);
            test.expect(unchanged(assigned) && bed != null && visitor.ref().getUuid().equals(bed.getOwnerUUID()),
                "Dig leaves a claimed respawn bed in place");
            test.expect(unchanged(tilled) && soil != null && soil.isFertilized(),
                "Dig leaves fertilized soil intact");
            test.expect(unchanged(light) && "Manual".equals(Blocks.state(world, light.px, light.py, light.pz)),
                "Dig preserves a manual latch on a registered fitting from another palette");
            Blocks.setState(world, light.px, light.py, light.pz, Blocks.DEFAULT_STATE);
            peer.finish();
            socket.finish();
            for (var rig : trunks) {
                test.expect(unchanged(rig), "leave the joined " + rig.id + " intact");
                adjacent(rig, "air");
            }
            var guard = BreakGuard.protect(world, new Vector3i(archive.px, archive.py + 3, archive.pz + 1));
            archive.startDig();
            test.later(4 * world.getTps(), () -> {
                guard.close();
                test.expect(guard.denied() > 0 && visitor.ref().getUuid().equals(guard.actor()) && unchanged(archive),
                    "a native veto on one crown cell protects the complete Archive");
                trunks.forEach(Rig::finish);
                light.finish();
                test.later(4 * world.getTps(), () -> {
                    test.expect(unchanged(painted) && Blocks.finish(world, painted.px, painted.py, painted.pz).isEmpty()
                            && Inspector.inspect(world, painted.px, painted.py, painted.pz).stream()
                                .anyMatch(line -> line.contains("Rollers exposed")),
                        "Dig preserves the authorized rollers on an otherwise empty Pulverizer");
                    archive.finish();
                    next.run();
                });
            });
        });
    }
}
