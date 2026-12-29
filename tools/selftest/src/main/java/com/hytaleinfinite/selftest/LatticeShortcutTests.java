package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.inputaction.InputActionDefinition;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeShortcutTests(SelfTest test,World world,int x,int y,int z) {
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice shortcut • "+text); }

    private void press(PretendPlayer p,String action) {
        var ref=p.ref().getReference();
        var body=ref.getStore().getComponent(ref,Player.getComponentType());
        String id="Lattice_Open_"+action;
        var asset=InputActionDefinition.getAssetMap().getAsset(id);
        check(asset!=null && !asset.isUnknown() && asset.getScancode()==null && asset.getKeycode()==null
            && asset.getGamepadButton()==null,action+" input is available without taking a default binding");
        var event=new PlayerInputActionEvent.Started(ref,body,p.ref(),id);
        HytaleServer.get().getEventBus().dispatchFor(PlayerInputActionEvent.Started.class,id).dispatch(event);
    }

    void visit(PretendPlayer p,Runnable done) {
        var translations=com.hypixel.hytale.server.core.modules.i18n.I18nModule.get().getMessages("en-US");
        for (var action:java.util.List.of("items","crafting","fluids","wireless")) {
            String key="lattice.open."+action;
            check(translations.get(key)!=null && translations.get(key).equals(translations.get("server."+key))
                && translations.get(key+"Help")!=null && translations.get(key+"Help").equals(translations.get("server."+key+"Help")),
                "server input labels and help for "+action);
        }
        test.place(x,y,z,"Lattice_Wireless_Access_Point",UP);
        test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x+2,y,z,"Lattice_Drive",UP);
        var drive=Device.at(world,x+2,y,z);
        drive.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        drive.changed();
        p.stand(x+.5,y+2.5,z+.5);
        test.when(()->Device.at(world,x,y,z).online(),100,()->exercise(p,done));
    }

    private void exercise(PretendPlayer p,Runnable done) {
        var radio=Device.at(world,x,y,z);
        var ref=p.ref().getReference();
        var store=ref.getStore();
        var hot=store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short selected=hot.getActiveSlot(), dead=(short)((selected+1)%bar.getCapacity());
        var bag=store.getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        var packType=InventoryComponent.Backpack.getComponentType();
        var previous=store.getComponent(ref,packType);
        var pack=new InventoryComponent.Backpack((short)9);
        store.putComponent(ref,packType,pack);
        var saved=bar.getItemStack(selected);
        var other=bar.getItemStack(dead);
        var slots=new ItemStack[5];
        for (short i=0;i<slots.length;i++) slots[i]=bag.getItemStack(i);
        var iron=new ItemStack("Ingredient_Bar_Iron",3);
        var wireless=Handheld.pair(radio,ItemEnergy.with(new ItemStack("Lattice_Wireless_Terminal"),5000,5000));
        var crafting=Handheld.pair(radio,ItemEnergy.with(new ItemStack("Lattice_Wireless_Crafting_Terminal"),5000,5000));
        bar.setItemStackForSlot(selected,iron,false);
        bar.setItemStackForSlot(dead,new ItemStack("Lattice_Portable_Item_Cell_1K"),false);
        bag.setItemStackForSlot((short)0,new ItemStack("Lattice_Wireless_Terminal"),false);
        bag.setItemStackForSlot((short)1,wireless,false);
        bag.setItemStackForSlot((short)2,ItemEnergy.with(new ItemStack("Lattice_Portable_Item_Cell_4K"),5000,5000),false);
        bag.setItemStackForSlot((short)3,ItemEnergy.with(new ItemStack("Lattice_Portable_Fluid_Cell_256K"),5000,5000),false);
        bag.setItemStackForSlot((short)4,iron,false);
        pack.getInventory().setItemStackForSlot((short)2,crafting,false);
        check(Handheld.open(p.ref(),bag,(short)2)==null,"direct hand use still requires the selected hotbar item");
        press(p,"Items");
        test.later(5,()->{
            check(p.hasPage() && ItemEnergy.get(bag.getItemStack((short)2))==4990 && ItemEnergy.get(bar.getItemStack(dead))==0,
                "skip discharged cell and open the next tier from storage");
            p.click("Storage",2,false);
        });
        test.later(9,()->p.click("Storage",4,false));
        test.later(13,()->{
            var charged=bag.getItemStack((short)2);
            check(ItemEnergy.get(charged)==4987 && CellContents.read(charged).count(iron)==3
                    && ItemStack.isEmpty(bag.getItemStack((short)4)),"the open item cannot consume itself and pays for three bars");
            press(p,"Items");
        });
        test.later(16,()->check(!p.hasPage() && ItemEnergy.get(bag.getItemStack((short)2))==4987,
            "repeat the item shortcut to close the same page without charging again"));
        test.later(17,()->press(p,"Fluids"));
        test.later(21,()->{
            check(p.hasPage() && ItemEnergy.get(bag.getItemStack((short)3))==4990
                && CellContents.read(bag.getItemStack((short)3)).liquid(),"open portable liquid storage independently");
            p.dismiss();
        });
        test.later(25,()->press(p,"Wireless"));
        test.later(29,()->{
            check(p.hasPage() && ItemEnergy.get(bag.getItemStack((short)1))==4960
                && ItemEnergy.get(pack.getInventory().getItemStack((short)2))==5000,"unpaired radio is skipped without charging the backup");
            press(p,"Crafting");
        });
        test.later(33,()->{
            check(p.hasPage() && ItemEnergy.get(pack.getInventory().getItemStack((short)2))==5000,"a second shortcut cannot interrupt a page");
            p.dismiss();
        });
        test.later(37,()->CommandManager.get().handleCommand(p.ref(),"lattice open crafting"));
        test.later(44,()->{
            check(p.hasPage() && ItemEnergy.get(pack.getInventory().getItemStack((short)2))==4960
                && hot.getActiveSlot()==selected && iron.equals(bar.getItemStack(selected)),
                "ordinary player command chooses the crafting terminal in a backpack without changing hands");
            p.click("Hotbar",selected,false);
        });
        test.later(49,()->{
            var contents=CellContents.read(Device.at(world,x+2,y,z).bays().getItemStack((short)0));
            check(contents.count(iron)==3 && ItemEnergy.get(pack.getInventory().getItemStack((short)2))==4957
                && ItemStack.isEmpty(bar.getItemStack(selected)),"backpack terminal pays once and deposits into the grid");
            bar.setItemStackForSlot(selected,iron,false);
            store.putComponent(ref,packType,new InventoryComponent.Backpack((short)9));
            p.click("Hotbar",selected,false);
        });
        test.later(55,()->{
            var contents=CellContents.read(Device.at(world,x+2,y,z).bays().getItemStack((short)0));
            check(contents.count(iron)==3 && iron.equals(bar.getItemStack(selected))
                && ItemEnergy.get(pack.getInventory().getItemStack((short)2))==4957,"removed backpack ends the session before the next input");
            if (p.hasPage()) p.dismiss();
        });
        var reached=new java.util.concurrent.atomic.AtomicBoolean();
        var claim=com.hytaleinfinite.api.interaction.MachinePermissions.register(c->{
            if (c.world()==world && c.x()==x+3 && c.y()==y && c.z()==z && p.ref().getUuid().equals(c.builder())
                    && c.kind()==com.hytaleinfinite.api.interaction.MachinePermissions.Kind.USE) {
                reached.set(true);
                return com.hytaleinfinite.api.interaction.MachinePermissions.Decision.DENY;
            }
            return com.hytaleinfinite.api.interaction.MachinePermissions.Decision.PASS;
        });
        test.later(60,()->{
            test.place(x+3,y,z,"Lattice_Wireless_Access_Point",UP);
            p.stand(x+5.5,y+.5,z+.5);
        });
        test.later(78,()->CommandManager.get().handleCommand(p.ref(),"lattice open"));
        test.later(85,()->{
            check(p.hasPage() && reached.get() && Handheld.reception(radio,x+5.5,y+.5,z+.5)==40
                && ItemEnergy.get(bag.getItemStack((short)1))==4860,
                "nearest permitted radio costs 100 E even when the claimed one would cost 40 E");
            p.stand(x+16.51,y+.5,z+.5);
            p.click("Hotbar",selected,false);
        });
        test.later(90,()->{
            check(iron.equals(bar.getItemStack(selected)) && ItemEnergy.get(bag.getItemStack((short)1))==4860,
                "unavailable within the prepaid second when only the claimed radio is in reach");
            if (p.hasPage()) p.dismiss();
        });
        test.later(94,()->{
            claim.close();
            p.stand(x+5.5,y+.5,z+.5);
            bar.setItemStackForSlot(selected,crafting,false);
            bar.setItemStackForSlot(dead,wireless,false);
            CommandManager.get().handleCommand(p.ref(),"lattice open wireless");
        });
        test.later(101,()->{
            check(p.hasPage() && ItemEnergy.get(bar.getItemStack(selected))==4960 && ItemEnergy.get(bar.getItemStack(dead))==5000
                && ItemEnergy.get(bag.getItemStack((short)1))==4860,"selected crafting terminal wins and pays the cheaper rate after permission changes");
            bar.setItemStackForSlot(selected,wireless,false);
            bag.setItemStackForSlot((short)4,iron,false);
            p.click("Storage",4,false);
        });
        test.later(106,()->{
            check(iron.equals(bag.getItemStack((short)4)) && ItemEnergy.get(bar.getItemStack(selected))==5000
                && CellContents.read(Device.at(world,x+2,y,z).bays().getItemStack((short)0)).count(iron)==3,
                "replacing a terminal in the original slot ends access");
            if (p.hasPage()) p.dismiss();
        });
        test.later(111,()->{
            if (previous==null) store.removeComponent(ref,packType);
            else store.putComponent(ref,packType,previous);
            bar.setItemStackForSlot(selected,saved,false);
            bar.setItemStackForSlot(dead,other,false);
            for (short i=0;i<slots.length;i++) bag.setItemStackForSlot(i,slots[i],false);
            for (int i=0;i<4;i++) Blocks.place(world,x+i,y,z,"air",UP);
            done.run();
        });
    }
}
