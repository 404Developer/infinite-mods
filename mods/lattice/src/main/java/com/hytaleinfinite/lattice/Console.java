package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import org.joml.Vector3i;

public final class Console extends BlockScreen {
    // The short path and the full controls share the same tab, selection and transaction.
    private boolean fullControls, helpOpen, suppliedOnly, jumpToOutput;
    private int costPage;
    private RecipeStock recipeStock;
    private Grid displayedGrid;
    private long displayedStock;
    private int stockCooldown;

    // Generated covers have a generic item name with the material appended.
    // In the picker, display them the way players type them, e.g. Stone Facade.
    private static String productName(String name) {
        int cut=name.indexOf("   /   ");
        return cut<0 ? name : name.substring(cut+7)+" "+name.substring(0,cut);
    }
    // Section IDs match the named ItemGrids in both themes. They describe a
    // view only. A drop never supplies an item or an amount to create.
    private static final List<String> SECTIONS=List.of(
        "Storage","Hotbar","Index","CraftGrid","CraftResult","ProductIcon",
        "Bay0","Bay1","Bay2","Bay3","Bay4","Bay5",
        "Bay6","Bay7","Bay8","Bay9","Fit0","Fit1",
        "Fit2","Fit3","Fit4","Fit5","Fit6","Fit7",
        "Fit8","Fit9","Fit10","Fit11","Card","Card1",
        "Card2","Card3","Card4","PortCard0","PortCard1","PortCard2",
        "Output","Targets","OnHand","Samples","Example","ToolSlots",
        "Focus","Provider0","Provider1","Provider2","Provider3","Provider4",
        "Provider5","Provider6","Provider7","Provider8","Provider9","Provider10",
        "Provider11","Provider12","Provider13","Provider14","Provider15","Provider16",
        "Provider17","Provider18","Provider19","Provider20","Provider21","Provider22",
        "Provider23");
    @Override protected List<String> dragGrids() { return SECTIONS; }

    @Override protected ItemStack dragKey(String grid,int index) {
        // The compact icon's description includes the changing stock count.
        if ("Index".equals(grid) && index>=0 && index<shown.size() && shown.get(index)!=null)
            return shown.get(index).icon;
        return super.dragKey(grid,index);
    }

    @Override protected boolean fixedDrop(String source,String target) {
        return fixedSlot(source) && fixedSlot(target);
    }

    @Override protected boolean fixedClick(String grid) {
        // A mode change can turn a regular deposit into permanent disposal.
        if (condenser!=null && device.mode==2 && (STORAGE.equals(grid) || HOTBAR.equals(grid))) return false;
        return (device.inscriber() || MachineMeters.supported(device)) && fixedSlot(grid);
    }

    private boolean fixedSlot(String grid) {
        return STORAGE.equals(grid) || HOTBAR.equals(grid) || "CraftGrid".equals(grid) && trayVisible()
            || (device.inscriber() || MachineMeters.supported(device)) && physical(grid)!=null;
    }

    private record Pick(String grid,int index,ItemStack seen,boolean one) {}
    private boolean placing,sendBag;
    @Override protected String clickModifierPrefix() { return "Lattice_Select_"; }
    @Override protected java.util.function.BooleanSupplier localClickModifier() {
        return LocalControlKey.forPlayer(playerRef);
    }
    @Override protected void showClickModifier(View v,boolean held) {
        v.visible("#ClickCue",held);
        v.bounds("#Reply",144,6,held ? 288 : 344,26);
    }
    private List<Row> paintRows=List.of();
    private Pick picked;

    private boolean trayVisible() { return onGrid() || home() && manual() && !expanded; }
    private boolean middle() { return trayVisible() || drafting(); }
    private boolean immediate() { return manual() && tab()==Tab.Recipes && !recipe.isEmpty() && !reviewing(); }

    private void moveControls(View v) {
        boolean compact=middle();
        // Stock, current work and the four real bag rows plus hotbar stay aligned.
        v.visible("#Middle",compact);
        v.visible("#StripLabel",onGrid() || drafting() && fullControls);
        v.visible("#PickPlace",!expanded && device.host==null);
        v.visible("#MountedMove",!expanded && device.host!=null);
        v.text("#MountedMoveText",placing ? "Cancel move" : "Pick & place");
        v.text("#PickPlaceText",placing ? "Cancel move" : "Pick & place");
        v.visible("#GridTips",onGrid());
        v.visible("#CraftSystem",onGrid());
        boolean direct=immediate();
        v.visible("#SendTo",direct);
        if (direct) {
            v.bounds("#SendTo",529,workList() ? 427 : 478,256,38);
            v.visible("#SystemActive",!sendBag);
            v.visible("#BagActive",sendBag);
        }
        if (!compact) return;
        v.visible("#Freeze",false);
        v.visible("#Pace",false);
        v.visible("#TrayBag",!drafting());
        v.visible("#TraySystem",!drafting());
        v.visible("#StockLeft",drafting());
        v.visible("#StockRight",drafting());
        v.text("#ResultName",drafting() ? "PATTERN" : "RESULT");
        if (drafting()) v.text("#ResultCount","");
        v.visible("#Pin",false);
    }

    private void showTray(View v,CraftingRecipe shownRecipe) {
        if (!middle()) return;
        var current=drafting() || onGrid() ? shownRecipe : matrix().current();
        if (trayVisible()) {
            var result=matrix().preview(current);
            v.slots("#CraftGrid",matrix().items());
            v.slots("#CraftResult",List.of(result));
            v.text("#StripLabel",ItemStack.isEmpty(result) ? "Drag ingredients to the grid" : productName(label(result)));
            v.text("#ResultCount",ItemStack.isEmpty(result) ? "" : "x"+result.getQuantity()+" per batch");
        } else {
            v.visible("#StockHeader",false);
            v.visible("#Search",true);
            v.visible("#Index",true);
            v.text("#StripLabel","Samples only   /   Slot "+(draft.selected()+1));
            v.text("#SampleCaption","Stock   "+(page+1)+" / "+pages);
            v.text("#ResultCount",current==null ? "" : "Click to encode");
        }
    }

    private String direct(CraftTarget target) {
        if (!immediate()) return "Choose a recipe";
        var recipient=TerminalRecipient.of(world,playerRef,pockets());
        String result=recipient==null ? "Player unavailable" : Crafting.craft(device,recipe,recipient,target);
        jumpToOutput=false;
        if (!result.isEmpty()) return result;
        if (!target.system()) return "Crafted to inventory";
        jumpToOutput=visibleResult(Crafting.output(Crafting.find(recipe)));
        return jumpToOutput ? "Crafted to storage" : "Stored / Hidden by View Cell";
    }

    private String makeTray(int amount,CraftTarget target) {
        run=null;
        if (!trayVisible() || matrix().stale()) return "Check the grid again";
        String status=matrix().craft(pockets(),amount,target);
        if (!status.startsWith("Crafted ") || status.startsWith("Crafted /")) return status;
        return status+(target.system() ? " to system" : " to inventory");
    }

    private boolean placement(String button) {
        if (button.equals("PickPlace") || button.equals("MountedMove")) {
            if (!expanded) {
                placing=!placing;
                run=null;
                picked=null;
                reply=placing ? "Choose the item to move" : "Move cancelled";
            }
            return true;
        }
        placing=false;
        picked=null;
        switch (button) {
            case "SendSystem","SendBag" -> {
                if (immediate()) {
                    sendBag=button.equals("SendBag");
                    jumpToOutput=false;
                    reply=sendBag ? "Craft once to your inventory" : "Craft once to the system";
                }
            }
            case "TrayBag","TraySystem","CraftSystem" -> {
                if (trayVisible()) reply=makeTray(button.equals("CraftSystem") && onGrid() ? batches : 1,
                    button.equals("TrayBag") ? CraftTarget.pack(pockets()) : CraftTarget.SYSTEM);
            }
            case "StockLeft","StockRight" -> {
                if (drafting()) page=Math.clamp(page+(button.equals("StockLeft") ? -1 : 1),0,pages-1);
            }
            default -> { return false; }
        }
        return true;
    }

    private boolean accessible(String grid,int index) {
        if (!gridShown(grid) || !hasSlot(grid,index)) return false;
        var carried=carriedGrid(grid);
        if (carried!=null) return !expanded && index<carried.getCapacity()
            && !(handle!=null && carried==handle.bar && index==handle.slot)
            && displayed(grid,index,carried.getItemStack((short)index));
        return switch (grid) {
            case "Index" -> !workList() && !explain() && !editing() && !onProviders()
                && assembly==null && stockPanel==null && !pinning && !bulk && !confirmDeposit;
            case "CraftGrid","CraftResult" -> trayVisible() && !matrix().stale();
            case "Samples","Example" -> drafting();
            case "ProductIcon" -> workList() && immediate();
            case "Targets","OnHand" -> stockPanel!=null || assembly!=null || editing();
            case "ToolSlots" -> cardSlot() && kit.valid(pockets());
            case "Focus" -> !home() && !workList();
            default -> {
                if (ProviderPanel.ROWS.contains(grid)) yield onProviders();
                var slot=physical(grid);
                yield !home() && !workList() && slot!=null && displayed(grid,0,slot.items().getItemStack(slot.slot()));
            }
        };
    }

    private Slot physical(String grid) {
        for (var s:slots) if (s.grid().equals(grid)) return s;
        return null;
    }

    @Override protected boolean targetClick(String grid,int index,boolean right,boolean current) {
        if (device.inscriber() || MachineMeters.supported(device)) {
            var slot=physical(grid);
            if (device.inscriber() && slot!=null && slot.items()==device.bays() && device.stroke>0) {
                reply=PRESS_BUSY;
                return true;
            }
            // A second viewer may have moved this print since the last
            // acknowledged page. Never withdraw its replacement by mistake.
            if (slot!=null && (index!=0 || !current || !gridShown(grid)
                    || !displayed(grid,0,slot.items().getItemStack(slot.slot())))) {
                reply="Slot changed. Pick again";
                return true;
            }
        }
        if (!placing) return false;
        if (!current || !accessible(grid,index)) {
            reply="Pick a visible slot";
            return true;
        }
        if (picked==null) {
            var item=displayedStack(grid,index);
            if (ItemStack.isEmpty(item)) reply="Choose a filled slot first";
            else {
                picked=new Pick(grid,index,item,right);
                reply="Place "+label(item)+" in a slot";
            }
        } else {
            var p=picked;
            if (p.grid.equals(grid) && p.index==index || !p.seen.equals(displayedStack(p.grid,p.index))) {
                picked=null;
                placing=false;
                reply="Move cancelled";
            } else drop(p.grid,p.index,grid,index,p.one || right ? 1 : p.seen.getQuantity(),p.one || right);
        }
        return true;
    }

    @Override protected void drop(String source,int from,String target,int to,int count,boolean right) {
        placing=false;
        picked=null;
        run=null;
        if (refreshDraft() || !accessible(source,from) || !accessible(target,to)
                || source.equals(target) && from==to || count<1) {
            reply="Slot changed. Pick again";
            return;
        }
        var held=displayedStack(source,from);
        if (ItemStack.isEmpty(held)) return;
        // A compact badge renders a single icon in place of the stock number.
        // An ordinary left drag on that icon still means a stack.
        if (source.equals("Index") && from<shown.size() && shown.get(from)!=null
                && held.getQuantity()==1 && shown.get(from).amount>1) {
            if (!right && count==1) count=held.getItem().getMaxStack();
        } else count=Math.min(count,held.getQuantity());
        reply=route(source,(short)from,target,(short)to,right ? 1 : count,right);
    }

    private static final String NO_DROP="Choose a compatible slot";
    private static final String PRESS_BUSY="Press in use";

    private String route(String source,short from,String target,short to,int count,boolean right) {
        var origin=carriedGrid(source);
        var bag=carriedGrid(target);
        var destination=bag==null ? null : new SlotPort(bag,to,count);
        boolean grid=target.equals("CraftGrid");
        boolean system=target.equals("Index") && (onGrid() || tab()==Tab.Items || tab()==Tab.All)
            && !jobs.inventory && !reviewing();
        if (source.equals("CraftResult") || source.equals("ProductIcon")) {
            if (bag==null && !system) return "Drop on your bag or system";
            var end=bag==null ? CraftTarget.SYSTEM : new CraftTarget(bag,to);
            return source.equals("CraftResult") ? makeTray(1,end) : direct(end);
        }
        if (source.equals("CraftGrid")) {
            if (system) return matrix().returnItems(true,pockets(),from,count);
            if (grid || bag!=null) return matrix().move(from,to,count,bag);
            return NO_DROP;
        }
        if (source.equals("Index")) {
            if (from>=shown.size() || shown.get(from)==null || reviewing()) return "Stock changed";
            var row=shown.get(from);
            if (tab()==Tab.Returns && bag!=null)
                return ProviderReturns.take(device,Integer.parseInt(row.key),row.icon,right,destination);
            if (jobs.inventory) return jobs.group==0 && bag!=null ? jobs.take(row.icon,right,destination) : "Preview only";
            if (row.fluid || row.key.startsWith("make/") || IndexEntry.marker(row.icon.getItemId()))
                return "Choose an item in stock";
            if (!portable && !device.online()) return "Network offline";
            if (drafting() && target.equals("Samples")) return sample(to,row.icon.withQuantity(1),true);
            if (!onGrid() && tab()!=Tab.Items && tab()!=Tab.All && !drafting()) return "Preview only";
            if (device.conversion() && !Monitor.matches(device,row.icon)) return "Sample changed";
            int max=(int)Math.min(row.amount,Math.min(count,row.icon.getItem().getMaxStack()));
            if (grid) return matrix().pull(row.icon,max,to);
            if (bag==null || max<=0) return NO_DROP;
            int n=Machines.move(world,device.pos,portable ? handle : stockStorage(),destination,
                max,row.icon::isStackableWith,portable ? null : new TransferPower(device,handle));
            if (n>0 && pins!=null) pins.collected(row.icon,null);
            return n>0 ? "Took "+n : transferIssue("No room or stock changed",1,false);
        }
        if (source.equals("Samples")) {
            if (target.equals("Samples")) {
                draft.move(from,to);
                matchSamples();
                saveDraft();
                return "Samples moved";
            }
            if (bag!=null || target.equals("Index")) {
                draft.select(from,true);
                matchSamples();
                saveDraft();
                return "Sample cleared";
            }
            return NO_DROP;
        }
        if (source.equals("ToolSlots")) {
            if (target.equals("ToolSlots")) return kit.move(pockets(),from,to);
            var slot=physical(target);
            boolean fit=slot!=null && slot.items()==device.card();
            if (bag==null && !fit) return NO_DROP;
            var result=kit.remove(pockets(),from,fit ? device : null,bag,fit ? slot.slot() : to);
            if (result.equals("Card fitted")) inventoryChanged();
            return result;
        }
        if (onProviders() && (bag!=null && ProviderPanel.ROWS.contains(source)
                || origin!=null && ProviderPanel.ROWS.contains(target))) {
            String state=providers.select(origin==null ? source : target,origin==null ? from : to,false,pockets());
            if (!state.startsWith("Slot ")) return state.isEmpty() ? "Provider changed" : state;
            return origin==null ? providers.take("Take",bag,to) : providers.insert(origin,from);
        }
        if (bag!=null) {
            if (origin!=null) return transfer(origin,from,bag,to,count,true);
            if (stockPanel!=null && source.equals("OnHand")) return stockPanel.take(from,count,destination);
            if (assembly!=null && (source.equals("Targets") || source.equals("OnHand"))) {
                if (device.assembly!=null || device.sharedWork!=null) return "Provider order in progress";
                var tray=source.equals("OnHand") ? device.result() : device.craftingGrid();
                if (!displayed(source,from,tray.getItemStack(from))) return "Slot changed";
                return transfer(tray,from,bag,to,count,false);
            }
            var slot=physical(source);
            if (slot!=null) {
                if (device.inscriber() && device.stroke!=0 && slot.items()==device.bays()) return PRESS_BUSY;
                return transfer(slot.items(),slot.slot(),bag,to,count,false);
            }
            return "Sample or display only";
        }
        if (origin!=null) {
            var held=origin.getItemStack(from);
            if (bench() && target.equals("Index")) return stageFilter(held,right);
            if (condenser!=null && target.equals("Focus")) return condenser.feed(origin,from,count,pockets());
            if (grid) return matrix().add(origin,from,count,to);
            if (target.equals("Samples")) return sample(to,held.withQuantity(count),right);
            if (target.equals("ToolSlots")) return kit.put(pockets(),held,to);
            if (target.equals("Targets") || target.equals("OnHand")) {
                if (editing()) {
                    var result=editor.place(target,to,held.withQuantity(count),right);
                    saveDraft();
                    return result;
                }
                if (stockPanel!=null) return stockPanel.place(target,to,origin,from,right,count,pockets());
                if (assembly!=null && target.equals("Targets") && device.assembly==null && device.sharedWork==null
                        && new Assembler(device).accepts(held)) {
                    var tray=device.craftingGrid();
                    if (!displayed(target,to,tray.getItemStack(to))) return "Slot changed";
                    return transfer(origin,from,tray,to,count,false);
                }
                return "Choose a matching material";
            }
            if (system && !device.conversion()) {
                if (!portable && !device.online()) return "Network offline";
                if (tab()==Tab.All && (FluidParcel.parcel(held) || !FluidContainers.fluid(held).isEmpty()
                        || LiquidMeasure.empty(held))) return quick(origin,from,right);
                int n=Containers.move(origin,from,storage(),count);
                return n>0 ? "Stored "+n : transferIssue("No compatible space",1,false);
            }
            if (target.equals("Index") && (tab()==Tab.Liquids || tab()==Tab.Filters || device.conversion())
                    || target.equals("Focus") && (device.sampling() || device.tunnel() || device.display() || knife()))
                return quick(origin,from,right);
        }
        var slot=physical(target);
        if (slot==null) return NO_DROP;
        if (origin==null) {
            var sourceSlot=physical(source);
            if (sourceSlot==null) return NO_DROP;
            origin=sourceSlot.items();
            from=sourceSlot.slot();
            if (origin!=slot.items()) {
                // A finished print can become an input for a processor.
                // The result tray is never a destination.
                if (!device.inscriber() || origin!=device.result() || slot.items()!=device.bays()) return NO_DROP;
            } else if (origin==device.card()) {
                if (!ItemStack.isEmpty(origin.getItemStack(slot.slot()))) return NO_DROP;
                return transfer(origin,from,origin,slot.slot(),count,false);
            } else if (device.inscriber()) {
                if (origin!=device.bays()) return NO_DROP;
                int n=new PressPort(device,null).rearrange(from,slot.slot(),count);
                if (n==0) return NO_DROP;
                inventoryChanged();
                return "Moved "+n;
            } else if (device.cable()) return repositionCover(origin,from,slot.slot());
        }
        return fit(origin,from,slot,count);
    }

    // Keep the two fitting layers separate. Electronic parts own state
    // and inventories bound to their face, so never replace one here.
    private String repositionCover(ItemContainer bays,short from,short to) {
        if (bays!=device.bays() || from==to || (from<6)!=(to<6)) return NO_DROP;
        var held=bays.getItemStack(from);
        var other=bays.getItemStack(to);
        if (ItemStack.isEmpty(held) || held.getQuantity()!=1) return NO_DROP;
        if (from<6 ? !held.getItemId().equals("Lattice_Cable_Anchor") : !SurfaceDisplays.facade(held)) return NO_DROP;
        if (ItemStack.isEmpty(other)) return transfer(bays,from,bays,to,1,false);
        if (from<6 || !SurfaceDisplays.facade(other) || other.getQuantity()!=1
                || !Containers.swap(bays,from,bays,to)) return NO_DROP;
        inventoryChanged();
        return "Swapped";
    }

    private String stageFilter(ItemStack held,boolean right) {
        if (!Cell.storable(held)) return "Invalid sample";
        var key=CellFilter.select(device,held,right);
        if (!device.addSample(key)) return "Invalid sample";
        inventoryChanged();
        return filterLabel(key);
    }

    private String filterLabel(ItemStack key) {
        if (ItemStack.isEmpty(key)) return "Choose a sample";
        String liquid=ExternalStorage.fluidKey(key);
        return liquid==null ? "Item   /   "+label(key) : "Liquid   /   "+FluidContainers.name(liquid);
    }

    private String quick(ItemContainer items,short from,boolean right) {
        carriedClick(items,from,right,true);
        return reply;
    }

    private String sample(short to,ItemStack held,boolean one) {
        if (device.accepts(held)) return "Use the pattern bay";
        draft.select(to,false);
        draft.sample(held,one);
        matchSamples();
        saveDraft();
        return "Sample set. No items taken";
    }

    private String fit(ItemContainer origin,short from,Slot slot,int count) {
        var held=origin.getItemStack(from);
        if (slot.items()==device.card()) {
            if (!cardSlot() || origin==slot.items()) return NO_DROP;
            var result=device.fit(origin,from,slot.slot());
            if (!result.isEmpty()) return result;
            inventoryChanged();
            return "Card fitted";
        }
        if (editor!=null) {
            if (slot.grid().equals("Output") && Crafting.encoded(held)) return quick(origin,from,false);
            if (slot.items()==device.viewCells() && Cell.view(held) && Cell.read(held)!=null)
                return transfer(origin,from,slot.items(),slot.slot(),1,false);
            if (Crafting.encoded(held)) return "Put encoded patterns in Result";
        }
        if (!slot.takes().test(held)) return NO_DROP;
        if (condenser!=null && !device.bays().isEmpty()) return "Remove the fitted Memory first";
        if (device.inscriber()) {
            int cap=PressPort.limit(device,held);
            var inBay=slot.items().getItemStack(slot.slot());
            count=Math.min(count,cap-(ItemStack.isEmpty(inBay) ? 0 : inBay.getQuantity()));
            if (count<=0) return "Input limit reached";
        }
        if (device.cable()) {
            int face=slot.slot();
            if (SurfaceDisplays.facade(held)!=(face>=6)) return "Parts above, covers below";
            return mount(origin,from,held,Direction.ALL[face%6]);
        }
        return transfer(origin,from,slot.items(),slot.slot(),device.condenser() ? 1 : count,false);
    }

    private String transfer(ItemContainer source,short from,ItemContainer target,short to,int count,boolean swap) {
        var held=source.getItemStack(from);
        var there=target.getItemStack(to);
        if (ItemStack.isEmpty(held)) return "Slot changed";
        if (!ItemStack.isEmpty(there) && !there.isStackableWith(held)) {
            if (!swap || count<held.getQuantity() || !Containers.swap(source,from,target,to)) return "Choose an empty or matching slot";
            return "Swapped";
        }
        int n=Containers.move(source,from,target,to,count);
        if (n<=0) return "Slot full or item changed";
        if (!swap) inventoryChanged();
        return "Moved "+n;
    }

    private boolean simpleTerminal() {
        return editor==null && (device.kind.equals("Terminal") || device.kind.equals("Crafting_Terminal")
            || handle!=null && Handheld.wireless(handle.original));
    }
    private boolean home() {
        return !fullControls && simpleTerminal() && tab()==Tab.Items && !pinning && !bulk && !confirmDeposit;
    }
    private boolean workList() {
        return !fullControls && simpleTerminal() && preview==null && pendingReview==null && ingredients.isEmpty()
            && (tab()==Tab.Recipes || tab()==Tab.Patterns);
    }
    private boolean explain() { return helpOpen; }
    private void quickTab(Tab next) {
        int index=tabs.indexOf(next);
        if (index<0) return;
        run=null;
        clearPreview();
        fixed=null;
        pinning=bulk=confirmDeposit=targetMet=expanded=false;
        jobs.inventory=false;
        openStock(index);
        batches=1;
        costPage=page=0;
        suppliedOnly=jumpToOutput=false;
        recallSearch();
    }

    private boolean visibleResult(ItemStack product) {
        return pins!=null && pins.index(product,null)>=0
            || CellWorkbench.visible(CellWorkbench.filters(device,handle),product,null);
    }

    private boolean shortcut(String button) {
        if (button.equals("OpenInventory")) {
            world.execute(()->{
                if (!stillViewing() || !permitInput() || switching) return;
                var ref=playerRef.getReference();
                var player=ref.getStore().getComponent(ref,Player.getComponentType());
                if (player!=null) player.getPageManager().setPage(ref,ref.getStore(),
                    com.hypixel.hytale.protocol.packets.interface_.Page.Inventory);
            });
            return true;
        }
        if (button.equals("ClearSearch")) {
            if (!search.isEmpty()) {
                input("Search","");
                resetSearch=true;
                reply="";
            }
            return true;
        }
        if (button.equals("ExtraTools")) {
            fullControls=!fullControls;
            helpOpen=false;
            suppliedOnly=false;
            page=0;
            if (!fullControls) {
                expanded=pinning=bulk=confirmDeposit=false;
                fixed=null;
            }
            reply=fullControls ? "Full controls" : "Simple view";
            return true;
        }
        if (button.equals("ShowDevices") || button.equals("Explain")) {
            helpOpen=!helpOpen && !button.equals("ShowDevices");
            return true;
        }
        if (!simpleTerminal()) return false;
        if (home()) {
            switch (button) {
                case "ChooseRecipe" -> { quickTab(Tab.Recipes); return true; }
                case "OrderItem" -> { quickTab(Tab.Patterns); return true; }
                case "ViewJobs" -> { quickTab(Tab.Jobs); return true; }
                case "ManualGrid" -> { quickTab(Tab.Grid); return true; }
            }
        }
        if (!workList()) return false;
        if (button.startsWith("Pick") && button.length()==5) {
            int index=button.charAt(4)-'0';
            if (index>=0 && index<shown.size()) {
                previewClick("Index",index,false,false);
                costPage=0;
                jumpToOutput=false;
            }
            return true;
        }
        switch (button) {
            case "NextCost" -> { costPage++; return true; }
            case "ReadyFilter" -> {
                if (tab()==Tab.Recipes) {
                    suppliedOnly=!suppliedOnly;
                    recipe="";
                    page=costPage=0;
                    jumpToOutput=false;
                    reply="";
                }
                return true;
            }
            case "FewerBatches","MoreBatches" -> {
                if (tab()==Tab.Patterns && !recipe.isEmpty()) {
                    targetMet=false;
                    batches=Math.clamp((long)batches+(button.equals("MoreBatches") ? 1 : -1),1,Integer.MAX_VALUE);
                    jumpToOutput=false;
                    reply="";
                }
                return true;
            }
            case "BrowseStock" -> {
                var choice=jumpToOutput && !recipe.isEmpty() ? Crafting.resolve(device.grid,recipe) : null;
                quickTab(Tab.Items);
                stockView=0;
                if (choice!=null) {
                    var output=Crafting.output(choice);
                    if (FluidParcel.parcel(output)) quickTab(Tab.Liquids);
                    else if (!visibleResult(output)) reply="View Cell hides this result";
                    else {
                        String title=productName(label(output));
                        // Showing the output is a temporary filter, not the player's
                        // saved search for every other terminal in this session.
                        filter(title,false);
                        resetSearch=false;
                        restoreSearch=true;
                        reply="Showing "+title;
                    }
                }
                return true;
            }
            default -> { return false; }
        }
    }

    /** Simple faces are inventory-sized. Only a deliberate drill-down adds an inspector. */
    private ConsoleLayout.Face surface() {
        if (workList()) return ConsoleLayout.Face.RECIPE;
        if (fullControls || reviewing() || onGrid() || editing() || pinning || bulk || confirmDeposit)
            return ConsoleLayout.Face.DETAILS;
        if (drafting()) return ConsoleLayout.Face.ENCODER;
        if (assembly!=null || stockPanel!=null) return ConsoleLayout.Face.MATERIALS;
        if (trayVisible()) return ConsoleLayout.Face.TRAY;
        if (portable || cellScreen || stockPage() && simpleTerminal()) return ConsoleLayout.Face.STORAGE;
        if (expanded) return ConsoleLayout.Face.STORAGE;
        if (onProviders() || device.conversion() && tab()==Tab.Items) return ConsoleLayout.Face.LIST;
        if (editor!=null || simpleTerminal() || device.conversion() || knife()
                || device.bus() && tab()!=Tab.Filters) return ConsoleLayout.Face.DETAILS;
        if (bench() || device.provider() || device.cpuPart() || device.bus() || meter!=null
                || tab()!=Tab.Devices) return ConsoleLayout.Face.LIST;
        return ConsoleLayout.Face.MACHINE;
    }

    private void layout(View view) {
        boolean home=home(), recipes=workList(), info=explain();
        var face=surface();
        boolean simple=face!=ConsoleLayout.Face.DETAILS && !recipes;
        boolean searchBar=face!=ConsoleLayout.Face.MACHINE && face!=ConsoleLayout.Face.MATERIALS && !editing() && !info;
        view.visible("#ExtraTools",true);
        view.text("#ExtraToolsText",fullControls ? "Simple view" : "More controls");
        view.visible("#Explain",true);
        view.text("#ExplainText",info ? "Close help" : "How to use");
        view.text("#ShowDevicesText","Back to "+label(handle==null ? new ItemStack("Lattice_"+device.medium()) : handle.original));
        view.visible("#HelpSheet",info);
        view.visible("#HowTo",info && !home);
        view.visible("#ShowDevices",info);
        view.visible("#BrowserBar",searchBar);
        boolean filtered=!search.isEmpty() && searchBar;
        view.visible("#ClearSearch",filtered);
        view.bounds("#Search",28,0,filtered ? 144 : 194,28);
        view.visible("#Source",stockPanel!=null || assembly==null && tabs.size()>1 && (!simpleTerminal() || fullControls));
        view.visible("#Sort",searchBar || editing());
        view.visible("#Welcome",info && home);
        view.visible("#RecipeList",recipes);
        view.visible("#RecipePanel",recipes);
        view.visible("#BrowseStock",recipes);
        view.visible("#ReadyFilter",recipes && tab()==Tab.Recipes);
        view.visible("#MakeHere",face==ConsoleLayout.Face.TRAY);
        view.visible("#ChooseRecipe",face==ConsoleLayout.Face.TRAY);
        view.visible("#NoBench",home && !manual());
        view.visible("#ManualGrid",home && manual());
        view.visible("#ManualHint",home && manual());
        var help=ConsoleSteps.forDevice(device);
        if (info) {
            help.show(view);
            view.text("#MachineNote","More help in Infinite Docs.");
        }
        view.text("#Coach",coach(help));
        moveControls(view);
    }

    private String coach(ConsoleSteps help) {
        if (pendingReview!=null) return "Checking ingredients. Nothing has been taken yet.";
        if (preview!=null) return "Review what this order will use, make and still needs before starting it.";
        if (pinning) return "Click an item to pin or unpin it, then choose Done.";
        if (editing()) return "Choose what goes into the machine, then set what should come back.";
        if (drafting()) return "Drag a sample to a square. Right-click a sample to remove it.";
        if (onProviders()) return "Choose a provider and move patterns between its slots and your bag.";
        if (onGrid()) return "Drag to place ingredients. Shift-click the result to store it.";
        if (tab()==Tab.Recipes && manual()) return "Select a recipe, choose System or Inventory, then Craft once. You can also drag the result to a slot.";
        if (tab()==Tab.Patterns && ordering()) return "Choose a product and how many batches to make. Auto-craft uses installed patterns.";
        if (tab()==Tab.Jobs) return "Choose a job to see its progress. Finished items go back into storage.";
        if (tab()==Tab.Liquids) return "Ctrl-click a liquid, then Ctrl-click an empty container in your bag.";
        if (tab()==Tab.Returns) return "Ctrl-click a blocked return to take it. Right-click for one.";
        if (paintPicker()) return "Ctrl-click to select or use the arrows. Drag to move paint. Right-click takes one.";
        if (itemView() && stockView==1) return "Ctrl-click a product to order it. Use Show to see stored items.";
        if (itemView() && stockView==2) return "Drag between System and Inventory. Ctrl-click a stack to move it or a + to order.";
        if (itemView() || cellScreen || portable) return "Drag between storage and inventory. Ctrl-click for a quick transfer.";
        if (tab()==Tab.Filters) return "Ctrl-click an item to set a filter. Ctrl-click a listed filter to remove it.";
        return help.title();
    }

    private void drawSimple(View view,CraftingRecipe current,int jobsActive) {
        if (explain()) view.text("#Hint","Close help to continue");
        if (home()) {
            view.text("#HomeTitle",device.online() ? stockView==1 ? "Available to order" : stockView==2 ? "Stock and orders" : "Your stored items" : "Storage offline");
            view.text("#TakeHint",stockView==1 ? "Ctrl-click to order." : "Drag between System and Inventory.");
            view.text("#StoreHint",stockView==1 ? "Use Show to see stored items." : half ? "Right-click to take half." : "Right-click to take one.");
            view.text("#StockHint",stockView==0 ? "Ctrl-click moves a stack. See Infinite Docs." : "+ means craftable. More in Infinite Docs.");
            view.text("#ViewJobsText",jobsActive==0 ? "View jobs" : "View jobs  ("+jobsActive+" active)");
            view.visible("#Action",false);
            view.visible("#Reset",false);
            view.visible("#Freeze",false);
            view.text("#Hint",!search.isBlank() ? "Click Clear to see everything" : trayVisible() ? "Shift-click the result to store it" : "More controls opens filters and pins");
            return;
        }
        if (!workList()) return;
        boolean auto=tab()==Tab.Patterns;
        view.text("#RecipeType",auto ? "AUTO-CRAFT   /   INSTALLED PATTERNS" : "CRAFT FROM NETWORK STORAGE");
        view.visible("#Nothing",shown.isEmpty());
        view.text("#Nothing",!device.online() ? "Storage offline. Check the power and cables."
            : suppliedOnly ? "No matches. Choose Show all recipes below."
            : !search.isBlank() ? "No matches. Clear search to see more."
            : auto ? "No patterns installed on this network."
            : "No recipes available.");
        view.text("#ReadyFilterText",suppliedOnly ? "Show all recipes" : "Have ingredients");
        if (!auto) view.visible("#Traffic",false);
        for (int i=0;i<6;i++) {
            var row=i<shown.size() ? shown.get(i) : null;
            view.visible("#RecipeRow"+i,row!=null);
            view.visible("#Pick"+i,row!=null);
            if (row==null) continue;
            view.visible("#Chosen"+i,row.key.equals(recipe));
            view.slots("#RecipeIcon"+i,List.of(row.icon.withQuantity(1)));
            view.text("#RecipeName"+i,productName(row.label));
            String state=auto ? "per batch" : recipeStock.supplied(Crafting.find(row.key)) ? "Ready" : "Need items";
            view.text("#RecipeCount"+i,"x"+row.amount+"  /  "+state);
        }
        view.visible("#EmptyRecipe",current==null);
        view.visible("#Formula",current!=null);
        view.visible("#Action",current!=null && device.online());
        view.visible("#Reset",false);
        boolean hiddenResult=!auto && current!=null && !visibleResult(Crafting.output(current));
        view.text("#BrowseStockText",jumpToOutput && current!=null && !hiddenResult ? "Show in storage" : "Back to items");
        view.text("#Hint",auto ? "Check progress in Jobs" : sendBag ? "Output goes to your inventory" : "Output goes to system storage");
        if (current==null) {
            view.text("#EmptyTitle",auto ? "Choose a product" : "Choose a recipe");
            view.text("#EmptyA","1. Search or browse on the left.");
            view.text("#EmptyB",auto ? "2. Set how many batches to make." : "2. Check what is in storage.");
            view.text("#EmptyC",auto ? "3. Choose Request batches." : "3. Choose System or Inventory.");
            view.text("#EmptyD",auto ? "The machines do the work." : "4. Press Craft once.");
            view.text("#EmptyE",auto ? "Only installed patterns appear." : "Or drag the result to a bag slot.");
            return;
        }
        var product=Crafting.output(current);
        view.slots("#ProductIcon",List.of(auto ? product.withQuantity(1) : product));
        view.text("#ProductName",productName(label(product)));
        long total=(long)product.getQuantity()*(auto ? batches : 1);
        view.text("#ProductAmount","Makes "+total+(auto ? " in "+batches+(batches==1 ? " batch" : " batches") : " per craft"));
        boolean process=current instanceof ProcessSheet || current instanceof RecipePattern || current instanceof ToolRepair
            || current instanceof EmitterPattern || Processing.external(current);
        var list=process ? List.<RecipeStock.Line>of() : recipeStock.bill(current,auto ? batches : 1,this::label);
        var special=process ? describedInputs(current) : List.<String>of();
        int size=process ? special.size() : list.size();
        int pages=Math.max(1,Math.ceilDiv(size,6));
        costPage=Math.floorMod(costPage,pages);
        view.text("#BillTitle",process ? "INPUTS PER BATCH" : "INGREDIENTS");
        view.text("#BillCount",process ? "" : "HAVE / NEED");
        boolean missing=false;
        for (var part:list) if (part.have()<part.need()) missing=true;
        for (int i=0;i<6;i++) {
            int index=costPage*6+i;
            var line=index<list.size() ? list.get(index) : null;
            boolean icon=line!=null && !ItemStack.isEmpty(line.icon());
            view.visible("#Material"+i,icon);
            if (icon) view.slots("#Material"+i,List.of(line.icon()));
            view.bounds("#Ingredient"+i,icon ? 55 : 23,100+30*i,process ? 256 : icon ? 136 : 168,26);
            view.text("#Ingredient"+i,line==null ? index<special.size() ? special.get(index) : ""
                : (line.have()<line.need() ? "Missing  " : "")+line.name());
            view.text("#Have"+i,line==null ? "" : Quantity.compact(line.have(),4)+" / "+Quantity.compact(line.need(),4));
        }
        view.visible("#NextCost",pages>1);
        view.text("#NextCostText","Next "+(costPage+1)+"/"+pages);
        view.visible("#Shortage",missing);
        view.visible("#BillStatus",!missing);
        view.text("#BillStatus",process ? "Preview for details" : missing ? "Missing ingredients" : "Ingredients ready");
        boolean hidden=!auto && missing && recipeStock.hidden(current);
        view.text("#Shortage",auto ? "Preview missing items" : hidden ? "View Cell hides items" : "Missing ingredients");
        if (!auto && missing) {
            view.visible("#Action",false);
            view.text("#Hint",hidden ? "More controls opens View Cells" : "Store the missing items to craft");
        }
        view.visible("#QuickQuantity",auto);
        view.text("#BatchTotal",batches+(batches==1 ? " batch" : " batches"));
        view.text("#Destination",hiddenResult ? "View Cell hides this result"
            : "In storage   "+Quantity.compact(recipeStock.stored(product),7)+"   /   Makes "+total);
    }

    private List<String> describedInputs(CraftingRecipe r) {
        var selectedPattern=r instanceof RecipePattern p ? p : null;
        return r instanceof ProcessSheet sheet ? java.util.stream.IntStream.range(0,sheet.bill.materials.length)
            .mapToObj(i->measure(sheet.bill.materials[i])+(sheet.options(i).length==0 ? "" : " (+"+sheet.options(i).length+" options)")).toList()
            : r == null ? List.of() : MachineRecipes.ingredients(r).stream()
            .map(q -> selectedPattern!=null && selectedPattern.measure(q)!=null ? measure(selectedPattern.measure(q))
                : q.getQuantity() + " × " + (q.getItemId() == null
                ? Objects.toString(q.getResourceTypeId(), "matching material") : label(new ItemStack(q.getItemId())))).toList();
    }

    private long nextFieldPreview;
    private final TerminalPins pins;
    private boolean pinning;
    private final TerminalOptions defaults;
    private boolean switching;
    private boolean restoreSearch;
    private final EnumMap<Tab,String> tabQueries;
    // Use, Make and Missing belong to one quote. Held, In transit and
    // Planned similarly belong to one inspection of a processor.
    private String[] detailQueries;
    private List<Row> fixed;
    private int pinnedShown;
    private static final int PAGE = 36;
    enum Tab { Items, Liquids, All, Grid, Recipes, Smithing, Cutting, Processes, Custom, Patterns, Providers, Devices, Partitions, Filters, Jobs, Returns, Samples, Library, Catalogue, Fluids }
    private FilterCatalogue filterCatalogue;
    private record Row(ItemStack icon, long amount, String label, String key, boolean fluid) {
        // Compare buckets with items without multiplying a possibly very large item count.
        long units() { return fluid ? amount/1000 : amount; }
        long fraction() { return fluid ? amount%1000 : 0; }
    }

    void toggle(TerminalShortcuts action) {
        if (handle!=null && action.matches(handle.original) && stillViewing()) close();
    }

    private final Device device;
    private final UpgradeKit.Tray kit=new UpgradeKit.Tray();
    private final StockPanel stockPanel;
    private final AssemblyPanel assembly;
    private final CondenserPanel condenser;
    private final ProviderPanel providers;
    private final ProcessEditor editor;
    private final RecipeDraft draft;
    private EncodingDraft seenDesign;
    private RecipePattern.Editor choices;
    private final JobPanel jobs;
    private final NetworkMeter meter;
    private final EnergyDisplay energy;
    private ManualGrid matrix;
    private ManualGrid.Run run;

    private void advanceGrid() {
        reply=run.advance(pockets());
        if (run.done()) run=null;
    }
    private final Handheld.Handle handle;
    private final boolean portable;
    private final List<Slot> slots = new ArrayList<>();
    private final List<Tab> tabs;
    private List<Row> shown = List.of();
    private List<Row> cachedRecipes = List.of();
    private String catalogueKey;
    private CraftingQuote preview;
    private record Review(String id,int batches,boolean fit,CraftingPreviews.Task task) {}
    private volatile Review pendingReview;
    private List<GridOrders.Line> ingredients=List.of();
    private int ingredientIndex,gridBatches;
    private int previewTab;
    private boolean resetSearch;
    private int source, page, pages = 1, batches = 1;
    static final List<String> SORTS=List.of("Name +","Count -","Pack +","Name -","Count +","Pack -");
    static final List<String> VIEWS=List.of("Stored","Craftable","Both");
    private TerminalSearch query=new TerminalSearch("");
    private int sort, stockView;
    private boolean half,editWear;
    private ItemStack displayedCell;
    private int cellWear=-1;
    private String inscription="";
    private String amount = "", search = "", reply = "", liquid = "", recipe = "";

    private final boolean cellScreen;
    private final CreativeFill.Prompt voidPrompt;

    Console(PlayerRef player, World world, Vector3i at, Device d, Handheld.Handle handle) {
        this(player,world,at,d,handle,false);
    }

    Console(PlayerRef player, World world, Vector3i at, Device d, Handheld.Handle handle, boolean mounted) {
        super(player, world, at, PanelTheme.page(player,"Pages/Infinite/Lattice_Console.ui"));
        device = d;
        cellScreen=mounted && handle==null && d.chest();
        voidPrompt=d.io() ? new CreativeFill.Prompt() : null;
        jobs=new JobPanel(d);
        meter=d.controller() ? new NetworkMeter(player) : null;
        energy=meter!=null ? meter : handle==null && (d.anchor() || d.spatial()
            || d.kind.equals("Vibration_Chamber") || d.kind.equals("Wireless_Access_Point")) ? new EnergyDisplay(player) : null;
        editor=d.kind.equals("Pattern_Terminal") ? new ProcessEditor(d) : null;
        draft=editor==null ? null : new RecipeDraft();
        providers=d.kind.equals("Pattern_Access_Terminal") ? new ProviderPanel(d,player) : null;
        assembly=d.assembler() ? new AssemblyPanel(d) : null;
        condenser=d.condenser() ? new CondenserPanel(d) : null;
        stockPanel=d.interfaceUnit() ? new StockPanel(d) : null;
        this.handle = handle;
        portable = handle != null && d.kind.equals("Portable");
        for (short i = 0; !cellScreen && handle == null && i < d.bayCount(); i++) {
            short index=i;
            slots.add(new Slot((d.cable() || d.io() ? "Fit" : "Bay") + i, d.bays(), i,
                d.inscriber() ? item->d.stroke==0 && PressPort.fits(d.bays(),index,item) : d::accepts));
        }
        if (editor!=null) for (short i=0;i<5;i++)
            slots.add(Slot.output("Bay"+(5+i),d.viewCells(),i));
        if (d.io()) for (short i=0;i<CellIO.SLOTS;i++) {
            slots.add(Slot.output("Fit"+(i+CellIO.SLOTS),d.result(),i));
        }
        else if (d.chest() && !cellScreen && handle==null) slots.add(Slot.output("Bay1",d.result(),0));
        else if (outputSlot()) slots.add(Slot.output("Output", d.result(), 0));
        // A terminal without a physical tray still needs the player inventory bindings.
        slots.add(Slot.output(d.io() ? "PortCard0" : "Card", d.card(), 0));
        if (cardSlot()) for (short i=1;i<d.upgradeSlots();i++) slots.add(Slot.output((d.io() ? "PortCard" : "Card")+i,d.card(),i));
        tabs = knife() ? List.of(Tab.Devices) : portable ? List.of(Cell.read(handle.original).liquid ? Tab.Liquids : Tab.Items)
            : handle != null || d.views() ? manual() ? List.of(Tab.Items,Tab.Liquids,Tab.Recipes,Tab.Patterns,Tab.Jobs,Tab.All,Tab.Grid)
                : List.of(Tab.Items,Tab.Liquids,Tab.Patterns,Tab.Jobs,Tab.All)
            : d.provider() ? List.of(Tab.Patterns,Tab.Returns) : switch (d.kind) {
            case "Cell_Workbench" -> List.of(Tab.Partitions);
            case "Pattern_Terminal" -> List.of(Tab.Recipes, Tab.Smithing, Tab.Cutting, Tab.Processes, Tab.Custom, Tab.Library, Tab.Items, Tab.Liquids, Tab.All, Tab.Patterns, Tab.Jobs, Tab.Samples);
            case "Pattern_Access_Terminal" -> List.of(Tab.Providers,Tab.Patterns);
            case "Crafting_Monitor" -> List.of(Tab.Patterns);
            case "Conversion_Monitor" -> List.of(Tab.Items,Tab.Patterns);
            case "Cell_Chest" -> List.of(Tab.Items,Tab.Liquids,Tab.All);
            case "Fluid_Import_Bus","Fluid_Export_Bus" -> List.of(Tab.Filters,Tab.Devices,Tab.Fluids);
            default -> d.cpuPart() ? List.of(Tab.Patterns) : d.bus() ? List.of(Tab.Filters,Tab.Devices,Tab.Catalogue,Tab.Fluids) : List.of(Tab.Devices);
        };
        pins=cellScreen || d.views() || editor!=null || handle!=null && Handheld.wireless(handle.original)
            ? TerminalPins.open(player) : null;
        tabQueries=pins==null && !d.cpuPart() ? null : new EnumMap<>(Tab.class);
        defaults=pins==null ? new TerminalOptions() : PanelTheme.options(player.getUuid());
        var layout=pins==null ? null : stockLayout();
        if (layout!=null) layout.apply(defaults);
        stockView=pins==null ? 0 : defaults.view;
        sort=defaults.sort;
        half=defaults.half;
        if (editor!=null) {
            if (editor.tray.current()!=null) readPattern();
            if (recallDraft()) {
                if (editor.tray.current()==null) reply="Restored draft";
            } else if (editor.tray.current()==null) toggleDraft();
        }
        if (pins!=null && defaults.start>0 && (editor==null || editor.tray.current()==null)) openStock(openingPage());
        if (pinPage()) recallSearch();
    }

    private boolean encodingPage() {
        return editor!=null && switch (tab()) {
            case Custom,Samples,Recipes,Smithing,Cutting,Processes -> true;
            default -> false;
        };
    }

    /** A different card always wins. Merely refreshing the draft never grants
     * the right to overwrite a physical pattern a visitor has not read. */
    private boolean recallDraft() {
        var saved=seenDesign=device.encoding;
        if (saved==null || editor.tray.stale() || !saved.matches(editor.tray)) return false;
        Tab mode;
        try { mode=Tab.valueOf(saved.mode()); }
        catch (IllegalArgumentException invalid) { return false; }
        switch (mode) {
            case Custom -> {
                editor.restore(saved);
                recipe="";
                choices=null;
            }
            case Samples -> {
                draft.restore(saved);
                matchSamples();
            }
            case Recipes,Smithing,Cutting,Processes -> {
                var current=Crafting.find(saved.recipe());
                if (current==null) return false;
                recipe=current.getId();
                choices=Crafting.recipes().containsKey(recipe) ? new RecipePattern.Editor(current) : null;
            }
            default -> { return false; }
        }
        if (choices!=null) saved.apply(choices);
        source=tabs.indexOf(mode);
        page=0;
        return true;
    }

    private boolean refreshDraft() {
        if (!encodingPage() || seenDesign==device.encoding) return false;
        if (!recallDraft()) return false;
        reply="Pattern draft updated";
        return true;
    }

    private void saveDraft() {
        if (!encodingPage() || editor.tray.stale()) return;
        if (!editing() && !drafting() && recipe.isEmpty()) return;
        var design=new EncodingDraft(tab().name(),recipe,choices,editor.tray);
        if (editing()) editor.save(design);
        else if (drafting()) draft.save(design);
        if (!design.same(device.encoding)) {
            device.encoding=design;
            device.persist();
        }
        seenDesign=device.encoding;
    }

    // A search for an item must not hide fluids, recipes or processors. Only
    // stock searches follow the player to another terminal on this connection.
    private void recallSearch() {
        if (jobs.inventory || preview!=null) {
            if (detailQueries==null) detailQueries=new String[]{"","",""};
            search=detailQueries[jobs.inventory ? jobs.group : previewTab];
        } else {
            detailQueries=null;
            search=defaults.remember && pinPage() ? TerminalOptions.search(playerRef,tab())
                : tabQueries==null ? "" : tabQueries.getOrDefault(tab(),"");
        }
        query=new TerminalSearch(search,playerRef.getLanguage(),playerRef.getUuid(),defaults.modNames);
        resetSearch=false;
        restoreSearch=true;
    }

    private void openStock(int index) {
        source=index;
        // A restored editor may have locked ingredients. Those selections
        // must not intercept ordinary inventory transfers on storage pages.
        choices=null;
        recipe="";
        reply="";
    }
    private int openingPage() {
        return tabs.indexOf(switch(defaults.start) {
            case 2 -> Tab.Liquids;
            case 3 -> Tab.All;
            default -> Tab.Items;
        });
    }

    boolean wirelessLayout() { return handle!=null; }
    boolean mountedLayout() { return cellScreen; }
    StockLayout stockLayout() { return handle!=null ? handle.stockLayout() : device.stockLayout; }
    boolean saveLayout(StockLayout layout) {
        if (handle!=null) return handle.stockLayout(layout);
        device.stockLayout=layout;
        device.persist();
        return true;
    }

    private void keepView(boolean sorting) {
        if (!pinPage()) return;
        var current=stockLayout();
        if (current==null) current=new StockLayout(defaults);
        var updated=new StockLayout(sorting ? sort : current.sort(),sorting ? current.view() : stockView,current.start());
        if (saveLayout(updated)) updated.apply(defaults);
        else reply="Terminal moved. Reopen settings.";
    }

    void saveSearchSetting(boolean keep) {
        if (!keep) TerminalOptions.forgetSearch(playerRef);
        else if (!defaults.remember && pinPage()) TerminalOptions.search(playerRef,tab(),search);
    }

    Console reopen() {
        var next=new Console(playerRef,world,new Vector3i(x,y,z),device,handle,cellScreen);
        next.openStock(next.defaults.start==0 ? source : next.openingPage());
        next.matrix=matrix;
        next.recallSearch();
        return next;
    }

    private void settings() {
        if (!pinPage() || switching) return;
        world.execute(()->{
            if (!stillViewing() || !permitInput() || !pinPage() || switching) return;
            var ref=playerRef.getReference();
            var player=ref.getStore().getComponent(ref,Player.getComponentType());
            if (player==null) return;
            switching=true;
            var panel=new TerminalSettings(this,playerRef,world,new Vector3i(x,y,z));
            player.getPageManager().openCustomPage(ref,ref.getStore(),panel);
        });
    }

    @Override protected void releaseView() {
        var review=pendingReview;
        if (review!=null) review.task().cancel(true);
        if (!switching && !waiting && outage==null) returnGrid();
    }

    void returnGrid() {
        if (matrix==null || !defaults.clear || !manual()) return;
        if (!world.isInThread()) { world.execute(this::returnGrid); return; }
        if (handle==null && BlockScreen.viewedAt(world,x,y,z)) return;
        if (permitInput()) matrix.returnItems(true,pockets(),-1);
    }

    private void readPattern() {
        var stack=editor.tray.read();
        if (stack==null) { reply="Insert an encoded pattern"; return; }
        var saved=Crafting.pattern(stack);
        if (saved==null) {
            choices=null;
            recipe="";
            source=page=0;
            reply="Unavailable   /   "+new PatternIssue(stack).key();
            return;
        }
        selectPattern(saved);
        reply="Loaded pattern";
    }

    private void selectPattern(CraftingRecipe saved) {
        jobs.inventory=false;
        detailQueries=null;
        clearPreview();
        choices=null;
        recipe="";
        page=0;
        search="";
        resetSearch=true;
        query=new TerminalSearch("");
        if (saved instanceof ProcessSheet process) {
            source=tabs.indexOf(Tab.Custom);
            editor.load(process);
            return;
        }
        source=tabs.indexOf(switch (Crafting.family(saved)) {
            case Processing -> Tab.Processes;
            case Stonecutting -> Tab.Cutting;
            case Smithing -> Tab.Smithing;
            case Crafting -> Tab.Recipes;
        });
        recipe=saved.getId();
        if (saved instanceof RecipePattern variant) {
            choices=new RecipePattern.Editor(variant);
            recipe=choices.id();
        } else if (Crafting.recipes().containsKey(recipe)) choices=new RecipePattern.Editor(saved);
    }

    public static Console open(PlayerRef player, Ref<ChunkStore> ref) {
        if (ref == null || !ref.isValid()) return null;
        var world = ref.getStore().getExternalData().getWorld();
        var p = BlockEntities.position(ref, ref.getStore());
        Device d = p == null ? null : Device.at(world, p.x,p.y,p.z);
        return d == null ? null : new Console(player, world, p, d, null);
    }

    boolean orderSample() {
        if (!device.conversion() || !device.online()) return false;
        for (var r:Crafting.catalog(device.grid).values()) {
            if (!Monitor.matches(device,Crafting.output(r))) continue;
            recipe=r.getId();
            source=tabs.indexOf(Tab.Patterns);
            page=0;
            reply="Set batches or preview the order";
            return true;
        }
        return false;
    }

    private boolean drafting() { return tab()==Tab.Samples; }
    private void matchSamples() {
        recipe=draft.recipe();
        var match=Crafting.recipes().get(recipe);
        var supply=choices==null ? RecipePattern.Supply.FILLED : choices.supply();
        choices=match==null ? null : new RecipePattern.Editor(match);
        if (choices!=null) {
            choices.lockSamples(draft.items());
            choices.supply(supply);
        }
    }
    private void toggleDraft() {
        if (draft==null || editing()) return;
        page=0;
        if (drafting()) {
            source=0;
            var selected=Crafting.find(recipe);
            if (selected!=null) source=tabs.indexOf(switch (Crafting.family(selected)) {
                case Smithing -> Tab.Smithing;
                case Stonecutting -> Tab.Cutting;
                default -> Tab.Recipes;
            });
            recallSearch();
            return;
        }
        CraftingRecipe current=choices!=null ? choices.preview() : Crafting.find(recipe);
        if (!draft.start(current,Containers.stacks(pockets()))) {
            reply="Use the recipe or process list";
            return;
        }
        source=tabs.indexOf(Tab.Samples);
        recallSearch();
        if (current==null) matchSamples();
    }
    private boolean editing() { return tab()==Tab.Custom; }
    private boolean onProviders() { return tab()==Tab.Providers; }
    private boolean onGrid() { return tab()==Tab.Grid; }
    private ManualGrid matrix() {
        if (matrix==null) matrix=new ManualGrid(device,handle,playerRef);
        return matrix;
    }

    private Tab tab() { return tabs.get(source); }
    private boolean outputSlot() {
        return device.spatial() || device.fabricator() || device.kind.equals("Vibration_Chamber") || device.condenser() || device.kind.equals("Pattern_Terminal") || device.kind.equals("IO_Port");
    }
    private boolean knife() { return device.kind.equals("Knife"); }
    private boolean bench() { return device.kind.equals("Cell_Workbench"); }
    private boolean cardSlot() { return bench() || MemoryLayout.upgrades(device); }

    private boolean waiting,replan,fitAgain,restoreAmount;
    private String outage;

    // Keep the very same page while the radio is still there. It cannot
    // process item actions or refresh network data until access is verified.
    private boolean interrupted(String reason) {
        if (!switching && stillViewing() && handle!=null && Handheld.wireless(handle.original)) outage=reason;
        return false;
    }

    @Override protected boolean canWaitForAccess() { return outage!=null && handle.valid(); }

    @Override protected void showUnavailable(View view) {
        if (!view.shown("#Disconnected")) {
            placing=bulk=confirmDeposit=pinning=false;
            picked=null;
            if (run!=null) { run.stop(); run=null; }
            replan=reviewing();
            fitAgain=pendingReview!=null && pendingReview.fit();
            clearPreview();
            view.visible("#Dock",false);
            view.visible("#Disconnected",true);
        }
        view.text("#RadioReason",outage);
    }

    @Override protected void accessRestored(View view) {
        view.visible("#Disconnected",false);
        reply="Reconnected";
        if (replan) review(fitAgain);
        replan=fitAgain=false;
    }

    // A removed transmitter needs new device and inventory bindings. Carry
    // just the user's navigation, never the old grid, CPU or prepared quote.
    record RadioView(Tab tab,String search,int page,boolean expanded,boolean controls,
                     String recipe,int batches,String amount,boolean preview,boolean fit) {}

    private boolean detached() {
        if (!waiting && !switching && stillViewing() && handle!=null && Handheld.wireless(handle.original)) {
            waiting=true;
            var saved=new RadioView(tab(),search,page,expanded,fullControls,recipe,batches,amount,
                replan || reviewing(),fitAgain || pendingReview!=null && pendingReview.fit());
            RadioStandby.waitForSignal(world,handle,saved);
        }
        return false;
    }

    void restoreRadio(RadioView previous) {
        int index=tabs.indexOf(previous.tab);
        if (index<0) return;
        source=index;
        filter(previous.search,false);
        restoreSearch=true;
        resetSearch=false;
        page=previous.page;
        expanded=previous.expanded;
        fullControls=previous.controls;
        recipe=previous.recipe;
        batches=previous.batches;
        amount=previous.amount;
        restoreAmount=!amount.isBlank();
        reply="Reconnected";
        if (previous.preview) review(previous.fit);
    }

    @Override protected boolean isThere() {
        outage=null;
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid() || handle != null && !handle.valid()) return false;
        if (portable) return !Cell.portable(handle.original) || handle.power(world,10);
        if (knife()) return true;
        if (Device.at(world, x,y,z) != (device.host==null ? device : device.host)
                || device.host!=null && device.host.part(device.face)!=device) return detached();
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (body == null) return false;
        var p = body.getPosition();
        if (handle==null) return p.distanceSquared(x+.5,y+.5,z+.5)<=64;
        // A terminal paired across a bridge may now be covered by a different
        // local radio. Keep the open page on its original grid and recheck
        // both contacts, including during the prepaid part of the second.
        var connection=Handheld.connect(world,handle.original,p.x(),p.y(),p.z(),playerRef);
        if (connection==null) return interrupted(Handheld.offline(world,handle.original));
        if (!device.online() || connection.access().grid!=device.grid) return detached();
        if (connection.receiver()!=device && !allowed()) return interrupted("Access denied");
        return handle.power(world,connection.cost()) || interrupted("Recharge the terminal");
    }

    @Override protected boolean permitInput() {
        // A moving die locks its three inputs, not the session.
        if (!isThere()) return false;
        if (device.lab() && !Laboratory.creative(playerRef,world)) return false;
        // A handheld view already checked the access point before paying.
        return handle!=null || allowed();
    }

    private boolean allowed() {
        return portable || knife() || allowed(playerRef,world,x,y,z,device.kind);
    }

    static boolean permitsRadio(PlayerRef player,World world,Device radio) {
        return allowed(player,world,BlockPos.x(radio.pos),BlockPos.y(radio.pos),BlockPos.z(radio.pos),radio.kind);
    }

    private static boolean allowed(PlayerRef playerRef,World world,int x,int y,int z,String kind) {
        if (!MachinePermissions.registered()) return true;
        var target = Blocks.type(world, x,y,z);
        return target != null && MachinePermissions.check(new MachinePermissions.Contact(world, playerRef.getUuid(),
            x,y,z,Direction.DOWN, MachinePermissions.Kind.USE, "Lattice_" + kind, target, ItemStack.EMPTY, ""))
            != MachinePermissions.Decision.DENY;
    }

    @Override protected List<Slot> slots() { return slots; }
    @Override protected List<String> buttons() { return BUTTONS; }
    @Override protected void bindControls(UIEventBuilder events) {
        if (handle!=null && Handheld.wireless(handle.original))
            events.addEventBinding(CustomUIEventBindingType.Activating,"#LeaveRadio",EventData.of("Button",CLOSE),true);
        if (textFields().contains("Amount"))
            events.addEventBinding(CustomUIEventBindingType.Validating,"#Amount",EventData.of("Button","EnterAmount"),false);
        for (var button:List.of("Source","Sort","Mode","Traffic","Face","Step","Pace"))
            events.addEventBinding(CustomUIEventBindingType.RightClicking,"#"+button,EventData.of("Button","Back"+button),false);
    }
    @Override protected boolean requiresCurrentView(String button) { return true; }
    @Override protected List<String> textFields() { return editor!=null ? List.of("Search","ProcessCount","Amount") : providers!=null ? List.of("Search","ProviderName") : List.of("Search", "Amount"); }
    @Override protected List<String> previewGrids() {
        if (condenser!=null) return List.of("Focus");
        if (!cardSlot()) return pageGrids();
        var result=new ArrayList<>(pageGrids());
        result.add("ToolSlots");
        return result;
    }
    private List<String> pageGrids() { return assembly!=null ? List.of("Targets","OnHand") : editor!=null ? List.of("Index","Targets","OnHand","Samples","Example") : providers!=null ? ProviderPanel.GRIDS : stockPanel==null ? manual() ? List.of("Index","CraftGrid","CraftResult","ProductIcon") : List.of("Index") : List.of("Targets","OnHand"); }

    @Override protected void input(String field, String value) {
        placing=false;
        picked=null;
        if (editor!=null && field.equals("ProcessCount")) { editor.count(value); return; }
        if (providers!=null && field.equals("ProviderName")) { providers.input(value); return; }
        if (onProviders()) providers.first();
        if (field.equals("Amount")) {
            amount = value.length() <= Quantity.LENGTH ? value.strip() : "";
            return;
        }
        if (knife()) { inscription=value.strip(); return; }
        filter(value,true);
    }

    private void filter(String value,boolean remember) {
        if (workList() && !value.strip().equals(search)) {
            recipe=reply="";
            jumpToOutput=false;
            costPage=0;
        }
        fixed=null;
        search = value.substring(0, Math.min(value.length(), 64)).strip();
        if (remember && tabQueries!=null) {
            if (detailQueries!=null) detailQueries[jobs.inventory ? jobs.group : previewTab]=search;
            else if (defaults.remember && pinPage()) TerminalOptions.search(playerRef,tab(),search);
            else tabQueries.put(tab(),search);
        }
        query=new TerminalSearch(search,playerRef.getLanguage(),playerRef.getUuid(),defaults.modNames);
        page = 0;
    }

    private static final int BROWSE_SLOTS=216;
    private boolean expanded;
    private int renderedCells;
    private boolean browse() { return pinPage() || onProviders(); }

    // The focus slot accepts a dragged stack while choosing a sample.
    private boolean choosing() {
        return paintPicker() || drafting() || editing() || onProviders() || knife()
            || device.sampling() || device.tunnel() || device.lab() && Laboratory.takesSample(device)
            || stockPanel!=null && stockPanel.requesting() || choices!=null && choices.exact()
            || tab()==Tab.Liquids || kit.selected!=null;
    }

    private void gestures(View view) {
        boolean choices=choosing();
        boolean drag=!placing && !bulk && !pinning && !confirmDeposit;

        // Jobs, recipes and other lists have no physical stack to lift.
        boolean movable=jobs.inventory ? jobs.group==0 : preview==null && switch (tab()) {
            case Items, All, Grid, Returns, Samples -> true;
            case Filters, Partitions, Liquids -> choices;
            default -> false;
        };
        view.draggable("#Index",drag && movable);
        view.draggable("#Storage",drag);
        view.draggable("#Hotbar",drag);
        for (var slot:slots) view.draggable("#"+slot.grid(),drag);
        if (manual()) for (String grid:List.of("CraftGrid","CraftResult","ProductIcon")) view.draggable("#"+grid,drag);
        if (editor!=null) {
            view.draggable("#Samples",drag);
            view.draggable("#Example",false);
        }
        if (stockPanel!=null || assembly!=null || editor!=null) {
            view.draggable("#Targets",drag);
            view.draggable("#OnHand",drag);
        }
        if (providers!=null) for (var grid:ProviderPanel.ROWS) view.draggable("#"+grid,drag);
        if (cardSlot()) view.draggable("#ToolSlots",drag);
        view.draggable("#Focus",drag && choices);
    }

    private boolean paintPicker() {
        return portable && PoweredTools.COLOUR.equals(handle.original.getItemId());
    }

    private void selectPaint(Row row) {
        reply=handle.selectPaint(row.icon) ? "Selected "+label(row.icon) : "Paint changed";
    }

    // Follow the displayed sort and search, across pages. The magazine's
    // internal order is independent of the order shown by the picker.
    private void stepPaint(int direction) {
        var cell=Cell.read(handle.original);
        if (cell==null || cell.types()==0 || paintRows.isEmpty()) return;
        var selected=cell.item(PoweredTools.selection(handle.original,cell));
        int at=direction>0 ? -1 : 0;
        for (int i=0;i<paintRows.size();i++) {
            if (selected.isStackableWith(paintRows.get(i).icon)) { at=i; break; }
        }
        int next=Math.floorMod(at+direction,paintRows.size());
        page=next/pageSlots();
        selectPaint(paintRows.get(next));
    }

    private void showPaint(View view) {
        var cell=Cell.read(handle.original);
        int active=PoweredTools.selection(handle.original,cell);
        int marker=-1;
        String selection="Empty   /   Drag paint from your inventory";
        if (cell.types()>0) {
            var sample=cell.item(active);
            selection=IndexEntry.known(sample) ? "Selected   /   "+label(sample)+"  ×  "+cell.count(active) : "Selected paint unavailable";
            for (int i=0;i<shown.size();i++) if (sample.isStackableWith(shown.get(i).icon)) { marker=i; break; }
        }
        // Reuse the orange inventory marker in the 4-row magazine.
        view.visible("#Pinned0",marker>=0);
        if (marker>=0) view.bounds("#Pinned0",52*(marker%9),52*(marker/9),48,3);
        view.text("#StockStatus",selection);
        boolean cycle=paintRows.size()>1 || paintRows.size()==1 && marker<0;
        view.visible("#Previous",cycle);
        view.visible("#Next",cycle);
        view.tooltip("#Previous","Select previous matching paint");
        view.tooltip("#Next","Select next matching paint");
        view.bounds("#Page",82,4,354,26);
        String prompt=cell.types()==0 ? "Load paintballs, pigments or Solvent"
            : shown.isEmpty() ? "No matching paint"
            : cycle ? "Ctrl-click to select   /   Drag to move" : "Ctrl-click to select";
        view.text("#Page",(pages>1 ? (page+1)+"/"+pages+"   /   " : "")+prompt);
    }

    private int pageSlots() {
        if (middle()) return pinPage() ? 9*Math.min(3,defaults.rows) : 27;
        return workList() ? 6 : !pinPage() ? PAGE : expanded ? BROWSE_SLOTS : 9*defaults.rows;
    }

    private void showBrowser(View view) {
        if (defaults.focus && (pins!=null || providers!=null)) view.autoFocus("#Search");
        if (!browse()) expanded=false;
        view.visible("#Expand",browse());
        view.text("#ExpandText",expanded ? "Inventory" : "Expand");
        view.visible("#Pack",!expanded);
        view.visible("#IndexScroll",assembly==null && stockPanel==null && !editing() && !onProviders()
            && !workList() && !explain() && surface()!=ConsoleLayout.Face.MACHINE);
        view.visible("#ProviderList",onProviders());
    }

    private boolean bulk,confirmDeposit;

    private boolean bulkPage() {
        return itemView() && pinPage() && !pinning && editor==null && !device.conversion();
    }

    /** Use the same powered transaction as a normal click. Never move armour,
     * utility slots, the open handset or a refreshed stack twice. */
    private void depositStacks(ItemStack only) {
        int moved=0;
        var ref=playerRef.getReference();
        var destination=storage();
        for (var type:InventoryComponent.HOTBAR_STORAGE_BACKPACK) {
            var section=ref.getStore().getComponent(ref,type);
            if (section==null || section.getInventory()==null) continue;
            var bag=section.getInventory();
            for (short i=0;i<bag.getCapacity();i++) {
                if (handle!=null && handle.bar==bag && handle.slot==i) continue;
                var item=bag.getItemStack(i);
                if (ItemStack.isEmpty(item) || only!=null && !only.isStackableWith(item)) continue;
                if (!device.online() || !stillViewing() || !permitInput()) break;
                moved+=Containers.move(bag,i,destination,item.getQuantity());
            }
        }
        reply=moved==0 ? "No compatible space or items" : "Stored "+moved;
        if (moved>0) inventoryChanged();
    }

    private void fillFromStock(Row row) {
        var bag=pockets();
        var destination=ContainerPort.of(bag);
        var source=stockStorage();
        var power=new TransferPower(device,handle);
        int max=Math.max(1,row.icon.getItem().getMaxStack()),moved=0;
        // A creative store can always offer another stack. Bound this operation
        // even if a listener immediately removes what we just inserted.
        for (int i=0;i<bag.getCapacity() && moved<row.amount;i++) {
            if (!device.online() || !stillViewing() || !permitInput()) break;
            int n=Machines.move(world,device.pos,source,destination,(int)Math.min(max,row.amount-moved),
                row.icon::isStackableWith,power);
            if (n==0) break;
            moved+=n;
        }
        reply=moved==0 ? transferIssue("No room or stock changed",1,false) : "Took "+moved;
        if (moved>0) { pins.collected(row.icon,null); inventoryChanged(); }
    }

    private ItemContainer pockets() {
        var p = playerRef.getReference();
        return InventoryComponent.getCombined(p.getStore(), p, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
    }

    @Override protected void inventoryChanged() {
        super.inventoryChanged();
        if (editor!=null) editor.tray.removed();
        if (device.io() && !device.has("Signal")) device.setting=0;
        if (device.bus() && device.mode==3 && !device.has("Signal")) device.mode=0;
        if (device.chamber() || device.chest() || device.cable() || device.provider() || device.host!=null || cardSlot() || condenser!=null) device.changed();
    }

    String memory(ItemContainer items,short slot,ItemStack held,boolean paste) {
        if (paste) {
            String result=Settings.paste(device,held,pockets());
            if (result.startsWith("Settings applied")) inventoryChanged();
            return result;
        }
        ItemStack copy=Settings.save(device,held);
        if (copy==null) return "No available frequency";
        if (!items.replaceItemStackInSlot(slot,held,copy).succeeded()) return "Card moved";
        Settings.saved(device,copy);
        return "Settings saved";
    }

    String mount(ItemContainer items,short slot,ItemStack held,Direction side) {
        if (side==null || !device.cable() || !device.accepts(held)) return "Choose a cable side";
        short face=(short)(side.ordinal()+(SurfaceDisplays.facade(held) ? 6 : 0));
        if (!ItemStack.isEmpty(device.bays().getItemStack(face))) return "Remove the part on "+side+" first";
        if (items.getItemStack(slot)!=held || Containers.move(items,slot,device.bays(),face,1)!=1) return "Part moved";
        inventoryChanged();
        var part=device.part(side);
        if (face<6 && part!=null) {
            part.builder=playerRef.getUuid();
            part.changed();
        }
        return "Fitted on "+side;
    }

    @Override protected boolean carriedClick(ItemContainer items, short slot, boolean right, boolean current) {
        run=null;
        if (refreshDraft()) return true;
        if (handle != null && items == handle.bar && slot == handle.slot) return true;
        if (pinning && pinPage()) { reply="Finish editing pins first"; return true; }
        if (!current) return true;
        ItemStack held = items.getItemStack(slot);
        if (ItemStack.isEmpty(held)) return true;
        int limit = right ? 1 : held.getQuantity();
        reply = "";
        confirmDeposit=false;
        if (bulk && bulkPage()) {
            bulk=false;
            depositStacks(held);
            return true;
        }
        if (cardSlot() && UpgradeKit.tool(held)) {
            kit.selected=kit.selected==held ? null : held;
            return true;
        }
        if (cardSlot() && kit.selected!=null && UpgradeKit.upgrade(held.getItemId())) {
            reply=kit.put(pockets(),held);
            return true;
        }
        if (device.lab()) {
            if (Laboratory.takesSample(device)) reply=Laboratory.sample(device,held);
            return true;
        }
        if (editor!=null && Cell.view(held) && !drafting() && !editing()) {
            if (Cell.read(held)==null) reply="Invalid View Cell";
            else if (Containers.move(items,slot,ContainerPort.of(device.viewCells()),1)>0) inventoryChanged();
            else reply="All five view slots are full";
            return true;
        }
        if (editor!=null && Crafting.encoded(held)) {
            if (editor.tray.insert(items,slot)) {
                inventoryChanged();
                readPattern();
                saveDraft();
            } else reply="Take the current pattern first";
            return true;
        }
        if (drafting() && !device.accepts(held)) {
            draft.sample(held,right);
            matchSamples();
            saveDraft();
            return true;
        }
        if (editing() && !device.accepts(held)) {
            reply=editor.sample(held,right);
            saveDraft();
            return true;
        }
        if (right && device.kind.equals("Pattern_Terminal") && tab()==Tab.Recipes && !device.accepts(held)) {
            var repair=ToolRepair.sample(held);
            if (repair!=null) {
                choices=null;
                recipe=repair.getId();
                reply="Repair pattern selected";
                return true;
            }
        }
        if (choices!=null && choices.exact() && !device.accepts(held)) {
            reply=choices.pick(held,right);
            saveDraft();
            return true;
        }
        if (onProviders()) {
            reply=right ? providers.quick(items,slot) : providers.insert(items,slot);
            return true;
        }
        if (onGrid()) {
            reply=matrix().add(items,slot,right);
            return true;
        }
        if (knife()) {
            if (held.getItemId().startsWith("Ingredient_Bar_")) device.filter=held.withQuantity(1);
            else reply="Select a metal bar";
            return true;
        }
        // A dye staged on an empty bench opts into painting. Other clicks
        // must still save and paste the bench's filter list.
        if (handle == null && Settings.card(held) && !(bench() && CellWorkbench.casing(device)!=null
                && ItemStack.isEmpty(device.bays().getItemStack((short)0)))) {
            reply=memory(items,slot,held,right);
            return true;
        }
        if (handle==null && device.tunnel()) {
            reply=device.tune(held) ? "Tuned to "+label(new ItemStack("Lattice_"+device.medium())) : "Choose a tunnel or matching item";
            return true;
        }
        if (cardSlot() && device.fitsCard(held)) {
            reply=device.fit(items,slot);
            if (reply.isEmpty()) inventoryChanged();
            return true;
        }
        if (stockPanel!=null) {
            reply=stockPanel.inventory(items,slot,right,pockets());
            return true;
        }
        if (handle == null && device.kind.equals("Wireless_Access_Point") && Handheld.wireless(held)) {
            reply=Handheld.pairSlot(device,items,slot,held);
            return true;
        }
        if (!cellScreen && handle == null && (!device.excavator() || !right) && device.accepts(held)) {
            if (device.cable()) {
                reply=mount(items,slot,held,device.face);
                return true;
            }
            if (device.inscriber() && device.stroke>0) { reply=PRESS_BUSY; return true; }
            if (condenser!=null) {
                reply=fit(items,slot,physical("Bay0"),1);
                return true;
            }
            int n = Containers.move(items, slot, device.inscriber() ? new PressPort(device,null) : ContainerPort.of(device.bays()), limit);
            if (n > 0) inventoryChanged();
            else reply = "All bays full";
            return true;
        }
        if (assembly!=null) {
            int n=Containers.move(items,slot,new Assembler(device),limit);
            if (n>0) inventoryChanged();
            else reply="Fit a pattern and matching materials";
            return true;
        }
        if (condenser!=null) {
            reply=condenser.feed(items,slot,limit,pockets());
            return true;
        }
        if (device.display()) {
            if (tab()==Tab.Patterns) return true;
            reply=device.conversion() && !ItemStack.isEmpty(device.filter)
                ? Monitor.store(device,items,slot,limit,pockets()) : Monitor.sample(device,held,right);
            return true;
        }
        if (bench()) {
            reply=stageFilter(held,right);
            return true;
        }
        if (device.sampling()) {
            if (Cell.storable(held)) {
                var key=device.storageBus() || device.plane() || TransferBus.mixed(device) ? ExternalStorage.sample(held,right) : held;
                if (device.addSample(key)) {
                    if (device.kind.equals("Level_Emitter")) device.unfiltered=!right && !FluidContainers.fluid(held).isEmpty();
                    inventoryChanged();
                }
                else reply="Already listed or full";
            }
            return true;
        }
        if (!portable && !device.online()) { reply = "Network offline"; return true; }
        if (FluidParcel.parcel(held) && (tab()==Tab.Liquids || tab()==Tab.All)) {
            reply=FluidParcel.deposit(portable ? handle.liquid("") : TerminalTransfer.liquid(device,handle,"",stockStorage()),items,slot,held);
        } else if (tab() == Tab.Items || tab()==Tab.All && !LiquidMeasure.empty(held)
                && FluidContainers.fluid(held).isEmpty() && (!right || LiquidMeasure.drain(held)==null)) {
            int n = Containers.move(items, slot, storage(), limit);
            reply = n > 0 ? "Stored " + n : transferIssue("No compatible space",1,false);
        } else if (tab() == Tab.Liquids || tab()==Tab.All) {
            var contents=LiquidMeasure.drain(held);
            String selected=contents==null ? liquid : contents.liquid();
            boolean filling=LiquidMeasure.empty(held);
            boolean moved=TerminalExchange.exchange(portable ? handle.liquid(selected) : TerminalTransfer.liquid(device,handle,selected,stockStorage()),
                items,slot,held,pockets());
            var fixed=filling ? LiquidMeasure.fill(held,selected) : contents;
            reply=moved ? "Transferred" : transferIssue("Select a fluid or check capacity",fixed==null ? 1 : fixed.amount(),true);
            if (moved && filling && pins!=null && !selected.isEmpty()) pins.collected(null,selected);
        }
        return true;
    }

    // The top-face viewer follows the mounted cartridge independently of the
    // shared pipe setting, even when a second visitor switches that setting.
    private boolean localCell() { return cellScreen || device.localCell(); }
    private Storage stockStorage() { return cellScreen ? Storage.cartridge(device) : device.storage(); }
    private ItemPort storage() { return portable ? handle : new TerminalTransfer(device,handle,stockStorage()); }

    private String transferIssue(String fallback,int n,boolean fluid) {
        if (n<=0) return fallback;
        int allowed=portable ? handle.affordable(n,fluid) : new TransferPower(device,handle).preview(n,fluid);
        if (allowed>=n) return fallback;
        return handle==null ? "Need transfer power" : "Recharge in a Charger";
    }

    @Override protected boolean previewMiddleClick(String grid,int slot) {
        if (editing() && (grid.equals("Targets") || grid.equals("OnHand"))) {
            if (!refreshDraft()) reply=editor.pick(grid,slot);
            return true;
        }
        if (onProviders() && grid.startsWith("Provider") && Laboratory.creative(playerRef,world)) {
            reply=providers.copy(grid,slot,pockets());
            return true;
        }
        if (!grid.equals("Index") || !pinPage()) return false;
        if (cellScreen) return true;
        if (slot<0 || slot>=shown.size() || !device.online() || pinning) return true;
        var row=shown.get(slot);
        if (row==null || IndexEntry.marker(row.icon.getItemId()) && !row.fluid) return true;
        String id=pinnedFluid(row);
        if (id==null && Laboratory.creative(playerRef,world)) {
            var copy=row.icon.withQuantity(Math.max(1,row.icon.getItem().getMaxStack()));
            var port=ContainerPort.of(pockets());
            if (port.insert(copy,true)!=copy.getQuantity()) reply="Make room for a stack";
            else {
                int copied=port.insert(copy,false);
                reply="Copied "+copied+" × "+row.label;
                if (copied>0) inventoryChanged();
            }
            return true;
        }
        for (var pattern:Crafting.catalog(device.grid).values()) {
            var product=Crafting.output(pattern);
            if (row.key.startsWith("make/") ? !row.key.equals("make/"+pattern.getId())
                : id==null ? !row.icon.isStackableWith(product) : !id.equals(FluidParcel.fluid(product))) continue;
            selectOrder(pattern.getId());
            return true;
        }
        reply="No matching pattern";
        return true;
    }

    private void selectFluid(String id,boolean right) {
        liquid=id;
        reply=FluidContainers.name(liquid);
        // A mounted fluid cell has no spare vessels. Only a regular
        // terminal may charge a network vessel in addition to the liquid.
        if (!right && !cellScreen && pinPage()) {
            String result=TerminalVessels.collect(device,handle,playerRef,pockets(),liquid);
            if (result!=null) {
                reply=result;
                if (result.startsWith("Filled ")) pins.collected(null,liquid);
            }
        }
    }

    private void selectOrder(String key) {
        recipe=key;
        source=tabs.indexOf(Tab.Patterns);
        recallSearch();
        page=0;
        fixed=null;
        jumpToOutput=helpOpen=false;
        costPage=0;
        reply="Set batches or preview the order";
    }

    @Override protected void previewClick(String grid, int slot, boolean right) {
        previewClick(grid,slot,right,false);
    }

    @Override protected void previewClick(String grid,int slot,boolean right,boolean shift) {
        run=null;
        if (refreshDraft()) return;
        if (condenser!=null && grid.equals("Focus")) {
            reply="Drop materials here to consume them";
            return;
        }
        if (grid.equals("ToolSlots")) {
            if (cardSlot() && kit.selected!=null) {
                reply=kit.remove(pockets(),slot,right ? null : device);
                if (reply.equals("Card fitted")) inventoryChanged();
            }
            return;
        }
        if (grid.equals("ProductIcon")) {
            if (workList() && immediate() && slot==0)
                reply=direct(shift || !sendBag ? CraftTarget.SYSTEM : CraftTarget.pack(pockets()));
            return;
        }
        if (assembly!=null) { reply=assembly.select(grid,slot,right,pockets()); return; }
        if (drafting()) {
            reply="";
            if (grid.equals("Index") && slot<shown.size() && shown.get(slot)!=null && device.online()) {
                var row=shown.get(slot);
                if (!row.fluid && !IndexEntry.marker(row.icon.getItemId())) reply=sample((short)draft.selected(),row.icon,true);
            }
            if (grid.equals("Example") && slot==0 && !recipe.isEmpty()) { action(); saveDraft(); }
            if (grid.equals("Samples")) {
                draft.select(slot,right);
                if (right) { matchSamples(); saveDraft(); }
            }
            return;
        }
        if (editing()) { reply=editor.choose(grid,slot,right); if (right) saveDraft(); return; }
        if (onProviders()) {
            reply=providers.select(grid,slot,right,pockets());
            return;
        }
        if (stockPanel!=null) {
            reply=stockPanel.select(grid,slot,right,pockets());
            return;
        }
        if (trayVisible() && !grid.equals("Index")) {
            if (grid.equals("CraftGrid")) reply=matrix().click(slot,right,pockets());
            else if (grid.equals("CraftResult") && slot==0) {
                if (!right) reply=makeTray(1,shift ? CraftTarget.SYSTEM : CraftTarget.pack(pockets()));
                else {
                    run=matrix().new Run(1);
                    advanceGrid();
                }
            }
            return;
        }
        if (!grid.equals("Index") || slot >= shown.size() || !portable && meter==null && !device.online() && tab()!=Tab.Returns) return;
        var row = shown.get(slot);
        if (row==null) return;
        confirmDeposit=false;
        if (bulk && bulkPage()) {
            bulk=false;
            if (row.fluid || row.key.startsWith("make/") || IndexEntry.marker(row.icon.getItemId()))
                reply="Select an item in stock";
            else fillFromStock(row);
            return;
        }
        if (pinning && pinPage()) {
            reply=IndexEntry.marker(row.icon.getItemId()) ? "Unavailable" : pins.toggle(row.icon,pinnedFluid(row));
            page=0;
            return;
        }
        if (tab()==Tab.Returns) {
            reply=ProviderReturns.take(device,Integer.parseInt(row.key),row.icon,right,pockets());
            return;
        }
        if (IndexEntry.marker(row.icon.getItemId())) {
            reply="Unavailable   /   "+row.key+"   /   "+row.amount;
            return;
        }
        reply = "";
        if (paintPicker() && !right && !shift) {
            selectPaint(row);
            return;
        }
        if (jobs.inventory) {
            reply=jobs.group==0 ? jobs.take(row.icon,right,pockets())
                : jobs.title()+"   /   "+row.amount+(FluidParcel.parcel(row.icon) ? " mB " : " × ")+row.label;
            return;
        }
        if (preview!=null) {
            reply=row.amount+" × "+row.label;
            return;
        }
        if (device.conversion()) {
            if (row.key.startsWith("make/")) {
                if (!orderSample()) reply="Pattern unavailable";
                return;
            }
            if (row.key.startsWith("liquid/")) { reply="Use an empty container"; return; }
            if (!Monitor.matches(device,row.icon)) { reply="Sample changed"; return; }
        }
        if (stockPage() && row.key.startsWith("make/")) {
            selectOrder(row.key.substring(5));
            return;
        }
        switch (tab()) {
            case Grid -> reply=matrix().pull(row.icon,right ? 1 : row.icon.getItem().getMaxStack());
            case Items, All -> {
                if (row.key.startsWith("liquid/")) {
                    selectFluid(row.key.substring(7),right);
                    return;
                }
                int max=Math.max(1,row.icon.getItem().getMaxStack());
                int take=right ? half && !shift ? (int)((Math.min(row.amount,max)+1)/2) : 1 : max;
                int n = Machines.move(world, device.pos, portable ? handle : stockStorage(), ContainerPort.of(pockets()),
                    take, row.icon::isStackableWith,portable ? null : new TransferPower(device,handle));
                reply = n == 0 ? transferIssue("No room or stock changed",1,false) : "Took " + n;
                if (n>0 && pins!=null) pins.collected(row.icon,null);
            }
            case Liquids -> selectFluid(row.key,right);
            case Recipes, Smithing, Cutting, Processes, Library, Patterns -> {
                if (editor!=null && tab()==Tab.Library) {
                    var saved=Crafting.resolve(device.grid,row.key);
                    if (saved==null || saved instanceof EmitterPattern) reply="Pattern unavailable";
                    else { selectPattern(saved); saveDraft(); }
                    return;
                }
                targetMet=false;
                recipe = row.key;
                jumpToOutput=false;
                costPage=0;
                var nativeRecipe=editor==null || ordering() ? null : Crafting.recipes().get(recipe);
                choices=nativeRecipe==null ? null : new RecipePattern.Editor(nativeRecipe);
                saveDraft();
            }
            case Jobs -> reply=jobs.choose(row.key);
            case Devices -> {
                if (meter!=null) meter.select(row.key);
                else reply=row.label+"   /   "+row.amount;
            }
            case Catalogue, Fluids -> {
                var sample=FilterCatalogue.sample(device,row.key,row.fluid,right);
                if (sample==null) reply="Sample unavailable";
                else if (!device.addSample(sample)) reply="Already listed or full";
                else {
                    inventoryChanged();
                    String id=ExternalStorage.fluidKey(sample);
                    reply="Filter added   /   "+(id==null ? row.label : FluidContainers.name(id));
                }
            }
            case Filters -> {
                if (row.icon.isStackableWith(device.filter)) device.filter=device.extra.isEmpty() ? null : device.extra.removeFirst();
                else device.extra.removeIf(k->k.isStackableWith(row.icon));
                inventoryChanged();
            }
            case Partitions -> reply=CellWorkbench.remove(device,row.icon,row.key.equals("card"));
        }
    }

    private String measure(ItemStack stack) {
        var fluid=FluidParcel.fluid(stack);
        return stack.getQuantity()+(fluid==null ? " × "+label(stack) : " mB "+FluidContainers.name(fluid));
    }

    private String label(ItemStack stack) {
        if (FluidParcel.parcel(stack)) return FluidParcel.label(stack);
        String key = stack.getItem().getTranslationKey();
        String name = key == null ? null : I18nModule.get().getMessage(playerRef.getLanguage(), key);
        if (name==null) name=stack.getItemId().replace('_',' ');
        String finish=FacadeFinishes.material(stack.getItemId());
        return finish==null ? name : name+"   /   "+label(new ItemStack(finish));
    }

    private void addFluid(List<Row> rows,String id,long volume,String key) {
        add(rows,IndexEntry.fluid(id,volume).icon(),volume,key,true);
    }

    private void add(List<Row> rows, ItemStack icon, long amount, String key) {
        add(rows,icon,amount,key,false);
    }

    private void add(List<Row> rows, ItemStack icon, long amount, String key, boolean fluid) {
        if (ItemStack.isEmpty(icon)) return;
        if (!IndexEntry.known(icon)) icon=IndexEntry.item(icon,amount).icon();
        String name = IndexEntry.marker(icon.getItemId()) ? "Unavailable   /   "+key : label(icon);
        var row=new Row(icon,amount,name,key,fluid);
        if (pinPage() && pins.index(icon,pinnedFluid(row))>=0 || query.matches(icon,name,key)) rows.add(row);
    }

    private List<Row> rows(NetworkMeter.Parts parts) {
        query.begin();
        var list = new ArrayList<Row>();
        Grid g = device.grid;
        if (device.kind.equals("Lab_Supply")) {
            for (var sample:Laboratory.outputs(device)) add(list,sample,sample.getQuantity(),sample.getItemId());
            return list;
        }
        if (jobs.inventory) {
            var remote=jobs.remote();
            var owner=jobs.cpu();
            var contents=remote==null ? JobProgress.contents(owner) : remote.contents();
            List<Storage.Entry> entries=switch(jobs.group) {
                case 1 -> contents.incoming(remote!=null ? remote.transit() : owner==null ? null : owner.transit);
                case 2 -> contents.planned();
                default -> contents.held();
            };
            for (var entry:entries) add(list,entry.sample(),entry.amount(),entry.sample().getItemId());
            return list;
        }
        if (pendingReview!=null) return list;
        if (preview!=null) {
            var group=switch(previewTab) {
                case 0 -> preview.ingredients;
                case 1 -> preview.products;
                default -> preview.missing;
            };
            for (var e:group.entries) add(list,e.sample(),e.amount(),e.sample().getItemId());
            if (group==preview.missing) preview.missingMaterials.forEach((id,n)->{
                var icon=IndexEntry.material(id,n).icon();
                if (query.matches(icon,id,id)) list.add(new Row(icon,n,id,id,false));
            });
            return list;
        }
        String key = null;
        if (device.online() && (tab()==Tab.Catalogue || tab()==Tab.Fluids || tab() == Tab.Recipes || tab() == Tab.Smithing || tab() == Tab.Cutting || tab() == Tab.Processes)) {
            key = tab() + "/" + MachineRecipes.revision() + "/" + playerRef.getLanguage() + "/" + sort + "/" + search;
            if (key.equals(catalogueKey)) return cachedRecipes;
        }
        var filters=CellWorkbench.filters(device,handle);
        if (portable) {
            Cell c = Cell.read(handle.original);
            for (int i=0; i<c.types(); i++) {
                if (c.liquid) {
                    addFluid(list,c.fluid(i),c.count(i),c.fluid(i));
                } else add(list, c.item(i), c.count(i), c.item(i).getItemId());
            }
        } else if (g == null || !device.online() && tab() != Tab.Devices && tab()!=Tab.Returns) return list;
        else switch (tab()) {
            case Returns -> {
                if (device.stocking!=null) for (int i=0;i<Stocking.SLOTS;i++) {
                    var held=device.stocking.slots[i];
                    if (held.count()>0) add(list,ProviderReturns.display(held),held.count(),Integer.toString(i));
                }
            }
            case Items, Liquids, All, Grid, Samples -> {
                watchStock(g);
                if (device.conversion() && !Monitor.fluid(device).isEmpty()) {
                    String id=Monitor.fluid(device);
                    long n=stockStorage().listedFluids().getOrDefault(id,0L);
                    if (n>0) addFluid(list,id,n,"liquid/"+id);
                }
                boolean pinned=pinPage() && !pins.empty();
                boolean stored=onGrid() || drafting() || localCell() || stockView!=1;
                if (tab()!=Tab.Liquids && (stored || pinned)) for (var e:stockStorage().listedItems()) {
                    if (!(pinned && pins.index(e.sample(),null)>=0) && (!stored || !CellWorkbench.visible(filters,e.sample(),null))) continue;
                    if (device.conversion() && !Monitor.matches(device,e.sample())) continue;
                    add(list,e.sample(),e.amount(),e.sample().getItemId());
                }
                if ((tab()==Tab.Liquids || tab()==Tab.All) && (stored || pinned)) stockStorage().listedFluids().forEach((id,volume)->{
                    if (!(pinned && pins.index(null,id)>=0) && (!stored || !CellWorkbench.visible(filters,null,id))) return;
                    addFluid(list,id,volume,tab()==Tab.All ? "liquid/"+id : id);
                });
                if (device.conversion() && list.isEmpty()) for (var r:Crafting.catalog(g).values()) {
                    var item=Crafting.output(r);
                    if (Monitor.matches(device,item)) { add(list,item,item.getQuantity(),"make/"+r.getId()); break; }
                }
                if (stockPage() && !device.conversion() && !localCell() && (stockView!=0 || pinned)) for (var r:Crafting.catalog(g).values()) {
                    var made=Crafting.output(r);
                    String id=FluidParcel.fluid(made);
                    if (id==null ? tab()==Tab.Liquids : tab()==Tab.Items) continue;
                    boolean kept=pinned && pins.index(made,id)>=0;
                    if (!kept && (stockView==0 || !CellWorkbench.visible(filters,id==null ? made : null,id))) continue;
                    if (stockView==1 && kept) {
                        // On Craftable a pinned product remains an order action even when
                        // it is in stock. Replace only the matching physical stock row.
                        list.removeIf(row->!row.key.startsWith("make/") && (id==null
                            ? row.icon.isStackableWith(made) : id.equals(pinnedFluid(row))));
                    }
                    if ((stockView==2 || kept) && list.stream().anyMatch(row->row.icon.isStackableWith(made)
                            || id!=null && id.equals(pinnedFluid(row)))) continue;
                    add(list,made,made.getQuantity(),"make/"+r.getId());
                }
            }
            case Recipes, Smithing, Cutting, Processes, Library, Patterns -> {
                var choices = tab()==Tab.Patterns || tab()==Tab.Library ? Crafting.catalog(g)
                    : tab() == Tab.Processes ? Processing.recipes() : Crafting.recipes();
                for (var r : choices.values()) {
                    if (device.kind.equals("Pattern_Terminal") && switch (tab()) {
                        case Recipes -> Crafting.family(r)!=Crafting.Family.Crafting;
                        case Cutting -> Crafting.family(r)!=Crafting.Family.Stonecutting;
                        case Smithing -> Crafting.family(r)!=Crafting.Family.Smithing;
                        default -> false;
                    }) continue;
                    ItemStack output = Crafting.output(r);
                    if (device.conversion() && !Monitor.matches(device,output)) continue;
                    add(list, output, output.getQuantity(), r.getId());
                }
            }
            case Catalogue, Fluids -> {
                if (filterCatalogue==null) filterCatalogue=FilterCatalogue.load();
                if (tab()==Tab.Catalogue) {
                    for (var sample:filterCatalogue.items()) add(list,sample,1,sample.getItemId());
                } else for (var id:filterCatalogue.fluids()) {
                    var display=IndexEntry.fluid(id,FluidContainers.VOLUME).icon().withQuantity(1);
                    String title=FluidContainers.name(id);
                    if (query.matches(display,title,id)) list.add(new Row(display,1,title,id,true));
                }
            }
            case Filters -> {
                add(list,device.filter,1,"sample");
                if (device.bus()) for (var item:device.activeExtras()) add(list,item,1,"sample");
            }
            case Partitions -> {
                var c=Cell.read(device.bays().getItemStack((short)0));
                var terminal=device.bays().getItemStack((short)0);
                if (Handheld.wireless(terminal)) for (int i=0;i<Handheld.batteries(terminal);i++)
                    add(list,new ItemStack("Lattice_Energy_Card"),1,"card");
                if (c!=null) {
                    for (var item:c.rules.keys) {
                        var id=CellFilter.liquidId(c,item);
                        add(list,item,1,id==null ? "sample" : "liquid/"+id,id!=null);
                    }
                    for (var id:c.rules.cards) add(list,new ItemStack(id),1,"card");
                }
            }
            case Jobs -> {
                jobs.choices().forEach((id,owner)->{
                    var task=owner.pending>0 ? Crafting.resolve(owner.grid,owner.job) : null;
                    var icon=task==null ? new ItemStack("Lattice_"+owner.kind) : Crafting.output(task);
                    add(list,icon,Math.max(1,owner.pending),id);
                });
                jobs.linked().forEach((id,cpu)->add(list,cpu.icon(),Math.max(1,cpu.pending()),id));
            }
            case Devices -> {
                if (parts!=null) parts.groups().forEach((kind,group)->
                    add(list,new ItemStack("Lattice_"+kind),group.count(),kind));
                else g.nodes.stream().map(Device::kind).distinct().forEach(kind ->
                    add(list,new ItemStack("Lattice_"+kind),g.nodes.stream().filter(d->d.kind.equals(kind)).count(),kind));
            }
        }
        var order = Comparator.comparing(Row::label, String.CASE_INSENSITIVE_ORDER).thenComparing(Row::key);
        Comparator<Row> sorted=switch(sort%3) {
            case 1 -> Comparator.comparingLong(Row::units).thenComparingLong(Row::fraction).reversed().thenComparing(order);
            case 2 -> Comparator.comparing((Row r)->TerminalSearch.pack(r.icon.getItemId()),String.CASE_INSENSITIVE_ORDER).thenComparing(order);
            default -> order;
        };
        list.sort(sort>=3 ? sorted.reversed() : sorted);
        // An exact display name or ID takes precedence over a partial match.
        if (!search.isBlank() && (tab()==Tab.Recipes || tab()==Tab.Patterns)) {
            list.sort(Comparator.comparing(row -> !productName(row.label).equalsIgnoreCase(search)
                && !row.icon.getItemId().equalsIgnoreCase(search) && !row.key.equalsIgnoreCase(search)));
        }
        if (key != null && !query.limited()) {
            catalogueKey = key;
            cachedRecipes = List.copyOf(list);
        }
        return list;
    }

    private boolean rate() {
        return (TransferBus.mixed(device) || device.kind.equals("Fluid_Export_Bus") || device.kind.equals("Fluid_Import_Bus"))
            && (!device.fuzzySetting() || tab()==Tab.Devices);
    }
    private boolean wearControl() { return device.emitter() && device.has("Fuzzy") && !EmitterPattern.enabled(device); }
    private boolean numbered() { return cellWear>=0 || Laboratory.adjustable(device) || rate() || device.inscriber() || device.fuzzySetting() || device.emitter() && !EmitterPattern.enabled(device) || device.tunnel() || device.kind.equals("Quantum_Link") || device.cable(); }
    private boolean priority() {
        return device.rack() && !cellScreen || device.provider() || (device.storageBus() || device.formation()) && (!device.fuzzySetting() || tab()==Tab.Devices);
    }
    private boolean pinPage() { return pins!=null && stockPage() && !jobs.inventory && preview==null; }
    private static String pinnedFluid(Row row) {
        if (row.fluid) return row.key.startsWith("liquid/") ? row.key.substring(7) : row.key;
        return row.key.startsWith("make/") ? FluidParcel.fluid(row.icon) : null;
    }

    /** Pin exact keys in their resource tab. Keep rows and clicks in identical order. */
    private int showPage(List<Row> results) {
        if (fixed!=null && pinPage()) {
            // Keep empty positions reserved for the original variant. Never act on its old balance.
            var current=new ArrayList<Row>(fixed.size());
            for (var original:fixed) {
                Row match=null;
                for (var row:results) {
                    if (row.fluid==original.fluid && row.key.equals(original.key)
                            && (row.fluid || row.icon.isStackableWith(original.icon))) {
                        match=row;
                        break;
                    }
                }
                current.add(match);
            }
            shown=java.util.Collections.unmodifiableList(current);
            return pinnedShown;
        }
        var first=new java.util.TreeMap<Integer,Row>();
        var ordinary=results;
        if (pinPage() && !pins.empty()) {
            ordinary=new ArrayList<Row>();
            for (var row:results) {
                int slot=pins.index(row.icon,pinnedFluid(row));
                if (slot<0 || first.putIfAbsent(slot,row)!=null) ordinary.add(row);
            }
        }
        int room=pageSlots()-first.size();
        pages=Math.max(1,Math.ceilDiv(ordinary.size(),room));
        page=Math.clamp(page,0,pages-1);
        var slice=new ArrayList<>(first.values());
        slice.addAll(ordinary.subList(page*room,Math.min(ordinary.size(),(page+1)*room)));
        shown=List.copyOf(slice);
        return first.size();
    }

    private boolean stockPage() { return cellScreen || itemView() || ordering() && tab()==Tab.Liquids; }
    private boolean itemView() { return ordering() && (tab()==Tab.Items || tab()==Tab.All); }
    private boolean ordering() {
        if (handle!=null) return Handheld.wireless(handle.original);
        if (editor!=null) return switch (tab()) {
            case Items,Liquids,All,Patterns,Jobs -> true;
            default -> false;
        };
        return device.views() || device.conversion() && tab()==Tab.Patterns;
    }
    private boolean manual() {
        return handle == null ? device.kind.equals("Crafting_Terminal")
            : handle.original.getItemId().equals("Lattice_Wireless_Crafting_Terminal");
    }

    private static final int[] STEPS={1,10,100,1000,16,32,64};
    private static final int DIRECT_TABS=12;
    private static final List<String> BUTTONS=buttonsForConsole();

    private static List<String> buttonsForConsole() {
        var keys=new ArrayList<>(List.of("Expand","GridBulk","Bulk","Deposit","Options","Partition","Overflow","IOFaces","VoidCell","ConfirmVoid","Freeze","Pace","Pin","ToolToggle","Draft","Erase","Source","Sort","Previous","Next","Mode","Face","Minus","Plus","Set","Step","Action","Reset","Cable","Traffic","Digit0","Digit1","Digit2","Digit3"));
        keys.addAll(List.of("OpenInventory","ClearSearch","ExtraTools","Explain","ChooseRecipe","OrderItem","ViewJobs","ManualGrid",
            "BrowseStock","NextCost","FewerBatches","MoreBatches","ShowDevices","ReadyFilter"));
        keys.addAll(List.of("PickPlace","MountedMove","TraySystem","TrayBag","SendSystem","SendBag","CraftSystem","StockLeft","StockRight"));
        for (int i=0;i<6;i++) keys.add("Pick"+i);
        for (int i=0;i<DIRECT_TABS;i++) keys.add("Tab"+i);
        for (int amount:STEPS) {
            keys.add("More"+amount);
            keys.add("Less"+amount);
        }
        return List.copyOf(keys);
    }

    private static String tabIcon(Tab tab) {
        return switch (tab) {
            case Items -> "Item_Cell_1K";
            case Liquids,Fluids -> "Fluid_Cell_1K";
            case All -> "Drive";
            case Grid -> "Crafting_Terminal";
            case Recipes -> "Crafting_Card";
            case Smithing -> "Smithing_Pattern";
            case Cutting -> "Stonecutting_Pattern";
            case Processes -> "Processing_Pattern";
            case Custom -> "Inscriber";
            case Patterns -> "Encoded_Pattern";
            case Providers -> "Pattern_Provider";
            case Devices -> "Controller";
            case Filters,Partitions -> "View_Cell";
            case Jobs -> "Crafting_Monitor";
            case Returns -> "Import_Bus";
            case Samples -> "Blank_Pattern";
            case Library -> "Pattern_Access_Terminal";
            case Catalogue -> "Terminal";
        };
    }

    private void showTabs(View view) {
        boolean previewing=preview!=null;
        int size=previewing ? 3 : tabs.size();
        int active=previewing ? previewTab : source;
        boolean visible=pendingReview==null && size>1;
        view.visible("#DirectTabs",visible);
        if (!visible) return;
        for (int i=0;i<DIRECT_TABS;i++) {
            view.visible("#Tab"+i,i<size);
            view.visible("#Current"+i,i==active);
            if (i<size) {
                String name=previewing ? List.of("Use","Make","Missing").get(i) : tabs.get(i).name();
                if (!fullControls && !previewing && simpleTerminal()) name=switch (tabs.get(i)) {
                    case Grid -> "Manual grid";
                    case Patterns -> "Auto-craft";
                    case All -> "Items + fluids";
                    default -> name;
                };
                view.tooltip("#Tab"+i,name);
                ConsoleLayout.icon(view,"Tab"+i,previewing
                    ? List.of("Import_Bus","Assembler","Level_Emitter").get(i) : tabIcon(tabs.get(i)));
            }
        }
    }

    private boolean numericControls() {
        return stockPanel!=null || assembly==null && !editing() && !onProviders()
            && (numbered() || priority() || ordering() && tab()!=Tab.Jobs);
    }
    private int step;
    private boolean targetMet;

    // A plain number keeps the batch workflow. A requested product count
    // rounds up to whole batches, and a target deducts matching stock first.
    private boolean units(String text) {
        boolean target=text.startsWith("=");
        String lower=text.toLowerCase(java.util.Locale.ROOT);
        int suffix=lower.endsWith(" items") ? 6 : lower.endsWith(" item") ? 5 : lower.endsWith("mb") ? 2 : 0;
        if (!target && suffix==0) return false;
        if (!reviewable()) { reply="Select a pattern first"; return true; }
        var pattern=Crafting.resolve(device.grid,recipe);
        if (pattern==null) { reply="Missing pattern"; return true; }
        var out=Crafting.output(pattern);
        String fluid=FluidParcel.fluid(out);
        if (suffix>0 && (fluid!=null)!=(suffix==2)) {
            reply=fluid==null ? "Enter items" : "Enter mB";
            return true;
        }
        int end=text.length()-suffix;
        if (end<=(target ? 1 : 0)) throw new NumberFormatException();
        long count=Quantity.parse(text.substring(target ? 1 : 0,end));
        if (count<1 || count>Integer.MAX_VALUE) throw new NumberFormatException();
        if (target) {
            var storage=device.grid.storage;
            if (fluid!=null) count-=storage.volume(fluid);
            else for (var e:storage.contents()) if (out.isStackableWith(e.sample())) {
                count-=Math.min(count,e.amount());
                if (count==0) break;
            }
        }
        targetMet=count<=0;
        if (targetMet) {
            clearPreview();
            batches=1;
            reply="Target already in stock";
        } else {
            batches=Math.toIntExact(Math.ceilDiv(count,out.getQuantity()));
            reply="Making "+((long)batches*out.getQuantity())+(fluid==null ? " items" : " mB");
        }
        return true;
    }

    private void adjust(int sign) {
        if (device.labRun!=null) { reply="Stop the countdown first"; return; }
        if (bench() && (cellWear<0 || displayedCell!=device.bays().getItemStack((short)0))) {
            reply="Check cell and Fuzzy Card";
            return;
        }
        long current = bench() ? cellWear : editWear && wearControl() ? device.durability
            : Laboratory.adjustable(device) ? Laboratory.size(device) : priority() ? device.priority : rate() ? device.transferLimit : numbered() ? device.threshold() : batches;
        int delta=STEPS[step]*sign;
        long next=delta>0 && current>Long.MAX_VALUE-delta ? Long.MAX_VALUE : current+delta;
        if (sign == 0) {
            try {
                if (ordering() && !onGrid() && units(amount)) { inventoryChanged(); return; }
                next = device.tunnel() ? Frequency.parse(amount) : Quantity.parse(amount);
            } catch (NumberFormatException e) {
                reply = Quantity.INVALID;
                return;
            }
        }
        if (bench()) reply=CellWorkbench.durability(device,Math.clamp(next,0,99));
        else if (editWear && wearControl()) device.durability=Math.clamp(next,0,99);
        else if (Laboratory.adjustable(device)) {
            boolean builder=device.kind.equals("Lab_Builder");
            device.setting=Math.clamp(next,builder ? 3 : 1,builder ? 64 : 1_000_000);
            device.changed();
        } else if (priority()) device.priority = Math.clamp(next,Integer.MIN_VALUE,Integer.MAX_VALUE);
        else if (rate()) device.transferLimit=Math.clamp(next,0,32000);
        else if (device.emitter()) device.setThreshold(next);
        else if (numbered()) {
            int max = device.inscriber() ? 100 : device.cable() ? 16 : device.fuzzySetting() ? 99 : 65535;
            device.setting = Math.clamp(next, 0, max);
            if (device.cable() || device.trunk() || device.kind.equals("Quantum_Link")) Networks.changed(world,device.pos);
        } else if (ordering()) { targetMet=false; batches=Math.clamp(next,1,onGrid() ? 64 : Integer.MAX_VALUE); }
        inventoryChanged();
    }

    private boolean reviewable() {
        return ordering() && device.online() && tab()==Tab.Patterns && !recipe.isEmpty()
            && (!device.conversion() || Monitor.offers(device,recipe));
    }

    private boolean canFit() {
        return preview!=null && batches>1 && !preview.reason.isEmpty() && reviewable();
    }

    private void clearPreview() {
        var active=pendingReview;
        pendingReview=null;
        if (active!=null) active.task().cancel(true);
        if (preview!=null) {
            preview=null;
            recallSearch();
        }
    }

    private boolean reviewing() { return preview!=null || pendingReview!=null; }
    private void review() { review(false); }

    private void review(boolean fit) {
        clearPreview();
        if (!reviewable()) return;
        page=0;
        pendingReview=new Review(recipe,batches,fit,
            CraftingQuote.preview(device.grid,recipe,batches,jobs.capacity(),fit));
    }

    private boolean finishReview() {
        var active=pendingReview;
        if (active==null || !active.task().isDone()) return false;
        pendingReview=null;
        if (!stillViewing() || !permitInput()) { close(); return false; }
        if (!reviewable() || !active.id().equals(recipe) || active.batches()!=batches) return true;
        if (active.task().state()!=java.util.concurrent.Future.State.SUCCESS) {
            if (active.task().state()==java.util.concurrent.Future.State.FAILED)
                LatticeTrace.previewFailure(active.task().exceptionNow());
            reply="Could not calculate order. Try again";
            return true;
        }
        var result=active.task().resultNow();
        preview=result.quote();
        page=0;
        previewTab=preview.reason.isEmpty() ? 0 : 2;
        recallSearch();
        if (active.fit()) {
            if (result.batches()==0) reply="No smaller order available";
            else {
                batches=result.batches();
                reply="Previewing "+batches+" of "+active.batches()+" batches";
            }
        }
        return true;
    }

    private void planIngredients() {
        ingredients=matrix().suggestions();
        if (ingredients.isEmpty()) return;
        gridBatches=batches;
        ingredientIndex=0;
        reviewIngredient();
    }

    private void reviewIngredient() {
        var line=ingredients.get(ingredientIndex);
        selectOrder(line.recipe());
        batches=line.batches();
        review();
        reply="Review ingredient "+(ingredientIndex+1)+" of "+ingredients.size();
    }

    private void backToGrid(String message) {
        ingredients=List.of();
        clearPreview();
        recipe="";
        page=0;
        source=tabs.indexOf(Tab.Grid);
        recallSearch();
        batches=gridBatches;
        reply=message;
    }

    private void nextIngredient(String last) {
        if (++ingredientIndex<ingredients.size()) reviewIngredient();
        else backToGrid(last);
    }

    @Override protected void click(String button) {
        if (voidPrompt!=null) {
            if (button.equals("VoidCell") || button.equals("ConfirmVoid")) {
                reply=voidPrompt.click(device,button.equals("ConfirmVoid"));
                return;
            }
            voidPrompt.cancel();
        }
        if (condenser!=null && condenser.modeChanged() && (button.equals("Action") || button.equals("Mode") || button.equals("Reset"))) {
            reply=CondenserPanel.CHANGED;
            return;
        }
        if (placement(button) || shortcut(button)) return;
        if (paintPicker() && !explain() && (button.equals("Next") || button.equals("Previous"))) {
            stepPaint(button.equals("Next") ? 1 : -1);
            return;
        }
        if (button.equals("Expand")) {
            if (!browse()) return;
            int first=page*Math.max(1,pageSlots()-pinnedShown);
            expanded=!expanded;
            if (onProviders()) providers.expand(expanded);
            else {
                fixed=null;
                page=first/Math.max(1,pageSlots()-pinnedShown);
            }
            return;
        }
        if (button.equals("GridBulk")) {
            if (!onGrid() || !device.online()) return;
            if (run!=null) { reply=run.stop(); run=null; }
            else {
                run=matrix().new Run(pockets().getCapacity());
                advanceGrid();
            }
            return;
        }
        run=null;
        if (refreshDraft()) return;
        if (button.startsWith("Tab")) {
            int count=preview==null ? tabs.size() : 3;
            if (pendingReview!=null || count<=1) return;
            for (int i=0;i<count;i++) if (button.equals("Tab"+i)) {
                int current=preview==null ? source : previewTab;
                if (i==current) return;
                bulk=confirmDeposit=targetMet=false;
                handleClick("Source",i-current);
                return;
            }
            return;
        }
        if (button.startsWith("More") || button.startsWith("Less")) {
            if (!numericControls()) return;
            int saved=step;
            for (int i=0;i<STEPS.length;i++) if (button.substring(4).equals(Integer.toString(STEPS[i]))) {
                step=i;
                try { click(button.startsWith("More") ? "Plus" : "Minus"); }
                finally { step=saved; }
                return;
            }
            return;
        }
        if (button.equals("EnterAmount")) {
            if (!numericControls()) return;
            click("Set");
            if (reviewable() && !reviewing() && !targetMet && (reply.isEmpty() || reply.startsWith("Making "))) review();
            return;
        }
        boolean backwards=button.startsWith("Back");
        if (backwards) {
            button=button.substring(4);
            if (!List.of("Source","Sort","Mode","Traffic","Face","Step","Pace").contains(button)) return;
        }
        if (button.equals("Bulk") || button.equals("Deposit")) {
            if (!bulkPage() || !device.online()) return;
            if (button.equals("Bulk")) {
                confirmDeposit=false;
                bulk=!bulk;
                reply=bulk ? "Pick stock to fill, or your item to store matches" : "";
            } else {
                bulk=false;
                if (confirmDeposit) { confirmDeposit=false; depositStacks(null); }
                else { confirmDeposit=true; reply="Store inventory, backpack and hotbar?"; }
            }
            return;
        }
        bulk=confirmDeposit=false;
        if (button.equals("Step")) {
            step=Math.floorMod(step+(backwards ? -1 : 1),STEPS.length);
            return;
        }
        if (button.equals("Mode") || button.equals("Face") || button.equals("Source")) targetMet=false;
        handleClick(button,backwards ? -1 : 1);
        if (editor!=null) switch (button) {
            case "Draft","Erase","Sort","Action","Traffic","Mode","Face","Reset","Set","Plus","Minus","Pace" -> saveDraft();
            case "Next","Previous" -> { if (drafting()) saveDraft(); }
        }
    }

    private long overflowRevision=-1;

    private void handleClick(String button,int direction) {
        if (pendingReview!=null && (button.equals("Action") || button.equals("Face") || button.equals("Source"))) return;
        if (button.equals("IOFaces") && device.io()) {
            device.sidedCells=!device.sidedCells;
            device.changed();
            reply=device.sidedCells ? "Inputs   /   "+device.topFace()+" + "+device.topFace().opposite() : "Any face can feed or collect";
            return;
        }
        if (button.equals("Overflow") && device.storageBus()) {
            if (overflowRevision!=device.inventoryRevision || !device.has("Void")) {
                reply="Bus changed. Check filters";
                return;
            }
            device.voidOverflow=!device.voiding();
            device.changed();
            reply=device.voiding() ? "Excess will be destroyed" : "Overflow loss disabled";
            return;
        }
        if (button.equals("Options")) { settings(); return; }
        if (button.equals("Partition") && device.storageBus()) {
            reply=device.online() ? device.grid.storage.partition(device) : "Bus offline";
            return;
        }
        if (button.equals("Pace") && reviewable()) {
            reply="Replanning order";
            review();
            return;
        }
        if (button.equals("Pace") && bench()) {
            reply=CellWorkbench.keep(device,!device.eject);
            return;
        }
        if (button.equals("Pace") && device.storageBus()) {
            device.showAllStock=!device.showAllStock;
            device.changed();
            reply=device.showAllStock ? "Count inputs, even when locked" : "Count extractable stock only";
            return;
        }
        if (button.equals("Pace") && TransferBus.mixed(device)) {
            device.adaptiveTransfers(!device.adaptiveTransfers());
            return;
        }
        if (button.equals("Freeze")) {
            if (pinPage() && !pinning) {
                fixed=fixed==null ? shown : null;
                reply=fixed==null ? "" : "Slots fixed, amounts update";
            }
            return;
        }
        switch (button) {
            case "Pin","Source","Next","Previous","Sort","Traffic" -> fixed=null;
        }
        if (button.equals("Pin")) {
            if (pinPage()) {
                pinning=!pinning;
                reply=pinning ? "Select stock to pin or unpin" : "";
            }
            return;
        }
        if (button.equals("ToolToggle") && !editing() && !onProviders()) {
            if (cardSlot() && kit.selected==null) kit.select(pockets());
            else kit.selected=null;
            return;
        }
        if (assembly!=null) { reply=assembly.click(button,direction,pockets()); return; }
        if (editing() && !button.equals("Source") && !button.equals("Cable")) {
            if (button.equals("Face")) readPattern();
            else reply=editor.click(button);
            return;
        }
        if (onProviders() && !button.equals("Source") && !button.equals("Cable")) {
            reply=providers.click(button,pockets(),direction);
            return;
        }
        if (stockPanel!=null && !button.equals("Cable")) {
            reply=stockPanel.click(button,amount,STEPS[step],direction<0);
            return;
        }
        reply = "";
        if (button.equals("Draft")) { toggleDraft(); return; }
        if (drafting()) {
            switch (button) {
                case "Sort" -> { draft.clear(); matchSamples(); return; }
                case "Next","Previous" -> {
                    draft.cycle(button.equals("Next") ? 1 : -1);
                    matchSamples();
                    return;
                }
            }
        }
        int previous=batches;
        switch (button) {
            case "Digit0","Digit1","Digit2","Digit3" -> {
                if (!device.tunnel()) return;
                device.setting=Frequency.cycle(device.setting,button.charAt(5)-'0');
                if (device.trunk()) Networks.changed(world,device.pos);
                inventoryChanged();
            }
            case "Previous" -> page = Math.max(0,page-1);
            case "Next" -> page = Math.min(pages-1,page+1);
            case "Source" -> {
                pinning=false;
                jobs.inventory=false;
                if (preview!=null) {
                    previewTab=Math.floorMod(previewTab+direction,3);
                    recallSearch();
                    page=0;
                    return;
                }
                page = 0;
                source = Math.floorMod(source+direction,tabs.size());
                if (tabQueries!=null) recallSearch();
                suppliedOnly=helpOpen=jumpToOutput=false;
                costPage=0;
                if (onGrid()) batches=Math.min(batches,64);
                choices=null;
                recipe = "";
                if (encodingPage() && device.encoding!=null && tab().name().equals(device.encoding.mode()))
                    recallDraft();
            }
            case "Sort" -> {
                if (pinning && pinPage()) { pins.clear(); page=0; reply="Pins cleared"; }
                else if (reviewing()) review();
                else { sort=Math.floorMod(sort+direction,SORTS.size()); keepView(true); page=0; }
            }
            case "Minus" -> adjust(-1);
            case "Plus" -> adjust(1);
            case "Set" -> adjust(0);
            case "Cable" -> switchTo(device.host);
            case "Traffic" -> {
                if (EmitterPattern.enabled(device)) { device.watchIncoming(!device.watchIncoming); return; }
                if (device.io()) { device.eject(!device.eject); return; }
                if (device.spatial()) {
                    if (world.getTick()>=nextFieldPreview) reply=drawField();
                    return;
                }
                if (device.display() && tab()!=Tab.Patterns) {
                    if (ItemStack.isEmpty(device.filter) && !device.eject) reply="Choose a sample first";
                    else device.eject(!device.eject);
                    return;
                }
                if (choices!=null) { choices.toggleLiquids(); return; }
                if (TransferBus.importer(device) || TransferBus.exporter(device) || device.plane()) { device.access(Math.floorMod(device.access+direction,3),false); return; }
                if (device.provider()) {
                    device.mode=1-device.mode;
                    device.changed();
                } else if (manual() && tab()==Tab.Recipes) {
                    source=tabs.indexOf(Tab.Grid);
                    page=0;
                    batches=Math.min(batches,64);
                    recallSearch();
                    if (recipe.isEmpty()) reply="Ctrl-click to add ingredients";
                    else {
                        reply=matrix().fill(recipe,pockets(),true);
                        recipe="";
                        planIngredients();
                    }
                } else if (onGrid()) {
                    if (jobs.awaiting()) { reply="Waiting for linked CPU"; return; }
                    reply=matrix().refill(pockets());
                    planIngredients();
                } else if (!ingredients.isEmpty()) nextIngredient("Back to grid");
                else if (stockPage() && !localCell()) { stockView=Math.floorMod(stockView-direction,VIEWS.size()); keepView(false); page=0; }
                else if (device.kind.equals("Charger")) reply=device.invite();
                else if (tab()==Tab.Jobs || device.cpuPart()) {
                    jobs.inventory=!jobs.inventory;
                    jobs.group=0;
                    recallSearch();
                    page=0;
                } else if (reviewing()) {
                    clearPreview();
                    page=0;
                } else if (reviewable()) {
                    review();
                } else if (bench()) reply=CellWorkbench.partition(device,false);
                else if (device.storageBus()) {
                    device.access(Math.floorMod(device.access+direction,3),device.unfiltered);
                    inventoryChanged();
                }
            }
            case "Face" -> {
                if (energy!=null) { reply=energy.toggleEnergy(); return; }
                if (canFit()) { review(true); return; }
                if (onGrid()) { reply=matrix().returnItems(true,pockets(),-1); return; }
                if (device.chest() && handle==null && !cellScreen && !ordering() && tab()!=Tab.Jobs) {
                    device.separateCell(!device.separateCell());
                    page=0;
                    stockView=pins==null ? 0 : defaults.view;
                    reply=device.separateCell() ? "Cell off network. Side pipes can pull." : device.chestPolicy();
                    return;
                }
                if (tab()==Tab.Jobs) { jobs.automatic(); recallSearch(); page=0; }
                else if (bench()) reply=CellWorkbench.remember(device);
                else if (wearControl()) editWear=!editWear;
                else if (editor!=null && !ordering())
                    reply=editor.tray.stale() ? "Pattern changed. Read it again" : editor.tray.erase()
                        ? "Blank pattern returned" : "Insert a pattern and check power";
                else if (device.inscriber()) device.eject(!device.eject);
                else if (device.provider()) ProviderRules.rotate(device,direction);
                else if (device.io()) device.access=Math.floorMod(device.access+direction,3);
                else if (device.host==null && (device.cable() || device.bus() || device.tunnel())) device.face = OptionCycle.step(device.face,direction<0,null);
                else if (ordering()) batches = Math.clamp(2L*batches,1,Integer.MAX_VALUE);
                if (device.trunk()) Networks.changed(world,device.pos);
                inventoryChanged();
            }
            case "Mode" -> {
                if (tab()==Tab.Jobs && ordering()) { reply=jobs.toggle(); return; }
                if (energy!=null && !device.anchor() && !device.spatial()) {
                    reply=energy.toggleTime();
                    return;
                }
                if (knife()) {
                    reply=Engraving.anchors(handle,pockets(),device.filter);
                    inventoryChanged();
                    return;
                }
                if (device.chest()) {
                    if (cellScreen || device.separateCell()) return;
                    device.mode=Math.floorMod(device.mode+direction,3);
                    page=0;
                    stockView=pins==null ? 0 : defaults.view;
                    device.changed();
                    reply=device.chestPolicy();
                    return;
                }
                if (choices!=null && choices.groups()) {
                    if (drafting() && !choices.exact()) choices.lockSamples(draft.items());
                    else choices.toggleItems();
                    return;
                }
                if (onGrid()) { reply=matrix().returnItems(false,pockets(),-1); return; }
                if (bench()) reply=CellWorkbench.partition(device,true);
                else if (device.provider()) device.access=Math.floorMod(device.access+direction,ProviderRules.BLOCKING.size());
                else if (device.cpuPart()) device.requests(Math.floorMod(device.mode+direction,3));
                else if (device.condenser()) {
                    device.mode = Math.floorMod(device.mode+direction,3);
                    device.discard=Condenser.Discard.OFF;
                } else if (device.anchor()) {
                    device.mode=device.mode==0 ? 1 : 0;
                    device.changed();
                    reply=device.mode==1 ? "Coverage visible nearby" : "Coverage hidden";
                } else if (device.spatial() || device.inscriber() || device.bus() || device.tunnel() || device.emitter() || device.kind.equals("IO_Port"))
                    device.mode = Math.floorMod(device.mode+direction,device.bus() ? device.has("Signal") ? 4 : 3 : 2);
                else if (ordering()) batches = 1;
                if (device.trunk()) Networks.changed(world,device.pos);
                inventoryChanged();
            }
            case "Action" -> action();
            case "Reset" -> {
                if (device.io()) {
                    device.transferWhenFull=!device.transferWhenFull;
                    device.changed();
                    reply=device.transferWhenFull ? "Full tray keeps transferring" : "Full tray stops transfers";
                    return;
                }
                if (condenser!=null) {
                    if (device.mode==2 && device.discard==Condenser.Discard.OFF && !device.bays().isEmpty()) {
                        device.discard=Condenser.Discard.EXCESS;
                        device.changed();
                    }
                    return;
                }
                if (energy!=null && device.anchor()) { reply=energy.toggleTime(); return; }
                if (editor!=null && !ordering()) { readPattern(); return; }
                if (device.lab()) {
                    if (device.labRun!=null) reply="Stop the countdown first";
                    else { device.filter=null; device.setting=0; device.cursor=0; device.changed(); }
                    return;
                }
                if (!ingredients.isEmpty()) { backToGrid("Back to grid"); return; }
                if (onGrid()) { reply=matrix().next(); return; }
                if (device.display()) {
                    if (tab()==Tab.Patterns) { source=0; page=0; }
                    else reply=Monitor.sample(device,null,false);
                } else if ((ordering() && tab()==Tab.Jobs || device.cpuPart()) && device.online()) {
                    reply=jobs.cancel();
                } else if (ordering()) {
                    return;
                } else if (device.sampling()) {
                    device.filter = null;
                    if (!bench()) device.extra.clear();
                    inventoryChanged();
                } else if (numbered()) {
                    device.setThreshold(0);
                    Networks.changed(world,device.pos);
                    inventoryChanged();
                }
                recipe = "";
                liquid = "";
                clearPreview();
            }
        }
        if (reviewing() && previous!=batches) review();
    }

    private void switchTo(Device next) {
        if (next==null) return;
        world.execute(()->{
            if (!stillViewing() || !permitInput()) return;
            var actor=playerRef.getReference();
            if (actor==null || !actor.isValid()) return;
            var player=actor.getStore().getComponent(actor,Player.getComponentType());
            var page=new Console(playerRef,world,new Vector3i(x,y,z),next,null);
            if (player!=null && page.permitInput()) player.getPageManager().openCustomPage(actor,actor.getStore(),page);
        });
    }

    private void action() {
        if (meter!=null) {
            reply=meter.export(device.grid);
            if (reply.isEmpty()) close();
            return;
        }
        if (jobs.inventory) {
            jobs.group=(jobs.group+1)%3;
            recallSearch();
            page=0;
            return;
        }
        if (device.transferTunnel() && device.mode==0) { device.eject(!device.eject); return; }
        if (device.lab()) { reply=Laboratory.toggle(device,playerRef); return; }
        if (tab()==Tab.Jobs && ordering()) {
            jobs.inventory=false;
            source=tabs.indexOf(Tab.Patterns);
            recallSearch();
            recipe="";
            page=0;
            return;
        }
        if (device.cable()) {
            switchTo(device.part(device.face));
            return;
        }
        switch (device.provider() ? "Pattern_Provider" : device.kind) {
            case "Export_Bus", "Fluid_Export_Bus" -> {
                if (device.has("Crafting") && !device.has("Inverter")) device.eject(!device.eject);
            }
            case "Storage_Bus" -> device.access(device.access,!device.unfiltered);
            case "Condenser" -> {
                if (device.mode==2) {
                    device.discard=device.discard==Condenser.Discard.OFF ? Condenser.Discard.ALL : Condenser.Discard.OFF;
                    device.changed();
                }
            }
            case "Charger" -> world.execute(()->{
                if (stillViewing() && permitInput()) Researcher.open(playerRef,device);
            });
            case "Crank" -> {
                if (device.power != null) {
                    long n = Machines.turnCrank(device);
                    inventoryChanged();
                    reply = n == 0 ? "Buffer full" : "+" + n + " E";
                }
            }
            case "Pattern_Provider" -> {
                ProviderRules.reset(device);
                device.setting=(Math.clamp(device.setting,0,ProviderRules.LOCK.size()-1)+1)%ProviderRules.LOCK.size();
                device.changed();
            }
            case "IO_Port" -> {
                if (device.has("Signal")) {
                    device.setting=(Math.clamp(device.setting,0,3)+1)%4;
                    inventoryChanged();
                }
            }
            case "Pulse_Charge" -> reply=PulseCharge.prime(device,playerRef.getUuid()) ? "Stand clear" : "Already armed or access denied";
            case "Spatial_IO_Port" -> reply=SpatialTransfer.swap(device,playerRef.getUuid());
            case "Knife" -> reply=Engraving.cut(handle,pockets(),device.filter,inscription);
            case "Cell_Workbench" -> reply=CellWorkbench.apply(device);
            case "Terminal", "Crafting_Terminal", "Wireless_Access_Point", "Conversion_Monitor", "Pattern_Terminal" -> {
                if (editor!=null && !ordering()) {
                    reply = editor.tray.stale() ? "Pattern changed. Read it again"
                        : choices!=null && !choices.ready() ? "Pick a sample for each material"
                        : editor.tray.write(choices!=null ? choices.encode() : Crafting.encode(recipe))
                            ? "Pattern ready" : "Check pattern, recipe and output";
                    return;
                }
                if (device.conversion() && tab()==Tab.Items) {
                    reply=Monitor.storeAll(device,pockets());
                    return;
                }
                if (!ordering()) return;
                if (onGrid()) reply=makeTray(batches,CraftTarget.pack(pockets()));
                else if (itemView()) half=!half;
                else if (tab()==Tab.Recipes && manual()) {
                    reply=direct(sendBag ? CraftTarget.pack(pockets()) : CraftTarget.SYSTEM);
                } else if (tab()==Tab.Patterns) {
                    if (!ingredients.isEmpty() && jobs.awaiting()) { reply="Waiting for linked CPU"; return; }
                    if (!ingredients.isEmpty() && !matrix().needed(recipe,batches,pockets())) {
                        backToGrid("Needs changed. Refill grid to check");
                        return;
                    }
                    if (targetMet) { reply="Target already in stock"; return; }
                    reply=jobs.request(recipe,batches,playerRef.getUuid());
                    if (reply.startsWith("Queued") || reply.startsWith("Sent ")) {
                        jumpToOutput=true;
                        var requested=Crafting.resolve(device.grid,recipe);
                        if (pins!=null && defaults.pin && requested!=null) pins.requested(Crafting.output(requested));
                        if (!ingredients.isEmpty()) {
                            nextIngredient(reply+"   /   Refill when ready");
                            return;
                        }
                        clearPreview();
                        page=0;
                    }
                }
            }
        }
    }


    /** Let an alternate input binding request the same private outline as the
     * port button. Require the current page, current permissions and cooldown. */
    public String previewField() {
        if (!world.isInThread() || !device.spatial() || !stillViewing() || !permitInput()) return "Port unavailable";
        if (world.getTick()<nextFieldPreview) return "Preview active";
        return drawField();
    }

    private String drawField() {
        nextFieldPreview=world.getTick()+Math.max(1,world.getTps());
        return FieldPreview.show(device,playerRef);
    }

    private void drawControls(View view) {
        Device d = device;
        boolean materials=choices!=null && choices.groups(), stored=choices!=null && choices.supportsLiquid();
        boolean mode = knife() || d.chest() && !cellScreen && !d.separateCell() || materials || bench() || d.anchor() || d.spatial() || d.provider() || d.cpuPart() || d.inscriber() || d.condenser() || d.bus() || d.tunnel() || d.emitter() || d.kind.equals("IO_Port") || ordering();
        if (bench()) {
            displayedCell=d.bays().getItemStack((short)0);
            cellWear=CellWorkbench.durability(d);
        }
        if (!wearControl()) editWear=false;
        boolean value=numericControls();
        String jobControl=tab()==Tab.Jobs && ordering() ? jobs.control() : "";
        view.visible("#Mode", tab()==Tab.Jobs ? !jobControl.isEmpty() : mode);
        view.visible("#Cable", d.host!=null);
        boolean schedule=TransferBus.exporter(d) && !d.has("Inverter");
        boolean sampleLock=d.display() && tab()!=Tab.Patterns && (!ItemStack.isEmpty(d.filter) || d.eject);
        view.visible("#Traffic",EmitterPattern.enabled(d) || d.io() || d.spatial() || sampleLock || schedule || TransferBus.importer(d) || d.plane() || stored || d.provider() || onGrid() || manual() && tab()==Tab.Recipes || stockPage() && !localCell() || d.kind.equals("Charger") || tab()==Tab.Jobs || d.cpuPart() || d.storageBus() || bench() || reviewable() || preview!=null);
        view.text("#TrafficText",!ingredients.isEmpty() ? ingredientIndex+1<ingredients.size() ? "Skip ingredient" : "Back to grid" : EmitterPattern.enabled(d)
            ? d.mode==0 ? d.watchIncoming ? "Waiting only" : "Whole job" : d.watchIncoming ? "Shared demand" : "This farm"
            : d.io() ? d.eject ? "Skip blocked" : "In order" : d.spatial() ? "Preview field" : sampleLock ? d.eject ? "Unlock sample" : "Lock sample" : d.plane() ? Planes.option(d) : TransferBus.importer(d) ? TransferBus.IMPORTS.get(d.access) : schedule ? TransferBus.ORDER.get(d.access) : stored ? choices.supply().label : d.provider() ? d.mode==0 ? "Listed" : "Hidden" : onGrid() ? "Refill grid" : manual() && tab()==Tab.Recipes ? recipe.isEmpty() ? "Open crafting grid" : "Fill crafting grid" : stockPage() ? "Show   /   "+VIEWS.get(stockView) : d.kind.equals("Charger") ? d.research!=null && d.research.invited
            ? "Dismiss researcher" : "Call researcher" : jobs.inventory ? "Back to list" : tab()==Tab.Jobs || d.cpuPart() ? "Held stock" : reviewing() ? "Back to patterns" : reviewable() ? "Preview order" : bench() ? "Paste filters ("+d.extra.size()+")" : d.storageBus() ? "Access   /   "+ExternalStorage.MODES.get(d.access) : "");
        boolean chestAccess=d.chest() && handle==null && !cellScreen && !ordering() && tab()!=Tab.Jobs;
        view.visible("#Face", chestAccess || wearControl() || d.io() || bench() || d.cable() || d.kind.equals("Pattern_Terminal") || d.inscriber() || d.host==null && (d.bus() || d.tunnel() || d.provider()) || ordering());
        view.visible("#Minus", value);
        view.visible("#Amount", value);
        view.visible("#Set", value);
        view.visible("#Step",value);
        view.text("#StepText","±"+STEPS[step]);
        view.visible("#SlotsText", editor==null && !value && !d.io());
        view.visible("#Plus", value);
        view.text("#ModeText", tab()==Tab.Jobs ? jobControl : knife() ? "Cut 4 anchors" : d.chest() ? d.chestPolicy() : materials ? choices.exact() ? "Locked materials" : "Allow substitutes" : onGrid() ? "Clear to bag" : bench() ? "Read stock" : d.cpuPart() ? List.of("All jobs","Players","Automation").get(d.processor==null
            || !d.processor.formed() ? 0 : d.processor.owner().mode)
            : d.anchor() ? d.mode==1 ? "Overlay on" : "Overlay off"
            : d.spatial() ? d.mode==1 ? "Live room" : "Carried cell"
            : d.condenser() ? List.of("Balls","Singularity","Discard").get(d.mode)
            : d.provider() ? ProviderRules.BLOCKING.get(d.access)
            : d.inscriber() ? d.mode==1 ? "Sided" : "Any side"
            : d.bus() ? List.of("Always","Signal high","Signal low","Pulse").get(d.mode)
            : d.tunnel() ? d.mode == 0 ? "Sender" : "Receiver"
            : EmitterPattern.enabled(d) ? d.mode==0 ? "While crafting" : "Request supply"
            : d.emitter() ? d.mode == 0 ? "At least" : "Below"
            : ordering() ? "1 batch" : d.mode == 0 ? "Unload" : "Fill");
        if (chestAccess) view.tooltip("#Face",d.separateCell() ? "Restore shared storage and the previous pipe mode" : "Remove this cell from network stock and allow side pipes to pull");
        view.text("#FaceText", chestAccess ? d.separateCell() ? "Share cell" : "Isolate cell" : canFit() ? "Fit stock" : wearControl() ? editWear ? "Edit threshold" : "Edit durability" : onGrid() ? "Clear to system" : tab()==Tab.Jobs ? "Automatic" : bench() ? "Save filters" : editor!=null && !ordering() ? "Erase" : d.provider() ? ProviderRules.face(d) : d.io() ? CellIO.RELEASE.get(d.access) : d.inscriber() ? d.eject ? "Push on" : "Push off" : ordering() ? "Double" : d.face.toString());
        view.text("#Value", Laboratory.adjustable(d) ? (d.kind.equals("Lab_Builder") ? "Edge   " : "E per step   ")+Laboratory.size(d) : rate() ? d.transferLimit==0 ? "Per step   /   Max" : "Per step   /   "+d.transferLimit : d.inscriber() ? d.setting==0 ? "Input limit   /   Full" : "Input limit   " + d.setting
            : priority() ? "Priority   " + d.priority : ordering() ? targetMet ? "Target met" : batches + " batches"
            : cellWear>=0 ? CellRules.label(cellWear) : editWear ? CellRules.label(d.durability) : d.fuzzySetting() ? CellRules.label(d.setting)
            : !numbered() ? "" : d.emitter() ? "Threshold   "+Quantity.compact(d.threshold(),6)
            : (d.cable() ? "Colour   " : "Frequency   ") + d.setting);
        String action = d.lab() ? Laboratory.button(d) : switch (d.provider() ? "Pattern_Provider" : d.medium()) {
            case "Export_Bus", "Fluid_Export_Bus" -> d.has("Crafting") && !d.has("Inverter")
                ? d.eject ? "Craft only" : "Stock first" : "";
            case "Storage_Bus" -> d.unfiltered ? "Filter inserts only" : "Filter both directions";
            case "Condenser" -> d.mode != 2 ? "" : d.discard==Condenser.Discard.OFF ? "Enable permanent discard" : "Stop discarding";
            case "Charger" -> d.research!=null && d.research.invited ? "Trade" : "";
            case "Crank" -> "Turn crank";
            case "Item_Tunnel","Fluid_Tunnel","Power_Tunnel" -> d.mode==1 ? "" : d.eject ? "Direct only" : "Auto transfer";
            case "Pattern_Provider" -> ProviderRules.LOCK.get(Math.clamp(d.setting,0,ProviderRules.LOCK.size()-1));
            case "IO_Port" -> d.has("Signal") ? CellIO.SIGNAL.get(Math.clamp(d.setting,0,3)) : "";
            case "Pulse_Charge" -> d.progress>0 ? "Armed" : "Prime";
            case "Spatial_IO_Port" -> "Swap volume";
            case "Knife" -> "Engrave press";
            case "Cell_Workbench" -> CellWorkbench.panel(d.bays().getItemStack((short)0),d.card().getItemStack((short)0)) ? "Swap terminal"
                : Settings.card(d.bays().getItemStack((short)0)) ? "".equals(CellWorkbench.casing(d)) ? "Clean card" : "Paint card"
                : CellWorkbench.casing(d)!=null ? CellWorkbench.casing(d).isEmpty() ? "Clean casing" : "Paint casing"
                : Cell.memoryTier(d.card().getItemStack((short)0))>0 ? "Upgrade memory" : !ItemStack.isEmpty(d.card().getItemStack((short)0))
                ? d.has("Void") ? "Install and void overflow" : "Install card"
                : ItemStack.isEmpty(d.filter) ? "Clear partition" : "Apply partition";
            case "Conversion_Monitor" -> tab()==Tab.Patterns ? "Request batches" : ItemStack.isEmpty(d.filter) ? "" : "Store all matching";
            case "Terminal", "Crafting_Terminal", "Wireless_Access_Point", "Pattern_Terminal" ->
                editor!=null && !ordering() ? editor.tray.current()!=null ? "Rewrite pattern" : "Encode pattern"
                : !ordering() ? "" : onGrid() ? "To inventory" : itemView() ? half ? "Right-click   /   Half stack" : "Right-click   /   One" : tab() == Tab.Recipes ? "Craft once" : tab()==Tab.Jobs ? "Choose pattern" : tab() == Tab.Patterns ? "Request batches" : "";
            default -> d.cable() && d.part(d.face)!=null ? "Open part" : "";
        };
        if (jobs.inventory) action=jobs.next();
        view.visible("#Action", !action.isEmpty());
        view.text("#ActionText", action);
        String reset = !ingredients.isEmpty() ? "Back to grid" : editor!=null && !ordering() ? "Read pattern" : d.lab() ? d.kind.equals("Lab_Node") ? "" : "Reset fixture" : d.display() ? tab()==Tab.Patterns ? "Back to stock" : d.eject ? "" : "Clear sample" : onGrid() ? matrix().alternate() : d.cpuPart() ? "Cancel CPU job" : ordering() ? tab()!=Tab.Jobs ? "" : jobs.manual() ? "Cancel selected job" : "Cancel first active job"
            : d.storageBus() ? "Clear filters" : d.sampling() ? "Clear sample" : numbered() ? "Reset to zero" : "";
        if (condenser!=null && d.mode==2 && d.discard==Condenser.Discard.OFF && !d.bays().isEmpty()) reset="Discard excess only";
        if (d.io()) {
            reset=d.transferWhenFull ? "Run if full" : "Wait if full";
            view.tooltip("#Reset",d.transferWhenFull ? "Keep transferring when all six finished slots are full."
                : "Pause transfers until a finished slot is free.");
        }
        view.visible("#Reset", !reset.isEmpty());
        view.text("#ResetText", reset);
        view.text("#Hint", !ingredients.isEmpty() ? "Request missing ingredient "+(ingredientIndex+1)+" of "+ingredients.size() : d.lab() ? Laboratory.takesSample(d) ? "Ctrl-click to sample" : "Creative test equipment" : onGrid() ? "Choose a destination for batches" : jobs.inventory ? switch(jobs.group) {
                case 1 -> "In transit   /   Awaiting delivery";
                case 2 -> "Planned   /   Still to start";
                default -> "Held stock   /   Reclaim when idle";
            }
            : d.chest() && !cellScreen && handle==null && !d.result().isEmpty() ? "Ctrl-click Waiting for the rest"
            : tab()==Tab.Jobs ? "Select a CPU or use Automatic"
            : materials && choices.exact() ? "Pick items to lock. Right to clear"
            : stored && choices.supply()==RecipePattern.Supply.MIXED ? "Filled first, then stored liquid"
            : stored && choices.supply()==RecipePattern.Supply.STORED ? "No empty containers returned"
            : materials ? "Uses any matching material"
            : d.spatial() ? SpatialPocket.bound(d.bays().getItemStack((short)0)) ? "Returns to its live room"
                : SpatialTransfer.filled(d.bays().getItemStack((short)0)) ? d.mode==1 ? "Converts cell to a live room" : "Swaps carried contents"
                : d.mode==1 ? "Moves you too. Plan a way back" : "Stores terrain inside the cell"
            : d.tunnel() ? "Click a digit or set 0x0000 to 0xFFFF"
            : d.condenser() ? "Input items are consumed"
            : tab()==Tab.Patterns && ordering() ? "Batches, 50 items, 500 mB or =50"
            : d.conversion() && !ItemStack.isEmpty(d.filter) ? shown.stream().anyMatch(r->r.key.startsWith("make/"))
                ? "Out of stock. Ctrl-click to order" : "Ctrl-click to take or store"
            : d.display() ? "Ctrl-click item, right-click fluid"
            : knife() ? "Pick a bar. Only presses need a name."
            : bench() && CellWorkbench.casing(d)!=null && ItemStack.isEmpty(d.bays().getItemStack((short)0)) ? "Choose a Memory Card or portable cell"
            : bench() ? Cell.memoryTier(d.card().getItemStack((short)0))>0 ? "Old memory returns to the tray" : CellFilter.hint(d)
            : d.kind.equals("Vibration_Chamber") ? "Ctrl-click fuel in your bag"
            : d.provider() ? tab()==Tab.Returns ? "Take blocked returns. Right-click for one" : "Switch to Returns for blocked products"
            : d.io() ? "Top row in, bottom row out"
            : d.inscriber() ? "Drag a press or print to either end"
            : tab()==Tab.Fluids ? "Choose a fluid to add its filter"
            : tab()==Tab.Catalogue ? "Click an item, right-click for fluid"
            : d.storageBus() || TransferBus.mixed(d) ? "Right-click a container for its fluid"
            : d.kind.equals("Level_Emitter") ? "Ctrl-click item, right-click fluid"
            : d.sampling() ? "Ctrl-click to set a sample"
            : cellScreen ? "Use a side to change the cell"
            : d.rack() ? "Ctrl-click a bay to eject"
            : stockPage() && stockView!=0 ? "Select a missing product to order"
            : tab()==Tab.Liquids && pinPage() ? "Fill bucket, right-click selects"
            : tab() == Tab.Liquids ? "Select fluid, then a container"
            : tab()==Tab.Items || tab()==Tab.All ? half ? "Right-click takes half a stack" : "Ctrl-click a stack, right-click one"
            : d.kind.equals("Pattern_Terminal") && tab()==Tab.Recipes ? "Right-click a tool to encode a repair"
            : tab() == Tab.Recipes ? "Select a recipe to see its cost"
            : d.cable() ? "Pick a face, then Ctrl-click a part" : "");
        reply=jobs.response(reply);
        view.text("#Reply", workList() && reply.equals("Queued 1 batches") ? "Queued 1 batch" :
            d.kind.equals("Lab_Builder") && (reply.isEmpty() || reply.startsWith("Building in")) ? d.status : d.spatial() && (reply.isEmpty() || reply.equals("Opening live room") || reply.equals("Transfer in progress")) ? d.status : reply);
    }

    private void showBusRate(View view) {
        var d=device;
        view.text("#PaceText",d.adaptiveTransfers() ? "Adaptive" : "Rapid");
        view.text("#Cost",TransferBus.capacity(d));
        view.text("#CostMore",d.mode==3 ? "Per rising edge" : !d.adaptive ? "Every 0.2 s"
            : d.transferPeriod()==0 ? "Waiting" : "Every "+d.transferPeriod()/20.0+" s");
    }

    private void watchStock(Grid grid) {
        displayedGrid=grid;
        displayedStock=grid.stockRevision;
        stockCooldown=2;
    }

    // Other players and automation can change the listed stock without a
    // click on this page. Keep the normal refresh for unobserved external
    // inventories and coalesce rapid writes on busy networks.
    private boolean stockChanged() {
        if (displayedGrid==null) return false;
        if (displayedGrid!=device.grid) return true;
        if (stockCooldown>0) {
            stockCooldown--;
            return false;
        }
        return displayedStock!=displayedGrid.stockRevision;
    }

    @Override protected void showLive(View view) {
        if (finishReview() || refreshDraft() || voidPrompt!=null && voidPrompt.stale(device)
                || stockChanged()) show(view);
        // Reflect routing changes with the lamps, between normal meter samples.
        if (meter!=null && device.grid!=null && meter.stale(device.grid)) show(view);
        if (TransferBus.mixed(device)) showBusRate(view);
        if (condenser!=null) {
            if (condenser.modeChanged()) {
                picked=null;
                placing=false;
                show(view);
            }
            condenser.update(view);
        }
        if (device.inscriber()) ConsoleLayout.press(view,device);
        if (device.inscriber() && device.stroke==0 && PRESS_BUSY.equals(reply)) {
            reply="";
            view.text("#Reply",reply);
        }
        if (device.provider()) view.text("#Detail",device.status());
        if (device.emitter() && !EmitterPattern.enabled(device)) {
            device.refreshMeter();
            String unit=device.kind.equals("Energy_Emitter") ? " E" : ItemStack.isEmpty(device.filter) ? " units" : device.measuredFluid ? " mB" : " items";
            view.text("#Detail",device.online() ? "Now   "+device.measured+unit : "Offline");
        }
        if (device.lab()) {
            view.text("#Detail",device.status);
            if (device.kind.equals("Lab_Builder")) {
                view.text("#ActionText",Laboratory.button(device));
                if (reply.startsWith("Building in")) view.text("#Reply",device.status);
            }
        }
        if (assembly!=null && assembly.stale()) show(view);
        if (providers!=null && providers.ready()) {
            reply=providers.finish(stillViewing() && permitInput() ? pockets() : null);
            inventoryChanged();
            show(view);
        } else if (onProviders() && providers.stale()) show(view);
        if (run!=null) {
            if (trayVisible() && stillViewing() && permitInput()) advanceGrid();
            else { reply=run.stop(); run=null; }
            show(view);
        } else if (trayVisible() && matrix().stale()) show(view);
        if (stockPanel!=null && stockPanel.stale()) show(view);
        if (view.shown("#WorkTrack")) MachineMeters.draw(view,device,energy);
        if (placing) view.text("#Hint",picked==null ? "Pick an item. Right-click for one" : "Now choose the destination");
    }

    @Override protected void show(View view) {
        view.visible("#Dock",true);
        if (restoreAmount) {
            view.inputValue("#Amount",amount);
            restoreAmount=false;
        }
        displayedGrid=null;
        draw(view);
        var face=surface();
        ConsoleLayout.arrange(view,device,face,expanded,numericControls(),onGrid());
        gestures(view);
        if (paintPicker() && !explain()) showPaint(view);
        else {
            view.visible("#Previous",true);
            view.visible("#Next",true);
        }
        if (voidPrompt!=null) voidPrompt.draw(view,device,face==ConsoleLayout.Face.MACHINE);
    }

    private void draw(View view) {
        refreshDraft();
        Device d = device;
        showTabs(view);
        showBrowser(view);
        layout(view);
        boolean tool=cardSlot() && UpgradeKit.find(pockets(),null)>=0;
        if (!tool || !kit.valid(pockets())) kit.selected=null;
        if (assembly!=null || stockPanel!=null || editing() || onProviders()) view.visible("#Counts",false);
        boolean allowPins=pinPage() && !tool;
        if (!allowPins) pinning=false;
        if (!pinPage()) fixed=null;
        view.visible("#Pace",bench() || device.storageBus() || TransferBus.mixed(device) || reviewable() && !reviewing());
        if (reviewable()) view.text("#PaceText","Replan");
        if (bench()) view.text("#PaceText",d.eject ? "Keep on" : "Keep off");
        if (device.storageBus()) view.text("#PaceText",device.showAllStock ? "All stock" : "Available");
        view.visible("#Bulk",bulkPage());
        view.visible("#Deposit",bulkPage());
        view.text("#BulkText",bulk ? "Cancel" : "All stacks");
        view.text("#DepositText",confirmDeposit ? "Confirm all" : "Store all");
        view.visible("#Freeze",pinPage() && !pinning);
        view.text("#FreezeText",fixed==null ? "Freeze" : "Resume");
        view.visible("#Options",pinPage());
        view.visible("#Partition",device.storageBus());
        view.visible("#IOFaces",d.io());
        if (d.io()) view.text("#IOFacesText",d.sidedCells ? "Sided" : "Any face");
        boolean overflow=d.storageBus() && d.has("Void");
        view.visible("#Overflow",overflow);
        overflowRevision=overflow ? d.inventoryRevision : -1;
        if (overflow) view.text("#OverflowText",d.voiding() ? "Stop overflow loss" : "Enable overflow loss");
        if (home()) allowPins=false;
        view.visible("#Pin",allowPins);
        view.text("#PinText",pinning ? "Done" : "Edit pins");
        if (!pinPage()) for (int i=0;i<9;i++) view.visible("#Pinned"+i,false);
        view.visible("#Summary",!onGrid());
        view.visible("#Detail",!onGrid());
        if (!onProviders()) view.visible("#ToolToggle",tool);
        view.visible("#ToolPanel",kit.selected!=null);
        if (!onProviders()) view.text("#ToolText",kit.selected==null ? "Tool cards" : "Hide cards");
        if (kit.selected!=null) view.slots("#ToolSlots",UpgradeKit.icons(kit.selected));
        view.text("#Title",label(handle == null ? new ItemStack("Lattice_" + d.medium()) : handle.original));
        view.text("#State", knife() ? "Shape a bar with the knife" : portable ? Cell.read(handle.original).usage() : d.standalone() ? "Standalone" : d.grid == null ? "Connecting" : d.grid.status(d,energy));
        for (int i=1;i<5;i++) view.visible("#Card"+i,!d.io() && cardSlot() && i<d.upgradeSlots());
        for (int i=0;i<3;i++) view.visible("#PortCard"+i,d.io());
        if (assembly!=null) {
            assembly.show(view,reply,this::label);
            return;
        }
        if (stockPanel!=null) {
            stockPanel.show(view,reply,this::label);
            view.visible("#Step",true);
            view.text("#StepText","±"+STEPS[step]);
            return;
        }
        if (editor!=null) {
            ProcessEditor.visible(view,editing(),drafting());
            for (int i=5;i<10;i++) view.visible("#Bay"+i,true);
            view.visible("#Draft",drafting() || tab()==Tab.Recipes || tab()==Tab.Smithing || tab()==Tab.Cutting);
            view.text("#DraftText",drafting() ? "Recipe list" : "Sample grid");
        }
        if (editing()) {
            editor.show(view,reply,this::label);
            return;
        }
        if (providers!=null) ProviderPanel.visible(view,onProviders());
        if (onProviders()) {
            providers.expand(expanded);
            providers.show(view,query,this::label,reply);
            return;
        }
        if (!reviewable()) {
            clearPreview();
            if (!ingredients.isEmpty()) backToGrid("Check the network");
        }
        if (resetSearch || restoreSearch) {
            view.inputValue("#Search",resetSearch ? "" : search);
            resetSearch=restoreSearch=false;
        }
        view.text("#SourceText", pendingReview!=null ? "Planning" : preview==null ? tab().name() : List.of("Use","Make","Missing").get(previewTab));
        view.text("#SortText",pinning ? "Clear" : reviewing() ? "Replan" : SORTS.get(sort));
        var parts=meter!=null && d.grid!=null ? meter.sample(d.grid) : null;
        var rows = rows(parts);
        if (workList() && d.grid!=null) watchStock(d.grid);
        recipeStock=workList() ? RecipeStock.read(device,recipeStock,tab()==Tab.Recipes) : null;
        if (recipeStock!=null && tab()==Tab.Recipes && suppliedOnly) {
            rows=rows.stream().filter(row->recipeStock.supplied(Crafting.find(row.key))).toList();
        }
        if (paintPicker()) paintRows=List.copyOf(rows);
        pinnedShown=showPage(rows);
        var activeProducts=new ArrayList<ItemStack>();
        int active=0;
        if (pinPage() && !cellScreen && d.online()) {
            for (var cpu:d.grid.processors) if (cpu.pending>0) {
                active++;
                if (pinnedShown>0) {
                    var task=Crafting.resolve(cpu.grid,cpu.job);
                    if (task!=null) activeProducts.add(Crafting.output(task));
                }
            }
            for (var cpu:QuantumJobs.processors(d)) if (cpu.pending()>0) {
                active++;
                if (pinnedShown>0) activeProducts.add(cpu.icon());
            }
        }
        for (int i=0;i<9;i++) {
            var pin=pinPage() && i<pinnedShown ? shown.get(i) : null;
            view.visible("#Pinned"+i,pin!=null);
            view.visible("#Working"+i,pin!=null && activeProducts.stream().anyMatch(product->{
                if (ItemStack.isEmpty(product)) return false;
                String fluid=pinnedFluid(pin);
                return fluid==null ? pin.icon.isStackableWith(product) : fluid.equals(FluidParcel.fluid(product));
            }));
        }
        var icons = new ArrayList<ItemStack>();
        boolean badges=false;
        int cells=workList() ? 9 : expanded ? Math.max(9,Math.ceilDiv(shown.size(),9)*9) : pageSlots();
        int height=52*(cells/9)-4;
        view.bounds("#IndexContent",0,0,464,height+5);
        view.bounds("#Index",0,5,464,height);
        view.bounds("#Counts",0,5,464,height);
        for (int i=cells;i<renderedCells;i++) {
            view.visible("#Count"+i,false);
            view.visible("#Big"+i,false);
        }
        renderedCells=cells;
        boolean big=pinPage() && defaults.large;
        for (int i=0;i<cells;i++) {
            var row=i<shown.size() ? shown.get(i) : null;
            boolean craft=row!=null && pinPage() && row.key.startsWith("make/");
            var group=parts==null || row==null ? null : parts.groups().get(row.key);
            boolean fault=group!=null && group.missing()>0;
            if (meter!=null && (fault || row!=null && row.amount>=10000)) view.background("#Count"+i,fault ? "#ad2136" : "#0b1d2b");
            boolean liquidFilter=row!=null && row.fluid && bench();
            boolean large=liquidFilter || fault || craft || row!=null && (row.amount>=10000 || big && row.amount>0);
            view.visible("#Count"+i,large && !big);
            view.visible("#Big"+i,large && big);
            ItemStack icon;
            if (large) {
                badges=true;
                view.text((big ? "#Big" : "#Count")+i,liquidFilter ? "mB" : fault ? "! "+group.missing() : craft ? "+" : Quantity.compact(row.amount,4));
                icon=craft || row.fluid ? row.icon.withQuantity(1) : IndexEntry.badged(row.icon,row.amount);
            } else icon=row==null ? ItemStack.EMPTY : IndexEntry.item(row.icon,row.amount).icon();
            icons.add(ItemHint.withCost(icon,playerRef.getLanguage()));
        }
        view.visible("#Counts",badges);
        view.slots("#Index", icons);
        String pageLabel=pinning ? pins.size()+" / 9 pins" : rows.size()+(rows.size()==1 ? " result" : " results");
        if (trayVisible()) {
            if (pages>1) pageLabel+="   "+(page+1)+"/"+pages;
        } else pageLabel+="    /    Page "+(page+1)+" of "+pages;
        if (!pinning && active>0) pageLabel+=(trayVisible() ? "   " : "   /   ")+active+(active==1 ? " job" : " jobs");
        view.text("#Page",query.limited() ? "Try a simpler search" : pageLabel);
        view.visible("#GridBulk",onGrid());
        view.text("#GridBulkText",run==null ? "Fill pack" : "Stop");
        view.visible("#GridStack",onGrid());
        view.visible("#CraftGrid",trayVisible());
        view.visible("#CraftResult",trayVisible());
        view.text("#BayTitle", onGrid() ? matrix().heading() : d.cable() ? "   D         U         N         S         W         E" : d.condenser() ? "MEMORY COMPONENT" : d.rack() ? "STORAGE CELLS" : editor!=null ? "BLANKS    /    VIEW CELLS" : handle == null && d.views() ? "VIEW CELLS" : handle == null && d.bayCount() > 0 ? "INPUT" : "NETWORK");
        if (cardSlot()) view.text("#BayTitle",(bench() ? "CELL" : d.bus() || d.emitter() ? "SAMPLE" : "INPUT")
            +"   /   "+(d.upgradeSlots()>1 ? d.upgradeSlots()+" UPGRADE SLOTS" : bench() ? "CARD, MEMORY OR PAINT" : "UPGRADE"));
        if (d.inscriber()) view.text("#BayTitle","TOP      ITEM     BOTTOM   /   4 CARDS");
        if (editor!=null) view.text("#BayTitle","BLANKS    /    PATTERN");
        if (d.io()) view.text("#BayTitle","INPUT   /   FINISHED CELLS");
        if (d.excavator()) view.text("#BayTitle","CUTTING TOOLS   /   UPGRADES");
        for (int i = 0; i < 10; i++) view.visible("#Bay"+i, !cellScreen && !onGrid() && handle == null && !d.cable() && !d.io() && (i < d.bayCount() || editor!=null && i>=5));
        if (d.chest() && !cellScreen && handle==null) {
            view.text("#BayTitle","CELL    WAITING");
            view.visible("#Bay1",true);
        }
        for (int i=0;i<12;i++) view.visible("#Fit"+i,d.cable() || d.io());
        view.visible("#Output", outputSlot() && !d.io());
        view.visible("#Card", cardSlot() && !d.io());
        view.text("#SlotsText", outputSlot() ? "Result" : "");
        Device busy=jobs.cpu();
        var mounted=cellScreen ? Cell.read(d.bays().getItemStack((short)0)) : null;
        if (cellScreen) view.text("#BayTitle","MOUNTED CELL");
        var field=d.spatial() && d.online() ? SpatialField.find(d) : null;
        String summary = cellScreen ? mounted==null ? "No cell installed" : mounted.usage() : d.processor!=null ? d.processor.summary() : d.spatial() ? field==null ? "Check pylon lines and channels" : field.shape() : d.condenser() ? "" : d.rack() ? Containers.stacks(d.bays()).size() + " of " + d.bayCount() + " bays full"
            : d.kind.equals("Vibration_Chamber") ? ChamberBurn.summary(d,energy)
            : d.emitter() && !EmitterPattern.enabled(d) ? "Target   "+d.threshold()
            : d.inscriber() ? ""
            : d.fabricator() ? Machines.chargerSummary(d)
            : busy != null ? busy.pending + " batches left" : d.grid == null ? "" : d.grid.energy() + " E available";
        if (condenser==null) view.text("#Summary", d.io() ? CellIO.summary(d) : !cellScreen && d.separateCell() ? "Isolated cell" : summary);
        if (d.bus() && tab()!=Tab.Devices) view.text("#Summary", "Filters   /   "+(ItemStack.isEmpty(d.filter) ? 0 : 1+d.activeExtras().size())+" of "+d.filterLimit());
        if (condenser==null) view.text("#Detail", !cellScreen && d.separateCell() ? "Side pipes can pull and insert"
            : TransferBus.pooledChest(d) ? "Open chest side: Isolate cell"
            : d.io() ? CellIO.detail(d) : d.kind.equals("Vibration_Chamber") ? ChamberBurn.detail(d,energy,ChamberBurn.blocked(d))
            : d.excavator() ? PlaneRunes.on(d).summary() : portable && Cell.portable(handle.original)
            ? com.hytaleinfinite.api.energy.ItemEnergy.get(handle.original)+"/"+Cell.read(handle.original).battery()+" E"
            : (d.storageBus() || TransferBus.mixed(d)) && ExternalStorage.fluidKey(d.filter)!=null
            ? "Fluid   /   "+ExternalStorage.fluidKey(d.filter) : d.cable() ? "Top row parts   /   bottom row covers" : knife() ? inscription : d.kind.equals("Wireless_Access_Point") ? Handheld.rangeLabel(d,energy)
            : d.processor!=null && busy!=null && busy.pending>0 ? busy.job+"   /   "+busy.status
            : d.provider() ? d.status() : busy != null ? busy.status : d.status);

        if (bench()) {
            var cell=Cell.read(d.bays().getItemStack((short)0));
            if (cell!=null) {
                view.text("#Summary","Filters   /   "+cell.rules.keys.size()+" of "+CellRules.MAX_KEYS);
                view.text("#Detail",filterLabel(d.filter));
            }
        }
        if (d.storageBus() && d.grid!=null) {
            long pos=BlockPos.offset(d.pos,d.face);
            var attached=Blocks.withoutState(Blocks.type(d.grid.world,BlockPos.x(pos),
                BlockPos.y(pos),BlockPos.z(pos)));
            String name=attached==null || Blocks.isClear(attached) ? "None" : attached.getItem()==null
                ? attached.getId().replace('_',' ') : label(new ItemStack(attached.getItem().getId()));
            view.text("#Detail","Attached to "+name+(ExternalStorage.fluidKey(d.filter)==null
                ? "" : "   /   "+ExternalStorage.fluidKey(d.filter)));
        }

        CraftingRecipe r = onGrid() ? matrix().current() : recipe.isEmpty() ? null : Crafting.resolve(device.grid,recipe);
        if (choices!=null) r=choices.preview();
        var selection = d.filter;
        if (onGrid()) selection=matrix().preview(r);
        else if (r != null) selection = Crafting.output(r);
        else if (!liquid.isEmpty()) selection = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), liquid);
        if (cellScreen) selection=d.bays().getItemStack((short)0);
        view.visible("#Focus", cellScreen ? mounted!=null : !onGrid() && (handle != null || d.bayCount() == 0 || condenser!=null));
        if (mounted!=null || handle != null || d.bayCount() == 0) view.slots("#Focus", List.of(ItemStack.isEmpty(selection)
            ? handle != null ? handle.original : new ItemStack("Lattice_" + d.medium()) : selection));
        if (r != null && Processing.external(r)) view.text("#Detail", "Machine   /   " + Processing.bench(r));
        if (d.provider() && (tab()==Tab.Returns || d.returnSlotsUsed()>0))
            view.text("#Summary","Blocked returns   /   "+d.returnSlotsUsed()+" of 9 slots");
        if (r instanceof RecipePattern variant) view.text("#Summary",variant.description());
        if (r instanceof ToolRepair)
            view.text("#Summary",onGrid() ? "Repair   /   "+(long)matrix().preview(r).getDurability()+" durability"
                : "Repair   /   Both tools' remaining uses + 5%");
        if (r instanceof ProcessSheet sheet) {
            view.text("#Summary","Expect   /   "+java.util.Arrays.stream(sheet.bill.products)
                .map(this::measure).collect(java.util.stream.Collectors.joining(" + ")));
        }
        if (r instanceof EmitterPattern farm) view.text("#Summary","Supply on signal   /   "+measure(farm.product));
        if (EmitterPattern.enabled(d) && !ItemStack.isEmpty(d.filter)) {
            var id=EmitterPattern.fluid(d);
            view.text("#Detail",id.isEmpty() ? "Item   /   "+label(d.filter) : "Fluid   /   "+FluidContainers.name(id));
        }
        if (d.tunnel()) {
            view.visible("#Cost",false);
            view.visible("#CostMore",false);
            for (int i=0;i<4;i++) {
                var ink=Frequency.tone(d.setting,i);
                view.visible("#Digit"+i,true);
                view.text("#Digit"+i+"Text",String.valueOf(ink.digit()));
                view.background("#Ink"+i,ink.swatch);
            }
        }
        view.text("#Selection", d.tunnel() ? "Address   /   0x"+Frequency.hex(d.setting) : r != null || onGrid() && !ItemStack.isEmpty(selection) ? label(selection) : !liquid.isEmpty() ? FluidContainers.name(liquid)
            : bench() ? filterLabel(d.filter) : !ItemStack.isEmpty(d.filter) ? "Sample   /   " + label(d.filter) : "");
        var bill=describedInputs(r);
        int split = (bill.size()+1)/2;
        view.text("#Cost", String.join("  +  ", bill.subList(0, split)));
        view.text("#CostMore", String.join("  +  ", bill.subList(split, bill.size())));
        if (d.excavator()) {
            view.text("#Cost",PlaneRunes.on(d).example());
            view.text("#CostMore","1 item or 125 mB   /   "+LatticeSettings.usage().multiplier()+" E");
        }
        if (TransferBus.mixed(d)) showBusRate(view);
        if (d.cpuPart() && busy!=null && busy.schedule!=null)
            view.text("#CostMore",JobProgress.line(busy));
        if (tab()==Tab.Jobs || jobs.inventory || jobs.manual() && tab()==Tab.Patterns) {
            view.text("#Summary",busy==null ? jobs.manual() ? "CPU unavailable" : "Automatic CPU selection" : JobPanel.location(busy));
            view.text("#Detail",busy==null ? "" : busy.pending>0 ? busy.pending+" batches   /   "+(busy.suspended ? "Suspended" : busy.status)
                : busy.reserved!=null ? "Returning held stock" : "Idle   /   "+busy.craftingThreads()+" threads");
            if (tab()==Tab.Jobs || jobs.inventory) {
                var task=busy==null || busy.pending==0 ? null : Crafting.resolve(busy.grid,busy.job);
                view.text("#Selection",task==null ? "" : label(Crafting.output(task)));
                view.text("#Cost",busy==null ? "" : busy.processor.summary());
                String time=busy==null ? "" : JobProgress.line(busy);
                view.text("#CostMore",!time.isEmpty() ? time : busy==null || busy.reserved==null ? "" : busy.reserved.entries.size()+" types in CPU");
            }
            var remote=jobs.remote();
            if (remote!=null) {
                view.text("#Summary",remote.label());
                view.text("#Detail",remote.detail());
                if (tab()==Tab.Jobs || jobs.inventory) {
                    view.text("#Selection",remote.pending()==0 ? "" : label(remote.icon()));
                    view.text("#Cost",remote.summary());
                    view.text("#CostMore",!remote.progress().isEmpty() ? remote.progress() : remote.stock().isEmpty() ? "" : remote.stock().size()+" types in CPU");
                }
            }
        }
        if (preview!=null) {
            view.text("#Summary",preview.operations+" operations   /   Inputs ~"+preview.cost.inputEnergy()+" E");
            view.text("#Detail",preview.reason.isEmpty() ? "All ingredients available" : preview.reason);
            view.text("#Cost",preview.ingredients.entries.size()+" input types   /   "+preview.products.entries.size()+" products");
            view.text("#CostMore",batches+" batches   /   "+preview.cost.bytes()+" B");
        }
        if (editor!=null && tab()==Tab.Recipes && recipe.isEmpty() && editor.tray.current()!=null
                && Crafting.pattern(editor.tray.current())==null) {
            var issue=new PatternIssue(editor.tray.current());
            view.text("#Selection","Unknown recipe");
            view.text("#Cost",issue.key());
            view.text("#CostMore",issue.detail());
        }
        drawControls(view);
        if (pendingReview!=null) {
            view.text("#Summary",pendingReview.fit() ? "Finding a smaller order" : "Calculating order");
            view.text("#Detail","No stock reserved");
            view.text("#Cost","");
            view.text("#CostMore",batches+" batches");
            view.visible("#Action",false);
            view.visible("#Face",false);
        }
        if (energy!=null) showEnergy(view,d,field);
        if (meter!=null) view.visible("#PartRate",parts!=null);
        if (parts!=null) showController(view,parts);
        if (drafting()) draft.show(view,r);
        drawSimple(view,r,active);
        showTray(view,r);
        if (immediate() && !workList()) {
            view.visible("#Minus",false);
            view.visible("#Plus",false);
            view.text("#Value","");
        }
    }

    private void showEnergy(View view,Device d,SpatialField field) {
        view.visible("#Face",true);
        view.text("#FaceText",energy.energyButton());
        if (d.anchor()) {
            view.visible("#Reset",true);
            view.text("#ResetText",energy.timeButton());
        } else if (!d.spatial()) {
            view.visible("#Mode",true);
            view.text("#ModeText",energy.timeButton());
        }
        if (meter!=null || d.grid==null) return;
        var grid=d.grid;
        if (d.spatial()) {
            var total=Power.read(grid.measuredSupply());
            view.text("#Selection",energy.capacity(total));
            if (field!=null && field.edge()<=128) view.text("#Cost","Required   /   "+energy.stored(field.cost()));
        } else if (d.anchor() || d.kind.equals("Wireless_Access_Point")) {
            view.text("#Summary",energy.stored(grid.energy())+" available");
            if (d.anchor() && grid.anchorArea!=null) {
                var area=grid.anchorArea;
                view.text("#Selection",NetworkAnchors.totals(grid));
                if (d.online()) view.text("#Detail",area.columns()+(area.columns()==1 ? " chunk" : " chunks")
                    +"   /   "+energy.stored(Power.operatingCost(area.step()))+" per step");
                view.text("#Cost","Upkeep   /   "+energy.rate(grid.idleRate(d)));
                view.text("#CostMore",LatticeSettings.anchorTicks() ? "Natural ticks enabled" : "Natural ticks near players");
            }
        }
    }

    private void showController(View view,NetworkMeter.Parts parts) {
        var kind=meter.selection();
        var picked=parts.groups().get(kind);
        if (picked!=null) {
            var item=new ItemStack("Lattice_"+kind);
            view.slots("#Focus",List.of(item));
            view.text("#BayTitle",picked.count()+" × "+label(item));
        }
        view.text("#PartRate",picked==null ? "Select a part for power details" : meter.describe(kind,picked));
        view.text("#Summary","Network "+parts.serial()+"   /   "+parts.status());
        view.text("#Detail",meter.channels);
        view.text("#Selection",meter.capacity());
        view.text("#Cost",meter.supply());
        view.text("#CostMore",meter.draw());
        view.visible("#Action",meter.canExport());
        view.text("#ActionText","Export grid");
        view.text("#Hint","Channels     "+meter.rate(parts.draw()));
    }
}
