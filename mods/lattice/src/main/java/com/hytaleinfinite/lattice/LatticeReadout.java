package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;

/** Short, public machine readings. No pattern decoding or cell inventory
 * traversal is needed for the continuous goggle display. */
final class LatticeReadout {
    private LatticeReadout() {}

    static Inspector.Overlay read(World w,int x,int y,int z,PlayerRef viewer,boolean detailed) {
        var block=Blocks.type(w,x,y,z);
        if (block==null || !Blocks.withoutState(block).getId().startsWith("Lattice_")) return null;
        var d=Device.at(w,x,y,z);
        if (d==null || d.grid==null) return null;
        if (MachinePermissions.registered() && MachinePermissions.check(new MachinePermissions.Contact(
                w,viewer.getUuid(),x,y,z,Direction.DOWN,MachinePermissions.Kind.USE,UpgradeKit.TOOL,
                block,ItemStack.EMPTY,""))==MachinePermissions.Decision.DENY) return null;
        var lines=new ArrayList<String>();
        detail(d,lines);
        if (d.cable()) lines.add("Channels   /   "+d.channelLoad());
        if (d.rack()) {
            int mounted=0;
            for (short i=0;i<d.bayCount();i++) if (!ItemStack.isEmpty(d.bays().getItemStack(i))) mounted++;
            lines.add("Cells   /   "+mounted+" of "+d.bayCount());
        }
        if (d.bus()) lines.add("Target   /   "+d.face);
        if (d.provider()) lines.add("Output   /   "+ProviderRules.face(d));
        if (!d.status().isEmpty()) lines.add(d.status());
        if (lines.isEmpty() || detailed) lines.add(d.grid.status(d));
        return new Inspector.Overlay(d.online() ? "LATTICE" : "LATTICE   /   OFFLINE",lines);
    }

    private static String name(String key) { return key.replace("Lattice_","").replace('_',' '); }

    private static void detail(Device d,List<String> lines) {
        if (d.cable()) {
            for (var face:Direction.ALL) {
                var part=d.part(face);
                var cover=d.bays().getItemStack((short)(6+face.ordinal()));
                if (part==null && ItemStack.isEmpty(cover)) continue;
                String label=face+"   /   "+(part==null ? "" : name(part.kind));
                if (!ItemStack.isEmpty(cover)) label+=(part==null ? "" : " + ")+name(cover.getItemId());
                lines.add(label);
                if (part!=null && (part.tunnel() || part.display() || part.panel())) detail(part,lines);
            }
        } else if (d.panel()) {
            var lamp=d.host==null ? Blocks.type(d.grid.world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos))
                : SurfaceDisplays.lamp(d);
            int emitted=d.online() ? LightReading.source(lamp) : 0;
            lines.add((d.host==null ? "" : d.face+"   /   ")+"Panel emission   /   "+emitted+" of 15");
        } else if (d.tunnel()) {
            lines.add(name(d.medium())+"   /   "+(d.mode==0 ? "Send" : "Receive"));
            lines.add("Frequency   /   "+(d.setting==0 ? "Unset" : d.setting));
            if (d.trunk()) lines.add("Carried channels   /   "+Networks.tunnelLoad(d));
            if (d.host!=null && !d.status().isEmpty()) lines.add(d.status());
        } else if (d.kind.equals("Charger")) {
            var input=d.bays().getItemStack((short)0);
            var output=d.result().getItemStack((short)0);
            if (!ItemStack.isEmpty(input)) lines.add("Input   /   "+name(input.getItemId()));
            if (!ItemStack.isEmpty(output)) lines.add("Result   /   "+name(output.getItemId()));
        } else if (d.display() && !ItemStack.isEmpty(d.filter)) {
            var fluid=Monitor.fluid(d);
            lines.add("Watching   /   "+name(fluid.isEmpty() ? d.filter.getItemId() : fluid));
            if (d.host!=null && !d.status().isEmpty()) lines.add(d.status());
        }
    }

    static void inspect(World world,int x,int y,int z,List<String> lines) {
        Device d = Device.at(world, x,y,z);
        if (d == null || d.grid == null) return;
        lines.add("Lattice   /   " + d.grid.status(d));
        detail(d,lines);
        if (d.bus()) lines.add("Target face   /   " + d.face);
        if (d.io()) lines.add(d.sidedCells ? "Cell inputs   /   "+d.topFace()+" + "+d.topFace().opposite() : "Cells   /   All faces");
        if (d.provider()) lines.add("Provider   /   "+ProviderRules.face(d));
        if (d.directionalPower()) lines.add(d.powerHint(BlockFrame.of(Blocks.rotation(world,x,y,z))));
        if (!d.status().isEmpty()) lines.add(d.status());
        if (d.rack()) {
            for (short i = 0; i < d.bayCount(); i++) {
                Cell c = Cell.read(d.bays().getItemStack(i));
                if (c != null) lines.add("Bay " + (i + 1) + "   /   " + c.usage());
            }
        }
    }
}
