package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3i;

/** Resolve the exact occupied layers before reserving a payment. Keep that
 * snapshot through permission checks, including callbacks from other mods. */
record EntropyUse(World world, ToolRay hit, BlockType block, int rotation, Fluid fluid, int level) {
    enum Action { HEAT, COOL, SMELT, IGNITE, PRIME }
    record Plan(Action action,String solid,int turn,String liquid,int depth,List<ItemStack> drops) {
        Plan(Action action) {
            this(action,BlockType.EMPTY_KEY,RotationTuple.NONE_INDEX,null,0,List.of());
        }
    }

    static EntropyUse target(World w,ToolRay hit) {
        var p=hit.block();
        var type=Blocks.type(w,p.x,p.y,p.z);
        if (type==null || type.isUnknown() || p.y<=0) return null;
        var fluid=Fluids.fluid(w,p.x,p.y,p.z);
        if (fluid==null && type==BlockType.EMPTY) return null;
        return new EntropyUse(w,hit,type,Blocks.rotation(w,p.x,p.y,p.z).index(),fluid,Fluids.level(w,p.x,p.y,p.z));
    }

    private boolean stable() {
        var p=hit.block();
        long pos=BlockPos.pack(p.x,p.y,p.z);
        return Blocks.type(world,p.x,p.y,p.z)==block && Blocks.rotation(world,p.x,p.y,p.z).index()==rotation
            && Fluids.fluid(world,p.x,p.y,p.z)==fluid && Fluids.level(world,p.x,p.y,p.z)==level
            && !BlockMotion.partOfLoad(world,pos) && !KineticPlacement.isInWheel(world,p);
    }

    private EntropyRecipe match(boolean cool,String key,String state) {
        for (var r:EntropyRecipe.candidates(cool,key,fluid)) {
            if ((!block.isState() || r.selectsState()) && r.matches(state,rotation,level,Fluids.isSource(fluid))) return r;
        }
        return null;
    }

    Plan plan(boolean cool,boolean automatic) {
        var p=hit.block();
        var base=Blocks.withoutState(block);
        if (base==null || !stable()) return null;
        if (!cool && fluid==null && base.getId().equals("Lattice_Pulse_Charge")) return new Plan(Action.PRIME);
        // Neither a configurable recipe nor a furnace fallback may overwrite
        // an inventory, part of a structure or the filler of a larger block.
        if (block!=BlockType.EMPTY && (block.getBlockEntity()!=null || base.getBlockEntity()!=null
                || Blocks.base(world,p.x,p.y,p.z)!=BlockPos.pack(p.x,p.y,p.z)
                || Blocks.spaces(world,p.x,p.y,p.z).length!=1)) return null;
        String key=block==BlockType.EMPTY ? null : base.getId();
        String state=Blocks.state(world,p.x,p.y,p.z);
        // Once a cooling rule matches, a bad output or a denial must not
        // cause a dispenser to heat the target instead.
        EntropyRecipe r=cool || automatic ? match(true,key,state) : null;
        if (r==null && !cool) r=match(false,key,state);
        if (r!=null) return transform(r,state);
        if (cool || fluid!=null || block==BlockType.EMPTY || block.isState()) return null;
        String id=block.getId();
        if (id.startsWith("Rock_") && id.endsWith("_Cobble"))
            return solid(Action.SMELT,id.substring(0,id.length()-7),RotationTuple.NONE_INDEX,List.of());
        if (id.startsWith("Wood_") && id.endsWith("_Trunk"))
            return solid(Action.SMELT,BlockType.EMPTY_KEY,RotationTuple.NONE_INDEX,List.of(new ItemStack("Ingredient_Charcoal")));
        var products=smelt(block);
        if (products.isEmpty()) return new Plan(Action.IGNITE);
        var drops=new ArrayList<>(products);
        String placed=BlockType.EMPTY_KEY;
        for (int i=0;i<drops.size();i++) {
            var item=drops.get(i);
            String product=item.getBlockKey();
            if (product==null || product.isEmpty() || !Planes.plain(BlockType.getAssetMap().getAsset(product))
                    || !item.isStackableWith(new ItemStack(item.getItemId()))) continue;
            placed=product;
            if (item.getQuantity()==1) drops.remove(i);
            else drops.set(i,item.withQuantity(item.getQuantity()-1));
            break;
        }
        return solid(Action.SMELT,placed,RotationTuple.NONE_INDEX,drops);
    }

    private Plan solid(Action action,String id,int turn,List<ItemStack> drops) {
        var type=BlockType.getAssetMap().getAsset(id);
        if (type==null || type.isUnknown() || type.getBlockEntity()!=null) return null;
        if (type!=BlockType.EMPTY) {
            var boxes=BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
            if (boxes==null || boxes.protrudesUnitBox()) return null;
        }
        if (fluid==null && type==block && rotation==turn) return null;
        return new Plan(action,id,turn,null,0,drops);
    }

    private Plan transform(EntropyRecipe r,String state) {
        var drops=new ArrayList<ItemStack>();
        for (var d:r.drops()) {
            var stack=new ItemStack(d.item(),d.count());
            if (!IndexEntry.known(stack) || stack.getQuantity()>stack.getItem().getMaxStack()) return null;
            drops.add(stack);
        }
        var action=r.cool() ? Action.COOL : Action.HEAT;
        if (r.outputBlock()!=null) {
            var type=BlockType.getAssetMap().getAsset(r.outputBlock());
            if (type==null || type.isUnknown() || type.getBlockEntity()!=null || type==BlockType.EMPTY) return null;
            String selected=r.outputState();
            if (selected!=null && !Blocks.DEFAULT_STATE.equals(selected)) {
                type=type.getBlockForState(selected);
                if (type==null || type==BlockType.EMPTY) return null;
            } else if (selected==null && r.keepProperties() && block.isState()) {
                var same=type.getBlockForState(state);
                if (same!=null && !same.isUnknown() && same!=BlockType.EMPTY) type=same;
            }
            int turn=r.outputRotation(block==BlockType.EMPTY ? RotationTuple.NONE_INDEX : rotation);
            return solid(action,type.getId(),turn,drops);
        }
        if (r.outputFluid()==null) return solid(action,BlockType.EMPTY_KEY,RotationTuple.NONE_INDEX,drops);
        String id=r.outputFluid();
        var next=Fluid.getAssetMap().getAsset(id);
        if (next==null || next.isUnknown()) return null;
        int depth=r.keepLevel() && Fluids.isSource(next)==Fluids.isSource(fluid) ? level : r.outputLevel();
        if (block==BlockType.EMPTY && fluid==next && level==depth) return null;
        return new Plan(action,BlockType.EMPTY_KEY,RotationTuple.NONE_INDEX,id,depth,drops);
    }

    boolean apply(Plan plan,PoweredTools.Use hand,ItemStack paid) {
        var p=hit.block();
        String product=switch (plan.action) {
            case IGNITE -> "Fire";
            case PRIME -> block.getId();
            default -> plan.liquid!=null ? plan.liquid : plan.solid;
        };
        if (!hand.equipped(world,hit,paid) || !stable() || !PoweredTools.allowed(world,hand,p,hit.face(),Kind.USE,product))
            return false;
        if (plan.action==Action.PRIME) {
            var d=Device.at(world,p.x,p.y,p.z);
            return d!=null && hand.valid() && stable() && PulseCharge.prime(d,hand.owner());
        }
        if (plan.action==Action.IGNITE) {
            var f=hit.face();
            var q=new Vector3i(p).add(f.dx,f.dy,f.dz);
            return Blocks.type(world,q.x,q.y,q.z)==BlockType.EMPTY && Fluids.fluid(world,q.x,q.y,q.z)==null
                && PoweredTools.allowed(world,hand,q,f,Kind.PLACE,"Fire")
                && hand.equipped(world,hit,paid) && stable() && !BlockMotion.partOfLoad(world,BlockPos.pack(q.x,q.y,q.z))
                && Fluids.fluid(world,q.x,q.y,q.z)==null && Fluids.set(world,q.x,q.y,q.z,"Fire",9);
        }

        boolean material=!BlockType.EMPTY_KEY.equals(plan.solid);
        boolean place=material || plan.liquid!=null;
        if (block!=BlockType.EMPTY && !PoweredTools.allowed(world,hand,p,hit.face(),Kind.BREAK,product)
                || place && !PoweredTools.allowed(world,hand,p,hit.face(),Kind.PLACE,product)
                || !hand.equipped(world,hit,paid) || !stable()) return false;
        if (material && (block==BlockType.EMPTY || fluid!=null) && BlockMotion.occupied(world,BlockPos.pack(p.x,p.y,p.z))) return false;
        if (!replace(plan,p)) return false;
        if (!plan.drops.isEmpty()) DroppedItems.scatter(world,p.x,p.y,p.z,plan.drops);
        return true;
    }

    private boolean replace(Plan plan,Vector3i p) {
        boolean changeFluid=fluid!=null || plan.liquid!=null;
        if (changeFluid && !Fluids.writeReady(world,p.x,p.y,p.z,plan.liquid)) return false;
        boolean changeBlock=!block.getId().equals(plan.solid) || block!=BlockType.EMPTY && rotation!=plan.turn;
        if (changeBlock && !PrismGrowth.replace(world,p.x,p.y,p.z,plan.solid,plan.turn)) return false;
        if (changeFluid && !Fluids.set(world,p.x,p.y,p.z,plan.liquid,plan.depth)) {
            if (changeBlock) PrismGrowth.replace(world,p.x,p.y,p.z,block.getId(),rotation);
            return false;
        }
        return true;
    }

    void show(Plan plan) {
        var store=world.getEntityStore().getStore();
        var end=hit.end();
        if (plan.action==Action.COOL) {
            ParticleUtil.spawnParticleEffect("Block_Gem_Sparks",end,store);
            return;
        }
        boolean steam=plan.action==Action.HEAT;
        if (steam) ParticleUtil.spawnParticleEffect("Lattice_Steam",end,store);
        int sound=SoundEvent.getAssetMap().getIndexOrDefault(steam
            ? "SFX_Goblin_Flamethrower_Extinguish" : "SFX_Torch_Ignite",-1);
        if (sound>=0) SoundUtil.playSoundEvent3d(sound,SoundCategory.SFX,end.x,end.y,end.z,.85f,steam ? 1.23f : 1f,store);
    }

    // Plan every drop before consuming the block. A partial recipe would
    // silently destroy the unprocessed remainder. Use the live furnace index
    // so resource ingredients and recipes from other mods work here too.
    private static boolean unchanged(BlockType type,List<ItemStack> products) {
        return products.stream().anyMatch(s->type.getId().equals(s.getItemId()) || type.getId().equals(s.getBlockKey()));
    }

    private static List<ItemStack> smelt(BlockType type) {
        var products=furnaceProducts(type);
        return unchanged(type,products) ? List.of() : products;
    }

    private static List<ItemStack> furnaceProducts(BlockType type) {
        if (!Planes.plain(type)) return List.of();
        var products=new ArrayList<ItemStack>();
        for (var drop:BlockBreaking.drops(type,type.getId())) {
            var recipe=MachineRecipes.find("Furnace",drop);
            String material=drop.getItemId();
            // Some deposits release their host already in its final form.
            // Leave that material intact, even when a cracked seam yields
            // no metal. Only an actual ore drop can produce a bar.
            if (recipe==null && type.getId().startsWith("Ore_") && switch(material) {
                case "Soil_Dirt","Rock_Calcite","Rock_Magma_Cooled" -> true;
                default -> false;
            }) {
                products.add(drop);
                continue;
            }
            if (recipe==null || material.startsWith("Rock_") && material.endsWith("_Cobble")) {
                // Hytale ore deposits also drop host cobble. It uses the same
                // heat conversion as a placed cobble block, outside the Furnace.
                if (!material.startsWith("Rock_") || !material.endsWith("_Cobble")) return List.of();
                var stone=new ItemStack(material.substring(0,material.length()-7),drop.getQuantity());
                if (!IndexEntry.known(stone) || stone.getQuantity()>stone.getItem().getMaxStack()) return List.of();
                products.add(stone);
                continue;
            }
            var inputs=MachineRecipes.ingredients(recipe);
            if (inputs.size()!=1) return List.of();
            int cost=inputs.getFirst().getQuantity();
            if (cost<1 || drop.getQuantity()%cost!=0) return List.of();
            for (int i=0;i<drop.getQuantity()/cost;i++) {
                var outputs=MachineRecipes.made(recipe,java.util.concurrent.ThreadLocalRandom.current());
                if (outputs.isEmpty()) return List.of();
                for (var output:outputs) {
                    if (!IndexEntry.known(output) || output.getQuantity()>output.getItem().getMaxStack()) return List.of();
                    products.add(output);
                }
            }
        }
        return products;
    }
}
