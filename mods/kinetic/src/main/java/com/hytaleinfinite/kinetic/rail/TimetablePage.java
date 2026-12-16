package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.rail.RailSchedule.Action;
import com.hytaleinfinite.kinetic.rail.RailSchedule.Visit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Each visitor edits a private draft. A competing edit invalidates the old page before it can commit. */
public final class TimetablePage extends BlockScreen {
    private static final List<String> BUTTONS = buttonsForTrip();
    private static final List<Integer> TIMES = List.of(0, 1, 2, 5, 10, 15, 30, 45, 60);

    private final long pos;
    private final Rail rail;
    private final Wagon lead;
    private final List<Train.Car> cars;
    private final List<String> names;
    private final List<Visit> calls = new ArrayList<>();
    private RailSchedule installed;
    private String current;
    private String draft = "";
    private int row;
    private boolean repeat = true;
    private String notice = "";

    private TimetablePage(PlayerRef player, World world, Vector3i block, Rail rail, @Nullable Train train) {
        super(player, world, block, "Pages/Infinite/" + RailDispatch.TIMETABLE + (train == null ? "_Stop" : "") + ".ui");
        pos = BlockPos.pack(x, y, z);
        this.rail = rail;
        current = train == null || train.head().rail().name.isEmpty() ? rail.name : train.head().rail().name;
        lead = train == null ? null : train.head().wagon();
        cars = train == null ? List.of() : List.copyOf(train.cars());
        names = train == null ? List.of() : RailSections.nearby(train);
        installed = lead == null ? null : lead.schedule;
        if (installed != null) {
            calls.addAll(installed.visits());
            repeat = installed.repeat();
            row = Math.min(installed.index(), Math.max(0, calls.size() - 1));
        }
    }

    @Nullable
    public static TimetablePage open(PlayerRef player, World world, Vector3i block, boolean naming) {
        Rail rail = Rail.at(world, block.x, block.y, block.z);
        if (rail == null || naming && rail.kind() != Rail.STOP) return null;
        Train train = RailDispatch.editable(world, BlockPos.pack(block.x, block.y, block.z));
        if (train == null && (!naming || rail.occupied())) return null;
        var page = new TimetablePage(player, world, block, rail, naming ? null : train);
        return page.isThere() ? page : null;
    }

    private static List<String> buttonsForTrip() {
        List<String> keys = new ArrayList<>(List.of("Add", "Remove", "Earlier", "Later", "Previous", "Next",
            "Mode", "Less", "More", "Repeat", "Save"));
        for (int i = 0; i < RailSchedule.LIMIT; i++) keys.add("Row" + i);
        return List.copyOf(keys);
    }

    @Override protected boolean isThere() {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()
            || Railways.at(world, pos) != rail) return false;
        var store = ref.getStore();
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        var hand = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (pose == null || pose.getPosition().distanceSquared(x + .5, y + .5, z + .5) > 144
            || store.getComponent(ref, DeathComponent.getComponentType()) != null || hand == null
            || hand.getActiveSlot() < 0 || hand.getActiveSlot() >= hand.getInventory().getCapacity()) return false;
        var item = hand.getInventory().getItemStack(hand.getActiveSlot());
        if (ItemStack.isEmpty(item) || !RailDispatch.TIMETABLE.equals(item.getItemId())) return false;
        Train train = RailDispatch.editable(world, pos);
        if (lead == null) return rail.name.equals(current) && (!rail.occupied() || train != null);
        // A replaced middle frame, reloaded component or changed gap also invalidates a private draft.
        return train != null && lead.schedule == installed && cars.equals(train.cars());
    }

    @Override @Nonnull protected List<String> buttons() { return lead == null ? List.of("Save") : BUTTONS; }
    @Override @Nonnull protected List<String> textFields() { return lead == null ? List.of("Entry") : List.of(); }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        draft = RailSchedule.clean(value);
        notice = draft.isEmpty() ? "Use a short name starting with a letter or number" : "";
    }

    /** Station matching in the editor follows the same case-insensitive ordering as dispatch. */
    private int stationIndex(String station) {
        int index = Collections.binarySearch(names, station, String.CASE_INSENSITIVE_ORDER);
        return index < 0 ? -1 : index;
    }

    @Override protected void click(@Nonnull String key) {
        // These keys always address this viewer's draft. The animated header need not be acknowledged
        // to accept a click. isThere() checks the original schedule and the physical consist on commit.
        if (!buttons().contains(key)) return;
        notice = "";
        if (lead == null) {
            if (RailDispatch.name(world, pos, draft)) {
                current = draft;
                notice = "Station saved · Use this name on the train";
            } else notice = "Enter a valid station name first";
            return;
        }
        if (key.equals("Save")) {
            var order = calls.isEmpty() ? null : new RailSchedule(calls, repeat);
            if (RailDispatch.program(world, pos, order)) {
                installed = lead.schedule;
                notice = (installed == null ? "Numbered line restored" : "Timetable saved") + " · Close, then F with empty hand to depart";
            }
            return;
        }
        if (key.equals("Repeat")) {
            repeat = !repeat;
            return;
        }
        if (key.equals("Add")) {
            if (calls.size() == RailSchedule.LIMIT) return;
            if (names.isEmpty()) {
                notice = "Name a nearby stop with this timetable first";
                return;
            }
            int index = calls.isEmpty() ? stationIndex(current) : stationIndex(calls.get(row).station()) + 1;
            calls.add(new Visit(names.get(Math.max(0, index) % names.size()), Action.VISIT, 2));
            row = calls.size() - 1;
            return;
        }
        if (calls.isEmpty()) return;
        if (key.startsWith("Row")) {
            int selected = key.charAt(3) - '0';
            if (selected < calls.size()) row = selected;
            return;
        }
        var call = calls.get(row);
        switch (key) {
            case "Remove" -> {
                calls.remove(row);
                row = Math.max(0, Math.min(row, calls.size() - 1));
            }
            case "Earlier", "Later" -> {
                int move = Math.clamp(row + (key.equals("Earlier") ? -1 : 1), 0, calls.size() - 1);
                Collections.swap(calls, row, move);
                row = move;
            }
            case "Next", "Previous" -> {
                if (names.isEmpty()) return;
                int index = stationIndex(call.station());
                int next = Math.floorMod(key.equals("Next") ? index + 1 : Math.max(0, index) - 1, names.size());
                calls.set(row, new Visit(names.get(next), call.action(), call.seconds()));
            }
            case "Mode" -> {
                Action[] choices = Action.values();
                calls.set(row, new Visit(call.station(), choices[(call.action().ordinal() + 1) % choices.length], call.seconds()));
            }
            case "Less", "More" -> {
                int step = Math.clamp(TIMES.indexOf(call.seconds()) + (key.equals("More") ? 1 : -1), 0, TIMES.size() - 1);
                calls.set(row, new Visit(call.station(), call.action(), TIMES.get(step)));
            }
        }
    }

    @Override protected void show(@Nonnull View view) {
        if (lead == null) {
            view.text("#Current", current.isEmpty() ? "Unnamed" : current);
            view.text("#Notice", notice.isEmpty() ? "Up to 18 characters · Nearby trains can select this stop" : notice);
            return;
        }
        boolean editing = !calls.isEmpty();
        view.visible("#Empty", !editing);
        for (int i = 0; i < RailSchedule.LIMIT; i++) {
            boolean visible = i < calls.size();
            view.visible("#Row" + i, visible);
            view.visible("#Mark" + i, visible && i == row);
            if (!visible) continue;
            Visit call = calls.get(i);
            view.text("#Station" + i, call.station());
            view.text("#Task" + i, call.action().label);
            view.text("#Delay" + i, call.seconds() + " s");
        }
        view.visible("#Add", calls.size() < RailSchedule.LIMIT);
        view.visible("#Editor", editing);
        view.visible("#Remove", editing);
        view.visible("#Earlier", editing && row > 0);
        view.visible("#Later", editing && row + 1 < calls.size());
        view.text("#RepeatText", repeat ? "Loop route" : "One trip");
        view.text("#SaveText", editing ? "Save route" : "Use line");
        String tip = names.isEmpty() ? "Name a nearby stop with this timetable first" : "Add a stop to begin · Use line restores normal service";
        if (editing) {
            var call = calls.get(row);
            view.text("#Destination", call.station());
            view.text("#ModeText", call.action().label);
            view.text("#Duration", call.seconds() + " s");
            tip = switch (call.action()) {
                case VISIT -> "Wait at this stop without moving cargo";
                case LOAD -> "Wait for cargo in at least one car";
                case FILL -> "Wait for cargo in every car";
                case UNLOAD -> "Deliver to storage beside or below the stop until empty";
                case SIGNAL -> "Power the stop, then turn power off to start the timer";
            };
        }
        view.text("#Notice", notice.isEmpty() ? tip : notice);
    }

    @Override protected void showLive(@Nonnull View view) {
        int frame = (int) ((world.getTick() / 3) & 15);
        for (int i = 0; i < 16; i++) view.visible("#Top" + (i + 1), frame == i);
    }
}
