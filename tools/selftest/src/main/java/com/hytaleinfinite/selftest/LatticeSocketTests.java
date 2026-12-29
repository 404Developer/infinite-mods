package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.LightReading;
import static com.hytaleinfinite.api.world.Direction.*;

/** Through-cable interfaces have to preserve the carrier, as well as their own face. */
record LatticeSocketTests(SelfTest test,World world,int x,int y,int z) {
    private static final String IRON="Ingredient_Bar_Iron";
    private void check(boolean pass,String text) { test.expect(pass,"Lattice sockets • "+text); }
    private void put(int offset,int elevation,int depth,String id) { test.place(x+offset,y+elevation,z+depth,id,UP); }
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private Device battery() { return Device.at(world,x,y,z+5); }
    private void fit(Device cable,Direction side,String name) {
        cable.bays().setItemStackForSlot((short)side.ordinal(),new ItemStack("Lattice_"+name),false);
        cable.changed();
    }
    private void pair(int a,Direction from,int b,Direction to,String kind) {
        fit(node(a),from,kind+"_Tunnel");
        fit(node(b),to,"Item_Tunnel");
        var trigger=switch (kind) {
            case "Fluid" -> "Kinetic_Fluid_Pipe";
            case "Power" -> "Circuitry_Battery";
            case "Signal" -> "Signals_Lever";
            case "Light" -> "Lattice_Radiant_Glass";
            case "Network" -> "Lattice_Glass_Cable";
            default -> "Kinetic_Item_Vault";
        };
        var receiver=node(b).part(to);
        check(receiver.tune(new ItemStack(trigger)) && receiver.medium().equals(kind+"_Tunnel")
            && receiver.kind().equals("Item_Tunnel"),trigger+" selects "+kind+" transport without replacing the housing");
        node(a).part(from).configure(SOUTH,null,39,0);
        node(b).part(to).configure(SOUTH,null,39,1);
    }

    void build() {
        put(-1,0,0,"Lattice_Creative_Energy_Cell");
        for (int i=0;i<=3;i++) {
            put(i,0,0,"Lattice_Smart_Cable");
            put(i,-1,0,i%2==1 ? "Circuitry_Battery" : i==0 ? "Kinetic_Fluid_Tank" : "Circuitry_Fluid_Tank");
            if (i%2==0) put(i,0,-1,"Lattice_Sky_Stone_Chest");
        }
        put(1,0,-1,"Signals_Constant");
        put(5,0,0,"Lattice_Creative_Energy_Cell");
        for (int i=6;i<=10;i++) put(i,0,0,"Lattice_Covered_Cable");
        put(6,1,0,"Lattice_Drive");
        put(6,2,0,"Lattice_Creative_Energy_Cell");
        put(10,1,0,"Lattice_Interface");
        put(7,-1,0,"Lattice_Radiant_Glass");
        for (int i:new int[]{6,8,9,10}) put(i,-1,0,"Lattice_Light_Detector");
        put(0,0,5,"Lattice_Glass_Cable");
        put(1,0,5,"Lattice_Terminal");
        test.later(8,()->{
            pair(0,NORTH,2,NORTH,"Item");
            pair(0,DOWN,2,DOWN,"Fluid");
            pair(1,DOWN,3,DOWN,"Power");
            pair(1,NORTH,3,NORTH,"Signal");
            pair(7,DOWN,8,UP,"Light");
            pair(6,UP,10,UP,"Network");
            fit(node(6),SOUTH,"Bright_Panel");
            fit(node(9),SOUTH,"Illuminated_Panel");
            fit(node(10),NORTH,"Dark_Panel");
            node(9).configure(UP,null,15,0);
            fit(battery(),UP,"Energy_Acceptor");
            var bank=Device.at(world,x+6,y+1,z);
            bank.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            bank.changed();
            BlockSides.nextEnergy(world,x+1,y-1,z,UP);
            Batteries.at(world,x+1,y-1,z).setEnergy(394);
            check(ItemLookup.find(world,x,y,z-1,null).insert(new ItemStack(IRON,17),false)==17
                && FluidLookup.find(world,x,y-1,z,null).insert("Water",917,false)==917,"insert two media on the same cable");
            test.later(8,this::charge);
        });
    }

    private void charge() {
        var power=EnergyLookup.find(world,x,y,z+5,UP);
        check(power!=null && !power.canExtract() && power.insert(10000,true)==Math.min(10000,battery().networkEnergy().getCapacity())
            && battery().networkEnergy().getCapacity()>8000 && power.getAmount()==0
            && EnergyLookup.find(world,x,y,z+5,DOWN)==null && power.insert(7351,false)==7351
            && ItemEnergy.get(battery().bays().getItemStack((short)UP.ordinal()))==7351,
            "a cold acceptor exposes only its own side and charges the removable item");
    }

    private int light(int i) { return Device.at(world,x+i,y-1,z).signal(); }

    void lights() {
        var cable=node(0);
        int first=cable.part(NORTH).displayedFrequency();
        int second=cable.part(DOWN).displayedFrequency();
        check(first==39 && second==39,"both occupied faces display the expected address ("+first+", "+second+")");
    }

    private void signals() {
        var outputs=SignalOutputs.source(Blocks.type(world,x+3,y,z)).sample(world,x+3,y,z);
        check(outputs.toward(NORTH)==15 && outputs.toward(SOUTH)==0 && outputs.toward(DOWN)==0,
            "signal outputs stay on their own faces");
        check(node(8).part(UP).signal()==15 && light(8)==15 && Blocks.state(world,x+8,y,z).contains("Join"),
            "a detector reads the light tunnel without losing the cable state ("+node(8).part(UP).signal()+", "+light(8)+")");
        for (int i:new int[]{6,9,10}) {
            int expected=i==6 ? 15 : i==9 ? 8 : 3;
            var report=com.hytaleinfinite.api.inspect.Inspector.inspect(world,x+i,y,z);
            check(report.stream().anyMatch(v->v.contains("Panel emission   /   "+expected+" of 15")),
                "Probe reports the fitted lamp independently of room light "+report);
        }
        var bright=LightReading.at(world,x+6,y,z);
        var tinted=LightReading.at(world,x+9,y,z);
        var dark=LightReading.at(world,x+10,y,z);
        check(bright.source()==15 && tinted.source()==8 && dark.source()==3 && Blocks.state(world,x+9,y,z).startsWith("C15"),
            "individual panel emissions independent of ambient light "+bright+" "+tinted+" "+dark);
        test.when(()->light(6)==15 && light(9)==LightReading.at(world,x+9,y,z).level()
            && light(10)==LightReading.at(world,x+10,y,z).level(),60,()->{
            var current=LightReading.at(world,x+9,y,z);
            var last=LightReading.at(world,x+10,y,z);
            check(light(6)==15 && light(9)==current.level() && light(10)==last.level(),
                "detectors use strongest direct, propagated or daylight level "+current+" "+last);
        });
        check(LightReading.daylight(15,0)==0 && LightReading.daylight(15,.5)==8 && LightReading.daylight(15,1)==15
            && LightReading.daylight(0,1)==0 && new LightReading(3,11,5).level()==11
            && new LightReading(3,8,14).level()==14,"night, dusk, day, ceiling and competing sources");
    }

    private void energized() {
        var power=EnergyLookup.find(world,x,y,z+5,UP);
        check(power!=null && power.getAmount()>0 && power.getAmount()<7351
            && power.getAmount()==ItemEnergy.get(battery().bays().getItemStack((short)UP.ordinal()))
            && Device.at(world,x+1,y,z+5).online(),"network draw and acceptor charge agree");
    }

    private int items(int i) {
        var found=ItemLookup.find(world,x+i,y,z-1,null).extract(99,s->true,true);
        return ItemStack.isEmpty(found) ? 0 : found.getQuantity();
    }
    void verify() {
        energized();
        signals();
        check(items(0)==0 && items(2)==17,"an item tunnel at frequency 39 transfers exactly seventeen bars");
        check(FluidLookup.find(world,x,y-1,z,null).amount()==0 && FluidLookup.find(world,x+2,y-1,z,null).amount()==917,
            "a second face at frequency 39 transfers exactly 917 mB between Kinetic and Circuitry");
        check(Batteries.at(world,x+1,y-1,z).getAmount()==0 && Batteries.at(world,x+3,y-1,z).getAmount()==394,
            "the third pair transfers only battery energy");
        var terminal=Device.at(world,x+10,y+1,z);
        direct();
        models(terminal);
        check(terminal.online() && terminal.port(UP).insert(new ItemStack(IRON,31),false)==31
            && node(6).channels()==4,"network tunnel connects two separate segments on four carrier channels ("+node(6).channels()+")");
    }

    private void direct() {
        for (var part:new Device[]{node(0).part(NORTH),node(0).part(DOWN),node(1).part(DOWN)}) part.eject(true);
        var inlet=ItemLookup.find(world,x,y,z,NORTH);
        var outlet=ItemLookup.find(world,x+2,y,z,NORTH);
        var upstream=ItemLookup.find(world,x,y,z-1,null);
        var material=new ItemStack(IRON,9);
        check(inlet!=null && outlet!=null && !inlet.canExtract() && !outlet.canInsert()
            && inlet.insert(material,true)==9 && items(2)==17 && inlet.insert(material,false)==9
            && items(2)==26,"pushing through the sender changes only the receiver chest");
        check(upstream.insert(material,false)==9 && outlet.extract(6,material::isStackableWith,true).getQuantity()==6
            && items(0)==9 && outlet.extract(6,material::isStackableWith,false).getQuantity()==6 && items(0)==3,
            "pulling through the receiver uses the sender chest and respects the predicate");

        var fill=FluidLookup.find(world,x,y,z,DOWN);
        var drain=FluidLookup.find(world,x+2,y,z,DOWN);
        check(fill!=null && drain!=null && !drain.canInsert() && !fill.canExtract()
            && fill.insert("Water",303,true)==303 && fill.insert("Water",303,false)==303
            && FluidLookup.find(world,x+2,y-1,z,null).amount()==1220,"push directly through the fluid sender");
        check(FluidLookup.find(world,x,y-1,z,null).insert("Water",825,false)==825
            && drain.fluid().equals("Water") && drain.amount()==825 && drain.extract("Water",323,true)==323
            && drain.amount()==825 && drain.extract("Water",323,false)==323 && drain.amount()==502,
            "pull from the Kinetic tank through the opposite face without double withdrawal");

        var source=Batteries.at(world,x+1,y-1,z);
        var target=Batteries.at(world,x+3,y-1,z);
        var energy=EnergyLookup.find(world,x+1,y,z,DOWN);
        var outletPower=EnergyLookup.find(world,x+3,y,z,DOWN);
        source.setEnergy(732);
        var supply=EnergyLookup.find(world,x-1,y,z,null);
        long initial=supply.getAmount();
        check(energy!=null && outletPower!=null && !energy.canExtract() && !outletPower.canInsert()
            && energy.insert(214,true)==214 && target.getAmount()==394
            && energy.receive(214,EnergyLookup.payment(source,()->false))==0 && source.getAmount()==732 && supply.getAmount()==initial
            && energy.receive(214,EnergyLookup.payment(source,()->true))==214 && target.getAmount()==608
            && source.getAmount()==518 && initial-supply.getAmount()==6,"a paid delivery charges the source once and the grid for actual energy");
        check(outletPower.getAmount()==518 && outletPower.extract(518,true)==518 && source.getAmount()==518
            && outletPower.extract(518,false)==518 && source.getAmount()==0 && initial-supply.getAmount()==18,
            "the energy receiver can withdraw the remaining sender charge");
    }

    private void models(Device terminal) {
        var shapes=new java.util.ArrayList<String>();
        for (var medium:java.util.List.of("Item","Power","Signal","Fluid","Network","Light")) {
            for (var style:java.util.List.of("Send","Receive","IdleSend","IdleReceive","Clash"))
                shapes.add(medium+"_Tunnel_"+style);
        }
        for (var name:java.util.List.of("Toggle_Bus","Inverted_Toggle_Bus")) {
            shapes.add(name+"_On");
            shapes.add(name+"_Off");
        }
        for (var type:java.util.List.of("Level","Energy")) {
            shapes.add(type+"_Emitter_Idle");
            shapes.add(type+"_Emitter_Active");
        }
        for (var name:java.util.List.of("Energy_Acceptor","Power_Fibre","Import_Bus","Export_Bus","Storage_Bus",
                "Fluid_Import_Bus","Fluid_Export_Bus","Interface","Pattern_Provider","Formation_Plane","Annihilation_Plane"))
            shapes.add(name+"_Face");
        var missing=shapes.stream().filter(key->{
            var visual=new ItemStack("*Lattice_Index_Entry_State_"+key);
            return !visual.isValid() || !visual.getItem().getModel().endsWith("Mount_"+key+".blockymodel")
                || !visual.getItem().getTexture().endsWith("Mount_"+key+".png")
                || terminal.port(UP).insert(visual,true)!=0;
        }).toList();
        check(missing.isEmpty(),"all "+shapes.size()+" fitted models load as display-only variants "+missing);
        check(new ItemStack("*Lattice_Index_Entry_State_Illuminated_Panel_Red").getItem().getModel()
            .endsWith("/Illuminated_Panel_Red.blockymodel"),
            "the lit red panel is a valid tinted item display");
    }

    void restart() {
        check(items(0)==3 && items(2)==26 && FluidLookup.find(world,x+2,y,z,DOWN).amount()==502,
            "direct mode survives restart without draining the two sender stores");
        var supply=EnergyLookup.find(world,x-1,y,z,null);
        long initial=supply.getAmount();
        var fill=FluidLookup.find(world,x,y,z,DOWN);
        check(fill.insert("Water",3780,true)==3780 && supply.getAmount()==initial
            && fill.insert("Water",3779,false)==3779 && supply.getAmount()==initial && fill.insert("Water",1,false)==1
            && initial-supply.getAmount()==1,"917 automatic mB and 4083 direct mB cost one E across restart");
        signals();
        energized();
        var received=Device.at(world,x+10,y+1,z).port(UP).extract(64,s->s.getItemId().equals(IRON),false);
        check(!ItemStack.isEmpty(received) && received.getQuantity()==31,"a mounted network tunnel reconnects the saved cartridge");
        var power=EnergyLookup.find(world,x,y,z+5,UP);
        long held=power.getAmount();
        var cable=battery();
        var cell=cable.bays().getItemStack((short)UP.ordinal());
        cable.bays().clear();
        cable.changed();
        check(held>0 && ItemEnergy.get(cell)==held && power.getAmount()==0 && power.insert(500,false)==0
            && EnergyLookup.find(world,x,y,z+5,UP)==null,"a removed charged fitting invalidates every stale port");
        cable.bays().setItemStackForSlot((short)NORTH.ordinal(),cell,false);
        cable.changed();
        test.later(15,()->{
            var again=EnergyLookup.find(world,x,y,z+5,NORTH);
            check(again!=null && again.getAmount()>0 && again.getAmount()<held && power.insert(500,false)==0
                && Device.at(world,x+1,y,z+5).online(),"moving the acceptor powers the same terminal from its remaining charge");
        });
    }
}
