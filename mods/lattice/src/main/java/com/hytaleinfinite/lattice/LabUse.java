package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Arrays;
import org.joml.Vector3i;

/** Four creative survey instruments. Coordinates belong to the held item and
 * the save in which the first corner was selected. */
public final class LabUse extends SimpleInstantInteraction {
    static final BuilderCodec<LabUse> CODEC=BuilderCodec.builder(LabUse.class,LabUse::new,SimpleInstantInteraction.CODEC).build();
    static final KeyedCodec<Integer> MODE=new KeyedCodec<>("LatticeLabMode",Codec.INTEGER);
    static final KeyedCodec<int[]> AREA=new KeyedCodec<>("LatticeLabBox",Codec.INT_ARRAY);
    static final KeyedCodec<String> SAVE=new KeyedCodec<>("LatticeLabWorld",Codec.STRING);
    private static final String[] METEORS={"Surface","Crater","Buried"};

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override protected void firstRun(InteractionType type,InteractionContext context,CooldownHandler cooldown) {
        context.getState().state=InteractionState.Failed;
        var actor=context.getEntity();
        var commands=context.getCommandBuffer();
        var held=context.getHeldItem();
        if (actor==null || commands==null || ItemStack.isEmpty(held)) return;
        var ref=commands.getComponent(actor,PlayerRef.getComponentType());
        if (ref==null) return;
        var world=commands.getExternalData().getWorld();
        world.execute(()->{
            if (!actor.equals(ref.getReference()) || !actor.isValid() || actor.getStore().getExternalData().getWorld()!=world) return;
            var hot=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
            if (hot==null || hot.getActiveSlot()<0 || !held.equals(hot.getInventory().getItemStack((short)hot.getActiveSlot()))) return;
            ref.sendMessage(Message.raw(activate(ref,type==InteractionType.Secondary)));
        });
        context.getState().state=InteractionState.Finished;
    }

    public static String activate(PlayerRef ref,boolean secondary) {
        var actor=ref.getReference();
        if (actor==null || !actor.isValid()) return "Offline";
        var store=actor.getStore();
        var w=store.getExternalData().getWorld();
        if (!w.isInThread() || !Laboratory.creative(ref,w)) return "Creative mode required";
        var hot=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        if (hot==null || hot.getActiveSlot()<0) return "Select a tool";
        short index=hot.getActiveSlot();
        var bar=hot.getInventory();
        var item=bar.getItemStack(index);
        if (ItemStack.isEmpty(item)) return "Select a tool";
        String id=item.getItemId();
        var hand=new Handheld.Handle(ref,bar,index,item);
        var motion=store.getComponent(actor,MovementStatesComponent.getComponentType());
        var states=motion==null ? null : motion.getMovementStates();
        var saved=item.getFromMetadataOrNull(MODE);
        int mode=saved==null ? 0 : Math.clamp(saved,0,3);
        if (secondary && !id.equals("Lattice_Lab_Probe")) {
            if (id.equals("Lattice_Lab_Copier") && states!=null && states.crouching)
                return set(hand,item.withMetadata(AREA,new int[0]),"Corners cleared");
            int next;
            String info;
            switch(id) {
                case "Lattice_Lab_Copier" -> { next=(mode+1)%4; info=(next+1)+" copies per axis"; }
                case "Lattice_Lab_Meteor" -> { next=(mode+1)%3; info=METEORS[next]; }
                case "Lattice_Lab_Eraser" -> { next=(mode+1)%2; info=next==1 ? "Terrain enabled" : "Terrain protected"; }
                default -> { return "Select a lab tool"; }
            }
            return set(hand,item.withMetadata(MODE,next),info);
        }
        var hit=ToolRay.aim(w,actor,32);
        if (hit==null || hit.block()==null || hit.face()==null) return "Aim at a loaded block";
        Vector3i p=hit.block();
        var block=Blocks.type(w,p.x,p.y,p.z);
        if (block==null || MachinePermissions.check(new MachinePermissions.Contact(w,ref.getUuid(),p.x,p.y,p.z,
                hit.face(),MachinePermissions.Kind.USE,id,block,item,""))==MachinePermissions.Decision.DENY) return "Access denied";
        if (id.equals("Lattice_Lab_Probe") && secondary && states!=null && states.crouching
                && block.getId().equals("Cloth_Block_Wool_Red") && ref.hasPermission(LatticeCommand.ADMIN)
                && WorkArea.northEdge(ref,p)) {
            com.hypixel.hytale.server.core.command.system.CommandManager.get().handleCommand(ref,"lattice workarea controls");
            return "Work area controls";
        }
        return switch (id) {
            case "Lattice_Lab_Probe" -> inspect(w,p,hit.face(),secondary);
            case "Lattice_Lab_Meteor" -> LabTerrain.meteor(w,ref,p,mode%3);
            case "Lattice_Lab_Eraser" -> LabTerrain.erase(w,ref,p,mode==1);
            case "Lattice_Lab_Copier" -> select(w,hand,p,hit.face(),mode+1);
            default -> "Select a lab tool";
        };
    }

    private static String set(Handheld.Handle hand,ItemStack next,String reply) {
        return hand.valid() && hand.bar.replaceItemStackInSlot(hand.slot,hand.original,next).succeeded() ? reply : "Tool moved";
    }

    private static String select(World w,Handheld.Handle hand,Vector3i p,Direction side,int repeat) {
        var item=hand.original;
        String save=w.getWorldConfig().getUuid().toString();
        int[] box=item.getFromMetadataOrNull(AREA);
        if (box==null || box.length!=3 && box.length!=6 || !save.equals(item.getFromMetadataOrNull(SAVE)))
            return set(hand,item.withMetadata(SAVE,save).withMetadata(AREA,new int[]{p.x,p.y,p.z}),"First corner "+p.x+", "+p.y+", "+p.z);
        if (box.length==3) {
            box=Arrays.copyOf(box,6);
            box[3]=p.x; box[4]=p.y; box[5]=p.z;
            return set(hand,item.withMetadata(AREA,box),"Second corner "+p.x+", "+p.y+", "+p.z);
        }
        return LabTerrain.copy(w,hand.player,box,new Vector3i(p).add(side.dx,side.dy,side.dz),repeat);
    }

    private static String inspect(World w,Vector3i p,Direction face,boolean details) {
        var d=Device.at(w,p.x,p.y,p.z);
        if (d!=null && d.part(face)!=null) d=d.part(face);
        String info=w.getName()+"   /   "+p.x+", "+p.y+", "+p.z+"   /   "+Blocks.type(w,p.x,p.y,p.z).getId();
        if (d!=null && d.grid!=null) {
            var g=d.grid;
            info+="\n"+d.kind+"   /   "+g.status(d)+"   /   "+g.plan.parts().size()+" segments";
            if (details) info+="\n"+g.nodes.stream().filter(Device::online).count()+" online   /   "+g.racks.size()
                +" racks   /   "+g.processors.size()+" processors   /   "+g.plan.bridges().size()+" links";
        }
        if (details) {
            var power=EnergyLookup.find(w,p.x,p.y,p.z,face);
            var fluid=FluidLookup.find(w,p.x,p.y,p.z,face);
            var items=ItemLookup.find(w,p.x,p.y,p.z,face);
            info+="\n"+face+"   /   "+(items!=null ? "Items" : "No items")
                +(fluid==null ? "" : "   /   "+fluid.amount()+" mB "+fluid.fluid())
                +(power==null ? "" : "   /   "+power.getAmount()+" of "+power.getCapacity()+" E");
        }
        return info;
    }
}
