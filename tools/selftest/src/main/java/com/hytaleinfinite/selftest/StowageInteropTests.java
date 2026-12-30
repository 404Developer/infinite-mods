package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.stowage.StockView;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.function.BiConsumer;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Compaction;
import com.hytaleinfinite.stowage.FittingProviders;
import com.hytaleinfinite.stowage.FittingProviders.Host;
import com.hytaleinfinite.stowage.FittingProviders.Role;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StoreKind;
import com.hytaleinfinite.stowage.StorePage;
import java.util.List;
import java.util.Set;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.*;

/** Independent Trial:Interop jar. No linkage to its classes even in the test driver. */
final class StowageInteropTests {
    private static final int X = 2072, Y = 217, Z = 2070;
    private static final String PEARL = "Trial_Pearl", WATER = "Water";
    private static final String BUNDLE = "Trial_Bundle", FLUID = "Trial:Brine", FILTER = "Trial_Filter";
    private static final FittingProviders.Definition FILTER_RULE = new FittingProviders.Definition(
        "Trial:Input", FILTER, Role.INPUT, true, Set.of(Host.PACK, Host.BARREL));
    private static final Compaction.Recipe PRESS = new Compaction.Recipe(
        "Trial:Bundle",List.of(PEARL,BUNDLE),List.of(4));
    private FittingProviders.Registration provider;
    private Compaction.Registration recipe;
    private ItemContainer hot;
    private final DrawerPartnerTests machines;
    private final ArmouryPartnerTests armoury;
    private final PortablePartnerTests portable;
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean,String> check;

    StowageInteropTests(World world, PretendPlayer user, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.user = user;
        armoury = new ArmouryPartnerTests(world,check);
        portable = new PortablePartnerTests(world,user,check);
        machines = new DrawerPartnerTests(world,user,check);
        this.check = check;
        provider = FittingProviders.register(FILTER_RULE);
        recipe = Compaction.register(PRESS);
    }

    private void test(boolean ok, String text) { check.accept(ok,"Interop / " + text); }

    private void place(int x, int z, String id) {
        test(Blocks.place(world,x,Y-1,z,"Rock_Stone",UP),"Support " + id);
        test(Blocks.place(world,x,Y,z,id,UP),"Place " + id);
    }

    void play(int step) {
        armoury.play(step);
        if (step >= 365 && step <= 407) portable.play(step - 365);
        if (step>=100) machines.play(step-100,hot);
        switch (step) {
            case 0 -> {
                place(X,Z,"Trial_Bench");
                place(X-1,Z,"Stowage_Field_Cistern");
                place(X,Z+1,"Stowage_Field_Barrel");
                place(X,Z+2,Cabinet.CONTROLLER);
                place(X-2,Z,"Trial_Bench");
                place(X-3,Z,"Stowage_Field_Barrel");
                place(X-4,Z,"Furniture_Crude_Chest_Small");
                place(X-6,Z,"Bench_Furnace");
            }
            case 5 -> {
                couplings();
                nativeFeed();
            }
            case 8 -> prepare();
            case 13 -> placePack();
            case 17 -> transport();
            case 20 -> user.click("Rig");
            case 24 -> user.click("Belt",1,false);
            case 28 -> user.click("RigSockets",0,false);
            case 32 -> user.click("Belt",2,false);
            case 36 -> {
                test(ItemStack.isEmpty(hot.getItemStack((short)1)) && sample("North").equals(hot.getItemStack((short)2)),
                    "Paid one filter and copied a reference / " + user.text("Notice"));
                exact();
                user.click("RigMode");
            }
            case 40 -> {
                test(accepted(sample("South")) && !accepted(new ItemStack(BUNDLE)), "Match by item ID");
                user.click("RigMode");
            }
            case 44,48,56,60 -> user.click("RigMode");
            case 52 -> {
                test(accepted(new ItemStack("Trial_Stopper")) && !accepted(new ItemStack("Ore_Copper")),
                    "Match source pack");
                user.click("RigMode");
            }
            case 64 -> {
                test(accepted(new ItemStack(BUNDLE)) && !accepted(new ItemStack("Trial_Stopper")),
                    "Match shared tag within a source");
                user.click("RigMode");
            }
            case 68 -> user.click("RigMode");
            case 72 -> {
                exact();
                user.dismiss();
            }
            case 77 -> reloadAddon();
            case 81 -> compact();
            case 85 -> replacement();
            case 90 -> services(true);
            case 95 -> equipment();
            case 465 -> nativeOutput();
        }
    }

    private static ItemStack sample(String label) {
        return new ItemStack(PEARL).withMetadata("TrialMaker", Codec.STRING, label)
            .withMetadata("TrialAttachment", Codec.INTEGER, 47);
    }

    private void prepare() {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        Player.setGameMode(ref, GameMode.Adventure, store);
        var belt = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        belt.setActiveSlot((byte)0, ref, store);
        hot = belt.getInventory();
        hot.clear();
        store.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory().clear();
        user.stand(X+1.5,Y,Z+2.5);
        test(Blocks.place(world,X+1,Y-1,Z,"Rock_Stone",UP),"Support placed pack");
        var shell = new ItemStack("Stowage_Gold_Green_Pack");
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack("Stowage_Reservoir")) && bag.fit(new ItemStack("Stowage_Energy_Cell"))
            && bag.fit(new ItemStack(FILTER)), "Install paid partner and service fittings");
        hot.setItemStackForSlot((short)0,bag.write(shell),false);
        hot.setItemStackForSlot((short)1,new ItemStack(FILTER),false);
        hot.setItemStackForSlot((short)2,sample("North"),false);
        place(X+3,Z,StoreKind.COMPACT + 2);
        place(X+4,Z,"Stowage_Fluid_Drawer");
        place(X+4,Z+1,"Stowage_Drawer");
    }

    private void placePack() {
        test(PretendPlayer.placeHeld(user.ref().getReference(),new Vector3i(X+1,Y,Z),RotationTuple.NONE),
            "Place partner-fitted pack");
    }

    private ItemPort barrel() { return ItemLookup.find(world,X,Y,Z+1,NORTH); }
    private boolean accepted(ItemStack stack) { return barrel().insert(stack,true)==stack.getQuantity(); }

    /** An output-only coupling cannot undo an overdraw with an ordinary input. */
    private void meteredPack(FluidPort tank) {
        var output = FluidStore.gated(tank, () -> true, false, true);
        class Receiver implements FluidPort {
            int limit, received;
            boolean fail;
            @Override public String fluid() { return received == 0 ? "" : WATER; }
            @Override public int capacity() { return 20; }
            @Override public int amount() { return received; }
            @Override public int extract(String id, int n, boolean preview) { return 0; }
            @Override public int insert(String id, int n, boolean preview) {
                if (!WATER.equals(id)) return 0;
                if (preview) return n;
                test(tank.extract(id,1,true)==0 && tank.insert(id,1,true)==0, "No re-entry during pack settlement");
                if (fail) throw new IllegalStateException("Receiver closed");
                int moved = Math.min(n,limit);
                received += moved;
                return moved;
            }
        }
        var receiver = new Receiver();
        test(!output.canInsert() && FluidLookup.move(output,receiver,7)==0 && tank.amount()==250,
            "Late refusal leaves the full amount in an output-only pack");
        receiver.fail = true;
        try {
            FluidLookup.move(output,receiver,7);
            throw new AssertionError("Expected receiver failure");
        } catch (IllegalStateException expected) {
            test("Receiver closed".equals(expected.getMessage()) && tank.amount()==250, "Exception releases the reservation");
        }
        receiver.fail = false;
        receiver.limit = 2;
        test(FluidLookup.move(output,receiver,7)==2 && receiver.amount()==2 && tank.amount()==248,
            "Only the two accepted mB leave the placed reservoir");
        test(tank.insert(WATER,receiver.received,false)==2 && tank.amount()==250, "Return the measured test water");
        receiver.received = 0;
    }

    private void transport() {
        var source = ItemLookup.find(world,X,Y,Z,EAST);
        var offer = source.extract(11,i->true,true);
        test(offer!=null && barrel().insert(offer,true)==11,"External preview");
        var cargo = source.extract(11,i->true,false);
        test(offer.equals(cargo) && barrel().insert(cargo,false)==11,"Delivery to the barrel");
        test(source.insert(barrel().extract(11,i->true,false),false)==11,"Return to original bench");
        var energy = EnergyLookup.find(world,X,Y,Z,EAST);
        var packCell = EnergyLookup.find(world,X+1,Y,Z,WEST);
        test(packCell!=null && packCell.receive(500,EnergyLookup.payment(energy,()->true))==500
            && packCell.getAmount()==500 && energy.getAmount()==700,"Charge the fitted cell");
        test(energy.receive(130,EnergyLookup.payment(packCell,()->true))==130
            && packCell.getAmount()==370 && energy.getAmount()==830,"Return energy once");
        var packTank = FluidLookup.find(world,X+1,Y,Z,WEST);
        var tank = FluidLookup.find(world,X,Y,Z,EAST);
        test(packTank!=null && FluidLookup.move(tank,packTank,500)==500 && FluidLookup.move(packTank,tank,250)==250
            && tank.amount()==1000 && packTank.amount()==250,"Metered water both ways");
        meteredPack(packTank);
        var brine = FluidLookup.find(world,X+4,Y,Z,EAST);
        test(brine.insert(FLUID,725,false)==725 && brine.insert(WATER,75,false)==0
            && FluidLookup.move(brine,packTank,100)==0,"Partner liquid remains distinct");
        var drawer = ItemLookup.find(world,X+4,Y,Z+1,EAST);
        var north = sample("North");
        var south = sample("South");
        test(drawer.insert(north.withQuantity(17),false)==17 && drawer.insert(south,false)==0
            && Cabinet.at(world,pack(X+4,Y,Z+1)).capacity(0)==32*17,"Custom stack limit and exact variant");
        test(barrel().insert(north,false)==1 && barrel().insert(south,false)==1
            && barrel().insert(new ItemStack("Trial_Bag"),false)==0,"Foreign item data and tagged nested bag");
        var page = StorePage.open(user.ref(),BlockModule.getBlockEntity(world,X,Y,Z+1));
        test(page!=null,"Open partner host");
        user.open(page);
    }

    private void exact() {
        test(accepted(sample("North")) && !accepted(sample("South")) && !accepted(new ItemStack(PEARL)),
            "Match exact sample / " + user.text("RigModeText") + " / " + user.text("Notice"));
    }

    @SuppressWarnings("try")
    private void reloadAddon() {
        var old = barrel();
        var controller = ItemLookup.find(world,X,Y,Z+2,NORTH);
        var stamp = controller.stockStamp();
        var carried = ItemLookup.find(world,X+1,Y,Z,WEST);
        var tank = FluidLookup.find(world,X+1,Y,Z,WEST);
        var energy = EnergyLookup.find(world,X+1,Y,Z,WEST);
        provider.close();
        test(old.insert(sample("North"),false)==0 && old.extract(1,i->true,false)==null,"Closed barrel");
        test(!carried.canInsert() && !carried.canExtract() && carried.insert(sample("North"),false)==0
            && ItemLookup.find(world,X+1,Y,Z,WEST)==null, "Removed definition closes placed pack");
        test(energy.extract(2,false)==0 && tank.extract(WATER,2,false)==0
            && EnergyLookup.find(world,X+1,Y,Z,WEST)==null && FluidLookup.findAll(world,X+1,Y,Z,WEST).isEmpty(),
            "Missing partner suppresses liquid and power services");
        try (var change = FittingProviders.register(new FittingProviders.Definition(
                "Trial:Input",FILTER,Role.OUTPUT,true,Set.of(Host.PACK,Host.BARREL)))) {
            test(old.extract(1,i->true,false)==null,"Reassigned role cannot reopen a saved fitting");
        }
        provider = FittingProviders.register(FILTER_RULE);
        test(stamp!=null && stamp.dynamic() && controller.stockStamp().dynamic(),
            "External claims provider keeps controller observations dynamic");
        exact();
        saved();
    }

    // One native chest, one furnace and an ordinary barrel. Only furnace products may be withdrawn.
    private void nativeFeed() {
        var chest = ItemLookup.find(world,X-4,Y,Z,WEST);
        var barrel = ItemLookup.find(world,X-3,Y,Z,WEST);
        var upper = ItemLookup.find(world,X-6,Y,Z,UP);
        var fuel = ItemLookup.find(world,X-6,Y,Z,SOUTH);
        var lower = ItemLookup.find(world,X-6,Y,Z,DOWN);
        test(chest!=null && upper!=null && lower!=null && fuel!=null,"Find both native containers");
        var ore = new ItemStack("Ore_Copper");
        var coal = new ItemStack("Ingredient_Charcoal",2); // 2 × 6 seconds for the native ten-second recipe.
        test(!lower.canInsert() && lower.insert(ore,true)==0 && lower.insert(coal,false)==0,"No input below");
        test(chest.insert(ore,false)==1 && barrel.insert(coal,false)==2,"Stock two materials");
        test(upper.insert(chest.extract(1,ore::isStackableWith,false),false)==1
            && upper.extract(1,i->true,true)==null && lower.extract(1,i->true,false)==null,"Input is private");
        test(fuel.insert(barrel.extract(2,coal::isStackableWith,false),false)==2
            && fuel.extract(1,i->true,true)==null,"Side fuel is private");
    }

    private void nativeOutput() {
        var lower = ItemLookup.find(world,X-6,Y,Z,DOWN);
        var bar = new ItemStack("Ingredient_Bar_Copper");
        var bench = BlockModule.getComponent(com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock
            .getComponentType(),world,X-6,Y,Z);
        test(bar.equals(lower.extract(1,bar::isStackableWith,true)), "Actual native furnace output / "
            + bench.isActive() + " / " + bench.getFuelTime() + " / " + Containers.stacks(bench.getInputContainer())
            + " / " + Containers.stacks(bench.getOutputContainer()));
        var stock = ItemLookup.find(world,X-3,Y,Z,NORTH);
        var chest = ItemLookup.find(world,X-4,Y,Z,NORTH);
        test(stock.insert(lower.extract(1,bar::isStackableWith,false),false)==1
            && lower.extract(1,bar::isStackableWith,true)==null, "Only one smelted bar");
        test(chest.insert(stock.extract(1,bar::isStackableWith,false),false)==1
            && bar.equals(chest.extract(1,bar::isStackableWith,true)), "Product returned to native chest");
    }

    private void services(boolean online) {
        var readout = Inspector.inspect(world,X,Y,Z);
        try (var index = StowageTests.class.getResourceAsStream("/stowage-workbench.txt")) {
            if (index==null) throw new AssertionError("Missing Workbench index");
            var expected = new String(index.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).lines().toList();
            test(readout.contains("Recipe count / " + expected.size())
                && expected.stream().allMatch(id -> readout.contains("Recipe / " + id)),
                "Independent recipe viewer lists every Workbench product and only those products");
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
        var gate = ItemLookup.find(world,X,Y,Z,WEST);
        var stopper = new ItemStack("Trial_Stopper");
        var old = barrel();
        var tank = FluidLookup.find(world,X+1,Y,Z,WEST);
        var cell = EnergyLookup.find(world,X+1,Y,Z,WEST);
        long pos = pack(X,Y,Z+1);
        test(gate.insert(stopper,false)==1,"Activate neighbouring protection after lookup");
        var denied = new java.util.UUID(0,44);
        var trusted = new java.util.UUID(0,45);
        test(StockView.read(world,pos,NORTH,denied)==null && StockView.read(world,pos,NORTH,null)==null
            && StockView.read(world,pos,NORTH,trusted).members().size()==1,"Separate trusted viewer from players and machines");
        if (online) test(StorePage.open(user.ref(),BlockModule.getBlockEntity(world,X,Y,Z+1))==null,"Deny inventory screen");
        test(old.extract(1,i->true,false)==null && old.insert(sample("North"),false)==0
            && tank.extract(WATER,7,false)==0 && cell.insert(37,false)==0,"Deny old ports across three services");
        test(stopper.equals(gate.extract(1,i->true,false)) && old.insert(sample("North"),true)==1,
            "Restore access without editing cargo");
        saved();
    }

    private void equipment() {
        var ref = user.ref().getReference();
        var armour = ref.getStore().getComponent(ref,InventoryComponent.Armor.getComponentType()).getInventory();
        short chest = (short) com.hypixel.hytale.protocol.ItemArmorSlot.Chest.getValue();
        var other = new ItemStack("Trial_Bag").withMetadata("TrialStrap",Codec.INTEGER,7);
        var shell = new ItemStack(Pack.FIELD);
        test(ItemStack.isEmpty(armour.getItemStack(chest)) && armour.addItemStackToSlot(chest,other,true,true).succeeded(),
            "Equip external chest-slot bag");
        test(!armour.canAddItemStackToSlot(chest,shell,false,true) && other.equals(armour.getItemStack(chest))
            && StorePage.carried(world,user.ref())==null, "No equipment override or unauthorised opening");
        armour.setItemStackForSlot(chest,ItemStack.EMPTY,false);
        test(armour.addItemStackToSlot(chest,shell,true,true).succeeded()
            && !armour.canAddItemStackToSlot(chest,other,false,true) && StorePage.carried(world,user.ref())!=null,
            "Reverse conflict with worn Stowage pack");
        armour.setItemStackForSlot(chest,ItemStack.EMPTY,false);
    }

    private void replacement() {
        int at = X-2;
        var item = ItemLookup.find(world,at,Y,Z,UP);
        var fluid = FluidLookup.find(world,at,Y,Z,UP);
        var energy = EnergyLookup.find(world,at,Y,Z,UP);
        test(item!=null && fluid!=null && energy!=null && Blocks.place(world,at,Y,Z,"air",UP)
            && Blocks.place(world,at,Y,Z,"Trial_Bench",UP),"Replace with same block type");
        var replacement = ItemLookup.find(world,at,Y,Z,UP);
        test(replacement.insert(sample("New"),false)==1 && FluidLookup.find(world,at,Y,Z,UP).insert(FLUID,35,false)==35
            && EnergyLookup.find(world,at,Y,Z,UP).insert(45,false)==45,"Replacement owns independent balances");
        test(item.insert(sample("Old"),false)==0 && item.extract(1,i->true,false)==null
            && fluid.insert(WATER,5,false)==0 && fluid.extract(FLUID,5,false)==0
            && energy.insert(5,false)==0 && energy.extract(5,false)==0,"Old connections closed in both directions");
        test(sample("New").equals(replacement.extract(1,i->true,true)) && FluidLookup.find(world,at,Y,Z,UP).amount()==35
            && EnergyLookup.find(world,at,Y,Z,UP).getAmount()==45,"Replacement untouched by previous owner");
    }

    @SuppressWarnings("try")
    private void compact() {
        var press = ItemLookup.find(world,X+3,Y,Z,WEST);
        var block = Cabinet.at(world,pack(X+3,Y,Z));
        var pearl = new ItemStack(PEARL);
        var bundle = new ItemStack(BUNDLE);
        test(press.insert(bundle.withQuantity(3),false)==3 && press.insert(pearl,false)==1
            && block.count(0)==13 && block.count(1)==3, "Three bundles and one pearl");
        recipe.close();
        test(block.count(1)==0 && block.count(0)==13 && press.insert(bundle,true)==0,"No virtual items without provider");
        try (var replacement = Compaction.register(new Compaction.Recipe("Trial:Bundle",List.of(PEARL,BUNDLE),List.of(5)))) {
            test(block.count(1)==0 && press.insert(bundle,false)==0
                && pearl.withQuantity(3).equals(press.extract(3,pearl::isStackableWith,false)),
                "Recover three original units under a different ratio");
        }
        recipe = Compaction.register(PRESS);
        test(block.count(0)==10 && block.count(1)==2, "Original conversion restored");
    }

    private void saved() {
        var cargo = barrel();
        for (String label : List.of("North","South")) {
            var item = sample(label);
            test(item.equals(cargo.extract(17,item::isStackableWith,true)),"Unique partner item " + label);
        }
        var brine = FluidLookup.find(world,X+4,Y,Z,EAST);
        test(brine.amount()==725 && FLUID.equals(brine.fluid()),"Custom liquid and quantity");
        test(EnergyLookup.find(world,X+1,Y,Z,WEST).getAmount()==370
            && FluidLookup.find(world,X+1,Y,Z,WEST).amount()==250,"Partner-fitted pack services");
    }

    private void couplings() {
        var pearl = new ItemStack(PEARL,11);
        test(pearl.getItem().getMaxStack()==17 && Containers.holdsItems(new ItemStack("Trial_Bag")),
            "Independent item and portable storage tag");
        var goods = ItemLookup.find(world,X,Y,Z,UP);
        var tank = FluidLookup.find(world,X,Y,Z,UP);
        var all = FluidLookup.findAll(world,X,Y,Z,UP);
        var cell = EnergyLookup.find(world,X,Y,Z,UP);
        test(goods!=null && tank!=null && all.size()==1 && cell!=null,"Three public services");
        test(FluidLookup.identity(tank)==FluidLookup.identity(all.getFirst()),"Single bank by either lookup");
        test(ItemLookup.find(world,X,Y,Z,WEST)==null && FluidLookup.find(world,X,Y,Z,WEST)==null
            && EnergyLookup.find(world,X,Y,Z,WEST)==null,"Blind side");
        test(goods.insert(pearl,true)==11 && goods.extract(5,i->true,true)==null && goods.insert(pearl,false)==11,
            "Preview and deposit eleven");
        test(cell.insert(2000,true)==1400 && cell.getAmount()==0 && cell.insert(1200,false)==1200,"Store 1200 energy");
        var cistern = FluidLookup.find(world,X-1,Y,Z,EAST);
        test(cistern!=null && cistern.insert(WATER,2000,false)==2000,"Seed cistern");
        test(FluidLookup.move(cistern,tank,1500)==1250 && cistern.amount()==750 && tank.amount()==1250,
            "Partial exchange between mods");
        test(FluidLookup.move(tank,all.getFirst(),200)==0,"Same reservoir");
        var control = ItemLookup.find(world,X,Y,Z,DOWN);
        var stopper = new ItemStack("Trial_Stopper");
        test(control!=null && control.insert(pearl,false)==0 && control.insert(stopper,false)==1,"Seal the coupling");
        test(goods.insert(pearl,false)==0 && goods.extract(2,i->true,false)==null && tank.extract(WATER,100,false)==0
            && cell.extract(50,false)==0 && all.getFirst().extract(WATER,100,false)==0,"Old handles see the stopper");
        test(ItemLookup.find(world,X,Y,Z,UP)==null && FluidLookup.findAll(world,X,Y,Z,UP).isEmpty()
            && EnergyLookup.find(world,X,Y,Z,UP)==null,"New lookups see the stopper");
        test(stopper.equals(control.extract(1,i->true,false)),"Remove stopper");
        test(pearl.equals(goods.extract(11,i->true,true)) && cell.getAmount()==1200 && tank.amount()==1250,
            "Original contents intact");
        test(Blocks.reorient(world,X,Y,Z,RotationTuple.VALUES[Blocks.rotationFacing(EAST)]),"Turn coupling east");
        test(goods.insert(pearl,false)==0 && goods.extract(1,i->true,false)==null && control.insert(stopper,false)==0
            && cell.extract(10,false)==0,"Original faces closed");
        test(tank.extract(WATER,10,true)==0 && all.getFirst().extract(WATER,10,true)==0
            && !tank.canExtract() && tank.amount()==0,"Saved fluid ports close when the coupling turns");
        readBench(EAST,1200,1250);
    }

    private void readBench(Direction face,int energy,int water) {
        var item = ItemLookup.find(world,X,Y,Z,face);
        var tank = FluidLookup.find(world,X,Y,Z,face);
        var cell = EnergyLookup.find(world,X,Y,Z,face);
        test(item!=null && new ItemStack(PEARL,11).equals(item.extract(17,i->true,true))
            && cell!=null && cell.getAmount()==energy && tank!=null && tank.amount()==water,
            "All services retained at " + face);
    }

    void resumed() { machines.resumed(); }

    void verify() {
        machines.verify();
        armoury.verify();
        portable.verify();
        readBench(EAST,830,1000);
        var bar = new ItemStack("Ingredient_Bar_Copper");
        var chest = ItemLookup.find(world,X-4,Y,Z,NORTH);
        test(bar.equals(chest.extract(17,bar::isStackableWith,true)),"Native output and count after restart");
        test(sample("New").equals(ItemLookup.find(world,X-2,Y,Z,UP).extract(1,i->true,true))
            && FluidLookup.find(world,X-2,Y,Z,UP).amount()==35
            && EnergyLookup.find(world,X-2,Y,Z,UP).getAmount()==45,"Replacement stock after restart");
        saved();
        services(false);
        var block = Cabinet.at(world,pack(X+3,Y,Z));
        test(block.count(0)==10 && block.count(1)==2, "Original conversion still valid after restart");
        test(accepted(sample("North")) && !accepted(sample("South")), "Partner filter after restart");
    }
}
