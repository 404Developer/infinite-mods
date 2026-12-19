package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSounds;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.Bits;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A sideways saw cuts the tree at its face. An upright saw feeds items across the blade. */
public final class Saws {
    private static final ItemDisplays DISPLAYS = new ItemDisplays();
    private static ComponentType<ChunkStore, Saw> type;
    private final BlockTracker saws;

    public Saws(ComponentType<ChunkStore, Saw> component, BlockTracker saws) {
        type = component;
        this.saws = saws;
    }

    @Nullable
    public static Saw at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    private static boolean timber(@Nullable BlockType block) {
        BlockType base = Blocks.withoutState(block);
        if (base == null) {
            return false;
        }
        String id = base.getId();
        return SawPlants.accepts(block) || id.startsWith("Plant_Leaves_") || id.startsWith("Wood_")
            && (id.endsWith("_Trunk") || id.endsWith("_Trunk_Full") || id.endsWith("_Roots") || id.contains("_Branch_"));
    }

    public void tick(World world) {
        long[] positions = saws.positions(world);
        DISPLAYS.keep(world, positions);
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            Saw saw = at(world, x, y, z);
            Direction face = Drills.front(world, x, y, z);
            if (saw == null || face == null) {
                DISPLAYS.show(world, pos);
                continue;
            }
            float signed = KineticNetworks.of(world).speed(x, y, z);
            float rpm = SignalInputs.level(world, x, y, z) == 0 ? Math.abs(signed) : 0;
            Direction out = face == Direction.UP ? exit(world, x, y, z, signed) : null;
            boolean changed = false;
            if (out != null && saw.load.isEmpty() && Math.floorMod(world.getTick() + pos, 5) == 0) {
                changed = DroppedItems.collect(world, new Vector3d(x, y + .65, z), new Vector3d(x + 1, y + 1.3, z + 1),
                    new Feed(world, x, y, z, saw)) > 0;
            }
            Drill drive = saw.drive;
            if (rpm > 0) {
                drive.since += 1.0 / Math.max(1, world.getTps());
                while (drive.since >= Drills.STEP) {
                    drive.since -= Drills.STEP;
                    if (out != null && !saw.load.isEmpty()) {
                        changed |= feed(world, saw, x, y, z, rpm, out);
                    } else if (face.dy == 0) {
                        int bx = x + face.dx, bz = z + face.dz;
                        if (timber(Blocks.type(world, bx, y, bz))) {
                            changed |= Drills.step(world, drive, x, y, z, bx, y, bz, rpm, true);
                            KineticSounds.of(world).working(x, y, z);
                        } else {
                            changed |= drive.reset();
                        }
                    }
                    if (--drive.hurting <= 0) {
                        drive.hurting = Drills.HURT_EVERY;
                        Drills.hurt(world, x, y, z, rpm, "Kinetic_Saw");
                    }
                }
            }
            if (changed) {
                BlockEntities.markChanged(world, x, y, z);
            }
            if (out == null) {
                DISPLAYS.show(world, pos);
                continue;
            }
            show(world, pos, saw, x, y, z, out);
        }
    }

    /** Keep the small sample on the outer slide, clear of the moving load even in reverse. */
    private static void show(World world, long pos, Saw saw, int x, int y, int z, Direction out) {
        ItemDisplays.Shown load = null, sample = null;
        ItemStack item = saw.first();
        if (item != null) {
            double offset = saw.offset(item);
            Vector3d at = new Vector3d(x + .5 + offset * out.dx, y + .85, z + .5 + offset * out.dz);
            load = new ItemDisplays.Shown(item, at, 0, .55f);
        }
        if (saw.sample != null && saw.sample.getItem() != null) {
            Vector3i side = Blocks.rotate(Blocks.rotation(world, x, y, z), 1, 0, 0);
            Vector3d at = new Vector3d(x + .5 + side.x * 9 / 32.0, y + 25 / 32.0, z + .5 + side.z * 9 / 32.0);
            sample = new ItemDisplays.Shown(saw.sample, at, 0, .31f);
        }
        DISPLAYS.show(world, pos, load, sample);
    }

    /** The travelling load and the stationary sample, each absent when its spot is empty. */
    public static List<ItemStack> shown(World world, int x, int y, int z) {
        return DISPLAYS.shown(world, x, y, z);
    }

    private static Direction exit(World world, int x, int y, int z, float rpm) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, rpm < 0 ? 1 : -1));
    }

    private static boolean feed(World world, Saw saw, int x, int y, int z, float rpm, Direction out) {
        if (saw.cut && saw.remaining == 0) {
            return deliver(world, saw, x, y, z, out);
        }
        ItemStack entering = saw.first();
        if (saw.advance(rpm)) {
            Bits.spawn(world, "Kinetic_Saw", new Vector3d(x + .5, y + .8125, z + .5), entering);
        }
        KineticSounds.of(world).working(x, y, z);
        if (saw.cut && saw.remaining == 0) {
            deliver(world, saw, x, y, z, out);
        }
        return true;
    }

    private static boolean deliver(World world, Saw saw, int x, int y, int z, Direction out) {
        int bx = x + out.dx, bz = z + out.dz;
        BlockType block = Blocks.type(world, bx, y, bz);
        if (block == null) {
            return false;
        }
        ItemPort next = ItemLookup.find(world, bx, y, bz, out.opposite());
        boolean moved = false;
        for (short slot = 0; slot < saw.load.getCapacity(); slot++) {
            ItemStack stack = saw.load.getItemStack(slot);
            if (ItemStack.isEmpty(stack)) {
                continue;
            }
            if (next != null) {
                int n = next.insert(stack, false);
                if (n == 0) {
                    return moved;
                }
                saw.load.removeItemStackFromSlot(slot, n);
            } else {
                Vector3d at = new Vector3d(x + .5 + .6 * out.dx, y + 1, z + .5 + .6 * out.dz);
                Vector3d speed = new Vector3d(1.25 * out.dx, 2.5, 1.25 * out.dz);
                if (DroppedItems.spawn(world, at, speed, stack) == null) {
                    return moved;
                }
                saw.load.removeItemStackFromSlot(slot);
            }
            moved = true;
        }
        return moved;
    }

    @Nullable
    public static Saw table(World world, int x, int y, int z) {
        Saw saw = at(world, x, y, z);
        return saw != null && Drills.front(world, x, y, z) == Direction.UP ? saw : null;
    }

    @Nullable
    public static ItemPort port(World world, int x, int y, int z, @Nullable Direction side) {
        Saw saw = table(world, x, y, z);
        return saw == null ? null : new Feed(world, x, y, z, saw);
    }

    private record Feed(World world, int x, int y, int z, Saw saw) implements ItemPort {
        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            int n = saw.insert(stack, simulate);
            if (n > 0 && !simulate) {
                BlockEntities.markChanged(world, x, y, z);
            }
            return n;
        }

        @Override
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            if (!saw.cut || saw.remaining > 0) {
                return null;
            }
            ItemStack stack = saw.products().extract(max, filter, simulate);
            if (stack != null && !simulate) {
                BlockEntities.markChanged(world, x, y, z);
            }
            return stack;
        }
    }

    /** Copy a sample's identity without moving either the sample or the current load. */
    public static boolean filter(World world, Vector3i p, @Nullable ItemStack sample) {
        Saw saw = table(world, p.x, p.y, p.z);
        if (saw == null || !saw.setFilter(sample)) {
            return false;
        }
        BlockEntities.markChanged(world, p.x, p.y, p.z);
        return true;
    }

    public static int use(World world, Vector3i p, @Nullable ItemStack held, List<ItemStack> taken) {
        Saw saw = table(world, p.x, p.y, p.z);
        if (saw == null) {
            return 0;
        }
        int put = saw.insert(held, false);
        if (put == 0 && ItemStack.isEmpty(held)) {
            taken.addAll(saw.contents());
            saw.clear();
        }
        if (put > 0 || !taken.isEmpty()) {
            BlockEntities.markChanged(world, p.x, p.y, p.z);
        }
        return put;
    }

    private static String name(String id) {
        Item item = Item.getAssetMap().getAsset(id);
        return item == null ? id : Format.name(item, I18nModule.DEFAULT_LANGUAGE);
    }

    private static void inspectTable(Saw saw, List<String> lines) {
        if (saw.filter().isEmpty()) {
            lines.add("Cuts cycle. Crouch + F with a finished piece or filter card.");
        } else {
            var recipes = saw.choices(null);
            String stock = recipes.stream().map(r -> r.getInput()[0]).map(input -> {
                String kind = input.getItemId() != null ? name(input.getItemId())
                    : input.getResourceTypeId() == null ? null : input.getResourceTypeId().replace('_', ' ');
                return kind == null ? null : (input.getQuantity() > 1 ? input.getQuantity() + " × " : "") + kind;
            }).filter(Objects::nonNull).distinct().limit(3).collect(Collectors.joining(" or "));
            String filter = saw.rule() == null ? name(saw.filter()) : saw.rule().describe();
            lines.add("Filter set to " + filter + " · Crouch + F empty-handed to clear");
            if (saw.mailFilter()) {
                lines.add("Only matching packages open. Other loads pass through unchanged.");
            } else if (recipes.isEmpty()) {
                lines.add("Recipe unavailable. Items pass through unchanged.");
            } else if (!stock.isEmpty()) {
                lines.add("Feed " + stock);
            } else if (saw.filter().startsWith("Kinetic_Stripped_")) {
                lines.add("Feed a matching tree trunk");
            }
        }
        ItemStack load = saw.first();
        if (load == null) {
            return;
        }
        if (saw.cut) {
            lines.add((saw.remaining == 0 ? "Waiting at exit · " : "Leaving · ") + Format.items(load));
        } else if (Parcel.box(load)) {
            var shipment = Parcel.contents(load);
            lines.add(saw.keepSealed ? "Other address · Passing through sealed"
                : shipment.isEmpty() ? "Unreadable package · Passing through sealed"
                : "Opening package · " + shipment.size() + " of " + Parcel.SLOTS + " slots filled");
        } else {
            ItemStack planned = saw.planned();
            lines.add(planned == null ? Format.items(load) + " passes through unchanged"
                : "Cutting " + Format.items(load) + " into " + Format.items(planned));
            if (planned != null && saw.filter().isEmpty()) {
                String others = SawCuts.matching(load, "").stream().map(r -> SawCuts.product(r).getItemId())
                    .filter(id -> !planned.getItemId().equals(id)).distinct().limit(4)
                    .map(Saws::name).collect(Collectors.joining(" · "));
                if (!others.isEmpty()) {
                    lines.add("Other cuts · " + others);
                }
            }
        }
    }

    public static void inspect(World world, int x, int y, int z, List<String> lines) {
        Saw saw = at(world, x, y, z);
        if (saw == null) {
            return;
        }
        Direction face = Drills.front(world, x, y, z);
        if (SignalInputs.level(world, x, y, z) > 0) lines.add("Saw paused by signal");
        if (face == Direction.UP) {
            float rpm = KineticNetworks.of(world).speed(x, y, z);
            lines.add("Saw table: " + (saw.load.isEmpty() ? "ready" : saw.cut ? "unloading" : "feeding")
                + ", output " + exit(world, x, y, z, rpm));
            inspectTable(saw, lines);
        } else if (face == Direction.DOWN) {
            lines.add("Saw: turn it sideways for trees or face up to cut items");
        } else {
            lines.add("Tree saw: " + saw.drive.progress * 10 + "% through");
            if (saw.drive.hold != null && saw.drive.hold.remains(world)) {
                lines.add(saw.drive.hold.message());
            } else if (face != null) {
                long root = BlockPos.pack(x + face.dx, y, z + face.dz);
                int cells = TreeFelling.plan(world, root).length;
                if (cells > 1) lines.add("Whole cut · " + cells + " blocks from the top down");
            }
        }
    }
}
