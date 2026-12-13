package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSounds;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.Bits;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A sideways saw cuts only the tree at its face. Hytale handles the unsupported crown and its drops. */
public final class Saws {
    private static ComponentType<ChunkStore, Saw> type;
    private final BlockTracker saws;
    private final ItemDisplays displays = new ItemDisplays();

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
        return id.startsWith("Plant_Leaves_") || id.startsWith("Wood_")
            && (id.endsWith("_Trunk") || id.endsWith("_Trunk_Full") || id.endsWith("_Roots") || id.contains("_Branch_"));
    }

    public void tick(World world) {
        long[] positions = saws.positions(world);
        displays.keep(world, positions);
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            Saw saw = at(world, x, y, z);
            Direction face = Drills.front(world, x, y, z);
            if (saw == null || face == null) {
                continue;
            }
            float signed = KineticNetworks.of(world).speed(x, y, z);
            float rpm = Math.abs(signed);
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
                            Drills.step(world, drive, x, y, z, bx, y, bz, rpm);
                            KineticSounds.of(world).working(x, y, z);
                        } else {
                            drive.working = null;
                            drive.progress = 0;
                            drive.wait = Drills.IDLE;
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
            ItemStack item = saw.first();
            if (item != null && out != null) {
                double offset = saw.offset(item);
                Vector3d at = new Vector3d(x + .5 + offset * out.dx, y + .85, z + .5 + offset * out.dz);
                displays.show(world, pos, new ItemDisplays.Shown(item, at, 0, .55f));
            } else {
                displays.show(world, pos);
            }
        }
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
            Bits.spawn(world, "Kinetic_Saw", new Vector3d(x + .5, y + .86, z + .5), entering);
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
    public static ItemPort port(World world, int x, int y, int z, @Nullable Direction side) {
        Saw saw = at(world, x, y, z);
        if (saw == null || Drills.front(world, x, y, z) != Direction.UP) {
            return null;
        }
        return new Feed(world, x, y, z, saw);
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

    public static int use(World world, Vector3i p, @Nullable ItemStack held, List<ItemStack> taken) {
        Saw saw = at(world, p.x, p.y, p.z);
        if (saw == null || Drills.front(world, p.x, p.y, p.z) != Direction.UP) {
            return 0;
        }
        int put = saw.insert(held, false);
        if (put == 0 && ItemStack.isEmpty(held)) {
            taken.addAll(saw.contents());
            saw.load.clear();
        }
        if (put > 0 || !taken.isEmpty()) {
            BlockEntities.markChanged(world, p.x, p.y, p.z);
        }
        return put;
    }

    public static void inspect(World world, int x, int y, int z, List<String> lines) {
        Saw saw = at(world, x, y, z);
        if (saw == null) {
            return;
        }
        Direction face = Drills.front(world, x, y, z);
        if (face == Direction.UP) {
            float rpm = KineticNetworks.of(world).speed(x, y, z);
            lines.add("Saw table: " + (saw.load.isEmpty() ? "ready" : saw.cut ? "unloading" : "feeding")
                + ", output " + exit(world, x, y, z, rpm));
        } else if (face == Direction.DOWN) {
            lines.add("Saw: turn it sideways for trees or face up to cut items");
        } else {
            lines.add("Tree saw: " + saw.drive.progress * 10 + "% through");
        }
    }
}
