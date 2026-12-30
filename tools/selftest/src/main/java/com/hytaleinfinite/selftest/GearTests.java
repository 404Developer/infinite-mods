package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.protocol.InputKey;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.DespawnComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.Map;
import java.util.function.BiConsumer;
import org.joml.Vector3d;
import org.joml.Vector3i;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** Exercise real socket edits, a nested editor, placed and carried collectors, and a protected drop. */
final class GearTests {
    private static final long SHELF = pack(2054, 210, 2071), BAG = offset(SHELF, 3, 0, 0);
    private static final String METAL = "Ore_Copper", LIGHT = "Furniture_Crude_Torch";
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer bar, pockets;
    private Ref<EntityStore> guarded, ordinary, loose;
    private ItemPort stale;
    private Map<InputKey, String> bindings;

    GearTests(World world, PretendPlayer user, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.user = user;
        this.check = check;
    }

    private ItemPort port(long p) { return ItemLookup.find(world, x(p), y(p), z(p), Direction.SOUTH); }
    private ItemStack slot(int i) { return bar.getItemStack((short)i); }
    private void set(int i, ItemStack item) { bar.setItemStackForSlot((short)i, item, false); }

    private void open(long p) {
        var page = StorePage.open(user.ref(), BlockModule.getBlockEntity(world, x(p), y(p), z(p)));
        check.accept(page != null, "Open gear at " + p);
        user.open(page);
    }

    private void prepare() {
        var ref = user.ref().getReference();
        Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
        var hot = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0, ref, ref.getStore());
        bar = hot.getInventory();
        pockets = ref.getStore().getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        bar.clear();
        pockets.clear();
        for (int i=-1; i<8; i++) for (int j=-1; j<4; j++) {
            check.accept(Blocks.place(world,x(SHELF)+i,y(SHELF)-1,z(SHELF)+j,"Rock_Stone",Direction.UP), "Support gear trial");
        }
        user.stand(x(SHELF)+.5, y(SHELF), z(SHELF)+2.5);
        check.accept(Blocks.place(world,x(SHELF),y(SHELF),z(SHELF),"Stowage_Iron_Chest",Direction.UP), "Place socket host");
        set(0,new ItemStack("Stowage_Adamantite_Pack"));
        set(1,new ItemStack("Stowage_Nesting"));
        set(2,new ItemStack(Pack.IRON));
        set(3,new ItemStack(METAL,7));
        set(4,new ItemStack("Stowage_Advanced_Input_Filter"));
        set(5,new ItemStack("Stowage_Magnet"));
        set(6,new ItemStack("Stowage_Protection"));
        set(7,new ItemStack(LIGHT,4));
        set(8,new ItemStack("Plant_Flower_Common_Red",2));
        var page = StorePage.carried(world,user.ref());
        check.accept(page!=null,"Open held pack for nesting");
        user.open(page);
    }

    private void require(boolean ok, String message) {
        check.accept(ok, message + " / " + user.text("Notice"));
    }

    private void checkNested() {
        var outer = Pack.read(slot(0));
        require(outer != null && outer.name().equals("Day trip") && outer.fitted("Stowage_Nesting"), "Parent label and occupied socket");
        var child = Pack.read(outer.items().getItemStack((short)0));
        require(child != null && child.items().getItemStack((short)0).equals(new ItemStack(METAL,7))
            && ItemStack.isEmpty(slot(3)), "Pay once to edit the inner pack");
    }

    private void drops() {
        var bag = Pack.read(slot(0));
        require(bag.fitted("Stowage_Protection"), "Protection fitted");
        var location = new Vector3d(x(SHELF)+6.5, y(SHELF)+.7, z(SHELF)+.5);
        // The inventory shell is removed before creating the entity. The two drops have different identities.
        var shell = slot(0);
        set(0,ItemStack.EMPTY);
        guarded = DroppedItems.spawn(world,location,new Vector3d(),shell);
        ordinary = DroppedItems.spawn(world,new Vector3d(location).add(0,0,1),new Vector3d(),new ItemStack(Pack.FIELD));
        require(guarded != null && ordinary != null,"Spawn protected and ordinary independent packs");
    }

    private void recover() {
        var store = world.getEntityStore().getStore();
        require(guarded.isValid() && store.getComponent(guarded, Invulnerable.getComponentType()) != null
            && store.getComponent(guarded, DespawnComponent.getComponentType()) == null, "Guarded shell is invulnerable without an expiry");
        require(ordinary.isValid() && store.getComponent(ordinary, Invulnerable.getComponentType()) == null
            && store.getComponent(ordinary, DespawnComponent.getComponentType()) != null, "Ordinary shell retains normal expiry");
        require(DroppedItems.collect(world, guarded, com.hytaleinfinite.api.item.ContainerPort.of(bar)) == 1
            && !guarded.isValid(), "One recovered protected shell");
        checkNested();
        require(PretendPlayer.placeHeld(user.ref().getReference(), new Vector3i(x(BAG), y(BAG), z(BAG)), RotationTuple.NONE),
            "Place guarded pack");
    }

    private void damage() {
        var actor = user.ref().getReference();
        var block = Blocks.type(world,x(BAG),y(BAG),z(BAG));
        var point = new Vector3i(x(BAG),y(BAG),z(BAG));
        var hit = new DamageBlockEvent(world.getChunkStore(), ItemStack.EMPTY, point, block, 0, 1);
        actor.getStore().invoke(actor,hit);
        var smash = new BreakBlockEvent(world.getChunkStore(), ItemStack.EMPTY,point,block);
        com.hytaleinfinite.api.world.BlockBreaks.consult(actor,smash);
        require(hit.isCancelled() && smash.isCancelled(),"Refuse damage and unauthorised breaking");
        stale = port(BAG);
        open(BAG);
    }

    private ItemStack pick, axe;

    private void toolbelt() {
        bar.clear();
        pockets.clear();
        var ref = user.ref().getReference();
        var armor = ref.getStore().getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory();
        armor.clear();
        var shell = new ItemStack("Stowage_Cobalt_Blue_Pack");
        var bag = Pack.read(shell);
        pick = new ItemStack("Tool_Pickaxe_Iron").withDurability(21);
        axe = new ItemStack("Tool_Hatchet_Iron").withDurability(17);
        require(bag.fit(new ItemStack("Stowage_Advanced_Tool_Selector")), "Fit tool selector");
        bag.items().setItemStackForSlot((short) 0, pick, false);
        bag.items().setItemStackForSlot((short) 1, new ItemStack("Weapon_Sword_Iron"), false);
        set(1, bag.write(shell));
        set(0, axe);
        set(2, new ItemStack(LIGHT, 8));
        var point = offset(SHELF, 4, 1, 0);
        require(Blocks.place(world,x(point),y(point),z(point),"Rock_Stone",Direction.UP), "Pick target in reach");
        user.stand(x(point)+.5, y(SHELF), z(point)+3.5);
        var eye = com.hytaleinfinite.api.interaction.BlockHit.eye(ref.getStore(), ref);
        ref.getStore().getComponent(ref, HeadRotation.getComponentType()).setRotation(
            Rotation3f.lookAt(eye, new Vector3d(x(point) + .5, y(point) + .5, z(point) + .5)));
        user.forgetMessages();
    }

    private void shortcut(InputKey key) {
        user.input(bindings.get(key), InputActionTrigger.Started);
        user.input(bindings.get(key), InputActionTrigger.Completed);
    }

    private static final String[] SOCKETS = {"Tool_Selector","Input_Filter","Output_Filter","Deposit","Restock","Refill","Pickup"};

    private void numbered(int tick) {
        if (tick == 0) {
            var shell = new ItemStack("Stowage_Adamantite_Pack");
            var bag = Pack.read(shell);
            for (String name : SOCKETS) require(bag.fit(new ItemStack("Stowage_" + name)), "Pay for " + name);
            set(0, bag.write(shell));
        }
        int index = tick/4;
        var name = "Stowage_Toggle_Fitting_" + (index+2);
        if (tick%4 == 0 || tick%4 == 2) {
            user.input(name,InputActionTrigger.Started);
            user.input(name,InputActionTrigger.Completed);
            return;
        }
        var bag = Pack.read(slot(0));
        for (int i=0; i<SOCKETS.length; i++) {
            boolean enabled = tick%4 == 3 || i!=index+1;
            require(bag.fitted("Stowage_" + SOCKETS[i])==enabled,
                name + " changes only its own fitting on Started (" + SOCKETS[i] + ")");
        }
        require(Pack.read(slot(1)).fitted("Stowage_Tool_Selector"), "A numbered key leaves the other pack alone");
        if (tick == 23) set(0,axe);
    }

    void play(int step) {
        if (step >= 229 && step < 253) {
            numbered(step - 229);
            return;
        }
        switch (step) {
            case 0 -> prepare();
            case 4 -> user.click("Belt",1,false);
            case 8 -> user.click("Belt",2,false);
            case 12 -> user.click("Cargo",0,true);
            case 16 -> user.click("Belt",3,false);
            case 20 -> user.click("ParentPack");
            case 24 -> user.click("Sockets",0,false);
            case 28 -> user.click("Rig");
            case 32 -> user.type("RigName","Day trip");
            case 36 -> user.click("RigSave");
            case 40 -> user.click("RigOrder");
            case 44 -> user.click("RigDye");
            case 48 -> {
                require(user.text("Notice").contains("Red Flower"), "Preview dye cost");
                user.click("RigApply");
            }
            case 52 -> {
                require(slot(0).getItemId().equals("Stowage_Adamantite_Red_Pack") && slot(8).getQuantity() == 1,
                    "Dye loaded pack once");
                user.click("RigApply");
            }
            case 56 -> require(slot(8).getQuantity() == 1, "Repeat dye is free");
            case 64 -> user.click("RigExit");
            case 68 -> { checkNested(); user.click("Belt",6,false); }
            case 72 -> user.dismiss();
            case 76 -> drops();
            case 83 -> recover();
            case 90 -> damage();
            case 94 -> user.click("Lift");
            case 100 -> {
                require(stale!=null && !stale.canInsert() && Containers.stacks(pockets).stream()
                    .anyMatch(s->"Stowage_Adamantite_Red_Pack".equals(s.getItemId()) && "Day trip".equals(Pack.read(s).name())), "Lift guarded pack, close old port");
                open(SHELF);
            }
            case 104 -> user.click("Rig");
            case 108 -> user.click("Belt",4,false);
            case 112 -> user.click("RigSockets",0,false);
            case 116 -> user.click("Belt",7,false);
            case 120 -> {
                require(slot(7).getQuantity()==4 && port(SHELF).insert(new ItemStack(METAL), true)==0
                    && port(SHELF).insert(new ItemStack(LIGHT), true)==1, "Copy filter sample, refuse wrong material");
                user.click("RigPause");
            }
            case 124 -> {
                require(port(SHELF).insert(new ItemStack(METAL),true)==1, "Paused filter permits other materials");
                user.click("RigPause");
            }
            case 128 -> user.click("RigNext");
            case 132 -> user.click("Belt",5,false);
            case 136 -> {
                require(ItemStack.isEmpty(slot(4)) && ItemStack.isEmpty(slot(5)), "Install two paid fittings");
                user.dismiss();
                loose = DroppedItems.spawn(world,new Vector3d(x(SHELF)+3.5,y(SHELF)+.3,z(SHELF)+.5),
                    new Vector3d(),new ItemStack(LIGHT,5));
                world.getEntityStore().getStore().getComponent(loose, ItemComponent.getComponentType()).setPickupDelay(10);
            }
            case 155 -> {
                require(loose.isValid() && port(SHELF).extract(10,s->true,true)==null, "Magnet honours pickup delay");
                world.getEntityStore().getStore().getComponent(loose, ItemComponent.getComponentType()).setPickupDelay(0);
            }
            case 184 -> {
                bindings = PackShortcutTests.controls();
                toolbelt();
            }
            case 188 -> shortcut(InputKey.L);
            case 192 -> {
                require(!Pack.read(slot(1)).fitted("Stowage_Tool_Selector"), "Pause with quick key");
                shortcut(InputKey.Y);
            }
            case 196 -> {
                require(axe.equals(slot(0)) && user.messages().stream().anyMatch(m -> m.contains("enable a Tool Selector")),
                    "Y reports a paused selector and leaves the hand alone");
                shortcut(InputKey.L);
            }
            case 200 -> {
                var actor = user.ref().getReference();
                var hit = com.hypixel.hytale.server.core.util.TargetUtil.getTargetBlock(actor, 6, actor.getStore());
                require(Pack.read(slot(1)).fitted("Stowage_Tool_Selector") && hit != null && hit.equals(
                    new Vector3i(x(SHELF)+4, y(SHELF)+1, z(SHELF))), "Selector active and aiming at stone " + hit + user.messages());
                shortcut(InputKey.Y);
            }
            case 204 -> {
                require(pick.equals(slot(0)) && axe.equals(Pack.read(slot(1)).items().getItemStack((short)0))
                    && new ItemStack(LIGHT,8).equals(slot(2)), "Server aim selects best valid tool and preserves actual durability " + user.messages() + slot(0));
                shortcut(InputKey.I);
            }
            case 208 -> {
                require(user.hasPage(), "I opened the carried pack from a tool slot");
                shortcut(InputKey.L);
                user.click("Rig");
            }
            case 212 -> user.click("Cargo", 0, true);
            case 216 -> {
                var actor = user.ref().getReference();
                require(axe.equals(slot(0)) && pick.equals(Pack.read(slot(1)).items().getItemStack((short) 0))
                    && actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType()).getActiveSlot() == 0,
                    "Manual right-click swaps back without selecting another hotbar slot");
                user.dismiss();
            }
            case 219 -> {
                var actor = user.ref().getReference();
                var target = new Vector3i(x(SHELF)+4, y(SHELF)+1, z(SHELF));
                StowageMouse.press(user,target,null,false);
                StowageMouse.press(user,new Vector3i(target).add(1,0,0),null,true);
                require(axe.equals(slot(0)), "Release and off-ray press leave the axe alone");
                try (var veto = MachinePermissions.register(c -> c.kind()==MachinePermissions.Kind.BREAK
                        && c.world()==world ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                    StowageMouse.press(user,target,null,true);
                    require(axe.equals(slot(0)), "Vetoed block press leaves the axe alone");
                }
                StowageMouse.press(user,target,null,true);
                require(pick.equals(slot(0)) && axe.equals(Pack.read(slot(1)).items().getItemStack((short)0)),
                    "The first native primary press equips the pickaxe before the strike");
                var paid = slot(1);
                StowageMouse.press(user,target,null,true);
                require(paid==slot(1), "Repeating a press does not rewrite the selected pack");
                Player.setGameMode(actor, GameMode.Creative, actor.getStore());
                set(0, new ItemStack(Pack.FIELD));
            }
            case 221 -> {
                require(!user.hasPage(), "Previous pack dismissed before pressing I in Creative");
                shortcut(InputKey.I);
            }
            case 225 -> {
                var actor = user.ref().getReference();
                require(user.hasPage() && "Field Pack".equals(user.text("Title"))
                    && new ItemStack(Pack.FIELD).equals(slot(0)) && Pack.read(slot(1)).fitted("Stowage_Tool_Selector"),
                    "I in Creative opens the held Field Pack first and L inside a page leaves fittings alone");
                user.dismiss();
                set(0, axe);
                Player.setGameMode(actor, GameMode.Adventure, actor.getStore());
            }
            case 175 -> {
                require(!loose.isValid(), "Magnet collected a loose matching stack");
                verify();
            }
        }
    }

    void verify() {
        var tray = port(SHELF);
        check.accept(tray != null && new ItemStack(LIGHT,5).equals(tray.extract(20,s->true,true))
            && tray.insert(new ItemStack(METAL),true)==0, "Fitted tray and collected quantity survive");
    }
}
