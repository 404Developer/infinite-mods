package com.hytaleinfinite.lattice;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.arcane.Enchantments;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.mining.BeamMaterials;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Physical dies and inscribed tools stay in the plane. Only the installed
 * hardware affects a cut. Neither a filter nor a Memory Card grants an effect. */
record PlaneRunes(int efficiency,int economy,int extra,boolean intact) {
    static final PlaneRunes NONE=new PlaneRunes(0,0,0,false);
    private static boolean circuitry;

    static void connect() {
        circuitry=PluginManager.get().getPlugin(new PluginIdentifier("Infinite","Circuitry"))!=null;
    }

    static boolean accepts(ItemStack gear) {
        return !ItemStack.isEmpty(gear) && gear.getQuantity()==1 && !read(gear).equals(NONE);
    }

    private static PlaneRunes read(ItemStack gear) {
        return switch (gear.getItemId()) {
            case "Lattice_Calculation_Press" -> new PlaneRunes(1,0,0,false);
            case "Lattice_Logic_Press" -> new PlaneRunes(0,1,0,false);
            case "Lattice_Engineering_Press" -> new PlaneRunes(0,0,1,false);
            case "Lattice_Silicon_Press" -> new PlaneRunes(0,0,0,true);
            default -> circuitry ? Arcane.read(gear) : NONE;
        };
    }

    static PlaneRunes on(Device d) {
        var result=NONE;
        for (short i=0;i<d.bayCount();i++) {
            var gear=d.bays().getItemStack(i);
            if (ItemStack.isEmpty(gear) || gear.getQuantity()!=1) continue;
            var r=read(gear);
            result=new PlaneRunes(result.efficiency+r.efficiency,result.economy+r.economy,
                Math.min(6,result.extra+r.extra),result.intact || r.intact);
        }
        return result;
    }

    private double cutting(float hardness,long items) {
        int special=extra+(intact ? 1 : 0);
        double factor=(special==0 ? 1 : 8*special)*Math.pow(0.85,efficiency);
        return (1+Math.max(0,hardness)+items)*factor;
    }

    double draw(BlockType target,long items) {
        return economy>0 && ThreadLocalRandom.current().nextInt(economy+1)>0
            ? 0 : cutting(BlockBreaking.hardness(target),items);
    }

    String summary() {
        return (intact ? "Keep intact" : extra>0 ? "Minerals +"+extra : "Normal drops")
            +(economy==0 ? "" : " / "+(100*economy/(economy+1))+"% free cuts");
    }

    String example() {
        double price=cutting(BlockBreaking.STONE,1)*LatticeSettings.usage().multiplier();
        return "Stone cut   /   "+(price<0.01 ? "<0.01" : String.format(java.util.Locale.ROOT,"%.2f",price))+" E";
    }

    static boolean soft(BlockType block) {
        var id=block.getId();
        var gather=block.getGathering();
        return (id.startsWith("Plant_Grass_") || id.startsWith("Plant_Flower_")) && !block.isState()
            && block.getBlockEntity()==null && block.getFarming()==null && block.getDamageToEntities()<=0
            && gather!=null && !gather.isHarvestable() && gather.isSoft() && gather.getSoft()!=null;
    }

    List<ItemStack> mine(BlockType block,boolean prism,boolean soft) {
        String id=block.getId();
        var item=block.getItem();
        // A flawless source is only portable intact inside a spatial region.
        if (id.equals(PrismGrowth.SOURCES.getFirst())) return BlockBreaking.drops(block,id);
        if (intact && !block.isState() && item!=null && item.hasBlockType() && id.equals(item.getId())
                && id.equals(item.getBlockId())) return List.of(new ItemStack(id));
        // Native breaks drop the base item by default. Online and other
        // visual state IDs cannot be inserted as inventory items.
        String fallback=Blocks.withoutState(block).getId();
        if (soft) {
            var rule=block.getGathering().getSoft();
            var table=rule.getDropListId();
            if (table!=null && !table.isBlank())
                return List.copyOf(com.hypixel.hytale.server.core.modules.item.ItemModule.get().getRandomItemDrops(table));
            var out=rule.getItemId();
            return List.of(new ItemStack(out==null || out.isBlank() ? fallback : out));
        }
        if (prism) return List.of(new ItemStack("Lattice_Prism",4+(intact ? 0 : extra)));
        if (PrismGrowth.CLUSTER.equals(id)) return List.of(new ItemStack("Ingredient_Crystal_Purple",4+extra));
        var normal=BlockBreaking.drops(block,fallback);
        if (intact || extra==0) return normal;
        for (int i=0;i<normal.size();i++) {
            var stack=normal.get(i);
            String product=stack.getItemId();
            if (id.equals(product)) continue;
            if (!(id.startsWith("Ore_") && product.startsWith("Ore_"))
                    && !(circuitry && Arcane.mineral(id,product))) continue;
            var drops=new ArrayList<>(normal);
            int total=stack.getQuantity()+extra;
            int cap=stack.getItem().getMaxStack();
            if (cap<1) return normal;
            drops.set(i,stack.withQuantity(Math.min(total,cap)));
            for (int n=total-cap;n>0;n-=cap) drops.add(stack.withQuantity(Math.min(n,cap)));
            return drops;
        }
        return normal;
    }

    // Keep optional plugin classes out of the standalone loading path.
    private static final class Arcane {
        static boolean mineral(String block,String id) { return BeamMaterials.isDepositProduct(block,id); }

        static PlaneRunes read(ItemStack gear) {
            var page=Enchantments.stored(gear);
            if (page!=null) return switch (page.id()) {
                case "circuitry:harvest" -> new PlaneRunes(page.rank(),0,0,false);
                case "circuitry:induction","circuitry:mend" -> new PlaneRunes(0,page.rank(),0,false);
                case "circuitry:yield" -> new PlaneRunes(0,0,Math.min(6,page.rank()),false);
                case "circuitry:specimen" -> new PlaneRunes(0,0,0,true);
                default -> NONE;
            };
            if (gear.isBroken() || !Glyph.equipment(gear)
                    || !Glyph.HARVEST.supports(gear) && !Glyph.YIELD.supports(gear)) return NONE;
            return new PlaneRunes(Glyph.HARVEST.level(gear),Math.max(Glyph.INDUCTION.level(gear),Glyph.MEND.level(gear)),
                Math.min(6,Glyph.YIELD.level(gear)),Glyph.SPECIMEN.level(gear)>0);
        }
    }
}
