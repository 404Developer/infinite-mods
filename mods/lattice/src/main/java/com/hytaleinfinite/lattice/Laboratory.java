package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Creative test fixtures are dormant on placement. A countdown belongs to
 * the current player session and is never saved in a block or spatial cell. */
final class Laboratory {
    private Laboratory() {}
    static boolean creative(PlayerRef ref,World w) {
        var actor=ref==null ? null : ref.getReference();
        if (actor==null || !actor.isValid() || actor.getStore().getExternalData().getWorld()!=w) return false;
        var user=actor.getStore().getComponent(actor,Player.getComponentType());
        return user!=null && user.getGameMode()==GameMode.Creative;
    }

    static boolean adjustable(Device d) { return d.kind.equals("Lab_Builder") || d.kind.equals("Lab_Dynamo"); }
    static int size(Device d) {
        return d.kind.equals("Lab_Builder") ? Math.clamp(d.setting,3,64)
            : d.setting==0 ? 8 : Math.clamp(d.setting,1,1_000_000);
    }
    static boolean takesSample(Device d) { return d.kind.equals("Lab_Builder") || d.kind.equals("Lab_Supply"); }

    static String sample(Device d,ItemStack held) {
        if (d.labRun!=null) return "Stop the countdown first";
        if (!IndexEntry.known(held) || IndexEntry.marker(held.getItemId())) return "Choose an item";
        if (d.kind.equals("Lab_Builder") && (!held.getItem().hasBlockType()
                || !Planes.plain(BlockType.getAssetMap().getAsset(held.getItem().getBlockId())))) return "Select a plain block";
        d.filter=new ItemStack(held.getItemId());
        d.changed();
        return "Sample selected";
    }

    static String button(Device d) {
        return switch(d.kind) {
            case "Lab_Builder" -> d.labRun==null ? "Build after 10 seconds" : "Cancel build";
            case "Lab_Node" -> d.eject ? "Detach node" : "Attach node";
            default -> d.eject ? "Switch off" : "Switch on";
        };
    }

    static String toggle(Device d,PlayerRef player) {
        if (d.grid==null || !creative(player,d.grid.world)) return "Creative mode required";
        if (d.kind.equals("Lab_Builder")) {
            if (d.labRun!=null) { d.labRun=null; return d.status="Cancelled"; }
            if (ItemStack.isEmpty(d.filter)) return "Select a plain block";
            d.labRun=player;
            d.cursor=50;
            return d.status="Building in 10 s";
        }
        d.eject(!d.eject);
        if (d.kind.equals("Lab_Node")) Networks.changed(d.grid.world,d.pos);
        return d.eject ? "Enabled" : "Disabled";
    }

    static void step(Device d) {
        var w=d.grid.world;
        int x=BlockPos.x(d.pos),y=BlockPos.y(d.pos),z=BlockPos.z(d.pos);
        if (d.kind.equals("Lab_Builder")) {
            if (d.labRun==null) return;
            var player=d.labRun;
            if (!creative(player,w)) {
                d.labRun=null;
                d.status="Builder left Creative mode";
            } else if (--d.cursor>0) d.status="Building in "+Math.ceilDiv(d.cursor,5)+" s";
            else {
                d.labRun=null;
                d.status=LabTerrain.cube(w,player,x,y,z,size(d),d.filter);
            }
            return;
        }
        if (d.kind.equals("Lab_Dynamo") && d.eject) {
            long rate=size(d);
            for (var side:Direction.ALL) {
                var other=Blocks.type(w,x+side.dx,y+side.dy,z+side.dz);
                if (other!=null && other.getId().equals("Lattice_Lab_Dynamo")) rate*=8;
            }
            long sent=EnergyLookup.pushToNeighbours(w,x,y,z,rate);
            d.status="Sent "+sent+" of "+rate+" E";
        } else if (d.kind.equals("Lab_Supply"))
            d.status=!d.eject ? "Output disabled" : ItemStack.isEmpty(d.filter) ? "Cycling catalogue" : "Repeating sample";
    }

    private static final class Samples {
        static final List<String> ITEMS=Item.getAssetMap().getAssetMap().entrySet().stream()
            .filter(e->!e.getKey().startsWith("*") && !e.getValue().isVariant() && e.getValue()!=Item.UNKNOWN
                && e.getValue().getMaxStack()>0 && !IndexEntry.marker(e.getKey()))
            .map(java.util.Map.Entry::getKey).sorted().toList();
    }

    static List<ItemStack> outputs(Device d) {
        var rows=new ArrayList<ItemStack>();
        for (int i=0;i<16;i++) {
            ItemStack item=d.filter;
            if (ItemStack.isEmpty(item)) {
                if (Samples.ITEMS.isEmpty()) break;
                item=new ItemStack(Samples.ITEMS.get(Math.floorMod(d.cursor+i,Samples.ITEMS.size())));
            }
            rows.add(item.withQuantity(Math.clamp(item.getItem().getMaxStack(),1,64)));
        }
        return rows;
    }

    static ItemPort port(Device d) {
        return new ItemPort() {
            @Override public boolean canInsert() { return false; }
            @Override public int insert(ItemStack stack,boolean simulate) { return 0; }
            @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean simulate) {
                if (max<1 || !d.online() || !d.eject) return null;
                int i=0;
                for (var sample:outputs(d)) {
                    i++;
                    if (!filter.test(sample)) continue;
                    if (!simulate && ItemStack.isEmpty(d.filter)) d.cursor=Math.floorMod(d.cursor+i,Samples.ITEMS.size());
                    return sample.withQuantity(Math.min(sample.getQuantity(),max));
                }
                return null;
            }
        };
    }
}
