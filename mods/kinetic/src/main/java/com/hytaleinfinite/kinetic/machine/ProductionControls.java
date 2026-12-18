package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.mixing.EmberCage;
import com.hytaleinfinite.kinetic.mixing.Mixers;

/** Independent equipment stops and meter readings. A stopped tool leaves its drive shaft connected. */
public final class ProductionControls {
    private ProductionControls() {}

    public static void setup() {
        WorkshopReadings.setup();
        SignalInputs.register("Kinetic_Drill");
        SignalInputs.register("Kinetic_Mechanical_Saw");
        SignalInputs.register("Kinetic_Millstone");
        SignalInputs.register("Kinetic_Crushing_Wheel");
        SignalReadings.register("Kinetic_Drill", (world, x, y, z, kind) -> {
            var drill = Drills.at(world, x, y, z);
            return drill == null || kind != Kind.ACTIVITY ? null : new Reading(kind, drill.progress(), Drills.THROUGH);
        });
        SignalReadings.register("Kinetic_Mechanical_Saw", (world, x, y, z, kind) -> {
            var saw = Saws.at(world, x, y, z);
            if (saw == null || kind != Kind.ACTIVITY) return null;
            return saw.load.isEmpty() ? new Reading(kind, saw.drive.progress(), Drills.THROUGH) : new Reading(kind, 1, 1);
        });
        SignalReadings.register("Kinetic_Millstone", (world, x, y, z, kind) -> {
            var mill = Millstones.at(world, x, y, z);
            return mill == null || kind != Kind.ACTIVITY ? null : new Reading(kind, mill.fraction(), 1);
        });
        SignalReadings.register("Kinetic_Mixer", (world, x, y, z, kind) -> {
            var mixer = Mixers.at(world, x, y, z);
            return mixer == null || kind != Kind.ACTIVITY ? null : new Reading(kind, mixer.progress(), 1);
        });
        SignalReadings.register("Kinetic_Burner", (world, x, y, z, kind) -> {
            if (kind != Kind.ACTIVITY) return null;
            int heat = Burners.heat(world, x, y, z).ordinal();
            return new Reading(kind, heat, 3, heat);
        }, Kind.ACTIVITY);
        SignalReadings.register(EmberCage.ID, (world, x, y, z, kind) -> {
            if (kind != Kind.ACTIVITY) return null;
            String state = Blocks.state(world, x, y, z);
            int flame = EmberCage.VEIL.equals(state) ? 2 : EmberCage.SMOKE.equals(state) ? 1 : 0;
            return new Reading(kind, flame, 15);
        }, Kind.ACTIVITY);
        WrenchInteraction.register((world, buffer, ref, point) -> {
            int x = point.x, y = point.y, z = point.z;
            var player = buffer.getComponent(ref, PlayerRef.getComponentType());
            if (player == null) return false;
            var basin = Basins.at(world, x, y, z);
            if (basin != null) {
                var hit = BlockHit.of(world, buffer, ref, point);
                if (hit == null || !Basins.route(world, x, y, z, hit.face())) return false;
                player.sendMessage(Message.translation("kinetic.production.outlet").param("mode", basin.outlet()));
                return true;
            }
            var burner = Burners.at(world, x, y, z);
            if (burner != null && Burners.cycleIntake(world, x, y, z)) {
                player.sendMessage(Message.translation("kinetic.production.intake").param("mode", burner.intake()));
                return true;
            }
            var drill = Drills.at(world, x, y, z);
            if (drill == null) return false;
            String key = !Drills.sample(world, x, y, z) ? "sampleMissing"
                : drill.material().isEmpty() ? "sampleClear" : "sampleSet";
            player.sendMessage(Message.translation("kinetic.production." + key));
            return true;
        });
    }
}
