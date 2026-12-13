package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.stream.LongStream;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * The screen of a block that holds energy. It shows how much, on a display, and what each of the
 * block's sides does, which a click on one changes.
 *
 * @param <T> what the block holds its energy in
 */
abstract class EnergyScreen<T extends EnergyStorage> extends BlockScreen {
    /** The parts of a digit on the display that are lit for each number: all seven are A to G. */
    private static final List<String> LIT = List.of("ABCDEF", "BC", "ABDEG", "ABCDG", "BCFG", "ACDFG", "ACDEFG", "ABC", "ABCDEFG", "ABCDFG");
    private static final String PARTS = "ABCDEFG";
    /** Where its texts are, in circuitry.lang. */
    private static final String TEXTS = "circuitry.customUI.";

    /** Finds what a block holds its energy in; null if there's no such block. */
    @FunctionalInterface
    interface Finder<T> {
        @Nullable
        T at(@Nonnull World world, int x, int y, int z);
    }

    private final Finder<T> finder;
    /** How many digits the display has. */
    private final int digits;
    /** Which way each side on the screen faces, by what its button is called. */
    private final Map<String, Direction> sides;

    EnergyScreen(
        @Nonnull PlayerRef player,
        @Nonnull World world,
        @Nonnull Vector3i block,
        @Nonnull String layout,
        int digits,
        @Nonnull Finder<T> finder
    ) {
        super(player, world, block, "Pages/Infinite/" + layout + ".ui");
        this.finder = finder;
        this.digits = digits;
        this.sides = sides(look(player));
    }

    /** A screen for the block a player used, or null (and nothing opens) if it's none that has it. */
    @Nullable
    static <S> S open(@Nullable Ref<ChunkStore> block, @Nonnull Finder<?> finder, @Nonnull BiFunction<World, Vector3i, S> screen) {
        if (block == null || !block.isValid()) {
            return null;
        }
        Store<ChunkStore> store = block.getStore();
        Vector3i pos = BlockEntities.position(block, store);
        World world = store.getExternalData().getWorld();
        return pos == null || finder.at(world, pos.x, pos.y, pos.z) == null ? null : screen.apply(world, pos);
    }

    /** What the block holds its energy in; null if it's gone. */
    protected final T block() {
        return finder.at(world, x, y, z);
    }

    @Override
    protected final boolean isThere() {
        return block() != null && Assemblies.isReady(world, x, y, z);
    }

    /** One of the mod's texts, in the player's language. */
    @Nonnull
    protected final String words(@Nonnull String key) {
        return Objects.requireNonNullElse(I18nModule.get().getMessage(playerRef.getLanguage(), TEXTS + key), key);
    }

    // --- the block's sides --------------------------------------------------------------------

    /** The way a player looks, on the level. */
    private static Direction look(PlayerRef player) {
        Ref<EntityStore> entity = player.getReference();
        HeadRotation head = entity == null || !entity.isValid()
            ? null
            : entity.getStore().getComponent(entity, HeadRotation.getComponentType());
        if (head == null) {
            return Direction.NORTH;
        }
        Vector3d way = new Vector3d(head.getDirection());
        if (Math.abs(way.x) > Math.abs(way.z)) {
            return way.x > 0 ? Direction.EAST : Direction.WEST;
        }
        return way.z > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    /** What the sides of a block are to someone who looks at it this way, by what their buttons are called. */
    @Nonnull
    public static Map<String, Direction> sides(@Nonnull Direction look) {
        Direction right = Direction.of(-look.dz, 0, look.dx);
        return Map.of(
            "TopSide", Direction.UP,
            "BottomSide", Direction.DOWN,
            "FrontSide", look.opposite(),
            "BackSide", look,
            "LeftSide", right.opposite(),
            "RightSide", right
        );
    }

    @Nonnull
    @Override
    protected final Collection<String> buttons() {
        return sides.keySet();
    }

    @Override
    protected final void click(@Nonnull String button) {
        Direction side = sides.get(button);
        if (side != null) {
            BlockSides.nextEnergy(world, x, y, z, side);
        }
    }

    /** What's joined to a side: the name of the block there, if it has energy. */
    private String joined(Direction side) {
        long[] spaces = Blocks.spaces(world, x, y, z);
        for (long space : spaces) {
            long next = BlockPos.offset(space, side);
            if (LongStream.of(spaces).anyMatch(own -> own == next)) {
                continue;
            }
            int nx = BlockPos.x(next);
            int ny = BlockPos.y(next);
            int nz = BlockPos.z(next);
            BlockType type = Blocks.withoutState(Blocks.type(world, nx, ny, nz));
            if (type != null && type.getItem() != null && EnergyLookup.connects(world, nx, ny, nz, side.opposite())) {
                return Format.name(type.getItem(), playerRef.getLanguage());
            }
        }
        return "";
    }

    // --- what it shows ------------------------------------------------------------------------

    @Override
    protected void show(@Nonnull View view) {
        view.text("#Capacity", "/ " + Format.number(block().getCapacity()) + " E");
        sides.forEach((button, side) -> {
            SideMode mode = BlockSides.energy(world, x, y, z, side);
            view.visible("#" + button + " #Import", mode == SideMode.IMPORT);
            view.visible("#" + button + " #Export", mode == SideMode.EXPORT);
            view.visible("#" + button + " #Both", mode == SideMode.BOTH);
            view.visible("#" + button + " #Off", mode == SideMode.OFF);
            view.text("#" + button + " #Joined", joined(side));
        });
    }

    /** Shows how much energy the block holds. */
    @Override
    protected void showLive(@Nonnull View view) {
        showDigits(view, block().getAmount());
    }

    /** Shows a number on the display, its last digit in the last place. */
    private void showDigits(View view, long number) {
        long left = number;
        for (int place = digits; place >= 1; place--) {
            String lit = left == 0 && place < digits ? "" : LIT.get((int) (left % 10));
            for (int part = 0; part < PARTS.length(); part++) {
                String name = PARTS.substring(part, part + 1);
                view.visible("#Digit" + place + " #" + name, lit.contains(name));
            }
            left /= 10;
        }
        view.visible("#Comma", number >= 1000);
        if (digits > 6) {
            view.visible("#Comma2", number >= 1_000_000);
        }
    }

    /** Shows how fast energy goes somewhere. */
    protected static void showRate(@Nonnull View view, @Nonnull String element, float perTick) {
        view.text(element, Format.number(perTick) + " E per tick");
    }

    protected static final int TOP_FRAMES = 16;

    /** A running drive keeps its speed across consecutive recipes, even with the screen closed. */
    protected final int driveFrame() {
        return (int) (world.getTick() / 2 % TOP_FRAMES) + 1;
    }

    /** The strip above the nameplate has a separate unlit, parked pose at zero. */
    protected static void showTop(@Nonnull View view, int frame) {
        view.visible("#TopIdle", frame == 0);
        showOne(view, "#Top", TOP_FRAMES, frame);
    }

    /** Shows one of some pictures, whose names are all this and a number from 1, or none of them for 0. */
    protected static void showOne(@Nonnull View view, @Nonnull String pictures, int count, int shown) {
        for (int picture = 1; picture <= count; picture++) {
            view.visible(pictures + picture, picture == shown);
        }
    }

    /** Lights the first so many of a row of parts, whose names are all this and a number from 1. */
    protected static void showLit(@Nonnull View view, @Nonnull String parts, int count, int lit) {
        for (int part = 1; part <= count; part++) {
            view.visible(parts + part, part <= lit);
        }
    }
}
