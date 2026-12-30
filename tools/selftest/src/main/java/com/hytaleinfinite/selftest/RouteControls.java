package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.CisternPage;
import com.hytaleinfinite.stowage.NetworkPage;
import com.hytaleinfinite.stowage.NetworkTool;
import com.hytaleinfinite.stowage.SharedPage;
import com.hytaleinfinite.stowage.StoreKind;
import com.hytaleinfinite.stowage.StorePage;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.UP;

/** A small, mixed installation in two non-contiguous chunks of the private route world. */
final class RouteControls {
    private static final int X = 5936, Y = 200, Z = 5936;
    private static long at(int dx, int dz) { return pack(X + dx, Y, Z + dz); }
    private static final long HUB = at(0, 0), LOW = at(-1, 0), HIGH = at(1, 0);
    private static final long WET = at(0, 1), OTHER = at(0, -1);
    private static final long BANK = at(0, 6), ECHO = at(-1, 6), TWIN = at(1, 6);
    private static final long PRIMARY = at(0, -7), EDGE = at(64, -7), OUTSIDE = at(65, -7);
    private static final long REPLACED = at(5, 7), ORPHAN = at(8, 7);
    private static final long REMOTE = at(64, 11), NEAR = at(0, 11);
    private static final ItemStack ORE = new ItemStack("Ore_Copper");
    private static final String RANGE = "Stowage_Range_Fitting";
    private final PretendPlayer user = new PretendPlayer(947);
    private final World world;
    private final boolean resume;
    private final BiConsumer<Boolean,String> check;
    private final Consumer<String> log;
    private final CompletableFuture<Boolean> near;
    private CompletableFuture<Boolean> far;
    private long preferred;
    private ItemContainer belt;
    private int n = -1;
    private ItemPort stale;
    private FluidPort pipe;
    private Cabinet oldBinding;
    private MachinePermissions.Registration claim;

    RouteControls(World world, boolean resume, BiConsumer<Boolean,String> check, Consumer<String> log) {
        this.world = world;
        this.resume = resume;
        this.check = check;
        this.log = log;
        near = PeerWorld.prepare(world, X, Y, Z, () -> true);
        if (!resume) far = PeerWorld.prepare(world, x(EDGE), Y, Z, () -> true);
        user.join();
    }

    private void test(boolean ok, String what) { check.accept(ok, "Controls " + n + " / " + what); }
    void close() { if (claim != null) { claim.close(); claim = null; } }
    private void deny(long p) {
        close();
        claim = MachinePermissions.register(c -> c.world() == world && pack(c.x(), c.y(), c.z()) == p
            && user.ref().getUuid().equals(c.builder()) && c.kind() == MachinePermissions.Kind.BREAK
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
    }
    private Cabinet store(long p) { return Cabinet.at(world, p); }
    private ItemPort port(long p) { return ItemLookup.find(world, x(p), Y, z(p), UP); }
    private FluidPort fluid(long p) { return FluidLookup.find(world, x(p), Y, z(p), UP); }
    private void put(long p, String id) {
        test(Blocks.place(world, x(p), Y - 1, z(p), "Rock_Stone", UP)
            && Blocks.place(world, x(p), Y, z(p), id, UP), "Place " + id);
    }
    private void hold(String id) { belt.setItemStackForSlot((short) 0, new ItemStack(id), false); }
    private Vector3i stand(long p) {
        user.stand(x(p) + .5, Y, z(p) + 2.5);
        return new Vector3i(x(p), Y, z(p));
    }
    private void open(long p) {
        var page = NetworkPage.open(world, user.ref(), stand(p));
        test(page != null, "Open Linking Tool at " + p);
        user.open(page);
    }
    private void share(long p) {
        var page = SharedPage.open(world, user.ref(), stand(p));
        test(page != null, "Open Echo frequency");
        user.open(page);
    }
    private void confirm(String text) {
        var actual = user.text("Notice");
        test(actual.contains(text), "Expected " + text + " / " + actual);
    }
    private void overflow(long p) {
        stand(p);
        hold("Stowage_Drawer_Overflow");
        var ref = BlockModule.getBlockEntity(world, x(p), Y, z(p));
        var page = p == WET ? CisternPage.open(user.ref(), ref) : StorePage.open(user.ref(), ref);
        test(page != null, "Open fitting rack");
        user.open(page);
    }
    private void equip() {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        Player.setGameMode(ref, GameMode.Adventure, store);
        if (resume) {
            // Keep this test player's view inside the near chunk. Otherwise the
            // game itself requests the remote section on every player update.
            store.getComponent(ref, Player.getComponentType()).setClientViewRadius(1);
            var tracker = user.ref().getChunkTracker();
            tracker.setMinLoadedRadius(1);
            tracker.setMaxHotLoadedRadius(1);
        }
        user.keepUp(true);
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        bar.setActiveSlot((byte) 0, ref, store);
        belt = bar.getInventory();
        hold(NetworkTool.LINK);
    }

    boolean tick() {
        if (n < 0) {
            if (!near.isDone() || !resume && !far.isDone() || !user.hasJoined()) return false;
            test(near.join() && (resume || far.join()), "Loaded requested test areas");
            equip();
            n = 0;
        }
        if (resume && far != null && !far.isDone()) return false;
        if (resume) verify(); else build();
        return ++n > (resume ? 67 : 460);
    }

    private void prepare() {
        for (long p : List.of(HUB, BANK, PRIMARY, REPLACED, REMOTE)) put(p, Cabinet.CONTROLLER);
        for (long p : List.of(HIGH, LOW, EDGE, OUTSIDE, ORPHAN, NEAR)) put(p, Cabinet.DRAWER);
        for (long p : List.of(WET, OTHER)) put(p, "Stowage_Fluid_Drawer");
        for (long p : List.of(ECHO, TWIN)) put(p, StoreKind.ECHO);
        belt.setItemStackForSlot((short) 1, new ItemStack(RANGE), false);
        test(port(LOW).insert(ORE, false) == 1 && port(HIGH).insert(ORE, false) == 1
            && Cabinet.toggleLock(world, LOW, user.ref().getUuid(), ORE), "One lock and one open sample");
        test(fluid(WET).insert("Water", 970, false) == 970 && fluid(OTHER).insert("Water", 300, false) == 300,
            "Two independent water samples");
        stale = port(HUB).stockSources().getFirst();
        pipe = fluid(HUB);
    }

    private void priority() {
        test(!stale.canExtract() && !pipe.canInsert(), "Priority edit retires held views");
        var inputs = port(HUB).stockInputs(ORE);
        test(inputs.size() == 2 && inputs.getFirst().storageBase(HUB) == LOW
            && port(HUB).stockSources().getFirst().storageBase(HUB) == HIGH, "Lock outranks a high-priority ordinary match");
        test(port(HUB).insert(ORE, false) == 1 && store(LOW).count(0) == 2, "Locked routing on a committed transfer");
        test(FluidLookup.identity(fluid(HUB)) == FluidLookup.identity(fluid(WET)), "Highest-priority tank keeps its physical identity");

    }

    private void fill() {
        int capacity = store(HIGH).capacity(0);
        test(store(HIGH).locked() && store(LOW).locked() && !store(HIGH).showAmount(0) && !store(LOW).showAmount(0),
            "Lock every eligible front and hide both counts");
        var input = port(HUB).stockInputs(ORE).getFirst();
        test(input.storageBase(HUB) == HIGH && input.insertStock(ORE, capacity, false) == capacity - 1,
            "Higher priority wins between two locks, limited to physical room");
        test(fluid(WET).insert("Water", 32000, false) == 31030 && fluid(WET).amount() == 32000, "Fill the preferred tank");
    }

    private void itemOverflow() {
        int capacity = store(LOW).capacity(0);
        var inputs = port(HUB).stockInputs(ORE);
        test(inputs.size() == 2 && inputs.getFirst().storageBase(HUB) == LOW
            && inputs.getLast().storageBase(HUB) == HIGH, "A full armed lock follows real space");
        var discard = inputs.getLast();
        test(discard.insertStock(ORE, 4, true) == 0 && discard.insertStock(ORE, 4, false) == 0
            && !discard.canInsertAll(List.of(ORE)), "A caller selecting the armed port cannot skip free room");
        test(port(HUB).insert(ORE.withQuantity(5), true) == 5 && store(LOW).count(0) == 2
            && port(HUB).insert(ORE.withQuantity(5), false) == 5 && store(LOW).count(0) == 7,
            "Pay the ordinary destination first");
        test(inputs.getFirst().insertStock(ORE, capacity - 7, false) == capacity - 7
            && discard.insertStock(ORE, 4, true) == 4 && discard.insertStock(ORE, 4, false) == 4,
            "Only physical exhaustion allows confirmed overflow");
        test(port(LOW).extract(1, ORE::isStackableWith, false) != null && discard.insert(ORE, false) == 0,
            "Reopening one space retires the destructive option");
    }

    private void liquidOverflow() {
        var preferred = fluid(HUB);
        test(preferred.insert("Water", 5, true) == 0 && preferred.insert("Water", 5, false) == 0,
            "Preferred tank cannot destroy water while ordinary storage is free");
        test(FluidLookup.findAll(world, X, Y, Z, UP).getLast().insert("Water", 31700, false) == 31700
            && preferred.insert("Water", 3, true) == 3 && preferred.insert("Water", 3, false) == 3,
            "With both tanks full, the armed cell can accept overflow");
        test(fluid(OTHER).extract("Water", 1, false) == 1 && preferred.insert("Water", 1, false) == 0
            && preferred.extract("Water", 1, false) == 1 && preferred.insert("Water", 2, false) == 1,
            "A retained tank still extracts and stores only real space when another reservoir reopens");
    }

    private void build() {
        switch (n) {
            case 2 -> prepare();
            case 6 -> open(HIGH);
            case 10 -> { deny(HIGH); user.click("PriorityUp"); }
            case 14 -> {
                confirm("Cannot edit");
                close();
                test(stale.canExtract(), "Denied priority does not retire stock");
                user.click("PriorityUp");
            }
            case 18 -> { confirm("priority 1"); user.dismiss(); }
            case 22 -> open(WET);
            case 26 -> user.click("PriorityStep");
            case 30 -> user.click("PriorityUp");
            case 34 -> { confirm("priority 10"); user.dismiss(); priority(); }
            case 38 -> open(HUB);
            case 42, 50, 54, 58, 62, 66 -> user.click("Lock");
            case 46 -> { confirm("lock 3 fronts"); deny(OTHER); }
            case 52 -> {
                confirm("changed");
                test(!store(HIGH).locked() && store(LOW).locked(), "Revoked edit right cancels the group");
                close();
            }
            case 56 -> test(port(HIGH).insert(ORE, false) == 1, "Concurrent deposit during the review");
            case 60 -> {
                confirm("changed");
                test(!store(HIGH).locked() && store(HIGH).count(0) == 2 && port(HIGH).extract(1, s -> true, false) != null,
                    "Stale lock review preserves the intervening delivery");
            }
            case 70 -> { confirm("Saved 3"); user.click("Counts"); }
            case 74 -> user.click("Counts");
            case 78 -> { confirm("Saved 4"); fill(); user.dismiss(); }
            case 82 -> overflow(HIGH);
            case 86 -> user.click("Controls");
            case 90 -> user.click("Arrange");
            case 94, 118 -> user.click("UtilityFit");
            case 98, 106, 122, 130 -> user.click("UtilityRun");
            case 102, 126 -> confirm("PERMANENT LOSS");
            case 110 -> {
                itemOverflow();
                user.dismiss();
            }
            case 114 -> overflow(WET);
            case 134 -> {
                liquidOverflow();
                user.dismiss();
                hold(NetworkTool.LINK);
                log.accept("N04: live priority, mixed group review, revocation and paid item and liquid overflow");
            }
            case 138 -> share(ECHO);
            case 142 -> user.click("Create");
            case 146 -> { confirm("Primary"); user.click("Copy"); }
            case 150 -> { confirm("Code saved"); user.dismiss(); }
            case 154 -> share(TWIN);
            case 158 -> user.click("Join");
            case 162 -> { confirm("Joined"); user.dismiss(); }
            case 166 -> {
                test(port(BANK).stockSources().size() == 1 && port(BANK).insert(ORE.withQuantity(13), false) == 13,
                    "One receipt for two Echo shells");
                open(BANK);
            }
            case 170 -> user.click("Lock");
            case 174 -> { confirm("No eligible"); user.click("Samples"); }
            case 178 -> { confirm("2 stores"); user.click("Samples"); }
            case 182 -> {
                confirm("Saved 2");
                checkBank();
                user.dismiss();
            }
            case 186 -> open(PRIMARY);
            case 190 -> user.click("Select");
            case 194 -> { deny(PRIMARY); user.click("RangeUp"); }
            case 198 -> {
                test(!ItemStack.isEmpty(belt.getItemStack((short) 1)), "Denied reach does not spend the fitting");
                close();
                user.click("RangeUp");
            }
            case 202 -> {
                confirm("64 blocks");
                test(ItemStack.isEmpty(belt.getItemStack((short) 1)), "One paid fitting reaches 64");
                user.click("Connected");
            }
            case 206 -> user.dismiss();
            case 210 -> open(OUTSIDE);
            case 214, 226, 260, 313, 354 -> user.click("Add");
            case 218 -> { confirm("Outside the 64"); user.dismiss(); }
            case 222 -> open(EDGE);
            case 230 -> {
                confirm("Linked 1");
                test(port(PRIMARY).insert(ORE.withQuantity(17), false) == 17 && store(EDGE).count(0) == 17
                    && store(OUTSIDE).count(0) == 0, "Reach the marked boundary, never the next drawer");
                user.dismiss();
            }
            case 234 -> open(PRIMARY);
            case 238 -> user.click("RangeDown");
            case 242 -> { confirm("distant"); user.dismiss(); }
            case 246, 280, 340 -> open(REPLACED);
            case 250, 284, 344 -> user.click("Select");
            case 254, 288, 348 -> user.dismiss();
            case 257, 293, 352 -> open(ORPHAN);
            case 264 -> {
                confirm("Linked 1");
                test(port(REPLACED).insert(ORE.withQuantity(8), false) == 8, "Pay original link");
                oldBinding = store(ORPHAN).clone();
                stale = port(REPLACED).stockSources().getFirst();
                user.dismiss();
            }
            case 268, 326 -> {
                test(Blocks.place(world, x(REPLACED), Y, z(REPLACED), "air", UP)
                    && Blocks.place(world, x(REPLACED), Y, z(REPLACED), Cabinet.CONTROLLER, UP),
                    "Replace only the hub and keep its support");
            }
            case 274, 334 -> {
                test(!stale.canExtract() && port(REPLACED).stockSources().isEmpty(), "Replacement cannot take ownership");
                restoreBinding();
            }
            case 297 -> {
                test(!user.ref().hasPermission("stowage.network.recover", false), "No operator override");
                deny(ORPHAN);
                user.click("Recover");
            }
            case 301 -> {
                confirm("denied");
                test(user.text("Binding").contains("Linked"), "Claim protects the stale binding");
                close();
                user.click("Recover");
            }
            case 305 -> {
                confirm("Orphaned");
                test(user.text("Binding").contains("Isolated"), "Clear without implicit discovery");
            }
            case 317 -> {
                confirm("Linked 1");
                stale = port(REPLACED).stockSources().getFirst();
                oldBinding = store(ORPHAN).clone();
                user.click("Recover");
            }
            case 321 -> { confirm("live"); user.dismiss(); }
            case 358 -> {
                confirm("Linked 1");
                test(port(REPLACED).stockSources().size() == 1 && store(ORPHAN).count(0) == 8,
                    "Direct re-link requires a proven stale controller, no second payment");
                user.dismiss();
            }
            case 362 -> open(HUB);
            case 366, 370 -> user.click("Samples");
            case 374, 378 -> user.click("Locks");
            case 382, 386 -> user.click("Tiers");
            case 390, 394 -> user.click("Upgrades");
            case 398, 402 -> user.click("Fill");
            case 406 -> {
                confirm("Saved 4");
                user.dismiss();
                balances();
                log.accept("N01/N02: fitted boundary 64/65, editor-only orphan recovery and safe re-link");
            }
            case 410 -> {
                stale = port(BANK).stockSources().getFirst();
                preferred = stale.storageBase(BANK) == ECHO ? TWIN : ECHO;
                open(preferred);
            }
            case 414 -> user.click("PriorityUp");
            case 418 -> {
                test(!stale.canExtract() && port(BANK).stockSources().getFirst().storageBase(BANK) == preferred,
                    "Prioritise the second accessible shell without claiming a second balance");
                checkBank();
                user.dismiss();
            }
            case 422 -> {
                belt.setItemStackForSlot((short) 1, new ItemStack(RANGE), false);
                open(REMOTE);
            }
            case 426 -> user.click("Select");
            case 430 -> user.click("RangeUp");
            case 434 -> { confirm("64 blocks"); user.dismiss(); }
            case 438 -> open(NEAR);
            case 442 -> user.click("Add");
            case 446 -> {
                confirm("Linked 1");
                test(port(REMOTE).insert(ORE.withQuantity(9), false) == 9 && store(NEAR).count(0) == 9,
                    "Mark in the opposite direction before unloading the controller");
                user.dismiss();
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void restoreBinding() {
        // A previously unloaded child still names the former controller when it returns.
        var ref = BlockModule.getBlockEntity(world, x(ORPHAN), Y, z(ORPHAN));
        var type = (ComponentType<ChunkStore, Cabinet>) ChunkStore.REGISTRY.getData().getComponentType("StowageCabinet");
        ref.getStore().replaceComponent(ref, type, oldBinding);
    }

    private void checkBank() {
        test(store(ECHO).hidden(0) && store(TWIN).hidden(0) && port(BANK).stockSources().size() == 1
            && port(ECHO).storageKey(ECHO).equals(port(TWIN).storageKey(TWIN))
            && port(TWIN).stockSources().getFirst().extractStock(ORE, 14, true) == 13,
            "Physical display edits do not rewrite or duplicate the shared balance");
    }

    private void balances() {
        for (long p : List.of(LOW, HIGH)) {
            var drawer = store(p);
            test(drawer.locked() && !drawer.showAmount(0) && drawer.hidden(0) && !drawer.showFill(0)
                && drawer.count(0) == drawer.capacity(0) - (p == LOW ? 1 : 0), "Exact local count and saved group masks");
        }
        test(port(HUB).stockSources().getFirst().storageBase(HUB) == HIGH
            && port(HUB).stockInputs(ORE).getFirst().storageBase(HUB) == LOW, "Priority and disposal order");
        test(FluidLookup.identity(fluid(HUB)) == FluidLookup.identity(fluid(WET))
            && fluid(WET).amount() == 32000 && fluid(OTHER).amount() == 31999
            && fluid(HUB).insert("Water", 3, true) == 0, "Intact preferred tank and ordinary headroom");
        checkBank();
        test(port(PRIMARY).stockSources().size() == 1 && store(EDGE).count(0) == 17 && store(OUTSIDE).count(0) == 0,
            "No expansion across the configured boundary");
        test(port(REPLACED).stockSources().size() == 1 && store(ORPHAN).count(0) == 8, "Stable recovered link");
    }

    private void verify() {
        // Let ordinary player streaming settle before measuring requests.
        switch (n - 12) {
            case 0 -> {
                // The returning actor can preload surrounding columns before the first tick.
                // Detach only this disposable, already saved and unpinned test section.
                var ref = Blocks.sectionRef(world, x(EDGE), Y, Z);
                if (ref != null) {
                    test(!ref.getStore().getComponent(ref, ChunkSection.getComponentType()).shouldKeepLoaded(),
                        "Only unload a saved unpinned section");
                    world.getChunkStore().removeSection(ref, RemoveReason.UNLOAD);
                }
            }
            case 2 -> {
                test(Blocks.sectionRef(world, x(EDGE), Y, Z) == null && port(PRIMARY).stockSources().isEmpty(),
                    "No active attachment to an unloaded child");
                open(NEAR);
            }
            case 6 -> user.click("Recover");
            case 10 -> {
                confirm("unloaded");
                test(user.text("Binding").contains("Linked") && store(NEAR).count(0) == 9, "Retain unknown parent");
                user.dismiss();
            }
            case 14 -> open(PRIMARY);
            case 18 -> user.click("Prune");
            case 22 -> {
                confirm("Retired 0");
                test(Blocks.sectionRef(world, x(EDGE), Y, Z) == null, "Neither recovery action requests a load");
                far = PeerWorld.prepare(world, x(EDGE), Y, Z, () -> true);
                user.dismiss();
            }
            case 26 -> {
                test(far.join() && port(REMOTE).stockSources().size() == 1 && store(NEAR).count(0) == 9,
                    "Loaded reciprocal attachment resumes with exact balance");
                balances();
                open(PRIMARY);
            }
            case 30 -> {
                test(user.text("ConnectedText").contains("Discover connected") && user.text("Detail").contains("drawers 64"),
                    "Saved adjacent-only setting survives the new default");
                user.dismiss();
            }
            case 34 -> open(HUB);
            case 38, 42 -> user.click("Lock");
            case 46 -> {
                confirm("Saved 4");
                test(!store(LOW).locked() && !store(HIGH).locked() && port(HIGH).insert(ORE, true) == 0
                    && fluid(WET).insert("Water", 1, true) == 0, "Group unlock disarms both kinds of overflow");
                user.dismiss();
            }
            case 50 -> log.accept("N01/N04: unloaded ends retained, paid fittings, priorities, masks, Echo and orphan edits restored");
        }
    }
}
