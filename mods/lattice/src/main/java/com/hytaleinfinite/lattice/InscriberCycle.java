package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.UpdateType;
import com.hypixel.hytale.protocol.packets.assets.UpdateBlockTypes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketWatcher;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.HashMap;

/** One work pulse per configured interval. Stroke 1 starts motion. Stroke
 * 9 means the die has made contact and the output is already in the tray.
 * Both halves survive a chunk unload, without a second payment or print. */
final class InscriberCycle {
    private static final int WORK=200, CONTACT=8, END=16;
    private InscriberCycle() {}

    /** Frame 24 is contact on the 48-frame track. Stretch the client track
     * along with the 16 server phases without changing cached block assets. */
    static Runnable syncMotion() {
        int period=LatticeSettings.pressPolling().period(true);
        if (period==1) return ()->{};
        var listener=PacketAdapters.registerOutbound((PacketWatcher)(handler,packet)->{
            if (!(packet instanceof UpdateBlockTypes update) || update.type==UpdateType.Remove || update.blockTypes==null) return;
            var types=BlockType.getAssetMap();
            var base=types.getAsset("Lattice_Inscriber");
            var active=base==null ? null : base.getBlockForState("Pressing");
            if (active==null) return;
            int id=types.getIndex(active.getId());
            var original=update.blockTypes.get(id);
            if (original==null || original.modelAnimation==null) return;
            float speed=active.toPacket().modelAnimationSpeed/period;
            if (original.modelAnimationSpeed==speed) return;
            var adjusted=new com.hypixel.hytale.protocol.BlockType(original);
            adjusted.modelAnimationSpeed=speed;
            var view=new HashMap<>(update.blockTypes);
            view.put(id,adjusted);
            update.blockTypes=view;
        });
        return ()->PacketAdapters.deregisterOutbound(listener);
    }

    record Task(String key,int[] counts,ItemStack result) {}

    /** Recipe lookup depends on the three immutable input stacks. A change
     * in power or in the output tray alone never invalidates the recipe. */
    record Selection(long revision,ItemStack top,ItemStack middle,ItemStack bottom,Task task) {}

    private static Task find(Device d) {
        var bays=d.bays();
        var a=bays.getItemStack((short)0);
        var b=bays.getItemStack((short)1);
        var c=bays.getItemStack((short)2);
        var cached=d.selection;
        long revision=MachineRecipes.revision();
        if (cached!=null && cached.revision==revision && cached.top==a && cached.middle==b && cached.bottom==c) return cached.task;
        Task task=recipe(d);
        d.selection=new Selection(revision,a,b,c,task);
        return task;
    }

    private static Task recipe(Device d) {
        var stock=Containers.stacks(d.bays());
        if (stock.isEmpty()) return null;
        if (stock.stream().anyMatch(s->Engraving.PLATE.equals(s.getItemId()))) return Engraving.operation(d);
        for (var recipe:MachineRecipes.of("Lattice_Inscriber")) {
            int[] used=Machines.inputs(recipe,stock);
            if (used==null) continue;
            var products=MachineRecipes.possible(recipe);
            if (products.size()!=1) continue;
            int[] counts=new int[3];
            int j=0;
            for (short i=0;i<3;i++) {
                var stack=d.bays().getItemStack(i);
                if (ItemStack.isEmpty(stack)) continue;
                int count=used[j++];
                if (!Processing.press(stack.getItemId())) counts[i]=count;
            }
            return new Task(recipe.getId(),counts,products.getFirst());
        }
        return null;
    }

    static void validate(Device d) {
        if (d.stroke>CONTACT) return;
        var task=find(d);
        if (task==null || !task.key.equals(d.job)) {
            d.progress=0;
            d.job="";
            d.pressNeedsPower=false;
            if (d.stroke!=0 && d.grid!=null) display(d,false);
            d.stroke=0;
        }
    }

    record Progress(String state,int percent,String hint,boolean stopped) {}

    /** Reserve the last fifth for actual die motion. Reaching 200 work alone
     * does not mean the item has printed or the input trays are unlocked. */
    static Progress progress(Device d) {
        var task=d.stroke>CONTACT ? null : find(d);
        boolean output=!d.result().isEmpty();
        int pct=d.stroke==0 ? 80*Math.clamp(d.progress,0,WORK)/WORK : 80+20*(d.stroke-1)/END;
        if (d.stroke==0 && output && (task==null || d.progress==0 && room(d,task)))
            return new Progress("Ready",100,"Take the result",false);
        if (!d.online() || d.pressNeedsPower && task!=null)
            return new Progress("Paused",pct,!d.online() && d.grid!=null ? d.grid.status(d) : "Supply power",true);
        if (task!=null && output && !room(d,task) && (d.stroke==0 || d.stroke==CONTACT))
            return new Progress("Output full",pct,"Clear the result slot to continue",true);
        if (d.stroke>CONTACT) return new Progress("Retracting",pct,"The die is lifting",false);
        if (d.stroke>0) return new Progress("Pressing",pct,"The die is moving down",false);
        if (task==null) return new Progress("Idle",0,d.bays().isEmpty()
            ? "Drag a press or print to either end" : "Check the recipe and add the missing inputs",false);
        return new Progress("Working",pct,"Preparing the press",false);
    }

    static String detail(Device d) {
        return Math.min(WORK,d.progress)+" / "+WORK+"   ·   "+Power.operatingCost(10L*speed(d))
            +(LatticeSettings.pressPolling().period(true)==1 ? " E per tick" : " E per pulse");
    }

    private static void sound(Device d,String event) {
        int id=SoundEvent.getAssetMap().getIndexOrDefault("SFX_Lattice_Inscriber_"+event,-1);
        if (id<0) return;
        SoundUtil.playSoundEvent3d(id,SoundCategory.SFX,BlockPos.x(d.pos)+.5,BlockPos.y(d.pos)+.5,
            BlockPos.z(d.pos)+.5,1f,1f,d.grid.world.getEntityStore().getStore());
    }

    private static int speed(Device d) {
        return switch (d.upgrades("Speed")) {
            case 1 -> 3;
            case 2 -> 5;
            case 3 -> 10;
            case 4 -> 50;
            default -> 2;
        };
    }

    static void tick(Device d,int ticks) {
        if (d.grid==null || !d.online()) {
            d.transferDelay=d.transferPeriod=0;
            return;
        }
        var polling=LatticeSettings.pressPolling();
        int active=polling.period(true);
        if (d.stroke==0 && d.bays().isEmpty() && (!d.eject || d.result().isEmpty())) {
            d.transferDelay=d.transferPeriod=0;
            return;
        }
        if (d.transferDelay<=0) d.transferDelay=active;
        d.transferDelay-=ticks;
        while (d.transferDelay<=0 && d.online()) {
            d.transferDelay+=active;
            if (d.stroke==0) {
                if (d.eject) PressPort.eject(d);
                var task=d.bays().isEmpty() ? null : find(d);
                if (task==null || !room(d,task)) {
                    if (d.eject && !d.result().isEmpty()) {
                        // A blocked output backs off, but new work should
                        // never wait for a retry of an old export.
                        d.transferPeriod=polling.adjust(Math.max(active,d.transferPeriod),false);
                        d.transferDelay=d.transferPeriod;
                    } else d.transferDelay=d.transferPeriod=0;
                    return;
                }
                d.transferPeriod=0;
                int advance=speed(d);
                d.pressNeedsPower=!d.operate(Power.operatingCost(10L*advance));
                if (d.pressNeedsPower) return;
                if (!task.key.equals(d.job)) {
                    d.job=task.key;
                    d.progress=0;
                }
                d.progress+=advance;
                if (d.progress>WORK) {
                    d.progress=WORK;
                    d.stroke=1;
                    display(d,true);
                    sound(d,"Press");
                } else if (d.grid.world.getTick()>=d.nextMotorSound) {
                    // Only repeat the motor on paid pulses. Never leave a looping
                    // sound behind when a player unloads or removes the machine.
                    d.nextMotorSound=d.grid.world.getTick()+Math.max(1,Math.round(.70*d.grid.world.getTps()));
                    sound(d,"Run");
                }
            } else if (d.stroke==CONTACT) {
                var task=find(d);
                if (task==null || !task.key.equals(d.job)) {
                    d.job="";
                    d.progress=d.stroke=0;
                    display(d,false);
                } else {
                    if (!room(d,task)) return;
                    d.stroke++;
                    d.progress=0;
                    d.job="";
                    for (short slot=0;slot<3;slot++) if (task.counts[slot]>0)
                        d.bays().removeItemStackFromSlot(slot,task.counts[slot]);
                    ContainerPort.of(d.result()).insert(task.result,false);
                    d.changed();
                    sound(d,"Strike");
                    if (d.eject) PressPort.eject(d);
                }
            } else if (d.stroke==END) {
                d.stroke=0;
                display(d,false);
                if (d.eject) PressPort.eject(d);
            } else d.stroke++;
            d.persist();
        }
    }

    private static boolean room(Device d,Task task) {
        var result=task.result;
        return ContainerPort.of(d.result()).insert(result,true)==result.getQuantity();
    }

    private static void display(Device d,boolean pressing) {
        Blocks.setState(d.grid.world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),
            pressing ? "Pressing" : Blocks.DEFAULT_STATE);
    }
}
