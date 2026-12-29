package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import com.hytaleinfinite.api.fluid.FluidContainers;
import java.util.UUID;

/** Saved with a player order, including one dispatched to a linked world.
 * No references to a visiting entity, its UI, or a live cross-world processor. */
final class JobNotice {
    static final BuilderCodec<JobNotice> CODEC=BuilderCodec.builder(JobNotice.class,JobNotice::new)
        .append(new KeyedCodec<>("Player",Codec.UUID_STRING),(n,v)->n.player=v,n->n.player).add()
        .append(new KeyedCodec<>("Product",Codec.STRING),(n,v)->n.product=v,n->n.product).add()
        .append(new KeyedCodec<>("Fluid",Codec.BOOLEAN),(n,v)->n.fluid=v,n->n.fluid).add()
        .append(new KeyedCodec<>("Batches",Codec.INTEGER),(n,v)->n.batches=v,n->n.batches).add()
        .build();

    private UUID player;
    private String product="";
    private boolean fluid;
    private int batches;

    static JobNotice create(UUID id,ItemStack result,int batches) {
        if (id==null || ItemStack.isEmpty(result)) return null;
        var notice=new JobNotice();
        notice.player=id;
        var liquid=FluidParcel.fluid(result);
        notice.fluid=liquid!=null;
        notice.product=liquid==null ? result.getItemId() : liquid;
        notice.batches=batches;
        return notice;
    }

    static void completed(Device cpu) {
        var notice=cpu.notice;
        cpu.notice=null;
        if (notice!=null && notice.player!=null && TerminalOptions.notices(notice.player)) {
            try { notice.deliver(); }
            catch (RuntimeException error) {
                // A disconnect or stale icon must never interrupt CPU settlement.
                System.getLogger(JobNotice.class.getName()).log(System.Logger.Level.WARNING,
                    "Could not show Lattice order notification",error);
            }
        }
    }

    private void deliver() {
        var viewer=Universe.get().getPlayer(player);
        if (viewer==null || batches<=0 || product.isBlank()) return;
        var icon=fluid ? FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),product) : new ItemStack(product);
        var detail=Message.raw(batches+(batches==1 ? " batch   /   " : " batches   /   "));
        if (fluid) detail.insert(IndexEntry.title(FluidContainers.name(product)));
        else if (IndexEntry.known(icon)) detail.insert(icon.getItem().getTranslationMessage());
        else detail.insert(IndexEntry.title(product));
        if (!IndexEntry.known(icon)) icon=new ItemStack("Lattice_Crafting_Monitor");
        NotificationUtil.sendNotification(viewer.getPacketHandler(),Message.raw("Lattice order complete"),detail,icon.toPacket());
    }
}
