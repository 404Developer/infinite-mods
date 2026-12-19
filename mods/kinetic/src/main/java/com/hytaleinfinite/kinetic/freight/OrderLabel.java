package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;

/** A label identifies a shipment, never a claim on extra stock. Only real parcels are joined. */
public final class OrderLabel {
    private static final String KEY = "KineticOrderLabel";
    static final int CAPACITY = 64;
    private static final BuilderCodec<OrderLabel> CODEC = BuilderCodec.builder(OrderLabel.class, OrderLabel::new)
        .append(new KeyedCodec<>("Order", Codec.UUID_STRING), (l, v) -> l.id = v, l -> l.id)
        .documentation("Shared by every supplier of this one order.").add()
        .append(new KeyedCodec<>("Part", Codec.INTEGER), (l, v) -> l.part = v, l -> l.part)
        .documentation("One-based number within the shipment.").add()
        .append(new KeyedCodec<>("Total", Codec.INTEGER), (l, v) -> l.total = v, l -> l.total)
        .documentation("Number of distinct parcels to reunite.").add()
        .append(new KeyedCodec<>("Product", Codec.STRING), (l, v) -> l.product = v, l -> l.product)
        .documentation("Requested crafting wall output, empty for general deliveries.").add()
        .append(new KeyedCodec<>("Grid", new ArrayCodec<>(Codec.STRING, n -> {
            if (n != 0 && n != 9) throw new IllegalArgumentException("Invalid crafting grid");
            return new String[n];
        })), (l, v) -> l.pattern = List.of(v), l -> l.pattern.isEmpty() ? null : l.pattern.toArray(String[]::new))
        .documentation("Optional row-major three by three ingredient layout.").add()
        .build();

    private UUID id;
    private int part;
    private int total;
    private String product = "";
    private List<String> pattern = List.of();

    private OrderLabel() {}

    OrderLabel(UUID id, int part, int total, String product, List<String> pattern) {
        this.pattern = List.copyOf(pattern);
        this.product = product;
        this.id = id;
        this.part = part;
        this.total = total;
    }

    public UUID id() { return id; }
    public int part() { return part; }
    public int total() { return total; }
    String product() { return product; }
    public List<String> pattern() { return pattern; }

    String description(int progress) {
        return "Order " + id.toString().substring(0, 6) + " · " + progress + " / " + total;
    }

    @Nullable
    public static OrderLabel read(ItemStack box) {
        if (!Parcel.box(box)) return null;
        try {
            OrderLabel label = box.getFromMetadataOrNull(KEY, CODEC);
            return label != null && label.id != null && label.part > 0 && label.part <= label.total
                && label.total <= CAPACITY ? label : null;
        } catch (RuntimeException damaged) {
            return null;
        }
    }

    @Nullable
    ItemStack attach(ItemStack box) {
        try {
            ItemStack marked = box.withMetadata(KEY, CODEC, this);
            OrderLabel copy = read(marked);
            return copy != null && id.equals(copy.id) && part == copy.part && total == copy.total && product.equals(copy.product)
                && pattern.equals(copy.pattern) ? marked : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    /** Reserve enough empty positions to finish every group, even with interleaved mail. */
    boolean accepts(List<ItemStack> waiting, ItemStack box) {
        int reserved = total;
        var counted = new HashSet<UUID>();
        counted.add(id);
        StockTicket ticket = StockTicket.read(box);
        for (ItemStack other : waiting) {
            OrderLabel old = read(other);
            if (old == null) return false;
            if (counted.add(old.id)) reserved += old.total;
            if (!id.equals(old.id)) continue;
            if (old.total != total || !old.product.equals(product) || !old.pattern.equals(pattern)
                || old.part == part || !AddressPattern.same(Parcel.destination(other), Parcel.destination(box))
                || !StockTicket.same(ticket, StockTicket.read(other))) return false;
        }
        return reserved <= CAPACITY;
    }

    /** On success the existing fragments have been replaced by exactly one complete parcel. */
    @Nullable
    ItemStack reunite(List<ItemStack> waiting) {
        ItemStack[] boxes = new ItemStack[total];
        for (ItemStack box : waiting) {
            OrderLabel label = read(box);
            if (label == null || !id.equals(label.id)) continue;
            if (label.total != total || !label.product.equals(product) || !label.pattern.equals(pattern)
                || boxes[label.part - 1] != null) return null;
            boxes[label.part - 1] = box;
        }
        var contents = new ArrayList<ItemStack>();
        for (ItemStack box : boxes) {
            if (box == null) return null;
            List<ItemStack> inside = Parcel.contents(box);
            if (inside.isEmpty()) return null;
            for (ItemStack stack : inside) {
                Parcel.combine(contents, stack);
                if (contents.size() > Parcel.SLOTS) return null;
            }
        }
        ItemStack joined = Parcel.seal(contents, Parcel.destination(boxes[0]));
        StockTicket ticket = StockTicket.read(boxes[0]);
        if (joined != null && ticket != null) joined = ticket.attach(joined);
        if (joined != null) joined = new OrderLabel(id, 1, 1, product, pattern).attach(joined);
        if (joined != null) {
            for (ItemStack box : boxes) waiting.remove(box);
        }
        return joined;
    }
}
