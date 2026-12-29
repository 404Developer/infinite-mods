package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import java.util.List;

/** Verify the client packet after block state inheritance and asset resolution. */
record LatticeVisualStateTests(SelfTest test) {
    private void expect(String kind,String phase,int rgb,String motion,boolean repeats) {
        BlockType block=BlockType.getAssetMap().getAsset("Lattice_"+kind);
        BlockType state=phase==null ? block : block.getBlockForState(phase);
        var packet=state==null ? null : state.toPacket();
        var light=packet==null ? null : packet.light;
        int colour=light==null ? 0 : (light.red<<8) | (light.green<<4) | light.blue;
        boolean clip=packet!=null && (motion==null ? packet.modelAnimation==null
                : packet.modelAnimation!=null && packet.modelAnimation.endsWith("/"+motion+".blockyanim")
                && packet.modelAnimationSpeed==1 && packet.looping==repeats);
        boolean ok=clip && colour==rgb && (light!=null)==(rgb!=0);
        test.expect(ok,"Lattice light and animation states • "+kind+" "+(phase==null ? "idle" : phase)
            +(ok ? "" : " got "+Integer.toHexString(colour)+" "+(packet==null ? "missing" :
            packet.modelAnimation+" @"+packet.modelAnimationSpeed+" loop="+packet.looping)));
    }

    private void still(String kind,String phase,int rgb) { expect(kind,phase,rgb,null,false); }

    void run() {
        for (var kind:List.of("Controller","Assembler","Charger","Inscriber","Growth_Accelerator","IO_Port",
            "Quantum_Link","Wireless_Access_Point","Vibration_Chamber","Resonance_Generator","Crafting_Monitor","Spatial_Pylon"))
            still(kind,null,0);
        expect("Controller","Running",0x058,"Controller_Running",true);
        still("Controller","Conflict",0x811);
        expect("Assembler","Printing",0x068,"Assembler_Printing",true);
        still("Assembler","Online",0x023);
        still("Assembler","Stalled",0x420);
        still("Assembler","Ready",0x052);
        expect("Charger","Charging",0x058,"Charger_Charging",true);
        still("Charger","Ready",0x052);
        expect("Inscriber","Pressing",0,"Inscriber_Press",false);
        expect("Growth_Accelerator","Growth",0x49a,"Growth_Accelerator_Growth",false);
        still("Growth_Accelerator","Powered",0x058);
        expect("IO_Port","Fill",0x426,"IO_Port_Fill",true);
        expect("IO_Port","Unload",0x058,"IO_Port_Unload",true);
        still("IO_Port","Online",0x023);
        still("IO_Port","Waiting",0x420);
        still("IO_Port","Finished",0x052);
        expect("Quantum_Link","Linked",0x056,"Quantum_Link_Orbit",true);
        still("Quantum_Link","Powered",0x024);
        still("Quantum_Link","Primed",0x305);
        still("Quantum_Link","Conflict",0x510);
        expect("Wireless_Access_Point","Broadcast",0x056,"Wireless_Access_Point_Broadcast",true);
        still("Wireless_Access_Point","Waiting",0x420);
        expect("Vibration_Chamber","Producing",0x952,"Vibration_Chamber_Producing",true);
        expect("Resonance_Generator","Producing",0x075,"Resonance_Generator_Producing",true);
        for (var kind:List.of("Sky_Stone_Chest","Smooth_Sky_Stone_Chest")) {
            still(kind,null,0);
            expect(kind,"OpenWindow",0,"Sky_Chest_Open",false);
            expect(kind,"CloseWindow",0,"Sky_Chest_Close",false);
        }
        still("Crafting_Monitor","Connected",0x012);
        still("Crafting_Monitor","Waiting",0x420);
        still("Crafting_Monitor","Returning",0x042);
        for (int i=0;i<8;i++) still("Crafting_Monitor","Work"+i,0x045);
        still("Spatial_Pylon","WaitingY0",0x420);
        for (var axis:List.of("X","Y","Z")) for (int i=1;i<=3;i++) {
            still("Spatial_Pylon","Dark"+axis+i,0);
            still("Spatial_Pylon","Waiting"+axis+i,0x420);
            still("Spatial_Pylon","Ready"+axis+i,0x045);
        }
        var media=List.of("Item","Fluid","Signal","Power","Light","Network");
        for (var medium:media) {
            var kind=medium+"_Tunnel";
            still(kind,null,0);
            for (var tuned:media) {
                var target=tuned+"_Tunnel";
                if (!tuned.equals(medium)) still(kind,"Tuned_"+target,0);
                still(kind,"Clash_"+target,0);
                expect(kind,"Send_"+target,0,"Tunnel_Send",true);
                expect(kind,"Receive_"+target,0,"Tunnel_Receive",true);
            }
            for (int i=1;i<=15;i++) expect(kind,"Glow"+i,0x111*i,"Tunnel_Receive",true);
        }
    }
}
