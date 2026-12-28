package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.ui.BlockScreen.View;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** The six-way port, a loose cable and a fitted plate all use the same visibility and payment rules. */
final class LinkControls {
    private final PlayerRef player;
    private final World world;
    private final GlyphNode node;
    private String message="";
    LinkControls(PlayerRef player,World world,GlyphNode node) {
        this.player=player;
        this.world=world;
        this.node=node;
    }

    private boolean allowed(long at,Direction dir,Kind kind,ItemStack item) {
        var block=Blocks.type(world,x(at),y(at),z(at));
        return block!=null && (!MachinePermissions.registered() || MachinePermissions.check(
            new MachinePermissions.Contact(world,player.getUuid(),x(at),y(at),z(at),dir,kind,
                "Glyph_"+node.kind,block,item,kind==Kind.PLACE?item.getItemId():""))!=MachinePermissions.Decision.DENY);
    }

    private void give(ItemPort bag,ItemStack item) {
        if (bag.insert(item,false)==0)
            DroppedItems.drop(world,x(node.pos)+.5,y(node.pos)+.7,z(node.pos)+.5,item);
    }

    void click(String key) {
        var ref=player.getReference();
        if (ref==null || !ref.isValid() || GlyphNode.at(world,node.pos)!=node) return;
        if (key.startsWith("Share") && node.link()) {
            node.toggleShare(world,key.charAt(5)-'0');
            message="";
            return;
        }
        if (!node.plate() && !node.cable()) return;
        boolean unclip=key.equals("Unclip");
        boolean remove=node.plate() && (unclip || node.fittedCable);
        Direction dir=node.plate()?LinkPlate.mount(world,node.pos):Direction.ALL[key.charAt(5)-'0'];
        String id=node.cable() || unclip?LinkPlate.PLATE:LinkPlate.CABLE;
        var item=new ItemStack(id);
        if (!allowed(node.pos,dir,remove?Kind.BREAK:Kind.PLACE,item) ||
                !allowed(offset(node.pos,dir),dir,Kind.USE,ItemStack.EMPTY)) {
            message="Protected";
            return;
        }
        if (node.cable() && !LinkPlate.supported(world,node.pos,dir)) {
            message="Choose a solid support";
            return;
        }
        var bag=ContainerPort.of(InventoryComponent.getCombined(ref.getStore(),ref,InventoryComponent.STORAGE_HOTBAR_BACKPACK));
        if (remove) {
            if (unclip?LinkPlate.unclip(world,node):LinkPlate.fit(world,node,false)) {
                give(bag,item);
                message=unclip?"Plate removed":"Cable removed";
            } else message="Device changed";
            return;
        }
        var taken=bag.extract(1,item::isStackableWith,false);
        if (ItemStack.isEmpty(taken)) {
            message=node.cable()?"Carry a Link Plate":"Carry a Data Cable";
            return;
        }
        if (node.cable()?LinkPlate.onCable(world,node,dir):LinkPlate.fit(world,node,true))
            message=node.cable()?"Plate fitted":"Cable fitted";
        else {
            give(bag,taken);
            message="Cannot fit that part here";
        }
    }

    void show(View view) {
        boolean cable=node.cable();
        if (node.plate()) {
            view.text("#State",!node.fittedCable?"Plate only":node.shares(0)?"Connected":"Hidden");
            view.text("#CableState",node.fittedCable?"Data Cable fitted":"No Data Cable");
            view.text("#CableLabel",node.fittedCable?"Take cable":"Fit cable");
            view.text("#Toggle",(node.hiddenFaces&1)==0?"Hide":"Share");
            view.text("#Notice",message);
        } else if (cable) view.text("#State",message.isEmpty()?"Fit a Link Plate":message);
        else view.text("#State",(6-Integer.bitCount(node.hiddenFaces))+" of 6 faces shared");
        for (int i=0;i<(node.plate()?1:6);i++) {
            Direction dir=cable?Direction.ALL[i]:Devices.face(world,node,Devices.SIDES.get(i));
            long at=offset(node.pos,dir);
            var block=Blocks.type(world,x(at),y(at),z(at));
            boolean shared=!cable && node.shares(i);
            String detail="Empty",address="";
            boolean supported=false;
            if (block!=null && !Blocks.isClear(block)) {
                if (!allowed(at,dir,Kind.USE,ItemStack.EMPTY)) detail="Restricted";
                else {
                    supported=LinkPlate.supported(world,node.pos,dir);
                    var port=Devices.describe(world,at,dir);
                    if (port!=null && (port.glyph()==null || !port.glyph().wired())) {
                        detail=port.types().split(" ")[0].replace('_',' ');
                        if (shared) address=node.address(world,dir,port.types());
                    } else detail=supported?"No peripheral":"Network connection";
                }
            }
            if (node.plate()) {
                view.text("#Mount","Mounted to "+dir.name().toLowerCase(java.util.Locale.ROOT)+"   /   "+detail);
                view.text("#Address",address.isBlank()?"No shared address":address);
                return;
            }
            view.text("#Device"+i,detail);
            view.text("#Address"+i,address);
            view.text("#Sharing"+i,cable?(supported?"Available":""):(shared?"Shared":"Hidden"));
            view.text("#Toggle"+i,cable?"Fit plate":shared?"Hide":"Share");
            if (cable) view.visible("#Share"+i,supported);
        }
    }
}
