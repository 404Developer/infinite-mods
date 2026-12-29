package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3i;

/** Held tool inventory and a read-only view of the network at the chosen contact. */
public final class NetworkTool extends BlockScreen {
    private static final int PAGE=10;
    private final Handheld.Handle handle;
    private final UpgradeKit.Tray tray=new UpgradeKit.Tray();
    private final Device target;
    private String reply="Inventory";
    private int page,pages;
    private final NetworkMeter meter;
    private List<ItemStack> displayed=List.of();

    private NetworkTool(PlayerRef user,World world,Handheld.Handle handle,Vector3i p,Device target) {
        super(user,world,p,PanelTheme.page(user,"Pages/Infinite/Lattice_NetworkTool.ui"));
        this.handle=handle;
        meter=new NetworkMeter(user);
        this.target=target;
        tray.selected=handle.original;
    }

    public static NetworkTool open(PlayerRef user,ItemContainer bar,short slot,Vector3i hit) {
        var actor=user.getReference();
        if (actor==null || !actor.isValid() || slot<0 || slot>=bar.getCapacity()) return null;
        var handle=new Handheld.Handle(user,bar,slot,bar.getItemStack(slot));
        if (!UpgradeKit.tool(handle.original) || !handle.valid()) return null;
        World w=actor.getStore().getExternalData().getWorld();
        var device=hit==null ? null : Device.at(w,hit.x,hit.y,hit.z);
        var screen=new NetworkTool(user,w,handle,hit==null ? new Vector3i() : hit,device);
        return screen.permitInput() ? screen : null;
    }

    @Override protected boolean isThere() {
        if (!handle.valid()) return false;
        if (target==null) return true;
        var actor=playerRef.getReference();
        var body=actor.getStore().getComponent(actor,TransformComponent.getComponentType());
        return body!=null && body.getPosition().distanceSquared(x+.5,y+.5,z+.5)<=64
            && Device.at(world,x,y,z)==target;
    }

    @Override protected boolean permitInput() {
        if (!isThere()) return false;
        if (target==null || !MachinePermissions.registered()) return true;
        var block=Blocks.type(world,x,y,z);
        return block!=null && MachinePermissions.check(new MachinePermissions.Contact(world,playerRef.getUuid(),x,y,z,
            Direction.DOWN,MachinePermissions.Kind.USE,UpgradeKit.TOOL,block,handle.original,""))!=MachinePermissions.Decision.DENY;
    }

    private ItemContainer inventory() {
        var actor=playerRef.getReference();
        return InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
    }

    @Override protected List<Slot> slots() { return List.of(Slot.output("Badge",handle.bar,handle.slot)); }
    @Override protected boolean sampleClick(Slot slot,ItemStack held) { return true; }
    @Override protected List<String> previewGrids() { return List.of("Kit","Parts"); }
    @Override protected List<String> buttons() { return List.of("Previous","Next","Units","EnergyUnits","ExportGrid","PickPlace"); }
    @Override protected String clickModifierPrefix() { return "Lattice_Select_"; }
    @Override protected java.util.function.BooleanSupplier localClickModifier() {
        return LocalControlKey.forPlayer(playerRef);
    }
    @Override protected void showClickModifier(View v,boolean held) {
        v.visible("#ClickCue",held);
        v.bounds("#Reply",140,192,held ? 146 : 202,26);
    }
    @Override protected List<String> dragGrids() { return List.of(STORAGE,HOTBAR,"Kit"); }
    private boolean placing,pickOne;
    private String picked;
    private int start;
    private ItemStack seen;

    private boolean available(String grid,int index) {
        if (!hasSlot(grid,index)) return false;
        if (grid.equals("Kit")) return tray.valid(inventory());
        var carried=carriedGrid(grid);
        return carried!=null && index<carried.getCapacity() && !(carried==handle.bar && index==handle.slot)
            && displayed(grid,index,carried.getItemStack((short)index));
    }
    @Override protected boolean targetClick(String grid,int index,boolean right,boolean current) {
        if (!placing) return false;
        if (!current || !available(grid,index)) { reply="Select a card or inventory slot"; return true; }
        if (picked==null) {
            seen=displayedStack(grid,index);
            if (!ItemStack.isEmpty(seen)) {
                picked=grid;
                pickOne=right;
                start=index;
                reply="Choose the destination slot";
            }
        } else if (!seen.equals(displayedStack(picked,start))) {
            picked=null;
            reply="Slot changed. Pick again";
        } else drop(picked,start,grid,index,seen.getQuantity(),pickOne || right);
        return true;
    }
    @Override protected void drop(String source,int from,String target,int to,int count,boolean right) {
        placing=false;
        picked=null;
        if (!available(source,from) || !available(target,to) || source.equals(target) && from==to) {
            reply="Move cancelled";
            return;
        }
        var src=carriedGrid(source);
        var dst=carriedGrid(target);
        if (src==null && dst==null) reply=tray.move(inventory(),from,to);
        else if (src==null) reply=tray.remove(inventory(),from,null,dst,to);
        else if (dst==null) reply=tray.put(inventory(),src.getItemStack((short)from),to);
        else {
            int n=com.hytaleinfinite.api.item.Containers.move(src,(short)from,dst,(short)to,right ? 1 : count);
            reply=n>0 ? "Moved "+n : "Choose an empty or matching slot";
        }
        handle.original=tray.selected;
    }
    @Override protected boolean requiresCurrentView(String button) { return true; }

    @Override protected boolean carriedClick(ItemContainer carried,short slot,boolean right,boolean current) {
        if (current) {
            var held=carried.getItemStack(slot);
            if (!ItemStack.isEmpty(held)) {
                reply=tray.put(inventory(),held);
                handle.original=tray.selected;
            }
        }
        return true;
    }

    @Override protected void previewClick(String grid,int index,boolean right) {
        if (grid.equals("Kit")) {
            reply=tray.remove(inventory(),index,null);
            handle.original=tray.selected;
        } else if (index>=0 && index<displayed.size()) {
            meter.select(displayed.get(index).getItemId().substring(8));
        }
    }

    @Override protected void click(String button) {
        picked=null;
        placing=button.equals("PickPlace") && !placing;
        switch (button) {
            case "PickPlace" -> reply=placing ? "Choose a card to move" : "Move cancelled";
            case "Previous" -> page=Math.max(0,page-1);
            case "Next" -> page=Math.min(pages-1,page+1);
            case "Units" -> { if (target!=null) reply=meter.toggleTime(); }
            case "EnergyUnits" -> { if (target!=null) reply=meter.toggleEnergy(); }
            case "ExportGrid" -> {
                reply=meter.export(target==null ? null : target.grid);
                if (reply.isEmpty()) close();
            }
        }
    }

    @Override protected void show(View view) {
        for (String grid:dragGrids()) view.draggable("#"+grid,!placing);
        var kit=UpgradeKit.icons(handle.original);
        view.slots("#Kit",kit);
        view.text("#Credit","UPGRADE CARDS    /    "+kit.stream().filter(s->!ItemStack.isEmpty(s)).count()+" of 9");
        view.text("#Hint","Drag cards between your inventory and the tool.");
        view.text("#PickPlaceText",placing ? "Cancel move" : "Pick & place");
        view.text("#Reply",reply.isEmpty() ? "YOUR BAG    /    Choose an upgrade card below" : reply);
        var g=target==null ? null : target.grid;
        view.visible("#Units",g!=null);
        view.visible("#EnergyUnits",g!=null);
        view.visible("#ExportGrid",g!=null && meter.canExport());
        view.visible("#Parts",g!=null);
        view.visible("#Previous",false);
        view.visible("#Next",false);
        if (g==null) {
            for (int slot=0;slot<PAGE;slot++) view.visible("#Fault"+slot,false);
            view.text("#Network","NO CONNECTION");
            view.text("#Channels","Use the tool on a Lattice block");
            view.text("#Capacity","to inspect a network.");
            for (var label:List.of("#Supply","#Draw","#Components","#Page","#Detail","#PartRate")) view.text(label,"");
            displayed=List.of();
            meter.select("");
            return;
        }
        var parts=meter.sample(g);
        var groups=parts.groups();
        view.text("#Network","NETWORK    /    "+parts.serial());
        view.text("#Channels",meter.channels);
        view.text("#Capacity",meter.capacity());
        view.text("#Supply",meter.supply());
        view.text("#Draw",meter.draw());
        view.text("#UnitText",meter.timeButton());
        view.text("#EnergyText",meter.energyButton());
        view.text("#Components",(meter.linked ? "LINKED" : "LOCAL")+"    /    "+parts.status());
        pages=Math.max(1,Math.ceilDiv(groups.size(),PAGE));
        page=Math.clamp(page,0,pages-1);
        var icons=new ArrayList<ItemStack>();
        int i=0;
        for (var e:groups.entrySet()) {
            if (i++<page*PAGE) continue;
            int missing=e.getValue().missing();
            String marker="#Fault"+icons.size();
            view.visible(marker,missing>0);
            if (missing>0) view.text(marker,"! "+missing);
            icons.add(new ItemStack("Lattice_"+e.getKey(),e.getValue().count()));
            if (icons.size()==PAGE) break;
        }
        for (int slot=icons.size();slot<PAGE;slot++) view.visible("#Fault"+slot,false);
        displayed=icons;
        view.slots("#Parts",icons);
        var selection=meter.selection();
        var selected=groups.get(selection);
        view.text("#Detail",selected==null ? "Channels     "+meter.rate(parts.draw())
            : selected.count()+" × "+selection.replace('_',' '));
        view.text("#PartRate",selected==null ? "Click a part for power use" : meter.describe(selection,selected));
        view.visible("#Previous",page>0);
        view.visible("#Next",page+1<pages);
        view.text("#Page",(page+1)+" / "+pages);
    }
}
