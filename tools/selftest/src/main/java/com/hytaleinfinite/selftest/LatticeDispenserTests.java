package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DispensedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.signals.ControlInteraction;
import com.hytaleinfinite.signals.Controls;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalPlacement;

record LatticeDispenserTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final String ROUND="Lattice_Lumen_Paintball_Cyan", CHARGE="Lattice_Pulse_Charge";
    private void check(boolean ok,String label) { test.expect(ok,"Lattice dispenser • "+label); }
    private long pos(int i) { return BlockPos.pack(x+i,y,z); }
    private void set(int i,String block) { test.place(x+i,y,z,block,Direction.UP); }
    private Device chest() { return Device.at(world,x,y,z); }
    private ItemStack load(String tool,int n) {
        var rack=chest();
        rack.configure(Direction.DOWN,null,0,1);
        rack.bays().setItemStackForSlot(SLOT,ItemEnergy.with(new ItemStack(tool),6400,200000));
        int loaded=rack.port(Direction.DOWN).insert(new ItemStack(ROUND,n),false);
        check(loaded==n,"load "+tool+" with "+n+(n==1 ? " round" : " rounds"));
        var result=rack.bays().getItemStack(SLOT);
        rack.bays().clear();
        return result;
    }

    void build() {
        set(0,"Lattice_Cell_Chest");
        set(-1,"Lattice_Creative_Energy_Cell");
        test.place(x+2,y-1,z,"Rock_Stone",Direction.UP);
        check(Blocks.place(world,x+2,y,z,"Signals_Lever",SignalPlacement.along(0,1))
            && Blocks.place(world,x+3,y,z,Controls.DISPENSER,SignalPlacement.along(1,0)),"lever and stationary outlet");
        set(12,"Rock_Stone");
        test.later(39,this::pulse);
    }

    private void pulse() {
        String mode="";
        for (int i=0;i<6;i++) mode=ControlInteraction.adjust(world,pos(3),true);
        var port=ItemLookup.find(world,x+3,y,z,null);
        var cannon=load("Lattice_Matter_Cannon",2);
        check(mode.equals("program6") && port!=null && port.insert(cannon,false)==1
            && LeverInteraction.use(world,x+2,y,z),"wrench selects Use and a real lever fires a charged tool");
        test.later(23,()->{
            var spent=port.extract(1,s->true,false);
            check(!ItemStack.isEmpty(spent) && ItemEnergy.get(spent)==4800
                && "Lumen_Cyan".equals(Blocks.state(world,x+11,y,z))
                && Direction.UP.toWorld(Blocks.rotation(world,x+11,y,z))==Direction.WEST,
                "one pulse travels through air, hits the nearest wall and retains the cannon");
            chest().bays().setItemStackForSlot(SLOT,spent);
            var ammo=chest().port(Direction.DOWN).extract(2,s->true,true);
            check(!ItemStack.isEmpty(ammo) && ammo.getQuantity()==1 && ROUND.equals(ammo.getItemId()),
                "a held signal spends just one round");
            chest().bays().clear();
            travel(cannon);
        });
    }

    @SuppressWarnings("try")
    private void travel(ItemStack cannon) {
        var program=BlockMotion.activeStorage(Controls.DISPENSER);
        var stock=new SimpleItemContainer((short)9);
        stock.addItemStack(cannon);
        stock.addItemStack(new ItemStack(CHARGE,2));
        set(11,"air");
        try (var deny=MachinePermissions.register(c->c.world()==world && c.x()==x+11 && c.builder()==null
                && c.direction()==Direction.EAST ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            program.pass(world,pos(4),Direction.EAST,6,stock);
            check(cannon.equals(stock.getItemStack(SLOT)) && stock.getItemStack((short)1).getQuantity()==2
                && Blocks.type(world,x+11,y,z)==BlockType.EMPTY,"denied contact refunds the shot and leaves the next slot alone");
        }
        set(5,"Rock_Stone_Cobble");
        program.pass(world,pos(4),Direction.EAST,1,stock);
        check(cannon.equals(stock.getItemStack(SLOT)) && Blocks.type(world,x+5,y,z).getId().equals("Rock_Stone_Cobble"),
            "ordinary Drop does not activate a loaded cannon");
        var heater=new ItemStack("Lattice_Entropy_Manipulator");
        stock.setItemStackForSlot(SLOT,heater);
        program.pass(world,pos(4),Direction.EAST,6,stock);
        check(heater.equals(stock.getItemStack(SLOT)) && Blocks.type(world,x+5,y,z).getId().equals("Rock_Stone_Cobble"),
            "no power leaves a tool and its target intact");
        stock.setItemStackForSlot(SLOT,ItemEnergy.with(heater,3200,200000));
        program.pass(world,pos(4),Direction.EAST,6,stock);
        check(ItemEnergy.get(stock.getItemStack(SLOT))==1600 && Blocks.type(world,x+5,y,z).getId().equals("Rock_Stone"),
            "travelling Use heats only the outlet block");
        program.pass(world,pos(4),Direction.EAST,6,stock);
        check(ItemEnergy.get(stock.getItemStack(SLOT))==1600 && Blocks.type(world,x+5,y,z).getId().equals("Rock_Stone"),
            "travelling Use needs more than the exact payment");
        stock.setItemStackForSlot(SLOT,ItemEnergy.with(heater,1601,200000));
        program.pass(world,pos(4),Direction.EAST,6,stock);
        check(ItemEnergy.get(stock.getItemStack(SLOT))==1 && Blocks.type(world,x+5,y,z).getId().equals("Rock_Stone_Cobble"),
            "travelling Use prefers the stone cooling recipe over placing fire");
        set(5,"Cloth_Block_Wool_White");
        stock.setItemStackForSlot(SLOT,load("Lattice_Colour_Applicator",1));
        program.pass(world,pos(4),Direction.EAST,6,stock);
        check(ItemEnergy.get(stock.getItemStack(SLOT))==6300 && Blocks.type(world,x+5,y,z).getId().equals("Cloth_Block_Wool_Cyan"),
            "applicator recolours wool and stays in the carriage");
        stock.setItemStackForSlot(SLOT,null);
        program.pass(world,pos(4),Direction.EAST,6,stock);
        check(stock.getItemStack((short)1).getQuantity()==2,"no charge in an obstructed outlet");
        set(5,"air");
        try (var deny=MachinePermissions.register(c->c.world()==world && c.x()==x+5 && c.kind()==MachinePermissions.Kind.BREAK
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            program.pass(world,pos(4),Direction.EAST,6,stock);
            check(stock.getItemStack((short)1).getQuantity()==2 && Blocks.type(world,x+5,y,z)==BlockType.EMPTY,
                "a claim denying the fuse blocks placement before spending anything");
        }
        program.pass(world,pos(4),Direction.EAST,6,stock);
        check(stock.getItemStack((short)1).getQuantity()==1 && CHARGE.equals(Blocks.type(world,x+5,y,z).getId()),
            "dispense a single primed Pulse Charge");
        test.later(world.getTps()*4+22,()->check(Blocks.type(world,x+5,y,z)==BlockType.EMPTY && stock.getItemStack((short)1).getQuantity()==1,
            "the autonomous fuse expires without a second pulse"));
        stock.setItemStackForSlot(SLOT,new ItemStack("Ingredient_Bar_Iron"));
        check(DispensedItems.use(world,pos(5),Direction.EAST,stock,SLOT)==DispensedItems.Result.PASS,
            "other supplies still use the standard actions");
    }
}
