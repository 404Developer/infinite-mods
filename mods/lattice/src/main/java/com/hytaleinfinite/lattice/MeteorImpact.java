package com.hytaleinfinite.lattice;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.HashSet;
import java.util.Set;
import java.util.SplittableRandom;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Edits only the section being generated. No neighbour reads or delayed terrain changes. */
final class MeteorImpact {
    private static final int SIZE=ChunkUtil.SIZE, AIR=BlockType.EMPTY_ID;
    private static final Set<String> ROCK=Set.of("Rock_Stone","Rock_Basalt","Rock_Slate","Rock_Shale",
        "Rock_Calcite","Rock_Lime","Rock_Sandstone","Rock_Volcanic","Rock_Sandstone_Red",
        "Rock_Sandstone_White","Rock_Marble","Rock_Quartzite","Rock_Chalk","Rock_Salt",
        "Rock_Aqua","Rock_Dawnstone","Rock_Kenolite","Rock_Stone_Mossy","Rock_Magma_Cooled");
    private static final Set<String> SOIL=Set.of("Soil_Sand","Soil_Sand_Red","Soil_Sand_White",
        "Soil_Sand_Ashen","Soil_Dirt","Soil_Grass","Soil_Gravel","Soil_Mud","Soil_Clay",
        "Soil_Ash","Soil_Snow","Rock_Ice","Rock_Ice_Permafrost","Soil_Needles");
    private record Seed(int x,int y,int z,Direction face) {}
    private static final Seed[] SEEDS={
        new Seed(-2,0,0,Direction.EAST),new Seed(2,0,0,Direction.WEST),
        new Seed(0,0,-2,Direction.SOUTH),new Seed(0,0,2,Direction.NORTH),
        new Seed(0,2,0,Direction.DOWN),new Seed(-1,-1,-1,Direction.UP),
        new Seed(1,-1,1,Direction.UP)};
    enum Crater { DRY, LAVA, GLASS, LAKE, SNOW, ICE, BURIED }

    private final BlockSection blocks;
    @Nullable private final FluidSection fluids;
    @Nullable private final BlockComponentSection components;
    private final int water=fluid("Water_Source"), lava=fluid("Lava_Source");
    private final Set<Integer> stone=new HashSet<>(), soil=new HashSet<>();
    private int writes;

    private MeteorImpact(BlockSection blocks,@Nullable FluidSection fluids,@Nullable BlockComponentSection components) {
        this.blocks=blocks;
        this.fluids=fluids;
        this.components=components;
        for (String name:ROCK) if (id(name)>0) stone.add(id(name));
        for (String name:SOIL) if (id(name)>0) soil.add(id(name));
    }

    private static int id(String name) { return BlockType.getAssetMap().getIndexOrDefault(name,-1); }
    private static int fluid(String name) { return Fluid.getAssetMap().getIndex(name); }
    private static int index(int x,int y,int z) { return ChunkUtil.indexBlock(x,y,z); }

    private boolean natural(int i) {
        if (blocks.getFiller(i)!=FillerBlockUtil.NO_FILLER || components!=null && components.hasBlockComponents(i)) return false;
        int type=blocks.get(i);
        if (type!=AIR && !soil.contains(type) && !stone.contains(type)) {
            var base=BlockType.getAssetMap().getAsset(type);
            if (base==null || base.isUnknown() || base.getBlockEntity()!=null || base.getBench()!=null) return false;
            String name=base.getId();
            if (!name.startsWith("Soil_") && !name.startsWith("Ore_") && !foliage(name)) return false;
        }
        if (fluids==null || fluids.getFluidId(i)==Fluid.EMPTY_ID) return true;
        return fluids.getFluidId(i)==water || fluids.getFluidId(i)==lava;
    }

    private void put(int i,int type,int turn,int liquid) {
        if (fluids!=null && fluids.getFluidId(i)!=liquid) {
            byte level=liquid==Fluid.EMPTY_ID ? 0 : (byte)Fluid.getAssetMap().getAsset(liquid).getMaxFluidLevel();
            fluids.setFluid(i,liquid,level);
        }
        blocks.set(i,type,turn,FillerBlockUtil.NO_FILLER);
        writes++;
    }
    private void put(int i,int type) { put(i,type,RotationTuple.NONE_INDEX,Fluid.EMPTY_ID); }

    static int generate(@Nullable World world,long seed,int sx,int sy,int sz,BlockSection blocks,
                        @Nullable FluidSection fluids,@Nullable BlockComponentSection components) {
        if (sy<1 || sy>7) return 0;
        long salt=seed ^ (long)sx*0x6A09E667F3BCC909L ^ (long)sz*0xBB67AE8584CAA73BL;
        int region=Meteorites.REGION;
        Vector3i p=Meteorites.candidate(seed,Math.floorDiv(sx,region),Math.floorDiv(sz,region));
        boolean site=Math.floorDiv(p.x,SIZE)==sx && Math.floorDiv(p.z,SIZE)==sz;
        if (site && world!=null) Meteorites.elevation(world,seed,p);
        var ore=new SplittableRandom(salt ^ 0x2A5AD1C1BEEFL);
        boolean pocket=sy==1 && ore.nextInt(3)==0;
        boolean chamber=site && Math.floorDiv(p.y,SIZE)==sy;
        if (!chamber && !pocket) return 0;
        var impact=new MeteorImpact(blocks,fluids,components);
        if (chamber) {
            p.sub(sx*SIZE,sy*SIZE,sz*SIZE);
            var roll=new SplittableRandom(salt);
            int radius=radius(roll);
            // The exposed rim and the chamber are one decision, in one
            // freshly generated section. Never leave a trail to a refused core.
            var surface=impact.exposed(p);
            if (impact.vault(p,radius,roll.split()) && surface!=null)
                impact.crater(p,surface.y,radius,roll.nextLong(),surface.ground,surface.wet);
        }
        if (pocket) impact.vein(ore);
        return impact.writes;
    }

    static int radius(SplittableRandom roll) {
        return 2+Math.max(roll.nextInt(7),roll.nextInt(7));
    }

    /** Independent purple pockets among normal rock, including the early zones. */
    private int vein(SplittableRandom roll) {
        int ore=id(PrismGrowth.AMETHYST);
        if (ore<=0) return 0;
        int x=roll.nextInt(4,SIZE-4), y=roll.nextInt(3,SIZE-3), z=roll.nextInt(4,SIZE-4);
        int bend=roll.nextInt(-1,2);
        for (int a=-3;a<=3;a++) for (int b=-1;b<=1;b++) for (int c=-1;c<=1;c++) {
            if (a*a+5*b*b+6*c*c>roll.nextInt(7,15)) continue;
            int i=index(x+a,y+b,z+c+bend*a/2);
            if (stone.contains(blocks.get(i)) && natural(i)
                    && (fluids==null || fluids.getFluidId(i)==Fluid.EMPTY_ID)) put(i,ore);
        }
        return writes;
    }

    private static int edge(int v) { return Math.min(v,SIZE-1-v); }

    private boolean vault(Vector3i p,int radius,SplittableRandom roll) {
        String name=Meteorites.newCore();
        int core=name==null ? -1 : id(name), shell=id("Lattice_Sky_Stone"), plain=id("Lattice_Prism_Block");
        int bud=id("Lattice_Small_Prism_Bud"), purple=id(PrismGrowth.AMETHYST);
        int medium=id("Lattice_Medium_Prism_Bud"), large=id("Lattice_Large_Prism_Bud");
        if (medium<=0 || large<=0) return false;
        if (core<=0 || shell<=0 || plain<=0 || bud<=0 || purple<=0) return false;
        for (var seed:SEEDS) if (id(Meteorites.crystal(seed.x,seed.z))<=0) return false;
        // Ensure a solid, enclosed interior before writing even a single block.
        // Permit water over a seabed and air above an exposed hillside.
        int grounded=0;
        for (int x=-3;x<=3;x++) for (int y=-3;y<=3;y++) for (int z=-3;z<=3;z++) {
            if (x*x+y*y+z*z>9) continue;
            int i=index(p.x+x,p.y+y,p.z+z);
            if (!natural(i)) return false;
            if (blocks.get(i)!=AIR || fluids!=null && fluids.getFluidId(i)==water) grounded++;
        }
        if (grounded<18) return false;
        int r=Math.min(radius,Math.min(edge(p.x),Math.min(edge(p.y),edge(p.z))));
        for (int x=-r;x<=r;x++) for (int y=-r;y<=r;y++) for (int z=-r;z<=r;z++) {
            int d=x*x+y*y+z*z;
            if (d>(r==2 ? 5 : 9) && d>r*r+roll.nextInt(-r,r+1)) continue;
            int i=index(p.x+x,p.y+y,p.z+z);
            if (!natural(i)) continue;
            int material=shell;
            if (d==0) material=core;
            else if (d<=4) material=y<0 || r==2 && d==4 ? plain : AIR;
            else if (d<=8 && y<0 && roll.nextInt(3)==0) material=purple;
            put(i,material);
        }
        for (var seed:SEEDS) {
            int x=p.x+seed.x,y=p.y+seed.y,z=p.z+seed.z;
            put(index(x,y,z),id(Meteorites.crystal(seed.x,seed.z)));
            var side=seed.face;
            int growth=roll.nextInt(10);
            if (growth<7) put(index(x+side.dx,y+side.dy,z+side.dz),
                growth<3 ? bud : growth<5 ? medium : large,Blocks.rotationFacing(side),Fluid.EMPTY_ID);
        }
        return true;
    }

    private record Surface(int y,String ground,boolean wet) {}

    // Trees and protected structures can occupy the precise centre. Read
    // the closest exposed column for the rim, leaving those objects alone.
    private Surface exposed(Vector3i p) {
        for (int r=0;r<=4;r++) for (int x=p.x-r;x<=p.x+r;x++) for (int z=p.z-r;z<=p.z+r;z++) {
            if (Math.max(Math.abs(x-p.x),Math.abs(z-p.z))!=r) continue;
            int y=surface(x,z);
            if (y<0) continue;
            var ground=BlockType.getAssetMap().getAsset(blocks.get(index(x,y,z))).getId();
            boolean wet=fluids!=null && y<SIZE-1 && fluids.getFluidId(index(x,y+1,z))==water;
            return new Surface(y,ground,wet);
        }
        return null;
    }

    private void clearLeaves(int x,int y,int z) {
        for (int h=y+1;h<SIZE && foliage(index(x,h,z));h++) put(index(x,h,z),AIR);
    }

    private static boolean foliage(String name) {
        return name.startsWith("Plant_") || name.startsWith("Rubble_") || name.startsWith("Deco_Grass_") || name.startsWith("Deco_Pebbles_");
    }

    private boolean foliage(int i) {
        if (blocks.get(i)==AIR) return false;
        var type=BlockType.getAssetMap().getAsset(blocks.get(i));
        return type!=null && foliage(type.getId()) && natural(i);
    }

    private int surface(int x,int z) {
        for (int y=SIZE-1;y>=0;y--) {
            int i=index(x,y,z);
            if (blocks.get(i)!=AIR && !foliage(i)) return natural(i) ? y : -1;
        }
        return -1;
    }

    static Crater climate(String ground,boolean wet,int roll) {
        if (roll==0 && wet) return Crater.BURIED;
        if (ground.startsWith("Rock_Ice") || ground.equals("Soil_Snow"))
            return wet || roll%2==0 ? Crater.ICE : Crater.SNOW;
        if (wet) return Crater.LAKE;
        if (ground.equals("Rock_Volcanic") || ground.equals("Rock_Basalt")
            || ground.equals("Rock_Magma_Cooled") || ground.equals("Soil_Ash") || ground.equals("Soil_Sand_Ashen"))
            return roll%2==0 ? Crater.GLASS : Crater.LAVA;
        return roll%5==0 ? Crater.LAKE : Crater.DRY;
    }

    private void crater(Vector3i p,int top,int radius,long salt,String ground,boolean wet) {
        var random=new SplittableRandom(salt);
        Crater style=climate(ground,wet,random.nextInt(12));
        if (style==Crater.BURIED) return;
        int reach=Math.max(12,radius+6);
        int depth=Math.min(top,Math.max(2,radius/2+1));
        int solid=switch (style) {
            case ICE -> id("Rock_Ice");
            case SNOW -> id("Soil_Snow");
            // Hytale's cooled volcanic rock fills the role of a vitrified crust.
            case GLASS,LAVA -> id("Rock_Magma_Cooled");
            default -> id("Soil_Gravel");
        };
        int fragment=id("Lattice_Sky_Stone");
        if (solid<=0 || fragment<=0) return;
        int liquid=switch(style) {
            case LAVA -> lava;
            case LAKE -> water;
            default -> Fluid.EMPTY_ID;
        };
        if (fluids==null || liquid<0) liquid=Fluid.EMPTY_ID;
        int shoreline=top-Math.max(1,depth/2);
        // Four ejecta patterns give intact rims, scattered debris, broken arcs
        // and streaks downrange. Never cut into the new vault or generated builds.
        int pattern=random.nextInt(4);
        double angle=random.nextDouble(Math.PI*2);
        for (int dx=-reach;dx<=reach;dx++) for (int dz=-reach;dz<=reach;dz++) {
            double dist=Math.hypot(dx,dz);
            double t=dist/reach;
            if (t>1) continue;
            int x=p.x+dx,z=p.z+dz;
            if (edge(x)<0 || edge(z)<0) continue;
            int local=surface(x,z);
            if (local<0) continue;
            // Ejecta can land on either side of a slope where the bowl
            // itself cannot be cut without flattening the whole hillside.
            if (t>=.78 && Math.abs(local-top)<=9 && random.nextInt(6)==0) {
                clearLeaves(x,local,z);
                put(index(x,local,z),fragment);
                continue;
            }
            if (Math.abs(local-top)>Math.max(3,depth)) continue;
            int y=Math.min(local,top-(int)Math.round(depth*Math.max(0,1-1.65*t*t)));
            boolean clear=true;
            for (int h=y;h<=local;h++) {
                int i=index(x,h,z);
                if (!natural(i) || blocks.get(i)==AIR) { clear=false; break; }
            }
            if (!clear) continue;
            if (t<.8) {
                clearLeaves(x,local,z);
                put(index(x,y,z),random.nextInt(8)==0 ? fragment : solid);
                for (int h=y+1;h<=local;h++) {
                    int fill=wet || h<=shoreline ? liquid : Fluid.EMPTY_ID;
                    put(index(x,h,z),AIR,RotationTuple.NONE_INDEX,fill);
                }
            } else {
                double wind=Math.cos(Math.atan2(dz,dx)-angle);
                boolean spray=switch (pattern) {
                    case 0 -> t<.92;
                    case 1 -> random.nextInt(3)==0;
                    case 2 -> Math.abs(wind)>.61;
                    default -> wind>random.nextDouble(-.3,.9);
                };
                if (spray || random.nextInt(10)==0) {
                    clearLeaves(x,local,z);
                    put(index(x,local,z),random.nextInt(3)==0 ? fragment : solid);
                }
            }
        }
    }
}
