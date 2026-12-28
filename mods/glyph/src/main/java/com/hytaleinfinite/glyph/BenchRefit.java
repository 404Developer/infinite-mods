package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Objects;

/** Use the hotbar as three rows of three at a normal Workbench. A dynamic
 * recipe must carry the actual computer's filesystem and fitted tools. */
final class BenchRefit {
    private BenchRefit() {}

    static String apply(World world,PlayerRef player,String product) {
        var ref=player.getReference();
        var store=world.getEntityStore().getStore();
        if (ref==null || !ref.isValid() || ref.getStore()!=store) return "Enter a world first.";
        // TargetBuffer continues while the predicate is true. Skip air and
        // stop at the first occupied cell, including a bench's filler cells.
        var p=TargetUtil.getTargetBlockOrigin(ref,id->id==0,5,store);
        var block=p==null?null:Blocks.type(world,p.x,p.y,p.z);
        if (block==null || !"Bench_WorkBench".equals(Blocks.withoutState(block).getId()))
            return "Look at a Workbench within five blocks.";
        if (MachinePermissions.registered() && MachinePermissions.check(new MachinePermissions.Contact(world,player.getUuid(),
                p.x,p.y,p.z,Direction.DOWN,MachinePermissions.Kind.USE,"Bench_WorkBench",block,ItemStack.EMPTY,""))
                ==MachinePermissions.Decision.DENY) return "Workbench access denied.";
        var bar=store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        if (bar==null) return "Hotbar unavailable.";
        return craft(bar.getInventory(),product);
    }

    private static short cell(int i) { return (short)(i+i/3); }
    static String craft(ItemContainer bar,String product) {
        if (bar.getCapacity()<9) return "Nine hotbar slots required.";
        var tray=new SimpleItemContainer((short)16);
        for (short i=0;i<9;i++) {
            var stack=bar.getItemStack(i);
            if (!ItemStack.isEmpty(stack) && !tray.setItemStackForSlot(cell(i),stack,false).succeeded())
                return "Unable to stage hotbar.";
        }
        var plan=Retrofit.preview(tray);
        if (plan==null || !product.isEmpty() && !plan.machine().getItemId().equals(product))
            return "Use only the refit parts in hotbar rows 1–3, 4–6 and 7–9.";
        var replaced=new java.util.ArrayList<Short>();
        boolean committed=false;
        try {
            for (short i=0;i<9;i++) {
                var old=tray.getItemStack(cell(i));
                var next=plan.tray().getItemStack(cell(i));
                if (Objects.equals(old,next)) continue;
                if (!Objects.equals(old,bar.getItemStack(i)) || !bar.setItemStackForSlot(i,next,false).succeeded())
                    return "Hotbar changed. Try again.";
                replaced.add(i);
            }
            committed=true;
            return "Refitted "+RecipeCard.plain(plan.machine().getItemId())+" in slot "+(1+plan.slot()/4*3+plan.slot()%4)+".";
        } finally {
            if (!committed) for (short i:replaced.reversed()) bar.setItemStackForSlot(i,tray.getItemStack(cell(i)),false);
        }
    }
}
