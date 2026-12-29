package com.hytaleinfinite.lattice;

import com.hypixel.hytale.builtin.adventure.farming.states.CoopBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.builtin.adventure.teleporter.component.Teleporter;
import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.blocktrack.TrackedPlacement;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import org.bson.BsonDocument;
import org.bson.BsonValue;

/** Native components with a known lifecycle. Never copy a live window, a spawn
 * reference or a warp registration into a cell. */
final class SpatialNative {
    private SpatialNative() {}

    // Close a real native inventory through the window manager before
    // detaching it. Reject stale or unrelated handles instead of clearing
    // the map and leaving a player with access to the old inventory.
    static boolean closeChest(World w,int x,int y,int z) {
        var type=com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock.getComponentType();
        var box=BlockEntities.get(type,w,x,y,z);
        if (box==null) return false;
        var store=w.getEntityStore().getStore();
        for (var entry:new java.util.ArrayList<>(box.getWindows().entrySet())) {
            var window=entry.getValue();
            var player=window==null ? null : window.getPlayerRef();
            var ref=player==null ? null : player.getReference();
            if (ref==null || !ref.isValid() || ref.getStore()!=store || !player.getUuid().equals(entry.getKey())) return false;
            var body=store.getComponent(ref,com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
            if (body==null || body.getWindowManager().getWindow(window.getId())!=window) return false;
            body.getWindowManager().closeWindow(ref,window.getId(),store);
        }
        return box.getWindows().isEmpty() && BlockEntities.get(type,w,x,y,z)==box
            && (!"OpenWindow".equals(Blocks.state(w,x,y,z)) || Blocks.setState(w,x,y,z,"CloseWindow"));
    }

    static boolean supported(BlockType block) {
        if (block.getBlockEntity()==null) return false;
        int count=block.getBlockEntity().getArchetype().count();
        return count==1 && (Blocks.template(block,TilledSoilBlock.getComponentType())!=null || Blocks.template(block,PaintLayer.type)!=null)
            || count==2 && Blocks.template(block,BenchBlock.getComponentType())!=null
                && Blocks.template(block,ProcessingBenchBlock.getComponentType())!=null;
    }

    static boolean shell(BlockType block) {
        if (block.getBlockEntity()==null) return false;
        int count=block.getBlockEntity().getArchetype().count();
        return count==1 && Blocks.template(block,CoopBlock.getComponentType())!=null
            || count==2 && Blocks.template(block,Teleporter.getComponentType())!=null
                && Blocks.template(block,TrackedPlacement.getComponentType())!=null;
    }

    static boolean pristine(World world,int x,int y,int z,BlockType block) {
        if (!shell(block)) return false;
        var ref=BlockModule.getBlockEntity(world,x,y,z);
        if (ref==null || !ref.isValid()
                || ref.getStore().getArchetype(ref).count()!=block.getBlockEntity().getArchetype().count()+1) return false;
        var info=new ExtraInfo();
        var coop=BlockEntities.get(CoopBlock.getComponentType(),world,x,y,z);
        if (coop!=null) {
            var data=CoopBlock.CODEC.encode(coop,info).asDocument();
            return data.getArray("Residents").isEmpty() && data.getDocument("Storage").getDocument("Items").isEmpty()
                && coop.getCoopAsset()==Blocks.template(block,CoopBlock.getComponentType()).getCoopAsset();
        }
        var gate=BlockEntities.get(Teleporter.getComponentType(),world,x,y,z);
        var tracking=BlockEntities.get(TrackedPlacement.getComponentType(),world,x,y,z);
        return gate!=null && tracking!=null && !gate.hasOwnedWarp()
            && Teleporter.CODEC.encode(gate,info).equals(Teleporter.CODEC.encode(Blocks.template(block,Teleporter.getComponentType()),info))
            && TrackedPlacement.CODEC.encode(tracking,info).equals(
                TrackedPlacement.CODEC.encode(new TrackedPlacement(Blocks.withoutState(block).getId()),info));
    }

    static BsonDocument capture(World world,long pos,BlockType block) throws SpatialCargo.Pinned {
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        var ref=BlockModule.getBlockEntity(world,x,y,z);
        if (ref==null || !ref.isValid() || Blocks.origin(world,x,y,z)!=pos
                || ref.getStore().getArchetype(ref).count()!=block.getBlockEntity().getArchetype().count()+1)
            throw new SpatialCargo.Pinned();
        var info=new ExtraInfo();
        var paint=PaintLayer.at(world,x,y,z);
        if (paint!=null) return new BsonDocument("Paint",PaintLayer.CODEC.encode(paint,info));
        var soil=BlockEntities.get(TilledSoilBlock.getComponentType(),world,x,y,z);
        if (soil!=null) return new BsonDocument("Soil",TilledSoilBlock.CODEC.encode(soil,info));
        var bench=BlockEntities.get(BenchBlock.getComponentType(),world,x,y,z);
        var processing=BlockEntities.get(ProcessingBenchBlock.getComponentType(),world,x,y,z);
        if (bench==null || processing==null || !bench.getWindows().isEmpty() || processing.getItemContainer()==null)
            throw new SpatialCargo.Pinned();
        return encode(bench,processing,info);
    }

    private static BsonDocument encode(BenchBlock bench,ProcessingBenchBlock processing,ExtraInfo info) {
        return new BsonDocument("Bench",BenchBlock.CODEC.encode(bench,info))
            .append("Processing",ProcessingBenchBlock.CODEC.encode(processing,info));
    }

    static boolean matches(BlockType block,BsonValue state) {
        if (!state.isDocument()) return false;
        var data=state.asDocument();
        var info=new ExtraInfo();
        if (Blocks.template(block,PaintLayer.type)!=null) {
            if (data.size()!=1 || !data.containsKey("Paint")) return false;
            var paint=PaintLayer.CODEC.decode(data.get("Paint"),info);
            return paint!=null && PaintLayer.CODEC.encode(paint,info).equals(data.get("Paint"));
        }
        if (Blocks.template(block,TilledSoilBlock.getComponentType())!=null) {
            if (data.size()!=1 || !data.containsKey("Soil")) return false;
            var soil=TilledSoilBlock.CODEC.decode(data.get("Soil"),info);
            return soil!=null && TilledSoilBlock.CODEC.encode(soil,info).equals(data.get("Soil"));
        }
        if (data.size()!=2 || !data.containsKey("Bench") || !data.containsKey("Processing")) return false;
        var bench=BenchBlock.CODEC.decode(data.get("Bench"),info);
        var processing=ProcessingBenchBlock.CODEC.decode(data.get("Processing"),info);
        if (bench==null || processing==null || !processing.initializeBenchConfig(block)
                || !Float.isFinite(processing.getFuelTime()) || !Float.isFinite(processing.getInputProgress())) return false;
        if (bench.getUpgradeItems()!=null) for (var item:bench.getUpgradeItems()) if (SpatialTransfer.filled(item)) return false;
        for (var container:new ItemContainer[]{
                processing.getInputContainer(),processing.getFuelContainer(),processing.getOutputContainer()})
            if (container==null || Containers.stacks(container).stream().anyMatch(SpatialTransfer::filled)) return false;
        return encode(bench,processing,info).equals(data);
    }

    static boolean lift(World w,long pos,BlockType block,BsonValue state) {
        try {
            if (!state.equals(capture(w,pos,block))) return false;
        } catch (SpatialCargo.Pinned active) { return false; }
        if (state.asDocument().containsKey("Soil") || state.asDocument().containsKey("Paint")) return true;
        // Native removal returns inventory and leftover fuel regardless of
        // NO_DROP_ITEMS. Give the removal system an empty initialized shell.
        return attach(w,pos,block,new BenchBlock(),new ProcessingBenchBlock());
    }

    private static boolean attach(World w,long pos,BlockType block,BenchBlock bench,ProcessingBenchBlock processing) {
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        var ref=BlockModule.getBlockEntity(w,x,y,z);
        if (ref==null || !ref.isValid() || !processing.initializeBenchConfig(block)) return false;
        var store=ref.getStore();
        var info=store.getComponent(ref,BlockModule.BlockStateInfo.getComponentType());
        if (info==null) return false;
        processing.setupSlots(w,bench,info,x,y,z,block,Blocks.rotation(w,x,y,z).index());
        store.replaceComponent(ref,BenchBlock.getComponentType(),bench);
        store.replaceComponent(ref,ProcessingBenchBlock.getComponentType(),processing);
        BlockEntities.markChanged(w,x,y,z);
        return true;
    }

    static boolean install(World w,long pos,BlockType block,BsonValue state) {
        var data=state.asDocument();
        var info=new ExtraInfo();
        if (data.containsKey("Soil") || data.containsKey("Paint")) {
            int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
            var ref=BlockModule.getBlockEntity(w,x,y,z);
            if (ref==null || !ref.isValid()) return false;
            if (data.containsKey("Paint"))
                ref.getStore().replaceComponent(ref,PaintLayer.type,PaintLayer.CODEC.decode(data.get("Paint"),info));
            else ref.getStore().replaceComponent(ref,TilledSoilBlock.getComponentType(),TilledSoilBlock.CODEC.decode(data.get("Soil"),info));
            BlockEntities.markChanged(w,x,y,z);
            return true;
        }
        var bench=BenchBlock.CODEC.decode(data.get("Bench"),info);
        var processing=ProcessingBenchBlock.CODEC.decode(data.get("Processing"),info);
        return attach(w,pos,block,bench,processing);
    }
}
