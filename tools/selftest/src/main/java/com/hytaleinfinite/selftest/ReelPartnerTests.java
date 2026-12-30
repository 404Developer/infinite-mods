package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.packets.world.PlaySoundEvent2D;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.ReelMedia;
import com.hytaleinfinite.stowage.StorePage;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

import static com.hytaleinfinite.api.world.Direction.UP;

/** A bridge lends an add-on item two of the project's original, non-musical sound effects. */
final class ReelPartnerTests {
    private static final int X=2054, Y=222, Z=2072;
    private static final String ID="Trial_Stopper", RAIN="SFX_Stowage_Reel_Rain_0", FIRE="SFX_Stowage_Reel_Hearth_0";
    private final ItemStack reel = new ItemStack(ID).withMetadata("Mark",Codec.INTEGER,49);
    private final ItemStack spare = new ItemStack("Stowage_Field_Reel_Shore");
    private final AtomicInteger drops = new AtomicInteger(), crackles = new AtomicInteger(), leaks = new AtomicInteger();
    private final World world;
    private final PretendPlayer listener, neighbour;
    private final BiConsumer<Boolean,String> check;
    private ReelMedia.Registration current;
    private int quiet;

    ReelPartnerTests(World world,PretendPlayer listener,PretendPlayer neighbour,BiConsumer<Boolean,String> check) {
        this.world=world;
        this.listener=listener;
        this.neighbour=neighbour;
        this.check=check;
    }
    private ItemPort port() { return ItemLookup.find(world,X,Y,Z,UP); }
    private void test(boolean ok,String detail) { check.accept(ok,"U08 / " + detail); }

    private void begin() {
        int water=SoundEvent.getAssetMap().getIndexOrDefault(RAIN,-1);
        int hearth=SoundEvent.getAssetMap().getIndexOrDefault(FIRE,-1);
        test(water>0 && hearth>0 && water!=hearth,"Two original sound effects available");
        current=ReelMedia.register(ID,new ReelMedia.Recording("Harbour showers",Collections.nCopies(32,RAIN),180));
        listener.observePackets(p -> {
            if (p instanceof PlaySoundEvent2D sound) {
                if (sound.soundEventIndex==water) drops.incrementAndGet();
                if (sound.soundEventIndex==hearth) crackles.incrementAndGet();
            }
        });
        neighbour.observePackets(p -> {
            if (p instanceof PlaySoundEvent2D sound && (sound.soundEventIndex==water || sound.soundEventIndex==hearth))
                leaks.incrementAndGet();
        });
        var ref=listener.ref().getReference();
        var store=ref.getStore();
        var hot=store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,store);
        var all=InventoryComponent.getCombined(store,ref,InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        all.clear();
        hot.getInventory().setItemStackForSlot((short)1,new ItemStack("Stowage_Reel_Player"),false);
        listener.stand(X+.5,Y,Z+2.5);
        test(Blocks.place(world,X,Y-1,Z,"Rock_Stone",UP) && Blocks.place(world,X,Y,Z,Cabinet.CHEST,UP),
            "One-slot player workshop");
    }

    void play(int t) {
        switch (t) {
            case 0 -> begin();
            case 6 -> {
                test(port().insert(reel,false)==1 && port().insert(spare,false)==1,"Loaded the add-on item and spare");
                listener.open(StorePage.open(listener.ref(),BlockModule.getBlockEntity(world,X,Y,Z)));
            }
            case 11 -> listener.click("Rig");
            case 16 -> listener.click("Belt",1,false);
            case 21 -> listener.click("Cargo",0,false);
            case 26 -> listener.click("Cargo",1,false);
            case 31 -> {
                test(listener.text("ReelTrack").equals("Reel 1 / 1") && listener.text("ReelPlaying").equals("Harbour showers")
                    && port().extract(1,reel::equals,true)==null && spare.equals(port().extract(1,spare::equals,true)),
                    "Only one paid item fits in a Basic Player / " + listener.text("Notice"));
                listener.click("ReelPlay");
            }
            case 43 -> {
                test(drops.get()>0 && crackles.get()==0,"Play the original registration");
                var old=current;
                old.close();
                current=ReelMedia.register(ID,new ReelMedia.Recording("Ember test",Collections.nCopies(32,FIRE),160));
                old.close();
            }
            case 48,83 -> quiet=drops.get()+crackles.get();
            case 63 -> {
                test(drops.get()==quiet && crackles.get()==0,"Replacement never starts in the existing session");
                listener.click("ReelPlay");
            }
            case 77 -> {
                test(crackles.get()>0 && listener.text("ReelPlaying").equals("Ember test"),
                    "Deliberate playback uses the new registration");
                current.close();
            }
            case 106 -> {
                test(drops.get()+crackles.get()==quiet && leaks.get()==0,"Unload stops all sound and never leaks to second listener");
                listener.click("ReelSlots",0,true);
            }
            case 112 -> listener.click("ReelSlots",0,true);
            case 118 -> {
                verify();
                listener.observePackets(null);
                neighbour.observePackets(null);
                listener.dismiss();
            }
        }
    }

    void verify() {
        var contents=Cabinet.at(world,com.hytaleinfinite.api.world.BlockPos.pack(X,Y,Z)).contents();
        test(ReelMedia.lookup(reel)==null && contents.size()==2 && contents.contains(reel) && contents.contains(spare),
            "Provider-free recovery returns exactly the stamped item and the spare");
    }
}
