package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.KineticText;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A drafting bench with one reusable drawing and nine supply slots. */
public final class BlueprintStation implements Component<ChunkStore>, ItemPorts, RecipeBoard.Site {
    static final String PRINTER = "Kinetic_Blueprint_Printer";
    static final String MIRROR = "Kinetic_Symmetry_Mirror";
    static final String ID = "KineticBlueprint";
    static ComponentType<ChunkStore, BlueprintStation> type;
    static final int REACH = 16;
    public static final int OFFSET = 256;
    public static final int MATERIALS = BlueprintPlan.MATERIALS;
    public static final int MAX_LAYOUT = 4 * BlueprintPlan.MAX_BLOCKS; // A cross mirror uses four copies.
    public static final String POWDER = "Ingredient_Powder_Boom";
    public enum Mode {
        STRICT, FILL, REPLACE, SOLID, EXACT;
        public boolean destructive() { return this != STRICT && this != FILL; }
    }

    public static final BuilderCodec<BlueprintStation> CODEC = BuilderCodec.builder(BlueprintStation.class, BlueprintStation::new)
        .documentation("A blueprint printer or paired symmetry mirror.")
        .append(new KeyedCodec<>("Symmetry", Codec.BOOLEAN), (s, v) -> s.symmetry = v, s -> s.symmetry)
        .documentation("Adds a reflected second half.").add()
        .append(new KeyedCodec<>("Items", SimpleItemContainer.CODEC), (s, v) -> Containers.copy(v, s.items), s -> s.items)
        .documentation("The scroll and the stock available for the next placement.").add()
        .append(new KeyedCodec<>("Recipes", new ArrayCodec<>(Codec.STRING, n -> {
            if (n > 4) throw new IllegalArgumentException("Too many recipe bookmarks");
            return new String[n];
        })), (s, ids) -> {
            for (int i = 0; i < Math.min(s.saved.length, ids.length); i++) {
                if (ids[i] != null && ids[i].length() <= 192) s.saved[i] = ids[i];
            }
        }, s -> s.saved)
        .documentation("Four saved crafting blueprints, validated against the server when used.").add()
        .append(new KeyedCodec<>("Turns", Codec.INTEGER), (s, v) -> s.turns = v & 3, s -> s.turns)
        .documentation("Quarter turns about Y.").add()
        .append(new KeyedCodec<>("Reflection", Codec.INTEGER), (s, v) -> s.mirror = Math.clamp(v, 0, 4), s -> s.mirror)
        .documentation("Original, X, Z, both planes or a four-way rotation.").add()
        .append(new KeyedCodec<>("OffsetX", Codec.INTEGER), (s, v) -> s.dx = limit(v), s -> s.dx)
        .documentation("Offset of the lowest X corner.").add()
        .append(new KeyedCodec<>("OffsetY", Codec.INTEGER), (s, v) -> s.dy = limit(v), s -> s.dy)
        .documentation("Height of the bottom layer relative to the machine.").add()
        .append(new KeyedCodec<>("OffsetZ", Codec.INTEGER), (s, v) -> s.dz = limit(v), s -> s.dz)
        .documentation("Offset of the lowest Z corner.").add()
        .append(new KeyedCodec<>("AdjacentStock", Codec.BOOLEAN), (s, v) -> s.pull = v, s -> s.pull)
        .documentation("Allow extraction of plain materials through neighbouring automation ports.").add()
        .append(new KeyedCodec<>("SkipMissing", Codec.BOOLEAN), (s, v) -> s.skip = v, s -> s.skip)
        .documentation("Keep looking for supplied blocks after a missing item.").add()
        .append(new KeyedCodec<>("Obstructions", Codec.STRING), (s, v) -> {
            try { s.mode = Mode.valueOf(v); }
            catch (IllegalArgumentException invalid) { s.mode = Mode.STRICT; }
        }, s -> s.mode.name())
        .documentation("Treatment of existing terrain, always subject to a new preview before starting an order.").add()
        .append(new KeyedCodec<>("Shots", Codec.INTEGER), (s, n) -> s.shots = Math.clamp(n, 0, 65535), s -> s.shots)
        .documentation("Remaining loaded placements. Loose powder stays in the tray.").add()
        .append(new KeyedCodec<>("Progress", Codec.INTEGER), (s, v) -> s.cursor = Math.clamp(v, 0, 4 * BlueprintPlan.MAX_BLOCKS),
            s -> s.cursor)
        .documentation("Cells checked in the last run.").add()
        .append(new KeyedCodec<>("Order", PrintOrder.CODEC), BlueprintStation::loadOrder, BlueprintStation::saveOrder)
        .documentation("Confirmed print jobs and their original site checks.").add()
        .build();

    public record Material(String item, int needed, int available, int planned) {
        public Material(String item, int needed, int available) { this(item, needed, available, needed); }
    }

    private final SimpleItemContainer items = new SimpleItemContainer((short) 10);
    final String[] saved = {"", "", "", ""};
    long nextCraft;
    private boolean symmetry;
    private int turns, mirror;
    private int dx = 1, dy, dz;
    private int cursor;
    private int shots;

    // Only the original operator may authorize work. The drawing and site are checked again on reload.
    @Nullable private PrintOrder order;
    private boolean checkedOrder;
    private boolean initialized;
    @Nullable private ItemStack sheet;
    @Nullable private BlueprintPlan layout;
    private Set<String> returns = Set.of();
    @Nullable private BlueprintPreview preview;
    private String status = "";
    private boolean running, paused, skip, pull;
    private Mode mode = Mode.REPLACE;
    @Nullable private java.util.UUID dismantler;
    private int missing;
    private int delay, stroke, previewDelay;
    private boolean refreshModel = true;
    @Nullable private PrintFlight flight, aimed;
    private long retract;
    @Nullable public org.joml.Vector3d projectile() {
        return flight == null ? null : flight.point((flight.duration() - delay + .5) / flight.duration());
    }

    boolean display(World world, com.hytaleinfinite.api.item.ItemDisplays shots, long position) {
        if (flight != null) flight.show(world, shots, position, delay);
        else if (running && !paused && aimed != null && world.getTick() < retract) shots.show(world, position, aimed.head(0));
        else {
            aimed = null;
            return false;
        }
        return true;
    }

    public BlueprintStation() {
        for (short i = 0; i < items.getCapacity(); i++) {
            items.setSlotFilter(FilterActionType.ADD, i, (action, inventory, slot, stack) ->
                accepts(slot, stack) || slot > 0 && PlanWater.returned(stack));
        }
        items.setSlotFilter(FilterActionType.REMOVE, (short) 0, (action, inventory, slot, stack) -> !running);
    }

    @Nullable
    public static BlueprintStation at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    /** Capture a selection without altering either end or any contents in between. */
    @Nullable
    public static ItemStack survey(World world, Vector3i first, Vector3i second) {
        var plan = BlueprintPlan.survey(world, first, second).plan();
        return plan == null ? null : SurveyInteraction.finish(new ItemStack(BlueprintPlan.ITEM, 1), plan);
    }

    boolean idle(World world) {
        return items.isEmpty() && !running && !paused && nextCraft <= world.getTick() && order == null
            && sheet == null && layout == null && preview == null && returns.isEmpty() && dismantler == null
            && flight == null && aimed == null && delay == 0 && stroke == 0 && retract <= world.getTick();
    }

    public boolean symmetry() { return symmetry; }
    public String bookmark(int index) { return saved[index]; }

    @Override public boolean selected(World world, Vector3i pos, int slot, String id) {
        return this == at(world, pos.x, pos.y, pos.z) && slot >= 0 && slot < saved.length && id.equals(saved[slot]);
    }
    @Override public long nextCraft() { return nextCraft; }
    @Override public void nextCraft(long tick) { nextCraft = tick; }
    public boolean running() { return running; }
    public boolean paused() { return paused; }
    public boolean skip() { return skip; }
    public boolean pull() { return pull; }
    public Mode mode() { return mode; }

    /** The extra permission belongs to this operator's next print, never to a clipboard or another visitor. */
    public boolean dismantle(PlayerRef actor) {
        return mode.destructive() && (running ? order != null && order.dismantle : actor.getUuid().equals(dismantler));
    }
    public boolean working() { return stroke > 0; }
    public ItemContainer inventory() { return items; }
    public List<ItemStack> contents() { return Containers.stacks(items); }

    private static int limit(int value) { return Math.clamp(value, -OFFSET, OFFSET); }
    int axis() { return symmetry ? Math.max(1, mirror) : Math.min(3, mirror); }

    /** Editable settings only. No drawing, job, recipe or player authorisation is copied. */
    public int[] settings() { return new int[]{turns, axis(), dx, dy, dz}; }

    public static boolean validSettings(boolean symmetry, @Nullable int[] values) {
        return values != null && values.length == 5 && values[0] >= 0 && values[0] < 4
            && values[1] >= (symmetry ? 1 : 0) && values[1] <= (symmetry ? 4 : 3)
            && limit(values[2]) == values[2] && limit(values[3]) == values[3] && limit(values[4]) == values[4];
    }

    public boolean usePin(World world, Vector3i at, @Nullable ItemStack expected) {
        if (symmetry || expected == null || !expected.equals(items.getItemStack((short) 0)) || BlueprintPlan.read(expected) == null) return false;
        var pose = BlueprintPose.read(world, expected);
        var pin = pose.anchor();
        return pin != null && configure(world, at, new int[]{pose.turns(), pose.mirror(), pin.x - at.x, pin.y - at.y, pin.z - at.z});
    }

    public boolean configure(World world, Vector3i at, int[] values) {
        if (!world.isInThread() || at(world, at.x, at.y, at.z) != this || running || !validSettings(symmetry, values)) return false;
        turns = values[0];
        mirror = values[1];
        dx = values[2];
        dy = values[3];
        dz = values[4];
        reset();
        BlockEntities.markChanged(world, at.x, at.y, at.z);
        return true;
    }

    public boolean accepts(int slot, @Nullable ItemStack stack) {
        if (slot == 0) return !running && BlueprintPlan.read(stack) != null;
        return slot > 0 && slot < items.getCapacity() && (powder(stack) || material(stack));
    }

    public int shots() { return shots; }

    void fired(int charge) {
        shots = Math.max(0, shots + charge - 1);
    }

    static boolean powder(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && POWDER.equals(stack.getItemId()) && stack.isValid()
            && stack.getQuantity() <= stack.getItem().getMaxStack()
            && stack.equals(new ItemStack(POWDER, stack.getQuantity()));
    }

    public String fuel(World world, int x, int y, int z, PlayerRef player) {
        int per = KineticSettings.current().printerPlacementsPerPowder();
        var labels = new KineticText(player);
        if (BlueprintPlacement.crate(world, x, y, z)) return labels.ui("blueprint.freeCrate");
        if (player != null && com.hytaleinfinite.kinetic.logistics.SupplyCrate.creative(world, player)) return labels.ui("blueprint.free");
        if (per == 0) return labels.ui("blueprint.noPowder");
        return shots == 0 ? labels.ui("blueprint.shots", per) : labels.ui("blueprint.left", shots);
    }

    public static boolean supply(@Nullable ItemStack stack) {
        return plain(stack) && (supplied(stack.getItemId()) || PlanWater.remainder(stack) != null);
    }

    private static boolean supplied(String id) {
        return com.hytaleinfinite.kinetic.workshop.WorkshopKit.CLIPBOARD.equals(id)
            || !com.hytaleinfinite.kinetic.workshop.PostedClipboard.ID.equals(id) && BlueprintPlan.printable(id);
    }

    /** A shopping list may also need a connector or one unmodified item for a placard. */
    public static boolean billable(@Nullable ItemStack stack) {
        return supply(stack) || plain(stack) && (PlanBelts.ITEM.equals(stack.getItemId()) || PlanDisplays.material(stack.getItemId()));
    }

    private boolean returned(@Nullable ItemStack stack) {
        if (!PlanWater.returned(stack)) return false;
        readSheet();
        return returns.contains(stack.getItemId());
    }

    boolean material(@Nullable ItemStack stack) {
        if (!plain(stack) || returned(stack)) return false;
        String id = stack.getItemId();
        if (PlanBelts.ITEM.equals(id) || supplied(id) || PlanWater.remainder(stack) != null) return true;
        readSheet();
        return layout != null && layout.cells().stream().anyMatch(c -> c.mount() && id.equals(c.item()));
    }

    static boolean plain(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && stack.isValid()
            && stack.getQuantity() <= stack.getItem().getMaxStack()
            && stack.equals(new ItemStack(stack.getItemId(), stack.getQuantity()));
    }

    /** Automation may retrieve empty water containers. The drawing and paid supplies stay protected. */
    @Override @Nonnull
    public ItemPort port(@Nullable Direction side) {
        return new ItemPort() {
            private final ContainerPort tray = ContainerPort.of(items);

            @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
                return powder(stack) || material(stack) ? tray.insert(stack, simulate) : 0;
            }

            @Override public boolean canExtract() {
                return !ItemStack.isEmpty(tray.extract(1, BlueprintStation.this::returned, true));
            }
            @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                return tray.extract(max, s -> returned(s) && filter.test(s), simulate);
            }
        };
    }

    private void readSheet() {
        var current = items.getItemStack((short) 0);
        if (initialized && Objects.equals(current, sheet)) return;
        if (initialized) reset();
        initialized = true;
        sheet = current;
        var plan = BlueprintPlan.read(current);
        layout = plan == null ? null : plan.layout(turns, axis(), symmetry);
        returns = PlanWater.outputs(layout);
        cursor = layout == null ? 0 : Math.min(cursor, layout.cells().size());
    }

    private void reset() {
        stop("");
        cursor = 0;
        initialized = false;
        layout = null;
        sheet = null;
    }

    @Nullable
    private PrintOrder saveOrder() {
        return !running || order == null ? null : order.saved(preview, paused);
    }

    private void loadOrder(@Nullable PrintOrder saved) {
        if (saved == null || !saved.valid()) return;
        order = saved;
        mode = saved.mode();
        running = true;
        paused = saved.paused;
        status = "Resuming confirmed print";
    }

    @Nullable
    private String layoutKey(World world, int x, int y, int z) {
        var source = BlueprintPlan.read(sheet);
        return source == null ? null : DrawingKey.of(world, new Vector3i(x + dx, y + dy, z + dz), turns,
            axis() + (symmetry ? 8 : 0), source);
    }

    private void reconnect(World world, int x, int y, int z) {
        readSheet();
        if (order == null || layout == null || !checkedOrder && !order.key.equals(layoutKey(world, x, y, z))) {
            stop("Drawing changed · Preview again");
            BlockEntities.markChanged(world, x, y, z);
            return;
        }
        checkedOrder = true;
        var operator = order.operator(world);
        var job = new BlueprintPreview(operator, layout, x + dx, y + dy, z + dz, mode, order.dismantle);
        if (!order.restore(job, cursor)) {
            stop("Site record changed · Preview again");
            BlockEntities.markChanged(world, x, y, z);
            return;
        }
        missing = job.skipped.cardinality();
        preview = job;
        status = "Printing";
    }

    private void stop(String reason) {
        order = null;
        checkedOrder = false;
        preview = null;
        flight = null;
        running = paused = false;
        dismantler = null;
        if (mode.destructive()) mode = Mode.REPLACE;
        delay = 0;
        status = reason;
    }

    public String status() {
        readSheet();
        if (layout == null) return ItemStack.isEmpty(sheet) ? "Insert a saved blueprint" : "Unreadable plan · Remove scroll";
        if (paused) return "Paused · Resume or stop";
        if (!status.isEmpty()) return status;
        if (cursor == layout.cells().size()) return "Complete · Move to print another";
        return cursor == 0 ? "Preview before printing" : "Stopped · Preview to resume";
    }

    public String transform() { return transform(null); }

    public String transform(String language) {
        String key = switch (axis()) {
            case 1, 2 -> symmetry ? "pair" : "reflect";
            case 3 -> symmetry ? "cross" : "reflect";
            case 4 -> "spin";
            default -> "original";
        };
        String mode = KineticText.get(language, "customUI.blueprint." + key);
        return turns * 90 + "° · " + mode.replace("{value}", axis() == 1 ? "X" : axis() == 2 ? "Z" : "XZ");
    }

    public String offset() { return "X " + dx + "  Y " + dy + "  Z " + dz; }
    public String dimensions() { readSheet(); return layout == null ? "—" : layout.dimensions(); }
    public int progress() { readSheet(); return cursor; }
    public int total() { readSheet(); return layout == null ? 0 : layout.cells().size(); }

    /** Keep the rows stable while printing, even once the last of one material has been placed. */
    public List<Material> materials() {
        readSheet();
        if (layout == null) return List.of();
        record Cost(int outstanding, int planned) {}
        var costs = new LinkedHashMap<String, Cost>();
        for (int i = 0; i < layout.cells().size(); i++) {
            int count = preview != null && preview.skipped.get(i) ? 1
                : i < cursor || preview != null && preview.present.get(i) ? 0 : 1;
            costs.merge(layout.cells().get(i).material(), new Cost(count, 1),
                (a, b) -> new Cost(a.outstanding + b.outstanding, a.planned + b.planned));
        }
        var result = new ArrayList<Material>(costs.size());
        costs.forEach((item, cost) -> {
            int available = 0;
            for (short slot = 1; slot < items.getCapacity(); slot++) {
                var stack = items.getItemStack(slot);
                if (PlanWater.MATERIAL.equals(item) ? PlanWater.remainder(stack) != null
                        : plain(stack) && item.equals(stack.getItemId())) {
                    available += stack.getQuantity();
                }
            }
            result.add(new Material(item, cost.outstanding, available, cost.planned));
        });
        return result;
    }

    public void click(World world, int x, int y, int z, PlayerRef player, String button) {
        if (!world.isInThread() || at(world, x, y, z) != this || BlueprintPreview.nearby(world, player, x, y, z, 12) == null) return;
        readSheet();
        if (button.equals("Stop")) {
            stop("Stopped · Preview to resume");
            stroke = 0;
            refreshModel = true;
        } else if (button.equals("Pause")) {
            if (!running) return;
            paused = !paused;
            if (!paused) delay = 0;
            else flight = null;
        } else if (button.equals("Stock")) {
            if (layout == null) return;
            int sent = RecipeBoard.stock(this, world, new Vector3i(x, y, z), player);
            player.sendMessage(Message.translation("kinetic.blueprint.loaded").param("count", sent));
        } else if (running) {
            return;
        } else if (button.equals("Dismantle")) {
            if (!mode.destructive() || layout == null) return;
            dismantler = dismantle(player) ? null : player.getUuid();
            preview = null;
            cursor = 0;
            status = "Preview before printing";
        } else if (button.equals("Missing") || button.equals("Feed") || button.equals("Obstructions")) {
            if (button.equals("Missing")) skip = !skip;
            else if (button.equals("Feed")) pull = !pull;
            else {
                var next = Mode.values()[(mode.ordinal() + 1) % Mode.values().length];
                reset();
                mode = symmetry && next == Mode.EXACT ? Mode.STRICT : next;
            }
        } else if (button.equals("Link") || button.equals("Diagonal")) {
            LiveMirror.toggle(world, player, this, new Vector3i(x, y, z), button.equals("Diagonal"));
            return;
        } else if (button.equals("Preview")) {
            if (layout == null || previewDelay > 0) return;
            previewDelay = 5;
            if (!dismantle(player)) dismantler = null;
            preview = new BlueprintPreview(player, layout, x + dx, y + dy, z + dz, mode, dismantle(player));
            String problem = preview.scan(world);
            status = !problem.isEmpty() ? problem : preview.confirmation();
            cursor = 0;
        } else if (button.equals("Print")) {
            if (preview == null || preview.viewer != player) {
                if (preview == null) status = "Preview before printing";
                return;
            }
            if (!preview.canRecheck()) return;
            String problem = preview.scan(world);
            preview.confirming = preview.checking() && (preview.air == null || !preview.air.checking());
            if (!problem.isEmpty()) {
                status = problem;
                return;
            }
            beginPrint(world, x, y, z, player);
        } else {
            switch (button) {
                case "Rotate" -> turns = (turns + 1) & 3;
                case "Mirror" -> mirror = symmetry ? axis() % 4 + 1 : (axis() + 1) % 4;
                case "XMinus" -> dx = limit(dx - 1);
                case "XPlus" -> dx = limit(dx + 1);
                case "YMinus" -> dy = limit(dy - 1);
                case "YPlus" -> dy = limit(dy + 1);
                case "ZMinus" -> dz = limit(dz - 1);
                case "ZPlus" -> dz = limit(dz + 1);
                default -> { return; }
            }
            reset();
        }
        BlockEntities.markChanged(world, x, y, z);
    }

    private void beginPrint(World world, int x, int y, int z, PlayerRef player) {
        String key = layoutKey(world, x, y, z);
        order = key == null ? null : new PrintOrder(player, key, mode, preview.dismantle);
        preview.authorization = order;
        checkedOrder = true;
        running = true;
        missing = 0;
        status = "Printing";
        cursor = 0;
        delay = 0;
        if (order != null) order.review(world, this, preview, cursor);
    }

    void tick(World world, int x, int y, int z) {
        if (previewDelay > 0) previewDelay--;
        if (stroke > 0 && --stroke == 0) refreshModel = true;
        if (preview == null && running && order != null && (delay == 0 || --delay == 0)) reconnect(world, x, y, z);
        if (preview != null) {
            readSheet();
            var active = preview;
            if (active != null) {
                var player = running ? BlueprintPreview.owner(world, active.viewer)
                    : BlueprintPreview.nearby(world, active.viewer, x, y, z, REACH);
                if (player == null && running && order != null) active.viewer = order.operator(world);
                if (player == null && (!running || order == null)) {
                    stop("Visit the printer · Preview to resume");
                    BlockEntities.markChanged(world, x, y, z);
                } else if (!running) {
                    if (!active.show(world, player)) stop("Preview ended · Preview again");
                    else {
                        if (active.checking()) {
                            String problem = active.advanceCheck(world);
                            status = problem.isEmpty() ? active.confirmation() : problem;
                            if (!active.checking() && active.confirming) {
                                active.confirming = false;
                                if (problem.isEmpty()) {
                                    beginPrint(world, x, y, z, active.viewer);
                                    BlockEntities.markChanged(world, x, y, z);
                                }
                            }
                        }
                        if (!running) player.getStore().getResource(BlueprintGhosts.type).request(active);
                    }
                } else if (!paused) {
                    if (order != null && active.viewer != null && order.review(world, this, active, cursor))
                        BlockEntities.markChanged(world, x, y, z);
                    if (stillPrinting(active) && (delay == 0 || --delay == 0)) {
                        int before = cursor;
                        advance(world, x, y, z, active);
                        if (before != cursor || !running) BlockEntities.markChanged(world, x, y, z);
                    }
                }
            }
        }
        if (refreshModel) {
            refreshModel = false;
            Blocks.setState(world, x, y, z, working() ? "Working" : Blocks.DEFAULT_STATE);
        }
    }

    private void advance(World world, int x, int y, int z, BlueprintPreview job) {
        var arriving = flight;
        flight = null;
        var settings = KineticSettings.current();
        int interval = settings.printerIntervalTicks();
        delay = interval;
        if (SignalInputs.level(world, x, y, z) > 0) {
            status = "Paused by signal";
            return;
        }
        var cells = job.layout.cells();
        boolean creative = BlueprintPlacement.creative(world, job);
        int steps = creative ? settings.creativePrintBudget() : settings.printerScanBudget();
        int budget = steps;
        var air = job.air;
        while (air != null && air.cleared < air.count()) {
            if (budget-- == 0) {
                delay = 1;
                return;
            }
            var at = air.position(air.cleared);
            if (!BlueprintPlan.loaded(world, at.x, at.y, at.z)) {
                status = "Waiting for loaded terrain";
                return;
            }
            var edit = air.edit(world, air.cleared, at);
            if (edit == null) {
                stop("Site changed · Preview again");
                return;
            }
            var result = BlueprintPlacement.clear(this, job, world, x, y, z, edit);
            if (preview != job) return;
            if (result != BlueprintPlacement.Step.PLACED) {
                status = result.reason(cells.getFirst(), at);
                if (!result.retry) stop(status);
                return;
            }
            status = "Clearing " + ++air.cleared + " / " + air.count();
            BlockEntities.markChanged(world, x, y, z);
            if (!creative) {
                stroke = interval;
                refreshModel = true;
                BlueprintPlacement.sound(world, at.x, at.y, at.z);
                return;
            }
        }
        while (cursor < cells.size()) {
            if (budget-- == 0) {
                delay = 1;
                return;
            }
            var target = job.target(cursor);
            if (!BlueprintPlan.loaded(world, target.x, target.y, target.z)) {
                status = "Waiting for loaded terrain";
                delay = Math.max(1, world.getTps());
                return;
            }
            if (!job.matches(world, cursor, target) && !job.ignore(world, cursor, target)) {
                job.present.clear(cursor);
                boolean launch = !creative && (arriving == null || arriving.index() != cursor);
                var step = BlueprintPlacement.place(this, job, world, x, y, z, cursor, target, launch);
                if (preview != job) return;
                if (step == BlueprintPlacement.Step.LAUNCH) {
                    flight = PrintFlight.fire(cursor, cells.get(cursor).placementItem(), x, y, z, target, interval);
                    aimed = flight;
                    retract = world.getTick() + interval + 1;
                    delay = flight.duration();
                    stroke = interval;
                    refreshModel = true;
                    status = step.reason(cells.get(cursor), target);
                    BlueprintPlacement.sound(world, x, y, z, "SFX_Kinetic_Eject");
                    return;
                }
                if (skip && step == BlueprintPlacement.Step.WAITING) {
                    job.skipped.set(cursor++);
                    missing++;
                    continue;
                }
                if (step != BlueprintPlacement.Step.PLACED) {
                    status = step.reason(cells.get(cursor), target);
                    if (!step.retry) stop(status);
                    return;
                }
                job.built.set(cursor++);
                stroke = interval;
                refreshModel = true;
                status = "Printing";
                if (!creative) {
                    delay = interval - arriving.duration();
                    BlueprintPlacement.sound(world, target.x, target.y, target.z);
                    break;
                }
                if (budget == steps - 1) BlueprintPlacement.sound(world, x, y, z);
                continue;
            }
            cursor++;
        }
        if (cursor == cells.size()) {
            int joined = PlanBonds.restore(world, job);
            int joints = job.layout.faces().size();
            String message = missing == 0 ? "Complete · Move to print another" : "Skipped " + missing + " · Preview to retry";
            stop(joints > 0 ? message + " · Joined " + joined + " / " + joints : message);
            if (missing > 0) cursor = 0;
        }
    }

    /** A placement listener may have removed this station, stopped work or changed the drawing. */
    boolean stillPrinting(BlueprintPreview job) {
        return running && !paused && preview == job && Objects.equals(sheet, items.getItemStack((short) 0));
    }

    @Override @Nonnull
    public BlueprintStation clone() {
        var copy = new BlueprintStation();
        System.arraycopy(saved, 0, copy.saved, 0, saved.length);
        copy.symmetry = symmetry;
        copy.mode = mode;
        copy.turns = turns;
        copy.mirror = mirror;
        copy.dx = dx;
        copy.dy = dy;
        copy.dz = dz;
        copy.cursor = cursor;
        copy.shots = shots;
        copy.pull = pull;
        copy.skip = skip;
        Containers.copy(items, copy.items);
        copy.loadOrder(saveOrder());
        return copy;
    }
}
