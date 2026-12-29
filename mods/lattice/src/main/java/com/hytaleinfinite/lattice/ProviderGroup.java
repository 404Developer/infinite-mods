package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.TreeSet;

/** Detached machine information for a local or linked provider. A wall, a
 * cable without a fitting, and the rest of this grid are not destinations. */
record ProviderGroup(String name,List<String> machines,boolean assembler) {
    private static final String PROVIDER="Lattice_Pattern_Provider";
    private static final String ASSEMBLER="Lattice_Assembler";

    static ProviderGroup discover(Device provider) {
        var types=new TreeSet<String>();
        var world=provider.grid.world;
        for (var side:Direction.ALL) {
            if (!ProviderRules.all(provider) && provider.face!=side) continue;
            long p=BlockPos.offset(provider.pos,side);
            int x=BlockPos.x(p),y=BlockPos.y(p),z=BlockPos.z(p);
            var block=Blocks.withoutState(Blocks.type(world,x,y,z));
            if (block==null || Blocks.isClear(block)) continue;
            var input=side.opposite();
            var target=Device.facing(world,x,y,z,input);
            if (target!=null) {
                if (target.provider() || target.interfaceUnit() && target.grid==provider.grid) continue;
                if (target.assembler()) {
                    types.add(ASSEMBLER);
                    continue;
                }
            }
            if (ItemLookup.find(world,x,y,z,input)==null && FluidLookup.findAll(world,x,y,z,input).isEmpty()) continue;
            types.add(target==null ? block.getId() : "Lattice_"+target.kind);
        }
        boolean automated=types.contains(ASSEMBLER);
        if (!provider.address.isEmpty()) return new ProviderGroup(provider.address,List.of(),automated);
        return new ProviderGroup(types.size()==1 ? label(types.first()) : "Pattern Provider",List.copyOf(types),automated);
    }

    private static String label(String key) {
        return (key.startsWith("Lattice_") ? key.substring(8) : key).replace('_',' ');
    }

    /** A mixed group can receive processing orders even with an Assembler
     * attached. A named group keeps both the processing route and any
     * detected Assembler so a filtered quick move can address either. */
    boolean accepts(boolean crafting) {
        return crafting ? assembler : !assembler || machines.size()!=1;
    }

    String details() {
        return machines.size()<2 ? "" : String.join(" / ",machines.stream().map(ProviderGroup::label).toList());
    }

    String summary() {
        var text=details();
        return text.length()<=32 ? text : machines.size()+" machines   /   Hover for details";
    }

    ItemStack focus(ItemStack sample) {
        if (ItemStack.isEmpty(sample)) {
            sample=new ItemStack(machines.size()==1 ? machines.getFirst() : PROVIDER);
            if (!IndexEntry.known(sample)) sample=new ItemStack(PROVIDER);
        }
        if (machines.size()<2) return sample;
        var display=sample.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var note=Message.raw("Connected machines");
        for (var machine:machines) note.insert("\n"+label(machine));
        if (display!=null && display.getDescription()!=null) note.insert("\n").insert(display.getDescription());
        return sample.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(display==null ? null : display.getName(),note));
    }
}
