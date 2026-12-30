package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.beds.sleep.components.PlayerSomnolence;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import java.util.Set;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.InteractivelyPickupItemEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import com.hytaleinfinite.stowage.Wilds;
import com.hytaleinfinite.stowage.WildsCamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Use real pack pages, loaded creatures, equipment, block mounts and the world's own sleep systems. */
final class WildsTests {
    private static final int X = 2055, Y = 221, Z = 2056, FIELD = 2066;
    private static final String BED = "Stowage_Bedroll", BASIC = "Stowage_Creature_Carrier",
        ADVANCED = "Stowage_Advanced_Creature_Carrier", ROCK = "Rock_Stone";
    private final World world;
    private final PretendPlayer a, b;
    private final BiConsumer<Boolean,String> check;
    private final WildsFinds finds;
    private ItemContainer bar, other, pockets;
    private MachinePermissions.Registration deny;
    private Instant original;
    private float speed;
    private Ref<EntityStore> animal;
    private UUID id;
    private ItemStack receipt;
    private static final String ADMIN = "stowage.wilds.recover";
    private final PretendPlayer sleeper = new PretendPlayer(824), traveller = new PretendPlayer(825);
    private ItemStack recovery, deathBag;
    private ItemContainer travellerBar;
    private InventoryComponent.Storage originalStorage;
    private Ref<EntityStore> loose;
    private boolean awake, sentry;

    WildsTests(World world, PretendPlayer a, PretendPlayer b, boolean family, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.a = a;
        this.b = b;
        this.check = check;
        finds = new WildsFinds(world, check);
    }

    private void test(boolean ok, String note) { check.accept(ok, "Wilderness / " + note); }
    private void notice(String text) { test(a.text("Notice").contains(text), text + " / " + a.text("Notice")); }
    private Ref<EntityStore> ref() { return a.ref().getReference(); }
    private WorldTimeResource time() { return world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()); }

    private ItemContainer prepare(PretendPlayer player) {
        var entity = player.ref().getReference();
        var store = entity.getStore();
        Player.setGameMode(entity, GameMode.Adventure, store);
        var hot = store.getComponent(entity, InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0, entity, store);
        hot.getInventory().clear();
        store.getComponent(entity, InventoryComponent.Storage.getComponentType()).getInventory().clear();
        store.getComponent(entity, InventoryComponent.Armor.getComponentType()).getInventory().clear();
        return hot.getInventory();
    }

    private void place(int x, int y, int z, String block) {
        if (!Blocks.place(world,x,y,z,block,Direction.UP)) throw new AssertionError("Place " + block + " at " + x + "," + y + "," + z);
    }

    private void setup() {
        a.dismiss();
        b.dismiss();
        bar = prepare(a);
        other = prepare(b);
        pockets = ref().getStore().getComponent(ref(), InventoryComponent.Storage.getComponentType()).getInventory();
        for (int x = X-3; x <= FIELD+4; x++) for (int z = Z-3; z <= Z+5; z++) place(x,Y-1,z,ROCK);
        original = time().getGameTime();
        a.stand(X+.5,Y,Z+3.5);
        b.stand(X-2.5,Y,Z+3.5);
        var shell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack(BED)) && bag.fit(new ItemStack(Pack.DEPOSIT)), "Equip bedroll and Deposit");
        test(bag.protect(4) && bag.target(new ItemStack(ROCK), 12), "Set guards and packing list");
        bag.items().setItemStackForSlot((short)4, new ItemStack(ROCK,9), false);
        hold(bag.write(shell));
        test(PretendPlayer.placeHeld(ref(), new Vector3i(X,Y,Z), RotationTuple.NONE), "Place camping pack");
    }

    private void hold(ItemStack item) { bar.setItemStackForSlot((short)0,item,false); }
    private ItemStack hand() { return bar.getItemStack((short)0); }
    private void open(int x) {
        var page = StorePage.open(a.ref(), BlockModule.getBlockEntity(world,x,Y,Z));
        test(page != null, "Open placed pack at " + x);
        a.open(page);
    }
    private void carried(PretendPlayer player) {
        var page = StorePage.carried(world, player.ref());
        test(page != null, "Open carried pack");
        player.open(page);
    }
    private void deny(MachinePermissions.Kind kind) {
        deny = MachinePermissions.register(c -> c.world() == world && c.kind() == kind && a.ref().getUuid().equals(c.builder())
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
    }

    private String sleep(PretendPlayer player) {
        var actor = player.ref().getReference();
        String[] result = {"No player"};
        actor.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, commands) -> {
            for (int i = 0; i < chunk.size(); i++) if (chunk.getReferenceTo(i).equals(actor)) {
                result[0] = WildsCamp.sleep(player.ref(), BlockPos.pack(X+1,Y,Z), commands);
            }
        });
        return result[0];
    }

    private void cannotBreak(int x) {
        var event = new BreakBlockEvent(world.getChunkStore(), ItemStack.EMPTY, new Vector3i(x,Y,Z), Blocks.type(world,x,Y,Z));
        ref().getStore().invoke(ref(), event);
        test(event.isCancelled(), "Active camp protected from breaking");
    }

    private void equip(String kind) {
        var shell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack(kind)), "Fit " + kind);
        hold(bag.write(shell));
    }

    private void look(Vector3d at) {
        var eye = BlockHit.eye(ref().getStore(), ref());
        ref().getStore().getComponent(ref(), HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(eye,at));
    }

    private void spawn(String role) {
        var point = new Vector3d(FIELD+.5,Y+.05,Z+.5);
        var mob = NPCPlugin.get().spawnNPC(ref().getStore(), role, null, point, new Rotation3f());
        test(mob != null && mob.first().isValid(), "Spawn " + role);
        animal = mob.first();
        id = animal.getStore().getComponent(animal, UUIDComponent.getComponentType()).getUuid();
    }

    private void aimAnimal() { aimAnimal(0); }

    private void aimAnimal(int dx) {
        var p = new Vector3d(FIELD+dx+.5,Y+.05,Z+.5);
        animal.getStore().getComponent(animal, TransformComponent.getComponentType()).teleportPosition(p);
        look(new Vector3d(p).add(0,.32,0));
        a.click("WildCarrier");
    }

    private void release() {
        look(new Vector3d(FIELD+.5,Y-.05,Z+.5));
        a.click("WildCarrier");
    }

    private float speed() {
        return ref().getStore().getComponent(ref(), MovementManager.getComponentType()).getSettings().forwardRunSpeedMultiplier;
    }

    void play(int step) {
        if (step > 310 && step < 389 && !awake) awake = sleeper.hasJoined();
        if (step > 532 && step < 620 && !sentry) sentry = traveller.hasJoined();
        switch (step) {
            case 0 -> setup();
            case 6 -> open(X);
            case 10 -> a.click("Wilds");
            case 14 -> a.type("WildName","Walking");
            case 18 -> a.click("WildSave");
            case 22 -> { notice("guards saved"); a.click("WildSockets",1,false); }
            case 26 -> { notice("paused"); deny(MachinePermissions.Kind.PLACE); a.click("WildCamp"); }
            case 31 -> {
                deny.close();
                test(Wilds.intact(world,X,Y,Z,false,null), "Claim blocks mat deployment");
                a.click("WildCamp");
            }
            case 36 -> {
                notice("deployed");
                test(Wilds.intact(world,X,Y,Z,true,null), "Two-cell mat linked to shell");
                cannotBreak(X);
                cannotBreak(X+1);
                a.click("WildSockets",0,false);
            }
            case 41 -> { notice("stay active"); a.click("WildExit"); }
            case 46 -> a.click("Sockets",0,false);
            case 50 -> {
                test(Wilds.intact(world,X,Y,Z,true,null) && pockets.isEmpty(), "No active fitting removal");
                a.click("Lift");
            }
            case 55 -> {
                notice("Fold");
                a.dismiss();
                time().setGameTime0(original.truncatedTo(ChronoUnit.DAYS).plusSeconds(12*3600));
            }
            case 60 -> {
                test(sleep(a).contains("sleep hours"), "Reject daytime sleep");
                time().setGameTime0(original.truncatedTo(ChronoUnit.DAYS).plusSeconds(23*3600));
                place(X+1,Y+1,Z,ROCK);
            }
            case 64 -> {
                test(sleep(a).contains("clear exit"), "Reject a blocked bed");
                place(X+1,Y+1,Z,"air");
            }
            case 68 -> {
                String message = sleep(a);
                test(message.isEmpty(), "Native sleep / " + message);
                test(ref().getStore().getComponent(ref(), MountedComponent.getComponentType()) != null
                    && ref().getStore().getComponent(ref(), PlayerSomnolence.getComponentType()) != null, "Native sleep components");
                test(!sleep(b).isEmpty(), "No second sleeper");
            }
            case 73 -> {
                test(ref().getStore().getComponent(ref(), MountedComponent.getComponentType()) != null, "Still sleeping");
                ref().getStore().removeComponent(ref(), MountedComponent.getComponentType());
                time().setGameTime0(original);
            }
            case 84 -> {
                test(ref().getStore().getComponent(ref(), MountedComponent.getComponentType()) == null, "Wake on dismount");
                a.stand(X+.5,Y,Z+3.5);
                open(X);
            }
            case 90 -> a.click("Wilds");
            case 94 -> a.click("WildCamp");
            case 99 -> { notice("stowed"); a.click("WildCamp"); }
            case 104 -> {
                test(Wilds.intact(world,X,Y,Z,true,null), "Leave second camp deployed");
                a.dismiss();
            }
            case 107 -> {
                a.stand(FIELD+.5,Y,Z+3.5);
                equip(BASIC);
                carried(a);
            }
            case 110 -> a.click("Wilds");
            case 114, 119 -> a.click("WildApply");
            case 124 -> {
                notice("Applied");
                test(Pack.read(hand()).protectedSlot(4) && Pack.read(hand()).items().isEmpty(), "Template applied guards without cargo");
                spawn("Chicken");
            }
            case 133 -> { deny(MachinePermissions.Kind.ATTACK); aimAnimal(); }
            case 138 -> {
                deny.close();
                test(animal.isValid(), "Claim blocked capture");
                aimAnimal();
            }
            case 144 -> {
                notice("Carrying Chicken");
                test(!animal.isValid() && world.getEntityStore().getRefFromUUID(id) == null, "Capture unloads exact creature");
                receipt = hand();
                a.click("WildSockets",0,false);
            }
            case 149 -> {
                notice("stay active");
                other.setItemStackForSlot((short)0, receipt, false);
                carried(b);
                place(FIELD+1,Y,Z,ROCK);
                release();
            }
            case 155 -> { notice("3 by 3"); b.click("Wilds"); }
            case 160 -> {
                place(FIELD+1,Y,Z,"air");
                b.click("WildCarrier");
                deny(MachinePermissions.Kind.PLACE);
                release();
            }
            case 166 -> {
                deny.close();
                notice("denied");
                test(b.text("Notice").contains("keeper"), "Keeper authority / " + b.text("Notice"));
                b.dismiss();
                release();
            }
            case 172 -> {
                notice("Released Chicken");
                animal = world.getEntityStore().getRefFromUUID(id);
                test(animal != null && animal.isValid(), "Original UUID loaded");
                a.dismiss();
            }
            case 177 -> { hold(receipt); carried(a); }
            case 182 -> a.click("Wilds");
            case 186 -> release();
            case 192 -> {
                notice("retired");
                test(animal.equals(world.getEntityStore().getRefFromUUID(id)), "Copied carrier cannot release twice");
                animal.getStore().removeEntity(animal,RemoveReason.REMOVE);
                a.dismiss();
            }
            case 196 -> {
                other.clear();
                equip(BASIC);
                spawn("Spider");
                carried(a);
            }
            case 199 -> a.click("Wilds");
            case 203 -> aimAnimal();
            case 209 -> {
                test(animal.isValid(), "Basic fitting excludes hostile spider");
                a.dismiss();
            }
            case 212 -> {
                equip(ADVANCED);
                carried(a);
            }
            case 215 -> a.click("Wilds");
            case 219 -> aimAnimal();
            case 225 -> {
                notice("Carrying Spider");
                test(!animal.isValid(), "Advanced capture");
                a.dismiss();
            }
            case 230 -> {
                test(PretendPlayer.placeHeld(ref(), new Vector3i(FIELD,Y,Z), RotationTuple.NONE), "Place occupied carrier for restart");
                speed = speed();
                for (short i = 0; i < 4; i++) bar.setItemStackForSlot(i,new ItemStack(Pack.FIELD),false);
            }
            case 247 -> {
                float expected = speed * (TrailGear.SLOW ? .8f : 1f);
                test(speed > 0 && Math.abs(speed() - expected) < 1e-5, "Four packs set expected speed " + expected + "/" + speed());
                var event = new InteractivelyPickupItemEvent(new ItemStack(Pack.FIELD));
                ref().getStore().invoke(ref(),event);
                test(event.isCancelled() == TrailGear.LIMIT, "Fifth pack follows the configured limit");
                bar.clear();
            }
            case 262 -> {
                test(Float.compare(speed(),speed) == 0, "Restore walking speed");
                finds.generate(true);
                finds.generate(false);
            }
            case 271 -> { finds.verify(); finds.spawn(); }
            case 279 -> finds.kill();
            case 304 -> { finds.dropped(); verify(); }
            case 310 -> sleeper.join();
            case 320 -> {
                a.stand(X+.5,Y,Z+3.5);
                open(X);
            }
            case 325 -> a.click("Wilds");
            case 389 -> {
                test(awake, "Visitor joined");
                prepare(sleeper);
                sleeper.stand(X+1.5,Y,Z+3.5);
                time().setGameTime0(original.truncatedTo(ChronoUnit.DAYS).plusSeconds(23*3600));
            }
            case 397 -> {
                var result = sleep(sleeper);
                test(result.isBlank(), "Visitor can use the unoccupied roll / " + result);
                a.click("WildCamp");
            }
            case 403 -> {
                notice("Wake the sleeper");
                Universe.get().removePlayer(sleeper.ref());
            }
            case 428 -> {
                test(sleeper.ref() == null || sleeper.ref().getReference() == null, "Visitor disconnected");
                time().setGameTime0(original);
                a.click("WildCamp");
            }
            case 435 -> { notice("stowed"); a.click("WildCamp"); }
            case 441 -> {
                notice("deployed");
                a.dismiss();
                a.stand(FIELD-2.5,Y,Z+3.5);
                equip(ADVANCED);
                spawn("Chicken");
            }
            case 447 -> carried(a);
            case 453 -> a.click("Wilds");
            case 459 -> {
                originalStorage = animal.getStore().getComponent(animal,InventoryComponent.Storage.getComponentType());
                var stock = new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short)9);
                animal.getStore().putComponent(animal, InventoryComponent.Storage.getComponentType(),new InventoryComponent.Storage(stock));
                test(stock.getCapacity() > 0, "Animal storage present");
                stock.setItemStackForSlot((short)0,new ItemStack(ROCK),false);
                aimAnimal(-3);
            }
            case 465 -> {
                test(animal.isValid(), "Inventory carrier excluded");
                var stock = animal.getStore().getComponent(animal,InventoryComponent.Storage.getComponentType()).getInventory();
                test(ROCK.equals(stock.getItemStack((short)0).getItemId()), "Creature stock preserved");
                if (originalStorage == null) animal.getStore().tryRemoveComponent(animal,InventoryComponent.Storage.getComponentType());
                else animal.getStore().putComponent(animal,InventoryComponent.Storage.getComponentType(),originalStorage);
                var riders = new MountedByComponent();
                riders.addPassenger(b.ref().getReference());
                animal.getStore().putComponent(animal,MountedByComponent.getComponentType(),riders);
                aimAnimal(-3);
            }
            case 471 -> {
                test(animal.isValid(), "Mount with passenger excluded");
                animal.getStore().tryRemoveComponent(animal,MountedByComponent.getComponentType());
                animal.getStore().removeEntity(animal,RemoveReason.REMOVE);
                a.stand(FIELD+.5,Y,Z+3.5);
                b.stand(FIELD+.5,Y,Z+1.5);
                look(new Vector3d(FIELD+.5,Y+1,Z+1.5));
                a.click("WildCarrier");
            }
            case 477 -> {
                test(b.ref().getReference().isValid() && !a.text("Notice").startsWith("Carrying"), "Player excluded");
                b.stand(X-2.5,Y,Z+3.5);
                var fresh = new ItemStack(Pack.FIELD);
                recovery = Pack.read(fresh).write(fresh);
                loose = DroppedItems.spawn(world,new Vector3d(FIELD+3.5,Y+.1,Z+3.5),new Vector3d(),recovery);
                test(loose != null, "Physical recovery drop");
                a.click("WildRecover");
            }
            case 484 -> {
                test(loose.isValid() && !a.ref().hasPermission(ADMIN,false), "Guest cannot recover");
                PermissionsModule.get().addUserPermission(a.ref().getUuid(),Set.of(ADMIN));
                deny(MachinePermissions.Kind.USE);
                a.click("WildRecover");
            }
            case 490 -> {
                deny.close();
                test(loose.isValid(), "Operator respects live claims");
                a.click("WildRecover");
            }
            case 496 -> {
                notice("Recovered one");
                test(!loose.isValid() && Containers.stacks(pockets).stream().filter(recovery::equals).count() == 1,
                    "Operator moved one original drop");
                a.dismiss();
                hold(receipt);
            }
            case 501 -> carried(a);
            case 506 -> a.click("Wilds");
            case 511,516 -> a.click("WildRetire");
            case 522 -> {
                notice("Retired receipt cleared");
                PermissionsModule.get().removeUserPermission(a.ref().getUuid(),Set.of(ADMIN));
                test(!a.ref().hasPermission(ADMIN,false), "Recovery permission revoked");
                a.dismiss();
                bar.clear();
                pockets.clear();
            }
            case 532 -> traveller.join();
            case 620 -> {
                test(sentry, "Traveller joined");
                travellerBar = prepare(traveller);
                traveller.stand(2068.5,Y,Z+.5);
                var shell = new ItemStack(Pack.IRON);
                var bag = Pack.read(shell);
                var child = new ItemStack(Pack.FIELD);
                var inner = Pack.read(child);
                inner.items().setItemStackForSlot((short)0,new ItemStack(ROCK,7),false);
                test(bag.fit(new ItemStack("Stowage_Nesting")), "Fit nesting before death");
                bag.items().setItemStackForSlot((short)0,inner.write(child),false);
                deathBag = bag.write(shell);
                test(Pack.read(Pack.read(deathBag).items().getItemStack((short)0)).total(new ItemStack(ROCK)) == 7,
                    "Loaded child, valid before death");
                travellerBar.setItemStackForSlot((short)0,deathBag,false);
            }
            case 639 -> {
                var ref = traveller.ref().getReference();
                test(Creatures.hurt(world,ref,"Physical",10000), "Ordinary lethal damage");
            }
            case 678 -> {
                var ref = traveller.ref().getReference();
                test(ref.getStore().getComponent(ref,DeathComponent.getComponentType()) != null, "Traveller death recorded");
                int holdings = 0;
                for (var type : InventoryComponent.EVERYTHING) {
                    var section = ref.getStore().getComponent(ref,type);
                    if (section != null) for (var stack : Containers.stacks(section.getInventory())) {
                        if (deathBag.equals(stack)) holdings++;
                    }
                }
                for (var entity : DroppedItems.within(world,new Vector3d(2063,218,Z-5),new Vector3d(2074,226,Z+5))) {
                    var item = entity.getStore().getComponent(entity,ItemComponent.getComponentType());
                    if (item != null && deathBag.equals(item.getItemStack())) holdings++;
                }
                test(holdings == 1, "One original inventory survives death / " + holdings);
                Universe.get().removePlayer(traveller.ref());
            }
        }
    }

    void verify() {
        finds.verify();
        test(Wilds.intact(world,X,Y,Z,true,null), "Camp attached after reload");
        test(Wilds.intact(world,FIELD,Y,Z,false,"Spider"), "Unique saved holder decodes after reload");
    }
}
