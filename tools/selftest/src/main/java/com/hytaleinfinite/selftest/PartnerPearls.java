package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.ResourceStack;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.*;

/** Two representations of a paid 4:1, 3:1 chain and a filtered hopper on a separate grid. */
final class PartnerPearls {
    private static final int X = 2067, Y = 198, Z = 2053;
    private static final int BALANCE = 107, TOTAL = 2048;
    private static final ItemStack LOOSE = new ItemStack("Trial_Pearl");
    private static final ItemStack BUNDLE = new ItemStack("Trial_Bundle");
    private static final ItemStack CASKET = new ItemStack("Trial_Casket");
    private static final ItemStack DECOY = new ItemStack("Ore_Copper", 7);
    private static final ItemStack[] FORMS = {LOOSE, BUNDLE, CASKET};
    private static final int[] PRICES = {1, 4, 12};
    private final PretendPlayer visitor = new PretendPlayer(181);
    private final World world;
    private final BiConsumer<Boolean,String> check;
    private final Consumer<String> log;
    private final boolean resume;
    private ItemContainer belt;
    private int delivered, orders;

    PartnerPearls(World world, boolean resume, BiConsumer<Boolean,String> check, Consumer<String> log) {
        this.world = world;
        this.resume = resume;
        this.check = check;
        this.log = log;
    }

    private void test(boolean ok, String message) { check.accept(ok,"F04 / U06 / " + message); }

    private void place(int x, int y, int z, String id) {
        test(Blocks.place(world,X+x,Y+y,Z+z,id,UP),"Place " + id);
    }

    // Both storage buses see the same physical inventory. One looks through a controller.
    private void grid(int x, int y, int z, String id) {
        place(x,y,z,id);
        place(x+1,y,z,Cabinet.CONTROLLER);
        place(x,y,z+1,"Lattice_Storage_Bus");
        place(x+1,y,z+1,"Lattice_Storage_Bus");
        place(x+1,y,z+2,"Lattice_Creative_Energy_Cell");
    }

    private Device bus(int x, int y, int z) { return Device.at(world,X+x,Y+y,Z+z+1); }
    private ItemPort port(int x, int y, int z) { return ItemLookup.find(world,X+x,Y+y,Z+z,SOUTH); }

    private void build() {
        grid(0,0,0,"Stowage_Compacting_Drawer_3");
        grid(6,0,0,"Stowage_Gold_Barrel");
        grid(0,-1,8,Cabinet.DRAWER);
        place(0,0,8,"Stowage_Gold_Barrel");
        place(0,1,8,"Stowage_Adamantite_Barrel");
        visitor.join();
    }

    boolean ready() { return resume || visitor.hasJoined(); }

    private void open(int x, int z) {
        visitor.stand(X+x+.5,Y,Z+z+2.5);
        var page = StorePage.open(visitor.ref(),BlockModule.getBlockEntity(world,X+x,Y,Z+z));
        test(page!=null,"Open a workshop barrel");
        visitor.open(page);
    }

    private void configure() {
        visitor.keepUp(true);
        var ref = visitor.ref().getReference();
        var hot = ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,ref.getStore());
        InventoryComponent.getCombined(ref.getStore(),ref,InventoryComponent.HOTBAR_STORAGE_BACKPACK).clear();
        belt = hot.getInventory();
        belt.setItemStackForSlot((short)1,new ItemStack("Stowage_Compression"),false);
        belt.setItemStackForSlot((short)2,new ItemStack("Stowage_Advanced_Hopper"),false);
        belt.setItemStackForSlot((short)3,LOOSE,false);
        test(LOOSE.getItem().getMaxStack()==17 && CASKET.getItem().getMaxStack()==7,"Unequal stack limits");
        for (int x : new int[]{0,6}) {
            for (int i=0;i<2;i++) bus(x+i,0,0).configure(NORTH,null,0,0);
            var store = port(x,0,0);
            test(store.insert(LOOSE.withQuantity(3),false)==3 && store.insert(BUNDLE.withQuantity(5),false)==5
                && store.insert(CASKET.withQuantity(7),false)==7,"Pay 3 + 5*4 + 7*12");
        }
        for (int i=0;i<2;i++) bus(i,-1,8).configure(NORTH,null,0,0);
        open(6,0);
    }

    private void supply() {
        test(ItemStack.isEmpty(belt.getItemStack((short)2)) && LOOSE.equals(belt.getItemStack((short)3))
            && visitor.text("RigOption2Text").contains("10 ticks")
            && visitor.text("RigOption3Text").contains("16 items"),"Filtered hopper paid, sample retained");
        visitor.dismiss();
        var source = port(0,1,8);
        test(source.insert(DECOY,false)==7,"Non-matching head of the feed");
        for (int left=TOTAL;left>0;left-=17) {
            int amount = Math.min(left,17);
            test(source.insert(LOOSE.withQuantity(amount),false)==amount,"Load native stacks into the feeder");
        }
    }

    private void menu(int step) {
        switch (step) {
            case 0 -> build();
            case 26 -> configure();
            case 31, 60 -> visitor.click("Rig");
            case 36 -> visitor.click("Belt",1,false);
            case 41 -> visitor.click("Cargo",0,false);
            case 46 -> {
                test(ItemStack.isEmpty(belt.getItemStack((short)1)),"Compression fitting paid");
                visitor.dismiss();
            }
            case 55 -> open(0,8);
            case 65 -> visitor.click("Belt",2,false);
            case 70 -> visitor.click("RigSockets",0,false);
            case 75 -> visitor.click("RigConfig");
            case 80 -> visitor.click("Belt",3,false);
            case 85 -> visitor.click("RigOption2");
            case 90, 95 -> visitor.click("RigOption3");
            case 105 -> supply();
        }
    }

    private void balance(int x) {
        var direct = bus(x,0,0);
        var hub = bus(x+1,0,0);
        var net = direct.network();
        var store = Cabinet.at(world,pack(X+x,Y,Z));
        test(direct.online() && hub.online() && hub.network()==net,"Two views on one grid " + x);
        test(net.stored(LOOSE)==BALANCE && net.stored(BUNDLE)==0 && net.stored(CASKET)==0,
            "Only the 107 paid base units are listed at " + x + ", found " + net.stored(LOOSE));
        for (int i=0;i<3;i++) {
            int shown = x==0 ? store.count(i) : store.units(i);
            test(shown==BALANCE/PRICES[i],"Visible form " + i + " reads " + shown + " at " + x);
        }
        for (int i=1;i<3;i++) {
            var alias = ResourceStack.item(FORMS[i],1);
            test(net.transfer(direct,alias,false,true)==0 && net.transfer(hub,alias,false,false)==0,
                "A derived form cannot be withdrawn as extra stock");
        }
    }

    void reprice(boolean restored) {
        if (restored) {
            balance(0);
            balance(6);
            return;
        }
        var drawer = Cabinet.at(world,pack(X,Y,Z));
        var bus = bus(0,0,0);
        var barrel = bus(6,0,0);
        var quote = ResourceStack.item(CASKET,1);
        var loose = ResourceStack.item(LOOSE,1);
        test(drawer.count(1)==0 && drawer.count(2)==0 && bus.network().stored(LOOSE)==BALANCE
            && bus.network().transfer(bus,quote,true,false)==0,"Unpriced drawer holds only its original paid units");
        test(barrel.network().stored(LOOSE)==0 && barrel.network().transfer(barrel,loose,false,false)==0
            && barrel.network().transfer(barrel,quote,true,false)==0,
            "No settlement against a stale compression recipe");
    }

    private void trade(int x, int round) {
        var a = bus(x+(round&1),0,0);
        var b = bus(x+1-(round&1),0,0);
        var grid = a.network();
        int index = round%3;
        int quantity = 1+round%7;
        int units = PRICES[index]*quantity;
        var withdraw = ResourceStack.item(LOOSE,units);
        var full = ResourceStack.item(LOOSE,BALANCE);
        test(grid.transfer(a,full,false,true)==BALANCE && grid.transfer(b,withdraw,false,true)==units
            && grid.stored(LOOSE)==BALANCE,"Both quotes leave the balance at 107");
        test(grid.transfer(b,withdraw,false,false)==units && grid.transfer(a,full,false,true)==BALANCE-units,
            "Recalculate the remaining payable amount after a competing order");
        var restore = ResourceStack.item(FORMS[index],quantity);
        test(grid.transfer(a,restore,true,true)==quantity && grid.stored(LOOSE)==BALANCE-units
            && grid.transfer(a,restore,true,false)==quantity && grid.stored(LOOSE)==BALANCE,
            "Return " + quantity + " of form " + index + " to " + x + " at round " + round);
        orders++;
    }

    private int held(int height, ItemStack sample) {
        long[] count = {0};
        for (var member : port(0,height,8).stockSources()) {
            member.visitStock((item,n) -> { if (sample.isStackableWith(item)) count[0]+=n; });
        }
        return Math.toIntExact(count[0]);
    }

    private void hopper(int step) {
        var direct = bus(0,-1,8);
        var hub = bus(1,-1,8);
        var grid = direct.network();
        int inlet = held(1,LOOSE), middle = held(0,LOOSE), outlet = held(-1,LOOSE);
        test(held(1,DECOY)==7 && inlet + middle + outlet + delivered == TOTAL,
            "Conserve the filtered feed at " + step + " (" + inlet + " + " + middle + " + " + outlet + " + " + delivered + ")");
        test(direct.online() && hub.online() && grid.stored(LOOSE)==outlet && grid.stored(DECOY)==0,
            "Direct and controller paths only see the outlet once");
        // Leave both an outstanding feed and a full destination through restart.
        if (!resume && step < 870) return;
        if (!resume && step==870) test(outlet==544,"Hopper reached a full, 32-stack destination");
        if ((!resume && delivered==512) || outlet==0) return;
        int n = Math.min(resume ? 64 : 512-delivered, Math.min(outlet,64));
        var order = ResourceStack.item(LOOSE,n);
        test(grid.transfer(hub,order,false,true)==n && grid.transfer(direct,order,false,false)==n
            && grid.stored(LOOSE)==outlet-n,"Settle the current hopper output");
        delivered+=n;
    }

    void step(int step) {
        if (!resume) menu(step);
        if (step==135) {
            if (resume) delivered = 512;
            balance(0);
            balance(6);
            if (resume) test(held(-1,LOOSE)==544,"Full outlet still present before the first withdrawal");
        }
        if (step>=150 && step<1110 && step%3==0) {
            trade(0,step/3);
            trade(6,step/3+1);
        }
        if (step>=150 && step%10==0) hopper(step);
    }

    boolean complete(int step) {
        if (step<1350 || step%10!=0) return false;
        int goal = resume ? TOTAL : 512;
        if (step<3000 && (delivered<goal || !resume && held(-1,LOOSE)<544)) return false;
        balance(0);
        balance(6);
        test(orders==640 && delivered==goal && held(-1,LOOSE)==(resume ? 0 : 544),
            "Repeated three-form orders and hopper checkpoint " + orders + " / " + delivered);
        log.accept("F04 / U06: 640 overlapping orders, 107 pearls in each store, "
            + delivered + " hopper deliveries, " + held(-1,LOOSE) + " waiting, 7 copper ore skipped");
        return true;
    }
}
