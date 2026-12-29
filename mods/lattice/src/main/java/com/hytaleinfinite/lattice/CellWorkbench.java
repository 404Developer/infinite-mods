package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.fluid.FluidContainers;
import java.util.List;

/** The index is an editable preview. Every change re-reads the actual cartridge and
 * commits before returning a card to the physical tray. No cached UI-owned stock. */
public final class CellWorkbench {
    private CellWorkbench() {}
    private static final short SLOT=0;
    private static Cell replaceable(Device d, ItemStack current) {
        return d.kind.equals("Cell_Workbench") ? Cell.read(current) : null;
    }

    public static int durability(Device bench) {
        var cell=replaceable(bench,bench.bays().getItemStack(SLOT));
        return cell!=null && cell.rules.has("Fuzzy") ? cell.rules.durability : -1;
    }

    public static String durability(Device bench,int percent) {
        var original=bench.bays().getItemStack(SLOT);
        var cell=replaceable(bench,original);
        if (cell==null || !cell.rules.has("Fuzzy")) return "Fit a Fuzzy Card";
        cell.rules.durability=Math.clamp(percent,0,99);
        if (!bench.bays().replaceItemStackInSlot(SLOT,original,cell.save(original)).succeeded()) return "Cell moved";
        bench.changed();
        return CellRules.label(cell.rules.durability);
    }

    private static String battery(Device d,ItemStack item,boolean install) {
        int fitted=Handheld.batteries(item), count=fitted+(install ? 1 : -1);
        var upgrade=new ItemStack("Lattice_Energy_Card");
        var card=d.card().getItemStack(SLOT);
        if (count<0 || count>2) return install ? "Already upgraded" : "No battery upgrade";
        if (install && (ItemStack.isEmpty(card) || !card.equals(upgrade))) return "Insert an Energy Card";
        if (!install && !ItemStack.isEmpty(card)) return "Empty the card tray";
        var next=Handheld.withBatteries(item,count);
        if (next==null) return "Discharge the extra energy first";
        if (!d.bays().replaceItemStackInSlot(SLOT,item,next).succeeded()) return "Terminal moved";
        if (install && !d.card().removeItemStackFromSlot(SLOT,1).succeeded()) {
            d.bays().replaceItemStackInSlot(SLOT,next,item);
            return "Card moved";
        }
        if (!install) d.card().setItemStackForSlot(SLOT,upgrade,false);
        d.changed();
        return install ? "Upgrade installed" : "Card returned to tray";
    }

    static boolean panel(ItemStack radio,ItemStack part) {
        if (ItemStack.isEmpty(part) || !Handheld.wireless(radio)) return false;
        return radio.getItemId().equals("Lattice_Wireless_Terminal")
            ? part.getItemId().equals("Lattice_Crafting_Terminal")
            : part.getItemId().equals("Lattice_Terminal");
    }

    private static String exchange(Device bench,ItemStack original,ItemStack panel) {
        if (original.getQuantity()!=1 || !panel.equals(new ItemStack(panel.getItemId()))) return "Fit one plain terminal";
        if (!Handheld.emptyTray(original)) return "Empty the crafting grid first";
        boolean crafting=panel.getItemId().equals("Lattice_Crafting_Terminal");
        var next=Handheld.rebuild(original,crafting);
        if (next==null) return "Check terminal";
        var returned=new ItemStack(crafting ? "Lattice_Terminal" : "Lattice_Crafting_Terminal");
        if (!bench.bays().replaceItemStackInSlot(SLOT,original,next).succeeded()) return "Terminal moved";
        if (!bench.card().replaceItemStackInSlot(SLOT,panel,returned).succeeded()) {
            bench.bays().replaceItemStackInSlot(SLOT,next,original);
            return "Panel moved";
        }
        bench.changed();
        return "Terminal exchanged";
    }

    private static String upgrade(Device bench,ItemStack original,Cell cell,ItemStack part,int tier) {
        int old=Cell.tier(original);
        if (old<=0 || PoweredTools.magazine(original.getItemId())) return "Fit an item or fluid cell";
        if (tier<=old) return "Use a larger memory component";
        if (part.getQuantity()!=1 || !part.isStackableWith(new ItemStack(part.getItemId()))) return "Fit one plain memory component";
        var upgraded=cell.upgrade(original,tier);
        if (upgraded==null) return "Cell cannot be upgraded";
        if (!bench.bays().replaceItemStackInSlot(SLOT,original,upgraded).succeeded()) return "Cell moved";
        if (!bench.card().replaceItemStackInSlot(SLOT,part,new ItemStack("Lattice_Memory_"+old+"K")).succeeded()) {
            bench.bays().replaceItemStackInSlot(SLOT,upgraded,original);
            return "Memory component moved";
        }
        bench.changed();
        return "Upgraded to "+tier+"K";
    }

    static String casing(Device d) {
        var card=d.card().getItemStack(SLOT);
        return ItemStack.isEmpty(card) ? null : Paint.dye(card.getItemId());
    }

    public static String apply(Device d) {
        var original=d.bays().getItemStack(SLOT);
        if (d.kind.equals("Cell_Workbench") && Settings.card(original)) {
            var dye=d.card().getItemStack(SLOT);
            String colour=casing(d);
            var painted=Settings.recolour(original,colour);
            if (painted==null || !dye.isStackableWith(new ItemStack(dye.getItemId()))) return "Fit paint or Solvent";
            if (painted==original) return "Already this colour";
            if (!d.bays().replaceItemStackInSlot(SLOT,original,painted).succeeded()) return "Card moved";
            if (!d.card().removeItemStackFromSlot(SLOT,1).succeeded()) {
                d.bays().replaceItemStackInSlot(SLOT,painted,original);
                return "Paint moved";
            }
            d.changed();
            return colour.isEmpty() ? "Card cleaned" : "Card painted "+colour.replace('_',' ');
        }
        if (d.kind.equals("Cell_Workbench") && Handheld.wireless(original)) {
            var panel=d.card().getItemStack(SLOT);
            return panel(original,panel) ? exchange(d,original,panel) : battery(d,original,true);
        }
        var cell=replaceable(d,original);
        if (cell==null) return "Fit a cell";
        var card=d.card().getItemStack(SLOT);
        int tier=Cell.memoryTier(card);
        if (tier>0) return upgrade(d,original,cell,card,tier);
        var rules=cell.rules;
        String reply;
        if (!ItemStack.isEmpty(card)) {
            if (card.getQuantity()!=1 || !card.isStackableWith(new ItemStack(card.getItemId()))) return "Use an unmodified card";
            var colour=casing(d);
            if (colour!=null) {
                if (!cell.portable) return "Fit a portable cell";
                var painted=cell.paint(original,colour);
                if (painted==null) return "Check casing colour";
                if (!d.bays().replaceItemStackInSlot(SLOT,original,painted).succeeded()) return "Cell moved";
                if (!d.card().removeItemStackFromSlot(SLOT,1).succeeded()) {
                    d.bays().replaceItemStackInSlot(SLOT,painted,original);
                    return "Paint moved";
                }
                d.changed();
                return colour.isEmpty() ? "Casing cleaned" : "Casing painted "+colour.replace('_',' ');
            }
            String reason=rules.fit(cell,card.getItemId());
            if (!reason.isEmpty()) return reason;
            reply="Upgrade installed";
        } else if (ItemStack.isEmpty(d.filter)) {
            rules.keys.clear();
            cell.partition="";
            reply="Partition removed";
        } else {
            var sample=d.filter;
            if (!Cell.storable(sample) || !sample.isValid()) return "Invalid sample";
            if (!cell.magazine.isEmpty() && !PoweredTools.ammo(cell.magazine,sample)) return "Sample ammunition";
            sample=CellFilter.key(cell,sample,false);
            if (ItemStack.isEmpty(sample)) return cell.liquid ? "Sample a filled container" : "Expected item filters";
            if (rules.index(sample,CellFilter.liquidId(cell,sample))>=0) return "Already listed";
            if (rules.keys.size()>=CellRules.MAX_KEYS) return "Filter full";
            cell.partition="";
            rules.keys.add(sample.withQuantity(1));
            reply=rules.keys.size()+" filters saved";
        }
        var written=cell.save(original);
        if (!d.bays().replaceItemStackInSlot(SLOT,original,written).succeeded()) return "Cell moved";
        if (!ItemStack.isEmpty(card) && !d.card().removeItemStackFromSlot(SLOT,1).succeeded()) {
            d.bays().replaceItemStackInSlot(SLOT,written,original);
            return "Card moved";
        }
        if (ItemStack.isEmpty(card)) partitionEdited(d,cell);
        else d.changed();
        return reply;
    }

    static boolean canRemove(ItemStack original,Cell cell,String id) {
        if (!id.equals("Lattice_Energy_Card")) return true;
        long base=cell.portable ? LatticeSettings.portable() : PoweredTools.baseCapacity(original);
        return ItemEnergy.get(original)<=base*cell.batteries(1);
    }

    public static String remove(Device d,ItemStack icon,boolean upgrade) {
        var original=d.bays().getItemStack(SLOT);
        var cell=replaceable(d,original);
        if (d.kind.equals("Cell_Workbench") && Handheld.wireless(original) && upgrade
                && !ItemStack.isEmpty(icon) && icon.getItemId().equals("Lattice_Energy_Card"))
            return battery(d,original,false);
        if (cell==null || ItemStack.isEmpty(icon)) return "Check cell";
        if (upgrade) {
            if (!ItemStack.isEmpty(d.card().getItemStack(SLOT))) return "Empty the card tray";
            if (!canRemove(original,cell,icon.getItemId())) return "Discharge the extra energy first";
            if (!cell.rules.cards.remove(icon.getItemId())) return "Card moved";
        } else {
            var keys=cell.rules.keys;
            if (!keys.removeIf(k->k.isStackableWith(icon))) return "Filter changed";
        }
        var written=cell.save(original);
        if (!d.bays().replaceItemStackInSlot(SLOT,original,written).succeeded()) return "Cell moved";
        if (upgrade) {
            d.card().setItemStackForSlot(SLOT,new ItemStack(icon.getItemId()),false);
            d.changed();
        } else partitionEdited(d,cell);
        return upgrade ? "Card returned to tray" : "Filter removed";
    }

    // Editing a partition also replaces the stack in its slot. Learn even
    // an empty list here so a deliberate clear cannot reapply the old keys.
    // A manual template stays independent while Keep is off.
    private static void partitionEdited(Device bench,Cell cell) {
        if (bench.eject) {
            bench.observedCartridge=bench.bays().getItemStack(SLOT);
            copyRules(bench,cell);
        }
        bench.changed();
    }

    /** Keep only filter keys and wear settings. An incoming cell with a
     * partition teaches the bench. A blank one receives the saved list. */
    public static String keep(Device bench,boolean enabled) {
        if (!bench.kind.equals("Cell_Workbench")) return "Fit a cell workbench";
        bench.observedCartridge=null;
        bench.eject=enabled;
        bench.changed();
        return enabled ? "Keep filters on" : "Keep filters off";
    }

    static void inserted(Device bench) {
        var current=bench.bays().getItemStack(SLOT);
        if (bench.observedCartridge==current) return;
        bench.observedCartridge=current;
        if (!bench.eject || ItemStack.isEmpty(current)) return;
        var cell=replaceable(bench,current);
        if (cell==null) return;
        if (!cell.rules.keys.isEmpty()) {
            copyRules(bench,cell);
        } else if (cell.partition.isEmpty() && !bench.extra.isEmpty()) {
            bench.status=partition(bench,false);
        }
    }

    private static void copyRules(Device bench,Cell cell) {
        bench.extra.clear();
        for (var key:cell.rules.keys)
            bench.extra.add(CellFilter.template(cell,key));
        bench.durability=cell.rules.durability;
    }

    public static String remember(Device bench) {
        var cell=replaceable(bench,bench.bays().getItemStack(SLOT));
        if (cell==null) return "Fit a cell";
        copyRules(bench,cell);
        bench.changed();
        return bench.extra.size()+" filters copied";
    }

    /** Preflight the whole replacement so a bad fluid key or smaller destination
     * cannot clear a valid partition. Never copy upgrades or physical quantities. */
    public static String partition(Device bench,boolean fromContents) {
        var original=bench.bays().getItemStack(SLOT);
        var cell=replaceable(bench,original);
        if (cell==null) return "Fit a cell";
        if (fromContents ? cell.types()==0 : bench.extra.isEmpty()) return fromContents ? "No stored contents" : "Save filters first";
        var error=writeRules(bench,original,cell,fromContents ? null : bench.extra,bench.durability);
        if (error!=null) return error;
        bench.changed();
        return cell.rules.keys.size()+" filters saved";
    }

    // Validate the whole paste before replacing either the cell or the bench's
    // draft. Keep mode must not learn the old partition again during configure.
    static String paste(Device bench,List<ItemStack> keys,int durability) {
        var original=bench.bays().getItemStack(SLOT);
        var cell=replaceable(bench,original);
        if (cell==null) return !ItemStack.isEmpty(original) && Cell.hasData(original) ? "Check cell" : null;
        var error=writeRules(bench,original,cell,keys,durability);
        if (error==null) bench.observedCartridge=bench.bays().getItemStack(SLOT);
        return error;
    }

    private static String writeRules(Device bench,ItemStack original,Cell cell,List<ItemStack> keys,int durability) {
        boolean fromContents=keys==null;
        var next=new CellRules();
        next.cards.addAll(cell.rules.cards);
        next.durability=fromContents ? cell.rules.durability : durability;
        int count=fromContents ? cell.types() : keys.size();
        for (int i=0;i<count;i++) {
            var key=!fromContents ? keys.get(i) : cell.liquid
                ? FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),cell.fluid(i)) : cell.item(i);
            if (!Cell.storable(key) || !key.isValid()) return "Unsupported sample";
            if (fromContents && cell.liquid) key=ExternalStorage.sample(key,true);
            key=CellFilter.key(cell,key,true);
            if (ItemStack.isEmpty(key)) return cell.liquid ? "Expected fluid filters" : "Expected item filters";
            if (!cell.magazine.isEmpty() && !PoweredTools.ammo(cell.magazine,key)) return "Sample ammunition";
            if (next.index(key,CellFilter.liquidId(cell,key))<0) next.keys.add(key.withQuantity(1));
        }
        if (!next.valid(cell)) return "Too many filters";
        cell.rules=next;
        cell.partition="";
        if (!bench.bays().replaceItemStackInSlot(SLOT,original,cell.save(original)).succeeded()) return "Cell moved";
        return null;
    }

    static List<CellRules> filters(Device device,Handheld.Handle handle) {
        var cells=handle==null ? device.viewCells() : null;
        if (cells==null) return List.of();
        var filters=new java.util.ArrayList<CellRules>();
        for (var view:com.hytaleinfinite.api.item.Containers.stacks(cells)) {
            var cell=Cell.read(view);
            if (cell!=null && cell.view && !cell.rules.keys.isEmpty()) filters.add(cell.rules);
        }
        return filters;
    }

    static boolean visible(List<CellRules> filters,ItemStack sample,String fluid) {
        // Inverted View Cells exclude matches across all bays. Ordinary
        // cells contribute to one allow list, regardless of slot order.
        boolean restricted=false,listed=false;
        for (var filter:filters) {
            if (filter.has("Inverter")) {
                if (filter.index(sample,fluid)>=0) return false;
            } else {
                restricted=true;
                if (!listed && filter.index(sample,fluid)>=0) listed=true;
            }
        }
        return !restricted || listed;
    }
}
