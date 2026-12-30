package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;
import static com.hytaleinfinite.stowage.NetworkChecks.create;

/** Cross the three independent utility positions with withdrawal-only saves and real intake methods. */
@SuppressWarnings("deprecation")
final class OverflowChecks {
    private static final String WATER = "Water";

    private static DrawerFittings setup(int slot, DrawerUtility tool) {
        return DrawerFittings.empty().with(slot,tool)
            .with((slot+1)%3, new DrawerUtility(DrawerUtility.Type.Signal).change("UtilityRun",2))
            .with((slot+2)%3, new DrawerUtility(DrawerUtility.Type.Puller));
    }

    static void run(String ore, Map<String,Item> items, BiFunction<String,Integer,Item> definition) {
        namedLiquid();
        var saved = items.get(ore);
        try {
            for (int socket=0; socket<3; socket++) {
                items.put(ore, definition.apply(ore,100));
                var sample = new ItemStack(ore);
                var overflow = new DrawerUtility(DrawerUtility.Type.Overflow);
                var tray = create(Cabinet.DRAWER);
                var rack = setup(socket,overflow).install(DrawerFittings.PREFIX+"Single",4);
                check(tray.fit(rack) && tray.toggleLock(sample) && tray.acceptAmount(sample,100,false)==100,
                    "Full paid native stack before definition change");
                check(tray.fit(rack.with(socket,overflow.overflow(ore))) && tray.portOverflow(sample),
                    "Confirm disposal on socket " + (socket+1));
                var encoded = Cabinet.CODEC.encode(tray);
                items.put(ore,definition.apply(ore,10));
                legacyItems(Cabinet.CODEC.decode(encoded),ore,socket);
                legacyLiquid(socket);
            }
        } finally {
            items.put(ore,saved);
        }
        overfullColumn();
        cartridges(ore);
        alternatives();
    }

    private static void namedLiquid() {
        // A powered Interface can serve a liquid other than its first output.
        var water = new FluidStore(100);
        water.set(WATER, 41);
        var multi = new FluidPort() {
            @Override public String fluid() { return "Lava"; }
            @Override public int amount() { return 1; }
            @Override public int capacity() { return 100; }
            @Override public int extract(String id, int n, boolean preview) { return water.extract(id,n,preview); }
            @Override public int insert(String id, int n, boolean preview) {
                check(StockTransfer.preserving(), "Fluid refunds keep their physical value");
                return water.insert(id,n,preview);
            }
        };
        var receiver = new FluidPort() {
            @Override public String fluid() { return ""; }
            @Override public int amount() { return 0; }
            @Override public int capacity() { return 7; }
            @Override public int extract(String id, int n, boolean preview) { return 0; }
            @Override public int insert(String id, int n, boolean preview) {
                check(WATER.equals(id), "Named delivery keeps the requested liquid");
                return Math.min(n, preview ? 7 : 2);
            }
        };
        check(FluidLookup.move(multi,receiver,7)==0 && FluidLookup.move(multi,receiver,WATER,7)==2
            && water.amount()==39, "Named transfer ignores unrelated volume and returns five unspent mB");
    }

    private static void legacyItems(Cabinet tray, String ore, int socket) {
        var offer = new ItemStack(ore,7);
        var other = create(Cabinet.CHEST);
        check(tray.available() && tray.capacity(0)==10 && tray.count(0)==100
            && tray.fittings().utilityCount()==3 && tray.fittings().discards(0,ore), "Restore armed excess");
        for (var simulate : List.of(true,false)) {
            check(!tray.portOverflow(offer) && tray.acceptAmount(offer,7,simulate)==0
                && tray.fromUtility(0,offer,simulate)==0 && Wall.portInsert(List.of(tray),offer,simulate)==0
                && tray.count(0)==100,"Over-limit tray refuses every automated input");
            check(Wall.portInsert(List.of(tray,other),offer,simulate)==7 && tray.count(0)==100
                && other.quantity(offer)==(simulate ? 0 : 7),"Alternative stock is credited exactly once");
        }
        check(tray.withdrawAmount(offer,92,false)==92,"Withdrawal restores two units of usable space");
        var moved = Packed.read(Packed.drops(tray).getFirst());
        check(moved.count(0)==8 && Disposal.preserve(() -> Wall.portInsert(List.of(moved),offer,true))==2
            && moved.count(0)==8 && Wall.portInsert(List.of(moved),offer,true)==7 && moved.count(0)==8,
            "Physical-only tag preview differs from a destructive pipe preview");
        check(Disposal.preserve(() -> Wall.portInsert(List.of(moved),offer,false))==2 && moved.count(0)==10
            && Wall.portInsert(List.of(moved),offer,false)==7 && moved.count(0)==10,"Only armed pipe may destroy surplus");
        var fresh = new DrawerUtility(DrawerUtility.Type.Overflow);
        check(moved.fit(moved.fittings().with(socket,null)) && !moved.portOverflow(offer)
            && moved.fit(moved.fittings().with(socket,fresh)) && !moved.portOverflow(offer)
            && moved.fromUtility(0,offer,false)==0 && moved.count(0)==10, "Replacement cannot inherit consent");
        check(!moved.fit(moved.fittings().with((socket+1)%3,fresh.overflow(ore))),"No duplicate disposal hardware");
    }

    private static Cistern split() {
        return Cistern.CODEC.decode(new BsonDocument("Kind",new BsonString("Stowage_Fluid_Drawer_2")));
    }

    private static void legacyLiquid(int socket) {
        var tank = split();
        var tool = new DrawerUtility(DrawerUtility.Type.Overflow).change("UtilityCell",2);
        var rack = setup(socket,tool.overflow(WATER)).install(DrawerFittings.PREFIX+"8",4);
        check(tank.body(1).insert(WATER,1,false)==1 && tank.toggle(1) && tank.fit(rack),"Paid liquid disposal");
        var old = Cistern.CODEC.encode(tank).asDocument();
        old.getArray("Cells").get(1).asDocument().put("Volume",new BsonInt32(128_000));
        var restored = Cistern.CODEC.decode(old);
        interruptedPump(Cistern.CODEC.decode(old));
        var source = restored.fluidPort(Direction.EAST);
        check(restored.intact() && source.capacity()==64_000 && source.amount()==128_000
            && source.insert(WATER,7,true)==0 && source.insert(WATER,7,false)==0
            && source.extract(WATER,64_002,true)==64_002 && source.amount()==128_000,
            "Armed old liquid maximum is withdrawal only");
        check(source.extract(WATER,64_002,false)==64_002 && source.amount()==63_998,"Exact liquid debit");
        var loaded = Cistern.read(restored.drops().getFirst());
        var port = loaded.fluidPort(Direction.EAST);
        check(StockTransfer.preserve(() -> port.insert(WATER,7,true))==2 && port.amount()==63_998,
            "A paid outlet quotes only the two free mB");
        check(port.amount()==63_998 && port.insert("Lava",7,false)==0
            && port.insert(WATER,7,true)==7 && port.amount()==63_998
            && port.insert(WATER,7,false)==7 && port.amount()==64_000,
            "Explicit single-cell inlet can discard the five matching excess mB");
        check(StockTransfer.preserve(() -> port.insert(WATER,7,false))==0 && port.amount()==64_000,
            "A paid outlet cannot be charged for liquid disposal");
        check(loaded.fit(loaded.fittings().with(socket,null)) && !port.canInsert()
            && loaded.fit(loaded.fittings().with(socket,tool)) && loaded.fluidPort(Direction.EAST).insert(WATER,7,false)==0
            && loaded.body(1).amount()==64_000, "Liquid removal retires the handle, replacement starts disarmed");
    }

    private static void interruptedPump(Cistern source) {
        var from = source.fluidPort(Direction.EAST);
        var sink = new FluidStore(100);
        int[] phase = {0};
        var to = FluidStore.gated(sink, () -> phase[0] < 2,true,false);
        int paid = MachineFeed.pump(from,1,to,2,7,() -> { ++phase[0]; return true; });
        check(paid==0 && sink.amount()==0 && source.body(1).amount()==128_000,
            "Revocation between quote and debit lost liquid from an over-limit source: left=" + source.body(1).amount());
        var tiny = new FluidStore(3);
        phase[0]=0;
        check(MachineFeed.pump(from,1,tiny,2,7,() -> { if (++phase[0]==2) tiny.insert(WATER,2,false); return true; })==1
            && tiny.amount()==3 && source.body(1).amount()==127_999,"A late competing payment can only debit one mB");
    }

    private static Cistern section() {
        var c = Cistern.CODEC.decode(new BsonDocument("Kind",new BsonString("Stowage_Field_Cistern")));
        c.identify(true);
        return c;
    }

    private static void overfullColumn() {
        var a = section();
        var b = section();
        b.gear(new TankGear(1).install(0,new ItemStack(StackScale.DOUBLE.id)));
        var old = new Cistern.Body(List.of(a,b),0);
        check(old.insert(WATER,16_000,false)==16_000, "Existing doubled lower section");
        var detached = Cistern.read(a.drops().getFirst());
        var owner = section();
        var bin = new ItemStack(Fitting.DISPOSAL.id);
        var gear = new TankGear(1).install(0,bin).change(0,"TankArm",Direction.UP,WATER,null);
        owner.gear(gear);
        var joined = new Cistern.Body(List.of(detached,owner),0);
        check(joined.excess() && joined.insert(WATER,1,true)==0 && joined.insert(WATER,1,false)==0,
            "A detached over-limit section stops intake through a newly armed bank");
        var off = gear.change(0,"TankArm",Direction.UP,WATER,null);
        var removed = gear.replace(0,null);
        check(!off.armed() && !removed.armed() && joined.canFit(off) && joined.canFit(removed),
            "An over-limit column must allow disarming and unmounting without reducing capacity");
        owner.gear(removed);
        var replacement = removed.install(0,bin);
        check(joined.canFit(replacement) && !replacement.armed()
            && !joined.canFit(removed.install(0,new ItemStack(StackScale.EIGHTH.id))),
            "Refitting starts safe and still cannot reduce capacity");
        owner.gear(replacement);
        check(joined.extract(WATER,8_000,false)==8_000 && joined.insert(WATER,8_007,false)==8_000
            && joined.amount()==16_000,"An unmounted bin cannot destroy excess after the overage clears");
    }

    private static void cartridges(String ore) {
        var tray = create(Cabinet.DRAWER);
        check(tray.toggleLock(new ItemStack(ore)) && tray.fit(setup(1,
            new DrawerUtility(DrawerUtility.Type.Overflow).overflow(ore))),"Armed cartridge guard fixture");
        var paid = new BsonDocument("Counts",new BsonArray(List.of(new BsonInt32(3))))
            .append("Items",new BsonArray()).append("Fluids",new BsonArray());
        for (var key : List.of("LatticeCell","LatticePocket","LatticeSpace","LatticeTray")) {
            var cartridge = new ItemStack(ore,1,new BsonDocument(key,paid));
            check(!Cargo.automatic(cartridge) && !Disposal.eligible(cartridge)
                && Wall.portInsert(List.of(tray,create(Cabinet.CHEST)),cartridge,true)==0
                && Wall.portInsert(List.of(tray,create(Cabinet.CHEST)),cartridge,false)==0
                && tray.fromUtility(0,cartridge,false)==0 && tray.count(0)==0, "No stock envelope as intake " + key);
        }
    }

    private static void alternatives() {
        var tank = split();
        int full = tank.body(0).capacity();
        check(tank.body(0).insert(WATER,full-2,false)==full-2 && tank.toggle(0)
            && tank.fit(setup(2,new DrawerUtility(DrawerUtility.Type.Overflow).overflow(WATER))),
            "Nearly full liquid priority fixture");
        var all = tank.fluidPorts(Direction.UP);
        var primary = all.getFirst();
        var secondary = all.getLast();
        check(primary.insert(WATER,7,true)==2 && primary.amount()==full-2 && secondary.amount()==0
            && primary.insert(WATER,7,false)==2 && secondary.insert(WATER,5,false)==5,
            "Shared liquid face uses accessible space before disposal");
        check(primary.insert(WATER,7,false)==0 && secondary.insert(WATER,full,false)==full-5
            && primary.insert(WATER,7,false)==7 && secondary.extract(WATER,1,false)==1
            && primary.insert(WATER,7,false)==0, "Retained handle rechecks reopened liquid capacity");
        check(tank.select(Direction.UP,1) && !primary.canInsert() && tank.fluidPorts(Direction.UP).size()==1
            && tank.fluidPorts(Direction.UP).getFirst().insert(WATER,7,false)==7,"An explicitly isolated input stays isolated");
    }
}
