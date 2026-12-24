package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.duct.IndustrialDucts;
import com.hytaleinfinite.circuitry.transmission.LinkTool;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.circuitry.transmission.TransmissionPole;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.UUID;

import static com.hytaleinfinite.api.interaction.MachinePermissions.Decision.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** Active draws from the end of a branch, with two possible routes to the last pole. */
record PowerRequestTests(SelfTest test, World world, int x, int y, int z) {
    private static final int OUT = 0, HUB = 7, ARM = 14, END = 21;
    private static final int[] POLES = {OUT, HUB, ARM, END};

    int schedule() {
        int second = world.getTps();
        int start = 3 * second + 66;
        test.step(1, this::clear);
        test.step(4, this::build);
        test.step(12, this::assemble);
        test.step(start, this::connect);
        test.step(start + 8, this::supply);
        test.step(start + 14, this::cut);
        test.step(start + 20, this::draw);
        test.step(start + 27, this::pause);
        test.step(start + 34, this::request);
        test.step(start + 34 + second, this::resume);
        test.step(start + 34 + 2 * second, this::open);
        test.step(start + 34 + 4 * second, this::delivered);
        test.step(start + 34 + 5 * second, this::detached);
        int cable = start + 34 + 6 * second;
        test.step(cable, this::share);
        test.step(cable + 14, () -> deposit(OUT));
        test.step(cable + 20, () -> {
            paid(1);
            deposit(HUB);
        });
        test.step(cable + 26, () -> {
            paid(2);
            deposit(ARM);
        });
        test.step(cable + 32, () -> {
            paid(3);
            for (int dx : new int[]{OUT, HUB}) BlockSides.setEnergy(world, x + dx, y, z, NORTH, SideMode.IMPORT);
            BlockSides.setEnergy(world, x + 3, y, z, NORTH, SideMode.BOTH);
        });
        test.step(cable + 44, () -> test.expect(total() == 3 && bank() == 0 && wire() == 0,
            "reversing the cable returns exactly three units to the line, got " + total()));
        test.step(cable + 48, this::separate);
        test.step(cable + 56, () -> test.expect(pole(ARM).insert(1, false) == 1 && output(HUB).extract(1, true) == 0
                && output(OUT) == null && pole(OUT).extract(1, true) == 1 && pole(HUB).insert(1, false) == 1,
            "separated poles do not quote one another's reserves"));
        test.step(cable + 57, () -> test.expect(total() == 0 && wire() == 0 && bank() == 2,
            "two independent sources can both feed the same cable, line " + total() + " bank " + bank()));
        test.step(cable + 64, this::terminals);
        test.step(cable + 72, this::attach);
        test.step(cable + 80, this::activePair);
        int next = cable + 86;
        for (long charge : new long[]{50_000, 25_001, 77_321}) {
            test.step(next, () -> supplyPair(charge));
            test.step(next + 1, () -> sharedPair(charge));
            next += 4;
        }
        return mixedLoads(next);
    }

    private void clear() {
        for (int dx = -1; dx <= END + 1; dx++) for (int dz = -1; dz <= 4; dz++) for (int h = 3; h >= -1; h--) {
            if (!Blocks.isClear(Blocks.type(world, x + dx, y + h, z + dz))) {
                test.place(x + dx, y + h, z + dz, "air", UP);
            }
        }
    }

    private void build() {
        for (int dx : POLES) test.place(x + dx, y, z, Transmission.POLE, UP);
        test.place(x + HUB, y - 1, z + 1, "Rock_Stone", UP);
        test.place(x + HUB, y, z + 1, "Signals_Lever", UP);
        test.place(x, y, z + 1, IndustrialDucts.FAN, SOUTH);
        test.place(x, y, z + 2, IndustrialDucts.SECTION, NORTH);
        test.place(x, y, z + 3, IndustrialDucts.COVER, SOUTH);
        test.place(x, y, z + 4, "Circuitry_Battery", UP);
    }

    private void assemble() {
        for (int dx : POLES) for (var part : Assemblies.of(world).missing(x + dx, y, z)) {
            long pos = part.pos();
            test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), part.part(), UP);
        }
    }

    private long pos(int dx) { return BlockPos.pack(x + dx, y, z); }
    private TransmissionPole pole(int dx) { return Transmission.poleAt(world, x + dx, y, z); }
    private EnergyStorage output(int dx) { return EnergyLookup.find(world, x + dx, y, z, SOUTH); }
    private long deliveredCharge() { return EnergyLookup.find(world, x, y, z + 4, null).getAmount(); }
    private long total() {
        long n = 0;
        for (int dx : POLES) if (pole(dx) != null) n += pole(dx).getAmount();
        return n;
    }

    private <T extends Component<ChunkStore>> void reload(int dx, ComponentType<ChunkStore, T> type) {
        var ref = BlockModule.getBlockEntity(world, x + dx, y, z);
        var store = ref.getStore();
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var saved = codec.encode(store.getComponent(ref, type), new ExtraInfo());
        store.replaceComponent(ref, type, codec.decode(saved, new ExtraInfo()));
    }

    private void changedSocket(int dx) {
        var player = new UUID(91, 703 + dx);
        var previous = pole(dx);
        test.expect(LinkTool.use(world, player, pos(OUT), false) == LinkTool.Result.SELECTED,
            "mark the pole before the last permission check");
        try (var claim = MachinePermissions.register(c -> {
            if (c.world() == world && c.x() == x && c.y() == y && c.z() == z && pole(dx) == previous) {
                reload(dx, ChunkStore.REGISTRY.getData().getComponentType(TransmissionPole.ID));
            }
            return PASS;
        })) {
            var result = LinkTool.use(world, player, pos(END), false);
            test.expect(pole(dx) != previous && !result.changed() && pole(OUT).links() == 0 && pole(END).links() == 0,
                "replacing either pole during approval cannot attach a new span at " + dx + ", got " + result);
        }
        if (pole(OUT).links() > 0) Transmission.link(world, pos(OUT), pos(END));
    }

    private void connect() {
        changedSocket(OUT);
        changedSocket(END);
        var player = new UUID(91, 702);
        test.expect(LinkTool.use(world, player, pos(OUT), false) == LinkTool.Result.SELECTED, "select the active outlet");
        try (var claim = MachinePermissions.register(c -> c.world() == world && c.x() == x && c.y() == y && c.z() == z ? DENY : PASS)) {
            test.expect(LinkTool.use(world, player, pos(END), false) == LinkTool.Result.BLOCKED && pole(OUT).links() == 0,
                "a denied shortcut cannot bypass the relay");
        }
        test.expect(Transmission.link(world, pos(OUT), pos(HUB)) && Transmission.link(world, pos(HUB), pos(ARM))
                && Transmission.link(world, pos(HUB), pos(END)) && Transmission.link(world, pos(ARM), pos(END)),
            "connect a branch to a closed loop");
        for (int dx : POLES) BlockSides.setEnergy(world, x + dx, y, z, SOUTH, SideMode.EXPORT);
    }

    private void supply() {
        test.expect(pole(OUT).networkSize() == 4 && pole(END).insert(9_121, false) == 9_121 && total() == 9_121,
            "charge only the far pole behind the fork");
    }

    private void cut() {
        var outlet = output(OUT);
        long local = pole(OUT).getAmount();
        test.expect(local > 0 && local < total() && outlet.extract(9_121, true) == 9_121 && total() == 9_121,
            "an active quote includes every live share once without spending anything");
        test.expect(Transmission.link(world, pos(OUT), pos(HUB)) && outlet.extract(9_121, true) == local
                && total() == 9_121 && Transmission.link(world, pos(OUT), pos(HUB)),
            "a severed branch can only quote its own charge before the next scan");
    }

    private void draw() {
        var near = output(OUT);
        var other = output(ARM);
        long first = near.extract(6_000, false);
        long second = other.extract(6_000, false);
        test.expect(first == 6_000 && second == 3_121 && total() == 0 && near.extract(1, true) == 0,
            "competing active outlets split 9,121 E once across a loop, got " + first + " and " + second);
        // Give the one-unit fan trial a fresh balance even if an earlier assertion failed.
        for (int dx : POLES) if (pole(dx).getAmount() > 0) pole(dx).extract(Long.MAX_VALUE, false);
        test.expect(total() == 0 && pole(END).insert(1, false) == 1, "supply one last unit for an active fan");
    }

    private void pause() {
        test.expect(pole(OUT).getAmount() == 0 && pole(END).getAmount() == 1 && total() == 1
                && output(OUT).extract(1, true) == 1, "the last unit is available at a different pole");
        test.expect(LeverInteraction.use(world, x + HUB, y, z + 1), "interrupt the only relay into the fork");
    }

    private void request() {
        long fan = BlockPos.pack(x, y, z + 1);
        test.expect(pole(HUB).paused() && output(OUT).extract(1, false) == 0 && total() == 1,
            "no active pull can cross the paused branch");
        test.expect("FLUID".equals(IndustrialDucts.adjust(world, fan, UP, true, false))
                && "POWER".equals(IndustrialDucts.adjust(world, fan, UP, true, false))
                && "ALWAYS".equals(IndustrialDucts.adjust(world, fan, UP, false, false)),
            "a real fan requests power from the empty local pole");
    }

    private void resume() {
        test.expect(total() == 1 && deliveredCharge() == 0 && BlockSides.setEnergy(world, x, y, z, SOUTH, SideMode.OFF)
                && LeverInteraction.use(world, x + HUB, y, z + 1), "resume with the fan's side shut");
    }

    private void open() {
        test.expect(pole(OUT).networkSize() == 4 && total() == 1 && deliveredCharge() == 0 && output(OUT) == null
                && BlockSides.setEnergy(world, x, y, z, SOUTH, SideMode.EXPORT), "only open the output after the branch rejoins");
    }

    private void delivered() {
        test.expect(total() == 0 && deliveredCharge() == 1 && pole(OUT).networkEnergy() == 0,
            "active duct collects the final remote unit once, line " + total() + " battery " + deliveredCharge());
        var old = pole(END);
        var held = output(END);
        var near = output(OUT);
        long paid = old.insert(700, false);
        long stored = old.getAmount();
        long quote = near.extract(700, true);
        test.place(x + END, y, z, "air", UP);
        test.expect(paid == 700 && quote == 700 && held.extract(700, false) == 0 && near.extract(700, false) == 0
                && old.getAmount() == stored, "removing the source between quote and draw invalidates its entire share");
    }

    private void share() {
        BlockSides.setEnergy(world, x, y, z, SOUTH, SideMode.OFF);
        for (int dx : new int[]{OUT, HUB}) BlockSides.setEnergy(world, x + dx, y, z, NORTH, SideMode.BOTH);
        test.place(x + 3, y, z, "Circuitry_Battery", UP);
        BlockSides.setEnergy(world, x + 3, y, z, NORTH, SideMode.IMPORT);
        for (int dx = OUT; dx <= HUB; dx++) test.place(x + dx, y, z - 1, "Circuitry_Cable", UP);
    }

    private long bank() { return EnergyLookup.find(world, x + 3, y, z, null).getAmount(); }
    private long wire() { return EnergyLookup.find(world, x + 3, y, z - 1, null).getAmount(); }

    private void deposit(int dx) {
        test.expect(pole(dx).insert(1, false) == 1, "deposit one unit for two sharing sockets at " + dx);
    }

    private void paid(long units) {
        test.expect(total() == 0 && bank() == units && wire() == 0 && deliveredCharge() == 1,
            "two sharing sockets pay only " + units + " E, line " + total() + " wire " + wire() + " bank " + bank());
    }

    private void separate() {
        for (int dx : POLES) if (pole(dx) != null) pole(dx).extract(Long.MAX_VALUE, false);
        test.expect(total() == 0 && Transmission.link(world, pos(OUT), pos(HUB))
                && Transmission.link(world, pos(HUB), pos(ARM)) && Transmission.link(world, pos(OUT), pos(ARM)),
            "isolate the hub from the other two poles");
        BlockSides.setEnergy(world, x + 3, y, z, NORTH, SideMode.IMPORT);
        for (int dx : new int[]{OUT, HUB}) BlockSides.setEnergy(world, x + dx, y, z, NORTH, SideMode.BOTH);
    }

    /** Reuse the two now separate groups. Only the compact terminals feed the Advanced Cable.
     * The isolated hub receives each transfer and never offers it straight back. */
    private static final int LEFT = 3, RIGHT = 11;

    private void terminals() {
        for (int dx = OUT; dx <= HUB; dx++) test.place(x + dx, y, z - 1, "air", UP);
        test.place(x + 3, y, z, "air", UP);
        for (int dx : new int[]{LEFT, RIGHT}) test.place(x + dx, y, z, Transmission.TERMINAL, UP);
        BlockSides.setEnergy(world, x + HUB, y, z, NORTH, SideMode.IMPORT);
        for (int dx = LEFT; dx <= RIGHT; dx++) test.place(x + dx, y, z - 1, "Circuitry_Advanced_Cable", UP);
    }

    private void attach() {
        for (int dx : new int[]{LEFT, RIGHT}) {
            test.expect(Transmission.link(world, pos(dx), pos(ARM)) && pole(dx).terminal()
                    && pole(dx).getCapacity() == 25_000 && BlockSides.setEnergy(world, x + dx, y, z, NORTH, SideMode.BOTH),
                "link compact outlet " + dx + " and open its sharing face");
        }
    }

    private long line() {
        return pole(OUT).getAmount() + pole(ARM).getAmount() + pole(LEFT).getAmount() + pole(RIGHT).getAmount();
    }

    private void activePair() {
        var left = output(LEFT);
        var right = output(RIGHT);
        test.expect(line() == 0 && pole(ARM).insert(50_001, false) == 50_001 && left.getAmount() == 0
                && right.getAmount() == 0 && left.extract(Long.MAX_VALUE, false) == 25_000
                && right.extract(Long.MAX_VALUE, false) == 25_000 && left.extract(1, true) == 0
                && right.extract(1, true) == 0 && line() == 1 && pole(ARM).extract(1, false) == 1,
            "active requests from two empty terminals draw a combined 50,000 E but no more");
    }

    private void supplyPair(long charge) {
        test.expect(pole(ARM).insert(charge, false) == charge && line() == charge && pole(HUB).getAmount() == 0
                && pole(LEFT).getAmount() == 0 && pole(RIGHT).getAmount() == 0,
            "only the distant line holds the next " + charge + " E");
    }

    private void sharedPair(long charge) {
        long sent = pole(HUB).getAmount(), limit = Math.min(charge, 50_000);
        test.expect(sent == limit && line() == charge - limit && wire() == 0,
            "two terminals share " + limit + " E in one tick from " + charge + ", sent " + sent + " held " + line());
        pole(ARM).extract(Long.MAX_VALUE, false);
        pole(HUB).extract(Long.MAX_VALUE, false);
    }

    /** Add a direct load, then an active request in the same interval as both passive routes. */
    private int mixedLoads(int next) {
        test.step(next, () -> {
            test.place(x + LEFT, y, z + 1, "Circuitry_Battery", UP);
            BlockSides.setEnergy(world, x + LEFT, y, z + 1, NORTH, SideMode.IMPORT);
        });
        test.step(next + 5, () -> supplyPair(250_000));
        test.step(next + 6, () -> {
            test.expect(line() == 200_000 && pole(HUB).getAmount() == 49_000 && pole(LEFT).history().reading().output() == 50_000,
                "direct and sharing both respect the 50,000 E ceiling on startup, held " + line() + " history "
                    + pole(LEFT).history().reading().output());
            test.expect(output(LEFT).extract(9_876, false) == 9_876 && output(LEFT).extract(Long.MAX_VALUE, true) == 15_124,
                "active extraction leaves exactly 15,124 E of the left outlet's next budget");
        });
        test.step(next + 7, () -> {
            long direct = EnergyLookup.find(world, x + LEFT, y, z + 1, null).getAmount();
            long shared = pole(HUB).getAmount();
            test.expect(direct == 2_000 && line() == 150_000 && 9_876 + direct + line() + shared == 250_000 && wire() == 0
                    && pole(LEFT).history().reading().output() == 50_000,
                "direct delivery and sharing use the same terminal budgets, spent " + (200_000 - line())
                    + " over one tick, total battery " + direct + " and sharing " + shared);
        });
        test.step(next + 16, () -> {
            pole(HUB).extract(Long.MAX_VALUE, false);
            test.place(x + LEFT, y, z + 1, Transmission.TERMINAL, UP);
        });
        test.step(next + 20, () -> test.expect(Transmission.link(world, BlockPos.pack(x + LEFT, y, z + 1), pos(ARM)),
            "connect the outlet's direct neighbour to its own line"));
        test.step(next + 26, () -> supplyPair(50_000));
        test.step(next + 27, () -> {
            var neighbour = Transmission.poleAt(world, x + LEFT, y, z + 1);
            test.expect(neighbour.networkSize() == 5 && line() == 0 && neighbour.getAmount() == 0
                    && pole(HUB).getAmount() == 50_000 && wire() == 0,
                "a socket on the same line has no direct demand, shared " + pole(HUB).getAmount());
        });
        return next + 29;
    }

    private void detached() {
        test.expect(total() == 0 && deliveredCharge() == 1 && pole(OUT).networkSize() == 3,
            "the fan never receives the detached pole's balance");
    }
}
