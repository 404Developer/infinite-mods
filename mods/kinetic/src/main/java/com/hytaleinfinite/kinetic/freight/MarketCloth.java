package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.instruments.DisplayInk;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** A low sale counter whose hem is folded away where a matching neighbour continues the cloth. */
public final class MarketCloth {
    public static final String ID = "Kinetic_Market_Cloth";
    private static final ItemDisplays GOODS = new ItemDisplays();
    private static final String WOOL = "Cloth_Block_Wool_";
    private static final int[][] SIDES = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};

    private MarketCloth() {}

    static final String LISTING = "KineticMarketListing";

    static List<ItemStack> drops(StockMarket market) {
        if (market.kind() != StockMarket.TABLE || market.cloth.isEmpty()) return market.contents();
        var drops = new ArrayList<>(market.contents());
        var cloth = new ItemStack(ID);
        if (market.owner != null || !"Red".equals(market.cloth) || market.sample != null || market.price != null
                || !market.lines.isEmpty() || market.shipping()) {
            var listing = new StockMarket();
            market.writeListing(listing);
            cloth = cloth.withMetadata(LISTING, StockMarket.CODEC, listing);
        }
        drops.add(cloth);
        return drops;
    }

    static boolean valid(StockMarket saved) {
        return saved.kind() == StockMarket.TABLE && !saved.cloth.isEmpty() && saved.contents().isEmpty()
            && ShoppingListUse.valid(saved.lines)
            && (saved.price == null || ShoppingListUse.validPrice(saved.price))
            && (saved.sample == null || ShoppingListUse.valid(List.of(saved.sample)))
            && (!saved.bundle || !saved.lines.isEmpty() && saved.lines.getFirst().equals(saved.sample))
            && (!saved.shipping() || saved.locked && saved.owner != null);
    }

    static String finish(String colour) {
        return switch (colour) {
            case "Iron", "Bronze", "Copper" -> colour;
            default -> DisplayInk.clean(colour);
        };
    }

    static String swatch(@Nullable ItemStack item) {
        if (ItemStack.isEmpty(item)) return "";
        String id = item.getItemId();
        return switch (id) {
            case "Kinetic_Plate_Iron" -> "Iron";
            case "Kinetic_Plate_Bronze" -> "Bronze";
            case "Kinetic_Plate_Copper" -> "Copper";
            default -> id.startsWith(WOOL) ? DisplayInk.clean(id.substring(WOOL.length())) : "";
        };
    }

    static String state(World world, long pos, String finish) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var pose = Blocks.rotation(world, x, y, z);
        int joins = 0;
        for (int i = 0; i < SIDES.length; i++) {
            var step = Blocks.rotate(pose, SIDES[i][0], 0, SIDES[i][1]);
            var next = StockMarket.at(world, x + step.x, y, z + step.z);
            if (next != null && finish.equals(next.cloth)) joins |= 1 << i;
        }
        return joins == 0 && finish.equals("Red") ? Blocks.DEFAULT_STATE : "Cloth" + finish.replace("_", "") + "Join" + joins;
    }

    static void show(World world, long pos, StockMarket market) {
        List<ItemStack> display = market.bundle() || market.sample == null ? market.lines : List.of(market.sample);
        int n = Math.min(4, display.size());
        var items = new ItemDisplays.Shown[n];
        if (n > 0) {
            var face = FreightSystem.front(world, pos);
            float yaw = (float) Math.atan2(-face.dx, -face.dz);
            boolean mat = !market.cloth.isEmpty();
            for (int i = 0; i < n; i++) {
                double side = mat ? (n == 1 || n == 3 && i == 2 ? 0 : (i % 2 == 0 ? -.22 : .22))
                    : .218 * (i - (n - 1) * .5);
                double forward = mat ? (n < 3 ? 0 : i < 2 ? -.21 : .21) : .375;
                var at = new Vector3d(BlockPos.x(pos) + .5 + forward * face.dx + side * face.dz,
                    BlockPos.y(pos) + (mat ? .067 : .39), BlockPos.z(pos) + .5 + forward * face.dz - side * face.dx);
                items[i] = new ItemDisplays.Shown(display.get(i).withQuantity(1), at, yaw, mat ? .69f : .39f);
            }
        }
        GOODS.show(world, pos, items);
    }

    static void finishFrame(World world, long[] positions) {
        GOODS.keep(world, positions);
    }

    public static List<ItemStack> shown(World world, int x, int y, int z) {
        return GOODS.shown(world, x, y, z);
    }
}
