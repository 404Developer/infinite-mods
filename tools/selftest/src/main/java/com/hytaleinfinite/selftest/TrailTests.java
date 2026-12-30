package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.DespawnComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Real damage dispatch, native expiry, placement and packing. A separate deck from the store trials. */
final class TrailTests {
    static final int X=2052, Y=150, Z=2052;
    static final String GUARD="Stowage_Protection", COPPER="Ingredient_Bar_Copper", IRON="Ingredient_Bar_Iron";
    final World world;
    final PretendPlayer player;
    final boolean family;
    final BiConsumer<Boolean,String> check;
    final CompletableFuture<Boolean> deck;
    private int step;
    ItemContainer bar, pockets, armour;
    private Ref<EntityStore> safe, plain, retired;
    private ItemStack original, wearing;
    private ItemPort protectedPort;
    private UUID removed;
    private final TrailFinds[] surveys;
    private final TrailService service;
    private final TrailGear gear;
    private final TrailJourney journey;
    private final TrailTrip trip;
    private final TrailCanvas canvas;

    TrailTests(World world, PretendPlayer player, boolean family, BiConsumer<Boolean,String> check) {
        this.world=world;
        this.player=player;
        this.family=family;
        this.check=check;
        this.deck=PeerWorld.prepare(world,X,Y,Z,()->true);
        this.service=new TrailService(this);
        this.gear=new TrailGear(this);
        this.journey=new TrailJourney(this);
        this.trip=new TrailTrip(this);
        this.canvas=new TrailCanvas(this);
        boolean resume=System.getProperty("infinite.test","").endsWith("Resume");
        surveys=new TrailFinds[]{new TrailFinds(0,resume),new TrailFinds(1,resume)};
        if (resume) for (var survey:surveys) survey.start();
    }

    void test(boolean ok, String text) { check.accept(ok,"Trail "+step+" / "+text); }
    Ref<EntityStore> actor() { return player.ref().getReference(); }
    void select(int slot) {
        var ref=actor();
        ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType()).setActiveSlot((byte)slot,ref,ref.getStore());
    }
    void clear() {
        var ref=actor();
        var store=ref.getStore();
        Player.setGameMode(ref, GameMode.Adventure, store);
        bar=store.getComponent(ref,InventoryComponent.Hotbar.getComponentType()).getInventory();
        pockets=store.getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        armour=store.getComponent(ref,InventoryComponent.Armor.getComponentType()).getInventory();
        bar.clear();
        pockets.clear();
        armour.clear();
        select(0);
    }
    void put(int i, ItemStack stack) { bar.setItemStackForSlot((short)i,stack,false); }
    ItemStack get(int i) { return bar.getItemStack((short)i); }
    void stand(int dx, int dz) { player.stand(X+dx+.5,Y,Z+dz+.5); }
    ItemPort port(int dx, int dz) { return ItemLookup.find(world,X+dx,Y,Z+dz,null); }
    void base(int x, int z, int width, int depth) {
        for (int i=x; i<x+width; i++) for (int j=z; j<z+depth; j++)
            test(Blocks.place(world,X+i,Y-1,Z+j,"Rock_Stone",Direction.UP),"Support "+i+","+j);
    }
    void place(int dx, int dz) {
        test(PretendPlayer.placeHeld(actor(),new Vector3i(X+dx,Y,Z+dz),RotationTuple.NONE),"Place "+dx+","+dz);
    }
    void open(int dx, int dz) {
        var page=StorePage.open(player.ref(),BlockModule.getBlockEntity(world,X+dx,Y,Z+dz));
        test(page!=null,"Access placed pack");
        player.open(page);
    }
    void open() {
        var page=StorePage.carried(world,player.ref());
        test(page!=null,"Access carried pack");
        player.open(page);
    }
    Ref<EntityStore> drop(int dx, int dz, ItemStack stack) {
        var ref=DroppedItems.spawn(world,new Vector3d(X+dx+.5,Y+.25,Z+dz+.5),new Vector3d(),stack);
        test(ref!=null && ref.isValid(),"Spawn loose "+stack.getItemId());
        return ref;
    }
    ItemStack loose(Ref<EntityStore> ref) { return ref.getStore().getComponent(ref,ItemComponent.getComponentType()).getItemStack(); }
    private ItemStack guarded(int n) {
        var shell=new ItemStack(Pack.IRON);
        var bag=Pack.read(shell);
        test(bag.fit(new ItemStack(GUARD)),"Install Protection");
        bag.items().setItemStackForSlot((short)0,new ItemStack(COPPER,n),false);
        return bag.write(shell);
    }
    private void fire(int dx, int dz) {
        int x=X+dx, z=Z+dz;
        var ref=Blocks.sectionRef(world,x,Y,z);
        var fluids=ref.getStore().getComponent(ref,FluidSection.getComponentType());
        int id=Fluid.getAssetMap().getIndex("Fire");
        test(id>0 && fluids.setFluid(x,Y,z,id,(byte)1) && fluids.getFluidId(x,Y,z)==id,"Real fire at "+dx+","+dz);
        Blocks.section(world,x,Y,z).setTicking(x,Y,z,true);
    }
    private void hurt(Ref<EntityStore> ref, String cause, boolean cancel) {
        var type=DamageCause.getAssetMap().getAsset(cause);
        test(type!=null,"Live damage cause "+cause);
        var hit=new Damage(Damage.NULL_SOURCE,type,10000);
        DamageSystems.executeDamage(ref,ref.getStore(),hit);
        test(hit.isCancelled()==cancel,cause+" cancellation "+hit.isCancelled());
    }
    private void expire(Ref<EntityStore> ref) {
        ref.getStore().putComponent(ref,DespawnComponent.getComponentType(),new DespawnComponent(Instant.EPOCH));
    }
    private void strike(int dx, boolean damage) {
        var point=new Vector3i(X+dx,Y,Z);
        var ref=actor();
        var part=Blocks.sectionRef(world,point.x,Y,Z);
        var tool=new ItemStack("Tool_Pickaxe_Iron");
        put(0,tool);
        if (damage) BlockHarvestUtils.performBlockDamage(ref,ref,new Vector3i(point),tool,tool.getItem().getTool(),null,
            false,100f,0,false,part,ref.getStore(),world.getChunkStore().getStore());
        else BlockHarvestUtils.performBlockBreak(ref,tool,new Vector3i(point),part,ref.getStore(),world.getChunkStore().getStore());
        put(0,ItemStack.EMPTY);
    }
    private void survived() {
        var port=port(1,0);
        test(port!=null && new ItemStack(COPPER,9).equals(port.extract(25,i->true,true)),"Guarded placement keeps nine");
        var drops=DroppedItems.within(world,new Vector3d(X-1,Y-1,Z-1),new Vector3d(X+9,Y+3,Z+2));
        int found=0;
        for (var ref:drops) {
            var stack=loose(ref);
            var bag=Pack.read(stack);
            if (bag==null || bag.total(new ItemStack(COPPER))!=7) continue;
            found++;
            test(bag.fitted(GUARD) && ref.getStore().getComponent(ref,Invulnerable.getComponentType())!=null
                && ref.getStore().getComponent(ref,DespawnComponent.getComponentType())==null
                && (original==null || original.equals(stack)),"One protected drop, intact and permanent");
            hurt(ref,"Fire",true);
        }
        test(found==1,"Only one protected drop / "+found);
    }
    void play(int tick) {
        step=tick;
        service.play(tick-70);
        gear.play(tick-400);
        journey.play(tick-400);
        trip.play(tick-710);
        canvas.play(tick-830);
        switch (step) {
            case 0 -> {
                for (var survey:surveys) survey.start();
                test(deck.getNow(false),"Trail deck available");
                clear();
                base(-1,-1,11,6);
                stand(1,3);
                original=guarded(7);
                safe=drop(6,0,original);
                plain=drop(8,0,new ItemStack(Pack.IRON));
                put(0,guarded(9));
                place(1,0);
            }
            case 6 -> {
                for (String cause:new String[]{"Physical","Fire"}) {
                    hurt(safe,cause,true);
                    hurt(plain,cause,false);
                }
                expire(plain);
                expire(safe);
                protectedPort=port(1,0);
                fire(6,0);
                fire(1,0);
                strike(1,true);
            }
            case 14 -> {
                test(!plain.isValid() && safe.isValid(),"Only unguarded shell despawned");
                strike(1,false);
                test(protectedPort.canExtract(),"Break refused without changing port");
                wearing=guarded(5);
                removed=Pack.read(wearing).id();
                put(0,wearing);
                open();
            }
            case 18 -> player.click("Sockets",0,true);
            case 23 -> {
                player.dismiss();
                var shell=get(0);
                var bag=Pack.read(shell);
                test(bag!=null && !bag.fitted(GUARD) && bag.id().equals(removed)
                    && bag.total(new ItemStack(COPPER))==5 && !wearing.equals(shell),"Remove the paid fitting, preserve all cargo");
                stand(4,3);
                place(4,0);
            }
            case 31 -> strike(4,false);
            case 44 -> {
                test(port(4,0)==null,"Ordinary pack breaks after removing Protection");
                for(var ref:DroppedItems.within(world,new Vector3d(X,Y-2,Z-3),new Vector3d(X+9,Y+3,Z+4))) {
                    var bag=Pack.read(loose(ref));
                    if(bag==null || !bag.id().equals(removed)) continue;
                    test(retired==null && bag.total(new ItemStack(COPPER))==5,"One unprotected placement drop");
                    retired=ref;
                }
                test(retired!=null,"Recover the original ID after a native break");
                hurt(retired,"Fire",false);
                expire(retired);
            }
            case 60 -> {
                test(!retired.isValid(),"Removing Protection restores native expiry");
                survived();
                clear();
            }
            case 495 -> { for (var survey:surveys) survey.report(this); }
        }
    }
    void verify() {
        step=-1;
        survived();
        service.verify();
        gear.verify();
        trip.verify();
        for (var survey:surveys) survey.report(this);
    }
}
