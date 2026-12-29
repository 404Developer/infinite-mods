package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Request edits are ghost samples. The lower grid alone can take real stacks. */
final class StockPanel {
    private final Device d;
    private int selected;
    private long displayed=-1;
    private boolean transfer;
    boolean requesting() { return !transfer; }
    private enum Edit { TARGET, PRIORITY, DURABILITY }
    private Edit edit=Edit.TARGET;
    StockPanel(Device d) { this.d=d; }
    private Stocking.Slot current() { return d.stock().slots[selected]; }

    String inventory(ItemContainer source,short index,boolean right,ItemContainer pockets) {
        return inventory(source,index,right,Integer.MAX_VALUE,pockets);
    }

    private String inventory(ItemContainer source,short index,boolean right,int limit,ItemContainer pockets) {
        ItemStack held=source.getItemStack(index);
        if (ItemStack.isEmpty(held)) return "";
        int count=Math.min(limit,held.getQuantity());
        String liquid=FluidContainers.fluid(held);
        if (!transfer) {
            boolean fluid=right && !liquid.isEmpty();
            return d.requestStock(selected,held,fluid,fluid ? 1000 : count)
                ? "Request set" : "Choose an item or a filled container";
        }
        if (!d.buffered()) return "Set a request or switch to Local only";
        if (!liquid.isEmpty() || FluidContainers.empty(held)) {
            return FluidContainers.exchange(new Stocking.Tank(d,selected),source,index,held,pockets)
                ? "Transferred" : "Check contents and request";
        }
        int moved=Containers.move(source,index,d.stockSlot(selected),right ? 1 : count);
        return moved>0 ? "Deposited "+moved : "Check slot and request";
    }

    String place(String grid,int slot,ItemContainer source,short from,boolean single,int count,ItemContainer pockets) {
        if (slot<0 || slot>=Stocking.SLOTS || stale()) return "Interface changed";
        selected=slot;
        edit=Edit.TARGET;
        transfer=grid.equals("OnHand");
        return inventory(source,from,single,count,pockets);
    }

    String take(int index,int max,SlotPort destination) {
        if (index<0 || index>=Stocking.SLOTS || stale()) return "Interface changed";
        var s=d.stock().slots[index];
        if (s.volume>0) return "Use an empty container";
        if (ItemStack.isEmpty(s.held)) return "Slot empty";
        int n=destination.insert(s.held.withQuantity(Math.min(s.held.getQuantity(),max)),false);
        if (n<=0) return "Choose a slot with room";
        s.add(s.held,-n);
        d.changed();
        return "Took "+n;
    }

    String select(String grid,int slot,boolean right,ItemContainer pockets) {
        if (slot<0 || slot>=Stocking.SLOTS) return "";
        selected=slot;
        edit=Edit.TARGET;
        transfer=grid.equals("OnHand");
        if (!transfer) return "Select an inventory sample";
        var s=current();
        if (s.volume>0) return "Ctrl-click an empty container";
        if (ItemStack.isEmpty(s.held)) return "";
        int n=ContainerPort.of(pockets).insert(right ? s.held.withQuantity(1) : s.held,false);
        if (n>0) {
            s.add(s.held,-n);
            d.changed();
        }
        return n==0 ? "Inventory full" : "Took "+n;
    }

    String click(String button,String input,int step,boolean backwards) {
        switch (button) {
            case "Previous" -> selected=(selected+8)%9;
            case "Next" -> selected=(selected+1)%9;
            case "Source" -> transfer=!transfer;
            case "Mode" -> { d.mode=Math.floorMod(d.mode+(backwards ? -1 : 1),3); d.changed(); }
            case "Face" -> edit=OptionCycle.step(edit,backwards,
                d.has("Fuzzy") ? null : java.util.EnumSet.of(Edit.TARGET,Edit.PRIORITY));
            case "Action" -> d.requestStock(selected,null,false,0);
            case "Plus","Minus","Set" -> {
                var s=current();
                if (edit==Edit.DURABILITY && !d.has("Fuzzy")) return "Fit a Fuzzy Card";
                long value=switch (edit) {
                    case TARGET -> s.amount;
                    case PRIORITY -> d.priority;
                    case DURABILITY -> d.durability;
                };
                try {
                    value=switch (button) {
                        case "Set" -> Quantity.parse(input);
                        case "Plus" -> value+step;
                        default -> value-step;
                    };
                } catch (NumberFormatException ex) { return Quantity.INVALID; }
                if (edit==Edit.PRIORITY) d.priority(Math.clamp(value,Integer.MIN_VALUE,Integer.MAX_VALUE));
                else if (edit==Edit.DURABILITY) { d.durability=Math.clamp(value,0,99); d.changed(); }
                else if (s.requested()) {
                    s.amount=Math.clamp(value,1,s.limit());
                    d.changed();
                } else return "Choose a sample first";
            }
        }
        return "";
    }

    private static ItemStack icon(Stocking.Slot s) {
        if (s.volume<=0) return s.held==null ? ItemStack.EMPTY : s.held;
        var filled=FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),s.fluid);
        return (filled==null ? new ItemStack(FluidContainers.EMPTY) : filled).withQuantity(s.volume);
    }

    boolean stale() { return displayed!=d.inventoryRevision; }

    void show(BlockScreen.View view,String reply,Function<ItemStack,String> name) {
        displayed=d.inventoryRevision;
        view.visible("#Index",false);
        view.visible("#Search",false);
        view.visible("#Sort",false);
        view.visible("#StockHeader",true);
        view.visible("#StockCaption",true);
        view.visible("#StockLabel",true);
        view.visible("#Targets",true);
        view.visible("#OnHand",true);
        view.text("#SourceText",transfer ? "Transfer" : "Set targets");
        view.text("#StockHeader",transfer ? "Ctrl-click to deposit" : "Ctrl-click to request");
        var targets=new ArrayList<ItemStack>();
        var held=new ArrayList<ItemStack>();
        for (var s:d.stock().slots) {
            targets.add(s.requested() ? s.target.withQuantity(s.amount) : ItemStack.EMPTY);
            held.add(icon(s));
        }
        view.slots("#Targets",targets);
        view.slots("#OnHand",held);
        var s=current();
        String unit=s.liquid()!=null ? " mB" : "";
        view.text("#Page","Slot "+(selected+1)+" of 9     /     "+(s.requested() ? s.amount+unit+" requested" : "No request"));
        view.text("#BayTitle","INTERFACE    /    SLOT "+(selected+1));
        view.visible("#Focus",true);
        view.slots("#Focus",List.of(s.requested() ? s.target : icon(s)));
        view.text("#Summary",d.mode==1 ? "Local storage only" : d.offlineBuffer() ? "Offline   /   Local slots" : !d.buffered() ? "Direct network access" : d.mode==2 && !d.stock().active() ? "Nine slots   /   Auto return" : "Automatic restocking");
        view.text("#Detail","Held   /   "+(s.volume>0 ? s.volume+" mB "+s.fluid : ItemStack.isEmpty(s.held)
            ? "Empty" : s.count()+" × "+name.apply(s.held)));
        view.visible("#Card",true);
        view.visible("#SlotsText",false);
        view.text("#Selection",s.requested() ? "Target   /   "+(s.liquid()!=null ? s.liquid() : name.apply(s.target)) : "Free slot");
        view.text("#Cost",s.requested() ? "Limit   /   "+s.limit()+unit : "Ctrl-click a target to edit");
        view.text("#CostMore",d.status);
        view.visible("#Mode",true);
        view.text("#ModeText",d.mode==2 ? "Slots" : d.mode==0 ? "Network" : "Local only");
        view.visible("#Face",true);
        if (edit==Edit.DURABILITY && !d.has("Fuzzy")) edit=Edit.TARGET;
        view.text("#FaceText",edit==Edit.TARGET ? "Edit priority"
            : edit==Edit.PRIORITY && d.has("Fuzzy") ? "Edit durability" : "Edit amount");
        view.visible("#Minus",true);
        view.visible("#Plus",true);
        view.visible("#Set",true);
        view.visible("#Amount",true);
        view.text("#Value",switch (edit) {
            case TARGET -> "Target   "+s.amount+unit;
            case PRIORITY -> "Priority   "+d.priority;
            case DURABILITY -> CellRules.label(d.durability);
        });
        view.visible("#Action",s.requested());
        view.text("#ActionText","Clear request "+(selected+1));
        view.visible("#Cable",d.host!=null);
        view.text("#Hint",transfer ? "Click stock to withdraw" : "Right-click a filled vessel for fluid");
        view.text("#Reply",reply);
    }
}
