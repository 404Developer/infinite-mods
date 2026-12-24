package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockSupportsRequiredForType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.PlacementSupport;
import com.hytaleinfinite.circuitry.energy.CreativePower;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.HarvestLoot;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Exercise the installed block catalogue against actual powered heads placed by the visitor. */
record ConstructionCatalogueTests(SelfTest test, World world, int x, int z) {
    private static final boolean EXTRA = Boolean.getBoolean("infinite.constructionExtras");
    private static final boolean SWEEP = EXTRA || Boolean.getBoolean("infinite.constructionSweep");
    private static final Set<String> FAMILIES = Set.of("Rock", "Metal", "Wood", "Soil", "Cloth", "Rubble", "Build",
        "Furniture", "Bench", "Deco", "Ore");
    private static final String GRAND = "Circuitry_Grand_Archive";
    private static final String CREATIVE = "Circuitry_Creative_Power_Source";
    private static final Set<String> RESERVED = Set.of("Circuitry_Field_Rift", "Circuitry_Grand_Archive_Crown");
    private static final List<String> NATIVE = List.of("Rock_Stone", "Rock_Stone_Cobble", "Wood_Hardwood_Planks",
        "Rock_Stone_Brick_Stairs", "Wood_Hardwood_Stairs", "Wood_Hardwood_Roof", "Furniture_Crude_Chest_Small",
        "Bench_WorkBench", "Portal_Device", "Tool_Fishing_Trap", CoopFixtureTests.ID,
        "Signals_Bonding_Block", "Signals_Resin_Block", "Kinetic_Fluid_Tank");
    static final List<String> MOSS = List.of("Plant_Moss_Blue", "Plant_Moss_Green",
        "Plant_Moss_Green_Dark", "Plant_Moss_Red", "Plant_Moss_Yellow");

    void run(PretendPlayer visitor, Runnable next) {
        // Give the powered lanes their own chunk away from the earlier wet, beam and farm tests.
        var levels = List.of(96, 128, 160, 192, 224, 256, 288);
        // The far lane is at x+26. A mushroom can spread another four cells past that floor,
        // across the section boundary. Production deliberately refuses an unobserved spread.
        var columns = EXTRA ? List.of(x, x + 30) : List.of(x);
        var sections = levels.stream().flatMap(height -> columns.stream()
            .map(column -> PeerWorld.prepare(world, column, height, z, () -> true))).toList();
        test.when(() -> sections.stream().allMatch(f -> f.getNow(false)), 10 * world.getTps(), () -> {
            test.expect(sections.stream().allMatch(f -> f.getNow(false)), "all powered lanes and spread sites are loaded");
            survey(visitor, next);
        });
    }

    private void survey(PretendPlayer visitor, Runnable next) {
        var blocks = Item.getAssetMap().getAssetMap().entrySet().stream().filter(entry -> {
            var item = entry.getValue();
            return entry.getKey().startsWith("Circuitry_") && !item.isState() && item.hasBlockType()
                && entry.getKey().equals(item.getBlockId()) && !RESERVED.contains(entry.getKey())
                && !CREATIVE.equals(entry.getKey());
        }).map(java.util.Map.Entry::getKey).sorted().toList();
        test.expect(blocks.size() >= 312, "survey the complete Circuitry building catalogue · " + blocks.size());
        var queue = new ArrayDeque<String>();
        var rigs = new ArrayList<Rig>();
        for (var id : blocks) {
            if (id.endsWith("_Module") || id.equals("Circuitry_Capacitor") || id.equals("Circuitry_Steam_Boiler")
                    || id.equals(GRAND)) rigs.add(new Rig(rigs.size(), id));
            else queue.add(id);
        }
        queue.addAll(NATIVE);
        queue.addAll(MOSS);
        while (rigs.size() < 125 && !queue.isEmpty()) rigs.add(new Rig(rigs.size(), queue.remove()));
        // The optional installation-wide sweep can exceed the dedicated server timeout
        // when run serially. Put two more rows of independent rigs below the usual lanes.
        if (EXTRA) for (int lane = 0; lane < 40 && !queue.isEmpty(); lane++)
            rigs.add(new Rig(lane, queue.remove(), 118 + 10 * (lane / 20)));
        rigs.forEach(rig -> rig.build(visitor));
        test.later(6, () -> rigs.forEach(Rig::frame));
        test.when(() -> rigs.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> {
            var head = rigs.getFirst().placer();
            for (var id : RESERVED) test.expect(!head.takes(new ItemStack(id)), "leave protected item alone · " + id);
            if (SWEEP) {
                // This longer run exercises every ordinary stock item in the installed building families.
                var ordinary = new java.util.TreeSet<String>();
                var additional = new java.util.TreeSet<String>();
                Item.getAssetMap().getAssetMap().forEach((id, item) -> {
                    if (item.isState() || !item.hasBlockType()) return;
                    if (!id.equals(item.getBlockId())) {
                        if (EXTRA) test.log("indirect block item " + id + " selects " + item.getBlockId());
                        return;
                    }
                    if (!FAMILIES.contains(id.split("_", 2)[0])) {
                        if (EXTRA && !id.startsWith("Circuitry_") && !id.startsWith("SelfTest_")) {
                            if (head.takes(new ItemStack(id))) additional.add(id);
                            else test.log("unavailable additional material " + id);
                        }
                        return;
                    }
                    if (head.takes(new ItemStack(id))) ordinary.add(id);
                    else {
                        var block = BlockType.getAssetMap().getAsset(id);
                        test.log("unavailable native material " + id + " " + block.getMaterial()
                            + " " + block.isTrigger() + " " + block.getTickProcedure()
                            + " " + (block.getBlockEntity() == null ? "plain" : block.getBlockEntity().getArchetype()));
                    }
                });
                additional.removeIf(PostStockTests::stock);
                additional.removeIf(MountedStockTests::stock);
                additional.removeIf(LiftStockTests::stock);
                additional.removeIf(WorkshopStockTests::stock);
                additional.removeIf(IdlePartTests::stock);
                additional.removeIf(RotaryStockTests::stock);
                additional.removeIf(FreightStockTests::stock);
                String filter = System.getProperty("infinite.constructionFilter", ".*");
                int before = queue.size();
                if (Boolean.getBoolean("infinite.constructionSweep")) {
                    ordinary.stream().filter(id -> id.matches(filter)).forEach(queue::add);
                }
                // Coops and thorn beds need the builder in reach, so run the attended lanes separately.
                additional.stream().filter(id -> !NATIVE.contains(id) && !ThornFixtureTests.IDS.contains(id)
                    && !PlantFixtureTests.stock(id) && !WireStockTests.stock(id)
                    && !ExtraSignalTests.stock(id) && !SpecialSignalTests.stock(id) && id.matches(filter)).forEach(queue::add);
                test.log("native and companion building catalogue · " + (queue.size() - before));
            }
            new SimpleSignalFixtureTests(this).run(visitor);
            new DriveFixtureTests(this).run(visitor);
            new DriveOwnerTests(this).run(visitor);
            new StockBoxTests(this).run(visitor);
            Runnable posts = () -> new PostStockTests(this).run(visitor, next);
            Runnable mounts = () -> new MountedStockTests(this).run(visitor,
                () -> new LiftStockTests(this).run(visitor, posts));
            Runnable fittings = () -> new WorkshopStockTests(this).run(visitor,
                () -> new IdlePartTests(this).run(visitor, () -> new RotaryStockTests(this).run(visitor,
                    () -> new FreightStockTests(this).run(visitor, mounts))));
            batch(rigs, queue, () -> creative(visitor, () -> new ConstructionSafetyTests(this).run(visitor,
                () -> new ConstructionPowerTests(this).run(visitor,
                    () -> new NativeSurvivalTests(this).run(visitor,
                        () -> new CoopFixtureTests(this).run(visitor,
                            () -> new ConstructionSeedTests(test, world, x, z).run(visitor,
                                () -> new LaunchpadFixtureTests(this).run(visitor,
                                    () -> new ThornFixtureTests(this).run(visitor,
                                        () -> new SpiralRootTests(this).run(visitor,
                                            () -> new PlantFixtureTests(this).run(visitor,
                                                () -> new WireStockTests(this).run(visitor,
                                                    () -> new ExtraSignalTests(this).run(visitor,
                                                        () -> new SpecialSignalTests(this).run(visitor, fittings))))))))))))));
        });
    }

    private void batch(List<Rig> rigs, Queue<String> queue, Runnable next) {
        // A plant that advances to the next stage has ceased to be a fresh default item.
        if (rigs.stream().anyMatch(Rig::growthDue)) {
            test.later(1, () -> batch(rigs, queue, next));
            return;
        }
        rigs.forEach(Rig::supply);
        test.later(2 * world.getTps(), () -> rigs.forEach(Rig::startDig));
        test.later((rigs.stream().anyMatch(rig -> rig.ceiling) ? 8 : 6) * world.getTps(), () -> {
            rigs.forEach(Rig::finish);
            if (queue.isEmpty()) {
                next.run();
                return;
            }
            var more = new ArrayList<Rig>();
            for (var rig : rigs) {
                if (queue.isEmpty()) break;
                if (!rig.reusable()) continue;
                rig.id = queue.remove();
                more.add(rig);
            }
            if (test.expect(!more.isEmpty(), "reset a clear lane for the remaining " + queue.size() + " offers")) {
                batch(more, queue, next);
            } else next.run();
        });
    }

    private void creative(PretendPlayer visitor, Runnable next) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        // Share the tank trial's upper deck. Every remaining lower lane is in use.
        var motor = new Rig(16, "Kinetic_Creative_Motor", 240);
        var wired = new Rig(17, motor.id, 240);
        var rigs = List.of(new Rig(125, CREATIVE), new Rig(143, "Kinetic_Creative_Fluid_Tank"), motor, wired);
        for (var rig : rigs) rig.build(visitor);
        test.later(6, () -> rigs.forEach(Rig::frame));
        test.when(() -> rigs.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> {
            Player.setGameMode(ref, GameMode.Adventure, store);
            for (var rig : rigs) test.expect(!rig.placer().takes(new ItemStack(rig.id)),
                "an Adventure builder cannot insert " + rig.id);
            Player.setGameMode(ref, GameMode.Creative, store);
            rigs.forEach(Rig::supply);
            test.later(world.getTps() / 3, () -> Player.setGameMode(ref, GameMode.Adventure, store));
            test.later(2 * world.getTps(), () -> {
                for (var rig : rigs) test.expect(Blocks.type(world, rig.px, rig.py, rig.pz) == BlockType.EMPTY
                        && rig.placer().getAmount() == 400 && !rig.placer().input().isEmpty(),
                    "losing Creative before contact preserves stock and power for " + rig.id);
                Player.setGameMode(ref, GameMode.Creative, store);
            });
            test.later(4 * world.getTps(), () -> {
                rigs.forEach(Rig::startDig);
                Player.setGameMode(ref, GameMode.Adventure, store);
            });
            test.later(8 * world.getTps(), () -> {
                for (var rig : rigs) test.expect(Blocks.type(world, rig.px, rig.py, rig.pz).getId().equals(rig.id)
                        && rig.breaker().getAmount() == 5240 && rig.breaker().output().isEmpty(),
                    "Adventure Dig cannot collect " + rig.id);
                Player.setGameMode(ref, GameMode.Creative, store);
                var rig = rigs.getFirst();
                var source = CreativePower.at(world, rig.px, rig.py, rig.pz);
                if (test.expect(source != null && source.outputLimit() == Long.MAX_VALUE,
                        "a newly placed Creative Power Source has unlimited output")) source.setOutputLimit(257);
                test.expect(Float.valueOf(16).equals(KineticSource.get(world, motor.px, motor.py, motor.pz))
                        && KineticSource.set(world, motor.px, motor.py, motor.pz, 32),
                    "a newly placed Creative Motor starts at 16 RPM and accepts a saved speed");
                var part = BlockEntities.get(KineticBlock.getComponentType(), world, wired.px, wired.py, wired.pz);
                test.expect(part != null && visitor.ref().getUuid().equals(part.builder())
                        && part.front(Blocks.rotation(world, wired.px, wired.py, wired.pz)) == Direction.SOUTH,
                    "a powered installation binds the motor to its builder facing along the placing arm");
                test.place(wired.px, wired.py, wired.pz + 1, "Kinetic_Shaft", Direction.SOUTH);
            });
            test.later(12 * world.getTps(), () -> {
                var rig = rigs.getFirst();
                var source = CreativePower.at(world, rig.px, rig.py, rig.pz);
                test.expect(source != null && source.outputLimit() == 257 && rig.breaker().getAmount() == 5240
                        && rig.breaker().output().isEmpty(),
                    "Creative Dig preserves a saved source limit and all the stroke power");
                if (source != null) source.setOutputLimit(Long.MAX_VALUE);
                test.expect(Float.valueOf(32).equals(KineticSource.get(world, motor.px, motor.py, motor.pz))
                        && motor.breaker().getAmount() == 5240 && motor.breaker().output().isEmpty(),
                    "Creative Dig preserves a changed motor and all the stroke power");
                var node = KineticNetworks.of(world).node(wired.px, wired.py, wired.pz);
                test.expect(node != null && node.network().size() == 2 && node.isTurning()
                        && wired.breaker().getAmount() == 5240 && wired.breaker().output().isEmpty(),
                    "Creative Dig leaves a motor driving a shaft and spends no power");
                KineticSource.set(world, motor.px, motor.py, motor.pz, 16);
                test.place(wired.px, wired.py, wired.pz + 1, "air", Direction.SOUTH);
            });
            test.later(16 * world.getTps(), () -> {
                rigs.forEach(Rig::finish);
                new TankFieldTests(this).run(visitor, () -> {
                    Player.setGameMode(ref, mode, store);
                    next.run();
                });
            });
        });
    }

    final class Rig {
        final int px, py, pz, reach, offset;
        final String host;
        final List<Vector3i> backing = new ArrayList<>();
        String id;
        boolean wall, ceiling, pool;
        List<Ref<EntityStore>> looseBefore = List.of();
        PretendPlayer operator;
        Vector3d returnTo;

        Rig(int i, String id) {
            this(i >= 125 ? i - 125 : i, id, i >= 125 ? 233 : 138 + 10 * (i / 20));
        }

        Rig(int lane, String id, int height) {
            // A four-cell bed must clear the next placing arm and the edge of the loaded chunk.
            px = x + 2 + 6 * (lane % 5);
            pz = z + 2 + 7 * ((lane / 5) % 4);
            py = height;
            this.id = id;
            host = switch (id) {
                case "Circuitry_Steam_Boiler" -> "Circuitry_Bio_Generator";
                case "Circuitry_Hunter_Module", "Circuitry_Quarry_Module" -> "Circuitry_Mining_Laser";
                case "Circuitry_Cultivation_Module", "Circuitry_Harvest_Module" -> FieldMachines.BREAKER;
                case "Circuitry_Fluid_Module", "Circuitry_Irrigation_Module", "Circuitry_Range_Module" -> FieldMachines.FERTILIZER;
                default -> id.endsWith("_Module") || id.equals("Circuitry_Capacitor") ? "Circuitry_Pulverizer" : null;
            };
            reach = host == null && !ThornFixtureTests.IDS.contains(id) && !PlantFixtureTests.stock(id)
                && !id.equals("Circuitry_Item_Filter") && !id.equals("Circuitry_Pipe_Booster") ? 3 : 1;
            offset = FieldMachines.BREAKER.equals(host) ? 2 : 1;
        }

        FieldMachine placer() { return FieldMachines.at(world, px, py, pz - reach); }
        FieldMachine breaker() {
            return ceiling ? FieldMachines.at(world, px + 2, py, pz) : FieldMachines.at(world, px, py + 5, pz - 1);
        }

        void build(PretendPlayer visitor) {
            build(visitor, true);
        }

        void build(PretendPlayer visitor, boolean bindBreaker) {
            operator = visitor;
            for (var item : List.of(FieldMachines.PLACER, FieldMachines.BREAKER)) {
                var at = FieldMachines.PLACER.equals(item) ? new Vector3i(px, py, pz - reach) : new Vector3i(px, py + 5, pz - 1);
                if (!bindBreaker && item.equals(FieldMachines.BREAKER)) {
                    test.place(at.x, at.y, at.z, item, Direction.UP);
                } else if (!visitor.place(new ItemStack(item), at, RotationTuple.NONE)) {
                    throw new IllegalStateException("rig placement denied at " + at);
                }
            }
            test.place(px, py - 1, pz, "Rock_Stone", Direction.UP);
            if (reach == 1) test.place(px - 1, py - 1, pz, "Rock_Stone", Direction.UP);
            if (host != null) test.place(px - offset, py, pz, host, Direction.UP);
            if (id.equals("Circuitry_Mastery_Module")) {
                Blocks.place(world, px - 2, py, pz, "Circuitry_Extender_Module", ModulePlacement.rotation(Direction.EAST));
            }
        }

        void frame() {
            frame(px, py + 5, pz - 1);
            if (host != null) frame(px - offset, py, pz);
            if (reach == 3) placer().cycleSize();
            if (breaker().crops()) breaker().toggleCrops();
            breaker().cycleMode();
            breaker().cycleMode();
        }

        void frame(int x, int y, int z) {
            for (var part : Assemblies.of(world).missing(x, y, z)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
            }
        }

        boolean ready() {
            return Assemblies.isReady(world, px, py + 5, pz - 1)
                && (host == null || Assemblies.isReady(world, px - offset, py, pz));
        }

        boolean growthDue() {
            int interval = switch (id) {
                case "Circuitry_Prism_Seed" -> 8;
                case "Circuitry_Soul_Bloom" -> 30;
                default -> 0;
            };
            if (interval == 0) return false;
            long phase = world.getTick() + Long.hashCode(BlockPos.pack(px, py, pz));
            return Math.floorMod(phase, interval * world.getTps()) >= (interval - 6) * world.getTps();
        }

        /** A side-on shaft recovers suspended articles without going through their supporting ceiling. */
        void backing(BlockType block) {
            if (id.startsWith("Circuitry_")) return;
            var boxes = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
            if (boxes != null && boxes.protrudesUnitBox() && BlockMotion.needsFullFloor(block, RotationTuple.NONE)
                    && block.getBlockSupportsRequiredFor() == BlockSupportsRequiredForType.All) {
                FillerBlockUtil.forEachFillerBlock(boxes.get(0), (dx, dy, dz) -> {
                    if (dy == 0) back(dx, -1, dz);
                });
            }
            if (id.startsWith("Plant_Flower_Water_") || id.equals("Tool_Fishing_Trap")) {
                pool = true;
                test.place(px, py - 1, pz, "air", Direction.UP);
                back(0, -2, 0);
                for (var face : Direction.ALL) if (face.dy == 0) back(face.dx, -1, face.dz);
                Fluids.set(world, px, py - 1, pz, "Water_Source", 8);
            } else if (id.startsWith("Plant_")) {
                String pad = id.startsWith("Plant_Leaves_") ? "Wood_Oak_Trunk" : "Soil_Dirt";
                if (id.startsWith("Plant_Leaves_")) {
                    test.place(px, py - 2, pz, "Soil_Dirt", Direction.UP);
                    backing.add(new Vector3i(px, py - 2, pz));
                }
                test.place(px, py - 1, pz, pad, Direction.UP);
            }
            if (id.startsWith("Furniture_Crude_Windows_")) {
                // These two prototypes require a full window opening with jambs and a sill.
                int width = id.contains("2X2") ? 2 : 1;
                for (int dy = 0; dy < 2; dy++) {
                    back(-1, dy, 0);
                    back(width, dy, 0);
                }
                for (int dx = 0; dx < width; dx++) back(dx, -1, 0);
                return;
            }
            var mount = BlockMotion.mount(block, RotationTuple.NONE);
            var rules = block.hasSupport() ? block.getSupport(0) : null;
            ceiling = mount == Direction.UP || rules != null && rules.containsKey(BlockFace.UP) && rules.size() == 1;
            wall = !ceiling && (mount != null && mount.dy == 0 || rules != null && !rules.isEmpty()
                && (!rules.containsKey(BlockFace.DOWN) && !rules.containsKey(BlockFace.UP)
                    || !PlacementSupport.valid(world, BlockPos.pack(px, py, pz), block, RotationTuple.NONE)));
            if (wall) {
                back(0, 0);
                if (boxes != null && boxes.protrudesUnitBox() && rules != null && rules.containsKey(BlockFace.NORTH)) {
                    FillerBlockUtil.forEachFillerBlock(boxes.get(0), (dx, dy, dz) -> {
                        if (dz == 0 && (dx != 0 || dy != 0)) back(-dx, dy);
                    });
                }
            }
            if (!ceiling) return;
            if (boxes != null && boxes.get(0).getBoundingBox().min.y < 0) {
                test.place(px, py - 1, pz, "air", Direction.UP);
            }
            test.place(px, py + 1, pz, "Rock_Stone", Direction.UP);
            var turn = java.util.Arrays.stream(RotationTuple.VALUES).filter(pose ->
                Blocks.rotate(pose, 0, 0, 1).x == -1 && Blocks.rotate(pose, 0, 1, 0).y == 1).findFirst().orElseThrow();
            var cell = new Vector3i(px + 2, py, pz);
            if (!operator.place(new ItemStack(FieldMachines.BREAKER), cell, turn)) {
                throw new IllegalStateException("side rig at " + cell);
            }
            test.place(px + 2, py, pz - 1, "Circuitry_Machine_Frame", Direction.UP);
            test.place(px + 2, py, pz + 1, "Circuitry_Machine_Frame", Direction.UP);
            if (breaker().crops()) breaker().toggleCrops();
            breaker().cycleMode();
            breaker().cycleSize();
        }

        void back(int dx, int dy) {
            back(dx, dy, 1);
        }

        void back(int dx, int dy, int dz) {
            var pos = new Vector3i(px + dx, py + dy, pz + dz);
            if (Blocks.type(world, pos.x, pos.y, pos.z) != BlockType.EMPTY) return;
            test.place(pos.x, pos.y, pos.z, "Rock_Stone", Direction.UP);
            backing.add(pos);
        }

        void supply() {
            if (SWEEP && !id.startsWith("Circuitry_") && reach == 3) {
                // Reset the scan after each unrelated test. A later window can otherwise find
                // its own jamb behind the intended far row and mount on the other side of it.
                for (int i = 0; i < 3; i++) placer().cycleSize();
            }
            if (id.equals(CoopFixtureTests.ID)) returnTo = CoopFixtureTests.attend(this);
            backing(BlockType.getAssetMap().getAsset(id));
            var stack = new ItemStack(id);
            var port = ItemLookup.find(world, px, py, pz - reach, Direction.UP);
            if (test.expect(stack.isValid() && port != null && port.insert(stack, false) == 1, "catalogue inlet " + id)) {
                placer().setEnergy(400);
            }
        }

        void startDig() {
            int y = id.equals(GRAND) ? py + 2 : py;
            var type = Blocks.withoutState(Blocks.type(world, px, y, pz));
            // Sadwillow's first native growth stage explicitly names the Oak sapling.
            var offered = BlockType.getAssetMap().getAsset(planted());
            if (SWEEP) looseBefore = loose();
            boolean ok = type != null && Blocks.buildingBase(type) == Blocks.buildingBase(offered)
                && placer().getAmount() == 0 && placer().input().isEmpty();
            var turn = Blocks.rotation(world, px, y, pz);
            Direction face = expectedFace();
            if (host != null) ok &= ModulePlacement.rotation(Direction.WEST).equals(turn);
            if (id.equals("Circuitry_Acceptor_Module") || id.equals("Circuitry_Heart_Module")
                    || id.equals("Circuitry_Control_Module") || id.equals("Circuitry_Inventory_Module")
                    || id.equals(MiningMachines.DRILL)) {
                var module = MachineModule.at(world, px, y, pz);
                var drill = MiningMachines.at(world, px, y, pz);
                var saved = drill != null ? MiningMachine.CODEC.encode(drill.cloneSerializable(), new ExtraInfo()).asDocument()
                    : module == null ? null : MachineModule.CODEC.encode(module, new ExtraInfo()).asDocument();
                test.expect(saved != null && saved.isString("Builder")
                        && saved.getString("Builder").getValue().equals(operator.ref().getUuid().toString()),
                    "the Placer saves its builder on " + id);
            }
            if (id.equals("Circuitry_Item_Filter") || id.equals("Circuitry_Pipe_Booster")) {
                ok &= Direction.of(Blocks.rotate(turn, 0, 1, 0)) == face;
            }
            if (!ok && SWEEP) {
                var floor = Blocks.type(world, px, py - 1, pz);
                var occupied = new ArrayList<String>();
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                    var other = Blocks.type(world, px + dx, py, pz + dz);
                    var fluid = Fluids.fluid(world, px + dx, py, pz + dz);
                    if (other != BlockType.EMPTY || fluid != null || BlockMotion.occupied(world, BlockPos.pack(px + dx, py, pz + dz))) {
                        occupied.add(dx + "/" + dz + "/" + (other == null ? "unloaded" : other.getId())
                            + (fluid == null ? "" : "/" + fluid.getId()));
                    }
                }
                test.log("site " + id + " floor " + floor.getId() + " valid "
                    + PlacementSupport.valid(world, BlockPos.pack(px, py, pz), offered, RotationTuple.NONE)
                    + " wall " + wall + " ceiling " + ceiling + " rules " + (offered.getSupport(0) != null ? offered.getSupport(0).keySet() : "none")
                    + " nearby " + occupied + " stock " + placer().input().getItemStack((short) 0));
            }
            test.expect(ok, "catalogue install " + id + " at " + px + " " + y + " " + pz
                + " got " + (type == null ? null : type.getId()) + " " + turn.index() + " " + placer().status()
                + " " + Blocks.state(world, px, y, pz));
            if (type == BlockType.EMPTY) {
                placer().setEnergy(0);
                if (SWEEP && !id.startsWith("Circuitry_")) return;
                Blocks.place(world, px, y, pz, id, host == null ? RotationTuple.NONE : ModulePlacement.rotation(Direction.WEST));
            }
            breaker().setEnergy(5240);
        }

        private Direction expectedFace() {
            var side = Blocks.type(world, px + 1, py, pz);
            return side != null && side != BlockType.EMPTY ? Direction.EAST : Direction.DOWN;
        }

        private String planted() {
            return id.equals("Plant_Sapling_Sadwillow") ? "Plant_Sapling_Oak" : id;
        }

        private List<Ref<EntityStore>> loose() {
            return DroppedItems.within(world, new Vector3d(px - 1, py - 2, pz - 1), new Vector3d(px + 2, py + 5, pz + 2));
        }

        void finish() {
            if (returnTo != null) {
                operator.stand(returnTo.x, returnTo.y, returnTo.z);
                returnTo = null;
            }
            var drops = Containers.stacks(breaker().output());
            if (SWEEP && !id.startsWith("Circuitry_") && !placer().input().isEmpty()) return;
            var original = BlockType.getAssetMap().getAsset(planted());
            var actual = Blocks.type(world, px, py, pz);
            var loose = loose();
            if (SWEEP) loose.removeAll(looseBefore);
            // Only losing the supporting ceiling can release Spiral Roots. A normal tool
            // cannot break them directly, and Dig must not emulate a harvest.
            if (SpiralRootTests.ID.equals(id)) {
                test.expect(actual == original && breaker().getAmount() == 5240 && drops.isEmpty() && loose.isEmpty(),
                    "catalogue placement only " + id + " · Dig leaves the hanging roots in place");
                return;
            }
            var breaking = original.getGathering().getBreaking();
            String item = breaking == null || breaking.getItemId() == null ? id : breaking.getItemId();
            boolean match = drops.equals(List.of(new ItemStack(item)));
            if (!id.startsWith("Circuitry_") && !MOSS.contains(id) && !SpecialSignalTests.stock(id)
                    && BlockMotion.stockStorage(original) == null) {
                var loot = HarvestLoot.digging(original, 0);
                match = loot != null && (loot.table() == null ? drops.equals(loot.maximum())
                    : drops.stream().allMatch(got -> got.getQuantity() <= loot.maximum().stream()
                        .filter(drop -> drop.getItemId().equals(got.getItemId())).mapToInt(ItemStack::getQuantity).sum()));
                if (SWEEP && !loose.isEmpty()) {
                    test.log("new loose stacks at " + id + " " + loose.stream()
                        .map(ref -> ref.getStore().getComponent(ref, ItemComponent.getComponentType()).getItemStack()).toList());
                }
            }
            if (SWEEP && id.startsWith("Bench_") && actual != BlockType.EMPTY) {
                var bench = BlockEntities.get(BenchBlock.getComponentType(), world, px, py, pz);
                var work = BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, px, py, pz);
                test.log("idle bench " + id + " tier " + bench.getTierLevel() + (work == null ? "" :
                    " active " + work.isActive() + " fuel " + work.getFuelTime() + " progress " + work.getInputProgress()
                    + " recipe " + work.getRecipe() + " stock " + (work.getItemContainer() != null && work.getItemContainer().isEmpty())));
            }
            test.expect(actual == BlockType.EMPTY && breaker().getAmount() == 0 && match
                    && loose.isEmpty(),
                "catalogue recover " + id + " as " + item + " got " + (actual == null ? null : actual.getId())
                    + " " + breaker().status() + " " + drops + " loose " + loose.size());
        }

        boolean reusable() {
            if (SWEEP && !id.startsWith("Circuitry_")) {
                // The full sweep also records unsupported mounting surfaces. Clear only this disposable rig.
                placer().setEnergy(0);
                placer().input().clear();
                breaker().setEnergy(0);
                if (Blocks.type(world, px, py, pz) != BlockType.EMPTY) test.place(px, py, pz, "air", Direction.UP);
            }
            if (pool) Fluids.set(world, px, py - 1, pz, null, 0);
            if (pool || id.startsWith("Plant_")) test.place(px, py - 1, pz, "Rock_Stone", Direction.UP);
            for (var pos : backing) test.place(pos.x, pos.y, pos.z, "air", Direction.UP);
            backing.clear();
            if (ceiling) {
                if (Blocks.type(world, px, py - 1, pz) == BlockType.EMPTY) test.place(px, py - 1, pz, "Rock_Stone", Direction.UP);
                test.place(px, py + 1, pz, "air", Direction.UP);
                for (int dz = -1; dz <= 1; dz++) test.place(px + 2, py, pz + dz, "air", Direction.UP);
            }
            wall = ceiling = pool = false;
            if (host != null || id.equals(GRAND) || Blocks.type(world, px, py, pz) != BlockType.EMPTY
                    || !placer().input().isEmpty() || breaker().getAmount() != 0) return false;
            breaker().output().clear();
            return true;
        }
    }
}
