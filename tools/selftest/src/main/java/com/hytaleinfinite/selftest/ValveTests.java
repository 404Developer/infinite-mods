package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.modules.entity.player.ChunkTracker;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSounds;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.power.ValveHandle;
import com.hytaleinfinite.kinetic.ui.ValvePage;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.api.world.Direction.WEST;

/** A horizontal handle, an upright one and one already driven by a motor. */
record ValveTests(SelfTest test, World world, int x, int y, int z) {
    private static final String HANDLE = "Kinetic_Valve_Handle";

    int schedule() {
        test.step(230, this::clear);
        test.step(234, this::build);
        test.step(244, this::start);
        test.step(247, this::moving);
        test.step(256, this::shortTurnDone);
        test.step(267, () -> test.expect(ValveHandle.turn(world, x + 18, y, z + 18, true),
            "a second press with crouch reverses just this turn"));
        test.step(270, () -> {
            test.expectSpeed(x + 19, y, z + 18, 32, "the reversed handle drives its shaft the other way");
            test.expect("Reverse".equals(Blocks.state(world, x + 18, y, z + 18)),
                "the handle changes its spin animation when reversed");
        });
        test.step(284, this::stopped);
        test.step(295, this::clear);
        return 296;
    }

    private void clear() {
        for (int i = 16; i <= 26; i++) {
            for (int j = -2; j <= 1; j++) {
                Blocks.place(world, x + i, y + j, z + 18, "air", UP);
            }
        }
    }

    private void build() {
        test.place(x + 17, y, z + 18, "Kinetic_Shaft", EAST);
        test.place(x + 18, y, z + 18, HANDLE, WEST);
        test.place(x + 19, y, z + 18, "Kinetic_Shaft", EAST);
        test.place(x + 22, y, z + 18, HANDLE, UP);
        test.place(x + 22, y - 1, z + 18, "Kinetic_Shaft", UP);
        test.place(x + 24, y, z + 18, "Kinetic_Creative_Motor", EAST);
        test.place(x + 25, y, z + 18, HANDLE, EAST);
    }

    private void start() {
        int vx = x + 18, vz = z + 18;
        ValveHandle handle = ValveHandle.at(world, vx, y, vz);
        test.expect(handle != null && handle.angle() == 45 && !handle.turning(),
            "the valve defaults to a single 45 degree turn");
        test.expect(Inspector.inspect(world, vx, y, vz).stream().anyMatch(s -> s.contains("45° counterclockwise")),
            "the probe reports the set angle and direction");
        screen(vx, vz, "#Counterclockwise", 3);
        ValveHandle.configure(world, x + 22, y, vz, 0);
        test.expect(ValveHandle.at(world, x + 22, y, vz).angle() == 1, "the smallest turn is one degree");
        ValveHandle.configure(world, x + 22, y, vz, -200);
        test.expect(ValveHandle.at(world, x + 22, y, vz).clone().angle() == -180,
            "the valve stores a signed setting limited to a half turn");
        screen(x + 22, vz, "#Clockwise", 12);
        test.expect(KineticNetworks.of(world).speed(x + 25, y, vz) != 0
            && !ValveHandle.turn(world, x + 25, y, vz, false), "a driven valve refuses a competing turn");
        test.expect(ValveHandle.turn(world, vx, y, vz, false) && ValveHandle.turn(world, x + 22, y, vz, false),
            "two independent valves start together");
        test.expect(!ValveHandle.turn(world, vx, y, vz, true) && !ValveHandle.configure(world, vx, y, vz, 90),
            "a second press or adjustment cannot interrupt a turn");
        long start = world.getTick();
        int steps = (int) Math.ceil(45 * world.getTps() / 192.0);
        test.when(() -> !ValveHandle.at(world, vx, y, vz).turning(), steps + 3, () -> {
            long elapsed = world.getTick() - start;
            test.expect(!ValveHandle.at(world, vx, y, vz).turning() && Math.abs(elapsed - steps) <= 1,
                "45 degrees at 32 RPM takes " + steps + " world steps (took " + elapsed + ")");
            test.expect(!ValveHandle.turn(world, vx, y, vz, false), "the valve has a short cooldown");
        });
    }

    private void screen(int vx, int vz, String direction, int segments) {
        var nobody = new PlayerRef(EntityStore.REGISTRY.newHolder(), UUID.randomUUID(), "Nobody",
            I18nModule.DEFAULT_LANGUAGE, null, new ChunkTracker());
        ValvePage page = ValvePage.open(nobody, world, new Vector3i(vx, y, vz));
        if (!test.expect(page != null, "a wrench opens the valve handle settings")) {
            return;
        }
        var ui = new UICommandBuilder();
        var events = new UIEventBuilder();
        page.build(null, ui, events, null);
        Set<String> shown = new HashSet<>();
        PretendPlayer.see(ui.getCommands(), shown);
        test.expect(shown.contains(direction) && shown.size() == segments + 1 && shown.contains("#Segment" + segments),
            "the valve face shows " + direction + " and " + segments + " scale marks");
        test.expect(events.getEvents().length == 10, "four angle presets, four adjustments, reverse and close are bound");
    }

    private void moving() {
        int vx = x + 18, vz = z + 18;
        test.expectSpeed(vx + 1, y, vz, -32, "a valve drives the shaft at its back");
        test.expectSpeed(vx - 1, y, vz, 0, "the front has no shaft connection");
        test.expectSpeed(x + 22, y - 1, vz, -32, "a negative angle drives a vertical shaft clockwise");
        var node = KineticNetworks.of(world).node(vx, y, vz);
        test.expect(node != null && node.network().capacity() == 256, "a valve supplies 8 SU per RPM");
        test.expect(Math.abs(test.animationRate(vx, y, vz) - 32.0 / 60) < 0.001, "the model follows the shaft");
        test.expect(KineticSounds.of(world).heard(vx, y, vz).stream().anyMatch(sound ->
            sound.pos() == BlockPos.pack(vx, y, vz) && sound.sound().equals("SFX_Kinetic_Crank")),
            "the turning valve ratchet is audible");
    }

    private void shortTurnDone() {
        test.expectSpeed(x + 19, y, z + 18, 0, "the short turn is complete");
        test.expectSpeed(x + 22, y - 1, z + 18, -32, "the half turn is still in progress");
    }

    private void stopped() {
        int vx = x + 18, vz = z + 18;
        test.expectSpeed(vx + 1, y, vz, 0, "the reversed turn stops on its own");
        test.expectSpeed(x + 22, y - 1, vz, 0, "the half turn stops on its own");
        test.expect(ValveHandle.at(world, vx, y, vz).angle() == 45 && test.animationRate(vx, y, vz) == 0,
            "the stopped handle remembers the setting after a crouched use");
        ValveHandle.configure(world, vx, y, vz, -1);
        test.expect(ValveHandle.turn(world, vx, y, vz, true)
            && Math.abs(KineticSource.get(world, vx, y, vz) * 6.0 / world.getTps() - 1) < 1e-5,
            "reversing a negative one-degree turn uses just the needed fraction of a step");
        test.later(4, () -> test.expectSpeed(vx + 1, y, vz, 0, "a single-degree turn releases its shaft"));
    }
}
