package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.FieldImpact;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.machine.BurstDrive;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.circuitry.machine.UpgradeRack;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The controller holds the charge, paid work and output for its entire assembly. */
public final class MiningMachine implements BlockConfigSync.Configurable<MiningMachine>, EnergyStorage, ItemPorts {
    public static final String ID = "CircuitryMiningMachine";
    private static final int CAPACITY = 20_000;
    private static final int BASE_COST = 1024;
    private static final int HUNT_HZ = 4, MAX_RECHARGE_HZ = 20, RECHARGE_PULSE = 1024;

    public enum Kind {
        DRILL(20, 1024, 20_000, 1), LASER(8, 128, 1024, 3);

        final int steps, charge, limit, slots;

        Kind(int steps, int charge, int limit, int slots) {
            this.steps = steps;
            this.charge = charge;
            this.limit = limit;
            this.slots = slots;
        }
    }

    public enum Hunt { HOSTILE, WILDLIFE, ALL }
    public enum HuntRange { FULL, NEAR, MEDIUM, FITTINGS }

    public enum Status { IDLE, NO_NODE, NO_ENERGY, FULL, PAUSED, WORKING, UNLOADED, BLOCKED,
        SCANNING, BORDER_CHANGED, PROTECTED, OWNER_AWAY, COMPLETE, GROWING }

    public static final BuilderCodec<MiningMachine> CODEC = BuilderCodec.builder(MiningMachine.class, MiningMachine::new)
        .documentation("Drills a deposit or mines physical blocks with an authorized laser.")
        .append(new KeyedCodec<>("Kind", Codec.STRING), (m, v) -> m.configure(Kind.valueOf(v)), m -> m.kind.name())
        .documentation("The extraction mechanism.").add()
        .append(new KeyedCodec<>("Builder", Codec.UUID_STRING), (m, v) -> m.builder = v, m -> m.builder)
        .documentation("Builder presented by the drill when using deposits. Legacy machines may be unbound.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (m, v) -> m.energy = v, MiningMachine::getAmount)
        .documentation("Buffered energy.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.output), MiningMachine::output)
        .documentation("Collected resources.").add()
        .append(new KeyedCodec<>("AllFaces", Codec.BOOLEAN), (m, v) -> m.allFaces = v, MiningMachine::allFaces)
        .documentation("Allow extraction on every face. Existing machines export below unless explicitly changed.").add()
        .append(new KeyedCodec<>("VoidProducts", Codec.STRING_ARRAY), MiningMachine::readVoidProducts,
            m -> m.voidProducts.toArray(String[]::new))
        .documentation("Exact drop IDs to discard on extraction. Empty by default.").add()
        .append(new KeyedCodec<>("Cursor", Codec.INTEGER), (m, v) -> m.cursor = v, m -> m.cursor)
        .documentation("Where to resume searching after a successful extraction.").add()
        .append(new KeyedCodec<>("ScanCursor", Codec.INTEGER), (m, v) -> m.scanCursor = Math.max(0, v), m -> m.scanCursor)
        .documentation("Next cell of a quarry cube.").add()
        .append(new KeyedCodec<>("PendingCut", Codec.BOOLEAN), (m, v) -> m.pendingCut = v, m -> m.pendingCut)
        .documentation("An interrupted laser cut must reacquire the same target before resuming.").add()
        .append(new KeyedCodec<>("PendingFixture", LaserRun.Receiver.CODEC),
            (m, v) -> m.pendingFixture = v, m -> m.pendingFixture)
        .documentation("Installation of the fixture under an unfinished cut.").add()
        .append(new KeyedCodec<>("Position", Codec.LONG), (m, v) -> m.position = v, m -> m.position)
        .documentation("Selected work position.").add()
        .append(new KeyedCodec<>("Metal", Codec.STRING), (m, v) -> m.metal = v, m -> m.metal)
        .documentation("Deposit metal or laser target block ID.").add()
        .append(new KeyedCodec<>("Burst", Codec.DOUBLE), (m, v) -> m.burst.restore(v), m -> m.burst.seconds())
        .documentation("Signed seconds of Burst charge or recovery.").add()
        .append(new KeyedCodec<>("Quarry", Codec.BOOLEAN), (m, v) -> m.quarry = v, MiningMachine::quarry)
        .documentation("Whether the laser is following a marked perimeter.").add()
        .append(new KeyedCodec<>("Steps", Codec.INTEGER), (m, v) -> m.steps = v, m -> m.steps)
        .documentation("Completed steps. Only drill progress is restored on load.").add()
        .append(new KeyedCodec<>("Plot", QuarryPlan.CODEC), (m, v) -> m.plan = v, m -> m.plan)
        .documentation("Laser ownership, perimeter and depth selection.").add()
        .afterDecode(MiningMachine::validate)
        .build();

    public static final int VOID_SLOTS = 9;
    private List<String> voidProducts = List.of();
    private Kind kind = Kind.DRILL;
    @Nullable UUID builder;
    private long energy;
    private long reservedPulse;
    private SimpleItemContainer output = new SimpleItemContainer((short) Kind.DRILL.slots);
    private boolean allFaces;
    private long outputRevision;
    private boolean changingOutput;
    private boolean checkingOutput;
    private final EnergyRate incoming = new EnergyRate();
    private final EnergyRate used = new EnergyRate();
    private long ticks;
    private int received;
    private int steps;
    private boolean pendingCut;
    boolean verifyCut;
    @Nullable private LaserRun.Receiver pendingFixture;
    @Nullable private FieldFixtures.Fixture fixture;
    private int laserPrice = BASE_COST;
    final BurstDrive burst = new BurstDrive();
    private double stepBudget;
    private UpgradeRack rack;
    int scanCursor;
    private double huntDelay;

    void upgrade(UpgradeRack value) { rack = value; }

    /** Keep the fraction of a tick left over from the last interval, never a backlog of skipped shots. */
    boolean huntReady() {
        if (huntDelay > 1e-9) return false;
        huntDelay = 1d / HUNT_HZ + Math.max(-.05, huntDelay);
        return true;
    }

    // Keep small packs within their per-pulse limit by speeding up first. Above twenty pulses
    // per second only larger packs can absorb the extra power. Efficiency never creates energy.
    private double rechargeSpeed() { return rack == null ? 1 : rack.speedFactor(); }
    private double rechargeHz() { return Math.min(MAX_RECHARGE_HZ, HUNT_HZ * rechargeSpeed()); }
    long rechargePulse() {
        return Math.min(Equipment.PACK.rate(), Math.round(RECHARGE_PULSE * HUNT_HZ * rechargeSpeed() / rechargeHz()));
    }
    long rechargeRate() { return Math.round(rechargePulse() * rechargeHz()); }
    void recharged() { huntDelay += 1 / rechargeHz() - 1d / HUNT_HZ; }

    long[] mountPositions() { return rack == null ? new long[0] : rack.mountPositions(); }
    boolean stillFitted(World world, long controller) { return rack != null && rack.sameOptics(world, controller); }

    public boolean hunts() { return !locked() && !plan.power && rack != null && rack.hunter() > 0; }
    public Hunt huntMode() { return plan.hunt; }
    public HuntRange huntRange() { return plan.huntRange; }
    int hunters() { return rack == null ? 0 : rack.hunter(); }
    public double huntRadius() {
        return switch (plan.huntRange) {
            case FULL -> 64.5;
            case NEAR -> 4.5;
            case MEDIUM -> 16.5;
            case FITTINGS -> hunters() >= 3 ? 64.5 : hunters() == 2 ? 16.5 : 4.5;
        };
    }
    public boolean spareYoung() { return rack != null && rack.harvest(); }
    private double opticalSpeed(double seconds) { return rack == null ? 1 : rack.speedFactor() * burst.factor(rack.burst(), seconds); }
    float shotDamage() { return (float) (32 * opticalSpeed(0)); }
    public int shotCost() { return rack == null ? 1024 : Math.clamp((int) (1024 * rack.costFactor()), 1, CAPACITY); }
    public boolean transmitting() { return !locked() && plan.power; }
    int yieldLevel() { return rack == null ? 0 : Math.min(3, rack.yield()); }
    boolean specimen() { return rack != null && rack.specimen(); }
    public boolean repeat() { return plan.repeat; }
    public boolean follow() { return plan.follow; }
    public int radius() {
        if (rack == null || locked() || transmitting() || hunts()) return 0;
        int count = rack.quarry();
        // Preserve the established 5/9/13/17 widths. Further fittings, including those in Hearts,
        // each extend both sides by one block. The beam's reach still bounds each contact.
        return Math.min(MiningTargets.RANGE, count + Math.min(4, count));
    }
    /** Store progress in work steps. A live TPS change only affects the next elapsed interval. */
    void budget(int tps) {
        if (kind == Kind.LASER) {
            double elapsed = 1d / tps;
            stepBudget += 20 * opticalSpeed(elapsed) * elapsed;
        } else {
            // The drill can spend every complete 1,024 E step currently in its reserve.
            stepBudget = energy / nextCharge();
        }
    }

    boolean stepReady() { return stepBudget >= 1 - 1e-9; }
    void resetBudget() { stepBudget = 0; }
    void capBudget() { stepBudget = Math.min(stepBudget, 1); }

    boolean takeStep() {
        if (!stepReady()) return false;
        stepBudget = Math.max(0, stepBudget - 1);
        return true;
    }

    /** A hit, armour change or receiving port can synchronously stop or refill this head.
     * Reserve the offer and its storage space until the actual payment is known. */
    long pulse(long offer, LongSupplier deliver) {
        if (offer <= 0 || reservedPulse != 0 || energy < offer) return 0;
        reservedPulse = offer;
        try {
            long accepted = Math.clamp(deliver.getAsLong(), 0, offer);
            if (accepted > 0) {
                energy -= accepted;
                used.add(ticks, accepted);
            }
            return accepted;
        } finally {
            reservedPulse = 0;
        }
    }

    boolean current(World world, long controller, LaserRun run) {
        return plan.run == run && fitted(world, controller);
    }

    void beam(String label, long target) {
        position = target;
        status = Status.WORKING;
        metal = label;
        product = "";
    }
    private String metal = "";
    private long position;
    private boolean quarry;
    QuarryPlan plan = new QuarryPlan();
    int cursor;
    double retry;
    Status status = Status.IDLE;
    private String product = "";

    private void readVoidProducts(String[] ids) {
        var selection = new ArrayList<String>(VOID_SLOTS);
        for (String id : ids) {
            if (id != null && !id.isBlank() && !selection.contains(id)) selection.add(id);
            if (selection.size() == VOID_SLOTS) break;
        }
        voidProducts = List.copyOf(selection);
    }

    /** Stable snapshot for a menu. Editing one controller never changes another. */
    public List<String> voidList() { return voidProducts; }

    public boolean voids(String product) {
        return kind == Kind.LASER && product != null && voidProducts.contains(product);
    }

    public boolean toggleVoid(String product) {
        if (kind != Kind.LASER || product == null || product.isBlank()) return false;
        var next = new ArrayList<>(voidProducts);
        if (!next.remove(product)) {
            if (next.size() == VOID_SLOTS) return false;
            next.add(product);
        }
        voidProducts = List.copyOf(next);
        retry = 0;
        return true;
    }

    public void clearVoid() { voidProducts = List.of(); }

    // A drill produces one ordinary item. A laser checks its entire drop table through LaserBreaks.
    boolean canCollect(String product) {
        return voids(product) || output.canAddItemStack(new ItemStack(product), false, true);
    }

    public Kind kind() { return kind; }
    public Status status() { return status; }
    public boolean working() { return status == Status.WORKING; }
    public float inPerTick() { return incoming.perTick(ticks); }
    public float usedPerTick() { return used.perTick(ticks); }
    /** The source rock sets the price, even if its drop is on the void list. */
    public static int laserCost(String sourceBlockId) {
        if (sourceBlockId == null || sourceBlockId.isBlank()) return BASE_COST;
        var store = BlockType.getAssetStore();
        if (store == null) return BASE_COST;
        return laserCost(BlockBreaking.hardness(store.getAssetMap().getAsset(sourceBlockId)));
    }

    static int laserCost(float hardness) {
        if (!Float.isFinite(hardness) || hardness < 0) return BASE_COST;
        return Math.clamp((int) (BASE_COST * Math.sqrt(hardness)), 1, CAPACITY);
    }

    private int workSteps() { return kind == Kind.LASER ? Math.ceilDiv(laserPrice, kind.charge) : kind.steps; }
    public float progressShare() { return steps / (float) workSteps(); }
    public int cost() { return kind == Kind.LASER ? (rack == null ? laserPrice : Math.max(1,
        (int) (laserPrice * rack.costFactor() / rack.speedFactor()))) : kind.steps * kind.charge; }
    int nextCharge() { return kind == Kind.LASER ? cost() : kind.charge; }
    public int outputSlots() { return kind.slots; }
    public SimpleItemContainer output() { return output; }
    public String target() { return metal.isEmpty() ? "None" : Deposits.label(metal); }
    public String product() { return product.isEmpty() ? "None" : product; }
    public boolean quarry() { return quarry; }
    public boolean locked() { return plan.locked(); }
    public boolean running() { return kind == Kind.LASER && plan.run != null; }
    public boolean cutting() { return running(); }
    public boolean permits(UUID player) { return plan.permits(player); }
    public int width() { return plan.width; }
    public int length() { return plan.length; }
    public int depth() { return plan.depth; }
    public long aim() { return plan.aim; }
    public long inputLimit() { return kind.limit + (rack == null ? 0 : rack.transferBonus()); }

    /** Speed adds optical work per tick. Cable input is unchanged and a beam still draws from storage. */
    public long transmissionLimit() {
        return inputLimit() + (kind == Kind.LASER && rack != null ? Math.round(kind.charge * (rack.speedFactor() - 1)) : 0);
    }
    long position() { return position; }

    @Override public long getAmount() { return energy - reservedPulse; }
    @Override public long getCapacity() { return Math.max(energy, CAPACITY + (rack == null ? 0 : rack.capacityBonus())); }
    public void setEnergy(long amount) { energy = reservedPulse + Math.clamp(amount, 0, getCapacity() - reservedPulse); }
    long portableCapacity() { return CAPACITY + (kind == Kind.LASER ? UpgradeRack.maxStorageBonus(29) : 0); }
    void restoreEnergy(long amount) { energy = Math.max(reservedPulse, Math.clamp(amount, 0, portableCapacity())); }
    @Override public boolean canExtract() { return false; }
    @Override public long extract(long amount, boolean simulate) { return 0; }

    @Override
    public long insert(long amount, boolean simulate) {
        long accepted = Math.max(0, Math.min(amount, Math.min(getCapacity() - energy, inputLimit() - received)));
        if (accepted > 0 && !simulate) {
            energy += accepted;
            received += (int) accepted;
            incoming.add(ticks, accepted);
        }
        return accepted;
    }

    public boolean allFaces() { return allFaces; }
    public long outputRevision() { return outputRevision; }

    private boolean mayRoute(World world, long pos, PlayerRef player) {
        var actor = player.getReference();
        return QuarryWork.present(world, player, pos, 8) && actor != null
            && actor.getStore().getComponent(actor, PlayerRef.getComponentType()) == player
            && (kind == Kind.DRILL ? builder == null || builder.equals(player.getUuid()) : permits(player.getUuid()))
            && fitted(world, pos);
    }

    private boolean fitted(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return Blocks.base(world, x, y, z) == pos && MiningMachines.at(world, x, y, z) == this
            && Assemblies.isReady(world, x, y, z);
    }

    /** The button authorizes output routing only. It cannot edit or start a mining program. */
    public boolean toggleOutput(World world, long pos, PlayerRef player, long revision) {
        if (!world.isInThread() || changingOutput || revision != outputRevision || !mayRoute(world, pos, player)) return false;
        var parts = Assemblies.parts(world, pos);
        var ref = player.getReference();
        changingOutput = true;
        try {
            if (!FieldImpact.use(world, pos, player.getUuid(), kind == Kind.DRILL ? MiningMachines.DRILL : MiningMachines.LASER,
                    "Output") || player.getReference() != ref || !mayRoute(world, pos, player)
                    || Assemblies.parts(world, pos) != parts || revision != outputRevision) return false;
            allFaces = !allFaces;
            outputRevision++;
            BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            return true;
        } finally {
            changingOutput = false;
        }
    }

    @Override @Nullable
    public ItemPort port(World world, int x, int y, int z, @Nullable Direction side) {
        long pos = BlockPos.pack(x, y, z);
        // Every rebuild allocates a fresh parts array, even when the same controller survives.
        var parts = Assemblies.parts(world, pos);
        return outputPort(side, () -> allowedOutput(world, pos, parts, side));
    }

    /** Existing bottom and whole-machine lookups are unchanged. A new face must still be
     * approved after the receiver's filter, even when it retains a port between ticks. */
    private boolean allowedOutput(World world, long pos, long[] parts, @Nullable Direction side) {
        if (!world.isInThread() || Assemblies.parts(world, pos) != parts || !fitted(world, pos)) return false;
        if (side == null || side == Direction.DOWN || !MachinePermissions.registered()) return true;
        if (checkingOutput || changingOutput) return false;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var host = Blocks.type(world, x, y, z);
        if (host == null) return false;
        checkingOutput = true;
        try {
            boolean drill = kind == Kind.DRILL;
            var owner = drill ? builder : plan.owner;
            var contact = new MachinePermissions.Contact(world, owner, x, y, z, side, MachinePermissions.Kind.USE,
                drill ? MiningMachines.DRILL : MiningMachines.LASER, host, ItemStack.EMPTY, "Output");
            return MachinePermissions.check(contact) != MachinePermissions.Decision.DENY
                && Objects.equals(owner, drill ? builder : plan.owner)
                && Assemblies.parts(world, pos) == parts && fitted(world, pos);
        } finally {
            checkingOutput = false;
        }
    }

    @Override @Nullable
    public ItemPort port(@Nullable Direction side) {
        return outputPort(side, () -> true);
    }

    @Nullable
    private ItemPort outputPort(@Nullable Direction side, BooleanSupplier installed) {
        if (!allFaces && side != null && side != Direction.DOWN) return null;
        long revision = outputRevision;
        var tray = output;
        var source = new ContainerPort(List.of(), List.of(tray));
        return new ItemPort() {
            @Override public boolean canInsert() { return false; }
            @Override public int insert(@Nonnull ItemStack stack, boolean simulate) { return 0; }
            @Override public boolean canExtract() {
                return output == tray && revision == outputRevision && installed.getAsBoolean()
                    && revision == outputRevision && output == tray;
            }
            @Override @Nullable
            public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                if (!canExtract()) return null;
                return source.extract(max, item -> canExtract() && filter.test(item) && canExtract(), simulate);
            }
        };
    }

    List<ItemStack> contents() { return Containers.stacks(output); }

    void beginTick(int rate) {
        // Store seconds, so a live TPS change only changes this tick's elapsed time.
        double elapsed = 1d / rate;
        huntDelay = huntDelay > 1e-9 ? huntDelay - elapsed : 0;
        retry = Math.max(0, retry - elapsed);
        plan.attached();
        received = 0;
        ticks++;
    }

    // A loaded laser can tick before its adjacent lever has published its first level.
    // Allow two signal samples before starting a paid step in a newly loaded section.
    boolean awaitingSignals(int rate) {
        return kind == Kind.LASER && ticks <= Math.ceilDiv(rate * 2, 20);
    }

    boolean clearTarget(boolean area) {
        boolean changed = !metal.isEmpty() || quarry != area || steps != 0;
        fixture = null;
        pendingCut = verifyCut = false;
        pendingFixture = null;
        steps = 0;
        position = 0;
        metal = "";
        product = "";
        laserPrice = BASE_COST;
        quarry = area;
        return changed;
    }

    boolean matches(long pos, String material, boolean area) {
        return position == pos && metal.equals(material) && quarry == area;
    }

    boolean paid() { return steps > 0; }

    void restartSurvey() {
        clearTarget(locked());
        plan.resetSearch();
        plan.focus = 0;
        cursor = 0;
        scanCursor = 0;
        retry = 0;
        resetBudget();
        status = Status.IDLE;
    }

    void stop(World world, long controller, Status reason) {
        if (plan.run != null) LaserEndpoint.revoke(world, controller, plan.run);
        plan.disarm();
        restartSurvey();
        status = reason;
    }

    boolean sameFixture(World world, MiningTargets.Site site) {
        if (pendingFixture != null) {
            return site.fixture() != null && (pendingFixture.identity() != null || !site.fixture().installed() && !verifyCut)
                && pendingFixture.equals(LaserRun.Receiver.read(world, site.pos(), false));
        }
        if (site.fixture() == null) return true;
        // A device inserted in front of a running stroke cannot inherit its authorization.
        if (pendingCut || verifyCut) return false;
        pendingFixture = LaserOperator.fixture(world, this, site);
        return pendingFixture != null && (pendingFixture.identity() != null || !site.fixture().installed());
    }

    /** Reprice a replacement before testing the reserve. Never carry steps from a different face. */
    boolean ready(MiningTargets.Site site) {
        if (kind == Kind.LASER && !running()) return false;
        // An equally empty replacement cannot inherit a paid or paused stroke.
        if (fixture != null && !fixture.same(site.fixture())) {
            status = Status.PROTECTED;
            return false;
        }
        fixture = site.fixture();
        pendingCut = kind == Kind.LASER;
        if (!matches(site.pos(), site.metal(), site.quarry()) || !product.equals(site.product())) {
            steps = 0;
            if (kind == Kind.LASER) laserPrice = laserCost(site.metal());
            metal = site.metal();
            product = site.product();
            position = site.pos();
            quarry = site.quarry();
        }
        cursor = site.index();
        if (energy < nextCharge()) {
            status = Status.NO_ENERGY;
            return false;
        }
        return true;
    }

    /** The drill pays per step. A laser pays for a successful physical extraction, including voided drops. */
    boolean advance(MiningTargets.Site site, Predicate<List<ItemStack>> cut, Consumer<ItemStack> deliver) {
        boolean laser = kind == Kind.LASER;
        if (!ready(site)) return false;
        boolean complete = steps + 1 == workSteps();
        List<ItemStack> drops = complete && laser ? new ArrayList<>() : List.of();
        if (complete) {
            if (!laser && !canCollect(site.product())) {
                status = Status.FULL;
                return false;
            }
            var run = plan.run;
            if (laser && !cut.test(drops)) {
                if (plan.run == run) status = Status.PROTECTED;
                return false;
            }
        }
        status = Status.WORKING;
        if (!laser || complete) {
            int spent = nextCharge();
            energy -= spent;
            used.add(ticks, spent);
        }
        if (++steps == workSteps()) {
            steps = 0;
            fixture = null;
            pendingCut = verifyCut = false;
            pendingFixture = null;
            cursor = (cursor + 1) % site.count();
            // The tray can synchronously stop a laser, remove the head or recharge a drill.
            // A listener sees a completed stroke and can never be billed for it again.
            if (laser) drops.forEach(deliver);
            else deliver.accept(new ItemStack(site.product()));
        }
        return true;
    }

    private void configure(Kind value) {
        kind = value;
        if (kind.slots != output.getCapacity()) {
            var resized = new SimpleItemContainer((short) kind.slots);
            Containers.copy(output, resized);
            output = resized;
        }
    }

    private void validate() {
        restoreEnergy(energy);
        if (kind == Kind.LASER) {
            builder = null;
            // A cut is paid at commit. Survey from the last cursor and check the actual block
            // again, never inherit an unfinished stroke or infer authority from old sampling data.
            if (!running()) restartSurvey();
            else {
                if (pendingCut) {
                    steps = 0;
                    product = "";
                    laserPrice = laserCost(metal);
                    verifyCut = true;
                } else clearTarget(locked());
                cursor = locked() ? Math.clamp(cursor, 0, width() * length() - 1) : 0;
                int diameter = 2 * plan.radius + 1;
                scanCursor = Math.clamp(scanCursor, 0, diameter * diameter * diameter - 1);
            }
            return;
        }
        clearVoid();
        plan = new QuarryPlan();
        cursor = Math.max(0, cursor);
        if (!Deposits.GENERATED.contains(metal) || steps < 0 || steps >= kind.steps || quarry) {
            clearTarget(false);
        } else {
            product = Deposits.product(metal);
        }
    }

    @Override
    public void copySettingsFrom(@Nonnull MiningMachine template) {
        if (kind != template.kind) {
            configure(template.kind);
            plan = new QuarryPlan();
            cursor = 0;
            clearTarget(false);
        }
        validate();
    }

    @Override
    public MiningMachine cloneSerializable() {
        var copy = clone();
        if (kind == Kind.LASER) {
            copy.plan.snapshotOf(plan);
            copy.pendingCut = pendingCut;
            copy.pendingFixture = pendingFixture;
            copy.position = position;
            copy.metal = metal;
            copy.quarry = quarry;
            copy.cursor = cursor;
            copy.scanCursor = scanCursor;
        }
        return copy;
    }

    @Override
    public MiningMachine clone() {
        var copy = new MiningMachine();
        copy.configure(kind);
        copy.builder = builder;
        copy.energy = getAmount();
        copy.cursor = cursor;
        copy.position = position;
        copy.metal = metal;
        copy.quarry = quarry;
        copy.steps = steps;
        copy.laserPrice = laserPrice;
        copy.burst.restore(burst.seconds());
        copy.status = status;
        copy.product = product;
        copy.plan = plan.copy();
        copy.allFaces = allFaces;
        copy.voidProducts = voidProducts;
        if (running()) copy.restartSurvey();
        Containers.copy(output, copy.output);
        return copy;
    }
}
