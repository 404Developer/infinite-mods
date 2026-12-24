package com.hytaleinfinite.api.world;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;

/** Opt in a fitting whose disconnected, unused form is exactly one plain item.
 * The component owner supplies live checks for attachments and transient work outside the codec. */
public abstract class StockFitting<T extends Component<ChunkStore>> {
    private static final Map<String, StockFitting<?>> TYPES = new HashMap<>();
    private final ComponentType<ChunkStore, T> type;

    protected StockFitting(ComponentType<ChunkStore, T> type) { this.type = type; }

    public final void register(String id) {
        if (TYPES.putIfAbsent(id, this) != null) throw new IllegalArgumentException("Duplicate fitting " + id);
    }

    @Nullable public static StockFitting<?> of(String id) { return TYPES.get(id); }

    /** An attended installation needs the builder's explicit choice of an existing fixture.
     * An inventory probe has no world. It must still find that builder online in the right world. */
    public interface Selected {
        boolean selected(@Nullable World world, UUID builder);
        @Nullable Connection plan(World world, long pos, UUID builder);
    }

    /** Immutable proof of the selection, compared at every contact. Re-selecting even the
     * same target creates a new proof. A failed commit must leave the target unchanged. */
    public interface Connection {
        long target();
        List<Long> clearance();
        boolean commit(World world, long pos, UUID builder);
    }

    /** A disconnected pipe, for example, can still render a joint with zero connections. */
    @Nullable protected String emptyState(String id, T fresh) { return null; }

    /** The native music player also owns one empty media slot. The provider checks
     * the live slot, viewers and any playback still pending before recovery. */
    protected boolean singleSlot() { return false; }

    public final boolean matches(BlockType raw, BlockType block) {
        var fields = block.getBlockEntity();
        boolean media = singleSlot();
        if (fields == null || BlockMotion.storageTemplate(block) != null
                || fields.getArchetype().count() != (media ? 2 : 1)
                || fields.getComponent(type) == null || of(block.getId()) != this
                || ChunkStore.REGISTRY.getData().getComponentCodec(type) == null) return false;
        if (media) {
            var slot = fields.getComponent(ItemContainerBlock.getComponentType());
            if (slot == null || fields.getComponent(type) == slot || slot.getCapacity() != 1
                    || slot.getDroplist() != null || slot.isStayOpenWhenEmpty()
                    || slot.getItemContainer() != null && (!slot.getItemContainer().isEmpty()
                        || slot.getItemContainer().getCapacity() != 1)) return false;
        }
        if (raw == block) return true;
        String state = emptyState(block.getId(), fields.getComponent(type));
        return state != null && raw == block.getBlockForState(state);
    }

    /** Includes support cells. Must reject links held in a separate network or moving build. */
    public abstract boolean detached(World world, long pos);

    /** Require an empty, authorized intake and no pending item collection. */
    public boolean collectsDrops() { return false; }

    /** A provider refund must be the sole drop and captured by ScatterOnBreak.collect. */
    public boolean suppliesDrop() { return false; }

    /** Provider-specific checks for partners beyond the six faces. */
    public boolean clear(World world, long pos) { return true; }

    /** Extra air cells touched beyond the block's native volume. Return null to reject this
     * installation or recovery. Each listed cell is rechecked and authorized at contact. */
    @Nullable public List<Long> clearance(World world, long pos, RotationTuple turn, boolean placing) { return List.of(); }

    /** Called on a fresh component and a private template copy. Only set a missing installer. */
    protected void bind(T fitting, UUID builder) {}

    /** Some blank installations generate a local identity. Only match it if it has never left the
     * device. Adjust the private template copy only. All other fields must still match the codec. */
    protected boolean localIdentity(T fresh, T live) { return true; }

    protected abstract boolean idle(World world, long pos, T fitting);

    public final void installed(Ref<ChunkStore> ref, UUID builder) {
        T live = ref.getStore().getComponent(ref, type);
        if (live != null) bind(live, builder);
    }

    @SuppressWarnings("unchecked")
    public final boolean pristine(World world, long pos, BlockType block, Ref<ChunkStore> ref, UUID builder) {
        var raw = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (raw == null || !matches(raw, block) || !detached(world, pos) || !clear(world, pos)) return false;
        T live = ref.getStore().getComponent(ref, type);
        if (live == null || !idle(world, pos, live)) return false;
        T fresh = (T) block.getBlockEntity().getComponent(type).clone();
        if (fresh == null || fresh == block.getBlockEntity().getComponent(type)) return false;
        bind(fresh, builder);
        if (!localIdentity(fresh, live)) return false;
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        return codec.encode(fresh, new ExtraInfo()).equals(codec.encode(live, new ExtraInfo()));
    }
}
