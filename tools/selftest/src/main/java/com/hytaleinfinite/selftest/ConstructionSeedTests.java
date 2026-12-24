package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3i;

/** Compare a real powered Placer with the native seed packet targets and their first stages. */
record ConstructionSeedTests(SelfTest test, World world, int x, int z) {
    private static final String TILLED = "Soil_Dirt_Tilled";
    private static final String TREES = "Amber Apple Ash Aspen Azure Bamboo Banyan Beans_Purple Beech Birch Bottletree "
        + "Camphor Cedar Crystal Dry Fig_Blue Fir Fire Frostwood Gumboab Jungle Maple Oak Palm Palo Petrified Poisoned "
        + "Redwood Sadwillow Sallow Spiral Stormbark Willow Wisteria_Wild";
    private static final String CROPS = "Aubergine Carrot Cauliflower Chilli Corn Cotton Lettuce Onion Potato Pumpkin "
        + "Rice Tomato Turnip Wheat";
    private static final String SPECIAL = "Health1 Health2 Health3 Mana1 Mana2 Mana3 Stamina1 Stamina2 Stamina3";

    record Seed(String item, String planted, String floor) {}

    static List<Seed> crops() {
        return seeds().stream().filter(s -> !s.planted.startsWith("Plant_Sapling_")
            && !s.floor.startsWith("Furniture_") && !s.item.equals("Plant_Seeds_Mushroom")).toList();
    }

    private static List<Seed> seeds() {
        var seeds = new ArrayList<Seed>();
        for (String species : TREES.split(" ")) {
            String actual = switch (species) {
                case "Beans_Purple", "Sadwillow" -> "Oak";
                case "Fir" -> "Spruce";
                case "Frostwood" -> "Ice";
                case "Willow" -> "Windwillow";
                default -> species;
            };
            seeds.add(new Seed("Plant_Seeds_" + species, "Plant_Sapling_" + actual, TILLED));
        }
        for (String crop : CROPS.split(" ")) {
            for (String suffix : List.of("", "_Eternal")) {
                seeds.add(new Seed("Plant_Seeds_" + crop + suffix, "Plant_Crop_" + crop + "_Block" + suffix, TILLED));
            }
        }
        for (String crop : SPECIAL.split(" ")) {
            seeds.add(new Seed("Plant_Seeds_" + crop, "Plant_Crop_" + crop + "_Block", "Soil_Dirt_Crystal"));
        }
        seeds.add(new Seed("Plant_Seeds_Sunflower", "Plant_Sunflower_Stage_0", TILLED));
        seeds.add(new Seed("Plant_Seeds_Wild", "Plant_Crop_Wild_Grass_Block", TILLED));
        seeds.add(new Seed("Plant_Seeds_Mushroom", "Plant_Crop_Mushroom_Block", "Soil_Dirt"));
        for (String style : List.of("Feran", "Human_Ruins", "Jungle", "Tavern", "Temple_Scarak", "Village")) {
            seeds.add(new Seed("Plant_Seeds_Wheat", "Plant_Crop_Wheat_Block", "Furniture_" + style + "_Planter"));
        }
        return seeds;
    }

    private Vector3i lane(int i) {
        int y = switch (i / 20) { case 0 -> 207; case 1 -> 216; case 2 -> 225; case 3 -> 247; default -> 251; };
        return new Vector3i(x + 2 + 6 * (i % 5), y, z + 2 + 7 * ((i / 5) % 4));
    }

    private FieldMachine place(PretendPlayer visitor, Vector3i pos, Seed seed) {
        var base = new Vector3i(pos).add(0, 0, -1);
        if (!visitor.place(new ItemStack(FieldMachines.PLACER), base, RotationTuple.NONE))
            throw new IllegalStateException("seed head denied at " + base + " for " + seed.item()
                + " over " + Blocks.type(world, base.x, base.y, base.z).getId());
        test.place(pos.x, pos.y - 1, pos.z, seed.floor(), Direction.UP);
        if (seed.item().equals("Plant_Seeds_Health3")) {
            test.place(pos.x + 1, pos.y, pos.z, "Rock_Stone", Direction.UP);
            test.place(pos.x + 1, pos.y + 1, pos.z, "Rock_Stone", Direction.UP);
        }
        if (seed.planted().equals("Plant_Crop_Mushroom_Block")) {
            // Give the native Spread stage its full two-cell radius even after the origin clears.
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                if (dx != 0 || dz != 0) test.place(pos.x + dx, pos.y - 1, pos.z + dz, seed.floor(), Direction.UP);
            }
        }
        var machine = FieldMachines.at(world, base.x, base.y, base.z);
        var port = ItemLookup.find(world, base.x, base.y, base.z, Direction.UP);
        test.expect(port != null && port.insert(new ItemStack(seed.item()), false) == 1,
            "seed packet inlet " + seed.item() + " over " + seed.floor());
        machine.setEnergy(400);
        return machine;
    }

    void run(PretendPlayer visitor, Runnable next) {
        var seeds = seeds();
        var blocked = java.util.stream.IntStream.range(0, seeds.size()).mapToObj(this::lane)
            .filter(p -> Blocks.type(world, p.x, p.y, p.z) != BlockType.EMPTY).toList();
        test.expect(blocked.isEmpty(), "all seed targets start vacant before the powered planting test · " + blocked);
        var occupied = java.util.stream.IntStream.range(0, seeds.size() + 4).mapToObj(this::lane)
            .filter(p -> Blocks.type(world, p.x, p.y, p.z - 1) != BlockType.EMPTY).toList();
        test.expect(occupied.isEmpty(), "all seed heads start with clear space beside their beds · " + occupied);
        var heads = new ArrayList<FieldMachine>();
        for (int i = 0; i < seeds.size(); i++) heads.add(place(visitor, lane(i), seeds.get(i)));
        var veto = lane(seeds.size());
        var seen = new AtomicBoolean();
        var guard = MachinePermissions.register(contact -> {
            if (contact.world() == world && contact.x() == veto.x && contact.z() == veto.z && contact.y() == veto.y - 1
                    && contact.kind() == MachinePermissions.Kind.USE && visitor.ref().getUuid().equals(contact.builder())) {
                seen.set(true);
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        var denied = place(visitor, veto, seeds.getFirst());
        var stone = lane(seeds.size() + 1);
        var unsupported = place(visitor, stone, new Seed("Plant_Seeds_Oak", "", "Rock_Stone"));
        var wrongSoil = lane(seeds.size() + 2);
        var crystal = place(visitor, wrongSoil, new Seed("Plant_Seeds_Mana1", "", TILLED));
        var pot = lane(seeds.size() + 3);
        var potted = place(visitor, pot, new Seed("Plant_Seeds_Apple", "", "Furniture_Feran_Planter"));
        var rock = lane(seeds.size() + 4);
        var mushroom = place(visitor, rock, new Seed("Plant_Seeds_Mushroom", "", "Soil_Dirt_Crystal"));
        test.expect(!crystal.takes(new ItemStack("Plant_Seeds_Test_Tree")), "a developer packet cannot install a test object");
        var control = lane(seeds.size() + 5);
        if (Boolean.getBoolean("infinite.constructionSweep")) {
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
                test.place(control.x + dx, control.y - 1, control.z + dz, "Soil_Dirt", Direction.UP);
            test.later(world.getTps(), () -> test.place(control.x, control.y, control.z,
                "Plant_Crop_Mushroom_Block", Direction.UP));
        }
        test.later(2 * world.getTps(), () -> {
            guard.close();
            for (int i = 0; i < seeds.size(); i++) {
                var pos = lane(i);
                var block = Blocks.withoutState(Blocks.type(world, pos.x, pos.y, pos.z));
                var seed = seeds.get(i);
                var head = heads.get(i);
                test.expect(block != null && block.getId().equals(seed.planted()) && head.input().isEmpty() && head.getAmount() == 0,
                    "seed packet " + seed.item() + " over " + seed.floor() + " plants " + seed.planted()
                        + " for 400 E, got " + (block == null ? "unloaded" : block.getId()) + " " + head.status());
            }
            test.expect(seen.get() && retained(denied, veto) && retained(unsupported, stone),
                "protected soil and a bare stone pad preserve their packet and charge");
            test.expect(retained(crystal, wrongSoil), "crystal seeds wait for crystal soil without spending stock or power");
            test.expect(retained(potted, pot) && retained(mushroom, rock),
                "saplings wait for soil and loose mushrooms cannot grow on crystal rock");
            if (!Boolean.getBoolean("infinite.constructionSweep")) {
                next.run();
                return;
            }
            if ("seeds".equals(System.getProperty("infinite.fieldRateScope"))) cycle(seeds);
            // Let native crop and block updates run before checking slow physics and special seeds.
            test.later(15 * world.getTps(), () -> {
                for (int i = 0; i < seeds.size(); i++) {
                    var pos = lane(i);
                    var block = Blocks.withoutState(Blocks.type(world, pos.x, pos.y, pos.z));
                    var seed = seeds.get(i);
                    if (seed.planted().equals("Plant_Crop_Mushroom_Block")) {
                        // Its second native stage is Empty. The saved original ID must keep the
                        // Spread stage running after that transition.
                        var direct = Blocks.withoutState(Blocks.type(world, control.x, control.y, control.z));
                        test.expect(block == BlockType.EMPTY && direct == BlockType.EMPTY && caps(pos) > 0,
                            "the mushroom origin clears like a directly planted bed · " + caps(pos)
                                + " machine caps and " + caps(control) + " direct caps");
                        continue;
                    }
                    test.expect(block != null && block.getId().equals(seed.planted()),
                        "seed remains planted " + seed.item() + " over " + seed.floor() + ", got "
                            + (block == null ? "unloaded" : block.getId()));
                }
                next.run();
            });
        });
    }

    /** A sleeping section retires and then re-creates its block entities. Check the real
     * native components and powered inventories after waking, before watching later growth. */
    private void cycle(List<Seed> seeds) {
        var positions = java.util.stream.IntStream.range(0, seeds.size()).mapToObj(this::lane).toList();
        var refs = positions.stream().map(p -> BlockModule.getBlockEntity(world, p.x, p.y, p.z)).toList();
        var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
        for (var section : positions.stream().map(p -> Blocks.sectionRef(world, p.x, p.y, p.z)).distinct().toList()) {
            var store = section.getStore();
            store.ensureAndGetComponent(section, sleeping);
            store.tryRemoveComponent(section, sleeping);
        }
        test.later(8, () -> {
            for (int i = 0; i < seeds.size(); i++) {
                var pos = positions.get(i);
                var seed = seeds.get(i);
                var ref = BlockModule.getBlockEntity(world, pos.x, pos.y, pos.z);
                var placer = FieldMachines.at(world, pos.x, pos.y, pos.z - 1);
                test.expect(refs.get(i) != null && !refs.get(i).isValid() && ref != null && ref.isValid() && placer != null
                        && placer.getAmount() == 0 && placer.input().isEmpty(),
                    "wake a new component for " + seed.item() + " on " + seed.floor() + " with the stroke still paid");
            }
        });
    }

    private int caps(Vector3i bed) {
        int count = 0;
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            var type = Blocks.withoutState(Blocks.type(world, bed.x + dx, bed.y, bed.z + dz));
            if (type != null && "Plant_Crop_Mushroom_Cap_Red".equals(type.getId())) count++;
        }
        return count;
    }

    private boolean retained(FieldMachine machine, Vector3i cell) {
        return Blocks.type(world, cell.x, cell.y, cell.z) == BlockType.EMPTY
            && machine.getAmount() == 400 && !machine.input().isEmpty();
    }
}
