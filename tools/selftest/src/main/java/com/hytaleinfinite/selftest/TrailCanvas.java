package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.stowage.Pack;
import java.util.UUID;

import static com.hytaleinfinite.selftest.TrailTests.COPPER;

/** Native wearable definitions, then one loaded pack changed in the chest slot using normal controls. */
final class TrailCanvas {
    private static final String[] GRADES={"Field","Copper","Iron","Gold","Cobalt","Adamantite"};
    private static final int[] CAPACITY={27,45,54,81,108,120};
    private static final String[] COLOURS={"","Red_","Yellow_","Blue_","Orange_","Green_","Violet_"};
    private static final short CHEST=(short)ItemArmorSlot.Chest.getValue();
    private final TrailTests t;
    private final PretendPlayer a;
    private UUID id;
    TrailCanvas(TrailTests trail) { t=trail; a=t.player; }
    private void test(boolean ok,String msg) { t.test(ok,"Canvas / "+msg+" / "+a.text("Notice")); }
    private static String name(int tier,int shade) { return GRADES[tier]+"_"+COLOURS[shade]+"Pack"; }
    private void equip(int tier,int shade) {
        var shell=new ItemStack("Stowage_"+name(tier,shade));
        var def=shell.getItem();
        test(def.getArmor()!=null && def.getArmor().getArmorSlot()==ItemArmorSlot.Chest
            && def.getModel().endsWith("/"+GRADES[tier]+"_Pack.blockymodel")
            && def.getTexture().endsWith("/"+name(tier,shade)+".png")
            && Pack.read(shell).items().getCapacity()==CAPACITY[tier],"Model, chest armour and capacity "+shell.getItemId());
        test(t.armour.addItemStackToSlot(CHEST,shell,true,true).succeeded(),"Native equip "+shell.getItemId());
    }
    private void prepare() {
        var shell=new ItemStack(Pack.FIELD);
        var pack=Pack.read(shell);
        id=pack.id();
        pack.items().setItemStackForSlot((short)0,new ItemStack(COPPER,11),false);
        test(t.armour.addItemStackToSlot(CHEST,pack.write(shell),true,true).succeeded(),"Equip loaded Field Pack");
        t.put(0,new ItemStack("Plant_Flower_Common_Red",3));
        t.put(1,new ItemStack("Plant_Flower_Common_Yellow",3));
        t.put(2,new ItemStack("Plant_Flower_Common_Blue",3));
        t.put(3,new ItemStack("Ingredient_Fibre"));
        for(int i=1;i<GRADES.length;i++) t.put(i+3,new ItemStack("Stowage_"+GRADES[i]+"_Kit"));
        a.input("Stowage_Open_Pack",InputActionTrigger.Started);
        a.input("Stowage_Open_Pack",InputActionTrigger.Completed);
    }
    private void check(int grade,int colour) {
        var shell=t.armour.getItemStack(CHEST);
        var bag=Pack.read(shell);
        var display=shell.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        test(bag!=null && bag.id().equals(id) && bag.items().getCapacity()==CAPACITY[grade]
            && shell.getItemId().equals("Stowage_"+name(grade,colour)) && bag.total(new ItemStack(COPPER))==11
            && "Ridgeline".equals(bag.name()) && display!=null && "Ridgeline".equals(display.getName().getRawText())
            && display.getDescription().getRawText().contains("11 x Ingredient Bar Copper"),
            "Identity, stock, name and preview "+name(grade,colour));
    }
    void play(int step) {
        if (step<0) return;
        if (step==0) t.clear();
        if (step<42) {
            if (step!=0) t.armour.clear();
            equip(step/7,step%7);
            return;
        }
        if (step>=66 && step<136) {
            int colour=(1+(step-66)/10)%7;
            switch ((step-66)%10) {
                case 0 -> a.click("RigDye");
                case 3 -> a.click("RigApply");
                case 7 -> check(0,colour);
            }
            return;
        }
        if (step>=140 && step<170) {
            int grade=1+(step-140)/6;
            switch ((step-140)%6) {
                case 0 -> a.click("Belt",grade+3,false);
                case 4 -> check(grade,0);
            }
            return;
        }
        switch (step) {
            case 42 -> { t.armour.clear(); prepare(); }
            case 47 -> { test(a.hasPage(),"Shortcut opens worn pack"); a.click("Rig"); }
            case 51 -> a.type("RigName","Ridgeline");
            case 55 -> a.click("RigSave");
            case 60 -> { check(0,0); a.click("RigApply"); }
            case 64 -> test(!ItemStack.isEmpty(t.get(3)),"Identical colour spends no fibre");
            case 136 -> {
                for(int i=0;i<4;i++) test(ItemStack.isEmpty(t.get(i)),"Exact dye or wash payment "+i);
                a.click("RigExit");
            }
            case 171 -> { test(t.bar.isEmpty(),"All five upgrades paid once"); a.dismiss(); }
            case 176 -> t.clear();
        }
    }
}
