package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import java.util.*;
import static com.hytaleinfinite.glyph.Machine.*;

/** The fitted stack travels inside the machine's persistent drive, including its wear and metadata. */
final class Equipment {
    private Equipment() {}
    private static final Set<String> PORTABLE=Set.of("Glyph_Radio","Glyph_Rift_Radio","Glyph_Chime");
    static boolean portable(String id) { return PORTABLE.contains(id); }

    static void configure(GlyphNode node) {
        configure(node.drive,node.kind);
    }

    static void configure(Drive drive,String kind) {
        if (drive.configured) return;
        drive.configured=true;
        drive.right=switch (kind) {
            case "Quarry_Rover" -> new ItemStack("Tool_Pickaxe_Iron");
            case "Orchard_Rover" -> new ItemStack("Tool_Hoe_Iron");
            case "Gilded_Rover" -> new ItemStack("Weapon_Sword_Iron");
            default -> null;
        };
    }

    private static String id(ItemStack item) { return ItemStack.isEmpty(item)?"":item.getItemId(); }

    // The right mount selects one 256-frame row in Modules.blockyanim.
    static int form(ItemStack item) {
        return form(id(item));
    }

    static int form(String name) {
        return switch (name) {
            case "Glyph_Radio" -> 6;
            case "Glyph_Rift_Radio" -> 7;
            case "Glyph_Chime" -> 8;
            case "Bench_WorkBench" -> 9;
            case FieldCase.ID -> 10;
            default -> Peripherals.rover(name)!=null?6:RoverTools.form(name);
        };
    }

    static boolean accepts(ItemStack item,boolean handheld) {
        if (ItemStack.isEmpty(item) || !item.isValid() || item.isBroken()) return false;
        if (Containers.holdsItems(item)) return !handheld && id(item).equals(FieldCase.ID) && FieldCase.mountable(item);
        String name=id(item);
        return portable(name) || !handheld && (name.equals("Bench_WorkBench") || Peripherals.rover(name)!=null || RoverTools.accepts(item));
    }

    static ItemStack fitted(GlyphNode node,String side) {
        if (node.drive==null) return null;
        if (node.pocket()) return side.equals("back")?node.drive.back:null;
        if (!node.rover()) return null;
        return switch (side) {
            case "left" -> node.drive.left;
            case "right" -> node.drive.right;
            default -> null;
        };
    }

    static Devices.Port port(GlyphNode node,String side) {
        String name=id(fitted(node,side));
        var provider=node.rover()?Peripherals.rover(name):null;
        if (provider!=null) {
            var device=provider.connect(node,side,fitted(node,side));
            return device==null?null:new Devices.Port(node.pos,device.type(),node,null,null,null,name,device);
        }
        if (name.equals(FieldCase.ID) && node.rover() && GenericMethods.INVENTORY)
            return new Devices.Port(node.pos,FieldCase.TYPES,node,new FieldCase(node,side),null,null,name);
        if (node.pocket() && side.equals("back") && name.isEmpty() && node.gilded()) name="Glyph_Radio";
        String type=switch (name) {
            case "Glyph_Radio","Glyph_Rift_Radio" -> "modem";
            case "Glyph_Chime" -> "speaker";
            case "Bench_WorkBench" -> "workbench";
            default -> "";
        };
        return type.isEmpty()?null:new Devices.Port(node.pos,type,node,null,null,null,name);
    }

    private static List<Integer> tools(GlyphNode d,String side) {
        return switch (side) {
            case "left","right" -> List.of(form(fitted(d,side)));
            case "" -> List.of(form(d.drive.left),form(d.drive.right));
            default -> throw new IllegalArgumentException("Expected left or right");
        };
    }

    static boolean canAttack(GlyphNode node,String side) {
        return tools(node,side).stream().anyMatch(s->s>=1 && s<=5);
    }

    static boolean canHarvest(GlyphNode node,String side) {
        return tools(node,side).contains(2);
    }

    static boolean canHarvest(GlyphNode node,String side,String crop) {
        return canHarvest(node,side) || pumpkin(crop) && tools(node,side).contains(5);
    }

    private static boolean pumpkin(String id) {
        return id.equals("Plant_Crop_Pumpkin_Block") || id.equals("Plant_Crop_Pumpkin_Block_Eternal");
    }

    static boolean stem(String id) {
        return id.equals("Plant_Sapling_Bamboo") || id.startsWith("Plant_Cactus_");
    }

    private static boolean light(String id) {
        return id.startsWith("Plant_Leaves_") || id.startsWith("Plant_Grass_") || id.startsWith("Plant_Flower_")
            || id.equals("Wood_Bamboo_Trunk") || id.equals("Wood_Bamboo_Trunk_Full") || id.equals("Plant_Sapling_Bamboo");
    }

    static boolean web(String id) {
        return id.equals("Deco_SpiderWeb") || id.startsWith("Deco_SpiderWeb_");
    }

    static boolean specialCut(String id) {
        return light(id) || stem(id) || web(id) || id.startsWith("Deco_Halloween_Pumpkin_");
    }

    private static boolean material(int tool,String id) {
        return switch (tool) {
            case 2 -> id.startsWith("Plant_Cactus_") || id.startsWith("Deco_Halloween_Pumpkin_");
            case 3 -> web(id) || id.startsWith("Cloth_Block_Wool_");
            case 4 -> id.startsWith("Wood_") || id.startsWith("Plant_") || id.startsWith("Deco_Halloween_Pumpkin_");
            case 5 -> id.startsWith("Soil_") || id.startsWith("Sand_") || id.startsWith("Snow_")
                || id.startsWith("Deco_Halloween_Pumpkin_");
            default -> false;
        };
    }

    static boolean canMine(GlyphNode d,String side,String id,BlockType block) {
        if (side.isEmpty()) return canMine(d,"left",id,block) || canMine(d,"right",id,block);
        if (!side.equals("left") && !side.equals("right")) throw new IllegalArgumentException("Expected left or right");
        var stack=fitted(d,side);
        int tool=form(stack);
        if (tool<1 || tool>5) return false;
        if (light(id)) return true;
        String tag=RoverTools.miningTag(stack);
        if (!tag.isEmpty()) return Inspection.blockTags(block).contains(tag);
        return tool==1 || tool==4 || tool==3 && d.gilded() || material(tool,id);
    }

    /** Material hints only. A claim, growth stage, a moving load or a large shape can still prevent cutting. */
    static void toolTags(Set<String> tags,String id,boolean growing) {
        if (light(id)) {
            tags.add("RoverTool=Any");
        } else if (growing && !stem(id)) {
            if (id.startsWith("Plant_Crop_")) tags.add("RoverTool=Hoe");
            if (pumpkin(id)) tags.add("RoverTool=Shovel");
        } else {
            if (material(2,id)) tags.add("RoverTool=Hoe");
            if (material(3,id)) tags.add("RoverTool=Sword");
            if (material(4,id) && !growing) tags.add("RoverTool=Axe");
            if (material(5,id)) tags.add("RoverTool=Shovel");
        }
    }

    static void stroke(World world,Machine machine,boolean left) {
        var d=machine.node;
        if (d.machine!=machine || GlyphNode.at(world,d.pos)!=d) return;
        var tool=left?d.drive.left:d.drive.right;
        var next=RoverTools.used(tool);
        if (left) d.drive.left=next;
        else d.drive.right=next;
        if (next==null) machine.refit(world,left?"left":"right");
        d.animate(world,left?1:2);
        d.changed(world);
    }

    static String[] rover(World w,Machine m,String action) {
        var d=m.node;
        String side=action.endsWith("Left")?"left":"right";
        var old=fitted(d,side);
        if (action.startsWith("get")) return Inventory.detail(old);
        var tray=d.inventory();
        short index=(short)d.selected;
        boolean remove=action.startsWith("unequip");
        if (remove && ItemStack.isEmpty(old)) return result(false,"No upgrade equipped");
        if (remove) {
            index=returnSlot(tray,index,old);
            return exchange(w,m,side,tray,index,null,old);
        }
        var stack=tray.getItemStack(index);
        if (!ItemStack.isEmpty(stack) && !accepts(stack,false)) return result(false,"Not a valid upgrade");
        return exchange(w,m,side,tray,index,stack,old);
    }

    static String[] pocket(World w,Machine m,String[] q) {
        var d=m.node;
        var handle=d.holder;
        if (d.mount!=null && d.mount.present(w,d)) {
            if (q[1].equals("getEquippedBack")) return Inventory.detail(d.drive.back);
            return result(false,"Take the Pocket off the stand to change upgrades");
        }
        if (!d.pocket() || handle==null || !handle.valid()) throw new IllegalArgumentException("Pocket terminal required");
        var old=d.drive.back;
        if (q[1].equals("getEquippedBack")) return Inventory.detail(old);
        boolean remove=q[1].equals("unequipBack");
        if (!remove && !q[1].equals("equipBack")) throw new IllegalArgumentException("Unknown pocket operation");
        if (remove && ItemStack.isEmpty(old)) return result(false,"No upgrade equipped");
        var ref=handle.player.getReference();
        var storage=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType());
        var bags=new ArrayList<ItemContainer>();
        var hotbar=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        if (hotbar!=null) bags.add(hotbar.getInventory());
        if (storage!=null) bags.add(storage.getInventory());
        for (var bag:bags) for (int n=0;n<bag.getCapacity();n++) {
            short slot=(short)((n+(bag==handle.bar?handle.slot:0))%bag.getCapacity());
            if (bag==handle.bar && slot==handle.slot) continue;
            var next=bag.getItemStack(slot);
            if (remove) {
                if (fits(bag,slot,old)) return exchange(w,m,"back",bag,slot,null,old);
                continue;
            }
            if (!accepts(next,true) || Objects.equals(id(old),id(next))) continue;
            if (!remove && !arg(q,2).isEmpty() && !arg(q,2).equals(id(next))) continue;
            return exchange(w,m,"back",bag,slot,next,old);
        }
        if (remove) return exchange(w,m,"back",null,(short)-1,null,old);
        return result(false,"No suitable upgrade in inventory");
    }

    // Hytale's all-or-nothing probe excludes partially filled slots.
    // An installed module always consists of one item.
    private static boolean fits(ItemContainer bag,short i,ItemStack item) {
        var here=bag.getItemStack(i);
        return item.getQuantity()==1 && (ItemStack.isEmpty(here) ||
            here.isStackableWith(item) && here.getQuantity()<item.getItem().getMaxStack()) &&
            bag.canAddItemStackToSlot(i,item,false,true);
    }

    private static short returnSlot(ItemContainer bag,short first,ItemStack item) {
        for (int n=0;n<bag.getCapacity();n++) {
            short i=(short)((first+n)%bag.getCapacity());
            if (fits(bag,i,item)) return i;
        }
        return -1;
    }

    // Drop the returned module only after a successful exchange.
    private static String[] exchange(World w,Machine m,String side,ItemContainer bag,short slot,ItemStack next,ItemStack old) {
        boolean empty=ItemStack.isEmpty(next);
        ItemStack fitted=empty?null:next.withQuantity(1);
        if (empty && ItemStack.isEmpty(old)) return result(true);
        boolean spill=slot<0;
        if (!empty && next.getQuantity()>1) {
            short room=-1;
            if (!ItemStack.isEmpty(old)) {
                if (fitted.equals(old)) return result(true);
                room=returnSlot(bag,slot,old);
                spill=room<0;
            }
            if (!bag.removeItemStackFromSlot(slot,1).succeeded()) return result(false,"Item moved");
            if (room>=0 && !bag.addItemStackToSlot(room,old,false,true).succeeded()) {
                bag.addItemStackToSlot(slot,fitted,false,true);
                return result(false,"No space for upgrade");
            }
        } else if (!spill) {
            boolean changed=empty ? bag.addItemStackToSlot(slot,old,false,true).succeeded():
                ItemStack.isEmpty(old) ? bag.removeItemStackFromSlot(slot,1).succeeded():
                bag.replaceItemStackInSlot(slot,next,old).succeeded();
            if (!changed) return result(false,"Item moved");
        }
        var drive=m.node.drive;
        switch (side) {
            case "left" -> drive.left=fitted;
            case "right" -> drive.right=fitted;
            case "back" -> drive.back=fitted;
        }
        m.node.changed(w);
        m.refit(w,side);
        if (spill && !ItemStack.isEmpty(old)) {
            long p=m.node.pos;
            com.hytaleinfinite.api.item.DroppedItems.drop(w,com.hytaleinfinite.api.world.BlockPos.x(p)+.5,
                com.hytaleinfinite.api.world.BlockPos.y(p)+1.1,com.hytaleinfinite.api.world.BlockPos.z(p)+.5,old);
        }
        return result(true);
    }
}
