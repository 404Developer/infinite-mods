package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.NetworkView;
import com.hytaleinfinite.lattice.ResourceStack;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.NetworkPage;
import com.hytaleinfinite.stowage.NetworkTool;
import com.hytaleinfinite.stowage.StorePage;
import org.joml.Vector3i;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.*;

/** Overlapping live interfaces, two distinct pickaxes, remembered trays and disconnected tanks. */
final class StowageLatticeRoutes {
    private static final int X = 2051, Y = 198, Z = 2052;
    private final World world;
    private final BiConsumer<Boolean,String> check;
    private final Consumer<String> log;
    private final ItemStack recognised = pick("Harbour", 23);
    private final ItemStack spare = pick("Quarry", 51);
    private final ItemStack copper = new ItemStack("Ore_Copper");
    private Device oldBus;
    private NetworkView oldGrid;
    private ItemPort source, input;

    StowageLatticeRoutes(World world,BiConsumer<Boolean,String> check,Consumer<String> log) {
        this.world = world;
        this.check = check;
        this.log = log;
    }

    private static ItemStack pick(String shop, int durability) {
        return new ItemStack("Tool_Pickaxe_Iron").withDurability(durability)
            .withMetadata("ToolShop",Codec.STRING,shop).withMetadata("ToolAttachment",Codec.INTEGER,37);
    }

    private void test(boolean ok,String text) { check.accept(ok,"Lattice routes / " + text); }
    private Device node(int x,int z) { return Device.at(world,X+x,Y,Z+z); }
    private ItemPort port(int x) { return ItemLookup.find(world,X+x,Y,Z,SOUTH); }
    private void put(int x,int z,String id) {
        test(Blocks.place(world,X+x,Y,Z+z,id,UP),"Place " + id);
    }

    private void layout() {
        put(0,0,"Stowage_Armoury");
        put(1,0,Cabinet.CONTROLLER);
        for (int x=-1; x<=2; x++) put(x,1,"Lattice_Storage_Bus");
        put(-1,2,"Lattice_Interface");
        put(0,2,"Lattice_Creative_Energy_Cell");
        put(1,2,"Lattice_Glass_Cable");
        put(2,2,"Lattice_Interface");
        put(8,0,"Stowage_Fluid_Drawer_4");
        put(9,0,"Lattice_Storage_Bus");
        put(8,1,"Lattice_Storage_Bus");
        put(9,1,"Lattice_Creative_Energy_Cell");
        for (int x=15; x<=16; x++) {
            put(x,0,Cabinet.CHEST);
            put(x,1,"Lattice_Storage_Bus");
        }
        put(15,2,"Lattice_Drive");
        put(16,2,"Lattice_Creative_Energy_Cell");
        put(22,0,Cabinet.CONTROLLER);
        put(22,1,"Lattice_Storage_Bus");
        put(22,2,"Lattice_Creative_Energy_Cell");
        put(25,0,Cabinet.DRAWER);
    }

    private void prime() {
        for (int x : new int[]{0,1,8,15,16,22}) node(x,1).configure(NORTH,null,0,0);
        for (int x : new int[]{-1,2}) node(x,1).configure(SOUTH,null,0,0);
        node(9,0).configure(WEST,null,0,0);
        test(port(25).insert(copper.withQuantity(7),false)==7,"A07 seed detached drawer");
        var rack = node(15,2);
        rack.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        rack.changed();
        test(port(0).insert(recognised,false)==1 && port(0).insert(spare,false)==1,"Two unrelated tools");
        var banks = FluidLookup.findAll(world,X+8,Y,Z,EAST);
        test(banks.size()==4 && banks.get(0).insert("Water",2150,false)==2150
            && banks.get(1).insert("Lava",1850,false)==1850 && banks.get(2).insert("Water",490,false)==490
            && banks.get(3).insert("Lava",110,false)==110,"Four isolated reservoirs");
    }

    @SuppressWarnings("try")
    private void tools(boolean direct) {
        var controller = node(1,1);
        var grid = controller.network();
        var request = ResourceStack.item(recognised,2);
        test(controller.online() && node(-1,2).online() && node(2,2).online()
            && (!direct || node(0,1).online()),"Physical routes and both Interfaces online");
        test(grid.stored(recognised)==1 && grid.stored(spare)==1 && grid.stored(pick("Harbour",51))==0
            && grid.stored(pick("Quarry",23))==0,"Exact variants across direct, controller and Interface routes");
        test(grid.transfer(controller,request,false,true)==1 && grid.stored(recognised)==1,
            "Two requests expose one tool");
        try (var claims = MachinePermissions.register(c -> c.world()==world && c.x()==X && c.y()==Y && c.z()==Z
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            test(grid.stored(spare)==0 && grid.transfer(controller,request,false,false)==0,
                "Claim between preview and settlement closes every path");
        }
        test(grid.transfer(controller,request,false,false)==1 && grid.transfer(controller,request,false,false)==0,
            "One paid extraction across all routes");
        test(spare.equals(port(0).extract(1,i->true,true)) && grid.stored(spare)==1,"Other tool kept its identity");
        test(grid.transfer(controller,ResourceStack.item(recognised,1),true,false)==1
            && recognised.equals(port(0).extract(1,recognised::equals,true)), "Return original attachments and durability");
    }

    @SuppressWarnings("try")
    private void tanks() {
        var bus = node(8,1);
        var other = node(9,0);
        var grid = bus.network();
        test(bus.online() && other.online() && grid.volume("Water")==2640 && grid.volume("Lava")==1960,
            "A06 two faces count four reservoirs once");
        var water = ResourceStack.fluid("Water",3000);
        test(grid.transfer(other,water,false,true)==2640,"A06 preview cannot count a second face");
        try (var claims = MachinePermissions.register(c -> c.world()==world && c.x()==X+8 && c.y()==Y && c.z()==Z
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            test(grid.volume("Water")==0 && grid.volume("Lava")==0 && grid.transfer(other,water,false,false)==0
                && grid.transfer(bus,water,true,false)==0,"A06 veto after preview");
        }
        var paid = ResourceStack.fluid("Water",1250);
        test(grid.transfer(bus,paid,false,false)==1250 && grid.volume("Water")==1390
            && grid.transfer(other,paid,true,false)==1250 && grid.volume("Water")==2640
            && grid.volume("Lava")==1960, "A06 exchange through two sides");
    }

    private void remembered(PretendPlayer user, ItemContainer belt, int t, boolean resume) {
        if (!resume) switch (t) {
            case 0 -> {
                belt.clear();
                belt.setItemStackForSlot((short)0,copper,false);
                user.stand(X+16.5,Y,Z+2.5);
                var page = StorePage.open(user.ref(),BlockModule.getBlockEntity(world,X+16,Y,Z));
                test(page!=null,"Open competing tray");
                user.open(page);
            }
            case 5 -> user.click("Controls");
            case 10 -> user.click("Arrange");
            case 15 -> user.click("Cargo",7,false);
            case 20 -> user.click("Reserve");
            case 25 -> user.dismiss();
        }
        if (t!=33) return;
        var chosen = Cabinet.at(world,pack(X+16,Y,Z));
        var drive = node(15,2);
        var grid = drive.network();
        test(copper.equals(chosen.remembered(7)) && grid.stored(copper)==0,"A02 memory contributes no stock");
        var order = ResourceStack.item(copper,3);
        test(grid.transfer(drive,order,true,true)==3 && grid.stored(copper)==0,"A02 preview is free");
        test(grid.transfer(drive,order,true,false)==3 && grid.stored(copper)==3
            && port(15).extract(3,i->true,true)==null
            && copper.withQuantity(3).equals(port(16).extract(3,i->true,true)),
            "A02 remembered slot preferred over another empty chest and cell");
        test(grid.transfer(drive,order,false,false)==3 && grid.stored(copper)==0 && copper.equals(chosen.remembered(7)),
            "A02 memory survives exhaustion");
        log.accept("A02: empty remembered tray preferred over a plain chest and drive");
    }

    private void openTool(PretendPlayer user, int dx) {
        user.stand(X+dx+.5,Y,Z+2.5);
        var page = NetworkPage.open(world,user.ref(),new Vector3i(X+dx,Y,Z));
        test(page!=null,"A07 Linking Tool page");
        user.open(page);
    }

    @SuppressWarnings("try")
    private void unlink(PretendPlayer user, ItemContainer belt, int t, boolean resume) {
        if (t<0 || t>85) return;
        var bus = node(22,1);
        var grid = bus.network();
        var order = ResourceStack.item(copper,7);
        if (resume) {
            if (t==0) test(bus.online() && grid.stored(copper)==4 && grid.transfer(bus,order,false,true)==4
                && copper.withQuantity(4).equals(port(25).extract(7,i->true,true)),"A07 relinked member after restart");
            return;
        }
        switch (t) {
            case 0 -> {
                test(bus.online() && grid.stored(copper)==0,"A07 unlinked drawer starts private");
                belt.clear();
                belt.setItemStackForSlot((short)0,new ItemStack(NetworkTool.LINK),false);
                openTool(user,22);
            }
            case 5 -> user.click("Select");
            case 10,25,52,80 -> user.dismiss();
            case 15,30,60 -> openTool(user,25);
            case 20,65 -> user.click("Add");
            case 35 -> {
                var wall = port(22);
                test(grid.stored(copper)==7 && grid.transfer(bus,order,false,true)==7
                    && grid.transfer(bus,order,true,true)==7,"A07 link and bidirectional preview");
                source = wall.stockSources().getFirst();
                input = wall.stockInputs(copper).getFirst();
                test(source.canExtract() && input.canInsert(),"A07 preview live member handles");
            }
            case 40 -> user.click("Remove");
            case 45 -> {
                test(!source.canExtract() && !input.canInsert() && source.extract(7,i->true,false)==null
                    && input.insert(copper,false)==0,"A07 both member handles closed on unlink");
                test(grid.stored(copper)==0 && grid.transfer(bus,order,false,false)==0
                    && grid.transfer(bus,order,true,false)==0 && copper.withQuantity(7).equals(port(25).extract(25,i->true,true)),
                    "A07 settlement cannot spend or credit a detached member");
            }
            case 70 -> {
                test(grid.transfer(bus,order,false,true)==7,"A07 fresh preview after linking again");
                try (var deny = MachinePermissions.register(c -> c.world()==world && c.x()==X+22 && c.y()==Y && c.z()==Z
                        ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                    test(grid.stored(copper)==0 && grid.transfer(bus,order,false,false)==0
                        && grid.transfer(bus,order,true,false)==0,"A07 revoke access at the controller");
                }
                test(grid.transfer(bus,ResourceStack.item(copper,3),false,false)==3 && grid.stored(copper)==4
                    && copper.withQuantity(4).equals(port(25).extract(25,i->true,true)),"A07 fresh settlement takes three once");
                log.accept("A07: detached drawer vetoed both settlements, relinked and debited 3 of 7");
            }
        }
    }

    void play(int step,boolean resume,PretendPlayer user,ItemContainer belt) {
        if (!resume && step==0) layout();
        if (!resume && step==14) prime();
        if (step==75) {
            tools(true);
            tanks();
        }
        if (!resume && step==125) {
            oldBus = node(0,1);
            oldGrid = oldBus.network();
            put(0,1,"air");
            put(9,1,"air");
        }
        if (!resume && step==180) {
            test(oldGrid.transfer(oldBus,ResourceStack.item(recognised,1),false,false)==0,"Retired direct bus");
            tools(false);
            var bus = node(9,0);
            test(!bus.online() && bus.network().volume("Water")==0
                && bus.network().transfer(bus,ResourceStack.fluid("Water",200),false,false)==0,
                "Disconnected fluid bus cannot spend");
            put(0,1,"Lattice_Storage_Bus");
            put(9,1,"Lattice_Creative_Energy_Cell");
        }
        if (!resume && step==195) node(0,1).configure(NORTH,null,0,0);
        if (!resume && step==250) {
            tools(true);
            tanks();
            log.accept("A01 A03 A06 A07: two Interfaces, Armoury aliases, claim changes and restored tank faces");
        }
        remembered(user,belt,step-(resume ? 260 : 650),resume);
        unlink(user,belt,step-(resume ? 145 : 690),resume);
    }
}
