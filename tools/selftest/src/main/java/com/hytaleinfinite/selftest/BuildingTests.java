package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.randomtick.RandomTickSystem;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.workshop.RoofPatina;
import org.bson.BsonDocument;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hytaleinfinite.kinetic.building.Masonry;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.workshop.CopperWork;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.ConnectedBlocksUtil;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.gadgets.PrinterEdit;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import java.util.List;
import org.joml.Vector3i;

/** Exercise native placement and neighboring shape changes on the server. */
record BuildingTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<String> FINISHES = List.of("Riveted", "Verdigris", "Steel", "Lacquer", "Gilt", "Porcelain");

    int schedule() {
        for (int i = 0; i < FINISHES.size(); i++) {
            String id = "Kinetic_" + FINISHES.get(i) + "_Bars";
            junction(id, new Vector3i(x + 4 * i, y, z));
        }
        var p = new Vector3i(x, y, z + 5);
        var tones = List.of("Clear", "Black", "Blue", "Blue_Light", "Cyan", "Cyan_Light",
            "Gray", "Gray_Light", "Green", "Green_Light", "Orange", "Orange_Light",
            "Pink", "Pink_Light", "Purple", "Purple_Light", "Red", "Red_Light",
            "White", "Yellow", "Yellow_Light");
        for (int i = 0; i < tones.size(); i++) {
            var tone = tones.get(i);
            test.step(3 + 2 * i, () -> glazing(tone, p));
            test.step(4 + 2 * i, () -> chair(tone, new Vector3i(x + 8, y, z + 5)));
        }
        for (int i = 0; i < 64; i++) {
            int mask = i ^ i >> 1;
            test.step(i + 4, () -> frame(mask, new Vector3i(x + 4, y, z + 5)));
        }
        test.step(1, this::nativeCorners);
        stone();
        roofing();
        weather();
        return 75;
    }

    private void weather() {
        String bright = "Kinetic_Copperwork_Bright_Tile";
        String wax = "Kinetic_Copperwork_WaxedBright_Tile";
        var p = new Vector3i(x + 19, y, z + 5);
        test.step(5, () -> {
            var off = KineticSettings.CODEC.decode(BsonDocument.parse("{\"CopperWeatherSamples\":-1}"), new ExtraInfo());
            test.expect(off.copperWeatherSamples() == 0, "zero disables passive weathering");
            print(bright, p);
            var before = Blocks.type(world, p.x, p.y, p.z);
            test.place(p.x, p.y + 1, p.z, "Rock_Stone", Direction.UP);
            test.expect(!RoofPatina.expose(world, p.x, p.y, p.z, before), "a covered roof keeps its finish");
            test.place(p.x, p.y + 1, p.z, "air", Direction.UP);
            test.expect(RoofPatina.expose(world, p.x, p.y, p.z, before)
                && !RoofPatina.expose(world, p.x, p.y, p.z, before), "a sample only changes the original surface");
            test.place(p.x, p.y, p.z, wax, Direction.UP);
            test.expect(!RoofPatina.expose(world, p.x, p.y, p.z, before)
                && !RoofPatina.expose(world, p.x, p.y, p.z, Blocks.type(world, p.x, p.y, p.z)),
                "wax also blocks a pending weather sample");
        });
        if (!"building".equals(System.getProperty("infinite.test"))) return;
        // Exercise the real random tick system in the isolated building world. Sample a large
        // patch at the most frequent setting so this does not depend on one particular coordinate.
        int h = y + 3;
        test.step(10, () -> {
            for (int u = x; u < x + 20; u++) for (int v = z; v < z + 20; v++)
                test.place(u, h, v, u < x + 16 ? bright : wax, Direction.UP);
        });
        test.step(13, () -> {
            var ref = Blocks.sectionRef(world, x, h, z);
            var store = world.getChunkStore().getStore();
            var system = new RandomTickSystem();
            int[] visited = {0};
            store.forEachChunk(system.getQuery(), (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    if (!chunk.getReferenceTo(i).equals(ref)) continue;
                    visited[0]++;
                    for (int n = 0; n < 2048; n++) system.tick(.05f, i, chunk, store, buffer);
                }
            });
            test.expect(visited[0] == 1, "random ticks sample the loaded roof section · " + visited[0]);
        });
        test.step(25, () -> {
            int aged = 0, sealed = 0;
            for (int u = x; u < x + 20; u++) for (int v = z; v < z + 20; v++) {
                String id = Blocks.type(world, u, h, v).getId();
                if ("Kinetic_Copperwork_Dull_Tile".equals(id) || "Kinetic_Copperwork_Flecked_Tile".equals(id)
                    || "Kinetic_Copperwork_Green_Tile".equals(id)) aged++;
                if (wax.equals(id)) sealed++;
            }
            test.expect(aged > 0 && sealed == 80, "natural patina · aged " + aged + " · sealed " + sealed);
        });
    }

    private void roofing() {
        int tick = 4;
        for (String name : List.of("Shingle", "Tile")) {
            for (String cut : List.of("", "_Half", "_Stairs")) {
                for (String stage : List.of("Bright", "Dull", "Flecked", "Green")) {
                    String part = stage + "_" + name + cut;
                    test.step(tick++, () -> roof(part, new Vector3i(x + 16, y, z + 5)));
                }
            }
        }
    }

    private void roof(String part, Vector3i p) {
        String prefix = "Kinetic_Copperwork_";
        String bare = prefix + part;
        String sealed = prefix + "Waxed" + part;
        var turn = RotationTuple.of(Rotation.ofDegrees(90), Rotation.None, Rotation.None);
        test.expect(Blocks.place(world, p.x, p.y, p.z, bare, turn) && BlueprintStation.supply(new ItemStack(bare))
            && BlueprintStation.supply(new ItemStack(sealed)), "supply either roof finish · " + part);
        String shape = part.endsWith("_Half") ? "Block" : part.endsWith("_Stairs") ? "Corner_Left" : Blocks.DEFAULT_STATE;
        if (!shape.equals(Blocks.DEFAULT_STATE)) Blocks.setState(world, p.x, p.y, p.z, shape);
        test.place(p.x + 1, p.y, p.z, "Rock_Stone", Direction.UP);
        long at = BlockPos.pack(p.x, p.y, p.z);
        long side = BlockPos.offset(at, Direction.EAST);
        test.expect(Bonds.join(world, at, side) == 1, "glue the copper · " + part);
        test.expect(CopperWork.apply(world, p.x, p.y, p.z, CopperWork.WAX, sealed)
            && shape.equals(Blocks.state(world, p.x, p.y, p.z)) && turn.equals(Blocks.rotation(world, p.x, p.y, p.z))
            && Bonds.linked(world, at, side), "wax preserves orientation, shape and adhesive · " + part);
        test.expect(CopperWork.next(world, p.x, p.y, p.z, "Water") == null
            && !CopperWork.apply(world, p.x, p.y, p.z, CopperWork.WAX, sealed),
            "refuse water and more wax · " + part);
        var packed = BlueprintStation.survey(world, p, p);
        var station = new BlueprintStation();
        if (packed != null) station.inventory().setItemStackForSlot((short) 0, packed);
        String bill = sealed.endsWith("_Half") ? sealed.substring(0, sealed.length() - 5) : sealed;
        test.expect(station.materials().equals(List.of(new BlueprintStation.Material(bill, 1, 0, 1))),
            "survey a sealed roof · " + part + " · " + station.materials());
        test.expect(CopperWork.apply(world, p.x, p.y, p.z, WorkshopKit.CLOTH, bare)
            && shape.equals(Blocks.state(world, p.x, p.y, p.z)) && Bonds.linked(world, at, side),
            "strip just the seal · " + part);
        Bonds.release(world, at);
        test.place(p.x, p.y, p.z, "air", Direction.UP);
        test.place(p.x + 1, p.y, p.z, "air", Direction.UP);
    }

    private void stone() {
        var recipes = new java.util.HashMap<String, CraftingRecipe>();
        for (var recipe : CraftingRecipe.getAssetMap().getAssetMap().values()) {
            var out = recipe.getPrimaryOutput();
            if (out == null || !Masonry.cut(out.getItemId()) || recipe.getBenchRequirement() == null) continue;
            for (var bench : recipe.getBenchRequirement()) {
                if (bench.type == BenchType.StructuralCrafting && "Builders".equals(bench.id))
                    recipes.put(out.getItemId(), recipe);
            }
        }
        var families = List.of("Stone", "Basalt", "Calcite", "Chalk", "Lime", "Marble", "Quartzite", "Sandstone",
            "Sandstone_Red", "Sandstone_White", "Shale", "Slate", "Volcanic", "Aqua");
        int tick = 3;
        for (String family : families) {
            String prefix = "Kinetic_Masonry_" + family + "_";
            for (String style : List.of("Hewn", "Polished", "Brick", "Tile", "Pillar", "Strata", "Boss")) {
                String base = prefix + style;
                boolean trim = List.of("Pillar", "Strata", "Boss").contains(style);
                for (String suffix : trim ? List.of("") : List.of("", "_Half", "_Stairs", "_Wall")) {
                    String item = base + suffix;
                    var recipe = recipes.get(item);
                    test.expect(recipe != null && recipe.getInput().length == 1
                        && ("Rock_" + family).equals(recipe.getInput()[0].getResourceTypeId())
                        && recipe.getPrimaryOutput().getQuantity() == (suffix.equals("_Half") ? 2 : 1)
                        && BlueprintStation.supply(new ItemStack(item)),
                        "cut from the matching rock and supply the printer · " + item);
                }
                if (!trim) test.step(tick++, () -> stoneCut(base, new Vector3i(x + 12, y, z + 5)));
            }
        }
    }

    private void stoneCut(String base, Vector3i p) {
        var slab = base + "_Half";
        print(slab, p);
        test.expect(Blocks.setState(world, p.x, p.y, p.z, "Block")
            && Masonry.pair(Blocks.type(world, p.x, p.y, p.z)), "combine both halves · " + slab);
        var pair = Blocks.type(world, p.x, p.y, p.z);
        var drop = pair.getGathering().getBreaking().getDropListId();
        test.expect(drop != null && ItemModule.get().getRandomItemDrops(drop).equals(List.of(new ItemStack(slab, 2))),
            "break a pair for two slabs · " + slab);
        var sheet = BlueprintStation.survey(world, p, p);
        var printer = new BlueprintStation();
        if (sheet != null) printer.inventory().setItemStackForSlot((short) 0, sheet);
        test.expect(printer.materials().equals(List.of(new BlueprintStation.Material(base, 1, 0, 1))),
            "print a combined pair as one full cut · " + base + " · " + printer.materials());
        long at = BlockPos.pack(p.x, p.y, p.z);
        test.expect(BlockMotion.translate(world, new long[]{at}, Direction.UP)
                && Masonry.pair(Blocks.type(world, p.x, p.y + 1, p.z)),
            "move both halves together · " + slab);
        test.place(p.x, p.y + 1, p.z, "air", Direction.UP);
        test.place(p.x, p.y, p.z, "air", Direction.UP);
        stair(base + "_Stairs", p);
        String wall = base + "_Wall";
        print(wall, p);
        check(wall, p, "Post");
        print(wall, new Vector3i(p).add(1, 0, 0));
        check(wall, p, "End");
        print(wall, new Vector3i(p).add(0, 0, 1));
        check(wall, p, "Corner");
        test.place(p.x + 1, p.y, p.z, "air", Direction.UP);
        test.place(p.x, p.y, p.z + 1, "air", Direction.UP);
        test.place(p.x, p.y, p.z, "air", Direction.UP);
    }

    private void nativeCorners() {
        var p = new Vector3i(x + 20, y, z + 14);
        var turn = RotationTuple.of(Rotation.ofDegrees(90), Rotation.None, Rotation.None);
        for (var id : List.of("Rock_Stone_Brick_Stairs", "Wood_Hardwood_Stairs", "Wood_Hardwood_Roof", "Wood_Hardwood_Roof_Hollow")) {
            boolean span = id.endsWith("_Hollow");
            String item = span ? "Wood_Hardwood_Roof" : id;
            for (int dz : new int[]{-1, 1}) {
                var end = new Vector3i(p).add(0, 0, dz);
                if (!span) {
                    test.place(p.x, p.y - 1, p.z, "Rock_Stone", Direction.UP);
                    test.place(end.x, end.y - 1, end.z, "Rock_Stone", Direction.UP);
                }
                print(item, p);
                var edit = PrinterEdit.prepare(world, BlockPos.pack(end.x, end.y, end.z), item, turn, false);
                test.expect(edit != null && edit.allowed(world) && edit.write(world, x, y, z, false),
                    "print a rotated return for " + id);
                String state = Blocks.state(world, p.x, p.y, p.z);
                var type = Blocks.type(world, p.x, p.y, p.z);
                var desired = ConnectedBlocksUtil.getDesiredConnectedBlockType(world.getChunkStore(), p, type,
                    Blocks.rotation(world, p.x, p.y, p.z).index(), new Vector3i(0, 1, 0), false)
                    .map(ConnectedBlocksUtil.ConnectedBlockResult::blockTypeKey).orElse("none");
                test.expect(state.contains("Corner") && BlockMotion.buildingShape(type) && id.equals(Blocks.withoutState(type).getId()),
                    "printer forms a joined corner · " + id + " " + dz + " " + state + " rule " + desired);
                var sheet = BlueprintStation.survey(world, p, end);
                var printer = new BlueprintStation();
                if (sheet != null) printer.inventory().setItemStackForSlot((short) 0, sheet);
                test.expect(printer.materials().equals(List.of(new BlueprintStation.Material(item, 2, 0, 2))),
                    "joined corner uses two ordinary items · " + id + " " + state + " " + printer.materials());
                test.place(end.x, end.y, end.z, "air", Direction.UP);
                test.place(p.x, p.y, p.z, "air", Direction.UP);
                if (!span) {
                    test.place(end.x, end.y - 1, end.z, "air", Direction.UP);
                    test.place(p.x, p.y - 1, p.z, "air", Direction.UP);
                }
            }
        }
    }

    private void stair(String id, Vector3i p) {
        print(id, p);
        var turn = RotationTuple.of(Rotation.ofDegrees(90), Rotation.None, Rotation.None);
        for (int dz : new int[]{1, -1}) {
            test.expect(Blocks.place(world, p.x, p.y, p.z + dz, id, turn), "place a return · " + id);
            var state = Blocks.state(world, p.x, p.y, p.z);
            var expected = dz > 0 ? "Inverted_Corner_" : "Corner_";
            test.expect(state.startsWith(expected), "turn adjacent steps · " + id + " · " + dz + " · " + state);
            test.place(p.x, p.y, p.z + dz, "air", Direction.UP);
            test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, p.x, p.y, p.z)), "straighten · " + id);
        }
        test.place(p.x, p.y, p.z, "air", Direction.UP);
    }

    private void chair(String tone, Vector3i p) {
        String id = tone.equals("Clear") ? "Kinetic_Seat" : "Kinetic_Seat_" + tone;
        test.expect(RailRiders.passengerSeat(id) && !RailRiders.passengerSeat("Kinetic_Seat_Pivot")
            && BlueprintStation.supply(new ItemStack(id)), "pay for a visible seat · " + id);
        print(id, p);
        test.expect(BlueprintStation.survey(world, p, p) != null, "capture an empty seat · " + id);
        test.expect(Blocks.setState(world, p.x, p.y, p.z, "Occupied")
                && Blocks.withoutState(Blocks.type(world, p.x, p.y, p.z)).getId().equals(id)
                && Blocks.setState(world, p.x, p.y, p.z, Blocks.DEFAULT_STATE),
            "reservation keeps the chair finish · " + id);
        test.place(p.x, p.y, p.z, "air", Direction.UP);
    }

    private void glazing(String tone, Vector3i p) {
        var prefix = "Kinetic_" + (tone.equals("Clear") ? tone : "Stained_" + tone);
        for (String suffix : List.of("_Pane", "_Glass")) {
            String id = prefix + suffix;
            test.expect(BlueprintStation.supply(new ItemStack(id)), "supply the printer with " + id);
            print(id, p);
            place(id, new Vector3i(p).add(-1, 0, 0));
            place(suffix.equals("_Glass") ? id : "Kinetic_Riveted_Bars", new Vector3i(p).add(0, 0, 1));
            check(id, p, suffix.equals("_Glass") ? "JoinSW" : "Corner");
            test.expect(BlueprintStation.survey(world, new Vector3i(p).add(-1, 0, 0),
                new Vector3i(p).add(0, 0, 1)) != null, "survey joined glazing · " + id);
            test.place(p.x - 1, p.y, p.z, "air", Direction.UP);
            test.place(p.x, p.y, p.z + 1, "air", Direction.UP);
            test.place(p.x, p.y, p.z, "air", Direction.UP);
        }
    }

    /** Move one adjacent block at a time through all 64 combinations, including above and below. */
    private void frame(int mask, Vector3i p) {
        String id = "Kinetic_Clear_Glass";
        if (mask == 0) place(id, p);
        var state = new StringBuilder("Join");
        for (var side : Direction.ALL) {
            var q = new Vector3i(p).add(side.dx, side.dy, side.dz);
            boolean joined = (mask & 1 << side.ordinal()) != 0;
            boolean present = Blocks.type(world, q.x, q.y, q.z) != BlockType.EMPTY;
            if (joined) state.append(side.name().charAt(0));
            if (joined && !present) print(id, q);
            if (!joined && present) test.place(q.x, q.y, q.z, "air", Direction.UP);
        }
        check(id, p, mask == 0 ? Blocks.DEFAULT_STATE : state.toString());
    }

    private void place(String id, Vector3i p) {
        test.place(p.x, p.y, p.z, id, Direction.UP);
        ConnectedBlocksUtil.setConnectedBlockAndNotifyNeighbors(world.getChunkStore(),
            BlockType.getAssetMap().getIndex(id), RotationTuple.NONE, new Vector3i(0, 1, 0), p,
            Blocks.sectionRef(world, p.x, p.y, p.z), Blocks.section(world, p.x, p.y, p.z));
    }

    private void junction(String id, Vector3i p) {
        test.step(2, () -> {
            for (Direction d : Direction.ALL) {
                if (d.dy == 0) test.place(p.x + d.dx, p.y, p.z + d.dz, "air", Direction.UP);
            }
            test.place(p.x, p.y, p.z, "air", Direction.UP);
            test.expect(BlueprintStation.supply(new ItemStack(id)), "print a new " + id);
            place(id, p);
            place(id, new Vector3i(p).add(-1, 0, 0));
            place(id, new Vector3i(p).add(0, 0, 1));
        });
        test.step(12, () -> {
            check(id, p, "Corner");
            place(id, new Vector3i(p).add(1, 0, 0));
        });
        test.step(22, () -> {
            check(id, p, "T");
            place(id, new Vector3i(p).add(0, 0, -1));
        });
        test.step(32, () -> {
            check(id, p, "Cross");
            test.expect(BlueprintStation.survey(world, new Vector3i(p).add(-1, 0, -1),
                new Vector3i(p).add(1, 0, 1)) != null, "save joined pieces by their original item · " + id);
            test.place(p.x - 1, p.y, p.z, "air", Direction.UP);
            test.place(p.x, p.y, p.z + 1, "air", Direction.UP);
        });
        test.step(42, () -> {
            check(id, p, "Corner");
            var turn = Blocks.rotation(world, p.x, p.y, p.z);
            var west = Direction.of(Blocks.rotate(turn, -1, 0, 0));
            var south = Direction.of(Blocks.rotate(turn, 0, 0, 1));
            test.expect(west == Direction.EAST && south == Direction.NORTH
                || west == Direction.NORTH && south == Direction.EAST, "remaining bars face east and north · " + west + " " + south);
            test.place(p.x, p.y, p.z - 1, "air", Direction.UP);
            test.place(p.x + 1, p.y, p.z, "air", Direction.UP);
        });
        test.step(52, () -> {
            check(id, p, Blocks.DEFAULT_STATE);
            print(id, new Vector3i(p).add(-1, 0, 0));
            print(id, new Vector3i(p).add(0, 0, 1));
            print(id, new Vector3i(p).add(1, 0, 0));
        });
        test.step(62, () -> {
            check(id, p, "T");
            test.expect(BlockMotion.translate(world, new long[]{BlockPos.pack(p.x, p.y, p.z)}, Direction.UP),
                "lift a connected junction · " + id);
            check(id, new Vector3i(p).add(0, 1, 0), Blocks.DEFAULT_STATE);
            test.expect(BlockMotion.translate(world, new long[]{BlockPos.pack(p.x, p.y + 1, p.z)}, Direction.DOWN),
                "lower a disconnected junction · " + id);
            check(id, p, "T");
        });
    }

    private void print(String id, Vector3i p) {
        var edit = PrinterEdit.prepare(world, BlockPos.pack(p.x, p.y, p.z), id, RotationTuple.NONE, false);
        test.expect(edit != null && edit.allowed(world) && edit.write(world, x, y, z, false), "print " + id + " at " + p);
    }

    private void check(String id, Vector3i p, String expected) {
        var block = Blocks.type(world, p.x, p.y, p.z);
        String state = Blocks.state(world, p.x, p.y, p.z);
        var result = ConnectedBlocksUtil.getDesiredConnectedBlockType(world.getChunkStore(), p, block,
            Blocks.rotation(world, p.x, p.y, p.z).index(), new Vector3i(0, 1, 0), false)
            .map(ConnectedBlocksUtil.ConnectedBlockResult::blockTypeKey).orElse("none");
        test.expect(expected.equals(state) && id.equals(Blocks.withoutState(block).getId())
                && BlockMotion.buildingShape(block), id + " joins as " + expected + " · got " + state + " · " + block.getId() + " ruled " + result);
    }
}
