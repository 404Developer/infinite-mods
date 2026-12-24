package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.ConnectedBlocksUtil;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.fluid.FluidAttachment;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.fluid.FluidPump;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.signals.LeverInteraction;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Follow one bucket from a source through two pipe runs into a working centrifuge. */
record FluidTests(SelfTest test, World world, int x, int y, int z) {
    private static final String PIPE = "Circuitry_Fluid_Pipe";
    private static final String TANK = "Circuitry_Fluid_Tank";
    private static final String COPPER = "Circuitry_Concentrate_Copper";
    private static final String CRYSTAL = "Circuitry_Crystal_Copper";
    private static final String DUST = "Circuitry_Dust_Small_Gold";

    int schedule(int start) {
        test.step(0, this::clear);
        test.step(start, this::build);
        test.step(start + 5, this::charge);
        test.step(start + 18, this::lowPower);
        test.step(start + 23, this::pause);
        test.step(start + 38, this::resume);
        test.step(start + 55, this::stack);
        test.step(start + 63, this::pull);
        test.step(start + 75, this::blocked);
        test.step(start + 88, this::cut);
        test.step(start + 101, this::rejoin);
        test.step(start + 114, this::fillPump);
        // Give the assembled centrifuge time to finish its rotor test.
        test.step(start + 188, this::connect);
        test.step(start + 210, this::load);
        test.step(start + 223, this::startSpin);
        test.step(start + 241, this::interrupted);
        test.step(start + 250, this::fullPump);
        test.step(start + 265, this::removeSource);
        test.step(start + 280, this::restoreSource);
        test.step(start + 295, () -> test.expect(water(pump(), 16_000) && power().getAmount() == 0,
            "restoring the source pays for exactly the last bucket"));
        test.step(start + 360, this::wet);
        test.step(start + 450, this::dry);
        test.step(start + 470, this::branch);
        test.step(start + 500, this::shared);
        test.step(start + 516, this::boost);
        test.step(start + 538, this::boosted);
        return start + 539;
    }

    private static boolean water(FluidPort port, int amount) {
        return port != null && port.amount() == amount && (amount == 0 ? "" : "Water").equals(port.fluid());
    }

    private static <T> T saved(Codec<T> codec, T value) {
        return codec.decode(codec.encode(value, new ExtraInfo()), new ExtraInfo());
    }

    private void clear() {
        // Both the blocks and the independent fluid layer survive between server runs.
        for (int i = 0; i <= 6; i++) {
            for (int h = -1; h <= 1; h++) {
                Blocks.place(world, x + i, y + h, z, "air", UP);
                Fluids.set(world, x + i, y + h, z, null, 0);
            }
        }
        Blocks.place(world, x, y, z + 1, "air", UP);
        Blocks.place(world, x + 2, y, z + 1, "air", UP);
    }

    private FluidPort pump() { return FluidLookup.find(world, x, y, z, EAST); }
    private FluidPort tank() { return FluidLookup.find(world, x + 3, y, z, WEST); }
    private FluidPort upper() { return FluidLookup.find(world, x + 3, y + 1, z, UP); }
    private FluidPort attachment() { return FluidLookup.find(world, x + 5, y, z, WEST); }
    private EnergyStorage power() { return EnergyLookup.find(world, x, y, z, UP); }
    private EnergyStorage rotor() { return EnergyLookup.find(world, x + 6, y + 1, z, UP); }
    private ItemPort trays() { return ItemLookup.find(world, x + 6, y + 1, z, UP); }

    private void state(int i, String expected) {
        String actual = Blocks.state(world, x + i, y, z);
        test.expect(expected.equals(actual), "fluid line at x+" + i + " expected " + expected + ", got " + actual);
    }

    /** Run the same connected-block placement that a player uses, before the next world tick. */
    private void pipe(int i) {
        test.place(x + i, y, z, PIPE, UP);
        ConnectedBlocksUtil.setConnectedBlockAndNotifyNeighbors(
            world.getChunkStore(), BlockType.getAssetMap().getIndex(PIPE), RotationTuple.NONE,
            new Vector3i(0, 1, 0), new Vector3i(x + i, y, z),
            Blocks.sectionRef(world, x + i, y, z), Blocks.section(world, x + i, y, z));
    }

    private void build() {
        // Pump, two pipes, stacked tanks, space for a pipe, attachment, centrifuge with piston.
        // The lowering intake must not find natural water beneath the test source.
        Blocks.place(world, x, y - 2, z, "Rock_Stone", UP);
        Fluids.set(world, x, y - 2, z, null, 0);
        test.place(x, y, z, "Circuitry_Fluid_Pump", UP);
        test.place(x, y, z + 1, "Signals_Lever", UP);
        test.place(x + 3, y, z, TANK, UP);
        test.place(x + 3, y + 1, z, TANK, UP);
        test.place(x + 6, y, z, "Circuitry_Centrifuge", UP);
        test.place(x + 6, y + 1, z, "Circuitry_Piston", UP);
        test.place(x + 5, y, z, "Circuitry_Fluid_Attachment", UP);
        test.expect(Fluids.set(world, x, y - 1, z, "Water_Source", 1), "place still water immediately below the pump");
        pipe(1);
        state(1, "Pipe16");
        pipe(2);
        state(1, "Pipe48");
        state(2, "Pipe48");
    }

    private void charge() {
        for (Direction side : Direction.ALL) {
            FluidPort port = FluidLookup.find(world, x, y, z, side);
            test.expect(water(port, 0) && port.capacity() == 16_000 && port.canInsert() && port.canExtract()
                && port.insert("Water", 1, true) == 1 && port.amount() == 0 && port.insert("Water", 1, false) == 1
                && pump().extract("Water", 1, false) == 1, "the pump shares one reservoir in both directions on " + side);
        }
        test.expect(water(tank(), 0) && tank().capacity() == 256_000 && tank().canInsert() && tank().canExtract(),
            "a placed tank holds 256 buckets");
        EnergyStorage energy = power();
        test.expect(energy != null && energy.getCapacity() == 20_000 && energy.insert(5_000, true) == 1_000
            && energy.getAmount() == 0 && energy.insert(511, false) == 511, "charge the pump one unit short of a stroke");
    }

    private void lowPower() {
        test.expect(power().getAmount() == 511 && water(pump(), 0), "511 E cannot collect a partial bucket");
        test.expect(LeverInteraction.use(world, x, y, z + 1), "switch on the pump's stop signal");
    }

    private void pause() {
        test.expect(SignalInputs.level(world, x, y, z) == 15 && power().insert(1, false) == 1,
            "the pump receives the signal before it has enough power");
    }

    private void resume() {
        test.expect(Blocks.type(world, x, y, z).getAmbientSoundEventId() == null, "the paused pump is silent");
        test.expect(water(pump(), 0) && power().getAmount() == 512, "a powered pump spends nothing while paused");
        test.expect(LeverInteraction.use(world, x, y, z + 1), "release the pump");
        test.when(() -> pump().amount() > 0, 12, () -> {
            state(0, "Running");
            BlockType running = Blocks.type(world, x, y, z);
            test.expect("SFX_Circuitry_Fluid_Pump".equals(running.getAmbientSoundEventId())
                && running.getAmbientSoundEventIndex() >= 0, "a running pump has a loaded sound loop");
            test.expect(water(pump(), 1_000) && power().getAmount() == 0, "one pump stroke costs 512 E");
        });
    }

    private void stack() {
        test.expect(Blocks.type(world, x, y, z).getAmbientSoundEventId() == null, "an unpowered pump stops its sound loop");
        var below = Fluids.fluid(world, x, y - 1, z);
        test.expect(Fluids.isSource(below) && Fluids.isWater(below), "the pump leaves the water source intact");
        test.expect(water(pump(), 1_000) && water(tank(), 0), "unmarked pipes leave the bucket in the pump");
        test.expect(upper().insert("Lava", 1_000, false) == 1_000, "fill the top tank with another fluid");
    }

    private String use(int i, Direction side) {
        return PipeInteraction.adjust(world, x + i, y, z, new BlockHit(side, .45 * side.dx, .45 * side.dy, .45 * side.dz));
    }

    private void pull() {
        test.expect(water(upper(), 0) && "Lava".equals(tank().fluid()) && tank().amount() == 1_000,
            "stacked tanks drain downwards without a pipe");
        state(3, "Lava1");
        test.expect("circuitry.fluidRouting.pull".equals(use(1, WEST)), "mark the pipe end beside the pump for extraction");
        FluidPipe inlet = FluidPipe.at(world, x + 1, y, z);
        FluidPipe outlet = FluidPipe.at(world, x + 2, y, z);
        var mode = BlockSides.energy(world, x, y, z, EAST);
        test.expect(use(0, NORTH) == null && inlet.pulls(WEST)
            && "circuitry.routing.closed".equals(use(0, EAST)) && !inlet.open(WEST) && inlet.open(EAST)
            && "circuitry.fluidRouting.deliver".equals(use(0, EAST)) && inlet.open(WEST) && !inlet.pulls(WEST)
            && "circuitry.fluidRouting.pull".equals(use(0, EAST)) && inlet.pulls(WEST)
            && BlockSides.energy(world, x, y, z, EAST) == mode,
            "the pump can close and restore its extraction ring without affecting power or the next joint");
        test.expect("circuitry.fluidRouting.pull".equals(use(3, WEST)) && outlet.pulls(EAST)
            && "circuitry.routing.closed".equals(use(2, EAST)) && !outlet.open(EAST)
            && "circuitry.fluidRouting.deliver".equals(use(3, WEST)) && outlet.open(EAST) && !outlet.pulls(EAST)
            && outlet.open(WEST) && inlet.pulls(WEST),
            "the tank and pipe share a single delivery, pull and disconnect cycle");
    }

    private void blocked() {
        state(1, "Pull48");
        test.expect(BlockFrames.of(world).frame(x + 1, y, z) == 49.5f, "only the pump end shows a pull band");
        test.expect(water(pump(), 1_000) && "Lava".equals(tank().fluid()) && tank().amount() == 1_000,
            "the extracting pipe leaves both fluids untouched when they cannot mix");
        FluidPort port = FluidLookup.find(world, x + 3, y, z, null);
        test.expect(port != null && port.extract("Lava", 1_000, false) == 1_000 && water(tank(), 0)
            && port.insert("Water", 255_875, false) == 255_875, "drain the whole tank and leave only 125 mB of space");
    }

    private void cut() {
        test.expect(water(tank(), 256_000) && water(pump(), 875), "only the 125 mB that fit left the pump");
        state(3, "Fill8");
        test.expect("circuitry.routing.closed".equals(TransportTests.wrenchFromAbove(world, x + 1, y, z, EAST, .4)),
            "a wrench click cuts the fluid joint without changing the pump end");
        test.expect(tank().extract("Water", 255_875, false) == 255_875, "remove just the water used to fill the tank");
    }

    private void rejoin() {
        state(1, "Pull16");
        state(2, "Pipe32");
        test.expect(water(tank(), 125) && water(pump(), 875), "a closed joint holds back the remaining water");
        FluidPipe pipe = saved(FluidPipe.CODEC, FluidPipe.at(world, x + 1, y, z));
        test.expect(pipe.pulls(WEST) && !pipe.open(EAST), "the pull band and wrench cut survive a save");
        FluidTank tank = saved(FluidTank.CODEC, FluidTank.at(world, x + 3, y, z));
        test.expect(water(tank.fluidPort(null), 125), "the saved tank retains the partial delivery");
        test.expect("circuitry.routing.open".equals(TransportTests.wrenchFromAbove(world, x + 2, y, z, WEST, .1)),
            "a wrench click rejoins from across the cut without changing the tank end");
        test.when(() -> pump().amount() < 875, 8, () ->
            test.expect(water(pump(), 375) && water(tank(), 625), "the first full pull moves exactly 500 mB"));
    }

    private void fillPump() {
        test.expect(water(pump(), 0) && water(tank(), 1_000), "the rejoined line delivers the original bucket exactly once");
        test.expect("circuitry.routing.closed".equals(use(1, WEST)), "a pump end switches straight from extraction to off");
        test.later(2, () -> state(1, "Pipe32"));
        // Leave one stroke in reserve to test the room and source checks independently.
        EnergyStorage energy = power();
        for (int i = 0; i < 17; i++) {
            energy.insert(512, false);
        }
        test.expect(energy.getAmount() == 17 * 512, "the pump has power for seventeen more buckets");
        test.later(30, () -> test.expect(water(pump(), 4_000) && power().getAmount() == 13 * 512,
            "a powered pump fills four buckets in one second"));
    }

    private void fullPump() {
        test.expect(water(pump(), 16_000) && power().getAmount() == 512, "a full pump stops spending power at sixteen buckets");
        FluidPump kept = saved(FluidPump.CODEC, FluidPump.at(world, x, y, z));
        test.expect(kept.getAmount() == 512 && water(kept.fluidPort(null), 16_000), "the saved pump retains water and charge");
        test.expect(pump().extract("Water", 1, false) == 1, "free one millibucket in the pump");
    }

    private void removeSource() {
        test.expect(water(pump(), 15_999) && power().getAmount() == 512, "a stroke needs room for a whole bucket");
        test.expect(Fluids.set(world, x, y - 1, z, null, 0) && pump().extract("Water", 999, false) == 999,
            "remove the source and free the rest of the bucket");
    }

    private void restoreSource() {
        test.expect(water(pump(), 15_000) && power().getAmount() == 512, "the pump cannot draw from an empty cell");
        test.expect(Fluids.set(world, x, y - 1, z, "Water_Source", 1), "restore the pump's source");
    }

    private void connect() {
        state(5, "Linked");
        FluidPort inlet = attachment();
        test.expect(inlet != null && inlet.canInsert() && !inlet.canExtract() && inlet.capacity() == 16_000
            && inlet.insert("Lava", 1, false) == 0 && inlet.insert("Water", 20_000, true) == 16_000 && water(inlet, 0),
            "the attachment accepts only water and a simulated fill leaves all sixteen buckets free");
        pipe(4);
        state(4, "Pipe48");
        test.expect("circuitry.routing.closed".equals(use(4, EAST))
            && "circuitry.fluidRouting.deliver".equals(use(4, EAST)), "the attachment cycles through off and delivery only");
        test.expect("circuitry.routing.closed".equals(use(5, WEST))
            && "circuitry.fluidRouting.deliver".equals(use(4, EAST)), "the input-only attachment also controls its joint");
        test.expect("circuitry.fluidRouting.pull".equals(use(4, WEST)), "the opposite end draws from the tank");
    }

    private void load() {
        state(5, "Ready");
        test.expect(water(tank(), 0) && water(attachment(), 1_000) && attachment().extract("Water", 1, false) == 0,
            "one bucket reaches the attachment and cannot be pulled back out");
        FluidAttachment kept = saved(FluidAttachment.CODEC, FluidAttachment.at(world, x + 5, y, z));
        test.expect(water(kept.fluidPort(null), 1_000), "the attachment retains its water after a save");
        test.expect(trays() != null && trays().insert(new ItemStack(COPPER, 1), false) == 1,
            "load copper concentrate through the assembled centrifuge's piston");
    }

    private void startSpin() {
        test.expect(water(attachment(), 1_000) && rotor().getAmount() == 0 && rotor().insert(512, false) == 512,
            "the unpowered centrifuge saves its water until it can work");
    }

    private void interrupted() {
        test.expect(rotor().getAmount() == 0 && water(attachment(), 1_000) && trays().extract(1, s -> true, true) == null,
            "running out of power after twelve ticks spends no water and produces no crystals");
        recharge();
    }

    private void recharge() {
        EnergyStorage energy = rotor();
        for (int i = 0; i < 20; i++) {
            energy.insert(512, false);
        }
        test.expect(energy.getAmount() == 10_000, "charge the centrifuge through its piston");
    }

    private void take(String item, int expected) {
        ItemStack made = trays().extract(64, s -> item.equals(s.getItemId()), false);
        test.expect(made != null && made.getQuantity() == expected, "centrifuge yields " + expected + " " + item
            + " (got " + (made == null ? 0 : made.getQuantity()) + ")");
    }

    private void wet() {
        test.expect(water(attachment(), 0) && rotor().getAmount() == 10_000 - (75 * 64 - 512),
            "the interrupted wet job consumes one bucket and exactly 4,800 E in total");
        state(5, "Linked");
        take(CRYSTAL, 2);
        test.expect(trays().extract(1, s -> true, true) == null, "wet separation leaves no secondary dust");
        recharge();
        test.expect(trays().insert(new ItemStack(COPPER, 1), false) == 1, "repeat with an empty attachment still fitted");
    }

    private void dry() {
        test.expect(water(attachment(), 0) && rotor().getAmount() == 10_000 - 50 * 64,
            "without water the same centrifuge falls back to the 75-tick dry job");
        take(CRYSTAL, 1);
        take(DUST, 3);
        test.expect(trays().extract(1, s -> true, true) == null, "both dry products are delivered only once");
    }

    private void branch() {
        test.expect("circuitry.routing.closed".equals(use(4, WEST))
            && "circuitry.fluidRouting.deliver".equals(use(4, WEST)), "a tank cycles from extraction through off to delivery");
        test.place(x + 2, y, z + 1, TANK, UP);
        test.expect(pump().extract("Water", 14_000, false) == 14_000 && "circuitry.fluidRouting.deliver".equals(
            TransportTests.wrenchFromAbove(world, x + 1, y, z, WEST, .1)) && "circuitry.fluidRouting.pull".equals(
            TransportTests.wrenchFromAbove(world, x + 1, y, z, WEST, .1)), "a closed pump cycles through delivery back to extraction");
    }

    private void shared() {
        state(2, "Pipe56");
        FluidPort branch = FluidLookup.find(world, x + 2, y, z + 1, NORTH);
        test.expect(water(pump(), 0) && water(tank(), 1_000) && water(branch, 1_000) && water(attachment(), 0),
            "both tanks get two turns and the unmarked line sends nothing on to the attachment");
        test.place(x + 2, y + 1, z, "Circuitry_Pipe_Booster", DOWN);
    }

    private void boost() {
        var booster = EnergyLookup.find(world, x + 2, y + 1, z, UP);
        test.expect(booster != null && booster.insert(96, false) == 96 && tank().insert("Water", 99_000, false) == 99_000
            && "circuitry.fluidRouting.pull".equals(use(2, EAST)), "power a booster against a fluid extraction joint");
    }

    private void boosted() {
        var booster = EnergyLookup.find(world, x + 2, y + 1, z, UP);
        var branch = FluidLookup.find(world, x + 2, y, z + 1, NORTH);
        test.expect(water(branch, 101_000) && water(tank(), 0) && booster.getAmount() == 32,
            "two successful pulls move 100 buckets for 64 E and the empty source costs nothing, received "
                + branch.amount() + " mB with " + booster.getAmount() + " E left");
        Blocks.place(world, x + 2, y + 1, z, "air", UP);
    }

    void handFill(PretendPlayer visitor) {
        var ref = visitor.ref().getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        short slot = bar.getActiveSlot();
        var hand = bar.getInventory();
        var before = hand.getItemStack(slot);
        var pos = new Vector3i(x + 3, y + 1, z);
        visitor.stand(x + 3.5, y + 1, z + 2.5);
        hand.setItemStackForSlot(slot, new ItemStack(FluidContainers.WATER), false);
        test.expect(water(upper(), 0) && StorageUse.use(world, ref, pos, false)
            && water(upper(), 1000) && FluidContainers.empty(hand.getItemStack(slot))
            && StorageUse.use(world, ref, pos, false) && water(upper(), 0)
            && "Water".equals(FluidContainers.fluid(hand.getItemStack(slot))),
            "the stationary tank can fill and return a canister before the next gravity drain");
        hand.setItemStackForSlot(slot, new ItemStack(LiquidMeasure.WATER), false);
        test.expect(StorageUse.use(world, ref, pos, false) && water(upper(), 1000)
            && LiquidMeasure.empty(hand.getItemStack(slot)) && StorageUse.use(world, ref, pos, false)
            && water(upper(), 0) && LiquidMeasure.WATER.equals(hand.getItemStack(slot).getItemId()),
            "a regular water bucket also transfers exactly one bucket both ways");
        hand.setItemStackForSlot(slot, FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), "MosshornMilk"), false);
        test.expect(StorageUse.use(world, ref, pos, false) && upper().amount() == 1_000
            && "MosshornMilk".equals(upper().fluid()) && FluidContainers.empty(hand.getItemStack(slot))
            && StorageUse.use(world, ref, pos, false) && upper().amount() == 0
            && "MosshornMilk".equals(FluidContainers.fluid(hand.getItemStack(slot))),
            "the stationary tank accepts and returns a labelled Mosshorn Milk sample");
        hand.setItemStackForSlot(slot, before, false);
    }
}
