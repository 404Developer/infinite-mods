package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * "Circuitry_Battery": the screen a battery opens when used. It shows the energy the battery holds,
 * how fast that goes in and out, and what each of its sides does, which a click on one changes.
 */
public final class BatteryPage extends BlockScreen {
    public static final String ID = "Circuitry_Battery";

    /** The parts of a digit on the display that are lit for each number: all seven are A to G. */
    private static final List<String> LIT = List.of("ABCDEF", "BC", "ABDEG", "ABCDG", "BCFG", "ACDFG", "ACDEFG", "ABC", "ABCDEFG", "ABCDFG");
    private static final String PARTS = "ABCDEFG";
    /** How many digits the display has. */
    private static final int DIGITS = 6;

    /** Which way each side on the screen faces, by what its button is called. */
    private final Map<String, Direction> sides;

    private BatteryPage(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block, @Nonnull Map<String, Direction> sides) {
        super(player, world, block, "Pages/Infinite/Circuitry_Battery.ui");
        this.sides = sides;
    }

    /** The screen for the block a player used, or null (and nothing opens) if it's no battery. */
    @Nullable
    public static BatteryPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) {
            return null;
        }
        Store<ChunkStore> store = block.getStore();
        Vector3i pos = BlockEntities.position(block, store);
        World world = store.getExternalData().getWorld();
        if (pos == null || Batteries.at(world, pos.x, pos.y, pos.z) == null) {
            return null;
        }
        return new BatteryPage(player, world, pos, sides(look(player)));
    }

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

    @Override
    protected boolean isThere() {
        return Batteries.at(world, x, y, z) != null;
    }

    @Nonnull
    @Override
    protected Collection<String> buttons() {
        return sides.keySet();
    }

    @Override
    protected void click(@Nonnull String button) {
        Direction side = sides.get(button);
        if (side != null) {
            BlockSides.nextEnergy(world, x, y, z, side);
        }
    }

    @Override
    protected void show(@Nonnull View view) {
        Battery battery = Batteries.at(world, x, y, z);
        view.text("#Capacity", "/ " + Format.number(battery.getCapacity()) + " E");
        view.text("#In", Format.number(battery.inPerTick()) + " E per tick");
        view.text("#Out", Format.number(battery.outPerTick()) + " E per tick");
        sides.forEach((button, side) -> {
            SideMode mode = BlockSides.energy(world, x, y, z, side);
            view.visible("#" + button + " #Import", mode == SideMode.IMPORT);
            view.visible("#" + button + " #Export", mode == SideMode.EXPORT);
            view.visible("#" + button + " #Off", mode == SideMode.OFF);
            view.text("#" + button + " #Joined", joined(side));
        });
    }

    /** Shows how much energy the battery holds. */
    @Override
    protected void showLive(@Nonnull View view) {
        Battery battery = Batteries.at(world, x, y, z);
        showDigits(view, battery.getAmount());
        int lit = Batteries.cells(battery.getAmount(), battery.getCapacity());
        for (int cell = 1; cell <= Batteries.CELLS; cell++) {
            view.visible("#Cell" + cell, cell <= lit);
        }
    }

    /** Shows a number on the display, its last digit in the last place. */
    private static void showDigits(View view, long number) {
        long left = number;
        for (int place = DIGITS; place >= 1; place--) {
            String lit = left == 0 && place < DIGITS ? "" : LIT.get((int) (left % 10));
            for (int part = 0; part < PARTS.length(); part++) {
                String name = PARTS.substring(part, part + 1);
                view.visible("#Digit" + place + " #" + name, lit.contains(name));
            }
            left /= 10;
        }
        view.visible("#Comma", number >= 1000);
    }

    /** What's joined to a side: the name of the block there, if it has energy. */
    private String joined(Direction side) {
        int nx = x + side.dx;
        int ny = y + side.dy;
        int nz = z + side.dz;
        if (!EnergyLookup.connects(world, nx, ny, nz, side.opposite())) {
            return "";
        }
        BlockType type = Blocks.withoutState(Blocks.type(world, nx, ny, nz));
        return type == null || type.getItem() == null ? "" : Format.name(type.getItem(), playerRef.getLanguage());
    }
}
