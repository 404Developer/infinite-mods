package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.block.BlockEntity;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import org.bson.BsonDocument;

/** A restored panel from a 2 by 2 wall must reconcile its missing neighbours on its own. */
record GlyphPanelTests(SelfTest test,World world,int x,int y,int z) {
    @SuppressWarnings("unchecked")
    private void restore(int px,int pz,String kind,int oldIndex,int rotation) {
        var components=ChunkStore.REGISTRY.newHolder();
        var glyph=(ComponentType<ChunkStore,GlyphNode>)ChunkStore.REGISTRY.getData().getComponentType("GlyphNode");
        var saved=BsonDocument.parse("""
            {"Kind":"%s","PanelLayout":%d,"PanelScale":2,"Screen":"earlier"}
            """.formatted(kind,22*64+oldIndex));
        components.addComponent(glyph,GlyphNode.CODEC.decode(saved,new ExtraInfo()));
        var section=Blocks.sectionRef(world,px,y,pz);
        var store=world.getChunkStore().getStore();
        var type=BlockType.getAssetMap().getAsset("Glyph_"+kind);
        var id=BlockType.getAssetMap().getIndex("Glyph_"+kind);
        BlockOperations.setBlock(world.getChunkStore(),section,px,y,pz,id,type,rotation,0,
            SetBlockSettings.NO_SEND_PARTICLES|SetBlockSettings.NO_UPDATE_STATE);
        BlockEntity.setBlockEntity(store,section,store.getComponent(section,BlockComponentSection.getComponentType()),
            px,y,pz,type,rotation,components);
    }

    void run() {
        int mask=0;
        for (var rot:RotationTuple.VALUES) {
            if (Direction.UP.toWorld(rot)!=Direction.UP) continue;
            int i=switch (Direction.SOUTH.toWorld(rot)) {
                case NORTH -> 0;
                case EAST -> 1;
                case SOUTH -> 2;
                default -> 3;
            };
            if ((mask & 1<<i)!=0) continue;
            mask|=1<<i;
            restore(x+i*2,z,"Display",i,rot.index());
            restore(x+i*2,z+3,"Gilded_Display",i,rot.index());
        }
        boolean all=mask==15;
        test.later(7,()->{
            boolean ok=all;
            for (int i=0;i<4;i++) for (int dz:new int[]{0,3}) {
                var node=GlyphNode.at(world,x+i*2,y,z+dz);
                if (node==null) { ok=false; continue; }
                var saved=GlyphNode.CODEC.encode(node,new ExtraInfo()).asDocument();
                ok&=saved.getNumber("PanelLayout").intValue()==11*64 &&
                    node.screen().equals("       \n".repeat(4)+"       ");
            }
            test.expect(ok,"Glyph / both Display models reject orphan wall dimensions in every horizontal orientation");
        });
    }
}
