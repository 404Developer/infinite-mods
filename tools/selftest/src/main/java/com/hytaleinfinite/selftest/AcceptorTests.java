package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.duct.IndustrialDucts;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import java.util.List;

import static com.hytaleinfinite.api.interaction.MachinePermissions.Decision.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** An Acceptor exposes the actual charge buffer, including extraction on machines which support it. */
record AcceptorTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SOCKET = "Circuitry_Acceptor_Module";

    int schedule() {
        int start = 8 * world.getTps() + 26;
        cable(x + 4, z + 25, false, false);
        cable(x + 13, z + 25, false, true);
        cable(x + 22, z + 25, true, false);
        int i = 0;
        for (String machine : List.of("Lava_Generator", "Bio_Generator", "Large_Generator",
                "High_Capacity_Battery", "Large_Battery", "Pulverizer")) {
            var rig = new Rig(machine, x + 4 + 9 * (i % 3), z + 5 + 11 * (i / 3));
            test.step(2, rig::build);
            test.step(10, rig::assemble);
            test.step(start, rig::mount);
            test.step(start + 9, rig::charge);
            test.step(start + 12, rig::discharge);
            test.step(start + 15, rig::deny);
            test.step(start + 22, rig::replace);
            if ("Large_Battery".equals(machine)) {
                test.step(start + 26, rig::extend);
                test.step(start + 34, rig::extended);
                test.step(start + 38, rig::finish);
            } else {
                test.step(start + 26, rig::finish);
            }
            i++;
        }
        transfer(start, x + 26, z + 10, false, false);
        transfer(start, x + 26, z + 20, true, false);
        transfer(start, x + 26, z + 15, true, true);
        return start + 39;
    }

    /** A live Acceptor asks for permission at discovery, preview and actual receipt. */
    private void transfer(int start, int a, int b, boolean cable, boolean shared) {
        int sy = y - (cable ? 3 : 2);
        test.step(2, () -> {
            test.place(a, y, b, "Circuitry_High_Capacity_Battery", UP);
            test.place(a, sy, b, "Circuitry_Battery", UP);
            if (cable) test.place(a, y - 2, b, "Circuitry_Cable", UP);
        });
        // Mount after CableTests measures the first twelve walks at steps 11–14.
        // Changing this outlet and adding the plug each invalidate the adjacent cable.
        test.step(18, () -> {
            test.expect(Blocks.place(world, a, y - 1, b, SOCKET, ModulePlacement.rotation(UP))
                    && BlockSides.setEnergy(world, a, sy, b, UP, shared ? SideMode.BOTH : SideMode.EXPORT),
                "aim a battery outlet at the receiving Acceptor");
        });
        for (int i = 1; i <= 6; i++) {
            int phase = i;
            test.step(start + i * 5, () -> {
                var sender = Batteries.at(world, a, sy, b);
                var receiver = Batteries.at(world, a, y, b);
                sender.setEnergy(571);
                receiver.setEnergy(0);
                int[] checks = {0};
                long[] pulled = {0};
                var claim = MachinePermissions.register(c -> {
                    if (c.world() == world && c.x() == a && c.y() == y && c.z() == b
                            && c.kind() == MachinePermissions.Kind.USE) {
                        checks[0]++;
                        if (phase <= 4 && checks[0] == phase) pulled[0] = sender.extract(571, false);
                        if (phase == 6 && checks[0] == (cable ? 4 : 3))
                            BlockSides.setEnergy(world, a, sy, b, UP, SideMode.OFF);
                    }
                    return PASS;
                });
                test.later(3, () -> {
                    claim.close();
                    String path = shared ? "a shared" : cable ? "a cable" : "a direct";
                    if (phase == 6) {
                        test.expect(BlockSides.energy(world, a, sy, b, UP) == SideMode.OFF
                                && sender.getAmount() == 571 && receiver.getAmount() == 0,
                            path + " battery respects a closed side at final Acceptor approval, got "
                                + sender.getAmount() + "/" + receiver.getAmount() + ", checks " + checks[0]);
                        return;
                    }
                    boolean pull = phase <= (cable ? 4 : 3);
                    test.expect(receiver.getAmount() == (pull ? 0 : 571) && pulled[0] == (pull ? 571 : 0)
                            && sender.getAmount() == 0,
                        path + " battery transfer spends its offer once at Acceptor check " + phase
                        + " pulled " + pulled[0] + ", delivered " + receiver.getAmount() + ", remaining "
                        + sender.getAmount() + ", checks " + checks[0]);
                });
            });
        }
        test.step(start + 36, () -> {
            test.place(a, y, b, "air", UP);
            test.place(a, y - 1, b, "air", UP);
            test.place(a, sy, b, "air", UP);
            if (cable) test.place(a, y - 2, b, "air", UP);
        });
    }

    /** Exercise cached cable routing, including a waiting plug becoming live on the same block. */
    private void cable(int a, int b, boolean waiting, boolean prewired) {
        String cable = "Circuitry_Ultimate_Cable";
        String label = (waiting ? "Waiting socket" : prewired ? "Cable first" : "Socket first") + " · ";
        int total = waiting ? 5_206 : 5_193;
        test.step(3, () -> {
            test.place(a, y, b, "Circuitry_High_Capacity_Battery", UP);
            if (prewired) test.place(a + 2, y, b, cable, UP);
        });
        test.step(16, () -> {
            if (waiting) {
                test.expect(Blocks.place(world, a, y - 1, b, SOCKET, ModulePlacement.rotation(UP))
                    && Blocks.place(world, a, y + 1, b, SOCKET, ModulePlacement.rotation(DOWN)),
                    "occupy both portable battery sockets");
            }
            test.expect(ModulePlacement.support(world, a + 1, y, b, SOCKET, WEST) == WEST
                    && Blocks.place(world, a + 1, y, b, SOCKET, ModulePlacement.rotation(WEST)),
                label + "mounts on the east face");
        });
        if (!prewired) test.step(21, () -> test.place(a + 2, y, b, cable, UP));
        test.step(30, () -> {
            var bank = host(a, b);
            var line = EnergyLookup.find(world, a + 2, y, b, EAST);
            var socket = EnergyLookup.find(world, a + 1, y, b, EAST);
            test.expect(bank != null && line != null && (socket == null) == waiting
                    && line.insert(173, true) == 173 && bank.getAmount() == 0 && line.getAmount() == 0
                    && line.insert(173, false) == 173 && bank.getAmount() == (waiting ? 0 : 173)
                    && line.getAmount() == (waiting ? 173 : 0),
                label + "routes to a live Acceptor or holds the same charge in the cable");
        });
        if (waiting) test.step(38, () -> test.place(a, y - 1, b, "air", UP));
        test.step(54, () -> {
            var bank = host(a, b);
            var line = EnergyLookup.find(world, a + 2, y, b, EAST);
            var socket = EnergyLookup.find(world, a + 1, y, b, EAST);
            var net = EnergyNetworks.of(world).network(a + 2, y, b);
            test.expect(socket != null && socket.insert(1, true) == 1 && net.joined() == 1
                    && bank.getAmount() == 173 && line.getAmount() == 0,
                label + "resumes without rewiring, joined " + net.joined() + " bank " + bank.getAmount()
                    + " line " + line.getAmount());
            try (var claim = MachinePermissions.register(c -> c.world() == world && SOCKET.equals(c.action())
                    && c.x() == a && c.y() == y && c.z() == b ? DENY : PASS)) {
                test.expect(line.insert(19, false) == 19 && bank.getAmount() == 173 && line.getAmount() == 19,
                    label + "a denied plug leaves the second deposit on the wire");
            }
        });
        test.step(62, () -> {
            var bank = host(a, b);
            var line = EnergyLookup.find(world, a + 2, y, b, EAST);
            var socket = EnergyLookup.find(world, a + 1, y, b, EAST);
            test.expect(bank.getAmount() == 192 && line.getAmount() == 0
                    && socket != null && socket.insert(4_901, false) == 4_901
                    && line.insert(100, false) == 100 && line.getAmount() == 1 && bank.getAmount() == 5_192
                    && socket.extract(1, false) == 0 && EnergyLookup.connects(world, a + 1, y, b, EAST),
                label + "paid transfers share one tick allowance without disconnecting the cable");
        });
        test.step(71, () -> {
            test.expect(host(a, b).getAmount() == 5_193 && host(a + 2, b).getAmount() == 0,
                label + "last unit reaches the host exactly once");
            if (waiting) {
                var old = EnergyLookup.find(world, a + 1, y, b, EAST);
                test.expect(Blocks.place(world, a, y - 1, b, SOCKET, ModulePlacement.rotation(UP)),
                    "reoccupy a higher-priority socket");
                test.later(8, () -> {
                    var net = EnergyNetworks.of(world).network(a + 2, y, b);
                    test.expect(old != null && !old.canInsert() && !old.canExtract() && old.getAmount() == 0
                            && old.insert(1, false) == 0 && old.extract(1, false) == 0 && net.joined() == 0
                            && host(a + 2, b).insert(13, false) == 13 && host(a + 2, b).getAmount() == 13
                            && host(a, b).getAmount() == 5_193,
                        "losing the rack slot closes the cached plug and disconnects the cable");
                    test.place(a, y - 1, b, "air", UP);
                });
            }
        });
        test.step(89, () -> {
            test.expect(host(a, b).getAmount() == total && host(a + 2, b).getAmount() == 0,
                label + "restores delivery after a rack change");
            test.place(a + 3, y, b, "Circuitry_Pulverizer", UP);
        });
        test.step(100, () -> {
            test.expect(host(a, b).getAmount() == total && host(a + 3, b).getAmount() == 0,
                label + "a passive cable never pumps the Acceptor back out");
            test.place(a + 2, y, b, IndustrialDucts.FAN, EAST);
            test.place(a + 3, y, b, IndustrialDucts.SECTION, WEST);
            test.place(a + 4, y, b, IndustrialDucts.COVER, EAST);
            test.place(a + 5, y, b, "Circuitry_Battery", UP);
        });
        test.step(109, () -> {
            long fan = BlockPos.pack(a + 2, y, b);
            test.expect("FLUID".equals(IndustrialDucts.adjust(world, fan, UP, true, false))
                    && "POWER".equals(IndustrialDucts.adjust(world, fan, UP, true, false))
                    && "ALWAYS".equals(IndustrialDucts.adjust(world, fan, UP, false, false)),
                label + "requests power with a duct fan");
        });
        test.step(109 + 2 * world.getTps(), () -> {
            test.expect(host(a, b).getAmount() == 0 && host(a + 5, b).getAmount() == total,
                label + "an active duct delivers a whole pulse and a partial pulse with no loss");
            for (int dx = 5; dx >= 1; dx--) test.place(a + dx, y, b, "air", UP);
            if (waiting) test.place(a, y + 1, b, "air", UP);
            test.place(a, y, b, "air", UP);
        });
    }

    private EnergyStorage host(int a, int b) {
        return EnergyLookup.find(world, a, y, b, null);
    }

    private final class Rig {
        final String machine;
        final int a, b;
        long capacity;
        EnergyStorage socket;

        Rig(String machine, int a, int b) {
            this.machine = machine;
            this.a = a;
            this.b = b;
        }

        void build() {
            test.place(a, y - 1, b, "air", UP);
            test.place(a, y, b, "Circuitry_" + machine, UP);
        }

        void assemble() {
            for (var part : Assemblies.of(world).missing(a, y, b)) {
                long p = part.pos();
                test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), part.part(), UP);
            }
        }

        EnergyStorage host() { return EnergyLookup.find(world, a, y, b, null); }

        void mount() {
            if (!test.expect(host() != null, machine + " has a complete charge buffer")) return;
            capacity = host().getCapacity();
            test.expect(ModulePlacement.support(world, a, y - 1, b, SOCKET, UP) == UP
                    && Blocks.place(world, a, y - 1, b, SOCKET, ModulePlacement.rotation(UP)),
                machine + " mounts an Acceptor directly underneath");
        }

        void charge() {
            socket = EnergyLookup.find(world, a, y - 1, b, DOWN);
            test.expect(socket != null && socket.canInsert() && host().getCapacity() == capacity + 500_000
                    && EnergyLookup.find(world, a, y - 1, b, EAST) == null
                    && socket.insert(8000, true) == 5000 && host().getAmount() == 0
                    && socket.insert(8000, false) == 5000 && socket.insert(1, false) == 0
                    && host().getAmount() == 5000,
                machine + " gains 500,000 E of capacity and one 5,000 E outward socket budget");
        }

        void discharge() {
            if ("Pulverizer".equals(machine)) {
                test.expect(socket != null && !socket.canExtract() && socket.extract(5000, false) == 0
                    && host().getAmount() == 5000, "a processor remains a sink through an Acceptor");
                return;
            }
            test.expect(socket != null && socket.canExtract() && socket.extract(8000, true) == 5000
                    && host().getAmount() == 5000 && socket.extract(2200, false) == 2200
                    && socket.insert(2200, false) == 2200 && socket.extract(4000, false) == 600
                    && host().getAmount() == 4400 && socket.extract(1, false) == 0,
                machine + " can draw back stored charge and shares the transfer cap in either direction");
        }

        void deny() {
            long before = host().getAmount();
            var claim = MachinePermissions.register(c -> c.x() == a && c.z() == b && c.y() == y
                && c.kind() == MachinePermissions.Kind.USE ? DENY : PASS);
            try {
                var fresh = EnergyLookup.find(world, a, y - 1, b, DOWN);
                test.expect(socket != null && socket.insert(45, false) == 0 && socket.extract(45, false) == 0
                    && (fresh == null || fresh.insert(45, false) == 0 && fresh.extract(45, false) == 0)
                    && host().getAmount() == before, machine + " both Acceptor directions honor a changed claim");
            } finally {
                claim.close();
            }
        }

        void replace() {
            var claim = MachinePermissions.register(c -> {
                if (c.x() == a && c.y() == y && c.z() == b) test.place(a, y - 1, b, "air", UP);
                return PASS;
            });
            long before = host().getAmount();
            try {
                test.expect(socket != null && socket.insert(20, false) == 0 && host().getAmount() == before
                        && EnergyLookup.find(world, a, y - 1, b, DOWN) == null,
                    machine + " losing a socket during approval cannot spend a cached offer");
            } finally {
                claim.close();
                test.place(a, y - 1, b, "air", UP);
            }
        }

        void extend() {
            test.expect(Blocks.place(world, a, y - 1, b, "Circuitry_Bank_Module", ModulePlacement.rotation(UP))
                    && Blocks.place(world, a - 1, y - 1, b, SOCKET, ModulePlacement.rotation(EAST)),
                "a Bank Extender turns the battery connection out to the west");
        }

        void extended() {
            long before = host().getAmount();
            var port = EnergyLookup.find(world, a - 1, y - 1, b, WEST);
            if (test.expect(port != null && port.insert(1, true) == 1 && port.extract(1, true) == 1,
                    "the extended Acceptor can trade power both ways")) {
                for (boolean bank : List.of(true, false)) {
                    try (var ignored = MachinePermissions.register(c -> c.world() == world && SOCKET.equals(c.action())
                            && c.x() == a && c.y() == (bank ? y - 1 : y) && c.z() == b
                            && c.direction() == (bank ? EAST : UP) ? DENY : PASS)) {
                        test.expect(!port.canInsert() && !port.canExtract() && port.getAmount() == 0
                                && port.getCapacity() == 0 && port.insert(10, false) == 0 && port.extract(10, false) == 0
                                && host().getAmount() == before,
                            "an Acceptor respects the incoming direction at the " + (bank ? "Bank Extender" : "battery"));
                    }
                }
            }
            test.place(a - 1, y - 1, b, "air", UP);
            test.place(a, y - 1, b, "air", UP);
        }

        void finish() {
            test.expect(host().getCapacity() == capacity && (socket == null || socket.extract(1, false) == 0
                && socket.insert(1, false) == 0), machine + " unmapped socket leaves no live transfer path");
            var parts = Assemblies.parts(world, BlockPos.pack(a, y, b));
            test.place(a, y, b, "air", UP);
            for (long p : parts) test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), "air", UP);
        }
    }
}
