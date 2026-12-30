package com.hytaleinfinite.stowage;

import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.Direction;
import java.util.function.Function;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

/** Payment races at the public API boundary. A quote and a receipt are distinct observations. */
@SuppressWarnings("deprecation")
final class FluidMoveChecks {
    private static final String WATER = "Water";

    private static final class Late implements FluidPort {
        final FluidStore sink = new FluidStore(100);
        final int keep;
        int writes, quotes;
        Runnable onQuote = () -> {};
        Runnable onPayment = () -> {};
        Late(int keep) { this.keep = keep; }
        @Override public String fluid() { return sink.fluid(); }
        @Override public int amount() { return sink.amount(); }
        @Override public int capacity() { return sink.capacity(); }
        @Override public int extract(String id, int n, boolean simulate) { return 0; }
        @Override public int insert(String id, int n, boolean simulate) {
            if (simulate) {
                quotes++;
                onQuote.run();
                return sink.insert(id,n,true);
            }
            writes++;
            onPayment.run();
            return sink.insert(id,Math.min(keep,n),false);
        }
    }

    static void run() {
        for (int kept : new int[]{0,3,7}) {
            direct("plain", s -> s, kept);
            direct("output face", FluidStore::output, kept);
            direct("output gate", s -> FluidStore.gated(s,() -> true,false,true), kept);
            direct("nested", s -> FluidStore.gated(FluidStore.limitedInput(s.output(),id -> false),() -> true),kept);
            oldDrawer(false,kept);
            oldDrawer(true,kept);
            legacy(kept);
        }
        revoked();
        reentrant();
    }

    private static void direct(String name, Function<FluidStore,FluidPort> face, int kept) {
        var store = new FluidStore(100);
        store.set(WATER,41);
        var source = face.apply(store);
        var sink = new Late(kept);
        int n = FluidLookup.move(source,sink,7);
        check(n==kept && sink.amount()==kept && sink.writes==1 && store.amount()==41-kept
            && WATER.equals(store.fluid()), name + " late receipt " + kept + ", original=" + store.amount());
        check(FluidLookup.move(source,store.input(),1)==0 && FluidLookup.move(store.input(),sink,1)==0
            && FluidLookup.move(source,new FluidStore(1).output(),1)==0 && store.amount()==41-kept,
            "Nested gates and one-way faces still close loops and unauthorised directions");
        if (!source.canInsert()) check(source.insert(WATER,1,false)==0,"Refund cannot open a new inlet");
    }

    private static void oldDrawer(boolean wrapped, int kept) {
        var drawer = Cistern.CODEC.decode(new BsonDocument("Kind",new BsonString("Stowage_Fluid_Drawer")));
        var overflow = new DrawerUtility(DrawerUtility.Type.Overflow).overflow(WATER);
        var rack = drawer.fittings().install(DrawerFittings.PREFIX+"8",4).with(2,overflow);
        check(drawer.fit(rack) && drawer.body(0).insert(WATER,1,false)==1 && drawer.toggle(0),"Legacy donor");
        var data = Cistern.CODEC.encode(drawer).asDocument();
        data.getArray("Cells").get(0).asDocument().put("Volume",new BsonInt32(256_000));
        var saved = Cistern.CODEC.decode(data);
        FluidPort from = wrapped ? FluidStore.gated(saved.fluidPort(Direction.NORTH),() -> true,false,true) : saved.body(0);
        var sink = new Late(kept);
        check(from.amount()==256_000 && from.capacity()==128_000 && from.insert(WATER,1,false)==0
            && FluidLookup.move(from,sink,7)==kept && saved.volume()==256_000-kept
            && sink.amount()==kept && sink.writes==1
            && Cistern.CODEC.decode(Cistern.CODEC.encode(saved)).volume()==256_000-kept,
            "Preserve excess on a late receipt through direct or output-only drawer");
    }

    private static void legacy(int kept) {
        var store = new FluidStore(41);
        store.set(WATER,41);
        // No new hook. An existing opaque, reversible provider retains the ordinary refund path.
        var from = new FluidPort() {
            @Override public String fluid() { return store.fluid(); }
            @Override public int amount() { return store.amount(); }
            @Override public int capacity() { return store.capacity(); }
            @Override public int extract(String id, int n, boolean simulate) { return store.extract(id,n,simulate); }
            @Override public int insert(String id, int n, boolean simulate) { return store.insert(id,n,simulate); }
        };
        var sink = new Late(kept);
        check(FluidLookup.move(from,sink,7)==kept && sink.amount()==kept && store.amount()==41-kept,
            "Legacy reversible provider recovers late refusal");
    }

    private static void revoked() {
        var store = new FluidStore(100);
        store.set(WATER,41);
        boolean[] allowed = {true};
        var from = FluidStore.gated(store.output(),() -> allowed[0]);
        var sink = new Late(7);
        sink.onQuote = () -> allowed[0]=false;
        check(FluidLookup.move(from,sink,7)==0 && store.amount()==41 && sink.writes==0,"Source revoked by receiver quote");
        allowed[0]=true;
        var to = FluidStore.gated(sink,() -> allowed[0]);
        check(FluidLookup.move(store.output(),to,7)==0 && store.amount()==41 && sink.writes==0,"Destination revoked by its quote");
        var loop = FluidStore.gated(FluidStore.limitedInput(store.input(),id -> true),() -> true);
        check(FluidLookup.move(store.output(),loop,7)==0 && store.amount()==41,"No loops through nested gates");
    }

    private static void reentrant() {
        var store = new FluidStore(100);
        store.set(WATER,7);
        var competitor = new FluidStore(100);
        var sink = new Late(3);
        sink.onPayment = () -> check(FluidLookup.move(store,competitor,7)==0
            && store.extract(WATER,1,false)==0 && store.insert(WATER,1,false)==0,"A payment locks the sender");
        check(FluidLookup.move(store.output(),sink,7)==3 && competitor.amount()==0
            && store.amount()==4 && sink.amount()==3 && store.extract(WATER,4,false)==4 && store.fluid().isEmpty(),
            "Source resumes after a partial payment");
    }
}
