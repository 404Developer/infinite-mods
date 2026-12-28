package com.hytaleinfinite.glyph;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.*;
import org.joml.Vector3i;

public final class Handheld extends SimpleInstantInteraction {
    static final KeyedCodec<String> WAKE=new KeyedCodec<>("GlyphRunningFor",Codec.STRING);
    static boolean pocket(String key) {
        return key.equals("Glyph_Pocket_Terminal") || key.equals("Glyph_Gilded_Pocket_Terminal");
    }
    private static boolean supports(String key) {
        return pocket(key) || Prints.readable(key);
    }
    static final BuilderCodec<Handheld> CODEC=BuilderCodec.builder(Handheld.class,Handheld::new,
        SimpleInstantInteraction.CODEC).build();
    // A session belongs to the carried item. Several computers can run in one inventory.
    private static final WorldCache<List<Handle>> ACTIVE=new WorldCache<>();

    static final class Handle {
        final PlayerRef player;
        final World world;
        ItemContainer bar;
        short slot;
        final GlyphNode node=new GlyphNode();
        ItemStack stack;
        boolean closed;
        private GlyphNode bench;
        private long missingSince=-1;
        private boolean keepRunning() {
            var ref=player.getReference();
            if (closed || !node.pocket() || !node.active || node.machine==null || ref==null || !ref.isValid()
                    || ref.getStore().getExternalData().getWorld()!=world) return false;
            if (missingSince<0) missingSince=world.getTick();
            if (world.getTick()-missingSince>5L*world.getTps()) return false;
            // Keep timers and the resident program live for 100 logical ticks.
            // Save only against the same stack once the player recovers it.
            node.tick(world,node.pos);
            return true;
        }
        Handle(World world,PlayerRef player,ItemContainer bar,short slot,ItemStack stack) {
            this.world=world;
            this.player=player;
            this.bar=bar;
            this.slot=slot;
            this.stack=stack;
            node.kind=stack.getItemId().substring("Glyph_".length());
            node.drive=stack.getFromMetadataOrNull(Drive.KEY);
            if (!node.computer()) node.screen=Objects.requireNonNullElse(stack.getFromMetadataOrNull(Drive.PAGE),"Blank page");
            node.savePocket=this::save;
            node.holder=this;
        }
        private boolean find(ItemContainer bag) {
            if (bag==null) return false;
            for (short i=0;i<bag.getCapacity();i++) {
                var item=bag.getItemStack(i);
                // A transfer may allocate a new stack. Compare the entire saved drive,
                // not just the item type or a possibly duplicated serial number.
                if (item==stack || stack.equals(item)) {
                    stack=item;
                    bar=bag;
                    slot=i;
                    return true;
                }
            }
            return false;
        }
        boolean valid() {
            var ref=player.getReference();
            if (closed || ref==null || !ref.isValid() || ref.getStore().getExternalData().getWorld()!=world) return false;
            var hotbar=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
            var hot=hotbar==null?null:hotbar.getInventory();
            if (!node.pocket()) return hot==bar && hotbar.getActiveSlot()==slot && stack==bar.getItemStack(slot);
            var storage=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType());
            var pack=storage==null?null:storage.getInventory();
            if ((bar==hot || bar==pack) && slot<bar.getCapacity() && stack==bar.getItemStack(slot)) return true;
            return node.drive!=null && (find(hot) || find(pack));
        }
        boolean held() {
            if (!valid()) return false;
            var ref=player.getReference();
            var hotbar=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
            return hotbar!=null && hotbar.getInventory()==bar && hotbar.getActiveSlot()==slot;
        }
        private void save() {
            if (node.drive==null || !valid()) return;
            var next=node.drive.attach(stack).withMetadata(WAKE,node.active?node.operator:"");
            if (bar.replaceItemStackInSlot(slot,stack,next).succeeded()) stack=next;
            else close();
        }
        // A powered Pocket in nearby Rover Cargo can return to the same player after a refit.
        // While it is out of the inventory, suspend its program and unregister its receiver.
        private boolean inCargo() {
            var ref=player.getReference();
            if (closed || !node.pocket() || !node.active || node.machine==null || ref==null || !ref.isValid() ||
                ref.getStore().getExternalData().getWorld()!=world) return false;
            var body=ref.getStore().getComponent(ref,TransformComponent.getComponentType());
            if (body==null) return false;
            var at=body.getPosition();
            if (bench!=null) {
                long pos=bench.pos;
                return GlyphNode.at(world,pos)==bench && at.distanceSquared(BlockPos.x(pos)+.5,BlockPos.y(pos)+.5,BlockPos.z(pos)+.5)<=64
                    && find(bench.inventory());
            }
            for (long pos:GlyphPlugin.positions(world)) {
                if (at.distanceSquared(BlockPos.x(pos)+.5,BlockPos.y(pos)+.5,BlockPos.z(pos)+.5)>64) continue;
                var rover=GlyphNode.at(world,pos);
                if (rover==null || !rover.rover() || !find(rover.inventory())) continue;
                bench=rover;
                node.machine.radio.close();
                return true;
            }
            return false;
        }
        void releaseView() { if (!node.pocket() || !node.active) close(); }
        void close() { closed=true; node.stop(); }
    }

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }
    @Override protected void firstRun(InteractionType type,InteractionContext ctx,CooldownHandler cooldown) {
        ctx.getState().state=InteractionState.Failed;
        var buffer=ctx.getCommandBuffer();
        var actor=ctx.getEntity();
        var bar=ctx.getHeldItemContainer();
        short slot=ctx.getHeldItemSlot();
        if (buffer==null || actor==null || bar==null || slot<0 || slot>=bar.getCapacity()) return;
        var stack=bar.getItemStack(slot);
        if (ItemStack.isEmpty(stack) || !stack.equals(ctx.getHeldItem()) ||
            !supports(stack.getItemId())) return;
        var player=buffer.getComponent(actor,PlayerRef.getComponentType());
        var user=buffer.getComponent(actor,Player.getComponentType());
        if (player==null || user==null) return;
        var page=open(player,bar,slot);
        if (page==null) return;
        user.getPageManager().openCustomPage(actor,buffer.getStore(),page);
        ctx.getState().state=InteractionState.Finished;
    }

    public static Console open(PlayerRef player,ItemContainer bar,short slot) {
        var actor=player.getReference();
        if (actor==null || !actor.isValid() || slot<0 || slot>=bar.getCapacity()) return null;
        var stack=bar.getItemStack(slot);
        if (ItemStack.isEmpty(stack) || !supports(stack.getItemId())) return null;
        var body=actor.getStore().getComponent(actor,TransformComponent.getComponentType());
        if (body==null) return null;
        var world=actor.getStore().getExternalData().getWorld();
        var sessions=ACTIVE.computeIfAbsent(world,w->new ArrayList<>());
        Handle handle=null;
        for (var existing:sessions) {
            if (existing.player==player && existing.node.pocket() && existing.held()
                && existing.bar==bar && existing.slot==slot) {
                handle=existing;
                break;
            }
        }
        if (handle==null) {
            handle=new Handle(world,player,bar,slot,stack);
            if (!handle.held()) return null;
            sessions.add(handle);
        }
        var p=body.getPosition();
        var at=new Vector3i((int)Math.floor(p.x()),(int)Math.floor(p.y()),(int)Math.floor(p.z()));
        handle.node.pos=BlockPos.pack(at.x,at.y,at.z);
        return new Console(player,world,at,handle.node,handle);
    }

    static void refitted(World world,GlyphNode rover,short slot,ItemStack before,ItemStack after,Drive drive) {
        var sessions=ACTIVE.get(world);
        if (sessions==null) return;
        for (var handle:sessions) {
            if (handle.closed || !handle.node.active || handle.node.machine==null || !before.equals(handle.stack)
                    || handle.valid() || handle.bench!=null && handle.bench!=rover) continue;
            handle.stack=after;
            handle.slot=slot;
            handle.bar=rover.inventory();
            handle.bench=rover;
            boolean changed=!java.util.Objects.equals(handle.node.drive.back,drive.back);
            handle.node.drive=drive;
            if (changed) handle.node.machine.refit(world,"back");
            handle.node.machine.radio.close();
            return;
        }
    }

    static void tick(World world) {
        if (world.getTick()%Math.max(1,world.getTps()/2)==0) {
            for (PlayerRef player:world.getPlayerRefs()) {
                var ref=player.getReference();
                if (ref==null || !ref.isValid() || ref.getStore().getExternalData().getWorld()!=world) continue;
                var bar=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
                var pack=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType());
                if (bar!=null) resume(world,player,bar.getInventory());
                if (pack!=null) resume(world,player,pack.getInventory());
            }
        }
        var sessions=ACTIVE.get(world);
        var held=new IdentityHashMap<PlayerRef,GlyphNode>();
        if (sessions!=null) sessions.removeIf(handle->{
            if (!handle.valid()) {
                if (handle.inCargo() || handle.keepRunning()) return false;
                handle.close();
                return true;
            }
            if (handle.missingSince>=0) {
                handle.missingSince=-1;
                handle.save();
                if (handle.closed) return true;
            }
            if (handle.bench!=null) {
                handle.bench=null;
                var machine=handle.node.machine;
                if (machine!=null) machine.radio.update(world,machine,Devices.find(world,machine));
            }
            var ref=handle.player.getReference();
            var body=ref.getStore().getComponent(ref,TransformComponent.getComponentType());
            if (body==null || ref.getStore().getExternalData().getWorld()!=world) { handle.close(); return true; }
            var p=body.getPosition();
            handle.node.tick(world,BlockPos.pack((int)Math.floor(p.x()),(int)Math.floor(p.y()),(int)Math.floor(p.z())));
            if (handle.node.active && handle.node.pocket() && handle.held()) held.put(handle.player,handle.node);
            return false;
        });
        for (PlayerRef player:world.getPlayerRefs()) {
            Carried.refresh(world,player,held.get(player));
            PocketHud.refresh(world,player,held.get(player));
            if (world.getTick()%3==0) TerminalPrompt.refresh(world,player);
        }
    }

    // Carried computers follow their operator between worlds and inventory visits.
    // An item given to another player waits for that player to open it explicitly.
    private static void resume(World world,PlayerRef player,ItemContainer bag) {
        for (short i=0;i<bag.getCapacity();i++) {
            var stack=bag.getItemStack(i);
            if (ItemStack.isEmpty(stack) || !pocket(stack.getItemId())) continue;
            if (!player.getUuid().toString().equals(stack.getFromMetadataOrNull(WAKE))) continue;
            var sessions=ACTIVE.computeIfAbsent(world,w->new ArrayList<>());
            boolean present=false;
            for (var handle:sessions) {
                if (handle.player==player && handle.valid() && handle.bar==bag && handle.slot==i) {
                    present=true;
                    break;
                }
            }
            if (present) continue;
            var handle=new Handle(world,player,bag,i,stack);
            if (handle.node.drive==null || !handle.valid()) continue;
            sessions.add(handle);
            handle.node.boot(world,player.getUuid());
        }
    }

    static void peers(World w,Set<Machine> peers) {
        var active=ACTIVE.get(w);
        if (active!=null) for (var handle:active) if (handle.valid() && handle.node.machine!=null) peers.add(handle.node.machine);
    }
}
