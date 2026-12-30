package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.Set;
import java.util.UUID;
import org.joml.Vector3d;

import static com.hytaleinfinite.selftest.TrailTests.*;

/** Move the actual shell during holder transitions. Sign out while editing a second pack's child. */
final class TrailJourney {
    private static final int ID=853, DX=20, DZ=18;
    private static final String ADMIN="stowage.wilds.recover";
    private static volatile TrailJourney watching;
    private final TrailTests t;
    private PretendPlayer visitor;
    private ItemContainer bar;
    private boolean joined, releasing;
    private UUID serial;
    private ItemStack empty, ticket, parent;
    private MachinePermissions.Registration claim;

    TrailJourney(TrailTests trail) { t=trail; }
    private void test(boolean ok,String name) { t.test(ok,"Traveller / "+name+" / "+visitor.text("Notice")); }

    static final class Interrupt extends RefSystem<EntityStore> {
        @Override public Query<EntityStore> getQuery() { return NPCComponent.getComponentType(); }
        private void intercept(Ref<EntityStore> ref, Store<EntityStore> store, boolean load) {
            var visit=watching;
            if (visit==null || visit.releasing!=load || store.getExternalData().getWorld()!=visit.t.world) return;
            var id=store.getComponent(ref,UUIDComponent.getComponentType());
            if (id==null || !visit.serial.equals(id.getUuid())) return;
            watching=null;
            visit.move(0,1);
        }
        @Override public void onEntityAdded(Ref<EntityStore> ref, AddReason why, Store<EntityStore> store, CommandBuffer<EntityStore> buffer) {
            if (why==AddReason.LOAD) intercept(ref,store,true);
        }
        @Override public void onEntityRemove(Ref<EntityStore> ref, RemoveReason why, Store<EntityStore> store, CommandBuffer<EntityStore> buffer) {
            if (why==RemoveReason.UNLOAD) intercept(ref,store,false);
        }
    }

    private void join() {
        visitor=new PretendPlayer(ID);
        visitor.join();
        joined=false;
    }
    private Ref<EntityStore> actor() { return visitor.ref().getReference(); }
    private Ref<EntityStore> pig() { return t.world.getEntityStore().getRefFromUUID(serial); }
    private void select(int n) {
        var who=actor();
        var hot=who.getStore().getComponent(who,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)n,who,who.getStore());
        bar=hot.getInventory();
    }
    private ItemStack get(int n) { return bar.getItemStack((short)n); }
    private void put(int n, ItemStack stack) { bar.setItemStackForSlot((short)n,stack,false); }
    private void move(int from, int to) {
        var stack=get(from);
        test(!ItemStack.isEmpty(stack) && ItemStack.isEmpty(get(to)),"Free transfer slot");
        put(from,ItemStack.EMPTY);
        put(to,stack);
    }
    private void open(int slot) {
        select(slot);
        var page=StorePage.carried(t.world,visitor.ref());
        test(page!=null,"Access carried shell");
        visitor.open(page);
    }
    private void look(Vector3d p) {
        var ref=actor();
        var store=ref.getStore();
        store.getComponent(ref,HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(BlockHit.eye(store,ref),p));
    }
    private void aim() {
        var at=new Vector3d(X+DX+.5,Y+.05,Z+DZ+.5);
        var ref=pig();
        test(ref!=null && ref.isValid(),"Live pig");
        ref.getStore().getComponent(ref,TransformComponent.getComponentType()).teleportPosition(at);
        look(new Vector3d(at).add(0,.5,0));
    }
    private void setup() {
        test(joined,"Connected");
        visitor.keepUp(true);
        Player.setGameMode(actor(),GameMode.Adventure,actor().getStore());
        visitor.stand(X+DX+.5,Y,Z+DZ+3.5);
        select(0);
        bar.clear();
        var shell=new ItemStack(Pack.IRON);
        var carrier=Pack.read(shell);
        test(carrier.fit(new ItemStack("Stowage_Creature_Carrier")),"Fit ordinary carrier");
        empty=carrier.write(shell);
        put(0,empty);
        var pack=Pack.read(shell);
        test(pack.fit(new ItemStack("Stowage_Nesting")),"Fit traveller's outer pack");
        put(2,pack.write(shell));
        put(3,new ItemStack(Pack.FIELD));
        put(4,new ItemStack(COPPER,13));
        var animal=NPCPlugin.get().spawnNPC(actor().getStore(),"Pig",null,new Vector3d(X+DX+.5,Y+.05,Z+DZ+.5),new Rotation3f());
        test(animal!=null,"Spawn eligible pig");
        serial=actor().getStore().getComponent(animal.first(),UUIDComponent.getComponentType()).getUuid();
        open(0);
    }

    // A JSON player save narrows small long masks to integers. Compare the validated,
    // re-encoded native shells, including the nested one, without mutating inventory.
    private ItemStack canonical(ItemStack shell) {
        var pack=Pack.read(shell);
        test(pack!=null,"Readable saved pack");
        var child=pack.items().getItemStack((short)0);
        if (Pack.read(child)!=null) pack.items().setItemStackForSlot((short)0,canonical(child),false);
        return pack.write(shell);
    }

    private void inspect() {
        test(ticket.equals(canonical(get(0))) && parent.equals(canonical(get(2))) && ItemStack.isEmpty(get(3))
            && ItemStack.isEmpty(get(4)) && pig()==null,"One ticket and original edited parent survive");
        var outer=Pack.read(get(2));
        var child=Pack.read(outer.items().getItemStack((short)0));
        test(child!=null && child.total(new ItemStack(COPPER))==13,"One child still owns the payment");
        int copies=0;
        for(var type:InventoryComponent.EVERYTHING) {
            var section=actor().getStore().getComponent(actor(),type);
            if (section==null) continue;
            for(var stack:Containers.stacks(section.getInventory())) if (Pack.read(stack)!=null) copies++;
        }
        test(copies==2,"Exactly two top-level bags");
    }

    void play(int step) {
        if (step>0 && visitor!=null && !joined) joined=visitor.hasJoined();
        switch (step) {
            case 0 -> {
                join();
                t.base(DX-1,DZ-1,3,5);
            }
            case 85 -> setup();
            case 92 -> visitor.click("Wilds");
            case 97 -> {
                aim();
                watching=this;
                visitor.click("WildCarrier");
            }
            case 103 -> {
                test(watching==null && empty.equals(get(1)) && ItemStack.isEmpty(get(0)) && pig()!=null,
                    "Interrupted capture rolls back to the original live UUID");
                visitor.dismiss();
                move(1,0);
            }
            case 109 -> open(0);
            case 115 -> visitor.click("Wilds");
            case 120 -> { aim(); visitor.click("WildCarrier"); }
            case 126 -> {
                ticket=get(0);
                test(pig()==null && !ticket.equals(empty) && Pack.read(ticket)!=null,"Retry reserves exactly one animal");
                visitor.dismiss();
            }
            case 132 -> open(2);
            case 137 -> visitor.click("Belt",3,false);
            case 142 -> visitor.click("Cargo",0,true);
            case 147 -> visitor.click("Belt",4,false);
            case 153 -> {
                parent=get(2);
                inspect();
                visitor.keepUp(false);
                visitor.disconnect();
            }
            case 194 -> {
                test(visitor.ref()==null,"Keeper disconnected with the child editor open");
                join();
            }
            case 280 -> {
                test(joined,"Keeper rejoined");
                visitor.keepUp(true);
                visitor.stand(X+DX+.5,Y,Z+DZ+3.5);
                select(0);
                inspect();
                ticket=get(0);
                parent=get(2);
                open(0);
            }
            case 286 -> visitor.click("Wilds");
            case 291 -> {
                releasing=true;
                watching=this;
                look(new Vector3d(X+DX+.5,Y-.05,Z+DZ+.5));
                visitor.click("WildCarrier");
            }
            case 297 -> {
                test(watching==null && ticket.equals(get(1)) && ItemStack.isEmpty(get(0)) && pig()!=null,
                    "Release interrupted after entity load leaves one live pig and a retired receipt");
                visitor.dismiss();
                move(1,0);
            }
            case 303 -> open(0);
            case 308 -> visitor.click("Wilds");
            case 313 -> visitor.click("WildCarrier");
            case 318 -> {
                test(visitor.text("Notice").contains("retired") && ticket.equals(get(0)),"Normal replay refused");
                PermissionsModule.get().addUserPermission(visitor.ref().getUuid(),Set.of(ADMIN));
                claim=MachinePermissions.register(c->c.world()==t.world && c.kind()==MachinePermissions.Kind.USE
                    && visitor.ref().getUuid().equals(c.builder())?MachinePermissions.Decision.DENY:MachinePermissions.Decision.PASS);
                aim();
                visitor.click("WildRetire");
            }
            case 323 -> { aim(); visitor.click("WildRetire"); }
            case 328 -> {
                claim.close();
                test(ticket.equals(get(0)) && pig()!=null,"Claims still apply to live identity confirmation");
                aim();
                visitor.click("WildRetire");
            }
            case 333 -> { aim(); visitor.click("WildRetire"); }
            case 339 -> {
                PermissionsModule.get().removeUserPermission(visitor.ref().getUuid(),Set.of(ADMIN));
                test(empty.equals(get(0)) && pig()!=null && parent.equals(get(2)),"Operator retires only the confirmed live receipt");
                visitor.dismiss();
                actor().getStore().removeEntity(pig(),RemoveReason.REMOVE);
            }
            case 347 -> visitor.disconnect();
        }
    }
}
