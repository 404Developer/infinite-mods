package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.fluid.TankPage;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import org.joml.Vector3i;

/** Standalone cistern. Loose vessels drop on break. Stored liquid is lost. */
public final class SkyTank implements TankExchange.Host {
    static final String ID="Lattice_Sky_Stone_Tank";
    static ComponentType<ChunkStore,SkyTank> type;
    static final BuilderCodec<SkyTank> CODEC=BuilderCodec.builder(SkyTank.class,SkyTank::new)
        .append(new KeyedCodec<>("Fluid",FluidStore.CODEC),(t,v)->t.liquid.set(v.fluid(),v.amount()),t->t.liquid).add()
        .append(new KeyedCodec<>("Exchange",TankExchange.CODEC),(t,v)->t.trays=v,SkyTank::exchange).add().build();
    private final FluidStore liquid=new FluidStore(16000);
    private TankExchange trays=new TankExchange();
    private int shown=-1;

    @Override public FluidPort fluidPort(Direction face) { return liquid; }
    @Override public TankExchange exchange() { return trays; }
    void detachCargo() {
        liquid.set("",0);
        trays.restore(null);
    }

    @Override public SkyTank clone() {
        var other=new SkyTank();
        other.liquid.set(liquid.fluid(),liquid.amount());
        other.trays=trays.copy();
        return other;
    }

    static void setup(JavaPlugin plugin) {
        var registry=plugin.getChunkStoreRegistry();
        type=registry.registerComponent(SkyTank.class,"LatticeSkyTank",CODEC);
        FluidLookup.registerComponent(type);
        TankPage.register(ID,type,false);
        plugin.getCodecRegistry(Interaction.CODEC).register("LatticeTankUse",Use.class,Use.CODEC);
        var tracker=new BlockTracker(type) {};
        registry.registerSystem(tracker);
        registry.registerSystem(new ScatterOnBreak<>(type,t->t.trays.contents(),true) {});
        WorldTicks.register(world->{
            if (WorldTicks.steps(world.getTick(),world.getTps(),5)==0) return;
            for (long p:tracker.positions(world)) {
                int x=BlockPos.x(p),y=BlockPos.y(p),z=BlockPos.z(p);
                var tank=BlockEntities.get(type,world,x,y,z);
                if (tank==null) continue;
                if (tank.trays.step(tank.liquid)) BlockEntities.markChanged(world,x,y,z);
                int fill=Math.ceilDiv(tank.liquid.amount(),4000);
                if (tank.shown!=fill) {
                    tank.shown=fill;
                    Blocks.setState(world,x,y,z,fill==0 ? Blocks.DEFAULT_STATE : "Level"+fill);
                }
            }
        });
        Inspector.register((world,x,y,z,lines)->{
            var tank=BlockEntities.get(type,world,x,y,z);
            if (tank!=null) lines.add((tank.liquid.amount()==0 ? "Empty" : tank.liquid.fluid())
                +"   /   "+tank.liquid.amount()+" of 16000 mB");
        });
    }

    public static final class Use extends BlockInteraction {
        private static final BuilderCodec<Use> CODEC=BuilderCodec.builder(Use.class,Use::new,SimpleBlockInteraction.CODEC).build();
        @Override protected boolean interact(World w,CommandBuffer<EntityStore> buffer,
                                              InteractionContext context,ItemStack held,Vector3i at) {
            var actor=context.getEntity();
            var player=buffer.getComponent(actor,PlayerRef.getComponentType());
            var tank=BlockEntities.get(type,w,at.x,at.y,at.z);
            var block=Blocks.type(w,at.x,at.y,at.z);
            if (player==null || tank==null || block==null || !ID.equals(Blocks.withoutState(block).getId())) return false;
            var motion=buffer.getComponent(actor,MovementStatesComponent.getComponentType());
            var state=motion==null ? null : motion.getMovementStates();
            boolean direct=(state==null || !state.crouching) && (TankExchange.reservoir(held)
                || LiquidMeasure.empty(held) || LiquidMeasure.drain(held)!=null);
            if (MachinePermissions.registered()) {
                var hit=BlockHit.of(w,buffer,actor,at);
                String fluid=direct ? TankExchange.supply(held) : "";
                if (direct && fluid.isEmpty()) fluid=tank.liquid.fluid();
                if (hit==null || MachinePermissions.check(new MachinePermissions.Contact(w,player.getUuid(),
                        at.x,at.y,at.z,hit.face().opposite(),MachinePermissions.Kind.USE,ID,block,
                        ItemStack.isEmpty(held) ? ItemStack.EMPTY : held,fluid))==MachinePermissions.Decision.DENY
                        || !actor.isValid() || BlockEntities.get(type,w,at.x,at.y,at.z)!=tank) return false;
            }
            if (!direct) return BlockScreen.open(ID,actor,buffer.getStore(),w,at);
            var bar=buffer.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
            short slot=context.getHeldItemSlot();
            if (bar==null || slot<0 || slot>=bar.getInventory().getCapacity() || bar.getActiveSlot()!=slot
                    || context.getHeldItemContainer()!=bar.getInventory() || !held.equals(context.getHeldItem())
                    || !held.equals(bar.getInventory().getItemStack(slot))) return false;

            // Let the shared vessel rules quote one transfer on copies. Inventory callbacks
            // must not debit a replacement block or change the volume under that quote.
            var initial=tank.liquid.copy();
            var next=initial.copy();
            var sample=new SimpleItemContainer((short)1);
            var one=held.withQuantity(1);
            sample.setItemStackForSlot((short)0,one,false);
            if (!FluidContainers.exchange(next,sample,(short)0,one,sample)) return false;
            var result=sample.getItemStack((short)0);
            if (ItemStack.isEmpty(result) || !result.isValid()) return false;
            // Fixed measures change item IDs. Refuse conversions that would silently
            // strip a custom name or other data from a player's original container.
            if (!TankExchange.reservoir(one)) {
                var back=initial.amount()<next.amount() ? LiquidMeasure.fill(result,next.fluid()) : LiquidMeasure.drain(result);
                if (back==null || !one.equals(back.result())) return false;
            }
            var bag=new SlotEdit(InventoryComponent.getCombined(buffer,actor,InventoryComponent.HOTBAR_STORAGE_BACKPACK));
            if (!held.equals(bag.get(slot))) return false;
            if (held.getQuantity()==1) bag.put(slot,result);
            else {
                bag.take(slot);
                if (!bag.give(result)) return false;
            }
            if (!SlotEdit.commitWith(()->{
                if (!actor.isValid() || bar!=buffer.getComponent(actor,InventoryComponent.Hotbar.getComponentType())
                        || bar.getActiveSlot()!=slot || BlockEntities.get(type,w,at.x,at.y,at.z)!=tank
                        || initial.amount()!=tank.liquid.amount() || !initial.fluid().equals(tank.liquid.fluid())) return false;
                tank.liquid.set(next.fluid(),next.amount());
                return true;
            },bag)) return false;
            BlockEntities.markChanged(w,at.x,at.y,at.z);
            context.setHeldItem(bar.getInventory().getItemStack(slot));
            return true;
        }
    }
}
