package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Arrays;
import org.joml.Vector3i;

/** A shot can hit a filler, a machine part or the main block. Consult the
 * whole footprint, then let native harvest dismantle only the struck block. */
final class CannonBreak {
    private CannonBreak() {}

    /** Return resistance on a real break, or a negative value to stop the shot. */
    static float pierce(World world,PoweredTools.Use hand,ItemStack paid,ToolRay hit,float weight) {
        var at=hit.block();
        if (at==null || hit.face()==null || !LatticeSettings.cannonDamage()) return -1;
        long root=Blocks.origin(world,at.x,at.y,at.z);
        int x=BlockPos.x(root),y=BlockPos.y(root),z=BlockPos.z(root);
        var block=Blocks.type(world,x,y,z);
        // A secondary explosion could damage terrain outside the checked area.
        if (block==null || block.isUnknown() || block.getExplosionConfig()!=null) return -1;
        float resistance=9*BlockBreaking.hardness(block);
        if (resistance<0 || weight<=resistance) return -1;

        long base=Blocks.base(world,x,y,z);
        long[] parts=spaces(world,base);
        if (!permitted(world,hand,hit,base,parts)) return -1;
        if (hit.sight().user()!=null) {
            // shatter() issues an environment break. First ask ordinary player
            // protection listeners. They may change the hand, claims or block.
            var rotation=Blocks.rotation(world,x,y,z);
            var info=BlockModule.BlockStateInfo.getComponentType();
            var previous=BlockModule.getComponent(info,world,x,y,z);
            for (long part:parts) {
                var point=new Vector3i(BlockPos.x(part),BlockPos.y(part),BlockPos.z(part));
                var type=Blocks.type(world,point.x,point.y,point.z);
                if (type==null || !hand.equipped(world,hit,paid) || !consult(world,hit,point,type,paid)) return -1;
            }
            if (!hand.equipped(world,hit,paid) || !LatticeSettings.cannonDamage()
                    || !rotation.equals(Blocks.rotation(world,x,y,z)) || previous!=BlockModule.getComponent(info,world,x,y,z)
                    || !Arrays.equals(parts,spaces(world,base)) || !permitted(world,hand,hit,base,parts)) return -1;
        }
        if (Blocks.type(world,x,y,z)!=block || Blocks.origin(world,at.x,at.y,at.z)!=root
                || !BlockBreaking.shatter(world,x,y,z)) return -1;
        return resistance;
    }

    private static long[] spaces(World world,long base) {
        return Blocks.spaces(world,BlockPos.x(base),BlockPos.y(base),BlockPos.z(base));
    }

    private static boolean permitted(World world,PoweredTools.Use hand,ToolRay hit,long base,long[] parts) {
        boolean contacted=false;
        for (long pos:parts) {
            var part=new Vector3i(BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
            if (part.equals(hit.block())) contacted=true;
            if (Blocks.base(world,part.x,part.y,part.z)!=base || BlockMotion.partOfLoad(world,pos)
                    || BlockMotion.occupied(world,pos) || KineticPlacement.isInWheel(world,part)
                    || !PoweredTools.allowed(world,hand,part,hit.face(),MachinePermissions.Kind.BREAK,"")) return false;
        }
        return contacted;
    }

    private static boolean consult(World world,ToolRay hit,Vector3i point,BlockType type,ItemStack paid) {
        var event=new BreakBlockEvent(world.getChunkStore(),paid,new Vector3i(point),type);
        try {
            BlockBreaks.consult(hit.sight().user(),event);
            return !event.isCancelled() && point.equals(event.getTargetBlock()) && event.getChunkGrid()==world.getChunkStore()
                && event.getBlockType()==type && type==Blocks.type(world,point.x,point.y,point.z)
                && paid.equals(event.getItemInHand());
        } finally {
            // This is a consultation. A later listener or cell may still refuse.
            event.setCancelled(true);
        }
    }
}
