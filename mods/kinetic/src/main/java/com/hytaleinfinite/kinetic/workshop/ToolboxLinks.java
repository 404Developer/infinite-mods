package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.joml.Vector3i;

/** Player-persistent supply choices. A link can move real stacks only while its original box is present. */
public final class ToolboxLinks implements Component<EntityStore> {
    /** Default radius. Use range() for the configured distance. */
    public static final int RANGE = 10;

    public static int range() { return KineticSettings.current().toolboxRange(); }

    public static boolean inRange(double distanceSquared) {
        int radius = range();
        return distanceSquared >= 0 && distanceSquared <= radius * radius;
    }

    public static final String ID = "KineticToolboxLinks";
    static ComponentType<EntityStore, ToolboxLinks> type;

    private static final class Link {
        static final BuilderCodec<Link> CODEC = BuilderCodec.builder(Link.class, Link::new)
            .append(new KeyedCodec<>("Slot", Codec.INTEGER), (l, v) -> l.slot = v, l -> l.slot)
            .documentation("Zero-based hotbar slot.").add()
            .append(new KeyedCodec<>("World", Codec.UUID_STRING), (l, v) -> l.world = v, l -> l.world)
            .documentation("World containing the box.").add()
            .append(new KeyedCodec<>("Position", Codec.LONG), (l, v) -> l.pos = v, l -> l.pos)
            .documentation("Packed block position.").add()
            .append(new KeyedCodec<>("Box", Codec.UUID_STRING), (l, v) -> l.box = v, l -> l.box)
            .documentation("Identity of the linked toolbox.").add()
            .append(new KeyedCodec<>("Item", ItemStack.CODEC), (l, v) -> l.item = v, l -> l.item)
            .documentation("Exact item and metadata used for matching.").add()
            .build();

        private int slot = -1;
        private UUID world, box;
        private long pos;
        private ItemStack item;
    }

    public static final BuilderCodec<ToolboxLinks> CODEC = BuilderCodec.builder(ToolboxLinks.class, ToolboxLinks::new)
        .append(new KeyedCodec<>("Links", new ArrayCodec<>(Link.CODEC, n -> {
            if (n > 128) throw new IllegalArgumentException("Too many hotbar links");
            return new Link[n];
        })), ToolboxLinks::read, b -> b.links.values().toArray(Link[]::new))
        .documentation("One supply choice per linked hotbar slot.").add()
        .build();

    private final Map<Short, Link> links = new TreeMap<>();
    // Leave bindings in place across a temporary denial. Never persist the retry clock.
    private final Map<Short, Long> retry = new TreeMap<>();

    private void read(Link[] saved) {
        for (var link : saved) {
            if (link == null || link.world == null || link.box == null || link.slot < 0 || link.slot > 127
                    || ItemStack.isEmpty(link.item) || link.item.getQuantity() != 1
                    || link.item.getItemId().startsWith("Kinetic_Toolbox_")) continue;
            links.put((short) link.slot, link);
        }
    }

    public static ComponentType<EntityStore, ToolboxLinks> type() { return type; }
    public int size() { return links.size(); }

    /** The lower nine bits mark links. The upper nine mark matching boxes within refill range. */
    int marks(World world, Ref<EntityStore> ref) {
        if (links.isEmpty()) return 0;
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        int bits = 0;
        for (var link : links.values()) {
            if (link.slot >= 9) continue;
            bits |= 1 << link.slot;
            if (body == null || !link.world.equals(world.getWorldConfig().getUuid())) continue;
            int x = BlockPos.x(link.pos), y = BlockPos.y(link.pos), z = BlockPos.z(link.pos);
            if (!inRange(body.getPosition().distanceSquared(x + .5, y + .5, z + .5))) continue;
            var box = Toolbox.at(world, x, y, z);
            if (box != null && link.box.equals(box.linkId)) bits |= 1 << (link.slot + 9);
        }
        return bits;
    }

    @Override public ToolboxLinks clone() {
        var saved = new ToolboxLinks();
        // Bindings are immutable after they enter the map.
        saved.links.putAll(links);
        return saved;
    }

    void link(World world, Vector3i pos, Toolbox box, short slot, ItemStack item) {
        if (box.linkId == null) {
            box.linkId = UUID.randomUUID();
            BlockEntities.markChanged(world, pos.x, pos.y, pos.z);
        }
        var link = new Link();
        link.slot = slot;
        link.world = world.getWorldConfig().getUuid();
        link.box = box.linkId;
        link.pos = BlockPos.pack(pos.x, pos.y, pos.z);
        link.item = item.withQuantity(1);
        links.put(slot, link);
        retry.remove(slot);
    }

    void unlink(short slot) { links.remove(slot); retry.remove(slot); }

    boolean linked(short slot) { return links.containsKey(slot); }

    boolean supplies(World world, Vector3i pos, Toolbox box, short slot, ItemStack sample) {
        return matches(world, pos, box, slot) && !ItemStack.isEmpty(sample) && Toolbox.same(sample, links.get(slot).item);
    }

    boolean matches(World world, Vector3i pos, Toolbox box, short slot) {
        var link = links.get(slot);
        return link != null && link.box.equals(box.linkId) && link.world.equals(world.getWorldConfig().getUuid())
            && link.pos == BlockPos.pack(pos.x, pos.y, pos.z);
    }

    void balance(World world, Ref<EntityStore> ref) {
        if (links.isEmpty()) return;
        var store = ref.getStore();
        var body = store.getComponent(ref, TransformComponent.getComponentType());
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (body == null || hotbar == null) return;
        var bar = hotbar.getInventory();
        var at = body.getPosition();
        // A native inventory callback may remove a link, change the player's inventory or replace the box.
        for (var link : links.values().toArray(Link[]::new)) {
            if (!ref.isValid()) return;
            if (!link.world.equals(world.getWorldConfig().getUuid())) continue;
            short slot = (short) link.slot;
            if (links.get(slot) != link) continue;
            if (slot >= bar.getCapacity()) {
                unlink(slot);
                continue;
            }
            var held = bar.getItemStack(slot);
            if (!ItemStack.isEmpty(held) && !Toolbox.same(held, link.item)) {
                unlink(slot);
                continue;
            }
            int x = BlockPos.x(link.pos), y = BlockPos.y(link.pos), z = BlockPos.z(link.pos);
            if (!inRange(at.distanceSquared(x + .5, y + .5, z + .5))) continue;
            var box = Toolbox.at(world, x, y, z);
            if (box == null) {
                var block = Blocks.withoutState(Blocks.type(world, x, y, z));
                if (block != null && !block.getId().startsWith("Kinetic_Toolbox_")) unlink(slot);
                continue;
            }
            if (!link.box.equals(box.linkId)) {
                unlink(slot);
                continue;
            }
            int target = Math.ceilDiv(link.item.getItem().getMaxStack(), 2);
            int count = ItemStack.isEmpty(held) ? 0 : held.getQuantity();
            if (count == target || world.getTick() < retry.getOrDefault(slot, 0L)) continue;
            if (count > target ? box.store(held, true) == 0 : box.find(link.item, false) < 0) continue;
            var pos = new Vector3i(x, y, z);
            if (!ToolboxShortcuts.allowed(world, ref, pos, box)) {
                if (links.get(slot) == link) retry.put(slot, world.getTick() + Math.max(1, world.getTps()));
                continue;
            }
            retry.remove(slot);
            BooleanSupplier live = () -> links.get(slot) == link && ref.isValid() && store.getComponent(ref, type) == this
                && store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()) == hotbar && bar == hotbar.getInventory()
                && ToolboxPage.near(ref, pos) && Toolbox.at(world, x, y, z) == box;
            // A protection listener may have changed the player's slot or replaced the drawer.
            if (!live.getAsBoolean() || !java.util.Objects.equals(held, bar.getItemStack(slot))) continue;
            int moved = count > target ? box.deposit(bar, slot, target, live)
                : box.supply(box.find(link.item, false), bar, slot, target, live);
            if (moved > 0) ToolboxUse.changed(world, box, x, y, z);
        }
    }
}
