package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.packets.world.PlaySoundEvent2D;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.StorePage;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/** Drive the real menu and examine only registered reel sound events on each listener's connection. */
final class StowageReelTests {
    private static final int X = 2068, Y = 215, Z = 2073;
    private static final String PLAYER = "Stowage_Advanced_Reel_Player";
    private static final String RAIN = "Stowage_Field_Reel_Rain", FIRE = "Stowage_Field_Reel_Hearth";
    private final World world;
    private final PretendPlayer user, neighbour;
    private final BiConsumer<Boolean,String> check;
    private final Map<Integer,String> events = new HashMap<>();
    private final AtomicInteger heard = new AtomicInteger(), leaked = new AtomicInteger(), fire = new AtomicInteger();
    private ItemContainer belt;
    private int quiet;

    StowageReelTests(World world, PretendPlayer user, PretendPlayer neighbour, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.user = user;
        this.neighbour = neighbour;
        this.check = check;
    }

    private void test(boolean ok, String detail) { check.accept(ok,detail + " / " + user.text("Notice")); }
    private ItemPort port() { return ItemLookup.find(world,X,Y,Z,Direction.EAST); }

    private boolean exact(int rain, int hearth) {
        long[] totals = {0,0,0};
        for (var source : port().stockSources()) source.visitStock((s,n) ->
            totals[RAIN.equals(s.getItemId()) ? 0 : FIRE.equals(s.getItemId()) ? 1 : 2] += n);
        return totals[0]==rain && totals[1]==hearth && totals[2]==0;
    }

    void play(int step) {
        switch (step) {
            case 0 -> {
                for (String name : new String[] {"Rain","Hearth","Shore"}) for (int i = 0; i < 8; i++) {
                    int index = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Stowage_Reel_" + name + "_" + i,-1);
                    test(index > 0 && events.put(index,name)==null,"Registered " + name + " reel event " + i);
                }
                user.observePackets(packet -> {
                    if (packet instanceof PlaySoundEvent2D sound && events.containsKey(sound.soundEventIndex)) {
                        heard.incrementAndGet();
                        if ("Hearth".equals(events.get(sound.soundEventIndex))) fire.incrementAndGet();
                    }
                });
                neighbour.observePackets(packet -> {
                    if (packet instanceof PlaySoundEvent2D sound && events.containsKey(sound.soundEventIndex)) leaked.incrementAndGet();
                });
                var ref = user.ref().getReference();
                var store = ref.getStore();
                var hot = store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
                hot.setActiveSlot((byte)0,ref,store);
                belt = hot.getInventory();
                belt.clear();
                store.getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory().clear();
                belt.setItemStackForSlot((short)1,new ItemStack(PLAYER),false);
                test(Blocks.place(world,X,Y-1,Z,"Rock_Stone",Direction.UP)
                    && Blocks.place(world,X,Y-1,Z+2,"Rock_Stone",Direction.UP)
                    && Blocks.place(world,X,Y,Z,"Stowage_Iron_Barrel",Direction.UP), "Place the listening barrel");
                user.stand(X+.5,Y,Z+2.5);
            }
            case 6 -> {
                test(port().insert(new ItemStack(RAIN),false)==1 && port().insert(new ItemStack(FIRE),false)==1,
                    "Store both original reels");
                user.open(StorePage.open(user.ref(), BlockModule.getBlockEntity(world,X,Y,Z)));
            }
            case 10 -> user.click("Rig");
            case 14 -> user.click("Belt",1,false);
            case 18 -> {
                test(ItemStack.isEmpty(belt.getItemStack((short)1)) && user.text("ReelPlayText").equals("Play"),
                    "Fittings opens the advanced reel controls");
                user.click("Cargo",0,false);
            }
            case 22 -> {
                test(exact(0,1),"Rain leaves automation when loaded");
                user.click("Cargo",1,false);
            }
            case 26 -> {
                test(exact(0,0),"Both reels are reserved for this player fitting");
                user.click("RigSockets",0,true);
            }
            case 30 -> {
                test(ItemStack.isEmpty(belt.getItemStack((short)1)) && user.text("ReelPlaying").equals("Rain on Canvas"),
                    "Loaded player cannot be removed");
                user.click("ReelPlay");
            }
            case 38 -> {
                test(heard.get()>0 && fire.get()==0 && user.text("ReelPlayText").equals("Pause"), "Send the first rain sound to its listener");
                user.click("ReelPlay");
            }
            case 43 -> {
                quiet = heard.get();
                test(user.text("ReelPlayText").equals("Resume"), "Pause changes next action to Resume");
            }
            case 72 -> {
                test(quiet==heard.get(),"No new events while paused");
                user.click("ReelPlay");
            }
            case 78 -> {
                test(heard.get()>quiet,"Playback resumes without reloading media");
                user.click("ReelNext");
            }
            case 86 -> {
                test(fire.get()>0 && user.text("ReelPlaying").equals("Hearth Embers"),"Skip sends the next reel");
                user.click("ReelReplay");
            }
            case 90 -> user.click("ReelShuffle");
            case 94 -> user.click("ReelRepeat");
            case 99 -> {
                test(user.text("ReelShuffleText").equals("Shuffle on") && user.text("ReelRepeatText").equals("Repeat all"),
                    "Change playback order during a session");
                user.click("ReelStop");
            }
            case 105 -> quiet = heard.get();
            case 132 -> {
                test(quiet==heard.get() && user.text("ReelPlayText").equals("Play"),"Stop cancels every remaining sound");
                user.click("ReelSlots",1,true);
            }
            case 137 -> {
                test(exact(0,1),"Eject returns a single Hearth to cargo");
                user.click("ReelSlots",1,true);
            }
            case 142 -> {
                test(exact(0,1),"Repeated eject cannot copy a reel");
                user.click("ReelPlay");
            }
            case 148 -> {
                test(heard.get()>quiet,"The remaining reel still plays");
                user.dismiss();
            }
            case 153 -> user.stand(X-14.5,Y,Z+2.5);
            case 180 -> quiet = heard.get();
            case 211 -> {
                test(heard.get()==quiet && leaked.get()==0,"Walking away stops playback and no neighbour hears this private session");
                user.observePackets(null);
                neighbour.observePackets(null);
                user.stand(X+.5,Y,Z+2.5);
            }
        }
    }

    void verify() {
        check.accept(exact(0,1), "Reload exposes exactly the ejected reel, never the mounted copy");
    }
}
