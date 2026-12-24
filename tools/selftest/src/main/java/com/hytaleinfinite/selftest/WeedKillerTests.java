package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.equipment.FieldTools;
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Live secondary presses. A permission listener must see the true player at each occupied cell. */
record WeedKillerTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar,
                       short slot, Vector3i face) {
    private static final String TALL = "Plant_Flower_Tall_Blue", RED = "Plant_Flower_Common_Red";
    private static final String CACTUS = "Plant_Cactus_Flower", PETALS = "Plant_Petals_Red";
    private static final String DIRT = "Soil_Dirt", STONE = "Rock_Stone";
    private static final Set<String> DOUBLE_FLOWERS = Set.of("Plant_Flower_Bushy_Blue", "Plant_Flower_Bushy_Cyan",
        "Plant_Flower_Bushy_Grey", "Plant_Flower_Common_Pink", "Plant_Flower_Hemlock", TALL, "Plant_Flower_Tall_Cyan2");
    private record Plant(Vector3i at, String id, long[] cells) {}

    private Vector3i at(int dx, int dy, int dz) { return new Vector3i(face).add(dx, dy, dz); }
    private static Vector3i above(Vector3i p) { return new Vector3i(p).add(0, 1, 0); }
    private static Vector3i below(Vector3i p) { return new Vector3i(p).sub(0, 1, 0); }
    private static long pack(Vector3i p) { return BlockPos.pack(p.x, p.y, p.z); }

    private void put(Vector3i at, String id) { test.place(at.x, at.y, at.z, id, Direction.UP); }
    private boolean is(Vector3i p, String id) {
        var type = Blocks.type(world, p.x, p.y, p.z);
        return type != null && id.equals(type.getId());
    }

    private Plant plant(Vector3i at, String id) {
        put(below(at), DIRT);
        put(at, id);
        return new Plant(at, id, Blocks.spaces(world, at.x, at.y, at.z));
    }

    private void clean(Plant plant) {
        put(plant.at, "air");
        put(below(plant.at), "air");
    }

    private boolean clear(Plant plant) {
        for (long cell : plant.cells) {
            int x = BlockPos.x(cell), y = BlockPos.y(cell), z = BlockPos.z(cell);
            if (Blocks.type(world, x, y, z) != BlockType.EMPTY || Blocks.origin(world, x, y, z) != cell) return false;
        }
        return is(below(plant.at), DIRT);
    }

    private boolean intact(Plant plant) {
        for (long cell : plant.cells) {
            int x = BlockPos.x(cell), y = BlockPos.y(cell), z = BlockPos.z(cell);
            if (!is(new Vector3i(x, y, z), plant.id) || Blocks.origin(world, x, y, z) != pack(plant.at)) return false;
        }
        return is(below(plant.at), DIRT);
    }

    private boolean press() { return FieldTools.activate(world, player.ref(), InteractionType.Secondary); }

    private MachinePermissions.Registration observe(Set<Long> seen) {
        return MachinePermissions.register(c -> {
            if (c.world() == world && c.kind() == MachinePermissions.Kind.BREAK && FieldTools.WEED.equals(c.action())
                    && player.ref().getUuid().equals(c.builder()) && FieldTools.WEED.equals(c.hand().getItemId())) {
                seen.add(BlockPos.pack(c.x(), c.y(), c.z()));
            }
            return Decision.PASS;
        });
    }

    private void dose(String label, Runnable after) {
        var stock = new ItemStack(FieldTools.WEED, 3);
        var hand = bar.getInventory();
        hand.setItemStackForSlot(slot, stock, false);
        test.expect(press() && !press() && stock.withQuantity(2).equals(hand.getItemStack(slot)),
            "Weed Killer accepts one secondary press and charges one dose for " + label);
        test.later(Math.max(20, world.getTps()), () -> {
            test.expect(stock.withQuantity(2).equals(hand.getItemStack(slot)) && is(face, STONE),
                "Weed Killer preserves the aim block and remaining doses after " + label);
            after.run();
        });
    }

    void run(Runnable done) {
        put(face, STONE);
        List<Plant> row = new ArrayList<>();
        for (String id : List.of(RED, TALL, CACTUS, "Plant_Flower_Tall_Cyan2", "Plant_Flower_Hemlock",
                "Plant_Flower_Tall_Yellow", "Plant_Fern_Tall")) row.add(plant(at(row.size() - 3, 0, 2), id));
        row.add(plant(at(-2, 0, 0), "Plant_Grass_Lush"));
        row.add(plant(at(-1, 0, -2), "Plant_Fern"));
        row.add(plant(at(1, 0, -2), PETALS));
        var seen = new HashSet<Long>();
        var policy = observe(seen);
        test.expect(row.stream().allMatch(this::intact) && row.stream().filter(p -> p.cells.length == 2).count() == 3,
            "Weed Killer plot starts with three complete two-cell flowers and seven single plants");
        var low = new Vector3d(face).add(-4, -2, -3);
        var high = new Vector3d(face).add(5, 4, 4);
        var loose = new HashSet<>(DroppedItems.within(world, low, high));
        dose("mixed wild flowers", () -> {
            policy.close();
            test.expect(loose.containsAll(DroppedItems.within(world, low, high)),
                "Weed Killer produces no loose plant drops");
            for (var p : row) {
                test.expect(clear(p) && Arrays.stream(p.cells).allMatch(seen::contains),
                    "Weed Killer checks and clears every cell of " + p.id + " with soil intact");
                clean(p);
            }
            // Enumerate the native land flowers independently of the tool's tags and selection rules.
            var flowers = BlockType.getAssetMap().getAssetMap().keySet().stream()
                .filter(id -> id.equals(CACTUS) || id.startsWith("Plant_Petals_")
                    || id.startsWith("Plant_Flower_") && !id.startsWith("Plant_Flower_Water_"))
                .sorted().toList();
            test.expect(flowers.size() >= 74 && flowers.contains(CACTUS) && flowers.containsAll(DOUBLE_FLOWERS)
                    && flowers.stream().filter(id -> id.startsWith("Plant_Petals_")).count() >= 13,
                "Weed Killer garden covers at least 74 land flowers and petals including all seven double flowers");
            flowerBed(flowers, 0, done);
        });
    }

    private void flowerBed(List<String> flowers, int first, Runnable done) {
        if (first == flowers.size()) {
            chain(done);
            return;
        }
        var bed = new ArrayList<Plant>();
        for (int i = 0; i < 10 && i + first < flowers.size(); i++) {
            bed.add(plant(at(i % 5 - 2, 0, 2 + i / 5), flowers.get(first + i)));
        }
        var grass = plant(at(-2, 0, 0), "Plant_Grass_Lush");
        String label = "flower bed " + (1 + first / 10);
        test.later(6, () -> {
            test.expect(intact(grass) && bed.stream().allMatch(p -> intact(p)
                    && p.cells.length == (DOUBLE_FLOWERS.contains(p.id) ? 2 : 1)),
                "Weed Killer starts with complete plants and grass in " + label);
            var seen = new HashSet<Long>();
            var policy = observe(seen);
            dose(label, () -> {
                policy.close();
                test.expect(clear(grass), "Weed Killer clears the grass control in " + label);
                clean(grass);
                for (var p : bed) {
                    test.expect(clear(p) && Arrays.stream(p.cells).allMatch(seen::contains),
                        "Weed Killer flower bed checks and clears every cell above intact soil for " + p.id);
                    clean(p);
                }
                flowerBed(flowers, first + bed.size(), done);
            });
        });
    }

    private void chain(Runnable done) {
        // Each next flower depends on the one before it. No grass can bridge a missing hop.
        var chain = List.of(plant(at(-3, 0, -3), TALL), plant(at(-6, 0, -6), CACTUS),
            plant(at(-9, 0, -9), "Plant_Flower_Bushy_Blue"), plant(at(-10, 0, -9), PETALS));
        var edge = plant(at(-11, 0, -9), RED);
        var gap = plant(at(4, 0, 0), RED);
        var high = plant(at(1, 2, 3), RED);
        dose("a flower-only chain", () -> {
            test.expect(chain.stream().allMatch(this::clear) && intact(edge),
                "Weed Killer spreads through tall and cactus flowers to distance 19 and stops at 20");
            test.expect(intact(gap) && intact(high), "Weed Killer cannot cross a four-block gap or climb two cells in one hop");
            chain.forEach(this::clean);
            clean(edge);
            clean(gap);
            clean(high);
            wildCover(done);
        });
    }

    private void wildCover(Runnable done) {
        // Only the top of this flower falls inside the one-cell vertical hop.
        var low = plant(at(-2, -2, 2), TALL);
        var watch = BreakGuard.observe(world, low.at, () -> {});
        var wall = at(-3, 0, -3);
        put(wall, STONE);
        var cover = List.of(plant(at(-3, 0, -2), "Plant_Vine"), plant(at(-1, 0, -2), "Plant_Moss_Cave_Green_Dark"),
            plant(at(1, 0, -2), "Plant_Bramble_Winter"), plant(at(3, 0, -2), "Plant_Bush_Dead"),
            plant(at(2, 0, 0), "Plant_Leaves_Autumn_Floor"));
        // The native carpet shares both Type=Plant and Family=Moss with genuine ground cover.
        for (int dx = 1; dx <= 2; dx++) for (int dz = 2; dz <= 3; dz++) put(at(dx, -1, dz), DIRT);
        var rug = at(1, 0, 2);
        String carpet = "Furniture_Royal_Magic_Carpet";
        put(rug, carpet);
        var furniture = new Plant(rug, carpet, Blocks.spaces(world, rug.x, rug.y, rug.z));
        dose("soft growth beside furniture", () -> {
            watch.close();
            test.expect(player.ref().getUuid().equals(watch.actor()) && clear(low),
                "Weed Killer follows a tip to its root and clears the complete lower flower");
            test.expect(cover.stream().allMatch(this::clear) && is(wall, STONE),
                "Weed Killer clears vines, cave moss, thorns, dry bushes and leaf litter without removing their supports");
            test.expect(furniture.cells.length == 4 && intact(furniture),
                "Weed Killer leaves furniture intact even when tagged as moss");
            put(rug, "air");
            for (int dx = 1; dx <= 2; dx++) for (int dz = 2; dz <= 3; dz++) put(at(dx, -1, dz), "air");
            cover.forEach(this::clean);
            clean(low);
            put(wall, "air");
            attachedPlants(done);
        });
    }

    private boolean glue(Plant plant) {
        return Bonds.join(world, pack(plant.at), pack(below(plant.at))) == 1;
    }

    private boolean attached(Plant plant) {
        return intact(plant) && Bonds.linked(world, pack(plant.at), pack(below(plant.at)));
    }

    private void attachedPlants(Runnable done) {
        var row = List.of(plant(at(-3, 0, -3), "Plant_Flower_Tall_Red"), plant(at(-1, 0, -3), "Plant_Fern_Giant"),
            plant(at(1, 0, -3), "Plant_Moss_Rug_Green"), plant(at(3, 0, -3), "Plant_Vine_Rug"));
        var late = plant(at(1, 0, 2), "Plant_Fern_Giant");
        var beyond = plant(at(-6, 0, -3), RED);
        var control = plant(at(-1, 0, 2), PETALS);
        test.expect(row.stream().filter(this::glue).count() == row.size() && row.stream().allMatch(this::attached),
            "Weed Killer plot starts with four plants glued to their supports");
        var guard = BreakGuard.observe(world, late.at, () -> glue(late));
        dose("an attached garden", () -> {
            guard.close();
            test.expect(row.stream().allMatch(this::attached) && intact(beyond) && clear(control),
                "Weed Killer cannot cut or spread through glued plants but clears nearby petals");
            test.expect(player.ref().getUuid().equals(guard.actor()) && attached(late),
                "Weed Killer rechecks a new bond made during the break event");
            var fixtures = new ArrayList<>(row);
            fixtures.add(late);
            test.expect(fixtures.stream().filter(p -> Bonds.release(world, pack(p.at)) == 1).count() == fixtures.size(),
                "Weed Killer preserves every glue face for normal release");
            dose("a released garden", () -> {
                test.expect(fixtures.stream().allMatch(this::clear) && clear(beyond),
                    "Weed Killer clears the same plants after release and reaches the flower beyond them");
                fixtures.forEach(this::clean);
                clean(control);
                clean(beyond);
                protection(done);
            });
        });
    }

    private void protection(Runnable done) {
        var nativeVeto = plant(at(-3, 0, -2), TALL);
        var policyVeto = plant(at(3, 0, 2), TALL);
        var beyond = plant(at(-6, 0, -2), RED);
        var control = plant(at(0, 0, -2), "Plant_Grass_Winter_Tall");
        var guard = BreakGuard.protect(world, above(nativeVeto.at));
        int[] calls = {0};
        var policy = MachinePermissions.register(c -> {
            if (c.world() == world && FieldTools.WEED.equals(c.action()) && above(policyVeto.at).equals(c.x(), c.y(), c.z())) {
                calls[0]++;
                return Decision.DENY;
            }
            return Decision.PASS;
        });
        dose("two protected tips", () -> {
            guard.close();
            policy.close();
            test.expect(guard.denied() == 1 && player.ref().getUuid().equals(guard.actor()) && intact(nativeVeto)
                    && intact(beyond), "Weed Killer respects a native upper-cell veto once and cannot spread through it");
            test.expect(calls[0] == 1 && intact(policyVeto) && clear(control),
                "Weed Killer respects an upper-cell claim yet continues on an unrelated tall grass");
            List.of(nativeVeto, policyVeto, beyond, control).forEach(this::clean);
            changed(done);
        });
    }

    private void changed(Runnable done) {
        var p = plant(at(-3, 0, 2), TALL);
        var tip = above(p.at);
        var guard = BreakGuard.observe(world, p.at, () -> Blocks.placeOver(world, tip.x, tip.y, tip.z, RED, Direction.UP));
        dose("a changed upper cell", () -> {
            guard.close();
            test.expect(player.ref().getUuid().equals(guard.actor()) && is(p.at, TALL) && is(tip, RED)
                    && Blocks.origin(world, tip.x, tip.y, tip.z) == pack(tip),
                "Weed Killer leaves a listener's replacement and never retries the tip as a new flower");
            put(tip, "air");
            clean(p);
            var late = plant(at(-3, 0, 2), TALL);
            boolean[] denied = {false};
            var revoke = BreakGuard.observe(world, tip, () -> denied[0] = true);
            var policy = MachinePermissions.register(c -> denied[0] && c.world() == world && FieldTools.WEED.equals(c.action())
                && late.at.equals(c.x(), c.y(), c.z()) ? Decision.DENY : Decision.PASS);
            dose("a revoked root claim", () -> {
                revoke.close();
                policy.close();
                test.expect(denied[0] && intact(late), "Weed Killer rechecks the root claim after the last tip listener");
                clean(late);
                protectedGarden(done);
            });
        });
    }

    private void protectedGarden(Runnable done) {
        var owned = plant(at(-3, 0, -3), TALL);
        var tip = above(owned.at);
        var section = Blocks.sectionRef(world, tip.x, tip.y, tip.z);
        var data = section.getStore().ensureAndGetComponent(section, BlockComponentSection.getComponentType());
        int index = ChunkUtil.indexBlock(tip.x, tip.y, tip.z);
        var holder = ChunkStore.REGISTRY.newHolder();
        var stamp = new PlacedByInteractionComponent(new UUID(0, 786));
        holder.addComponent(PlacedByInteractionComponent.getComponentType(), stamp);
        data.addBlockHolder(index, holder);
        var decorated = plant(at(-1, 0, -3), RED);
        var d = decorated.at;
        BlockPhysics.markDeco(world.getChunkStore().getStore(), Blocks.sectionRef(world, d.x, d.y, d.z), d.x, d.y, d.z);
        var fixture = plant(at(2, 0, -3), "Plant_Flower_Tall_Red");
        put(above(fixture.at), "Furniture_Crude_Chest_Small");
        var trunk = plant(at(2, 0, 1), "Plant_Fern_Trunk");
        var crop = at(3, 0, 2);
        put(below(crop), "Soil_Dirt_Tilled");
        put(crop, "Plant_Crop_Pumpkin_Block");
        var grown = at(0, 0, -2);
        put(below(grown), "Soil_Dirt_Tilled");
        put(grown, "Plant_Flower_Tall_Yellow");
        var wet = plant(at(-3, 0, 1), TALL);
        var water = above(wet.at);
        test.expect(Fluids.set(world, water.x, water.y, water.z, "Water_Source", 9),
            "Weed Killer test floods just the upper flower cell");
        var control = plant(at(1, 0, 2), "Plant_Reeds_Arid");
        dose("a protected garden", () -> {
            test.expect(intact(owned) && data.getBlockHolder(index) == holder,
                "Weed Killer leaves a dormant owner component on the upper cell untouched");
            if (data.getBlockHolder(index) == holder) data.removeBlockHolder(index);
            test.expect(intact(decorated) && intact(trunk), "Weed Killer skips a marked decoration and a wooden fern trunk");
            test.expect(intact(fixture) && is(above(fixture.at), "Furniture_Crude_Chest_Small"),
                "Weed Killer never withdraws the support beneath a storage block");
            test.expect(is(crop, "Plant_Crop_Pumpkin_Block") && is(below(crop), "Soil_Dirt_Tilled") && clear(control),
                "Weed Killer clears dry reeds beside a crop without changing the crop or tilled soil");
            test.expect(is(grown, "Plant_Flower_Tall_Yellow") && is(below(grown), "Soil_Dirt_Tilled"),
                "Weed Killer protects a mature flower on a cultivated bed after its farming component is gone");
            test.expect(intact(wet) && Fluids.isWater(Fluids.fluid(world, water.x, water.y, water.z)),
                "Weed Killer preserves a whole wet flower and its water source");
            Fluids.set(world, water.x, water.y, water.z, null, 0);
            put(above(fixture.at), "air");
            put(crop, "air");
            put(below(crop), "air");
            put(grown, "air");
            put(below(grown), "air");
            List.of(owned, decorated, fixture, trunk, wet, control).forEach(this::clean);
            put(face, "air");
            done.run();
        });
    }
}
