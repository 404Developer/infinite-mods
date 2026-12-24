package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.OreGeneration;
import com.hytaleinfinite.circuitry.mining.Prospector;
import com.hytaleinfinite.circuitry.mining.QuarryGround;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Reuse the fitted drill. Replay the generator's actual ore types, then try independent placed nodes. */
record DrillResourceTests(SelfTest test, World world, int x, int y, int z) {
    private static final String NODE = "Circuitry_Resource_Node_", SEAM = "Circuitry_Seam_";
    static final List<String> METALS = List.of("Copper", "Gold", "Cobalt", "Silver", "Thorium", "Adamantite",
        "Mithril", "Onyxium", "Prisma", "Uranium", "Iron", "Charcoal", "RedCrystal", "BlueCrystal",
        "Emerald", "Diamond");
    private static final Map<String, String> SPECIAL = Map.of("Uranium", "Circuitry_Raw_Uranium",
        "Charcoal", "Ingredient_Charcoal", "RedCrystal", "Ingredient_Crystal_Red",
        "BlueCrystal", "Ingredient_Crystal_Blue", "Emerald", "Rock_Gem_Emerald", "Diamond", "Rock_Gem_Diamond");

    private MiningMachine drill() { return MiningMachines.at(world, x, y + 1, z + 1); }
    private void put(int dx, String id) { test.place(x + dx, y, z, id, Direction.UP); }
    private boolean has(int dx, String id) { return id.equals(Blocks.type(world, x + dx, y, z).getId()); }

    static List<String> naturalRocks(boolean includeCracked) {
        return Item.getAssetMap().getAssetMap().entrySet().stream()
            .filter(entry -> entry.getValue().hasBlockType() && !entry.getValue().isState())
            .map(java.util.Map.Entry::getKey)
            .filter(id -> id.equals("Circuitry_Uranium_Ore") || id.matches("Ore_[A-Za-z]+_[A-Za-z]+(?:_Cracked)?")
                && METALS.contains(id.split("_")[1]) && (includeCracked || !id.endsWith("_Cracked")))
            .sorted().toList();
    }

    int schedule(int start) {
        test.step(start, this::geology);
        test.step(start + 2, this::obstruct);
        int pause = start + 2 + world.getTps();
        test.step(pause, this::checkObstruction);
        int next = pause + 2;
        for (boolean node : List.of(false, true)) for (var metal : METALS) {
            String id = (node ? NODE : SEAM) + metal;
            var asset = Item.getAssetMap().getAsset(id);
            if (!test.expect(asset != null && asset.hasBlockType() && id.equals(asset.getBlockId()),
                    "the drill resource exists as a placeable item " + id)) continue;
            int step = next;
            // Let the one blocked-output retry interval elapse on the first fresh load.
            int read = step + (next == pause + 2 ? world.getTps() / 2 : 2);
            test.step(step, () -> load(id, node));
            test.step(read, () -> burst(metal, id));
            test.step(read + 2, () -> check(metal, id, node));
            next = read + 4;
        }
        // Also exercise all natural ore IDs available to older worlds without any extra nodes.
        var rocks = naturalRocks(false);
        test.expect(rocks.size() >= 28, "all native stone variants and uranium are available · " + rocks.size());
        for (String id : rocks) {
            String metal = id.split("_")[1];
            test.step(next, () -> load(id, false));
            test.step(next + 2, () -> burst(metal, id));
            test.step(next + 4, () -> check(metal, id, false));
            next += 6;
        }
        int retry = world.getTps() / 2;
        test.step(next, () -> load("Ore_Iron_Stone", true));
        test.step(next + retry, () -> {
            test.expect(unworked(), "a loose native ore block is not a renewable node");
            put(-1, "Ore_Iron_Stone");
            put(1, "Ore_Iron_Basalt_Cracked");
        });
        test.step(next + 2 * retry, () -> {
            test.expect(unworked(), "spent cracked rock does not complete a renewable seam");
            put(1, "Ore_Iron_Basalt");
        });
        test.step(next + 3 * retry, () -> burst("Iron", "Ore_Iron_Stone"));
        test.step(next + 3 * retry + 2, () -> {
            check("Iron", "Ore_Iron_Stone", true);
            test.expect(has(-1, "Ore_Iron_Stone") && has(1, "Ore_Iron_Basalt"),
                "three natural iron blocks of mixed rock types form a renewable seam");
        });
        return protectedDeposit(next + 3 * retry + 4, retry);
    }

    private int protectedDeposit(int start, int interval) {
        var contact = new AtomicInteger();
        var policies = new MachinePermissions.Registration[1];
        test.step(start, () -> {
            policies[0] = MachinePermissions.register(c -> {
                if (c.world() == world && c.kind() == MachinePermissions.Kind.USE
                        && c.action().equals(MiningMachines.DRILL) && c.product().equals("Rock_Gem_Diamond")
                        && c.direction() == Direction.DOWN && c.x() == x && c.y() == y && c.z() == z) {
                    contact.incrementAndGet();
                    return MachinePermissions.Decision.DENY;
                }
                return MachinePermissions.Decision.PASS;
            });
            load(NODE + "Diamond", true);
        });
        test.step(start + interval, () -> {
            policies[0].close();
            test.expect(contact.get() > 0 && drill().getAmount() == 19 * 1024
                    && drill().progressShare() == 0 && drill().output().isEmpty() && has(0, NODE + "Diamond"),
                "an unbound drill honors a denied diamond node without spending a step");
            load(SEAM + "RedCrystal", false);
        });
        test.step(start + 2 * interval, () -> {
            burst("RedCrystal", SEAM + "RedCrystal");
            contact.set(0);
            policies[0] = MachinePermissions.register(c -> {
                if (c.world() == world && c.action().equals(MiningMachines.DRILL)
                        && c.x() == x + 1 && c.y() == y && c.z() == z) {
                    contact.incrementAndGet();
                    return MachinePermissions.Decision.DENY;
                }
                return MachinePermissions.Decision.PASS;
            });
        });
        test.step(start + 3 * interval, () -> {
            policies[0].close();
            test.expect(contact.get() > 0 && drill().getAmount() == 1024 && drill().progressShare() == .95f
                    && drill().output().isEmpty() && has(1, SEAM + "RedCrystal"),
                "a claim on one adjoining seam holds paid drill progress and the final 1,024 E");
        });
        test.step(start + 4 * interval, () -> {
            check("RedCrystal", SEAM + "RedCrystal", false);
            load(NODE + "Emerald", true);
            contact.set(0);
            policies[0] = MachinePermissions.register(c -> {
                if (c.world() == world && c.action().equals(MiningMachines.DRILL)
                        && c.x() == x && c.y() == y && c.z() == z && contact.getAndIncrement() == 0)
                    put(0, "Rock_Stone");
                return MachinePermissions.Decision.PASS;
            });
        });
        test.step(start + 5 * interval, () -> {
            policies[0].close();
            test.expect(contact.get() > 0 && drill().getAmount() == 19 * 1024 && drill().progressShare() == 0
                    && drill().output().isEmpty() && has(0, "Rock_Stone"),
                "a replaced node inside the contact hook gets no drill work or output");
            drill().setEnergy(0);
        });
        return new DrillOwnerTests(test, world, x, y, z).schedule(start + 5 * interval + 1);
    }

    private boolean unworked() {
        return drill().getAmount() == 19 * 1024 && drill().progressShare() == 0
            && drill().output().isEmpty() && has(0, "Ore_Iron_Stone");
    }

    private void geology() {
        var available = new HashSet<String>();
        var outcrops = new HashSet<String>();
        for (int sx = 0; sx < 4096; sx++) {
            var section = new HashMap<Integer, String>();
            for (var cell : OreGeneration.plan(4120, sx, 0, -3, i -> true)) section.put(cell.index(), cell.id());
            for (var id : section.values()) {
                if (id.startsWith(SEAM) && !id.equals(SEAM + "Uranium")
                        && SPECIAL.containsKey(id.substring(SEAM.length())) && outcrops.add(id)) outcrop(sx, id);
            }
            section.forEach((index, id) -> {
                if (id.startsWith(NODE)) available.add(id);
                // Replay exactly the horizontal three-cell section used by load(), including
                // the centre deposit's two same-metal neighbours. Do not count isolated cells.
                int cx = ChunkUtil.xFromIndex(index), cy = ChunkUtil.yFromIndex(index), cz = ChunkUtil.zFromIndex(index);
                if (id.startsWith(SEAM) && cx > 0 && cx < ChunkUtil.SIZE - 1
                        && id.equals(section.get(ChunkUtil.indexBlock(cx - 1, cy, cz)))
                        && id.equals(section.get(ChunkUtil.indexBlock(cx + 1, cy, cz)))) available.add(id);
            });
            if (METALS.stream().allMatch(m -> available.contains(NODE + m) && available.contains(SEAM + m))) break;
        }
        for (var metal : METALS) test.expect(available.contains(NODE + metal) && available.contains(SEAM + metal),
            "deep generation supplies " + metal + " in three-cell seams and reusable nodes");
        var tool = new ItemStack(Prospector.ITEM);
        var choices = new HashSet<String>();
        for (int n = 0; n < METALS.size(); n++) {
            tool = Prospector.cycle(tool);
            choices.add(Prospector.selected(tool));
        }
        test.expect(choices.equals(new HashSet<>(METALS)) && Prospector.selected(Prospector.cycle(tool)).isEmpty(),
            "the Prospector selects all sixteen resources and returns to any deposit");
    }

    private void outcrop(int sx, String id) {
        int stone = BlockType.getAssetMap().getIndex("Rock_Stone");
        var surface = new BlockSection();
        for (int i = 0; i < ChunkUtil.SIZE_BLOCKS; i++)
            if (ChunkUtil.yFromIndex(i) <= 21) surface.set(i, stone, 0, 0);
        var profile = QuarryGround.profile(4120, sx, 1, -3, surface, null, null);
        var marked = profile.deposits().stream().filter(c -> c.id().equals(id)).toList();
        test.expect(marked.size() >= 3 && marked.stream().allMatch(c -> ChunkUtil.yFromIndex(c.index()) == 21
                && surface.get(c.index()) == stone) && profile.deposits().stream().noneMatch(c -> c.id().startsWith(NODE + id.substring(SEAM.length()))),
            "exposed natural stone gives a surface clue above " + id);
        if (marked.size() < 3) return;
        var fluids = new FluidSection();
        fluids.setFluid(marked.get(0).index(), 1, (byte) 1);
        surface.set(marked.get(1).index(), BlockType.getAssetMap().getIndex("Rock_Stone_Cobble"), 0, 0);
        int i = marked.get(2).index();
        fluids.setFluid(ChunkUtil.indexBlock(ChunkUtil.xFromIndex(i), 22, ChunkUtil.zFromIndex(i)), 1, (byte) 1);
        var held = QuarryGround.profile(4120, sx, 1, -3, surface, fluids, null).deposits();
        test.expect(held.stream().noneMatch(c -> c.index() == marked.get(0).index()
                    || c.index() == marked.get(1).index() || c.index() == i),
            "water, dressed stone and a covered face exclude the surface clue for " + id);
    }

    private void obstruct() {
        var rig = drill();
        rig.output().setItemStackForSlot((short) 0, new ItemStack("Rock_Stone"), false);
        rig.setEnergy(8192);
    }

    private void checkObstruction() {
        var rig = drill();
        test.expect(rig.status() == MiningMachine.Status.FULL && rig.progressShare() == 0 && rig.getAmount() == 8192
                && has(0, NODE + "Iron") && new ItemStack("Rock_Stone").equals(rig.output().getItemStack((short) 0)),
            "a blocked output prevents every drill step and preserves the node");
        rig.setEnergy(0);
    }

    private void load(String id, boolean node) {
        var rig = drill();
        rig.output().clear();
        put(-1, node ? "air" : id);
        put(0, id);
        put(1, node ? "air" : id);
        rig.setEnergy(19 * 1024);
    }

    private void burst(String metal, String id) {
        var rig = drill();
        var saved = MiningMachine.CODEC.decode(MiningMachine.CODEC.encode(rig, new ExtraInfo()), new ExtraInfo());
        test.expect(rig.getAmount() == 0 && rig.progressShare() == .95f && saved.progressShare() == .95f
                && saved.target().equals(metal.replace("Crystal", " Crystal"))
                && rig.output().isEmpty() && has(0, id),
            "a 19-step burst on " + id + " saves exactly 19 steps without early ore");
        rig.setEnergy(1024);
    }

    static String product(String metal) { return SPECIAL.getOrDefault(metal, "Ore_" + metal); }

    private void check(String metal, String id, boolean node) {
        var rig = drill();
        var expected = new ItemStack(product(metal));
        if (id.startsWith(NODE) || id.startsWith(SEAM)) {
            var reading = Prospector.nearest(world, x, y + 1, z, metal);
            test.expect(reading != null && reading.x() == x && reading.y() == y && reading.z() == z
                    && metal.equals(reading.metal()) && node == reading.crafted(),
                "the Prospector identifies the exact working deposit " + id);
        }
        test.expect(rig.getAmount() == 0 && rig.progressShare() == 0 && has(0, id)
                && (node || has(-1, id) && has(1, id)) && Containers.stacks(rig.output()).equals(List.of(expected)),
            "20,480 E yields exactly one " + expected.getItemId() + " without depleting " + id);
    }
}
