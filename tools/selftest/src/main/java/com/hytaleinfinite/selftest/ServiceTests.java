package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.ExperienceProvider;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import static com.hytaleinfinite.api.world.BlockPos.pack;

/** Live pages, real rules and player persistence for player-directed utility fittings. */
final class ServiceTests {
    private static final int X = 2056, Y = 232, Z = 2056;
    private static final String SWORD = "Weapon_Sword_Copper", IRON = "Weapon_Sword_Iron",
        FOOD = "Food_Bread", PIE = "Food_Pie_Apple", FLASK = "Potion_Health_Lesser",
        EMPTY = "Potion_Empty_Small", POISON = "Plant_Crop_Mushroom_Glowing_Red",
        HARM = "stowage.services.harmful", PUMP = "Stowage_Experience_Pump",
        VESSEL = "Rootstock_Experience_Capsule", FULL = "Rootstock_Full_Experience_Capsule";
    private final World world;
    private final PretendPlayer a, b;
    private final boolean family;
    private final boolean interop = System.getProperty("infinite.test", "").startsWith("stowageInterop");
    private final BiConsumer<Boolean,String> check;
    private ExperienceProvider provider;
    private MachinePermissions.Registration deny;
    private ItemContainer bar, other;
    private ItemStack original;
    private double fixed, maximum;
    private int step;

    ServiceTests(World world, PretendPlayer a, PretendPlayer b, boolean family, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.a = a;
        this.b = b;
        this.family = family;
        this.check = check;
        PeerWorld.prepare(world, X, Y, Z, () -> true);
    }

    private void test(boolean ok, String message) {
        check.accept(ok, "Services " + step + " / " + message + " / " + a.text("Notice") + " / " + a.text("ServiceDetails"));
    }

    private void notice(String text) { test(a.text("Notice").contains(text), "Expected " + text); }

    private static Ref<EntityStore> ref(PretendPlayer player) { return player.ref().getReference(); }
    private static EntityStatMap stats(PretendPlayer user) {
        return ref(user).getStore().getComponent(ref(user), EntityStatMap.getComponentType());
    }
    private static EffectControllerComponent effects(PretendPlayer user) {
        return ref(user).getStore().getComponent(ref(user), EffectControllerComponent.getComponentType());
    }
    private static boolean active(PretendPlayer user, String effect) {
        return effects(user).hasEffect(EntityEffect.getAssetMap().getAsset(effect));
    }

    private static void health(PretendPlayer user, float fraction) {
        var map = stats(user);
        int id = DefaultEntityStatTypes.getHealth();
        map.setStatValue(id, map.get(id).getMax() * fraction);
    }

    private static ItemContainer prepare(PretendPlayer player) {
        if (player.hasPage()) player.dismiss();
        player.keepUp(true);
        var ref = ref(player);
        var store = ref.getStore();
        Player.setGameMode(ref, GameMode.Adventure, store);
        var hot = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0, ref, store);
        hot.getInventory().clear();
        store.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory().clear();
        store.getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory().clear();
        return hot.getInventory();
    }

    private static void set(ItemContainer stock, int slot, ItemStack item) {
        if (!stock.setItemStackForSlot((short) slot, item, false).succeeded()) throw new AssertionError("Cannot prepare slot " + slot);
    }

    private static ItemStack get(ItemContainer stock, int slot) { return stock.getItemStack((short) slot); }
    private ItemStack item(int slot) { return get(Pack.read(get(bar,0)).items(), slot); }
    private static int count(ItemContainer held, String id) {
        var bag = Pack.read(get(held,0));
        int total = 0;
        for (short i = 0; i < bag.items().getCapacity(); i++) {
            var item = get(bag.items(),i);
            if (!ItemStack.isEmpty(item) && item.getItemId().equals(id)) total += bag.units(i);
        }
        return total;
    }

    private void open(PretendPlayer user) {
        var page = StorePage.carried(world,user.ref());
        test(page != null, "Open utility pack");
        user.open(page);
    }

    private void chest(int x) {
        var page = StorePage.open(a.ref(), BlockModule.getBlockEntity(world, x, Y, Z));
        test(page != null, "Open station at " + x);
        a.open(page);
    }

    private void supply(int x, ItemStack item) {
        var port = ItemLookup.find(world,x,Y,Z,Direction.SOUTH);
        test(port != null && port.insert(item, false) == item.getQuantity(), "Stock through the real sided port");
    }

    private int stock(int x, String key) {
        return Cabinet.at(world,pack(x,Y,Z)).contents().stream().filter(s -> key.equals(s.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private void setup() {
        bar = prepare(a);
        other = prepare(b);
        for (int x = X-2; x <= X+5; x++) for (int z = Z-1; z <= Z+4; z++)
            if (!Blocks.place(world,x,Y-1,z,"Rock_Stone",Direction.UP)) throw new AssertionError("Service supports");
        for (int x : new int[]{X,X+2}) test(Blocks.place(world,x,Y,Z,"Stowage_Iron_Barrel",Direction.UP), "Barrel");
        a.stand(X+.5, Y, Z+2.5);
        b.stand(X+2.5, Y, Z+2.5);
        var shell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack("Stowage_Portable_Anvil")) && bag.fit(new ItemStack("Stowage_Portable_Smithy")), "Trade pair");
        var sword = new ItemStack(SWORD);
        fixed = Math.floor(sword.getMaxDurability() - .1 * (sword.getMaxDurability() - 5));
        set(bag.items(), 0, sword.withDurability(sword.getMaxDurability() * .5));
        set(bag.items(), 1, new ItemStack(SWORD).withDurability(7));
        set(bag.items(), 8, new ItemStack("Tool_Repair_Kit_Iron"));
        set(bag.items(), 2, new ItemStack("Ingredient_Fibre", 3));
        set(bag.items(), 3, new ItemStack(SWORD).withDurability(1));
        set(bag.items(), 4, new ItemStack(SWORD).withDurability(5));
        set(bag.items(), 5, new ItemStack("Ingredient_Bar_Iron", 8));
        set(bag.items(), 6, new ItemStack("Ingredient_Leather_Light", 3));
        set(bag.items(), 7, new ItemStack("Ingredient_Fabric_Scrap_Linen", 3));
        original = bag.write(shell);
        set(bar, 0, original);
        provider = ExperienceProvider.current();
        test(family ? provider != null && provider.name().equals("Rootstock") : interop
            ? provider != null && provider.name().equals("Trial") : provider == null, "Optional provider visibility");
    }

    private void food() {
        var shell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack("Stowage_Advanced_Feeding")), "Advanced feeding");
        set(bag.items(),0,new ItemStack(FOOD,2));
        set(bag.items(),1,new ItemStack(PIE,2));
        set(bag.items(),2,new ItemStack(POISON,2));
        bag.protect(0);
        set(bar,0,bag.write(shell));
        set(bar,1,new ItemStack(FOOD));
        health(a,1);
        open(a);
    }

    private void drinks() {
        var shell = new ItemStack(Pack.FIELD);
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack("Stowage_Consumable")), "Drink socket");
        set(bag.items(),0,new ItemStack(FLASK,2));
        for (short i = 1; i < bag.items().getCapacity(); i++) set(bag.items(), i, new ItemStack("Rock_Stone"));
        set(other,0,bag.write(shell));
        health(b,.25f);
        open(b);
    }

    private void invalidate() {
        deny = MachinePermissions.register(c -> c.world() == world && a.ref().getUuid().equals(c.builder())
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
    }

    private void xp() {
        var shell = new ItemStack(Pack.FIELD);
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack(PUMP)), "XP socket");
        if (family) {
            int before = provider.points(ref(a));
            test(before == 0 && provider.threshold(10) == 160 && provider.level(160) == 10, "Real saved account curve");
            test(!provider.exchange(ref(a), 0, 20, () -> false) && provider.points(ref(a)) == 0, "Rejected credit refunded");
            test(!provider.exchange(ref(a), 12, 0, () -> true), "Stale reserve refused");
            test(provider.inspect(new ItemStack(VESSEL).withMetadata("RootstockCharge", Codec.STRING, "Experience=1201")) == null,
                "Bad capsule rejected");
            set(bag.items(),0,new ItemStack(FULL));
            var tool = new ItemStack(IRON);
            maximum = tool.getMaxDurability();
            set(bag.items(),1,tool.withDurability(maximum-7).withMetadata("RootstockEnchantments",Codec.STRING,"Mending=1"));
            for (short i = 2; i < bag.items().getCapacity(); i++) set(bag.items(), i, new ItemStack("Rock_Stone"));
        }
        set(bar,0,bag.write(shell));
        open(a);
    }

    private int charge(ItemStack stack) { var vessel = provider.inspect(stack); return vessel == null ? -1 : vessel.points(); }
    private int stored() {
        return Cabinet.at(world,pack(X+2,Y,Z)).contents().stream().mapToInt(this::charge).filter(n -> n >= 0).sum();
    }

    void play(int step) {
        this.step = step;
        if (step >= 380) furtherDoses(step);
        switch (step) {
            case 0 -> setup();
            case 8, 32 -> open(a);
            case 12, 36, 168, 332, 440 -> a.click("Rig");
            case 16, 40, 120, 172, 204, 340, 444 -> a.click("ServiceOpen");
            case 44 -> a.click("Cargo",4,false);
            case 20, 124 -> a.click("Cargo",0,false);
            case 24, 48, 52, 72, 76, 100, 104, 128, 132, 144, 176, 188, 208, 212, 220, 240 -> a.click("ServiceUse");
            case 28 -> {
                notice("Review");
                test(original.equals(get(bar,0)), "Preview leaves cargo intact");
                a.dismiss();
            }
            case 56 -> {
                notice("Applied");
                test(item(4).getDurability() == fixed && item(4).getMaxDurability() == fixed && ItemStack.isEmpty(item(8)), "Exact kit penalty");
                a.click("ServiceMode");
            }
            case 58 -> a.click("Cargo",0,false);
            case 60 -> a.type("ServiceField","Foxglove");
            case 64 -> a.click("ServiceUse");
            case 68 -> { notice("Review"); a.click("ServiceMode"); }
            case 70 -> a.click("Cargo",3,true);
            case 80 -> {
                notice("Applied");
                test(item(1).getDurability() == 7 && ItemStack.isEmpty(item(3)) && item(4).getDurability() == fixed && item(0).getDurability() == new ItemStack(SWORD).getMaxDurability()*.5 + 1, "Combine spends the chosen donor and preserves an earlier match");
                a.click("ServiceMode");
            }
            case 84, 88, 92 -> a.click("ServiceMode");
            case 96 -> { a.click("ServiceMode"); }
            case 98 -> a.type("ServiceField","Foxglove");
            case 108 -> {
                notice("Applied");
                test(item(0).getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC).getName().getRawText().equals("Foxglove")
                    && item(2).getQuantity() == 2, "Rename charges fibre and preserves durability");
                a.click("ServiceExit");
            }
            case 112 -> a.click("RigSockets",1,false);
            case 136 -> {
                notice("Applied");
                test(item(0).getItemId().equals(IRON) && item(0).getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC) != null
                    && item(5).getQuantity() == 2 && ItemStack.isEmpty(item(6)) && ItemStack.isEmpty(item(7)), "Live recipe, label and leftovers");
            }
            case 148 -> { notice("No accessible"); a.dismiss(); }
            case 164 -> food();
            case 180 -> {
                notice("Condition");
                test(count(bar,PIE) == 2, "Full health costs nothing");
                health(a,.2f);
                a.click("ServiceExit");
            }
            case 184 -> a.click("Belt",1,false);
            case 186 -> a.click("ServiceOpen");
            case 192 -> { notice("No eligible"); a.click("ServiceExit"); }
            case 196 -> a.click("RigClear");
            case 216 -> {
                notice("Applied");
                test(count(bar,FOOD) == 2 && count(bar,PIE) == 1 && active(a,"HealthRegen_Buff_T3")
                    && active(a,"FruitVeggie_Buff_T3"), "Guard, food cost and two secondary effects");
            }
            case 224 -> { notice("Cooldown"); a.click("ServiceMode"); }
            case 228, 232 -> a.click("ServiceMode");
            case 236 -> a.click("Cargo",2,false);
            case 244 -> {
                notice("permission");
                test(count(bar,POISON) == 2, "No harmful use without permission");
                a.dismiss();
                drinks();
            }
            case 248, 272 -> b.click("Rig");
            case 252, 276 -> b.click("ServiceOpen");
            case 256, 280, 284, 292 -> b.click("ServiceUse");
            case 260 -> {
                test(b.text("Notice").contains("space") && count(other,FLASK) == 2, "Full bottle return fails closed / " + b.text("Notice"));
                b.dismiss();
            }
            case 268 -> {
                var bag = Pack.read(get(other,0));
                set(bag.items(),1,ItemStack.EMPTY);
                set(other,0,bag.write(get(other,0)));
                open(b);
            }
            case 288 -> test(b.text("Notice").contains("Applied") && count(other,FLASK) == 1 && count(other,EMPTY) == 1
                && active(b,"Potion_Health_Regen_Lesser"), "Potion effects and bottle / " + b.text("Notice"));
            case 296 -> { test(b.text("Notice").contains("Cooldown"), "Shared potion cooldown"); b.dismiss(); }
            case 320 -> {
                supply(X,new ItemStack(FOOD,4));
                set(bar,1,new ItemStack("Stowage_Feeding"));
                health(a,.2f);
                chest(X);
            }
            case 336 -> a.click("Belt",1,false);
            case 344, 348 -> a.click("ServiceAuto");
            case 352 -> { notice("Enabled"); invalidate(); if (a.hasPage()) a.dismiss(); }
            case 389 -> {
                test(stock(X,FOOD) == 4, "Changed claim blocks automatic feeding");
                deny.close();
                health(a,.15f);
            }
            case 430 -> {
                test(stock(X,FOOD) == 3, "Exactly one eligible automatic feed");
                health(a,1);
                a.stand(X+2.5,Y,Z+2.5);
            }
            case 436 -> xp();
            case 448 -> { if (family) a.click("ServiceMode"); else a.click("ServiceUse"); }
            case 452 -> { if (family) a.type("ServiceField","10"); else { notice(interop ? "requested limit" : "compatible XP provider"); a.dismiss(); } }
            default -> { if (family) experience(step); }
        }
    }

    private void furtherDoses(int step) {
        switch (step) {
            case 380 -> {
                var shell = new ItemStack(Pack.IRON);
                var bag = Pack.read(shell);
                test(bag.fit(new ItemStack("Stowage_Advanced_Feeding")) && bag.fit(new ItemStack("Stowage_Consumable")),
                    "Independent ration and cure rules");
                set(bag.items(),0,new ItemStack(POISON,2));
                set(bag.items(),1,new ItemStack("Potion_Antidote",2));
                set(bag.items(),2,new ItemStack("Potion_Stamina"));
                set(other,0,bag.write(shell));
                health(b,1);
                PermissionsModule.get().addUserPermission(b.ref().getUuid(), Set.of(HARM));
                open(b);
            }
            case 384 -> b.click("Rig");
            case 388, 436 -> b.click("ServiceOpen");
            case 392, 396, 400, 440, 444, 610, 614, 618 -> b.click("ServiceMode");
            case 622 -> test(b.text("ServiceModeText").contains("Stamina below 40%"),
                "Cycle from Antidote through Item conditions to the stamina threshold");
            case 404 -> b.click("Cargo",0,false);
            case 408, 416, 448, 678, 682 -> b.click("ServiceUse");
            case 412 -> test(b.text("Notice").contains("Warning") && count(other,POISON) == 2, "Explicit harmful preview");
            case 420 -> {
                PermissionsModule.get().removeUserPermission(b.ref().getUuid(), Set.of(HARM));
                test(active(b,"Poison") && count(other,POISON) == 1, "Only the selected poison dose / " + b.text("Notice"));
                b.click("ServiceExit");
            }
            case 428 -> b.click("RigSockets",1,false);
            case 452 -> test(count(other,"Potion_Antidote") == 2, "No cure paid during cooldown");
            case 456, 460 -> b.click("ServiceAuto");
            case 464 -> {
                test(b.text("Notice").contains("Enabled"), "Enable carried antidote / " + b.text("Notice"));
                b.dismiss();
            }
            case 536 -> test(count(other,"Potion_Antidote") == 2, "No automatic cure without a poison");
            case 544 -> test(effects(b).addEffect(ref(b), EntityEffect.getAssetMap().getAsset("Poison_T1"),
                12, com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior.OVERWRITE, ref(b).getStore()),
                "Apply native poison for cure trial");
            case 582 -> {
                test(active(b,"Antidote") && !active(b,"Poison_T1") && count(other,"Potion_Antidote") == 1
                    && count(other,"Potion_Empty") == 1, "Automatic cure removes poison, applies immunity and returns glass");
                open(b);
            }
            case 586 -> b.click("Rig");
            case 590 -> b.click("RigSockets",1,false);
            case 594 -> b.click("ServiceOpen");
            case 598 -> b.click("ServiceAuto");
            case 602 -> test(b.text("Notice").contains("stopped"), "Stop auto without removing the fitting");
            case 676, 680 -> stats(b).setStatValue(DefaultEntityStatTypes.getStamina(), 1);
            case 686 -> {
                test(count(other,"Potion_Stamina") == 0 && count(other,"Potion_Empty") == 2, "Stamina paid once / " + b.text("Notice"));
                b.dismiss();
            }
            default -> { }
        }
    }

    private void experience(int step) {
        switch (step) {
            case 456, 460, 476, 480, 496, 500, 556, 560 -> a.click("ServiceUse");
            case 464 -> {
                notice("Applied");
                test(provider.points(ref(a)) == 160 && charge(item(0)) == 1040 && count(bar,"Rock_Stone") == 25,
                    "Refill full pack to level ten and preserve other cargo");
                test(!provider.exchange(ref(a),160,0,() -> false) && provider.points(ref(a)) == 160, "Rejected debit refunded");
                test(!provider.exchange(ref(a),160,0,() -> provider.exchange(ref(a),0,160,() -> true))
                    && provider.points(ref(a)) == 160, "No recursive credit");
                a.click("ServiceMode");
            }
            case 468 -> a.type("ServiceField","0");
            case 484 -> {
                notice("Applied");
                test(provider.points(ref(a)) == 156 && item(1).getDurability() == maximum && item(1).getMaxDurability() == maximum,
                    "Seven durability costs four points and retains maximum");
                a.click("ServiceMode");
            }
            case 488 -> a.type("ServiceField","5");
            case 504 -> {
                notice("Applied");
                test(provider.points(ref(a)) == 55 && charge(item(0)) == 1141, "Balance to level five without exceeding capacity");
                a.dismiss();
            }
            case 520 -> {
                supply(X+2, new ItemStack(VESSEL));
                set(bar,1,new ItemStack(PUMP));
                chest(X+2);
            }
            case 524 -> a.click("Rig");
            case 528 -> a.click("Belt",1,false);
            case 532 -> a.click("ServiceOpen");
            case 536 -> a.click("ServiceUse");
            case 540 -> { notice("Review"); invalidate(); }
            case 544 -> { if (a.hasPage()) a.click("ServiceUse"); }
            case 548 -> {
                test(provider.points(ref(a)) == 55 && stored() == 0, "Claim revoked between quote and payment");
                deny.close();
                if (a.hasPage()) a.dismiss();
            }
            case 552 -> chest(X+2);
            case 553 -> a.click("Rig");
            case 554 -> a.click("ServiceOpen");
            case 564 -> {
                notice("Applied");
                test(provider.points(ref(a)) == 0 && stored() == 55, "Drain to empty barrel capsule");
                a.click("ServiceMode");
            }
            case 568 -> a.type("ServiceField","3");
            case 572, 576 -> a.click("ServiceAuto");
            case 580 -> { notice("Enabled"); a.dismiss(); }
            case 628 -> test(provider.points(ref(a)) == 27 && stored() == 28, "Automatic refill stops at level three");
            case 664 -> test(provider.points(ref(a)) == 27 && stored() == 28
                && charge(item(0)) + stored() + provider.points(ref(a)) + 4 == 1200, "Personal balance, spent XP and capsules reconcile");
            default -> { }
        }
    }

    void verify() {
        step = 800;
        test(stock(X,FOOD) == 3, "Food debit persists");
        var holder = Universe.get().getPlayerStorage().load(new UUID(0,44)).orTimeout(5,TimeUnit.SECONDS).join();
        test(holder != null, "Player storage returned saved account");
        var saved = EntityStore.REGISTRY.getEntityCodec().encode(holder,new ExtraInfo()).asDocument().getDocument("Components");
        test(saved.containsKey("StowageServices") && saved.getDocument("StowageServices").containsKey("Food"), "Personal consent persists");
        var inventory = holder.getComponent(InventoryComponent.Hotbar.getComponentType()).getInventory();
        var bag = Pack.read(get(inventory,0));
        test(bag != null && bag.fitted(PUMP), "Saved player pack decodes");
        if (!family) {
            test(!saved.containsKey("RootstockExperience") && (interop
                ? ExperienceProvider.current() != null && ExperienceProvider.current().name().equals("Trial")
                : ExperienceProvider.current() == null), "Only the installed provider owns currency");
            return;
        }
        provider = ExperienceProvider.current();
        test(provider != null && stored() == 28, "Restart retains changed vessel");
        test(saved.getDocument("RootstockExperience").getNumber("Points").intValue() == 27
            && saved.getDocument("StowageServices").containsKey("Experience"), "Player reserve and XP target persist");
        test(charge(get(bag.items(),0)) == 1141, "Pack vessel persists");
        test(get(bag.items(),1).getDurability() == new ItemStack(IRON).getMaxDurability(), "Mended gear persists");
    }
}
