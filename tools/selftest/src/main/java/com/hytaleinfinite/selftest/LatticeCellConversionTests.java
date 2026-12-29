package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Every ordered pair of cell tiers. Keep the stakes in actual inventories
 * through mounting, the memory exchange and an attempted downgrade. */
record LatticeCellConversionTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final int[] TIERS={1,4,16,64,256};
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron").withMetadata("Serial",Codec.STRING,"Foundry");
    private static final String NOTE="TestIdentity";
    private static ItemStack item(String key) { return new ItemStack("Lattice_"+key); }
    private Device drive() { return Device.at(world,x,y,z); }
    private Device bench() { return Device.at(world,x+2,y,z); }
    private static void set(ItemContainer inv,ItemStack stack) { inv.setItemStackForSlot(SLOT,stack,false); }
    private static ItemStack get(ItemContainer inv) { return inv.getItemStack(SLOT); }
    private static boolean transfer(Device from,Device to) {
        boolean moved=Containers.move(from.bays(),SLOT,to.bays(),SLOT,1)==1;
        from.changed();
        to.changed();
        return moved;
    }

    void visit(PretendPlayer player,Runnable done) {
        test.place(x,y,z,"Lattice_Drive",UP);
        test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x+2,y,z,"Lattice_Cell_Workbench",UP);
        test.later(24,()->{
            var actor=player.ref().getReference();
            var store=actor.getStore();
            var hot=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
            var bag=InventoryComponent.getCombined(store,actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
            var saved=new SimpleItemContainer(bag.getCapacity());
            Containers.copy(bag,saved);
            try {
                for (boolean portable:List.of(false,true)) for (boolean fluid:List.of(false,true)) {
                    String prefix=(portable ? "Portable_" : "")+(fluid ? "Fluid" : "Item")+"_Cell_";
                    for (int rank:TIERS) {
                        String old=prefix+rank+"K";
                        for (int larger:TIERS) if (larger>rank) {
                            String next=prefix+larger+"K";
                            test.expect(exchange(old,next,rank,larger,portable,fluid),
                                "Lattice cell exchange • "+old+" -> "+next+" with contents, partition and memory return");
                        }
                        bag.clear();
                        test.expect(disassemble(player,hot,bag,old,rank,portable,fluid,false),
                            "Lattice cell exchange • recover "+old+" and every fitted component exactly once");
                        if (portable) {
                            bag.clear();
                            test.expect(disassemble(player,hot,bag,old,rank,true,fluid,true),
                                "Lattice cell exchange • recover Cell Chest for "+old);
                        }
                    }
                }
            } finally {
                bag.clear();
                Containers.copy(saved,bag);
                reset();
            }
            done.run();
        });
    }

    private void reset() {
        drive().bays().clear();
        bench().bays().clear();
        bench().card().clear();
        drive().changed();
        bench().changed();
    }

    private boolean fit(String key) {
        set(bench().card(),item(key));
        return CellWorkbench.apply(bench()).equals("Upgrade installed") && bench().card().isEmpty();
    }

    private boolean exchange(String old,String next,int rank,int larger,boolean portable,boolean fluid) {
        reset();
        set(drive().bays(),item(old).withMetadata(NOTE,Codec.STRING,old));
        drive().changed();
        try (var tx=drive().beginCellTransaction()) {
            if (fluid ? tx.fill("Water",4987)!=4987 : tx.insert(IRON,23)!=23) return false;
            if (!tx.commit()) return false;
        }
        var b=bench();
        if (!transfer(drive(),b) || !CellWorkbench.partition(b,true).equals("1 filters saved")
                || !fit("Equal_Distribution_Card")) return false;
        String id="Lattice_"+next;
        if (portable) {
            if (!fit("Energy_Card")) return false;
            set(b.bays(),ItemEnergy.with(get(b.bays()),30789,40000));
            set(b.card(),item("Paintball_Orange"));
            if (!CellWorkbench.apply(b).equals("Casing painted Orange")) return false;
            id="*"+id+"_State_Orange";
        }
        var previous=item("Memory_"+rank+"K");
        set(b.card(),item("Memory_"+larger+"K"));
        if (!CellWorkbench.apply(b).equals("Upgraded to "+larger+"K")) return false;
        var upgraded=get(b.bays());
        if (!id.equals(upgraded.getItemId()) || !old.equals(upgraded.getFromMetadataOrNull(NOTE,Codec.STRING))
                || portable && ItemEnergy.get(upgraded)!=30789 || !previous.equals(get(b.card()))
                || !CellWorkbench.remember(b).equals("1 filters copied")) return false;
        if (!CellWorkbench.apply(b).startsWith("Use a larger") || !upgraded.equals(get(b.bays()))
                || !previous.equals(get(b.card()))) return false;
        b.card().clear();
        var card=item("Equal_Distribution_Card");
        CellWorkbench.remove(b,card,true);
        if (!card.equals(get(b.card())) || !transfer(b,drive())) return false;
        try (var tx=drive().beginCellTransaction()) {
            if (fluid) {
                if (tx.volume("Water")!=4987 || tx.fill("Lava",100)!=0 || tx.drain("Water",6000)!=4987) return false;
            } else if (tx.count(IRON)!=23 || tx.insert(new ItemStack("Ingredient_Bar_Copper"),1)!=0
                    || tx.extract(IRON,24)!=23) return false;
            return tx.commit();
        }
    }

    private boolean disassemble(PretendPlayer player,InventoryComponent.Hotbar hot,ItemContainer bag,
                                String key,int tier,boolean portable,boolean fluid,boolean chest) {
        reset();
        if (chest) {
            var recipe=CraftingRecipe.getAssetMap().getAsset("Lattice_Workshop_"+key);
            if (recipe==null) return false;
            set(bench().bays(),MachineRecipes.product(recipe.getPrimaryOutput()));
            set(bench().card(),item("Paintball_Orange"));
            if (!CellWorkbench.apply(bench()).equals("Casing painted Orange")) return false;
            if (tier<256) {
                tier*=4;
                set(bench().card(),item("Memory_"+tier+"K"));
                if (!CellWorkbench.apply(bench()).equals("Upgraded to "+tier+"K")
                    || !item("Memory_"+tier/4+"K").equals(get(bench().card()))) return false;
                bench().card().clear();
            }
        } else set(bench().bays(),item(key));
        if (!fit("Void_Card") || portable && !fit("Energy_Card")) return false;
        var cell=get(bench().bays());
        if (chest) {
            ItemMetadataValidation.requireValid(cell.getMetadata());
            cell=ItemStack.CODEC.decode(ItemStack.CODEC.encode(cell));
        }
        if (portable) cell=ItemEnergy.with(cell,29255,40000);
        bench().bays().clear();
        var bar=hot.getInventory();
        short selected=hot.getActiveSlot();
        bar.setItemStackForSlot(selected,cell,false);
        if (!Handheld.disassemble(player.ref(),bar,selected).equals("Cell disassembled")
                || !bar.getItemStack(selected).equals(item("Memory_"+tier+"K"))) return false;
        var all=Containers.stacks(bag);
        if (all.stream().mapToInt(ItemStack::getQuantity).sum()!=(portable ? 6 : 3)
                || !all.contains(item("Void_Card")) || !all.contains(item((fluid ? "Fluid" : "Item")+"_Housing"))) return false;
        if (portable && (!all.contains(item("Energy_Card")) || !all.contains(item(chest ? "Cell_Chest" : "Terminal"))
                || all.stream().noneMatch(s->s.getItemId().equals("Lattice_Energy_Cell") && ItemEnergy.get(s)==29255))) return false;
        return !Handheld.disassemble(player.ref(),bar,selected).equals("Cell disassembled")
            && all.equals(Containers.stacks(bag));
    }
}
