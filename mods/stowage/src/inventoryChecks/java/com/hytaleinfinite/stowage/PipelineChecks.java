package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class PipelineChecks {
    private PipelineChecks() {}

    static void run(String metal, String light) {
        var water = new ItemStack(LiquidMeasure.WATER);
        var ore = new ItemStack(metal, 17);
        var torch = new ItemStack(light, 3);
        for (var kind : List.of(Fitting.HOPPER, Fitting.PUMP)) {
            for (var id : List.of(kind.id, kind.upgrade)) {
                var module = new ItemStack(id);
                var rule = FittingRule.read(module);
                var pipe = rule.pipe;
                boolean advanced = kind.advanced(module);
                check(pipe.hand==0 && pipe.area==0 && pipe.radius==4,
                    "Saved pumps without new settings cannot start moving liquids");
                var installed = FittingRule.read(PackUnit.mount(module));
                check(installed != null && installed.pipe.area==0 && installed.pipe.hand==
                    (kind == Fitting.PUMP && advanced ? 1 : 0), "Fresh hand intake is an Advanced Pump default only");
                if (kind == Fitting.PUMP) {
                    for (int hand=0; hand<3; hand++) for (int world=0; world<3; world++) for (int radius=1; radius<=4; radius++) {
                        installed.pipe.hand=hand;
                        installed.pipe.area=world;
                        installed.pipe.radius=radius;
                        var saved=installed.write(module);
                        var live=FittingRule.read(PackUnit.mount(saved));
                        check(live!=null && live.pipe.hand==hand && live.pipe.area==world && live.pipe.radius==radius,
                            "A configured pump keeps hand, world and radius choices when remounted");
                    }
                }
                var bounds=installed.pipe;
                bounds.hand=3;
                check(!bounds.valid(module),"Reject an unknown hand mode");
                bounds.hand=0;
                bounds.area=-1;
                check(!bounds.valid(module),"Reject an unknown world mode");
                bounds.area=0;
                for (int radius : new int[]{0,5}) {
                    bounds.radius=radius;
                    check(!bounds.valid(module),"Keep searches inside paid range");
                }
                if (kind==Fitting.HOPPER) {
                    bounds.radius=4;
                    bounds.hand=1;
                    check(!bounds.valid(module),"Hoppers cannot operate held containers");
                }
                check(pipe.valid(module) && pipe.period() == 30 && pipe.limit(kind == Fitting.PUMP) ==
                    (kind == Fitting.PUMP ? 250 : 1), "Bounded default " + id);
                if (kind == Fitting.HOPPER) check(pipe.flow(Direction.UP) == 1 && pipe.flow(Direction.DOWN) == 2, "Gravity directions");
                else check(!pipe.due(30), "Pumps begin closed");
                pipe.close();
                for (var side : Direction.ALL) {
                    pipe.turn(side);
                    check(pipe.flow(side) == 1 && pipe.due(30) && !pipe.due(29), "Independent input at " + side);
                    pipe.turn(side);
                    check(pipe.flow(side) == 2, "Independent output at " + side);
                    pipe.turn(side);
                    check(pipe.flow(side) == 0, "Close " + side);
                }
                pipe.turn(Direction.UP);
                if (advanced) {
                    check(pipe.sample(kind, Direction.SOUTH, kind == Fitting.HOPPER ? ore : water), "Set one face sample");
                    if (kind == Fitting.PUMP) {
                        check(!pipe.fluid(rule, Direction.SOUTH, "Lava") && pipe.fluid(rule, Direction.SOUTH, "Water")
                            && pipe.fluid(rule, Direction.NORTH, "Lava"), "Liquid gate applies to one face");
                    } else {
                        var empty = new SimpleItemContainer((short)1);
                        check(!pipe.item(rule, Direction.SOUTH, torch, empty) && pipe.item(rule, Direction.SOUTH, ore, empty)
                            && pipe.item(rule, Direction.NORTH, torch, empty), "Item gate applies to one face");
                    }
                }
                for (int i = 0; i < 12; i++) {
                    pipe.batch(advanced);
                    pipe.speed(advanced);
                    check(FittingRule.read(rule.write(module)).pipe.valid(module), "Legal rate and batch persist");
                }
            }
        }
        var a = new SimpleItemContainer((short)2);
        var b = new SimpleItemContainer((short)1);
        a.setItemStackForSlot((short)0, torch, false);
        a.setItemStackForSlot((short)1, ore, false);
        b.setItemStackForSlot((short)0, ore.withQuantity(61), false);
        var first = ContainerPort.of(a);
        var second = ContainerPort.of(b);
        check(MachineFeed.transfer(null, first,1,second,2,16,s -> true,() -> true) == 3
            && Cargo.count(a,ore) == 14 && Cargo.count(b,ore) == 64 && Cargo.count(a,torch) == 3, "Skip incompatible and accept partial stock");
        check(MachineFeed.transfer(null, first,1,second,2,16,s -> true,() -> true) == 0
            && MachineFeed.transfer(null, first,1,first,1,16,s -> true,() -> true) == 0
            && MachineFeed.transfer(null, second,2,first,1,16,s -> true,() -> false) == 0, "Full, overlapping and denied routes");
        var source = new FluidStore(2000);
        var sink = new FluidStore(1000);
        source.insert("Water", 1000, false);
        sink.insert("Water", 750, false);
        check(MachineFeed.pump(source.output(),1,sink.input(),2,1000,() -> true) == 250
            && source.amount() == 750 && sink.amount() == 1000, "Pump only accepted volume");
        check(MachineFeed.pump(source.output(),1,source.input(),2,500,() -> true) == 0
            && MachineFeed.pump(sink,2,source,1,500,() -> false) == 0, "No liquid loops or revoked transfer");
    }
}
