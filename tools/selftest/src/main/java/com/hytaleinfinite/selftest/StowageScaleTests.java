package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.ReturnTrip;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

/** World and UI coverage for counted stock, native withdrawals and target-preserving Restock. */
final class StowageScaleTests {
    private static final int X = 2058, Y = 215, Z = 2073;
    private static final String ORE = "Ore_Copper", BAR = "Ingredient_Bar_Copper";
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer belt;
    private ItemContainer pockets;

    StowageScaleTests(World world, PretendPlayer user, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.user = user;
        this.check = check;
    }

    private void test(boolean pass, String what) { check.accept(pass, what + " / " + user.text("Notice")); }
    private void put(int dx, int dy, int dz, String kind) {
        test(Blocks.place(world,X+dx,Y+dy,Z+dz,kind,Direction.UP), "Place " + kind);
    }
    private ItemPort port(int dx) { return ItemLookup.find(world,X+dx,Y,Z,Direction.EAST); }
    private long count(int dx, String id) {
        long[] tally = {0};
        for (var view : port(dx).stockSources())
            view.visitStock((s,n) -> { if (id.equals(s.getItemId())) tally[0] += n; });
        return tally[0];
    }
    private void set(int i, ItemStack item) { belt.setItemStackForSlot((short)i, item, false); }
    private void open() { user.open(StorePage.open(user.ref(), BlockModule.getBlockEntity(world,X,Y,Z))); }
    private void prepare() {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        var hot = store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,store);
        belt = hot.getInventory();
        pockets = store.getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        pockets.clear();
        belt.clear();
        set(1,new ItemStack("Stowage_Stack_4"));
        set(2,new ItemStack("Stowage_Stack_2"));
        set(3,new ItemStack("Stowage_Stack_Extreme"));
        put(0,-1,0,"Rock_Stone");
        put(0,-1,2,"Rock_Stone");
        put(0,0,0,"Stowage_Field_Barrel");
        user.stand(X+.5,Y,Z+2.5);
    }
    private void testList() {
        var bar = new ItemStack(BAR);
        var shell = new ItemStack("Stowage_Gold_Pack");
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack(Pack.RESTOCK)) && bag.fit(new ItemStack(Pack.DEPOSIT))
            && bag.fit(new ItemStack("Stowage_Advanced_Compactor")) && bag.target(bar,9), "Prepare compactor packing list");
        set(4,bag.write(shell));
        var owner = new ReturnTrip.Slot(belt,(short)4);
        var before = owner.get();
        var trip = ReturnTrip.preview(world, BlockPos.pack(X,Y,Z), user.ref().getUuid(), owner, null, ReturnTrip.Mode.BOTH);
        test(trip != null && trip.supplied()==9 && trip.stowed()==0 && count(0,BAR)==19 && before==owner.get(),
            "Packing list preview leaves both balances unchanged");
        test(trip.confirm() && !trip.confirm() && Pack.read(owner.get()).total(bar)==9 && count(0,BAR)==10,
            "Exactly nine bars arrive without compaction or duplicate credit");
        trip = ReturnTrip.preview(world, BlockPos.pack(X,Y,Z), user.ref().getUuid(), owner, null, ReturnTrip.Mode.BOTH);
        test(trip.supplied()==0 && trip.stowed()==0 && !trip.confirm(), "Second press has no work");
    }
    void play(int step) {
        var ore = new ItemStack(ORE);
        switch (step) {
            case 0 -> prepare();
            case 6, 32 -> open();
            case 10, 36 -> user.click("Rig");
            case 14 -> user.click("Belt",1,false);
            case 18 -> {
                test(ItemStack.isEmpty(belt.getItemStack((short)1)) && user.text("Modules").contains("x4"), "Scale socket fitted");
                user.dismiss();
            }
            case 23 -> {
                var input = port(0).stockInputs(ore).getFirst();
                test(input.bulkStock() && input.insertStock(ore,97,true)==97 && count(0,ORE)==0, "Simulate four native stacks");
                test(input.insertStock(ore,97,false)==97 && count(0,ORE)==97, "Store 97 at a native limit of 25");
                var got = port(0).extract(1000, s -> ORE.equals(s.getItemId()), false);
                test(got != null && got.getQuantity()==25 && count(0,ORE)==72, "Ordinary pipe receives one native stack");
            }
            case 40 -> user.click("Belt",2,false);
            case 44 -> {
                test(!ItemStack.isEmpty(belt.getItemStack((short)2)) && user.text("Modules").contains("x4") && count(0,ORE)==72,
                    "Reject lower capacity without charging");
                user.click("RigPause");
            }
            case 48 -> {
                test(!user.text("Modules").contains("Paused") && count(0,ORE)==72, "Reject unsafe pause");
                user.click("Belt",3,false);
            }
            case 52 -> {
                test(user.text("Modules").contains("2,147,483,647") && ItemStack.isEmpty(belt.getItemStack((short)3))
                    && "Stowage_Stack_4".equals(pockets.getItemStack((short)0).getItemId()) && count(0,ORE)==72,
                    "Direct paid conversion returns the original fitting");
                user.click("RigExit");
            }
            case 56 -> user.click("Cargo",0,true);
            case 60 -> {
                test(count(0,ORE)==71, "One-at-a-time withdrawal from an extended stack");
                user.dismiss();
            }
            case 65 -> {
                var input = port(0).stockInputs(ore).getFirst();
                test(input.insertStock(ore,Integer.MAX_VALUE,false)==Integer.MAX_VALUE
                    && count(0,ORE)==Integer.MAX_VALUE+71L, "Counted catalogue passes the signed integer boundary");
                test(port(0).insert(new ItemStack(BAR,19),false)==19, "Supply the unprocessed bars");
                testList();
            }
            case 72 -> {
                put(3,-1,0,"Rock_Stone");
                put(3,-1,2,"Rock_Stone");
                user.stand(X+3.5,Y,Z+2.5);
                var shell = new ItemStack(Pack.IRON);
                var bag = Pack.read(shell);
                test(bag.fit(new ItemStack("Stowage_Stack_1_5")) && bag.protect(0), "Prepare a protected scaled pack");
                set(0,bag.write(shell));
                test(PretendPlayer.placeHeld(user.ref().getReference(),new Vector3i(X+3,Y,Z),RotationTuple.NONE),
                    "Place a protected scaled pack");
            }
            case 79 -> {
                var pack = port(3);
                test(pack != null && pack.bulkStock() && pack.insertStock(ore,90,true)==90 && count(3,ORE)==0,
                    "Placed pack previews counted stock");
                test(pack.insertStock(ore,90,false)==90 && count(3,ORE)==90, "Placed pack accepts counted stock");
                test(pack.extractStock(ore,45,true)==45 && count(3,ORE)==90
                    && pack.extractStock(ore,45,false)==45 && count(3,ORE)==45, "Placed pack settles across multiple scaled stacks");
                test(pack.extract(999, s -> true,false).getQuantity()==25 && count(3,ORE)==20,
                    "Ordinary output remains bounded after counted removal");
            }
        }
    }
    void verify() {
        check.accept(count(0,ORE)==Integer.MAX_VALUE+71L && count(0,BAR)==10,"Reload retains the full long balance and target payment");
        check.accept(count(3,ORE)==20,"Reload retains the protected pack and remaining stock");
        var sample = new ItemStack(ORE);
        var output = port(0).stockSources().getFirst();
        check.accept(output.extractStock(sample,Integer.MAX_VALUE,true)==Integer.MAX_VALUE && count(0,ORE)==Integer.MAX_VALUE+71L
            && output.extractStock(sample,Integer.MAX_VALUE,false)==Integer.MAX_VALUE && count(0,ORE)==71,
            "Withdraw a full signed-int count without native stack expansion");
    }
}
