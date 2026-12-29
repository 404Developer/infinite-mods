package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import org.joml.Vector3d;
import com.hytaleinfinite.api.world.Direction;
import org.joml.Vector3i;

/** Use the current server inventory. A display is a sample, never a transferable stack. */
public final class Monitor extends BlockInteraction {
    static final BuilderCodec<Monitor> CODEC=BuilderCodec.builder(Monitor.class,Monitor::new,SimpleBlockInteraction.CODEC).build();

    static String contents(ItemStack item) {
        var vessel=LiquidMeasure.drain(item);
        return vessel==null ? "" : vessel.liquid();
    }

    static String fluid(Device d) {
        return d.conversion() ? d.mode==1 ? contents(d.filter) : ""
            : d.unfiltered ? "" : contents(d.filter);
    }

    static boolean matches(Device d,ItemStack output) {
        if (ItemStack.isEmpty(d.filter) || ItemStack.isEmpty(output)) return false;
        var id=fluid(d);
        return id.isEmpty() ? d.filter.isStackableWith(output) : id.equals(FluidParcel.fluid(output));
    }

    static boolean offers(Device d,String key) {
        var recipe=d.online() ? Crafting.catalog(d.grid).get(key) : null;
        return recipe!=null && matches(d,Crafting.output(recipe));
    }

    static String sample(Device d,ItemStack stack,boolean liquid) {
        if (d.eject) return "Sample locked";
        if (!ItemStack.isEmpty(stack) && !Cell.storable(stack)) return "Choose a storable item";
        liquid=liquid && !contents(stack).isEmpty();
        d.unfiltered=!liquid;
        d.configure(d.face,stack,d.host==null ? 0 : d.setting,liquid ? 1 : 0);
        return ItemStack.isEmpty(stack) ? "Sample cleared" : liquid ? "Measuring fluid" : "Measuring item";
    }

    static String store(Device d,ItemContainer items,short slot,int limit,ItemContainer pockets) {
        if (!d.online()) return "Network offline";
        var held=items.getItemStack(slot);
        if (ItemStack.isEmpty(held)) return "Choose a stack";
        String id=fluid(d);
        if (!id.isEmpty() && (LiquidMeasure.empty(held) || id.equals(contents(held)))) {
            return TerminalExchange.exchange(TerminalTransfer.liquid(d,null,id),items,slot,held,pockets) ? "Transferred" : "Check fluid and room";
        }
        if (new TransferPower(d).preview(1,false)==0) return "Need transfer power";
        int n=Containers.move(items,slot,new TerminalTransfer(d,null),limit);
        return n>0 ? "Stored "+n : "No compatible space";
    }

    static String storeAll(Device d,ItemContainer items) {
        if (!d.online() || !d.conversion() || ItemStack.isEmpty(d.filter)) return "Choose a sample on a live network";
        long total=0;
        String id=fluid(d);
        for (short slot=0;slot<items.getCapacity();slot++) {
            var held=items.getItemStack(slot);
            if (ItemStack.isEmpty(held)) continue;
            if (id.isEmpty()) {
                if (d.filter.isStackableWith(held)) total+=Containers.move(items,slot,new TerminalTransfer(d,null),held.getQuantity());
            } else {
                for (int n=held.getQuantity();n>0 && id.equals(contents(held));n--) {
                    if (!TerminalExchange.exchange(TerminalTransfer.liquid(d,null,id),items,slot,held,items)) break;
                    total++;
                    held=items.getItemStack(slot);
                }
            }
        }
        return "Stored "+total+(id.isEmpty() ? "" : " containers");
    }

    // A bare hand can retrieve an unfinished job. The automation port only
    // ever exposes the result. Fall through to the console for blocked exits.
    private static String charger(World world,Vector3i p,Device d,ItemContainer bar,short slot,ItemStack held) {
        if (!ItemStack.isEmpty(held)) {
            if (!d.bays().isEmpty() || !d.result().isEmpty() || !d.accepts(held.withQuantity(1))) return null;
            return Containers.move(bar,slot,d.port(null),1)==1 ? "Loaded one" : "Check the input";
        }
        var tray=d.result().isEmpty() ? d.bays() : d.result();
        if (tray.isEmpty()) return null;
        var front=Direction.SOUTH.toWorld(Blocks.rotation(world,p.x,p.y,p.z));
        int x=p.x+front.dx,y=p.y+front.dy,z=p.z+front.dz;
        if (!Blocks.isClear(Blocks.type(world,x,y,z))) return null;
        var port=ContainerPort.of(tray);
        var item=port.extract(Integer.MAX_VALUE,s->true,false);
        if (ItemStack.isEmpty(item)) return null;
        var drop=DroppedItems.spawn(world,new Vector3d(x+.5,y+.5,z+.5),new Vector3d(),item);
        if (drop==null) {
            int returned=port.insert(item,false);
            if (returned<item.getQuantity()) DroppedItems.scatter(world,p.x,p.y,p.z,
                java.util.List.of(item.withQuantity(item.getQuantity()-returned)));
        }
        d.changed();
        return drop==null ? "Check the output" : "Released   /   "+front;
    }

    @Override protected boolean interact(World w,CommandBuffer<EntityStore> buffer,InteractionContext context,ItemStack held,Vector3i at) {
        var actor=context.getEntity();
        var ref=buffer.getComponent(actor,PlayerRef.getComponentType());
        if (ref==null) return false;
        var motion=buffer.getComponent(actor,MovementStatesComponent.getComponentType());
        var states=motion==null ? null : motion.getMovementStates();
        boolean settings=states!=null && states.crouching;
        var p=new Vector3i(at);
        w.execute(()->{
            if (!actor.equals(ref.getReference()) || !actor.isValid() || actor.getStore().getExternalData().getWorld()!=w) return;
            Device target=Device.at(w,p.x,p.y,p.z);
            if (target==null) return;
            var hot=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
            if (hot==null) return;
            var current=hot.getActiveSlot()<0 ? null : hot.getInventory().getItemStack((short)hot.getActiveSlot());
            if (!ItemStack.isEmpty(held) ? !held.equals(current) : !ItemStack.isEmpty(current)) return;
            ToolRay ray=((target.cable() || target.chest()) && !settings || target.cpuPart()) ? ToolRay.aim(w,actor,8) : null;
            use(ref,w,p,ray!=null && p.equals(ray.block()) ? ray.face() : null,settings);
        });
        return true;
    }

    /** Primary and secondary Memory Card actions share the same permissions,
     * inventory payment and tunnel setup as the console. */
    public static String memory(PlayerRef ref,World world,Vector3i at,Direction side,boolean paste) {
        var actor=ref.getReference();
        if (actor==null || !actor.isValid() || actor.getStore().getExternalData().getWorld()!=world) return "Player moved";
        var store=actor.getStore();
        var hand=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        if (hand==null || hand.getActiveSlot()<0) return "Select the Memory Card";
        var bar=hand.getInventory();
        short slot=hand.getActiveSlot();
        var held=bar.getItemStack(slot);
        if (ItemStack.isEmpty(held) || !Settings.card(held)) return "Select the Memory Card";
        Device d=Device.at(world,at.x,at.y,at.z);
        if (d==null) return "Aim at a network device";
        if (d.cable() && side!=null && d.part(side)!=null) {
            if (SurfaceDisplays.facade(d.bays().getItemStack((short)(6+side.ordinal())))
                    && !FacadeView.holding(hand,store.getComponent(actor,InventoryComponent.Utility.getComponentType()))) return "Covered face";
            d=d.part(side);
        }
        var page=new Console(ref,world,at,d,null);
        if (!page.permitInput()) return "Access denied";
        return page.memory(bar,slot,held,paste);
    }

    /** Recheck the actual hand and the sight line after native placement
     * unwinds. A refused click never buys a second freestanding block. */
    static boolean fit(PlayerRef ref,World world,ItemStack expected,Device host,Direction side) {
        return fit(ref,world,expected,host,side,false);
    }

    static boolean fit(PlayerRef ref,World world,ItemStack expected,Device host,Direction side,boolean behind) {
        var actor=ref.getReference();
        if (actor==null || !actor.isValid() || actor.getStore().getExternalData().getWorld()!=world) return false;
        var hit=ToolRay.aim(world,actor,8);
        if (hit==null || hit.block()==null || hit.face()==null) return false;
        var at=new Vector3i(hit.block());
        var normal=hit.face();
        if (behind && host!=null && host!=Device.at(world,at.x,at.y,at.z)) {
            // The supporting face is visible through the gap beside a cable.
            at.add(normal.dx,normal.dy,normal.dz);
            if (Blocks.type(world,at.x,at.y,at.z)==com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY)
                at.add(normal.dx,normal.dy,normal.dz);
            normal=normal.opposite();
        }
        if (side!=null && side!=normal) return false;
        var d=Device.at(world,at.x,at.y,at.z);
        if (d==null || !d.cable() || host!=null && host!=d || !d.accepts(expected)) return false;
        var hand=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        if (hand==null || hand.getActiveSlot()<0) return false;
        short slot=hand.getActiveSlot();
        var bar=hand.getInventory();
        var held=bar.getItemStack(slot);
        var type=Blocks.type(world,at.x,at.y,at.z);
        if (!expected.equals(held) || type==null || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
                || MachinePermissions.check(new MachinePermissions.Contact(world,ref.getUuid(),at.x,at.y,at.z,normal,
                    MachinePermissions.Kind.PLACE,held.getItemId(),type,held,held.getItemId()))==MachinePermissions.Decision.DENY) return false;
        var page=new Console(ref,world,at,d,null,false);
        if (!page.permitInput()) return false;
        ref.sendMessage(Message.raw(page.mount(bar,slot,held,normal)));
        return true;
    }

    public static boolean use(PlayerRef ref,World world,Vector3i at,Direction side,boolean settings) {
        var actor=ref.getReference();
        if (actor==null || !actor.isValid() || actor.getStore().getExternalData().getWorld()!=world) return false;
        var store=actor.getStore();
        var player=store.getComponent(actor,Player.getComponentType());
        var hand=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        Device d=Device.at(world,at.x,at.y,at.z);
        if (d==null || player==null || hand==null) return false;
        boolean charger=d.kind.equals("Charger"), crank=d.kind.equals("Crank");
        if (!d.display() && !d.cable() && !d.cpuPart() && !d.chest() && !d.tunnel() && !charger && !crank) return false;
        if (d.cable() && side!=null && !settings && d.part(side)!=null
                && (hand.getActiveSlot()<0 || !d.accepts(hand.getInventory().getItemStack(hand.getActiveSlot())))
                && (!SurfaceDisplays.facade(d.bays().getItemStack((short)(6+side.ordinal())))
                    || FacadeView.holding(hand,store.getComponent(actor,InventoryComponent.Utility.getComponentType())))) d=d.part(side);
        boolean mounted=d.chest() && !settings && side!=null && d.grid!=null && side==d.topFace()
            && Cell.read(d.bays().getItemStack((short)0))!=null;
        var page=new Console(ref,world,at,d,null,mounted);
        if (!page.permitInput()) return false;
        short slot=hand.getActiveSlot();
        var bar=hand.getInventory();
        var held=slot<0 ? null : bar.getItemStack(slot);
        if (!settings && d.cable() && side!=null && !ItemStack.isEmpty(held) && d.accepts(held)) {
            ref.sendMessage(Message.raw(page.mount(bar,slot,held,side)));
            return true;
        }
        if (!settings && d.tunnel() && d.tune(held)) {
            ref.sendMessage(Message.raw("Tuned to "+d.medium().replace('_',' ')));
            return true;
        }
        if (!settings && crank) {
            long n=Machines.turnCrank(d);
            ref.sendMessage(Message.raw(n==0 ? "Buffer full" : "+"+n+" E"));
            return true;
        }
        if (!settings && charger) {
            var reply=charger(world,at,d,bar,slot,held);
            if (reply!=null) { ref.sendMessage(Message.raw(reply)); return true; }
        }
        if (d.cpuPart()) {
            String reply=CpuRefit.use(ref,player,world,at,side,settings,d,bar,slot,held);
            if (reply!=null) { ref.sendMessage(Message.raw(reply)); return true; }
        }
        if (d.display() && !settings && (ItemStack.isEmpty(held)
                || !Settings.card(held) && !held.getItemId().equals("Lattice_Network_Tool"))) {
            String reply=null;
            if (!d.conversion() || ItemStack.isEmpty(d.filter)) {
                if (d.eject) reply="Sample locked";
                else if (!ItemStack.isEmpty(held) || !ItemStack.isEmpty(d.filter))
                    reply=sample(d,held,!ItemStack.isEmpty(held) && !ItemStack.isEmpty(d.filter) && d.filter.isStackableWith(held));
            } else if (!d.online()) reply="Network offline";
            else {
                var pockets=InventoryComponent.getCombined(store,actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
                if (!ItemStack.isEmpty(held)) reply=store(d,bar,slot,held.getQuantity(),pockets);
                else {
                    String id=fluid(d);
                    if (id.isEmpty()) {
                        int n=Machines.move(world,d.pos,d.grid.storage,ContainerPort.of(pockets),
                            Math.max(1,d.filter.getItem().getMaxStack()),d.filter::isStackableWith,new TransferPower(d));
                        if (n>0) reply="Took "+n;
                        else if (!ItemStack.isEmpty(d.grid.storage.extract(1,d.filter::isStackableWith,true))) reply=new TransferPower(d).preview(1,false)==0 ? "Need transfer power" : "Inventory full";
                    } else if (d.grid.storage.volume(id)>0) reply="Use an empty container";
                    if (reply==null && !page.orderSample()) reply="No stock or matching pattern";
                }
            }
            if (reply!=null) { ref.sendMessage(Message.raw(reply)); return true; }
        }
        player.getPageManager().openCustomPage(actor,store,page);
        return true;
    }
}
