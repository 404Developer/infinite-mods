package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryChangeEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.inventory.transaction.ListTransaction;
import com.hypixel.hytale.server.core.inventory.transaction.MoveTransaction;
import com.hypixel.hytale.server.core.inventory.transaction.MoveType;
import com.hypixel.hytale.server.core.inventory.transaction.SlotTransaction;
import com.hypixel.hytale.server.core.inventory.transaction.Transaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Character progress follows Hytale's saved player component across worlds.
 * Grid events queue only a milestone for an online owner. All reads and writes
 * to a character take place on that character's current world thread. */
public final class LatticeProgress implements Component<EntityStore> {
    private static final BuilderCodec<LatticeProgress> CODEC=BuilderCodec.builder(LatticeProgress.class,LatticeProgress::new)
        .append(new KeyedCodec<>("Milestones",Codec.STRING_ARRAY),LatticeProgress::restore,
            p->p.done.stream().map(Enum::name).toArray(String[]::new)).add()
        .append(new KeyedCodec<>("Presses",Codec.INTEGER),(p,v)->p.presses=v&15,p->p.presses).add()
        .append(new KeyedCodec<>("Alerts",Codec.BOOLEAN),
            (p,v)->p.alerts=v ? Alerts.ALL : Alerts.OFF,p->p.alerts.saved).add()
        .build();
    private static ComponentType<EntityStore,LatticeProgress> type;
    private static final Map<PlayerRef,EnumSet<Milestone>> inbox=new WeakHashMap<>();
    private static final Map<String,Milestone> acquire=items();
    private final EnumSet<Milestone> done=EnumSet.noneOf(Milestone.class);
    private final EnumSet<Milestone> picked=EnumSet.noneOf(Milestone.class);
    private int presses;
    private boolean dirty=true;
    // Old saves contain an explicit on/off bit. An absent value selects the
    // new character default without changing either previous preference.
    enum Alerts {
        KEY("Key alerts",null), OFF("Alerts off",false), ALL("All alerts",true);

        final String label;
        final Boolean saved;

        Alerts(String label,Boolean saved) {
            this.label=label;
            this.saved=saved;
        }

        Alerts next() {
            return switch (this) { case KEY -> OFF; case OFF -> ALL; case ALL -> KEY; };
        }

        boolean shows(Milestone goal) {
            return this==ALL || this==KEY && goal.announce();
        }
    }

    Alerts alerts=Alerts.KEY;

    private void restore(String[] steps) {
        done.clear();
        for (String step:steps) {
            try { done.add(Milestone.valueOf(step)); }
            catch (IllegalArgumentException ignored) { /* Another build's entry. */ }
        }
    }

    @Override public LatticeProgress clone() {
        var result=new LatticeProgress();
        result.done.addAll(done);
        result.picked.addAll(picked);
        result.presses=presses;
        result.alerts=alerts;
        return result;
    }

    private static Map<String,Milestone> items() {
        var result=new HashMap<String,Milestone>();
        for (var goal:Milestone.ALL) switch (goal) {
            case RECURSIVE,SMALL,MEDIUM,LARGE,EXPLORER -> {}
            case GLASS -> {
                String cable=goal.links.getFirst();
                result.put(cable,goal);
                for (int i=1;i<=16;i++) result.put(cable+"_"+Paint.shell(i),goal);
            }
            case CELL,PORTABLE -> {
                for (int n:new int[]{1,4,16,64,256}) result.put(goal.links.getFirst().replace("1K",n+"K"),goal);
            }
            default -> goal.links.forEach(id->result.put(id,goal));
        }
        return Map.copyOf(result);
    }

    static void setup(JavaPlugin plugin) {
        var entities=plugin.getEntityStoreRegistry();
        type=entities.registerComponent(LatticeProgress.class,"LatticeProgress",CODEC);
        entities.registerSystem(new Acquired());
        WorldTicks.register(LatticeProgress::update);
    }

    public static LatticeProgress of(PlayerRef viewer) {
        var ref=viewer.getReference();
        if (ref==null || !ref.isValid()) return null;
        var store=ref.getStore();
        if (!store.getExternalData().getWorld().isInThread()) return null;
        return store.ensureAndGetComponent(ref,type);
    }
    public boolean has(Milestone step) { return done.contains(step); }
    public int count() { return done.size(); }
    public int pressCount() { return Integer.bitCount(presses); }
    public boolean alertsEnabled() { return alerts!=Alerts.OFF; }

    private static synchronized void enqueue(PlayerRef player,Milestone step) {
        if (player!=null) inbox.computeIfAbsent(player,p->EnumSet.noneOf(Milestone.class)).add(step);
    }
    private static synchronized EnumSet<Milestone> receive(PlayerRef player) { return inbox.remove(player); }

    static void entered(PlayerRef player) { enqueue(player,Milestone.EXPLORER); }

    static void channels(Grid grid,Milestone step) {
        var recipients=new HashSet<UUID>();
        for (var d:grid.nodes) if (d.builder!=null && d.takesChannel() && recipients.add(d.builder))
            enqueue(Universe.get().getPlayer(d.builder),step);
    }

    static void inspectBus(World world,Device bus) {
        if (bus.builder==null || !bus.storageBus()) return;
        long loc=BlockPos.offset(bus.pos,bus.face);
        var next=Device.facing(world,BlockPos.x(loc),BlockPos.y(loc),BlockPos.z(loc),bus.face.opposite());
        if (next!=null && next.interfaceUnit()) enqueue(Universe.get().getPlayer(bus.builder),Milestone.RECURSIVE);
    }

    private void carry(ItemStack item) {
        if (ItemStack.isEmpty(item) || !item.isValid()) return;
        var step=SurfaceDisplays.facade(item) ? Milestone.FACADE : acquire.get(Cell.base(item));
        if (step==null || done.contains(step)) return;
        if (step==Milestone.PRESSES) {
            presses|=1<<step.links.indexOf(item.getItemId());
            if (presses!=15) return;
        }
        picked.add(step);
    }

    // Observe the player's committed slot changes before a second action can
    // consume the stack. The partner's half of a transfer belongs to another
    // inventory. For swaps, the local source slot may also receive a new item.
    private void observe(Transaction change) {
        if (change==null || !change.succeeded()) return;
        switch (change) {
            case SlotTransaction slot -> carry(slot.getSlotAfter());
            case ItemStackTransaction stack -> stack.getSlotTransactions().forEach(this::observe);
            case ListTransaction<?> group -> group.getList().forEach(this::observe);
            case MoveTransaction<?> move -> observe(move.getMoveType()==MoveType.MOVE_TO_SELF
                ? move.getAddTransaction() : move.getRemoveTransaction());
            default -> {} // Clear and other inventory refreshes are covered by the settled scan.
        }
    }

    private static void update(World world) {
        var store=world.getEntityStore().getStore();
        for (var player:world.getPlayerRefs()) {
            var ref=player.getReference();
            if (ref==null || !ref.isValid() || ref.getStore()!=store) continue;
            var state=of(player);
            if (state==null) continue;
            var events=receive(player);
            if (events!=null) state.picked.addAll(events);
            if (state.dirty) {
                var inventory=InventoryComponent.getCombined(store,ref,InventoryComponent.EVERYTHING);
                if (inventory!=null) {
                    state.dirty=false;
                    for (short i=0;i<inventory.getCapacity();i++) state.carry(inventory.getItemStack(i));
                }
            }
            if (state.picked.isEmpty()) continue;
            for (var step:state.picked) if (state.done.add(step) && state.alerts.shows(step)) {
                try {
                    NotificationUtil.sendNotification(player.getPacketHandler(),Message.raw("Lattice milestone"),
                        Message.translation(step.key()),step.icon().toPacket());
                } catch (RuntimeException problem) {
                    System.getLogger(LatticeProgress.class.getName()).log(System.Logger.Level.WARNING,
                        "Could not display milestone",problem);
                }
            }
            state.picked.clear();
        }
    }

    private static final class Acquired extends EntityEventSystem<EntityStore,InventoryChangeEvent> {
        Acquired() { super(InventoryChangeEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int index,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer,InventoryChangeEvent event) {
            var state=store.getComponent(chunk.getReferenceTo(index),type);
            if (state==null || state.done.size()==Milestone.ALL.size()) return;
            state.dirty=true;
            state.observe(event.getTransaction());
        }
    }
}
