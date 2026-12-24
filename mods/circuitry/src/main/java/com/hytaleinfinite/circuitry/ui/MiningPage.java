package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.DrillAccess;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Kind;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.mining.QuarryWork.Action;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A live drill or laser console. A laser owner can discard specific future drops without moving a sample. */
public final class MiningPage extends ServicePage<MiningMachine> {
    public static final String DRILL = MiningMachines.DRILL;
    public static final String LASER = MiningMachines.LASER;
    private static final List<String> KEYS = List.of("Perimeter", "Reach", "Excavate", "Stop", "Void", "Back", "ClearVoid", "RunMode");

    private final MiningMachine machine;
    private final boolean laser;
    private final long[] assembly;
    private long shownOutput;
    private final List<Slot> trays;
    private final SimpleItemContainer samples;
    private final String[] displayedOutput;
    private List<String> displayedList = List.of();
    private Preview preview;
    private DrillAccess.Survey bore;
    private boolean surveyed;
    private boolean disconnected;
    private boolean editing;
    private long noticeUntil;
    private String notice = "";

    private MiningPage(PlayerRef player, World world, Vector3i base, MiningMachine machine) {
        // A replacement controller cannot inherit a viewer's open page, inventory or authority.
        super(player, world, base, machine.kind() == Kind.DRILL ? DRILL : LASER,
            (w, x, y, z) -> MiningMachines.at(w, x, y, z) == machine ? machine : null);
        this.machine = machine;
        assembly = Assemblies.parts(world, BlockPos.pack(x, y, z));
        laser = machine.kind() == Kind.LASER;
        displayedOutput = new String[machine.outputSlots()];
        samples = laser ? new SimpleItemContainer((short) MiningMachine.VOID_SLOTS) : null;
        var slots = new ArrayList<Slot>();
        for (int i = 0; i < machine.outputSlots(); i++) {
            slots.add(Slot.output("Output" + (i + 1), machine.output(), i));
        }
        if (laser) {
            for (int i = 0; i < MiningMachine.VOID_SLOTS; i++) {
                slots.add(Slot.output("Void" + (i + 1), samples, i));
            }
        }
        trays = List.copyOf(slots);
    }

    @Nullable
    public static MiningPage drill(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return create(player, world, pos, Kind.DRILL);
    }

    @Nullable
    public static MiningPage laser(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return create(player, world, pos, Kind.LASER);
    }

    @Nullable
    private static MiningPage create(PlayerRef player, World world, Vector3i pos, Kind kind) {
        Vector3i base = MiningMachines.controller(world, pos.x, pos.y, pos.z);
        if (base == null) return null;
        var machine = MiningMachines.at(world, base.x, base.y, base.z);
        if (machine == null || machine.kind() != kind) return null;
        MiningPage page = new MiningPage(player, world, base, machine);
        return page.isThere() ? page : null;
    }

    @Nonnull
    @Override
    protected Collection<String> buttons() {
        var buttons = new ArrayList<>(super.buttons());
        buttons.add("Ports");
        if (laser) buttons.addAll(KEYS);
        return buttons;
    }

    @Nonnull
    @Override
    protected List<Slot> slots() {
        return disconnected ? List.of() : trays;
    }

    private void notice(String message) {
        notice = message;
        noticeUntil = world.getTick() + Math.max(1, world.getTps()) * 3L;
    }

    /** What Start will authorize. Keep the warning accurate before an unlocked border is claimed. */
    private record Preview(Direction front, WorkArea area, boolean locked, int depth, long aim, int radius,
                           boolean repeat, boolean follow, boolean power, @Nullable MiningMachine.Hunt hunt,
                           MiningMachine.HuntRange range, double huntRadius, List<String> voids,
                           @Nullable QuarryWork.Supply supply) {}

    @Nullable
    private Preview survey() {
        var front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
        if (front == null || front.dy != 0) return null;
        var area = WorkArea.find(world, BlockPos.pack(x, y, z), front, 2, WorkArea.STANDARD);
        return new Preview(front, area, machine.locked(), machine.depth(), machine.aim(), machine.radius(),
            machine.repeat(), machine.follow(), machine.transmitting(), machine.hunts() ? machine.huntMode() : null,
            machine.huntRange(), machine.huntRadius(), List.copyOf(machine.voidList()),
            area.present() || area.unloaded() ? null : QuarryWork.supply(world, BlockPos.pack(x, y, z), front, machine));
    }

    @Override
    protected void show(@Nonnull View view) {
        // Opening a fitted rig checks the bed once. A page can initially build inside a player
        // interaction, so wait for its first normal refresh before dispatching any native events.
        if (!laser && !surveyed && world.isInThread() && !world.getEntityStore().getStore().isProcessing()) {
            surveyed = true;
            bore = DrillAccess.survey(world, playerRef, machine, BlockPos.pack(x, y, z));
            // A native listener may have dismantled or replaced the controller mid-frame.
            disconnected = !isThere();
        }
        if (disconnected) return;
        super.show(view);
        if (laser && !machine.running()) preview = survey();
    }

    private boolean nearby() {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return false;
        var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return transform != null && transform.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64;
    }

    private boolean canConfigure() {
        if (!nearby() || block() != machine || Blocks.base(world, x, y, z) != BlockPos.pack(x, y, z)) {
            notice(words("miningLaser.near"));
            return false;
        }
        if (!machine.permits(playerRef.getUuid())) {
            notice(words("quarry.owner"));
            return false;
        }
        return true;
    }

    @Override
    protected boolean requiresCurrentView(@Nonnull String button) {
        return "Ports".equals(button) || super.requiresCurrentView(button);
    }

    @Override
    protected void click(@Nonnull String button) {
        if ("Ports".equals(button)) {
            long pos = BlockPos.pack(x, y, z);
            if (!editing && !disconnected && block() == machine && assembly == Assemblies.parts(world, pos)) {
                if (machine.toggleOutput(world, pos, playerRef, shownOutput)) noticeUntil = 0;
                else notice(words("mining.portsDenied"));
            }
            return;
        }
        if (!laser) {
            super.click(button);
            return;
        }
        noticeUntil = 0;
        if ("Back".equals(button)) {
            editing = false;
            return;
        }
        if (!canConfigure()) return;
        if ("Stop".equals(button)) {
            // A delayed stop must never become permission to start another run.
            if (machine.running()) configure(Action.STOP);
        } else if (editing) {
            if ("ClearVoid".equals(button) && currentList()) {
                machine.clearVoid();
                BlockEntities.markChanged(world, x, y, z);
                notice(words("void.cleared"));
            }
        } else if ("Void".equals(button)) {
            editing = true;
        } else if ("Excavate".equals(button)) {
            if (machine.running()) return;
            if (preview == null || !preview.equals(survey())) notice(words("miningLaser.changed"));
            else configure(Action.START);
        } else if ("RunMode".equals(button)) {
            if (machine.running()) notice(words("quarry.stopFirst"));
            else if (preview == null || !preview.equals(survey())) notice(words("miningLaser.changed"));
            else configure(!preview.area.present() && machine.hunts() ? Action.HUNT_RANGE : Action.REPEAT);
        } else if ("Perimeter".equals(button) || "Reach".equals(button)) {
            if (machine.running()) notice(words("quarry.stopFirst"));
            else if ("Perimeter".equals(button) && preview != null && !preview.area.present() && machine.hunts()) {
                if (!preview.equals(survey())) notice(words("miningLaser.changed"));
                else configure(Action.HUNT);
            } else if ("Perimeter".equals(button) && preview != null && !preview.area.present() && machine.radius() > 0) {
                if (!preview.equals(survey())) notice(words("miningLaser.changed"));
                else configure(Action.FOLLOW);
            } else if ("Perimeter".equals(button)) configure(machine.locked() ? Action.UNLOCK : Action.LOCK);
            else if (machine.locked()) configure(Action.DEPTH);
            else if (preview != null && !preview.area.present() && machine.aim() != 0) configure(Action.RESET);
            else if (preview != null && !preview.area.present()) notice(words("miningLaser.link"));
            else notice(words("quarry.lockFirst"));
        } else {
            super.click(button);
        }
    }

    private void configure(Action action) {
        if (!QuarryWork.configure(world, x, y, z, playerRef, action)) {
            notice(words(action == Action.START && preview != null && preview.supply() != null ? "miningLaser.denied"
                : machine.locked() ? "quarry.changed" : "quarry.border"));
        }
    }

    /** List positions can shift after another edit. Only accept a click against the list we displayed. */
    private boolean currentList() {
        if (displayedList.equals(machine.voidList())) return true;
        notice(words("void.changed"));
        return false;
    }

    @Override
    protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        if (!laser) return false;
        boolean listed = slot != null && slot.items() == samples;
        // Never transfer a display icon, including when an old click arrives after leaving the editor.
        if (!editing) return listed || !nearby();
        if (!canConfigure() || !currentList()) return true;
        String product;
        if (listed) {
            if (slot.slot() >= displayedList.size()) return true;
            product = displayedList.get(slot.slot());
        } else {
            var stack = slot == null ? carried : slot.items().getItemStack(slot.slot());
            product = ItemStack.isEmpty(stack) ? null : stack.getItemId();
            if (slot != null && !Objects.equals(displayedOutput[slot.slot()], product)) {
                notice(words("void.changed"));
                return true;
            }
            if (product == null) return true;
            if (machine.voids(product)) {
                notice(words("void.present"));
                return true;
            }
        }
        if (machine.toggleVoid(product)) {
            BlockEntities.markChanged(world, x, y, z);
            notice(words(listed ? "void.removed" : "void.added").replace("{item}", name(product)));
        } else {
            notice(words("void.full"));
        }
        return true;
    }

    private void refreshSamples() {
        var selection = machine.voidList();
        if (displayedList.equals(selection)) return;
        displayedList = List.copyOf(selection);
        samples.clear();
        for (short i = 0; i < displayedList.size(); i++) {
            String product = displayedList.get(i);
            if (Item.getAssetMap().getAsset(product) != null) {
                samples.setItemStackForSlot(i, new ItemStack(product));
            }
        }
    }

    private String name(String id) {
        Item item = Item.getAssetMap().getAsset(id);
        if (item == null) {
            var block = BlockType.getAssetMap().getAsset(id);
            if (block != null) item = block.getItem();
        }
        return item == null ? id.replace('_', ' ') : Format.name(item, playerRef.getLanguage());
    }

    private String advisory() {
        if (editing) return words("void.warn");
        if (preview != null && preview.supply() != null && !machine.transmitting()) {
            return words("miningLaser.straightPower").replace("{pos}", BlockPos.toString(preview.supply().hit()));
        }
        if (machine.transmitting() && (preview == null || !preview.area.present())) return words("miningLaser.supply");
        if (machine.hunts() && (preview == null || !preview.area.present())) {
            return words(machine.spareYoung() ? "miningLaser.protectYoung" : "miningLaser.hunt");
        }
        if (!machine.running()) {
            if (preview == null) return words("miningLaser.blocked");
            if (preview.area.unloaded()) return words("mining.unloaded");
            if (preview.area.present() && !preview.area.valid()) return words("quarry.border");
            if (machine.locked() && !preview.area.valid()) return words("quarry.changed");
            if (!preview.area.present() && machine.radius() > 0) {
                return words(machine.follow() ? "miningLaser.sweepWarn" : "miningLaser.cubeWarn")
                    .replace("{size}", Integer.toString(2 * machine.radius() + 1));
            }
            if (!machine.voidList().isEmpty()) {
                return words(preview.area.valid() ? "miningLaser.voidPlot" : "miningLaser.voidLine");
            }
            return words(preview.area.valid() ? "miningLaser.warnPlot" : "miningLaser.warn");
        }
        String product = machine.product();
        if (product == null || product.isBlank() || "None".equals(product)) return words("miningLaser.running");
        return words(machine.voids(product) ? "miningLaser.discard" : "miningLaser.collect").replace("{item}", name(product));
    }

    private void showLaser(View view) {
        if (editing) refreshSamples();
        boolean running = machine.running();
        if (running) preview = null;
        else if (preview == null) preview = survey();
        boolean marked = preview != null && preview.area.valid();
        boolean hunting = machine.hunts() && (preview == null || !preview.area.present());
        if (machine.locked() || marked) {
            int width = machine.locked() ? machine.width() : preview.area.width();
            int length = machine.locked() ? machine.length() : preview.area.depth();
            view.text("#Mode", words("quarry.size").replace("{width}", Integer.toString(width))
                .replace("{length}", Integer.toString(length)));
        } else if (preview != null && preview.area.present()) {
            view.text("#Mode", words("miningLaser.marked"));
        } else if (hunting) {
            view.text("#Mode", words("miningLaser.hunter").replace("{range}", Double.toString(machine.huntRadius())));
        } else if (machine.aim() != 0) {
            long aim = machine.aim();
            view.text("#Mode", words("miningLaser.aim").replace("{pos}",
                BlockPos.toString(BlockPos.pack(x + BlockPos.x(aim), y + BlockPos.y(aim), z + BlockPos.z(aim)))));
        } else {
            view.text("#Mode", words("miningLaser.straight"));
        }
        boolean cube = machine.radius() > 0 && (preview == null || !preview.area.present());
        boolean sending = !marked && (machine.transmitting() || preview != null && preview.supply() != null);
        view.visible("#RunMode", !editing && (marked || !sending));
        if (hunting) {
            view.text("#RunMode #Caption", words(machine.huntRange() == MiningMachine.HuntRange.FITTINGS
                ? "miningLaser.fittings" : "miningLaser.range").replace("{range}", Double.toString(machine.huntRadius())));
        } else {
            view.text("#RunMode #Caption", words(machine.repeat() ? "miningLaser.repeat" : "miningLaser.once"));
        }
        view.visible("#Connections", !editing);
        view.visible("#PlotKeys", !editing);
        view.visible("#VoidPanel", editing);
        view.visible("#VoidKeys", editing);
        view.visible("#Excavate", !running && !editing);
        view.visible("#Stop", running);
        view.visible("#Stopped", !running && editing);
        view.text("#Advisory", advisory());
        view.text("#PerimeterLabel", words(hunting ? switch (machine.huntMode()) {
            case HOSTILE -> "miningLaser.hostile";
            case WILDLIFE -> "miningLaser.wildlife";
            case ALL -> "miningLaser.all";
        } : cube ? (machine.follow() ? "miningLaser.follow" : "miningLaser.fixed")
            : machine.locked() ? "quarry.unlock" : "quarry.lock"));
        view.text("#ExcavateLabel", words(hunting ? "miningLaser.startHunt"
            : sending ? "miningLaser.startPower" : "miningLaser.start"));
        view.text("#ReachLabel", !machine.locked() && (preview == null || !preview.area.present())
            ? words(machine.aim() == 0 ? "miningLaser.tool" : "miningLaser.reset") : machine.depth() > 128
            ? words("quarry.floor") : words("quarry.depth").replace("{depth}", Integer.toString(machine.depth())));
        String count = words("void.list").replace("{count}", Integer.toString(machine.voidList().size()));
        view.text("#VoidLabel", count);
        view.text("#VoidCount", count);
    }

    @Override
    protected void showLive(@Nonnull View view) {
        if (disconnected) return;
        super.showLive(view);
        cycle(view, machine.working(), machine.progressShare(), machine.inPerTick(), machine.usedPerTick());
        String target = machine.target();
        boolean idle = target == null || target.isBlank() || "None".equals(target);
        view.text("#Target", idle ? words("mining.search")
            : laser ? name(target) : words("mining.target").replace("{ore}", target));
        int count = 0;
        for (short slot = 0; slot < machine.outputSlots(); slot++) {
            ItemStack stack = machine.output().getItemStack(slot);
            displayedOutput[slot] = ItemStack.isEmpty(stack) ? null : stack.getItemId();
            if (displayedOutput[slot] != null) count += stack.getQuantity();
        }
        shownOutput = machine.outputRevision();
        view.visible("#Ports", !editing);
        view.text("#Ports #ProgramText", words(machine.allFaces() ? "field.allFaces" : "field.output"));
        view.text("#Stored", editing ? words("void.choose")
            : words("mining.stored").replace("{count}", Format.number(count)));
        if (laser) showLaser(view);
        else if (bore == null) view.text("#Mode", words("deepDrill.bed"));
        else view.text("#Mode", words(bore.partial() ? "deepDrill.partial"
            : bore.exposed() == 0 ? "deepDrill.empty" : "deepDrill.exposed")
            .replace("{count}", Integer.toString(bore.exposed())));
        boolean unmarked = laser && (preview == null || !preview.area.present());
        boolean hunting = unmarked && machine.hunts();
        boolean sending = unmarked && machine.transmitting();
        String cost = !laser ? "mining.cost" : hunting ? "miningLaser.shot" : sending ? "miningLaser.transfer"
            : idle ? "miningLaser.base" : "miningLaser.cost";
        long amount = hunting ? machine.shotCost() : sending ? machine.transmissionLimit() : machine.cost();
        view.text("#Cost", words(cost).replace("{energy}", Format.number(amount)));
        view.text("#Status", status());
    }

    private String status() {
        if (world.getTick() < noticeUntil) return notice;
        if (editing) return words("void.help");
        return words(switch (machine.status()) {
            case IDLE -> !laser ? "mining.ready" : !machine.locked() && preview != null && preview.area.valid()
                ? "quarry.preview" : "miningLaser.ready";
            case SCANNING -> machine.hunts() ? "miningLaser.scanning"
                : machine.radius() > 0 ? "miningLaser.survey" : "quarry.scanning";
            case PROTECTED -> "quarry.protected";
            case BORDER_CHANGED -> "quarry.changed";
            case OWNER_AWAY -> "quarry.away";
            case GROWING -> machine.running() ? "miningLaser.growing" : "miningLaser.young";
            case COMPLETE -> machine.running() ? "miningLaser.waiting" : "quarry.complete";
            case NO_NODE -> laser ? "quarry.complete" : "deepDrill.noNode";
            case NO_ENERGY -> "machine.noEnergy";
            case FULL -> "machine.full";
            case PAUSED -> "machine.paused";
            case WORKING -> !laser ? "deepDrill.working" : machine.hunts() ? "miningLaser.firing"
                : machine.transmitting() ? "miningLaser.sending" : "miningLaser.working";
            case UNLOADED -> "mining.unloaded";
            case BLOCKED -> laser ? "miningLaser.blocked" : "mining.blocked";
        });
    }
}
