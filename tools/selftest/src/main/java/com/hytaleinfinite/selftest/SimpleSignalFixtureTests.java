package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import com.hytaleinfinite.signals.SignalTimer;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Directly name every supported fixture so a rejected inlet cannot vanish from the automatic survey. */
final class SimpleSignalFixtureTests {
    private final SelfTest test;
    private final World world;
    private final Rig lamp, display, note, bell, lever, button;
    private final List<Rig> rigs;

    SimpleSignalFixtureTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        // Leave the nearby terrain and the native fixture lanes clear.
        lamp = survey.new Rig(5, "Signals_Lamp", 262);
        display = survey.new Rig(6, "Signals_Display", 262);
        note = survey.new Rig(7, "Signals_Note_Block", 262);
        bell = survey.new Rig(8, "Signals_Bell", 262);
        lever = survey.new Rig(9, "Signals_Lever", 262);
        button = survey.new Rig(10, "Signals_Button", 262);
        rigs = List.of(lamp, display, note, bell, lever, button);
    }

    void run(PretendPlayer visitor) {
        rigs.forEach(r -> r.build(visitor));
        test.later(6, () -> rigs.forEach(Rig::frame));
        test.when(() -> rigs.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> offer(visitor));
    }

    private static long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private BlockType type(Rig r) { return Blocks.type(world, r.px, r.py, r.pz); }
    private String state(Rig r) { return Blocks.state(world, r.px, r.py, r.pz); }

    private void side(Rig r, String id) {
        test.place(r.px + 1, r.py, r.pz, id, Direction.UP);
    }

    private boolean clean(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 1, r.py - 2, r.pz - 1),
            new Vector3d(r.px + 2, r.py + 5, r.pz + 2)).isEmpty();
    }

    private static boolean at(MachinePermissions.Contact c, Rig r, int dx, int dy) {
        return c.x() == r.px + dx && c.y() == r.py + dy && c.z() == r.pz;
    }

    private void offer(PretendPlayer visitor) {
        var inlet = ItemLookup.find(world, lamp.px, lamp.py, lamp.pz - lamp.reach, Direction.UP);
        for (String id : List.of("Signals_Piston_Head", "Signals_Sticky_Piston_Head")) {
            var item = new ItemStack(id);
            test.expect(item.isValid() && inlet != null && inlet.insert(item, true) == 0
                && inlet.insert(item, false) == 0 && lamp.placer().input().isEmpty(), "keep " + id + " out of the signal allowlist");
        }
        side(lamp, "Rock_Stone");
        side(note, "Rock_Stone");
        side(bell, "Circuitry_Battery");
        test.place(lever.px, lever.py - 1, lever.pz, "air", Direction.UP);
        test.place(button.px + 1, button.py - 1, button.pz, "Rock_Stone", Direction.UP);
        side(button, "Signals_Wire");
        var floor = new AtomicBoolean();
        var sideClaim = new AtomicBoolean();
        var changed = new AtomicBoolean();
        var claims = MachinePermissions.register(c -> {
            if (c.world() != world || !FieldMachines.PLACER.equals(c.action())
                    || !visitor.ref().getUuid().equals(c.builder())) return MachinePermissions.Decision.PASS;
            if (c.kind() == MachinePermissions.Kind.PLACE && at(c, lamp, 0, 0)
                    && lamp.placer().progressShare() > .9 && changed.compareAndSet(false, true)) {
                test.place(lamp.px + 2, lamp.py, lamp.pz, "Signals_Constant", Direction.UP);
            }
            if (c.kind() == MachinePermissions.Kind.USE && at(c, display, 0, -1)) floor.set(true);
            else if (c.kind() == MachinePermissions.Kind.USE && at(c, note, 1, 0)) sideClaim.set(true);
            else return MachinePermissions.Decision.PASS;
            return MachinePermissions.Decision.DENY;
        });
        for (var rig : rigs) {
            var stock = new ItemStack(rig.id);
            var port = ItemLookup.find(world, rig.px, rig.py, rig.pz - rig.reach, Direction.UP);
            test.expect(port != null && stock.isValid() && port.insert(ItemEnergy.with(stock, 77, 1000), false) == 0
                    && port.insert(stock, true) == 1 && rig.placer().input().isEmpty() && port.insert(stock, false) == 1,
                "only one plain " + rig.id + " enters the powered fixture lane");
            rig.placer().setEnergy(400);
        }
        test.later(2 * world.getTps(), () -> {
            claims.close();
            test.expect(floor.get() && sideClaim.get() && changed.get(), "protected floor and side consulted, signal connected during authorization · "
                    + floor + "/" + sideClaim + "/" + changed);
            for (var rig : rigs) {
                test.expect(type(rig) == BlockType.EMPTY && rig.placer().getAmount() == 400 && clean(rig)
                        && Containers.stacks(rig.placer().input()).equals(List.of(new ItemStack(rig.id))),
                    "blocked site retains one " + rig.id + " and all 400 E · " + type(rig).getId() + " " + rig.placer().status());
            }
            test.expect(Blocks.type(world, lamp.px + 2, lamp.py, lamp.pz).getId().equals("Signals_Constant"),
                "a new source one block beyond a solid contact invalidates an in-flight Placer offer");
            test.place(lamp.px + 2, lamp.py, lamp.pz, "air", Direction.UP);
            for (var rig : List.of(lamp, note, bell, button)) side(rig, "air");
            test.place(button.px + 1, button.py - 1, button.pz, "air", Direction.UP);
            test.place(lever.px, lever.py - 1, lever.pz, "Rock_Stone", Direction.UP);
        });
        test.later(4 * world.getTps(), () -> dig(visitor));
    }

    private void dig(PretendPlayer visitor) {
        boolean ready = true;
        for (var r : rigs) {
            var base = type(r);
            ready &= test.expect(base != null && r.id.equals(base.getId()) && r.placer().getAmount() == 0
                    && r.placer().input().isEmpty() && clean(r),
                "dry floor installs exactly one " + r.id + " for 400 E · " + (base == null ? "unloaded" : base.getId())
                    + " " + r.placer().status() + " " + r.placer().getAmount());
            test.expect(base != null && FieldFixtures.player(world, pos(r), base, visitor.ref().getUuid()) == null
                    && FieldFixtures.optical(world, pos(r), base, visitor.ref().getUuid()) == null,
                "ordinary tools and laser still refuse " + r.id);
        }
        if (!ready) return;
        var control = SignalFittings.control(lever.id);
        var press = SignalFittings.control(button.id);
        var voice = SignalFittings.voice(note.id);
        if (!test.expect(control != null && press != null && voice != null,
                "live shared switch and instrument providers")) return;
        side(lamp, "Signals_Constant");
        test.place(bell.px + 1, bell.py - 1, bell.pz, "Rock_Stone", Direction.UP);
        side(bell, "Signals_Wire");
        test.expect(control.restore(world, pos(lever), 1), "latch the lever before Dig");
        // Keep the short pulse active for the entire 2.75-second stroke.
        for (int step = 0; step < 8; step++) {
            test.later(1 + step * world.getTps() / 2, () -> press.restore(world, pos(button), press.pulse()));
        }
        var denied = new AtomicBoolean();
        var claim = MachinePermissions.register(c -> {
            if (c.world() != world || c.kind() != MachinePermissions.Kind.USE || !at(c, display, 0, -1)
                    || !FieldMachines.BREAKER.equals(c.action())) return MachinePermissions.Decision.PASS;
            denied.set(visitor.ref().getUuid().equals(c.builder()));
            return MachinePermissions.Decision.DENY;
        });
        var event = BreakGuard.observe(world, new Vector3i(note.px, note.py, note.pz),
            () -> voice.restore(world, pos(note), 7));
        rigs.forEach(r -> r.breaker().setEnergy(5240));
        test.later(4 * world.getTps(), () -> {
            claim.close();
            event.close();
            test.expect(denied.get() && "On".equals(state(lamp)) && voice.pitch(world, pos(note)) == 7
                    && visitor.ref().getUuid().equals(event.actor()), "live lamp, floor denial and last-moment pitch change observed");
            test.expect(control.read(world, pos(lever)) == 1 && press.read(world, pos(button)) > 0,
                "the lever and button still hold their signal");
            for (var r : rigs) {
                test.expect(Blocks.withoutState(type(r)) == BlockType.getAssetMap().getAsset(r.id)
                        && r.breaker().getAmount() == 5240 && r.breaker().output().isEmpty() && clean(r),
                    "blocked Dig leaves " + r.id + " and all 5,240 E intact");
            }
            side(lamp, "air");
            side(bell, "air");
            test.place(bell.px + 1, bell.py - 1, bell.pz, "air", Direction.UP);
            test.expect(voice.restore(world, pos(note), 0) && control.restore(world, pos(lever), 0)
                    && press.restore(world, pos(button), 0), "release both controls and restore pitch zero");
        });
        test.later(5 * world.getTps(), () -> {
            var clock = SignalTimer.at(world, button.px, button.py, button.pz);
            test.expect(clock != null && clock.remaining() == 0 && "Off".equals(state(button)),
                "a released Button keeps a zero countdown across further signal steps");
        });
        test.later(9 * world.getTps(), () -> {
            for (var r : rigs) {
                var drops = Containers.stacks(r.breaker().output());
                test.expect(type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0
                        && drops.equals(List.of(new ItemStack(r.id))) && clean(r),
                    "5,240 E Dig releases one isolated " + r.id + " and no loose copy, got "
                        + state(r) + " " + r.breaker().status() + " " + drops);
            }
        });
    }
}
