package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.item.*;
import com.hytaleinfinite.api.world.*;
import com.hytaleinfinite.glyph.GlyphNode;
import java.util.HashMap;
import java.util.Map;
import org.joml.Vector3d;

/** One isolated lane with a blocked passenger, then a target that strikes back during the damage call. */
record GlyphEncounterTests(SelfTest test,World world,int x,int y,int z) {
    private record Hit(GlyphEncounterTests fixture,Ref<EntityStore> target) {}
    private static volatile Hit active;

    static final class Retaliation extends DamageEventSystem {
        @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getFilterDamageGroup(); }
        @Override public Query<EntityStore> getQuery() { return NPCComponent.getComponentType(); }
        @Override public void handle(int index,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer,Damage hit) {
            var pending=active;
            if (pending==null || chunk.getReferenceTo(index)!=pending.target) return;
            active=null;
            var f=pending.fixture;
            // The buffer drains before hurt returns. Never call the entity store while it is locked.
            buffer.run(s->BlockBreaking.shatter(f.world,f.x,f.y,f.z+1));
        }
    }

    void run(Runnable done) {
        var config=world.getWorldConfig();
        boolean frozen=config.isAllNPCFrozen();
        config.setIsAllNPCFrozen(true);
        for (int i=-1;i<=1;i++) for (int j=0;j<=2;j++) test.place(x+i,y-1,z+j,"Rock_Stone",Direction.UP);
        for (int i=-1;i<=1;i++) for (int j=1;j<=2;j++) if (i!=0 || j==2)
            test.place(x+i,y,z+j,"Rock_Stone",Direction.UP);
        test.place(x,y,z,"Glyph_Rover",Direction.UP);
        var rover=GlyphNode.at(world,x,y,z);
        rover.inventory().setItemStackForSlot((short)0,new ItemStack("Ingredient_Charcoal"));
        rover.inventory().setItemStackForSlot((short)1,new ItemStack("Weapon_Sword_Iron"));
        rover.inventory().setItemStackForSlot((short)2,new ItemStack("Glyph_Paper",12));
        var store=world.getEntityStore().getStore();
        var creature=NPCPlugin.get().spawnNPC(store,"Chicken",null,new Vector3d(x+.5,y+.02,z+1.5),new Rotation3f());
        if (creature==null) {
            config.setIsAllNPCFrozen(frozen);
            test.expect(false,"Glyph / push passenger spawned");
            done.run();
            return;
        }
        var bird=creature.first();
        Runnable finish=()->{
            active=null;
            if (bird.isValid()) store.removeEntity(bird,RemoveReason.REMOVE);
            config.setIsAllNPCFrozen(frozen);
            done.run();
        };
        test.later(8,()->{
            rover.save(world,"startup.lua","""
                assert(turtle.refuel() and turtle.select(2) and turtle.equipRight())
                local ok,why=turtle.forward()
                assert(not ok and why=="Movement obstructed",why)
                print("boxed")
                os.pullEvent("open")
                assert(turtle.forward())
                print("passed")
                os.pullEvent("fight")
                turtle.attack("right")
                print("returned")
                """);
            rover.boot(world,null);
            test.when(()->rover.screen().contains("boxed") || rover.status().equals("Ready"),140,()->{
                boolean stopped=rover.screen().contains("boxed") && rover.fuel()==80 && GlyphNode.at(world,x,y,z)==rover;
                test.expect(stopped,"Glyph / no sideways escape prevents a push without spending fuel / "+rover.screen());
                if (!stopped) { finish.run(); return; }
                test.place(x,y,z+2,"air",Direction.UP);
                rover.event("open");
                test.when(()->{
                    var moved=GlyphNode.at(world,x,y,z+1);
                    return moved!=null && moved.screen().contains("passed") || rover.status().equals("Ready");
                },100,()->{
                    var moved=GlyphNode.at(world,x,y,z+1);
                    var at=bird.isValid()?store.getComponent(bird,TransformComponent.getComponentType()).getPosition():null;
                    boolean pushed=moved!=null && moved.id()==rover.id() && moved.fuel()==79 && at!=null && at.z>=z+2;
                    test.expect(pushed,"Glyph / forward push clears the Rover footprint / "+at+" / "+rover.screen());
                    if (!pushed) { finish.run(); return; }
                    active=new Hit(this,bird);
                    moved.event("fight");
                    test.when(()->active==null || moved.screen().contains("returned"),110,()->test.later(5,()->{
                        var bag=new SimpleItemContainer((short)16);
                        DroppedItems.collect(world,new Vector3d(x-2,y-2,z-1),new Vector3d(x+3,y+4,z+4),ContainerPort.of(bag));
                        var items=new HashMap<String,Integer>();
                        for (var stack:Containers.stacks(bag)) items.merge(stack.getItemId(),stack.getQuantity(),Integer::sum);
                        test.expect(active==null && GlyphNode.at(world,x,y,z+1)==null &&
                            items.equals(Map.of("Glyph_Rover",1,"Glyph_Paper",12)),
                            "Glyph / NPC retaliation breaks the attacking Rover and drops its cargo once / "+items+" / "+moved.screen());
                        finish.run();
                    }));
                });
            });
        });
    }
}
