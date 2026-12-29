package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import java.util.ArrayList;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.function.Predicate;
import org.joml.Vector3i;

/** Handheld and installed cells use the very same cartridge. Only the selected
 * hotbar slot can authorize edits, including after a transfer changes its tooltip. */
public final class Handheld extends SimpleInstantInteraction {
    static final BuilderCodec<Handheld> CODEC = BuilderCodec.builder(Handheld.class, Handheld::new,
        SimpleInstantInteraction.CODEC).build();
    static final KeyedCodec<String> ADDRESS = new KeyedCodec<>("LatticeAddress", Codec.STRING);
    static final KeyedCodec<Long> POSITION = new KeyedCodec<>("LatticePosition", Codec.LONG);

    static final KeyedCodec<Boolean> EXTENDED=new KeyedCodec<>("LatticeTerminalBattery",Codec.BOOLEAN);

    static final KeyedCodec<Boolean> AUXILIARY=new KeyedCodec<>("LatticeTerminalBattery2",Codec.BOOLEAN);

    static int batteries(ItemStack item) {
        if (!Boolean.TRUE.equals(item.getFromMetadataOrNull(EXTENDED))) return 0;
        return Boolean.TRUE.equals(item.getFromMetadataOrNull(AUXILIARY)) ? 2 : 1;
    }

    static boolean emptyTray(ItemStack item) {
        var grid=item.getFromMetadataOrNull(ManualGrid.KEY);
        return grid==null || grid.getCapacity()==9 && grid.isEmpty();
    }

    static ItemStack withBatteries(ItemStack item,int count) {
        if (count<0 || count>2) return null;
        var updated=item.withMetadata(EXTENDED,count>0).withMetadata(AUXILIARY,count>1);
        long energy=ItemEnergy.get(item);
        return energy>capacity(updated) ? null : PoweredTools.energize(updated,energy,capacity(updated));
    }

    static int capacity(ItemStack item) { return (1+batteries(item))*LatticeSettings.radioBattery(); }

    static boolean wireless(ItemStack item) {
        return !ItemStack.isEmpty(item) && (item.getItemId().equals("Lattice_Wireless_Terminal")
            || item.getItemId().equals("Lattice_Wireless_Crafting_Terminal"));
    }

    @SuppressWarnings("deprecation")
    static ItemStack rebuild(ItemStack radio,boolean crafting) {
        long charge=ItemEnergy.get(radio);
        if (charge>capacity(radio)) return null;
        var next=new ItemStack(crafting ? "Lattice_Wireless_Crafting_Terminal" : "Lattice_Wireless_Terminal",
            1,radio.getMetadata());
        if (!next.isValid()) return null;
        var display=radio.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        if (display!=null && display.getName()!=null
                && radio.getItem().getTranslationKey().equals(display.getName().getMessageId()))
            next=next.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                new ItemDisplayMetadata(next.getItem().getTranslationMessage(),null));
        return PoweredTools.energize(next,charge,capacity(next));
    }

    public static ItemStack pair(Device access, ItemStack item) {
        return pair(access,item,null);
    }

    /** Hold the first charge until the inventory accepts the linked terminal. */
    static String pairSlot(Device access,ItemContainer items,short slot,ItemStack held) {
        var ticket=new Power.Ticket();
        boolean placed=false;
        try {
            var paired=pair(access,held,ticket);
            if (paired==null) return "Power the access point";
            var edit=new SlotEdit(items);
            if (!held.equals(edit.get(slot))) return "Check the terminal slot";
            edit.put(slot,paired);
            placed=SlotEdit.commit(edit);
            if (!placed) return "Check the terminal slot";
            return ItemEnergy.get(paired)>0 ? "Terminal paired" : "Paired   /   Charge in a Charger";
        } finally {
            ticket.settle(placed);
        }
    }

    private static ItemStack pair(Device access,ItemStack item,Power.Ticket ticket) {
        if (!wireless(item) || !access.kind.equals("Wireless_Access_Point") || !access.online()) return null;
        String key=worldKey(access.grid.world);
        // Charge the first session from the grid. Re-pairing never creates free energy.
        var paired=item.withMetadata(ADDRESS,key).withMetadata(POSITION,access.pos);
        if (ItemEnergy.get(item)==0 && item.getFromMetadataOrNull(ADDRESS)==null && access.grid.pay(400,ticket))
            paired=PoweredTools.energize(paired,400,capacity(item));
        return PoweredTools.energize(paired,ItemEnergy.get(paired),capacity(paired));
    }

    // A new link names a location in one world. Preserve old per-radio
    // addresses for already paired items until their owners pair again.
    static String worldKey(World world) { return "world/"+world.getWorldConfig().getUuid(); }

    static boolean paired(ItemStack item) {
        var key=item.getFromMetadataOrNull(ADDRESS);
        return key!=null && !key.isBlank() && item.getFromMetadataOrNull(POSITION)!=null;
    }

    static String offline(World world,ItemStack item) {
        if (!paired(item)) return "Pair at a powered access point";
        long pos=item.getFromMetadataOrNull(POSITION);
        if (worldKey(world).equals(item.getFromMetadataOrNull(ADDRESS))) {
            var d=Device.at(world,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
            if (d==null || !d.kind.equals("Wireless_Access_Point")) return "Paired access point unavailable";
            if (!d.online()) return "Paired access point offline";
        }
        return "Out of range or access denied";
    }

    public static Device link(World world, ItemStack item, double x, double y, double z) {
        var connection=connect(world,item,x,y,z,null);
        return connection==null ? null : connection.access();
    }

    // The paired device remains the local authority. Coverage and price both
    // come from the closest permitted transmitter on its live grid.
    record Connection(Device access,Device receiver,long cost) {}

    static Connection connect(World world,ItemStack item,double x,double y,double z,PlayerRef player) {
        if (!wireless(item) || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return null;
        Long pos = item.getFromMetadataOrNull(POSITION);
        String key = item.getFromMetadataOrNull(ADDRESS);
        if (pos == null || key == null || key.isBlank()) return null;
        int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
        Device d = Device.at(world,bx,by,bz);
        // Never open a console against a component on another world's thread.
        // An active local radio can recognize the pairing on a joined segment.
        if (d!=null && d.online() && d.kind.equals("Wireless_Access_Point") && (key.equals(worldKey(world)) || key.equals(d.address))) {
            var local=nearest(d.grid,d,x,y,z,player);
            if (local!=null) return local;
        }
        return Networks.roam(world,pos,key,x,y,z,player);
    }

    static Connection nearest(Grid grid,Device access,double x,double y,double z,PlayerRef player) {
        double best=Double.POSITIVE_INFINITY;
        Device receiver=null;
        for (var radio:grid.radios) {
            double distance=signal(radio,x,y,z);
            if (distance<best && (player==null || Console.permitsRadio(player,grid.world,radio))) {
                receiver=radio;
                best=distance;
            }
        }
        return receiver==null ? null : new Connection(access==null ? receiver : access,receiver,
            LatticeSettings.reception(Math.sqrt(best)));
    }

    private static double signal(Device radio,double x,double y,double z) {
        if (!radio.online()) return Double.POSITIVE_INFINITY;
        double dx=x-BlockPos.x(radio.pos)-.5, dy=y-BlockPos.y(radio.pos)-.5, dz=z-BlockPos.z(radio.pos)-.5;
        double squared=dx*dx+dy*dy+dz*dz, reach=range(radio);
        return squared<=reach*reach ? squared : Double.POSITIVE_INFINITY;
    }

    static int boosters(Device d) {
        var item=d.bays().getItemStack((short)0);
        return ItemStack.isEmpty(item) || !"Lattice_Wireless_Booster".equals(item.getItemId())
            ? 0 : Math.clamp(item.getQuantity(),0,64);
    }

    public static double range(Device d) { return LatticeSettings.range(boosters(d)); }

    static String rangeLabel(Device d,EnergyDisplay energy) {
        double rate=5*LatticeSettings.broadcast(boosters(d))*LatticeSettings.usage().multiplier();
        return String.format(java.util.Locale.ROOT,"Range   %.2f blocks   /   %s",range(d),
            energy==null ? String.format(java.util.Locale.ROOT,"%.2f E/t",rate/20) : energy.rate(rate));
    }

    /** Energy for one second at the nearest powered access point on this
     * network. The original pairing remains the authority for all actions. */
    public static long reception(Device access,double x,double y,double z) {
        if (access==null || !access.online() || !access.kind.equals("Wireless_Access_Point")) return -1;
        var connection=nearest(access.grid,access,x,y,z,null);
        return connection==null ? -1 : connection.cost();
    }

    static boolean clearPattern(ItemContainer bar,short slot,ItemStack held) {
        return Crafting.patternItem(held) && slot>=0 && slot<bar.getCapacity() && held.equals(bar.getItemStack(slot))
            && bar.replaceItemStackInSlot(slot,held,new ItemStack("Lattice_Blank_Pattern",held.getQuantity())).succeeded();
    }

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override protected void firstRun(InteractionType type, InteractionContext context, CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var buffer = context.getCommandBuffer();
        var actor = context.getEntity();
        var held = context.getHeldItem();
        var bar = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        if (buffer == null || actor == null || bar == null || slot < 0 || slot >= bar.getCapacity()
            || ItemStack.isEmpty(held) || !held.equals(bar.getItemStack(slot))) return;
        PlayerRef player = buffer.getComponent(actor, PlayerRef.getComponentType());
        var user = buffer.getComponent(actor, Player.getComponentType());
        if (player == null || user == null) return;
        if (type==InteractionType.Secondary && SurfaceDisplays.accessory(held)) {
            var world=buffer.getExternalData().getWorld();
            world.execute(()->{
                if (actor.equals(player.getReference())) Monitor.fit(player,world,held,null,null);
            });
            context.getState().state=InteractionState.Finished;
            return;
        }
        if (type==InteractionType.Secondary && Crafting.patternItem(held)) {
            var motion=buffer.getComponent(actor,MovementStatesComponent.getComponentType());
            var states=motion==null ? null : motion.getMovementStates();
            if (states==null || !states.crouching) return;
            var handle=new Handle(player,bar,slot,held);
            World world=buffer.getExternalData().getWorld();
            world.execute(()->{
                if (actor.equals(player.getReference()) && handle.valid() && actor.getStore().getExternalData().getWorld()==world
                        && clearPattern(bar,slot,held)) player.sendMessage(Message.raw("Pattern cleared"));
            });
            context.getState().state=InteractionState.Finished;
            return;
        }
        if (Settings.card(held)) {
            var handle=new Handle(player,bar,slot,held);
            World world=buffer.getExternalData().getWorld();
            boolean paste=type==InteractionType.Secondary;
            var motion=buffer.getComponent(actor,MovementStatesComponent.getComponentType());
            var states=motion==null ? null : motion.getMovementStates();
            boolean clear=paste && states!=null && states.crouching;
            world.execute(()->{
                if (!actor.equals(player.getReference()) || !handle.valid() || actor.getStore().getExternalData().getWorld()!=world) return;
                var aim=ToolRay.aim(world,actor,8);
                String result;
                if (aim!=null && aim.block()!=null) result=Monitor.memory(player,world,aim.block(),aim.face(),paste);
                else if (clear && aim!=null && aim.body()==null) result=Settings.clear(bar,slot,held);
                else result="Aim at a network device";
                player.sendMessage(Message.raw(result));
            });
            context.getState().state=InteractionState.Finished;
            return;
        }
        if (type==InteractionType.Secondary && Cell.tier(held)>0 && !PoweredTools.magazine(held.getItemId())) {
            var motion=buffer.getComponent(actor,MovementStatesComponent.getComponentType());
            var states=motion==null ? null : motion.getMovementStates();
            if (states!=null && states.crouching) {
                buffer.getExternalData().getWorld().execute(()->{
                    if (actor.equals(player.getReference()) && held==bar.getItemStack(slot))
                        player.sendMessage(Message.raw(disassemble(player,bar,slot)));
                });
                context.getState().state=InteractionState.Finished;
                return;
            }
        }
        if (PoweredTools.baseCapacity(held)>0 && type!=InteractionType.Ability1) {
            var handle=new Handle(player,bar,slot,held);
            World world=buffer.getExternalData().getWorld();
            world.execute(()->{
                if (handle.valid() && actor.equals(player.getReference()))
                    PoweredTools.use(world,handle,type==InteractionType.Secondary);
            });
            context.getState().state=InteractionState.Finished;
            return;
        }
        if (CompassHud.SURVEY.equals(held.getItemId()) || CompassHud.METEOR.equals(held.getItemId())) {
            var body = buffer.getComponent(actor,TransformComponent.getComponentType());
            if (body==null) return;
            var p = body.getPosition();
            int x=(int)Math.floor(p.x),z=(int)Math.floor(p.z);
            player.sendMessage(Message.raw(CompassHud.SURVEY.equals(held.getItemId())
                ? "Position   /   X "+x+"   Y "+(int)Math.floor(p.y)+"   Z "+z
                : Meteorites.compass(buffer.getExternalData().getWorld(),x,z)));
            context.getState().state = InteractionState.Finished;
            return;
        }
        var page = UpgradeKit.tool(held) ? NetworkTool.open(player,bar,slot,null)
            : held.getItemId().equals("Lattice_Guide") ? FieldGuide.open(player,bar,slot) : open(player,bar,slot);
        if (page == null) return;
        user.getPageManager().openCustomPage(actor,buffer.getStore(),page);
        context.getState().state = InteractionState.Finished;
    }

    public static String disassemble(PlayerRef player,ItemContainer bar,short slot) {
        if (slot<0 || slot>=bar.getCapacity()) return "Select a cell";
        var held=bar.getItemStack(slot);
        if (!new Handle(player,bar,slot,held).valid()) return "Select a cell";
        var cell=Cell.read(held);
        if (cell==null || cell.creative || cell.view || !cell.magazine.isEmpty()) return "Select a storage cell";
        if (cell.types()!=0) return "Empty the cell before disassembly";
        var actor=player.getReference();
        var body=actor.getStore().getComponent(actor,TransformComponent.getComponentType());
        if (body==null) return "Player unavailable";
        var pockets=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var destination=ContainerPort.of(pockets);
        var parts=new ArrayList<ItemStack>();
        parts.add(new ItemStack(cell.liquid ? "Lattice_Fluid_Housing" : "Lattice_Item_Housing"));
        for (String id:cell.rules.cards) parts.add(new ItemStack(id));
        if (cell.portable) {
            boolean chest=Boolean.TRUE.equals(held.getFromMetadataOrNull(Cell.CHEST_CASE));
            parts.add(new ItemStack(chest ? "Lattice_Cell_Chest" : "Lattice_Terminal"));
            var battery=new ItemStack("Lattice_Energy_Cell");
            long energy=ItemEnergy.get(held);
            if (energy>cell.battery()) return "Invalid battery charge";
            if (energy>200000) return "Discharge to 200000 E before removing the battery";
            parts.add(energy>0 ? ItemEnergy.with(battery,energy,200000) : battery);
        }
        var memory=new ItemStack("Lattice_Memory_"+Cell.tier(held)+"K");
        // The combined hotbar, backpack and storage view cannot be cloned.
        // Simulate the whole return in a flat copy, including the replacement slot.
        var trial=new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer(pockets.getCapacity());
        com.hytaleinfinite.api.item.Containers.copy(pockets,trial);
        var space=ContainerPort.of(trial);
        for (var part:parts) if (space.insert(part,false)!=part.getQuantity()) return "Make room for the components";
        if (!bar.replaceItemStackInSlot(slot,held,memory).succeeded()) return "Cell moved";
        for (var part:parts) if (destination.insert(part,false)==0) {
            var p=body.getPosition();
            DroppedItems.scatter(actor.getStore().getExternalData().getWorld(),(int)Math.floor(p.x()),
                (int)Math.floor(p.y()),(int)Math.floor(p.z()),java.util.List.of(part));
        }
        return "Cell disassembled";
    }

    /** Route a pack key binding through the same checks as a direct interaction. */
    public static String activate(PlayerRef player,boolean secondary) {
        var actor=player.getReference();
        if (actor==null || !actor.isValid()) return "Offline";
        var store=actor.getStore();
        var hotbar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        if (hotbar==null || hotbar.getActiveSlot()<0) return "No tool";
        short slot=hotbar.getActiveSlot();
        var bar=hotbar.getInventory();
        var held=bar.getItemStack(slot);
        if (secondary && SurfaceDisplays.accessory(held))
            return Monitor.fit(player,store.getExternalData().getWorld(),held,null,null) ? "" : "Choose a cable side";
        if (PoweredTools.baseCapacity(held)==0) return "No tool";
        return PoweredTools.activate(store.getExternalData().getWorld(),new Handle(player,bar,slot,held),secondary);
    }

    public static Console open(PlayerRef player, ItemContainer bar, short slot) {
        return open(player,bar,slot,false);
    }

    static Console open(PlayerRef player,ItemContainer bar,short slot,boolean shortcut) {
        var actor = player.getReference();
        if (actor == null || !actor.isValid() || slot < 0 || slot >= bar.getCapacity()) return null;
        var body = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
        if (body == null) return null;
        World world = actor.getStore().getExternalData().getWorld();
        var position = body.getPosition();
        var held = bar.getItemStack(slot);
        var handle = new Handle(player,bar,slot,held,shortcut);
        if (!handle.valid()) return null;
        Device d;
        Vector3i at;
        if (wireless(held)) {
            var connection=connect(world,held,position.x(),position.y(),position.z(),player);
            if (connection == null) {
                if (!shortcut) player.sendMessage(Message.raw(offline(world,held)));
                return null;
            }
            d=connection.access();
            if (ItemEnergy.get(held)<connection.cost()) {
                if (!shortcut) player.sendMessage(Message.raw("Recharge your terminal in a Charger."));
                return null;
            }
            at = new Vector3i(BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos));
        } else {
            if (!Engraving.knife(held) && Cell.read(held)==null) return null;
            if (Cell.portable(held) && ItemEnergy.get(held)<10) {
                if (!shortcut) player.sendMessage(Message.raw("Charge the portable cell in a Charger."));
                return null;
            }
            d = new Device();
            d.kind = Engraving.knife(held) ? "Knife" : "Portable";
            at = new Vector3i((int)position.x(),(int)position.y(),(int)position.z());
        }
        var page = new Console(player,world,at,d,handle);
        return page.permitInput() ? page : null;
    }

    static final class Handle implements ItemPort {
        final PlayerRef player;
        final ItemContainer bar;
        final short slot;
        ItemStack original;
        private long until;
        private final boolean shortcut;

        Handle(PlayerRef player, ItemContainer bar, short slot, ItemStack original) {
            this(player,bar,slot,original,false);
        }

        Handle(PlayerRef player, ItemContainer bar, short slot, ItemStack original, boolean shortcut) {
            this.shortcut=shortcut;
            this.player = player;
            this.bar = bar;
            this.slot = slot;
            this.original = original;
        }

        boolean valid() {
            var ref = player.getReference();
            if (ref == null || !ref.isValid() || slot<0 || slot>=bar.getCapacity()) return false;
            if (shortcut) {
                // Inventory pages stay attached to this exact stack and section, even
                // if clothing changes remove the backpack or a slot gets replaced.
                for (var type:InventoryComponent.HOTBAR_STORAGE_BACKPACK) {
                    var section=ref.getStore().getComponent(ref,type);
                    if (section!=null && section.getInventory()==bar) return original==bar.getItemStack(slot);
                }
                return false;
            }
            var hotbar = ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
            return hotbar != null && hotbar.getInventory() == bar && hotbar.getActiveSlot() == slot
                && original == bar.getItemStack(slot);
        }

        boolean prepaid(World w) { return until>w.getTick(); }
        boolean power(World w,long cost) {
            if (cost<0 || !valid() || !wireless(original) && !Cell.portable(original)) return false;
            if (until>w.getTick()) return true;
            long energy=ItemEnergy.get(original);
            if (energy<cost) return false;
            var cell=Cell.portable(original) ? Cell.read(original) : null;
            if (Cell.portable(original) && cell==null) return false;
            var next=cell==null ? PoweredTools.energize(original,energy-cost,capacity(original))
                : cell.save(original.withMetadata(ItemEnergy.KEY,energy-cost));
            if (!replace(next)) return false;
            until=w.getTick()+Math.max(1,w.getTps());
            return true;
        }

        private static final KeyedCodec<Integer> CREDIT=new KeyedCodec<>("LatticeTransferCredit",Codec.INTEGER);

        private int prepaid() {
            var value=original.getFromMetadataOrNull(CREDIT);
            return value==null ? 0 : Math.clamp(value,0,999_999);
        }

        int affordable(int amount,boolean fluid) {
            if (!valid() || amount<=0) return 0;
            if (!wireless(original) && !Cell.portable(original)) return amount;
            return TransferPower.affordable(LatticeSettings.usage(),amount,fluid ? TransferPower.LIQUID : 1,
                prepaid(),ItemEnergy.get(original));
        }

        private ItemStack remaining(long amount,int credit) {
            var next=original.withMetadata(ItemEnergy.KEY,amount);
            return credit==prepaid() ? next : next.withMetadata(CREDIT,credit);
        }

        StockLayout stockLayout() {
            try { return StockLayout.read(original.getFromMetadataOrNull(StockLayout.KEY)); }
            catch (RuntimeException invalid) { return null; }
        }
        boolean stockLayout(StockLayout next) {
            return wireless(original) && replace(original.withMetadata(StockLayout.KEY,StockLayout.data(next)));
        }

        private boolean replace(ItemStack next) {
            if (!valid()) return false;
            var edit=new SlotEdit(bar);
            if (edit.get(slot)!=original) return false;
            edit.put(slot,next);
            if (!SlotEdit.commit(edit)) return false;
            original=bar.getItemStack(slot);
            return next.equals(original);
        }

        // Recipe fill writes the new grid and its payment to the same item.
        ItemStack withGridPayment(ItemStack tray,int count) {
            if (!valid() || !wireless(original)) return null;
            int credit=prepaid();
            var bill=TransferPower.cost(LatticeSettings.usage(),count,1,credit);
            long energy=ItemEnergy.get(original);
            if (energy<bill.amount()) return null;
            if (credit!=bill.credit()) tray=tray.withMetadata(CREDIT,bill.credit());
            return PoweredTools.energize(tray,energy-bill.amount(),capacity(original));
        }

        // A wireless terminal pays from the active item before touching
        // network stock. A refused hotbar replacement must not move goods.
        int remoteTransfer(int max,boolean fluid,java.util.function.IntUnaryOperator action) {
            int n=affordable(max,fluid);
            if (n<=0 || !wireless(original)) return 0;
            int unit=fluid ? TransferPower.LIQUID : 1;
            var rate=LatticeSettings.usage();
            long energy=ItemEnergy.get(original);
            int credit=prepaid();
            var bill=TransferPower.cost(rate,n,unit,credit);
            if (!replace(PoweredTools.energize(remaining(energy-bill.amount(),bill.credit()),energy-bill.amount(),capacity(original)))) return 0;
            int moved=0;
            try {
                moved=action.applyAsInt(n);
                return moved;
            } finally {
                if (moved<n && valid()) {
                    var actual=TransferPower.cost(rate,moved,unit,credit);
                    replace(PoweredTools.energize(remaining(energy-actual.amount(),actual.credit()),energy-actual.amount(),capacity(original)));
                }
            }
        }

        // The grid can be searched or sorted. Resolve the actual round against
        // the held applicator, never against its on-screen position.
        boolean selectPaint(ItemStack sample) {
            if (!valid() || !PoweredTools.COLOUR.equals(original.getItemId())) return false;
            var cell=Cell.read(original);
            int index=cell==null ? -1 : cell.index(sample,null);
            return index>=0 && PoweredTools.ammo(PoweredTools.COLOUR,sample)
                && (index==PoweredTools.selection(original,cell)
                    || replace(cell.save(original.withMetadata(PoweredTools.SELECTED,index))));
        }

        private boolean commit(Cell cell,int amount) {
            if (!valid()) return false;
            // The cell and its charge change in the same slot transaction.
            if (!cell.portable) return replace(cell.save(original));
            var bill=TransferPower.cost(LatticeSettings.usage(),amount,cell.liquid ? TransferPower.LIQUID : 1,prepaid());
            long energy=ItemEnergy.get(original);
            return energy>=bill.amount() && replace(cell.save(remaining(energy-bill.amount(),bill.credit())));
        }

        @Override public int insert(ItemStack stack, boolean simulate) {
            if (!valid() || !IndexEntry.known(stack) || !Cell.storable(stack)) return 0;
            Cell cell = Cell.read(original);
            if (cell == null || cell.liquid) return 0;
            int n = cell.add(stack,null,affordable(stack.getQuantity(),false));
            return n > 0 && (simulate || commit(cell,n)) ? n : 0;
        }

        @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) {
            Cell cell = valid() ? Cell.read(original) : null;
            if (cell == null || cell.liquid || max <= 0) return null;
            for (int i=0; i<cell.types(); i++) {
                ItemStack sample = cell.item(i);
                if (!IndexEntry.known(sample)) continue;
                int n = affordable(Math.min(cell.count(i),Math.min(max,sample.getItem().getMaxStack())),false);
                if (n<=0) return null;
                if (!filter.test(sample.withQuantity(n))) continue;
                cell.remove(i,n);
                return simulate || commit(cell,n) ? sample.withQuantity(n) : null;
            }
            return null;
        }

        FluidPort liquid(String selected) {
            return new FluidPort() {
                private Cell contents() {
                    var c=valid() ? Cell.read(original) : null;
                    return c!=null && c.liquid ? c : null;
                }
                private int index(Cell c) {
                    if (c==null) return -1;
                    if (!selected.isEmpty()) return IndexEntry.knownFluid(selected) ? c.index(null,selected) : -1;
                    for (int i=0;i<c.types();i++) if (IndexEntry.knownFluid(c.fluid(i))) return i;
                    return -1;
                }
                @Override public String fluid() {
                    var c=contents();
                    int i=index(c);
                    return i<0 ? "" : c.fluid(i);
                }
                @Override public int amount() {
                    var c=contents();
                    int i=index(c);
                    return i<0 ? 0 : c.count(i);
                }
                @Override public int capacity() {
                    String id=selected.isEmpty() ? fluid() : selected;
                    return Math.clamp((long)amount()+insert(id.isEmpty() ? "Water" : id,Integer.MAX_VALUE,true),0,Integer.MAX_VALUE);
                }
                @Override public int insert(String id, int max, boolean simulate) {
                    var c=contents();
                    if (c==null || !selected.isEmpty() && !selected.equals(id)) return 0;
                    int n = c.add(null,id,affordable(max,true));
                    return n > 0 && (simulate || commit(c,n)) ? n : 0;
                }
                @Override public int extract(String id, int max, boolean simulate) {
                    var c=contents();
                    int i=index(c);
                    if (i<0 || !c.fluid(i).equals(id)) return 0;
                    int n=c.remove(i,affordable(max,true));
                    return n > 0 && (simulate || commit(c,n)) ? n : 0;
                }
            };
        }
    }
}
