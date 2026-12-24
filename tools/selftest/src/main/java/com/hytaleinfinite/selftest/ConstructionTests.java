package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.ConnectedBlocksUtil;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.HangarDoors;
import com.hytaleinfinite.circuitry.machine.IndustrialLights;
import com.hytaleinfinite.circuitry.machine.MachinePaint;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

record ConstructionTests(SelfTest test, World world, int x, int y, int z) {
    int schedule() {
        int compost = new CompostBinTests(test, world, x + 22, y, z + 5).schedule();
        new ConstructionFinishTests(test, world, x + 3, y + 6, z + 3).schedule();
        test.step(3, () -> {
            stock();
            test.place(x, y, z, "Circuitry_Pulverizer", UP);
            test.expect(Blocks.place(world, x+1, y, z, "Circuitry_Speed_Module", ModulePlacement.rotation(WEST)),
                "fit the module to the east face");
            test.place(x, y, z + 4, IndustrialLights.HANGING, DOWN);
            test.place(x-1, y, z + 4, "Signals_Constant", UP);
            for (int i = 0; i < 3; i++) {
                test.place(x+22, y+i, z, "Circuitry_Marine_Pillar", UP);
                test.place(x+24, y+i, z, "Circuitry_Jade_Pane", UP);
            }
            for (var face : Direction.ALL) {
                var pose = HangarDoors.rotation(face, 0, 0, 1);
                var direction = Direction.of(Blocks.rotate(pose, 0, 1, 0));
                test.expect(direction == face.opposite(), "door extends away from " + face);
                int dx = doorX(face), dz = doorZ(face);
                test.expect(Blocks.place(world, dx, y, dz, HangarDoors.ID, pose), "place door on " + face);
                if (face == DOWN) test.expect(Blocks.place(world, dx + 1, y, dz, HangarDoors.ID, pose), "join doors");
            }
            for (int i = 0; i < 4; i++) {
                int ax = x + 3 + i * 5;
                String prefix = "Circuitry_" + (i % 2 == 0 ? "Enamel_" : "Jade_");
                String kind = List.of("Girder", "Pillar", "Window", "Pane").get(i);
                test.place(ax, y, z+22, prefix + kind, UP);
                String partner = i < 2 ? "Circuitry_Graphite_Girder" : "Circuitry_Marine_Pane";
                for (var side : new Direction[]{EAST, SOUTH}) test.place(ax+side.dx, y, z+22+side.dz, partner, UP);
            }
        });
        test.step(20, () -> {
            paint();
            for (int cx : new int[]{x+22, x+24}) {
                test.expect("Foot".equals(Blocks.state(world, cx, y, z))
                    && "Post".equals(Blocks.state(world, cx, y+1, z))
                    && "Topper".equals(Blocks.state(world, cx, y+2, z)), "continuous vertical run at " + cx + " "
                        + shape(cx, y) + ", " + shape(cx, y+1) + ", " + shape(cx, y+2));
            }
            test.expect(Blocks.state(world, x, y, z+4).equals("White"), "the pendant lights from a signal");
            test.place(x-1, y, z+4, "air", UP);
            for (var face : Direction.ALL) {
                int dx = doorX(face), dz = doorZ(face);
                test.expect(Blocks.origin(world, dx-2*face.dx, y-2*face.dy, dz-2*face.dz) == BlockPos.pack(dx, y, dz),
                    "all three cells belong to the drive on " + face);
                test.place(dx+face.dx, y+face.dy, dz+face.dz, "Signals_Constant", UP);
            }
            for (int i = 0; i < 4; i++) {
                int ax = x + 3 + i * 5;
                String shape = Blocks.state(world, ax, y, z+22);
                test.expect(shape.equals("Corner"), "two arms make corner " + i + ", got " + shape);
                String partner = i < 2 ? "Circuitry_Hazard_Pillar" : "Circuitry_Violet_Window";
                test.place(ax-1, y, z+22, partner, UP);
                test.place(ax, y, z+21, partner, UP);
            }
        });
        test.step(38, () -> {
            test.expect(Blocks.state(world, x, y, z+4).equals(Blocks.DEFAULT_STATE), "a low signal darkens the pendant");
            test.expect("Lagoon".equals(Blocks.finish(world, x+1, y, z)), "module retains its finish while active");
            for (var face : Direction.ALL) {
                int dx = doorX(face), dz = doorZ(face);
                test.expect("Open".equals(Blocks.state(world, dx, y, dz))
                    && Blocks.type(world, dx, y, dz).getMaterial() == BlockMaterial.Empty, "retract on " + face);
                var block = Blocks.type(world, dx, y, dz);
                var rail = BlockBoundingBoxes.getAssetMap().getAsset(block.getInteractionHitboxTypeIndex())
                    .get(Blocks.rotation(world, dx, y, dz).index()).getBoundingBox();
                int axis = face.axis();
                double lip = face.sign() < 0 ? rail.max.get(axis) : 1 - rail.min.get(axis);
                test.expect(lip > 0 && lip <= 1.0 / 32 && block.getCustomModel().endsWith("/Hangar_Door_Open.blockymodel"),
                    "open hangar leaves a one-pixel sill against " + face + ", measured " + lip);
                if (face == DOWN)
                    test.expect("Open".equals(Blocks.state(world, dx + 1, y, dz)), "adjacent drive opens in unison");
                test.place(dx+face.dx, y+face.dy, dz+face.dz, "air", UP);
            }
            for (int i = 0; i < 4; i++) {
                int ax = x + 3 + i * 5;
                test.expect("Cross".equals(Blocks.state(world, ax, y, z+22)), "four arms form a cross " + i);
                test.place(ax-1, y, z+22, "air", UP);
            }
        });
        test.step(55, () -> {
            for (var face : Direction.ALL) {
                int dx = doorX(face), dz = doorZ(face);
                test.expect("Closed".equals(Blocks.state(world, dx, y, dz))
                    && Blocks.type(world, dx, y, dz).getMaterial() == BlockMaterial.Solid, "close on " + face);
            }
            for (int i = 0; i < 4; i++) {
                int ax = x + 3 + i * 5;
                test.expect("T".equals(Blocks.state(world, ax, y, z+22)), "removal reshapes the remaining junction " + i);
            }
        });
        return Math.max(105, compost);
    }

    private int doorX(Direction d) { return x + 4 + d.ordinal() % 3 * 7; }

    private String shape(int cx, int cy) {
        var requested = ConnectedBlocksUtil.getDesiredConnectedBlockType(world.getChunkStore(), new Vector3i(cx, cy, z),
            Blocks.type(world, cx, cy, z), Blocks.rotation(world, cx, cy, z).index(), new Vector3i(0, 1, 0), false)
            .map(ConnectedBlocksUtil.ConnectedBlockResult::blockTypeKey).orElse("none");
        return Blocks.state(world, cx, cy, z) + " -> " + requested;
    }
    private int doorZ(Direction d) { return z + 5 + d.ordinal() / 3 * 9; }

    private void paint() {
        var charge = new AtomicInteger();
        var controller = PoweredMachines.at(world, x, y, z);
        long p = BlockPos.pack(x, y, z);
        for (String colour : List.of("Glacier", "Scarlet", "Amber", "Woodland", "Amethyst",
                "Chalk", "Industrial", "Graphite", "Lagoon")) {
            test.expect(MachinePaint.apply(world, p, colour, () -> charge.incrementAndGet() > 0)
                && colour.equals(Blocks.finish(world, x, y, z)) && colour.equals(Blocks.finish(world, x+1, y, z))
                && Blocks.type(world, x, y, z).getTintUp() != null
                && !MachinePaint.apply(world, p, colour, () -> charge.incrementAndGet() > 0),
                "one application of " + colour + " to the machine and module");
        }
        test.expect(charge.get() == 9 && Blocks.setState(world, x, y, z, "Working")
            && "Lagoon".equals(Blocks.finish(world, x, y, z)) && "Working".equals(Blocks.state(world, x, y, z))
            && controller != null && PoweredMachines.at(world, x, y, z) == controller,
            "the motor retains its paint, contents and logical operating state");
        test.expect(!MachinePaint.apply(world, p, "Scarlet", () -> false) && "Lagoon".equals(Blocks.finish(world, x, y, z)),
            "a missing cartridge cannot change the machine");
        Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE);
    }

    private void stock() {
        var pack = new HashMap<String, String>();
        var unpack = new HashMap<String, String>();
        for (var row : CraftingRecipe.getAssetMap().getAssetMap().values()) {
            var output = row.getPrimaryOutput();
            if (output == null || row.getInput() == null || row.getInput().length != 1) continue;
            var input = row.getInput()[0];
            var material = input.getItemId();
            if (WorkshopBatchTests.STEEL.equals(input.getResourceTypeId())) material = WorkshopBatchTests.BARS.getFirst();
            var product = output.getItemId();
            if (product == null || material == null) continue;
            if (input.getQuantity() == 9 && output.getQuantity() == 1) pack.put(product, material);
            if (input.getQuantity() == 1 && output.getQuantity() == 9) unpack.put(material, product);
        }
        for (String name : List.of("Steel", "Spring_Steel", "Tool_Steel", "Carbide", "Cerametal", "Arc_Alloy",
                "Electrum", "Mirror_Alloy", "Rose_Gold", "Silvered_Adamantite", "Starsteel", "Biomass", "Plastic",
                "Silicon", "Phase_Crystal", "Raw_Cobalt", "Raw_Silver", "Raw_Uranium", "Uranium_Dust", "Plutonium_Dust",
                "Cobalt", "Silver", "Prism_Dust", "Copper", "Iron")) {
            String block = "Circuitry_" + name + "_Block";
            test.expect(pack.containsKey(block) && pack.get(block).equals(unpack.get(block)), name + " packs and unpacks nine for one");
            if (List.of("Cobalt", "Silver", "Copper", "Iron").contains(name)) {
                test.expect(("Ingredient_Bar_" + name).equals(unpack.get(block)), "restore the native " + name + " bars");
            }
            if (name.equals("Prism_Dust")) {
                test.expect("Circuitry_Prism_Dust".equals(unpack.get(block)), "unpack the same Prism Dust used in alloy and particle recipes");
            }
        }
    }
}
