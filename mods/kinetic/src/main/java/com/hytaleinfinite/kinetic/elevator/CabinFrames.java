package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.kinetic.motion.MountedControl;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.instruments.BellTravel;
import com.hytaleinfinite.kinetic.mobile.MovingFire;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.MovingContacts;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.kinetic.bearing.ParkedBlocks;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** The models and hard surfaces travel at the same height as the passenger floor. */
public final class CabinFrames {
    private static final Map<String, ItemStack> MODELS = Map.of(
        ElevatorDeck.ANCHOR, new ItemStack("Kinetic_Sliding_Elevator_Anchor"),
        "Kinetic_Elevator_Post", new ItemStack("Kinetic_Sliding_Elevator_Post"),
        "Kinetic_Elevator_Girder", new ItemStack("Kinetic_Sliding_Elevator_Girder"));
    private static final ItemDisplays FRAMES = new ItemDisplays();
    private static final WorldCache<LongOpenHashSet> PREVIOUS = new WorldCache<>();

    // Slot indices stay fixed relative to the pulley across integral shifts. A stranded
    // support instead owns a single slot at its physical position until it can recover.
    private record Slot(long owner, int bit) {}
    private static final WorldCache<Map<Slot, BlockProp>> TILES = new WorldCache<>();
    private static final WorldCache<Map<Long, ParkedBlocks>> PARKED = new WorldCache<>();
    private final LongOpenHashSet resting = new LongOpenHashSet();
    private final LongOpenHashSet walls = new LongOpenHashSet();
    private final Set<Slot> shown = new HashSet<>();
    private final LongOpenHashSet hidden = new LongOpenHashSet();
    private final LongOpenHashSet moving = new LongOpenHashSet();

    CabinFrames() {}

    public static Set<String> parts() {
        return MODELS.keySet();
    }

    public static void setup() {
        parts().forEach(BlockMotion::registerRebuildable);
    }

    /** Saved in transit, possibly with the shaft in a section that has not loaded yet. */
    public static void recovered(World world, long pos) {
        PREVIOUS.computeIfAbsent(world, ignored -> new LongOpenHashSet()).add(pos);
    }

    /** Ordinary building blocks displayed in flight. The central 36 slots retain their old IDs. */
    @Nullable
    public static Ref<EntityStore> custom(World world, long pulley, int bit) {
        var tiles = TILES.get(world);
        if (tiles == null || bit < 0 || bit >= CabinCells.SIZE) return null;
        var tile = tiles.get(new Slot(pulley, bit));
        return tile == null ? null : tile.live(world);
    }

    /** Look up a moving tile by its offset from the floor controls. */
    @Nullable public static Ref<EntityStore> custom(World world, long pulley, int x, int h, int z) {
        int column = CabinCells.column(x, z);
        return column < 0 || !CabinCells.within(h) ? null : custom(world, pulley, CabinCells.slot(column, h));
    }

    public static List<Ref<EntityStore>> contacts(World world, long pulley) {
        return CabinWalls.contacts(world, pulley);
    }

    public static int customCount(World world, long pulley) {
        var tiles = TILES.get(world);
        if (tiles == null) return 0;
        int count = 0;
        for (var slot : tiles.keySet()) {
            if (slot.owner == pulley && slot.bit >= 0 && custom(world, pulley, slot.bit) != null) count++;
        }
        return count;
    }

    /** Centred item copies share the placed mesh and UVs. Cancel the item's
     * horizontal half-turn so the panel arrows still face the same way. */
    static ItemDisplays.Shown placed(ItemStack model, long pos, double y) {
        var center = new Vector3d(BlockPos.x(pos) + .5, y, BlockPos.z(pos) + .5);
        return new ItemDisplays.Shown(model, center, (float) Math.PI, 2f);
    }

    boolean tile(World world, long owner, int bit, long pos, double centerY, ElevatorStop stop) {
        return tile(world, owner, bit, pos, centerY, stop.original, stop.rotation);
    }

    private boolean tile(World world, long owner, int bit, long pos, double centerY, String model, int rotation) {
        var slot = new Slot(owner, bit);
        var tiles = TILES.computeIfAbsent(world, ignored -> new HashMap<>());
        var prop = tiles.computeIfAbsent(slot, ignored -> new BlockProp());
        var center = new Vector3d(BlockPos.x(pos) + .5, centerY, BlockPos.z(pos) + .5);
        RailRiders.carried(world, model, pos, center, 0);
        MovingFire.show(world, model, pos, center);
        if (Instruments.isBell(model)) BellTravel.show(world, pos, center);
        if (LinearMotion.CONTACT.equals(model)) MovingContacts.show(world, pos, center, null);
        if (!prop.move(world, model, rotation, center, 0)) return false;
        shown.add(slot);
        return true;
    }

    /** Docked blocks keep native use, collision and storage. Do not run carried tools, seats,
     * or contacts here. The moving phase reuses these same slots on the next trip. */
    private void parkTile(ElevatorDeck deck, ParkedBlocks covers, int slot, long pos) {
        World world = deck.world();
        var key = new Slot(deck.pulley(), slot);
        var parts = TILES.computeIfAbsent(world, ignored -> new HashMap<>());
        var tile = parts.computeIfAbsent(key, ignored -> new BlockProp());
        if (covers.park(world, pos, tile)) shown.add(key);
    }

    @Nullable
    ParkedBlocks park(ElevatorDeck deck) {
        var world = deck.world();
        if (!ParkedBlocks.nearby(world, deck.center())) return null;
        var controls = ElevatorStop.at(world, deck.center());
        if (controls == null) return null;
        long pulley = deck.pulley();
        resting.add(pulley);
        var parked = PARKED.computeIfAbsent(world, ignored -> new HashMap<>());
        var covers = parked.computeIfAbsent(pulley, ignored -> new ParkedBlocks());
        var columns = deck.floor().columns();
        for (int bit = columns.nextSetBit(0); bit >= 0; bit = columns.nextSetBit(bit + 1)) {
            long pos = ElevatorDeck.panel(deck.center(), bit);
            if (bit != 4 && !Elevators.PLATFORM.equals(Elevators.id(world, pos))) {
                parkTile(deck, covers, CabinCells.slot(bit, 0), pos);
            }
        }

        var cells = new BitSet();
        if (ElevatorCabin.scan(deck, controls.glue, cells) != null) return covers;
        ItemDisplays.Shown[] pieces = null;
        for (int slot = cells.nextSetBit(9); slot >= 0; slot = cells.nextSetBit(slot + 1)) {
            int layer = CabinCells.layer(slot);
            if (layer == 0) continue;
            long pos = BlockPos.offset(ElevatorDeck.panel(deck.center(), CabinCells.column(slot)), 0, layer, 0);
            var model = MODELS.get(Elevators.id(world, pos));
            if (model == null) {
                parkTile(deck, covers, slot, pos);
                continue;
            }
            if ("Sliding".equals(Elevators.state(world, pos))) Elevators.showState(world, pos, Blocks.DEFAULT_STATE);
            if (ParkedBlocks.skin(world, pos) < 0) continue;
            if (pieces == null) pieces = new ItemDisplays.Shown[Math.max(27, cells.length() - 9)];
            pieces[slot - 9] = placed(model, pos, BlockPos.y(pos) + .5);
        }
        if (pieces != null) {
            moving.add(pulley);
            FRAMES.show(world, pulley, pieces);
            for (int i = 0; i < pieces.length; i++) {
                if (pieces[i] == null) continue;
                int slot = i + 9;
                long pos = BlockPos.offset(ElevatorDeck.panel(deck.center(), CabinCells.column(slot)), 0, CabinCells.layer(slot), 0);
                covers.add(world, pos, ParkedBlocks.skin(world, pos), FRAMES.live(world, pulley, i));
            }
        }
        return covers;
    }

    void show(ElevatorDeck deck, Elevator lift, LongOpenHashSet masked) {
        if (lift.bonded < 0 || lift.bonded == 0 && lift.extension.isEmpty()) return;
        World world = deck.world();
        var body = new CabinWalls();
        ItemDisplays.Shown[] pieces = null;
        var cells = (java.util.BitSet) lift.extension.clone();
        CabinCells.readCore(cells, (long) lift.bonded << 9);
        for (int slot = cells.nextSetBit(9); slot >= 0; slot = cells.nextSetBit(slot + 1)) {
            int layer = CabinCells.layer(slot) - 1;
            if (layer == -1) continue;
            long panel = ElevatorDeck.panel(deck.center(), CabinCells.column(slot));
            long pos = BlockPos.offset(panel, 0, layer + 1, 0);
            String name = Elevators.id(world, pos);
            double y = lift.height() + layer + .5;
            if (Elevators.PLATFORM.equals(name)) {
                var stop = ElevatorStop.at(world, pos);
                if (stop != null && stop.carrier == deck.pulley() && stop.layer == layer + 1
                    && !stop.original.isEmpty() && "Sliding".equals(Elevators.state(world, pos))
                    && tile(world, deck.pulley(), slot, pos, y, stop)) {
                    masked.add(pos);
                    body.add(pos, stop.original, stop.rotation, slot);
                }
                continue;
            }
            ItemStack model = MODELS.get(name);
            if (model == null) {
                // Keep real storage, tool and gate components in their cells. The viewer mask and
                // moving hull follow the native model, including the whole footprint of a door.
                int x = BlockPos.x(pos), h = BlockPos.y(pos), z = BlockPos.z(pos);
                if (Blocks.origin(world, x, h, z) != pos) continue;
                var type = Elevators.type(world, pos);
                if (type == null) continue;
                String material = MountedControl.handles(name) ? name : type.getId();
                int rotation = Blocks.rotation(world, x, h, z).index();
                if (tile(world, deck.pulley(), slot, pos, y, material, rotation)) {
                    masked.add(pos);
                    body.add(pos, material, rotation, slot);
                }
                continue;
            }
            if (!Elevators.showState(world, pos, "Sliding")) continue;
            hidden.add(pos);
            body.add(pos, name, Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).index(), slot);
            if (pieces == null) pieces = new ItemDisplays.Shown[Math.max(27, cells.length() - 9)];
            pieces[slot - 9] = placed(model, pos, y);
        }
        body.show(deck, lift.height(), walls);
        if (pieces != null) {
            moving.add(deck.pulley());
            FRAMES.show(world, deck.pulley(), pieces);
        }
    }

    void finish(World world) {
        CabinWalls.finish(world, walls);
        var parked = PARKED.get(world);
        if (parked != null) {
            parked.entrySet().removeIf(entry -> {
                if (resting.contains(entry.getKey().longValue())) {
                    entry.getValue().finish(world);
                    return false;
                }
                entry.getValue().remove(world);
                return true;
            });
            if (parked.isEmpty()) PARKED.remove(world);
        }
        var last = PREVIOUS.put(world, hidden);
        if (last != null) {
            for (long pos : last) {
                if (hidden.contains(pos)) continue;
                // The last integral move may have landed this same tick, one cell above or below.
                for (int dy = -1; dy <= 1; ++dy) {
                    long end = BlockPos.offset(pos, 0, dy, 0);
                    if (!hidden.contains(end) && "Sliding".equals(Elevators.state(world, end))
                        && MODELS.containsKey(Elevators.id(world, end))) {
                        Elevators.showState(world, end, Blocks.DEFAULT_STATE);
                    }
                }
            }
        }
        FRAMES.keep(world, moving.toLongArray());
        var tiles = TILES.get(world);
        if (tiles != null) {
            tiles.entrySet().removeIf(entry -> {
                if (shown.contains(entry.getKey())) return false;
                entry.getValue().remove(world);
                return true;
            });
            if (tiles.isEmpty()) TILES.remove(world);
        }
    }
}
