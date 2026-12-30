package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.CropHarvest;
import com.hytaleinfinite.kinetic.farm.FarmSupplies;
import com.hytaleinfinite.kinetic.farm.FarmUse;
import com.hytaleinfinite.rootstock.Fields;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.ReturnTrip;
import com.hytaleinfinite.stowage.StorePage;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.selftest.FlowTrials.site;

/** One wheel pass, five charged beds, two real rolls of the same route competing for packets. */
final class SharedHarvest {
    private static final long ROW=site(18,12), HUB=site(18,19), BIN=offset(HUB,WEST), SEEDS=offset(HUB,EAST),
        ARCHIVE=site(23,18), SPARE=site(23,21);
    private static final String NATURE="Plant_Seeds_Rootstock_Nature", PRODUCT="Rootstock_Nature_Essence";
    private static final short HAND=0, BAG=1;
    private final FlowTrials t;
    private final ItemStack seed=new ItemStack(NATURE), essence=new ItemStack(PRODUCT);
    private final Pack[] packs={Pack.read(new ItemStack(Pack.IRON)),Pack.read(new ItemStack(Pack.IRON))};
    private final ItemContainer[] bars=new ItemContainer[2];
    private final ItemStack[] loaded=new ItemStack[2];
    private MachinePermissions.Registration claim;

    SharedHarvest(FlowTrials t) { this.t=t; }
    private void test(boolean ok,String name) { t.test(ok,"Shared harvest / "+name); }
    private static ItemContainer bar(PretendPlayer player) {
        var ref=player.ref().getReference();
        var db=ref.getStore();
        Player.setGameMode(ref,GameMode.Adventure,db);
        var hot=db.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,db);
        return hot.getInventory();
    }
    private int balance() {
        return t.store(SEEDS).contents().stream().filter(i->NATURE.equals(i.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void start() {
        for(int i=-2;i<=2;i++) {
            t.place(offset(ROW,i,-1,0),"Rootstock_Awakened_Supremium_Farmland");
            t.place(offset(ROW,i,-1,3),"Rock_Stone");
            t.place(offset(HUB,i,-1,2),"Rock_Stone");
        }
        t.put(HUB,Cabinet.CONTROLLER);
        t.put(BIN,Cabinet.DRAWER);
        t.put(SEEDS,Cabinet.CHEST);
        t.put(ARCHIVE,"Furniture_Crude_Chest_Small");
        t.put(SPARE,Cabinet.DRAWER);
        bars[1]=bar(t.b);
        bars[1].clear();
        t.b.stand(x(ROW)+.5,y(ROW),z(ROW)+3.5);
        test(Cabinet.toggleLock(t.world,BIN,t.a.ref().getUuid(),essence) && t.items(SEEDS).insert(seed.withQuantity(17),false)==17,
            "Reserve the harvest and prepay seventeen seeds");
        bars[1].setItemStackForSlot(HAND,new ItemStack(FarmSupplies.WHEEL),false);
        bars[1].setItemStackForSlot(BAG,t.items(SEEDS).extract(6,i->NATURE.equals(i.getItemId()),false),false);
    }

    private void sow() {
        var bed=new Vector3i(x(ROW),y(ROW)-1,z(ROW));
        var b=bars[1];
        test(FarmUse.use(t.world,t.b.ref(),bed) && seed.equals(b.getItemStack(BAG))
            && !FarmUse.use(t.world,t.b.ref(),bed) && seed.equals(b.getItemStack(BAG))
            && FarmSupplies.WHEEL.equals(b.getItemStack(HAND).getItemId()),"Five paid seeds, occupied beds reject a second pass");
        test(t.items(SEEDS).insert(b.getItemStack(BAG),false)==1 && balance()==12,"Return the unplanted seed");
        b.removeItemStackFromSlot(BAG);
        for (int i=-2;i<=2;i++) test(FarmUse.crop(seed)==Blocks.withoutState(Blocks.type(t.world,x(ROW)+i,y(ROW),z(ROW))),"Planted "+i);
    }

    private void grow() {
        for(int i=-2;i<=2;i++) {
            int x=x(ROW)+i,y=y(ROW),z=z(ROW);
            var before=Blocks.type(t.world,x,y,z);
            if(before.getGathering()!=null && before.getGathering().isHarvestable()) continue;
            test(Fields.advance(t.world,x,y,z,false) && Blocks.type(t.world,x,y,z)!=before,"Advance one legal stage at "+i);
        }
    }

    private void reap() {
        var full=new SimpleItemContainer((short)1);
        var rock=new ItemStack("Rock_Stone");
        full.setItemStackForSlot(HAND,rock,false);
        for (int i=0;i<5;i++) {
            long p=offset(ROW,i-2,0,0);
            var crop=CropHarvest.inspect(t.world,p,CropHarvest.Mode.PICK,0,List.of());
            var pack=packs[i%2];
            long before=pack.total(essence);
            test(crop!=null && !crop.collect(t.world,full) && rock.equals(full.getItemStack(HAND))
                && crop.collect(t.world,pack.items()) && pack.total(essence)>before
                && !crop.collect(t.world,pack.items()),"Full, successful and duplicate harvest "+i);
        }
        for(var pack:packs) test(pack.total(seed)<=6 && pack.fit(new ItemStack(Pack.DEPOSIT)) && pack.fit(new ItemStack(Pack.RESTOCK))
            && pack.target(seed,6),"Retain seed bonuses towards the six-packet list");
        // Saturate the sole matching destination. Keep this stock separate from the measured harvest.
        int size=essence.getItem().getMaxStack();
        for(int n=t.store(BIN).capacity(0);n>0;n-=size) {
            int count=Math.min(n,size);
            test(t.items(BIN).insert(essence.withQuantity(count),false)==count,"Fill the locked destination");
        }
        test(t.items(BIN).insert(essence,false)==0,"Full bin accepts no more");
    }

    private void equip() {
        bars[0]=bar(t.a);
        bars[1].setItemStackForSlot((short)4,bars[1].getItemStack(HAND),false);
        for (int i=0;i<2;i++) {
            var player=i==0?t.a:t.b;
            player.stand(x(HUB)+i+.5,y(HUB),z(HUB)+2.5);
            loaded[i]=packs[i].write(new ItemStack(Pack.IRON));
            bars[i].setItemStackForSlot(HAND,new ItemStack(Pack.TAG),false);
            bars[i].setItemStackForSlot(BAG,loaded[i],false);
        }
    }

    private void full() {
        var trip=ReturnTrip.preview(t.world,HUB,t.a.ref().getUuid(),new ReturnTrip.Slot(bars[0],BAG),
            new ReturnTrip.Slot(bars[0],HAND),ReturnTrip.Mode.STOW);
        test(trip.problem().isEmpty() && trip.stowed()==0 && trip.lines().stream().anyMatch(l->l.reason().equals("Store full"))
            && !trip.confirm() && loaded[0].equals(bars[0].getItemStack(BAG)),"No payment on full preview");
        int n=t.store(BIN).capacity(0);
        while (t.store(BIN).count(0)>0) {
            var stack=t.items(BIN).extract(essence.getItem().getMaxStack(),i->PRODUCT.equals(i.getItemId()),false);
            test(!ItemStack.isEmpty(stack) && t.items(SPARE).insert(stack,false)==stack.getQuantity(),"Archive filler");
        }
        test(t.store(SPARE).count(0)==n && t.store(BIN).locked(),"Empty sample stays reserved");
    }

    private void audit(int done) {
        int count=0,paid=0;
        for(int i=0;i<2;i++) {
            var stack=bars[i].getItemStack(BAG);
            if(i>=done) {
                test(loaded[i].equals(stack),"Uncommitted or stale bag "+i+" unchanged");
                continue;
            }
            var bag=Pack.read(stack);
            count+=Math.toIntExact(packs[i].total(essence));
            paid+=6-Math.toIntExact(packs[i].total(seed));
            var extras=Containers.stacks(packs[i].items()).stream()
                .filter(s->!PRODUCT.equals(s.getItemId()) && !NATURE.equals(s.getItemId())).toList();
            test(bag!=null && bag.total(seed)==6 && bag.total(essence)==0 && Containers.stacks(bag.items()).containsAll(extras),
                "Pack "+i+" has paid seeds and retained any other drops");
        }
        test(t.store(BIN).count(0)==count && balance()==12-paid,"Committed "+done+" harvests / "+count+" essence and "+paid+" seeds");
    }

    private void save() {
        var wheel=bars[1].getItemStack((short)4)
            .withMetadata("Packets",Codec.INTEGER,balance())
            .withMetadata("Yield",Codec.INTEGER,t.store(BIN).count(0));
        test(t.items(ARCHIVE).insert(wheel,false)==1,"Keep a receipt on the original wheel");
        bars[1].removeItemStackFromSlot((short)4);
        for(var bar:bars) for(short slot : new short[]{HAND,BAG}) {
            test(t.items(ARCHIVE).insert(bar.getItemStack(slot),false)==1,"Archive each paid tag and bag once");
            bar.removeItemStackFromSlot(slot);
        }
    }

    void play(int step) {
        switch(step) {
            case 1 -> start();
            case 8 -> sow();
            case 180,240,300,360,420,480,540 -> grow();
            case 601 -> reap();
            case 716 -> equip();
            case 721 -> {
                for(var player:List.of(t.a,t.b)) player.open(StorePage.open(player.ref(),
                    BlockModule.getBlockEntity(t.world,x(HUB),y(HUB),z(HUB))));
            }
            case 725 -> { t.a.click("Bind"); t.b.click("Bind"); }
            case 729 -> full();
            case 734 -> { t.a.click("Both"); t.b.click("Both"); }
            case 738 -> {
                claim=MachinePermissions.register(c->c.world()==t.world && c.x()==x(SEEDS) && c.y()==y(SEEDS) && c.z()==z(SEEDS)
                    && t.a.ref().getUuid().equals(c.builder()) ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                t.a.click("Confirm");
            }
            case 742 -> {
                claim.close();
                audit(0);
                t.a.click("Both");
            }
            case 746 -> t.a.click("Confirm");
            case 750 -> { audit(1); t.b.click("Confirm"); }
            case 754 -> { audit(1); t.b.click("Confirm"); }
            case 758 -> { audit(2); t.a.dismiss(); t.b.dismiss(); }
            case 763 -> save();
        }
    }

    void verify() {
        var wheel=t.items(ARCHIVE).extract(1,i->FarmSupplies.WHEEL.equals(i.getItemId()),true);
        test(wheel!=null && Integer.valueOf(balance()).equals(wheel.getFromMetadataOrNull("Packets",Codec.INTEGER))
            && Integer.valueOf(t.store(BIN).count(0)).equals(wheel.getFromMetadataOrNull("Yield",Codec.INTEGER))
            && t.store(BIN).locked() && t.store(BIN).count(0)>=5
            && t.store(SPARE).count(0)==t.store(SPARE).capacity(0),"Restore full spare drawer and exact measured roll");
        for(int i=0;i<2;i++) {
            var loaded=t.items(ARCHIVE).extract(1,it->Pack.IRON.equals(it.getItemId()),false);
            var pack=Pack.read(loaded);
            test(pack!=null && pack.total(seed)==6 && pack.total(essence)==0,"Six paid seeds in archived bag "+i);
        }
        test(t.items(ARCHIVE).extract(1,it->Pack.IRON.equals(it.getItemId()),true)==null,"No duplicate paid bags");
    }
}
