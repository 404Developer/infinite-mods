package com.hytaleinfinite.glyph;

import com.hypixel.hytale.protocol.ModelAttachment;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;

/** Only the display properties travel to viewers. The actual drive stays in its slot. */
record RoverItem(String kind,String name,int number,int fuel,int enamel,String left,String right,boolean inverted) {
    static boolean supports(String id) {
        return id.endsWith("Rover") && RoverHardware.known(id);
    }

    static RoverItem read(ItemStack item) {
        if (ItemStack.isEmpty(item) || !supports(item.getItemId())) return null;
        var kind=item.getItemId().substring("Glyph_".length());
        var saved=item.getFromMetadataOrNull(Drive.KEY);
        var drive=saved==null?new Drive():saved;
        Equipment.configure(drive,kind);
        return new RoverItem(kind,drive.label,drive.serial,drive.fuel,drive.finish(),
            id(drive.left),id(drive.right),drive.inverted());
    }

    private static String id(ItemStack item) { return ItemStack.isEmpty(item)?"":item.getItemId(); }
    String title() { return name.isBlank()?kind.replace('_',' '):name; }
    private static String arm(String id) {
        return id.isEmpty()?"Empty":id.replaceFirst("^(Weapon_|Tool_|Glyph_|Bench_)","").replace('_',' ');
    }

    String summary() {
        return "\n"+kind.replace('_',' ')+"\n"+(number>=0?"No. "+number:"Unused")+"\n\nFuel  "+fuel+
            "\nFinish  "+RoverCoat.description(enamel%17,enamel/17)+"\n\nLeft\n"+arm(left)+"\n\nRight\n"+arm(right);
    }

    ModelAttachment[] parts() {
        var chassis=kind.equals("Quarry_Rover")?"Rover":kind;
        var prefix="Characters/Infinite/Glyph/Rigs/"+chassis+"_";
        var texture="Blocks/Infinite/Glyph/Equipment/"+chassis+(enamel==0?"":"_"+enamel)+".png";
        var parts=new ArrayList<ModelAttachment>();
        parts.add(new ModelAttachment(prefix+"Body.blockymodel",texture,null,null));
        int l=Equipment.form(left),r=Equipment.form(right);
        if (l!=0) parts.add(new ModelAttachment(prefix+"Left"+l+".blockymodel",texture,null,null));
        if (r!=0) parts.add(new ModelAttachment(prefix+"Right"+r+".blockymodel",texture,null,null));
        return parts.toArray(ModelAttachment[]::new);
    }
}
