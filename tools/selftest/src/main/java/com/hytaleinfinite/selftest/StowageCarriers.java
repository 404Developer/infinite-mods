package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import com.hytaleinfinite.stowage.Wilds;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Each receipt spends a restart on a separate placed pack, then returns its original NPC once. */
public final class StowageCarriers extends JavaPlugin {
    private static final int X = 2063, Y = 204, Z = 2063, INTERVAL = 64;
    private static final short CHEST = (short) ItemArmorSlot.Chest.getValue();
    private static final List<String> ROLES = List.of("Bunny","Rabbit","Chicken","Cow","Pig","Sheep","Goat",
        "Mouse","Squirrel","Spider","Spider_Cave","Scorpion","Rat","Bear_Grizzly");
    private final boolean resume = System.getProperty("infinite.test","").endsWith("Resume");
    private final PretendPlayer visitor = new PretendPlayer(855);
    private final Set<UUID> serials = new HashSet<>(), packs = new HashSet<>();
    private final Vector3d point = new Vector3d(X+.5,Y+.05,Z+.5);
    private volatile World world;
    private CompletableFuture<Boolean> ready;
    private boolean done;
    private int tick, start, checks, index, step;
    private ItemContainer hot, pockets;
    private UUID serial;
    private Ref<EntityStore> animal;
    private ItemStack receipt, equipment;
    private InventoryComponent.Armor original;

    public StowageCarriers(JavaPluginInit init) { super(init); }

    @Override protected void setup() {
        getEventRegistry().registerGlobal(EventPriority.LAST, StartWorldEvent.class, event -> {
            if ("default".equals(event.getWorld().getName())) world = event.getWorld();
        });
    }
    @Override protected void start() { WorldTicks.register(this::run); }
    private String role() { return ROLES.get(index); }
    private int x() { return X-3+index%7; }
    private int z() { return Z+5+index/7; }
    private Ref<EntityStore> actor() { return visitor.ref().getReference(); }
    private Ref<EntityStore> live() { return world.getEntityStore().getRefFromUUID(serial); }
    private ItemStack hand() { return hot.getItemStack((short)0); }
    private void hold(ItemStack item) { hot.setItemStackForSlot((short)0,item,false); }
    private void test(boolean condition, String action) {
        if (!condition) throw new AssertionError("Carrier " + index + "/" + step + " / " + action + " / " + visitor.text("Notice"));
        checks++;
    }
    private void log(String s) { getLogger().atInfo().log("[SelfTest] %s",s); }
    private void finish(boolean ok) {
        done=true;
        log(ok ? "DONE: all " + checks + " checks passed" : "DONE: checks failed after " + checks);
        HytaleServer.get().shutdownServer();
    }

    private void run(World w) {
        if (done || w!=world || !HytaleServer.get().isBooted()) return;
        try {
            if (++tick==1) ready=PeerWorld.prepare(w,X,Y,Z,() -> true);
            if (tick>2400) throw new AssertionError("Carrier trial timed out");
            if (!ready.isDone()) return;
            if (start==0) {
                test(ready.join(),"Load the arena");
                visitor.join();
                start=-1;
            }
            if (start<0) {
                if (!visitor.hasJoined()) return;
                start=tick+16;
            }
            if (tick==start) setupVisitor();
            int age=tick-start-16;
            if (age<0) return;
            index=age/INTERVAL;
            step=age%INTERVAL;
            if (index==ROLES.size()) {
                if (!resume && step<27) { oversized(); return; }
                test(serials.size()==ROLES.size() && packs.size()==ROLES.size(),"Distinct identities for every pack and animal");
                visitor.disconnect();
                finish(true);
                return;
            }
            if (step==0) log((resume ? "Releasing " : "Catching ") + role());
            if (resume) release(); else capture();
        } catch (Throwable error) {
            getLogger().atSevere().withCause(error).log("[SelfTest] Carrier trial failed");
            finish(false);
        }
    }

    private void setupVisitor() {
        var ref=actor();
        var store=ref.getStore();
        visitor.keepUp(true);
        Player.setGameMode(ref,GameMode.Adventure,store);
        var bar=store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        bar.setActiveSlot((byte)0,ref,store);
        hot=bar.getInventory();
        pockets=store.getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        test(hot.isEmpty() && pockets.isEmpty(),"No loose shells carried in");
        if (!resume) for (int x=X-4;x<=X+4;x++) for (int z=Z-3;z<=Z+7;z++)
            test(Blocks.place(world,x,Y-1,z,"Rock_Stone",Direction.UP),"Firm ground");
        visitor.stand(X+.5,Y,Z+3.5);
    }

    private void open() {
        var page=StorePage.carried(world,visitor.ref());
        test(page!=null,"Use the active pack");
        visitor.open(page);
    }

    private void look(Vector3d target) {
        var ref=actor();
        ref.getStore().getComponent(ref,HeadRotation.getComponentType()).setRotation(
            Rotation3f.lookAt(BlockHit.eye(ref.getStore(),ref),target));
    }

    private void aim() {
        test(animal.isValid() && animal.equals(live()),"One live animal");
        var store=animal.getStore();
        store.getComponent(animal,TransformComponent.getComponentType()).teleportPosition(new Vector3d(point));
        var box=store.getComponent(animal,BoundingBox.getComponentType()).getBoundingBox();
        look(new Vector3d(point).add(0,(box.min.y+box.max.y)/2,0));
        visitor.click("WildCarrier");
    }

    private Ref<EntityStore> bear(boolean large) {
        var plugin=NPCPlugin.get();
        var asset=ModelAsset.getAssetMap().getAsset("Bear_Grizzly");
        var model=Model.createScaledModel(asset,large ? asset.getMaxScale() : 1.0f);
        var entry=plugin.spawnEntity(actor().getStore(),plugin.getIndex("Bear_Grizzly"),
            new Vector3d(point),new Rotation3f(),model,null);
        test(entry!=null && entry.first().isValid(),"Spawn a bear at the chosen native scale");
        return entry.first();
    }

    private void oversized() {
        switch (step) {
            case 0 -> {
                animal=bear(true);
                serial=animal.getStore().getComponent(animal,UUIDComponent.getComponentType()).getUuid();
                var shell=new ItemStack(Pack.IRON);
                var bag=Pack.read(shell);
                test(bag.fit(new ItemStack("Stowage_Advanced_Creature_Carrier")),"Fit the larger carrier");
                hold(bag.write(shell));
                open();
            }
            case 5 -> visitor.click("Wilds");
            case 12 -> aim();
            case 20 -> {
                test(animal.isValid() && animal.equals(live()) && visitor.text("Notice").contains("too large"),
                    "A maximum-size bear would cross the release boundary");
                visitor.dismiss();
                animal.getStore().removeEntity(animal,RemoveReason.REMOVE);
                hot.clear();
            }
        }
    }

    private void spawn() {
        if ("Bear_Grizzly".equals(role())) animal=bear(false);
        else {
            var entry=NPCPlugin.get().spawnNPC(actor().getStore(),role(),null,new Vector3d(point),new Rotation3f());
            test(entry!=null && entry.first().isValid(),"Spawn " + role());
            animal=entry.first();
        }
        serial=animal.getStore().getComponent(animal,UUIDComponent.getComponentType()).getUuid();
        test(serials.add(serial),"New animal");
        var shell=new ItemStack(Pack.IRON).withMetadata("TrialAnimal",Codec.STRING,serial.toString());
        var bag=Pack.read(shell);
        test(bag!=null && bag.fit(new ItemStack(index<9 ? "Stowage_Creature_Carrier" : "Stowage_Advanced_Creature_Carrier")),
            "Fit the advertised grade");
        test(packs.add(bag.id()),"New pack");
        hold(bag.write(shell));
        open();
    }

    private void equip() {
        var store=animal.getStore();
        original=store.getComponent(animal,InventoryComponent.Armor.getComponentType());
        test(original==null || original.getInventory().isEmpty(),"Begin with a wild creature");
        var worn=new InventoryComponent.Armor((short)4);
        equipment=new ItemStack("Trial_Bag").withMetadata("TrialStrap",Codec.INTEGER,index+1);
        worn.getInventory().setItemStackForSlot(CHEST,equipment,false);
        store.putComponent(animal,InventoryComponent.Armor.getComponentType(),worn);
    }

    private void unequip() {
        test(animal.isValid() && visitor.text("Notice").contains("eligible"),"A worn add-on item prevents capture");
        var store=animal.getStore();
        var worn=store.getComponent(animal,InventoryComponent.Armor.getComponentType());
        test(equipment.equals(worn.getInventory().getItemStack(CHEST)),"Keep the same add-on item and strap");
        if (original==null) store.tryRemoveComponent(animal,InventoryComponent.Armor.getComponentType());
        else store.putComponent(animal,InventoryComponent.Armor.getComponentType(),original);
    }

    private void capture() {
        switch (step) {
            case 0 -> spawn();
            case 5 -> visitor.click("Wilds");
            case 11 -> { equip(); aim(); }
            case 18 -> unequip();
            case 24 -> aim();
            case 32 -> {
                test(visitor.text("Notice").contains("Carrying " + role().replace('_',' ')),"Issue receipt for " + role());
                test(!animal.isValid() && live()==null, "No animal left outside");
                visitor.dismiss();
            }
            case 39 -> test(PretendPlayer.placeHeld(actor(),new Vector3i(x(),Y,z()),RotationTuple.NONE),"Place the occupied pack");
            case 48 -> test(hot.isEmpty() && pockets.isEmpty() && live()==null && Wilds.intact(world,x(),Y,z(),false,role()),
                "Keep the only receipt on the ground");
        }
    }

    private void restore() {
        var items=Containers.stacks(pockets);
        test(items.size()==1 && hot.isEmpty(),"Recover exactly one pack");
        receipt=items.getFirst();
        var bag=Pack.read(receipt);
        test(bag!=null && packs.add(bag.id()),"One unique loaded pack");
        serial=UUID.fromString(receipt.getFromMetadataOrNull("TrialAnimal",Codec.STRING));
        test(serials.add(serial) && live()==null,"No parallel living copy");
        pockets.clear();
        hold(receipt);
        open();
    }

    private void putDown() {
        look(new Vector3d(X+.5,Y-.05,Z+.5));
        visitor.click("WildCarrier");
    }

    private void release() {
        switch (step) {
            case 0 -> {
                test(Wilds.intact(world,x(),Y,z(),false,role()),"Matching live archive on restart");
                visitor.open(StorePage.open(visitor.ref(),BlockModule.getBlockEntity(world,x(),Y,z())));
            }
            case 5 -> visitor.click("Lift");
            case 12 -> restore();
            case 17 -> visitor.click("Wilds");
            case 22 -> putDown();
            case 29 -> {
                animal=live();
                test(animal!=null && animal.isValid() && visitor.text("Notice").contains("Released " + role().replace('_',' ')),
                    "Restore original UUID and role");
                var npc=animal.getStore().getComponent(animal,NPCComponent.getComponentType());
                test(npc!=null && role().equals(npc.getRoleName()),"Correct species");
                test(Pack.read(hand()).id().equals(Pack.read(receipt).id()),"The original shell remains usable");
                visitor.dismiss();
            }
            case 35 -> { hold(receipt); open(); }
            case 40 -> visitor.click("Wilds");
            case 45 -> putDown();
            case 52 -> {
                test(visitor.text("Notice").contains("retired") && animal.isValid() && animal.equals(live()),
                    "Replaying the same receipt leaves just the original");
                visitor.dismiss();
                animal.getStore().removeEntity(animal,RemoveReason.REMOVE);
                hot.clear();
            }
        }
    }
}
