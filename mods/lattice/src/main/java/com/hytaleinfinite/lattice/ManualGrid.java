package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.List;

/** Nine real ingredient slots. Recipes use Hytale's material requirements.
 * The wired version lives in the terminal component. A portable tray travels
 * in the held item's metadata and is never stored on its radio. */
final class ManualGrid {
    static final KeyedCodec<SimpleItemContainer> KEY=new KeyedCodec<>("LatticeTray",SimpleItemContainer.CODEC);
    private final Device station;
    private final PlayerRef player;
    private final Handheld.Handle handle;
    private final SimpleItemContainer tray;
    private final List<String> options=new ArrayList<>();
    private long seen=-1,revision=-1;
    private short selected=-1;
    private String preferred="",incomplete="";
    private List<GridOrders.Line> suggestions=List.of();
    private boolean edited=true;
    private GridRefit refit;

    ManualGrid(Device station,Handheld.Handle handle,PlayerRef player) {
        this.player=player;
        this.station=station;
        this.handle=handle;
        if (handle==null) tray=station.craftingGrid();
        else {
            var saved=handle.original.getFromMetadataOrNull(KEY);
            tray=saved==null ? new SimpleItemContainer((short)9) : saved;
        }
    }

    boolean stale() { return edited || seen!=station.inventoryRevision || revision!=MachineRecipes.revision(); }
    private boolean allowed() {
        return station.attached() && station.online() && tray.getCapacity()==9 && (handle==null || handle.valid());
    }
    private boolean accepts(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (!Handheld.wireless(stack) || Handheld.emptyTray(stack)) && !Containers.holdsItems(stack)
            && (handle==null || Cell.storable(stack));
    }

    private boolean save() {
        edited=true;
        if (handle==null) {
            station.changed();
            return true;
        }
        if (!handle.valid()) return false;
        var next=handle.original.withMetadata(KEY,tray);
        if (!handle.bar.replaceItemStackInSlot(handle.slot,handle.original,next).succeeded()) return false;
        handle.original=handle.bar.getItemStack(handle.slot);
        return true;
    }

    List<ItemStack> items() {
        var items=new ArrayList<ItemStack>(9);
        for (short i=0;i<9;i++) {
            var s=tray.getItemStack(i);
            items.add(ItemStack.isEmpty(s) ? ItemStack.EMPTY : s);
        }
        return items;
    }

    private void restore(List<ItemStack> before) {
        tray.clear();
        for (short i=0;i<9;i++) if (!ItemStack.isEmpty(before.get(i))) tray.setItemStackForSlot(i,before.get(i),false);
    }
    private void deliver(ItemPort target,ItemStack item) {
        int left=item.getQuantity()-target.insert(item,false);
        if (left>0) DroppedItems.scatter(station.grid.world,BlockPos.x(station.pos),BlockPos.y(station.pos),
            BlockPos.z(station.pos),List.of(item.withQuantity(left)));
    }

    private short slot(ItemStack sample) {
        if (selected>=0) return selected;
        // A refit uses one upgrade per square. Keep separately supplied
        // cards in separate squares unless the player selects a stack.
        if (sample.getItemId().endsWith("_Card")) for (short i=0;i<tray.getCapacity();i++)
            if (ItemStack.isEmpty(tray.getItemStack(i))) return i;
        return (short)new ItemWindow(tray).destination(sample);
    }

    String add(ItemContainer inventory,short from,boolean single) {
        return add(inventory,from,single ? 1 : Integer.MAX_VALUE,-1);
    }

    String add(ItemContainer inventory,short from,int count,int target) {
        if (!allowed() || handle!=null && inventory==handle.bar && from==handle.slot) return "Terminal unavailable";
        var sample=inventory.getItemStack(from);
        if (!accepts(sample)) return "Choose a loose ingredient";
        short to=target<0 ? slot(sample) : (short)target;
        if (to<0 || to>=9) return "Grid full";
        var before=items();
        var item=before.get(to);
        if (!ItemStack.isEmpty(item) && !item.isStackableWith(sample)) return "Choose a matching square";
        int n=Containers.move(inventory,from,tray,to,count);
        if (n<=0) return "Choose an empty or matching slot";
        if (!save()) {
            restore(before);
            deliver(ContainerPort.of(inventory),sample.withQuantity(n));
            return "Terminal moved";
        }
        selected=-1;
        return "Added "+n;
    }

    String pull(ItemStack sample,int max) { return pull(sample,max,-1); }

    String pull(ItemStack sample,int max,int target) {
        if (!allowed() || !accepts(sample)) return "Choose a loose ingredient";
        short to=target<0 ? slot(sample) : (short)target;
        if (to<0 || to>=9) return "Grid full";
        var before=items();
        var existing=before.get(to);
        if (!ItemStack.isEmpty(existing) && !sample.isStackableWith(existing)) return "Select a matching slot";
        int count=ItemStack.isEmpty(existing) ? 0 : existing.getQuantity();
        int limit=Math.min(max,sample.getItem().getMaxStack()-count);
        if (limit<=0) return "Slot full";
        var storage=station.grid.storage;
        var paid=new TerminalTransfer(station,handle).extract(limit,sample::isStackableWith,false);
        if (ItemStack.isEmpty(paid)) return "Stock changed";
        if (!tray.setItemStackForSlot(to,paid.withQuantity(count+paid.getQuantity()),false).succeeded() || !save()) {
            restore(before);
            deliver(storage,paid);
            return "Terminal moved";
        }
        selected=-1;
        return "Added "+paid.getQuantity();
    }

    // Stage the two endpoints together. A handheld's tray lives in its hotbar metadata.
    String move(int from,int to,int max,ItemContainer destination) {
        if (!allowed() || from<0 || from>=9 || to<0 || to>=(destination==null ? 9 : destination.getCapacity())
                || destination==null && from==to || handle!=null && destination==handle.bar && to==handle.slot)
            return "Grid unavailable";
        var next=items();
        var held=next.get(from);
        if (ItemStack.isEmpty(held)) return "Slot changed";
        var other=destination==null ? next.get(to) : destination.getItemStack((short)to);
        var bag=destination==null ? null : new SlotEdit(destination);
        if (!ItemStack.isEmpty(other) && !other.isStackableWith(held)) {
            if (bag!=null || max<held.getQuantity()) return "Choose an empty or matching slot";
            next.set(from,other);
            next.set(to,held);
        } else {
            int have=ItemStack.isEmpty(other) ? 0 : other.getQuantity();
            int n=Math.min(Math.min(held.getQuantity(),max),held.getItem().getMaxStack()-have);
            if (n<=0) return "Slot full";
            next.set(from,n==held.getQuantity() ? ItemStack.EMPTY : held.withQuantity(held.getQuantity()-n));
            if (bag==null) next.set(to,held.withQuantity(have+n));
            else bag.put(to,held.withQuantity(have+n));
        }
        if (!(bag==null ? SlotEdit.commit(stage(next)) : SlotEdit.commit(stage(next),bag))) return "Slot changed";
        updated(next);
        return bag==null ? "Grid updated" : "Moved to inventory";
    }

    String click(int index,boolean network,ItemContainer pockets) {
        if (!allowed() || index<0 || index>=9) return "Grid unavailable";
        if (ItemStack.isEmpty(tray.getItemStack((short)index))) {
            selected=selected==index ? -1 : (short)index;
            return selected<0 ? "Automatic placement" : "Next ingredient in slot "+(index+1);
        }
        return returnItems(network,pockets,index);
    }

    String returnItems(boolean network,ItemContainer pockets,int index) {
        return returnItems(network,pockets,index,Integer.MAX_VALUE);
    }

    String returnItems(boolean network,ItemContainer pockets,int index,int max) {
        if (!allowed()) return "Grid unavailable";
        ItemPort target=network ? new TerminalTransfer(station,handle) : ContainerPort.of(pockets);
        selected=-1;
        int moved=0;
        for (short i=0;i<9;i++) {
            if (index>=0 && index!=i) continue;
            var before=items();
            var held=before.get(i);
            if (ItemStack.isEmpty(held)) continue;
            int n=target.insert(held.withQuantity(Math.min(held.getQuantity(),max)),true);
            if (n<=0 || !tray.removeItemStackFromSlot(i,n).succeeded()) continue;
            if (!save()) { restore(before); return "Terminal moved"; }
            deliver(target,held.withQuantity(n));
            moved+=n;
        }
        return moved==0 ? "Nothing moved" : "Returned "+moved;
    }

    String refill(ItemContainer pockets) { return fill(incomplete.isEmpty() ? preferred : incomplete,pockets,true); }

    List<GridOrders.Line> suggestions() { return suggestions; }

    private void stock(List<ItemStack> available) {
        var filters=CellWorkbench.filters(station,handle);
        for (var entry:station.grid.storage.contents()) {
            var sample=entry.sample();
            if (accepts(sample) && CellWorkbench.visible(filters,sample,null))
                available.add(sample.withQuantity(Math.clamp(entry.amount(),1,Integer.MAX_VALUE)));
        }
    }

    private void carried(List<ItemStack> available,SlotEdit bag) {
        for (int i=0;i<bag.size();i++) {
            var held=bag.get(i);
            available.add((handle==null || held!=handle.original) && accepts(held) ? held : ItemStack.EMPTY);
        }
    }

    boolean needed(String id,int batches,ItemContainer pockets) {
        var recipe=Crafting.recipes().get(incomplete);
        if (!allowed() || recipe==null || batches<=0) return false;
        var available=items();
        stock(available);
        carried(available,new SlotEdit(pockets));
        var updated=GridOrders.plan(station,handle,MachineRecipes.ingredients(recipe),available);
        return updated.lines().stream().anyMatch(line->line.recipe().equals(id) && line.batches()>=batches);
    }

    private String ready(GridOrders parts,String result) {
        if (parts==null) {
            incomplete="";
            return result;
        }
        incomplete=preferred;
        suggestions=parts.lines();
        return "Review missing ingredients";
    }

    String fill(String id,ItemContainer pockets,boolean manual) {
        return fill(id,pockets,manual,null);
    }

    private String fill(String id,ItemContainer pockets,boolean manual,List<ItemStack> previous) {
        suggestions=List.of();
        if (!allowed()) return "Grid unavailable";
        if (ToolRepair.repair(id)) return "Place two matching tools in the grid";
        var recipe=Crafting.recipes().get(id);
        if (recipe==null) return "Select a recipe first";
        preferred=id;
        if (manual) incomplete="";
        GridOrders parts=null;
        selected=-1;
        edited=true;
        var need=MachineRecipes.ingredients(recipe);
        var available=items();
        var storage=station.grid.storage;
        int[] take=MachineRecipes.take(need,available);
        if (take==null) {
            stock(available);
            take=MachineRecipes.take(need,available);
        }
        int bagStart=available.size();
        var power=new TransferPower(station,handle);
        var bag=new SlotEdit(pockets);
        int withdrawn=take==null ? 0 : java.util.Arrays.stream(take,9,bagStart).sum();
        if (take==null || power.preview(withdrawn,false)<withdrawn) {
            if (!manual) return take==null ? "Missing ingredients" : noTransferPower();
            carried(available,bag);
            if (take==null) take=MachineRecipes.take(need,available);
            if (take==null) {
                incomplete=id;
                parts=GridOrders.plan(station,handle,need,available);
                if (parts.lines().isEmpty()) return parts.incoming() ? "Already ordered" : "Missing ingredients";
                need=parts.present();
                if (need.isEmpty()) return ready(parts,"");
                take=MachineRecipes.take(need,available);
                if (take==null) return "Stock changed";
            }
            withdrawn=java.util.Arrays.stream(take,9,bagStart).sum();
            if (power.preview(withdrawn,false)<withdrawn) {
                take=GridFill.fromPack(need,available,bagStart);
                if (take==null) return noTransferPower();
                withdrawn=java.util.Arrays.stream(take,9,bagStart).sum();
                if (power.preview(withdrawn,false)<withdrawn) return noTransferPower();
            }
        }
        var plan=GridFill.plan(need,available,take,bagStart,bag);
        if (plan==null) return "Recipe needs more than nine slots";
        var layout=GridLayout.forRecipe(recipe,previous==null ? available.subList(0,9) : previous);
        if (layout!=null) layout.arrange(plan.slots());
        if (!manual && previous!=null) keepPositions(previous,plan.slots());
        if (plan.slots().equals(available.subList(0,9))) return ready(parts,"Ready");
        var outgoing=stage(plan.slots());

        // Work out the entire return path before withdrawing anything. With
        // only cells, the deposit and payment can share one atomic snapshot.
        boolean external=!plan.withdrawals().isEmpty() && storage.readableBuses();
        boolean route=!plan.displaced().isEmpty() && storage.itemBuses();
        var recipient=external || route ? TerminalRecipient.of(station.grid.world,player,pockets) : null;
        if ((external || route) && recipient==null) return "Player unavailable";
        boolean cells=!route && !plan.displaced().isEmpty() || !external && !plan.withdrawals().isEmpty();
        var batch=cells ? storage.new Batch(false) : null;
        if (!external) for (var wanted:plan.withdrawals())
            if (batch.change(wanted,null,wanted.getQuantity(),false)!=wanted.getQuantity()) return "Stock changed";
        int surplus=plan.displaced().stream().mapToInt(ItemStack::getQuantity).sum();
        int limit=surplus==0 ? 0 : Math.max(0,power.preview(withdrawn+surplus,false)-withdrawn);
        int[] routed=route ? storage.gridReturns(plan.withdrawals(),plan.displaced(),limit) : null;
        if (route && routed==null) return "Stock changed";
        int returned=0;
        for (int i=0;i<plan.displaced().size();i++) {
            var item=plan.displaced().get(i);
            int count=Math.min(limit-returned,item.getQuantity());
            int moved=route ? routed[i] : count>0 && Cell.storable(item) ? batch.change(item,null,count,true) : 0;
            if (!route) returned+=moved;
            if (moved<item.getQuantity() && !bag.give(item.withQuantity(item.getQuantity()-moved)))
                return "Make room for unused ingredients";
        }

        // Hold port withdrawals until the physical slots commit. A refund
        // must never be fed to a machine or destroyed by a Void Card.
        var held=new ArrayList<ItemStack>();
        boolean committed=false;
        try {
            if (external) for (var wanted:plan.withdrawals()) {
                int left=wanted.getQuantity();
                while (left>0) {
                    var paid=storage.extract(left,wanted::isStackableWith,false);
                    if (ItemStack.isEmpty(paid)) return "Stock changed";
                    held.add(paid);
                    left-=paid.getQuantity();
                }
            }
            if (!allowed() || !items().equals(available.subList(0,9))) return "Grid changed";
            int units=withdrawn+returned;
            if (handle!=null && units!=0) {
                var paid=handle.withGridPayment(outgoing.get(handle.slot),units);
                if (paid==null) return noTransferPower();
                outgoing.put(handle.slot,paid);
            }
            java.util.function.BooleanSupplier commit=()->SlotEdit.commitWith(()->batch==null || batch.commit(),bag,outgoing);
            if (units==0 || handle!=null) committed=commit.getAsBoolean();
            else {
                if (power.preview(units,false)<units) return noTransferPower();
                committed=power.move(units,false,n->n==units && commit.getAsBoolean() ? n : 0)==units;
            }
            if (!committed) return "Stock or inventory changed";
            updated(plan.slots());
            // The surplus has now left the tray. Charge only what the live
            // route accepts and deliver a refused balance to the player once.
            String result="Grid filled";
            if (route) for (int i=0;i<routed.length;i++) {
                if (routed[i]<=0) continue;
                var item=plan.displaced().get(i).withQuantity(routed[i]);
                int moved=allowed() && station.grid.storage==storage
                    ? TerminalTransfer.deposit(storage,power,item,false) : 0;
                if (moved<routed[i] && !recipient.give(item.withQuantity(routed[i]-moved))) result="Grid filled / Check drops";
            }
            return ready(parts,result);
        } finally {
            if (!committed) for (var paid:held) recipient.give(paid);
        }
    }

    // Automatic refill may change quantities, but should leave a hand-arranged
    // tray in place. Only permute the already paid stacks, never synthesize any.
    private static void keepPositions(List<ItemStack> previous,List<ItemStack> next) {
        var arranged=new ArrayList<>(next);
        for (int i=0;i<previous.size();i++) {
            var old=previous.get(i);
            int match=i;
            while (match<arranged.size()) {
                var candidate=arranged.get(match);
                if (ItemStack.isEmpty(old) ? ItemStack.isEmpty(candidate)
                        : !ItemStack.isEmpty(candidate) && old.isStackableWith(candidate)) break;
                match++;
            }
            if (match==arranged.size()) return;
            java.util.Collections.swap(arranged,i,match);
        }
        java.util.Collections.copy(next,arranged);
    }

    private String noTransferPower() { return handle==null ? "Need transfer power" : "Recharge in a Charger"; }

    private SlotEdit stage(List<ItemStack> slots) {
        var outgoing=new SlotEdit(handle==null ? tray : handle.bar);
        if (handle==null) {
            for (int i=0;i<9;i++) {
                var item=slots.get(i);
                outgoing.put(i,ItemStack.isEmpty(item) ? null : item);
            }
        } else {
            var next=new SimpleItemContainer((short)9);
            for (short i=0;i<9;i++) {
                var item=slots.get(i);
                if (!ItemStack.isEmpty(item)) next.setItemStackForSlot(i,item,false);
            }
            outgoing.put(handle.slot,handle.original.withMetadata(KEY,next));
        }
        return outgoing;
    }

    private void updated(List<ItemStack> slots) {
        edited=true;
        selected=-1;
        if (handle==null) station.changed();
        else {
            handle.original=handle.bar.getItemStack(handle.slot);
            restore(slots);
        }
    }

    CraftingRecipe current() {
        if (stale()) {
            var held=items();
            refit=GridRefit.match(held);
            if (refit==null) RecipeDraft.match(held,options);
            else {
                options.clear();
                preferred="";
            }
            if (!options.isEmpty() && !options.contains(preferred)) preferred=options.getFirst();
            seen=station.inventoryRevision;
            revision=MachineRecipes.revision();
            edited=false;
        }
        return options.isEmpty() ? null : Crafting.find(preferred);
    }

    ItemStack preview(CraftingRecipe recipe) {
        if (refit!=null) return refit.output();
        if (recipe instanceof ToolRepair repair) {
            var pair=repair.pair(items());
            return pair==null ? ItemStack.EMPTY : pair.result();
        }
        return recipe==null ? ItemStack.EMPTY : Crafting.output(recipe);
    }
    String next() {
        if (current()==null) return "No matching recipe";
        incomplete="";
        preferred=options.get((options.indexOf(preferred)+1)%options.size());
        return "Recipe "+(options.indexOf(preferred)+1)+" of "+options.size();
    }
    String heading() { return selected<0 ? "CRAFTING GRID" : "CRAFTING GRID    /    SLOT "+(selected+1); }
    String alternate() { return options.size()<2 ? "" : "Next recipe ("+options.size()+")"; }

    private String refit(ItemContainer pockets,CraftTarget target) {
        var before=items();
        if (!refit.equals(GridRefit.match(before))) return "Check the grid again";
        return settle(before,refit.after(before),List.of(refit.output()),pockets,target);
    }

    /** The amount is a limit, never a reservation. Each batch still commits separately. */
    final class Run {
        private final CraftingRecipe recipe;
        private final long recipes=MachineRecipes.revision();
        private final int limit;
        private int completed;
        private List<ItemStack> expected=items();
        private long version=station.inventoryRevision;
        private boolean done;

        Run(int stacks) {
            recipe=allowed() && !stale() ? current() : null;
            var result=preview(recipe);
            limit=ItemStack.isEmpty(result) ? 0 : recipe instanceof ToolRepair || refit!=null ? 1
                : Math.clamp((long)result.getItem().getMaxStack()*stacks/result.getQuantity(),1,Integer.MAX_VALUE);
        }

        boolean done() { return done; }
        String stop() {
            done=true;
            return completed==0 ? "Stopped" : summary(completed);
        }
        String advance(ItemContainer pockets) {
            if (done || !allowed() || recipes!=MachineRecipes.revision() || version!=station.inventoryRevision
                || !expected.equals(items()) || stale() || recipe!=null && !recipe.getId().equals(preferred)) {
                done=true;
                return completed==0 ? "Check the grid again" : stop();
            }
            if (recipe==null || limit<=1) {
                done=true;
                return craft(pockets,1);
            }
            // Yield between groups so an inventory-sized order does not stall the world.
            int count=Math.min(limit-completed,16);
            var result=make(pockets,recipe,count,System.nanoTime()+2_000_000L,CraftTarget.pack(pockets));
            completed+=result.count();
            if (completed>=limit || !result.more()) {
                done=true;
                return completed==0 ? result.message() : summary(completed);
            }
            expected=items();
            version=station.inventoryRevision;
            current();
            return "Crafting   /   "+completed+" batches";
        }
    }

    private static String summary(int count) { return "Crafted "+count+(count==1 ? " batch" : " batches"); }
    private record Made(int count,boolean more,String message) {
        Made(String message) { this(0,false,message); }
    }

    String craft(ItemContainer pockets,int batches) {
        return craft(pockets,batches,CraftTarget.pack(pockets));
    }

    String craft(ItemContainer pockets,int batches,CraftTarget target) {
        if (!allowed() || stale()) return "Check the grid again";
        var recipe=current();
        if (refit!=null) return refit(pockets,target);
        if (recipe==null) return "No matching recipe";
        return make(pockets,recipe,Math.clamp(batches,1,64),0,target).message();
    }

    // The same transaction covers ordinary outputs, repairs and refits.
    // A failed insertion restores the tray. Once any item leaves, finish
    // paying out the remainder once, even if a second destination vanishes.
    private String settle(List<ItemStack> before,List<ItemStack> after,List<ItemStack> output,
                          ItemContainer pockets,CraftTarget target) {
        if (output.isEmpty() || !allowed() || !before.equals(items())) return "Grid changed";
        var outgoing=stage(after);
        if (target.system()) {
            var storage=station.grid.storage;
            if (!storage.canInsertAll(output)) return target.full();
            var rest=new ArrayList<ItemStack>();
            boolean ok=SlotEdit.commitWith(()->{
                boolean sent=false;
                for (var item:output) {
                    int n=storage.insert(item,false);
                    if (!sent && n==0) return false;
                    sent=true;
                    if (n<item.getQuantity()) rest.add(item.withQuantity(item.getQuantity()-n));
                }
                return sent;
            },outgoing);
            if (!ok) return "Grid or storage changed";
            updated(after);
            if (!rest.isEmpty()) {
                for (var item:rest) deliver(ContainerPort.of(pockets),item);
                return "Crafted / Check pack and drops";
            }
        } else {
            var bag=target.stage(output);
            if (bag==null) return target.full();
            if (!SlotEdit.commit(outgoing,bag)) return "Stock or inventory changed";
            updated(after);
        }
        return "Crafted 1 batch";
    }

    private Made make(ItemContainer pockets,CraftingRecipe recipe,int batches,long deadline,CraftTarget target) {
        var output=recipe instanceof ToolRepair ? List.of(preview(recipe)) : MachineRecipes.possible(recipe);
        int completed=0;
        for (int i=0;i<batches;i++) {
            if (i>0 && deadline!=0 && System.nanoTime()-deadline>=0) return new Made(completed,true,summary(completed));
            var before=items();
            int[] take;
            if (recipe instanceof ToolRepair repair) {
                var pair=repair.pair(before);
                if (pair==null || !pair.result().equals(output.getFirst())) break;
                take=pair.usage(before.size());
            } else take=MachineRecipes.take(MachineRecipes.ingredients(recipe),before);
            if (take==null || !allowed()) break;
            // A hand craft uses ingredients already in the tray. Only the
            // subsequent network refill needs transfer power.
            var after=new ArrayList<>(before);
            for (int j=0;j<9;j++) if (take[j]>0) {
                var stack=before.get(j);
                int left=stack.getQuantity()-take[j];
                after.set(j,left==0 ? ItemStack.EMPTY : stack.withQuantity(left));
            }
            var status=settle(before,after,output,pockets,target);
            if (!status.equals("Crafted 1 batch")) {
                if (completed==0 || status.startsWith("Crafted /")) return new Made(status);
                break;
            }
            completed++;
            if (recipe instanceof ToolRepair) break;
            fill(recipe.getId(),pockets,false,before);
        }
        return new Made(completed,completed==batches,completed==0 ? target.full() : summary(completed));
    }
}
