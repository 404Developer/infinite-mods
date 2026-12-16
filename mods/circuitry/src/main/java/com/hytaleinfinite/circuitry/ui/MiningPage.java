package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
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
    private static final List<String> KEYS = List.of("Perimeter", "Reach", "Excavate", "Stop", "Void", "Back", "ClearVoid");

    private final MiningMachine machine;
    private final boolean laser;
    private final List<Slot> trays;
    private final SimpleItemContainer samples;
    private final String[] displayedOutput;
    private List<String> displayedList = List.of();
    private Preview preview;
    private boolean editing;
    private long noticeUntil;
    private String notice = "";

    private MiningPage(PlayerRef player, World world, Vector3i base, MiningMachine machine) {
        // A replacement controller cannot inherit a viewer's open page, inventory or authority.
        super(player, world, base, machine.kind() == Kind.DRILL ? DRILL : LASER,
            (w, x, y, z) -> MiningMachines.at(w, x, y, z) == machine ? machine : null);
        this.machine = machine;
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
        if (!laser) return super.buttons();
        var buttons = new ArrayList<>(super.buttons());
        buttons.addAll(KEYS);
        return buttons;
    }

    @Nonnull
    @Override
    protected List<Slot> slots() {
        return trays;
    }

    private void notice(String message) {
        notice = message;
        noticeUntil = world.getTick() + Math.max(1, world.getTps()) * 3L;
    }

    /** What Start will authorize. Keep the warning accurate before an unlocked border is claimed. */
    private record Preview(Direction front, WorkArea area, boolean locked, int depth, List<String> voids) {}

    @Nullable
    private Preview survey() {
        var front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
        if (front == null || front.dy != 0) return null;
        var area = WorkArea.find(world, BlockPos.pack(x, y, z), front, 1, 16);
        return new Preview(front, area, machine.locked(), machine.depth(), List.copyOf(machine.voidList()));
    }

    @Override
    protected void show(@Nonnull View view) {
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
    protected void click(@Nonnull String button) {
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
        } else if ("Perimeter".equals(button) || "Reach".equals(button)) {
            if (machine.running()) notice(words("quarry.stopFirst"));
            else if ("Perimeter".equals(button)) configure(machine.locked() ? Action.UNLOCK : Action.LOCK);
            else if (machine.locked()) configure(Action.DEPTH);
            else notice(words("quarry.lockFirst"));
        } else {
            super.click(button);
        }
    }

    private void configure(Action action) {
        if (!QuarryWork.configure(world, x, y, z, playerRef, action)) {
            notice(words(machine.locked() ? "quarry.changed" : "quarry.border"));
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
        if (!machine.running()) {
            if (preview == null) return words("miningLaser.blocked");
            if (preview.area.unloaded()) return words("mining.unloaded");
            if (preview.area.present() && !preview.area.valid()) return words("quarry.border");
            if (machine.locked() && !preview.area.valid()) return words("quarry.changed");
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
        if (machine.locked() || marked) {
            int width = machine.locked() ? machine.width() : preview.area.width();
            int length = machine.locked() ? machine.length() : preview.area.depth();
            view.text("#Mode", words("quarry.size").replace("{width}", Integer.toString(width))
                .replace("{length}", Integer.toString(length)));
        } else {
            view.text("#Mode", words(preview != null && preview.area.present() ? "miningLaser.marked" : "miningLaser.straight"));
        }
        view.visible("#Connections", !editing);
        view.visible("#PlotKeys", !editing);
        view.visible("#VoidPanel", editing);
        view.visible("#VoidKeys", editing);
        view.visible("#Excavate", !running && !editing);
        view.visible("#Stop", running);
        view.visible("#Stopped", !running && editing);
        view.text("#Advisory", advisory());
        view.text("#PerimeterLabel", words(machine.locked() ? "quarry.unlock" : "quarry.lock"));
        view.text("#ReachLabel", !machine.locked() && !marked ? words("quarry.plotDepth") : machine.depth() > 128
            ? words("quarry.floor") : words("quarry.depth").replace("{depth}", Integer.toString(machine.depth())));
        String count = words("void.list").replace("{count}", Integer.toString(machine.voidList().size()));
        view.text("#VoidLabel", count);
        view.text("#VoidCount", count);
    }

    @Override
    protected void showLive(@Nonnull View view) {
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
        view.text("#Stored", editing ? words("void.choose")
            : words(laser ? "miningLaser.stored" : "mining.stored").replace("{count}", Format.number(count)));
        String cost = !laser ? "mining.cost" : idle ? "miningLaser.base" : "miningLaser.cost";
        view.text("#Cost", words(cost).replace("{energy}", Format.number(machine.cost())));
        if (laser) showLaser(view);
        else view.text("#Mode", words("deepDrill.bed"));
        view.text("#Status", status());
    }

    private String status() {
        if (world.getTick() < noticeUntil) return notice;
        if (editing) return words("void.help");
        return words(switch (machine.status()) {
            case IDLE -> !laser ? "mining.ready" : !machine.locked() && preview != null && preview.area.valid()
                ? "quarry.preview" : "miningLaser.ready";
            case SCANNING -> "quarry.scanning";
            case PROTECTED -> "quarry.protected";
            case BORDER_CHANGED -> "quarry.changed";
            case OWNER_AWAY -> "quarry.away";
            case COMPLETE -> "quarry.complete";
            case NO_NODE -> laser ? "quarry.complete" : "deepDrill.noNode";
            case NO_ENERGY -> "machine.noEnergy";
            case FULL -> "machine.full";
            case PAUSED -> "machine.paused";
            case WORKING -> laser ? "miningLaser.working" : "deepDrill.working";
            case UNLOADED -> "mining.unloaded";
            case BLOCKED -> laser ? "miningLaser.blocked" : "mining.blocked";
        });
    }
}
