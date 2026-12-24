package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachine;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.arcane.ArcanePage;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.arcane.SoulMachines;
import com.hytaleinfinite.circuitry.arcane.SoulPage;
import com.hytaleinfinite.circuitry.storage.CarryCase;
import com.hytaleinfinite.circuitry.ui.StoragePage;
import java.util.UUID;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Initial claims, authorized guests, mutable controls and inventory events through real player screens. */
final class PhysicalPageTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    PhysicalPageTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    void schedule() {
        test.step(4, () -> {
            test.place(x, y, z, SoulMachine.CRUCIBLE, UP);
            test.place(x + 3, y, z, ArcaneMachines.ARCHIVE, UP);
            test.place(x + 6, y, z, CarryCase.ITEM, UP);
        });
        test.step(13, () -> {
            for (var part : Assemblies.of(world).missing(x + 3, y, z)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
            }
        });
    }

    private MachinePermissions.Registration deny(PretendPlayer player) {
        var id = player.ref().getUuid();
        return MachinePermissions.register(c -> c.world() == world && id.equals(c.builder())
            && c.kind() == MachinePermissions.Kind.USE && c.z() == z && c.y() == y
            && (c.x() == x || c.x() == x + 3 || c.x() == x + 6)
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
    }

    void visit(PretendPlayer player, Runnable done) {
        player.stand(x + 1.5, y + 1, z + 1.5);
        var crucible = SoulMachines.at(world, x, y, z);
        var archive = ArcaneMachines.at(world, x + 3, y, z);
        if (!test.expect(crucible != null && !crucible.owned() && archive != null && !archive.owned()
                && Assemblies.isReady(world, x + 3, y, z), "two fresh unclaimed devices for the page tests")) {
            done.run();
            return;
        }
        var at = new Vector3i(x, y, z);
        try (var denied = deny(player)) {
            test.expect(SoulPage.open(player.ref(), world, at) == null && !crucible.owned(),
                "denied first contact cannot assign a Soul Crucible keeper");
            test.expect(ArcanePage.open(player.ref(), world, new Vector3i(x + 3, y, z), ArcaneMachine.Kind.VAULT) == null
                    && !archive.owned(), "denied first contact cannot assign an Archive keeper");
        }
        var page = SoulPage.open(player.ref(), world, at);
        if (!test.expect(page != null && crucible.owner(player.ref().getUuid()),
                "permitted first contact still claims the crucible")) {
            done.run();
            return;
        }
        boolean previous = crucible.pipes();
        player.open(page);
        test.later(5, () -> player.click("Pipes"));
        test.later(10, () -> {
            test.expect(player.hasPage() && previous != crucible.pipes(), "the authorized keeper can switch soul pipes");
            var denied = deny(player);
            player.click("Pipes");
            test.later(6, () -> {
                denied.close();
                test.expect(!player.hasPage() && previous != crucible.pipes(),
                    "a revoked keeper cannot switch pipes through an open crucible");
                player.dismiss();
                test.later(3, () -> guest(player, archive, done));
            });
        });
    }

    private void guest(PretendPlayer player, ArcaneMachine archive, Runnable done) {
        UUID owner = UUID.randomUUID();
        var at = new Vector3i(x + 3, y, z);
        if (!test.expect(archive.claim(owner) && !archive.accessible(player.ref().getUuid())
                && archive.toggleShare(owner) && archive.accessible(player.ref().getUuid()),
                "only the Archive keeper can grant guest access")) {
            storage(player, done);
            return;
        }
        var page = ArcanePage.open(player.ref(), world, at, ArcaneMachine.Kind.VAULT);
        if (!test.expect(page != null, "a permitted guest can open a shared Archive")) {
            storage(player, done);
            return;
        }
        player.open(page);
        test.later(5, () -> player.click("Share"));
        test.later(10, () -> {
            test.expect(player.hasPage() && archive.shared(), "a guest cannot revoke the keeper's sharing choice");
            var denied = deny(player);
            player.click("OpenHistory");
            test.later(7, () -> {
                denied.close();
                test.expect(!player.hasPage() && archive.shared(), "a revoked guest cannot switch to Archive history");
                player.dismiss();
                test.later(3, () -> storage(player, done));
            });
        });
    }

    private void storage(PretendPlayer player, Runnable done) {
        var at = new Vector3i(x + 6, y, z);
        player.stand(at.x + .5, y + 1, z + 1.5);
        var box = CarryCase.at(world, at.x, y, z);
        var page = StoragePage.open(player.ref(), world, at);
        if (!test.expect(box != null && page != null, "a fresh Carry Case presents storage")) {
            done.run();
            return;
        }
        var load = new ItemStack("Circuitry_Biomass", 2);
        box.items().setItemStackForSlot((short) 0, load);
        player.open(page);
        test.later(5, () -> {
            var denied = deny(player);
            player.click("Tray1", 0, false);
            test.later(6, () -> {
                denied.close();
                test.expect(!player.hasPage() && load.equals(box.items().getItemStack((short) 0)),
                    "a revoked storage click cannot withdraw from the old page");
                player.dismiss();
                test.later(3, () -> {
                    player.open(StoragePage.open(player.ref(), world, at));
                    test.later(5, () -> player.click("Tray1", 0, false));
                    test.later(11, () -> {
                        test.expect(box.items().isEmpty(), "renewed permission lets the player withdraw normally");
                        player.dismiss();
                        test.later(3, done);
                    });
                });
            });
        });
    }
}
