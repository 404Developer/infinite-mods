package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.Set;
import java.util.function.BiConsumer;

/** No real player is granted anything. This trial only runs in the disposable test server. */
final class StowageSupplyTests {
    private static final int X=2070,Y=227,Z=2064;
    private static final String CREATIVE="Stowage_Creative_Supply", SURVIVAL="Stowage_Infinite_Supply";
    private static final String GRANT="stowage.supply.survival";
    private static final String COPPER="Ore_Copper";
    private final World world;
    private final PretendPlayer user, other;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer belt, pockets;
    private MachinePermissions.Registration veto;

    StowageSupplyTests(World world, PretendPlayer user, PretendPlayer other, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.user = user;
        this.other = other;
        this.check = check;
    }

    private void test(boolean ok, String detail) { check.accept(ok,detail + " / " + user.text("Notice")); }
    private ItemPort port(int offset) { return ItemLookup.find(world,X+offset,Y,Z,Direction.NORTH); }
    private long stock(int offset) {
        long[] total = {0};
        for (var source : port(offset).stockSources()) source.visitStock((s,n) -> total[0] += n);
        return total[0];
    }

    private void grant(String permission, boolean enabled) {
        var id = user.ref().getUuid();
        test(id.equals(new java.util.UUID(0,44)), "Only change the workshop test player's permission");
        var permissions = PermissionsModule.get();
        if (enabled) permissions.addUserPermission(id,Set.of(permission));
        else permissions.removeUserPermission(id,Set.of(permission));
        test(user.ref().hasPermission(permission,false)==enabled,"Permission changed " + permission + " / " + enabled);
    }
    private void groupGrant(boolean enabled) {
        var id = user.ref().getUuid();
        test(id.equals(new java.util.UUID(0,44)), "Only provision a disposable workshop account");
        var permissions = PermissionsModule.get();
        String group = "StowageWorkshopTesters";
        if (enabled) {
            permissions.addGroupPermission(group,Set.of(GRANT));
            permissions.addUserToGroup(id,group);
        } else {
            permissions.removeUserFromGroup(id,group);
            permissions.removeGroupPermission(group,Set.of(GRANT));
        }
        test(user.ref().hasPermission(GRANT,false)==enabled && !other.ref().hasPermission(GRANT,false),
            "Server group grants remain personal and revocable");
    }

    private void mode(GameMode mode) {
        var ref = user.ref().getReference();
        Player.setGameMode(ref,mode,ref.getStore());
    }
    private static int count(ItemContainer items) {
        return Containers.stacks(items).stream().filter(s -> COPPER.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }
    private int carried() { return count(belt)+count(pockets); }
    private Pack bag() { return Pack.read(belt.getItemStack((short)0)); }
    private void open(PretendPlayer who) {
        who.open(StorePage.open(who.ref(),BlockModule.getBlockEntity(world,X,Y,Z)));
    }

    private void start() {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        var hot = store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,store);
        belt = hot.getInventory();
        pockets = store.getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        belt.clear();
        pockets.clear();
        user.keepUp(true);
        other.keepUp(true);
        mode(GameMode.Adventure);
        belt.setItemStackForSlot((short)1,new ItemStack(SURVIVAL),false);
        test(Blocks.place(world,X,Y-1,Z,"Rock_Stone",Direction.UP)
            && Blocks.place(world,X,Y-1,Z+2,"Rock_Stone",Direction.UP)
            && Blocks.place(world,X-1,Y-1,Z,"Rock_Stone",Direction.UP)
            && Blocks.place(world,X,Y,Z,"Stowage_Iron_Barrel",Direction.UP)
            && Blocks.place(world,X-1,Y,Z,Cabinet.CONTROLLER,Direction.UP), "Supply test barrel and controller");
        user.stand(X+.5,Y,Z+2.5);
        other.stand(X+.5,Y,Z+2.5);
        test(!user.ref().hasPermission(GRANT,false) && !other.ref().hasPermission(GRANT,false),
            "Adventure starts without an infinite supply grant");
    }

    void play(int step) {
        switch (step) {
            case 0 -> start();
            case 7 -> {
                test(port(0).insert(new ItemStack(COPPER,2),false)==2,"Insert two paid copper");
                open(user);
            }
            case 12 -> user.click("Rig");
            case 17 -> user.click("Belt",1,false);
            case 22 -> {
                test(!ItemStack.isEmpty(belt.getItemStack((short)1)) && stock(-1)==2, "No unauthorised installation");
                grant(GRANT,true);
                user.click("Belt",1,false);
            }
            case 27 -> {
                test(ItemStack.isEmpty(belt.getItemStack((short)1)), "Grant allows server-issued fitting");
                user.click("Cargo",0,false);
            }
            case 32 -> {
                test(stock(0)==1 && stock(-1)==1, "The fitting sequesters one real item");
                user.click("SupplyOne");
            }
            case 37 -> {
                test(carried()==1 && stock(0)==1,"Grant allows one user-directed copy");
                grant(GRANT,false);
                user.click("SupplyStack");
            }
            case 42 -> {
                test(carried()==1 && stock(0)==1,"Revoking access blocks even a stale open page");
                user.click("SupplyReturn");
            }
            case 47 -> {
                test(stock(0)==1,"Revoked grant blocks a return");
                open(other);
            }
            case 52 -> other.click("Rig");
            case 57 -> other.click("SupplyOne");
            case 62 -> {
                test(other.text("Notice").contains("permissions") && stock(-1)==1,"Second viewer cannot inherit a grant");
                other.dismiss();
                groupGrant(true);
                user.click("SupplyStack");
            }
            case 65 -> {
                test(carried()==26 && stock(0)==1,"Grant from a group returns one native stack of 25");
                groupGrant(false);
                user.click("SupplyOne");
            }
            case 68 -> {
                test(carried()==26 && stock(0)==1,"Removed group membership blocks the open page");
                grant(GRANT,true);
                user.click("SupplyReturn");
            }
            case 72 -> {
                test(stock(0)==2 && carried()==26,"Return only the one paid seed");
                user.click("SupplyReturn");
            }
            case 77 -> {
                test(stock(-1)==2,"Repeated return cannot copy a seed");
                user.click("Cargo",0,false);
            }
            case 82 -> {
                test(stock(-1)==1,"Reseed the store");
                var got = port(-1).extract(25,s -> true,false);
                test(!ItemStack.isEmpty(got) && got.getQuantity()==1 && stock(0)==0 && stock(-1)==0
                    && port(0).extract(25,s -> true,true)==null && port(-1).extract(25,s -> true,false)==null,
                    "Controller and machine paths stop at the paid balance");
                veto = MachinePermissions.register(contact -> contact.x()==X && contact.z()==Z
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                user.click("SupplyStack");
            }
            case 87 -> {
                test(carried()==26,"Claim denial wins over the supply grant");
                veto.close();
                grant(GRANT,false);
                if (user.hasPage()) user.dismiss();
            }
            case 93 -> {
                belt.clear();
                pockets.clear();
                mode(GameMode.Creative);
            }
            case 99 -> {
                var shell = new ItemStack(Pack.IRON);
                var bag = Pack.read(shell);
                bag.items().setItemStackForSlot((short)0,new ItemStack(COPPER),false);
                bag.items().setItemStackForSlot((short)1,new ItemStack(COPPER),false);
                test(bag.protect(0),"Protect a pack sample");
                belt.setItemStackForSlot((short)0,bag.write(shell),false);
                belt.setItemStackForSlot((short)1,new ItemStack(CREATIVE),false);
                user.open(StorePage.carried(world,user.ref()));
            }
            case 104 -> user.click("Rig");
            case 109,119 -> user.click("Belt",1,false);
            case 114 -> {
                test(!ItemStack.isEmpty(belt.getItemStack((short)1)) && !bag().fitted(CREATIVE), "Creative mode alone cannot install");
                grant(PermissionsModule.ROOT,true);
            }
            case 124 -> {
                test(bag().fitted(CREATIVE) && !bag().fitted(SURVIVAL), "Creative operator fits exactly the Creative variant");
                user.click("Cargo",0,false);
            }
            case 129 -> {
                test(count(bag().items())==2, "A protected stack cannot become a seed");
                user.click("Cargo",1,false);
            }
            case 134 -> {
                test(count(bag().items())==1 && bag().protectedSlot(0), "Pay one unprotected pack item");
                user.click("SupplyStack");
            }
            case 139 -> {
                test(carried()==25 && count(bag().items())==1, "A creative operator draws one native stack");
                grant(PermissionsModule.ROOT,false);
                user.click("SupplyOne");
            }
            case 144 -> {
                test(carried()==25 && count(bag().items())==1, "Revoked operator cannot mint a copy");
                user.dismiss();
            }
            case 150 -> mode(GameMode.Adventure);
            case 156 -> {
                grant(GRANT,true);
                user.open(StorePage.carried(world,user.ref()));
            }
            case 161 -> user.click("Rig");
            case 166 -> user.click("SupplyStack");
            case 171 -> {
                test(carried()==25 && bag().fitted(CREATIVE), "A survival grant does not authorise a creative fitting");
                grant(GRANT,false);
                user.dismiss();
            }
        }
    }

    void verify() {
        check.accept(!PermissionsModule.get().hasPermission(new java.util.UUID(0,44),GRANT,false),
            "Restart does not resurrect a direct or group survival grant");
        check.accept(stock(0)==0 && stock(-1)==0 && port(0).extract(25,s -> true,true)==null,
            "Reload never publishes a stored supply seed as machine stock");
    }
}
