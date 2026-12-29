package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Frequency;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.Blocks;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** The last output feeds another carrier using the same frequency. A separate
 * two-ended loop must terminate for inserts, withdrawals and storage lookups. */
record LatticeTunnelTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack GOLD=new ItemStack("Ingredient_Bar_Gold",17).withMetadata("Batch",Codec.INTEGER,457);
    private void check(boolean pass,String message) { test.expect(pass,"Lattice direct • "+message); }
    private void put(int i,int dy,int dz,String kind) {
        test.place(x+i,y+dy,z+dz,"Lattice_"+kind,UP);
    }
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private ItemPort port(int i,Direction side) { return ItemLookup.find(world,x+i,y,z,side); }
    private ItemPort chest(int i) { return ItemLookup.find(world,x+i,y,z+(i==1 || i==2 ? -1 : 0),null); }
    private int count(int i) {
        var s=chest(i).extract(100,GOLD::isStackableWith,true);
        return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
    }
    private void end(int i,Direction side,int mode) {
        node(i).configure(side,null,414,mode);
        node(i).eject(true);
    }
    private boolean frequencies() {
        if (Frequency.parse("0x0000")!=0 || Frequency.parse("#ffff")!=65535 || Frequency.parse("3*138")!=414) return false;
        for (String bad:new String[]{"0x","0xff00a","#-F","0xZZZZ"}) {
            try { Frequency.parse(bad); return false; }
            catch (NumberFormatException expected) { /* An invalid code never wraps onto another line. */ }
        }
        String[] digits={"WHITE","LIGHT_GRAY","GRAY","BLACK","LIME","YELLOW","ORANGE","BROWN",
            "RED","PINK","MAGENTA","PURPLE","BLUE","LIGHT_BLUE","CYAN","GREEN"};
        for (int i=0;i<digits.length;i++) {
            var tone=Frequency.Tone.valueOf(digits[i]);
            if (tone.digit()!="0123456789ABCDEF".charAt(i)) return false;
        }
        for (int i=0;i<65536;i++) {
            var a=Frequency.tone(i,0);
            var b=Frequency.tone(i,1);
            var c=Frequency.tone(i,2);
            var d=Frequency.tone(i,3);
            if (Frequency.address(a,b,c,d)!=i || !a.name().equals(digits[i>>>12])
                    || !b.name().equals(digits[(i>>>8)&15]) || !c.name().equals(digits[(i>>>4)&15])
                    || !d.name().equals(digits[i&15]) || !Frequency.hex((short)i).equals(Frequency.hex(i))) return false;
            var text=Frequency.hex(i);
            if (text.length()!=4 || Integer.parseInt(text,16)!=i || !text.equals(text.toUpperCase(java.util.Locale.ROOT)) || text.charAt(0)!=a.digit()
                || text.charAt(1)!=b.digit() || text.charAt(2)!=c.digit() || text.charAt(3)!=d.digit()) return false;
        }
        return Frequency.tone(0x19af,0)==Frequency.Tone.LIGHT_GRAY && Frequency.tone(0x19af,3)==Frequency.Tone.GREEN;
    }
    void build() {
        check(frequencies(),"all 65536 addresses round-trip through four colours and four hex digits");
        for (int i:new int[]{0,1,2,3,4,5,9,10}) put(i,0,0,"Item_Tunnel");
        for (int i:new int[]{0,5,9}) put(i,-1,0,"Creative_Energy_Cell");
        put(10,-1,0,"Glass_Cable");
        put(13,0,0,"Fluid_Tunnel");
        put(14,0,0,"Item_Tunnel");
        put(15,0,0,"Creative_Energy_Cell");
        put(13,1,0,"Radiant_Glass");
        put(14,-1,0,"Light_Detector");
        for (int i:new int[]{1,2}) put(i,0,-1,"Sky_Stone_Chest");
        put(-1,0,0,"Sky_Stone_Chest");
        put(6,0,0,"Sky_Stone_Chest");
        test.later(8,()->{
            end(0,WEST,0);
            end(1,NORTH,1);
            end(2,NORTH,1);
            end(3,EAST,1);
            end(4,WEST,0);
            end(5,EAST,1);
            end(9,EAST,0);
            end(10,WEST,1);
            var light=new ItemStack("Lattice_Prism_Fixture");
            node(13).configure(UP,null,35,0);
            node(14).configure(UP,null,35,1);
            var old=port(14,UP);
            check(node(13).tune(light) && node(14).tune(light) && !old.canExtract()
                && port(14,UP)==null && !node(14).tune(GOLD),"changing transport closes an old item connection immediately");
        });
    }

    void visit(PretendPlayer player,Runnable nearby,Runnable done) {
        player.stand(x+.5,y+1,z+.5);
        test.later(5,()->player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x,y,z))));
        test.later(10,()->{
            nearby.run();
            check(node(0).displayedFrequency()==414 && node(5).displayedFrequency()==414,
                "four live colour indicators per standalone address ("+node(0).displayedFrequency()+", "+node(5).displayedFrequency()+")");
            check(player.text("Selection").endsWith("0x019E") && player.text("Digit3Text").equals("E")
                && player.text("ActionText").equals("Direct only"),"a saved decimal address has a four-colour code");
            player.type("Amount","0xf09b");
        });
        test.later(14,()->player.click("Set"));
        test.later(18,()->{
            check(player.text("Value").endsWith("61595") && player.text("Selection").endsWith("0xF09B")
                && player.text("Digit0Text").equals("F") && player.text("Digit3Text").equals("B"),
                "hex input changes the exact decimal frequency");
            player.click("Digit0");
        });
        test.later(22,()->{
            check(player.text("Selection").endsWith("0x009B") && player.text("Value").endsWith("155"),
                "incrementing F wraps only the selected digit");
            player.click("Action");
        });
        test.later(26,()->{
            check(node(0).displayedFrequency()==155,"colour indicators change after editing a single digit");
            check(player.text("ActionText").equals("Auto transfer"),"the sender can opt back into transfers between neighboring stores");
            player.click("Action");
        });
        test.later(30,()->player.type("Amount","3*138"));
        test.later(34,()->player.click("Set"));
        test.later(39,()->{
            check(player.text("Value").endsWith("414") && player.text("Selection").endsWith("0x019E")
                && player.text("ActionText").equals("Direct only"),"ordinary arithmetic can still restore the live frequency");
            player.dismiss();
            test.later(5,()->card(player,done));
        });
    }

    private void card(PretendPlayer player,Runnable done) {
        var actor=player.ref().getReference();
        var pockets=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        short slot=8;
        var before=pockets.getItemStack(slot);
        var sample=pockets.getItemStack((short)9);
        pockets.setItemStackForSlot(slot,new ItemStack("Lattice_Memory_Card"));
        pockets.setItemStackForSlot((short)9,new ItemStack("Circuitry_Item_Pipe",3));
        player.stand(x+14.5,y+1,z+.5);
        node(13).configure(UP,null,0,0);
        test.later(6,()->player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+13,y,z))));
        test.later(10,()->{
            check(node(13).displayedFrequency()==-1,"clearing the frequency removes every address lens");
            player.click("Storage",9,false);
        });
        test.later(15,()->{
            check(node(13).medium().equals("Item_Tunnel") && pockets.getItemStack((short)9).getQuantity()==3,
                "a player can tune from an item pipe without spending the stack");
            player.click("Storage",slot,false);
        });
        var selected=new String[1];
        test.later(20,()->{
            selected[0]=player.text("Value");
            check(player.text("Reply").equals("Settings saved") && !player.text("Selection").endsWith("0x0000")
                && !player.text("Selection").endsWith("0x0023"),"the Memory Card assigns a free nonzero address");
            player.click("Storage",slot,true);
        });
        test.later(25,()->{
            check(player.text("ModeText").equals("Sender") && selected[0].equals(player.text("Value")),
                "applying the card back to its source preserves the sender");
            player.dismiss();
        });
        test.later(30,()->player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+14,y,z))));
        test.later(35,()->player.click("Storage",slot,true));
        test.later(42,()->{
            check(node(13).displayedFrequency()>0 && node(14).displayedFrequency()==node(13).displayedFrequency(),
                "both housings display the new address after pairing");
            check(node(14).medium().equals("Item_Tunnel") && player.text("ModeText").equals("Receiver")
                && player.text("Value").equals(selected[0]) && node(14).status().equals("Linked")
                && Blocks.state(world,x+14,y,z).equals("Receive_Item_Tunnel"),
                "applying to a lamp selects item transport and clears the previous light state");
            player.dismiss();
            pockets.setItemStackForSlot(slot,before);
            pockets.setItemStackForSlot((short)9,sample);
            test.later(5,done);
        });
    }

    private void light() {
        check(node(13).kind().equals("Fluid_Tunnel") && node(13).medium().equals("Light_Tunnel")
            && node(14).kind().equals("Item_Tunnel") && node(14).signal()==15
            && Blocks.state(world,x+13,y,z).equals("Send_Light_Tunnel")
            && Blocks.state(world,x+14,y,z).equals("Glow15")
            && Device.at(world,x+14,y-1,z).signal()==15,"retuned full housings route real light while retaining their physical item");
    }

    private void loop() {
        light();
        var inlet=port(9,EAST);
        var out=port(10,WEST);
        check(node(9).online() && node(10).online() && inlet!=null && out!=null
            && inlet.insert(GOLD,true)==0 && inlet.insert(GOLD,false)==0
            && ItemStack.isEmpty(out.extract(5,s->true,true)) && out.storageBase(25)!=0,
            "a powered recursive path terminates with no manufactured space or product");
    }

    void verify() {
        var input=port(0,WEST);
        var output=port(5,EAST);
        check(input!=null && output!=null && port(0,UP)==null && port(5,DOWN)==null,
            "standalone ports open only on their configured faces");
        int preview=input.insert(GOLD,true);
        var state=java.util.stream.IntStream.range(0,6).mapToObj(i->node(i).status()+" "+node(i).online()).toList();
        check(preview==17 && count(1)+count(2)+count(6)==0,
            "a split preview does not reserve or deposit items ("+preview+" "+input.canInsert()+" "+state+")");
        int sent=input.insert(GOLD,false);
        int a=count(1), b=count(2), c=count(6);
        check(sent==17 && a+b+c==17 && Math.min(Math.min(a,b),c)==5 && Math.max(Math.max(a,b),c)==6,
            "balance 17 tagged bars across two local outputs and another network ("+a+", "+b+", "+c+")");
        int deposited=chest(-1).insert(GOLD,false);
        check(deposited==17 && output.storageBase(1)==port(1,NORTH).storageBase(2)
            && !ItemStack.isEmpty(output.extract(5,GOLD::isStackableWith,false)) && count(-1)==12,
            "a chained withdrawal finds one backing chest through two carriers ("+deposited+", "+output.storageBase(1)+" vs "+port(1,NORTH).storageBase(2)+")");
        end(2,NORTH,0);
        var second=port(2,NORTH);
        check(input.insert(GOLD,true)==0 && second.insert(GOLD,true)==17
            && !ItemStack.isEmpty(output.extract(1,GOLD::isStackableWith,true)) && count(-1)==12,
            "the newer sender wins even through a retained output handle");
        end(2,NORTH,1);
        node(0).configure(WEST,null,415,0);
        check(input.insert(GOLD,false)==0 && count(1)+count(2)+count(6)==17,"a retuned handle cannot deposit into the previous route");
        end(0,WEST,0);
        loop();
    }

    void restart() {
        loop();
        var output=port(5,EAST);
        var rest=output.extract(20,GOLD::isStackableWith,false);
        check(!ItemStack.isEmpty(rest) && rest.getQuantity()==12 && count(-1)==0 && count(1)+count(2)+count(6)==17,
            "direct-only delivery, metadata and remaining stock survive restart");
        var supply=EnergyLookup.find(world,x,y-1,z,null);
        long held=supply.getAmount();
        var inlet=port(0,WEST);
        check(inlet.insert(GOLD.withQuantity(23),true)==23 && held==supply.getAmount()
            && inlet.insert(GOLD.withQuantity(22),false)==22 && held==supply.getAmount()
            && inlet.insert(GOLD.withQuantity(1),false)==1 && held-supply.getAmount()==1,
            "17 items before shutdown and 23 afterwards cost exactly one E on the first carrier");
    }
}
