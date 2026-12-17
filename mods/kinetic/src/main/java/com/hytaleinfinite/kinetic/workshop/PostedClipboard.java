package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A posted clipboard owns the original tool until it is taken down. */
public final class PostedClipboard implements Component<ChunkStore> {
    public static final String ID = "Kinetic_Posted_Clipboard";
    static ComponentType<ChunkStore, PostedClipboard> type;
    static BlockTracker tracker;
    public static final BuilderCodec<PostedClipboard> CODEC = BuilderCodec
        .builder(PostedClipboard.class, PostedClipboard::new)
        .documentation("A shared work clipboard mounted to a block.")
        .append(new KeyedCodec<>("DisplayPage", Codec.INTEGER), (p, v) -> p.page = Math.clamp(v, 0, ClipboardBook.PAGES - 1),
            p -> p.page).documentation("Page of work notes to show on a linked board.").add()
        .append(new KeyedCodec<>("Clipboard", ItemStack.CODEC), (p, v) -> {
            if (valid(v)) p.board = v;
        }, p -> p.board).documentation("The original Work Clipboard, including its saved settings.").add()
        .build();

    private ItemStack board;
    private int page;
    private String display;

    public int page() { return page; }

    void showPage(World world, int x, int y, int z, int index) {
        if (page == index || index < 0 || index >= ClipboardBook.PAGES || this != at(world, x, y, z)) return;
        page = index;
        display = null;
        BlockEntities.markChanged(world, x, y, z);
    }

    public String display() {
        if (display != null) return display;
        var notes = ClipboardBook.lines(board, false);
        var lines = new java.util.StringJoiner("|");
        int first = page * ClipboardBook.ROWS;
        for (int i = first; i < Math.min(first + ClipboardBook.ROWS, notes.size()); i++) {
            var line = notes.get(i);
            lines.add((line.done() ? "+ " : "") + line.text().replace('|', '/'));
        }
        display = lines.length() == 0 ? "EMPTY" : lines.toString();
        return display;
    }

    private static boolean valid(ItemStack item) {
        return !ItemStack.isEmpty(item) && item.getQuantity() == 1 && WorkshopKit.CLIPBOARD.equals(item.getItemId());
    }

    @Nullable
    public static PostedClipboard at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Nullable public ItemStack item() { return board; }
    List<ItemStack> contents() { return board == null ? List.of() : List.of(board); }

    @Nonnull @Override public PostedClipboard clone() {
        var copy = new PostedClipboard();
        copy.board = board;
        copy.page = page;
        return copy;
    }

    boolean write(World world, int x, int y, int z, ItemStack before, ItemStack after) {
        if (board != before || !valid(after) || this != at(world, x, y, z)) return false;
        board = after;
        display = null;
        page = Math.min(page, Math.max(0, ClipboardBook.lines(board, false).size() - 1) / ClipboardBook.ROWS);
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    /** Only boards already loaded in this player's world contribute to the address picker. */
    public static void nearby(PlayerRef player, Consumer<ItemStack> visit) {
        var ref = player.getReference();
        if (tracker == null || ref == null || !ref.isValid()) return;
        var store = ref.getStore();
        var world = store.getExternalData().getWorld();
        var transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) return;
        var origin = transform.getPosition();
        for (long key : tracker.positions(world)) {
            int x = BlockPos.x(key), y = BlockPos.y(key), z = BlockPos.z(key);
            if (origin.distanceSquared(x + .5, y + .5, z + .5) > 32 * 32) continue;
            var mounted = at(world, x, y, z);
            if (mounted != null && mounted.board != null) visit.accept(mounted.board);
        }
    }

    static RotationTuple rotation(Direction face) {
        for (var r : RotationTuple.VALUES) {
            if (Direction.of(Blocks.rotate(r, 0, 1, 0)) == face
                && (face.dy != 0 || Direction.of(Blocks.rotate(r, 0, 0, 1)) == Direction.UP)) return r;
        }
        return RotationTuple.NONE;
    }

    static boolean post(WorkshopUse.Hand hand, Vector3i wall) {
        if (hand.context() != null) {
            hand.world().execute(() -> post(hand.detached(), wall));
            return true;
        }
        var world = hand.world();
        var ref = WorkshopKit.live(world, hand.player());
        if (ref == null || !hand.holding() || !valid(hand.item()) || !hand.crouch()
            || !wall.equals(WorkshopAim.find(world, ref, 6))) return false;
        var block = Blocks.type(world, wall.x, wall.y, wall.z);
        var hit = BlockHit.of(world, ref.getStore(), ref, wall);
        if (block == null || block.getMaterial() != BlockMaterial.Solid || hit == null
            || hit.x() == 0 && hit.y() == 0 && hit.z() == 0) return hand.fail("blocked");
        var face = hit.face();
        var target = new Vector3i(wall).add(face.dx, face.dy, face.dz);
        long key = BlockPos.pack(target.x, target.y, target.z);
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed() || !BlockMotion.clear(world, key))
            return hand.fail("blocked");
        var r = rotation(face);
        var unit = new ItemStack(ID);
        var place = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(target), r);
        LiveMirror.generated(ref, place);
        if (place.isCancelled() || !target.equals(place.getTargetBlock()) || !r.equals(place.getRotation())
            || !unit.equals(place.getItemInHand()) || !hand.holding() || !wall.equals(WorkshopAim.find(world, ref, 6))
            || block != Blocks.type(world, wall.x, wall.y, wall.z) || !BlockMotion.clear(world, key))
            return hand.fail("blocked");
        if (!hand.replace(ItemStack.EMPTY)) return false;
        boolean attached = false;
        try {
            if (!BlockMotion.clear(world, key) || !Blocks.place(world, target.x, target.y, target.z, ID, r))
                return hand.fail("blocked");
            var mount = at(world, target.x, target.y, target.z);
            attached = mount != null && mount.write(world, target.x, target.y, target.z, null, hand.item());
            if (!attached) {
                Blocks.place(world, target.x, target.y, target.z, "air", Direction.UP);
                return hand.fail("blocked");
            }
            hand.feedback(target, "Clipboard", "Mark", .6);
            return true;
        } finally {
            if (!attached && ContainerPort.of(hand.bar()).insert(hand.item(), false) == 0)
                DroppedItems.scatter(world, target.x, target.y, target.z, List.of(hand.item()));
        }
    }

    public static final class Use extends BlockInteraction {
        static final BuilderCodec<Use> CODEC = BuilderCodec.builder(Use.class, Use::new, SimpleBlockInteraction.CODEC)
            .documentation("Read and edit a posted clipboard.").build();

        @Override protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
            var ref = context.getEntity();
            var player = ref == null ? null : entities.getComponent(ref, PlayerRef.getComponentType());
            if (player == null) return false;
            var target = new Vector3i(block);
            world.execute(() -> open(world, player, target));
            return true;
        }
    }

    public static boolean open(World world, PlayerRef player, Vector3i target) {
        var ref = WorkshopKit.live(world, player);
        if (ref == null || !WorkshopAim.visible(world, ref, target)) return false;
        var clipboard = at(world, target.x, target.y, target.z);
        return clipboard != null && clipboard.board != null && ClipboardPage.open(world, player, target, clipboard);
    }
}
