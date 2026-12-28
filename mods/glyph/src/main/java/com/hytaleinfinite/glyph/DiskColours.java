package com.hytaleinfinite.glyph;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.ui.BlockScreen.View;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import java.util.HashMap;
import java.util.Map;
import static com.hytaleinfinite.glyph.Machine.result;

/** Only the case changes. The original blue Disk keeps its ID, volume and open handles. */
final class DiskColours {
    private static final int BLUE=12;
    static final KeyedCodec<Integer> MIXED=new KeyedCodec<>("GlyphMix",Codec.INTEGER);
    private static final Map<String,Integer> CASES=new HashMap<>();
    static {
        for (int ink=1;ink<=16;ink++) CASES.put(id(ink),ink);
    }

    static String id(int ink) {
        return ink==BLUE?"Glyph_Disk":"Glyph_"+RoverCoat.name(ink).replace(' ','_')+"_Disk";
    }
    static int index(String id) { return CASES.getOrDefault(id,0); }
    static boolean writable(String id) { return CASES.containsKey(id); }

    private static int tint(ItemStack pigment) {
        if (ItemStack.isEmpty(pigment)) return 0;
        if (pigment.getItemId().equals("Lattice_Solvent")) return BLUE;
        return RoverCoat.pigment(pigment.getItemId());
    }

    static int rgb(ItemStack source) {
        var mix=source.getFromMetadataOrNull(MIXED);
        return mix!=null && mix>=0 && mix<=0xffffff?mix:PigmentMix.colour(index(source.getItemId()));
    }

    @SuppressWarnings("deprecation")
    private static ItemStack painted(ItemStack source,int ink,int rgb) {
        var saved=source.getMetadata();
        var data=saved==null?new BsonDocument():saved.clone();
        if (rgb==PigmentMix.colour(ink)) data.remove("GlyphMix");
        else data.put("GlyphMix",new BsonInt32(rgb));
        return new ItemStack(id(ink),1,data.isEmpty()?null:data);
    }

    private static ItemContainer hotbar(PlayerRef player) {
        var ref=player.getReference();
        if (ref==null || !ref.isValid()) return null;
        var bar=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        return bar==null?null:bar.getInventory();
    }

    private ItemStack disk,pigment;
    private String description="";
    private int swatch=-1;

    void show(PlayerRef player,GlyphNode dock,View view) {
        var tray=dock.inventory().getItemStack((short)0);
        int colour=Devices.medium(tray)?index(tray.getItemId()):0;
        if (disk!=tray) {
            disk=tray;
            description="";
            swatch=colour==0?-1:rgb(tray);
            if (colour>0) {
                var drive=tray.getFromMetadataOrNull(Drive.KEY);
                description=(swatch==PigmentMix.colour(colour)?RoverCoat.name(colour):PigmentMix.hex(swatch))+" Disk"+(drive==null || drive.serial<0?"":"  #"+drive.serial);
            }
        }
        var bar=hotbar(player);
        pigment=bar==null?null:bar.getItemStack((short)0);
        int ink=tint(pigment);
        PigmentMix.swatch(view,swatch);
        boolean same=swatch==PigmentMix.colour(ink);
        view.text("#DiskName",description);
        view.text("#DiskInk",colour==0?"":ink==0?"Put a pigment in hotbar slot 1":
            same?"Already this colour":"Use 1 from slot 1 for "+RoverCoat.name(ink));
        view.visible("#DyeDisk",colour!=0 && ink!=0 && !same);
    }

    void dye(World world,PlayerRef player,GlyphNode dock) {
        var bar=hotbar(player);
        var bay=dock.inventory();
        int ink=tint(pigment);
        // Verify both items against the last rendered offer before spending anything.
        if (ink==0 || bar==null || bar.getItemStack((short)0)!=pigment || bay.getItemStack((short)0)!=disk ||
                !Devices.medium(disk) || !writable(disk.getItemId()) || rgb(disk)==PigmentMix.colour(ink)) return;
        var next=painted(disk,ink,PigmentMix.colour(ink));
        if (!next.isValid() || !bar.removeItemStackFromSlot((short)0,1).succeeded()) return;
        if (!bay.replaceItemStackInSlot((short)0,disk,next).succeeded()) {
            bar.setItemStackForSlot((short)0,pigment,false);
            return;
        }
        dock.changed(world);
    }

    static String[] craft(World world,GlyphNode owner,int limit,String product) {
        if (!product.isEmpty() && !writable(product)) return null;
        var bag=owner.inventory();
        short source=-1;
        var mix=new PigmentMix();
        boolean sheet=false,copper=false;
        int batch=limit;
        for (short i=0;i<bag.getCapacity();i++) {
            var stack=bag.getItemStack(i);
            if (ItemStack.isEmpty(stack)) continue;
            String id=stack.getItemId();
            if (source<0 && stack.getQuantity()==1 && writable(id)) source=i;
            else if (!sheet && id.equals("Glyph_Paper")) sheet=true;
            else if (!copper && id.equals("Ingredient_Bar_Copper")) copper=true;
            else if (!mix.add(id)) return null;
            batch=Math.min(batch,stack.getQuantity());
        }
        if (source<0 ? !sheet || !copper || mix.rinse() : sheet || copper || !mix.valid()) return null;
        int colour=mix.rgb();
        if (colour<0) colour=PigmentMix.colour(BLUE);
        int ink=PigmentMix.nearest(colour);
        if (!product.isEmpty() && !product.equals(id(ink))) return null;
        var disk=source<0?new ItemStack("Glyph_Disk"):bag.getItemStack(source);
        if (source>=0 && rgb(disk)==colour) return result(false,"Already this colour");
        if (limit==0) return result(true,0);
        var target=painted(disk,ink,colour);
        if (!target.isValid()) return result(false,"Invalid disk");
        // Blank Disks each need a free slot. Plan the whole batch, including slots freed by payment.
        for (int count=Math.min(batch,bag.getCapacity());count>0;count--) {
            var trial=bag.clone();
            if (!PigmentMix.pay(trial,source,count)) return result(false,"Check disk and pigment");
            if (source>=0) {
                if (!trial.replaceItemStackInSlot(source,disk,target).succeeded()) return result(false,"Disk moved");
            } else {
                var port=ContainerPort.of(trial);
                int made=0;
                while (made<count && port.insert(target,false)==1) made++;
                if (made!=count) continue;
            }
            RoverUse.commit(world,owner,trial);
            return result(true,count);
        }
        return result(false,"No room for result");
    }
}
