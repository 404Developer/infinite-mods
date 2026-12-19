package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafter;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.mixing.Basin;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import java.util.List;

/** Passive measurements shared by comparators, machine readers and threshold switches. */
final class WorkshopReadings {
    private WorkshopReadings() {}

    // The comparator needs the original measurement. Rounding a needle to one of its
    // animation frames first would hide slow movement and shift stress thresholds.
    private static int speedSignal(float speed) {
        var settings = KineticSettings.current();
        double rpm = Math.abs(speed);
        if (rpm >= settings.maxRotationSpeed()) return 15;
        int moderate = settings.moderateSpeed(), fast = settings.fastSpeed();
        double scale;
        if (rpm < moderate) scale = .45 * rpm / moderate;
        else if (rpm < fast) scale = .45 + .30 * (rpm - moderate) / (fast - moderate);
        // The upper arc travels past the dial's last mark. Clamp only the electrical output.
        else scale = .75 + .375 * (rpm - fast) / (settings.maxRotationSpeed() - fast);
        return Math.clamp((int) Math.ceil(14 * scale), 0, 15);
    }

    private static int stressSignal(KineticNetworks.Network network) {
        if (network.status() == KineticNetworks.Status.OVERSTRESSED) return 15;
        if (network.status() != KineticNetworks.Status.RUNNING || network.capacity() <= 0) return 0;
        return Math.clamp((int) Math.ceil(14.0 * network.stress() / network.capacity()), 0, 14);
    }

    static void setup() {
        for (String gauge : List.of("Kinetic_Speed_Gauge", "Kinetic_Stress_Gauge")) {
            SignalReadings.register(gauge, (world, x, y, z, kind) -> {
                if (kind != Kind.ACTIVITY) return null;
                var node = KineticNetworks.of(world).node(x, y, z);
                int dial = node == null ? 0 : Math.clamp(node.reading(), 0, KineticAnimation.GAUGE_LEVELS);
                int level = node == null ? 0 : gauge.equals("Kinetic_Stress_Gauge")
                    ? stressSignal(node.network()) : speedSignal(node.speed());
                return new Reading(kind, dial, KineticAnimation.GAUGE_LEVELS, level);
            });
        }
        SignalReadings.register("Kinetic_Sequenced_Gearshift", (world, x, y, z, kind) -> {
            if (kind != Kind.ACTIVITY) return null;
            var program = Sequencer.get(world, x, y, z);
            return program == null ? null : new Reading(kind, program.playing() + 1, 15);
        });
        SignalReadings.register("Kinetic_Depot", (world, x, y, z, kind) -> {
            var depot = Depots.at(world, x, y, z);
            return depot == null || kind != Kind.ITEMS ? null : fill(depot.contents(), 1);
        });
        SignalReadings.register("Kinetic_Basin", (world, x, y, z, kind) -> {
            var basin = Basins.at(world, x, y, z);
            if (basin == null) return null;
            if (kind == Kind.ITEMS) return fill(basin.inputs(), Basin.SLOTS);
            if (kind != Kind.FLUID) return null;
            int amount = 0;
            for (var port : basin.fluidPorts(null)) amount += port.amount();
            return new Reading(kind, amount, 4 * FluidContainers.VOLUME);
        });
        SignalReadings.register("Kinetic_Mechanical_Crafter", (world, x, y, z, kind) -> {
            var crafter = MechanicalCrafter.at(world, x, y, z);
            if (crafter == null) return null;
            return switch (kind) {
                case ITEMS -> new Reading(kind, crafter.supplied(), crafter.required());
                case ACTIVITY -> new Reading(kind, crafter.progress(), 1);
                default -> null;
            };
        });
        for (String id : Toolbox.TINTS.values()) {
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                var box = Toolbox.at(world, x, y, z);
                return box == null || kind != Kind.ITEMS ? null : fill(box.contents(), Toolbox.DRAWERS * Toolbox.STACKS);
            });
        }
        for (String part : List.of("Start", "Middle", "Pulley", "End", "Slope_Low", "Slope_Middle", "Slope_Pulley", "Slope_High")) {
            SignalReadings.register("Kinetic_Belt_" + part, (world, x, y, z, kind) -> {
                if (kind != Kind.ITEMS) return null;
                var segment = Belts.open(world, x, y, z);
                if (segment == null) return null;
                double amount = 0;
                for (var item : segment.lying()) amount += fraction(item.stack());
                return new Reading(kind, Math.min(1, amount), 1);
            });
        }
    }

    private static Reading fill(List<ItemStack> contents, int slots) {
        double amount = 0;
        for (var stack : contents) amount += fraction(stack);
        return new Reading(Kind.ITEMS, Math.min(amount, slots), slots);
    }

    private static double fraction(ItemStack stack) {
        return ItemStack.isEmpty(stack) ? 0 : (double) stack.getQuantity() / Math.max(1, stack.getItem().getMaxStack());
    }
}
