package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * "Circuitry_Battery": the screen a battery opens when used. It shows the energy the battery holds,
 * how fast that goes in and out, and what each of its sides does, which a click on one changes.
 */
public final class BatteryPage extends InteractiveCustomUIPage<BatteryPage.Click> {
    public static final String ID = "Circuitry_Battery";
    private static final String LAYOUT = "Pages/Infinite/Circuitry_Battery.ui";
    /** How often it's brought up to date, in ticks. */
    private static final int UPDATE_EVERY = 30;

    /** All those that players have open. */
    private static final Set<BatteryPage> OPEN = ConcurrentHashMap.newKeySet();

    private final World world;
    private final int x;
    private final int y;
    private final int z;
    /** Which way each side on the screen faces, by what it's called there. */
    private final Map<String, Direction> sides;
    /** What the screen shows, so that only what changes is sent. */
    private final Map<String, Object> shown = new HashMap<>();
    private int ticks;

    private BatteryPage(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos, @Nonnull Map<String, Direction> sides) {
        super(player, CustomPageLifetime.CanDismissOrCloseThroughInteraction, Click.CODEC);
        this.world = world;
        this.x = pos.x;
        this.y = pos.y;
        this.z = pos.z;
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

    /** What the sides of a block are to someone who looks at it this way, by what the screen calls them. */
    @Nonnull
    public static Map<String, Direction> sides(@Nonnull Direction look) {
        Direction right = Direction.of(-look.dz, 0, look.dx);
        return Map.of(
            "Top", Direction.UP,
            "Bottom", Direction.DOWN,
            "Front", look.opposite(),
            "Back", look,
            "Left", right.opposite(),
            "Right", right
        );
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder ui, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        ui.append(LAYOUT);
        shown.clear();
        show(ui);
        for (String side : sides.keySet()) {
            events.addEventBinding(CustomUIEventBindingType.Activating, element(side), EventData.of(Click.SIDE, side));
        }
        OPEN.add(this);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Click click) {
        Direction side = sides.get(click.side);
        world.execute(() -> {
            if (Batteries.at(world, x, y, z) == null) {
                close(); // the battery was broken while the screen was open
                return;
            }
            if (side != null) {
                BlockSides.nextEnergy(world, x, y, z, side);
            }
            UICommandBuilder ui = new UICommandBuilder();
            show(ui);
            sendUpdate(ui); // every click gets an answer, which also lets the screen take the next
        });
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        OPEN.remove(this);
        super.onDismiss(ref, store);
    }

    /** Once a tick: brings the screens open in a world up to date, each once a second. */
    public static void tick(@Nonnull World world) {
        for (BatteryPage page : OPEN) {
            if (page.world == world && ++page.ticks % UPDATE_EVERY == 0) {
                page.update();
            }
        }
    }

    private void update() {
        if (!isOpen()) {
            OPEN.remove(this);
        } else if (Batteries.at(world, x, y, z) == null) {
            OPEN.remove(this);
            close();
        } else {
            UICommandBuilder ui = new UICommandBuilder();
            if (show(ui)) {
                sendUpdate(ui);
            }
        }
    }

    /** Whether its player still has it open, in this world. */
    private boolean isOpen() {
        Ref<EntityStore> ref = playerRef.getReference();
        if (!playerRef.isValid() || ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world) {
            return false;
        }
        Player player = ref.getStore().getComponent(ref, Player.getComponentType());
        return player != null && player.getPageManager().getCustomPage() == this;
    }

    /** Shows everything that isn't as it was when last shown; returns whether anything is. */
    private boolean show(@Nonnull UICommandBuilder ui) {
        Battery battery = Batteries.at(world, x, y, z);
        if (battery == null) {
            return false;
        }
        boolean changed = set(ui, "#Amount.Text", Format.number(battery.getAmount()) + " / " + Format.number(battery.getCapacity()) + " E");
        changed |= set(ui, "#In.Text", Format.number(battery.inPerTick()) + " E per tick");
        changed |= set(ui, "#Out.Text", Format.number(battery.outPerTick()) + " E per tick");
        int lit = Batteries.cells(battery.getAmount(), battery.getCapacity());
        for (int cell = 1; cell <= Batteries.CELLS; cell++) {
            changed |= set(ui, "#Cell" + cell + " #Lit.Visible", cell <= lit);
        }
        for (Map.Entry<String, Direction> side : sides.entrySet()) {
            String element = element(side.getKey());
            SideMode mode = BlockSides.energy(world, x, y, z, side.getValue());
            changed |= set(ui, element + " #Import.Visible", mode == SideMode.IMPORT);
            changed |= set(ui, element + " #Export.Visible", mode == SideMode.EXPORT);
            changed |= set(ui, element + " #Off.Visible", mode == SideMode.OFF);
            changed |= set(ui, element + " #Joined.Text", joined(side.getValue()));
        }
        return changed;
    }

    private boolean set(UICommandBuilder ui, String property, String value) {
        if (value.equals(shown.put(property, value))) {
            return false;
        }
        ui.set(property, value);
        return true;
    }

    private boolean set(UICommandBuilder ui, String property, boolean value) {
        if (Boolean.valueOf(value).equals(shown.put(property, value))) {
            return false;
        }
        ui.set(property, value);
        return true;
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

    /** The button for a side. */
    private static String element(String side) {
        return "#" + side + "Side";
    }

    /** A click on a side: {"Side": "Top"}. */
    public static final class Click {
        static final String SIDE = "Side";

        public static final BuilderCodec<Click> CODEC = BuilderCodec.builder(Click.class, Click::new)
            .append(new KeyedCodec<>(SIDE, Codec.STRING), (c, v) -> c.side = v, c -> c.side)
            .add()
            .build();

        private String side = "";
    }
}
