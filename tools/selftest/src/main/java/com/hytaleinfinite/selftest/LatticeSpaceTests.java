package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterType;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.DroppedItems;
import org.joml.Vector3d;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.NetworkAnchors;
import com.hytaleinfinite.lattice.SpatialTransfer;

record LatticeSpaceTests(SelfTest test,World world,int x,int y,int z) {
    private void expect(boolean ok,String comment) { test.expect(ok,"Lattice • "+comment); }
    private void place(int a,int b,int c,String name) { test.place(x+a,y+b,z+c,name,Direction.UP); }
    private Device port() { return Device.at(world,x+1,y,z-1); }
    private ItemPort pipe() { return ItemLookup.find(world,x+1,y,z-1,Direction.UP); }
    private String at(int a,int b,int c) { return Blocks.type(world,x+a,y+b,z+c).getId(); }

    void build() {
        for (int i=0;i<4;i++) {
            place(0,0,i,"Lattice_Spatial_Pylon");
            place(3,3,i,"Lattice_Spatial_Pylon");
        }
        place(0,0,-1,"Lattice_Glass_Cable");
        place(0,1,-1,"Lattice_Spatial_Anchor");
        place(1,0,-1,"Lattice_Spatial_IO_Port");
        place(2,0,-1,"Lattice_Creative_Energy_Cell");
        for (int b=0;b<4;b++) place(3,b,-1,"Lattice_Glass_Cable");
        place(1,1,1,"Lattice_Flawless_Budding_Prism");
        place(2,2,2,"Rock_Stone");
    }
    private static final KeyedCodec<String> MARK=new KeyedCodec<>("LatticeTestDrop",Codec.STRING);
    private ItemStack specimen() { return new ItemStack("Lattice_Prism",7).withMetadata(MARK,"traveller"); }

    void drop() {
        DroppedItems.drop(world,x+1.5,y+2.3,z+1.5,specimen());
    }

    private boolean oneDrop() {
        var found=DroppedItems.within(world,new Vector3d(x+1,y+2,z+1),new Vector3d(x+2,y+3,z+2));
        if (found.size()!=1) return false;
        var item=found.getFirst().getStore().getComponent(found.getFirst(),ItemComponent.getComponentType());
        return item!=null && specimen().equals(item.getItemStack());
    }

    private void interrupt() {
        var source=EnergyLookup.find(world,x+2,y,z-1,null);
        long energy=source.getAmount();
        var meter=port().network();
        var before=meter.power();
        var cell=port().bays().getItemStack((short)0);
        port().result().setGlobalFilter(FilterType.DENY_ALL);
        try {
            String result=SpatialTransfer.swap(port(),null);
            expect(result.equals("Output unavailable") && cell.equals(port().bays().getItemStack((short)0))
                && ItemStack.isEmpty(port().result().getItemStack((short)0)) && source.getAmount()==energy,
                "late output failure restores the exact input and energy ("+result+")");
            expect(before.equals(meter.power()),"refunded spatial hold contributes no traffic");
        } finally { port().result().setGlobalFilter(FilterType.ALLOW_ALL); }
    }

    void save() {
        expect(port().online() && port().channels()==4,"eight pylons share two channels plus the port and anchor ("+port().channels()+")");
        expect(NetworkAnchors.held(world)==10 && Device.at(world,x,y+1,z-1).status().contains("324 E per step"),
            "one anchor holds all ten sections for four ticks of 81 E");
        expect(!NetworkAnchors.randomTicksPaused(world,x,y+1,z-1),"default anchor permits native random ticks");
        expect(SpatialTransfer.energyCost(port())==70024 && SpatialTransfer.field(port()).contains("80%"),
            "eight pylons cover 80% of the efficiency target "+SpatialTransfer.field(port()));
        expect(pipe().insert(new ItemStack("Lattice_Spatial_Cell_2"),false)==1,"insert spatial cell from a pipe");
        expect(Fluids.set(world,x+1,y+1,z+2,"Water_Source",9)
            && Fluids.set(world,x+2,y+1,z+1,"Water",3),"place source and flowing fluid in separate spaces");
        try (var denied=MachinePermissions.register(contact->contact.world()==world && contact.x()==x+1
            && contact.y()==y+1 && contact.z()==z+2 && contact.kind()==MachinePermissions.Kind.BREAK
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            String result=SpatialTransfer.swap(port(),null);
            expect(result.equals("Access denied") && Fluids.isSource(Fluids.fluid(world,x+1,y+1,z+2))
                && Fluids.level(world,x+2,y+1,z+1)==3 && !ItemStack.isEmpty(port().bays().getItemStack((short)0)),
                "denied fluid capture leaves both layers and the cell intact ("+result+")");
        }
        try (var denied=MachinePermissions.register(contact->contact.world()==world && contact.x()==x+2
            && contact.y()==y+2 && contact.z()==z+2 ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            String message=SpatialTransfer.swap(port(),null);
            expect(message.equals("Access denied") && at(1,1,1).equals("Lattice_Flawless_Budding_Prism")
                && !ItemStack.isEmpty(port().bays().getItemStack((short)0)) && pipe().extract(1,s->true,true)==null,
                "a denied block cancels the whole exchange before writing ("+message+")");
        }
        expect(oneDrop(),"a marked stack is resting on the prism before transfer");
        try (var denied=MachinePermissions.register(contact->contact.world()==world && contact.kind()==MachinePermissions.Kind.USE
            && specimen().equals(contact.hand()) ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            expect(SpatialTransfer.swap(port(),null).equals("Access denied") && oneDrop(),
                "a protected stack stops the transfer before the first terrain write");
        }
        interrupt();
        expect(at(1,1,1).equals("Lattice_Flawless_Budding_Prism") && at(2,2,2).equals("Rock_Stone")
            && Fluids.isSource(Fluids.fluid(world,x+1,y+1,z+2)) && Fluids.level(world,x+2,y+1,z+1)==3,
            "late rejection unwinds every block and liquid");
        test.later(3,this::finishCapture);
    }
    private void finishCapture() {
        expect(oneDrop(),"the rolled back stack keeps quantity, metadata and position");
        String message=SpatialTransfer.swap(port(),null);
        expect(message.equals("Exchanged 8 blocks") && at(1,1,1).equals(BlockType.EMPTY_KEY) && at(2,2,2).equals(BlockType.EMPTY_KEY)
            && !ItemStack.isEmpty(pipe().extract(1,s->true,true)), "spatial cell captures intact blocks ("+message+")");
        expect(Fluids.fluid(world,x+1,y+1,z+2)==null && Fluids.fluid(world,x+2,y+1,z+1)==null,
            "a captured fluid leaves no duplicate liquid");
        expect(!oneDrop(),"spatial capture removes the loose stack");
        place(1,1,1,"Lattice_Phase_Block");
        place(1,1,2,"Rock_Stone");
    }

    void resume() {
        expect(NetworkAnchors.held(world)==10,"anchor reclaims its entire column after restart");
        var output=pipe().extract(1,s->true,false);
        expect(!ItemStack.isEmpty(output) && pipe().insert(output,false)==1,"extract and reinsert bound cell after restart");
        try (var denied=MachinePermissions.register(contact->contact.world()==world && contact.x()==x+2
            && contact.y()==y+1 && contact.z()==z+1 && contact.kind()==MachinePermissions.Kind.PLACE
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            String result=SpatialTransfer.swap(port(),null);
            expect(result.equals("Access denied") && at(1,1,2).equals("Rock_Stone")
                && Fluids.fluid(world,x+1,y+1,z+2)==null,"denied liquid placement refuses the entire exchange");
        }
        interrupt();
        expect(at(1,1,1).equals("Lattice_Phase_Block") && at(1,1,2).equals("Rock_Stone")
            && Fluids.fluid(world,x+1,y+1,z+2)==null,"failed restore leaves the dry field in place");
        String message=SpatialTransfer.swap(port(),null);
        test.later(4,()->expect(oneDrop(),"one marked stack after restart, interrupted restore and retry"));
        expect(at(1,1,2).equals(BlockType.EMPTY_KEY) && Fluids.isSource(Fluids.fluid(world,x+1,y+1,z+2))
            && Fluids.level(world,x+1,y+1,z+2)==9 && Fluids.level(world,x+2,y+1,z+1)==3
            && Fluids.isWater(Fluids.fluid(world,x+2,y+1,z+1)),"source and flow levels survive restart ("+message+")");
        expect(message.equals("Exchanged 8 blocks") && at(1,1,1).equals("Lattice_Flawless_Budding_Prism")
            && at(2,2,2).equals("Rock_Stone"),"restore pristine budding prism and rock ("+message+")");
        var again=pipe().extract(1,s->true,false);
        expect(!ItemStack.isEmpty(again) && pipe().insert(again,false)==1,"second layout stored on same cell");
        test.later(8,()->place(1,1,-1,"Signals_Constant"));
    }
    void pulse() {
        expect(at(1,1,1).equals("Lattice_Phase_Block") && at(2,2,2).equals(BlockType.EMPTY_KEY)
            && !ItemStack.isEmpty(pipe().extract(1,s->true,true)),"signal swaps back to the second layout once");
        expect(at(1,1,2).equals("Rock_Stone") && Fluids.fluid(world,x+1,y+1,z+2)==null,
            "a dry cell restores solid terrain over the source");
        expect(!oneDrop(),"signal exchange takes the loose stack back into the cell");
        place(2,0,-1,"air");
    }
    void offline() {
        var anchor=Device.at(world,x,y+1,z-1);
        expect(NetworkAnchors.held(world)==10 && !port().online() && anchor.status().startsWith("Holding"),
            "anchor retains its section briefly, with no free work during a power cut");
        test.later(11*world.getTps(),()->expect(NetworkAnchors.held(world)==0 && !port().online(),
            "unpowered anchor releases its section after grace"));
    }
}
