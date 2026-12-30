package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.CropHarvest;
import com.hytaleinfinite.kinetic.farm.FarmUse;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.ResourceStack;
import com.hytaleinfinite.rootstock.Catalog;
import com.hytaleinfinite.rootstock.Fields;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.ReturnTrip;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.*;

/** Seven optional crops in the combined build, each with two overlapping paths to its harvest. */
final class StowageLatticeFarm {
    private static final int Y = 196, Z = 2052;
    private static final UUID OWNER = new UUID(0,573);
    private static final Set<String> EXPECTED = Set.of("Lattice_Silicon", "Lattice_Prism", "Lattice_Sky_Stone",
        "Lattice_Ember_Prism", "Lattice_Rift_Dust", "Lattice_Phase_Crystal", "Lattice_Matter_Ball");
    private final World world;
    private final BiConsumer<Boolean,String> check;
    private final List<Catalog.Crop> crops;

    StowageLatticeFarm(World world, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.check = check;
        crops = Catalog.CROPS.values().stream().filter(c -> c.material().startsWith("Lattice_"))
            .sorted(java.util.Comparator.comparing(Catalog.Crop::name)).toList();
        test(crops.size()==7 && Catalog.CROPS.size()==124
            && crops.stream().map(Catalog.Crop::material).collect(Collectors.toSet()).equals(EXPECTED),
            "Seven optional crops and 117 base crops");
    }

    private void test(boolean ok,String message) { check.accept(ok,"I07 / " + message); }
    private static int x(int i) { return 2049 + i*4; }
    private void place(int x,int z,String block) {
        test(Blocks.place(world,x,Y,Z+z,block,UP), "Place " + block);
    }
    private ItemPort port(int x,int z) { return ItemLookup.find(world,x,Y,Z+z,NORTH); }
    private Device device(int x,int z) { return Device.at(world,x,Y,Z+z); }
    private static ItemStack packet(String name) { return new ItemStack("Plant_Seeds_Rootstock_" + name); }
    private static ItemStack essence(String name) { return new ItemStack("Rootstock_" + name + "_Essence"); }

    private void plant(int i) {
        int x = x(i);
        String name = crops.get(i).name();
        var seed = packet(name);
        var block = FarmUse.crop(seed);
        test(block!=null && block.getId().equals("Plant_Crop_Rootstock_" + name + "_Block")
            && Catalog.page("Seeds").stream().anyMatch(b -> b.output().equals(seed.getItemId()))
            && Catalog.page("Seed_Reprocessor").stream().anyMatch(b -> b.output().equals(essence(name).getItemId())
                && b.inputs().equals(Map.of(seed.getItemId(),1))), "Live graft and reprocessor recipes for " + name);
        test(Blocks.place(world,x,Y-1,Z,"Rootstock_Awakened_Supremium_Farmland",UP),"Farmland " + name);
        place(x,0,block.getId());
        place(x+1,0,"Furniture_Crude_Chest_Small");
        place(x,3,Cabinet.DRAWER);
        place(x+1,3,Cabinet.CONTROLLER);
        place(x+2,3,Cabinet.CHEST);
        place(x,4,"Lattice_Storage_Bus");
        place(x+1,4,"Lattice_Storage_Bus");
        place(x,5,"Lattice_Creative_Energy_Cell");
        place(x+1,5,"Lattice_Drive");
    }

    private void harvest(int i) {
        int x = x(i);
        String name = crops.get(i).name();
        long plot = pack(x,Y,Z), target = pack(x,Y,Z+3), hub = pack(x+1,Y,Z+3);
        var seed = packet(name);
        var product = essence(name);
        var shell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        test(Fields.advance(world,x,Y,Z,true),"Ripen " + name);
        var cut = CropHarvest.inspect(world,plot,CropHarvest.Mode.PICK,0,List.of());
        test(cut!=null && cut.collect(world,bag.items()) && bag.total(product)>0 && !cut.collect(world,bag.items()),
            "One real harvest for " + name);
        int amount = Math.toIntExact(bag.total(product));
        int bonus = Math.toIntExact(bag.total(seed));
        test(bonus<=3 && Cabinet.toggleLock(world,target,OWNER,product)
            && port(x,3).insert(seed,true)==0 && port(x+2,3).insert(seed.withQuantity(5),false)==5,
            "Lock essence and seed chest for " + name);
        test(bag.fit(new ItemStack(Pack.DEPOSIT)) && bag.fit(new ItemStack(Pack.RESTOCK)) && bag.target(seed,3),
            "Packing list for " + name);
        var slots = new SimpleItemContainer((short)2);
        var pack = new ReturnTrip.Slot(slots,(short)0);
        var tag = new ReturnTrip.Slot(slots,(short)1);
        slots.setItemStackForSlot((short)0,bag.write(shell),false);
        slots.setItemStackForSlot((short)1,new ItemStack(Pack.TAG),false);
        test(ReturnTrip.bind(world,hub,OWNER,tag),"Bind harvest for " + name);
        var quote = ReturnTrip.preview(world,hub,OWNER,pack,tag,ReturnTrip.Mode.BOTH);
        test(quote.stowed()==amount && quote.supplied()==3-bonus && quote.confirm() && !quote.confirm(),
            "One paid seed refill for " + name + " / " + quote.lines());
        var copy = pack.get().withMetadata("TrialHarvest",Codec.INTEGER,amount)
            .withMetadata("TrialSeedBonus",Codec.INTEGER,bonus);
        test(port(x+1,0).insert(copy,false)==1,"Save exact return for " + name);
    }

    private void verify(int i) {
        int x = x(i);
        String name = crops.get(i).name();
        var seed = packet(name);
        var product = essence(name);
        var shell = port(x+1,0).extract(1,s -> true,true);
        var bag = Pack.read(shell);
        int amount = shell.getFromMetadataOrNull("TrialHarvest",Codec.INTEGER);
        int bonus = shell.getFromMetadataOrNull("TrialSeedBonus",Codec.INTEGER);
        test(bag!=null && bag.total(seed)==3 && bag.total(product)==0,"Three seeds and no duplicate essence " + name);
        var drawer = Cabinet.at(world,pack(x,Y,Z+3));
        var drive = device(x+1,5);
        var net = drive.network();
        test(drive.online() && device(x,4).online() && device(x+1,4).online() && drawer.locked()
            && amount>0 && drawer.count(0)==amount && net.stored(product)==amount && net.stored(seed)==2+bonus,
            "Overlapping buses see exactly the paid harvest for " + name + " / online " + drive.online()
                + " / bin " + drawer.count(0) + " / bus " + (net==null ? "none" : net.stored(product))
                + " / seed " + (net==null ? "none" : net.stored(seed)) + " / expected " + amount + "," + (2+bonus));
        var request = ResourceStack.item(product,amount+1);
        test(net.transfer(drive,request,false,true)==amount && net.transfer(drive,request,false,false)==amount
            && net.stored(product)==0 && drawer.count(0)==0, "Redeem once through either route for " + name);
        test(net.transfer(drive,ResourceStack.item(product,amount),true,false)==amount
            && drawer.count(0)==amount && net.stored(seed)==2+bonus, "Return to the reserved drawer " + name);
    }

    void play(int step,boolean resume) {
        if (!resume && step>=1 && step<=7) plant(step-1);
        if (step==13 && !resume) {
            for (int i=0;i<7;i++) for (int offset=0;offset<=1;offset++)
                device(x(i)+offset,4).configure(NORTH,null,0,0);
        }
        if (!resume && step>=43 && step<=49) harvest(step-43);
        if (step>=75 && step<=81) verify(step-75);
    }
}
