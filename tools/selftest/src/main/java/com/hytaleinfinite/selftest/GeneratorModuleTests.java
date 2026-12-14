package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.CompactGenerator;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Two rows of towers test attachment ownership, live fuel changes and canister conservation. */
record GeneratorModuleTests(SelfTest test, World world, int x, int y, int z) {
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final String SPEED = "Circuitry_Speed_Module";
    private static final String EFFICIENCY = "Circuitry_Efficiency_Module";
    private static final String CAP = "Circuitry_Capacitor";
    private static final String FLOUR = "Ingredient_Flour";
    private static final String LAVA = FluidContainers.LAVA;
    private static final String EMPTY = FluidContainers.EMPTY;
    private static final long RESERVE = 250_000;

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(12, this::frames);
        test.step(20, () -> test.expect(mount(3, 1, 2, SPEED, WEST) == null, "no generator sockets while unfolding"));
        int ready = 3 * world.getTps() + 50;
        test.step(ready, this::fit);
        test.step(ready + 10, this::supply);
        test.step(ready + 22, this::working);
        test.step(ready + 32, this::blocked);
        test.step(ready + 42, this::unblocked);
        test.step(ready + 48, this::detached);
        int end = ready + 10 + 8 * world.getTps();
        test.step(end, this::finish);
        return end + 1;
    }

    private void clear() {
        for (int dx = 1; dx <= 12; dx++) {
            for (int dz = 1; dz <= 8; dz++) {
                for (int dy = 1; dy >= 0; dy--) {
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                }
            }
        }
    }

    private void tower(int dx, int dz, String id, Direction face) {
        for (var rotation : RotationTuple.VALUES) {
            if (Blocks.rotate(rotation, 0, 1, 0).y == 1 && Direction.of(Blocks.rotate(rotation, 1, 0, 0)) == face) {
                test.expect(Blocks.place(world, x + dx, y, z + dz, id, rotation), "place " + id + " with sockets facing " + face);
                return;
            }
        }
        test.expect(false, "no upright rotation for " + face);
    }

    private void build() {
        tower(2, 2, CompactGenerators.BIO, EAST);
        tower(6, 2, CompactGenerators.LAVA, SOUTH);
        tower(10, 2, CompactGenerators.LAVA, EAST);
        tower(2, 6, CompactGenerators.BIO, EAST);
        tower(4, 6, CompactGenerators.LAVA, WEST);
        tower(6, 6, CompactGenerators.LAVA, EAST);
        tower(10, 6, CompactGenerators.LAVA, NORTH);
    }

    private CompactGenerator at(int dx, int dz) {
        return CompactGenerators.at(world, x + dx, y, z + dz);
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, UP);
    }

    private Direction mount(int dx, int dy, int dz, String id, Direction face) {
        return ModulePlacement.support(world, x + dx, y + dy, z + dz, id, face);
    }

    private void frames() {
        test.expect(mount(3, 0, 2, SPEED, WEST) == null, "the loose generator base has no module socket");
        for (int dx : new int[] {2, 6, 10}) {
            put(dx, 1, 2, FRAME);
            put(dx, 1, 6, FRAME);
        }
        put(4, 1, 6, FRAME);
    }

    private void install(int dx, int dy, int dz, String id, Direction host) {
        test.expect(mount(dx, dy, dz, id, host) == host
            && Blocks.place(world, x + dx, y + dy, z + dz, id, ModulePlacement.rotation(host)),
            "fit " + id + " at " + dx + "," + dy + "," + dz);
    }

    private void fit() {
        test.expect(mount(1, 0, 2, SPEED, EAST) == null && mount(2, 1, 3, EFFICIENCY, NORTH) == null
            && mount(7, 1, 2, CAP, WEST) == null, "neither the opposite wall nor the front accepts a module");
        install(3, 0, 2, SPEED, WEST);
        install(3, 1, 2, EFFICIENCY, WEST);
        install(6, 0, 3, CAP, NORTH);
        install(6, 1, 3, CAP, NORTH);
        install(3, 0, 6, SPEED, EAST);
        install(7, 0, 6, SPEED, WEST);
        install(10, 1, 5, EFFICIENCY, SOUTH);
        put(2, 0, 8, "Circuitry_Pulverizer");
        put(2, 0, 7, "Circuitry_Item_Pipe");
    }

    private void supply() {
        var bio = at(2, 2);
        test.expect(bio.speedModules() == 1 && bio.efficiencyModules() == 1 && bio.generationRate() == 192
            && Math.abs(bio.burnFactor() - 2.0 / 3) < 1e-6, "the upper efficiency module offsets the lower speed penalty");
        test.expect(at(2, 6).speedModules() == 0 && at(4, 6).speedModules() == 1,
            "only the clicked tower owns a module between opposing sockets");
        PoweredMachines.at(world, x + 2, y, z + 8).setEnergy(10_000);
        var mill = ItemLookup.find(world, x + 2, y, z + 8, UP);
        String routing = PipeInteraction.adjust(world, x + 2, y, z + 7, new BlockHit(SOUTH, 0, 0, .45));
        test.expect("circuitry.routing.pull".equals(routing) && mill != null
            && mill.insert(new ItemStack("Plant_Crop_Wheat_Item", 5), false) == 5,
            "feed five wheat to a pulverizer with an item pipe pulling toward the generator");
        at(4, 6).setEnergy(RESERVE);
        var stack = ItemLookup.find(world, x + 4, y, z + 6, EAST);
        test.expect(stack != null && stack.insert(new ItemStack(LAVA, 5), false) == 5,
            "five sealed canisters enter a single input slot");
        var crop = ItemLookup.find(world, x + 2, y + 1, z + 2, UP);
        test.expect(crop != null && crop.insert(new ItemStack("Ingredient_Dough", 1), true) == 1
            && crop.insert(new ItemStack(LAVA, 1), false) == 0 && crop.insert(new ItemStack(FLOUR, 2), false) == 2,
            "a line can feed flour and dough through the frame");
        test.expect(CompactGenerator.burnTime(new ItemStack("Ingredient_Hay", 1)) == 200
            && CompactGenerator.burnTime(new ItemStack("Ingredient_Dough", 1)) == 270
            && CompactGenerator.burnTime(new ItemStack(FLOUR, 1)) == 160, "processed grain has distinct burn times");
        var bank = at(6, 2);
        test.expect(bank.capacitors() == 2 && bank.fittedCapacity() == 4_250_000 && bank.outputLimit() == 5_024,
            "both sockets turn with the generator");
        bank.setEnergy(4_000_000);
        var restored = CompactGenerator.CODEC.decode(CompactGenerator.CODEC.encode(bank, new ExtraInfo()), new ExtraInfo());
        test.expect(restored != null && restored.capacitors() == 0 && restored.fittedCapacity() == RESERVE
            && restored.getAmount() == 4_000_000, "a save carries the charge without permanently enlarging the controller");
        var lower = EnergyLookup.find(world, x + 6, y, z + 2, WEST);
        var upper = EnergyLookup.find(world, x + 6, y + 1, z + 2, UP);
        test.expect(lower != null && upper != null && lower.insert(100, false) == 0 && lower.extract(4_000, false) == 4_000
            && upper.extract(2_000, false) == 1_024 && upper.extract(1, false) == 0,
            "capacitors expand one shared export limit without accepting a charge");
        put(6, 1, 3, "air");
        put(6, 0, 3, "air");
        for (int dx : new int[] {6, 10}) {
            var fluid = FluidLookup.find(world, x + dx, y + 1, z + 6, UP);
            test.expect(fluid != null && fluid.insert("Lava", 100, false) == 100, "give tower " + dx + " exactly one burn");
        }
        var g = at(10, 2);
        g.setEnergy(RESERVE);
        var inlet = FluidLookup.find(world, x + 10, y, z + 2, WEST);
        var slot = ItemLookup.find(world, x + 10, y + 1, z + 2, UP);
        test.expect(inlet != null && inlet.insert("Lava", 2_001, false) == 2_001 && slot != null
            && slot.insert(new ItemStack(FluidContainers.WATER, 1), false) == 0
            && slot.insert(new ItemStack(EMPTY, 1), false) == 0 && slot.insert(new ItemStack(FLOUR, 1), false) == 0
            && slot.insert(new ItemStack(LAVA, 3), true) == 3 && g.fuel().isEmpty()
            && slot.insert(new ItemStack(LAVA, 3), false) == 3 && slot.extract(1, item -> true, false) == null,
            "only sealed lava goes in and automation cannot take it back");
    }

    private static CompactGenerator saved(CompactGenerator tower) {
        var copy = CompactGenerator.CODEC.decode(CompactGenerator.CODEC.encode(tower, new ExtraInfo()), new ExtraInfo());
        copy.copySettingsFrom(tower);
        return copy;
    }

    private static int count(ItemStack stack, String id) {
        return !ItemStack.isEmpty(stack) && id.equals(stack.getItemId()) ? stack.getQuantity() : 0;
    }

    private static boolean cans(CompactGenerator g, int input, int output) {
        return count(g.fuel().getItemStack((short) 0), LAVA) == input && count(g.returns().getItemStack((short) 0), EMPTY) == output;
    }

    private void working() {
        var stack = at(4, 6);
        var pickup = ItemLookup.find(world, x + 4, y + 1, z + 6, UP);
        test.expect(stack.fluidAmount() == 4_000 && cans(stack, 1, 4) && pickup != null
            && count(pickup.extract(16, FluidContainers::empty, false), EMPTY) == 4 && cans(stack, 1, 0),
            "four empties stack for collection through the frame and the fifth stays sealed");
        var bio = at(2, 2);
        test.expect(bio.generating() && bio.getAmount() % 192 == 0 && bio.burningShare() > .98
            && count(bio.fuel().getItemStack((short) 0), FLOUR) == 1 && "On".equals(Blocks.state(world, x + 3, y + 1, z + 2)),
            "one flour powers the upgraded generator and lights the upper module");
        var saved = saved(bio);
        test.expect(saved.speedModules() == 0 && saved.burningShare() == bio.burningShare()
            && saved.burning() > 158 && saved.fuelLeft() > 318, "reload keeps the paid recipe without baking in upgrades");
        put(3, 1, 2, "air");
        var bank = at(6, 2);
        var stored = saved(bank);
        test.expect(bank.capacitors() == 0 && bank.getAmount() == 3_994_976 && stored.getAmount() == bank.getAmount()
            && stored.fittedCapacity() == RESERVE && stored.isFull() && stored.outputLimit() == 1_024,
            "unplugging and reloading retain the excess reserve without the output bonus");
        test.expect(bank.fluidPort(null).insert("Lava", 100, false) == 100, "queue fuel while above the fitted capacity");
        var g = at(10, 2);
        test.expect(cans(g, 2, 1) && g.fluidAmount() == 3_001 && g.burning() == 0,
            "the first canister empties but 999 mB of room cannot accept the second");
        var empty = new ItemStack(EMPTY, 1);
        g.returns().setItemStackForSlot((short) 0, empty.withQuantity(empty.getItem().getMaxStack()), false);
        test.expect(g.extract(1, false) == 1, "start a charge to make more room for lava");
    }

    private void blocked() {
        var g = at(10, 2);
        int max = new ItemStack(EMPTY, 1).getItem().getMaxStack();
        test.expect(cans(g, 2, max) && g.fluidAmount() == 2_901 && g.isFull(), "a blocked return prevents spending a canister");
        var port = ItemLookup.find(world, x + 10, y, z + 2, SOUTH);
        test.expect(port != null && count(port.extract(max, FluidContainers::empty, true), EMPTY) == max && cans(g, 2, max)
            && count(port.extract(max, FluidContainers::empty, false), EMPTY) == max,
            "a return line previews and then withdraws the full stack of empties");
        var bio = at(2, 2);
        test.expect(bio.speedModules() == 1 && bio.efficiencyModules() == 0 && bio.burning() > 85 && bio.burning() < 89,
            "detaching efficiency adjusts the unspent flour without lighting the spare");
        install(3, 1, 2, EFFICIENCY, WEST);
        test.later(4, () -> {
            test.expect(at(2, 2).efficiencyModules() == 1, "the upper frame accepts its module again");
            put(2, 1, 2, "air");
        });
    }

    private void unblocked() {
        var g = at(10, 2);
        var saved = saved(g);
        test.expect(cans(g, 1, 1) && cans(saved, 1, 1) && saved.fluidAmount() == 3_901 && saved.burning() == g.burning(),
            "one reloadable canister transfer follows the return pickup");
        var copy = g.clone();
        copy.returns().removeItemStackFromSlot((short) 0);
        copy.fuel().removeItemStackFromSlot((short) 0);
        test.expect(cans(g, 1, 1), "cloned canister slots are independent");
        put(10, 0, 2, "air");
        var bio = at(2, 2);
        test.expect(!Assemblies.isReady(world, x + 2, y, z + 2) && bio.speedModules() == 0 && !bio.generating()
            && bio.burning() > 155 && bio.getAmount() > 0, "folding releases upgrades and pauses the current flour");
        test.expect(Blocks.isClear(Blocks.type(world, x + 3, y + 1, z + 2))
            && !Blocks.isClear(Blocks.type(world, x + 3, y, z + 2)), "only the fitting on the removed frame comes off");
        put(2, 1, 2, FRAME);
    }

    private void detached() {
        int full = 0, empty = 0;
        var store = world.getEntityStore().getStore();
        for (var ref : DroppedItems.within(world, new Vector3d(x + 8, y - 3, z), new Vector3d(x + 12, y + 3, z + 4))) {
            var item = store.getComponent(ref, ItemComponent.getComponentType());
            if (item != null) {
                full += count(item.getItemStack(), LAVA);
                empty += count(item.getItemStack(), EMPTY);
            }
        }
        test.expect(full == 1 && empty == 1, "breaking a controller releases exactly the two waiting canisters");
    }

    private void finish() {
        var milled = at(2, 6);
        test.expect(PoweredMachines.at(world, x + 2, y, z + 8).contents().isEmpty() && milled.generating()
            && milled.burning() > 150 && milled.getAmount() > 0,
            "the pipe delivers the milled flour and starts its longer burn automatically");
        var bank = at(6, 2);
        test.expect(bank.fluidAmount() == 100 && bank.getAmount() == 3_994_976 && !bank.generating(),
            "the smaller reserve blocks ignition until enough energy has gone out");
        var fast = at(6, 6);
        var lean = at(10, 6);
        long plain = 6L * world.getTps() * 128;
        test.expect(fast.getAmount() == Math.round(plain / 1.2) && !fast.generating() && fast.burning() == 0,
            "one speed module burns a single lava charge faster with the expected yield");
        test.expect(lean.getAmount() == Math.round(plain * 1.2) && !lean.generating() && lean.burning() == 0,
            "one efficiency module increases yield without requiring external power");
        var bio = at(2, 2);
        test.expect(bio.generating() && bio.speedModules() == 1 && bio.efficiencyModules() == 0
            && count(bio.fuel().getItemStack((short) 0), FLOUR) == 1, "refitting the frame resumes the same flour with one module");
    }
}
