package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import com.hytaleinfinite.kinetic.mobile.WorkshopDrops;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Each tick: every turning drill works at the block in front of it, in blows that each take it a
 * tenth or more of the way through. The faster it turns, the sooner each blow follows the last, and
 * the further a blow goes through a soft block; through the tenth, the block breaks as it would for
 * a player's tool. It hurts whoever walks into its bit, the harder the faster it turns.
 */
public final class Drills {
    /** A drill works in steps of a twentieth of a second, whatever the world's tick rate. */
    static final double STEP = 1 / 20.0;
    /** How far a drill has to go through a block, in blows of a tenth of the way. */
    static final int THROUGH = 10;
    /** A drill's wait while there's nothing in front of it to break. */
    static final int IDLE = -1;
    /** A drill's strength is its speed over this many RPM: see {@link #step}. */
    static final float RPM_PER_STRENGTH = 100;
    /** How many steps apart it hurts whoever's in its way. */
    static final int HURT_EVERY = 10;
    /** The cause it hurts with: its death message says a drill did it. */
    public static final String CAUSE = "Kinetic_Drill";
    /** A player's health: what it takes to kill one outright. */
    static final float HEALTH = 100;
    /** How far in from its block's sides whoever's in its way must be to be hurt. */
    private static final double INSET = 0.1;

    private static ComponentType<ChunkStore, Drill> type;

    private final BlockTracker drills;

    public Drills(@Nonnull ComponentType<ChunkStore, Drill> componentType, @Nonnull BlockTracker drills) {
        type = componentType;
        this.drills = drills;
    }

    /** The drill at a block, or null if there's none. */
    @Nullable
    public static Drill at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    /** Which way the drill at a block faces, or null if it isn't a kinetic block. */
    @Nullable
    static Direction front(@Nonnull World world, int x, int y, int z) {
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, y, z));
        return block == null ? null : block.front(Blocks.rotation(world, x, y, z));
    }

    public void tick(@Nonnull World world) {
        long[] positions = drills.positions(world);
        if (positions.length == 0) {
            return;
        }
        KineticNetworks networks = KineticNetworks.of(world);
        double seconds = 1.0 / Math.max(1, world.getTps());
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Drill drill = at(world, x, y, z);
            float rpm = Math.abs(networks.speed(x, y, z));
            Direction front = drill == null || rpm == 0 ? null : front(world, x, y, z);
            if (front == null || SignalInputs.level(world, x, y, z) > 0) {
                continue;
            }
            drill.since += seconds;
            boolean changed = false;
            while (drill.since >= STEP) {
                drill.since -= STEP;
                changed |= step(world, drill, x, y, z, x + front.dx, y + front.dy, z + front.dz, rpm, false);
                if (--drill.hurting <= 0) {
                    drill.hurting = HURT_EVERY;
                    hurt(world, x, y, z, rpm, CAUSE);
                }
            }
            if (changed) {
                BlockEntities.markChanged(world, x, y, z);
            }
        }
    }

    /**
     * One step of a drill at the block in front of it: a blow, if it's due and there's something
     * to break; else a step nearer one. A blow goes a tenth of the way through, or as many tenths
     * as the drill's strength (its RPM over {@link #RPM_PER_STRENGTH}) is times the block's
     * hardness; the next follows as many steps after it as the hardness is times the strength.
     * Returns whether it changed what it keeps.
     */
    static boolean step(World world, Drill drill, int x, int y, int z, int bx, int by, int bz, float rpm, boolean saw) {
        BlockType block = Blocks.type(world, bx, by, bz);
        if (block == null) return false;
        float hardness = BlockBreaking.hardness(block);
        long at = BlockPos.pack(bx, by, bz);
        if (hardness < 0 || !drill.material.isEmpty() && !drill.material.equals(Blocks.withoutState(block).getId())) {
            return drill.reset();
        }
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(block)
                || Blocks.base(world, bx, by, bz) != at || KineticNetworks.of(world).isSwept(bx, by, bz)
                || Bonds.group(world, at).length > 1) return drill.reset();
        if (drill.cutAt != at || !drill.target.equals(block.getId())) {
            drill.progress = 0;
            drill.hold = null;
            if (!drill.target.isEmpty()) drill.wait = 0;
            drill.target = block.getId();
            drill.cutAt = at;
        }
        if (drill.wait == IDLE) {
            drill.wait = 1;
        }
        if (drill.wait-- > 0) {
            return true;
        }
        float strength = rpm / RPM_PER_STRENGTH;
        int tenths = hardness == 0 ? THROUGH : (int) Math.min(THROUGH, strength / hardness);
        drill.progress += Math.clamp(tenths, 1, THROUGH - drill.progress);
        if (drill.progress >= THROUGH) {
            boolean done = saw ? TreeFelling.cut(world, at, drill)
                : !BlockMotion.occupied(world, at) && !BlockMotion.occupied(world, BlockPos.offset(at, Direction.UP))
                    && breakMaterial(world, at, block, bx, by, bz);
            if (!done) {
                // Hold the final stroke while the target or its support is occupied.
                drill.progress = THROUGH - 1;
                drill.wait = 4;
                return true;
            }
            drill.reset();
            return true;
        }
        BlockBreaking.hitSound(world, block, x + 0.5, y + 0.5, z + 0.5);
        drill.wait = (int) Math.min(Integer.MAX_VALUE, hardness / strength);
        if (saw || !renewable(world, block, bx, by, bz) || outlet(world, bx, by, bz) == null)
            BlockBreaking.crack(world, bx, by, bz, drill.progress / (float) THROUGH);
        return true;
    }

    /** Both liquids must still border the same regenerating stone at the end of every stroke. */
    private static boolean renewable(World world, BlockType block, int x, int y, int z) {
        String id = block.getId();
        if (!id.equals("Rock_Stone") && !id.equals("Rock_Stone_Cobble")) return false;
        boolean water = false, lava = false;
        for (var side : Direction.ALL) {
            if (side == Direction.DOWN) continue;
            var fluid = Fluids.fluid(world, x + side.dx, y + side.dy, z + side.dz);
            water |= Fluids.isWater(fluid);
            lava |= "Lava".equals(WorldLiquids.liquid(fluid));
            if (water && lava) return true;
        }
        return false;
    }

    @Nullable
    private static ItemPort outlet(World world, int x, int y, int z) {
        if (Blocks.sectionRef(world, x, y + 1, z) != null) {
            var chute = Chutes.at(world, x, y + 1, z);
            if (chute != null && chute.rising()) {
                var lift = ItemLookup.find(world, x, y + 1, z, Direction.DOWN);
                if (lift != null && lift.canInsert()) return lift;
            }
        }
        if (y <= 0 || Blocks.sectionRef(world, x, y - 1, z) == null) return null;
        var below = ItemLookup.find(world, x, y - 1, z, Direction.UP);
        return below != null && below.canInsert() ? below : null;
    }

    /** Preserve the reaction while a generator is running. Ordinary blocks are still mined once. */
    private static boolean breakMaterial(World world, long at, BlockType block, int x, int y, int z) {
        boolean generator = switch (Blocks.withoutState(block).getId()) {
            case "Rock_Stone", "Rock_Stone_Cobble", "Rock_Calcite", "Rock_Volcanic", "Rock_Magma_Cooled" -> true;
            default -> false;
        };
        var to = generator ? outlet(world, x, y, z) : null;
        if (to != null) {
            if (!renewable(world, block, x, y, z)) return WorkshopDrops.drill(world, at, block, to);
            for (var drop : BlockBreaking.drops(block, block.getId())) {
                int left = drop.getQuantity() - to.insert(drop, false);
                if (left > 0) DroppedItems.scatter(world, x, y, z, List.of(drop.withQuantity(left)));
            }
            BlockBreaking.hitSound(world, block, x + .5, y + .5, z + .5);
            return true;
        }
        return BlockBreaking.shatter(world, x, y, z);
    }

    /**
     * How much a drill turning so fast hurts whoever's in its way each time it does: a twentieth of
     * a player's health at least, half of it at most, rising with its speed.
     */
    public static float harm(float rpm) {
        double tenths = Math.min(rpm / 16, 2) + Math.min(rpm / 32, 4) + Math.min(rpm / 64, 4);
        return (float) Math.clamp(tenths, 1, 10) * HEALTH / 20;
    }

    /** Hurts the players and creatures in the drill's block, as they reach its bit. */
    static void hurt(World world, int x, int y, int z, float rpm, String cause) {
        List<Ref<EntityStore>> inWay = Creatures.touching(world, new Vector3d(x + INSET, y + INSET, z + INSET),
            new Vector3d(x + 1 - INSET, y + 1 - INSET, z + 1 - INSET));
        for (Ref<EntityStore> ref : inWay) {
            Creatures.hurt(world, ref, cause, harm(rpm));
        }
    }

    /** What the probe says of a drill. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Drill drill = at(world, x, y, z);
        if (drill == null) {
            return;
        }
        float rpm = Math.abs(KineticNetworks.of(world).speed(x, y, z));
        Direction front = front(world, x, y, z);
        float hardness = front == null ? BlockBreaking.UNBREAKABLE : BlockBreaking.hardness(world, x + front.dx, y + front.dy, z + front.dz);
        if (!drill.material.isEmpty()) {
            lines.add("Repeat only · " + drill.material.replace('_', ' ') + " · wrench to clear");
        }
        if (SignalInputs.level(world, x, y, z) > 0) {
            lines.add("Drill paused by signal");
        } else if (front != null && !drill.material.isEmpty() && !matches(world, x, y, z, front, drill)) {
            lines.add("Waiting for the selected material");
        } else if (rpm == 0) {
            lines.add("Drill: still");
        } else if (hardness < 0) {
            lines.add("Drill: nothing in front of it to break");
        } else {
            lines.add("Drill: " + drill.progress * (100 / THROUGH) + "% through, " + Format.number(seconds(hardness, rpm)) + " s a block");
        }
    }

    private static boolean matches(World world, int x, int y, int z, Direction front, Drill drill) {
        var block = Blocks.withoutState(Blocks.type(world, x + front.dx, y + front.dy, z + front.dz));
        return block != null && drill.material.equals(block.getId());
    }

    /** Lock a continuous feed to the material at the bit. The sample remains in the world. */
    public static boolean sample(World world, int x, int y, int z) {
        if (!world.isInThread()) return false;
        Drill drill = at(world, x, y, z);
        Direction front = front(world, x, y, z);
        if (drill == null || front == null) return false;
        if (!drill.material.isEmpty()) {
            drill.material = "";
        } else {
            var block = Blocks.withoutState(Blocks.type(world, x + front.dx, y + front.dy, z + front.dz));
            if (BlockBreaking.hardness(block) < 0) return false;
            drill.material = block.getId();
        }
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    /** How long a drill turning so fast takes to break a block so hard, in seconds. */
    static float seconds(float hardness, float rpm) {
        float strength = rpm / RPM_PER_STRENGTH;
        if (hardness <= 0) {
            return (float) STEP;
        }
        int tenths = (int) Math.clamp(strength / hardness, 1, THROUGH);
        int blows = (THROUGH + tenths - 1) / tenths;
        int apart = (int) Math.min(Integer.MAX_VALUE / 2, hardness / strength) + 1;
        return (float) (blows * apart * STEP);
    }
}
