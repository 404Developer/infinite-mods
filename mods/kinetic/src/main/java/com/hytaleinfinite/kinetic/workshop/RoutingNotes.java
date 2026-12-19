package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.logistics.SupplyCrate;
import com.hytaleinfinite.kinetic.machine.Saws;
import com.hytaleinfinite.kinetic.mixing.Basins;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Base64;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Filter slots are examples. Never read the hand, flying cargo or the stack on a belt. */
enum RoutingNotes implements ClipboardBook.Profile {
    FILTER("Filter"), SORTER("Sorting tunnel"), FUNNEL("Funnel"), TUNNEL("Tunnel"), BASIN("Basin"),
    SAW("Saw"), CRATE("Creative crate");

    private static final int AUTO = 4, HOLD = 5;
    // An older filter-only note has one field. Typed filters also carry a same-machine setting.
    private static final int PLAIN = -1, ARM = -2, HAND = -3;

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
            .documentation("Funnel direction and batch, tunnel mode and windows, or basin outlet.").add()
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
        if (Basins.at(world, pos.x, pos.y, pos.z) != null) return BASIN;
        if (Saws.table(world, pos.x, pos.y, pos.z) != null) return SAW;
        if (SupplyCrate.at(world, pos.x, pos.y, pos.z) != null) return CRATE;
        return HandlingUnit.at(world, pos.x, pos.y, pos.z) != null || Deployer.at(world, pos.x, pos.y, pos.z) != null
            ? FILTER : null;
    }

    private static void sample(Rule record, short slot, ItemStack example) {
        if (ItemStack.isEmpty(example)) return;
        var copy = RoutingTools.card(example) ? HandlingFilter.read(example).card() : new ItemStack(example.getItemId());
        record.samples.setItemStackForSlot(slot, copy, false);
    }

    private boolean valid(Rule note) {
        if (note == null || note.samples == null || note.samples.getCapacity() != 4 || note.options == null) return false;
        int size = switch (this) {
            case SORTER -> 4;
            case FILTER, BASIN, SAW, CRATE -> 1;
            default -> 0;
        };
        for (short i = 0; i < 4; i++) {
            var example = note.samples.getItemStack(i);
            if (ItemStack.isEmpty(example)) continue;
            if (this == BASIN && FluidContainers.SAMPLE.equals(example.getItemId()) && FluidContainers.fluid(example).isEmpty()) return false;
            if (i >= size || !example.isValid() || example.getQuantity() != 1
                    || this != CRATE && RoutingTools.card(example) && !HandlingFilter.read(example).ready()) return false;
        }
        var options = note.options;
        return switch (this) {
            case SAW -> options.length == 1 && options[0] == PLAIN;
            case CRATE -> options.length == 1 && options[0] >= 0 && options[0] <= 3;
            case BASIN -> options.length == 1 && options[0] >= 0 && options[0] <= HOLD;
            case SORTER, TUNNEL -> options.length == 2 && options[0] >= 0 && options[0] < BeltGate.Mode.values().length
                && options[1] >= 0 && options[1] <= 15;
            case FUNNEL, FILTER -> this == FILTER && (options.length == 1 && options[0] == PLAIN
                || options.length == 2 && options[1] >= 0 && (options[0] == ARM && options[1] < HandlingUnit.Order.values().length
                    || options[0] == HAND && options[1] <= 1))
                || options.length == 3 && options[0] >= 0 && options[0] < BeltGate.Flow.values().length
                && options[1] >= 1 && options[1] <= 64 && options[2] >= 0 && options[2] <= 1;
        };
    }

    private static final String PREFIX = "R1:";

    @Nullable private static RoutingNotes forItem(String id) {
        return switch (id) {
            case "Kinetic_Filtered_Funnel", "Kinetic_Deployer", Handling.HATCH, Handling.ARM, Handling.EJECTOR -> FILTER;
            case "Kinetic_Basin" -> BASIN;
            case "Kinetic_Mechanical_Saw" -> SAW;
            case "Kinetic_Funnel" -> FUNNEL;
            case "Kinetic_Sorting_Tunnel" -> SORTER;
            case "Kinetic_Belt_Tunnel" -> TUNNEL;
            default -> null;
        };
    }

    @Nullable static String drawing(World world, Vector3i pos) {
        var route = at(world, pos);
        // Only a live Creative editor may set an unlimited source or enable disposal.
        if (route == null || route == CRATE) return "";
        var note = route.capture(world, pos);
        if (note == null) return null;
        if (note.options.length == 1 && note.samples.isEmpty() && (route != BASIN || note.options[0] == AUTO)) return "";
        return route.encode(note);
    }

    @Nullable private String encode(Rule note) {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeByte(note.options.length);
            for (int value : note.options) out.writeByte(value);
            for (short i = 0; i < 4; i++) HandlingFilter.writeSample(out, note.samples.getItemStack(i));
            var first = note.samples.getItemStack((short) 0);
            if (this == BASIN && !ItemStack.isEmpty(first) && FluidContainers.SAMPLE.equals(first.getItemId())) {
                out.writeUTF(FluidContainers.fluid(first));
            }
            var encoded = PREFIX + Base64.getEncoder().encodeToString(bytes.toByteArray());
            return encoded.length() <= 16384 ? encoded : null;
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    @Nullable private static Rule parse(String id, String data) {
        var route = forItem(id);
        if (route == null || !data.startsWith(PREFIX) || data.length() > 16384) return null;
        try (var in = new DataInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(data.substring(PREFIX.length()))))) {
            int n = in.readUnsignedByte();
            boolean typed = n == 2 && (Handling.ARM.equals(id) || "Kinetic_Deployer".equals(id));
            if (!typed && n != (route == SORTER || route == TUNNEL ? 2 : id.endsWith("_Funnel") ? 3 : 1)) return null;
            var rule = new Rule();
            rule.options = new int[n];
            for (int i = 0; i < n; i++) rule.options[i] = in.readByte();
            if (typed && rule.options[0] != (Handling.ARM.equals(id) ? ARM : HAND)) return null;
            for (short i = 0; i < 4; i++) {
                var sample = HandlingFilter.readSample(in);
                if (sample != null) rule.samples.setItemStackForSlot(i, sample, false);
            }
            var first = rule.samples.getItemStack((short) 0);
            if (route == BASIN && !ItemStack.isEmpty(first) && FluidContainers.SAMPLE.equals(first.getItemId())) {
                var sample = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), in.readUTF());
                if (sample == null || !FluidContainers.SAMPLE.equals(sample.getItemId())) return null;
                rule.samples.setItemStackForSlot((short) 0, sample, false);
            }
            return in.read() == -1 && route.valid(rule) ? rule : null;
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    static boolean accepts(String id, String data) { return parse(id, data) != null; }

    static boolean restore(World world, Vector3i pos, String id, String data) {
        var rule = parse(id, data);
        var route = forItem(id);
        return rule != null && route != null && route.apply(world, pos, rule);
    }

    private static int orientFace(int index, int turns, int reflection) {
        int face = (index - turns) & 3;
        if (reflection == 1) face = -face & 3;
        if (reflection == 2) face = (2 - face) & 3;
        return face;
    }

    /** Windows and examples follow their physical face through a turn or reflection. */
    static String orient(String id, String data, int turns, int reflection) {
        if (turns == 0 && reflection == 0 || !data.startsWith(PREFIX)) return data;
        var route = forItem(id);
        if (route != TUNNEL && route != SORTER && route != BASIN) return data;
        var rule = parse(id, data);
        if (rule == null) return data;
        if (route == BASIN) {
            if (rule.options[0] >= AUTO) return data;
            rule.options[0] = orientFace(rule.options[0], turns, reflection);
            var encoded = route.encode(rule);
            return encoded == null ? data : encoded;
        }
        var result = new Rule();
        int mask = 0;
        for (short i = 0; i < 4; i++) {
            int face = orientFace(i, turns, reflection);
            if ((rule.options[1] & (1 << i)) != 0) mask |= 1 << face;
            var sample = rule.samples.getItemStack(i);
            if (!ItemStack.isEmpty(sample)) result.samples.setItemStackForSlot((short) face, sample, false);
        }
        result.options = new int[]{rule.options[0], mask};
        String encoded = route.encode(result);
        return encoded == null ? data : encoded;
    }

    @Nullable Rule saved(ItemStack board) {
        try {
            var note = board.getFromMetadataOrNull(key);
            return valid(note) ? note : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @Nullable private Rule capture(World world, Vector3i pos) {
        int x = pos.x, y = pos.y, z = pos.z;
        var note = new Rule();
        if (this == SAW) {
            var saw = Saws.table(world, x, y, z);
            if (saw == null) return null;
            note.options = new int[]{PLAIN};
            if (saw.rule() != null) sample(note, (short) 0, saw.rule().card());
            else if (!saw.filter().isEmpty()) sample(note, (short) 0, new ItemStack(saw.filter()));
            return valid(note) ? note : null;
        }
        if (this == CRATE) {
            var crate = SupplyCrate.at(world, x, y, z);
            if (crate == null) return null;
            note.options = new int[]{(crate.listed() ? 1 : 0) | (crate.destroysInputs() ? 2 : 0)};
            if (crate.sample() != null) note.samples.setItemStackForSlot((short) 0, new ItemStack(crate.sample().getItemId()), false);
            return valid(note) ? note : null;
        }
        if (this == BASIN) {
            var basin = Basins.at(world, x, y, z);
            if (basin == null) return null;
            var side = basin.route();
            note.options = new int[]{side == Direction.UP ? AUTO : side == Direction.DOWN ? HOLD : BeltGate.SIDES.indexOf(side)};
            var product = basin.productExample();
            if (product != null) note.samples.setItemStackForSlot((short) 0, product, false);
            else if (!basin.filter().isEmpty()) return null;
            return valid(note) ? note : null;
        }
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
            note.options = deployer != null ? new int[]{HAND, deployer.punching() ? 1 : 0}
                : mechanicalArm(world, x, y, z) ? new int[]{ARM, arm.order().ordinal()} : new int[]{PLAIN};
            if (rule != null) sample(note, (short) 0, rule.card());
            else if (deployer != null && !deployer.supply().isEmpty())
                sample(note, (short) 0, new ItemStack(deployer.supply()));
        }
        return valid(note) ? note : null;
    }

    @Nullable ItemStack copy(World world, Vector3i pos, ItemStack board) {
        var note = capture(world, pos);
        if (note == null) return null;
        try {
            var written = ClipboardBook.describe(board.withMetadata(key, note));
            ItemMetadataValidation.requireValid(written.getMetadata());
            return written;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    boolean apply(World world, Vector3i pos, ItemStack board, @Nullable PlayerRef player) {
        var note = saved(board);
        if (note == null) return false;
        if (this != CRATE) return apply(world, pos, note);
        var crate = SupplyCrate.at(world, pos.x, pos.y, pos.z);
        if (crate == null || player == null || !SupplyCrate.creative(world, player)) return false;
        crate.configure(world, player, note.samples.getItemStack((short) 0));
        if (crate.listed() != ((note.options[0] & 1) != 0)) crate.toggleListing(world, player);
        if (crate.destroysInputs() != ((note.options[0] & 2) != 0)) crate.toggleInputs(world, player);
        BlockEntities.markChanged(world, pos.x, pos.y, pos.z);
        return true;
    }

    private static Direction outlet(int code) {
        return code == AUTO ? Direction.UP : code == HOLD ? Direction.DOWN : BeltGate.SIDES.get(code);
    }

    private static boolean mechanicalArm(World world, int x, int y, int z) {
        var base = Blocks.withoutState(Blocks.type(world, x, y, z));
        return base != null && Handling.ARM.equals(base.getId());
    }

    private boolean apply(World world, Vector3i pos, Rule note) {
        if (this != at(world, pos)) return false;
        int x = pos.x, y = pos.y, z = pos.z;
        var gate = BeltGate.at(world, x, y, z);
        var first = note.samples.getItemStack((short) 0);
        if (this == CRATE) return false;
        if (this == SAW) return Saws.filter(world, pos, first);
        if (this == BASIN) return Basins.configure(world, x, y, z, outlet(note.options[0]), first);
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
            if (unit == null) {
                var hand = Deployer.at(world, x, y, z);
                if (hand == null || !hand.configure(first, note.options[0] == HAND
                    ? note.options[1] == 1 : hand.punching())) return false;
            } else {
                var rule = ItemStack.isEmpty(first) ? null : RoutingTools.card(first)
                    ? HandlingFilter.read(first) : new HandlingFilter().sample(first);
                if (!unit.configureFilter(rule)) return false;
                if (note.options[0] == ARM && mechanicalArm(world, x, y, z)) {
                    unit.order(HandlingUnit.Order.values()[note.options[1]]);
                }
            }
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
        if (this == CRATE) return title + ((note.options[0] & 2) == 0 ? " · Reject" : " · Delete")
            + ((note.options[0] & 1) == 0 ? " · Local" : " · Listed") + " · "
            + (ItemStack.isEmpty(stack) ? "Empty" : stack.getItemId().replace('_', ' '));
        String text = ItemStack.isEmpty(stack) ? "Any item" : RoutingTools.card(stack)
            ? HandlingFilter.read(stack).describe() : stack.getItemId().replace('_', ' ');
        if (this == BASIN) {
            if (ItemStack.isEmpty(stack)) text = "Any product";
            else if (FluidContainers.SAMPLE.equals(stack.getItemId())) text = FluidContainers.name(FluidContainers.fluid(stack));
            int side = note.options[0];
            String mode = side == AUTO ? "Automatic" : side == HOLD ? "Hold" : outlet(side).name();
            return title + " · " + mode + " · " + text;
        }
        if (note.options[0] == ARM) return "Arm · " + HandlingUnit.Order.values()[note.options[1]].label() + " · " + text;
        if (note.options[0] == HAND) return "Deployer · " + (note.options[1] == 1 ? "Strike" : "Use") + " · " + text;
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
