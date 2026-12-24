package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.machine.SplicerRack;
import com.hytaleinfinite.circuitry.machine.UpgradeRack;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.ui.PulverizerPage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonInt64;
import org.bson.BsonString;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Two boots with one saved section. The second process never joins a player or sends a Start. */
record CircuitryRestartTests(SelfTest test, World world, int x, int y, int z) {
    private static final int OWNER = 553;
    private static final String STONE = "Rock_Stone", COBBLE = "Rock_Stone_Cobble";
    private static final String BANK = "Circuitry_Bank_Module", SPEED = "Circuitry_Speed_Module";
    private static final String HEART = "Circuitry_Heart_Module";
    private static final int POWER = 3, PLOT = 9, STOP = 15, DENIED = 21, BLOCKED = 27;
    private static final int WIDER = 3, MOVED = 9, CHANGED = 15, CLAIM = 21, PAUSED = 27;
    private static final int A = 4, B = 15, PRESS = 26;
    private static final List<Integer> COLS = List.of(3, 9, 15, 21, 27);

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, UP);
    }

    private long pos(int dx, int dz) { return BlockPos.pack(x + dx, y, z + dz); }
    private MiningMachine lens(int dx, int dz) { return MiningMachines.at(world, x + dx, y, z + dz); }
    private boolean stone(int dx, int dy, int dz) { return STONE.equals(Blocks.type(world, x + dx, y + dy, z + dz).getId()); }

    private void perimeter(int dx, int dz) {
        for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) {
            if (Math.max(Math.abs(a), Math.abs(b)) == 2) put(dx + a, 0, dz + 4 + b, WorkArea.MARKER);
        }
        put(dx, -1, dz + 4, STONE);
    }

    private SlotModuleTests slots() { return new SlotModuleTests(test, world, x, y + 4, z); }

    private LaserResumeTests pending() { return new LaserResumeTests(test, world, x, y - 10, z + 4); }

    private LaserBoundaryTests boundary() { return new LaserBoundaryTests(test, world, x, y - 18, z); }

    private FreightStockTests freight() {
        return new FreightStockTests(new ConstructionCatalogueTests(test, world, x + 2, z + 2));
    }

    private FixtureRestartTests fixtures() { return new FixtureRestartTests(test, world, x, y - 10, z); }

    void run(boolean resume, Runnable done) {
        if (resume) {
            test.when(() -> lens(POWER, A) != null && lens(PLOT, A) != null && mill() != null, 120,
                () -> test.later(20, () -> inspect(() -> boundary().resume(() -> freight().resume(done)))));
            return;
        }
        boundary().build(() -> build(done));
    }

    private InfuserGroupTests infuser() { return new InfuserGroupTests(test, world, x + 7, y - 20, z + 30); }

    private StationFaceTests faces() { return new StationFaceTests(test, world, x + 3, y - 22, z + 6); }

    private DroneRelayTests relay() { return new DroneRelayTests(test, world, x, y - 5, z + 10); }

    private void build(Runnable done) {
        relay().prepare();
        slots().prepareRestart();
        pending().build();
        for (int dz : List.of(A, B)) for (int dx : COLS) put(dx, 0, dz, MiningMachines.LASER);
        for (int dx : List.of(POWER, BLOCKED)) put(dx, 0, A + 6, AtomicForges.ID);
        put(CLAIM, 0, B + 5, Batteries.HIGH_CAPACITY);
        for (int dx : List.of(PLOT, STOP, DENIED)) perimeter(dx, A);
        perimeter(CHANGED, B);
        for (int dx : List.of(WIDER, MOVED, PAUSED)) put(dx, 0, B + 4, STONE);
        put(PAUSED - 1, 0, B, "Signals_Constant");
        put(4, 0, PRESS, PoweredMachine.SPLICER);
        put(10, 0, PRESS, "air");
        put(13, 0, PRESS, PulverizerPage.ID);
        put(17, 0, PRESS, Batteries.HIGH_CAPACITY);
        test.later(6, () -> {
            for (int dz : List.of(A, B)) for (int dx : COLS) put(dx, 0, dz + 1, Cores.FRAME);
            for (int dx : List.of(POWER, BLOCKED)) {
                for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
                    if (a != 0 || b != 0) put(dx + a, 0, A + 6 + b, Cores.FRAME);
                }
            }
            for (var cell : Assemblies.of(world).missing(x + 4, y, z + PRESS)) {
                test.place(BlockPos.x(cell.pos()), BlockPos.y(cell.pos()), BlockPos.z(cell.pos()), cell.part(), UP);
            }
            var player = new PretendPlayer(OWNER);
            player.join();
            test.when(player::hasJoined, 360, () -> {
                if (!test.expect(player.hasJoined(), "connect the operator before shutdown")) {
                    done.run();
                    return;
                }
                player.keepUp(true);
                infuser().run(player, () ->
                    faces().run(player, () -> fixtures().prepare(player, () -> freight().prepareRestart(player, () -> installMill(player, done)))));
            });
        });
    }

    private PoweredMachine mill() { return PoweredMachines.at(world, x + 10, y, z + PRESS); }

    private boolean exposed(int dx) {
        return Inspector.inspect(world, x + dx, y, z + PRESS).stream().anyMatch(s -> s.contains("Rollers exposed"));
    }

    private void installMill(PretendPlayer player, Runnable done) {
        var at = new Vector3i(x + 10, y, z + PRESS);
        player.stand(at.x + .5, y + 1, at.z - 1.5);
        if (!test.expect(player.place(new ItemStack(PulverizerPage.ID), at, RotationTuple.NONE),
                "the operator installs the mill before shutdown")) {
            Universe.get().removePlayer(player.ref());
            done.run();
            return;
        }
        int gap = Math.max(10, world.getTps() / 2);
        test.later(gap, () -> player.open(PulverizerPage.open(player.ref(), BlockModule.getBlockEntity(world, at.x, at.y, at.z))));
        test.later(2 * gap, () -> player.click("Rollers"));
        test.later(3 * gap, () -> {
            test.expect(!exposed(10) && "Confirm!".equals(player.text("RollersText")), "roller exposure needs confirmation");
            player.click("Rollers");
        });
        test.later(4 * gap, () -> {
            player.dismiss();
            test.expect(exposed(10) && !exposed(13), "only the approved Pulverizer has exposed rollers before shutdown");
            splice(player, done);
        });
    }

    private void splice(PretendPlayer player, Runnable done) {
        relay().arm(player);
        var press = PoweredMachines.at(world, x + 4, y, z + PRESS);
        test.expect(press.takes(new ItemStack(BANK)) && press.takes(new ItemStack(SPEED))
                && !press.takes(new ItemStack("Circuitry_Extender_Module")),
            "a Bank brings its energy benefits into a Heart, a socket-only extender stays physical");
        press.input().setItemStackForSlot((short) 0, new ItemStack(BANK));
        press.input().setItemStackForSlot((short) 1, new ItemStack(SPEED));
        press.setEnergy(100_000);
        test.later(world.getTps() * 3, () -> {
            var result = press.output().getItemStack((short) 0);
            if (test.expect(!ItemStack.isEmpty(result) && HEART.equals(result.getItemId()) && press.input().isEmpty()
                    && (BANK + "," + SPEED).equals(result.getFromMetadataOrNull("CircuitryFittings", Codec.STRING)),
                    "consume one Bank and one Speed to make one integrated Heart")) {
                if (install(player, 10, result)) press.output().clear();
            }
            install(player, 17, new ItemStack(HEART)
                .withMetadata("CircuitryFittings", Codec.STRING, String.join(",", Collections.nCopies(29, BANK))));
            test.later(12, () -> arm(player, done));
        });
    }

    private boolean install(PretendPlayer player, int dx, ItemStack stack) {
        var at = new Vector3i(x + dx, y, z + PRESS - 1);
        player.stand(at.x + .5, y + 1, at.z - 1.5);
        return test.expect(player.place(stack, at, RotationTuple.NONE),
            "mount the spliced Heart at " + dx);
    }

    private void hearts(boolean resume) {
        var mill = mill();
        test.expect(mill.speedModules() == 1 && mill.speedFactor() == 1.5 && mill.slotsUsed() == 1 && mill.moduleLimit() == 4
                && mill.fittedCapacity() == 2_525_000 && mill.insert(10_000, true) == 1_256,
            "one socket powers the mill at 1.5 speed, 2,525,000 E and 1,256 E input " + (resume ? "after" : "before") + " restart");
        var battery = Batteries.at(world, x + 17, y, z + PRESS);
        var rack = UpgradeRack.scan(world, pos(17, PRESS), 2, 14);
        test.expect(rack.used() == 1 && rack.limit() == 2 && battery.fittedCapacity() == 73_500_000
                && battery.inputLimit() == 39_000 && battery.maxTransfer() == 39_000,
            "29 spliced Banks raise both battery rates and capacity without adding sockets");
        if (resume) test.expect(battery.getAmount() == 73_500_000, "the battery retains the full Heart reserve on disk");
        else {
            battery.setEnergy(battery.getCapacity());
            BlockEntities.markChanged(world, x + 17, y, z + PRESS);
        }
    }

    private void arm(PretendPlayer player, Runnable done) {
        var press = PoweredMachines.at(world, x + 4, y, z + PRESS);
        player.stand(x + 4.5, y + 1, z + PRESS + 1.5);
        press.setEnergy(50_000_000);
        test.expect(Blocks.place(world, x + 4, y, z + PRESS - 1, SPEED, ModulePlacement.rotation(Direction.SOUTH)),
            "fit a rear part for the unattended press");
        put(4, 1, PRESS, "Signals_Constant");
        test.expect(SplicerRack.toggle(world, pos(4, PRESS), press, player.ref()) && SplicerRack.enabled(press)
            && !SplicerRack.enabled(press.clone()) && !SplicerRack.enabled(press.cloneSerializable())
            && SplicerRack.enabled(PoweredMachine.CODEC.decode(PoweredMachine.CODEC.encode(press.cloneSerializable(), new ExtraInfo()), new ExtraInfo())), "arm a stationary press with an existing high input, never its copy");
        slots().restart(false);
        hearts(false);
        test.expect(!mill().powderAlloys() && mill().toggleAlloys()
                && mill().port(Direction.UP).insert(new ItemStack("Circuitry_Ingot_Steel"), false) == 1,
            "queue an intact alloy powder on the upgraded mill");
        mill().setEnergy(300);
        BlockEntities.markChanged(world, x + 10, y, z + PRESS);
        fixtures().arm();
        boundary().arm(player);
        pending().arm(player);
        for (int dz : List.of(A, B)) for (int dx : COLS) {
            if (dz == B && dx == MOVED) continue;
            player.stand(x + dx + .5, y + 1, z + dz - 1.5);
            var laser = lens(dx, dz);
            if (dz == A && (dx == POWER || dx == BLOCKED) || dz == B && dx == CLAIM) {
                test.expect(QuarryWork.aim(world, player.ref().getUuid(), laser, pos(dx, dz), pos(dx, dz + 5))
                    && laser.transmitting(), "link the actual receiver at " + dx + "/" + dz);
            }
            test.expect(QuarryWork.configure(world, x + dx, y, z + dz, player.ref(), QuarryWork.Action.START)
                && laser.running(), "authorize the job at " + dx + "/" + dz);
            if (dz == A && dx == STOP) {
                test.expect(QuarryWork.configure(world, x + dx, y, z + dz, player.ref(), QuarryWork.Action.STOP)
                    && !laser.running(), "stop a locked, unfinished quarry before saving");
            }
        }
        Universe.get().removePlayer(player.ref());
        test.when(() -> Universe.get().getPlayer(new UUID(0, OWNER)) == null, 180, () -> test.later(2 * world.getTps(), () -> {
            relay().saving();
            fixtures().saving();
            freight().saving();
            boundary().saving();
            pending().saving();
            test.expect(world.getPlayerRefs().isEmpty() && lens(POWER, A).running() && lens(PLOT, A).running()
                && lens(PLOT, A).locked() && lens(PAUSED, B).status() == MiningMachine.Status.PAUSED,
                "save two authorized jobs and a signal pause with the operator fully logged out");
            test.expect(!lens(PLOT, A).clone().running() && !lens(POWER, A).clone().running(),
                "ordinary component copies carry no Start authority");
            test.expect(press.getAmount() == 50_000_000 && press.output().isEmpty()
                    && SplicerRack.inspect(world, pos(4, PRESS), press) != null,
                "the existing high input cannot spend the press before shutdown");
            snapshots(lens(PLOT, A), lens(POWER, A));
            lens(PAUSED, B).setEnergy(MiningMachine.laserCost(STONE));
            BlockEntities.markChanged(world, x + PAUSED, y, z + B);
            done.run();
        }));
    }

    private static MiningMachine decode(BsonDocument data) {
        return MiningMachine.CODEC.decode(data, new ExtraInfo());
    }

    private void snapshots(MiningMachine plot, MiningMachine transmitter) {
        for (var head : List.of(plot, transmitter)) {
            var saved = MiningMachine.CODEC.encode(head, new ExtraInfo()).asDocument();
            var program = saved.getDocument("Plot");
            test.expect(decode(saved).running() && !head.clone().running() && !head.cloneSerializable().running()
                    && !decode(MiningMachine.CODEC.encode(head.clone(), new ExtraInfo()).asDocument()).running(),
                "only the authorized save round trip keeps the " + (head.locked() ? "plot" : "transmitter") + " running");
            var legacy = saved.clone();
            legacy.getDocument("Plot").remove("Run");
            test.expect(!decode(legacy).running() && decode(legacy).locked() == head.locked()
                && decode(legacy).aim() == head.aim(), "a legacy program cannot imply a Start");
            var switched = saved.clone();
            switched.getDocument("Plot").put("Owner", new BsonString(UUID.randomUUID().toString()));
            test.expect(!decode(switched).running(), "a changed owner cannot inherit another Start");
            if (head.locked()) {
                for (var key : List.of("Depth", "Width", "Length")) {
                    var larger = saved.clone();
                    larger.getDocument("Plot").put(key, new BsonInt32(8));
                    test.expect(!decode(larger).running(), "an edited " + key + " cannot expand a saved job");
                }
                program.put("Repeat", BsonBoolean.TRUE);
                test.expect(!decode(saved).running(), "a single pass cannot become a perpetual job on reload");
            } else {
                program.put("Aim", new BsonInt64(BlockPos.pack(0, 0, 4)));
                test.expect(!decode(saved).running(), "a changed aim cannot redirect a saved transmitter");
                program.put("Aim", new BsonInt64(head.aim()));
                program.put("Power", BsonBoolean.FALSE);
                test.expect(!decode(saved).running(), "a saved power program cannot become a physical cut");
            }
        }
    }

    private void inspect(Runnable done) {
        if (!test.expect(lens(POWER, A) != null && lens(PLOT, A) != null && mill() != null
                && world.getPlayerRefs().isEmpty(), "load the saved section without an owner or observer")) {
            done.run();
            return;
        }
        var press = PoweredMachines.at(world, x + 4, y, z + PRESS);
        infuser().resume(new UUID(0, OWNER));
        relay().resume();
        fixtures().resume();
        test.expect(exposed(10) && PoweredMachines.at(world, x + 13, y, z + PRESS) != null && !exposed(13),
            "only the confirmed Pulverizer reloads with exposed rollers before any player joins");
        test.expect(SplicerRack.enabled(press) && press.getAmount() == 50_000_000 && press.output().isEmpty()
                && SplicerRack.inspect(world, pos(4, PRESS), press) != null,
            "retain authorization without replaying a held rear press signal after restarting");
        put(4, 1, PRESS, "air");
        var blockedPulse = new AtomicBoolean();
        var denial = MachinePermissions.register(c -> {
            if (c.world() == world && c.kind() == MachinePermissions.Kind.BREAK
                    && c.x() == x + 4 && c.y() == y && c.z() == z + PRESS - 1) {
                blockedPulse.set(new UUID(0, OWNER).equals(c.builder()));
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        test.later(5, () -> put(4, 1, PRESS, "Signals_Constant"));
        test.later(10, denial::close);
        test.later(15, () -> {
            test.expect(blockedPulse.get() && press.getAmount() == 50_000_000 && press.output().isEmpty()
                    && SplicerRack.inspect(world, pos(4, PRESS), press) != null,
                "the first new edge checks the offline operator and a lifted veto never replays it");
            put(4, 1, PRESS, "air");
        });
        test.later(20, () -> put(4, 1, PRESS, "Signals_Constant"));
        test.later(25, () -> {
            var result = press.output().getItemStack((short) 0);
            test.expect(press.getAmount() == 0 && !ItemStack.isEmpty(result) && HEART.equals(result.getItemId())
                    && SPEED.equals(result.getFromMetadataOrNull("CircuitryFittings", Codec.STRING))
                    && SplicerRack.inspect(world, pos(4, PRESS), press) == null && world.getPlayerRefs().isEmpty(),
                "one fresh edge makes exactly one integrated Heart for an authorized offline operator");
        });
        slots().restart(true);
        hearts(true);
        test.expect(mill().powderAlloys() && !mill().toggleAlloys() && mill().progressShare() > 0
                && mill().getAmount() < 60 && mill().output().isEmpty(),
            "restart preserves paid powder work and blocks a change to base-metal recycling");
        mill().setEnergy(mill().getAmount() + 1_600);
        pending().replace();
        var owner = new UUID(0, OWNER);
        test.expect(lens(POWER, A).running() && lens(POWER, A).transmitting() && lens(PLOT, A).running()
                && lens(PLOT, A).locked() && lens(PLOT, A).permits(owner) && !lens(PLOT, A).permits(UUID.randomUUID()),
            "a real restart keeps both Starts bound to their owner and modes");
        test.expect(!lens(STOP, A).running() && lens(STOP, A).locked(), "a saved Stop wins over a perimeter lock");
        test.expect(lens(PAUSED, B).running() && lens(PAUSED, B).status() == MiningMachine.Status.PAUSED
            && stone(PAUSED, 0, B + 4), "no first-tick pulse through a saved signal pause");

        var machine = lens(WIDER, B);
        var data = MiningMachine.CODEC.encode(machine, new ExtraInfo()).asDocument();
        test.expect(CabinGlueTests.reload(world, pos(MOVED, B), ChunkStore.REGISTRY.getData().getComponentType(MiningMachine.ID), data),
            "restore a copied controller at another location with an identical target");
        test.expect(Blocks.place(world, x + WIDER, y, z + B - 1, "Circuitry_Quarry_Module", ModulePlacement.rotation(Direction.SOUTH)),
            "add a wider fitting to the original controller");
        put(CHANGED, 0, B + 2, "air");
        put(BLOCKED, 0, A + 3, STONE);
        var denied = new AtomicBoolean();
        var veto = BreakGuard.protect(world, new Vector3i(x + DENIED, y - 1, z + A + 4));
        var swapped = new AtomicBoolean();
        var policy = MachinePermissions.register(contact -> {
            if (!swapped.get() && contact.world() == world && contact.action().equals(MiningMachines.LASER)
                    && "Power".equals(contact.product()) && pending().swap(contact.x(), contact.y(), contact.z())) swapped.set(true);
            if (contact.world() == world && contact.action().equals(MiningMachines.LASER)
                    && contact.x() == x + CLAIM && contact.z() == z + B + 5) {
                denied.set(owner.equals(contact.builder()) && contact.kind() == MachinePermissions.Kind.USE);
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        int price = MiningMachine.laserCost(STONE);
        for (int dz : List.of(A, B)) for (int dx : COLS) {
            if (dz != B || dx != PAUSED) lens(dx, dz).setEnergy(dz == A && dx == POWER ? 4_096 : price);
        }
        test.later(3 * world.getTps(), () -> {
            policy.close();
            veto.close();
            test.expect(swapped.get(), "replace a battery during the first authorized pulse");
            pending().check();
            faces().resume(new UUID(0, OWNER));
            test.expect(lens(POWER, A).running() && lens(POWER, A).getAmount() == 0
                && AtomicForges.at(world, x + POWER, y, z + A + 6).getAmount() == 4_096,
                "the original transmitter pays exactly 4,096 E into its original forge after restart");
            test.expect(Blocks.type(world, x + PLOT, y - 1, z + A + 4) == BlockType.EMPTY
                && Containers.stacks(lens(PLOT, A).output()).equals(List.of(new ItemStack(COBBLE)))
                && lens(PLOT, A).getAmount() == 0 && !lens(PLOT, A).running(),
                "the restored quarry completes one cut and stops with exactly one product");
            test.expect(veto.denied() == 1 && owner.equals(veto.actor()) && !lens(DENIED, A).running()
                && stone(DENIED, -1, A + 4), "a new native veto stops the offline owner's quarry on the first attempt");
            test.expect(denied.get() && Batteries.at(world, x + CLAIM, y, z + B + 5).getAmount() == 0,
                "a new owner-aware claim prevents the transmitter's first payment");
            test.expect(stone(BLOCKED, 0, A + 3) && AtomicForges.at(world, x + BLOCKED, y, z + A + 6).getAmount() == 0,
                "an obstructed transmitter can neither cut the new wall nor reach the forge");
            test.expect(stone(STOP, -1, A + 4) && !lens(STOP, A).running(), "stopped jobs stay stopped when powered");
            test.expect(stone(CHANGED, -1, B + 4) && !lens(CHANGED, B).running(),
                "a missing border cannot redirect a saved quarry into a straight cut");
            for (int dx : List.of(WIDER, MOVED)) test.expect(!lens(dx, B).running() && stone(dx, 0, B + 4),
                "a copied or expanded rig cannot resume at " + dx);
            for (int dx : List.of(STOP, DENIED, BLOCKED)) preserved(dx, A, price);
            for (int dx : COLS) preserved(dx, B, price);
            test.expect(!lens(CLAIM, B).running(), "a denied transmitter needs a fresh Start even if the claim is lifted");
            var blocked = new Vector3i(x + POWER, y, z + A + 6);
            CanisterTests.FORBID.set(blocked);
            var component = ChunkStore.REGISTRY.getData().getComponentType(MiningMachine.ID);
            test.expect(CabinGlueTests.reload(world, pos(POWER, A), component, null),
                "reload the power link under a fresh native use veto on its controller");
            lens(POWER, A).setEnergy(512);
            put(PAUSED - 1, 0, B, "air");
            put(CHANGED, 0, B + 2, WorkArea.MARKER);
            put(WIDER, 0, B - 1, "air");
            test.later(2 * world.getTps(), () -> {
                CanisterTests.FORBID.remove();
                test.expect(!lens(POWER, A).running() && lens(POWER, A).status() == MiningMachine.Status.PROTECTED
                    && lens(POWER, A).getAmount() == 512 && AtomicForges.at(world, x + POWER, y, z + A + 6).getAmount() == 4_096,
                    "receiver Use veto covers a link to its frame and cancels the restored job without payment");
                test.expect(!stone(PAUSED, 0, B + 4) && lens(PAUSED, B).getAmount() == 0
                    && Containers.stacks(lens(PAUSED, B).output()).equals(List.of(new ItemStack(COBBLE))),
                    "lifting the signal releases only the authorized pending cut");
                test.expect(stone(CHANGED, -1, B + 4) && stone(WIDER, 0, B + 4) && stone(DENIED, -1, A + 4)
                    && world.getPlayerRefs().isEmpty(), "restoring the old shape or lifting a veto cannot revive cancelled work");
                test.expect(mill().getAmount() == 0 && mill().input().isEmpty()
                        && Containers.stacks(mill().output()).equals(List.of(new ItemStack("Circuitry_Dust_Steel")))
                        && mill().toggleAlloys() && !mill().powderAlloys(),
                    "one integrated Speed cycle across restart pays 1,900 E for one intact steel dust");
                var drops = new ArrayList<ItemStack>();
                test.expect(ScatterOnBreak.collect(world, pos(10, PRESS - 1),
                    () -> BlockBreaking.shatter(world, x + 10, y, z + PRESS - 1), drops::add)
                    && drops.equals(List.of(new ItemStack(BANK), new ItemStack(SPEED))),
                    "breaking a restored integrated Heart returns exactly one of each ingredient, got " + drops);
                test.later(5, () -> {
                    test.expect(mill().slotsUsed() == 0 && mill().fittedCapacity() == 25_000 && mill().speedFactor() == 1,
                        "both bonuses disappear when the restored Heart is removed");
                    done.run();
                });
            });
        });
    }

    private void preserved(int dx, int dz, int price) {
        var lens = lens(dx, dz);
        test.expect(lens.getAmount() == price && lens.output().isEmpty(),
            "prevented work keeps its power and empty tray at " + dx + "/" + dz + " (" + lens.status() + ")");
    }
}
