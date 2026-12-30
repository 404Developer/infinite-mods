package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import java.util.concurrent.CompletableFuture;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.stowage.CisternPage;
import com.hytaleinfinite.stowage.ColumnCase;
import com.hytaleinfinite.stowage.ColumnPage;
import com.hytaleinfinite.stowage.ConversionPage;
import com.hytaleinfinite.stowage.Finish;
import com.hytaleinfinite.stowage.FinishPage;
import com.hytaleinfinite.stowage.FinishPresets;
import com.hytaleinfinite.stowage.StorePage;
import com.hytaleinfinite.stowage.NetworkPage;
import com.hytaleinfinite.stowage.NetworkTool;
import com.hytaleinfinite.stowage.Packed;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.pack;

/** Real player pages, vetoes and inventory listeners on two boots of one world. */
final class ColumnTests {
    private static final int X = 2053, Y = 180, Z = 2054, MOVED = X + 3, DRAWER = X + 6, RACK = X + 9;
    private static final String STONE = "Rock_Stone", TANK = "Stowage_Field_Cistern";
    private static boolean cancel;
    private static int events;

    static final class Veto extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Veto() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer, PlaceBlockEvent event) {
            if (cancel && event.getTargetBlock().x == MOVED && ++events == 2) event.setCancelled(true);
        }
    }

    private final World world;
    private final PretendPlayer a, b;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer bar, pockets, other;
    private MachinePermissions.Registration veto;
    private Runnable removeListener;
    private int step;
    private FluidPort stale;
    private ItemStack parcel;
    private boolean denied;
    private RotationTuple turn;

    ColumnTests(World world, PretendPlayer a, PretendPlayer b, boolean family, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.a = a;
        this.b = b;
        this.check = check;
        PeerWorld.prepare(world, X, Y, Z, () -> true);
    }

    private void test(boolean ok, String message) {
        check.accept(ok, "Columns " + step + " / " + message + (ok ? "" : " / " + a.text("Notice")
            + " / " + a.text("Summary") + " / " + b.text("Notice")));
    }

    private ItemContainer prepare(PretendPlayer user) {
        if (user.hasPage()) user.dismiss();
        user.keepUp(true);
        var ref = user.ref().getReference();
        var store = ref.getStore();
        Player.setGameMode(ref, GameMode.Adventure, store);
        var hot = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte) 0, ref, store);
        hot.getInventory().clear();
        var storage = store.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        storage.clear();
        if (user == a) pockets = storage;
        store.getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory().clear();
        return hot.getInventory();
    }

    private void set(ItemContainer to, int i, ItemStack item) {
        if (!to.setItemStackForSlot((short) i, item, false).succeeded()) throw new AssertionError("Prepare slot " + i);
    }

    private ItemStack shell(ItemContainer belt) { return belt.getItemStack((short) 0); }

    private void put(int x, int y, String id) {
        test(Blocks.place(world,x,y,Z,id,Direction.UP), "Place " + id);
    }

    private FluidPort port(int x, int y) { return FluidLookup.find(world,x,y,Z,Direction.SOUTH); }

    private void tank(PretendPlayer user, int x, int y) {
        user.stand(x + .5, Y, Z + 2.5);
        var page = CisternPage.open(user.ref(), BlockModule.getBlockEntity(world, x, y, Z));
        test(page != null, "Open vessel");
        user.open(page);
    }

    private void site(int x) {
        a.stand(x + .5, Y, Z + 2.5);
        var page = ColumnPage.open(world, a.ref(), new Vector3i(x,Y-1,Z));
        test(page != null, "Read case above support");
        a.open(page);
    }

    private void tool(int x, int y) {
        a.stand(x + .5, Y, Z + 2.5);
        var page = NetworkPage.open(world, a.ref(), new Vector3i(x,y,Z));
        test(page != null, "Linking tool on " + x);
        a.open(page);
    }

    private void brush(int x, int y) {
        a.stand(x + .5, Y, Z + 2.5);
        var page = FinishPage.open(world, a.ref(), new Vector3i(x,y,Z));
        test(page != null, "Brush on " + x);
        a.open(page);
    }

    private boolean finished(int x, int y) { return "Blue_Natural".equals(Blocks.finish(world,x,y,Z)); }

    private void deny(int x, int y, MachinePermissions.Kind kind, boolean onDebit) {
        denied = !onDebit;
        if (onDebit) {
            var handle = bar.registerChangeEvent(e -> denied = true);
            removeListener = handle::unregister;
        }
        veto = MachinePermissions.register(c -> denied && c.world() == world && c.x() == x && c.y() == y && c.z() == Z
            && c.kind() == kind ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
    }

    private void clear() {
        if (removeListener != null) { removeListener.run(); removeListener = null; }
        veto.close();
    }

    private void takeCase() {
        int n = 0;
        for (var bag : List.of(pockets, bar)) for (short i = 0; i < bag.getCapacity(); i++) {
            var item = bag.getItemStack(i);
            if (!ItemStack.isEmpty(item) && item.getItemId().equals(ColumnCase.ID)) {
                n += item.getQuantity();
                parcel = item;
                bag.removeItemStackFromSlot(i);
            }
        }
        test(n == 1, "Exactly one case recovered");
        set(bar,0,parcel);
    }

    private void prepare() {
        bar = prepare(a);
        other = prepare(b);
        for (int x = X - 1; x <= X + 21; x++) for (int z = Z; z <= Z + 3; z++)
            if (!Blocks.place(world,x,Y-1,z,STONE,Direction.UP)) throw new AssertionError("Vessel supports");
        put(X,Y,TANK);
        test(Blocks.place(world,X,Y+1,Z,TANK,Direction.WEST), "Rotate middle");
        turn = Blocks.rotation(world,X,Y+1,Z);
        put(X,Y+2,TANK);
        put(DRAWER,Y,"Stowage_Fluid_Drawer_4");
        stale = port(X,Y);
        test(stale.insert("Water",19555,false) == 19555, "Stock three sections");
        set(bar,0,new ItemStack(NetworkTool.LINK));
        set(other,0,new ItemStack(Packed.TAPE,3));
        tool(X,Y+1);
    }

    private boolean empty(int x, int y) { return Blocks.type(world,x,y,Z) == BlockType.EMPTY; }

    void play(int step) {
        this.step = step;
        if (step >= 160) drawers(step);
        if (step >= 228 && step < 312) conversions(step - 228);
        if (step >= 316) group(step);
        stream(step);
        partner(step);
        switch (step) {
            case 0 -> prepare();
            case 4 -> a.click("Flow");
            case 8 -> {
                var side = FluidLookup.find(world,X,Y,Z,Direction.NORTH);
                test(side != null && !side.canInsert() && side.canExtract(), "Whole column respects the middle side");
                a.click("Counts");
            }
            case 12 -> a.click("Fill");
            case 16 -> a.click("Samples");
            case 19 -> a.dismiss();
            case 22 -> tank(a,X,Y+1);
            case 25 -> {
                test(a.text("Cell1Text").contains("mB"), "Held tool reveals hidden levels");
                a.type("Name","Blue spring");
            }
            case 28 -> a.click("Rename");
            case 32 -> {
                test(a.text("Title").contains("Blue spring"), "Rename section " + a.hasPage() + " " + a.text("Title"));
                a.dismiss();
                set(bar,0,new ItemStack(Finish.BRUSH).withMetadata("StowageFinish", com.hypixel.hytale.codec.Codec.STRING,
                    "1/Blue_Natural"));
                set(bar,1,new ItemStack(Finish.BLUE,4));
            }
            case 34 -> brush(X,Y);
            case 36 -> a.click("Scope");
            case 40 -> {
                test(a.text("Summary").startsWith("3 of 3"), "Preview whole column");
                deny(X,Y+2, MachinePermissions.Kind.BREAK,false);
                a.click("Apply");
            }
            case 44 -> {
                clear();
                test(bar.getItemStack((short)1).getQuantity() == 4 && !finished(X,Y), "Denied top blocks group");
                a.click("Refresh");
            }
            case 48 -> a.click("Apply");
            case 52 -> {
                test(finished(X,Y) && finished(X,Y+1) && finished(X,Y+2)
                    && bar.getItemStack((short)1).getQuantity() == 1, "Colour three sections for three flowers");
                a.dismiss();
                set(bar,0,new ItemStack(Packed.TAPE,2));
                tank(b,X,Y);
            }
            case 54 -> tank(a,X,Y+1);
            case 56 -> {
                test(a.text("Cell1Text").contains("Hidden") && !a.text("Cell1Text").contains("mB")
                    && !a.text("Cell1Text").contains("%"), "No hidden levels on the screen");
                a.click("PackColumn");
            }
            case 60 -> {
                test(a.text("Notice").contains("tape") && shell(bar).getQuantity() == 2, "No preview with insufficient seals");
                set(pockets,1,new ItemStack(Packed.TAPE));
                a.click("PackColumn");
            }
            case 64 -> {
                test(a.text("Notice").contains("3 tape"), "Three-section quote");
                test(stale.extract("Water",1,false) == 1 && stale.insert("Water",1,false) == 1, "Automated transfer during quote");
                a.click("PackColumn");
            }
            case 68 -> {
                test(shell(bar).getQuantity() == 2 && stale.amount() == 19555, "Same total with new revision invalidates packing");
                a.click("PackColumn");
            }
            case 72 -> { deny(X,Y+2,MachinePermissions.Kind.BREAK,false); a.click("PackColumn"); }
            case 76 -> {
                clear();
                test(stale.amount() == 19555 && shell(bar).getQuantity() == 2, "Denied section cancels all");
                a.click("PackColumn");
            }
            case 80 -> { deny(X,Y+1,MachinePermissions.Kind.BREAK,true); a.click("PackColumn"); }
            case 84 -> {
                clear();
                test(denied && stale.amount() == 19555 && shell(bar).getQuantity() == 2
                    && pockets.getItemStack((short)1).getQuantity() == 1, "Post-payment denial refunds each tape stack");
                a.click("PackColumn");
            }
            case 88 -> {
                veto = MachinePermissions.register(c -> c.world() == world && c.x() == X && c.y() == Y+1 && c.z() == Z
                    && c.kind() == MachinePermissions.Kind.BREAK && empty(X,Y+2)
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                a.click("PackColumn");
            }
            case 92 -> {
                clear();
                test(!stale.canInsert() && port(X,Y).amount() == 19555 && finished(X,Y+2)
                    && shell(bar).getQuantity() == 2 && pockets.getItemStack((short)1).getQuantity() == 1,
                    "Rollback after the upper section has already been removed");
                stale = port(X,Y);
                a.click("PackColumn");
                b.click("PackColumn");
            }
            case 96 -> a.click("PackColumn");
            case 100 -> {
                if (b.hasPage()) b.click("PackColumn");
                test(empty(X,Y) && empty(X,Y+1) && empty(X,Y+2) && stale.capacity() == 0
                    && stale.extract("Water",1000,false) == 0 && stale.insert("Water",1,false) == 0,
                    "All sections leave together and stale pipes close");
                test(ItemStack.isEmpty(shell(bar)) && ItemStack.isEmpty(pockets.getItemStack((short)1))
                    && shell(other).getQuantity() == 3, "Charge only one player");
                takeCase();
                put(MOVED,Y+1,STONE);
                site(MOVED);
            }
            case 104 -> {
                test(a.text("Notice").contains("spaces") && parcel.equals(shell(bar)), "Existing middle cell blocks preview");
                put(MOVED,Y+1,"air");
                a.click("Refresh");
            }
            case 108 -> { put(MOVED,Y+2,TANK); a.click("Deploy"); }
            case 112 -> {
                test(!empty(MOVED,Y+2) && empty(MOVED,Y) && parcel.equals(shell(bar)), "Late pre-existing tank untouched");
                put(MOVED,Y+2,"air");
                a.click("Refresh");
            }
            case 116 -> { events = 0; cancel = true; a.click("Deploy"); }
            case 120 -> {
                cancel = false;
                test(events == 2 && parcel.equals(shell(bar)) && empty(MOVED,Y), "Second placement cancelled before payment");
                a.click("Refresh");
            }
            case 124 -> { deny(MOVED,Y+2,MachinePermissions.Kind.PLACE,true); a.click("Deploy"); }
            case 128 -> {
                clear();
                test(denied && parcel.equals(shell(bar)) && empty(MOVED,Y), "Revoked permission after debit returns the case");
                a.click("Refresh");
            }
            case 132 -> {
                veto = MachinePermissions.register(c -> c.world() == world && c.x() == MOVED && c.y() == Y+1 && c.z() == Z
                    && c.kind() == MachinePermissions.Kind.PLACE && !empty(MOVED,Y)
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                a.click("Deploy");
            }
            case 136 -> {
                clear();
                test(parcel.equals(shell(bar)) && empty(MOVED,Y) && empty(MOVED,Y+1), "Roll back an installed bottom shell");
                a.click("Refresh");
            }
            case 140 -> a.click("Deploy");
            case 144 -> {
                balances();
                test(ItemStack.isEmpty(shell(bar)) && !stale.canExtract(), "Case consumed once, old handle remains expired");
                tank(a,MOVED,Y+1);
            }
            case 148 -> {
                test(a.text("Title").contains("Blue spring") && a.text("Cell1Text").contains("Hidden"), "Label and flags restored");
                a.dismiss();
                var port = port(MOVED,Y);
                var drops = new ArrayList<ItemStack>();
                test(ScatterOnBreak.collect(world,pack(MOVED,Y+1,Z),
                    () -> Blocks.place(world,MOVED,Y+1,Z,"air",Direction.UP),drops::add)
                    && drops.size() == 1 && !port.canInsert() && port(MOVED,Y).amount() == 8000
                    && port(MOVED,Y+2).amount() == 3555, "Split after moving: retain exact per-section volumes");
                set(bar,0,drops.getFirst());
                test(PretendPlayer.placeHeld(a.ref().getReference(),new Vector3i(MOVED,Y+1,Z),turn), "Restore middle");
            }
            case 156 -> balances();
        }
    }

    private void balances() {
        var port = port(MOVED,Y+2);
        test(port != null && port.amount() == 19555 && port.capacity() == 24000 && "Water".equals(port.fluid()),
            "19,555 mB after relocation");
        test(!FluidLookup.find(world,MOVED,Y,Z,Direction.NORTH).canInsert() && port.canInsert()
            && finished(MOVED,Y) && finished(MOVED,Y+1) && finished(MOVED,Y+2)
            && Blocks.rotation(world,MOVED,Y+1,Z).index() == Blocks.rotationFacing(Direction.WEST),
            "Face, original rotation and colours");
    }

    private void drawers(int tick) {
        switch (tick) {
            case 160 -> {
                set(bar,0,new ItemStack("Stowage_Capacity_8"));
                tank(a,DRAWER,Y);
            }
            case 164 -> a.click("FitCapacity");
            case 168 -> {
                test(ItemStack.isEmpty(shell(bar)), "Install capacity");
                a.dismiss();
                set(bar,0,new ItemStack("Stowage_Drawer_Pusher"));
            }
            case 172 -> tank(a,DRAWER,Y);
            case 176 -> a.click("UtilityFit");
            case 180 -> {
                test(ItemStack.isEmpty(shell(bar)), "Install utility");
                a.click("UtilityRate");
            }
            case 184 -> {
                a.dismiss();
                var views = FluidLookup.findAll(world,DRAWER,Y,Z,Direction.SOUTH);
                stale = views.get(0);
                for (int i = 0; i < 4; i++) {
                    int n = 17000+i;
                    test(views.get(i).insert(i % 2 == 0 ? "Water" : "Lava",n,false) == n, "Load cell " + i);
                }
                set(bar,0,new ItemStack(Packed.STRONG));
            }
            case 188 -> tank(a,DRAWER,Y);
            case 192 -> a.click("Cell2");
            case 196 -> a.click("Lock");
            case 200 -> {
                test(FluidLookup.findAll(world,DRAWER,Y,Z,Direction.SOUTH).get(1).extract("Lava",27000,false) == 17001,
                    "Drain locked sample");
                a.click("Cell3");
            }
            case 204,208 -> a.click("PackColumn");
            case 212 -> {
                test(empty(DRAWER,Y) && !stale.canInsert() && stale.amount() == 0, "Remove all drawer ports");
                takeCase();
                site(RACK);
            }
            case 216 -> a.click("Deploy");
            case 220 -> {
                reservoirs();
                tank(a,RACK,Y);
            }
            case 224 -> {
                test(a.text("Rack0Text").equals("x4") && a.text("UtilityFitText").contains("Pusher")
                    && a.text("UtilityRateText").equals("Every 10 ticks") && a.text("Cell2Text").contains("Locked"),
                    "Retain socket, utility settings and lock");
                a.dismiss();
            }
        }
    }

    private void reservoirs() {
        var views = FluidLookup.findAll(world,RACK,Y,Z,Direction.SOUTH);
        test(views.size() == 4 && views.get(1).insert("Water",1,true) == 0
            && views.get(1).insert("Lava",1,true) == 1, "Retain empty type");
        for (int i = 0; i < 4; i++) {
            var view = views.get(i);
                    test(view.amount() == (i == 1 ? 0 : 17000+i) && view.capacity() == 32000, "Reservoir " + i);
        }
    }

    private static final List<String> PLAIN = List.of("Christmas_Chest_Small_Green","Christmas_Chest_Small_Red",
        "Christmas_Chest_Small_RedDotted","Christmas_Chest_Small_White","Dungeon_Chest_Epic","Goblin_ChestStolen_Small");
    private void conversions(int tick) {
        int n = tick / 14;
        if (n < 0 || n >= PLAIN.size()) return;
        int x = X + 15 + n;
        String id = "Furniture_" + PLAIN.get(n);
        switch (tick % 14) {
            case 0 -> {
                a.stand(x+.5,Y,Z+2.5);
                put(x,Y,id);
                set(bar,0,new ItemStack("Stowage_Field_Kit"));
            }
            case 4 -> {
                var port = ItemLookup.find(world,x,Y,Z,Direction.NORTH);
                test(port != null && port.insert(new ItemStack(STONE,n+1),false) == n+1, "Fill " + id);
                var page = ConversionPage.open(world,a.ref(),new Vector3i(x,Y,Z));
                test(page != null, "Eligible single-block " + id);
                a.open(page);
            }
            case 7 -> a.click("Convert");
            case 11 -> converted(n);
        }
    }
    private void converted(int n) {
        int x = X + 15 + n;
        var port = ItemLookup.find(world,x,Y,Z,Direction.NORTH);
        test(Cabinet.at(world,pack(x,Y,Z)) != null && port != null
            && new ItemStack(STONE,n+1).equals(port.extract(99,i -> true,true)), "Converted " + PLAIN.get(n));
    }

    private static final int HUB = X + 7, ACCESS = X + 8, GROUP = X + 11;
    private static final String INSPECT = "stowage.network.inspect";
    private void group(int tick) {
        switch (tick) {
            case 316 -> {
                put(HUB,Y,Cabinet.CONTROLLER);
                put(ACCESS,Y,"Stowage_Store_Access");
                put(GROUP,Y,"Stowage_Wall_Link");
                set(bar,0,new ItemStack(NetworkTool.LINK));
                tool(HUB,Y);
            }
            case 320 -> a.click("Select");
            case 324,336,348,360 -> a.dismiss();
            case 328 -> tool(GROUP,Y);
            case 332,344,356,368 -> a.click("Add");
            case 340 -> tool(ACCESS,Y);
            case 352 -> tool(MOVED,Y);
            case 364 -> tool(RACK,Y);
            case 372 -> {
                test(FluidLookup.findAll(world,ACCESS,Y,Z,Direction.SOUTH).size() == 5, "All routed liquid views");
                a.click("Inspect");
            }
            case 376 -> {
                test(!a.ref().hasPermission(INSPECT,false) && !a.text("Notice").contains("revision"),
                    "Highlight without diagnostic permission");
                PermissionsModule.get().addUserPermission(a.ref().getUuid(),java.util.Set.of(INSPECT));
                a.click("Inspect");
            }
            case 380 -> {
                test(a.text("Notice").contains("revision"), "Operator diagnostics");
                PermissionsModule.get().removeUserPermission(a.ref().getUuid(),java.util.Set.of(INSPECT));
                a.dismiss();
                set(bar,0,new ItemStack(Finish.BRUSH).withMetadata("StowageFinish", com.hypixel.hytale.codec.Codec.STRING,
                    "1/Blue_Natural"));
                set(bar,1,new ItemStack(Finish.BLUE,4));
            }
            case 384 -> brush(ACCESS,Y);
            case 388 -> a.click("Scope");
            case 392 -> {
                test(a.text("Summary").startsWith("3 of 6"), "Three matching sections, three changes");
                deny(GROUP,Y,MachinePermissions.Kind.BREAK,false);
                a.click("Apply");
            }
            case 396 -> {
                clear();
                test(!finished(ACCESS,Y) && !finished(RACK,Y) && bar.getItemStack((short)1).getQuantity() == 4,
                    "Protected Wall Link vetoes route");
                a.click("Refresh");
            }
            case 400 -> a.click("Apply");
            case 404 -> {
                groupBalances();
                test(bar.getItemStack((short)1).getQuantity() == 1, "Charge three actual changes");
                a.dismiss();
            }
            case 408 -> {
                set(bar,0,new ItemStack(Packed.TAPE,3));
                tank(a,MOVED,Y+2);
            }
            case 412 -> a.click("PackColumn");
            case 416 -> {
                test(a.text("Notice").contains("Unlink") && shell(bar).getQuantity() == 3, "Explicit bindings prevent relocation");
                a.dismiss();
            }
        }
    }

    private void groupBalances() {
        test(finished(ACCESS,Y) && finished(GROUP,Y) && finished(RACK,Y) && !finished(HUB,Y),
            "Group and access shells follow the connected brush");
        var ports = FluidLookup.findAll(world,ACCESS,Y,Z,Direction.SOUTH);
        test(ports.size() == 5 && ports.stream().mapToInt(FluidPort::amount).sum() == 19555+17000+17002+17003,
            "No duplicated views behind the controller");
    }

    // A real chunk boundary. Keep only the bottom section awake between save and reload.
    private static final int FAR = 2230, EDGE = 191, CHEST = X + 13;
    private CompletableFuture<Ref<ChunkStore>> bottom, top;
    private CompletableFuture<Void> save;
    private WorldChunk chunk;
    private FluidPort old;
    private void stream(int tick) {
        var chunks = world.getChunkStore();
        switch (tick) {
            case 268 -> {
                bottom = chunks.getChunkSectionReferenceAtBlockAsync(FAR,EDGE,Z);
                top = chunks.getChunkSectionReferenceAtBlockAsync(FAR,EDGE+1,Z);
            }
            case 420 -> {
                test(bottom.isDone() && top.isDone() && bottom.join().isValid() && top.join().isValid(), "Load two far sections");
                chunk = chunks.getChunkComponent(ChunkUtil.indexChunkFromBlock(FAR,Z), WorldChunk.getComponentType());
                chunk.addKeepLoaded();
                OldTorchTests.near(bottom);
                OldTorchTests.near(top);
                for (int i = 0; i < 4; i++)
                    test(Blocks.place(world,FAR,EDGE-1,Z+i,STONE,Direction.UP), "Remote support");
                put(FAR,EDGE,TANK);
                put(FAR,EDGE+1,TANK);
                old = port(FAR,EDGE);
                test(old.insert("Lava",9412,false) == 9412, "Transfer across section boundary");
                set(bar,0,new ItemStack(Packed.TAPE,2));
                a.stand(FAR+.5,EDGE,Z+2.5);
                a.open(CisternPage.open(a.ref(),BlockModule.getBlockEntity(world,FAR,EDGE,Z)));
            }
            case 424 -> a.click("PackColumn");
            case 428 -> {
                test(a.text("Notice").contains("2 tape"), "Loaded column preview");
                save = OldTorchTests.save(world,top.join(),FAR,EDGE+1,Z);
                chunks.removeSection(top.join(),RemoveReason.UNLOAD);
                test(!old.canInsert() && old.extract("Lava",50,false) == 0, "Upper section unload revokes bank");
                a.click("PackColumn");
            }
            case 432 -> {
                test(shell(bar).getQuantity() == 2 && port(FAR,EDGE).amount() == 8000, "No partial pack on unload");
                a.click("PackColumn");
            }
            case 436 -> {
                test(!a.text("Notice").contains("Confirm") && shell(bar).getQuantity() == 2,
                    "Cannot quote with unknown upper neighbour");
                a.dismiss();
            }
            case 468 -> {
                test(save.isDone() && !save.isCompletedExceptionally() && Blocks.sectionRef(world,FAR,EDGE+1,Z) == null,
                    "Packing never forces a load");
                top = chunks.getChunkSectionReferenceAtBlockAsync(FAR,EDGE+1,Z);
            }
            case 500 -> {
                test(top.isDone() && top.join().isValid(), "Upper section returned");
                OldTorchTests.near(top);
                test(!old.canExtract() && port(FAR,EDGE+1).amount() == 9412, "Fresh port after real reload");
                a.open(CisternPage.open(a.ref(),BlockModule.getBlockEntity(world,FAR,EDGE,Z)));
            }
            case 504,508 -> a.click("PackColumn");
            case 512 -> {
                takeCase();
                test(empty(FAR,EDGE) && empty(FAR,EDGE+1), "Lift after reload");
                a.open(ColumnPage.open(world,a.ref(),new Vector3i(FAR,EDGE-1,Z)));
            }
            case 516 -> {
                chunks.removeSection(top.join(),RemoveReason.UNLOAD);
                a.click("Deploy");
            }
            case 520 -> {
                test(parcel.equals(shell(bar)) && empty(FAR,EDGE), "Upper destination unloaded, no partial placement");
                a.dismiss();
                a.stand(CHEST+.5,Y,Z+2.5);
                put(CHEST,Y,"Furniture_Crude_Chest_Small");
                chunk.removeKeepLoaded();
            }
            case 524 -> {
                var safe = ItemLookup.find(world,CHEST,Y,Z,Direction.NORTH);
                test(safe != null && safe.insert(parcel,false) == 1, "Keep a sealed case in plain storage");
                bar.removeItemStackFromSlot((short)0);
                savedCase();
            }
        }
    }

    private void savedCase() {
        var safe = ItemLookup.find(world,CHEST,Y,Z,Direction.NORTH);
        var packed = ColumnCase.read(safe.extract(1,s -> ColumnCase.ID.equals(s.getItemId()),true));
        test(packed != null && packed.size() == 2 && packed.volume(0) == 8000 && packed.volume(1) == 1412,
            "Saved case decodes with both section balances");
    }

    private static final int EXTRA = X + 1, ORIGIN = X + 2, ICON = X + 12;
    private static final String COST = System.getProperty("infinite.test","").startsWith("stowageInterop")
        ? "Trial_Pearl" : "Ingredient_Stick";
    private static final String RECOVER = "stowage.network.recover";
    private static final Finish OFFER = new Finish(Finish.Shade.Red, Finish.Shade.Blue);
    private FinishPresets.Registration provider;

    private static FinishPresets.Registration offer() {
        return FinishPresets.register("0Trial:Quayside", "Quayside", OFFER, COST, java.util.Set.of(TANK));
    }

    private int sticks() {
        int total = 0;
        for (var bag : List.of(pockets,bar)) for (short i = 0; i < bag.getCapacity(); i++) {
            var item = bag.getItemStack(i);
            if (!ItemStack.isEmpty(item) && COST.equals(item.getItemId())) total += item.getQuantity();
        }
        return total;
    }

    private void partner(int tick) {
        switch (tick) {
            case 528 -> {
                put(X,Y,Finish.BENCH);
                put(EXTRA,Y,TANK);
                put(ORIGIN,Y,Cabinet.CONTROLLER);
                test(port(EXTRA,Y).insert("Water",315,false) == 315, "Stock for add-on finish");
                set(bar,0,new ItemStack(Finish.BRUSH));
                set(bar,1,new ItemStack(COST,2));
                provider = offer();
                brush(X,Y);
            }
            case 532 -> a.click("Partner");
            case 536 -> {
                test(a.text("OfferName").equals("Quayside") && a.text("OfferHost").equals(TANK), "Paid add-on palette and host");
                a.click("Save");
            }
            case 540 -> {
                test(OFFER.equals(Finish.read(shell(bar))), "Preset saved");
                a.dismiss();
            }
            case 544 -> brush(ORIGIN,Y);
            case 548 -> a.click("Scope");
            case 552 -> a.click("Apply");
            case 556 -> {
                test(a.text("Notice").contains("cannot coat") && sticks() == 2 && Blocks.finish(world,ORIGIN,Y,Z).isEmpty(),
                    "Preset excludes controllers");
                a.dismiss();
            }
            case 560 -> brush(EXTRA,Y);
            case 564 -> {
                test(a.text("Cost0").equals(COST), "Preset ingredient shown");
                var listener = bar.registerChangeEvent(e -> provider.close());
                removeListener = listener::unregister;
                a.click("Apply");
            }
            case 568 -> {
                removeListener.run();
                removeListener = null;
                test(Finish.read(shell(bar)) == null && sticks() == 2 && Blocks.finish(world,EXTRA,Y,Z).isEmpty(),
                    "Unregister during payment returns two supplies");
                provider = offer();
                a.click("Refresh");
            }
            case 572 -> {
                provider.close();
                provider = offer();
                a.click("Apply");
            }
            case 576 -> {
                test(sticks() == 2 && Blocks.finish(world,EXTRA,Y,Z).isEmpty(), "Provider replacement invalidates old quote");
                a.click("Apply");
            }
            case 580 -> {
                test(sticks() == 0 && OFFER.code().equals(Blocks.finish(world,EXTRA,Y,Z))
                    && port(EXTRA,Y).amount() == 315, "Two partner ingredients for two surfaces");
                a.click("Apply");
            }
            case 584 -> {
                test(a.text("Notice").contains("matches"), "No repeat payment");
                provider.close();
                a.dismiss();
                for (int x : new int[]{ACCESS, GROUP, EXTRA}) {
                    var expected = Blocks.finish(world,x,Y,Z);
                    for (var angle : RotationTuple.VALUES) {
                        if (Direction.UP.toWorld(angle) != Direction.UP || Blocks.rotation(world,x,Y,Z).equals(angle)) continue;
                        if (!Blocks.reorient(world,x,Y,Z,angle) || !expected.equals(Blocks.finish(world,x,Y,Z)))
                            throw new AssertionError("Lost finish on turn at " + x);
                    }
                    test(!expected.isEmpty(), "Every horizontal rotation retains the finish at " + x);
                }
                set(bar,0,new ItemStack(NetworkTool.LINK));
            }
            case 588 -> tool(ORIGIN,Y);
            case 592 -> a.click("Select");
            case 596 -> a.dismiss();
            case 600 -> tool(EXTRA,Y);
            case 604 -> a.click("Add");
            case 608 -> {
                test(a.text("Binding").contains("Linked"), "Tank marked");
                a.click("Recover");
            }
            case 612 -> {
                test(!a.ref().hasPermission(RECOVER,false) && a.text("Binding").contains("Linked")
                    && a.text("Notice").contains("live"), "An editor cannot detach a live tank as an orphan");
                PermissionsModule.get().addUserPermission(a.ref().getUuid(), java.util.Set.of(RECOVER));
                deny(EXTRA,Y,MachinePermissions.Kind.BREAK,false);
                a.click("Recover");
            }
            case 616 -> {
                test(a.text("Binding").contains("Linked") && a.text("Notice").contains("denied"), "Recovery respects claims");
                clear();
                put(ORIGIN,Y,"air");
            }
            // The tool normally refreshes once a second. Ask for the current
            // view after the block removal has finished, without detaching it.
            case 618 -> a.click("Inspect");
            case 620 -> {
                test(a.text("Binding").contains("Isolated"), "Automatic unlink on controller removal, got " + a.text("Binding"));
                test(port(EXTRA,Y).amount() == 315, "Released tank keeps its contents");
                PermissionsModule.get().removeUserPermission(a.ref().getUuid(), java.util.Set.of(RECOVER));
                a.dismiss();
                put(ICON,Y,Cabinet.DRAWER + "_2");
                var port = ItemLookup.find(world,ICON,Y,Z,Direction.SOUTH);
                test(port != null && port.insert(new ItemStack(STONE,17),false) == 17, "Stock display");
            }
            case 624 -> tool(ICON,Y);
            case 628 -> a.click("Lock");
            case 632 -> a.click("Samples");
            case 636 -> a.click("Counts");
            case 640 -> a.click("Fill");
            case 644 -> a.click("Locks");
            case 648 -> {
                var lines = String.join(" ",com.hytaleinfinite.api.inspect.Inspector.inspect(world,ICON,Y,Z));
                test(!lines.contains(STONE) && !lines.contains("17") && !lines.contains("%") && !lines.contains("Locked"),
                    "Concealed inspector " + lines);
                a.dismiss();
            }
            case 652,664 -> a.open(StorePage.open(a.ref(), BlockModule.getBlockEntity(world,ICON,Y,Z)));
            case 656 -> {
                test(a.text("Detail").contains(STONE) && a.text("Gauge").contains("17")
                    && a.text("LockText").equals("Unlock"), "Held linking tool reveals sample, quantity and lock");
                a.dismiss();
                set(bar,0,new ItemStack(STONE));
            }
            case 668 -> {
                test(a.text("Detail").contains("Hidden") && !a.text("Gauge").contains("17")
                    && !a.text("Gauge").contains("%") && a.text("LockText").equals("Toggle lock"),
                    "Ordinary drawer view respects visibility");
                a.dismiss();
            }
            case 671 -> {
                put(X+21,Y,"Stowage_Fluid_Drawer_4");
                set(bar,0,new ItemStack("Stowage_Capacity_Max"));
                tank(a,X+21,Y);
            }
            case 674 -> a.click("FitCapacity");
            case 677 -> {
                a.dismiss();
                var cells = FluidLookup.findAll(world,X+21,Y,Z,Direction.SOUTH);
                for (var port : cells) test(port.insert("Water",Integer.MAX_VALUE,false) == Integer.MAX_VALUE,
                    "Fill a maximum reservoir");
                set(bar,0,new ItemStack(Packed.TAPE));
            }
            case 680 -> tank(a,X+21,Y);
            case 683 -> a.click("PackColumn");
            case 686 -> {
                test(a.text("Notice").contains("8589934588"), "Case preview has a 64-bit total");
                a.click("PackColumn");
            }
            case 689 -> { takeCase(); site(X+14); }
            case 692 -> a.click("Deploy");
            case 695 -> fullDrawer();
        }
    }

    private void fullDrawer() {
        var cells = FluidLookup.findAll(world,X+14,Y,Z,Direction.SOUTH);
        test(cells.size() == 4 && cells.stream().mapToLong(FluidPort::amount).sum() == 8_589_934_588L,
            "All four maximum reservoir balances survive a move");
    }

    void verify() {
        fullDrawer();
        test(OFFER.code().equals(Blocks.finish(world,EXTRA,Y,Z)) && port(EXTRA,Y).amount() == 315,
            "Saved finish survives provider shutdown");
        savedCase();
        balances();
        reservoirs();
        groupBalances();
        for (int i = 0; i < PLAIN.size(); i++) converted(i);
    }
}
