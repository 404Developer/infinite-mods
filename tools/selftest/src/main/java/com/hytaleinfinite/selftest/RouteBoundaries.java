package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.NetworkPage;
import com.hytaleinfinite.stowage.NetworkTool;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.ReturnTrip;
import com.hytaleinfinite.stowage.StockView;
import com.hytaleinfinite.stowage.StorePage;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Busy, overlapping access to the same physical stores. Uses a separate part of the disposable routes world. */
@SuppressWarnings("deprecation")
final class RouteBoundaries {
    // A 16x16 plane across four chunks. Each controller can see 15 columns including 14 in common.
    private static final int X=5376, Y=205, Z=5376;
    private static long plane(int dx,int dz) { return pack(X+dx,Y,Z+dz); }
    private static long row(int i) { return plane(i%16-8,i/16-8); }
    private static final long WEST=plane(-9,-1), EAST=plane(8,0), CENTRE=plane(0,0);
    private static final long IN=plane(-11,-5), OUT=plane(-11,-3), IO=plane(-11,-1), ACCESS=plane(-11,1);
    // A separate 8x8 marked wall, out of incidental discovery range vertically.
    private static long shelf(int i) { return pack(X-4+i%8,Y+8,Z-4+i/8); }
    private static final long FIRST=pack(X-4,Y+10,Z-4), SECOND=pack(X+3,Y+10,Z+3);
    // In negative coordinates, a U-shaped route goes out through a detachable section and
    // back to the same loaded chunk. Both the controller and its destination stay loaded.
    private static long bridge(int dx,int dz) { return pack(-X+dx,Y,-Z+16+dz); }
    private static final long C=bridge(-4,-6), GROUP=bridge(-2,-6), LEAD=bridge(-1,-6), D=bridge(-13,7);
    private static final long LINK=bridge(0,-6), GAP=bridge(0,-5), TAIL=bridge(-7,5);
    private static final String BARREL="Stowage_Field_Barrel", CONNECTOR="Stowage_Store_Connector";
    private static final ItemStack ORE=new ItemStack("Ore_Copper"), BAR=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack LOT=new ItemStack("Ore_Copper",1,new BsonDocument("Origin",new BsonString("Ridge")));
    private static final UUID A=new UUID(0,939), B=new UUID(0,940);
    private final PretendPlayer a=new PretendPlayer(939), b=new PretendPlayer(940);
    private final World world;
    private final boolean resume;
    private final BiConsumer<Boolean,String> check;
    private final Consumer<String> log;
    private final List<CompletableFuture<Boolean>> pins;
    private CompletableFuture<Ref<ChunkStore>> far;
    private int n=-1;
    private ItemContainer belt;
    private ItemPort entrance, source, input;
    private Quote quote;
    private MachinePermissions.Registration claim;

    RouteBoundaries(World world, boolean resume, BiConsumer<Boolean,String> check, Consumer<String> log) {
        this.world=world;
        this.resume=resume;
        this.check=check;
        this.log=log;
        pins=List.of(pin(WEST),pin(EAST),pin(plane(-1,1)),pin(plane(1,-1)),pin(C));
        far=load();
        if (!resume) { a.join(); b.join(); }
    }

    private void test(boolean ok,String action) { check.accept(ok, "Boundary " + n + " / " + action); }

    private CompletableFuture<Boolean> pin(long p) {
        return PeerWorld.prepare(world,x(p),y(p),z(p),() -> true);
    }
    private CompletableFuture<Ref<ChunkStore>> load() {
        return world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x(LINK),Y,z(LINK));
    }

    boolean tick() {
        if (n<0) {
            if (pins.stream().anyMatch(f -> !f.isDone()) || !far.isDone()) return false;
            if (!resume && !(a.hasJoined() & b.hasJoined())) return false;
            test(pins.stream().allMatch(CompletableFuture::join),"Five independent sections loaded");
            // No player stays near the separate bridge. Pin only its column on the second boot
            // so the deliberately removed section is free to disappear.
            world.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(x(LINK),z(LINK)),WorldChunk.getComponentType()).addKeepLoaded();
            if (!resume) {
                var ref=far.join();
                ref.getStore().getComponent(ref,ChunkSection.getComponentType()).addKeepLoaded();
            }
            n=0;
        }
        if (!resume || n<=24 || n>=90) {
            if (!far.isDone()) return false;
            var ref=far.join();
            if (ref==null || !ref.isValid()) throw new AssertionError("Boundary load " + n);
            var store=ref.getStore();
            store.getComponent(ref,ChunkSection.getComponentType()).resetActiveTimer();
            var dormant=ChunkStore.REGISTRY.getNonTickingComponentType();
            if (store.getComponent(ref,dormant)!=null) store.tryRemoveComponent(ref,dormant);
        }
        if (resume && n==99 && !a.hasJoined()) return false;
        if (resume) reload(); else build();
        return ++n > (resume ? 119 : 360);
    }

    void close() { if (claim!=null) { claim.close(); claim=null; } }

    private void deny(long p, UUID actor) {
        close();
        claim=MachinePermissions.register(c -> c.world()==world && pack(c.x(),c.y(),c.z())==p
            && Objects.equals(actor,c.builder()) ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
    }

    private ItemPort port(long p) { return ItemLookup.find(world,x(p),y(p),z(p),UP); }
    private ItemPort source(long hub,long store) {
        return port(hub).stockSources().stream().filter(s -> s.storageBase(hub)==store).findFirst().orElseThrow();
    }
    private ItemPort input(long hub,long store,ItemStack key) {
        return port(hub).stockInputs(key).stream().filter(s -> s.storageBase(hub)==store).findFirst().orElseThrow();
    }
    private void put(long p,String id) {
        test(Blocks.place(world,x(p),y(p)-1,z(p),"Rock_Stone",UP)
            && Blocks.place(world,x(p),y(p),z(p),id,UP),"Place " + id + " " + toPos(p));
    }

    private static String toPos(long p) { return x(p) + "/" + y(p) + "/" + z(p); }

    private void seed(long p) {
        put(p,BARREL);
        test(port(p).insert(ORE,false)==1,"One seed " + toPos(p));
    }

    private static ItemContainer equip(PretendPlayer player) {
        var ref=player.ref().getReference();
        var store=ref.getStore();
        Player.setGameMode(ref,GameMode.Adventure,store);
        player.keepUp(true);
        var belt=store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        belt.setActiveSlot((byte)0,ref,store);
        belt.getInventory().setItemStackForSlot((short)0,new ItemStack(NetworkTool.LINK),false);
        return belt.getInventory();
    }
    private void open(PretendPlayer player,long p) {
        player.stand(x(p)+.5,y(p),z(p)+2.5);
        var page=NetworkPage.open(world,player.ref(),new Vector3i(x(p),y(p),z(p)));
        test(page!=null,"Open tool " + toPos(p));
        player.open(page);
    }
    private void notice(PretendPlayer player,String expected) {
        String text=player.text("Notice");
        test(text.contains(expected),"Expected " + expected + " / " + text);
    }

    private long count(long p,ItemStack key) {
        long[] amount={0};
        port(p).visitStock((sample,total) -> { if (key.equals(sample)) amount[0]+=total; });
        return amount[0];
    }

    private void planeTotals() {
        var west=StockView.read(world,WEST,UP,null);
        var east=StockView.read(world,EAST,UP,null);
        test(west!=null && east!=null && west.members().size()==240 && east.members().size()==240,
            "Each 15-column view / " + (west==null ? -1 : west.members().size()) + " " + (east==null ? -1 : east.members().size()));
        var unique=new HashMap<UUID,StockView.Member>();
        int overlap=0;
        for (var wall : List.of(west,east)) {
            var local=new HashSet<UUID>();
            for (var member : wall.members()) {
                if (!local.add(member.id())) throw new AssertionError("Duplicate member in one controller");
                var old=unique.putIfAbsent(member.id(),member);
                if (old!=null) {
                    if (!old.equals(member)) throw new AssertionError("One tray reported different revisions or goods");
                    overlap++;
                }
            }
        }
        long ore=0, bars=0, tagged=0;
        for (var member : unique.values()) for (var item : member.stock()) {
            if (ORE.equals(item.example())) ore+=item.quantity();
            else if (BAR.equals(item.example())) bars+=item.quantity();
            else if (LOT.equals(item.example())) tagged+=item.quantity();
            else throw new AssertionError("Unexpected variant " + item.example());
        }
        test(unique.size()==256 && overlap==224 && ore==256 && bars==3 && tagged==5,
            "Overlapping stock / trays " + unique.size() + " common " + overlap + " ore " + ore + " bars " + bars + " tagged " + tagged);
        test(count(CENTRE,LOT)==5 && count(CENTRE,BAR)==3,"Exact tagged key and bar in the original tray");
        test(port(IN).canInsert() && !port(IN).canExtract() && !port(OUT).canInsert() && port(OUT).canExtract()
            && port(IO).canInsert() && port(IO).canExtract() && port(ACCESS).canInsert() && port(ACCESS).canExtract(),
            "All four entrances retain their directions");
        for (int z=-5;z<=1;z+=2) test(count(plane(-12,z),ORE)==1,"Entrance never claims its unlinked neighbour " + z);
    }

    private void bridgeTotals() {
        test(port(C).stockSources().size()==92 && port(D).stockSources().size()==92 && count(C,ORE)==92 && count(D,ORE)==92,
            "U-shaped wall from both sides / " + port(C).stockSources().size() + " " + port(D).stockSources().size());
        test(count(TAIL,ORE)==1 && count(LEAD,ORE)==1,"Both ends of the loaded path");
    }

    private void build() {
        if (n>=10 && n<26) for (int i=16*(n-10);i<16*(n-9);i++) seed(row(i));
        if (n>=26 && n<30) for (int i=16*(n-26);i<16*(n-25);i++) put(shelf(i),i==0 ? Cabinet.DRAWER + "_2" : Cabinet.DRAWER);
        if (n>=30 && n<37) for (int x=-12;x<0;x++) seed(bridge(x,n-27));
        switch (n) {
            case 6 -> { belt=equip(a); equip(b); }
            case 38 -> {
                put(WEST,Cabinet.CONTROLLER); put(EAST,Cabinet.CONTROLLER);
                put(IN,"Stowage_Store_Input"); put(OUT,"Stowage_Store_Output");
                put(IO,"Stowage_Store_IO"); put(ACCESS,"Stowage_Store_Access");
                for (int z=-5;z<=1;z+=2) seed(plane(-12,z));
                put(FIRST,Cabinet.CONTROLLER); put(SECOND,Cabinet.CONTROLLER);
                test(port(CENTRE).insert(LOT.withQuantity(5),false)==5 && port(CENTRE).insert(BAR.withQuantity(3),false)==3,
                    "Place two other exact keys in the centre");
            }
            case 40 -> {
                put(C,Cabinet.CONTROLLER); put(D,Cabinet.CONTROLLER);
                put(GROUP,"Stowage_Wall_Link");
                seed(LEAD);
                put(LINK,CONNECTOR); put(bridge(0,-4),CONNECTOR);
                for (int z=-3;z<=3;z++) seed(bridge(0,z));
            }
            case 44 -> { open(a,C); open(b,D); }
            case 49 -> a.click("Select");
            case 51 -> a.click("Connected");
            case 54 -> { a.dismiss(); b.dismiss(); }
            case 58 -> open(a,GROUP);
            case 63 -> a.click("Add");
            case 68 -> { notice(a,"Linked 1"); a.dismiss(); bridgeTotals(); }
            case 72 -> { open(a,WEST); open(b,EAST); }
            case 77 -> { a.click("Select"); b.click("Select"); }
            case 82 -> test(port(WEST).stockSources().size()==240 && port(EAST).stockSources().size()==240,
                "Both new controllers see 15 columns before fitting any entrances");
            case 87 -> { a.dismiss(); b.dismiss(); }
            case 91 -> open(a,IN);
            case 96,110,124,138 -> a.click("Add");
            case 101,115,129 -> { notice(a,"Linked 1"); a.dismiss(); }
            case 105 -> open(a,OUT);
            case 119 -> open(a,IO);
            case 133 -> open(a,ACCESS);
            case 143 -> { notice(a,"Linked 1"); a.dismiss(); planeTotals(); }
            case 147 -> { scope(); open(a,IO); }
            case 152 -> a.click("Remove");
            case 157 -> { notice(a,"Unlinked 1"); test(!entrance.canInsert() && !source.canExtract(),"Unlink closes old entrance"); a.click("Add"); }
            case 162 -> {
                notice(a,"Linked 1"); a.dismiss();
                test(port(IO).canInsert() && !entrance.canInsert() && !source.canExtract() && !input.canInsert()
                    && entrance.insert(ORE,false)==0 && source.extractStock(ORE,1,false)==0,"Relinking cannot revive a previous entrance or its members");
                open(b,CENTRE);
            }
            case 167 -> { source=source(WEST,CENTRE); input=input(EAST,CENTRE,LOT); b.click("Add"); }
            case 172 -> {
                notice(b,"Linked 1");
                test(!source.canExtract() && !input.canInsert() && count(WEST,LOT)==0 && count(EAST,LOT)==5,
                    "Direct ownership changes invalidate both old paths");
                b.click("Remove");
            }
            case 177 -> {
                notice(b,"Unlinked 1");
                test(count(WEST,LOT)==0 && count(EAST,LOT)==0 && count(CENTRE,LOT)==5,"Unlink isolates the occupied tray");
                b.click("Auto");
            }
            case 182 -> {
                b.dismiss(); planeTotals();
                test(!source.canExtract() && !input.canInsert(),"Newly discovered tray requires fresh handles");
                claims();
            }
            case 188 -> { open(a,FIRST); open(b,SECOND); }
            case 193 -> { a.click("Select"); b.click("Select"); }
            case 198 -> { a.dismiss(); b.dismiss(); }
            case 202 -> { open(a,shelf(0)); open(b,shelf(0)); }
            case 207 -> { a.click("First"); b.click("First"); }
            case 212 -> { a.dismiss(); b.dismiss(); }
            case 216 -> { open(a,shelf(63)); open(b,shelf(63)); }
            case 221 -> { a.click("AddBox"); b.click("AddBox"); }
            case 226 -> { notice(a,"64 drawers"); notice(b,"64 drawers"); deny(shelf(15),A); a.click("AddBox"); }
            case 231 -> {
                notice(a,"protected"); close();
                test(port(FIRST).stockSources().isEmpty() && port(SECOND).stockSources().isEmpty(),"Denied member rolls back whole selection");
                a.click("AddBox");
            }
            case 236 -> { notice(a,"64 drawers"); a.click("AddBox"); }
            case 241 -> {
                notice(a,"Linked 64"); a.dismiss();
                b.click("AddBox");
            }
            case 246 -> {
                test(port(FIRST).stockSources().size()==64 && port(SECOND).stockSources().isEmpty(),"Only one editor obtained all 64 drawers");
                b.dismiss(); priorities();
            }
            case 251 -> openTransfer();
            case 256 -> a.click("Bind");
            case 261,279 -> a.click("Both");
            case 266 -> {
                test(a.text("Preview").contains("5 in") && a.text("Preview").contains("4 out"),"Two-way preview " + a.text("Preview"));
                reservation=port(shelf(2)).extract(1,ORE::isStackableWith,false);
                test(ORE.equals(reservation),"External reservation paid into escrow");
                a.click("Confirm");
            }
            case 272 -> {
                notice(a,"Things changed");
                test(bag().total(BAR)==7 && bag().total(ORE)==0 && count(FIRST,ORE)==3,"No part of the invalidated move settled");
                test(port(shelf(2)).insert(reservation,false)==1,"Return the one reserved item");
                reservation=null;
            }
            case 284,291 -> a.click("Confirm");
            case 289 -> { notice(a,"Stored 5 and collected 4"); checkPack(); }
            case 296 -> { checkPack(); a.dismiss(); drawerTotals(); }
            case 300 -> race();
            case 301 -> open(b,WEST);
            case 305,311,334,338 -> b.click("Counts");
            case 308 -> notice(b,"240 stores");
            case 316 -> {
                notice(b,"changed");
                test(Cabinet.at(world,CENTRE).showAmount(0) && Cabinet.at(world,row(0)).showAmount(0),
                    "Live stock traffic cancels a 240-member category review");
            }
            case 343 -> {
                notice(b,"Saved 240");
                groupMask();
                b.dismiss();
            }
            case 345 -> { planeTotals(); bridgeTotals(); drawerTotals(); checkPack(); a.disconnect(); b.disconnect(); }
            case 359 -> log.accept("N01–N06 boundaries saved: 256 physical barrels, 224 shared, 92 across a bridge, 64 marked drawers and a paid player return");
        }
        if (n>=184 && n<216 || n>=302 && n<334) traffic(n);
    }

    private void groupMask() {
        int concealed = 0;
        for (int i=0; i<256; i++) {
            boolean visible = Cabinet.at(world, row(i)).showAmount(0);
            if (visible != (i%16 == 15)) throw new AssertionError("Wrong group visibility at " + i);
            if (!visible) concealed++;
        }
        test(concealed == 240, "Exactly 240 masks changed including the 224 shared trays, leaving 16 beyond range alone");
    }

    private void scope() {
        entrance=port(IO);
        source=source(IO,CENTRE);
        input=input(IO,CENTRE,LOT);
        test(input.designated(LOT) && !input.designated(ORE) && input.insert(ORE,false)==0
            && input.insertStock(ORE,2,false)==0 && !input.canInsertAll(List.of(LOT,ORE))
            && input.insert(LOT,true)==1 && count(CENTRE,LOT)==5,
            "A scoped input never admits another variant of the same item");
        test(input.stockSources().isEmpty() && source.stockInputs(LOT).isEmpty() && input.stockInputs(ORE).isEmpty()
            && input.stockInputs(LOT).size()==1 && source.stockSources().size()==1,"Nested lookups preserve the exact direction and key");
        test(input.previewInsertFrom(source(EAST,CENTRE),LOT)==0 && input.previewInsertFrom(port(EAST),LOT)==0
            && entrance.previewInsertFrom(port(EAST),LOT)==0
            && input.previewInsertFrom(source(EAST,row(15)),LOT)==1,"No self-feed through a sibling or overlapping aggregate");
        test(port(OUT).insert(LOT,false)==0 && port(IN).extract(1,s -> true,false)==null,"Built-in direction");
        Quote unbound=preparePack(LOT,1);
        test(!ReturnTrip.bind(world,IN,null,unbound.tag) && !ReturnTrip.bind(world,OUT,A,unbound.tag)
            && ReturnTrip.preview(world,IN,null,unbound.pack,unbound.tag,ReturnTrip.Mode.RESTOCK)==null
            && ReturnTrip.preview(world,OUT,A,unbound.pack,unbound.tag,ReturnTrip.Mode.STOW)==null,
            "No actorless tag bypass or transfer through a one-way automation port");
    }

    private void claims() {
        var from=source(OUT,CENTRE);
        var to=input(IO,CENTRE,LOT);
        int[] calls={0};
        from.visitStock((sample,count) -> {
            calls[0]++;
            deny(CENTRE,null);
        });
        test(calls[0]==1 && !from.canExtract() && !to.canInsert() && from.extractStock(LOT,1,false)==0
            && to.insertStock(LOT,1,false)==0 && count(WEST,LOT)==0,"Revoked sink sees no later sample");
        test(StockView.read(world,WEST,UP,A).members().size()==240,"Machine denial leaves the actor's route intact");
        close();
        calls[0]=0;
        test(from.extract(1,item -> {
            calls[0]++;
            deny(CENTRE,null);
            return true;
        },false)==null && calls[0]==1 && count(EAST,LOT)==0,"Permission revoked inside the extraction predicate");
        close();
        test(from.canExtract() && to.canInsert() && count(CENTRE,LOT)==5,"All exact stock remains");
        var liveList=new java.util.AbstractList<ItemStack>() {
            @Override public int size() { return 1; }
            @Override public ItemStack get(int index) {
                deny(IO,null);
                return LOT;
            }
        };
        test(!port(IO).canInsertAll(liveList),"A live batch cannot quote a fit after losing its entrance");
        close();
        test(!to.canInsertAll(liveList) && to.stockInputs(LOT).isEmpty(),"A selected input also loses a live batch");
        close();
        test(port(IO).canInsertAll(List.of(LOT,ORE)) && to.canInsertAll(List.of(LOT,LOT))
            && count(CENTRE,LOT)==5,"An unchanged batch fits without movement");
        var request=request(ACCESS,A,LOT,4);
        deny(CENTRE,A);
        test(!request.trip.current() && !request.trip.confirm() && request.got(LOT)==0
            && from.canExtract() && to.canInsert() && count(EAST,LOT)==5 && StockView.read(world,WEST,UP,B).members().size()==240,
            "A player claim cancels only the affected view and request");
        close();
        test(!request.trip.confirm(),"An expired player request never revives");
        deny(WEST,null);
        test(!from.canExtract() && !to.canInsert() && port(EAST).canExtract() && count(EAST,LOT)==5,
            "Other controller still serves the same physical tray");
        close();
        var stale=input(WEST,CENTRE,LOT);
        var debit=source(EAST,CENTRE);
        test(debit.extractStock(LOT,5,false)==5 && stale.insertStock(LOT,5,false)==0 && count(CENTRE,LOT)==0,
            "An exhausted designated input cannot claim the free tray");
        test(input(EAST,CENTRE,LOT).insertStock(LOT,5,false)==5,"A newly selected free tray accepts the exact return");
        planeTotals();
    }

    private void traffic(int round) {
        var sender=round%2==0 ? EAST : OUT;
        var receiver=round%2==0 ? IN : EAST;
        var first=port(WEST).stockStamp();
        var second=port(EAST).stockStamp();
        var from=source(sender,CENTRE);
        var to=input(receiver,CENTRE,LOT);
        test(first!=null && !first.dynamic() && second!=null && !second.dynamic()
            && from.extractStock(LOT,3,true)==3 && to.insertStock(LOT,3,true)==3
            && first.equals(port(WEST).stockStamp()) && second.equals(port(EAST).stockStamp()),"Two unchanged watches " + round);
        int[] paid={0};
        var old=from.extract(1,s -> {
            if (!s.isStackableWith(LOT)) return false;
            paid[0]=source(receiver==IN ? WEST : receiver,CENTRE).extractStock(LOT,3,false);
            return true;
        },false);
        test(old==null && paid[0]==3 && count(CENTRE,LOT)==2 && !first.equals(port(WEST).stockStamp())
            && !second.equals(port(EAST).stockStamp()),"Only the competing withdrawal won and both watchers changed " + round);
        test(to.insertStock(LOT,paid[0],false)==3 && count(CENTRE,LOT)==5 && count(CENTRE,ORE)==1,
            "Exact three units returned through the opposite view " + round);
    }

    private void priorities() {
        test(Cabinet.toggleLock(world,shelf(0),A,BAR) && Cabinet.toggleLock(world,shelf(1),A,BAR),"Two locked front samples");
        int cap=Cabinet.at(world,shelf(0)).capacity(0);
        test(input(FIRST,shelf(0),BAR).insertStock(BAR,cap-1,false)==cap-1 && port(shelf(2)).insert(ORE.withQuantity(4),false)==4,
            "Leave one place on the first locked front");
        var inputs=port(FIRST).stockInputs(BAR);
        var front=inputs.getFirst();
        test(front.storageBase(FIRST)==shelf(0) && inputs.get(1).storageBase(FIRST)==shelf(1)
            && front.insertStock(BAR,25,true)==1 && !front.canInsertAll(List.of(BAR,BAR))
            && front.insertStock(BAR,25,false)==1 && front.insertStock(BAR,24,false)==0
            && inputs.get(1).insertStock(BAR,24,false)==24,"Scoped bus fills one then 24, without opening another front");
        test(port(FIRST).stockInputs(BAR).getFirst().storageBase(FIRST)==shelf(1)
            && port(FIRST).insert(BAR.withQuantity(3),false)==3 && count(shelf(1),BAR)==27
            && Cabinet.at(world,shelf(0)).count(1)==0,"Next exact offer honours the second lock");
    }

    private ItemStack reservation;
    private Pack bag() { return Pack.read(belt.getItemStack((short)1)); }

    private void openTransfer() {
        var blank=new ItemStack(Pack.IRON);
        var pack=Pack.read(blank);
        test(pack.fit(new ItemStack(Pack.DEPOSIT)) && pack.fit(new ItemStack(Pack.RESTOCK))
            && pack.target(BAR,2) && pack.target(ORE,4),"Fit return pack and reserve two bars");
        pack.items().setItemStackForSlot((short)0,BAR.withQuantity(7),false);
        pack.items().setItemStackForSlot((short)1,LOT.withQuantity(3),false);
        belt.setItemStackForSlot((short)0,new ItemStack(Pack.TAG),false);
        belt.setItemStackForSlot((short)1,pack.write(blank),false);
        a.stand(x(FIRST)+.5,y(FIRST),z(FIRST)+2.5);
        var page=StorePage.open(a.ref(),BlockModule.getBlockEntity(world,x(FIRST),y(FIRST),z(FIRST)));
        test(page!=null,"Open marked controller");
        a.open(page);
    }

    private void checkPack() {
        var actual=bag();
        test(actual!=null && actual.total(BAR)==2 && actual.total(ORE)==4 && actual.total(LOT)==3,
            "One return, exact reserved quantity and untouched unmatched variant");
    }

    private void drawerTotals() {
        int cap=Cabinet.at(world,shelf(0)).capacity(0);
        test(port(FIRST).stockSources().size()==64 && port(SECOND).stockSources().isEmpty()
            && count(FIRST,BAR)==cap+32 && count(shelf(1),BAR)==32 && count(FIRST,LOT)==0 && count(FIRST,ORE)==0
            && Cabinet.at(world,shelf(0)).count(1)==0 && count(shelf(2),ORE)==0,
            "64 marked identities preserve priorities, receiver and unused fronts");
    }

    private record Quote(ReturnTrip.Slot pack, ReturnTrip.Slot tag, ReturnTrip trip) {
        long got(ItemStack item) { return Pack.read(pack.get()).total(item); }
    }

    private Quote preparePack(ItemStack sample,int requested) {
        var slots=new SimpleItemContainer((short)2);
        var blank=new ItemStack(Pack.IRON);
        var bag=Pack.read(blank);
        test(bag.fit(new ItemStack(Pack.RESTOCK)) && bag.fit(new ItemStack(Pack.DEPOSIT)) && bag.target(sample,requested),
            "Supply and deposit targets");
        slots.setItemStackForSlot((short)0,bag.write(blank),false);
        slots.setItemStackForSlot((short)1,new ItemStack(Pack.TAG),false);
        return new Quote(new ReturnTrip.Slot(slots,(short)0),new ReturnTrip.Slot(slots,(short)1),null);
    }

    private Quote request(long p,UUID owner,ItemStack sample,int requested) {
        var slots=preparePack(sample,requested);
        test(ReturnTrip.bind(world,p,owner,slots.tag),"Bind request");
        var trip=ReturnTrip.preview(world,p,owner,slots.pack,slots.tag,ReturnTrip.Mode.RESTOCK);
        test(trip!=null && trip.supplied()==requested && trip.current(),"Quote exact key from " + toPos(p));
        return new Quote(slots.pack,slots.tag,trip);
    }

    private void race() {
        var requests=new Quote[12];
        for (int i=0;i<requests.length;i++) requests[i]=request(i%2==0 ? ACCESS : EAST,new UUID(0,2000+i),LOT,4);
        var old=source(EAST,CENTRE);
        var offered=input(EAST,CENTRE,LOT);
        int[] changes={0}, nested={0};
        var listener=requests[0].pack.container().registerChangeEvent(event -> {
            changes[0]++;
            if (requests[0].trip.confirm() || requests[1].trip.confirm()) nested[0]++;
            nested[0]+=old.extractStock(LOT,1,false)+offered.insertStock(LOT,1,false);
        });
        int won=0;
        long paid=0;
        try {
            for (var request : requests) {
                if (request.trip.confirm()) won++;
                test(!request.trip.confirm(),"A competing request cannot repeat");
                paid+=request.got(LOT);
            }
        } finally { listener.unregister(); }
        test(changes[0]==1 && nested[0]==0,"Pack callback cannot debit again or edit through the overlapping controller");
        test(won==1 && paid==4 && requests[0].got(LOT)==4 && count(CENTRE,LOT)==1 && count(CENTRE,ORE)==1,
            "One exact winner from two overlapping controllers");
        var winner=requests[0];
        var prior=winner.pack.get();
        var bag=Pack.read(prior);
        test(bag.target(LOT,0),"Release the winner's reserve");
        winner.pack.container().setItemStackForSlot(winner.pack.index(),bag.write(prior),false);
        var back=ReturnTrip.preview(world,ACCESS,new UUID(0,2000),winner.pack,winner.tag,ReturnTrip.Mode.STOW);
        test(back!=null && back.stowed()==4 && back.confirm() && !back.confirm() && winner.got(LOT)==0 && count(CENTRE,LOT)==5,
            "All four return once to the matching tray");
        log.accept("N04/N06: twelve simultaneous claims over 224 shared trays, four tagged ore supplied and returned once");
    }

    private void reload() {
        switch(n) {
            case 8 -> { planeTotals(); drawerTotals(); bridgeTotals(); groupMask(); }
            case 12 -> {
                source=source(C,TAIL);
                input=input(C,TAIL,ORE);
                quote=request(C,A,ORE,12);
                deny(GAP,null);
                test(!source.canExtract() && !input.canInsert() && count(C,ORE)==1 && count(D,ORE)==91
                    && quote.trip.current(),"Machine-only gap claim leaves player access intact");
                close();
                test(source.canExtract() && input.canInsert(),"Releasing a claim reopens the unchanged path");
            }
            case 16 -> {
                deny(GROUP,A);
                test(!quote.trip.confirm() && quote.got(ORE)==0 && source.canExtract(),"Wall-link player claim blocks only the user");
                close();
                test(!quote.trip.confirm(),"No replay after claim returns");
                quote=request(C,A,ORE,12);
            }
            case 24 -> {
                var ref=far.join();
                test(!ref.getStore().getComponent(ref,ChunkSection.getComponentType()).shouldKeepLoaded(),"Only unload the saved private bridge");
                world.getChunkStore().removeSection(ref,RemoveReason.UNLOAD);
            }
            case 27,42,57,72,87 -> {
                test(Blocks.sectionRef(world,x(LINK),Y,z(LINK))==null && Cabinet.at(world,TAIL)!=null,
                    "Middle section remains absent, endpoint loaded");
                test(StockView.read(world,C,UP,null).unavailable()>0 && StockView.read(world,D,UP,null).unavailable()>0,
                    "Catalogue flags a missing section beyond the hub's immediate neighbours");
                test(count(C,ORE)==1 && count(D,ORE)==84 && !source.canExtract() && !input.canInsert()
                    && source.extractStock(ORE,1,false)==0 && input.insertStock(ORE,1,false)==0
                    && !quote.trip.current() && count(TAIL,ORE)==1 && quote.got(ORE)==0,
                    "Both sides stop at the unloaded seam");
                test(Blocks.sectionRef(world,x(LINK),Y,z(LINK))==null,"Route reads and refused payments do not load the seam");
                traffic(n);
            }
            case 89 -> far=load();
            case 98 -> {
                bridgeTotals();
                test(!source.canExtract() && !input.canInsert() && !quote.trip.confirm() && quote.got(ORE)==0,
                    "The original endpoint survived but operations from the old physical path expired");
                var fresh=source(C,TAIL);
                test(fresh.extractStock(ORE,1,false)==1 && input(D,TAIL,ORE).insertStock(ORE,1,false)==1,
                    "Fresh opposite paths settle after the explicit reload");
                a.join();
            }
            case 112 -> {
                test(a.hasJoined(),"Return player reconnects");
                var ref=a.ref().getReference();
                belt=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType()).getInventory();
                checkPack(); planeTotals(); drawerTotals(); bridgeTotals(); a.disconnect();
                log.accept("N01–N06 restored: 256 unique, 224 shared, 64 marked and 92 over a detachable path. Old handles refused, exact player pack retained");
            }
        }
    }
}
