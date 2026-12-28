package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.system.WorldEventSystem;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.ExplosionConfig;
import com.hypixel.hytale.server.core.entity.ExplosionUtils;
import com.hypixel.hytale.server.core.event.events.ecs.EnvironmentBreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import java.util.HashMap;
import java.util.Map;
import org.bson.BsonDocument;
import org.joml.Vector3d;

/** Isolated native drops, including a break reaction that destroys the miner mid-call. */
record GlyphBreakTests(SelfTest test,World world,int x,int y,int z) {
    private static volatile GlyphBreakTests armed;

    static final class Reaction extends WorldEventSystem<EntityStore,EnvironmentBreakBlockEvent> {
        Reaction() { super(EnvironmentBreakBlockEvent.class); }
        @Override public void handle(Store<EntityStore> store,CommandBuffer<EntityStore> commands,
                                     EnvironmentBreakBlockEvent event) {
            var fixture=armed;
            if (fixture==null || store.getExternalData().getWorld()!=fixture.world ||
                !event.getTargetBlock().equals(fixture.x,fixture.y,fixture.z+1)) return;
            armed=null;
            var blast=ExplosionConfig.CODEC.decode(BsonDocument.parse("""
                {"DamageEntities":false,"DamageBlocks":true,"BlockDamageRadius":2,"BlockDropChance":1.0,
                 "ItemTool":{"Specs":[{"GatherType":"Benches","Power":2.5}]}}
                """),new com.hypixel.hytale.codec.ExtraInfo());
            ExplosionUtils.performExplosion(Damage.NULL_SOURCE,
                new Vector3d(fixture.x+.5,fixture.y+.5,fixture.z-.5),new Rotation3f(),blast,
                null,commands,fixture.world.getChunkStore().getStore());
        }
    }

    private Map<String,Integer> collect(int cx) {
        var items=new SimpleItemContainer((short)32);
        DroppedItems.collect(world,new Vector3d(cx-4,y-6,z-5),new Vector3d(cx+5,y+5,z+6),ContainerPort.of(items));
        var counts=new HashMap<String,Integer>();
        for (var item:Containers.stacks(items)) counts.merge(item.getItemId(),item.getQuantity(),Integer::sum);
        return counts;
    }

    void run() {
        int dock=x-14,press=x-12;
        test.place(dock,y,z,"Glyph_Disk_Dock",Direction.UP);
        test.place(press,y,z,"Glyph_Press",Direction.UP);
        test.place(x,y,z,"Glyph_Quarry_Rover",Direction.UP);
        test.place(x,y,z+1,"Soil_Dirt",Direction.UP);
        test.later(5,()->{
            var tray=GlyphNode.at(world,press,y,z).inventory();
            tray.setItemStackForSlot((short)0,new ItemStack("Glyph_Ink",4));
            tray.setItemStackForSlot((short)1,new ItemStack("Glyph_Paper",9));
            GlyphNode.at(world,dock,y,z).inventory().setItemStackForSlot((short)0,new ItemStack("Glyph_Disk"));
            var quarry=GlyphNode.at(world,x,y,z);
            quarry.inventory().setItemStackForSlot((short)0,new ItemStack("Soil_Dirt",64));
            quarry.save(world,"startup.lua","assert(turtle.dig()) print('finished')");
            armed=this;
            quarry.boot(world,null);
            test.later(4,()->{
                test.expect(BlockBreaking.shatter(world,dock,y,z) && BlockBreaking.shatter(world,press,y,z),
                    "Glyph / native break of stocked Dock and Press");
                test.later(5,()->{
                    var stock=collect(dock+1);
                    test.expect(stock.equals(Map.of("Glyph_Disk_Dock",1,"Glyph_Disk",1,"Glyph_Press",1,
                        "Glyph_Ink",4,"Glyph_Paper",9)),"Glyph / one shell apiece and complete Dock and Press contents / "+stock);
                });
            });
            test.when(()->armed==null || quarry.status().equals("Ready"),95,()->{
                boolean triggered=armed==null;
                armed=null;
                test.later(5,()->{
                    var items=collect(x);
                    test.expect(triggered && GlyphNode.at(world,x,y,z)==null && Blocks.isClear(Blocks.type(world,x,y,z+1)) &&
                        items.equals(Map.of("Glyph_Quarry_Rover",1,"Soil_Dirt",65)),
                        "Glyph / mining reaction drops one Rover, 64 cargo and one mined block / "+triggered+" / "+items+
                        " / "+quarry.status()+" "+quarry.screen().strip());
                    if (GlyphNode.at(world,x,y,z)==quarry) quarry.powerOff(world);
                });
            });
        });
    }
}
