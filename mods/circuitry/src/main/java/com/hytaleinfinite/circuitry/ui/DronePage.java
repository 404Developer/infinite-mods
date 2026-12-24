package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.transmission.DroneRelay;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.LinkMarks;
import com.hytaleinfinite.circuitry.transmission.LinkTool;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The pad's two trays remain separate from the manifest owned by the flight. */
public final class DronePage extends ServicePage<DroneStation> {
    public static final String ID = Transmission.STATION;
    private static final int CHANNELS = 16;
    private static final int ROW = 3;
    private static final int PAGES = DroneStation.SLOTS / ROW;
    private int tray;
    private final long contact;
    private boolean reader;
    @Nullable private DroneRelay.Destination candidate;
    private boolean relayDenied;
    private int request;
    private boolean pending;
    private String notice = "drone.retryHint";
    private long promptUntil;

    private DronePage(PlayerRef player, World world, Vector3i base, long contact) {
        super(player, world, base, ID, connected(world, base, Transmission::at));
        this.contact = contact;
    }

    @Nullable
    public static DronePage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        long origin = Blocks.base(world, pos.x, pos.y, pos.z);
        Vector3i base = new Vector3i(BlockPos.x(origin), BlockPos.y(origin), BlockPos.z(origin));
        DronePage page = new DronePage(player, world, base, BlockPos.pack(pos.x, pos.y, pos.z));
        return page.isThere() ? page : null;
    }

    @Nonnull
    @Override
    protected List<Slot> slots() {
        DroneStation station = block();
        List<Slot> trays = new ArrayList<>(2 * ROW + 2);
        for (int i = 0; i < ROW; i++) {
            short index = (short) (tray * ROW + i);
            trays.add(new Slot("Input" + (i + 1), station.input(), index, stack -> !reader && station.takes(stack)));
            trays.add(Slot.output("Output" + (i + 1), station.output(), index));
        }
        // Neither the manifest nor the item ports can reach the destination reader.
        trays.add(new Slot("MarkIn", station.tools(), (short) 0, stack -> reader && station.tools().isEmpty()
            && stack.getQuantity() == 1 && LinkMarks.destination(stack)));
        trays.add(Slot.output("MarkOut", station.tools(), 1));
        return trays;
    }

    @Override
    protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        return slot != null && slot.grid().startsWith("Mark") != reader;
    }

    @Override
    protected void inventoryChanged() {
        super.inventoryChanged();
        if (reader) {
            cancelRead();
            tryMark(block());
        }
    }

    private void cancelRead() {
        request++;
        pending = false;
        notice = "drone.retryHint";
        relayDenied = false;
        candidate = DroneRelay.active(block());
    }

    private void applyRelay(DroneStation station) {
        if (pending || !reader || !station.tools().isEmpty() || !station.linked()
                || Objects.equals(candidate, DroneRelay.active(station))) return;
        int attempt = ++request;
        pending = true;
        DroneRelay.apply(world, contact, BlockPos.pack(x, y, z), station, candidate, playerRef.getUuid(),
            () -> request == attempt && reader && stillViewing() && isThere() && block() == station,
            granted -> {
                if (attempt != request) return;
                pending = false;
                relayDenied = !granted;
            });
    }

    private void tryMark(DroneStation station) {
        var tools = station.tools();
        ItemStack tool = tools.getItemStack((short) 0);
        if (pending || !reader || !LinkMarks.destination(tool) || tool.getQuantity() != 1
                || !ItemStack.isEmpty(tools.getItemStack((short) 1))) return;
        int attempt = ++request;
        pending = true;
        LinkMarks.apply(world, BlockPos.pack(x, y, z), station, tool, playerRef.getUuid(),
            () -> request == attempt && reader && stillViewing() && isThere() && block() == station
                && tools.getItemStack((short) 0) == tool && ItemStack.isEmpty(tools.getItemStack((short) 1)),
            result -> {
                if (attempt != request) return;
                pending = false;
                notice = switch (result) {
                    case MISSING, INCOMPLETE -> "drone.checkPad";
                    case CANCELLED -> "drone.samePad";
                    case BLOCKED -> "drone.blocked";
                    default -> "drone.retryHint";
                };
                if (result == LinkTool.Result.LINKED && tools.getItemStack((short) 0) == tool
                        && ItemStack.isEmpty(tools.getItemStack((short) 1))
                        && Containers.move(tools, (short) 0, tools, (short) 1, 1) == 1) {
                    BlockEntities.markChanged(world, x, y, z);
                }
            });
    }

    @Nonnull
    @Override
    protected Collection<String> buttons() {
        List<String> result = new ArrayList<>(super.buttons());
        result.addAll(List.of("Previous", "Next", "CopyFilter", "ClearFilter", "TrayBack", "TrayNext",
            "Faces", "Dispatch", "Reader", "TryMark", "Relay", "CollectSend", "CollectTake"));
        return result;
    }

    @Override
    protected void click(@Nonnull String button) {
        DroneStation station = block();
        promptUntil = 0;
        switch (button) {
            case "Reader" -> { cancelRead(); reader = !reader; return; }
            case "TryMark" -> { tryMark(station); return; }
            case "Relay" -> { applyRelay(station); return; }
            case "CollectSend" -> { if (!exchangeGauge(button, station.collectSend(), station::sendTank)) return; }
            case "CollectTake" -> { if (!GaugeTransfer.collect(playerRef, station.takeTank())) return; }
            case "TrayBack", "TrayNext" -> {
                int step = button.equals("TrayBack") ? -1 : 1;
                if (!reader) tray = Math.floorMod(tray + step, PAGES);
                else if (!pending && station.tools().isEmpty() && station.linked()) {
                    candidate = DroneRelay.cycle(station, candidate, step);
                    relayDenied = false;
                }
                return;
            }
            case "Next" -> station.address(station.address() % CHANNELS + 1);
            case "Previous" -> station.address(station.address() == 1 ? CHANNELS : station.address() - 1);
            case "ClearFilter" -> station.filter("");
            case "Faces" -> station.allFaces(!station.allFaces());
            case "Dispatch" -> station.direct(!station.direct());
            case "CopyFilter" -> {
                // Resolve the current stack on the world thread. A click carries no item ID.
                String sample = station.sampleType();
                if (sample.isEmpty()) {
                    promptUntil = world.getTick() + 2L * world.getTps();
                    return;
                }
                station.filter(sample);
            }
            default -> {
                super.click(button);
                return;
            }
        }
        BlockEntities.markChanged(world, x, y, z);
    }

    @Override protected long displayAmount() {
        return block().getCapacity() < 1_000_000 ? block().getAmount() : block().getAmount() / 1_000;
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        DroneStation station = block();
        boolean flight = station.status() == DroneStation.Status.FLYING || station.status() == DroneStation.Status.RECEIVING;
        progress(view, flight, station.progress(), station.inputRate());
        if (station.getCapacity() >= 1_000_000) {
            view.text("#Capacity", "kE / " + Format.number(station.getCapacity() / 1_000) + " kE");
        }
        view.text("#Used", station.linked() ? Format.number(station.cost()) + " E" : "—");
        view.text("#Route", !station.linked() ? words("drone.free") : station.foreign()
            ? station.remoteWorld() + " · " + Format.number(station.duration()) + " s"
            : words("drone.trip").replace("{distance}", Format.number(station.distance()))
                .replace("{seconds}", Format.number(station.duration())));
        view.text("#Address", words("drone.address").replace("{n}", Integer.toString(station.address())));
        view.text("#FacesLabel", words(station.allFaces() ? "drone.allFaces" : "drone.splitFaces"));
        view.text("#DispatchLabel", words(station.direct() ? "drone.direct" : "drone.paired"));
        String filter = station.filter();
        Item item = filter.isEmpty() ? null : Item.getAssetMap().getAsset(filter);
        view.text("#Filter", filter.isEmpty() ? words("drone.any") : item == null ? filter
            : Format.name(item, playerRef.getLanguage()));
        view.text("#Cargo", cargo(station));

        boolean pour = showGauge() && station.sendTank().canInsert();
        view.visible("#CollectSend", !station.carrying() && (pour || station.sendTank().amount() > 0));
        view.visible("#CollectTake", station.takeTank().amount() > 0);
        showReader(view, station);
        view.text("#LiquidSend", tank(station, station.sendTank(), "Send"));
        view.text("#LiquidTake", tank(station, station.takeTank(), "Take"));
        view.text("#Status", Objects.requireNonNullElse(
            I18nModule.get().getMessage(playerRef.getLanguage(), station.statusKey()), station.statusKey()));
    }

    private void showReader(View view, DroneStation station) {
        boolean input = !ItemStack.isEmpty(station.tools().getItemStack((short) 0));
        boolean output = !ItemStack.isEmpty(station.tools().getItemStack((short) 1));
        view.text("#Reader #Caption", words(reader ? "drone.cargoTab" : input || output ? "drone.takeTool" : "drone.linkTool"));
        view.visible("#ReaderPanel", reader);
        view.visible("#Send", !reader);
        view.visible("#Receive", !reader);
        boolean choosing = reader && !input && !output && station.linked();
        view.visible("#TrayBack", !reader || choosing);
        view.visible("#TrayNext", !reader || choosing);
        view.visible("#Tray", !reader || choosing);
        view.text("#Tray", choosing ? words("drone.relay") : (tray + 1) + " / " + PAGES);
        view.text("#Routes", choosing ? candidate == null ? words("drone.off") : candidate.label()
            : station.routes() + " routes · " + station.modules() + " slots used");
        for (int i = 1; i <= ROW; i++) {
            view.visible("#Input" + i, !reader);
            view.visible("#Output" + i, !reader);
        }
        if (!reader) return;
        view.visible("#TryMark", input && !output && !pending);
        boolean apply = choosing && !Objects.equals(candidate, DroneRelay.active(station));
        view.visible("#Relay", apply && !pending);
        view.text("#Relay #Caption", words(candidate == null ? "drone.disableRelay" : "drone.applyRelay"));
        view.text("#ReturnHint", words(!choosing ? "drone.takeTool" : pending ? "drone.reading"
            : relayDenied ? "drone.blocked" : apply ? "drone.previewRelay"
            : candidate == null ? "drone.relayOff" : "drone.relayOn"));
        view.text("#MarkStatus", words(output ? "drone.linked" : !input ? "drone.insertTool"
            : pending ? "drone.reading" : notice));
    }

    private static String tank(DroneStation station, FluidPort tank, String name) {
        if (!station.fluidEnabled() && tank.amount() == 0) return "";
        String label = tank.amount() == 0 ? name : FluidContainers.name(tank.fluid());
        return label + " · " + Format.number(tank.amount()) + " mB";
    }

    private String cargo(DroneStation station) {
        if (world.getTick() < promptUntil) {
            return words("drone.empty");
        }
        if (station.fluidCargo() > 0) {
            return Format.number(station.fluidCargo()) + " mB " + FluidContainers.name(station.fluidType());
        }
        int count = station.cargoCount();
        if (count == 0) {
            return words("drone.hint");
        }
        ItemStack sample = station.cargo();
        if (!ItemStack.isEmpty(sample) && count == sample.getQuantity() && sample.getItem() != null) {
            return Format.number(count) + " × " + Format.name(sample.getItem(), playerRef.getLanguage());
        }
        return words("drone.cargo").replace("{count}", Format.number(count));
    }
}
