package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hytaleinfinite.api.signal.WireFaces;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One wire per fitted face. Mounts are relative to the block so a rotated build keeps its bends. */
public final class SurfaceWires implements Component<ChunkStore> {
    public static final String ITEM = "Signals_Surface_Wire";
    public static final String WIRE = "Signals_Wire";
    public static final BuilderCodec<SurfaceWires> CODEC = BuilderCodec.builder(SurfaceWires.class, SurfaceWires::new)
        .append(new KeyedCodec<>("Faces", Codec.INTEGER), (w, v) -> w.faces = v > 0 && v <= 63 ? v : 1, w -> w.faces)
        .documentation("Installed wire faces toward their supports in local down, up, north, south, west, east order.")
        .add()
        .append(new KeyedCodec<>("OrdinaryFaces", Codec.INTEGER), (w, v) -> w.ordinary = v & 63, SurfaceWires::ordinaryFaces)
        .documentation("Subset of Faces fitted with ordinary wire. Earlier builds used only surface wire.")
        .add().build();
    private static ComponentType<ChunkStore, SurfaceWires> type;
    private int faces = 1;
    private int ordinary;

    public static void setup(SignalsPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(SurfaceWires.class, "SignalsSurfaceWire", CODEC);
        WrenchInteraction.register(SurfaceWires::wrench);
        WireFaces.register(new Drawing());
    }

    public static void start(SignalsPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new SurfacePlacement());
        // This block has an empty native drop list. Even the first piece can be an ordinary wire.
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(type, wire -> wire.pieces(wire.faces)) {});
    }

    private static final class Drawing implements WireFaces.Routes {
        @Override public boolean clear(World world, long cell) {
            return Sensors.clear(world, cell);
        }

        @Override @Nullable public WireFaces.State read(World world, Vector3i at) {
            if (!world.isInThread()) return null;
            var base = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
            if (base == null) return null;
            if (base == BlockType.EMPTY) return new WireFaces.State(0, 0);
            var rotation = Blocks.rotation(world, at.x, at.y, at.z);
            if (WIRE.equals(base.getId())) {
                int face = bit(turn(rotation, Direction.DOWN));
                return new WireFaces.State(face, face, dotted(world, at));
            }
            if (!ITEM.equals(base.getId())) return null;
            var wire = at(world, at.x, at.y, at.z);
            if (wire == null || wire.faces() == 0) return null;
            int ordinary = 0;
            for (var side : Direction.ALL) {
                if ((wire.ordinaryFaces() & bit(side)) != 0) ordinary |= bit(turn(rotation, side));
            }
            return new WireFaces.State(installed(world, at.x, at.y, at.z), ordinary, dotted(world, at));
        }

        @Override public boolean supported(World world, Vector3i at, Direction side) {
            return world.isInThread() && canFit(world, at, side);
        }

        @Override public boolean fit(World world, Vector3i at, Direction side, String item) {
            if (!WIRE.equals(item) && !ITEM.equals(item) || !supported(world, at, side)) return false;
            var state = read(world, at);
            if (state == null || (state.faces() & bit(side)) != 0) return false;
            if (state.faces() != 0) {
                // The printer already took exactly one item. Reuse the conversion and its rollback.
                return "add".equals(add(world, at.x, at.y, at.z, side, item, null, true));
            }
            var rotation = RotationTuple.get(Blocks.rotationFacing(side.opposite()));
            if (!Blocks.place(world, at.x, at.y, at.z, item, rotation)) return false;
            var network = SignalNetwork.of(world);
            long pos = pack(at.x, at.y, at.z);
            network.fittings.placed(pos, item);
            network.changed(pos);
            return true;
        }

        @Override public void shape(World world, Vector3i at, boolean dot) {
            if (world.isInThread() && read(world, at) != null) SurfaceWires.shape(world, at, dot);
        }
    }

    private static boolean dotted(World world, Vector3i at) {
        var part = BlockEntities.get(SignalPart.type, world, at.x, at.y, at.z);
        return part != null && part.dot;
    }

    static boolean shape(World world, Vector3i at, boolean dot) {
        var part = BlockEntities.get(SignalPart.type, world, at.x, at.y, at.z);
        if (part == null) return false;
        part.dot = dot;
        BlockEntities.markChanged(world, at.x, at.y, at.z);
        SignalNetwork.of(world).changed(pack(at.x, at.y, at.z));
        return true;
    }

    public int faces() { return faces; }

    public int ordinaryFaces() { return faces & ordinary; }

    @Override
    public SurfaceWires clone() {
        SurfaceWires copy = new SurfaceWires();
        copy.faces = faces;
        copy.ordinary = ordinaryFaces();
        return copy;
    }

    private List<ItemStack> pieces(int mask) {
        int plain = Integer.bitCount(mask & ordinary);
        int surface = Integer.bitCount(mask & ~ordinary);
        if (plain == 0) {
            return surface == 0 ? List.of() : List.of(new ItemStack(ITEM, surface));
        }
        var wires = new ItemStack(WIRE, plain);
        return surface == 0 ? List.of(wires) : List.of(wires, new ItemStack(ITEM, surface));
    }

    /** Take every piece out before the block goes, so that the break system can't refund them again. */
    List<ItemStack> strip() {
        var all = pieces(faces);
        faces = 0;
        return all;
    }

    @Nullable
    public static SurfaceWires at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    /** A wire on its own is a cross or a dot. Returns the new choice, or null if it has a connection. */
    @Nullable
    static Boolean reshape(World world, int x, int y, int z) {
        if (!world.isInThread() || fitted(world, x, y, z) == 0) return null;
        Boolean dot = SignalNetwork.of(world).reshape(world, pack(x, y, z));
        if (dot != null) LeverInteraction.sound(world, x, y, z, dot ? "Off" : "On");
        return dot;
    }

    static int bit(Direction d) { return 1 << d.ordinal(); }

    static Direction turn(RotationTuple rotation, Direction d) {
        return Direction.of(Blocks.rotate(rotation, d.dx, d.dy, d.dz));
    }

    static int localBit(RotationTuple rotation, Direction worldSide) {
        for (Direction local : Direction.ALL) {
            if (turn(rotation, local) == worldSide) {
                return bit(local);
            }
        }
        throw new IllegalArgumentException("Invalid surface rotation");
    }

    /** Placement can extend either a single ordinary wire or a cell with fitted faces. */
    public static int fitted(World world, int x, int y, int z) {
        var block = Blocks.type(world, x, y, z);
        if (block == null) {
            return 0;
        }
        String id = Blocks.withoutState(block).getId();
        if (WIRE.equals(id)) {
            return bit(turn(Blocks.rotation(world, x, y, z), Direction.DOWN));
        }
        return ITEM.equals(id) ? installed(world, x, y, z) : 0;
    }

    /** Which adjacent blocks support a wire in this space, in world coordinates. */
    public static int installed(World world, int x, int y, int z) {
        SurfaceWires wire = at(world, x, y, z);
        if (wire == null) {
            return 0;
        }
        var rotation = Blocks.rotation(world, x, y, z);
        int result = 0;
        for (Direction side : Direction.ALL) {
            if ((wire.faces & bit(side)) != 0) {
                result |= bit(turn(rotation, side));
            }
        }
        return result;
    }

    enum Support { PRESENT, MISSING, UNLOADED }

    static boolean canFit(World world, Vector3i at, Direction side) {
        return support(world, pack(at.x, at.y, at.z), side) == Support.PRESENT;
    }

    /** Require the central six-texel pad to rest on a real, flush solid face. */
    static Support support(World world, long pos, Direction side) {
        int x = x(pos) + side.dx, y = y(pos) + side.dy, z = z(pos) + side.dz;
        if (y < 0 || !world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x),
                ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z))) {
            return Support.MISSING;
        }
        BlockType b = Blocks.type(world, x, y, z);
        if (b == null || b.isUnknown()) {
            return Support.UNLOADED;
        }
        if (b.getMaterial() != BlockMaterial.Solid || SignalPart.of(b) != null || Blocks.template(b, SignalSensor.type) != null
                || SignalMounts.mounted(Blocks.template(b, SignalLogic.type))) {
            return Support.MISSING;
        }
        // A tread supports the run above its high half even though a stair isn't a conductor.
        if (side == Direction.DOWN && "Stairs".equals(b.getHitboxType())) {
            return Support.PRESENT;
        }
        long origin = Blocks.origin(world, x, y, z);
        if (Blocks.sectionRef(world, x(origin), y(origin), z(origin)) == null) {
            return Support.UNLOADED;
        }
        int axis = side.axis();
        int u = (axis + 1) % 3, v = (axis + 2) % 3;
        double at = side.sign() > 0 ? 0 : 1;
        for (var box : Blocks.boxes(world, x, y, z)) {
            if (box.min.get(axis) <= at && box.max.get(axis) >= at
                    && box.min.get(u) <= 13 / 32.0 && box.max.get(u) >= 19 / 32.0
                    && box.min.get(v) <= 13 / 32.0 && box.max.get(v) >= 19 / 32.0) {
                return Support.PRESENT;
            }
        }
        return Support.MISSING;
    }

    /** Dormant faces retain their items and connections are recomputed when the support loads. */
    int refresh(World world, long pos, RotationTuple rotation) {
        int lost = 0, active = 0;
        for (Direction local : Direction.ALL) {
            if ((faces & bit(local)) == 0) {
                continue;
            }
            switch (support(world, pos, turn(rotation, local))) {
                case PRESENT -> active |= bit(local);
                case MISSING -> lost |= bit(local);
                case UNLOADED -> {}
            }
        }
        if (lost == 0 && (active != faces || !singleOrdinary())) {
            return active;
        }
        int x = x(pos), y = y(pos), z = z(pos);
        if (at(world, x, y, z) != this) {
            return 0;
        }
        List<ItemStack> removed = pieces(lost);
        faces &= ~lost;
        if (faces == 0) {
            // Clear contents first so the break system cannot also refund these pieces.
            if (!SignalMounts.clear(world, pos)) {
                if (at(world, x, y, z) == this) {
                    faces = lost;
                    SignalNetwork.of(world).changed(pos);
                }
                return 0;
            }
        } else {
            ordinary &= faces;
            // Leave an unloaded support dormant until the next boundary update.
            if (active == faces && singleOrdinary()) {
                restoreOrdinary(world, pos, rotation);
            }
            BlockEntities.markChanged(world, x, y, z);
        }
        for (ItemStack piece : removed) {
            DroppedItems.drop(world, x + .5, y + .5, z + .5, piece);
        }
        return active & faces;
    }

    private boolean singleOrdinary() {
        return faces == ordinary && Integer.bitCount(faces) == 1;
    }

    /** Keep the remaining strip on its own backing, even if the original face was peeled. */
    private void restoreOrdinary(World world, long pos, RotationTuple rotation) {
        Direction local = Direction.ALL[Integer.numberOfTrailingZeros(faces)];
        Direction support = turn(rotation, local);
        var owner = BlockEntities.get(SignalPart.type, world, x(pos), y(pos), z(pos));
        if (owner == null || support(world, pos, support) != Support.PRESENT) {
            return;
        }
        int index = local == Direction.DOWN ? rotation.index() : Blocks.rotationFacing(support.opposite());
        // Transfer this item into the ordinary block. A failed write leaves the fitted strip intact.
        faces = 0;
        if (!replace(world, pos, WIRE, index, owner.boundary)) {
            faces = ordinary;
        }
    }

    /** Only change the representation. Both blocks own the same wire and share boundary history. */
    private static boolean replace(World world, long pos, String id, int rotation, int boundary) {
        int x = x(pos), y = y(pos), z = z(pos);
        var section = Blocks.sectionRef(world, x, y, z);
        var before = Blocks.withoutState(Blocks.type(world, x, y, z));
        String expected = WIRE.equals(id) ? ITEM : WIRE;
        if (section == null || before == null || !expected.equals(before.getId())) {
            return false;
        }
        var blocks = BlockType.getAssetMap();
        int index = blocks.getIndex(id);
        var block = blocks.getAsset(id);
        int flags = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_BREAK_FILLER
            | SetBlockSettings.NO_FIRE_ON_BREAK | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES;
        if (index < 0 || block == null
                || !BlockOperations.setBlock(world.getChunkStore(), section, x, y, z, index, block, rotation,
                    FillerBlockUtil.NO_FILLER, flags)) {
            return false;
        }
        var after = BlockEntities.get(SignalPart.type, world, x, y, z);
        if (after != null) {
            after.boundary = boundary;
            after.mounted = true;
        } else if (WIRE.equals(id)) {
            SignalNetwork.of(world).fittings.placed(pos, WIRE);
        }
        return true;
    }

    private static boolean wrench(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i p) {
        if (!world.isInThread() || !player.isValid() || player.getStore().getExternalData().getWorld() != world
                || fitted(world, p.x, p.y, p.z) == 0) {
            return false;
        }
        var owner = buffer.getComponent(player, PlayerRef.getComponentType());
        var body = buffer.getComponent(player, Player.getComponentType());
        var motion = buffer.getComponent(player, MovementStatesComponent.getComponentType());
        var transform = buffer.getComponent(player, TransformComponent.getComponentType());
        var tool = InventoryComponent.getItemInHand(buffer, player);
        var hit = BlockHit.of(world, buffer, player, p);
        if (owner == null || !player.equals(owner.getReference()) || body == null || transform == null
                || !(transform.getPosition().distanceSquared(p.x + .5, p.y + .5, p.z + .5) <= 144)
                || buffer.getComponent(player, DeathComponent.getComponentType()) != null
                || ItemStack.isEmpty(tool) || !WrenchInteraction.ID.equals(tool.getItemId())
                || !SurfacePlacement.hasContact(hit)) {
            return false;
        }
        var items = InventoryComponent.getCombined(buffer, player, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        boolean peel = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        String result = adjust(world, p.x, p.y, p.z, hit, peel, ContainerPort.of(items),
            body.getGameMode() == GameMode.Creative, new Operator(buffer, player, tool));
        owner.sendMessage(Message.translation("signals.surface." + result));
        if (result.equals("add") || result.equals("peel")) {
            LeverInteraction.sound(world, p.x, p.y, p.z, "Press");
        }
        return true;
    }

    private record Operator(CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, ItemStack tool) {
        boolean allowed(World world, Vector3i cell, Direction target, boolean peel, ItemStack item) {
            boolean permitted = peel ? SurfaceUse.mayPeel(world, buffer, player, cell, tool)
                : SurfaceUse.allowed(world, buffer, player, cell, target, item);
            return permitted && player.isValid() && tool.equals(InventoryComponent.getItemInHand(buffer, player));
        }
    }

    /** The same transaction is used for the player's inventory and an isolated test inventory. */
    public static String adjust(World world, int x, int y, int z, BlockHit hit, boolean peel, ItemPort stock, boolean creative) {
        return adjust(world, x, y, z, hit, peel, stock, creative, null);
    }

    private static String adjust(World world, int x, int y, int z, BlockHit hit, boolean peel, ItemPort stock,
                                 boolean creative, @Nullable Operator actor) {
        if (!world.isInThread() || !SurfacePlacement.hasContact(hit)) {
            return "missing";
        }
        int installed = fitted(world, x, y, z);
        if (installed == 0) {
            return "missing";
        }
        long pos = pack(x, y, z);
        if (peel && Integer.bitCount(installed) == 1) {
            return "last";
        }
        var rotation = Blocks.rotation(world, x, y, z);
        Direction target = peel
            ? WrenchInteraction.nearestEnd(hit, side -> (installed & bit(side)) != 0 && support(world, pos, side) == Support.PRESENT)
            : WireCorner.nearest(hit, side -> (installed & bit(side)) == 0 && support(world, pos, side) == Support.PRESENT);
        if (target == null || !peel && Integer.bitCount(installed) > 1 && !WireCorner.aimed(hit, target)) {
            return "support";
        }
        SurfaceWires wire = at(world, x, y, z);
        int chosen = localBit(rotation, target);
        int paid = wire == null ? 0 : wire.ordinaryFaces();
        String item = peel ? ((paid & chosen) != 0 ? WIRE : ITEM) : material(stock, creative);
        if (item == null) return "need";
        ItemStack one = new ItemStack(item, 1);
        if (peel && !creative && stock.insert(one, true) == 0) return "full";
        if (actor != null) {
            var part = BlockEntities.get(SignalPart.type, world, x, y, z);
            if (part == null || !actor.allowed(world, new Vector3i(x, y, z), target, peel, one)
                    || part != BlockEntities.get(SignalPart.type, world, x, y, z) || at(world, x, y, z) != wire
                    || wire != null && wire.ordinaryFaces() != paid
                    || installed != fitted(world, x, y, z) || Blocks.rotation(world, x, y, z).index() != rotation.index()
                    || support(world, pos, target) != Support.PRESENT) return "missing";
        }
        if (!peel) {
            return add(world, x, y, z, target, item, stock, creative);
        }
        if (wire == null) return "missing";
        // Remove the face before invoking inventory listeners. A simultaneous break can then
        // only scatter what remains in the block.
        wire.faces &= ~chosen;
        wire.ordinary &= wire.faces;
        if (!creative && stock.insert(one, false) == 0) {
            if (at(world, x, y, z) == wire && (wire.faces & chosen) == 0) {
                wire.faces |= chosen;
                wire.ordinary |= paid & chosen;
            } else {
                world.execute(() -> DroppedItems.drop(world, x + .5, y + .5, z + .5, one));
            }
            return "full";
        }
        if (at(world, x, y, z) == wire && wire.singleOrdinary()) {
            wire.restoreOrdinary(world, pos, Blocks.rotation(world, x, y, z));
        }
        BlockEntities.markChanged(world, x, y, z);
        SignalNetwork.of(world).changed(pos);
        return "peel";
    }

    public static String add(World world, int x, int y, int z, Direction support, ItemPort stock, boolean creative) {
        if (!world.isInThread()) return "missing";
        String item = material(stock, creative);
        return item == null ? "need" : add(world, x, y, z, support, item, stock, creative);
    }

    /** New fittings use Signal Wire first. A saved stack of the former item is still spendable. */
    @Nullable
    private static String material(ItemPort stock, boolean creative) {
        if (creative || !ItemStack.isEmpty(stock.extract(1, s -> WIRE.equals(s.getItemId()), true))) return WIRE;
        return ItemStack.isEmpty(stock.extract(1, s -> ITEM.equals(s.getItemId()), true)) ? null : ITEM;
    }

    /** Fit exactly the requested support. Placement must never drift to another face on a stale click. */
    public static String add(World world, int x, int y, int z, Direction target, String heldId,
                             ItemPort stock, boolean creative) {
        if (!world.isInThread() || target == null || !ITEM.equals(heldId) && !WIRE.equals(heldId)) {
            return "missing";
        }
        long pos = pack(x, y, z);
        var base = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (base == null) {
            return "missing";
        }
        var wire = at(world, x, y, z);
        var owner = BlockEntities.get(SignalPart.type, world, x, y, z);
        if (owner == null || !(wire == null ? WIRE : ITEM).equals(base.getId())) {
            return "missing";
        }
        // An ordinary wire always rests on local down. Keep that rotation while adding its first bend.
        int before = wire == null ? bit(Direction.DOWN) : wire.faces;
        int paid = wire == null ? before : wire.ordinaryFaces();
        var rotation = Blocks.rotation(world, x, y, z);
        Direction original = turn(rotation, Direction.DOWN);
        int chosen = localBit(rotation, target);
        if (before == 0 || (before & chosen) != 0 || support(world, pos, target) != Support.PRESENT
                || wire == null && support(world, pos, original) != Support.PRESENT) {
            return "support";
        }
        ItemStack taken = creative ? null : stock.extract(1, s -> heldId.equals(s.getItemId()), false);
        if (!creative && ItemStack.isEmpty(taken)) {
            return "need";
        }
        // Inventory listeners can synchronously replace the block or add the exact same piece.
        if (BlockEntities.get(SignalPart.type, world, x, y, z) != owner || at(world, x, y, z) != wire
                || Blocks.rotation(world, x, y, z).index() != rotation.index()
                || wire != null && (wire.faces != before || wire.ordinaryFaces() != paid)
                || support(world, pos, target) != Support.PRESENT
                || wire == null && support(world, pos, original) != Support.PRESENT) {
            return refund(world, pos, stock, taken);
        }
        if (wire == null) {
            int boundary = owner.boundary;
            if (!replace(world, pos, ITEM, rotation.index(), boundary)) {
                return refund(world, pos, stock, taken);
            }
            wire = at(world, x, y, z);
            if (wire == null) {
                // The section may not have supplied its components. Restore the original
                // wire even when its replacement has no block entity to read back.
                replace(world, pos, WIRE, rotation.index(), boundary);
                return refund(world, pos, stock, taken);
            }
        }
        wire.faces = before | chosen;
        wire.ordinary = WIRE.equals(heldId) ? paid | chosen : paid;
        BlockEntities.markChanged(world, x, y, z);
        SignalNetwork.of(world).changed(pos);
        return "add";
    }

    private static String refund(World world, long pos, ItemPort stock, @Nullable ItemStack taken) {
        if (taken != null && stock.insert(taken, false) == 0) {
            world.execute(() -> DroppedItems.drop(world, x(pos) + .5, y(pos) + .5, z(pos) + .5, taken));
        }
        return "missing";
    }
}
