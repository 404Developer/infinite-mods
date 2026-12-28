package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.interaction.MachineUse.Cost;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.Machine.result;

/** Enamel follows the serialised drive. Removing it never replaces tools, files or fuel. */
final class RoverCoat {
    private RoverCoat() {}
    private static final List<String> COLOURS=List.of("Natural","White","Orange","Magenta","Light_Blue",
        "Yellow","Lime","Pink","Gray","Light_Gray","Cyan","Purple","Blue","Brown","Green","Red","Black");
    private static final List<String> SOURCES=List.of("Plant_Petals_","Ingredient_Crystal_",
        "Lattice_Paintball_","Lattice_Lumen_Paintball_");

    static String rig(int coat,int arm) { return (coat==0?"":"Coat"+coat)+"Rig"+arm; }
    static String name(int coat) { return COLOURS.get(coat).replace('_',' '); }
    static String bands(int pattern) {
        return switch(pattern) { case 1 -> "Rainbow"; case 2 -> "Trans pride"; default -> ""; };
    }
    static String description(int ink,int pattern) {
        return name(ink)+(pattern==0?"":" + "+bands(pattern));
    }

    // A stick and one of each required pigment form an inlaid band.
    // Work on the same private copy as refitting arms and gilding.
    static boolean decorate(SimpleItemContainer tray,short machine,Drive drive,boolean rover) {
        var mix=new PigmentMix();
        boolean stick=false;
        for (short i=0;i<16;i++) {
            var stack=tray.getItemStack(i);
            if (i==machine || ItemStack.isEmpty(stack)) continue;
            String id=stack.getItemId();
            if (rover && id.equals("Ingredient_Stick") && !stick) stick=true;
            else if (!mix.add(id)) return false;
        }
        int next=drive.bands,rgb=drive.rgb();
        if (stick && mix.unique()) {
            next=switch (mix.mask()) {
                case (1<<15)|(1<<2)|(1<<5)|(1<<14)|(1<<12)|(1<<11) -> 1;
                case (1<<4)|(1<<7)|(1<<1) -> 2;
                case 0 -> 0;
                default -> -1;
            };
            if (next<0 || next==drive.bands) return false;
        } else if (!stick && mix.valid()) {
            rgb=mix.rgb();
            if (rgb==drive.rgb()) return false;
        } else return false;
        if (!PigmentMix.pay(tray,machine,1)) return false;
        drive.bands=next;
        drive.coat=PigmentMix.nearest(rgb);
        drive.mixed=PigmentMix.custom(drive.coat,rgb);
        return true;
    }
    private record Paint(int index,ItemStack empty) {}

    static int pigment(String id) {
        for (String prefix:SOURCES) if (id.startsWith(prefix)) {
            String colour=switch (id.substring(prefix.length())) {
                case "Azure" -> "Light_Blue";
                case "Blood" -> "Red";
                case "Storm" -> "Gray";
                case "Void" -> "Black";
                default -> id.substring(prefix.length());
            };
            return Math.max(0,COLOURS.indexOf(colour));
        }
        return 0;
    }

    private static Paint paint(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return null;
        String id=stack.getItemId();
        if (id.equals("Lattice_Solvent")) return new Paint(0,null);
        int n=pigment(id);
        if (n>0) return new Paint(n,null);
        var fluid=LiquidMeasure.drain(stack);
        if (fluid==null || !fluid.liquid().equals("Water") || fluid.amount()<250) return null;
        return new Paint(0,fluid.result());
    }

    static String[] apply(World w,Machine m,GlyphNode target,Direction face,ItemStack stack) {
        var paint=paint(stack);
        if (paint==null) return result(false,"Select petals, a crystal, paint or water");
        if (!target.rover() || target.moving || !m.allows(w,target.pos,face,Kind.USE,stack,"glyph.dye"))
            return result(false,"Protected");
        if (GlyphNode.at(w,target.pos)!=target || !stack.equals(m.node.inventory().getItemStack((short)m.node.selected)))
            return result(false,"Action changed");
        target.ensureDrive(w);
        if (target.drive.rgb()==PigmentMix.colour(paint.index)) return result(false,"Already "+name(paint.index));
        var trial=RoverUse.plan(m.node,Cost.CONSUME,1,paint.empty);
        if (trial==null) return result(false,"Make room for the empty container");
        String state=rig(17*target.drive.bands+paint.index,Equipment.form(target.drive.left));
        long p=target.pos;
        if (!Blocks.setState(w,x(p),y(p),z(p),state)) return result(false,"Cannot change finish");
        target.drive.coat=paint.index;
        target.drive.mixed=-1;
        target.changed(w);
        RoverUse.commit(w,m.node,trial);
        return result(true);
    }

    static String[] use(World w,Machine m,long p,Direction face,BlockType block,ItemStack held) {
        if (ItemStack.isEmpty(held)) return null;
        var type=Blocks.withoutState(block).getId();
        if (type.endsWith("Rover") && RoverHardware.known(type)) {
            var other=GlyphNode.at(w,p);
            if (other!=null && paint(held)!=null) return apply(w,m,other,face,held);
        }
        // A carried Rover can be rinsed in a Kinetic Cauldron with one cup of water.
        if (!type.equals("Kinetic_Cauldron") || !held.getItemId().endsWith("Rover") ||
            !RoverHardware.known(held.getItemId()) || held.getQuantity()!=1) return null;
        if (!m.allows(w,p,face,Kind.USE,held,"glyph.rinse")) return result(false,"Protected");
        var drive=held.getFromMetadataOrNull(Drive.KEY);
        if (drive==null || drive.coat==0) return result(false,"Already clean");
        var tank=FluidLookup.find(w,x(p),y(p),z(p),face.opposite());
        if (tank==null || tank.extract("Water",250,true)!=250) return result(false,"Need 250 mB of water");
        if (Blocks.type(w,x(p),y(p),z(p))!=block || !held.equals(m.node.inventory().getItemStack((short)m.node.selected)))
            return result(false,"Action changed");
        drive.coat=0;
        drive.mixed=-1;
        var trial=RoverUse.plan(m.node,Cost.CONSUME,1,drive.attach(held));
        if (trial==null || tank.extract("Water",250,false)!=250) return result(false,"Rinse failed");
        RoverUse.commit(w,m.node,trial);
        return result(true);
    }
}
