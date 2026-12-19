package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.freight.AddressPattern;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.instruments.Frequency;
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
    private final KineticText labels = new KineticText(playerRef);
    private static final int ROWS = 8;
    private static final List<String> BUTTONS = buttonsForTrip();
    private static final List<Integer> TIMES = List.of(0, 1, 2, 5, 10, 15, 30, 45, 60, 120, 300, 600, 900, 1800, 3600);

    private final long pos;
    private final Rail rail;
    private final Wagon lead;
    private final List<Train.Car> cars;
    private final List<String> names;
    private final List<Visit> calls = new ArrayList<>();
    private RailSchedule installed;
    private String current;
    private String draft = "";
    private String mail = "";
    private int row;
    private String title = "";
    private String originalName;
    private String titleInput = "";
    private int timeUnit;
    private String delay = "";
    private boolean tools;
    private boolean works;
    private boolean routing;
    private RailSchedule automatic;
    private Wagon inspected;
    private WagonBody mounted;
    @Nullable private TrainAssembly whole;
    @Nullable private WagonRecovery recovery;
    private Conditions conditions;
    private boolean repeat = true;
    private boolean crew;
    private String notice = "";

    private TimetablePage(PlayerRef player, World world, Vector3i block, Rail rail, @Nullable Train train) {
        super(player, world, block, "Pages/Infinite/" + RailDispatch.TIMETABLE + (train == null ? "_Stop" : "") + ".ui");
        pos = RailPost.target(world, BlockPos.pack(x, y, z));
        this.rail = rail;
        automatic = rail.automatic;
        current = train == null || train.head().rail().name.isEmpty() ? rail.name : train.head().rail().name;
        lead = train == null ? null : train.head().wagon();
        cars = train == null ? List.of() : List.copyOf(train.cars());
        names = train == null ? List.of() : RailSections.nearby(train);
        originalName = lead == null ? "" : lead.trainName;
        installed = lead == null ? null : lead.schedule;
        crew = installed != null ? installed.crew() : train != null && RailRiders.hasCab(train);
        if (installed != null) {
            title = installed.title();
            calls.addAll(installed.visits());
            repeat = installed.repeat();
            row = Math.min(installed.index(), Math.max(0, calls.size() - 1));
        }
    }

    @Nullable
    public static TimetablePage open(PlayerRef player, World world, Vector3i block, boolean naming) {
        long track = RailPost.target(world, BlockPos.pack(block.x, block.y, block.z));
        Rail rail = Railways.at(world, track);
        if (rail == null || naming && rail.kind() != Rail.STOP) return null;
        Train train = RailDispatch.editable(world, track, !naming);
        if (train == null && (!naming || rail.occupied())) return null;
        var page = new TimetablePage(player, world, block, rail, naming ? null : train);
        return page.isThere() ? page : null;
    }

    private static List<String> buttonsForTrip() {
        List<String> keys = new ArrayList<>(List.of("Add", "Remove", "Earlier", "Later", "Previous", "Next",
            "Mode", "Less", "More", "Repeat", "Save", "PrevPage", "NextPage", "Tools", "SetTarget", "SetMail",
            "Append", "Crew", "Write", "Read", "Rename", "TrainName", "Start", "Skip", "Reset", "Unit", "SetDelay", "Slower", "Faster", "Checks", "Kind", "Compare",
            "Logic", "AddCheck", "RemoveCheck", "ChecksBack", "ChecksNext"));
        for (int i = 0; i < ROWS; i++) keys.add("Check" + i);
        for (int i = 0; i < ROWS; i++) keys.add("Row" + i);
        return List.copyOf(keys);
    }

    @Override protected boolean isThere() {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()
            || Railways.at(world, pos) != rail || RailPost.target(world, BlockPos.pack(x, y, z)) != pos) return false;
        var store = ref.getStore();
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        var hand = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (pose == null || pose.getPosition().distanceSquared(x + .5, y + .5, z + .5) > 144
            || store.getComponent(ref, DeathComponent.getComponentType()) != null || hand == null
            || hand.getActiveSlot() < 0 || hand.getActiveSlot() >= hand.getInventory().getCapacity()) return false;
        var item = hand.getInventory().getItemStack(hand.getActiveSlot());
        if (ItemStack.isEmpty(item) || !RailDispatch.TIMETABLE.equals(item.getItemId())) return false;
        Train train = RailDispatch.editable(world, pos, lead != null);
        if (lead == null) return rail.automatic == automatic && rail.name.equals(current) && (!rail.occupied() || train != null);
        // A replaced middle frame, reloaded component or changed gap also invalidates a private draft.
        return train != null && lead.schedule == installed && lead.trainName.equals(originalName) && cars.equals(train.cars());
    }

    @Override @Nonnull protected List<String> buttons() { return lead == null ? List.of("Save", "Assembly", "Mark", "Mount", "One", "Whole", "Lower", "Recover", "Install", "Uninstall", "Gate") : BUTTONS; }
    @Override @Nonnull protected List<String> textFields() { return lead == null ? List.of("Entry") : List.of("Target", "Title", "Threshold", "Match", "TimeValue"); }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        if (conditions != null) {
            if (field.equals("Threshold")) conditions.threshold = value.length() <= 9 ? value.strip() : "";
            if (field.equals("Match")) conditions.filter = value.length() <= 48 ? value.strip() : "!";
            return;
        }
        if (lead != null) {
            if (field.equals("Title")) titleInput = value.length() > 64 ? null : value;
            else if (field.equals("TimeValue")) delay = value.strip().matches("[0-9]{1,3}") ? value.strip() : "";
            else if (field.equals("Target")) {
                draft = RailSchedule.destination(value);
                mail = Parcel.clean(value);
            }
            return;
        }
        draft = RailSchedule.clean(value);
        notice = draft.isEmpty() ? "Use a short name starting with a letter or number" : "";
    }

    private void card(boolean writing) {
        var ref = playerRef.getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        short slot = bar.getActiveSlot();
        var inventory = bar.getInventory();
        var held = inventory.getItemStack(slot);
        if (held == null || held.getQuantity() != 1 || !RailDispatch.TIMETABLE.equals(held.getItemId())) {
            notice = "Hold a single timetable";
            return;
        }
        if (writing) {
            if (calls.isEmpty()) {
                notice = "Add a stop before copying";
                return;
            }
            if (!fitsCard()) return;
            var sheet = new RailSchedule(calls, repeat, title, crew).write(held);
            notice = inventory.replaceItemStackInSlot(slot, held, sheet).succeeded()
                ? "Copied " + calls.size() + " stops to this timetable" : "Timetable changed · Try again";
        } else {
            var sheet = RailSchedule.readCard(held);
            if (sheet == null) {
                notice = "This timetable has no saved route";
                return;
            }
            calls.clear();
            calls.addAll(sheet.visits());
            row = 0;
            title = sheet.title();
            repeat = sheet.repeat();
            crew = sheet.crew();
            tools = false;
            notice = "Copied from timetable · Save route to install";
        }
    }

    private boolean fitsCard() {
        if (RailSchedule.fits(calls)) return true;
        notice = "Route over 128 KiB · Remove stops or conditions";
        return false;
    }

    private void commit(int start) {
        if (!fitsCard()) return;
        var order = calls.isEmpty() ? null : new RailSchedule(calls, repeat, title, crew).dispatchBy(playerRef.getUuid());
        if (RailDispatch.program(world, pos, order, start)) {
            installed = lead.schedule;
            row = start;
            tools = false;
            notice = (installed == null ? "Numbered line restored" : "Saved from stop " + (start + 1))
                + " · Close, then F with empty hand to depart";
        }
    }

    private void options(String key) {
        switch (key) {
            case "Crew" -> {
                if (!KineticSettings.current().requireTrainConductor()) crew = !crew;
                notice = crew || KineticSettings.current().requireTrainConductor()
                    ? labels.ui("timetable.crewHelp")
                    : labels.ui("timetable.noCrewHelp");
            }
            case "Checks" -> {
                if (!calls.isEmpty()) conditions = new Conditions();
            }
            case "Write", "Read" -> card(key.equals("Write"));
            case "TrainName" -> {
                if (RailDispatch.renameTrain(world, pos, titleInput)) {
                    originalName = lead.trainName;
                    notice = originalName.isEmpty() ? "Train name cleared" : "Train saved · " + originalName;
                } else notice = "Use up to 35 characters starting with a letter or number";
            }
            case "Rename" -> {
                String name = RailSchedule.clean(titleInput);
                if (titleInput == null || name.isEmpty() && !titleInput.isBlank()) notice = labels.ui("railWorks.serviceNameLimit");
                else {
                    title = name;
                    notice = name.isEmpty() ? "Service name cleared" : "Save route to keep this service name";
                }
            }
            case "SetMail" -> {
                if (calls.isEmpty() || calls.get(row).action() != Action.FETCH) return;
                if (mail.isEmpty()) notice = "Type an address or pattern · * collects all mail";
                else {
                    calls.set(row, calls.get(row).address(mail));
                    notice = "Collect mail for " + mail;
                }
            }
            case "SetTarget", "Append" -> {
                if (draft.isEmpty()) {
                    notice = "Type a destination first · Use * to match any text";
                    return;
                }
                if (calls.isEmpty() || key.equals("Append")) {
                    if (calls.size() == RailSchedule.LIMIT) {
                        notice = "No room for another stop";
                        return;
                    }
                    calls.add(new Visit(draft, Action.VISIT, 2));
                    row = calls.size() - 1;
                } else calls.set(row, calls.get(row).to(draft));
                tools = false;
            }
            case "Skip", "Reset" -> {
                if (!calls.isEmpty()) {
                    int current = installed == null ? 0 : installed.index();
                    commit(key.equals("Reset") ? 0 : (current + 1) % calls.size());
                }
            }
            case "Unit" -> timeUnit = (timeUnit + 1) % 3;
            case "SetDelay" -> {
                if (calls.isEmpty()) return;
                if (delay.isEmpty() || Integer.parseInt(delay) > 120) {
                    notice = "Enter 0 to 120 ticks, seconds or minutes";
                    return;
                }
                int amount = Integer.parseInt(delay);
                Visit visit = calls.get(row);
                calls.set(row, timeUnit == 2 ? visit.delayTicks(amount) : visit.delay(amount * (timeUnit == 1 ? 60 : 1)));
                notice = labels.ui("timetable.at", row + 1) + " · Wait " + duration(calls.get(row)) + " · Save route to apply";
            }
            case "Start" -> {
                if (!calls.isEmpty()) commit(row);
            }
            case "Slower", "Faster" -> {
                if (calls.isEmpty()) return;
                var call = calls.get(row);
                calls.set(row, call.limit(Math.clamp(call.speed() + (key.equals("Faster") ? 5 : -5), 5, 100)));
            }
        }
    }

    /** Conditions always belong to the selected stop. Leaving this panel keeps edits in the draft. */
    private final class Conditions {
        private RailWait.Kind kind = RailWait.Kind.ITEMS;
        private RailWait.Comparison comparison = RailWait.Comparison.AT_LEAST;
        private boolean alternative;
        private int selection = Math.max(0, calls.get(row).checks().size() - 1);
        private String threshold = "";
        private String filter = "";

        private boolean matchField() {
            return kind.filtered() && (kind != RailWait.Kind.TIME || comparison == RailWait.Comparison.EXACT);
        }

        private RailWait rule(int amount, boolean or) {
            if (kind == RailWait.Kind.WIRELESS && filter.contains("|")) {
                int join = filter.indexOf('|');
                var channel = new Frequency(0, radioSlot(filter.substring(0, join)), radioSlot(filter.substring(join + 1)));
                if (!channel.available()) throw new IllegalArgumentException();
                return new RailWait(kind, comparison, amount, channel.code(), or);
            }
            if (!kind.freight() || !filter.startsWith("#"))
                return new RailWait(kind, comparison, amount, matchField() ? filter : "", or);
            return RailWait.sampled(kind, comparison, amount, sample(filter), or);
        }

        private String radioSlot(String id) {
            if (!id.startsWith("#")) return id;
            return sample(id).getItemId();
        }

        private ItemStack sample(String slot) {
            if (!slot.matches("#[1-9][0-9]?")) throw new IllegalArgumentException();
            var viewer = playerRef.getReference();
            var bar = viewer.getStore().getComponent(viewer, InventoryComponent.Hotbar.getComponentType());
            short index = (short) (Integer.parseInt(slot.substring(1)) - 1);
            if (index >= bar.getInventory().getCapacity() || bar.getActiveSlot() == index) throw new IllegalArgumentException();
            var item = bar.getInventory().getItemStack(index);
            if (ItemStack.isEmpty(item)) throw new IllegalArgumentException();
            return item;
        }

        private void click(String key) {
            Visit visit = calls.get(row);
            var checks = new ArrayList<>(visit.checks());
            switch (key) {
                case "Kind" -> {
                    var values = RailWait.Kind.values();
                    kind = values[(kind.ordinal() + 1) % values.length];
                    comparison = kind == RailWait.Kind.TIME ? RailWait.Comparison.EXACT : RailWait.Comparison.AT_LEAST;
                }
                case "Compare" -> {
                    var values = RailWait.Comparison.values();
                    if (!kind.duration() && !kind.toggle()) comparison = values[(comparison.ordinal() + 1) % values.length];
                }
                case "Logic" -> alternative = !alternative;
                case "ChecksBack", "ChecksNext" -> {
                    int start = (selection / ROWS + (key.equals("ChecksNext") ? 1 : -1)) * ROWS;
                    if (start >= 0 && start < checks.size()) selection = start;
                }
                case "RemoveCheck" -> {
                    if (checks.isEmpty()) return;
                    checks.remove(selection);
                    selection = Math.min(selection, Math.max(0, checks.size() - 1));
                    calls.set(row, visit.conditions(checks));
                }
                case "AddCheck" -> {
                    if (checks.size() == RailWait.LIMIT) return;
                    try {
                        boolean empty = kind.toggle();
                        boolean buckets = kind == RailWait.Kind.FLUID && threshold.matches("[0-9]{1,6}[Bb]");
                        if (!empty && !buckets && !threshold.matches("[0-9]{1,9}")) throw new IllegalArgumentException();
                        int n = empty ? 0 : buckets ? 1000 * Integer.parseInt(threshold.substring(0, threshold.length() - 1))
                            : Integer.parseInt(threshold);
                        if (kind == RailWait.Kind.TIME) {
                            if (n / 100 >= 24 || n % 100 >= 60) throw new IllegalArgumentException();
                            n = n / 100 * 60 + n % 100;
                        }
                        checks.add(rule(n, (!checks.isEmpty() || visit.hasTask()) && alternative));
                        calls.set(row, visit.conditions(checks));
                        if (!fitsCard()) {
                            calls.set(row, visit);
                            return;
                        }
                        selection = checks.size() - 1;
                    } catch (IllegalArgumentException invalid) {
                        notice = kind.freight() && filter.startsWith("#") ? kind == RailWait.Kind.FLUID
                            ? "Use a filled container or liquid filter in that slot"
                            : "Choose a hotbar item or a completed filter up to 12 KiB"
                            : kind == RailWait.Kind.WIRELESS ? labels.ui("timetable.wirelessHelp")
                            : kind == RailWait.Kind.TIME ? "Use HHMM and an optional 15–1440 min step of 15"
                            : "Enter 0 to " + kind.max + (kind.filtered() ? " and an optional ID or pattern" : "");
                    }
                }
                default -> {
                    if (key.startsWith("Check") && key.length() == 6) {
                        int selected = selection / ROWS * ROWS + key.charAt(5) - '0';
                        if (selected >= 0 && selected < checks.size()) selection = selected;
                    }
                }
            }
        }

        private void show(View view) {
            var visit = calls.get(row);
            var checks = visit.checks();
            int first = selection / ROWS * ROWS;
            view.visible("#ChecksBack", first > 0);
            view.visible("#ChecksNext", first + ROWS < checks.size());
            for (int i = 0; i < ROWS; i++) {
                int index = first + i;
                view.visible("#Check" + i, index < checks.size());
                if (index >= checks.size()) continue;
                var check = checks.get(index);
                String link = index == 0 && !visit.hasTask() ? "" : labels.ui(check.alternative() ? "timetable.or" : "timetable.and") + " ";
                String line = (selection == index ? "> " : "  ") + link + check.label(labels);
                view.text("#Check" + i + "Text", line.length() <= 40 ? line : line.substring(0, 37) + "…");
            }
            view.text("#ForStop", labels.ui("timetable.at", row + 1) + " · " + visit.station() + " · " + checks.size() + "/" + RailWait.LIMIT);
            view.visible("#Threshold", !kind.toggle());
            view.visible("#Compare", !kind.toggle() && !kind.duration());
            view.text("#ValueHint", kind == RailWait.Kind.UNWATCHED ? labels.ui("timetable.unwatched") : kind == RailWait.Kind.WIRELESS ? labels.ui("timetable.wirelessLevel")
                : kind == RailWait.Kind.TIME ? labels.ui("timetable.clockTime") : kind == RailWait.Kind.PULSE ? labels.ui("timetable.powerStop")
                : kind.duration() ? labels.ui("timetable.seconds") : labels.ui("drive.amount"));
            view.text("#KindText", kind.label(labels));
            view.text("#CompareText", switch (comparison) {
                case AT_LEAST -> labels.ui("timetable.minimum");
                case EXACT -> labels.ui("feed.exact");
                case AT_MOST -> labels.ui("timetable.maximum");
                case GREATER -> labels.ui("timetable.greater");
                case LESS -> labels.ui("timetable.less");
            });
            view.text("#LogicText", alternative ? labels.ui("timetable.newGroup") : labels.ui("timetable.together"));
            view.visible("#Match", matchField());
            view.visible("#Logic", !checks.isEmpty() || visit.hasTask());
            view.visible("#AddCheck", checks.size() < RailWait.LIMIT);
            view.visible("#RemoveCheck", !checks.isEmpty());
            String tip = switch (kind) {
                case ITEMS, STACKS, SLOTS -> labels.ui("timetable.itemsHelp");
                case FLUID -> labels.ui("timetable.fluidHelp");
                case UNWATCHED -> labels.ui("timetable.unwatchedHelp");
                case RIDERS -> labels.ui("timetable.ridersHelp");
                case PLAYERS -> labels.ui("timetable.playersHelp");
                case TIME -> matchField() ? labels.ui("timetable.repeatHelp") : labels.ui("timetable.timeHelp");
                case DELAY -> labels.ui("timetable.delayHelp");
                case PULSE -> labels.ui("timetable.pulseHelp");
                case IDLE -> labels.ui("timetable.idleHelp");
                case WIRELESS -> labels.ui("timetable.wirelessHelp");
            };
            view.text("#Notice", notice.isEmpty() ? tip : notice);
        }
    }

    /** Station matching in the editor follows the same ordering as dispatch. */
    private int stationIndex(String station) {
        int index = Collections.binarySearch(names, station, AddressPattern.order());
        return index < 0 ? -1 : index;
    }

    private String assemblyHint() {
        if (rail.car == null) return labels.ui("railWorks.fit");
        if (whole != null && whole.project()) return labels.ui("railWorks.join");
        if (rail.spacer()) return labels.ui("railWorks.move");
        if (rail.car.fitting != null) return labels.ui("railWorks.remove");
        if (rail.car.body != null || rail.car.buddy != 0) return labels.ui("railWorks.lower");
        return labels.ui("railWorks.glue");
    }

    private void inspectTrain() {
        inspected = rail.car;
        mounted = rail.body();
        whole = TrainAssembly.capture(world, pos, playerRef);
    }

    private void allCars() {
        if (whole == null || recovery != null) return;
        boolean lower = whole.lower();
        var change = whole.apply(world, pos, playerRef);
        if (!change.problems().isEmpty()) {
            var problems = change.problems();
            if (problems.size() == 1 && problems.getFirst().length() <= 54) {
                notice = problems.getFirst();
            } else {
                for (String problem : problems) playerRef.sendMessage(com.hypixel.hytale.server.core.Message.raw(problem));
                notice = labels.ui(problems.size() == 1 ? "railWorks.issue" : "railWorks.issues", problems.size());
            }
            return;
        }
        Railways.sound(world, pos, "Couple");
        notice = labels.ui(lower ? "railWorks.returned" : "railWorks.assembled",
            labels.ui(change.bodies() == 1 ? "railWorks.car" : "railWorks.cars", change.bodies()))
            + " · " + labels.ui("railWorks.blocks", change.blocks());
        inspectTrain();
    }

    private void station(String key) {
        if (key.equals("Assembly")) {
            recovery = null;
            boolean dispatch = works;
            works = !works && !routing;
            routing = dispatch;
            if (works) {
                inspectTrain();
                if (!TrackBuilder.marked(world, playerRef, pos)) TrackBuilder.markStation(world, playerRef, pos, rail);
            }
        } else if (routing) {
            if (key.equals("Gate")) {
                if (!RailGates.configure(world, pos, playerRef.getUuid(), !rail.gate())) {
                    notice = rail.gateOwner != null && !rail.gateOwner.equals(playerRef.getUuid())
                        ? labels.ui("railWorks.onlyOwner") : current.isBlank() ? labels.ui("railWorks.saveName")
                        : rail.occupied() ? labels.ui("railWorks.park") : labels.ui("railWorks.straight");
                } else notice = RailGates.status(world, pos, labels);
                return;
            }
            if (!key.equals("Install") && !key.equals("Uninstall")) return;
            RailSchedule sheet = null;
            if (key.equals("Install")) {
                var ref = playerRef.getReference();
                var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
                sheet = RailSchedule.readCard(bar.getInventory().getItemStack(bar.getActiveSlot()));
                if (sheet == null) {
                    notice = labels.ui("railWorks.copy");
                    return;
                }
            }
            if (sheet != null) sheet.dispatchBy(playerRef.getUuid());
            if (RailDispatch.automatic(world, pos, sheet)) {
                automatic = rail.automatic;
                notice = automatic == null ? labels.ui("railWorks.cleared") : labels.ui("railWorks.automatic");
            }
        } else if (!works) {
            if (!key.equals("Save")) return;
            if (rail.gate()) {
                notice = labels.ui("railWorks.beforeRename");
                return;
            }
            if (RailDispatch.name(world, pos, draft)) {
                current = draft;
                notice = labels.ui("railWorks.nameSaved");
            } else notice = labels.ui("railWorks.nameInvalid");
        } else if (key.equals("Mark")) {
            notice = TrackBuilder.markStation(world, playerRef, pos, rail)
                ? labels.ui("railWorks.markTime") : labels.ui("railWorks.off");
            inspectTrain();
        } else if (key.equals("Whole")) {
            allCars();
        } else if (key.equals("Recover") && recovery != null) {
            var offer = recovery;
            recovery = null;
            int returned = offer.recover(world, pos, rail, playerRef);
            if (returned <= 0) {
                notice = labels.ui("railWorks.retry");
                return;
            }
            Railways.sound(world, pos, "Couple");
            int count = offer.blocked().cardinality();
            notice = labels.ui("railWorks.returned", labels.ui("railWorks.blocks", returned - count))
                + " · " + labels.ui("railWorks.dropped", count);
            inspectTrain();
        } else if (key.equals("Mount") || key.equals("One") || key.equals("Lower")) {
            recovery = null;
            if (inspected != rail.car || mounted != rail.body()) {
                notice = labels.ui("railWorks.reopen");
                return;
            }
            boolean lower = key.equals("Lower");
            if (inspected == null || lower != (mounted != null || inspected.buddy != 0)) return;
            int changed = WagonBody.attach(world, pos, lower);
            inspectTrain();
            if (changed > 0) {
                Railways.sound(world, pos, "Couple");
                notice = labels.ui(lower ? "railWorks.returned" : "railWorks.assembled", labels.ui("railWorks.blocks", changed));
            } else {
                notice = rail.bodyStatus().isEmpty() ? assemblyHint() : rail.bodyStatus();
                if (lower && (notice.startsWith("Clear the return space") || notice.startsWith("Clear the full height"))) {
                    recovery = WagonRecovery.preview(world, pos, rail);
                    if (recovery != null) notice = labels.ui("railWorks.blocked");
                }
                // Keep coordinates readable even when the sign has room only for a short hint.
                if (notice.length() > 54) {
                    playerRef.sendMessage(com.hypixel.hytale.server.core.Message.raw(notice));
                    notice = labels.ui("railWorks.chat");
                }
            }
        }
    }

    @Override protected void click(@Nonnull String key) {
        // These keys always address this viewer's draft. The animated header need not be acknowledged
        // to accept a click. isThere() checks the original schedule and the physical consist on commit.
        if (!buttons().contains(key)) return;
        notice = "";
        if (lead == null) {
            station(key);
            return;
        }
        if (key.equals("Tools")) {
            if (conditions != null) conditions = null;
            else tools = !tools;
            return;
        }
        if (tools) {
            if (conditions != null) conditions.click(key);
            else options(key);
            return;
        }
        if (key.equals("PrevPage") || key.equals("NextPage")) {
            int page = row / ROWS + (key.equals("NextPage") ? 1 : -1);
            if (page >= 0 && page * ROWS < calls.size()) row = page * ROWS;
            return;
        }
        if (key.equals("Save")) {
            commit(0);
            return;
        }
        if (key.equals("Repeat")) {
            repeat = !repeat;
            return;
        }
        if (key.equals("Add")) {
            if (calls.size() == RailSchedule.LIMIT) return;
            if (names.isEmpty()) {
                notice = labels.ui("timetable.routeHelp");
                return;
            }
            int index = calls.isEmpty() ? stationIndex(current) : stationIndex(calls.get(row).station()) + 1;
            calls.add(new Visit(names.get(Math.max(0, index) % names.size()), Action.VISIT, 2));
            row = calls.size() - 1;
            return;
        }
        if (calls.isEmpty()) return;
        if (key.startsWith("Row")) {
            int selected = row / ROWS * ROWS + key.charAt(3) - '0';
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
                calls.set(row, call.to(names.get(next)));
            }
            case "Mode" -> {
                Action[] choices = Action.values();
                calls.set(row, call.task(choices[(call.action().ordinal() + 1) % choices.length]));
            }
            case "Less", "More" -> {
                int index = Collections.binarySearch(TIMES, call.seconds());
                if (index < 0) index = -index - (key.equals("More") ? 2 : 1);
                int step = Math.clamp(index + (key.equals("More") ? 1 : -1), 0, TIMES.size() - 1);
                calls.set(row, call.delay(TIMES.get(step)));
            }
        }
    }

    private static String duration(Visit call) {
        if (call.ticks() > 0) return call.ticks() + " t";
        return call.seconds() >= 60 && call.seconds() % 60 == 0 ? (call.seconds() / 60) + " m" : call.seconds() + " s";
    }

    @Override protected void show(@Nonnull View view) {
        if (lead == null) {
            view.visible("#Entry", !works && !routing);
            view.visible("#Save", !works && !routing);
            view.visible("#Routing", routing);
            view.visible("#Workshop", works);
            view.text("#AssemblyText", works ? labels.ui("railWorks.dispatch") : routing ? labels.ui("railWorks.name") : labels.ui("railWorks.assembly"));
            if (routing) {
                view.text("#GateText", rail.gate() ? labels.ui("common.unlink") : labels.ui("railWorks.link"));
                view.text("#Current", automatic == null ? labels.ui("railWorks.noRoute") : labels.ui("railWorks.stops", automatic.visits().size()));
                view.text("#Notice", !notice.isEmpty() ? notice : rail.gate() ? RailGates.status(world, pos, labels) : automatic == null
                    ? labels.ui("railWorks.assign") : labels.ui("railWorks.first", automatic.next().station()));
                return;
            }
            if (works) {
                view.text("#Current", whole != null ? labels.ui(whole.project() ? "railWorks.marked" : "railWorks.frames", whole.count()) : rail.car == null ? labels.ui("railWorks.empty") : rail.body() == null
                    ? rail.buddy() != 0 ? labels.ui("railWorks.shared") : labels.ui("railWorks.parked") : labels.ui("railWorks.blocks", rail.body().parts().size()));
                view.visible("#Mount", recovery == null && whole == null);
                view.visible("#One", recovery == null && whole != null);
                view.visible("#Whole", recovery == null && whole != null);
                if (whole != null) view.text("#WholeText", whole.lower() ? labels.ui("railWorks.lowerAll") : labels.ui("railWorks.buildAll"));
                view.visible("#Recover", recovery != null);
                if (recovery != null) {
                    int count = recovery.blocked().cardinality();
                    view.text("#RecoverText", labels.ui(count == 1 ? "railWorks.drop" : "railWorks.dropMany", count));
                }
                view.text("#MarkText", TrackBuilder.marked(world, playerRef, pos) ? labels.ui("railWorks.clearMarks") : labels.ui("railWorks.mark"));
                view.text("#Notice", notice.isEmpty() ? assemblyHint() : notice);
                return;
            }
            view.text("#Current", current.isEmpty() ? labels.ui("railWorks.unnamed") : current);
            view.text("#Notice", notice.isEmpty() ? labels.ui("railWorks.guidance") : notice);
            return;
        }
        boolean editing = !calls.isEmpty();
        view.visible("#RoutePanel", !tools);
        view.visible("#Options", tools && conditions == null);
        view.visible("#Conditions", conditions != null);
        view.text("#ToolsText", labels.ui(tools ? "guide.back" : "timetable.tools"));
        if (conditions != null) {
            conditions.show(view);
            return;
        }
        if (tools) {
            view.text("#ChecksText", editing ? labels.ui("timetable.checks", calls.get(row).checks().size()) : "");
            view.text("#CrewText", KineticSettings.current().requireTrainConductor() ? labels.ui("timetable.crewForced")
                : crew ? labels.ui("timetable.crewOn") : labels.ui("timetable.crewOff"));
            view.text("#Service", title.isEmpty() ? labels.ui("timetable.noService") : title);
            view.text("#Selected", editing ? labels.ui("timetable.at", row + 1) + " · " + calls.get(row).station() : labels.ui("timetable.noSelection"));
            view.text("#Speed", editing ? calls.get(row).speed() + "%" : "–");
            view.visible("#Limit", editing);
            view.text("#UnitText", labels.ui(timeUnit == 0 ? "timetable.sec" : timeUnit == 1 ? "timetable.min" : "timetable.ticks"));
            boolean fetch = editing && calls.get(row).action() == Action.FETCH;
            view.visible("#SetMail", fetch);
            String hint = fetch ? labels.ui("timetable.mailHelp", calls.get(row).mail())
                : labels.ui("timetable.copyHelp");
            view.text("#Notice", notice.isEmpty() ? hint : notice);
            return;
        }
        int first = row / ROWS * ROWS;
        int pages = Math.max(1, Math.ceilDiv(calls.size(), ROWS));
        view.text("#Page", (row / ROWS + 1) + "/" + pages);
        view.visible("#PrevPage", first > 0);
        view.visible("#NextPage", first + ROWS < calls.size());
        view.visible("#Empty", !editing);
        for (int i = 0; i < ROWS; i++) {
            int index = first + i;
            boolean visible = index < calls.size();
            view.visible("#Row" + i, visible);
            view.visible("#Mark" + i, visible && index == row);
            if (!visible) continue;
            Visit call = calls.get(index);
            view.text("#Number" + i, Integer.toString(index + 1));
            view.text("#Station" + i, call.station());
            view.text("#Task" + i, labels.ui("timetable.action." + call.action().name()));
            view.text("#Delay" + i, duration(call));
        }
        view.visible("#Add", calls.size() < RailSchedule.LIMIT);
        view.visible("#Editor", editing);
        view.visible("#Remove", editing);
        view.visible("#Earlier", editing && row > 0);
        view.visible("#Later", editing && row + 1 < calls.size());
        view.text("#RepeatText", repeat ? labels.ui("timetable.loop") : labels.ui("timetable.trip"));
        view.text("#SaveText", editing ? labels.ui("timetable.saveRoute") : labels.ui("timetable.useLine"));
        String tip = names.isEmpty() ? labels.ui("timetable.routeHelp") : labels.ui("timetable.startHelp");
        if (editing) {
            var call = calls.get(row);
            view.text("#Destination", call.station());
            view.text("#ModeText", labels.ui("timetable.action." + call.action().name()) + (call.checks().isEmpty() ? "" : " + " + call.checks().size()));
            view.text("#Duration", duration(call));
            tip = switch (call.action()) {
                case VISIT -> labels.ui("timetable.visitHelp");
                case FETCH -> labels.ui("timetable.fetchHelp", call.mail());
                case DELIVER -> labels.ui("timetable.deliverHelp");
                case LOAD -> labels.ui("timetable.loadHelp");
                case FILL -> labels.ui("timetable.fillHelp");
                case UNLOAD -> labels.ui("timetable.unloadHelp");
                case SIGNAL -> labels.ui("timetable.signalHelp");
            };
        }
        view.text("#Notice", notice.isEmpty() ? tip : notice);
    }

    @Override protected void showLive(@Nonnull View view) {
        int frame = (int) ((world.getTick() / 3) & 15);
        for (int i = 0; i < 16; i++) view.visible("#Top" + (i + 1), frame == i);
    }
}
