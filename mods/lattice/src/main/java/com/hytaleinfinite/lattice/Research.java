package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/** Persist the offers at the docking station. The floating worker is disposable. */
final class Research {
    static final int DAILY=8;
    static final int PER_RANK=4;
    private static final String MONEY="Ingredient_Life_Essence";
    record Trade(String payment,int price,String reward,int amount) {
        ItemStack cost() { return new ItemStack(payment,price); }
        ItemStack result() { return new ItemStack(reward,amount); }
    }
    private static Trade sell(int cost,String item,int n) { return new Trade(MONEY,cost,"Lattice_"+item,n); }
    private static Trade buy(String item,int n) { return new Trade("Lattice_"+item,n,MONEY,1); }
    private static final List<List<Trade>> LEVELS=List.of(
        List.of(sell(3,"Prism",4),sell(2,"Meteorite_Compass",1)),
        List.of(buy("Charged_Prism",3),buy("Silicon",5),sell(5,"Sky_Stone",8)),
        List.of(buy("Prism_Glass",2),sell(5,"Phase_Crystal",4)),
        List.of(buy("Matter_Ball",5),sell(10,"Silicon_Press",1),sell(10,"Logic_Press",1),
            sell(10,"Calculation_Press",1),sell(10,"Engineering_Press",1)),
        List.of(new Trade(MONEY,8,"Ingredient_Tree_Sap",5))
    );

    static final BuilderCodec<Research> CODEC=BuilderCodec.builder(Research.class,Research::new)
        .append(new KeyedCodec<>("Invited",Codec.BOOLEAN),(r,v)->r.invited=v,r->r.invited).add()
        .append(new KeyedCodec<>("Rotation",Codec.LONG),(r,v)->r.seed=v,r->r.seed).add()
        .append(new KeyedCodec<>("Sales",Codec.INTEGER),(r,v)->r.sales=Math.clamp(v,0,16),r->r.sales).add()
        .append(new KeyedCodec<>("Day",Codec.LONG),(r,v)->r.day=v,r->r.day).add()
        .append(new KeyedCodec<>("Used",Codec.INT_ARRAY),(r,v)->r.used=Arrays.copyOf(v,9),r->r.used).add().build();
    boolean invited;
    private long seed=ThreadLocalRandom.current().nextLong();
    private int sales;
    private long day=Long.MIN_VALUE;
    private int[] used=new int[9];
    private List<Trade> roster;

    Research copy() {
        var d=new Research();
        d.invited=invited;
        d.seed=seed;
        d.sales=sales;
        d.day=day;
        d.used=used.clone();
        return d;
    }

    int rank() { return 1+sales/PER_RANK; }
    int advance() { return rank()==LEVELS.size() ? 0 : PER_RANK-sales%PER_RANK; }

    List<Trade> offers() {
        if (roster==null) {
            var options=new ArrayList<Trade>();
            var random=new Random(seed);
            for (var level:LEVELS) {
                var choices=new ArrayList<>(level);
                if (choices.size()>2) Collections.shuffle(choices,random);
                options.addAll(choices.subList(0,Math.min(2,choices.size())));
            }
            roster=List.copyOf(options);
        }
        return roster.subList(0,Math.min(roster.size(),rank()*2));
    }

    static long today(World world) {
        var time=world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        return Math.floorDiv(time.getGameTime().getEpochSecond(),86400L);
    }
    int remaining(int index,long today) {
        return today>day ? DAILY : Math.clamp(DAILY-used[index],0,DAILY);
    }

    String exchange(Device station,int index,ItemContainer inventory) {
        if (!invited || !station.online() || !station.attached() || station.research!=this) return "Researcher unavailable";
        if (index<0 || index>=offers().size()) return "Choose a trade";
        var world=station.grid.world;
        long now=today(world);
        if (remaining(index,now)==0) return "Sold out for today";
        var offer=offers().get(index);
        var port=ContainerPort.of(inventory);
        var reward=offer.result();
        if (port.insert(reward,true)!=reward.getQuantity()) return "Make room for the reward";
        var cost=offer.cost();
        int available=0;
        for (short i=0;i<inventory.getCapacity() && available<offer.price;i++) {
            var stack=inventory.getItemStack(i);
            if (!ItemStack.isEmpty(stack) && stack.isStackableWith(cost)) available+=stack.getQuantity();
        }
        if (available<offer.price) return "Not enough materials";
        int paid=0;
        while (paid<offer.price) {
            var taken=port.extract(offer.price-paid,cost::isStackableWith,false);
            if (ItemStack.isEmpty(taken)) {
                if (paid>0) deliver(station,port,cost.withQuantity(paid));
                return "Payment changed";
            }
            paid+=taken.getQuantity();
        }
        if (now>day) {
            day=now;
            Arrays.fill(used,0);
        }
        used[index]++;
        int before=rank();
        if (sales<PER_RANK*4) sales++;
        station.changed();
        deliver(station,port,reward);
        return rank()>before ? "Rank "+rank()+" unlocked" : "Trade complete";
    }

    private static void deliver(Device d,ContainerPort port,ItemStack stack) {
        int left=stack.getQuantity()-port.insert(stack,false);
        if (left>0) DroppedItems.scatter(d.grid.world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),
            List.of(stack.withQuantity(left)));
    }
}
