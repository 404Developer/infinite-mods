package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.kinetic.crafting.CraftingParcels;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** An ingredient is drawn through the marked gauge's live network, never through a cached owner or key. */
public final class GaugeRoute {
    static final int RANGE = 16;
    static final BuilderCodec<GaugeRoute> CODEC = BuilderCodec.builder(GaugeRoute.class, GaugeRoute::new)
        .append(new KeyedCodec<>("Block", Codec.LONG), (r, v) -> r.block = v, r -> r.block)
        .documentation("Supporting gauge position.").add()
        .append(new KeyedCodec<>("Panel", Codec.UUID_STRING), (r, v) -> r.id = v, r -> r.id)
        .documentation("Identity of the supplier panel, independent of which corner it occupies.").add()
        .append(new KeyedCodec<>("Ingredient", ItemStack.CODEC), (r, v) -> r.item = v, r -> r.item)
        .documentation("Exact ingredient variant. The recipe list controls quantity.").add()
        .append(new KeyedCodec<>("Style", Codec.INTEGER), (r, v) -> r.style = Math.clamp(v, 0, 2), r -> r.style)
        .documentation("Straight, across first or up first.").add()
        .build();

    private long block;
    private UUID id;
    private ItemStack item;
    private int style;

    private GaugeRoute() {}

    private GaugeRoute(long block, UUID id, ItemStack item, int style) {
        this.block = block;
        this.id = id;
        this.item = item;
        this.style = style;
    }

    public long block() { return block; }
    public int style() { return style; }
    public ItemStack item() { return item; }

    boolean valid() { return id != null && !ItemStack.isEmpty(item); }
    GaugeRoute copy() { return new GaugeRoute(block, id, item, style); }

    record Mark(long block, UUID id, long expires) {}

    @Nullable
    private static StockMarket find(World world, long pos, UUID id) {
        if (!FreightSystem.loaded(world, pos)) return null;
        var plate = StockMarket.at(world, x(pos), y(pos), z(pos));
        if (plate != null && plate.kind() == StockMarket.GAUGE) {
            for (int i = 0; i < plate.panelCount(); i++) {
                if (id.equals(plate.panel(i).panelId)) return plate.panel(i);
            }
        }
        return null;
    }

    private static boolean together(World world, long a, long b) {
        if (FreightSystem.distanceSquared(a, b) > RANGE * RANGE) return false;
        var face = FreightSystem.front(world, a);
        return face == FreightSystem.front(world, b)
            && face.dx * (x(a) - x(b)) + face.dy * (y(a) - y(b)) + face.dz * (z(a) - z(b)) == 0;
    }

    private static boolean compatible(StockMarket source, StockMarket product) {
        return !source.locked || product.locked && product.owner != null && product.owner.equals(source.owner);
    }

    @Nullable
    public StockMarket source(World world, long pos, StockMarket product) {
        var panel = find(world, block, id);
        if (panel == null || panel == product || !together(world, block, pos) || !compatible(panel, product)
            || panel.sample == null || !StockNetwork.matches(panel.sample, item)) return null;
        return panel;
    }

    static boolean sleeping(World world, long pos, StockMarket product) {
        for (var route : product.routes) {
            if (!FreightSystem.loaded(world, route.block)) return true;
            var source = route.source(world, pos, product);
            if (source != null && StockDirectory.incomplete(world, route.block, source)) return true;
        }
        return false;
    }

    static String use(World world, Map<UUID, Mark> marks, UUID player, long pos, StockMarket panel, boolean remove) {
        long now = world.getTick();
        marks.values().removeIf(mark -> now >= mark.expires);
        if (!panel.editable(player)) return "Owner controls only";
        Mark mark = marks.remove(player);
        if (mark == null) {
            if (panel.sample == null) return "Set a product on the ingredient gauge";
            if (panel.panelId == null) {
                panel.panelId = UUID.randomUUID();
                FreightSystem.changed(world, pos);
            }
            marks.put(player, new Mark(pos, panel.panelId, now + 180L * world.getTps()));
            return "Marked " + Format.items(panel.sample) + " · Use on a Recipe gauge";
        }
        if (pos == mark.block && mark.id.equals(panel.panelId)) return "Gauge mark cleared";
        if (!panel.ordersRecipes() || panel.sample == null) return "Select Recipe and a product first";
        for (var route : panel.routes) {
            if (route.block != mark.block || !route.id.equals(mark.id)) continue;
            if (remove) {
                if (panel.pending != 0) return "Awaiting delivery";
                panel.routes.remove(route);
                panel.retry = 0;
                FreightSystem.changed(world, pos);
                return "Disconnected · Ingredient uses this gauge's network";
            }
            route.style = (route.style + 1) % 3;
            FreightSystem.changed(world, pos);
            return switch (route.style) {
                case 1 -> "Arrow · Across first";
                case 2 -> "Arrow · Up first";
                default -> "Arrow · Straight";
            };
        }
        if (remove) return "Not connected";
        if (panel.pending != 0) return "Awaiting delivery";
        var source = find(world, mark.block, mark.id);
        if (source == null || source.sample == null) return "Ingredient gauge unavailable";
        if (!together(world, mark.block, pos)) return "Use the same surface within 16 blocks";
        if (!source.editable(player) || !compatible(source, panel)) return "Private inputs need the same private owner";
        var ingredient = source.sample;
        if (StockNetwork.matches(ingredient, panel.sample)) return "Product in ingredient list";
        if (panel.lines.isEmpty()) {
            var recipe = CraftingParcels.recipe(panel.sample.getItemId());
            if (recipe != null && recipe.ingredients().stream().anyMatch(s -> StockNetwork.matches(s, ingredient))) {
                panel.lines.addAll(recipe.ingredients());
                panel.sample = panel.sample.withQuantity(recipe.count());
            }
        }
        if (panel.lines.stream().noneMatch(s -> StockNetwork.matches(s, ingredient))) {
            if (panel.lines.size() >= Parcel.SLOTS) return "List full";
            panel.lines.add(ingredient);
        }
        panel.routes.removeIf(route -> StockNetwork.matches(route.item, ingredient));
        panel.routes.add(new GaugeRoute(mark.block, mark.id, ingredient.withQuantity(1), 0));
        panel.retry = 0;
        if (panel.owner == null) panel.owner = panel.builder == null ? player : panel.builder;
        FreightSystem.changed(world, pos);
        return "Linked " + Format.items(ingredient.withQuantity(1)) + " · Network " + source.networkLabel();
    }
}
