package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.meta.state.LaunchPad;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.List;

/** Start a Dig after an actual process restart. No simulated player joins the second process. */
final class FixtureRestartTests {
    private final SelfTest test;
    private final World world;
    private final Rig pad, trap, coop, note, button, dry, wet, battery, tank, plain, tuned;
    private final List<Rig> rigs;

    FixtureRestartTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        var catalogue = new ConstructionCatalogueTests(test, world, x, z);
        pad = catalogue.new Rig(10, "Portal_Device", y);
        trap = catalogue.new Rig(11, "Tool_Fishing_Trap", y);
        coop = catalogue.new Rig(12, CoopFixtureTests.ID, y);
        note = catalogue.new Rig(13, "Signals_Note_Block", y);
        button = catalogue.new Rig(14, "Signals_Button", y);
        dry = catalogue.new Rig(15, KineticTank.BLOCK, y);
        wet = catalogue.new Rig(16, KineticTank.BLOCK, y);
        battery = catalogue.new Rig(17, "Circuitry_Battery", y);
        tank = catalogue.new Rig(18, "Circuitry_Fluid_Tank", y);
        plain = catalogue.new Rig(19, "Launchpad", y);
        tuned = new ConstructionCatalogueTests(test, world, x, z + 6).new Rig(19, "Launchpad", y);
        rigs = List.of(pad, trap, coop, note, button, dry, wet, battery, plain, tuned, tank);
    }

    private long tone() { return BlockPos.pack(note.px, note.py, note.pz); }

    private boolean installed(Rig rig) {
        return Blocks.withoutState(Blocks.type(world, rig.px, rig.py, rig.pz)) == BlockType.getAssetMap().getAsset(rig.id)
            && rig.placer().input().isEmpty() && rig.placer().getAmount() == 0;
    }

    void prepare(PretendPlayer builder, Runnable next) {
        // The last breaker has no builder. It must leave a hand-placed tank alone even after reload.
        rigs.forEach(rig -> rig.build(builder, rig != tank));
        test.later(6, () -> {
            rigs.forEach(Rig::frame);
            test.when(() -> rigs.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> {
                test.expect(rigs.stream().allMatch(Rig::ready), "all " + rigs.size() + " Dig heads assembled before shutdown");
                for (var rig : rigs) {
                    if (rig == battery || rig == tank) {
                        test.expect(HandFixtureTests.place(builder, rig)
                                && builder.ref().getUuid().equals(HandFixtureTests.owner(world, rig)),
                            "native placement records the builder before shutdown for " + rig.id);
                    } else if (rig != trap && rig != coop) rig.supply();
                }
                placeAttendedCoop(next);
            });
        });
    }

    /** The freight test moves the operator away. Wait for the paid stroke, even after a temporary refusal. */
    private void placeAttendedCoop(Runnable next) {
        boolean[] denied = {false};
        var gate = MachinePermissions.register(c -> {
            if (c.world() != world || c.x() != coop.px || c.y() != coop.py || c.z() != coop.pz
                    || c.kind() != MachinePermissions.Kind.PLACE) return MachinePermissions.Decision.PASS;
            denied[0] = true;
            return MachinePermissions.Decision.DENY;
        });
        coop.supply();
        test.later(4 * world.getTps(), () -> {
            gate.close();
            test.expect(denied[0] && Blocks.type(world, coop.px, coop.py, coop.pz) == BlockType.EMPTY
                    && coop.placer().getAmount() == 400
                    && new ItemStack(coop.id).equals(coop.placer().input().getItemStack((short) 0)),
                "a temporary coop refusal keeps the stock and the full cost");
            test.when(() -> installed(coop), 8 * world.getTps(), () -> {
                test.expect(installed(coop), "the operator stays beside the coop until one paid installation completes · "
                    + coop.placer().status() + " " + coop.placer().getAmount() + " E");
                next.run();
            });
        });
    }

    void arm() {
        var voice = SignalFittings.voice(note.id);
        test.expect(installed(note) && voice != null && voice.restore(world, tone(), 7),
            "tune the installed note block before saving the lanes");
        var tank = KineticTank.at(world, wet.px, wet.py, wet.pz);
        test.expect(installed(wet) && tank != null && tank.fluidPort(null).insert("Water", 1_307, false) == 1_307,
            "load only the second of two isolated tanks before shutdown");
        var device = BlockModule.getBlockEntity(world, tuned.px, tuned.py, tuned.pz);
        if (test.expect(installed(tuned) && device != null && device.isValid(), "configure only the second paid Launchpad")) {
            device.getStore().replaceComponent(device, LaunchPad.getComponentType(), new LaunchPad(-7, 19, 0, true));
            BlockEntities.markChanged(world, tuned.px, tuned.py, tuned.pz);
        }
        // Let the native farming system credit this trap on reload.
        trap.supply();
    }

    // Loading a farm block credits elapsed time before the first machine tick.
    // Check the original stamp, so a lost origin cannot pass as progress protection.
    private <T extends Component<ChunkStore>> boolean trapClock(ComponentType<ChunkStore, T> type, boolean loaded) {
        var ref = BlockModule.getBlockEntity(world, trap.px, trap.py, trap.pz);
        if (type == null || ref == null || !ref.isValid()) return false;
        var origin = ref.getStore().getComponent(ref, type);
        var farm = ref.getStore().getComponent(ref, FarmingBlock.getComponentType());
        if (origin == null || farm == null || farm.getLastTickGameTime() == null) return false;
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var saved = codec.encode(origin, new ExtraInfo()).asDocument();
        if (!saved.containsKey("Builder") || !saved.containsKey("Started")) return false;
        var started = Codec.INSTANT.decode(saved.get("Started"), new ExtraInfo());
        return loaded ? farm.getLastTickGameTime().isAfter(started) && farm.getGrowthProgress() > 0
            : farm.getLastTickGameTime().equals(started) && farm.getGrowthProgress() == 0;
    }

    private boolean trapClock(boolean loaded) {
        return trapClock(ChunkStore.REGISTRY.getData().getComponentType("CircuitryFixtureOrigin"), loaded);
    }

    void saving() {
        test.expect(trapClock(false), "the unbaited trap has its original clock and no progress before shutdown");
        for (var rig : rigs) test.expect(installed(rig) && rig.breaker().getAmount() == 0
            && rig.breaker().output().isEmpty(), "save the original fixture without arming Dig · " + rig.id);
    }

    private boolean containsWater() {
        var tank = KineticTank.at(world, wet.px, wet.py, wet.pz);
        return tank != null && tank.storedAmount() == 1_307 && "Water".equals(tank.fluidPort(null).fluid());
    }

    private boolean configured() {
        var value = BlockEntities.get(LaunchPad.getComponentType(), world, tuned.px, tuned.py, tuned.pz);
        return value != null && value.getVelocityX() == -7 && value.getVelocityY() == 19
            && value.getVelocityZ() == 0 && value.isPlayersOnly();
    }

    void resume() {
        var builder = HandFixtureTests.owner(world, battery);
        test.expect(builder != null && builder.equals(HandFixtureTests.owner(world, tank)),
            "both hand-placed fixtures retain their matching owner after restart");
        test.expect(containsWater(), "exactly 1,307 mB survive the saved section before unattended Dig");
        test.expect(configured(), "the second Launchpad reloads with the original launch settings");
        test.expect(trapClock(true), "the native farm credited the saved trap on load and retained the original stamp");
        for (var rig : rigs) {
            if (test.expect(installed(rig) && rig.ready(), "load a paid fixture before the new Dig · " + rig.id))
                rig.breaker().setEnergy(5240);
        }
        test.later(4 * world.getTps(), () -> {
            for (var rig : List.of(pad, button, dry, battery, plain)) {
                var drops = Containers.stacks(rig.breaker().output());
                test.expect(Blocks.type(world, rig.px, rig.py, rig.pz) == BlockType.EMPTY
                    && rig.breaker().getAmount() == 0 && drops.equals(List.of(new ItemStack(rig.id))),
                    "offline Dig returns exactly one untouched fixture after restart · " + rig.id + " · "
                        + rig.breaker().status() + " " + drops);
            }
            for (var rig : List.of(trap, coop, note, wet, tank, tuned)) test.expect(installed(rig) && rig.breaker().getAmount() == 5240
                && rig.breaker().output().isEmpty(), "offline Dig preserves protected fixture after restart · " + rig.id);
            test.expect(configured(), "an offline Dig retains every saved Launchpad control");
            test.expect(containsWater(), "the original 1,307 mB stay in the full section after offline Dig");
            test.expect(trapClock(true), "Dig keeps the earned fishing time and original placement after restart");
            var voice = SignalFittings.voice(note.id);
            test.expect(voice != null && voice.pitch(world, tone()) == 7 && world.getPlayerRefs().isEmpty(),
                "the saved tuning survives an unattended cut without a player joining");
        });
    }
}
