package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Kind;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Only the trays are accessible. The survey and ore choice belong to the running machine. */
public final class MiningPage extends ServicePage<MiningMachine> {
    public static final String DRILL = MiningMachines.DRILL;
    public static final String LASER = MiningMachines.LASER;

    private MiningPage(PlayerRef player, World world, Vector3i base, Kind kind) {
        super(player, world, base, kind == Kind.DRILL ? DRILL : LASER, (w, x, y, z) -> {
            MiningMachine machine = MiningMachines.at(w, x, y, z);
            return machine != null && machine.kind() == kind ? machine : null;
        });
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
        view.text("#Target", target == null || target.isBlank() || "None".equals(target)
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
        view.text("#Mode", words(drill ? "deepDrill.bed" : machine.quarry() ? "miningLaser.marked" : "miningLaser.straight"));
        view.text("#Status", words(switch (machine.status()) {
            case IDLE -> "mining.ready";
            case NO_NODE -> drill ? "deepDrill.noNode" : "miningLaser.noNode";
            case NO_ENERGY -> "machine.noEnergy";
            case FULL -> "machine.full";
            case PAUSED -> "machine.paused";
            case WORKING -> drill ? "deepDrill.working" : "miningLaser.working";
            case UNLOADED -> "mining.unloaded";
            case BLOCKED -> "mining.blocked";
        }));
    }
}
