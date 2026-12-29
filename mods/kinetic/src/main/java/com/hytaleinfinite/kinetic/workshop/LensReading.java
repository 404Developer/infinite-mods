package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.kinetic.blueprint.CraftingPlan;
import com.hytaleinfinite.kinetic.blueprint.RecipeBoard;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.BeltRouting;
import com.hytaleinfinite.kinetic.conveyor.ChainNode;
import com.hytaleinfinite.kinetic.fluid.HosePulley;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.freight.FreightReading;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.logistics.Chute;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Mixers;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import java.util.ArrayList;
import com.hytaleinfinite.api.kinetic.DriveRules;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Visible data only. Never walk a private ledger or an arbitrary block's inventory on hover. */
record LensReading(String name, String heading, List<String> lines, int bar, boolean warning, DriveRules.Tier tier) {
    private LensReading(String name, String heading, List<String> lines, int bar, boolean warning) {
        this(name, heading, lines, bar, warning, DriveRules.Tier.NONE);
    }

    private static final List<Direction> BASIN_PORTS = List.of(Direction.WEST, Direction.NORTH, Direction.EAST, Direction.SOUTH);
    static final int LINES = 6;
    static final int SEGMENTS = 12;
    private static final Set<String> INSTRUMENTS = Set.of(
        "Filtered_Fluid_Pipe", "Industrial_Filter", "Fluid_Tank", "Creative_Fluid_Tank", "Fluid_Valve", "Mechanical_Pump", "Hose_Pulley", "Spout", "Item_Drain",
        "Basin", "Mixer", "Burner", "Steam_Engine", "Steam_Whistle", "Boiler_Gauge", "Millstone", "Crushing_Wheel",
        "Mechanical_Arm", "Weighted_Ejector", "Item_Hatch", "Deployer", "Press", "Drill", "Mechanical_Saw", "Harvester",
        "Fan", "Depot", "Funnel", "Filtered_Funnel", "Belt_Tunnel", "Sorting_Tunnel", "Chute", "Smart_Chute",
        "Analog_Lever", "Pulse_Extender", "Pulse_Repeater", "Toggle_Latch", "Powered_Latch", "Timer", "Threshold_Switch",
        "Display_Link", "Number_Tube", "Clock", "Indicator_Lamp", "Wireless_Link", "Smart_Observer", "Display_Board",
        "Rope_Pulley", "Gantry_Shaft", "Mechanical_Piston", "Sticky_Mechanical_Piston", "Mechanical_Bearing",
        "Windmill_Bearing", "Clockwork_Bearing", "Turntable", "Valve_Handle", "Mechanical_Crafter",
        "Chain_Conveyor", "Chain_Junction", "Chain_Station", "Water_Wheel", "Large_Water_Wheel", "Dynamo", "Elevator_Pulley");

    String line(int index) { return index < lines.size() ? lines.get(index) : ""; }
    int height() { return lines.size() <= 1 ? 1 : lines.size() <= 3 ? 2 : 3; }

    @Nullable
    static LensReading plan(World world, Vector3i pos, PlayerRef reader, boolean crouching) {
        var type = Blocks.type(world, pos.x, pos.y, pos.z);
        if (type == null || !CraftingPlan.ID.equals(type.getId())) return null;
        var sheet = CraftingPlan.at(world, pos.x, pos.y, pos.z);
        if (sheet == null) return null;
        int side = sheet.side(world, pos);
        String board = side + " × " + side;
        var entry = RecipeBoard.find(sheet.recipe());
        if (entry == null) return new LensReading("Crafting Plan", board + "   ·   BLANK SHEET",
            List.of("Use to choose a recipe"), -1, false);
        var language = reader.getLanguage();
        var bill = entry.materials(world, pos, reader, sheet);
        var lines = new ArrayList<String>();
        int missing = 0;
        int first = crouching && bill.size() > LINES ? LINES - 1 : 0;
        for (int i = 0; i < bill.size(); i++) {
            var row = bill.get(i);
            boolean shortfall = row.available() < row.needed();
            if (shortfall) missing++;
            if (i < first || first == 0 && bill.size() > LINES && i >= LINES - 1) continue;
            String family = entry.family(i);
            var item = Item.getAssetMap().getAsset(row.item());
            String name = family.isEmpty() ? (item == null ? row.item() : Format.name(item, language))
                : "Any " + family.replace('_', ' ');
            String delta = shortfall ? "   ·   Short " + (row.needed() - row.available()) : "";
            lines.add(fit(row.available() + " / " + row.needed() + delta + "   " + name, 41));
        }
        if (first == 0 && bill.size() > LINES) lines.add("Crouch for " + (bill.size() - LINES + 1) + " more");
        else if (lines.size() < LINES) lines.add(crouching ? "Use for a stack" : "Use to craft  ·  Crouch for a stack");
        var product = entry.product();
        String name = fit(product.getQuantity() + " × " + Format.name(product.getItem(), language), 30);
        return new LensReading(name, board + "   ·   HAVE / NEED", List.copyOf(lines),
            segments(bill.size() - missing, bill.size()), missing > 0);
    }

    @Nullable
    static LensReading sample(World world, Vector3i at, PlayerRef viewer) {
        var ref = viewer.getReference();
        var type = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
        if (ref == null || !ref.isValid() || type == null) return null;
        String id = type.getId();
        boolean smart = "Kinetic_Smart_Chute".equals(id);
        boolean tunnel = "Kinetic_Sorting_Tunnel".equals(id);
        if (!smart && !tunnel && !"Kinetic_Filtered_Funnel".equals(id)) return null;
        var hit = BlockHit.of(world, ref.getStore(), ref, at);
        if (smart || tunnel ? !FilterWheel.window(hit, tunnel) : !FilterWheel.frame(world, at, hit)) return null;
        ItemStack sample;
        String amount;
        if (smart) {
            var chute = Chutes.at(world, at.x, at.y, at.z);
            if (chute == null) return null;
            sample = chute.sample();
            amount = (chute.exact() ? "Exactly " : "Up to ") + chute.amount() + " per batch";
        } else {
            var gate = BeltGate.at(world, at.x, at.y, at.z);
            if (gate == null) return null;
            int side = tunnel ? BeltGate.SIDES.indexOf(hit.face()) : 0;
            if (side < 0) return null;
            sample = gate.samples().getItemStack((short) side);
            amount = tunnel ? "Exit    " + hit.face() : (gate.exact() ? "Exactly " : "Up to ") + gate.amount() + " per batch";
        }
        String name = ItemStack.isEmpty(sample) ? "Any item" : RoutingTools.card(sample)
            ? HandlingFilter.read(sample).describe() : sample.getItem() == null ? sample.getItemId()
            : Format.name(sample.getItem(), viewer.getLanguage());
        return new LensReading(fit(name, 30), "ITEM FILTER",
            List.of(amount, tunnel ? "F to copy an item onto this side" : "F to copy an item, then scroll to adjust"), -1, false);
    }

    static LensReading air(int seconds, int capacity, boolean tank) {
        int remaining = Math.clamp(seconds, 0, capacity);
        return new LensReading(tank ? "Backtank" : "Diving Helmet", "AIR RESERVE",
            List.of("%d min %02d s remaining".formatted(remaining / 60, remaining % 60)),
            segments(remaining, capacity), remaining <= capacity / 10);
    }

    @Nullable
    static LensReading read(World world, Vector3i at, PlayerRef viewer, boolean goggles, boolean crouching) {
        String language = viewer.getLanguage();
        long pos = Blocks.base(world, at.x, at.y, at.z);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (type == null) return null;
        if (!type.getId().startsWith("Kinetic_")) {
            if (!goggles) return null;
            var reading = Inspector.read(world, x, y, z, viewer, crouching);
            if (reading == null) return null;
            var asset = Item.getAssetMap().getAsset(type.getId());
            String title = asset == null ? type.getId().replace('_', ' ') : Format.name(asset, language);
            var body = reading.lines().stream().limit(crouching ? LINES : 3).map(line -> fit(line, 41)).toList();
            return new LensReading(fit(title, 30), fit(reading.heading(), 30), body, -1, false);
        }
        String id = type.getId().substring(8);
        var driveBlock = KineticBlock.of(type);
        var node = driveBlock == null ? null : KineticNetworks.of(world).node(x, y, z);
        var freight = switch (id) {
            case "Packager", "Repackager", "Delivery_Port", "Postbox", "Stock_Link", "Stock_Requester", "Factory_Gauge" ->
                FreightReading.read(world, pos, viewer.getUuid());
            default -> null;
        };
        var warning = freight == null ? fault(world, x, y, z, id, node) : freight.warning();
        if (!goggles && warning == null) return null;
        var item = Item.getAssetMap().getAsset(type.getId());
        String name = fit(item == null ? id.replace('_', ' ') : Format.name(item, language), 30);
        if (!goggles) return new LensReading(name, node == null ? "WORKSHOP WARNING" : "DRIVE WARNING",
            List.of(fit(warning, 41)), -1, true);

        if (freight != null) {
            var details = new ArrayList<String>(3);
            if (warning != null) details.add(fit(warning, 41));
            if (!freight.state().equals(warning)) details.add(fit(freight.state(), 41));
            details.add(fit(freight.detail(), 41));
            return new LensReading(name, "LOGISTICS", List.copyOf(details), -1, warning != null);
        }
        if (id.equals("Mechanical_Piston") || id.equals("Sticky_Mechanical_Piston")
                || id.equals("Gantry_Shaft") || id.equals("Rope_Pulley")) {
            var drive = LinearDrive.at(world, x, y, z);
            var issue = drive == null ? null : drive.issue();
            if (issue != null) {
                var details = new ArrayList<String>();
                details.add(fit(issue.reason(), 41));
                if (!issue.block().isEmpty()) details.add(fit(issue.name(language), 41));
                details.add(issue.location());
                if (crouching) {
                    details.add(fit(drive.status(), 41));
                    if (node != null) details.add(Format.number(node.speed()) + " RPM");
                }
                return new LensReading(name, "ASSEMBLY STOP", List.copyOf(details), -1, true);
            }
        }
        if ("Chute".equals(id) || "Smart_Chute".equals(id)) {
            var chute = Chutes.at(world, x, y, z);
            if (chute != null) return chute(world, name, chute, crouching);
        }
        if ("Fluid_Tank".equals(id)) {
            var tank = KineticTank.at(world, x, y, z);
            if (tank != null && tank.boiler() != null) return boiler(name, tank);
        }
        var lines = new ArrayList<String>(LINES);
        int bar = -1;
        String heading = "WORKSHOP";
        if (node != null) {
            var network = node.network();
            // Report one world-axis sign down a shaft, even when its blocks face opposite ways.
            // The direction is the same one shown by the rotation ring.
            var front = node.speed() == 0 ? null : driveBlock.shaftFront(Blocks.rotation(world, x, y, z));
            float rpm = front == null ? node.speed() : node.speed() * front.sign();
            heading = network.status().name().replace('_', ' ') + " · " + Format.number(rpm) + " RPM";
            if (front != null) heading += " · " + (node.speed() < 0 ? front.opposite() : front).name();
            if (node.capacity() > 0) lines.add("Part supply    " + Format.number(node.capacity()) + " SU");
            if (node.stress() > 0) lines.add("Part demand    " + Format.number(node.stress()) + " SU");
            if (lines.isEmpty()) lines.add("Drive    " + network.size() + (network.size() == 1 ? " block" : " blocks"));
            lines.add(fit("Network    " + Format.number(network.stress()) + " / " + Format.number(network.capacity()) + " SU", 42));
            bar = segments(network.stress(), network.capacity());
        }
        if (warning != null) lines.add(fit(warning, 41));
        int limit = crouching ? LINES : 3;
        if (lines.size() < limit) contents(world, x, y, z, id, lines, limit);
        if (lines.size() < limit && (INSTRUMENTS.contains(id) || id.startsWith("Belt_"))) {
            for (String line : Inspector.inspect(world, x, y, z)) {
                if (lines.size() >= limit) break;
                if ("Basin".equals(id) && (line.startsWith("In · ") || line.startsWith("Out · "))) continue;
                if (extra(line)) {
                    var shortLine = fit(line, 41);
                    if (!lines.contains(shortLine)) lines.add(shortLine);
                }
            }
        }
        if (lines.isEmpty()) return null;
        if (crouching && node != null && lines.size() < limit && !lines.getFirst().startsWith("Drive    ")) {
            lines.add("Connected blocks    " + node.network().size());
        }
        return new LensReading(name, heading, List.copyOf(lines), bar, warning != null,
            node == null ? DriveRules.Tier.NONE : DriveRules.current().tier(node.speed()));
    }

    /** Put what is being processed ahead of configuration help on the three-line panel. */
    private static void contents(World world, int x, int y, int z, String id, List<String> lines, int limit) {
        switch (id) {
            case "Basin" -> {
                var basin = Basins.at(world, x, y, z);
                if (basin == null) return;
                var items = basin.contents();
                if (!items.isEmpty()) lines.add(fit("Contents · " + Format.items(items.getFirst())
                    + (items.size() > 1 ? " · +" + (items.size() - 1) + " stacks" : ""), 41));
                var rotation = Blocks.rotation(world, x, y, z);
                for (var side : BASIN_PORTS) {
                    var tank = basin.fluidPort(side);
                    if (tank.amount() == 0 || lines.size() >= limit) continue;
                    String role = side == Direction.WEST || side == Direction.NORTH ? "In" : "Out";
                    lines.add(fit(role + " " + side.toWorld(rotation) + " · " + Format.number(tank.amount())
                        + " mB " + FluidContainers.name(tank.fluid()), 41));
                }
                if (lines.isEmpty()) lines.add("Empty basin");
            }
            case "Deployer" -> {
                var arm = Deployer.at(world, x, y, z);
                if (arm != null && arm.hand() != null) lines.add(fit("Hand · " + Format.items(arm.hand()), 41));
            }
            case "Mechanical_Piston", "Sticky_Mechanical_Piston" -> {
                var drive = LinearDrive.at(world, x, y, z);
                if (drive != null) {
                    int behind = LinearMotion.poles(world, x, y, z);
                    lines.add("Poles · " + behind + " behind · " + drive.stock() + " in arm");
                }
            }
            case "Hose_Pulley" -> {
                var hose = HosePulley.at(world, x, y, z);
                if (hose == null) return;
                String buffer = hose.buffered() == 0 ? "Empty" : Format.number(hose.buffered()) + " mB "
                    + FluidContainers.name(hose.fluid());
                lines.add(fit("Depth " + Format.number((float) hose.depth()) + " · " + buffer, 41));
            }
        }
    }

    private static LensReading chute(World world, String name, Chute chute, boolean details) {
        String heading = chute.airflow() == 0 ? "GRAVITY"
            : (chute.rising() ? "UPDRAFT" : "DOWNDRAFT") + "    ·    " + Format.number(Math.abs(chute.airflow())) + " RPM";
        var lines = new ArrayList<String>();
        boolean stopped = chute.powered() || chute.blocked();
        lines.add(chute.powered() ? "Paused by signal" : chute.blocked() ? "Outlet blocked"
            : "Travel    " + Format.number((float) world.getTps() / chute.travelTicks()) + " blocks/s");
        int count = chute.isEmpty() ? 0 : chute.items().getQuantity();
        lines.add(chute.isEmpty() ? "Empty" : fit(Format.items(chute.items()), 41));
        if (chute.gathering()) lines.add("Gathering    " + count + " / " + chute.amount());
        else if (chute.smart()) lines.add((chute.exact() ? "Exactly " : "Up to ") + chute.amount() + " per load");
        if (details) {
            lines.add("Outlet    " + chute.outlet() + (chute.drop() > 1 ? "    ·    2 down" : ""));
            lines.add("Sides    " + chute.cover());
            if (chute.smart()) lines.add(fit(chute.filter() != null ? chute.filter().describe()
                : chute.sample() == null ? "Any item" : "Matching " + Format.items(chute.sample()), 41));
        }
        return new LensReading(name, heading, List.copyOf(lines), segments(count, chute.amount()), stopped);
    }

    private static LensReading boiler(String name, KineticTank tank) {
        var panel = tank.boiler();
        var port = tank.fluidPort(null);
        int heat = panel.passive() ? 1 : panel.heat();
        String status = panel.wrongFluid() ? "Drain tank and supply water"
            : panel.sizeLimit() == 0 ? "Needs at least four sections"
            : heat == 0 ? "Needs heat below tank"
            : panel.freshFeed() && panel.pressure() == 0 ? "Needs continuous water flow"
            : "Pressure    " + panel.pressure() * 25 + "%   ·   " + Format.number(panel.consumption()) + " mB/s";
        return new LensReading(name, "BOILER LEVEL " + panel.level(), List.of(
            panel.engines() + (panel.engines() == 1 ? " engine" : " engines") + "   ·   " + Format.number(panel.supply()) + " SU",
            "Size    " + meter(KineticTank.sections(port), 72) + "  " + KineticTank.sections(port) + " sections",
            "Water   " + meter(panel.wrongFluid() ? 0 : port.amount(), port.capacity()) + "  "
                + (panel.wrongFluid() ? "Wrong fluid" : Format.number(port.amount()) + " mB"),
            "Heat    " + meter(heat, Math.max(1, panel.sizeLimit())) + "  " + (panel.passive() ? "Passive" : heat + " levels"),
            status), segments(panel.pressure(), 4), panel.wrongFluid() || panel.level() == 0 || port.amount() == 0);
    }

    private static String meter(int value, int limit) {
        int on = Math.clamp(Math.ceilDiv(8L * value, Math.max(1, limit)), 0, 8);
        return "[" + "|".repeat(on) + "·".repeat(8 - on) + "]";
    }

    private static boolean extra(String line) {
        return !line.isBlank() && !line.startsWith("Speed:") && !line.startsWith("Drives at:")
            && !line.startsWith("Network:") && !line.startsWith("Stress:") && !line.startsWith("Part demand")
            && !line.startsWith("Part supply") && !line.startsWith("Wrench ·") && !line.startsWith("Use the Infinite Wrench");
    }

    private static int segments(float value, float capacity) {
        if (value <= 0) return 0;
        return capacity <= 0 ? SEGMENTS : Math.clamp((int) Math.ceil(SEGMENTS * value / capacity), 1, SEGMENTS);
    }

    private static String fit(String raw, int limit) {
        String line = raw.replace('\n', ' ').replace('\r', ' ').strip();
        return line.codePointCount(0, line.length()) <= limit ? line
            : line.substring(0, line.offsetByCodePoints(0, limit - 1)).stripTrailing() + "…";
    }

    @Nullable
    private static String fault(World world, int x, int y, int z, String id, @Nullable KineticNetworks.Node node) {
        if (node != null) {
            String reason = switch (node.network().status()) {
                case OVERSTRESSED -> "Overloaded · add power or slow a load";
                case JAMMED -> "Jammed · check drive directions";
                case TOO_FAST -> "Too fast · reduce the gear ratio";
                case TOO_LARGE -> "Too large · split the drive network";
                default -> null;
            };
            if (reason != null) return reason;
            if ("Mixer".equals(id)) {
                var mixer = Mixers.at(world, x, y, z);
                if (mixer != null && Math.abs(node.speed()) < mixer.leastSpeed()) {
                    return "Mixing needs " + Format.number(mixer.leastSpeed()) + " RPM";
                }
            }
        }
        if (id.equals("Funnel") || id.equals("Filtered_Funnel") || id.equals("Belt_Tunnel") || id.equals("Sorting_Tunnel")) {
            return BeltRouting.warning(world, x, y, z);
        }
        if (id.equals("Chain_Station")) {
            var tray = ChainNode.at(world, x, y, z);
            return tray == null ? null : tray.warning();
        }
        if (id.equals("Mechanical_Bearing") || id.equals("Clockwork_Bearing") || id.equals("Turntable")) {
            var bearing = Bearing.at(world, x, y, z);
            if (bearing != null && bearing.state() == Bearing.State.BLOCKED) return "Blocked · check the turning area";
            if (bearing != null && bearing.state() == Bearing.State.CHANGED) return "Build changed · assemble it again";
        } else if (id.equals("Mechanical_Piston") || id.equals("Sticky_Mechanical_Piston")
                || id.equals("Gantry_Shaft") || id.equals("Rope_Pulley")) {
            var drive = LinearDrive.at(world, x, y, z);
            if (drive != null && drive.issue() != null) return drive.issue().reason();
            if (drive != null && drive.tripped()) return fit(drive.status(), 41);
        }
        return null;
    }
}
