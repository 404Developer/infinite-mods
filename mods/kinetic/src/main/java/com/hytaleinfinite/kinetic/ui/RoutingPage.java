package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.Tunnels;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Each visitor chooses their own face. The samples and distribution settings belong to the block. */
public final class RoutingPage extends BlockScreen {
    public static final String ID = "Kinetic_Routing";
    private static final List<String> SIDES = List.of("North", "East", "South", "West");
    private final BeltGate gate;
    private final List<Slot> slots = new ArrayList<>();
    private int selected;

    private RoutingPage(PlayerRef player, World world, Vector3i pos, BeltGate gate) {
        super(player, world, pos, gate.funnel() ? "Pages/Infinite/Kinetic_Filtered_Funnel.ui"
            : "Pages/Infinite/Kinetic_Sorting_Tunnel.ui");
        this.gate = gate;
        for (int i = 0; i < (gate.funnel() ? 1 : 4); i++) {
            slots.add(Slot.output("Sample" + i, gate.samples(), i));
        }
        if (!gate.funnel() && gate.travel() != null) {
            selected = (BeltGate.SIDES.indexOf(gate.travel()) + 1) % 4;
        }
    }

    @Nullable
    public static RoutingPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) {
            return null;
        }
        var store = block.getStore();
        Vector3i pos = BlockEntities.position(block, store);
        World world = store.getExternalData().getWorld();
        return pos == null ? null : open(player, world, pos);
    }

    @Nullable
    public static RoutingPage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        BeltGate gate = BeltGate.at(world, pos.x, pos.y, pos.z);
        return gate == null || gate.kind() != BeltGate.Kind.FILTERED && gate.kind() != BeltGate.Kind.SORTER
            ? null : new RoutingPage(player, world, pos, gate);
    }

    @Override protected boolean isThere() { return BeltGate.at(world, x, y, z) == gate; }
    @Override @Nonnull protected List<Slot> slots() { return slots; }

    @Override @Nonnull
    protected List<String> buttons() {
        return gate.funnel() ? List.of("Flow", "Auto", "Limit", "Less", "Minus", "Plus", "More")
            : List.of("Pick0", "Pick1", "Pick2", "Pick3", "Mode", "Previous", "Next");
    }

    @Override
    protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        if (slot != null) {
            selected = slot.slot();
            gate.sample(selected, null);
        } else if (!ItemStack.isEmpty(carried)) {
            gate.sample(selected, carried);
        }
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    @Override
    protected void click(@Nonnull String button) {
        if (!buttons().contains(button)) {
            return;
        }
        if (button.startsWith("Pick")) {
            selected = button.charAt(4) - '0';
            return;
        }
        switch (button) {
            case "Flow" -> gate.cycleFlow();
            case "Auto" -> gate.automatic();
            case "Limit" -> gate.toggleExact();
            case "Less" -> gate.amount(gate.amount() - 8);
            case "Minus" -> gate.amount(gate.amount() - 1);
            case "Plus" -> gate.amount(gate.amount() + 1);
            case "More" -> gate.amount(gate.amount() + 8);
            case "Next", "Previous", "Mode" -> {
                BeltGate.Mode[] modes = BeltGate.Mode.values();
                int next = Math.floorMod(gate.mode().ordinal() + (button.equals("Previous") ? -1 : 1), modes.length);
                Tunnels.setMode(world, x, y, z, modes[next]);
            }
            default -> { return; }
        }
        BlockEntities.markChanged(world, x, y, z);
    }

    @Override
    protected void show(@Nonnull View view) {
        if (gate.funnel()) {
            String direction = gate.feeding() ? "Feed belt" : "Collect";
            view.text("#FlowText", gate.flow() == BeltGate.Flow.AUTO ? "Auto · " + direction : direction);
            view.text("#LimitText", gate.exact() ? "Exactly" : "Up to");
            view.text("#Amount", Integer.toString(gate.amount()));
            view.text("#Hint", gate.powered() ? "Paused by signal" : "Click an item to set the sample. Click the sample to clear.");
            return;
        }
        for (int i = 0; i < 4; i++) {
            Direction d = BeltGate.SIDES.get(i);
            String port = gate.travel() == d.opposite() ? " · In" : gate.travel() == d ? " · Out" : "";
            view.text("#Pick" + i + "Text", SIDES.get(i) + port);
            view.visible("#Lit" + i, i == selected);
        }
        view.text("#ModeText", switch (gate.mode()) {
            case SPLIT -> "Even split";
            case FORCED_SPLIT -> "Wait for equal shares";
            case ROUND_ROBIN -> "Round robin";
            case FORCED_ROUND_ROBIN -> "Wait for each turn";
            case NEAREST -> "Nearest first";
            case RANDOM -> "Random exit";
            case SYNC -> "Synchronise belts";
        });
        view.text("#Hint", "Click an item for " + SIDES.get(selected) + ". Click a sample to clear it.");
    }

    @Override
    protected void showLive(@Nonnull View view) {
        int frame = gate.moving(world) ? (int) (world.getTick() & 15) + 1 : 0;
        view.visible("#TopIdle", frame == 0);
        for (int i = 1; i <= 16; i++) {
            view.visible("#Top" + i, frame == i);
        }
    }
}
