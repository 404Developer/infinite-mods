package com.hytaleinfinite.glyph;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import static com.hytaleinfinite.glyph.Machine.result;

/** Two signed, wearable workshop decorations. The signature belongs to the design. */
final class MakerHeads {
    static final KeyedCodec<String> MAKER=new KeyedCodec<>("GlyphMaker",Codec.STRING);
    private MakerHeads() {}

    static boolean head(String kind) {
        return kind.equals("Lenskeeper_Head") || kind.equals("Archivist_Head");
    }

    static ItemStack signed(ItemStack item) {
        return item.withMetadata(MAKER,switch (item.getItemId()) {
            case "Glyph_Lenskeeper_Head" -> "The Lenskeeper";
            case "Glyph_Archivist_Head" -> "The Archivist";
            default -> throw new IllegalArgumentException("Not a maker head");
        });
    }

    static String[] craft(World world,GlyphNode rover,int limit,String requested) {
        if (!requested.isEmpty() && !requested.equals("Glyph_Lenskeeper_Head")
                && !requested.equals("Glyph_Archivist_Head")) return null;
        var bag=rover.inventory();
        short blank=-1;
        String output=null;
        int bones=0,skulls=0;
        int x0=4,x1=0,y0=4,y1=0;
        for (short i=0;i<16;i++) {
            var stack=bag.getItemStack(i);
            if (ItemStack.isEmpty(stack)) continue;
            x0=Math.min(x0,i%4); x1=Math.max(x1,i%4);
            y0=Math.min(y0,i/4); y1=Math.max(y1,i/4);
            if (x1-x0>2 || y1-y0>2) return null;
            String id=stack.getItemId();
            if (!stack.isStackableWith(new ItemStack(id))) return null;
            switch (id) {
                case "Ingredient_Bone_Fragment" -> bones+=stack.getQuantity();
                case "Deco_Bone_Skulls" -> skulls+=stack.getQuantity();
                case "Glyph_Display","Glyph_Gilded_Terminal" -> {
                    if (blank>=0 || stack.getQuantity()!=1 || stack.getFromMetadataOrNull(Drive.KEY)!=null) return null;
                    blank=i;
                    output=id.equals("Glyph_Display")?"Glyph_Lenskeeper_Head":"Glyph_Archivist_Head";
                }
                default -> { return null; }
            }
        }
        if (blank<0 || !requested.isEmpty() && !requested.equals(output)
                || !(skulls>0 && bones==0 || skulls==0 && bones>=8)) return null;
        if (limit==0) return result(true,0);
        var trial=bag.clone();
        int need=skulls>0?1:8;
        for (short i=0;i<16 && need>0;i++) {
            var part=trial.getItemStack(i);
            if (i==blank || ItemStack.isEmpty(part)) continue;
            int n=Math.min(need,part.getQuantity());
            if (!trial.removeItemStackFromSlot(i,n).succeeded()) return result(false,"Missing materials");
            need-=n;
        }
        var made=signed(new ItemStack(output));
        if (need!=0 || !made.isValid() || !trial.replaceItemStackInSlot(blank,bag.getItemStack(blank),made).succeeded())
            return result(false,"Cannot make head");
        RoverUse.commit(world,rover,trial);
        return result(true,1);
    }
}
