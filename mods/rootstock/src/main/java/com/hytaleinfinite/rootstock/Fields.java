package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockStateFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.builtin.adventure.farming.FarmingSystems;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EnvironmentSection;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import org.joml.Vector3d;
import com.hytaleinfinite.api.world.*;
import java.util.concurrent.ThreadLocalRandom;
import static com.hytaleinfinite.rootstock.Catalog.*;

public final class Fields extends BlockTracker {
    public static final class Accelerator implements Component<ChunkStore> {
        static ComponentType<ChunkStore,Accelerator> type;
        static final BuilderCodec<Accelerator> CODEC=BuilderCodec.builder(Accelerator.class,Accelerator::new)
            .append(new KeyedCodec<>("Tier",Codec.INTEGER),(a,v)->a.tier=Math.clamp(v,1,6),a->a.tier).add().build();
        int tier=1;
        long next;
        @Override public Accelerator clone() { var a=new Accelerator(); a.tier=tier; return a; }
    }
    static final class Beds extends BlockTracker {
        Beds() { super(TilledSoilBlock.getComponentType()); }
        // Native soil initialization derives external water from the surrounding world.
        // Apply saved irrigation after it runs, even when there is no longer a water source.
        @Override public java.util.Set<Dependency<ChunkStore>> getDependencies() {
            return java.util.Set.of(new SystemDependency<>(Order.AFTER,FarmingSystems.OnSoilAdded.class));
        }
        @Override public void onEntityAdded(Ref<ChunkStore> ref,AddReason reason,Store<ChunkStore> store,
                                            CommandBuffer<ChunkStore> buffer) {
            super.onEntityAdded(ref,reason,store,buffer);
            var moisture=buffer.getComponent(ref,GrowingConditions.Moisture.type);
            if(moisture!=null && moisture.level>0) {
                var bed=buffer.getComponent(ref,TilledSoilBlock.getComponentType());
                if(bed!=null) bed.setExternalWater(true);
            }
        }
    }
    // Native farming re-evaluates water sources during simulation as well as on load.
    // Keep its transient flag in sync only for beds with a stored irrigation charge.
    static final class Irrigation extends EntityTickingSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() {
            return Query.and(GrowingConditions.Moisture.type,TilledSoilBlock.getComponentType());
        }
        @Override public java.util.Set<Dependency<ChunkStore>> getDependencies() {
            return java.util.Set.of(new SystemDependency<>(Order.AFTER,FarmingSystems.Ticking.class));
        }
        @Override public void tick(float dt,int index,ArchetypeChunk<ChunkStore> chunk,
                                   Store<ChunkStore> store,CommandBuffer<ChunkStore> buffer) {
            if(chunk.getComponent(index,GrowingConditions.Moisture.type).level>0) {
                var bed=chunk.getComponent(index,TilledSoilBlock.getComponentType());
                if(!bed.hasExternalWater()) bed.setExternalWater(true);
            }
        }
    }
    private final BlockTracker boosts, beds;
    Fields(BlockTracker boosts,BlockTracker beds) {
        super(FarmingBlock.getComponentType());
        this.boosts=boosts;
        this.beds=beds;
    }
    static void registerBeds() {
        var soil=TilledSoilBlock.getComponentType();
        for(String tier:TIERS) BlockMotion.registerCultivated(PREFIX+tier+"_Farmland",
            (w,pos)->{
                var water=CarriedComponent.capture(w,pos,soil,null);
                var moisture=CarriedComponent.capture(w,pos,GrowingConditions.Moisture.type,null);
                if(water==null || moisture==null) return water;
                return (target,cell)->water.restore(target,cell) && moisture.restore(target,cell);
            });
    }
    static boolean infused(String id) { return id.startsWith(PREFIX) && id.endsWith("_Farmland"); }
    public static String group(Crop crop,int tier) {
        if(tier<=0) return "Default";
        if(crop.name().equals("Inferium")) return tier==1?"Enriched":tier==2?"Matched":"Yield"+tier;
        return tier==6 || tier==crop.tier()?"Matched":"Enriched";
    }
    // When changing a planted bed, retain its crop and let the normal farming tick update the ripe table.
    public static boolean convert(World w,int x,int y,int z,
                                  com.hypixel.hytale.server.core.inventory.container.ItemContainer hand,short slot,ItemStack held) {
        if(!Settings.live.essenceFarmlandConversion || !w.isInThread() || ItemStack.isEmpty(held) ||
            !held.equals(hand.getItemStack(slot)) || !w.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return false;
        var current=Blocks.withoutState(Blocks.type(w,x,y,z));
        if(current==null || BlockMotion.occupied(w,BlockPos.pack(x,y,z))) return false;
        int previous=level(current.getId(),"Farmland");
        int next=level(held.getItemId(),"Essence");
        if(next==0 || next==previous || previous==0 && !current.getId().equals("Soil_Dirt_Tilled")) return false;
        String target=PREFIX+TIERS.get(next-1)+"_Farmland";
        var old=BlockEntities.get(TilledSoilBlock.getComponentType(),w,x,y,z);
        var wateredUntil=old==null?null:old.getWateredUntil();
        boolean external=old!=null && old.hasExternalWater();
        boolean fertilized=old!=null && old.isFertilized();
        int moisture=GrowingConditions.moisture(w,x,y,z);
        if(!hand.removeItemStackFromSlot(slot,1).succeeded()) return false;
        if(!Blocks.placeOver(w,x,y,z,target,Direction.UP)) {
            var remainder=held.withQuantity(1);
            if(com.hytaleinfinite.api.item.ContainerPort.of(hand).insert(remainder,false)==0)
                com.hytaleinfinite.api.item.DroppedItems.drop(w,x+.5,y+1,z+.5,remainder);
            return false;
        }
        var bed=BlockEntities.get(TilledSoilBlock.getComponentType(),w,x,y,z);
        if(bed!=null) {
            bed.setWateredUntil(wateredUntil);
            bed.setExternalWater(external || moisture>0);
            var charge=BlockEntities.get(GrowingConditions.Moisture.type,w,x,y,z);
            if(charge!=null) charge.level=moisture;
            bed.setFertilized(fertilized);
            bed.setPlanted(y<319 && BlockEntities.get(FarmingBlock.getComponentType(),w,x,y+1,z)!=null);
            BlockEntities.markChanged(w,x,y,z);
        }
        if(previous>0 && ThreadLocalRandom.current().nextDouble()<.25)
            com.hytaleinfinite.api.item.DroppedItems.drop(w,x+.5,y+1,z+.5,new ItemStack(PREFIX+TIERS.get(previous-1)+"_Essence"));
        return true;
    }
    static String set(World w,int x,int y,int z,Crop crop) {
        var below=Blocks.withoutState(Blocks.type(w,x,y-1,z));
        return group(crop,below==null?0:level(below.getId(),"Farmland"));
    }
    static String machineSet(World w,int x,int y,int z,String id) {
        var crop=CROPS.get(id);
        if(crop==null) return null;
        String group=set(w,x,y,z,crop);
        return canGrow(w,x,y,z,crop,group)?group:null;
    }
    private static boolean soilAllows(Crop crop,String group) {
        return !Settings.live.requiresEffectiveFarmland || crop.name().equals("Inferium") || "Matched".equals(group);
    }
    private static boolean cruxAllows(World w,int x,int y,int z,Crop crop) {
        if(crop.crux().isEmpty()) return true;
        var base=y<2?null:Blocks.withoutState(Blocks.type(w,x,y-2,z));
        return base!=null && crop.crux().equals(base.getId());
    }
    private static boolean climateAllows(World w,int x,int y,int z,Crop crop) {
        if(crop.environments().isEmpty()) return true;
        var section=Blocks.sectionRef(w,x,y,z);
        if(section==null) return false;
        var climates=w.getChunkStore().getStore().getComponent(section,EnvironmentSection.getComponentType());
        if(climates==null) return false;
        int mask=ChunkUtil.SIZE-1;
        var environment=Environment.getAssetMap().getAsset(climates.get(x&mask,y&mask,z&mask));
        return environment!=null && crop.environments().contains(environment.getId());
    }
    private static boolean canGrow(World w,int x,int y,int z,Crop crop,String group) {
        return crop==null || soilAllows(crop,group) && cruxAllows(w,x,y,z,crop) && climateAllows(w,x,y,z,crop);
    }
    private static void suspend(World w,FarmingBlock plant) {
        var now=w.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
        plant.setLastTickGameTime(now);
        plant.setGrowthProgress((int)plant.getGrowthProgress());
    }
    // Native farming still owns planting, stage sets and harvest. Resource crops advance
    // only on successful draws in a simulated field. Never grant a second, elapsed-time crop.
    @Override public void onEntityAdded(Ref<ChunkStore> ref,AddReason reason,Store<ChunkStore> store,
                                        CommandBuffer<ChunkStore> buffer) {
        super.onEntityAdded(ref,reason,store,buffer);
        var p=BlockEntities.position(ref,buffer);
        if(p==null) return;
        var w=buffer.getExternalData().getWorld();
        var base=Blocks.withoutState(Blocks.type(w,p.x,p.y,p.z));
        var crop=base==null?null:CROPS.get(base.getId());
        if(crop==null) return;
        var plant=buffer.getComponent(ref,FarmingBlock.getComponentType());
        if(plant!=null) suspend(w,plant);
    }
    static void inspect(World w,int x,int y,int z,java.util.List<String> lines) {
        var base=Blocks.withoutState(Blocks.type(w,x,y,z));
        if(base==null) return;
        int soil=level(base.getId(),"Farmland");
        if(soil>0) {
            lines.add("Tier "+soil+"   /   "+title(TIERS.get(soil-1))+(soil==6?"   /   All crops":""));
            return;
        }
        int boost=level(base.getId(),"Growth_Accelerator");
        if(boost>0) {
            lines.add("Range "+9*boost+" blocks   /   "+Settings.live.growthAcceleratorCooldown+" s");
            return;
        }
        var crop=CROPS.get(base.getId());
        if(crop==null) return;
        var below=Blocks.withoutState(Blocks.type(w,x,y-1,z));
        int grade=below==null?0:level(below.getId(),"Farmland");
        String group=group(crop,grade);
        String state=Blocks.state(w,x,y,z);
        boolean ripe=state.startsWith("Ripe");
        int stage=ripe?7:state.matches("Stage[0-6]")?state.charAt(5)-'0':0;
        lines.add(title(crop.name())+"   /   Tier "+crop.tier()+"   /   "+(ripe?"Ripe":"Stage "+(stage+1)+" of 8"));
        if(!cruxAllows(w,x,y,z,crop)) lines.add("Under soil   "+title(crop.crux()));
        if(!climateAllows(w,x,y,z,crop)) lines.add("Environment   "+String.join(", ",crop.environments()));
        if(!soilAllows(crop,group)) lines.add("Needs "+title(TIERS.get(crop.tier()-1))+" or Awakened Supremium farmland");
        double chance=crop.chance(grade)*100;
        String percent=java.math.BigDecimal.valueOf(chance).setScale(6,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        boolean inferium=crop.name().equals("Inferium");
        if(inferium) lines.add("Inferium yield   "+Math.max(100,grade*50+50)+"%");
        if(!inferium && chance>0) lines.add("Extra essence   "+percent+"%");
        if(Settings.live.secondarySeedDrops && chance>0) lines.add("Extra seed   "+percent+"%");
    }
    // These permanent beds have no decay tick. Use the native clock for both manual and automated watering.
    private void refreshBeds(World w,int periods) {
        var now=w.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
        for(long pos:beds.positions(w)) {
            int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
            var base=Blocks.withoutState(Blocks.type(w,x,y,z));
            if(base==null || !infused(base.getId())) continue;
            var bed=BlockEntities.get(TilledSoilBlock.getComponentType(),w,x,y,z);
            if(bed==null) continue;
            for(int n=GrowingConditions.samples(w,x,z,periods);n>0;n--) GrowingConditions.soilTick(w,x,y,z);
            if(!bed.hasExternalWater() && GrowingConditions.moisture(w,x,y,z)>0) bed.setExternalWater(true);
            boolean wet=GrowingConditions.wet(bed,now);
            String state=bed.isFertilized()?(wet?"Fertilized_Watered":"Fertilized"):(wet?"Watered":Blocks.DEFAULT_STATE);
            if(!state.equals(Blocks.state(w,x,y,z))) Blocks.setState(w,x,y,z,state);
        }
    }
    void tick(World w) {
        long tick=w.getTick();
        int tps=Math.max(1,w.getTps());
        int periods=com.hytaleinfinite.api.tick.WorldTicks.steps(tick,tps,2);
        if(periods==0) return;
        refreshBeds(w,periods);
        for(long pos:positions(w)) {
            int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
            var block=Blocks.type(w,x,y,z);
            var base=Blocks.withoutState(block);
            Crop c=base==null?null:CROPS.get(base.getId());
            if(c==null) continue;
            var plant=BlockEntities.get(FarmingBlock.getComponentType(),w,x,y,z);
            if(plant==null) continue;
            String group=set(w,x,y,z,c);
            // A ripe state owns the native harvest and break tables. Moving a planted bed or
            // converting the soil after maturity must also update those tables.
            if(block.getGathering()!=null && block.getGathering().isHarvestable()) {
                String ripe="Ripe"+group;
                if(base.getBlockForState(ripe)!=block) {
                    if(!Blocks.setState(w,x,y,z,ripe)) continue;
                    plant=BlockEntities.get(FarmingBlock.getComponentType(),w,x,y,z);
                    if(plant==null) continue;
                    plant.setGrowthProgress(base.getFarming().getStages().get(group).length-1);
                    BlockEntities.markChanged(w,x,y,z);
                }
            } else {
                suspend(w,plant);
                int samples=GrowingConditions.samples(w,x,z,periods);
                if(samples>0) {
                    for(int n=0;n<samples;n++) randomGrowth(w,x,y,z);
                    plant=BlockEntities.get(FarmingBlock.getComponentType(),w,x,y,z);
                    if(plant==null) continue;
                }
            }
            if(!group.equals(plant.getCurrentStageSet())) {
                plant.setCurrentStageSet(group);
                BlockEntities.markChanged(w,x,y,z);
            }
        }
        for(long pos:boosts.positions(w)) {
            int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
            var a=BlockEntities.get(Accelerator.type,w,x,y,z);
            if(a==null || a.next>tick) continue;
            boolean initial=a.next==0;
            long seconds=Settings.live.growthAcceleratorCooldown;
            a.next=tick+Math.max(1,(long)(seconds*ThreadLocalRandom.current().nextDouble(.9,1.1)))*tps;
            if(initial) continue;
            for(int dy=2;dy<=2+9*a.tier && y+dy<320;dy++){
                var block=Blocks.withoutState(Blocks.type(w,x,y+dy,z));
                if(block==null) break;
                if(block.getId().startsWith("Plant_Crop_") || block.getId().startsWith("Plant_Sapling_")) {
                    if(!MachinePermissions.registered() || MachinePermissions.check(new MachinePermissions.Contact(
                            w,null,x,y+dy,z,Direction.DOWN,MachinePermissions.Kind.USE,"Rootstock_Growth_Accelerator",
                            block,ItemStack.EMPTY,""))!=MachinePermissions.Decision.DENY)
                        randomGrowth(w,x,y+dy,z);
                    break;
                }
            }
        }
    }
    static void growAround(World w,int x,int y,int z,PlayerRef player) {
        var rng=ThreadLocalRandom.current();
        for(int a=x-5;a<=x+5;a++) for(int b=y-5;b<=y+5;b++) for(int c=z-5;c<=z+5;c++) {
            if(b<0 || b>=320 || !rng.nextBoolean()) continue;
            var block=Blocks.type(w,a,b,c);
            if(block==null || block.getFarming()==null || !block.getId().startsWith("Plant_Crop_")) continue;
            if(MachinePermissions.registered() && MachinePermissions.check(new MachinePermissions.Contact(
                    w,player.getUuid(),a,b,c,Direction.DOWN,MachinePermissions.Kind.USE,
                    "Rootstock_Awakened_Supremium_Cuirass",block,ItemStack.EMPTY,""))==MachinePermissions.Decision.DENY) continue;
            randomGrowth(w,a,b,c);
            ParticleUtil.spawnParticleEffect("Dust_Sparkles_Fine",new Vector3d(a+.5,b+.4,c+.5),w.getEntityStore().getStore());
        }
    }
    static void randomGrowth(World w,int x,int y,int z) {
        var block=Blocks.type(w,x,y,z);
        if(block==null || block.getGathering()!=null && block.getGathering().isHarvestable()
                || !GrowingConditions.lit(w,x,y,z)) return;
        if(block.getId().startsWith("Plant_Sapling_")) {
            if(ThreadLocalRandom.current().nextInt(7)==0) sapling(w,x,y,z,null,false);
        } else if(ThreadLocalRandom.current().nextInt(GrowingConditions.growthDenominator(w,x,y,z))==0)
            advance(w,x,y,z,false);
    }
    // Saplings have a native growth clock up to 1. A successful feed advances half that clock.
    private static boolean sapling(World w,int x,int y,int z,ItemStack paid,boolean full) {
        if(!TreeGrowth.ready(w,x,y,z)) return false;
        if(!full) {
            var root=BlockEntities.get(FarmingBlock.getComponentType(),w,x,y,z);
            if(root==null) return false;
            if(paid!=null && ThreadLocalRandom.current().nextDouble()>=.45) return true;
            if(root.getGrowthProgress()<.5f) {
                root.setGrowthProgress(root.getGrowthProgress()+.5f);
                BlockEntities.markChanged(w,x,y,z);
                return true;
            }
        }
        return TreeGrowth.grow(w,x,y,z,paid);
    }
    public static boolean fertilize(World w,int x,int y,int z,ItemStack stack) {
        if(ItemStack.isEmpty(stack)) return false;
        boolean full="Rootstock_Mystical_Fertilizer".equals(stack.getItemId());
        if(!full && !"Rootstock_Fertilized_Essence".equals(stack.getItemId())) return false;
        var block=Blocks.type(w,x,y,z);
        if(block!=null && block.getId().startsWith("Plant_Sapling_"))
            return sapling(w,x,y,z,stack.withQuantity(1),full);
        return advance(w,x,y,z,full?Integer.MAX_VALUE:ThreadLocalRandom.current().nextInt(2,6),false);
    }
    public static boolean advance(World w,int x,int y,int z,boolean full) {
        return advance(w,x,y,z,full?Integer.MAX_VALUE:1,false);
    }
    static boolean ready(World w,int x,int y,int z,boolean full) {
        return advance(w,x,y,z,full?Integer.MAX_VALUE:1,true);
    }
    private static boolean advance(World w,int x,int y,int z,int stepsToGrow,boolean preview) {
        var block=Blocks.type(w,x,y,z);
        var base=Blocks.withoutState(block);
        if(base==null || !base.getId().startsWith("Plant_Crop_") || base.getFarming()==null ||
                base.getFarming().getStages()==null || block.getGathering()!=null && block.getGathering().isHarvestable()) return false;
        var plant=BlockEntities.get(FarmingBlock.getComponentType(),w,x,y,z);
        if(plant==null) return false;
        Crop crop=CROPS.get(base.getId());
        var group=crop==null?plant.getCurrentStageSet():set(w,x,y,z,crop);
        if(!canGrow(w,x,y,z,crop,group)) return false;
        if(group==null) group=base.getFarming().getStartingStageSet();
        var steps=base.getFarming().getStages().get(group);
        if(steps==null || steps.length<2) return false;
        int stage=-1;
        for(int i=0;i<steps.length-1;i++) {
            if(steps[i] instanceof BlockStateFarmingStageData n && (base.getBlockForState(n.getState())==block
                    || i==0 && block==base && (n.getState().equals("default") || crop!=null && n.getState().equals("Stage0")))) { stage=i; break; }
        }
        if(stage<0) return false;
        int index=stage+Math.min(stepsToGrow,steps.length-1-stage);
        if(!(steps[index] instanceof BlockStateFarmingStageData target)) return false;
        if(preview) return base.getBlockForState(target.getState())!=null;
        if(!Blocks.setState(w,x,y,z,target.getState()) || !target.getState().equals(Blocks.state(w,x,y,z))) return false;
        plant=BlockEntities.get(FarmingBlock.getComponentType(),w,x,y,z);
        if(plant!=null) {
            var now=w.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
            plant.setCurrentStageSet(group);
            plant.setGrowthProgress(index);
            plant.setLastTickGameTime(now);
            BlockEntities.markChanged(w,x,y,z);
        }
        return true;
    }
}
