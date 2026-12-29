package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.lattice.Device;

/** Pour with a finite power budget. Every observation here is made in the
 * same world tick so neither natural spreading nor grid upkeep can mask a leak. */
record LatticeCoolingTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String label) { test.expect(ok,"Lattice cooling • "+label); }
    private int pour(String key,int n,boolean preview) {
        return Device.at(world,x+1,y,z).fluidPort(Direction.UP).insert(key,n,preview);
    }
    private long charge() { return EnergyLookup.find(world,x,y,z,Direction.UP).getAmount(); }
    private boolean liquid(String key) {
        var source=Fluids.fluid(world,x+2,y-1,z);
        return Blocks.type(world,x+2,y-1,z)==BlockType.EMPTY && WorldLiquids.source(source)
            && key.equals(WorldLiquids.liquid(source));
    }
    private void set(String id) {
        if (Blocks.type(world,x+2,y-1,z)!=BlockType.EMPTY) Blocks.place(world,x+2,y-1,z,"air",Direction.UP);
        check(Fluids.set(world,x+2,y-1,z,id,9),"fill the basin with "+id);
    }
    void build() {
        test.place(x,y,z,"Lattice_Energy_Cell",Direction.UP);
        test.place(x+1,y,z,"Lattice_Interface",Direction.UP);
        test.place(x+2,y,z,"Lattice_Formation_Plane",Direction.UP);
        test.place(x+2,y-2,z,"Rock_Stone",Direction.UP);
        for (var face: new Direction[]{Direction.EAST,Direction.WEST,Direction.NORTH,Direction.SOUTH})
            test.place(x+2+face.dx,y-1,z+face.dz,"Rock_Stone",Direction.UP);
        EnergyLookup.find(world,x,y,z,Direction.UP).insert(4000,false);
        test.later(42,this::react);
    }
    @SuppressWarnings("try")
    private void react() {
        set("Lava_Source");
        long before=charge();
        check(pour("Lava",1000,false)==0 && pour("Water",999,false)==0 && pour("Water",2000,true)==1000
            && liquid("Lava") && charge()==before,"same liquid, short pour and preview preserve source and energy");
        for (var kind:new MachinePermissions.Kind[]{MachinePermissions.Kind.BREAK,MachinePermissions.Kind.PLACE}) {
            try (var denied=MachinePermissions.register(c->c.world()==world && c.x()==x+2 && c.y()==y-1 && c.z()==z
                    && c.kind()==kind ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                check(pour("Water",1000,true)==0 && pour("Water",1000,false)==0 && liquid("Lava") && charge()==before,
                    kind+" denial cancels cooling without payment");
            }
        }
        try (var replace=MachinePermissions.register(c->{
            if (c.world()==world && c.x()==x+2 && c.y()==y-1 && c.z()==z && c.kind()==MachinePermissions.Kind.PLACE)
                Fluids.set(world,x+2,y-1,z,"Water_Source",9);
            return MachinePermissions.Decision.PASS;
        })) {
            check(pour("Water",1000,false)==0 && liquid("Water") && charge()==before,
                "a changed liquid invalidates the pour before payment");
        }
        product("Lava","Rock_Stone");
        set("Lava_Source");
        product("Water","Rock_Magma_Cooled");
        set("Water");
        product("Lava","Rock_Stone_Cobble");
        for (var key:new String[]{"Honey","Chocolate"}) if (WorldLiquids.hasSource(key)) {
            set(WorldLiquids.sourceId(key));
            product("Lava",key.equals("Honey") ? "Rock_Calcite" : "Rock_Volcanic");
        }
    }
    private void product(String key,String expected) {
        long before=charge();
        check(pour(key,2700,false)==1000 && Fluids.fluid(world,x+2,y-1,z)==null
            && expected.equals(Blocks.type(world,x+2,y-1,z).getId()) && charge()==before
            && pour(key,1000,false)==0 && charge()==before,"one bucket without a second fee for "+expected);
    }
}
