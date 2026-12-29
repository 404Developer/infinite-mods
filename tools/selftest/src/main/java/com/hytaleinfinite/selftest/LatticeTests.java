package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Engraving;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;
import com.hytaleinfinite.api.signal.SignalInputs;
import java.util.ArrayList;
import java.util.List;

/** Two server processes, one saved network. No inventory, energy or storage mocks. */
record LatticeTests(SelfTest test, World world, int x, int y, int z) {
    private static final String IRON = "Ingredient_Bar_Iron", COPPER = "Ingredient_Bar_Copper";
    private static final String CYAN = "Ingredient_Crystal_Cyan", BLUE = "Ingredient_Crystal_Blue";
    private static final String DRIVE = "Lattice_Item_Cell_1K";
    private static final short ZERO = 0;

    private void put(int dx, int dz, String name) {
        test.place(x+dx,y,z+dz,name.equals("air") ? name : "Lattice_"+name,Direction.UP);
    }

    private Device node(int dx, int dz) { return Device.at(world,x+dx,y,z+dz); }
    private ItemPort port(int dx, int dz) { return ItemLookup.find(world,x+dx,y,z+dz,null); }
    private void check(boolean ok, String label) { test.expect(ok,"Lattice • " + label); }

    private void mount(Device d, int slot, ItemStack item) {
        d.bays().setItemStackForSlot((short) slot,item,false);
        d.changed();
    }

    private String recipe(String name) {
        return MachineRecipes.automatic(BenchType.Crafting).stream().filter(r ->
            r.getPrimaryOutput() != null && ("Lattice_" + name).equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
            .findFirst().orElseThrow().getId();
    }

    private String process(String name) {
        return MachineRecipes.automatic(BenchType.Processing).stream().filter(r ->
            r.getPrimaryOutput() != null && ("Lattice_" + name).equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
            .findFirst().orElseThrow().getId();
    }

    private void install(int dx, String id) {
        var terminal = node(20,10);
        mount(terminal,0,new ItemStack("Lattice_Blank_Pattern"));
        var target = node(dx,10);
        check(Crafting.encode(terminal,id) && Containers.move(terminal.result(),ZERO,target.bays(),
            (short)Containers.stacks(target.bays()).size(),1)==1, "installed " + id);
        target.changed();
    }

    private void cutaway(String kind, double height, int bodyX, int bodyZ, int openX, int openZ) {
        var block = BlockType.getAssetMap().getAsset("Lattice_" + kind);
        var shape = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        for (var front : List.of(Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST)) {
            var rotation = java.util.Arrays.stream(RotationTuple.VALUES).filter(r ->
                Direction.of(Blocks.rotate(r,0,1,0)) == Direction.UP && Direction.of(Blocks.rotate(r,0,0,1)) == front)
                .findFirst().orElseThrow();
            var turned = shape.get(rotation.index());
            var boxes = turned.hasDetailBoxes() ? turned.getDetailBoxes() : new com.hypixel.hytale.math.shape.Box[]{turned.getBoundingBox()};
            var inside = Blocks.rotate(rotation,bodyX,0,bodyZ);
            var clear = Blocks.rotate(rotation,openX,0,openZ);
            check(block.getInteractionHitboxTypeIndex() == block.getHitboxTypeIndex()
                && java.util.Arrays.stream(boxes).anyMatch(b -> b.containsPosition(.5+inside.x/32.,height/32.,.5+inside.z/32.))
                && java.util.Arrays.stream(boxes).noneMatch(b -> b.containsPosition(.5+clear.x/32.,height/32.,.5+clear.z/32.)),
                kind + " keeps its hardware solid and its opening clear facing " + front + " at height " + height);
        }
    }

    private LatticeDeliveryTests delivery() { return new LatticeDeliveryTests(test,world,x+15,y-16,z+3); }
    private List<LatticeLockTests> locks() {
        return List.of(new LatticeLockTests(test,world,x+4,y-16,z+2,false,true,false),
            new LatticeLockTests(test,world,x+4,y-16,z+5,true,true,true),
            new LatticeLockTests(test,world,x+4,y-16,z+23,false,false,false),
            new LatticeLockTests(test,world,x+4,y-16,z+26,true,false,false),
            new LatticeLockTests(test,world,x+12,y-25,z+3,false,true,true),
            new LatticeLockTests(test,world,x+12,y-25,z+6,true,true,false));
    }
    private LatticeTunnelStockTests tunnelStock() { return new LatticeTunnelStockTests(test,world,x+4,y-18,z+21); }
    private LatticeTunnelTests tunnels() { return new LatticeTunnelTests(test,world,x+11,y-18,z+12); }
    private LatticeSwitchTests switches() { return new LatticeSwitchTests(test,world,x+20,y-14,z+26); }
    private LatticeSocketTests sockets() { return new LatticeSocketTests(test,world,x+14,y-14,z+21); }
    private LatticeWearTests wear() { return new LatticeWearTests(test,world,x+6,y-14,z+24); }
    private LatticeEmitterTests emitters() { return new LatticeEmitterTests(test,world,x+2,y-8,z+2); }
    private LatticeRefineryTests refinery() { return new LatticeRefineryTests(test,world,x+17,y-8,z+6); }
    private LatticeLiquidTests liquids() { return new LatticeLiquidTests(test,world,x+2,y-8,z+27); }
    private LatticeCondenserTests condensers() { return new LatticeCondenserTests(test,world,x+8,y-21,z+14); }
    private LatticeReturnTests returns() { return new LatticeReturnTests(test,world,x+5,y-25,z+27); }
    private LatticeRestockTests restock() { return new LatticeRestockTests(test,world,x+17,y-25,z+20); }
    private LatticeRepairTests repairs() { return new LatticeRepairTests(test,world,x+14,y-25,z+26); }
    private LatticeMultiBusTests sharedStores() { return new LatticeMultiBusTests(test,world,x+3,y-25,z+21); }
    private LatticeRackTests racks() { return new LatticeRackTests(test,world,x+3,y-21,z+20); }
    private LatticeMemoryTests memory() { return new LatticeMemoryTests(test,world,x+13,y-21,z+20); }
    private LatticePowerCargoTests powerCargo() { return new LatticePowerCargoTests(test,world,x+53,y+88,z+22); }
    private LatticeWideMeterTests meters64() { return new LatticeWideMeterTests(test,world,x+37,y+81,z+9); }
    private LatticeLavaFuelTests lava() { return new LatticeLavaFuelTests(test,world,x+37,y+78,z+20); }
    private LatticeFuelTests fuel() { return new LatticeFuelTests(test,world,x+2,y-21,z+24); }
    private LatticeAssemblyTests assembly() { return new LatticeAssemblyTests(test,world,x+16,y+3,z+26); }
    private LatticeProcessTests custom() { return new LatticeProcessTests(test,world,x+10,y+3,z+20); }
    private LatticeProviderTests providers() { return new LatticeProviderTests(test,world,x+2,y+3,z+25); }
    private LatticeIOTests io() { return new LatticeIOTests(test,world,x+11,y+3,z+25); }
    private void linked(PretendPlayer visitor,boolean resume,Runnable done) {
        // Run after the other fixtures have finished rebuilding their networks.
        var rings=new LatticeWorldTests(test,world,x+23,y+3,z+18,visitor);
        var broken=new LatticeSplitOrderTests(test,world,x+24,y+47,z+9,true);
        new LatticeSplitOrderTests(test,world,x+24,y+51,z+9).run(resume,
            ()->broken.run(resume,()->rings.start(resume,done)));
    }
    private LatticeCargoTests cargo() { return new LatticeCargoTests(test,world,x+3,y-8,z+19); }
    private LatticeChannelTests channels() { return new LatticeChannelTests(test,world,x+2,y-8,z+10); }
    private LatticeGridTests matrix() { return new LatticeGridTests(test,world,x+10,y-8,z+7); }
    private LatticeResearchTests researcher() { return new LatticeResearchTests(test,world,x+23,y-6,z+13); }
    private LatticeJobTests orders() { return new LatticeJobTests(test,world,x+9,y-8,z+18); }
    private LatticeMediaTests media() { return new LatticeMediaTests(test,world,x+2,y-4,z+18); }
    private LatticeStockTests stocking() { return new LatticeStockTests(test,world,x+18,y-5,z+25); }
    private LatticeRoutingTests routing() { return new LatticeRoutingTests(test,world,x+6,y-4,z+25); }
    private LatticeBusTests bus() { return new LatticeBusTests(test,world,x+19,y-4,z+18); }
    private LatticeBridgeTests bridge() { return new LatticeBridgeTests(test,world,x+5,y-4,z+8); }
    private LatticeToolTests tools() { return new LatticeToolTests(test,world,x+2,y+3,z+7); }
    private LatticePocketTests pocket() { return new LatticePocketTests(test,world,x+22,y-8,z+19); }
    private LatticeSpaceTests space() { return new LatticeSpaceTests(test,world,x+17,y+1,z); }

    void run(boolean resume, Runnable finish) {
        // Request the remote CPU room during setup. The split-order trial
        // still pins it on its own world thread and checks the original deadline.
        var remote=com.hypixel.hytale.server.core.universe.Universe.get().getWorld("farshore");
        if (remote!=null) remote.getChunkStore().getChunkSectionReferenceAtBlockAsync(x+24,y+51,z+9);
        // The main line can finish before the separate world has expired its
        // second reservation. Join these fixtures before saving or shutting down.
        boolean[] completed={false,resume,resume,false,false,false,resume,resume,false,false,false,false,resume,false,resume,resume,false,false,false,resume,resume,false,false,false,false,false,false,false,resume,resume,resume,false,false,false,false,resume,false,false,false,false,false};
        java.util.function.BooleanSupplier all=()->{
            for (boolean ready:completed) if (!ready) return false;
            return true;
        };
        Runnable done=()->test.when(all,180*world.getTps(),()->{
            test.expect(all.getAsBoolean(),"Lattice workshop • paid head, hall, covers, spatial serials, power cargo and link interruptions settled");
            finish.run();
        });
        new LatticeFieldTests(test,world,x+3,y+40,z+3).run(resume,()->{
            new LatticePrismRepairTests(test,world,x+5,y+96,z+12,()->completed[17]=true).run(resume);
            new LatticeChargerLightsTests(test,world,x+2,y+78,z+23,()->completed[18]=true).run(resume);
        });
        var hallSection=PeerWorld.prepare(world,x+32,y+94,z,()->true);
        test.when(hallSection::isDone,150,()->{
            if (!test.expect(!hallSection.isCompletedExceptionally() && hallSection.getNow(false),
                "Lattice hall • factory floor loaded")) {
                java.util.Arrays.fill(completed,true);
                return;
            }
            new LatticeMeterTests(test,world,x+45,y+95,z+26).run(resume,()->completed[21]=true);
            new LatticeProviderPrefsTests(test,world,x+34,y+86,z+19).run(resume,()->completed[8]=true);
            new LatticeLayoutTests(test,world,x+34,y+93,z+28).run(resume,()->completed[9]=true);
            new LatticeStoreViewTests(test,world,x+34,y+89,z+28).run(resume,()->completed[10]=true);
            new LatticeIOFaceTests(test,world,x+44,y+80,z+19).run(resume,()->completed[11]=true);
            if (!resume) new LatticeChestFaceTests(test,world,x+48,y+79,z+25).run(()->completed[12]=true);
            new LatticeTouchscreenTests(test,world,x+44,y+76,z+27).run(resume,()->completed[13]=true);
            if (!resume) new LatticeCellGaugeTests(test,world,x+40,y+71,z+25).run(()->completed[14]=true);
            if (!resume) new LatticeChargeRateTests(test,world,x+37,y+73,z+19).run(()->completed[15]=true);
            if (!resume) lava().run(()->completed[19]=true);
            if (!resume) meters64().build(()->completed[20]=true);
            new LatticeCrankRecipeTests(test,world,x+37,y+75,z+20).run(resume,()->completed[16]=true);
            new LatticeChargerReserveTests(test,world,x+37,y+75,z+15).run(resume,()->completed[22]=true);
            new LatticeCableTurnTests(test,world,x+40,y+75,z+10).run(resume);
            new LatticePowerFaceTests(test,world,x+37,y+75,z+10).inscriber(resume,()->completed[23]=true);
            new LatticeGeneratorTests(test,world,x+37,y+69,z+10).run(resume,()->completed[24]=true);
            new LatticeEnergyEmitterTests(test,world,x+52,y+69,z+23).run(resume,()->completed[40]=true);
            new LatticeOrderedInputsTests(test,world,x+37,y+69,z+15).run(resume,()->completed[25]=true);
            new LatticePulseArmTests(test,world,x+37,y+70,z+19).run(resume,()->completed[26]=true);
            new LatticeMixedAssemblyTests(test,world,x+54,y+78,z+4,true).run(resume,()->completed[36]=true);
            new LatticeMixedAssemblyTests(test,world,x+54,y+81,z+4,false).run(resume,()->completed[37]=true);
            new LatticePatternPriceTests(test,world,x+54,y+84,z+4).run(resume,()->completed[38]=true);
            new LatticeAcceptorOrderTests(test,world,x+54,y+91,z+4).run(resume,()->completed[39]=true);
            new LatticeLinkedBurstTests(test,world,x+52,y+79,z+14).run(resume,()->completed[31]=true);
            new LatticeParallelInputsTests(test,world,x+52,y+83,z+14).run(resume,()->completed[32]=true);
            new LatticeParallelInputsTests(test,world,x+52,y+83,z+20).strict(resume,()->completed[33]=true);
            new LatticeParallelInputsTests(test,world,x+52,y+87,z+14).byproduct(resume,()->completed[34]=true);
            // Leave an air gap below the spatial port at y+88, z+21.
            if (!resume) new LatticeParallelInputsTests(test,world,x+52,y+85,z+20).competing(()->completed[35]=true);
            new LatticeLinkedPriorityTests(test,world,x+52,y+74,z+14).run(resume,()->completed[27]=true);
            var serial=new LatticeSerialTests(test,world,x+35,y+83,z+15);
            if (resume) serial.resume(()->completed[5]=true);
            else serial.visit(()->completed[5]=true);
            powerCargo().run(resume,()->completed[4]=true);
            new LatticeFinishTests(test,world,x+36,y+98,z+24).reload(resume,()->completed[3]=true);
            new LatticePaidHeadTests(test,world,x+36,y+98,z+5).run(resume,()->completed[0]=true);
            if (!resume) {
                new LatticeAssemblyTurnTests(test,world,x+52,y+70,z+5,true).run(()->completed[29]=true);
                new LatticeAssemblyTurnTests(test,world,x+52,y+74,z+5,false).run(()->completed[30]=true);
                new LatticeProviderTurnTests(test,world,x+52,y+70,z+14).run(()->completed[28]=true);
                new LatticeLinkedProviderTests(test,world,x+44,y+88,z+24).run(()->completed[7]=true);
                new LatticeSharedTankTests(test,world,x+37,y+90,z+8).visit(()->completed[6]=true);
                new LatticeHallTests(test,world,x+45,y+94,z+14).visit(()->completed[1]=true);
                new LatticeLinkLossTests(test,world,x+54,y+86,z+7).run(()->completed[2]=true);
            }
        });
        new LatticeRelayTests(test,world,x+1,y+28,z-1).run(resume,()->{
            new LatticeVaultTests(test,world,x+17,y+24,z+2,false).run(resume);
            new LatticeVaultTests(test,world,x+17,y+24,z+16,true).run(resume);
            new LatticeParallelTests(test,world,x+5,y+24,z+20,false).run(resume);
            new LatticeParallelTests(test,world,x+5,y+24,z+26,true).run(resume);
            new LatticeMountedTests(test,world,x+5,y+31,z+21).run(resume);
            new LatticeChestTests(test,world,x+3,y+23,z+15).run(resume);
            new LatticeRangeTests(test,world,x+5,y+24,z+7).run(resume);
        });
        if (resume) {
            new LatticeThemeTests(test).restore();
            new LatticeCommandTests(test).restore(()->reopen(done));
            return;
        }
        LatticeQuantityTests.run(test);
        LatticeCompassTests.movement(test);
        new LatticeBlastTests(test,world,x+4,y-23,z+6).build();
        new LatticeDispenserTests(test,world,x+4,y-14,z+5).build();
        wear().build();
        sockets().build();
        switches().build();
        tunnels().build();
        tunnelStock().build();
        locks().forEach(LatticeLockTests::build);
        delivery().build();
        new LatticeFacadeTests(test,world,x+3,y-15,z+8).build();
        new LatticePlaneTests(test,world,x+4,y-11,z+4).build();
        space().build();
        pocket().build();
        tools().build();
        bridge().build();
        bus().build();
        routing().build();
        stocking().build();
        media().build();
        io().build();
        providers().build();
        custom().build();
        liquids().build();
        refinery().build();
        emitters().build();
        assembly().build();
        fuel().build();
        condensers().build();
        racks().build();
        sharedStores().build();
        repairs().build();
        restock().build();
        returns().build();
        new LatticeEnergyTests(test,world,x+10,y-21,z+27).build();
        orders().build();
        researcher().build();
        matrix().build();
        channels().build();
        cargo().build();
        String[] patternRig={"Creative_Energy_Cell","Drive","Pattern_Terminal","Pattern_Provider",
            "Assembler","Crafting_Storage_1K","Crafting_Terminal","Interface"};
        for (int j=0;j<patternRig.length;j++) test.place(x+j,y+3,z+13,"Lattice_"+patternRig[j],Direction.UP);
        // One 1×2×3 CPU, with two storage blocks and its own coprocessor.
        test.place(x+5,y+3,z+14,"Lattice_Crafting_Storage_4K",Direction.UP);
        test.place(x+5,y+3,z+15,"Lattice_Crafting_Monitor",Direction.UP);
        for (int i=0;i<3;i++) test.place(x+5,y+2,z+13+i,
            i==1 ? "Lattice_Crafting_Accelerator" : "Lattice_Crafting_Unit",Direction.UP);
        test.place(x+10,y+3,z+13,"Lattice_Crafting_Storage_16K",Direction.UP);
        test.place(x+10,y+3,z+14,"Lattice_Crafting_Accelerator",Direction.UP);
        test.place(x+10,y+2,z+14,"Lattice_Crafting_Unit",Direction.UP);
        test.place(x+11,y+3,z+13,"Lattice_Creative_Energy_Cell",Direction.UP);
        new LatticeNatureTests(test,world,x+5,y,z+17).run();
        put(23,18,"Creative_Energy_Cell");
        test.place(x+24,y,z+18,"Lattice_Growth_Accelerator",Direction.WEST);
        put(25,18,"Flawless_Budding_Prism");
        new LatticeVisualStateTests(test).run();
        cutaway("Charger",15,0,5,14,10);
        cutaway("Inscriber",16,0,4,14,11);
        cutaway("Assembler",12,11,-2,0,6);
        cutaway("Assembler",21,0,6,0,14);
        cutaway("Assembler",4.5,14,10,14,12);
        cutaway("Crafting_Monitor",6,0,-4,7,-4);
        cutaway("Crafting_Monitor",14,10,2,10,7);
        cutaway("Crafting_Monitor",28,10,-1,10,4);
        cutaway("Resonance_Generator",15,9,4,5,4);
        cutaway("Vibration_Chamber",15,0,9,13,11);
        cutaway("Vibration_Chamber",22.25,6,12,10,12);
        cutaway("Resonance_Generator",21.5,0,4,5,4);
        cutaway("Resonance_Generator",8.5,0,4,5,4);
        cutaway("Crank",23,-5,14,6,14);
        cutaway("Wireless_Access_Point",27,7,-4,0,-4);
        put(26,14,"Sky_Stone_Chest");
        put(27,14,"Smooth_Sky_Stone_Chest");
        put(28,14,"Sky_Stone_Tank");
        put(29,14,"Light_Detector");
        test.place(x+29,y+1,z+14,"Lattice_Radiant_Glass",Direction.UP);
        String[] trunk={"Network_Tunnel","Creative_Energy_Cell","Interface","Network_Tunnel","Light_Tunnel","Light_Tunnel"};
        for (int i=0;i<trunk.length;i++) put(24+i,22,trunk[i]);
        test.place(x+28,y-1,z+22,"Lattice_Radiant_Glass",Direction.UP);
        test.place(x+22,y-1,z+22,"Lattice_Creative_Energy_Cell",Direction.UP);
        test.place(x+23,y-1,z+22,"Lattice_Controller",Direction.UP);
        test.place(x+24,y-1,z+22,"Lattice_Smart_Dense_Cable",Direction.UP);
        test.place(x+24,y-2,z+22,"Lattice_Drive",Direction.UP);
        test.place(x+27,y-1,z+22,"Lattice_Interface",Direction.UP);
        put(10,28,"Creative_Energy_Cell");
        put(11,28,"Inscriber");
        put(12,28,"Sky_Stone_Chest");
        put(2,28,"Creative_Energy_Cell");
        for (int i=3;i<=6;i++) put(i,28,"Inscriber");
        put(25,28,"Creative_Energy_Cell");
        put(26,28,"Drive");
        put(27,28,"Interface");
        put(28,28,"Import_Bus");
        put(29,28,"Export_Bus");
        test.place(x+28,y-1,z+28,"Lattice_Sky_Stone_Chest",Direction.UP);
        test.place(x+29,y-1,z+28,"Lattice_Sky_Stone_Chest",Direction.UP);
        put(21,26,"Cell_Workbench");
        put(22,26,"Creative_Energy_Cell");
        put(23,26,"Drive");
        put(24,26,"Interface");
        put(25,26,"Terminal");
        put(27,26,"Creative_Energy_Cell");
        put(28,26,"Drive");
        put(29,26,"Interface");
        put(0,0,"Controller");
        put(-1,0,"Energy_Acceptor");
        for (int i=1; i<=10; i++) put(i,0,"Smart_Dense_Cable");
        String[] parts = {"Drive","Interface","Crafting_Terminal","Pattern_Terminal","Pattern_Provider",
            "Assembler","Crafting_Storage_1K","Level_Emitter","Charger","Inscriber"};
        for (int i=0; i<parts.length; i++) put(i+1,1,parts[i]);
        put(11,0,"Wireless_Access_Point");
        put(12,0,"IO_Port");
        put(0,4,"Creative_Energy_Cell");
        for (int i=1; i<=9; i++) put(i,4,"Interface");
        String[] job = {"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal",
            "Pattern_Provider","Crafting_Terminal","Crafting_Storage_1K"};
        for (int i=0; i<job.length; i++) put(14+i,4,job[i]);
        test.place(x+18,y-1,z+4,"Circuitry_Pulverizer",Direction.UP);
        String[] refill = {"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal",
            "Pattern_Provider","Assembler","Crafting_Storage_1K","Export_Bus"};
        for (int i=0; i<refill.length; i++) put(24,i+4,refill[i]);
        test.place(x+24,y-1,z+11,"Kinetic_Item_Vault",Direction.UP);
        put(25,6,"Import_Bus");
        put(26,6,"Sky_Stone_Tank");
        put(25,11,"Sky_Stone_Tank");
        put(0,7,"Controller");
        put(1,7,"Glass_Cable");
        put(2,7,"Controller");
        put(0,10,"Creative_Energy_Cell");
        put(1,10,"Controller");
        put(2,10,"Covered_Cable");
        for (int i=3; i<=11; i++) put(i,10,"Interface");
        String[] workshop = {"Creative_Energy_Cell","Pattern_Provider","Pattern_Provider","Pattern_Provider",
            "Pattern_Provider","Drive","Interface","Pattern_Terminal","Crafting_Terminal","Crafting_Storage_4K"};
        for (int i=0; i<workshop.length; i++) put(i+13,10,workshop[i]);
        put(18,9,"Controller");
        put(19,9,"Controller");
        put(18,11,"Assembler");
        for (int dx=14; dx<=17; dx++) test.place(x+dx,y-1,z+10,
            dx==14 ? "Lattice_Charger" : "Lattice_Inscriber", Direction.UP);
        put(0,14,"Creative_Energy_Cell");
        put(1,14,"Drive");
        put(2,14,"Import_Bus");
        put(3,14,"Export_Bus");
        put(4,14,"Fluid_Import_Bus");
        put(5,14,"Fluid_Export_Bus");
        put(6,14,"Interface");
        put(7,14,"IO_Port");
        test.place(x+2,y-1,z+14,"Kinetic_Item_Vault", Direction.UP);
        test.place(x+3,y-1,z+14,"Circuitry_Bulk_Store", Direction.UP);
        test.place(x+4,y-1,z+14,"Kinetic_Fluid_Tank",Direction.UP);
        test.place(x+5,y-1,z+14,"Circuitry_Fluid_Tank",Direction.UP);
        put(14,14,"Creative_Energy_Cell");
        for (int i=0; i<8; i++) put(i+15,14, List.of("Item","Fluid","Signal","Power").get(i / 2) + "_Tunnel");
        for (int i=0; i<2; i++) {
            test.place(x+15+i,y-1,z+14,"Kinetic_Item_Vault",Direction.UP);
            test.place(x+17+i,y-1,z+14,i==0 ? "Kinetic_Fluid_Tank" : "Circuitry_Fluid_Tank",Direction.UP);
        }
        test.place(x+19,y-1,z+14,"Signals_Constant",Direction.UP);
        test.place(x+21,y-1,z+14,"Circuitry_Battery",Direction.UP);
        test.place(x+22,y-1,z+14,"Circuitry_Battery",Direction.UP);
        put(14,18,"Energy_Acceptor");
        put(15,18,"Energy_Cell");
        put(16,18,"Interface");
        put(17,18,"Storage_Bus");
        test.place(x+17,y-1,z+18,"Kinetic_Item_Vault",Direction.UP);
        put(0,18,"Creative_Energy_Cell");
        put(1,18,"Inverted_Toggle_Bus");
        put(2,18,"Terminal");
        test.place(x+1,y,z+19,"Signals_Constant",Direction.UP);
        put(14,22,"Creative_Energy_Cell");
        put(15,22,"Drive");
        put(16,22,"Interface");
        put(17,22,"Formation_Plane");
        put(18,22,"Annihilation_Plane");
        put(19,22,"Crank");
        put(20,22,"Formation_Plane");
        for (int dx=17; dx<=20; dx++) test.place(x+dx,y-2,z+22,"Rock_Stone",Direction.UP);
        put(0,22,"Creative_Energy_Cell");
        put(1,22,"Quantum_Link");
        put(10,22,"Quantum_Link");
        put(11,22,"Terminal");
        String[] pair = {"Resonance_Generator","Controller","Drive","Interface","Power_Fibre","Power_Fibre",
            "Interface","Drive","Controller","Resonance_Generator","Conversion_Monitor"};
        for (int i=0; i<pair.length; i++) put(i,26,pair[i]);
        put(11,26,"Wireless_Access_Point");
        put(14,26,"Condenser");
        put(16,26,"Condenser");
        put(18,26,"Condenser");
        // Let both cable tints settle before testing channel allocation on the other fixtures.
        test.later(5+Math.max(8,world.getTps()*2/5), () -> {
            check(!node(1,1).online(), "unpowered drive stays offline");
            check(!node(1,4).online(), "ninth device trips an ad-hoc network");
            check(!node(1,7).online(), "separated controllers conflict");
            check(node(10,10).online() && !node(11,10).online() && node(2,10).channels()==8,
                "the ninth downstream interface does not fit through a normal cable");
            var socket = EnergyLookup.find(world,x,y,z,null);
            check(socket != null && socket.insert(16000,true)==16000 && socket.getAmount()==0
                && socket.insert(16000,false)==16000,"shared energy accepts a simulated then real deposit");
            BlockSides.nextEnergy(world,x+21,y-1,z+14,Direction.UP);
            Batteries.at(world,x+21,y-1,z+14).setEnergy(123);
            EnergyLookup.find(world,x+14,y,z+18,null).insert(8000,false);
            node(17,18).configure(Direction.DOWN,new ItemStack(COPPER),0,0);
            for (int i=0; i<8; i++) node(15+i,14).configure(Direction.DOWN,null,13,i % 2);
            ItemLookup.find(world,x+15,y-1,z+14,null).insert(new ItemStack(IRON,31),false);
            FluidLookup.find(world,x+17,y-1,z+14,null).insert("Water",1753,false);
            mount(node(1,14),0,new ItemStack(DRIVE));
            mount(node(1,14),1,new ItemStack("Lattice_Fluid_Cell_1K"));
            node(7,14).access(0,false); // Release a partial fill once no stock is left.
            node(7,14).configure(Direction.UP,null,0,1);
            var from = ItemLookup.find(world,x+2,y-1,z+14,Direction.UP);
            check(from != null && from.insert(new ItemStack(COPPER,17),false)==17, "Kinetic vault accepts test load");
            var tank = FluidLookup.find(world,x+4,y-1,z+14,Direction.UP);
            check(tank != null && tank.insert("Water",1300,false)==1300, "Kinetic tank accepts test load");
            node(2,14).adaptiveTransfers(false);
            node(3,14).adaptiveTransfers(false);
            node(3,14).configure(Direction.DOWN,new ItemStack(COPPER),0,0);
            check(SignalInputs.level(world,x+1,y,z+18)==15 && !node(2,18).online(),"a signal disconnects a full inverted toggle bus");
            check(port(26,14).insert(new ItemStack(IRON,37),false)==37
                && port(27,14).insert(new ItemStack(COPPER,15),false)==15,"unpowered chests use standard Hytale inventories");
            var sky=FluidLookup.find(world,x+28,y,z+14,Direction.NORTH);
            check(sky.insert("Water",18000,true)==16000 && sky.amount()==0
                && sky.insert("Water",17500,false)==16000 && sky.insert("Lava",10,false)==0
                && sky.extract("Water",3300,false)==3300,"Sky Stone tank handles volume, fluid and simulated transfer");
            check(node(29,14).signal()==15,"Light Detector reads the lamp directly above ("+node(29,14).signal()+")");
            mount(Device.at(world,x+24,y-2,z+22),0,new ItemStack(DRIVE));
            check(!Device.at(world,x+27,y-1,z+22).online(),"unpaired tunnel cannot transport channels");
            node(24,22).configure(Direction.DOWN,null,4,0);
            node(27,22).configure(Direction.DOWN,null,4,1);
            node(28,22).configure(Direction.DOWN,null,4,0);
            node(29,22).configure(Direction.DOWN,null,4,1);
            put(1,19,"air");
            check(!node(11,22).online(),"a link with no frequency transmits nothing");
            node(1,22).configure(Direction.UP,null,7,0);
            node(10,22).configure(Direction.UP,null,7,0);
            put(9,4,"air");
            mount(node(1,1),0,new ItemStack(DRIVE));
            mount(node(1,1),1,new ItemStack("Lattice_Fluid_Cell_1K"));
            space().drop();
            test.later(12, () -> exercise(done));
        });
    }

    private void cartridges() {
        mount(node(26,28),0,new ItemStack(DRIVE));
        var inbound=node(28,28);
        int total=0;
        boolean limits=inbound.card().getCapacity()==5;
        for (short level=0;level<=5;level++) {
            if (level>0) inbound.card().setItemStackForSlot((short)(level-1),new ItemStack("Lattice_Capacity_Card"),false);
            int max=18+level*9;
            while (total<max && inbound.addSample(new ItemStack(IRON).withMetadata(ItemEnergy.KEY,(long)total))) total++;
            limits&=total==max && !inbound.addSample(new ItemStack(COPPER));
        }
        check(limits,"18 base filters and each additional row to 63 ("+total+")");
        inbound.configure(Direction.DOWN,null,0,0);
        inbound.card().clear();
        inbound.card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Capacity_Card"),false);
        inbound.card().setItemStackForSlot((short)1,new ItemStack("Lattice_Speed_Card"),false);
        inbound.card().setItemStackForSlot((short)2,new ItemStack("Lattice_Speed_Card"),false);
        check(inbound.addSample(new ItemStack(COPPER)) && inbound.addSample(new ItemStack(IRON))
            && !inbound.addSample(new ItemStack(IRON)), "capacity accepts two different filters without duplicates");
        var from=ItemLookup.find(world,x+28,y-1,z+28,Direction.UP);
        for (String id:List.of(CYAN,COPPER,IRON)) from.insert(new ItemStack(id,8),false);
        var out=node(29,28);
        out.card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Signal_Card"),false);
        out.card().setItemStackForSlot((short)1,new ItemStack("Lattice_Speed_Card"),false);
        out.configure(Direction.DOWN,new ItemStack(IRON),0,3);
        port(27,28).insert(new ItemStack(IRON,20),false);
        test.place(x+29,y+1,z+28,"Signals_Constant",Direction.UP);
        var bench=node(21,26);
        var rack=node(23,26);
        var port=port(24,26);
        mount(bench,0,new ItemStack(DRIVE));
        var burn=new ItemStack("Lattice_Void_Card");
        var equal=new ItemStack("Lattice_Equal_Distribution_Card");
        bench.card().setItemStackForSlot(ZERO,burn,false);
        check(CellWorkbench.apply(bench).equals("Upgrade installed") && bench.card().isEmpty()
            && CellWorkbench.remove(bench,burn,true).equals("Card returned to tray"),
            "an unpartitioned cell accepts a removable overflow card");
        bench.card().clear();
        for (String id:List.of(IRON,COPPER)) {
            bench.configure(Direction.UP,new ItemStack(id),0,0);
            check(CellWorkbench.apply(bench).endsWith("filters saved"),"cell workbench adds "+id);
        }
        bench.card().setItemStackForSlot(ZERO,equal,false);
        check(CellWorkbench.apply(bench).equals("Upgrade installed") && Containers.move(bench.bays(),ZERO,rack.bays(),ZERO,1)==1,
            "equal distribution travels in the cell");
        check(port.insert(new ItemStack(IRON,4100),true)==4032 && count(port,IRON)==0
            && port.insert(new ItemStack(IRON,4100),false)==4032 && port.insert(new ItemStack(IRON,10),false)==0
            && port.insert(new ItemStack(COPPER,3),false)==3 && port.insert(new ItemStack(CYAN),false)==0,
            "two filters share 8064 units equally and a third key is rejected");
        Containers.move(rack.bays(),ZERO,bench.bays(),ZERO,1);
        bench.card().setItemStackForSlot(ZERO,burn,false);
        check(CellWorkbench.apply(bench).equals("Upgrade installed") && ItemStack.isEmpty(bench.card().getItemStack(ZERO))
            && CellWorkbench.remove(bench,burn,true).equals("Card returned to tray")
            && CellWorkbench.apply(bench).equals("Upgrade installed"),"overflow upgrade is recoverable and can be refitted");
        Containers.move(bench.bays(),ZERO,rack.bays(),ZERO,1);
        check(port.insert(new ItemStack(IRON,11),false)==11 && port.insert(new ItemStack(CYAN),false)==0
            && port.insert(new ItemStack(COPPER,6),false)==6,"only configured overflow is destroyed");
        mount(bench,0,new ItemStack("Lattice_View_Cell"));
        bench.configure(Direction.DOWN,new ItemStack(COPPER),0,0);
        check(CellWorkbench.apply(bench).startsWith("1 filter")
            && Containers.move(bench.bays(),ZERO,node(25,26).bays(),ZERO,1)==1,"View Cell installed");
        mount(bench,0,new ItemStack("Lattice_Creative_Cell"));
        var water=FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),"Water");
        for (var key:List.of(new ItemStack(CYAN),water)) {
            bench.configure(Direction.DOWN,key,0,0);
            check(CellWorkbench.apply(bench).endsWith("filters saved"),"creative supply for " + key.getItemId());
        }
        Containers.move(bench.bays(),ZERO,node(28,26).bays(),ZERO,1);
        bench.changed();
        rack.changed();
        node(25,26).changed();
        node(28,26).changed();
        var unlimited=port(29,26);
        var waterPort=FluidLookup.find(world,x+29,y,z+26,null);
        check(unlimited.insert(new ItemStack(CYAN,3),false)==3 && unlimited.insert(new ItemStack(IRON),false)==0
            && unlimited.extract(5,s->s.getItemId().equals(CYAN),false).getQuantity()==5 && count(unlimited,CYAN)>5
            && waterPort.extract("Water",16000,false)==16000 && waterPort.amount()==Integer.MAX_VALUE,
            "creative cell only supplies and consumes selected items and fluids");
    }

    private void specialisedPatterns() {
        var encoder=nodeAtHeight(2);
        var provider=nodeAtHeight(3);
        var user=nodeAtHeight(6);
        var stored=nodeAtHeight(7).port(Direction.UP);
        mount(nodeAtHeight(1),0,new ItemStack(DRIVE));
        var cut=recipe("Prism_Block_Slab");
        var forge=MachineRecipes.automatic(BenchType.Crafting).stream()
            .filter(r->r.getPrimaryOutput()!=null && "Lattice_Phase_Sword".equals(r.getPrimaryOutput().getItemId()))
            .filter(r->MachineRecipes.ingredients(r).stream().anyMatch(q->"Lattice_Prism_Sword".equals(q.getItemId())))
            .findFirst().orElseThrow().getId();
        mount(encoder,0,new ItemStack("Lattice_Blank_Pattern"));
        check(Crafting.encode(encoder,cut) && encoder.result().getItemStack(ZERO).getItemId().equals("Lattice_Stonecutting_Pattern"),
            "masonry recipe produces a cutting pattern");
        check(Containers.move(encoder.result(),ZERO,encoder.bays(),ZERO,1)==1 && Crafting.encode(encoder,forge)
            && encoder.result().getItemStack(ZERO).getItemId().equals("Lattice_Smithing_Pattern"),
            "rewrite the same pattern for a Phase refit");
        check(Containers.move(encoder.result(),ZERO,encoder.bays(),ZERO,1)==1 && Crafting.erase(encoder)
            && encoder.result().getItemStack(ZERO).isStackableWith(new ItemStack("Lattice_Blank_Pattern"))
            && !Crafting.erase(encoder), "erase returns exactly one clean blank");
        Containers.move(encoder.result(),ZERO,encoder.bays(),ZERO,1);
        check(Crafting.encode(encoder,forge) && Containers.move(encoder.result(),ZERO,provider.bays(),ZERO,1)==1,
            "provider accepts smithing pattern");
        mount(encoder,0,new ItemStack("Lattice_Blank_Pattern"));
        check(Crafting.encode(encoder,cut) && Containers.move(encoder.result(),ZERO,provider.bays(),(short)1,1)==1,
            "provider accepts cutting pattern");
        stored.insert(new ItemStack("Lattice_Prism_Sword"),false);
        stored.insert(new ItemStack("Lattice_Phase_Template"),false);
        stored.insert(new ItemStack("Lattice_Phase_Crystal",2),false);
        stored.insert(new ItemStack("Lattice_Prism_Block",2),false);
        var cpu=nodeAtHeight(5);
        check(cpu.craftingMemory()==5120 && cpu.craftingThreads()==2 && cpu.channels()==6,
            "six CPU blocks share one channel and pool 5K ("+cpu.craftingMemory()+", "+cpu.channels()+")");
        check(!nodeAtHeight(10).online() && nodeAtHeight(10).craftingMemory()==0,
            "incomplete L-shaped CPU cannot take a job");
        cpu.requests(2);
        check(!Crafting.request(user,forge,1).startsWith("Queued"),"automation-only CPU rejects player jobs");
        cpu.requests(1);
        check(Crafting.request(user,forge,1).startsWith("Queued"),"queue a Phase refit");
        check(!Crafting.request(user,cut,1).startsWith("Queued"),"one CPU handles exactly one job");
        test.when(()->cpu.pending()==0,80,()->{
            check(count(stored,"Lattice_Phase_Sword")==1 && count(stored,"Lattice_Prism_Sword")==0
                && count(stored,"Lattice_Phase_Template")==0 && count(stored,"Lattice_Phase_Crystal")==0,
                "assembler consumes template, tool and both crystals exactly once ("+nodeAtHeight(5).status()+")");
            check(Crafting.request(user,cut,1).startsWith("Queued"),"queue a slab cut");
            test.when(()->cpu.pending()==0,80,()->{
                check(count(stored,"Lattice_Prism_Block_Slab")==2 && count(stored,"Lattice_Prism_Block")==1,
                    "cutting returns two slabs for one block");
                var old=new ItemStack("Lattice_Encoded_Pattern").withMetadata(new com.hypixel.hytale.codec.KeyedCodec<>(
                    "LatticeRecipe",com.hypixel.hytale.codec.Codec.STRING),cut);
                mount(provider,1,old);
                check(Crafting.request(user,cut,1).startsWith("Queued"),"old generic pattern can still cut");
                test.when(()->cpu.pending()==0,80,()->{
                    check(count(stored,"Lattice_Prism_Block_Slab")==4 && count(stored,"Lattice_Prism_Block")==0,
                        "legacy provider completes a second cut without re-encoding");
                    check(Crafting.request(user,cut,1025).startsWith("Queued"),"pooled storage accepts 1025 batches");
                });
            });
        });
    }

    private Device nodeAtHeight(int dx) { return Device.at(world,x+dx,y+3,z+13); }

    private void exercise(Runnable done) {
        space().save();
        tools().load();
        bus().verify();
        sockets().verify();
        switches().verify();
        tunnels().verify();
        tunnelStock().verify();
        routing().exercise();
        stocking().exercise();
        media().exercise();
        io().enqueue();
        providers().prepare(recipe("Glass_Fibre"));
        custom().issue();
        liquids().issue();
        emitters().start();
        assembly().prepare(recipe("Glass_Fibre"));
        fuel().start();
        orders().enqueue(recipe("Prism"),recipe("Glass_Fibre"),recipe("Prism_Block"));
        specialisedPatterns();
        cartridges();
        for (int i:new int[]{3,4,5,6,11}) LatticePressTests.speed(node(i,28),4);
        LatticePressTests.speed(node(10,1),4);
        node(11,28).configure(Direction.DOWN,null,1,1);
        node(11,28).eject(true);
        var top=ItemLookup.find(world,x+11,y,z+28,Direction.UP);
        var side=ItemLookup.find(world,x+11,y,z+28,Direction.EAST);
        var bottom=ItemLookup.find(world,x+11,y,z+28,Direction.DOWN);
        check(top.insert(new ItemStack("Lattice_Silicon_Press"),false)==1
            && bottom.insert(new ItemStack("Lattice_Silicon_Press"),false)==0
            && count(top,"Lattice_Silicon_Press")==1 && count(side,"Lattice_Silicon_Press")==0
            && ItemStack.isEmpty(bottom.extract(1,s->true,false)),"sided tooling exchange rejects a second identical die");
        check(side.insert(new ItemStack("Lattice_Silicon",8),true)==1 && side.insert(new ItemStack("Lattice_Silicon",8),false)==1
            && side.insert(new ItemStack("Lattice_Silicon"),false)==0,"one-item input limit applies to pipe simulation and insertion");
        for (String family:List.of("Prism","Ember","Phase")) {
            for (String kind:List.of("Sword","Axe","Pickaxe","Hoe","Shovel")) {
                int durability=switch (kind) { case "Axe","Pickaxe" -> 500; case "Hoe" -> 300; default -> 250; };
                var tool=new ItemStack("Lattice_"+family+"_"+kind);
                check(tool.isValid() && tool.getMaxDurability()==durability*(family.equals("Phase")?3:1)
                    && !recipe(family+"_"+kind).isEmpty(),family+" "+kind+" has a recipe and correct durability");
            }
        }
        mount(node(3,28),0,Engraving.press("North"));
        mount(node(3,28),1,new ItemStack(DRIVE));
        mount(node(3,28),2,Engraving.press("Vault"));
        mount(node(4,28),0,new ItemStack("Lattice_Blank_Die"));
        mount(node(4,28),1,new ItemStack("Lattice_Silicon_Press"));
        mount(node(5,28),0,new ItemStack("Lattice_Prism"));
        mount(node(6,28),0,new ItemStack("Lattice_Prism"));
        mount(node(6,28),1,new ItemStack("Lattice_Calculation_Press"));
        mount(node(2,26),0,new ItemStack(DRIVE));
        // Use the transport fixture once its copper has reached the bulk store.
        check(port(6,14).insert(new ItemStack(IRON,39),false)==39
            && port(7,14).insert(new ItemStack(DRIVE),false)==1,"start filling a removable cartridge in the I/O port");
        mount(node(7,26),0,new ItemStack(DRIVE));
        check(node(1,26).online() && node(8,26).online() && node(9,26).status().equals("Standby")
            && node(0,26).status().startsWith("Generating"), "power fibre shares one generator and keeps separate controllers");
        check(port(3,26).insert(new ItemStack(IRON,7),false)==7 && port(6,26).insert(new ItemStack(COPPER,9),false)==9
            && count(port(3,26),COPPER)==0 && count(port(6,26),IRON)==0,"power fibre never bridges item networks");
        // One elected 80 E generator cannot cover both 26 E core grids, the
        // radio (32 E), Conversion Monitor (2 E) and channel hops indefinitely.
        // Charge after testing the shared supply, before the long restart suite.
        var shared=node(8,26).networkEnergy();
        check(shared.insert(12_000,false)>0 || shared.getAmount()>=12_000,
            "charge shared Controllers for the two-boot monitor visit ("+shared.getAmount()+" E)");
        var condenser = port(14,26);
        var pipe = FluidLookup.find(world,x+14,y,z+26,null);
        check(condenser.insert(new ItemStack(IRON),false)==0,"condenser rejects stock without memory");
        mount(node(14,26),0,new ItemStack("Lattice_Memory_1K"));
        check(condenser.insert(new ItemStack(IRON,255),true)==255 && condenser.insert(new ItemStack(IRON,255),false)==255
            && pipe.insert("Water",187,false)==187,"condenser receives items and 62 mB above the first output");
        node(16,26).configure(Direction.DOWN,null,0,1);
        mount(node(16,26),0,new ItemStack("Lattice_Memory_16K"));
        var reservoir = FluidLookup.find(world,x+16,y,z+26,null);
        check(reservoir.insert("Water",32000000,true)==0,"singularity mode needs a large enough component");
        mount(node(16,26),0,new ItemStack("Lattice_Memory_64K"));
        check(reservoir.insert("Water",32000000,false)==32000000,"condenser receives 32000 buckets");
        node(18,26).configure(Direction.DOWN,null,0,2);
        check(port(18,26).insert(new ItemStack(IRON),false)==0,"selecting discard alone never destroys stock");
        mount(node(15,22),0,new ItemStack(DRIVE));
        var planes = port(16,22);
        var rock = new ItemStack("Rock_Stone");
        for (int dx:List.of(17,20)) node(dx,22).access(2,false);
        planes.insert(rock.withQuantity(2),false);
        for (int dx : List.of(17,18,20)) node(dx,22).configure(Direction.DOWN,rock,0,0);
        var claim = MachinePermissions.register(c -> c.world()==world && c.x()==x+20 && c.z()==z+22
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        // Introduce the ore only after both outputs have their filters. An unfiltered
        // insertion plane is otherwise entitled to the freshly mined cobble.
        test.place(x+18,y-1,z+22,"Rock_Stone",Direction.UP);
        var crank = MachineControls.at(Blocks.type(world,x+19,y,z+22));
        check(crank != null && crank.press(world,x+19,y,z+22)
            && EnergyLookup.find(world,x+19,y,z+22,null).getAmount()==160,"Kinetic hand control turns crank");
        var acceptor = EnergyLookup.find(world,x+14,y,z+18,null);
        var battery = EnergyLookup.find(world,x+15,y,z+18,null);
        check(acceptor.getAmount()==0 && battery.getAmount()>7900 && battery.getAmount()<8000
            && acceptor.insert(8000,false)==8000, "surplus fills network battery, leaving the acceptor free");
        var storage = port(16,18);
        var external = ItemLookup.find(world,x+17,y-1,z+18,Direction.UP);
        check(storage.insert(new ItemStack(IRON),false)==0 && storage.insert(new ItemStack(COPPER,24),true)==24
            && count(external,COPPER)==0,"storage bus filter and simulated insertion");
        check(storage.insert(new ItemStack(COPPER,24),false)==24 && count(external,COPPER)==24
            && storage.extract(3,s -> true,false).getQuantity()==3 && count(external,COPPER)==21,
            "storage bus round trip through Kinetic vault with no drive");
        Device drive = node(1,1);
        check(drive.online() && node(1,4).online(), "controller and recovered ad-hoc network online");
        check(Blocks.state(world,x+1,y,z).equals("Join56"), "smart cable has the three actual arms");
        mount(node(15,4),0,new ItemStack(DRIVE));
        var processing = node(17,4);
        mount(processing,0,new ItemStack("Lattice_Blank_Pattern"));
        String processId = "Circuitry_Workshop_Pulverizer_Wheat";
        check(Crafting.encode(processing,processId),"encode an actual Circuitry pulverizer recipe");
        check(processing.result().getItemStack(ZERO).getItemId().equals("Lattice_Processing_Pattern")
            && Containers.move(processing.result(),ZERO,node(18,4).bays(),ZERO,1)==1,"fit processing pattern");
        node(18,4).changed();
        port(16,4).insert(new ItemStack("Circuitry_Packed_Wheat",2),false);
        check(Crafting.request(node(19,4),processId,1).startsWith("Queued"),"external process needs no assembler");
        var access = node(11,0);
        var wireless = Handheld.pair(access,new ItemStack("Lattice_Wireless_Crafting_Terminal"));
        var linked=wireless.getFromMetadataOrNull(com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata.KEYED_CODEC);
        check(linked!=null && linked.getDescription()!=null && com.hytaleinfinite.api.ui.BlockScreen.tooltipLines("en-US",linked.getDescription()).stream().anyMatch(line->line.contains("Linked")),
            "pairing updates the live terminal tooltip");
        check(Handheld.link(world,wireless,x+12,y,z)==access && Handheld.link(world,wireless,x+30,y,z)==null,
            "wireless terminal respects the paired access point range");
        var booster=new ItemStack("Lattice_Wireless_Booster");
        check(booster.getItem().getMaxStack()==64 && Handheld.range(access)==16
            && Handheld.reception(access,x+11.5,y+16.5,z+.5)==320
            && Handheld.reception(access,x+11.5,y+16.51,z+.5)<0,"three-dimensional coverage includes the exact radius");
        for (int count:new int[]{1,4,16,64}) {
            mount(access,0,booster.withQuantity(count));
            double radius=16+count*Math.sqrt(count);
            check(Handheld.range(access)==radius
                && Handheld.link(world,wireless,x+11.5+radius,y+.5,z+.5)==access
                && Handheld.link(world,wireless,x+11.51+radius,y+.5,z+.5)==null,
                count+" boosters reach exactly "+radius+" blocks");
        }
        mount(access,0,booster.withQuantity(2));
        check(Handheld.link(world,wireless,x+30,y,z)==access && Handheld.range(access)>18.82
            && Handheld.range(access)<18.83,"boosters extend access including fractional blocks");
        var cells = port(2,1);
        var emptyCell=new ItemStack(DRIVE);
        check(cells!=null && cells.insert(emptyCell,true)==1 && cells.insert(emptyCell,false)==1
            && emptyCell.equals(cells.extract(1,emptyCell::isStackableWith,false)),"store an empty cartridge intact");
        check(cells.insert(new ItemStack(IRON,9000),true)==8128 && cells.extract(1,s -> true,true)==null,
            "1K capacity simulation accounts for the type header");
        check(cells.insert(new ItemStack(IRON,9000),false)==8128 && cells.insert(new ItemStack(IRON),false)==0,
            "a completely full drive refuses another item");
        var original = drive.bays().getItemStack(ZERO);
        drive.bays().removeItemStackFromSlot(ZERO);
        check(cells.extract(1,s -> true,false)==null,"ejecting the only item cell removes all its stock");
        mount(drive,0,new ItemStack(DRIVE));
        check(cells.insert(original,true)==0 && cells.insert(original,false)==0,"no recursive loaded cartridge nesting");
        for (int n=1; n<=63; n++) {
            var variant = new ItemStack(IRON).withMetadata(ItemEnergy.KEY,(long)n);
            check(cells.insert(variant,false)==1,"distinct metadata variant " + n);
        }
        validateCell(drive.bays().getItemStack(ZERO));
        check(cells.insert(new ItemStack(COPPER),false)==0,"type 64 cannot enter even with free bytes");
        check(ItemEnergy.get(cells.extract(1,s -> ItemEnergy.get(s)==4,false))==4,
            "targeted extraction preserves metadata");
        check(cells.insert(new ItemStack(COPPER),false)==1,"removing the last example frees the type header");
        mount(drive,0,new ItemStack(DRIVE));
        var liquids = FluidLookup.find(world,x+2,y,z+1,null);
        check(liquids != null && liquids.insert("Water",Integer.MAX_VALUE,true)==8128000 && liquids.amount()==0,
            "a fluid cell holds eight buckets per available byte");
        check(liquids.insert("Water",1207,false)==1207 && liquids.insert("SelfTest_Sap",213,false)==213
            && liquids.extract("Water",207,false)==207, "two fluids retain independent amounts");

        check(cells.insert(wireless,false)==1,"paired handheld stored for restart");
        var craft = node(3,1);
        String prism = recipe("Prism"), fibre = recipe("Glass_Fibre");
        check(node(22,10).online() && node(18,10).online() && node(14,10).online(),
            "the nine workshop endpoints split over two controller faces");
        mount(node(18,10),0,new ItemStack(DRIVE));
        var workshop = port(19,10);
        install(14,prism);
        install(14,process("Charged_Prism"));
        install(14,recipe("Phase_Crystal"));
        install(15,process("Logic_Print"));
        install(16,process("Silicon_Print"));
        install(17,process("Logic_Processor"));
        var a = Device.at(world,x+15,y-1,z+10);
        var b = Device.at(world,x+16,y-1,z+10);
        for (int i=15;i<=17;i++) LatticePressTests.speed(Device.at(world,x+i,y-1,z+10),4);
        mount(a,0,new ItemStack("Lattice_Logic_Press"));
        mount(b,0,new ItemStack("Lattice_Silicon_Press"));
        for (String id : List.of(CYAN,BLUE,"Ingredient_Crystal_Purple",COPPER,"Ingredient_Bar_Gold","Lattice_Silicon",COPPER))
            workshop.insert(new ItemStack(id),false);
        check(Crafting.request(node(21,10),recipe("Phase_Crystal"),1).startsWith("Queued"),
            "request assembler output through a charger with workbench ingredients");
        mount(node(24,5),0,new ItemStack(DRIVE));
        var refill = port(24,6);
        mount(node(24,7),0,new ItemStack("Lattice_Blank_Pattern"));
        check(Crafting.encode(node(24,7),prism) && Containers.move(node(24,7).result(),ZERO,node(24,8).bays(),ZERO,1)==1,
            "restock pattern installed");
        node(24,8).changed();
        var export = node(24,11);
        export.adaptiveTransfers(false);
        export.configure(Direction.DOWN,new ItemStack("Lattice_Prism"),0,0);
        export.card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Crafting_Card"));
        export.changed();
        refill.insert(new ItemStack(CYAN,2),false);
        refill.insert(new ItemStack(BLUE,2),false);
        cells.insert(new ItemStack(CYAN,2),false);
        check(!Crafting.craft(craft,prism).isEmpty() && count(cells,CYAN)==2, "failure keeps the first ingredient");
        cells.insert(new ItemStack(BLUE,2),false);
        check(Crafting.craft(craft,prism).isEmpty() && count(cells,"Lattice_Prism")==4, "native workbench output and count");
        cells.extract(4,s -> s.getItemId().equals("Lattice_Prism"),false);
        var encoder = node(4,1);
        var provider = node(5,1);
        mount(encoder,0,new ItemStack("Lattice_Blank_Pattern",2));
        int i=0;
        for (String id : List.of(prism,fibre)) {
            check(Crafting.encode(encoder,id),"encode " + id);
            check(Containers.move(encoder.result(),ZERO,provider.bays(),(short)i++,1)==1,"load pattern provider");
            provider.changed();
        }
        cells.insert(new ItemStack(COPPER),false);
        node(8,1).configure(Direction.DOWN,new ItemStack("Lattice_Glass_Fibre"),4,0);
        check(Crafting.request(craft,fibre,1).startsWith("Queued"), "nested craft accepted");
        port(9,1).insert(new ItemStack("Lattice_Prism"),false);
        port(10,1).insert(new ItemStack("Lattice_Logic_Press"),false);
        port(10,1).insert(new ItemStack("Ingredient_Bar_Gold"),false);
        test.later(55, () -> {
            check(count(port(12,28),"Lattice_Silicon_Print")==1 && count(port(11,28),"Lattice_Silicon_Print")==0,
                "automatic output pushes a print into a native chest");
            var labelled=node(3,28).result().getItemStack(ZERO);
            check(!ItemStack.isEmpty(labelled) && labelled.getItemId().equals(DRIVE)
                && labelled.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC).getName().getRawText().equals("North Vault")
                && Containers.stacks(node(3,28).bays()).size()==2,"two reusable name presses combine in order");
            check(count(port(4,28),"Lattice_Silicon_Press")==1 && Containers.stacks(node(4,28).bays()).size()==1,
                "blank die makes a copy and keeps the master");
            check(count(port(5,28),"Lattice_Prism_Dust")==1 && count(port(6,28),"Lattice_Calculation_Print")==1,
                "grinding leaves a fitted press assembly alone");
            var incoming=ItemLookup.find(world,x+28,y-1,z+28,Direction.UP);
            var outgoing=ItemLookup.find(world,x+29,y-1,z+28,Direction.UP);
            check(count(incoming,CYAN)==8 && count(incoming,COPPER)==0 && count(incoming,IRON)==0
                && count(port(27,28),COPPER)==8, "extended import filters accept both sample types only");
            check(count(outgoing,IRON)==8 && count(port(27,28),IRON)==20,"one rising edge triggers exactly one export");
            check(Blocks.state(world,x+28,y,z+14).equals("Level4"),"tank gauge follows real fluid");
            check(Blocks.state(world,x+29,y,z+22).equals("Glow15") && node(29,22).signal()==15,
                "light can share a channel frequency with network transport ("+Blocks.state(world,x+29,y,z+22)+")");
            var satellite=ItemLookup.find(world,x+27,y-1,z+22,Direction.NORTH);
            check(Device.at(world,x+27,y-1,z+22).online() && Device.at(world,x+24,y-1,z+22).channels()==2
                && satellite.insert(new ItemStack(IRON,9),false)==9 && count(port(26,22),IRON)==0,
                "channel tunnel brings a remote interface online without leaking to its carrier");
            check(node(24,18).online() && node(24,18).status().startsWith("Growth pulse"),
                "powered accelerator visits an adjacent budding block");
            test.when(()->node(22,10).pending()==0,70*world.getTps(),()->{
                check(count(workshop,"Lattice_Phase_Crystal")==4 && count(workshop,"Lattice_Prism")==3
                    && count(workshop,COPPER)==1 && count(workshop,CYAN)==0 && node(22,10).pending()==0,
                    "assembly to process to assembly produces four crystals with exact leftovers (" + node(22,10).status() + ")");
                check(Crafting.request(node(21,10),process("Logic_Processor"),1).startsWith("Queued"),
                    "queue three linked Inscribers across restart");
            });
            var filled = port(7,14).extract(1,s -> true,false);
            check(!ItemStack.isEmpty(filled) && count(port(6,14),IRON)==0,"I/O port fills and releases a cartridge");
            node(7,14).configure(Direction.DOWN,null,0,0);
            if (!ItemStack.isEmpty(filled)) port(7,14).insert(filled,false);
            check(count(condenser,"Lattice_Matter_Ball")==1 && count(port(16,26),"Lattice_Singularity")==1,
                "both condenser recipes yield exactly one product at their thresholds");
            check(Blocks.type(world,x+17,y-1,z+22).getId().equals("Rock_Stone")
                && Blocks.isClear(Blocks.type(world,x+20,y-1,z+22)) && node(20,22).status().equals("Access denied")
                && count(planes,"Rock_Stone")>=1, "formation spends once and respects a protected target ("
                    +Blocks.type(world,x+17,y-1,z+22).getId()+", "+node(17,22).status()+", "
                    +Blocks.type(world,x+20,y-1,z+22).getId()+", "+node(20,22).status()+", "
                    +count(planes,"Rock_Stone")+" stored)");
            check(Blocks.isClear(Blocks.type(world,x+18,y-1,z+22)), "annihilation harvests a matching plain block");
            check(planes.extract(1,s -> !s.getItemId().equals("Rock_Stone"),true) != null || count(planes,"Rock_Stone")==2,
                "annihilation gathers the game's material drops");
            node(20,22).configure(Direction.DOWN,null,0,0);
            claim.close();
            check(count(ItemLookup.find(world,x+16,y-1,z+14,null),IRON)==31
                && count(ItemLookup.find(world,x+15,y-1,z+14,null),IRON)==0,"tunnel transfers items independently of cells");
            check(FluidLookup.find(world,x+18,y-1,z+14,null).amount()==1753,"fluid tunnel carries the exact volume");
            check(Batteries.at(world,x+21,y-1,z+14).getAmount()==0 && Batteries.at(world,x+22,y-1,z+14).getAmount()==123,
                "power tunnel moves the exact charge between Circuitry batteries");
            check(battery.getAmount()>15800 && battery.getAmount()<16000,"battery stores the second deposit minus network demand");
            check(node(20,14).signal()==15,"signal tunnel preserves level");
            check(count(ItemLookup.find(world,x+24,y-1,z+11,null),"Lattice_Prism")==8
                && count(refill,CYAN)==0 && count(refill,BLUE)==0 && node(24,10).pending()==0,
                "crafting card requests two missing batches and the export bus delivers them");
            check(node(2,18).online(),"removing a signal rejoins the branch");
            check(node(11,22).online(),"two loaded links of matching frequency join over a gap");
            var sink = ItemLookup.find(world,x+3,y-1,z+14,Direction.UP);
            check(sink != null && count(sink,COPPER)==17 && count(port(6,14),COPPER)==0,
                "Kinetic vault to Circuitry bulk store via item buses");
            var tank = FluidLookup.find(world,x+5,y-1,z+14,Direction.UP);
            check(tank != null && tank.amount()==1300 && tank.fluid().equals("Water"),
                "Kinetic to Circuitry via fluid buses including partial final transfer");
            check(count(cells,"Lattice_Glass_Fibre")==4 && count(cells,"Lattice_Prism")==3 && count(cells,CYAN)==0,
                "dependency crafted once with leftovers");
            check(node(8,1).signal()==15,"Signals stock threshold emits at equality");
            test.when(()->count(port(9,1),"Lattice_Charged_Prism")==1,70*world.getTps(),()->
                check(count(port(9,1),"Lattice_Charged_Prism")==1, "charger processes a prism"));
            check(count(port(10,1),"Lattice_Logic_Print")==1 && Containers.stacks(node(10,1).bays()).size()==1,
                "inscriber keeps its press");
            check(count(port(16,4),"Circuitry_Packed_Wheat")==1 && count(port(16,4),"Circuitry_Biomass")==0
                && node(20,4).pending()==1,"provider delivers once and waits for unpowered machine");
            mount(drive,9,original);
            check(count(cells,IRON)>0,"full cartridge preserves its contents on reinsertion");
            check(Crafting.request(craft,fibre,1).startsWith("Queued"),"queue a job with a missing input");
            test.later(10,()->{
                var unrelated=ItemLookup.find(world,x+6,y-21,z+20,Direction.UP);
                int prior=count(unrelated,IRON);
                cargo().capture();
                check(prior==9 && count(unrelated,IRON)==9,"lifting a drive keeps an unrelated network available in the same tick");
                test.later(12,()->pocket().capture(()->linked(null,false,()->new LatticeMeteorTests(test,world).seek(false,()->new LatticeCommandTests(test).save(()->new LatticeThemeTests(test).save(world,x+19,y,z+4,()->saveFibreOrder(done)))))));
            });
        });
    }

    @SuppressWarnings("deprecation")
    private void validateCell(ItemStack cartridge) {
        com.hypixel.hytale.server.core.inventory.ItemMetadataValidation.requireValid(cartridge.getMetadata());
        check(cartridge.getMetadata()!=null,"full 63-type cell passes Hytale item metadata validation");
    }

    private int count(ItemPort port, String id) {
        ItemStack stack = port.extract(100,s -> s.getItemId().equals(id),true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }

    private void saveFibreOrder(Runnable done) {
        // The other worlds can take a variable number of ticks to finish.
        // Give this waiting order a known supply before saving the universe.
        new LatticeEnergyTests(test,world,x+10,y-21,z+27).beforeSave();
        var supply=node(0,0).networkEnergy();
        supply.insert(16000,false);
        check(supply.getAmount()>=8000 && node(7,1).pending()==1,"charged controller saves one waiting order");
        done.run();
    }

    private String fibreState(ItemPort retained) {
        var cpu=node(7,1);
        return "network "+node(2,1).networkStatus()+", CPU "+cpu.status()+" pending "+cpu.pending()
            +", assembler "+node(6,1).processingSteps()+", copper "+count(retained,COPPER)
            +", held "+cpu.reserved(new ItemStack(COPPER))+", Prism "+count(retained,"Lattice_Prism")
            +", fibre "+count(retained,"Lattice_Glass_Fibre")+", held "+cpu.reserved(new ItemStack("Lattice_Glass_Fibre"));
    }

    private void reopen(Runnable done) {
        new LatticeBlastTests(test,world,x+22,y-24,z+11).terrain();
        check(ItemLookup.find(world,x+11,y,z+28,Direction.WEST).insert(new ItemStack("Lattice_Silicon",6),false)==1
            && count(ItemLookup.find(world,x+11,y,z+28,Direction.UP),"Lattice_Silicon_Press")==1,
            "sided mode and pipe limit persist");
        check(count(ItemLookup.find(world,x+29,y-1,z+28,Direction.UP),IRON)==8,
            "steady high signal does not make a second pulse at reload");
        check(count(port(24,26),COPPER)==9 && count(port(29,26),CYAN)>5 &&
            FluidLookup.find(world,x+29,y,z+26,null).amount()==Integer.MAX_VALUE,
            "creative and partitioned cells survive a server restart");
        var machine = EnergyLookup.find(world,x+18,y-1,z+4,null);
        space().resume();
        tools().restart();
        var display=Device.at(world,x+5,y+3,z+15);
        check(display.visibleParts()==1 && display.pending()==1025 && display.craftingMemory()==5120,
            "local monitor displays its own in-flight job across restart");
        bridge().restart();
        bus().restart();
        sockets().restart();
        switches().restart();
        tunnels().restart();
        tunnelStock().restart();
        routing().restart();
        stocking().restart();
        media().restart();
        io().restart();
        custom().restart();
        locks().forEach(LatticeLockTests::restart);
        delivery().restart();
        liquids().restart();
        refinery().restart();
        emitters().restart();
        assembly().restart();
        fuel().restart();
        new LatticeEnergyTests(test,world,x+10,y-21,z+27).restart();
        condensers().restart();
        memory().build();
        repairs().restart();
        restock().restart();
        orders().restart();
        test.later(48, () -> space().pulse());
        test.later(80, () -> space().offline());
        test.later(110, () -> cargo().resume());
        check(machine != null && machine.insert(100000,true)==256,"Pulverizer limits each power transfer to 256 E");
        for (int i=1; i<=20; i++) test.later(i, () -> machine.insert(256,false));
        check(count(port(26,14),IRON)==37 && count(port(27,14),COPPER)==15
            && FluidLookup.find(world,x+28,y,z+14,Direction.DOWN).amount()==12700,
            "both unpowered chests and the Sky Stone tank persist");
        check(count(ItemLookup.find(world,x+27,y-1,z+22,Direction.WEST),IRON)==9,
            "tunnel rebuilds after restart and reaches the same cartridge");
        var retained = port(2,1);
        check(FluidLookup.find(world,x+14,y,z+26,null).insert("Water",31938,false)==31938,
            "condenser accepts the remaining 31938 mB");
        check(count(port(3,26),IRON)==7 && count(port(6,26),COPPER)==9 && count(port(6,26),IRON)==0,
            "both isolated networks come back on a shared supply");
        check(count(port(6,14),IRON)==39 && count(port(7,14),DRIVE)==1,
            "the I/O port unloads 39 items into the rack and returns one empty cell");
        check(node(1,1).online() && count(retained,IRON)>0 && count(retained,"Lattice_Glass_Fibre")==4,
            "both cells restore after a real server restart");
        var liquids = FluidLookup.find(world,x+2,y,z+1,null);
        check(liquids.extract("SelfTest_Sap",1000,true)==213 && liquids.extract("Water",1000,true)==1000,
            "fluid contents survive reload");
        check(node(7,1).pending()==1, "blocked job survives reload");
        var wireless = retained.extract(1,s -> s.getItemId().equals("Lattice_Wireless_Crafting_Terminal"),false);
        check(Handheld.link(world,wireless,x+30,y,z)==node(11,0),"pairing and boosters survive a restart");
        put(11,0,"air");
        put(11,0,"Wireless_Access_Point");
        // Wait for two network steps after invalidating the topology, regardless of tick phase.
        test.later(Math.max(2,world.getTps()*2/5), () -> {
            check(Handheld.link(world,wireless,x+12,y,z)==node(11,0),"new pairing recognizes a replacement at the same address");
            check(retained.insert(new ItemStack(COPPER),false)==1,"rebuilt grid accepts the missing copper");
        });
        test.later(120,()->{
            var supply=node(0,0).networkEnergy();
            check(count(retained,"Lattice_Glass_Fibre")==8 && count(retained,COPPER)==0
                && count(retained,"Lattice_Prism")==2 && node(7,1).pending()==0,
                "one payment and exact fibre output before power loss ("+fibreState(retained)+")");
            check(supply.extract(Long.MAX_VALUE,false)>0 && supply.getAmount()==0,"draw the remaining controller supply");
        });
        test.later(145,()->{
            check(!node(2,1).online() && count(retained,"Lattice_Glass_Fibre")==0 && node(7,1).pending()==0,
                "unpowered Interface hides completed work without reopening the order");
            var supply=EnergyLookup.find(world,x,y,z,null);
            check(supply!=null && supply.insert(4000,false)==4000,"restore 4000 E through the controller");
        });
        test.later(185, () -> {
            check(count(port(12,28),"Lattice_Silicon_Print")==2,"automatic press output survives restart");
            var workshop = port(19,10);
            check(count(workshop,"Lattice_Logic_Processor")==1 && count(workshop,"Lattice_Logic_Print")==0
                && count(workshop,"Lattice_Silicon_Print")==0 && count(workshop,COPPER)==0 && node(22,10).pending()==0,
                "two prints and a final processor finish exactly once (" + node(22,10).status() + ")");
            check(Containers.stacks(Device.at(world,x+15,y-1,z+10).bays()).size()==1 &&
                Containers.stacks(Device.at(world,x+16,y-1,z+10).bays()).size()==1,
                "both reusable presses stay in the right Inscribers");
            check(count(port(14,26),"Lattice_Matter_Ball")==2,
                "the spare half-bucket and output survive a real restart");
            var mill = com.hytaleinfinite.circuitry.machine.PoweredMachines.at(world,x+18,y-1,z+4);
            check(count(port(16,4),"Circuitry_Packed_Wheat")==1 && count(port(16,4),"Circuitry_Biomass")==16
                && node(20,4).pending()==0,"real machine delivery resumes once and returns all sixteen products ("
                    + mill.status() + " " + mill.getAmount() + " E, " + mill.contents() + ", CPU " + node(20,4).status()
                    + ", wheat " + count(port(16,4),"Circuitry_Packed_Wheat") + ", biomass " + count(port(16,4),"Circuitry_Biomass") + ")");
            boolean ready=count(retained,"Lattice_Glass_Fibre")==8 && node(7,1).pending()==0;
            check(ready,"supplying the missing ingredient completes the saved job once ("+fibreState(retained)+")");
            check(node(19,10).online(),"the independent processor network is available");
            put(1,0,"air");
            put(2,1,"air");
            check(node(19,10).online() && count(workshop,"Lattice_Logic_Processor")==1,
                "disconnecting another grid leaves unrelated live ports usable in the same tick");
            check(retained.extract(1,s -> true,false)==null && liquids.extract("Water",1,false)==0,
                "stale item and fluid ports expire");
            List<ItemStack> drops = new ArrayList<>();
            ScatterOnBreak.collect(world,BlockPos.pack(x+1,y,z+1),() ->
                Blocks.place(world,x+1,y,z+1,"air",Direction.UP),drops::add);
            check(drops.size()==3 && drops.stream().filter(s -> s.getItemId().equals(DRIVE)).count()==2,
                "breaking the drive releases its three populated cartridges once");
            visit(done);
        });
    }

    private void visit(Runnable done) {
        var player = new PretendPlayer();
        player.join();
        test.when(player::hasJoined,60 * world.getTps(), () -> {
            if (!test.expect(player.hasJoined(),"Lattice visitor joined")) { done.run(); return; }
            player.stand(x+18.5,y+1,z+4.5);
            Runnable controls=()->{
                player.stand(x+18.5,y+1,z+4.5);
                new LatticeMilestoneTests(test,world,x+7,y+74,z+19).restore(player,
                    ()->new LatticeSettingsTests(test,world,x+19,y,z+4).restore(player,
                        ()->use(player,()->new LatticeThemeTests(test).visit(player,done))));
            };
            test.later(6,()->new LatticeSurveyCommandTests(test,world,x+19,y,z+4,player).cold(true,
                ()->new LatticeSurveyCommandTests(test,world,x+19,y+97,z+4,player).run(controls)));
        });
    }

    private void visitStations(PretendPlayer player,Runnable done) {
        Runnable lab=()->new LatticeLabTests(test,world,x+6,y+12,z+10,player).run(()->new LatticeMeteorTests(test,world).seek(true,done));
        Runnable passengers=()->new LatticePassengerTests(test,world,x+22,y+28,z+12).run(()->linked(player,true,lab));
        Runnable assembly=()->assembly().visit(player,()->pocket().resume(player,passengers));
        Runnable subnet=()->new LatticeSubnetTests(test,world,x+6,y+56,z+22).visit(player,assembly);
        Runnable workshop=()->new LatticeWorkshopTests(test,world,x+7,y+73,z+2).visit(player,subnet);
        Runnable drawers=()->powerCargo().visit(player,workshop);
        Runnable threshold=()->meters64().inspect(player,drawers);
        Runnable canister=()->lava().inspect(player,()->condensers().visit(player,threshold));
        Runnable gallery=()->new LatticeGalleryTests(test,world,x+23,y+56,z+15).visit(player,canister);
        Runnable pages=()->new LatticePatternTests(test,world,x+3,y+56,z+3).visit(player,gallery);
        Runnable custom=()->custom().visit(player,()->liquids().visit(player,pages));
        Runnable provider=()->providers().visit(player,custom);
        Runnable afterMemory=()->guide(player,()->test.later(6,()->io().visit(player,provider)));
        Runnable runeTools=()->new LatticeRuneTests(test,world,x+17,y+40,z+20).visit(player,afterMemory);
        Runnable cartridges=()->racks().visit(player,()->memory().visit(player,recipe("Glass_Fibre"),runeTools));
        Runnable repairsAndStorage=()->repairs().visit(player,()->sharedStores().visit(player,cartridges));
        Runnable finish=()->returns().visit(player,repairsAndStorage);
        Runnable meters=()->channels().readouts(player,()->tunnels().visit(player,sockets()::lights,finish));
        Runnable tools=()->new LatticePhaseToolTests(test,world,x+9,y+91,z+16).run(player,meters);
        Runnable cargo=()->new LatticeCannonBlockTests(test,world,x+17,y+95,z+12).visit(player,tools);
        Runnable cannon=()->new LatticeCannonTests(test,world,x+17,y+95,z+12).visit(player,cargo);
        Runnable fleece=()->new LatticeFleeceTests(test,world,x+17,y+95,z+12).visit(player,cannon);
        Runnable placement=()->test.later(5,()->new LatticePlacementTests(test,world,x+17,y+99,z+12).visit(player,fleece));
        Runnable views=()->test.later(5,()->new LatticeRecipeViewTests(test,world,x+17,y+99,z+12).visit(player,placement));
        Runnable busRecipes=()->test.later(5,()->new LatticeBusRecipeTests(test,world,x+17,y+99,z+12).visit(player,views));
        Runnable tiers=()->new LatticePriorityMixTests(test,world,x+17,y+99,z+12).visit(busRecipes);
        Runnable fees=()->new LatticeChannelFeeTests(test,world,x+9,y+99,z+12).visit(tiers);
        Runnable shortcuts=()->new LatticeShortcutTests(test,world,x+20,y+95,z+25).visit(player,fees);
        Runnable assemblyView=()->new LatticeAcceptorOrderTests(test,world,x+54,y+91,z+4).visit(player,shortcuts);
        Runnable progress=()->new LatticeOrderProgressTests(test,world,x+8,y+96,z+21).visit(player,assemblyView);
        Runnable waiting=()->new LatticeChestBufferTests(test,world,x+17,y+89,z+6).visit(player,progress);
        Runnable ingredients=()->new LatticeIngredientTests(test,world,x+4,y+89,z+2).visit(player,waiting);
        Runnable grid=()->new LatticeStairTests(test,world,x+9,y+28,z+18).visit(player,()->matrix().visit(player,ingredients));
        Runnable trade=()->researcher().visit(player,grid);
        Runnable export=()->new LatticeExportTests(test,world,x+24,y,z+11).visit(player,trade);
        Runnable variants=()->new LatticeMaterialTests(test,world,x+9,y-8,z+18).visit(player,export);
        Runnable job=()->orders().visit(player,recipe("Glass_Fibre"),variants);
        Runnable portable=()->media().visit(player,job);
        Runnable stock=()->stocking().visit(player,()->wear().visit(player,portable));
        Runnable route=()->routing().visit(player,stock);
        Runnable cable=()->bus().visit(player,route);
        new LatticePairPowerTests(test,world,x,y,z+26).visit(player,()->tools().use(player,cable));
    }

    private void guide(PretendPlayer player,Runnable done) {
        var models=new java.util.concurrent.atomic.AtomicInteger();
        var wired=new java.util.concurrent.atomic.AtomicInteger();
        var cleared=new java.util.concurrent.atomic.AtomicInteger();
        player.observePackets(packet->{
            if (packet instanceof com.hypixel.hytale.protocol.packets.buildertools.BuilderToolPrefabPreview preview) {
                if (preview.blocksChange==null) cleared.incrementAndGet();
                else if (preview.blocksChange.length>=6 && java.util.Arrays.stream(preview.blocksChange)
                        .allMatch(part->part.block>0 && BlockType.getAssetMap().getAsset(part.block)!=null)
                        && preview.previewScale!=null) {
                    models.incrementAndGet();
                    // Topic 125 has an Energy Cell below the cable and a Controller to its east.
                    var joined=BlockType.getAssetMap().getAsset("Lattice_Smart_Cable").getBlockForState("Join33");
                    if (joined!=null && java.util.Arrays.stream(preview.blocksChange).anyMatch(
                        part->part.x==-1 && part.y==1 && part.z==0 && BlockType.getAssetMap().getAsset(part.block)==joined))
                        wired.incrementAndGet();
                }
            }
        });
        var actor=player.ref().getReference();
        var active=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=active.getInventory();
        short slot=active.getActiveSlot();
        var book=new ItemStack("Lattice_Guide");
        bar.setItemStackForSlot(slot,book,false);
        player.open(com.hytaleinfinite.lattice.FieldGuide.open(player.ref(),bar,slot));
        test.later(4,()->{
            check(player.hasPage() && player.text("Identifier").equals("Lattice_Guide")
                && player.slots("Bill").contains("1 Lattice_Glass_Fibre"),"field guide opens on its own recipe");
            check(player.text("Body").length()>700 && player.text("Body").contains("\n\n")
                && !player.text("Body").contains("\\n") && player.slots("Related").contains("1 Lattice_Cell_Chest"),
                "the field guide loads topic text and working links from the language asset");
            player.click("Later");
        });
        test.later(8,()->{
            check(player.text("Ordinal").equals("Topic 2 / 125"),"topic navigation stays in the game");
            player.type("Search","Lattice_Logic_Print");
        });
        test.later(12,()->{
            check(player.slots("Index").getFirst().equals("1 Lattice_Logic_Print"),"guide search accepts registry IDs");
            player.click("Index",0,false);
        });
        test.later(16,()->{
            check(player.text("Identifier").equals("Lattice_Logic_Print") && player.slots("Bill").contains("1 Lattice_Logic_Press"),
                "guide gets the Inscriber requirement from a live recipe");
            player.click("Uses");
        });
        test.later(20,()->{
            check(player.slots("Bill").getFirst().equals("1 Lattice_Logic_Processor"),"uses link follows the processor chain");
            player.click("Bill",0,false);
        });
        test.later(24,()->{
            check(player.text("Identifier").equals("Lattice_Logic_Processor"),"select a result in the guide");
            player.click("Back");
        });
        test.later(28,()->{
            check(player.text("Identifier").equals("Lattice_Logic_Print") && book.equals(bar.getItemStack(slot)),
                "guide returns to the previous recipe without moving any stock");
            player.click("Library");
        });
        test.later(32,()->player.type("Search","125"));
        test.later(36,()->{
            check(player.text("TopicLabel0").startsWith("125    "),"search the whole topic library by number");
            player.click("Topic0");
        });
        test.later(40,()->{
            check(player.text("Ordinal").equals("Topic 125 / 125") && player.text("Body").length()>30
                    && player.slots("Related").contains("1 Lattice_Lab_Probe"),"last guide chapter has text and links");
            player.click("Diagram");
        });
        test.later(44,()->{
            check(player.slots("Index").contains("1 Lattice_Smart_Cable") && player.text("Page").startsWith("1 / "),
                "interactive schematic starts at the first part");
            player.click("Next");
        });
        test.later(48,()->{
            check(player.text("Page").startsWith("2 / "),"step forward in the schematic");
            check(models.get()==1 && cleared.get()==0,"one 3D model packet across steps retains the camera");
            check(wired.get()==1,"guide preview draws the workshop cable arms to its battery and Controller");
            player.click("After");
        });
        test.later(52,()->{
            check(models.get()==2 && cleared.get()==0 && player.text("OrbitTip").contains("2 of 2")
                && player.text("Page").startsWith("2 / "),"compare a second 3D build without leaving the current step");
            player.click("Before");
        });
        test.later(56,()->{
            check(models.get()==3 && player.text("OrbitTip").contains("1 of 2"),"return to the first build");
            check(wired.get()==2,"guide restores the connected cable model only on the workshop view");
            player.type("Search","Lattice_Entangled_Singularity");
        });
        test.later(60,()->{
            player.observePackets(null);
            check(cleared.get()==1,"leave the guide scene without a leftover prefab preview");
            player.click("Index",0,false);
        });
        test.later(64,()->{
            check(player.text("Recipe").startsWith("Explosion") && player.slots("Bill").contains("1 Lattice_Singularity")
                && player.slots("Bill").contains("1 Lattice_Rift_Dust"),"guide shows active pair recipe");
            player.click("After");
        });
        test.later(68,()->{
            check(player.slots("Bill").contains("1 Lattice_Phase_Pearl"),"alternate pairing reagent");
            player.click("Bill",0,false);
        });
        test.later(72,()->{
            check(player.text("Recipe").startsWith("Condenser") && player.text("Cost").contains("mB"),
                "Condenser has an item and fluid price");
            player.type("Search","Lattice_Phase_Crystal");
        });
        test.later(76,()->player.click("Index",0,false));
        test.later(80,()->player.click("Before"));
        test.later(84,()->{
            check(player.text("Recipe").startsWith("Water") && player.slots("Bill").contains("1 Lattice_Charged_Prism"),
                "water reaction links to its activator");
            player.type("Search","Lattice_Entropy_Manipulator");
        });
        test.later(88,()->player.click("Index",0,true));
        test.later(92,()->player.click("Before"));
        test.later(96,()->{
            check(player.text("Recipe").startsWith("Cool") && book.equals(bar.getItemStack(slot)),
                "configured entropy uses leave the actual book alone");
            player.dismiss();
            done.run();
        });
    }

    private void use(PretendPlayer player, Runnable done) {
        var actor = player.ref().getReference();
        var store = actor.getStore();
        var storage = store.getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        var hand = store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar = hand.getInventory();
        storage.clear();
        bar.clear();
        if (hand.getActiveSlot()<0) hand.setActiveSlot((byte)0,actor,store);
        short slot = hand.getActiveSlot();
        storage.setItemStackForSlot((short)4,new ItemStack(CYAN,11));
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+19,y,z+4)));
        player.keepUp(true);
        var items = port(16,4);
        test.later(4, () -> {
            check(player.hasPage() && player.slots("Index").contains("16 Circuitry_Biomass")
                && player.slots("Storage").contains("11 " + CYAN),"terminal renders live cell stock and carried items");
            player.click("Storage",4,false);
        });
        test.later(8, () -> {
            check(count(items,CYAN)==11 && ItemStack.isEmpty(storage.getItemStack((short)4)),
                "terminal accepts exactly the clicked stack");
            player.type("Search","crystal_cyan");
        });
        test.later(12, () -> {
            check(player.text("Page").startsWith("1 result") && player.slots("Index").getFirst().equals("11 " + CYAN),
                "filter by partial ID matches one entry");
            player.click("Index",0,true);
        });
        test.later(16, () -> {
            check(count(items,CYAN)==10 && player.slots("Index").contains("10 " + CYAN)
                && player.slots("Storage").contains("1 " + CYAN),"right click withdraws one item");
            player.type("Amount","(1Ki - 172) / 4");
        });
        test.later(20, () -> player.click("Set"));
        test.later(24, () -> {
            check(player.text("Value").equals("213 batches"),"calculate batches with a binary unit");
            player.click("Step");
        });
        test.later(25, () -> player.click("Plus"));
        test.later(26, () -> {
            check(player.text("StepText").equals("±10") && player.text("Value").equals("223 batches"),"select the ten step and apply to 213");
            player.click("More1000");
        });
        test.later(27,()->{
            check(player.text("Value").equals("1223 batches"),"direct thousand increment without cycling");
            player.click("Less64");
        });
        test.later(28, () -> {
            check(player.text("Value").equals("1159 batches") && player.text("StepText").equals("±10"),
                "direct stack decrement preserves selected step");
            player.type("Amount","10000000000");
        });
        test.later(30, () -> player.click("Set"));
        test.later(32, () -> {
            check(player.text("Value").equals("2147483647 batches"),"manual batch entry clamps before conversion");
            player.click("Tab1");
        });
        test.later(33,()->{
            check(player.text("SourceText").equals("Liquids"),"direct liquid tab");
            player.click("Tab0");
        });
        test.later(34,()->{
            check(player.text("SourceText").equals("Items"),"direct stock tab");
            player.dismiss();
        });
        test.later(36, () -> {
            bar.setItemStackForSlot(slot,new ItemStack(DRIVE));
            storage.setItemStackForSlot((short)6,new ItemStack(COPPER,7));
            var page = Handheld.open(player.ref(),bar,slot);
            check(page != null, "active portable cell opens");
            if (page != null) player.open(page);
        });
        test.later(40, () -> player.click("Storage",6,false));
        test.later(44, () -> {
            check(player.slots("Index").contains("7 " + COPPER) && ItemStack.isEmpty(storage.getItemStack((short)6)),
                "portable cell takes the clicked stack");
            player.click("Hotbar",slot,false);
        });
        test.later(48, () -> {
            check(player.hasPage() && bar.getItemStack(slot).getItemId().equals(DRIVE),
                "the open cartridge cannot deposit itself");
            ItemStack original = bar.getItemStack(slot);
            bar.setItemStackForSlot(slot,new ItemStack(DRIVE));
            mount(node(15,4),1,original);
            player.click("Index",0,false);
        });
        test.later(52, () -> {
            check(!player.hasPage() && count(items,COPPER)==7 && !player.slots("Storage").contains("7 " + COPPER),
                "hotbar replacement closes the page and the ejected cell has all its contents");
            player.stand(x+16.5,y+1,z+14.5);
            storage.setItemStackForSlot((short)8,new ItemStack("Lattice_Memory_Card"));
            node(15,14).configure(Direction.DOWN,null,444,0);
            node(16,14).configure(Direction.UP,null,0,0);
            player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+15,y,z+14)));
        });
        test.later(56, () -> player.click("Storage",8,false));
        test.later(60, () -> {
            check(player.text("Reply").equals("Settings saved"),"memory card captures tunnel settings");
            player.dismiss();
        });
        test.later(64, () -> player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+16,y,z+14))));
        test.later(68, () -> player.click("Storage",8,true));
        test.later(72, () -> {
            check(player.text("Reply").equals("Settings applied") && player.text("Value").endsWith("444")
                && player.text("ModeText").equals("Receiver"),
                "pasting a tunnel selects opposite mode on matching frequency");
            player.dismiss();
            player.stand(x+11.5,y+1,z+26.5);
            storage.setItemStackForSlot((short)7,new ItemStack(COPPER,3));
        });
        test.later(76, () -> player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+10,y,z+26))));
        test.later(80, () -> {
            check(node(16,14).status().equals("Linked"),"paired tunnel routes on the next network step");
            player.click("Storage",7,false);
        });
        test.later(84, () -> {
            check(player.slots("Index").contains("9 " + COPPER) && storage.getItemStack((short)7).getQuantity()==3,
                "conversion monitor samples without payment");
            player.click("Storage",7,false);
        });
        test.later(88, () -> {
            check(count(port(6,26),COPPER)==12 && ItemStack.isEmpty(storage.getItemStack((short)7)),
                "conversion monitor deposits matching items on the next click ("+player.text("Reply")+", "+node(10,26).networkEnergy().getAmount()+" E)");
            player.click("Index",0,true);
        });
        test.later(92, () -> {
            check(count(port(6,26),COPPER)==11 && count(port(3,26),COPPER)==0,
                "conversion withdrawal changes only the selected network");
            player.dismiss();
            player.stand(x+18.5,y+1,z+26.5);
        });
        test.later(96, () -> player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+18,y,z+26))));
        test.later(100, () -> {
            check(port(18,26).insert(new ItemStack(IRON),true)==0 && player.text("ActionText").equals("Enable permanent discard"),
                "discard needs a separate explicit action");
            player.click("Action");
        });
        test.later(104, () -> {
            check(port(18,26).insert(new ItemStack(IRON,2),false)==2 && count(port(18,26),IRON)==0,
                "discard mode consumes input when explicitly enabled");
            player.dismiss();
            player.stand(x+11.5,y+1,z+26.5);
            // The two Controllers, loaded Drives and radio use the elected
            // generator's output. Supply the pairing charge separately.
            var reserve=node(8,26).networkEnergy();
            long missing=Math.max(0,800-reserve.getAmount());
            check(missing==0 || reserve.insert(missing,false)==missing,"reserve 800 E before pairing");
            bar.setItemStackForSlot(slot,new ItemStack("Lattice_Wireless_Crafting_Terminal"));
            storage.setItemStackForSlot((short)5,new ItemStack(BLUE,3));
        });
        test.later(108, () -> player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+11,y,z+26))));
        test.later(112, () -> player.click("Hotbar",slot,false));
        test.later(116, () -> {
            check(player.text("Reply").equals("Terminal paired"),"clicking the hotbar pairs a wireless terminal");
            player.dismiss();
            player.stand(x+22.5,y+1,z+26.5);
        });
        test.later(120, () -> {
            var before=bar.getItemStack(slot);
            var policy=MachinePermissions.register(hit->hit.world()==world && hit.x()==x+11 && hit.z()==z+26
                && hit.kind()==MachinePermissions.Kind.USE && player.ref().getUuid().equals(hit.builder())
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            try {
                check(Handheld.open(player.ref(),bar,slot)==null && before.equals(bar.getItemStack(slot)),
                    "a denied wireless session leaves its battery intact");
            } finally { policy.close(); }
            var remote = Handheld.open(player.ref(),bar,slot);
            check(remote!=null && com.hytaleinfinite.api.energy.ItemEnergy.get(bar.getItemStack(slot))==180,
                "wireless session pays 220 E once for eleven horizontal blocks and half a block vertically ("+com.hytaleinfinite.api.energy.ItemEnergy.get(bar.getItemStack(slot))+")");
            if (remote!=null) player.open(remote);
        });
        test.later(122,()->{
            check(player.text("Search").equals("crystal_cyan"),"the wireless page recalls the last stock query");
            player.type("Search","");
        });
        test.later(124, () -> {
            check(player.slots("Index").contains("11 " + COPPER),"remote view shows its own network stock");
            player.click("Storage",5,true);
        });
        test.later(128, () -> {
            check(count(port(6,26),BLUE)==1 && storage.getItemStack((short)5).getQuantity()==2,
                "remote click deposits a single crystal");
            player.stand(x+29.5,y+1,z+26.5);
            player.click("Storage",5,false);
        });
        test.later(132, () -> {
            check(player.hasPage() && player.text("RadioReason").contains("range") && !player.seen().contains("#Dock")
                && count(port(6,26),BLUE)==1
                && storage.getItemStack((short)5).getQuantity()==2,"lost coverage pauses the page and refuses the transfer");
            player.dismiss();
            player.stand(x+25.5,y+1,z+26.5);
            player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+25,y,z+26)));
        });
        test.later(136, () -> {
            check(player.slots("Index").contains("9 " + COPPER) && player.text("Page").startsWith("1 result")
                && count(port(24,26),IRON)>0,"View Cell filters the terminal without touching the network");
            player.dismiss();
            player.stand(x+21.5,y+1,z+26.5);
            Containers.move(node(23,26).bays(),ZERO,node(21,26).bays(),ZERO,1);
        });
        test.later(140, () -> player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+21,y,z+26))));
        test.later(144, () -> {
            int i=player.slots("Index").indexOf("1 Lattice_Void_Card");
            check(i>=0 && player.text("Page").startsWith("4 results"),"bench shows both filters and both upgrades");
            if (i>=0) player.click("Index",i,false);
        });
        test.later(148, () -> {
            var tray=node(21,26).card().getItemStack(ZERO);
            check(!ItemStack.isEmpty(tray) && tray.getItemId().equals("Lattice_Void_Card"),
                "bench returns the real upgrade ("+player.text("Reply")+", "+player.hasPage()+")");
            check(player.slots("Card").contains("1 Lattice_Void_Card")
                && player.text("ActionText").equals("Install and void overflow"),"removed upgrade in physical card tray ("+player.slots("Card")+", "+player.text("ActionText")+")");
            player.dismiss();
            bar.setItemStackForSlot(slot,new ItemStack("Lattice_Prism_Knife"),false);
            storage.setItemStackForSlot((short)8,new ItemStack(IRON,2),false);
        });
        test.later(152, () -> player.open(Handheld.open(player.ref(),bar,slot)));
        test.later(156, () -> player.type("Search","New Base"));
        test.later(160, () -> player.click("Storage",8,false));
        test.later(164, () -> player.click("Action"));
        test.later(168, () -> {
            var all=Containers.stacks(storage);
            check(all.stream().anyMatch(stack->stack.getItemId().equals("Lattice_Name_Press")
                && stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC).getName().getRawText().endsWith("New Base"))
                && storage.getItemStack((short)8).getQuantity()==1 && bar.getItemStack(slot).getDurability()==249,
                "knife engraves exact case, spends one ingot and wears once ("+player.text("Reply")+")");
            player.dismiss();
            // Let the client's knife dismissal reach the server before opening the radio.
            test.later(5,()->visitStations(player,done));
        });
    }
}
