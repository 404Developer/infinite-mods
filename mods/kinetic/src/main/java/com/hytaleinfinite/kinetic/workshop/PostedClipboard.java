package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.instruments.DisplayPairing;
import com.hytaleinfinite.kinetic.instruments.Instruments;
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

    /** A drawing can reproduce the posted checklist. The supply list and copied controls remain private
     * to the original item. Each new mount consumes a plain Work Clipboard. */
    static final class Notes implements com.hytaleinfinite.api.world.BlockPresets.Profile {
        @Override @Nullable public String capture(World world, Vector3i pos) {
            var mount = at(world, pos.x, pos.y, pos.z);
            if (mount == null || !PostedClipboard.valid(mount.board)) return null;
            var data = new StringBuilder("N1:").append(mount.page);
            for (var line : ClipboardBook.lines(mount.board, false)) {
                data.append('\n').append(line.done() ? '1' : '0').append(line.text());
            }
            return data.toString();
        }

        private record Page(int index, List<ClipboardBook.Line> lines) {}

        @Nullable private static Page read(String data) {
            if (data == null || !data.startsWith("N1:") || data.length() > 16_384) return null;
            var rows = data.split("\n", -1);
            if (rows.length > ClipboardBook.LIMIT + 1) return null;
            int page;
            try { page = Integer.parseInt(rows[0].substring(3)); }
            catch (NumberFormatException invalid) { return null; }
            if (page < 0 || page > Math.max(0, rows.length - 2) / ClipboardBook.ROWS || !rows[0].equals("N1:" + page)) return null;
            var lines = new java.util.ArrayList<ClipboardBook.Line>();
            for (int i = 1; i < rows.length; i++) {
                var row = rows[i];
                if (row.length() < 2 || row.charAt(0) != '1' && row.charAt(0) != '0') return null;
                var text = row.substring(1);
                if (!text.equals(text.strip()) || !ClipboardBook.valid(text, false)) return null;
                lines.add(new ClipboardBook.Line(text, row.charAt(0) == '1'));
            }
            return new Page(page, lines);
        }

        @Override public boolean valid(String settings) { return read(settings) != null; }

        @Override public boolean apply(World world, Vector3i pos, String settings) {
            var page = read(settings);
            var mount = at(world, pos.x, pos.y, pos.z);
            if (page == null || mount == null || mount.board != null) return false;
            var clipboard = new ItemStack(WorkshopKit.CLIPBOARD);
            if (!page.lines.isEmpty()) clipboard = ClipboardBook.write(clipboard, false, page.lines);
            if (!mount.write(world, pos.x, pos.y, pos.z, null, clipboard)) return false;
            mount.showPage(world, pos.x, pos.y, pos.z, page.index);
            return true;
        }
    }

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
        return valid(hand.item()) && MountedTool.place(hand, wall, ID, true, (world, x, y, z, item) -> {
            var mount = at(world, x, y, z);
            return mount != null && mount.write(world, x, y, z, null, item);
        });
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
            if (!ItemStack.isEmpty(held) && Instruments.LINK.equals(held.getItemId())) {
                boolean clear = WorkshopKit.crouching(entities, ref);
                world.execute(() -> DisplayPairing.select(world, player, target, clear));
            } else world.execute(() -> open(world, player, target));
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
