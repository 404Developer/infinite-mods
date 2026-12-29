package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.side.WrenchRay;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import org.joml.Vector3i;

final class ToolActions extends EntityEventSystem<EntityStore,BreakBlockEvent> {
    ToolActions() {
        super(BreakBlockEvent.class);
        WrenchInteraction.registerTurn(ToolActions::turn);
        WrenchInteraction.registerMenu(ToolActions::inspect);
        WrenchInteraction.register(ToolActions::secondary);
        WrenchRay.register(ToolActions::cover);
    }

    // The shared wrench sees props before its ordinary block fallback. The
    // display is not a pickup target. Use the actual plate on its cable.
    private static boolean cover(World w,CommandBuffer<EntityStore> commands,Ref<EntityStore> actor) {
        var ray=ToolRay.aim(w,actor,8);
        if (ray==null || ray.block()==null) return false;
        var p=ray.block();
        var d=Device.at(w,p.x,p.y,p.z);
        if (d==null || !d.cable()) return false;
        var hit=BlockHit.of(w,commands,actor,p);
        return hit!=null && fitting(d,fittingSide(d,hit))>=6 && secondary(w,commands,actor,p);
    }

    private static boolean secondary(World w,CommandBuffer<EntityStore> commands,Ref<EntityStore> actor,Vector3i p) {
        var motion=commands.getComponent(actor,com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent.getComponentType());
        boolean crouch=motion!=null && motion.getMovementStates()!=null && motion.getMovementStates().crouching;
        var player=commands.getComponent(actor,PlayerRef.getComponentType());
        var bar=commands.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        if (player==null || bar==null || bar.getActiveSlot()<0) return false;
        var held=bar.getInventory().getItemStack(bar.getActiveSlot());
        var d=Device.at(w,p.x,p.y,p.z);
        var original=Blocks.type(w,p.x,p.y,p.z);
        if (ItemStack.isEmpty(held) || !wrench(held.getItemId()) || d==null && !standaloneStorage(original)) return false;
        var position=new Vector3i(p);
        if (!crouch && !WrenchInteraction.ID.equals(held.getItemId())) return inspect(w,commands,actor,p);
        var hit=BlockHit.of(w,commands,actor,p);
        if (hit==null) return true;
        short slot=bar.getActiveSlot();
        var side=fittingSide(d,hit);
        short bay=fitting(d,side);
        if (!crouch && bay<6) return false;
        if (protectedCable(d,bay)) {
            player.sendMessage(Message.raw("Aim at the Facade or fitting first."));
            return true;
        }
        var part=bay<0 ? null : d.bays().getItemStack(bay);
        w.execute(()->{
            if (!actor.isValid() || !actor.equals(player.getReference()) || actor.getStore().getExternalData().getWorld()!=w
                    || actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType())!=bar
                    || slot!=bar.getActiveSlot() || !held.equals(bar.getInventory().getItemStack(slot))) return;
            var now=Blocks.type(w,position.x,position.y,position.z);
            // An adjacent placement can refresh the join mesh before this task runs.
            if (now==original || d!=null && d.cable() && now!=null && original!=null
                    && Blocks.withoutState(now)==Blocks.withoutState(original))
                take(w,player,position,held,d,side,bay,part,bar,slot);
        });
        return true;
    }

    private static boolean standaloneStorage(BlockType block) {
        var base=block==null ? null : Blocks.withoutState(block);
        return base!=null && switch (base.getId()) {
            case "Lattice_Sky_Stone_Chest","Lattice_Smooth_Sky_Stone_Chest",SkyTank.ID -> true;
            default -> false;
        };
    }

    private static boolean wrench(String id) {
        return id.equals("Lattice_Network_Tool") || id.equals("Lattice_Prism_Wrench") || id.equals("Lattice_Ember_Wrench")
            || id.equals(WrenchInteraction.ID);
    }

    // A plate is a thin box. Its rim and its back report the normal of the
    // struck surface, which may point away from its mounting face.
    private static Direction fittingSide(Device d,BlockHit hit) {
        if (d==null || !d.cable()) return hit.face();
        // At a shared corner, the outward face owns its flush rim.
        var normal=hit.face();
        double front=hit.x()*normal.dx+hit.y()*normal.dy+hit.z()*normal.dz;
        if (Math.abs(front-.5)<.001 && fitting(d,normal)>=6) return normal;
        for (var side:Direction.ALL) {
            double depth=hit.x()*side.dx+hit.y()*side.dy+hit.z()*side.dz;
            if (Math.abs(depth-SurfaceDisplays.COVER_CENTER)<=SurfaceDisplays.COVER_HALF_DEPTH+.001
                    && fitting(d,side)>=6) return side;
        }
        return hit.face();
    }

    private static boolean protectedCable(Device d,short bay) {
        return d!=null && d.cable() && bay<0 && !d.bays().isEmpty();
    }

    private static short fitting(Device d,Direction side) {
        if (d==null || !d.cable()) return -1;
        short face=(short)side.ordinal(), cover=(short)(face+6);
        if (!ItemStack.isEmpty(d.bays().getItemStack(cover))) return cover;
        return ItemStack.isEmpty(d.bays().getItemStack(face)) ? -1 : face;
    }

    private static void take(World w,PlayerRef player,Vector3i p,ItemStack held,Device d,Direction side,short bay,ItemStack part,
            InventoryComponent.Hotbar bar,short slot) {
        var actor=player.getReference();
        var type=Blocks.type(w,p.x,p.y,p.z);
        var rules=w.getGameplayConfig().getWorldConfig();
        if (type==null || d!=Device.at(w,p.x,p.y,p.z) || protectedCable(d,bay)
                || !ToolRay.reachable(w,actor,p,bay>=6 ? side : null)
                || !rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(type)
                || com.hytaleinfinite.api.world.StorageTransfer.moving(w,com.hytaleinfinite.api.world.BlockPos.pack(p.x,p.y,p.z))) return;
        if (MachinePermissions.check(new MachinePermissions.Contact(w,player.getUuid(),p.x,p.y,p.z,side,
                MachinePermissions.Kind.BREAK,held.getItemId(),type,held,""))==MachinePermissions.Decision.DENY) return;
        var event=new BreakBlockEvent(w.getChunkStore(),held,new Vector3i(p),type);
        BlockBreaks.consult(actor,event);
        if (event.isCancelled() || !p.equals(event.getTargetBlock()) || event.getChunkGrid()!=w.getChunkStore()
                || event.getBlockType()!=type || type!=Blocks.type(w,p.x,p.y,p.z) || !held.equals(event.getItemInHand())
                || !actor.isValid() || !actor.equals(player.getReference()) || actor.getStore().getExternalData().getWorld()!=w
                || bar!=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType())
                || slot!=bar.getActiveSlot() || !held.equals(bar.getInventory().getItemStack(slot))
                || d!=Device.at(w,p.x,p.y,p.z) || fitting(d,side)!=bay || protectedCable(d,bay)
                || bay>=0 && part!=d.bays().getItemStack(bay)) return;
        var pockets=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        PlaneHarvest.pickup(w,p,d,bay,com.hytaleinfinite.api.item.ContainerPort.of(pockets));
    }

    private static boolean inspect(World w,CommandBuffer<EntityStore> commands,Ref<EntityStore> actor,Vector3i p) {
        var d=Device.at(w,p.x,p.y,p.z);
        if (d==null || d.grid==null) return false;
        var bar=commands.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var player=commands.getComponent(actor,PlayerRef.getComponentType());
        if (bar==null || player==null || bar.getActiveSlot()<0) return false;
        var held=bar.getInventory().getItemStack((short)bar.getActiveSlot());
        if (ItemStack.isEmpty(held) || !held.getItemId().equals("Lattice_Network_Tool")) return false;
        var position=new Vector3i(p);
        short slot=(short)bar.getActiveSlot();
        w.execute(()->{
            if (!actor.isValid() || !actor.equals(player.getReference()) || held!=bar.getInventory().getItemStack(slot)
                    || Device.at(w,position.x,position.y,position.z)!=d) return;
            var user=actor.getStore().getComponent(actor,com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
            var page=NetworkTool.open(player,bar.getInventory(),slot,position);
            if (user!=null && page!=null) user.getPageManager().openCustomPage(actor,actor.getStore(),page);
        });
        return true;
    }

    private static boolean turn(World w,CommandBuffer<EntityStore> commands,Ref<EntityStore> actor,Vector3i p) {
        var d=Device.at(w,p.x,p.y,p.z);
        var player=commands.getComponent(actor,PlayerRef.getComponentType());
        if (d==null || player==null || d.fibre()) return false;
        var block=Blocks.type(w,p.x,p.y,p.z);
        Direction face=Direction.UP;
        if (d.cable() || d.provider() || d.directionalPower()) {
            var hit=ToolRay.aim(w,actor,8);
            if (hit==null || !p.equals(hit.block()) || hit.face()==null) return false;
            face=hit.face();
        }
        if (MachinePermissions.check(new MachinePermissions.Contact(w,player.getUuid(),p.x,p.y,p.z,face,
                MachinePermissions.Kind.USE,"Lattice_Wrench",block,ItemStack.EMPTY,""))==MachinePermissions.Decision.DENY) return false;
        if (d.cable()) {
            if (face.dy==0) return false;
            var part=d.part(face);
            if (!SurfaceDisplays.screen(part)) return false;
            part.setting=(part.setting+1)&3;
            part.changed();
            return true;
        }
        if (d.provider()) {
            if (!PatternDispatch.turn(d,face)) return false;
            player.sendMessage(Message.raw("Provider   /   "+ProviderRules.face(d)));
            return true;
        }
        if (d.bus() || d.tunnel()) {
            d.face=OptionCycle.next(d.face);
            if (d.trunk()) Networks.changed(w,d.pos);
            d.changed();
            player.sendMessage(Message.raw("Socket   /   "+d.face));
            return true;
        }
        var old=Blocks.rotation(w,p.x,p.y,p.z);
        var turn=BlockFrame.of(old).clockwise(face);
        if (!Blocks.reorient(w,p.x,p.y,p.z,turn.rotation())) return false;
        if (d.directionalPower()) {
            Networks.changed(w,d.pos);
            player.sendMessage(Message.raw(d.powerHint(turn)));
        }
        return true;
    }

    @Override public Query<EntityStore> getQuery() { return Player.getComponentType(); }

    @Override public void handle(int index,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                 CommandBuffer<EntityStore> buffer,BreakBlockEvent event) {
        if (!event.isCancelled() && !BlockBreaks.consulting(event) && event.getBlockType()!=null
                && Meteorites.core(event.getBlockType()) && event.getTargetBlock()!=null) {
            var w=store.getExternalData().getWorld();
            var pos=new Vector3i(event.getTargetBlock());
            if (event.getChunkGrid()==w.getChunkStore()) w.execute(()->Meteorites.resurvey(w,pos));
        }
        if (!event.isCancelled() && !BlockBreaks.consulting(event)
                && chunk.getComponent(index,Player.getComponentType()).getGameMode()!=GameMode.Creative)
            PhaseYield.broken(store.getExternalData().getWorld(),chunk.getComponent(index,PlayerRef.getComponentType()),event);
    }
}
