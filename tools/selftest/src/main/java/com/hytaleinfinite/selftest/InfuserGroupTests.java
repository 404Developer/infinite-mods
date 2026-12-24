package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.arcane.SoulMachines;
import com.hytaleinfinite.circuitry.arcane.SoulPage;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Two live Crucibles for Edge I, three for Edge II. Resume a paid partial rank without the operator. */
record InfuserGroupTests(SelfTest test, World world, int x, int y, int z) {
    private static final UUID OTHER = new UUID(110, 204);
    private static final ItemStack SWORD = new ItemStack("Weapon_Sword_Iron");

    private SoulMachine device(int offset) { return SoulMachines.at(world, x + offset, y, z); }
    private int count(int offset) { return device(offset).souls(); }
    private boolean grouped(SoulMachine station) {
        var doc = SoulMachine.CODEC.encode(station, new ExtraInfo()).asDocument();
        return doc.isBoolean("Group") && doc.getBoolean("Group").getValue();
    }

    void run(PretendPlayer player, Runnable done) {
        test.place(x, y, z, SoulMachine.INFUSER, Direction.UP);
        test.place(x, y - 1, z - 3, "Rock_Stone", Direction.UP);
        for (int offset : List.of(-1, 15, 16)) test.place(x + offset, y, z, SoulMachine.CRUCIBLE, Direction.UP);
        test.later(5, () -> open(player, done));
    }

    private void fill(int offset, UUID owner, int amount) {
        var source = device(offset);
        var pos = new Vector3d(x + offset + .5, y + .5, z + .5);
        source.claim(owner);
        for (int i = 0; i < amount; i++) SoulMachines.collect(world, pos);
        test.expect(source.owner(owner) && source.souls() == amount, "charge grouped donor " + offset + " with " + amount);
    }

    private void open(PretendPlayer player, Runnable done) {
        var user = player.ref().getUuid();
        player.stand(x + .5, y, z - 2.5);
        var page = SoulPage.open(player.ref(), world, new Vector3i(x, y, z));
        var station = device(0);
        if (!test.expect(page != null && station != null && station.owner(user), "claim an Infuser for group control")) {
            done.run();
            return;
        }
        fill(-1, user, 2);
        fill(15, OTHER, 14);
        fill(16, user, 30);
        station.input().setItemStackForSlot((short) 0, SWORD);
        station.setEnergy(1024);
        test.expect(station.cost() == 6 && !grouped(station) && !station.command(OTHER, "Group")
                && !device(-1).command(user, "Group"), "a fresh Infuser uses Nearest and only its owner can set Group");
        player.open(page);
        test.later(5, () -> {
            test.expect("Nearest".equals(player.text("Choice2Text")) && "Group".equals(player.text("Choice3Text")),
                "Infuser offers both soul sourcing controls");
            player.click("Choice3");
            test.later(5, () -> {
                var encoded = SoulMachine.CODEC.encode(station, new ExtraInfo()).asDocument();
                encoded.remove("Group");
                var old = SoulMachine.CODEC.decode(encoded, new ExtraInfo());
                test.expect(grouped(station) && grouped(station.clone()) && !grouped(old),
                    "Group persists on a copied machine and older saves keep Nearest");
                player.click("Start");
                test.later(world.getTps(), () -> gate(player, done));
            });
        });
    }

    private boolean intact() {
        var station = device(0);
        return station.running() && station.progress() == 0 && station.output().isEmpty() && station.getAmount() == 1024
            && count(-1) == 2 && count(15) == 14 && count(16) == 30;
    }

    private void gate(PretendPlayer player, Runnable done) {
        var user = player.ref().getUuid();
        var station = device(0);
        test.expect(intact() && !station.command(user, "Nearest") && "Group 1/2".equals(player.text("In")),
            "a private neighbor and a donor sixteen blocks away do not meet the rank one minimum");
        if (player.hasPage()) player.dismiss();
        var seen = new AtomicBoolean();
        var revoke = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !user.equals(c.builder()) || !SoulMachine.INFUSER.equals(c.action())
                    || c.kind() != MachinePermissions.Kind.USE || c.x() != x + 15 || c.y() != y || c.z() != z)
                return MachinePermissions.Decision.PASS;
            seen.set(true);
            if (!revoke.get()) return MachinePermissions.Decision.DENY;
            if (device(15).pipes()) device(15).command(OTHER, "Pipes");
            return MachinePermissions.Decision.PASS;
        });
        device(15).command(OTHER, "Pipes");
        test.later(world.getTps(), () -> {
            test.expect(seen.get() && intact(), "a denied edge donor cancels the group without charging either end");
            revoke.set(true);
            test.later(world.getTps(), () -> {
                policy.close();
                test.expect(!device(15).pipes() && intact(), "closing a donor from the permission callback invalidates the quote");
                if (!device(15).pipes()) device(15).command(OTHER, "Pipes");
                replaceOrder(user, done);
            });
        });
    }

    private void replaceOrder(UUID user, Runnable done) {
        var station = device(0);
        var changed = new AtomicBoolean();
        var replacing = MachinePermissions.register(c -> {
            if (c.world() == world && c.x() == x + 15 && c.y() == y && c.z() == z
                    && user.equals(c.builder()) && SoulMachine.INFUSER.equals(c.action())) {
                changed.set(station.command(user, "Stop") && station.command(user, "Start"));
            }
            return MachinePermissions.Decision.PASS;
        });
        test.later(world.getTps(), () -> {
            replacing.close();
            test.expect(changed.get() && intact(), "a restarted Infuser cannot inherit the former order's draw");
            test.later(world.getTps(), () -> {
                test.expect(station.progress() == 2 && station.getAmount() == 0 && station.output().isEmpty()
                        && count(-1) == 2 && count(15) == 12 && count(16) == 30,
                    "two paid group steps use the fullest eligible crucible and leave the weaker one charged");
                done.run();
            });
        });
    }

    void resume(UUID owner) {
        var station = device(0);
        if (!test.expect(station != null && station.owner(owner) && station.running() && grouped(station)
                && station.progress() == 2 && station.getAmount() == 0 && count(-1) == 2 && count(15) == 12
                && device(15).pipes() && world.getPlayerRefs().isEmpty(), "resume two paid steps with a shared group offline")) return;
        station.setEnergy(2048);
        BlockEntities.markChanged(world, x, y, z);
        test.later(2 * world.getTps(), () -> {
            var sword = station.output().getItemStack((short) 0);
            if (!test.expect(!ItemStack.isEmpty(sword) && Glyph.EDGE.level(sword) == 1 && !station.running()
                    && station.getAmount() == 0 && count(-1) == 2 && count(15) == 8 && count(16) == 30,
                    "finish Edge I for six souls and 3,072 E across the two processes")) return;
            station.output().clear();
            station.input().setItemStackForSlot((short) 0, sword);
            station.setEnergy(512);
            station.command(owner, "Start");
            test.later(world.getTps(), () -> {
                test.expect(station.progress() == 0 && station.getAmount() == 512 && count(-1) == 2 && count(15) == 8,
                    "two donors cannot fund Edge II in Group mode");
                station.command(owner, "Stop");
                test.expect(station.command(owner, "Nearest") && station.command(owner, "Start"),
                    "switch the idle Infuser back to Nearest");
                test.later(world.getTps(), () -> test.expect(station.progress() == 1 && station.getAmount() == 0
                        && count(-1) == 1 && count(15) == 8 && count(16) == 30,
                    "Nearest still uses a single charged crucible at the original price"));
            });
        });
    }
}
