package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.ConvertChest;
import com.hytaleinfinite.stowage.OpenRefit;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.Packed;
import com.hytaleinfinite.stowage.RefitPage;
import com.hytaleinfinite.stowage.StoreKind;
import com.hytaleinfinite.stowage.StorePage;
import com.hytaleinfinite.stowage.TrunkPage;
import com.hytaleinfinite.stowage.UseFitting;
import java.util.ArrayList;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** Pay a real tape, fitting and kit. Verify the replacement under automation, after lifting and on reload. */
final class PortableStoreTests {
    private static final long BAY = pack(2054,151,2054), CASE = offset(BAY,3,0,0), BAG = offset(BAY,6,0,0);
    private static final long DRAWER = offset(BAY,9,0,0), TANK = offset(BAY,12,0,0);
    private static final String TRUNK = "Stowage_Field_Travel_Trunk", SCALE = "Stowage_Stack_8";
    private static final String ANVIL = "Stowage_Portable_Anvil";
    private static final ItemStack ORE = new ItemStack("Rock_Stone",37).withMetadata("Site", Codec.STRING,"North");
    private final World world;
    private final BiConsumer<Boolean,String> check;
    private final PretendPlayer who = new PretendPlayer(956);
    private ItemContainer bar, pockets;
    private UUID original;
    private ItemPort stale;
    private int start = -1, pocket;
    private boolean complete, denied;
    private MachinePermissions.Registration veto;
    private Runnable remove;

    PortableStoreTests(World world, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.check = check;
    }

    private void test(boolean passed, String text) {
        check.accept(passed,"Refit " + text + (passed ? "" : " / " + who.text("Notice")));
    }

    private static Interaction action(Item item, InteractionType key) {
        var id = item.getInteractions() == null ? null : item.getInteractions().get(key);
        var root = id == null ? null : RootInteraction.getAssetMap().getAsset(id);
        return root == null || root.getInteractionIds().length != 1 || !root.toPacket().requireNewClick
            ? null : Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]);
    }

    private void bindings() {
        int count = 0, kits = 0, bills = 0;
        for (var e : Item.getAssetMap().getAssetMap().entrySet()) {
            if (!e.getKey().startsWith("Stowage_") || !(action(e.getValue(),InteractionType.Primary) instanceof OpenRefit)) continue;
            boolean kit = StoreKind.grade(e.getKey()) > 0;
            var other = action(e.getValue(),InteractionType.Secondary);
            test(kit ? other instanceof ConvertChest : other instanceof UseFitting,"Generated paired controls " + e.getKey());
            if (kit) kits++;
            count++;
        }
        test(kits == 5 && count == 69,"Five higher kits and 64 distinct fittings");
        for (var bill : MachineRecipes.automatic(BenchType.Crafting)) {
            var output = bill.getPrimaryOutput();
            if (output == null || output.getItemId() == null || !output.getItemId().startsWith("Stowage_")) continue;
            for (var cost : bill.getInput()) {
                var id = cost.getItemId();
                if (id != null && id.startsWith("Stowage_"))
                    test(StoreKind.of(id) == null && !id.endsWith("_Pack")
                        || id.equals(Cabinet.DRAWER) && output.getItemId().equals(StoreKind.ECHO),
                        "Only the original plain drawer bill names a store " + id);
            }
            bills++;
        }
        test(bills == 172,"Keep the 172 Workbench bills");
    }

    private FluidPort tank() { return FluidLookup.find(world,x(TANK),y(TANK),z(TANK),EAST); }
    private Cabinet at(long p) { return Cabinet.at(world,p); }
    private Vector3i pos(long p) { return new Vector3i(x(p),y(p),z(p)); }
    private ItemPort port(long p) { return ItemLookup.find(world,x(p),y(p),z(p),EAST); }
    private ItemStack slot(int n) { return bar.getItemStack((short)n); }
    private void give(int n, ItemStack stack) { bar.setItemStackForSlot((short)n,stack,false); }
    private void hold(String id) { give(0,new ItemStack(id)); }
    private boolean fit(long p) { return UseFitting.install(world,who.ref(),pos(p),slot(0)); }
    private void near(long p) { who.stand(x(p)+.5,y(p),z(p)+2.5); }
    private void place(long p) {
        near(p);
        test(PretendPlayer.placeHeld(who.ref().getReference(),pos(p),RotationTuple.NONE)
            && ItemStack.isEmpty(slot(0)),"Consume exactly one placed shell");
    }

    private ItemStack lift(long p) {
        var drops = new ArrayList<ItemStack>();
        test(ScatterOnBreak.collect(world,p,() -> Blocks.place(world,x(p),y(p),z(p),"air",UP),drops::add)
            && drops.size() == 1,"Break returns one paid item");
        return drops.getFirst();
    }

    private void deny(long p, MachinePermissions.Kind kind, boolean late) {
        denied = !late;
        if (late) {
            var hook = bar.registerChangeEvent(e -> denied = true);
            remove = hook::unregister;
        }
        veto = MachinePermissions.register(c -> denied && c.world() == world && x(p) == c.x() && y(p) == c.y()
            && z(p) == c.z() && c.kind() == kind ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
    }

    private void refund(String id) {
        if (remove != null) { remove.run(); remove = null; }
        veto.close();
        test(denied,"Claim changed inside payment");
        var items = new ArrayList<>(Containers.stacks(bar));
        items.addAll(Containers.stacks(pockets));
        test(items.stream().filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum() == 1,
            "Restore exactly one " + id);
        for (short i=0; i<pockets.getCapacity(); i++) {
            var item = pockets.getItemStack(i);
            if (!ItemStack.isEmpty(item) && id.equals(item.getItemId())) {
                test(Containers.move(pockets,i,bar,(short)0,1) == 1,"Retrieve refund");
            }
        }
    }

    private void picker() {
        var page = RefitPage.carried(world,who.ref());
        test(page != null,"Open carried selection");
        who.open(page);
    }

    private void placed() {
        var page = RefitPage.placed(world,who.ref(),pos(BAY));
        test(page != null,"Open placed selection");
        who.open(page);
    }

    private void start() {
        bindings();
        var ref = who.ref().getReference();
        Player.setGameMode(ref,GameMode.Adventure,ref.getStore());
        var hot = ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,ref.getStore());
        bar = hot.getInventory();
        pockets = ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        bar.clear();
        pockets.clear();
        who.keepUp(true);
        for (long p : new long[]{BAY,CASE,BAG,DRAWER,TANK})
            test(Blocks.place(world,x(p),y(p)-1,z(p),"Rock_Stone",UP),"Support paid shell");
        near(BAY);
        test(Blocks.place(world,x(BAY),y(BAY),z(BAY),"Stowage_Field_Barrel",UP),"Place barrel");
        original = at(BAY).id();
        stale = port(BAY);
        hold(SCALE);
        deny(BAY,MachinePermissions.Kind.USE,false);
        test(!fit(BAY) && !ItemStack.isEmpty(slot(0)),"Initial refusal keeps fitting");
        refund(SCALE);
        deny(BAY,MachinePermissions.Kind.USE,true);
        test(!fit(BAY),"Revoke on fitting payment");
        refund(SCALE);
        test(fit(BAY) && ItemStack.isEmpty(slot(0)),"Install paid world fitting");
        for (int i = 0; i < 4; i++) test(stale.insert(ORE,false) == 37,"Fill through sided port");
        test(at(BAY).units(0) == 148,"Paid multiplier is active");
        hold(Packed.TAPE);
        who.open(StorePage.open(who.ref(),BlockModule.getBlockEntity(world,x(BAY),y(BAY),z(BAY))));
    }

    private void barrel(Cabinet tray, String tier) {
        test(tray != null && tray.spec().tier().equals(tier) && tray.units(0) == 148 && tray.count(0) == 148
            && tray.name().equals("Northern post") && tray.style() == 2 && ORE.isStackableWith(tray.contents().getFirst()),
            "Retain barrel style, name and exact paid stock at " + tier);
    }

    private void nativeBill() {
        near(DRAWER);
        test(Blocks.place(world,x(DRAWER),y(DRAWER),z(DRAWER),Cabinet.DRAWER,UP)
            && port(DRAWER).insert(ORE,false) == 37 && Cabinet.toggleLock(world,DRAWER,who.ref().getUuid(),ORE),
            "A real locked and loaded drawer");
        var shell = lift(DRAWER);
        var echo = MachineRecipes.automatic(BenchType.Crafting).stream()
            .filter(r -> r.getPrimaryOutput() != null && StoreKind.ECHO.equals(r.getPrimaryOutput().getItemId()))
            .findFirst().orElseThrow();
        var costs = CraftingManager.getInputMaterials(echo);
        var bench = new SimpleItemContainer((short)8);
        bench.setItemStackForSlot((short)0,shell,false);
        for (var part : costs) {
            if (Cabinet.DRAWER.equals(part.getItemId())) {
                test(CraftingManager.matches(part,shell),"Recipe lookup alone cannot protect cargo");
            } else bench.addItemStack(part.toItemStack());
        }
        test(!bench.removeMaterials(costs,true,true,true).succeeded() && bench.getItemStack((short)0) == shell,
            "Native payment does not take a loaded drawer");
        bench.addItemStack(new ItemStack(Cabinet.DRAWER));
        test(bench.removeMaterials(costs,true,true,true).succeeded() && Containers.stacks(bench).size() == 1
            && shell.equals(bench.getItemStack((short)0)),"Native payment takes only the plain drawer and bars");
        test(bench.removeItemStack(shell).succeeded(),"Remove the unspent shell");
        test(Containers.move(bar,(short)0,bar,(short)4,1) == 1,"Keep refused kit");
        give(0,shell);
        place(DRAWER);
    }

    void play(int tick) {
        if (tick == 0) who.join();
        if (complete) return;
        if (tick == 419) throw new AssertionError("Portable refit timed out");
        if (start < 0) {
            if (!who.hasJoined()) return;
            start = tick + 12;
        }
        switch (tick - start) {
            case 0 -> start();
            case 5 -> who.click("Controls");
            case 10 -> who.type("Draft","Northern post");
            case 15 -> who.click("Rename");
            case 20 -> who.click("Timber");
            case 25 -> {
                barrel(at(BAY),"Field");
                who.click("PackStore");
            }
            case 30 -> {
                test(at(BAY) == null && !stale.canInsert() && ItemStack.isEmpty(slot(0)),"One tape paid, port retired");
                pocket = -1;
                for (short i=0; i<pockets.getCapacity(); i++) if (Packed.read(pockets.getItemStack(i)) != null) {
                    test(pocket < 0,"One packed receipt");
                    pocket = i;
                }
                test(pocket >= 0,"Find barrel in pockets");
                barrel(Packed.read(pockets.getItemStack((short)pocket)),"Field");
                give(0,new ItemStack(StoreKind.kit("Gold"),2));
                picker();
            }
            case 35, 45 -> who.click("Pockets",pocket,false);
            case 40 -> {
                test(who.text("RefitSize").contains("27 to 81") && slot(0).getQuantity() == 2,"Unpaid skipped tier preview");
                who.click("RefitClear");
            }
            case 50 -> {
                who.click("RefitApply");
                who.click("RefitApply");
            }
            case 55 -> {
                barrel(Packed.read(pockets.getItemStack((short)pocket)),"Gold");
                test(slot(0).getQuantity() == 1 && !stale.canInsert(),"Double confirmation buys once");
                who.dismiss();
                test(Containers.move(bar,(short)0,bar,(short)8,1) == 1
                    && Containers.move(pockets,(short)pocket,bar,(short)0,1) == 1,"Bring upgraded receipt to hand");
                place(BAY);
            }
            case 60 -> {
                barrel(at(BAY),"Gold");
                test(!original.equals(at(BAY).id()) && !stale.canInsert(),"New placement owns an independent identity");
                hold(StoreKind.kit("Cobalt"));
                placed();
            }
            case 65 -> {
                deny(BAY,MachinePermissions.Kind.BREAK,true);
                who.click("RefitApply");
            }
            case 70 -> {
                refund(StoreKind.kit("Cobalt"));
                barrel(at(BAY),"Gold");
                who.dismiss();
            }
            case 75 -> placed();
            case 80 -> who.click("RefitApply");
            case 85 -> {
                barrel(at(BAY),"Cobalt");
                test(ItemStack.isEmpty(slot(0)),"World preview debited one kit");
                who.dismiss();
                hold(TRUNK);
                give(1,new ItemStack(TRUNK));
                give(2,ORE);
            }
            case 88 -> who.open(TrunkPage.open(world,who.ref()));
            case 90 -> {
                test(who.hasPage(),"Trunk page active");
                who.click("Belt",1,false);
            }
            case 95 -> {
                test(Packed.read(slot(0)).count(0) == 0 && Packed.read(slot(1)).count(0) == 0,"Cannot nest trunks");
                who.click("Belt",1,true);
            }
            case 100 -> who.click("Belt",2,true);
            case 105 -> {
                test(Packed.read(slot(0)).count(0) == 0 && Packed.read(slot(1)).count(0) == 1
                    && slot(2).getQuantity() == 36,"One item stashed in selected trunk");
                who.click("TrunkHome");
            }
            case 110 -> {
                test(who.text("Modules").equals("Held trunk"),"Return to held trunk");
                who.dismiss();
                test(Containers.move(bar,(short)0,bar,(short)7,1) == 1,"Keep held trunk separate");
                hold(Pack.FIELD);
            }
            case 113 -> who.open(StorePage.carried(world,who.ref()));
            case 115 -> who.click("BrowsePacks");
            case 120 -> who.click("Belt",2,false);
            case 125 -> who.click("Belt",1,false);
            case 130 -> {
                test(Packed.read(slot(1)).count(0) == 37 && ItemStack.isEmpty(slot(2))
                    && Pack.read(slot(0)).units(0) == 0,"All packs stashes one stack into a trunk");
                who.dismiss();
                test(Containers.move(bar,(short)0,bar,(short)6,1) == 1,"Keep pack in distinct slot");
                hold(SCALE);
            }
            case 133 -> picker();
            case 135, 150 -> who.click("Belt",1,false);
            case 140, 155 -> who.click("RefitApply");
            case 145 -> {
                test(ItemStack.isEmpty(slot(0)) && Packed.read(slot(1)).count(0) == 37,"Fit loaded trunk");
                who.dismiss();
                hold(Pack.KIT);
            }
            case 148 -> picker();
            case 160 -> {
                test(ItemStack.isEmpty(slot(0)) && Packed.read(slot(1)).slots() == 54,"Upgrade without unpacking");
                who.dismiss();
                test(Containers.move(bar,(short)1,bar,(short)0,1) == 1,"Move upgraded trunk to hand");
                place(CASE);
            }
            case 165 -> {
                test(port(CASE).insert(ORE,false) == 37 && at(CASE).units(0) == 74,"Paid multiplier survives placement");
                stale = port(CASE);
                var shell = lift(CASE);
                test(!stale.canInsert() && Packed.read(shell).count(0) == 74,"One lifted trunk and no live view");
                give(0,shell);
                place(CASE);
            }
            case 170 -> {
                test(!stale.canInsert() && at(CASE).units(0) == 74,"Replaced trunk leaves stale handles inert");
                test(Containers.move(bar,(short)6,bar,(short)0,1) == 1,"Bring pack to hand");
                place(BAG);
            }
            case 175 -> {
                hold(ANVIL);
                deny(BAG,MachinePermissions.Kind.USE,true);
                test(!fit(BAG),"Placed pack refuses late claim change");
                refund(ANVIL);
                test(fit(BAG) && ItemStack.isEmpty(slot(0)),"Paid anvil goes into placed pack");
            }
            case 180 -> {
                var shell = lift(BAG);
                test(Pack.read(shell).fitted(ANVIL),"Paid anvil travels");
                give(0,shell);
                place(BAG);
            }
            case 185 -> {
                hold(Pack.KIT);
                give(1,new ItemStack(Cabinet.CHEST));
                picker();
            }
            case 190 -> who.click("Belt",1,false);
            case 195 -> {
                give(1,new ItemStack("Stowage_Field_Barrel"));
                who.click("RefitApply");
            }
            case 200 -> {
                test(Pack.KIT.equals(slot(0).getItemId()) && "Stowage_Field_Barrel".equals(slot(1).getItemId()),
                    "A changed selection cannot spend the kit");
                who.dismiss();
                near(BAG);
                test(RefitPage.placed(world,who.ref(),pos(BAY)) == null,"Out of range");
            }
            case 205 -> nativeBill();
            case 210 -> {
                test(at(DRAWER).locked() && at(DRAWER).count(0) == 37,"Native bill leaves locked contents placeable");
                near(TANK);
                test(Blocks.place(world,x(TANK),y(TANK),z(TANK),"Stowage_Field_Cistern",UP),"Place a cistern");
                hold(SCALE);
            }
            case 215 -> {
                var fluid = tank();
                test(fluid.capacity() == 8000 && fluid.insert("Water",117,false) == 117,"Pay a partial bucket");
                deny(TANK,MachinePermissions.Kind.BREAK,true);
                test(!fit(TANK),"Cistern rejects a late claim change");
                refund(SCALE);
                test(tank().amount() == 117 && tank().capacity() == 8000,"Keep previous tank unchanged");
                var move = bar.registerChangeEvent(e -> near(BAY));
                try {
                    test(!fit(TANK),"A listener moves the player away on debit");
                } finally { move.unregister(); }
                test(tank().amount() == 117 && tank().capacity() == 8000,"Distant fitting refused");
                for (short i=0; i<pockets.getCapacity(); i++) {
                    var stack = pockets.getItemStack(i);
                    if (!ItemStack.isEmpty(stack) && SCALE.equals(stack.getItemId()))
                        test(Containers.move(pockets,i,bar,(short)0,1) == 1,"Retrieve distance refund");
                }
                near(TANK);
                test(fit(TANK) && ItemStack.isEmpty(slot(0)) && tank().capacity() == 64000 && tank().amount() == 117
                    && fluid.capacity() == 0,"Increase capacity once and retire the old fluid view");
                hold(StoreKind.kit("Adamantite"));
                picker();
            }
            case 220 -> who.click("Belt",1,false);
            case 225 -> {
                // Replace the target during payment without destroying either item.
                denied = false;
                var hook = bar.registerChangeEvent(e -> {
                    if (!denied && ItemStack.isEmpty(slot(0))) {
                        denied = true;
                        Containers.move(bar,(short)1,bar,(short)5,1);
                    }
                });
                remove = hook::unregister;
                who.click("RefitApply");
            }
            case 230 -> {
                remove.run();
                var all = new ArrayList<>(Containers.stacks(bar));
                all.addAll(Containers.stacks(pockets));
                test(denied && ItemStack.isEmpty(slot(1)) && "Stowage_Field_Barrel".equals(slot(5).getItemId())
                    && all.stream().filter(s -> StoreKind.kit("Adamantite").equals(s.getItemId()))
                        .mapToInt(ItemStack::getQuantity).sum() == 1,"Replacement inside debit returns one kit and no upgrade");
                who.dismiss();
            }
            case 235 -> {
                who.disconnect();
                complete = true;
            }
        }
    }

    void verify() {
        barrel(at(BAY),"Cobalt");
        test(at(CASE) != null && at(CASE).slots() == 54 && at(CASE).units(0) == 74 && at(CASE).count(0) == 74
            && port(CASE).insert(ORE,false) == 37 && at(CASE).units(0) == 111,"Loaded trunk still accepts the exact variant");
        test(tank().capacity() == 64000 && tank().amount() == 117 && "Water".equals(tank().fluid()),
            "Restore paid cistern with its original water");
        test(at(DRAWER) != null && at(DRAWER).locked() && at(DRAWER).count(0) == 37
            && port(DRAWER).extractStock(ORE,37,true) == 37,"Locked drawer payment survives restart");
        var shell = lift(BAG);
        test(Pack.read(shell) != null && Pack.read(shell).fitted(ANVIL),"Placed pack resumes with one fitting");
    }
}
