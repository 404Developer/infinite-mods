package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.CarriedPower;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.CarriedInventory;
import java.io.IOException;
import org.bson.BsonValue;

/** Self-contained, single-component fittings. Pick the codec from the placed
 * block, never from the cell. Adjacent machines and linked inventories need
 * their own transfer protocols and are deliberately outside this list. */
record SpatialFitting(BsonValue state) {
    private static ComponentType<ChunkStore,?> type(BlockType block) {
        var base=Blocks.withoutState(block);
        if (base==null || base.getBlockEntity()==null) return null;
        var shape=base.getBlockEntity().getArchetype();
        if (shape.count()!=1) return null;
        var single=shape.get(shape.getMinIndex());
        var registry=ChunkStore.REGISTRY.getData();
        if (base.getBlockEntity().getComponent(single) instanceof CarriedInventory
                && BlockMotion.storageCapacity(base)>0 && registry.getComponentCodec(single)!=null) return single;
        String id=switch (base.getId()) {
            case "Circuitry_Fluid_Tank" -> "CircuitryFluidTank";
            case "Kinetic_Burner" -> "KineticBurner";
            default -> null;
        };
        if (id==null || !BlockMotion.registered(base.getId())) return null;
        var type=registry.getComponentType(id);
        return type!=null && Blocks.template(block,type)!=null && registry.getComponentCodec(type)!=null ? type : null;
    }

    static boolean supported(BlockType block) { return SpatialNative.supported(block) || type(block)!=null || CarriedPower.singleBlock(block); }

    private CarriedPower power(BlockType block) {
        var power=CarriedPower.CODEC.decode(state,new ExtraInfo());
        return power!=null && power.matchesSingle(block) && power.contents().stream().noneMatch(SpatialTransfer::filled)
            && CarriedPower.CODEC.encode(power,new ExtraInfo()).equals(state) ? power : null;
    }

    private static SpatialFitting powerAt(World world,long pos,BlockType block) {
        var snapshot=CarriedPower.capture(world,pos,Blocks.withoutState(block).getId());
        return snapshot==null ? null : new SpatialFitting(CarriedPower.CODEC.encode(snapshot,new ExtraInfo()));
    }

    static SpatialFitting capture(World world,long pos,BlockType block) throws IOException {
        if (SpatialNative.supported(block)) return new SpatialFitting(SpatialNative.capture(world,pos,block));
        if (CarriedPower.singleBlock(block)) return powerAt(world,pos,block);
        var type=type(block);
        if (type==null) return null;
        if (BlockEntities.get(type,world,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos)) instanceof CarriedInventory box) {
            if (!box.readyToLift(world,pos)) throw new IOException(box instanceof com.hytaleinfinite.api.item.Worktop
                ? "Stop machine or detach worktop" : "Close or detach storage in field");
            if (box.contents().stream().anyMatch(SpatialTransfer::filled))
                throw new IOException("Remove filled Spatial Cell from storage");
        }
        return sample(world,pos,type);
    }

    private static <T extends Component<ChunkStore>> SpatialFitting sample(World w,long pos,ComponentType<ChunkStore,T> type) {
        var value=BlockEntities.get(type,w,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
        var codec=ChunkStore.REGISTRY.getData().getComponentCodec(type);
        return value==null ? null : new SpatialFitting(codec.encode(value,new ExtraInfo()));
    }

    private <T extends Component<ChunkStore>> T decode(ComponentType<ChunkStore,T> type) {
        var codec=ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var saved=codec.decode(state,new ExtraInfo());
        if (saved==null || !codec.encode(saved,new ExtraInfo()).equals(state)) return null;
        if (saved instanceof TankExchange.Host tank && (!(tank.fluidPort(null) instanceof FluidStore)
                || tank.exchange()==null || tank.exchange().contents().stream().anyMatch(SpatialTransfer::filled))) return null;
        return saved;
    }

    boolean matches(BlockType block) {
        if (SpatialNative.supported(block)) return SpatialNative.matches(block,state);
        if (CarriedPower.singleBlock(block)) return power(block)!=null;
        var type=type(block);
        if (type==null) return false;
        var value=decode(type);
        if (value instanceof CarriedInventory box) return box.validCargo(block.getId())
            && box.contents().stream().noneMatch(SpatialTransfer::filled);
        return value!=null;
    }

    boolean lift(World w,long pos) {
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        var block=Blocks.type(w,x,y,z);
        if (SpatialNative.supported(block)) return SpatialNative.lift(w,pos,block,state);
        if (CarriedPower.singleBlock(block)) {
            var snapshot=power(block);
            return snapshot!=null && snapshot.lift(w,pos);
        }
        var type=type(block);
        if (type==null || !equals(sample(w,pos,type))) return false;
        // Revoke borrowed ports even if another component of the same type
        // arrives at this position without a block change.
        var component=BlockEntities.get(type,w,x,y,z);
        if (component instanceof CarriedInventory box) return box.releaseCargo(w,pos);
        if (component instanceof TankExchange.Host tank) {
            if (!(tank.fluidPort(null) instanceof FluidStore liquid) || tank.exchange()==null) return false;
            liquid.set("",0);
            tank.exchange().restore(null);
        }
        return true;
    }

    boolean install(World w,long pos) {
        var block=Blocks.type(w,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
        if (SpatialNative.supported(block)) return SpatialNative.install(w,pos,block,state);
        if (CarriedPower.singleBlock(block)) {
            var snapshot=power(block);
            return snapshot!=null && snapshot.restore(w,pos) && equals(powerAt(w,pos,block));
        }
        var type=type(block);
        return type!=null && restore(w,pos,type);
    }

    private <T extends Component<ChunkStore>> boolean restore(World w,long pos,ComponentType<ChunkStore,T> type) {
        var saved=decode(type);
        return saved!=null && CarriedComponent.restore(w,pos,type,saved,
            Blocks.rotation(w,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos)),null)
            && equals(sample(w,pos,type));
    }
}
