package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.circuitry.reactor.FissionPlants;
import com.hytaleinfinite.circuitry.reactor.FissionReactor;
import com.hytaleinfinite.circuitry.ui.FissionPage;
import com.hytaleinfinite.selftest.StorageScreenTests.Visit;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

record ReactorControlTests(SelfTest test, World world, int x, int y, int z, PretendPlayer player, Visit visit,
                           ReactorIgnitionTests ignition) {
    void panel(FissionReactor plant, Runnable next) {
        test.expect(plant.failure() == 0 && !plant.extended() && player.text("RangeText").equals("Extend blast"),
            "the operator has a cool standard plant · " + plant.status() + " · " + player.text("RangeText"));
        player.click("Range");
        test.later(5, () -> {
            test.expect(!plant.extended() && player.text("Advice").contains("194") && player.text("Advice").contains("Fire")
                    && player.text("Advice").contains("Ignites"),
                "the first controller click only previews maximum reach and ignition risk · " + player.text("Advice")
                    + " · " + plant.status() + " · " + player.text("RangeText"));
            player.click("Range");
        });
        test.later(10, () -> {
            var loaded = FissionReactor.CODEC.decode(FissionReactor.CODEC.encode(plant, new ExtraInfo()), new ExtraInfo());
            test.expect(plant.extended() && plant.safety() && loaded.extended() && plant.clone().extended(),
                "a second acknowledged click saves the setting without disabling Safe trip");
            player.click("Range");
        });
        test.later(15, () -> {
            test.expect(!plant.extended() && plant.safety(), "the operator restores ordinary reactor reach in one click");
            test.when(() -> !plant.assembling(), 5 * world.getTps(), () -> {
                var screen = InstrumentSnapshot.read(FissionPage.open(InstrumentSnapshot.viewer(),
                    world, new Vector3i(x+1, y+1, z)));
                test.expect(screen.controls().contains("#Run") && screen.controls().contains("#Safety")
                        && !screen.controls().contains("#Replay") && !screen.labels().containsKey("#ReplayText"),
                    "the controller offers operating controls only");
                // An old client may still send the removed preview action.
                player.click("Replay");
                test.later(4, () -> {
                    test.expect(player.hasPage() && !plant.assembling() && plant.enabled() && plant.safety()
                            && !plant.extended(), "a stale preview click cannot animate or close the controller");
                    player.click(BlockScreen.CLOSE);
                    test.later(4, next);
                });
            });
        });
    }

    void device() {
        if (!test.expect(visit.open(world, FissionPage.ID, new Vector3i(x, y, z)), "open an inert Nova Charge")) {
            visit.finish();
            return;
        }
        var charge = FissionPlants.charge(world, x, y, z);
        player.forgetMessages();
        test.later(4, () -> player.click("Range"));
        test.later(9, () -> {
            test.expect(!charge.extended() && charge.fuse() == 0 && player.text("Status").contains("194")
                && player.text("Status").contains("Fire") && player.text("Status").contains("Ignites"),
                "the Nova switch previews reach and fire before confirmation");
            var denied = MachinePermissions.register(c -> c.world() == world && c.kind() == MachinePermissions.Kind.BREAK
                    && c.x() == x && c.y() == y && c.z() == z && player.ref().getUuid().equals(c.builder())
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            player.click("Range");
            test.later(4, () -> {
                denied.close();
                test.expect(!charge.extended() && charge.fuse() == 0, "claim revocation cancels a pending range confirmation");
            });
        });
        test.later(17, () -> player.click("Switch"));
        test.later(22, () -> {
            test.expect(!charge.extended() && charge.fuse() == 0 && player.text("SwitchText").equals("Confirm blast"),
                "the manual fuse needs its own confirmation");
            player.click("Range");
        });
        test.later(27, () -> player.click("Range"));
        test.later(32, () -> {
            test.expect(charge.extended() && charge.fuse() == 0 && player.text("SwitchText").equals("Arm"),
                "extending the range cancels an old arm request and never starts the fuse");
            player.click("Switch");
        });
        test.later(37, () -> player.click("Switch"));
        test.later(44, () -> {
            test.expect(charge.fuse() > 0 && charge.fuse() < 100 && player.messages().stream().anyMatch(message ->
                    message.contains("Nova Charge") && message.contains("194") && message.contains("ignite") && message.contains("fires")),
                "arming emits a proximity warning with the chosen reach and chain risk");
            player.click(BlockScreen.CLOSE);
            test.place(x, y, z, "air", UP);
            test.later(4, () -> ignition.run(player, visit::finish));
        });
    }
}
