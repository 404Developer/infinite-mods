package com.hytaleinfinite.lattice;

import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockStateFarmingStageData;
import com.hypixel.hytale.builtin.blockphysics.BlockPhysicsUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import org.joml.Vector3i;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktick.config.RandomTickProcedure;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CropGrowth;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

/** Natural sampling and powered growth pass through the same six-face transition. */
public final class PrismGrowth implements RandomTickProcedure {
    static final int ENERGY_PER_TICK=8;
    private static final int GROWTH_CHANCE=5,WEAR_CHANCE=12;
    static final BuilderCodec<PrismGrowth> CODEC = BuilderCodec.builder(PrismGrowth.class,PrismGrowth::new).build();
    static final List<String> SOURCES = List.of("Lattice_Flawless_Budding_Prism","Lattice_Flawed_Budding_Prism",
        "Lattice_Chipped_Budding_Prism","Lattice_Damaged_Budding_Prism","Lattice_Prism_Block");
    private static final List<String> BUDS = List.of("Lattice_Small_Prism_Bud","Lattice_Medium_Prism_Bud",
        "Lattice_Large_Prism_Bud","Lattice_Prism_Cluster");

    static boolean budding(BlockType block) {
        return block!=null && block.getRandomTickProcedure() instanceof PrismGrowth && SOURCES.contains(block.getId());
    }

    // Purple crystal rock is native terrain. It only receives a growth
    // trial when powered, without patching the native world's random ticks.
    static final String AMETHYST="Rock_Crystal_Purple_Block";
    static final String CLUSTER="Lattice_Amethyst_Cluster";
    private static final List<String> VIOLET=List.of("Rock_Crystal_Purple_Small","Rock_Crystal_Purple_Medium",
        "Rock_Crystal_Purple_Large",CLUSTER);

    static boolean crystal(String id) { return VIOLET.contains(id) || BUDS.contains(id); }

    static boolean backed(World w,long target,Direction toward) {
        var at=BlockPos.offset(target,toward);
        int x=BlockPos.x(at),y=BlockPos.y(at),z=BlockPos.z(at);
        var base=Blocks.type(w,x,y,z);
        if (base==null || base==BlockType.EMPTY || BlockMotion.partOfLoad(w,at)) return false;
        var faces=base.getSupporting(Blocks.rotation(w,x,y,z).index());
        var normal=new Vector3i(-toward.dx,-toward.dy,-toward.dz);
        return faces!=null && BlockPhysicsUtil.doesMatchFaceType(
            new Vector3i(),"Full",BlockFace.lookup(normal),faces);
    }

    @Override public void onRandomTick(Store<ChunkStore> store, CommandBuffer<ChunkStore> buffer,
            BlockSection section, int x, int y, int z, int index, BlockType block) {
        var world = store.getExternalData().getWorld();
        world.execute(() -> {
            if (Blocks.section(world,x,y,z)!=section) return;
            // A section has 32,768 blocks and four random samples per tick.
            // Four independent growth rolls preserve face and wear probabilities.
            for (int i=0;i<4 && Blocks.type(world,x,y,z)==block;i++)
                sample(world,x,y,z,ThreadLocalRandom.current());
        });
    }

    private static boolean allowed(World w, int x, int y, int z, Direction face, BlockType block, String next) {
        return !MachinePermissions.registered() || MachinePermissions.check(new MachinePermissions.Contact(
            w,null,x,y,z,face,MachinePermissions.Kind.PLACE,"LatticeGrowth",block,ItemStack.EMPTY,next))
            != MachinePermissions.Decision.DENY;
    }

    static boolean replace(World w, int x, int y, int z, String id, int rotation) {
        var ref = Blocks.sectionRef(w,x,y,z);
        var map = BlockType.getAssetMap();
        if (ref==null || map.getAsset(id)==null) return false;
        return BlockOperations.setBlock(w.getChunkStore(),ref,x,y,z,map.getIndex(id),map.getAsset(id),
            rotation,FillerBlockUtil.NO_FILLER,SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK);
    }

    public static boolean sample(World world,int x,int y,int z,RandomGenerator random) {
        var base = Blocks.type(world,x,y,z);
        boolean purple=base!=null && AMETHYST.equals(base.getId());
        var stages=purple ? VIOLET : BUDS;
        int quality = purple ? 0 : base==null ? -1 : SOURCES.indexOf(base.getId());
        if (quality < 0 || quality == 4 || BlockMotion.partOfLoad(world,BlockPos.pack(x,y,z))) return false;
        if (random.nextInt(GROWTH_CHANCE)!=0) return false;
        var side = Direction.ALL[random.nextInt(6)];
        int tx=x+side.dx, ty=y+side.dy, tz=z+side.dz;
        var bud = Blocks.type(world,tx,ty,tz);
        if (bud == null || ty <= 0 || BlockMotion.partOfLoad(world,BlockPos.pack(tx,ty,tz))) return false;
        int stage = stages.indexOf(bud.getId());
        if (purple && !backed(world,BlockPos.pack(tx,ty,tz),side.opposite())) return false;
        int turn = Blocks.rotationFacing(side);
        if (stage == stages.size()-1) return false;
        if (stage == -1) {
            var fluid = Fluids.fluid(world,tx,ty,tz);
            if (!bud.getId().equals(BlockType.EMPTY_KEY) || fluid!=null && !Fluids.isWater(fluid)
                || BlockMotion.occupied(world,BlockPos.pack(tx,ty,tz))) return false;
        } else if (Direction.of(Blocks.rotate(Blocks.rotation(world,tx,ty,tz),0,1,0)) != side) return false;
        String next = stages.get(stage+1);
        if (!allowed(world,tx,ty,tz,side,bud,next) || !replace(world,tx,ty,tz,next,turn)) return false;
        if (quality>0 && random.nextInt(WEAR_CHANCE)==0 && Blocks.type(world,x,y,z)==base)
            replace(world,x,y,z,SOURCES.get(quality+1),RotationTuple.NONE_INDEX);
        return true;
    }

    /** A half-second wave completes in three grid steps. Reserve the fourth
     * for the steady state so rapid successes never strobe or restart it. */
    static void display(Device d) {
        boolean live=d.online();
        if (!live) d.growthGlow=0;
        String state=!live ? Blocks.DEFAULT_STATE : d.growthGlow>1 ? "Growth" : "Powered";
        Blocks.setState(d.grid.world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),state);
        if (d.growthGlow>0) d.growthGlow--;
    }

    static void pulse(Device accelerator) {
        // The grid runs at 5 Hz. Carry fractional periods and support fast
        // settings with several trials in one grid step.
        int interval=LatticeSettings.growthTicks();
        accelerator.cursor+=4;
        while (accelerator.cursor>=interval) {
            accelerator.cursor-=interval;
            trial(accelerator,interval);
        }
    }

    private static void trial(Device accelerator,int interval) {
        var world=accelerator.grid.world;
        // The network already pays a continuous draw in Grid.updatePower.
        // On each scheduled pulse discharge the private buffer independently.
        synchronized (Interworld.class) {
            if (!accelerator.grid.live() && accelerator.power.reserve.available()<Power.operatingCost(ENERGY_PER_TICK)) {
                accelerator.status="Waiting for power";
                return;
            }
            accelerator.power.reserve.take(Power.operatingCost((long)ENERGY_PER_TICK*interval),null,true);
        }
        boolean adjacent=false;
        int advances=0;
        for (Direction side : Direction.ALL) {
            long pos=BlockPos.offset(accelerator.pos,side);
            int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
            var block=Blocks.type(world,x,y,z);
            if (block==null) continue;
            boolean mineral=budding(block) || AMETHYST.equals(block.getId());
            if (!mineral) {
                var base=Blocks.withoutState(block);
                if (base==null || base.getFarming()==null || base.getFarming().getStages()==null) continue;
            }
            adjacent=true;
            if (mineral ? sample(world,x,y,z,ThreadLocalRandom.current())
                    : ThreadLocalRandom.current().nextInt(20)==0 && advanceCrop(world,x,y,z,block,side)) advances++;
        }
        if (advances>0 && accelerator.growthGlow==0) accelerator.growthGlow=4;
        accelerator.status=adjacent ? "Growth pulse   /   " + advances + " advanced" : "No adjacent growth";
    }

    private static boolean advanceCrop(World w, int x,int y,int z,BlockType block,Direction side) {
        var type=Blocks.withoutState(block);
        if (type==null || type.getFarming()==null || type.getFarming().getStages()==null
                || block.getGathering()!=null && block.getGathering().isHarvestable()) return false;
        var component=FarmingBlock.getComponentType();
        var plant=component==null ? null : BlockEntities.get(component,w,x,y,z);
        if (plant==null) return false;
        String group=plant.getCurrentStageSet();
        if (group==null) group=type.getFarming().getStartingStageSet();
        group=CropGrowth.stageSet(w,x,y,z,type.getId(),group);
        if (group==null) return false;
        var stages=type.getFarming().getStages().get(group);
        if (stages==null) return false;
        // Saplings and other prefab crops have no next block state to set.
        // Let the native farming tick do placement, growth checks and soil handling.
        int stage=(int)plant.getGrowthProgress();
        if (stage>=0 && stage<stages.length-1 && !(stages[stage+1] instanceof BlockStateFarmingStageData)) {
            var section=Blocks.section(w,x,y,z);
            if (section==null || BlockMotion.partOfLoad(w,BlockPos.pack(x,y,z))
                    || !allowed(w,x,y,z,side,block,type.getId()) || Blocks.type(w,x,y,z)!=block) return false;
            var now=w.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
            plant.setGrowthProgress(Math.nextDown(stage+1f));
            plant.setLastTickGameTime(now.minusSeconds(1));
            section.scheduleTick(com.hypixel.hytale.math.util.ChunkUtil.indexBlock(x&31,y&31,z&31),now);
            BlockEntities.markChanged(w,x,y,z);
            return true;
        }
        for (int i=0;i+1<stages.length;i++) {
            if (!(stages[i] instanceof BlockStateFarmingStageData current)
                    || !(stages[i+1] instanceof BlockStateFarmingStageData next)) continue;
            if (type.getBlockForState(current.getState())!=block && !(i==0 && type==block)) continue;
            if (!allowed(w,x,y,z,side,block,type.getId()) || !Blocks.setState(w,x,y,z,next.getState())) return false;
            var fresh=BlockEntities.get(component,w,x,y,z);
            if (fresh!=null) {
                fresh.setCurrentStageSet(group);
                fresh.setGrowthProgress(i+1);
                fresh.setLastTickGameTime(w.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime());
                BlockEntities.markChanged(w,x,y,z);
            }
            return true;
        }
        return false;
    }
}
