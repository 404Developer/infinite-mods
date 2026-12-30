package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.stowage.Pack;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.selftest.TrailTests.*;

/** A separate deck for native proximity pickup, equipped shortcuts and edited nested cargo. */
final class TrailGear {
    // Expectations are independent of the production config reader.
    static final boolean LIMIT = Boolean.getBoolean("infinite.test.packLimit");
    static final boolean SLOW = Boolean.getBoolean("infinite.test.slowPacks");
    private static final short BODY=(short)ItemArmorSlot.Chest.getValue();
    private static final Vector3i TRIAL=new Vector3i(X+6,Y,Z+11);
    private static boolean refuse;
    static final class Veto extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Veto() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer, PlaceBlockEvent event) {
            if (refuse && TRIAL.equals(event.getTargetBlock())) event.setCancelled(true);
        }
    }

    private final TrailTests t;
    private final PretendPlayer a;
    private Ref<EntityStore> one, two, target, loose;
    private ItemStack first, second, weapon, spare, nested;
    private float normal;
    private MachinePermissions.Registration claim;

    TrailGear(TrailTests trail) { t=trail; a=t.player; }
    private void test(boolean ok,String name) { t.test(ok,name+" / "+a.text("Notice")); }
    private MovementSettings movement() {
        return t.actor().getStore().getComponent(t.actor(),MovementManager.getComponentType()).getSettings();
    }
    private void speed(float factor) {
        float actual=movement().forwardRunSpeedMultiplier;
        test(Math.abs(actual-normal*factor)<.0001,"Speed "+actual+" expected "+normal*factor);
    }
    private long carried(ItemStack item) {
        return java.util.stream.Stream.of(t.pockets,t.bar,t.armour)
            .flatMap(c -> Containers.stacks(c).stream()).filter(item::equals).count();
    }
    private ItemStack bag(String role, int bars) {
        var shell=new ItemStack(Pack.IRON);
        var pack=Pack.read(shell);
        if (role!=null) test(pack.fit(new ItemStack("Stowage_"+role)),"Fit "+role);
        if (bars>0) pack.items().setItemStackForSlot((short)0,new ItemStack(IRON,bars),false);
        return pack.write(shell);
    }
    private Ref<EntityStore> drop(int dx, int dz, ItemStack stack) {
        var ref=t.drop(dx,dz,stack);
        ref.getStore().getComponent(ref,ItemComponent.getComponentType()).setPickupDelay(0);
        return ref;
    }
    private void wear(ItemStack shell) {
        test(t.armour.addItemStackToSlot(BODY,shell,true,true).succeeded() && shell.equals(worn()),"Wear "+shell.getItemId());
    }
    private ItemStack worn() { return t.armour.getItemStack(BODY); }

    private void equip() {
        test(t.armour.addItemStackToSlot(BODY,new ItemStack("Armor_Iron_Chest"),true,true).succeeded(),"Equip breastplate");
        var shell=new ItemStack(Pack.IRON);
        var pack=Pack.read(shell);
        test(pack.fit(new ItemStack("Stowage_Advanced_Tool_Selector")),"Fit weapon selector");
        weapon=new ItemStack("Weapon_Sword_Iron").withDurability(17);
        spare=new ItemStack("Weapon_Sword_Crude").withDurability(12);
        pack.items().setItemStackForSlot((short)0,spare,false);
        pack.items().setItemStackForSlot((short)1,weapon,false);
        pack.items().setItemStackForSlot((short)2,weapon,false);
        test(pack.protect(1),"Protect earlier copy");
        var ready=pack.write(shell);
        test(!t.armour.addItemStackToSlot(BODY,ready,true,true).succeeded() && "Armor_Iron_Chest".equals(worn().getItemId()),
            "Occupied chest slot keeps ordinary armour");
        t.armour.clear();
        wear(ready);
        t.put(1,weapon);
        t.select(6);
        t.open();
    }

    private void compareWeapons() {
        var primary = worn();
        var shell = new ItemStack(Pack.IRON);
        var reserve = Pack.read(shell);
        test(reserve.fit(new ItemStack("Stowage_Tool_Selector")), "Fit an unfiltered second selector");
        var fresh = weapon.withDurability(35);
        reserve.items().setItemStackForSlot((short)0,spare,false);
        reserve.items().setItemStackForSlot((short)1,weapon,false);
        reserve.items().setItemStackForSlot((short)2,fresh,false);
        reserve.items().setItemStackForSlot((short)3,fresh,false);
        t.pockets.setItemStackForSlot((short)0,reserve.write(shell),false);
        t.put(6,spare);
        aim(true);
        var changed = t.pockets.getItemStack((short)0);
        var stored = Pack.read(changed).items();
        test(fresh.equals(t.get(6)) && primary.equals(worn()) && spare.equals(stored.getItemStack((short)0))
            && weapon.equals(stored.getItemStack((short)1)) && spare.equals(stored.getItemStack((short)2))
            && fresh.equals(stored.getItemStack((short)3)),
            "Without samples, choose the stronger weapon, then condition and the earliest equal slot");
        aim(true);
        test(changed==t.pockets.getItemStack((short)0) && fresh.equals(t.get(6)) && primary.equals(worn()),
            "Equal damage and condition keep the equipped sword without a rewrite");
    }

    private void aim(boolean automatic) {
        var actor=t.actor();
        var store=actor.getStore();
        var p=new Vector3d(X+4.5,Y+.05,Z+9.5);
        target.getStore().getComponent(target,TransformComponent.getComponentType()).teleportPosition(p);
        var eye=BlockHit.eye(store,actor);
        store.getComponent(actor,HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(eye,new Vector3d(p).add(0,.32,0)));
        test(target.equals(TargetUtil.getTargetEntity(actor,6,store)),"Server ray hit creature");
        if (automatic) {
            StowageMouse.press(a,null,target,true);
            return;
        }
        a.input("Stowage_Select_Tool",InputActionTrigger.Started);
        a.input("Stowage_Select_Tool",InputActionTrigger.Completed);
    }

    private void add(int n) {
        test(t.pockets.addItemStackToSlot((short)0,new ItemStack(IRON,n),true,true).succeeded(),"Add "+n+" iron");
    }
    private void inside(ItemStack shell,int bars) {
        var outer=Pack.read(shell);
        test(outer!=null && outer.total(new ItemStack(IRON))==1,"Parent keeps only seed bar");
        var child=Pack.read(outer.items().getItemStack((short)1));
        test(child!=null && child.total(new ItemStack(IRON))==bars,"Child has "+bars+" bars");
    }
    private int placedBars() {
        var at=t.port(16,11);
        var stack=at==null?null:at.extract(99,s->IRON.equals(s.getItemId()),true);
        return ItemStack.isEmpty(stack)?0:stack.getQuantity();
    }

    void play(int step) {
        switch (step) {
            case 0 -> {
                t.clear();
                t.base(3,9,5,5);
                t.stand(4,12);
                for(int i=0;i<4;i++) t.put(i,bag(null,i+1));
                normal=movement().forwardRunSpeedMultiplier;
                test(normal>0,"Non-zero run speed");
                movement().forwardRunSpeedMultiplier=normal*1.25f;
                first=bag(null,6);
                second=bag(null,7);
                one=drop(4,12,first);
                two=drop(4,12,second);
            }
            case 22 -> {
                speed(!SLOW ? 1.25f : LIMIT ? 1f : .75f);
                if (LIMIT) {
                    test(one.isValid() && two.isValid() && first.equals(t.loose(one)) && second.equals(t.loose(two)),
                        "Walking onto a fifth pack leaves both drops intact");
                } else {
                    test(!one.isValid() && !two.isValid() && carried(first)==1 && carried(second)==1,
                        "No limit accepts a fifth and sixth pack exactly once");
                }
                movement().forwardRunSpeedMultiplier=normal*1.5f;
                t.put(3,ItemStack.EMPTY);
            }
            case 45 -> {
                speed(!SLOW ? 1.5f : LIMIT ? 1.2f : 1.05f);
                if (LIMIT) test(one.isValid()!=two.isValid() && carried(first)+carried(second)==1,
                    "One space accepts exactly one arrival");
                else test(carried(first)==1 && carried(second)==1,"Both arrivals remain paid");
                t.put(0,ItemStack.EMPTY);
            }
            case 70 -> {
                test(!one.isValid() && !two.isValid() && carried(first)==1 && carried(second)==1,"Both original packs collected once");
                speed(SLOW ? 1.2f : 1.5f);
                t.clear();
            }
            case 85 -> {
                speed(1.5f);
                movement().forwardRunSpeedMultiplier=normal;
                equip();
            }
            case 89 -> a.click("Rig");
            case 93 -> a.click("Belt",1,false);
            case 97 -> a.dismiss();
            case 101 -> {
                test(weapon.equals(t.get(1)),"Sample without debit");
                t.put(6,new ItemStack(COPPER,2));
                var point=new Vector3d(X+4.5,Y+.05,Z+9.5);
                var mob=NPCPlugin.get().spawnNPC(t.actor().getStore(),"Chicken",null,point,new Rotation3f());
                test(mob!=null,"Spawn passive aim target");
                target=mob.first();
            }
            case 106 -> aim(false);
            case 111 -> {
                test(new ItemStack(COPPER,2).equals(t.get(6)),"Weapon shortcut refuses ordinary cargo in selected slot");
                t.put(6,spare);
                aim(true);
            }
            case 116 -> {
                var cargo=Pack.read(worn()).items();
                test(weapon.equals(t.get(6)) && weapon.equals(t.get(1)) && weapon.equals(cargo.getItemStack((short)1))
                    && spare.equals(cargo.getItemStack((short)2)) && spare.equals(cargo.getItemStack((short)0)),
                    "Swap the allowed sword into active slot seven with both durabilities and protection intact");
                compareWeapons();
                target.getStore().removeEntity(target,RemoveReason.REMOVE);
                t.clear();
                t.put(0,bag("Nesting",1));
                t.put(1,bag("Pickup",2));
                t.put(2,new ItemStack("Stowage_Pickup"));
                t.open();
            }
            case 121 -> a.click("Belt",1,false);
            case 125 -> a.click("Belt",2,false);
            case 129 -> a.click("Rig");
            case 133 -> a.click("RigOrder");
            case 137 -> a.dismiss();
            case 141 -> {
                test(ItemStack.isEmpty(t.get(1)) && ItemStack.isEmpty(t.get(2)),"Install child and matching pickup");
                inside(t.get(0),2);
                t.pockets.setItemStackForSlot((short)0,new ItemStack(IRON,3),false);
                add(2);
                add(4);
            }
            case 151 -> {
                test(new ItemStack(IRON,3).equals(t.pockets.getItemStack((short)0)),"Only new units leave ordinary storage");
                inside(t.get(0),8);
                nested=t.get(0);
                add(3);
                // Interrupt the queued edit with a different native stack occupying the same slot.
                t.pockets.setItemStackForSlot((short)0,new ItemStack(COPPER,1),false);
                t.pockets.setItemStackForSlot((short)1,new ItemStack(IRON,6),false);
            }
            case 159 -> {
                test(nested.equals(t.get(0)) && new ItemStack(IRON,6).equals(t.pockets.getItemStack((short)1)),
                    "A moved storage stack cancels the pending edit");
                t.stand(6,13);
                refuse=true;
                try {
                    test(!PretendPlayer.placeHeld(t.actor(),new Vector3i(TRIAL),RotationTuple.NONE),"Veto native placement");
                } finally { refuse=false; }
            }
            case 166 -> {
                test(nested.equals(t.get(0)) && carried(nested)==1 && t.port(6,11)==null,"No ghost or second pack on refusal");
                t.place(6,11);
            }
            case 174 -> {
                test(carried(nested)==0 && t.port(6,11)!=null,"Retry pays once");
                t.open(6,11);
            }
            case 178 -> a.click("Lift");
            case 183 -> {
                test(carried(nested)==1 && t.port(6,11)==null,"Lift returns original parent with one child");
                t.clear();
                t.base(10,11,8,1);
                t.stand(10,11);
                wear(bag("Magnet",0));
                loose=drop(16,11,new ItemStack(IRON,4));
            }
            case 206 -> {
                test(loose.isValid(),"Ordinary magnet out of range");
                t.armour.clear();
                wear(bag("Advanced_Magnet",0));
                claim=MachinePermissions.register(c->c.world()==t.world && c.x()==X+16 && c.z()==Z+11
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            }
            case 226 -> {
                claim.close();
                test(loose.isValid() && Pack.read(worn()).total(new ItemStack(IRON))==0,"Worn magnet honours source claim");
                t.open();
            }
            case 246 -> {
                test(!loose.isValid() && Pack.read(worn()).total(new ItemStack(IRON))==4,"Worn advanced magnet reaches six blocks");
                test(a.hasPage(),"A successful magnet edit keeps its own pack page open");
                t.clear();
                t.stand(13,11);
                t.put(0,bag("Pickup",1));
                t.place(16,11);
            }
            case 253 -> {
                test(!a.hasPage(),"A replacement pack closes the old page");
                t.stand(10,11);
                loose=drop(17,11,new ItemStack(IRON,3));
            }
            case 278 -> {
                test(!loose.isValid() && placedBars()==4,"Placed contact pickup takes matching units");
                loose=drop(17,11,new ItemStack(COPPER,2));
            }
            case 301 -> {
                test(loose.isValid() && placedBars()==4,"Placed contact pickup refuses non-matching cargo");
                loose.getStore().removeEntity(loose,RemoveReason.REMOVE);
                t.clear();
                t.put(0,bag(null,1));
                t.put(1,bag("Pickup",2));
                for (int i=2; i<t.bar.getCapacity(); i++) t.put(i,new ItemStack(COPPER,25));
                for (short i=0; i<t.pockets.getCapacity(); i++)
                    t.pockets.setItemStackForSlot(i,new ItemStack(COPPER,25),false);
                loose=drop(10,11,new ItemStack(IRON,3));
            }
            case 326 -> {
                test(!loose.isValid() && Pack.read(t.get(0)).total(new ItemStack(IRON))==1
                    && Pack.read(t.get(1)).total(new ItemStack(IRON))==5,
                    "A second pack collects matching items even when all ordinary slots are full");
                t.clear();
                t.put(0,bag(null,1));
                t.put(1,bag("Advanced_Magnet",2));
                t.stand(17,11);
                loose=drop(11,11,new ItemStack(IRON,3));
            }
            case 349 -> {
                test(!loose.isValid() && Pack.read(t.get(0)).total(new ItemStack(IRON))==1
                    && Pack.read(t.get(1)).total(new ItemStack(IRON))==5 && placedBars()==4,
                    "A second pack's magnet can take a drop beyond contact range exactly once");
                t.clear();
            }
        }
    }

    void verify() { test(placedBars()==4,"Matching pickup contents survive restart"); }
}
