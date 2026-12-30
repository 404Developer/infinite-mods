package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.NetworkPage;
import com.hytaleinfinite.stowage.NetworkTool;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.ReturnTrip;
import com.hytaleinfinite.stowage.StockView;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Two boots of a real tool selection, two separate kinds of route and a remote chunk boundary. */
public final class StowageRoutes extends JavaPlugin {
    private static final int X = 5130, Y = 205, Z = 5120;
    private static long at(int dx,int dz) { return pack(X+dx,Y,Z+dz); }
    private static final long HUB = at(0,-1), FIRST = at(3,-4), MID = at(3,-2), LAST = at(3,1);
    private static final long IN = at(-3,-3), OUT = at(-5,-3), ACCESS = at(-7,-3);
    private static final ItemStack ORE = new ItemStack("Ore_Copper"), BAR = new ItemStack("Ingredient_Bar_Copper");
    private static final UUID ACTOR = new UUID(0,935);
    private final PretendPlayer user = new PretendPlayer(935);
    private final boolean resume = System.getProperty("infinite.test","").endsWith("Resume");
    private volatile World world;
    private StowageSessions sessions;
    private StowageMeters meters;
    private RouteBoundaries boundaries;
    private RouteControls controls;
    private boolean controlsDone;
    private CompletableFuture<Boolean> near;
    private CompletableFuture<Ref<ChunkStore>> far;
    private MachinePermissions.Registration claim;
    private int tick, start, checks;
    private boolean done;
    private ItemPort held, offered;
    private ReturnTrip pending;
    private ItemPort.StockStamp loaded, disconnected;
    private ReturnTrip.Slot packSlot;

    public StowageRoutes(JavaPluginInit init) { super(init); }
    @Override protected void setup() {
        getEventRegistry().registerGlobal(EventPriority.LAST,StartWorldEvent.class,e -> {
            if ("default".equals(e.getWorld().getName())) world = e.getWorld();
        });
    }
    @Override protected void start() { WorldTicks.register(this::step); }
    private void test(boolean passed,String action) {
        if (!passed) throw new AssertionError("Network at tick " + (tick-start) + " / " + action);
        checks++;
    }
    private void log(String s) { getLogger().atInfo().log("[SelfTest] %s",s); }
    private void finish(boolean passed) {
        done = true;
        if (claim != null) claim.close();
        if (boundaries != null) boundaries.close();
        if (controls != null) controls.close();
        log(passed ? "DONE: all " + checks + " checks passed" : "DONE: checks failed after " + checks);
        HytaleServer.get().shutdownServer();
    }
    private CompletableFuture<Ref<ChunkStore>> load() {
        return world.getChunkStore().getChunkSectionReferenceAtBlockAsync(X,Y,Z);
    }
    private void step(World w) {
        if (done || w!=world || !HytaleServer.get().isBooted()) return;
        try {
            if (++tick == 1) {
                near = PeerWorld.prepare(w,X,Y,Z-1,() -> true);
                far = load();
            }
            if (tick > 1200) throw new AssertionError("Network trial timed out");
            if (!near.isDone() || !far.isDone()) return;
            if (start == 0) {
                test(near.join() && far.join()!=null && far.join().isValid(),"Two loaded sections");
                if (!resume) user.join();
                start = -1;
            }
            if (start < 0) {
                if (!resume && !user.hasJoined()) return;
                start = tick+16;
            }
            int n = tick-start;
            if (!resume || n <= 60 || n >= 140) {
                var ref = far.join();
                if (ref==null || !ref.isValid()) throw new AssertionError("Far section unavailable at " + n);
                var store = ref.getStore();
                var section = store.getComponent(ref,ChunkSection.getComponentType());
                section.resetActiveTimer();
                var dormant = ChunkStore.REGISTRY.getNonTickingComponentType();
                if (store.getComponent(ref,dormant)!=null) store.tryRemoveComponent(ref,dormant);
            }
            if (n < 0) return;
            if (n >= 180 && !controlsDone) {
                if (controls == null) controls = new RouteControls(w, resume, this::test, this::log);
                controlsDone = controls.tick();
            }
            if (boundaries != null) {
                if (boundaries.tick()) {
                    test(controlsDone, "Mixed controller controls completed");
                    finish(true);
                }
            } else if (n >= 180) {
                if (sessions==null) sessions = new StowageSessions(w,resume,X+10,Y,Z-20,this::test);
                if (meters==null && sessions.tick()) {
                    log("C01/C02: separate viewers, filtered clicks, acknowledgement delay, reconnect and saved settings");
                    meters = new StowageMeters(w,resume,X+6,Y,Z-20,this::test);
                } else if (meters!=null && meters.tick()) {
                    log("B06: fitted pack levels, live transfers, stale taps and cargo");
                    boundaries = new RouteBoundaries(w,resume,this::test,this::log);
                }
            } else if (resume) reopen(n); else build(n);
        } catch (Throwable failure) {
            getLogger().atSevere().withCause(failure).log("[SelfTest] Storage routes failed");
            finish(false);
        }
    }

    private ItemPort port(long p) { return ItemLookup.find(world,x(p),y(p),z(p),UP); }
    private void put(long p,String item) {
        test(Blocks.place(world,x(p),y(p)-1,z(p),"Rock_Stone",UP)
            && Blocks.place(world,x(p),y(p),z(p),item,UP),"Place " + item);
    }
    private void open(long p) {
        user.stand(x(p)+.5,Y,z(p)+2.5);
        var page = NetworkPage.open(world,user.ref(),new Vector3i(x(p),Y,z(p)));
        test(page!=null,"Open Linking Tool");
        user.open(page);
    }
    private void deny(long p) {
        claim = MachinePermissions.register(c -> c.world()==world && c.x()==x(p) && c.y()==Y && c.z()==z(p)
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
    }
    private void allow() { claim.close(); claim=null; }
    private int amount(long p,ItemStack sample) {
        int[] total = {0};
        for (var member : port(p).stockSources())
            member.visitStock((s,n) -> { if (sample.isStackableWith(s)) total[0]+=Math.toIntExact(n); });
        return total[0];
    }
    private ItemPort part(long p, boolean input) {
        var port = port(input ? IN : OUT);
        var all = input ? port.stockInputs(ORE) : port.stockSources();
        return all.stream().filter(node -> node.storageBase(HUB)==p).findFirst().orElseThrow();
    }
    private void prepare() {
        user.keepUp(true);
        var ref=user.ref().getReference();
        var storage=ref.getStore();
        Player.setGameMode(ref,GameMode.Adventure,storage);
        var belt=storage.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        belt.setActiveSlot((byte)0,ref,storage);
        belt.getInventory().setItemStackForSlot((short)0,new ItemStack(NetworkTool.LINK),false);
        put(HUB,Cabinet.CONTROLLER);
        for (int i=0;i<16;i++) put(at(0,i),"Stowage_Field_Barrel");
        put(FIRST,Cabinet.DRAWER);
        put(LAST,Cabinet.DRAWER);
        put(IN,"Stowage_Store_Input");
        put(OUT,"Stowage_Store_Output");
        put(ACCESS,"Stowage_Store_Access");
    }

    private void build(int n) {
        switch(n) {
            case 0 -> prepare();
            case 6 -> {
                for (int i=0;i<16;i++) test(port(at(0,i)).insert(ORE,false)==1,"Seed the chain at " + i);
                test(amount(HUB,ORE)==15,"New controllers discover a connected wall immediately");
                test(port(FIRST).insert(BAR,false)==1 && port(LAST).insert(BAR,false)==1,"Seed lock samples");
                open(HUB);
            }
            case 9 -> user.click("Select");
            case 12 -> user.click("Connected");
            case 15 -> {
                test(amount(HUB,ORE)==1,"Adjacent-only mode ignores the rest");
                user.click("Connected");
            }
            case 18 -> {
                test(amount(HUB,ORE)==15 && amount(at(0,15),ORE)==1,"Exactly the first fifteen connected stores");
                user.dismiss();
            }
            case 22 -> open(FIRST);
            case 26,42 -> user.click("Lock");
            case 30 -> user.click("First");
            case 34,80,92,104,116 -> user.dismiss();
            case 38 -> open(LAST);
            case 46,54,58,66,70,74 -> user.click("AddBox");
            case 50 -> {
                test(user.text("Notice").contains("2 drawers"),"Review two drawers / " + user.text("Notice"));
                put(MID,Cabinet.DRAWER);
            }
            case 57 -> test(port(HUB).stockSources().size()==15,"A new drawer must invalidate the two-drawer review / " + user.text("Notice"));
            case 62 -> {
                test(user.text("Notice").contains("3 drawers"),"Review the new three-drawer selection");
                deny(MID);
            }
            case 69 -> {
                allow();
                test(port(HUB).stockSources().size()==15,"Claim changes stop the whole edit");
            }
            case 78 -> test(port(HUB).stockSources().size()==18,"All three linked on a fresh review");
            case 84 -> open(IN);
            case 88,100,112 -> user.click("Add");
            case 96 -> open(OUT);
            case 108 -> open(ACCESS);
            case 120 -> seedBalances();
            case 128 -> audit();
        }
    }

    private int capacity() { return Cabinet.at(world,FIRST).capacity(0); }

    private void seedBalances() {
        test(port(IN).canInsert() && !port(IN).canExtract() && port(OUT).canExtract() && !port(OUT).canInsert()
            && port(ACCESS).canInsert() && port(ACCESS).canExtract(),"Bound entrances keep separate directions");
        test(capacity()==32*BAR.getItem().getMaxStack(),"Capacity uses the actual registered bar limit");
        test(BAR.equals(port(LAST).extract(1,s->true,false)) && port(MID).insert(BAR.withQuantity(2),false)==2,
            "Two locked bars with one empty lock and one existing match");
        test(port(FIRST).stockInputs(BAR).getFirst().insertStock(BAR,capacity()-2,false)==capacity()-2,"Leave one place in first lock");
        test(port(IN).insert(BAR.withQuantity(25),true)==25 && amount(OUT,BAR)==capacity()+1
            && port(IN).insert(BAR.withQuantity(25),false)==25,"Pay 25 bars through the input");
        log("N04: retained " + amount(FIRST,BAR) + "/" + amount(MID,BAR) + "/" + amount(LAST,BAR));
    }

    private void audit() {
        test(amount(FIRST,BAR)==capacity() && amount(MID,BAR)==2 && amount(LAST,BAR)==24,"First tie wins, then empty lock before match");
        test(amount(OUT,BAR)==capacity()+26 && amount(ACCESS,BAR)==capacity()+26 && amount(ACCESS,ORE)==15,"All 18 members exactly once");
        test(port(OUT).insert(BAR,false)==0 && port(IN).extract(1,i->true,false)==null,"Wrong way refused");
    }

    private ReturnTrip preview() { return preview(ACTOR); }

    private ReturnTrip preview(UUID actor) {
        var slots = new SimpleItemContainer((short)2);
        var shell = new ItemStack(Pack.FIELD);
        var pack = Pack.read(shell);
        test(pack.fit(new ItemStack(Pack.RESTOCK)) && pack.target(ORE,15),"Pack wants fifteen ore");
        slots.setItemStackForSlot((short)0,pack.write(shell),false);
        slots.setItemStackForSlot((short)1,new ItemStack(Pack.TAG),false);
        packSlot = new ReturnTrip.Slot(slots,(short)0);
        var tag = new ReturnTrip.Slot(slots,(short)1);
        test(ReturnTrip.bind(world,ACCESS,actor,tag),"Bind through the access block");
        var quote=ReturnTrip.preview(world,ACCESS,actor,packSlot,tag,ReturnTrip.Mode.RESTOCK);
        test(quote!=null && quote.current() && quote.supplied()==15,"Preview deep stock");
        return quote;
    }
    private void reopen(int n) {
        switch(n) {
            case 20 -> {
                audit();
                held = part(at(0,14),false);
                offered = part(at(0,14),true);
                pending = preview();
                deny(at(0,6));
            }
            case 25 -> {
                test(!held.canExtract() && !offered.canInsert() && held.extractStock(ORE,1,false)==0
                    && offered.insertStock(ORE,1,false)==0 && amount(ACCESS,ORE)==6,"Lost intermediate claim closes descendants");
                test(!pending.current() && !pending.confirm() && Pack.read(packSlot.get()).total(ORE)==0,"Claim cancelled open quote");
                allow();
                audit();
                test(!pending.confirm(),"Consumed quote cannot revive after claim returns");
            }
            case 35 -> {
                deny(IN);
                test(!offered.canInsert() && offered.insertStock(ORE,1,false)==0 && held.canExtract()
                    && amount(OUT,ORE)==15,"A denied entrance closes only its own offers");
                allow();
                loaded = port(HUB).stockStamp();
                test(loaded!=null && !loaded.dynamic() && loaded.equals(port(HUB).stockStamp()),
                    "The idle, claim-free controller can use a stable change hint");
            }
            case 60 -> {
                pending = preview();
                var ref = far.join();
                var section = ref.getStore().getComponent(ref,ChunkSection.getComponentType());
                test(!section.shouldKeepLoaded(),"Only unload the private, saved section");
                world.getChunkStore().removeSection(ref,RemoveReason.UNLOAD);
            }
            case 63,86,115,136 -> {
                test(Blocks.sectionRef(world,X,Y,Z)==null,"Queries do not reload the far half");
                var stamp = port(HUB).stockStamp();
                test(!loaded.equals(stamp) && (disconnected==null || disconnected.equals(stamp)),
                    "A membership change expires the previous hint once");
                disconnected = stamp;
                test(amount(HUB,ORE)==0 && amount(OUT,BAR)==capacity()+2 && port(ACCESS).stockSources().size()==2,
                    "Only the near drawers remain");
                var view=StockView.read(world,HUB,UP,null);
                test(view!=null && view.members().size()==2 && view.unavailable()>0,"Catalogue marks missing links");
                test(!held.canExtract() && !offered.canInsert() && offered.insertStock(ORE,1,false)==0
                    && held.extractStock(ORE,1,false)==0 && !pending.confirm() && Pack.read(packSlot.get()).total(ORE)==0,
                    "Unloaded path cannot settle");
            }
            case 139 -> far=load();
            case 170 -> {
                audit();
                test(!held.canExtract() && !offered.canInsert(),"A saved placement gets fresh handles after reloading");
                test(!disconnected.equals(port(HUB).stockStamp()),"Loading changes the hint even before a withdrawal");
                var quotes = new ReturnTrip[64];
                var slots = new ReturnTrip.Slot[64];
                for (int i=0; i<quotes.length; i++) {
                    quotes[i]=preview(new UUID(0,1000+i));
                    slots[i]=packSlot;
                }
                int winners = 0;
                long received = 0;
                for (int i=0; i<quotes.length; i++) {
                    if (quotes[i].confirm()) winners++;
                    if (quotes[i].confirm()) throw new AssertionError("Repeated confirmation " + i);
                    received += Pack.read(slots[i].get()).total(ORE);
                }
                test(winners==1 && received==15 && Pack.read(slots[0].get()).total(ORE)==15
                    && amount(OUT,ORE)==0 && amount(at(0,15),ORE)==1,"64 competing return requests settle only once");
                log("N06: " + winners + " winner of 64 detached requests, " + received + " ore");
                log("N01–N06: claim denial, unloaded branches, fresh preview and exact settlement");
            }
        }
    }
}
