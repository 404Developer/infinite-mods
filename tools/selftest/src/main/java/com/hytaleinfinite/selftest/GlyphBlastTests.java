package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import org.joml.Vector3d;

/** Trigger the retail NPC action while the livestock fixture holds NPC movement still. */
record GlyphBlastTests(SelfTest test,World world,int x,int y,int z) {
    void run() {
        blast(x,"Goblin_Lobber","Root_NPC_Goblin_Lobber_Explode","Soil_Dirt");
        blast(x+12,"Void_Spawn_Entombed","Root_NPC_Void_Spawn_Entombed_BreakFree","Rock_Stone");
    }

    private void blast(int cx,String role,String action,String control) {
        test.place(cx,y-1,z,"Rock_Stone",Direction.UP);
        test.place(cx-1,y,z,"Glyph_Rover",Direction.UP);
        test.place(cx+1,y,z,"Glyph_Gilded_Rover",Direction.UP);
        test.place(cx,y,z+1,control,Direction.UP);
        var ordinary=GlyphNode.at(world,cx-1,y,z);
        var gilded=GlyphNode.at(world,cx+1,y,z);
        ordinary.save(world,"safe","steel");
        gilded.save(world,"safe","gold");
        var store=world.getEntityStore().getStore();
        var spawned=NPCPlugin.get().spawnNPC(store,role,null,new Vector3d(cx+.5,y+.05,z+.5),new Rotation3f());
        if (!test.expect(spawned!=null,"Glyph / spawn "+role)) return;
        var npc=spawned.first();
        test.later(6,()->{
            var type=InteractionType.Primary;
            var root=RootInteraction.getAssetMap().getAsset(action);
            boolean[] started={false};
            store.forEachChunk(NPCComponent.getComponentType(),(chunk,commands)->{
                for (int i=0;i<chunk.size();i++) if (npc.equals(chunk.getReferenceTo(i))) {
                    var manager=chunk.getComponent(i,InteractionModule.get().getInteractionManagerComponent());
                    if (manager==null || root==null) continue;
                    var ctx=InteractionContext.forInteraction(manager,npc,type,commands);
                    started[0]=manager.tryStartChain(npc,commands,type,ctx,root);
                }
            });
            test.when(()->Blocks.isClear(Blocks.type(world,cx,y,z+1)),125,()->test.later(3,()->{
                boolean gone=Blocks.isClear(Blocks.type(world,cx,y,z+1));
                var a=GlyphNode.at(world,cx-1,y,z);
                var b=GlyphNode.at(world,cx+1,y,z);
                test.expect(started[0] && gone && a==ordinary && b==gilded && "steel".equals(a.file("safe")) &&
                    "gold".equals(b.file("safe")),"Glyph / "+role+" breaks "+control+" but leaves both Rover drives / "+
                        started[0]+" / "+gone+" / "+(a==ordinary)+" / "+(b==gilded));
                if (npc.isValid()) store.removeEntity(npc,RemoveReason.REMOVE);
            }));
        });
    }
}
