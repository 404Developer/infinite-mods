package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.assembly.Deployers;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Filter slots are examples. Never read the hand, flying cargo or the stack on a belt. */
enum RoutingNotes implements ClipboardBook.Profile {
    FILTER("Filter"), SORTER("Sorting tunnel"), FUNNEL("Funnel"), TUNNEL("Tunnel");

    private final String title;
    private final KeyedCodec<Rule> key;

    RoutingNotes(String title) {
        this.title = title;
        this.key = new KeyedCodec<>("WorkshopRoute_" + name(), Rule.CODEC);
    }

    static final class Rule {
        static final BuilderCodec<Rule> CODEC = BuilderCodec.builder(Rule.class, Rule::new)
            .append(new KeyedCodec<>("Samples", SimpleItemContainer.CODEC), (r, v) -> r.samples = v, r -> r.samples)
            .documentation("Up to four filter examples, in compass order.").add()
            .append(new KeyedCodec<>("Options", Codec.INT_ARRAY), (r, v) -> r.options = v, r -> r.options)
            .documentation("Funnel direction and batch or tunnel mode and windows.").add()
            .build();
        private SimpleItemContainer samples = new SimpleItemContainer((short) 4);
        private int[] options = {};
    }

    @Nullable static RoutingNotes at(World world, Vector3i pos) {
        var gate = BeltGate.at(world, pos.x, pos.y, pos.z);
        if (gate != null) return switch (gate.kind()) {
            case FILTERED -> FILTER;
            case SORTER -> SORTER;
            case TUNNEL -> TUNNEL;
            case FUNNEL -> FUNNEL;
        };
        return HandlingUnit.at(world, pos.x, pos.y, pos.z) != null || Deployer.at(world, pos.x, pos.y, pos.z) != null
            ? FILTER : null;
    }

    private static ItemStack card(HandlingFilter filter) {
        return RoutingTools.write(new ItemStack(filter.attribute() ? Handling.ATTRIBUTE : Handling.FILTER), filter);
    }

    private static void sample(Rule record, short slot, ItemStack example) {
        if (ItemStack.isEmpty(example)) return;
        var copy = RoutingTools.card(example) ? card(HandlingFilter.read(example)) : new ItemStack(example.getItemId());
        record.samples.setItemStackForSlot(slot, copy, false);
    }

    private boolean valid(Rule note) {
        if (note == null || note.samples == null || note.samples.getCapacity() != 4 || note.options == null) return false;
        int size = this == SORTER ? 4 : this == FILTER ? 1 : 0;
        for (short i = 0; i < 4; i++) {
            var example = note.samples.getItemStack(i);
            if (ItemStack.isEmpty(example)) continue;
            if (i >= size || !example.isValid() || example.getQuantity() != 1
                    || RoutingTools.card(example) && !HandlingFilter.read(example).ready()) return false;
        }
        var options = note.options;
        return switch (this) {
            case SORTER, TUNNEL -> options.length == 2 && options[0] >= 0 && options[0] < BeltGate.Mode.values().length
                && options[1] >= 0 && options[1] <= 15;
            case FUNNEL, FILTER -> this == FILTER && options.length == 1 && options[0] == -1
                || options.length == 3 && options[0] >= 0 && options[0] < BeltGate.Flow.values().length
                && options[1] >= 1 && options[1] <= 64 && options[2] >= 0 && options[2] <= 1;
        };
    }

    @Nullable Rule saved(ItemStack board) {
        try {
            var note = board.getFromMetadataOrNull(key);
            return valid(note) ? note : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @Nullable ItemStack copy(World world, Vector3i pos, ItemStack board) {
        int x = pos.x, y = pos.y, z = pos.z;
        var note = new Rule();
        var gate = BeltGate.at(world, x, y, z);
        if (gate != null) {
            note.options = gate.funnel() ? new int[]{gate.flow().ordinal(), gate.amount(), gate.exact() ? 1 : 0}
                : new int[]{gate.mode().ordinal(), gate.windows()};
            int n = this == SORTER ? 4 : this == FILTER ? 1 : 0;
            for (short i = 0; i < n; i++) sample(note, i, gate.samples().getItemStack(i));
        } else {
            var arm = HandlingUnit.at(world, x, y, z);
            var deployer = Deployer.at(world, x, y, z);
            if (arm == null && deployer == null) return null;
            var rule = arm != null ? arm.filter() : deployer.supplyRule();
            note.options = new int[]{-1};
            if (rule != null) sample(note, (short) 0, card(rule));
            else if (deployer != null && !deployer.supply().isEmpty())
                sample(note, (short) 0, new ItemStack(deployer.supply()));
        }
        if (!valid(note)) return null;
        try {
            var written = ClipboardBook.describe(board.withMetadata(key, note));
            ItemMetadataValidation.requireValid(written.getMetadata());
            return written;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    boolean apply(World world, Vector3i pos, ItemStack board) {
        var note = saved(board);
        if (note == null || this != at(world, pos)) return false;
        int x = pos.x, y = pos.y, z = pos.z;
        var gate = BeltGate.at(world, x, y, z);
        var first = note.samples.getItemStack((short) 0);
        if (gate != null) {
            var options = note.options;
            if (gate.funnel()) {
                if (this == FILTER) gate.sample(0, first);
                if (options.length == 3) {
                    gate.flow(BeltGate.Flow.values()[options[0]]);
                    if (this == FILTER) {
                        gate.amount(options[1]);
                        if (gate.exact() != (options[2] == 1)) gate.toggleExact();
                    }
                }
            } else {
                for (short i = 0; i < 4; i++) {
                    if (this == SORTER) gate.sample(i, note.samples.getItemStack(i));
                    if (((gate.windows() ^ options[1]) & (1 << i)) != 0) gate.toggleWindow(BeltGate.SIDES.get(i));
                }
                if (this == SORTER) gate.mode(BeltGate.Mode.values()[options[0]]);
            }
        } else {
            var unit = HandlingUnit.at(world, x, y, z);
            if (unit == null) return Deployers.filter(world, x, y, z, first);
            var rule = ItemStack.isEmpty(first) ? null : RoutingTools.card(first)
                ? HandlingFilter.read(first) : new HandlingFilter().sample(first);
            if (!unit.configureFilter(rule)) return false;
        }
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    @Override public String line(ItemStack board) {
        var note = saved(board);
        if (note == null) return "";
        if (this == TUNNEL) return title + " · Windows " + Integer.bitCount(note.options[1]);
        if (this == SORTER) return title + " · " + BeltGate.Mode.values()[note.options[0]].name().replace('_', ' ');
        if (this == FUNNEL) return title + " · " + BeltGate.Flow.values()[note.options[0]];
        var stack = note.samples.getItemStack((short) 0);
        String text = ItemStack.isEmpty(stack) ? "Any item" : RoutingTools.card(stack)
            ? HandlingFilter.read(stack).describe() : stack.getItemId().replace('_', ' ');
        return title + " · " + text;
    }

    @Override public ItemStack forget(ItemStack board) {
        return ClipboardBook.describe(board.withMetadata(key, new Rule()));
    }

    @Override public ItemStack transfer(ItemStack board, ItemStack recipient) {
        var note = saved(board);
        return note == null ? recipient : recipient.withMetadata(key, note);
    }
}
