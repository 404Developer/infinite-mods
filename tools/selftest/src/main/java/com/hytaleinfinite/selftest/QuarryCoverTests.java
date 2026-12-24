package com.hytaleinfinite.selftest;

import static com.hytaleinfinite.circuitry.mining.MiningMachine.laserCost;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningBeam;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryGround;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** One covered shaft, an occupied storage block and two cells beyond the owner's markers. */
record QuarryCoverTests(SelfTest test, World world, int x, int y, int z) {
    private static final int X = 8, Y = 8, Z = 4;
    private static final String COBBLE = "Rock_Stone_Cobble";
    private static final String NODE = "Circuitry_Resource_Node_Iron";
    private static final String ORE = "Ore_Iron";
    private static final String STONE = "Rock_Stone";
    private static final String CHEST = "Furniture_Crude_Chest_Small";

    private static int shaftCost() { return laserCost(COBBLE) + laserCost(NODE); }

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(14, () -> put(X, Y, Z + 1, "Circuitry_Machine_Frame"));
        int ready = 4 * world.getTps() + 50;
        int fills = Math.ceilDiv(shaftCost(), 1024);
        for (int n = 0; n < fills; n++) {
            int amount = Math.min(1024, shaftCost() - n * 1024);
            test.step(ready + n, () -> charge(amount));
        }
        int check = ready + Math.max(22, fills + 16);
        test.step(check, () -> {
            var m = machine();
            test.expect(Assemblies.isReady(world, x + X, y + Y, z + Z) && !m.locked() && !m.running()
                && m.status() == MiningMachine.Status.IDLE && m.getAmount() == shaftCost() && m.output().isEmpty()
                && is(X, 7, 8, COBBLE) && is(X, 6, 8, NODE) && dark()
                && !QuarryGround.natural(world, BlockPos.pack(x + X, y + 7, z + 8)),
                "power and a marked perimeter alone cannot authorize digging through placed cover" + reading());
        });
        return check + 1;
    }

    private void charge(int amount) {
        var power = EnergyLookup.find(world, x + X, y + Y, z + Z, Direction.EAST);
        long before = machine().getAmount();
        test.expect(power != null && power.insert(2048, true) == 1024 && machine().getAmount() == before,
            "the input quotes one tick of charge without receiving it");
        test.expect(power != null && power.insert(amount, false) == amount && machine().getAmount() == before + amount
            && power.insert(1024, true) == 1024 - amount, "all charge in one tick shares the laser inlet limit");
    }

    private void clear() {
        for (int dy = 11; dy >= 4; dy--) {
            for (int dx = 5; dx <= 11; dx++) {
                for (int dz = 2; dz <= 12; dz++) {
                    var block = Blocks.type(world, x + dx, y + dy, z + dz);
                    if (block != null && block != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                    }
                }
            }
        }
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, Direction.UP);
    }

    private boolean is(int dx, int dy, int dz, String id) {
        var block = Blocks.type(world, x + dx, y + dy, z + dz);
        return block != null && id.equals(block.getId());
    }

    private boolean dark() {
        return MiningBeam.inspect(world, x + X, y + Y, z + Z) == null
            && MiningBeam.inspectPrism(world, x + X, y + Y, z + Z) == null;
    }

    private MiningMachine machine() { return MiningMachines.at(world, x + X, y + Y, z + Z); }

    private int count(String id) {
        return Containers.stacks(machine().output()).stream().filter(s -> id.equals(s.getItemId()))
            .mapToInt(s -> s.getQuantity()).sum();
    }

    private String reading() {
        var m = machine();
        return " [" + m.status() + ", " + m.getAmount() + " E, " + m.target() + " costs " + m.cost()
            + ", running " + m.running() + ", "
            + count(COBBLE) + " cobble, " + count(ORE) + " ore]";
    }

    private void build() {
        put(X, Y, Z, MiningMachines.LASER);
        for (int dx = 6; dx <= 10; dx++) {
            for (int dz = 6; dz <= 10; dz++) {
                if (dx == 6 || dx == 10 || dz == 6 || dz == 10) put(dx, Y, dz, WorkArea.MARKER);
            }
        }
        put(X, 6, 8, NODE);
        put(X, 7, 8, COBBLE);
        put(9, 6, 9, NODE);
        put(9, 7, 9, CHEST);
        put(X, 6, 11, NODE);
        put(X, 7, 11, COBBLE);
        put(X, 7, 3, STONE);
    }

    private ItemPort storage() { return ItemLookup.find(world, x + 9, y + 7, z + 9, Direction.UP); }

    private boolean configure(PretendPlayer visitor, QuarryWork.Action action) {
        return QuarryWork.configure(world, x + X, y + Y, z + Z, visitor.ref(), action);
    }

    void use(PretendPlayer visitor, Runnable then) {
        visitor.stand(x + X + .5, y + Y, z + 3.5);
        var pos = new Vector3i(x + X, y + Y, z + Z);
        var page = MiningPage.laser(visitor.ref(), world, pos);
        if (!test.expect(page != null && storage() != null, "the quarry owner can inspect a covered plot")) {
            clear();
            then.run();
            return;
        }
        // The sweep reaches this column between the two layers of the test shaft.
        test.expect(storage().insert(new ItemStack("Ore_Silver"), false) == 1,
            "keep a loaded chest over the second deposit while the quarry sweeps");
        var trial = new Trial(visitor, then);
        BreakProbe.active = trial;
        put(X - 1, Y, Z, "Signals_Constant");
        visitor.open(page);
        test.later(4, () -> visitor.click("Perimeter"));
        test.later(9, () -> {
            var m = machine();
            test.expect(m.locked() && m.depth() == 3 && !m.running() && m.getAmount() == shaftCost()
                && !QuarryWork.configure(world, pos.x, pos.y, pos.z, InstrumentSnapshot.viewer(), QuarryWork.Action.START),
                "locking claims the plot without granting a different viewer permission to start it" + reading());
            visitor.click("Excavate");
        });
        test.later(16, trial::paused);
    }

    /** Listen to the real operator event only for the active test shaft, in this one test world. */
    static final class BreakProbe extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        private static volatile Trial active;

        BreakProbe() { super(BreakBlockEvent.class); }

        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
            var current = active;
            if (current != null && event.getChunkGrid().isMainChunkGrid()) {
                current.onBreak(store.getExternalData().getWorld(), chunk.getComponent(index, PlayerRef.getComponentType()),
                    event, buffer);
            }
        }
    }

    private enum Rule { DENY, REPLACE, ALLOW }

    private final class Trial {
        private final PretendPlayer visitor;
        private final Runnable then;
        private final List<String> attempts = new ArrayList<>();
        private final int timeout = Math.max(40, world.getTps() + Math.ceilDiv(world.getTps()
            * Math.ceilDiv(Math.max(shaftCost(), laserCost(STONE)), 128), 20));
        private Rule rule = Rule.DENY;
        private boolean replaced;

        Trial(PretendPlayer visitor, Runnable then) {
            this.visitor = visitor;
            this.then = then;
        }

        void onBreak(World source, PlayerRef actor, BreakBlockEvent event, CommandBuffer<EntityStore> buffer) {
            var target = event.getTargetBlock();
            if (source != world || target == null || target.x != x + X || target.z != z + 8
                    || target.y < y + 6 || target.y > y + 7 || actor == null
                    || !actor.getUuid().equals(visitor.ref().getUuid())) return;
            var tool = event.getItemInHand();
            if (tool == null || !MiningMachines.LASER.equals(tool.getItemId())) return;
            attempts.add(event.getBlockType().getId());
            if (rule == Rule.DENY) event.setCancelled(true);
            if (rule == Rule.REPLACE && target.y == y + 7) {
                // Restore the very same block ID before the machine rechecks its survey.
                // A comparison of material alone would destroy the replacement.
                buffer.run(after -> replaced = Blocks.place(world, x + X, y + 7, z + 8, "Soil_Dirt", Direction.UP)
                    && is(X, 7, 8, "Soil_Dirt") && Blocks.place(world, x + X, y + 7, z + 8, COBBLE, Direction.UP));
            }
        }

        void paused() {
            var m = machine();
            var copy = MiningMachine.CODEC.decode(MiningMachine.CODEC.encode(m, new ExtraInfo()), new ExtraInfo());
            test.expect(m.running() && m.status() == MiningMachine.Status.PAUSED && dark() && attempts.isEmpty()
                && m.getAmount() == shaftCost() && copy.locked() && copy.running() && copy.getAmount() == shaftCost()
                && !configure(visitor, QuarryWork.Action.DEPTH) && !configure(visitor, QuarryWork.Action.UNLOCK),
                "a signalled run cannot move its boundary or spend power and retains the Start for reload" + reading());
            test.expect(Inspector.inspect(world, x + X, y + Y, z + Z).stream().anyMatch(s -> s.contains("Paused")),
                "the Probe reports the live signal pause");
            put(X - 1, Y, Z, "air");
            test.when(() -> !machine().running(), timeout, this::veto);
        }

        void veto() {
            if (!test.expect(attempts.equals(List.of(COBBLE)) && rejected(),
                    "a cancelled owner break disarms the laser before changing the world or payment" + reading())) {
                finish();
                return;
            }
            rule = Rule.REPLACE;
            test.expect(configure(visitor, QuarryWork.Action.START), "the operator can start again after a veto");
            test.when(() -> !machine().running(), timeout, this::competingEdit);
        }

        private boolean rejected() {
            var m = machine();
            return !m.running() && m.status() == MiningMachine.Status.PROTECTED && m.getAmount() == shaftCost()
                && m.progressShare() == 0 && m.output().isEmpty() && is(X, 7, 8, COBBLE) && is(X, 6, 8, NODE);
        }

        void competingEdit() {
            if (!test.expect(replaced && attempts.equals(List.of(COBBLE, COBBLE)) && rejected(),
                    "a replacement of the same material survives the old break with no charge or duplicate" + reading())) {
                finish();
                return;
            }
            rule = Rule.ALLOW;
            var m = machine();
            for (short slot = 0; slot < m.outputSlots(); slot++) {
                m.output().setItemStackForSlot(slot, new ItemStack(STONE), false);
            }
            test.expect(configure(visitor, QuarryWork.Action.START), "restart with the tray blocked");
            test.when(() -> machine().status() == MiningMachine.Status.FULL, timeout, this::unload);
        }

        void unload() {
            var m = machine();
            var output = ItemLookup.find(world, x + X, y + Y, z + Z + 1, Direction.DOWN);
            if (!test.expect(output != null && output.canExtract() && !output.canInsert()
                    && output.insert(new ItemStack(COBBLE), false) == 0 && m.running()
                    && m.status() == MiningMachine.Status.FULL && m.getAmount() == shaftCost()
                    && count(STONE) == 3 && attempts.size() == 2 && is(X, 7, 8, COBBLE),
                    "a full tray suspends extraction before the next break event" + reading())) {
                finish();
                return;
            }
            for (int i = 3; i > 0; i--) {
                var preview = output.extract(1, s -> STONE.equals(s.getItemId()), true);
                test.expect(preview != null && preview.getQuantity() == 1 && count(STONE) == i
                    && output.extract(1, s -> STONE.equals(s.getItemId()), false) != null && count(STONE) == i - 1,
                    "a bottom pull releases one slot without spending the preview");
            }
            test.when(() -> count(COBBLE) == 1, timeout, this::cover);
        }

        void cover() {
            var m = machine();
            test.expect(m.running() && m.getAmount() == laserCost(NODE) && count(COBBLE) == 1 && count(ORE) == 0
                && is(X, 7, 8, BlockType.EMPTY_KEY) && is(X, 6, 8, NODE) && attempts.size() == 3,
                "only the top block disappears on the first successful payment" + reading());
            test.when(() -> count(ORE) == 1, timeout, this::ore);
        }

        void ore() {
            var m = machine();
            test.expect(m.running() && m.getAmount() == 0 && is(X, 6, 8, BlockType.EMPTY_KEY)
                && count(COBBLE) == 1 && count(ORE) == 1 && Containers.stacks(m.output()).size() == 2
                && attempts.equals(List.of(COBBLE, COBBLE, COBBLE, NODE)),
                "without another command the exposed node is removed for one iron ore and one payment" + reading());
            var port = ItemLookup.find(world, x + X, y + Y, z + Z, Direction.DOWN);
            if (port != null && storage() != null) {
                var ore = port.extract(64, s -> ORE.equals(s.getItemId()), false);
                test.expect(ore != null && ore.getQuantity() == 1 && storage().insert(ore, false) == 1
                    && port.extract(64, s -> ORE.equals(s.getItemId()), false) == null && count(COBBLE) == 1,
                    "the actual ore leaves via the bottom port once and reaches a protected chest");
            } else {
                test.expect(false, "the fitted laser and chest both retain their ports");
            }
            put(7, 7, 7, STONE);
            m.setEnergy(laserCost(STONE) - 1);
            test.when(() -> machine().status() == MiningMachine.Status.NO_ENERGY, timeout, this::shortCharge);
        }

        void shortCharge() {
            var m = machine();
            test.expect(m.running() && m.getAmount() == laserCost(STONE) - 1 && m.cost() == laserCost(STONE)
                && STONE.equals(m.target()) && m.progressShare() == 0 && m.status() == MiningMachine.Status.NO_ENERGY
                && is(7, 7, 7, STONE) && count(COBBLE) == 1,
                "one unit short of the stone price cannot begin the next removal" + reading());
            charge(1);
            test.when(() -> count(COBBLE) == 2, timeout, this::bareStone);
        }

        void bareStone() {
            test.expect(is(7, 7, 7, BlockType.EMPTY_KEY) && machine().getAmount() == 0 && count(COBBLE) == 2,
                "a standalone stone with no deposit is also removed for exactly one cobble" + reading());
            charge(1024);
            test.when(() -> !machine().running(), timeout, this::protectedChest);
        }

        void protectedChest() {
            var chest = storage();
            var ore = chest == null ? null : chest.extract(64, s -> ORE.equals(s.getItemId()), false);
            var silver = chest == null ? null : chest.extract(64, s -> "Ore_Silver".equals(s.getItemId()), false);
            test.expect(!machine().running() && machine().status() == MiningMachine.Status.PROTECTED
                && silver != null && silver.getQuantity() == 1
                && machine().getAmount() == 1024 && ore != null && ore.getQuantity() == 1 && is(9, 6, 9, NODE)
                && is(X, 7, 3, STONE) && is(X, 7, 11, COBBLE) && is(X, 6, 11, NODE) && count(COBBLE) == 2,
                "the chest, its contents, the ore underneath and both outside cells survive" + reading());
            finish();
        }

        private void finish() {
            BreakProbe.active = null;
            if (machine().running()) configure(visitor, QuarryWork.Action.STOP);
            visitor.click(BlockScreen.CLOSE);
            machine().output().clear();
            machine().setEnergy(0);
            test.later(4, () -> put(X, Y, Z, "air"));
            test.later(10, () -> {
                clear();
                test.expect(dark(), "the covered quarry leaves no beam or mirror behind");
                then.run();
            });
        }
    }
}
