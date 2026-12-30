package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.WildsLoot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Fixed, unselected positions and scout IDs. Each sample uses its own world and the native stash and NPC systems. */
final class TrailFinds {
    private static final int X=2048, Y=150, Z=2048, CHESTS=128, SCOUTS=256, BATCH=8;
    private static final String BED="Stowage_Bedroll";
    private final String name;
    private final long seed;
    private final boolean resume;
    private final CompletableFuture<String> result = new CompletableFuture<>();
    private final ArrayList<Ref<EntityStore>> batch = new ArrayList<>();
    private final HashMap<UUID,ItemStack> equipped = new HashMap<>();
    private final HashSet<UUID> unique = new HashSet<>();
    private final ArrayList<UUID> scouts = new ArrayList<>();
    private int checks, tick, received, stashes, issued;
    private World world;

    TrailFinds(int number, boolean resume) {
        name="Stowage_Valley_"+number;
        seed=20261230L+number;
        this.resume=resume;
        var random=new Random(seed);
        for (int i=0;i<SCOUTS;i++) scouts.add(new UUID(random.nextLong(),random.nextLong()));
    }

    void start() {
        var universe=Universe.get();
        var instance=resume ? CompletableFuture.completedFuture(universe.getWorld(name)) : universe.addWorld(name,"Void",null);
        instance.thenCompose(w -> {
            if (w==null) throw new AssertionError("Missing survey world "+name);
            return PeerWorld.prepare(w,X+1,Y,Z+1,()->{
                world=w;
                if (!resume) {
                    var config=w.getWorldConfig();
                    config.setSeed(seed);
                    config.markChanged();
                }
                WorldTicks.register(current -> {
                    if (current!=w || result.isDone()) return;
                    try { next(); }
                    catch (Throwable error) { result.completeExceptionally(error); }
                });
                return true;
            });
        }).whenComplete((ok,bad) -> {
            if (bad!=null) result.completeExceptionally(bad);
            else if (!ok) result.completeExceptionally(new AssertionError("Valley section unavailable"));
        });
    }

    private void expect(boolean value,String message) {
        if (!value) throw new AssertionError(name+" / "+tick+" / "+message);
        checks++;
    }
    private static Vector3i chest(int i) { return new Vector3i(X+2*(i%16),Y,Z+2*(i/16)); }
    private static boolean kit(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && Pack.FIELD.equals(stack.getItemId());
    }
    private void boxes() {
        for (int i=0;i<CHESTS;i++) {
            var pos=chest(i);
            var block=BlockModule.getComponent(ItemContainerBlock.getComponentType(),world,pos.x,pos.y,pos.z);
            expect(block!=null,"Missing native loot chest "+i);
            var loot=Containers.stacks(block.getItemContainer());
            var finds=loot.stream().filter(TrailFinds::kit).toList();
            boolean hit=WildsLoot.stash(seed,pos.x,pos.y,pos.z,WildsFinds.TABLE);
            expect(loot.size()>finds.size() && finds.size()==(hit?1:0),"Native loot / "+i+" / "+loot.size()+" / "+finds.size());
            if (hit) {
                inspect(finds.getFirst(),false);
                stashes++;
            }
        }
        expect(stashes>0 && stashes<CHESTS,"Fresh stash materialisation");
    }
    private void inspect(ItemStack stack, boolean scout) {
        var bag=Pack.read(stack);
        expect(bag!=null && Pack.FIELD.equals(stack.getItemId()) && bag.fitted(BED)==scout
            && bag.total(new ItemStack("Ingredient_Fibre"))==3 && unique.add(bag.id()),"Unique trail kit");
    }
    private void spawn(int first) {
        for (int n=0;n<BATCH;n++) {
            var id=scouts.get(first+n);
            var ref=WildsFinds.spawn(world,id,new Vector3d(X+4.5+3*n,Y+.05,Z+22.5));
            expect(ref!=null && ref.isValid() && ref.getStore().getComponent(ref,UUIDComponent.getComponentType()).getUuid().equals(id),
                "Native scout "+id);
            batch.add(ref);
        }
    }
    private void inspectScouts() {
        for (var ref:batch) {
            var store=ref.getStore();
            var id=store.getComponent(ref,UUIDComponent.getComponentType()).getUuid();
            var armour=store.getComponent(ref,InventoryComponent.Armor.getComponentType()).getInventory();
            var worn=armour.getItemStack((short)ItemArmorSlot.Chest.getValue());
            boolean hit=WildsLoot.scout(id,WildsFinds.ROLE);
            expect(kit(worn)==hit,"Observed equipment "+id+" / "+worn);
            if (hit) {
                inspect(worn,true);
                equipped.put(Pack.read(worn).id(),worn);
                issued++;
                expect(Creatures.hurt(world,ref,"Physical",10000),"Lethal hit");
                expect(!kit(armour.getItemStack((short)ItemArmorSlot.Chest.getValue())),"Armour relinquished");
            } else store.removeEntity(ref,RemoveReason.REMOVE);
        }
        batch.clear();
    }
    private ItemContainerBlock archive() {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(),world,X+2,Y,Z+29);
    }
    private void collect() {
        var port=ItemLookup.find(world,X+2,Y,Z+29,null);
        for (var ref:DroppedItems.within(world,new Vector3d(X,Y-2,Z+16),new Vector3d(X+32,Y+6,Z+31))) {
            var item=ref.getStore().getComponent(ref,ItemComponent.getComponentType());
            if (item==null || !kit(item.getItemStack())) continue;
            var shell=item.getItemStack();
            var bag=Pack.read(shell);
            expect(bag!=null && shell.equals(equipped.remove(bag.id())),"One exact equipped drop");
            expect(DroppedItems.collect(world,ref,port)==1 && !ref.isValid(),"Keep the original for restart");
            received++;
        }
        expect(equipped.isEmpty() && issued==received,"Missing kit / "+issued+" / "+received);
    }
    private void finish() {
        expect(world.getWorldConfig().getSeed()==seed,"World seed");
        boxes();
        long selected=scouts.stream().filter(id->WildsLoot.scout(id,WildsFinds.ROLE)).count();
        var cargo=Containers.stacks(archive().getItemContainer());
        expect(cargo.size()==selected && (resume || received==selected),"Archived all winning scout drops");
        if (resume) for(var shell:cargo) inspect(shell,true);
        result.complete(name+" / seed "+seed+" / "+stashes+" of "+CHESTS+" stashes / "+selected+" of "
            +SCOUTS+" scouts / "+checks+" checks");
    }
    private void next() {
        tick++;
        if (resume) {
            if (tick==12) finish();
            return;
        }
        if (tick<=16) {
            for(int i=0;i<8;i++) WildsFinds.generate(world,chest((tick-1)*8+i));
            return;
        }
        if (tick==17) {
            for(int i=1;i<=28;i++) for(int j=19;j<=26;j++) Blocks.place(world,X+i,Y-1,Z+j,"Rock_Stone",Direction.UP);
            Blocks.place(world,X+2,Y-1,Z+29,"Rock_Stone",Direction.UP);
            expect(Blocks.place(world,X+2,Y,Z+29,"Furniture_Crude_Chest_Small",Direction.UP),"Secure archive");
        }
        int offset=tick-20;
        if (offset>=0 && offset<5*(SCOUTS/BATCH)) {
            if (offset%5==0) spawn(offset/5*BATCH);
            if (offset%5==3) inspectScouts();
        }
        if (tick==230) collect();
        if (tick==236) finish();
    }

    void report(TrailTests trial) {
        trial.test(result.isDone(),"Survey complete "+name+" / "+tick);
        System.getLogger("Stowage").log(System.Logger.Level.INFO,"Trail survey "+result.join());
        trial.test(stashes>0 && scouts.stream().anyMatch(id->WildsLoot.scout(id,WildsFinds.ROLE)),"Both finds observed "+name);
    }
}
