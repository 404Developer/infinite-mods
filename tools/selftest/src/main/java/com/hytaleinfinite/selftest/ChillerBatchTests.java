package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.ProcessRecipe;
import java.util.UUID;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Reuse each real Chiller after its ordinary climate run. */
record ChillerBatchTests(SelfTest test, World world, int x, int y, int z, ProcessRecipe recipe, boolean cold) {
    private static final String MODULE = "Circuitry_Processing_Module";
    private static final String HEART = "Circuitry_Heart_Module";
    private static final short SLOT = 0;

    private FluidProcessor machine() { return FluidProcessors.at(world, x, y, z); }
    private String label() { return (cold ? "Cold " : "Warm ") + recipe.id() + " · "; }
    private Direction outward() { return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 1, 0, 0)); }

    private void fit(int reach, String id) {
        var side = outward();
        var pos = new Vector3i(x + reach * side.dx, y, z + reach * side.dz);
        var item = new ItemStack(id);
        var stack = HEART.equals(id) ? item.withMetadata("CircuitryFittings", Codec.STRING, MODULE + "," + MODULE) : item;
        test.expect(ModulePlacement.support(world, pos.x, y, pos.z, id, side.opposite()) == side.opposite()
                && MachineActor.consult(world, new UUID(y, x * 32L + z), "Chiller installer",
                    user -> PretendPlayer.place(user, stack, pos, ModulePlacement.rotation(side.opposite()))),
            label() + "fit " + id + " through the normal placement event");
    }

    void schedule(int mount) {
        int rate = world.getTps();
        int start = mount + 12;
        int ticks = (int) Math.round(recipe.seconds() * rate / (cold ? 2 : 1));
        long steps = Math.round(recipe.seconds() * 20 / (cold ? 2 : 1));
        long base = cold ? 16 : 32;
        boolean extended = recipe.id().equals("magma");
        boolean blocked = recipe.id().equals("snow");
        boolean repeated = recipe.id().equals("plastic");
        boolean interrupted = recipe.id().equals("carbon");
        boolean late = recipe.id().equals("crystal");
        int unit = recipe.inputAmount(), produced = recipe.outputCount();
        int fill = repeated ? 3 * unit : extended ? unit + unit / 2 : 2 * unit;
        long cost = repeated ? 2 * base : extended ? 13 * base / 10 : 3 * base / 2;
        long power = late ? steps * (cost + base) / 2 : steps * cost;
        var product = new ItemStack(recipe.outputItem(), produced);
        int max = product.getItem().getMaxStack();
        test.step(mount, () -> {
            test.expect(ModulePlacement.support(world, x, y - 1, z, MODULE, UP) == null,
                label() + "the controller underside is not a cooling socket");
            if (extended) {
                var side = outward();
                test.place(x + 3 * side.dx, y, z + 3 * side.dz, "air", UP);
            }
            if (!late || cold) fit(2, extended ? "Circuitry_Bank_Module" : repeated ? HEART : MODULE);
        });
        if (extended) test.step(mount + 6, () -> fit(3, "Circuitry_Tandem_Module"));
        Runnable[] unregister = {() -> {}};
        ItemStack[] taken = {null};
        test.step(start, () -> {
            var p = machine();
            var feed = FluidLookup.find(world, x, y, z, UP);
            test.expect(p.cold() == cold && p.workCost() == (late && !cold ? base : cost)
                    && (!extended || p.fittedCapacity() == 2_550_000 && p.efficiencyModules() == 1),
                label() + "one half cost per processing chamber, combined with climate and Efficiency");
            test.expect(p.select(recipe.id()) && feed.insert(recipe.inputFluid(), fill, false) == fill,
                label() + "fill the measured dose through a real inlet");
            if (blocked) p.output().setItemStackForSlot(SLOT, product.withQuantity(max));
            if (interrupted) {
                var listener = p.output().registerChangeEvent(event -> {
                    if (taken[0] != null || p.output().isEmpty()) return;
                    if (cold && p.output().getItemStack(SLOT).getQuantity() < 2 * produced) return;
                    taken[0] = p.output().getItemStack(SLOT);
                    p.output().setItemStackForSlot(SLOT, new ItemStack("Ingredient_Stick"));
                });
                unregister[0] = listener::unregister;
            }
            p.setEnergy(power);
        });
        if (blocked) test.step(start + 6, () -> {
            var p = machine();
            test.expect(p.status() == FluidProcessor.Status.FULL && p.getAmount() == power
                    && p.progressShare() == 0 && p.inlet().amount() == fill,
                label() + "a full tray holds every dose and all power");
            p.output().removeItemStackFromSlot(SLOT, produced);
        });
        if (late) test.step(start + ticks / 2, () -> {
            var side = outward();
            if (cold) test.place(x + 2 * side.dx, y, z + 2 * side.dz, "air", UP);
            else fit(2, MODULE);
        });
        if (recipe.id().equals("ice")) test.step(start + ticks / 2, () -> {
            float progress = machine().progressShare();
            reload(ChunkStore.REGISTRY.getData().getComponentType(FluidProcessor.ID));
            test.expect(progress > 0 && progress == machine().progressShare() && machine().inlet().amount() == fill,
                label() + "reload a partially paid parallel cycle");
        });
        test.step(start + ticks + 10, () -> {
            unregister[0].run();
            var p = machine();
            int jobs = repeated ? 3 : extended || blocked || interrupted && !cold || late ? 1 : 2;
            var expected = interrupted ? new ItemStack("Ingredient_Stick") : product.withQuantity(blocked ? max : jobs * produced);
            test.expect(expected.equals(p.output().getItemStack(SLOT)) && (!interrupted || product.withQuantity(jobs * produced).equals(taken[0]))
                    && p.inlet().amount() == fill - jobs * unit && p.getAmount() == 0 && p.progressShare() == 0,
                label() + jobs + " whole batches, " + p.inlet().amount() + " mB and " + p.getAmount() + " E left");
        });
    }

    private <T extends Component<ChunkStore>> void reload(ComponentType<ChunkStore, T> type) {
        var ref = BlockModule.getBlockEntity(world, x, y, z);
        var store = ref.getStore();
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var saved = codec.encode(store.getComponent(ref, type), new ExtraInfo());
        store.replaceComponent(ref, type, codec.decode(saved, new ExtraInfo()));
    }
}
