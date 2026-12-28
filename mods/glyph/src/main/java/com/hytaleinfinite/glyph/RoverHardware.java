package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Set;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** Only workshop hardware has a known block-to-item transfer. Other mods own
 * their own block entities and server-issued devices stay under operator control. */
final class RoverHardware {
    private RoverHardware() {}
    private static final Set<String> DEVICES=Set.of(
        "Glyph_Terminal","Glyph_Gilded_Terminal","Glyph_Display","Glyph_Gilded_Display",
        "Glyph_Lenskeeper_Head","Glyph_Archivist_Head",
        "Glyph_Rover","Glyph_Quarry_Rover","Glyph_Orchard_Rover","Glyph_Gilded_Rover",
        "Glyph_Disk_Dock","Glyph_Press","Glyph_Print_Frame","Glyph_Script_Stand","Glyph_Chime","Glyph_Signal_Relay",
        "Glyph_Link_Port","Glyph_Data_Cable","Glyph_Link_Plate","Glyph_Radio","Glyph_Rift_Radio","Glyph_Copper_Sign");

    static boolean known(String id) { return DEVICES.contains(id); }

    static boolean place(World world,long target,ItemStack held,RotationTuple rotation,String text) {
        String id=held.getItemId();
        Drive data=held.getFromMetadataOrNull(Drive.KEY);
        if (data!=null && !id.endsWith("Terminal") && !id.endsWith("Rover")) return false;
        if (!Blocks.place(world,x(target),y(target),z(target),id,rotation)) return false;
        GlyphNode device=GlyphNode.at(world,target);
        if (device==null || !id.equals("Glyph_"+device.kind)) {
            Blocks.place(world,x(target),y(target),z(target),"air",RotationTuple.NONE);
            return false;
        }
        device.pos=target;
        if (device.sign()) CopperSign.place(world,device,text);
        if (device.computer()) {
            device.drive=data==null?null:data.copy();
            device.ensureDrive(world);
            // A placement never inherits a powered session or the old operator.
            device.active=false;
            device.operator="";
            device.changed(world);
        }
        return true;
    }

    static boolean pickup(World world,GlyphNode rover,GlyphNode device) {
        String id="Glyph_"+device.kind;
        if (device.moving || device==rover || !known(id)) return false;
        long p=device.pos;
        if (device.plate() && device.fittedCable) {
            if (!LinkPlate.fit(world,device,false)) return false;
            deliver(world,rover,p,new ItemStack(LinkPlate.CABLE));
            return true;
        }
        var cargo=device.drops();
        ItemStack packed=new ItemStack(id);
        if (MakerHeads.head(device.kind)) packed=MakerHeads.signed(packed);
        if (device.computer() && device.drive!=null) packed=device.drive.copy().attach(packed);
        // Suppress the normal break hooks only during this exact replacement. On
        // failure the session and cargo stay in the original block.
        device.moving=true;
        try {
            if (!Blocks.place(world,x(p),y(p),z(p),"air",RotationTuple.NONE)) return false;
            device.stop();
            deliver(world,rover,p,packed);
            for (ItemStack stack:cargo) deliver(world,rover,p,stack);
            return true;
        } finally { device.moving=false; }
    }

    private static void deliver(World world,GlyphNode rover,long pos,ItemStack stack) {
        int accepted=RoverDrops.insert(rover,stack,false);
        if (accepted<stack.getQuantity()) DroppedItems.drop(world,x(pos)+.5,y(pos)+.4,z(pos)+.5,
            stack.withQuantity(stack.getQuantity()-accepted));
    }
}
