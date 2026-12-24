package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.mining.Resonance;
import java.util.List;
import java.util.Objects;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Place a closer out-of-range decoy beside every valid reading, in a different loaded column. */
record ResonatorTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar,
                      short slot, Vector3i at) {
    private record Sample(Equipment tool, String block) {}
    private static final List<Sample> SAMPLES = List.of(
        new Sample(Equipment.CRYSTAL, "Rock_Crystal_Red_Medium"),
        new Sample(Equipment.SILVER, "Ore_Cobalt_Slate"),
        new Sample(Equipment.DEEP, "Circuitry_Seam_Onyxium"),
        new Sample(Equipment.OIL, "Circuitry_Oil_Sand"),
        new Sample(Equipment.NODE, "Circuitry_Resource_Node_Uranium"));

    private void put(long cell, String id) {
        test.place(BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell), id, Direction.UP);
    }

    void run(Runnable next) {
        // In the combined world, real deposits in the mining lab are closer than the edge
        // of the survey. Use two clear columns away from every other workshop.
        var origin = new Vector3i(at.x, 312, at.z + 512);
        var loads = List.of(
            PeerWorld.prepare(world, origin.x, origin.y, origin.z, () -> true),
            PeerWorld.prepare(world, origin.x, origin.y - 135, origin.z, () -> true),
            PeerWorld.prepare(world, origin.x + 128, origin.y, origin.z, () -> true));
        test.when(() -> loads.stream().allMatch(f -> f.getNow(false)), 15 * world.getTps(), () -> {
            if (!test.expect(loads.stream().allMatch(f -> f.getNow(false)), "load both isolated survey columns")) {
                next.run();
                return;
            }
            var ref = player.ref().getReference();
            var start = new Vector3d(ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition());
            new ResonatorTests(test, world, player, bar, slot, origin).survey(() -> {
                player.stand(start.x, start.y, start.z);
                next.run();
            });
        });
    }

    private void survey(Runnable next) {
        int y = at.y;
        int tps = world.getTps();
        var barItems = bar.getInventory();
        var previous = barItems.getItemStack(slot);
        short spare = (short) ((slot + 1) % barItems.getCapacity());
        var saved = barItems.getItemStack(spare);
        player.stand(at.x + .5, y, at.z + .5);
        long outside = BlockPos.pack(at.x + 129, y, at.z);
        int i = 0;
        for (var sample : SAMPLES) {
            int delay = ++i * (5 * tps + 3);
            boolean oil = sample.tool == Equipment.OIL;
            long site = oil ? BlockPos.pack(at.x, y - 135, at.z) : BlockPos.pack(at.x + 128, y - 20, at.z);
            boolean move = sample.tool == Equipment.NODE;
            test.later(delay, () -> {
                put(site, sample.block);
                put(outside, sample.block);
                barItems.setItemStackForSlot(slot, EquipmentTests.item(sample.tool, 2_000), false);
                test.expect(Resonance.use(world, player.ref(), true, null)
                        && Equipment.energy(barItems.getItemStack(slot)) == 1_000,
                    sample.tool + " starts one paid survey on a loaded column");
                if (move) {
                    var paid = barItems.getItemStack(slot);
                    barItems.setItemStackForSlot(slot, EquipmentTests.item(sample.tool, 2_000), false);
                    barItems.setItemStackForSlot(spare, paid, false);
                }
            });
            test.later(delay + 3 * tps, () -> {
                var instrument = barItems.getItemStack(move ? spare : slot);
                var fix = Resonance.fix(instrument, world);
                test.expect(Objects.equals(fix, site) && Equipment.energy(instrument) == 1_000,
                    sample.tool + (oil ? " finds a deposit 135 below" : " includes horizontal 128 and excludes 129")
                        + " · expected " + BlockPos.toString(site) + " got " + (fix == null ? "none" : BlockPos.toString(fix)));
                if (move) test.expect(Resonance.fix(barItems.getItemStack(slot), world) == null
                        && Equipment.energy(barItems.getItemStack(slot)) == 2_000,
                    "moving the paid instrument never signs a replacement of the same type");
                put(site, "air");
                put(outside, "air");
            });
        }
        test.later((i + 1) * (5 * tps + 3), () -> {
            var remote = EquipmentTests.item(Equipment.NODE, 1_000)
                .withMetadata("CircuitrySurveyWorld", Codec.STRING, "another world")
                .withMetadata("CircuitrySurveyFix", Codec.LONG, outside);
            barItems.setItemStackForSlot(slot, remote, false);
            test.expect(Resonance.use(world, player.ref(), false, null)
                    && remote.equals(barItems.getItemStack(slot))
                    && player.messages().contains("circuitry.prospect.away {world=another world}"),
                "guidance names another world without charging or discarding the cached reading");
            test.later(tps, () -> {
                long near = BlockPos.pack(at.x + 1, y, at.z);
                put(near, "Circuitry_Resource_Node_Uranium");
                test.expect(Resonance.use(world, player.ref(), true, null) && Equipment.energy(barItems.getItemStack(slot)) == 0,
                    "a deliberate local rescan spends the saved instrument's final 1,000 E");
                var copy = barItems.getItemStack(slot).withQuantity(1);
                barItems.setItemStackForSlot(spare, copy, false);
                test.later(2 * tps, () -> {
                    test.expect(Resonance.fix(barItems.getItemStack(slot), world) == null
                        && Resonance.fix(barItems.getItemStack(spare), world) == null,
                        "an ambiguous copied survey token cannot update either copy");
                    put(near, "air");
                    if (ItemStack.isEmpty(saved)) barItems.removeItemStackFromSlot(spare, false);
                    else barItems.setItemStackForSlot(spare, saved, false);
                    if (ItemStack.isEmpty(previous)) barItems.removeItemStackFromSlot(slot, false);
                    else barItems.setItemStackForSlot(slot, previous, false);
                    next.run();
                });
            });
        });
    }
}
