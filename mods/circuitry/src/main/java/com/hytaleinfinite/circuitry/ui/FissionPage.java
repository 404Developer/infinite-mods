package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.reactor.BlastWave;
import com.hytaleinfinite.circuitry.reactor.FissionCharge;
import com.hytaleinfinite.circuitry.reactor.FissionGrid;
import com.hytaleinfinite.circuitry.reactor.FissionGrid.Part;
import com.hytaleinfinite.circuitry.reactor.FissionPlants;
import com.hytaleinfinite.circuitry.reactor.FissionPort;
import com.hytaleinfinite.circuitry.reactor.FissionReactor;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The controller maps the plan in 8 × 8 windows. Each player can inspect a different column. */
public final class FissionPage extends BlockScreen {
    public static final String ID = Part.PANEL.id;
    private static final int CELL_COUNT = 64;
    private static final List<String> CONTROLS = controls();
    private final FissionReactor reactor;
    private final FissionPort port;
    private final FissionCharge charge;
    private final List<Slot> slots;
    private int left, top, selected;
    private int alarmStep = 100;
    private long confirm, confirmRange;
    private boolean confirmedExtended, rangeShown;

    private static List<String> controls() {
        var buttons = new ArrayList<>(List.of("Run", "Stop", "Safety", "Lower", "AlarmStep", "Raise",
            "West", "East", "North", "South", "Range"));
        for (int i = 0; i < CELL_COUNT; i++) buttons.add("Cell" + i);
        return List.copyOf(buttons);
    }

    private FissionPage(PlayerRef player, World world, Vector3i at, FissionReactor reactor, FissionPort port, FissionCharge charge) {
        super(player, world, at, "Pages/Infinite/" + (reactor != null ? ID : port != null && port.intake()
            ? "Circuitry_Fission_Feed" : "Circuitry_Fission_Switch") + ".ui");
        this.reactor = reactor;
        this.port = port;
        this.charge = charge;
        slots = port != null && port.intake() ? List.of(new Slot("Input", port.input(), (short) 0, port::accepts)) : List.of();
    }

    public static void setup(JavaPlugin plugin) {
        BlockScreen.register(ID, FissionPage::open);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, FissionPage.class, ID, FissionPage::placed);
    }

    @Nullable
    public static FissionPage placed(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) return null;
        var store = block.getStore();
        Vector3i pos = BlockEntities.position(block, store);
        return pos == null ? null : open(player, store.getExternalData().getWorld(), pos);
    }

    @Nullable
    public static FissionPage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        var plant = FissionPlants.reactor(world, pos.x, pos.y, pos.z);
        var port = FissionPlants.port(world, BlockPos.pack(pos.x, pos.y, pos.z));
        var charge = FissionPlants.charge(world, pos.x, pos.y, pos.z);
        return plant == null && port == null && charge == null ? null : new FissionPage(player, world, pos, plant, port, charge);
    }

    @Override protected boolean isThere() {
        if (!world.isInThread() || !BlastWave.mayOperate(world, x, y, z, playerRef.getUuid(), false)) return false;
        // A read-only layout can be rendered before a player joins. BlockScreen admits clicks only from
        // a live viewer of this page. Allow the full 15-block extended interaction from eye level.
        if (playerRef.getReference() != null) {
            var actor = ChargeStations.live(world, playerRef);
            if (actor == null) return false;
            var body = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
            if (body == null || !(body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 18 * 18)) return false;
        }
        if (reactor != null) return FissionPlants.reactor(world, x, y, z) == reactor;
        if (port != null) return FissionPlants.port(world, BlockPos.pack(x, y, z)) == port;
        return FissionPlants.charge(world, x, y, z) == charge;
    }

    @Override @Nonnull protected List<Slot> slots() { return slots; }

    @Override @Nonnull protected List<String> buttons() {
        if (reactor != null) return CONTROLS;
        if (charge != null) return List.of("Switch", "Range");
        return port.kind() == Part.SENSOR ? List.of("Switch") : List.of();
    }

    @Override protected boolean requiresCurrentView(@Nonnull String key) {
        return key.equals("Switch") || key.equals("Safety") || key.equals("Range") && pendingRange();
    }

    private boolean extended() { return charge != null ? charge.extended() : reactor.extended(); }

    private boolean pendingRange() { return confirmRange > world.getTick() && !extended(); }

    private boolean pendingFuse() {
        return confirm > world.getTick() && confirmedExtended == charge.extended();
    }

    private void range() {
        confirm = 0;
        if (charge != null && charge.fuse() > 0) return;
        if (!extended()) {
            if (reactor != null && reactor.failure() > 0
                    || !BlastWave.mayOperate(world, x, y, z, playerRef.getUuid(), true)
                    || !isThere() || extended()) {
                confirmRange = 0;
                return;
            }
            if (!pendingRange()) {
                rangeShown = false;
                confirmRange = world.getTick() + 4L * world.getTps();
                return;
            }
            if (!rangeShown) return;
        }
        confirmRange = 0;
        if (charge != null) charge.setExtended(!charge.extended());
        else reactor.setExtended(!reactor.extended());
        inventoryChanged();
    }

    @Override
    protected void click(@Nonnull String key) {
        if (!buttons().contains(key)) return;
        if (key.equals("Range")) {
            range();
            return;
        }
        confirmRange = 0;
        if (charge != null) {
            if (charge.fuse() > 0 || !BlastWave.mayOperate(world, x, y, z, playerRef.getUuid(), true)
                    || charge != FissionPlants.charge(world, x, y, z)) return;
            if (pendingFuse()) {
                charge.arm(playerRef.getUuid());
                confirm = 0;
            } else {
                confirmedExtended = charge.extended();
                confirm = world.getTick() + 4L * world.getTps();
            }
        } else if (port != null) {
            if (port.kind() == Part.SENSOR) port.advanceMeter();
        } else {
            var grid = reactor.grid();
            switch (key) {
                case "Run" -> { if (grid != null && grid.rods() > 0) reactor.setEnabled(true); }
                case "Stop" -> reactor.setEnabled(false);
                case "Safety" -> reactor.setSafety(!reactor.safety());
                case "AlarmStep" -> alarmStep = alarmStep == 25 ? 100 : alarmStep / 2;
                case "Lower" -> reactor.setAlarm(reactor.alarm() - alarmStep);
                case "Raise" -> reactor.setAlarm(reactor.alarm() + alarmStep);
                case "West" -> left = Math.max(0, left - 8);
                case "North" -> top = Math.max(0, top - 8);
                case "East" -> { if (grid != null && left + 8 < grid.width()) left += 8; }
                case "South" -> { if (grid != null && top + 8 < grid.depth()) top += 8; }
                default -> {
                    int cell = CONTROLS.indexOf(key) - (CONTROLS.size() - CELL_COUNT);
                    if (cell >= 0 && grid != null && at(grid, cell) >= 0) selected = cell;
                }
            }
        }
        inventoryChanged();
    }

    private int at(FissionGrid grid, int cell) {
        int col = left + cell % 8, row = top + cell / 8;
        return col >= grid.width() || row >= grid.depth() ? -1 : row * grid.width() + col;
    }

    @Override protected void show(@Nonnull View view) {}

    @Override
    protected void showLive(@Nonnull View view) {
        if (reactor != null && reactor.failure() > 0 || charge != null && charge.fuse() > 0) confirmRange = 0;
        if (pendingRange()) {
            // Hold the preview still until acknowledged. A running panel otherwise sends a new energy
            // counter every tick and can leave the client no opportunity to confirm this exact warning.
            int reach = BlastWave.extendedReach(charge == null ? BlastWave.MAX_RADIUS : charge.radius());
            view.text(charge == null ? "#Advice" : "#Status", "Fire up to " + reach + " blocks · Ignites charges");
            view.text("#RangeText", charge == null ? "Confirm " + reach : "Confirm extended waves");
            if (charge != null) view.text("#SwitchText", "Arm");
            rangeShown = true;
            return;
        }
        boolean active = reactor != null ? reactor.production() > 0 : charge != null ? charge.fuse() > 0 : port.remaining() > 0;
        EnergyScreen.showTop(view, active ? (int) (world.getTick() / 3 % EnergyScreen.TOP_FRAMES) + 1 : 0);
        if (reactor != null) {
            drawPlan(view);
        } else if (charge != null) {
            int reach = BlastWave.extendedReach(charge.radius());
            view.visible("#Range", charge.fuse() == 0);
            view.text("#Status", charge.extended() ? "Fire up to " + reach + " blocks · Ignites charges"
                : "Blast radius " + charge.radius() + " blocks");
            view.text("#RangeText", charge.extended() ? "Restore standard radius" : "Extend to " + reach + " blocks");
            view.text("#Info", charge.fuse() > 0 ? "Armed · " + Math.ceilDiv(charge.fuse(), 20) + " s"
                : "A signal or manual trigger starts the 5 s fuse");
            view.text("#SwitchText", charge.fuse() > 0 ? "Armed" : pendingFuse() ? "Confirm blast" : "Arm");
        } else {
            var owner = port.owner(world, BlockPos.pack(x, y, z));
            view.text("#Status", port.kind().label + " · " + (owner == null ? "Unlinked" : owner.status()));
            if (port.intake()) {
                view.text("#Info", Format.number(port.remaining()) + " / " + Format.number(port.capacity()) + " units");
                view.text("#Hint", port.kind() == Part.FUEL ? "Uranium or plutonium pellets" : "Ice, permafrost or ice essence");
            } else if (port.kind() == Part.SENSOR) {
                view.text("#Info", "Signal output · " + port.meter());
                view.text("#SwitchText", "Change reading");
            } else {
                view.text("#Info", "Up to 25,000 E per tick through the outer face");
                view.text("#SwitchText", owner == null ? "No supply" : Format.number(owner.stored()) + " E");
            }
        }
    }

    private void drawPlan(View view) {
        var grid = reactor.grid();
        if (grid != null && left >= grid.width()) left = 0;
        if (grid != null && top >= grid.depth()) top = 0;
        view.text("#Status", reactor.status() + (grid == null || grid.heatProduction() == 0 ? "" : " · " + grid.thermalState()));
        view.text("#Size", grid == null ? "Use a wall controller" : grid.dimensions() + " · " + grid.active() + "/" + grid.rods());
        view.text("#Power", Format.number(reactor.production() * 20) + " E/s");
        view.text("#Stored", Format.number(reactor.stored()) + " / " + Format.number(FissionReactor.CAPACITY) + " E");
        view.text("#Peak", "Peak " + (grid == null ? "–" : grid.peak()) + " / " + Format.number(FissionGrid.MAX_HEAT));
        view.text("#HeatMade", "+" + Format.number(grid == null ? 0 : grid.heatProduction()) + " heat/step");
        view.text("#AlarmStepText", "Alarm " + reactor.alarm() + " ±" + alarmStep);
        view.text("#RunText", reactor.enabled() ? "Refill on" : "Start");
        view.text("#StopText", "Stop");
        view.text("#SafetyText", reactor.safety() ? "Safe trip" : "Explosive");
        view.text("#Window", "X " + (left + 1) + "   Z " + (top + 1));
        for (int i = 0; i < CELL_COUNT; i++) {
            int index = grid == null ? -1 : at(grid, i);
            String symbol = index < 0 ? "" : switch (grid.part(index)) {
                case SINGLE, DOUBLE, QUAD -> Integer.toString(grid.part(index).rods);
                case VENT -> "V";
                case PIPE -> "H";
                case SINK -> "A";
                case MIRROR -> "R";
                default -> "·";
            };
            view.text("#Cell" + i + "Text", symbol);
            view.visible("#Cell" + i + "Lit", index >= 0 && (grid.heat(index) > reactor.alarm() || i == selected));
        }
        int index = grid == null ? -1 : at(grid, selected);
        if (index < 0) {
            view.text("#CellName", "Select a column");
            view.text("#Temperature", "Rods need fuel ports");
            view.text("#Pulse", "V vent · H heat pipe");
            view.text("#ColumnPower", "1, 2, 4 rods per block");
            view.text("#Reserve", "R mirror · A absorber");
        } else {
            var feed = reactor.feed(index);
            view.text("#CellName", grid.part(index).label + " · " + (1 + index % grid.width()) + ", " + (1 + index / grid.width()));
            boolean rod = grid.part(index).rods > 0;
            view.text("#Temperature", "Heat " + Format.number(grid.heat(index)) + (rod ? " · +" + grid.delta(index) + "/step" : ""));
            view.text("#Pulse", rod ? "Pulses " + grid.internalPulses(index) + " own + " + grid.receivedPulses(index) + " received"
                : "Moved " + grid.delta(index) + " heat");
            view.text("#ColumnPower", rod ? Format.number(grid.columnPower(index)) + " E/step · " + grid.height() + " high" : "");
            view.text("#Reserve", feed == null ? BlockPos.toString(grid.cell(index))
                : "Reserve " + Format.number(feed.remaining()) + " / " + Format.number(feed.capacity()));
        }
        int reach = BlastWave.extendedReach(BlastWave.MAX_RADIUS);
        view.text("#RangeText", reactor.extended() ? "Restore range" : reactor.failure() > 0 ? "Range locked" : "Extend blast");
        view.text("#Advice", reactor.extended() ? (reactor.safety() ? "Safe trip on" : "30 s meltdown") + " · " + reach + " blocks · Fire + fuses"
            : reactor.safety() ? "Overheat trips a 120 s lock. Stop blocks refills."
            : "Meltdown in 30 s · Blast radius 9, 14 or 20 blocks.");
    }
}
