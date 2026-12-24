package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.transmission.DroneRelay;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.LinkTool;
import com.hytaleinfinite.circuitry.ui.DronePage;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

/** A paid mixed shipment through three pads, including the connected player's actual link reader. */
record DroneRelayTests(SelfTest test, World world, int x, int y, int z) {
    private static final int A = 3, B = 10, C = 17, TRIP = 1_124, WATER = 321;
    private static final short LAST = 14;
    private static final String IRON = "Ingredient_Bar_Iron";
    private static ItemStack parcel() { return new ItemStack(IRON, 7).withMetadata("RelayLabel", Codec.STRING, "seal"); }
    private long pos(int i) { return BlockPos.pack(x + i, y, z); }
    private DroneStation pad(int i) { return at(world, x + i, y, z); }

    private boolean build(World level, int i) {
        if (!Blocks.place(level, x + i, y, z, STATION, UP)) return false;
        for (var part : Assemblies.of(level).missing(x + i, y, z)) {
            long p = part.pos();
            if (!Blocks.place(level, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), part.part(), UP)) return false;
        }
        return true;
    }

    private boolean upgrade(World level, int i) {
        return Blocks.place(level, x + i, y - 1, z, "Circuitry_Fluid_Module", ModulePlacement.rotation(UP));
    }

    void prepare() {
        for (int i : new int[]{A, B, C}) test.expect(build(world, i), "build relay station " + i);
        test.later(4 * world.getTps() + 4, () -> {
            for (int i : new int[]{A, B, C}) test.expect(upgrade(world, i), "enable relay liquids at " + i);
            test.expect(link(world, pos(A), pos(B)) && link(world, pos(B), pos(C)) && link(world, pos(C), pos(A)),
                "the three relay pads have independent reciprocal links");
        });
    }

    private static boolean received(DroneStation pad) {
        return pad != null && !pad.carrying() && !pad.landing() && pad.contents().size() == 1
            && parcel().equals(pad.slotPort(LAST, false).extract(64, s -> true, true))
            && pad.takeTank().amount() == WATER && pad.takeTank().fluid().equals("Water");
    }

    private static DroneStation saved(DroneStation pad) {
        return DroneStation.CODEC.decode(DroneStation.CODEC.encode(pad, new ExtraInfo()), new ExtraInfo());
    }

    private void choose(PretendPlayer owner, int i, int to) {
        owner.stand(x + i + .5, y + 2, z + .5);
        var peer = DroneRelay.cycle(pad(i), null, 1);
        while (peer != null && (peer.position() != pos(to) || !peer.world().isEmpty()))
            peer = DroneRelay.cycle(pad(i), peer, 1);
        var choice = peer;
        test.expect(choice != null, "the selected peer is the expected relay destination");
        DroneRelay.apply(world, pos(i), pos(i), pad(i), choice, owner.ref().getUuid(), () -> true,
            ok -> test.expect(ok && choice != null && choice.equals(DroneRelay.active(pad(i))), "enable relay from " + i + " to " + to));
    }

    private void send() {
        var a = pad(A);
        a.direct(true);
        test.expect(a.slotPort(LAST, true).insert(parcel(), false) == 7 && a.sendTank().insert("Water", WATER, false) == WATER
            && a.insert(TRIP, false) == TRIP && pad(B).insert(2 * TRIP, false) == 2 * TRIP,
            "queue the sealed last-slot item with water and fund the two separate fares");
    }

    private void stop(boolean pause) {
        test.place(x + C, y, z + 1, pause ? "Signals_Constant" : "air", UP);
    }

    void arm(PretendPlayer owner) {
        choose(owner, B, C);
        choose(owner, C, A);
        pad(C).insert(2 * TRIP, false);
        send();
        // Freeze while the second leg is paid. The first leg is committed, the second paired.
        test.later(4 * world.getTps() + 8, () -> stop(true));
    }

    private boolean escrow() {
        var b = pad(B);
        return b != null && b.carrying() && b.status() == DroneStation.Status.PAUSED && b.getAmount() == TRIP
            && b.cargoCount() == 7 && b.fluidCargo() == WATER && b.progress() > 0 && b.progress() < 1
            && b.output().isEmpty() && b.takeTank().amount() == 0 && pad(C).contents().isEmpty()
            && !b.slotPort(LAST, true).canInsert() && !b.sendTank().canInsert();
    }

    void saving() {
        test.expect(escrow(), "hold the paid paired relay at a signal before shutdown");
        for (int i : new int[]{A, B, C}) BlockEntities.markChanged(world, x + i, y, z);
    }

    void resume() {
        if (!test.expect(escrow() && DroneRelay.active(pad(B)) != null && DroneRelay.active(pad(C)) != null,
                "restore the chosen destinations, saved holds and sealed relay without a player")) return;
        stop(false);
        test.later(5 * world.getTps(), () -> cycle("after the unattended restart"));
    }

    private void cycle(String detail) {
        test.expect(received(pad(C)) && pad(C).status() == DroneStation.Status.CYCLE && pad(C).getAmount() == 2 * TRIP
            && pad(A).contents().isEmpty() && pad(A).getAmount() == 0 && pad(B).getAmount() == TRIP
            && pad(B).contents().isEmpty() && pad(B).takeTank().amount() == 0,
            "deliver once, block the return to the original sender before charging " + detail + " · " + pad(C).status());
    }

    void run(PretendPlayer owner, Runnable done) {
        prepare();
        var other = Universe.get().getWorld("farshore");
        var remote = PeerWorld.prepare(other, x + A, y, z, () -> build(other, A));
        test.later(6 * world.getTps() + 12, () -> reader(owner, () -> {
            choose(owner, C, A);
            pad(C).insert(2 * TRIP, false);
            pad(C).filter("Ingredient_Stick");
            pad(B).direct(true);
            send();
            test.later(5 * world.getTps(), () -> blocked(owner, () -> {
                PeerWorld.await(test, other, 25 * world.getTps(), () -> {
                    if (!remote.isDone()) return null;
                    if (!remote.getNow(false)) return false;
                    if (!Assemblies.isReady(other, x + A, y, z)) return null;
                    return at(other, x + A, y, z) != null;
                }, ready -> {
                    if (test.expect(ready, "prepare the remote relay at the original coordinates"))
                        foreign(owner, other, done);
                    else done.run();
                });
            }));
        }));
    }

    private MachinePermissions.Registration deny(World level, int i, UUID operator) {
        return deny(level, i, operator, new AtomicBoolean());
    }

    private MachinePermissions.Registration deny(World level, int i, UUID operator, AtomicBoolean seen) {
        return MachinePermissions.register(c -> {
            if (level != c.world() || c.x() != x + i || c.y() != y || c.z() != z
                    || !operator.equals(c.builder()) || c.kind() != MachinePermissions.Kind.USE)
                return MachinePermissions.Decision.PASS;
            seen.set(true);
            return MachinePermissions.Decision.DENY;
        });
    }

    private void reader(PretendPlayer owner, Runnable then) {
        var b = pad(B);
        owner.stand(x + B + .5, y + 2, z + .5);
        owner.open(DronePage.open(owner.ref(), world, new Vector3i(x + B, y, z - 1)));
        test.later(4, () -> owner.click("Reader"));
        test.later(8, () -> owner.click("TrayBack"));
        test.later(12, () -> {
            test.expect(owner.text("Routes").equals(BlockPos.toString(pos(C))) && DroneRelay.active(b) == null,
                "preview the last relay by coordinates without changing delivery");
            var denied = MachinePermissions.register(c -> c.world() == world && c.x() == x + B && c.y() == y
                && c.z() == z - 1 && c.kind() == MachinePermissions.Kind.USE
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            owner.click("Relay");
            test.later(4, () -> {
                denied.close();
                test.expect(DroneRelay.active(b) == null && "Busy or restricted".equals(owner.text("ReturnHint")),
                    "a denied frame cannot use its controller to change the relay");
                var destination = deny(world, C, owner.ref().getUuid());
                owner.click("Relay");
                test.later(4, () -> {
                    destination.close();
                    test.expect(DroneRelay.active(b) == null, "a denied destination cannot be selected in the reader");
                    test.expect(link(world, pos(B), pos(C)) && link(world, pos(B), pos(C)), "replace the displayed connection");
                    owner.click("Relay");
                });
            });
        });
        test.later(24, () -> {
            test.expect(DroneRelay.active(b) == null, "the retired key cannot authorize a fresh connection");
            owner.click("TrayBack");
        });
        test.later(28, () -> owner.click("Relay"));
        test.later(32, () -> {
            var route = DroneRelay.active(b);
            test.expect(route != null && route.position() == pos(C) && route.equals(DroneRelay.active(saved(b)))
                    && route.equals(DroneRelay.active(b.clone())), "save the confirmed destination by key");
            owner.click("TrayNext");
        });
        test.later(36, () -> owner.click("Relay"));
        test.later(40, () -> {
            test.expect(DroneRelay.active(b) == null, "the explicit off choice restores collection only");
            owner.click("TrayBack");
        });
        test.later(44, () -> owner.click("Relay"));
        test.later(48, () -> {
            owner.dismiss();
            test.expect(DroneRelay.active(b) != null, "the relay survives closing the reader");
            test.later(4, then);
        });
    }

    private void blocked(PretendPlayer owner, Runnable then) {
        var b = pad(B);
        var c = pad(C);
        test.expect(received(b) && received(saved(b)) && b.getAmount() == 2 * TRIP && c.contents().isEmpty()
                && SignalReadings.read(world, x + B, y, z, SignalReadings.Kind.ITEMS).amount() > 0,
            "a rejected second leg keeps the real delivery available to readers without charging");
        c.filter("");
        c.address(2);
        test.later(5, () -> {
            test.expect(received(b) && b.getAmount() == 2 * TRIP, "mismatched channels cannot reroute a paid arrival");
            // Keep C's own outbound relay from forwarding the obstruction to A.
            c.filter(IRON);
            c.output().setItemStackForSlot((short) 2, new ItemStack("Ingredient_Stick"));
            c.address(1);
        });
        test.later(10, () -> {
            test.expect(received(b) && b.getAmount() == 2 * TRIP && b.status() == DroneStation.Status.FULL,
                "a full destination cannot divert a relay back to another peer");
            stop(true);
        });
        test.later(16, () -> {
            // Wiring samples precede the machine tick. Keep the hatch occupied until
            // the newly installed signal has reached its first actual sample.
            test.expect(SignalInputs.level(world, x + C, y, z) > 0, "settle the receiver hold before opening the hatch");
            c.output().clear();
        });
        var ordinary = b.slotPort((short) 3, true);
        test.later(21, () -> {
            test.expect(received(b) && b.getAmount() == 2 * TRIP && b.status() == DroneStation.Status.PAUSED,
                "a receiver signal holds the planned second leg");
            test.expect(ordinary.insert(new ItemStack("Ingredient_Stick"), false) == 1, "a queued manual load still fits");
            b.filter(IRON);
            stop(false);
        });
        test.later(28, () -> {
            test.expect(b.getAmount() == 2 * TRIP && b.contents().size() == 2 && b.takeTank().amount() == WATER
                    && new ItemStack("Ingredient_Stick").equals(ordinary.extract(1, s -> true, false)) && received(b),
                "filtering a normal queue never mixes either tray or lets the relay jump ahead");
            var denied = deny(world, B, owner.ref().getUuid());
            test.later(6, () -> {
                denied.close();
                test.expect(received(b) && b.getAmount() == 2 * TRIP && b.status() == DroneStation.Status.RESTRICTED,
                    "a later local denial blocks launch before withdrawing payment or cargo");
                var changed = new AtomicBoolean();
                var interrupt = MachinePermissions.register(contact -> {
                    if (contact.world() != world || contact.x() != x + C || contact.y() != y || contact.z() != z)
                        return MachinePermissions.Decision.PASS;
                    if (changed.get()) return MachinePermissions.Decision.DENY;
                    changed.set(Blocks.place(world, x + C, y, z + 1, "Signals_Constant", UP));
                    return MachinePermissions.Decision.ALLOW;
                });
                test.later(7, () -> {
                    interrupt.close();
                    test.expect(changed.get() && SignalInputs.level(world, x + C, y, z) > 0 && received(b)
                            && b.getAmount() == 2 * TRIP && !c.landing(),
                        "a receiver stop installed inside the final approval invalidates the original launch");
                    stop(false);
                });
            });
        });
        test.later(52, () -> {
            test.expect(c.landing() && saved(c).landing() && c.fluidCargo() == WATER && c.cargoCount() == 7
                    && b.contents().isEmpty() && b.getAmount() == TRIP, "only the last pad owns the second direct flight");
            test.expect(link(world, pos(B), pos(C)) && DroneRelay.active(b) == null,
                "cutting the committed link clears its rule without a refund");
            test.later(5 * world.getTps(), () -> {
                cycle("after removing the middle link");
                c.output().clear();
                c.takeTank().extract("Water", WATER, false);
                test.expect(link(world, pos(A), pos(C)) && link(world, pos(B), pos(C)) && DroneRelay.active(b) == null,
                    "reconnecting identical coordinates does not arm an old relay");
                b.direct(false);
                choose(owner, B, C);
                test.expect(pad(A).slotPort(LAST, true).insert(parcel(), false) == 7
                    && pad(A).sendTank().insert("Water", WATER, false) == WATER && pad(A).insert(TRIP, false) == TRIP,
                    "send another paid delivery for a paired second leg");
                test.later(5 * world.getTps(), () -> cancel(owner, then));
            });
        });
    }

    private void cancel(PretendPlayer owner, Runnable then) {
        var b = pad(B);
        var paid = saved(b);
        test.expect(paid.carrying() && paid.getAmount() == 0 && paid.fluidCargo() == WATER
                && paid.cargoCount() == 7 && !b.slotPort(LAST, true).canInsert() && b.output().isEmpty(),
            "a paired second leg reserves the slots and liquid across a save");
        var veto = deny(world, C, owner.ref().getUuid());
        float progress = b.progress();
        test.later(8, () -> {
            veto.close();
            test.expect(b.progress() == progress && b.status() == DroneStation.Status.RESTRICTED,
                "revoking destination permission freezes an undelivered relay");
            test.expect(link(world, pos(B), pos(C)) && received(b) && b.input().isEmpty()
                    && b.getAmount() == 0 && pad(C).contents().isEmpty(),
                "cutting an uncommitted route returns the exact mixed freight to Take without a second charge");
            test.later(8, then);
        });
    }

    private void foreign(PretendPlayer owner, World remote, Runnable done) {
        var b = pad(B);
        UUID actor = owner.ref().getUuid();
        owner.stand(x + B + .5, y + 2, z + .5);
        test.expect(LinkTool.use(world, actor, pos(B), false) == LinkTool.Result.SELECTED, "select the relay for another world");
        var connected = CompletableFuture.supplyAsync(() -> upgrade(remote, A)
            && LinkTool.use(remote, actor, pos(A), false) == LinkTool.Result.LINKED, remote);
        test.when(() -> connected.isDone() && b.routes() == 2, 10 * world.getTps(), () -> {
            var choice = DroneRelay.cycle(b, null, -1);
            if (!test.expect(connected.getNow(false) && b.routes() == 2 && choice != null
                    && choice.world().equals(remote.getName()),
                    "link to the original coordinates in a different world")) {
                done.run();
                return;
            }
            var current = new AtomicBoolean(true);
            DroneRelay.apply(world, pos(B), pos(B), b, choice, actor, current::get, granted -> {
                test.expect(!granted && DroneRelay.active(b) == null && received(b),
                    "closing the page during cross-world approval invalidates the pending edit");
                DroneRelay.apply(world, pos(B), pos(B), b, choice, actor, () -> true, ok -> {
                    test.expect(ok && choice.equals(DroneRelay.active(b)), "confirm the remote relay through both worlds");
                    var denied = new AtomicBoolean();
                    var veto = deny(remote, A, actor, denied);
                    b.direct(true);
                    b.insert(TRIP, false);
                    test.later(3 * world.getTps(), () -> test.when(denied::get, 10 * world.getTps(), () -> {
                        test.expect(denied.get() && received(b) && b.getAmount() == TRIP,
                            "a remote claim blocks even a funded relay");
                        var retired = new AtomicReference<DroneStation>();
                        var replaced = new AtomicBoolean();
                        var swap = MachinePermissions.register(c -> {
                            if (c.world() == remote && c.x() == x + A && c.y() == y && c.z() == z && actor.equals(c.builder())) {
                                var pad = at(remote, x + A, y, z);
                                // A stowed pad starts the tick awaiting its peer. Replace it while
                                // accepting the offer, before it is marked idle or landing.
                                if (pad != null && pad.stowed() && pad.status() == DroneStation.Status.UNLOADED
                                        && retired.compareAndSet(null, pad)) {
                                    replaced.set(CabinGlueTests.reload(remote, pos(A),
                                        ChunkStore.REGISTRY.getData().getComponentType(DroneStation.ID), null));
                                }
                            }
                            return MachinePermissions.Decision.PASS;
                        });
                        veto.close();
                        PeerWorld.await(test, remote, 15 * world.getTps(), () -> {
                            var old = retired.get();
                            if (old != null && (!old.contents().isEmpty() || old.landing()
                                    || old.fluidCargo() != 0)) return false;
                            var live = at(remote, x + A, y, z);
                            if (live == null || live.landing() || live.output().isEmpty()) return null;
                            return replaced.get() && old != null && live != old && received(live);
                        }, accepted -> {
                            swap.close();
                            test.expect(accepted && b.getAmount() == 0 && b.contents().isEmpty()
                                    && b.takeTank().amount() == 0 && pad(A).contents().isEmpty(),
                                "only a live receiver may acknowledge the remote relay · replaced " + replaced.get()
                                    + " · sender " + b.status() + " · remaining " + b.getAmount());
                            unpair(remote, actor, done);
                        });
                    }));
                });
            });
            current.set(false);
        });
    }

    private void unpair(World remote, UUID actor, Runnable done) {
        // The previous delivery still occupies the destination. Revoke the route as that
        // pad publishes its next claim response, before another offer can be made.
        var b = pad(B);
        var tried = new AtomicBoolean();
        var cleared = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() == remote && c.x() == x + A && c.y() == y && c.z() == z && actor.equals(c.builder())
                    && tried.compareAndSet(false, true)) {
                cleared.set(LinkTool.use(remote, actor, pos(A), true) == LinkTool.Result.CLEARED);
            }
            return MachinePermissions.Decision.PASS;
        });
        b.output().setItemStackForSlot(LAST, parcel(), false);
        b.insert(TRIP, false);
        test.when(() -> cleared.get() && b.routes() == 1, 10 * world.getTps(), () -> {
            policy.close();
            test.expect(cleared.get() && DroneRelay.active(b) == null && b.routes() == 1 && b.getAmount() == TRIP
                    && parcel().equals(b.output().getItemStack(LAST)),
                "an unpair during a remote claim response retires both links and keeps the unpaid load");
            done.run();
        });
    }
}
