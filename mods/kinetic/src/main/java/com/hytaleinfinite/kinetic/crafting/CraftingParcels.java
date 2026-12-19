package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A delivery fills one arrow-connected crafting wall. Never distribute paid stock by item ID alone. */
public final class CraftingParcels {
    private CraftingParcels() {}

    public record Recipe(List<ItemStack> ingredients, int count) {}

    /** Resource groups such as wood require a shopping list choosing the actual material. */
    @Nullable
    public static Recipe recipe(String product) {
        recipes: for (var job : WallCrafts.recipes()) {
            var output = job.getOutputs()[0];
            if (!product.equals(output.getItemId()) || MachineRecipes.chance(output) < 1) continue;
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (var cost : job.getInput()) {
                String id = cost.getItemId();
                if (id == null || Item.getAssetMap().getAsset(id) == null) continue recipes;
                counts.merge(id, cost.getQuantity(), Integer::sum);
            }
            if (counts.size() > 9) continue;
            var lines = new ArrayList<ItemStack>();
            for (var cost : counts.entrySet()) {
                int limit = Item.getAssetMap().getAsset(cost.getKey()).getMaxStack();
                if (limit < 1) continue recipes;
                for (int left = cost.getValue(); left > 0; left -= limit) {
                    if (lines.size() == 9) continue recipes;
                    lines.add(new ItemStack(cost.getKey(), Math.min(left, limit)));
                }
            }
            return new Recipe(List.copyOf(lines), output.getQuantity());
        }
        return null;
    }

    /**
     * Follow outgoing and incoming arrows from the contacted face, without borrowing from
     * a neighbouring wall. One outlet in a connected graph of single arrows excludes a loop.
     */
    public static boolean load(World world, long origin, List<ItemStack> goods, String product, boolean simulate) {
        return load(world, origin, goods, product, List.of(), simulate);
    }

    public static boolean load(World world, long origin, List<ItemStack> goods, String product,
                               List<String> grid, boolean simulate) {
        // A stamped order must still match a real recipe. The wall may use an equivalent mirrored layout.
        if (!grid.isEmpty() && !grid.equals(CraftingGrid.pattern(product, goods))) return false;
        var originBlock = MechanicalCrafter.at(world, x(origin), y(origin), z(origin));
        if (originBlock == null || goods.isEmpty()) return false;
        Direction front = MechanicalCrafters.front(world, x(origin), y(origin), z(origin));
        Direction right = MechanicalCrafter.Arrow.RIGHT.direction(front);
        Map<Long, MechanicalCrafter> wall = new HashMap<>();
        var queue = new ArrayDeque<Long>();
        queue.add(origin);
        wall.put(origin, originBlock);
        int left = 0, top = 0, edge = 0, bottom = 0, outlets = 0;
        long outlet = origin;
        while (!queue.isEmpty()) {
            long pos = queue.remove();
            var face = wall.get(pos);
            if (face.item() != null || face.busy || face.finished() || face.order != 0) return false;
            int col = (x(pos) - x(origin)) * right.dx + (z(pos) - z(origin)) * right.dz;
            int row = y(origin) - y(pos);
            left = Math.min(left, col);
            top = Math.min(top, row);
            edge = Math.max(edge, col);
            bottom = Math.max(bottom, row);
            if (edge - left >= 9 || bottom - top >= 9) return false;
            for (Direction side : Direction.ALL) {
                if (side == front || side == front.opposite()) continue;
                long next = offset(pos, side);
                if (wall.containsKey(next)) continue;
                int nx = x(next), ny = y(next), nz = z(next);
                if (Blocks.sectionRef(world, nx, ny, nz) == null) return false;
                var neighbor = MechanicalCrafter.at(world, nx, ny, nz);
                boolean points = face.arrow().direction(front) == side;
                if (neighbor == null || MechanicalCrafters.front(world, nx, ny, nz) != front) {
                    if (points) {
                        outlet = pos;
                        outlets++;
                    }
                } else if (points || neighbor.arrow().direction(front) == side.opposite()) {
                    wall.put(next, neighbor);
                    queue.add(next);
                }
            }
        }
        if (outlets != 1) return false;
        var end = wall.get(outlet);
        if (!end.product.isEmpty()) {
            if (!product.isEmpty() && !end.product.equals(product)) return false;
            product = end.product;
        }
        long supplied = 0;
        for (var stack : goods) {
            if (ItemStack.isEmpty(stack)) return false;
            supplied += stack.getQuantity();
        }
        if (supplied > 81) return bulk(world, outlet, end, wall, goods, product, simulate);
        if (supplied > wall.size()) return false;
        int total = (int) supplied;
        int width = edge - left + 1;
        var positions = new long[width * (bottom - top + 1)];
        var open = new boolean[positions.length];
        for (int i = 0; i < positions.length; i++) {
            int column = left + i % width;
            positions[i] = offset(origin, right.dx * column, -top - i / width, right.dz * column);
            var face = wall.get(positions[i]);
            open[i] = face != null && !face.covered();
        }
        var units = new ArrayList<ItemStack>(total);
        for (var item : goods) for (int i = 0; i < item.getQuantity(); i++) units.add(item.withQuantity(1));
        var delivery = WallCrafts.arrange(units, product, width, open, new WallAccess(world, outlet, end));
        if (delivery == null) return false;
        if (simulate) return true;
        for (int i = 0; i < delivery.length; i++) {
            if (delivery[i] == null) continue;
            long p = positions[i];
            wall.get(p).insert(delivery[i], false);
            BlockEntities.markChanged(world, x(p), y(p), z(p));
        }
        request(world, outlet, end, product);
        return true;
    }

    private static boolean bulk(World world, long outlet, MechanicalCrafter end, Map<Long, MechanicalCrafter> wall,
                                List<ItemStack> goods, String product, boolean simulate) {
        var available = wall.entrySet().stream().filter(e -> !e.getValue().covered())
            .map(Map.Entry::getKey).sorted().toList();
        var stock = new LinkedHashMap<ItemStack, Integer>();
        for (var stack : goods) {
            var sample = stack.withQuantity(1);
            int previous = stock.getOrDefault(sample, 0);
            if (stack.getQuantity() > MechanicalCrafter.MAX_UNITS - previous) return false;
            stock.put(sample, previous + stack.getQuantity());
        }
        if (stock.size() > available.size()) return false;
        String result = WallCrafts.bulkProduct(stock, product, new WallAccess(world, outlet, end));
        if (result == null) return false;
        if (simulate) return true;
        int i = 0;
        for (var line : stock.entrySet()) {
            long pos = available.get(i++);
            wall.get(pos).loadIngredient(line.getKey(), line.getValue());
            BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        }
        request(world, outlet, end, result);
        return true;
    }

    private static void request(World world, long outlet, MechanicalCrafter end, String product) {
        end.shipment = product;
        end.pulse = true;
        BlockEntities.markChanged(world, x(outlet), y(outlet), z(outlet));
    }
}
