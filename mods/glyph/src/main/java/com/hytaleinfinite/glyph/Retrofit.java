package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import static com.hytaleinfinite.glyph.Machine.result;

/** A Cargo recipe acts on a single machine, in its existing slot. Build the
 * complete replacement off the live tray before spending any materials. */
public final class Retrofit {
    private Retrofit() {}
    private static final String GOLD="Ingredient_Bar_Gold",IRON="Ingredient_Bar_Iron";
    private static final String CHEST="Furniture_Crude_Chest_Small";
    private static final Set<String> MACHINES=Set.of("Glyph_Terminal","Glyph_Gilded_Terminal",
        "Glyph_Pocket_Terminal","Glyph_Gilded_Pocket_Terminal","Glyph_Rover","Glyph_Quarry_Rover",
        "Glyph_Orchard_Rover","Glyph_Gilded_Rover");
    private record Job(String output,@Nullable String material,int bars,@Nullable String extra) {}
    private static final Map<String,Job> HARDWARE=Map.of(
        "Glyph_Link_Plate",new Job("Glyph_Link_Port",null,0,null),
        "Glyph_Link_Port",new Job("Glyph_Link_Plate",null,0,null),
        "Glyph_Rune_Relay",new Job("Glyph_Runic_Terminal",GOLD,7,"Ingredient_Crystal_Cyan"));

    private static Job chassis(String id,boolean chest) {
        if (chest) return switch (id) {
            case "Glyph_Terminal" -> new Job("Glyph_Rover",IRON,7,CHEST);
            case "Glyph_Gilded_Terminal" -> new Job("Glyph_Gilded_Rover",GOLD,7,CHEST);
            default -> null;
        };
        return switch (id) {
            case "Glyph_Terminal" -> new Job("Glyph_Gilded_Terminal",GOLD,7,null);
            case "Glyph_Pocket_Terminal" -> new Job("Glyph_Gilded_Pocket_Terminal",GOLD,7,null);
            case "Glyph_Rover","Glyph_Quarry_Rover","Glyph_Orchard_Rover" -> new Job("Glyph_Gilded_Rover",GOLD,14,null);
            default -> null;
        };
    }

    private static boolean pay(SimpleItemContainer tray,short machine,Job job) {
        int bars=job.bars, extra=job.extra==null?0:1;
        for (short i=0;i<16;i++) {
            var stack=tray.getItemStack(i);
            if (i==machine || ItemStack.isEmpty(stack)) continue;
            String id=stack.getItemId();
            if (Containers.holdsItems(stack) || !stack.isStackableWith(new ItemStack(id))) return false;
            int take;
            if (id.equals(job.material)) {
                take=Math.min(bars,stack.getQuantity());
                bars-=take;
            } else if (id.equals(job.extra)) {
                take=extra;
                extra=0;
            } else return false;
            if (take>0 && !tray.removeItemStackFromSlot(i,take).succeeded()) return false;
        }
        return bars==0 && extra==0;
    }

    private static boolean fit(SimpleItemContainer tray,short machine,String id,Drive drive) {
        boolean pocket=id.endsWith("Pocket_Terminal");
        if (!pocket && !id.endsWith("Rover")) return false;
        boolean changed=false;
        for (short i=0;i<16;i++) {
            var stack=tray.getItemStack(i);
            if (i==machine || ItemStack.isEmpty(stack)) continue;
            if (!Equipment.accepts(stack,pocket)) return false;
            var unit=stack.withQuantity(1);
            // The Rover faces the crafter. The slot on our left is the driver's right.
            if (pocket && i==machine-4 && ItemStack.isEmpty(drive.back)) drive.back=unit;
            else if (pocket || i/4!=machine/4) return false;
            else if (i==machine-1 && ItemStack.isEmpty(drive.right)) drive.right=unit;
            else if (i==machine+1 && ItemStack.isEmpty(drive.left)) drive.left=unit;
            else return false;
            if (!tray.removeItemStackFromSlot(i,1).succeeded()) return false;
            changed=true;
        }
        return changed;
    }

    /** Fresh part IDs available to recipe viewers, including add-on registrations. */
    public static List<String> upgrades(boolean pocket) {
        return Item.getAssetMap().getAssetMap().keySet().stream()
            .filter(id->id!=null && !id.isBlank() && !id.startsWith("*"))
            .filter(id->pocket?Equipment.portable(id):Equipment.form(id)!=0)
            .filter(id->Equipment.accepts(new ItemStack(id),pocket)).sorted().toList();
    }

    /** The machine remains at slot (zero-based). The returned tray is a private copy with materials spent. */
    public record Preview(short slot,SimpleItemContainer tray) {
        public ItemStack machine() { return tray.getItemStack(slot); }
    }

    /** Inspect a 4 by 4 Cargo recipe without touching the inputs or a running device. */
    @Nullable public static Preview preview(SimpleItemContainer bag) {
        return preview(bag,"");
    }

    private static Preview preview(SimpleItemContainer bag,String product) {
        if (bag.getCapacity()!=16) return null;
        short slot=-1;
        boolean hasChest=false,hasBars=false;
        for (short i=0;i<16;i++) {
            var stack=bag.getItemStack(i);
            if (ItemStack.isEmpty(stack)) continue;
            String id=stack.getItemId();
            if (MACHINES.contains(id) || HARDWARE.containsKey(id)) {
                if (slot>=0 || stack.getQuantity()!=1) return null;
                slot=i;
            }
            hasChest|=id.equals(CHEST);
            hasBars|=id.equals(GOLD) || id.equals(IRON);
        }
        if (slot<0) return null;
        var source=bag.getItemStack(slot);
        String id=source.getItemId();
        var hardware=HARDWARE.get(id);
        var job=hardware!=null?hardware:(hasBars || hasChest?chassis(id,hasChest):null);
        String output=job==null?id:job.output;
        if (!product.isEmpty() && !product.equals("refit") && !product.equals(output)) return null;
        // Only fresh hardware converts. Never copy server authority or invent a
        // drive for a network fitting. A Runic Terminal gets its ID on first use.
        if (hardware!=null) {
            if (!source.isStackableWith(new ItemStack(id)) || Containers.holdsItems(source)) return null;
            var trial=bag.clone();
            var part=new ItemStack(output);
            return part.isValid() && pay(trial,slot,job) && trial.replaceItemStackInSlot(slot,source,part).succeeded()
                ?new Preview(slot,trial):null;
        }
        var saved=source.getFromMetadataOrNull(Drive.KEY);
        var drive=saved==null?new Drive():saved.copy();
        Equipment.configure(drive,id.substring("Glyph_".length()));
        var trial=bag.clone();
        boolean ready=job!=null?pay(trial,slot,job):
            ((id.endsWith("Rover") || Handheld.pocket(id)) && RoverCoat.decorate(trial,slot,drive,id.endsWith("Rover")))
            || fit(trial,slot,id,drive);
        if (!ready) return null;
        var replaced=id.equals(output)?source:new ItemStack(output);
        if (!id.equals(output) && id.endsWith("Pocket_Terminal")) {
            var wake=source.getFromMetadataOrNull(Handheld.WAKE);
            if (wake!=null) replaced=replaced.withMetadata(Handheld.WAKE,wake);
        }
        replaced=drive.attach(replaced);
        return replaced.isValid() && trial.replaceItemStackInSlot(slot,source,replaced).succeeded()?new Preview(slot,trial):null;
    }

    static String[] craft(World world,GlyphNode owner,int limit,String product) {
        var plan=preview(owner.inventory(),product);
        if (plan==null) return null;
        if (limit==0) return result(true,0);
        var source=owner.inventory().getItemStack(plan.slot);
        var replaced=plan.machine();
        RoverUse.commit(world,owner,plan.tray);
        if (source.getItemId().endsWith("Pocket_Terminal") && source.getItemId().equals(replaced.getItemId()))
            Handheld.refitted(world,owner,plan.slot,source,replaced,replaced.getFromMetadataOrNull(Drive.KEY));
        return result(true,1);
    }
}
