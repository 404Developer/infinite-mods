package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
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
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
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
    public static final BuilderCodec<SurfaceWires> CODEC = BuilderCodec.builder(SurfaceWires.class, SurfaceWires::new)
        .append(new KeyedCodec<>("Faces", Codec.INTEGER), (w, v) -> w.faces = v > 0 && v <= 63 ? v : 1, w -> w.faces)
        .documentation("Installed wire faces toward their supports in local down, up, north, south, west, east order.")
        .add().build();
    private static ComponentType<ChunkStore, SurfaceWires> type;
    private int faces = 1;

    public static void setup(SignalsPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(SurfaceWires.class, "SignalsSurfaceWire", CODEC);
        WrenchInteraction.register(SurfaceWires::wrench);
    }

    public static void start(SignalsPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new SurfacePlacement());
        // Mining already drops the block item. Only the extra fitted pieces are contents.
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(type, SurfaceWires::extras) {});
    }

    public int faces() { return faces; }

    @Override
    public SurfaceWires clone() {
        SurfaceWires copy = new SurfaceWires();
        copy.faces = faces;
        return copy;
    }

    private List<ItemStack> extras() {
        int extra = Integer.bitCount(faces) - 1;
        return extra > 0 ? List.of(new ItemStack(ITEM, extra)) : List.of();
    }

    @Nullable
    public static SurfaceWires at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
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
        if (lost == 0) {
            return active;
        }
        int x = x(pos), y = y(pos), z = z(pos);
        var ref = Blocks.sectionRef(world, x, y, z);
        if (ref == null || at(world, x, y, z) != this) {
            return 0;
        }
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
            BlockEntities.markChanged(world, x, y, z);
        }
        DroppedItems.drop(world, x + .5, y + .5, z + .5, new ItemStack(ITEM, Integer.bitCount(lost)));
        return active;
    }

    private static boolean wrench(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i p) {
        if (at(world, p.x, p.y, p.z) == null) {
            return false;
        }
        var owner = buffer.getComponent(player, PlayerRef.getComponentType());
        var body = buffer.getComponent(player, Player.getComponentType());
        var motion = buffer.getComponent(player, MovementStatesComponent.getComponentType());
        var hit = BlockHit.of(world, buffer, player, p);
        if (owner == null || body == null || hit == null) {
            return false;
        }
        var items = InventoryComponent.getCombined(buffer, player, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        boolean peel = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        String result = adjust(world, p.x, p.y, p.z, hit, peel, ContainerPort.of(items), body.getGameMode() == GameMode.Creative);
        owner.sendMessage(Message.translation("signals.surface." + result));
        if (result.equals("add") || result.equals("peel")) {
            LeverInteraction.sound(world, p.x, p.y, p.z, "Press");
        }
        return true;
    }

    /** The same transaction is used for the player's inventory and an isolated test inventory. */
    public static String adjust(World world, int x, int y, int z, BlockHit hit, boolean peel, ItemPort stock, boolean creative) {
        if (!world.isInThread()) {
            return "missing";
        }
        SurfaceWires wire = at(world, x, y, z);
        if (wire == null || wire.faces == 0) {
            return "missing";
        }
        long pos = pack(x, y, z);
        int before = wire.faces;
        if (peel && Integer.bitCount(before) == 1) {
            return "last";
        }
        var rotation = Blocks.rotation(world, x, y, z);
        Direction target = WrenchInteraction.nearestEnd(hit, side ->
            ((before & localBit(rotation, side)) != 0) == peel && support(world, pos, side) == Support.PRESENT);
        if (target == null) {
            return "support";
        }
        int chosen = localBit(rotation, target);
        if (peel) {
            ItemStack one = new ItemStack(ITEM, 1);
            if (!creative && stock.insert(one, true) == 0) {
                return "full";
            }
            wire.faces &= ~chosen;
            if (!creative && stock.insert(one, false) == 0) {
                wire.faces = before;
                return "full";
            }
        } else {
            ItemStack taken = creative ? null : stock.extract(1, s -> ITEM.equals(s.getItemId()), false);
            if (!creative && ItemStack.isEmpty(taken)) {
                return "need";
            }
            // Inventory callbacks can synchronously remove the wire or the backing block.
            if (at(world, x, y, z) != wire || wire.faces != before || Blocks.rotation(world, x, y, z).index() != rotation.index()
                    || support(world, pos, target) != Support.PRESENT) {
                if (taken != null && stock.insert(taken, false) == 0) {
                    world.execute(() -> DroppedItems.drop(world, x + .5, y + .5, z + .5, taken));
                }
                return "missing";
            }
            wire.faces |= chosen;
        }
        BlockEntities.markChanged(world, x, y, z);
        SignalNetwork.of(world).changed(pos);
        return peel ? "peel" : "add";
    }
}
