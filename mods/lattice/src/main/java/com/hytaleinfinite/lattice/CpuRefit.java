package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import org.joml.Vector3i;

/** The frame stays in the wall. An idle unit can exchange the single item
 * fitted inside it. The new block takes over the policy and local charge. */
final class CpuRefit {
    private CpuRefit() {}

    private static String fitting(ItemStack hand,boolean crouching) {
        if (ItemStack.isEmpty(hand)) return crouching ? "Crafting_Unit" : null;
        int tier=Cell.memoryTier(hand);
        if (tier>0) return "Crafting_Storage_"+tier+"K";
        return switch (hand.getItemId()) {
            case "Lattice_Storage_Monitor" -> "Crafting_Monitor";
            case "Lattice_Engineering_Processor" -> "Crafting_Accelerator";
            default -> null;
        };
    }

    private static ItemStack component(Device d) {
        if (d.storageUnit()) return new ItemStack("Lattice_Memory_"+d.kind.substring("Crafting_Storage_".length()));
        return switch (d.kind) {
            case "Crafting_Monitor" -> new ItemStack("Lattice_Storage_Monitor");
            case "Crafting_Accelerator" -> new ItemStack("Lattice_Engineering_Processor");
            default -> null;
        };
    }

    private static RotationTuple rotation(World world,Vector3i at,Direction side,String kind) {
        if (side!=null && side.dy==0 && kind.equals("Crafting_Monitor"))
            for (var turn:RotationTuple.VALUES)
                if (Direction.UP.toWorld(turn)==Direction.UP && Direction.SOUTH.toWorld(turn)==side) return turn;
        return Blocks.rotation(world,at.x,at.y,at.z);
    }

    // A null reply lets normal console interaction proceed.
    static String use(PlayerRef user,Player player,World world,Vector3i at,Direction side,boolean crouching,
                      Device d,ItemContainer bar,short slot,ItemStack hand) {
        String kind=fitting(hand,crouching);
        if (kind==null || kind.equals(d.kind)) return null;
        boolean installing=!ItemStack.isEmpty(hand);
        if (installing && !hand.isStackableWith(new ItemStack(hand.getItemId()))) return "Use a plain component";
        String id="Lattice_"+kind;
        var target=Blocks.type(world,at.x,at.y,at.z);
        if (target==null) return "Unit unavailable";
        for (var action:List.of(MachinePermissions.Kind.BREAK,MachinePermissions.Kind.PLACE)) {
            var contact=new MachinePermissions.Contact(world,user.getUuid(),at.x,at.y,at.z,
                side!=null ? side.opposite() : Direction.DOWN,action,"Lattice_"+d.kind,target,
                installing ? hand : ItemStack.EMPTY,id);
            if (MachinePermissions.check(contact)==MachinePermissions.Decision.DENY) return "Unit protected";
        }
        if (Device.at(world,at.x,at.y,at.z)!=d || d.processor==null || d.grid==null || !d.grid.current())
            return "Wait for the network to rebuild";
        if (d.processor.parts().stream().anyMatch(Device::occupied)) return "Crafting CPU busy";
        var actor=user.getReference();
        var inventory=ContainerPort.of(InventoryComponent.getCombined(actor.getStore(),actor,
            InventoryComponent.STORAGE_HOTBAR_BACKPACK));
        var old=component(d);
        boolean pay=installing && player.getGameMode()!=GameMode.Creative;
        if (old!=null && !(pay && hand.getQuantity()==1) && inventory.insert(old,true)!=1) return "Inventory full";
        var turn=rotation(world,at,side,kind);
        // Close the old power routes before copying this node's share.
        // Inventory and block callbacks must run outside the shared lock.
        int charge;
        synchronized (Interworld.class) {
            if (d.local.held!=0) return "Crafting CPU busy";
            Networks.changed(world,d.pos);
            charge=d.local.saved();
        }
        if (pay && (!hand.equals(bar.getItemStack(slot)) || !bar.removeItemStackFromSlot(slot,1).succeeded()))
            return "Component moved";
        if (Device.at(world,at.x,at.y,at.z)!=d || !Blocks.place(world,at.x,at.y,at.z,id,turn)) {
            if (pay) give(world,at,inventory,hand.withQuantity(1));
            return "Unit unchanged";
        }
        var next=Device.at(world,at.x,at.y,at.z);
        next.mode=d.mode;
        next.local.load(charge);
        next.changed();
        if (old!=null) give(world,at,inventory,old);
        return installing ? "Component fitted" : "Component returned";
    }

    private static void give(World world,Vector3i at,ContainerPort inventory,ItemStack part) {
        if (inventory.insert(part,false)!=1) DroppedItems.scatter(world,at.x,at.y,at.z,List.of(part));
    }
}
