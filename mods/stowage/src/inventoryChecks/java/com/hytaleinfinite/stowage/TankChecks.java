package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bson.BsonDocument;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

/** Shared-rack balances cross a native block codec, a break and a paid tier change. */
final class TankChecks {
    private static Cistern tank(int tier) {
        var tank = Cistern.CODEC.decode(new BsonDocument("Kind", new BsonString(id(tier))));
        tank.identify(true);
        return tank;
    }

    private static String id(int tier) { return "Stowage_" + StoreKind.TIERS.get(tier) + "_Cistern"; }

    static void run() {
        int[] widths = {1,1,2,3,4,5};
        for (int tier=0; tier<widths.length; tier++) {
            int width = widths[tier];
            var tank = tank(tier);
            int base = tank.spec().capacity();
            check(tank.spec().tier()==tier && tank.spec().sockets()==width, "Cistern tier and sockets");
            for (var scale : StackScale.values()) {
                var gear = new TankGear(width).install(0,new ItemStack(scale.id));
                if (!scale.store) {
                    check(gear==null,"Refuse pack-only stack fittings on a cistern");
                    continue;
                }
                var loaded = tank(tier);
                loaded.gear(gear);
                int limit = (int)Math.min(Integer.MAX_VALUE, (long)base * scale.numerator / scale.denominator);
                var old = loaded.fluidPort(Direction.EAST);
                check(loaded.intact() && old.capacity()==limit && old.insert("Water",Integer.MAX_VALUE,false)==limit,
                    "Every storable scale respects native tank units");
                var paused = gear.change(0,"TankPower",Direction.UP,"Water",null);
                check(loaded.body(0).canFit(paused)==(limit<=base), "Reject capacity reduction with a paid surplus");
                var copy = Cistern.read(loaded.drops().getFirst());
                check(copy!=null && copy.gear().valid(width) && copy.body(0).capacity()==limit
                    && copy.volume()==limit, "Loaded tank gear and exact volume survive a sealed break");
                for (int next=tier+1; next<widths.length; next++) {
                    var promoted = copy.clone();
                    promoted.upgrade(id(next),copy.gear().resized(widths[next]));
                    var after = Cistern.read(promoted.drops().getFirst());
                    check(after!=null && after.gear().width()==widths[next] && after.body(0).capacity()>=limit
                        && after.body(0).extract("Water",Integer.MAX_VALUE,false)==limit,
                        "Loaded tank upgrade returns the exact previous volume");
                }
                check(old.extract("Water", Integer.MAX_VALUE,false)==limit,"Drain each tested tier");
                loaded.gear(new TankGear(width));
                check(old.insert("Water",1,false)==0 && loaded.body(0).capacity()==base,
                    "Fitting removal retires retained sockets");
            }
        }
        detached();
        equipment();
        disposal();
    }

    private static void detached() {
        var a=tank(0);
        var b=tank(0);
        b.gear(new TankGear(1).install(0,new ItemStack(StackScale.DOUBLE.id)));
        var bank = new Cistern.Body(List.of(a,b),0);
        check(bank.owner()==b && bank.capacity()==32000 && bank.insert("Water",17931,false)==17931,
            "One fitted upper section powers the whole bank");
        var lower = Cistern.read(a.drops().getFirst());
        var upper = Cistern.read(b.drops().getFirst());
        check(lower!=null && lower.body(0).excess() && lower.gear()==null && lower.volume()==16000
            && upper!=null && upper.gear()!=null && upper.volume()==1931, "No copied rack or lost excess when detached");
        var small = new Cistern.Body(List.of(lower,tank(0),tank(0)),0);
        var actor = UUID.randomUUID();
        var balance = small.balance(actor);
        check(balance!=null && balance.amount()==balance.capacity() && small.capacity()==24000
            && small.insert("Water",1,false)==0 && !small.exchange(actor,balance,"Water",16001),
            "Empty neighbour cannot unlock an overfull section");
        check(small.extract("Water",8000,false)==8000 && small.insert("Water",1,false)==1,
            "Withdrawing the exact excess releases the bank");
        var extreme = new TankGear(2).install(0,new ItemStack(StackScale.EXTREME.id))
            .install(1,new ItemStack(StackScale.EXTREME.id));
        var top = tank(2);
        top.gear(extreme);
        var huge = new Cistern.Body(List.of(tank(2),top),0);
        check(huge.capacity()==Integer.MAX_VALUE && huge.insert("Water",Integer.MAX_VALUE,false)==Integer.MAX_VALUE
            && huge.extract("Water",Integer.MAX_VALUE,false)==Integer.MAX_VALUE,"Never wrap a scaled column");
    }

    private static void equipment() {
        var pump=new ItemStack(Fitting.PUMP.upgrade);
        var gear=new TankGear(5).install(0,pump);
        check(gear!=null && gear.install(1,pump)==null && gear.install(1,new ItemStack(Fitting.MAGNET.id))==null,
            "One native liquid pump, no item magnets");
        gear=gear.change(0,"TankMode",Direction.WEST,"",null)
            .change(0,"TankFilter",Direction.WEST,"",new ItemStack(LiquidMeasure.WATER));
        var sample=gear.pump();
        check(sample.pipe.flow(Direction.WEST)==1 && sample.pipe.fluid(sample,Direction.WEST,"Water")
            && !sample.pipe.fluid(sample,Direction.WEST,"Lava"),"Pump filter binds the paid side to a liquid");
        gear=gear.install(1,new ItemStack(Fitting.EXPERIENCE.id));
        check(gear!=null && gear.experience() && gear.install(2,new ItemStack(Fitting.EXPERIENCE.id))==null,
            "A single separate XP pump coexists with the liquid pump");
        gear=gear.install(2,new ItemStack(StackScale.DOUBLE.id)).install(3,new ItemStack(StackScale.TRIPLE.id));
        check(gear.limit(8000)==48000 && gear.install(4,new ItemStack(StackScale.DOUBLE.id))==null,
            "Two multiplicative tank stack fittings");
        var copy=TankGear.CODEC.decode(TankGear.CODEC.encode(gear));
        check(copy.valid(5) && !copy.valid(4) && copy.experience() && copy.pump().pipe.flow(Direction.WEST)==1,
            "Reload validates socket width and pump settings");
    }

    private static void disposal() {
        var tank=tank(0);
        var gear=new TankGear(1).install(0,new ItemStack(Fitting.DISPOSAL.id));
        tank.gear(gear);
        var body=tank.body(0);
        check(body.insert("Water",7990,false)==7990 && body.insert("Water",20,true)==10,
            "Tank disposal starts disarmed");
        gear=gear.change(0,"TankArm",Direction.NORTH,"Water",null);
        tank.gear(gear);
        var otherFull=new AtomicBoolean(false);
        var gate=tank.fluidPort(Direction.NORTH);
        var port=FluidStore.limitedInput(gate,id -> otherFull.get());
        check(FluidLookup.identity(port)==tank.body(0) && port.insert("Water",20,true)==10 && port.amount()==7990
            && port.insert("Water",20,false)==10 && port.insert("Water",20,false)==0,
            "Prioritise real room on any other route over loss");
        otherFull.set(true);
        var actor=UUID.randomUUID();
        var payment=port.balance(actor);
        check(!port.exchange(actor,payment,"Water",8100) && port.insert("Water",20,true)==20
            && port.insert("Water",20,false)==20 && port.amount()==8000,"Only ordinary overflow may consume a surplus");
        otherFull.set(false);
        check(port.insert("Water",9,false)==0 && port.extract("Water",8000,false)==8000
            && port.insert("Lava",8001,false)==8000,"Recheck a retained route and isolate the original sample");
        otherFull.set(true);
        check(port.insert("Lava",7,false)==0,"Different liquid remains protected at overflow");
        tank.gear(gear.change(0,"TankPower",Direction.UP,"Water",null));
        check(!tank.gear().armed() && port.extract("Lava",1,false)==0,"Pause disarms and closes old fluid ports");
    }
}
