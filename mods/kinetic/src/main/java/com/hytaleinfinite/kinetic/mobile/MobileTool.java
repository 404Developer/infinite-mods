package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import java.util.List;
import javax.annotation.Nullable;

/** Settings and completed visits survive saves. Windup and inventory previews are always rechecked. */
public final class MobileTool implements Component<ChunkStore>, ItemPorts, FluidPorts {
    static ComponentType<ChunkStore, MobileTool> type;
    private static final int REMEMBER = 256;
    public static final BuilderCodec<MobileTool> CODEC = BuilderCodec.builder(MobileTool.class, MobileTool::new)
        .append(new KeyedCodec<>("Mode", Codec.STRING), (t, v) -> t.settings = t.settings.withMode(v),
            t -> t.settings.operation()).documentation("Selected work head operation.").add()
        .append(new KeyedCodec<>("Sample", Codec.STRING), (t, v) -> t.settings = t.settings.withSample(v),
            t -> t.settings.sample()).documentation("Exact item to draw from cargo, or empty for any.").add()
        .append(new KeyedCodec<>("Extended", Codec.BOOLEAN), (t, v) -> t.settings = t.settings.withReach(v),
            t -> t.settings.extended()).documentation("Reach a second cell through clear air.").add()
        .append(new KeyedCodec<>("Drawing", Codec.STRING), (t, v) -> t.settings = t.settings.withDrawing(v),
            t -> t.settings.drawing() == null ? "" : t.settings.drawing().save())
        .documentation("Operator and pinned layout for this deployer’s cargo drawing.").add()
        .append(new KeyedCodec<>("Operator", Codec.UUID_STRING), (t, v) -> t.settings = t.settings.withOperator(v),
            t -> t.settings.operator()).documentation("Player who set up the moving hand.").add()
        .append(new KeyedCodec<>("ApprovedWork", Codec.STRING_ARRAY), (t, v) -> {
            if (v.length <= REMEMBER) for (var key : v) t.approve(key, true);
        }, t -> t.approved.toArray(String[]::new))
        .documentation("Recent operator-approved strokes at exact world positions, for unattended repeats.").add()
        .append(new KeyedCodec<>("Worked", Codec.BOOLEAN), (t, v) -> t.done = v, t -> t.done)
        .documentation("This head has already completed a stroke at this stop.").add()
        .build();

    private final java.util.LinkedHashSet<String> approved = new java.util.LinkedHashSet<>();

    public boolean approved(String key) { return approved.contains(key); }

    public boolean approve(String key, boolean allow) {
        if (key == null || key.isEmpty() || key.length() > 1024) return false;
        if (!allow) return approved.remove(key);
        boolean changed = !approved.contains(key);
        approved.addLast(key);
        if (approved.size() > REMEMBER) approved.removeFirst();
        return changed;
    }

    ToolSettings settings = ToolSettings.DEFAULT;
    long until;
    private String action = Blocks.DEFAULT_STATE;
    private boolean longDock;
    String status = "";
    long started;
    long next;
    long last;
    long seen;
    private long workedAt = Long.MIN_VALUE;
    int transferred;
    boolean reversed;
    Boolean loading;
    boolean done;
    // A quarter turn replaces the block component even when its centre hasn't moved.
    // These timers belong to the tool, independent of a visit to an indexed position.
    long nextAxial;
    private long nextThrow;

    boolean idle(long tick) {
        return until <= tick && nextThrow <= tick && link == null && loading == null && arm == null
            && travel == null && !done && !reversed && transferred == 0 && target.isEmpty()
            && material.isEmpty() && workedAt == Long.MIN_VALUE && approved.isEmpty();
    }

    /** An installed hand and its moving head share the same cooldown. */
    public boolean canThrow(long tick) { return tick >= nextThrow; }
    public void thrownUntil(long tick) { nextThrow = tick; }
    Direction travel;
    String target = "";
    DockLink link;

    @Override @Nullable public ItemPort port(@Nullable Direction side) {
        return link == null ? null : link.items(this);
    }

    @Override @Nullable public FluidPort fluidPort(@Nullable Direction side) {
        var ports = fluidPorts(side);
        for (var tank : ports) if (tank.amount() > 0) return tank;
        return ports.isEmpty() ? null : ports.getFirst();
    }

    @Override public List<FluidPort> fluidPorts(@Nullable Direction side) {
        return link == null ? List.of() : link.tanks(this);
    }

    @Nullable
    public static MobileTool at(World world, long pos) {
        var head = BlockEntities.get(type, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return head != null ? head : MountedMachines.head(world, pos);
    }

    private String material = "";

    public MobileTool bit(String filter) {
        material = filter;
        return this;
    }

    boolean accepts(com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType block) {
        return material.isEmpty() || block != null && material.equals(Blocks.withoutState(block).getId());
    }

    // A stationary head travelling with its own inventory always works through a one-cell gap.
    @Nullable Deployer arm;

    public MobileTool hand(Deployer mounted) {
        arm = mounted;
        var mode = mounted.punching() ? ToolSettings.Mode.STRIKE : ToolSettings.Mode.USE;
        var attached = new ToolSettings(mode.name(), mounted.supply(), true, null, mounted.owner());
        if (!attached.equals(settings)) settings = attached;
        return this;
    }

    public String action(long tick) {
        return tick < until ? action : Blocks.DEFAULT_STATE;
    }

    /** The comparator reads the same phase for either gap. Only the sleeve travel differs. */
    public String animation(long tick) {
        String phase = action(tick);
        return longDock && tick < until ? phase + "Far" : phase;
    }

    void dock(String phase, long expires, boolean far) {
        show(phase, expires);
        longDock = far;
    }

    String pose(long tick) {
        // Placed sockets already have extended geometry and play their own opening stroke.
        String clip = action(tick);
        if ("Extending".equals(clip) || "Linked".equals(clip)) return longDock ? "LinkedFar" : "Linked";
        return clip;
    }

    // A dock or a stroke can begin on the last tick of travel, before the renderer uncovers us.
    void show(String state, long expires) {
        action = state;
        longDock = false;
        until = expires;
    }

    /** Keep progress only for the same stroke in the same direction. Never retain a planned action. */
    boolean work(@Nullable WorkshopJobs.Stroke stroke, Direction way, long tick, int rate) {
        if (done) return false;
        if (stroke == null) {
            target = "";
            return false;
        }
        if (!stroke.key().equals(target) || travel != way) {
            travel = way;
            target = stroke.key();
            next = tick + Math.max(2, Math.round(rate * stroke.seconds()));
            status = "Working";
            show("Working", next + 4);
            return true;
        }
        if (tick < next) return true;
        if (stroke.action().getAsBoolean()) {
            done = true;
            workedAt = tick;
            status = "Stroke complete";
            show("Working", tick + Math.max(3, rate / 4));
        }
        return false;
    }

    /** Begin a fresh visit after the carrier has committed its departure. Keep the tool settings. */
    public void reset() {
        if (link != null) link.close();
        started = next = last = seen = until = 0;
        action = Blocks.DEFAULT_STATE;
        longDock = false;
        transferred = 0;
        loading = null;
        done = false;
        travel = null;
        target = status = "";
    }

    boolean reverseSignal() { return "REVERSE".equals(settings.operation()); }

    public boolean done() { return done; }
    public boolean workedAt(long tick) { return workedAt == tick; }
    public String status() { return status; }
    public String operation(String name) { return ToolSettings.configurable(name) ? settings.mode(name).name() : ""; }
    @Nullable public java.util.UUID operator() { return settings.operator(); }
    public String sample() { return settings.sample(); }
    public boolean extended() { return settings.extended(); }

    @Nullable public static int[] preset(World world, long pos) {
        var tool = at(world, pos);
        return tool == null ? null : tool.settings.preset(MobileWorkshop.id(world, pos));
    }

    @Nullable public static String describe(String name, int[] data) {
        var selection = ToolSettings.parse(name, data);
        return selection == null ? null : selection.describe(name);
    }

    static void restore(World world, long pos, MobileTool saved) {
        var tool = at(world, pos);
        if (tool == null || tool == saved) return;
        tool.approved.clear();
        tool.approved.addAll(saved.approved);
        tool.nextThrow = saved.nextThrow;
        tool.nextAxial = saved.nextAxial;
        restore(world, pos, saved.settings, saved.done);
    }

    void replaceSettings(World world, long pos, ToolSettings selection) {
        approved.clear();
        restore(world, pos, selection, false);
    }

    static void restore(World world, long pos, ToolSettings saved, boolean done) {
        var tool = at(world, pos);
        if (tool == null) return;
        tool.reset();
        tool.settings = saved;
        tool.done = done;
        MobileWorkshop.changed(world, pos);
    }

    @Override public MobileTool clone() {
        var copy = new MobileTool();
        copy.settings = settings;
        copy.approved.addAll(approved);
        copy.done = done;
        copy.nextThrow = nextThrow;
        copy.nextAxial = nextAxial;
        return copy;
    }
}
