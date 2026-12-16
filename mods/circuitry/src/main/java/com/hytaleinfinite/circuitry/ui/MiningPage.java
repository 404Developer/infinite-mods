package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Kind;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.mining.QuarryWork.Action;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Lock a complete marker perimeter before setting its depth, filter or excavation pass. */
public final class MiningPage extends ServicePage<MiningMachine> {
    public static final String DRILL = MiningMachines.DRILL;
    public static final String LASER = MiningMachines.LASER;
    private static final List<String> KEYS = List.of("Perimeter", "Reach", "Mineral", "Excavate");
    private final boolean laser;
    private MiningMachine confirm;
    private int requestedDepth;
    private long expires, noticeUntil;
    private String notice = "";

    private MiningPage(PlayerRef player, World world, Vector3i base, Kind kind) {
        super(player, world, base, kind == Kind.DRILL ? DRILL : LASER, (w, x, y, z) -> {
            MiningMachine machine = MiningMachines.at(w, x, y, z);
            return machine != null && machine.kind() == kind ? machine : null;
        });
        laser = kind == Kind.LASER;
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
        if (base == null) {
            return null;
        }
        MiningPage page = new MiningPage(player, world, base, kind);
        return page.isThere() ? page : null;
    }

    @Nonnull
    @Override
    protected Collection<String> buttons() {
        if (!laser) {
            return super.buttons();
        }
        var buttons = new ArrayList<>(super.buttons());
        buttons.addAll(KEYS);
        return buttons;
    }

    private boolean confirming(MiningMachine machine) {
        return confirm == machine && machine.locked() && !machine.cutting() && requestedDepth == machine.depth()
            && machine.permits(playerRef.getUuid()) && world.getTick() < expires;
    }

    private void notice(String key) {
        notice = key;
        noticeUntil = world.getTick() + Math.max(1, world.getTps()) * 3L;
    }

    @Override
    protected void click(@Nonnull String button) {
        if (!laser || !KEYS.contains(button)) {
            super.click(button);
            return;
        }
        var machine = block();
        boolean armed = confirming(machine);
        confirm = null;
        noticeUntil = 0;
        if (!machine.permits(playerRef.getUuid())) {
            notice("owner");
            return;
        }
        if (machine.cutting() && !button.equals("Excavate")) {
            notice("stopFirst");
            return;
        }
        if (!machine.locked() && !button.equals("Perimeter")) {
            notice("lockFirst");
            return;
        }
        if (button.equals("Excavate") && !machine.cutting()) {
            if (!armed) {
                confirm = machine;
                requestedDepth = machine.depth();
                expires = world.getTick() + Math.max(1, world.getTps()) * 8L;
            }
            return;
        }
        Action action = switch (button) {
            case "Perimeter" -> armed ? Action.CUT : machine.locked() ? Action.UNLOCK : Action.LOCK;
            case "Reach" -> Action.DEPTH;
            case "Mineral" -> Action.FILTER;
            case "Excavate" -> Action.STOP;
            default -> throw new IllegalArgumentException(button);
        };
        if (!QuarryWork.configure(world, x, y, z, playerRef, action)) {
            notice("border");
        }
    }

    @Nonnull
    @Override
    protected List<Slot> slots() {
        MiningMachine machine = block();
        List<Slot> trays = new ArrayList<>(machine.outputSlots());
        for (int i = 0; i < machine.outputSlots(); i++) {
            trays.add(Slot.output("Output" + (i + 1), machine.output(), i));
        }
        return trays;
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        MiningMachine machine = block();
        boolean drill = machine.kind() == Kind.DRILL;
        cycle(view, machine.working(), machine.progressShare(), machine.inPerTick(), machine.usedPerTick());
        String target = machine.target();
        view.text("#Target", machine.cutting() && !"None".equals(target) ? Format.name(new ItemStack(target).getItem(), playerRef.getLanguage())
            : target == null || target.isBlank() || "None".equals(target)
            ? words("mining.search") : words("mining.target").replace("{ore}", target));
        int count = 0;
        for (short slot = 0; slot < machine.outputSlots(); slot++) {
            ItemStack stack = machine.output().getItemStack(slot);
            if (!ItemStack.isEmpty(stack)) {
                count += stack.getQuantity();
            }
        }
        view.text("#Stored", words("mining.stored").replace("{count}", Format.number(count)));
        view.text("#Cost", words("mining.cost").replace("{energy}", Format.number(machine.cost())));
        view.text("#Mode", machine.locked() ? words("quarry.size").replace("{width}", Integer.toString(machine.width()))
            .replace("{length}", Integer.toString(machine.length()))
            : words(drill ? "deepDrill.bed" : machine.quarry() ? "miningLaser.marked" : "miningLaser.straight"));
        if (laser) {
            boolean armed = confirming(machine);
            view.text("#PerimeterLabel", words(armed ? "quarry.confirm" : machine.locked() ? "quarry.unlock" : "quarry.lock"));
            view.text("#ReachLabel", machine.depth() > 128 ? words("quarry.floor")
                : words("quarry.depth").replace("{depth}", Integer.toString(machine.depth())));
            view.text("#MineralLabel", machine.filter().isEmpty() ? words("quarry.all") : machine.filter());
            view.text("#ExcavateLabel", words(armed ? "quarry.cancel" : machine.cutting() ? "quarry.stop" : "quarry.cut"));
            if (armed || world.getTick() < noticeUntil) {
                view.text("#Status", words(armed ? "quarry.warn" : "quarry." + notice));
                return;
            }
        }
        view.text("#Status", words(switch (machine.status()) {
            case IDLE -> "mining.ready";
            case SCANNING -> "quarry.scanning";
            case PROTECTED -> "quarry.protected";
            case BORDER_CHANGED -> "quarry.changed";
            case OWNER_AWAY -> "quarry.away";
            case COMPLETE -> "quarry.complete";
            case NO_NODE -> {
                if (drill) yield "deepDrill.noNode";
                if (machine.covered()) yield machine.locked() ? "quarry.covered" : "quarry.coveredLock";
                yield machine.locked() ? "quarry.checkDepth" : "miningLaser.noNode";
            }
            case NO_ENERGY -> "machine.noEnergy";
            case FULL -> "machine.full";
            case PAUSED -> "machine.paused";
            case WORKING -> drill ? "deepDrill.working" : machine.cutting() ? "quarry.cutting" : "miningLaser.working";
            case UNLOADED -> "mining.unloaded";
            case BLOCKED -> "mining.blocked";
        }));
    }
}
