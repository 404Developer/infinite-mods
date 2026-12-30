package com.hytaleinfinite.glyph;

import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.*;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.*;
import java.util.List;

public final class GlyphPlugin extends JavaPlugin {
    private static Tracker tracker;
    private static final boolean SIDED=hasMethod(SignalOutputs.Output.class,"sided",int.class);
    private static final boolean BUNDLED=hasMethod(SignalOutputs.Output.class,"withBundled",int[].class);

    // The original 0.6.0 API supports a single strength on a mask of faces.
    static boolean hasMethod(Class<?> type,String name,Class<?>... parameters) {
        try { type.getMethod(name,parameters); return true; }
        catch (NoSuchMethodException ignored) { return false; }
    }

    private static SignalOutputs.Output output(int levels) {
        if (SIDED) return SignalOutputs.Output.sided(levels);
        int peak=0,excluded=0;
        for (Direction side:Direction.ALL) {
            int n=levels >>> (4*side.ordinal()) & 15;
            if (n==0) excluded|=1<<side.ordinal();
            peak=Math.max(peak,n);
        }
        return new SignalOutputs.Output(peak,null,excluded,null);
    }
    public GlyphPlugin(JavaPluginInit init) { super(init); }

    @Override protected void setup() {
        GlyphSettings.load(getDataDirectory());
        DeviceNumbers.open(getDataDirectory());
        DriveArchive.open(getDataDirectory());
        RecipeBook.setup(this);
        TerminalActions.setup(this);
        getCommandRegistry().registerCommand(new GlyphCommand());
        var registry=getChunkStoreRegistry();
        GlyphNode.type=registry.registerComponent(GlyphNode.class,"GlyphNode",GlyphNode.CODEC);
        ItemMetadataValidation.registerCodec(Drive.KEY);
        ItemMetadataValidation.registerCodec(DiskColours.MIXED);
        ItemMetadataValidation.registerCodec(Drive.PAGE);
        ItemMetadataValidation.registerCodec(MakerHeads.MAKER);
        ItemMetadataValidation.registerCodec(Handheld.WAKE);
        ItemMetadataValidation.registerCodec(Prints.PAGES);
        ItemMetadataValidation.registerCodec(Prints.INKS);
        ItemLookup.registerComponent(GlyphNode.type);
        registry.registerSystem(tracker=new Tracker());
        registry.registerSystem(new ArchiveDisk());
        registry.registerSystem(new ScatterOnBreak<>(GlyphNode.type,GlyphNode::drops,true) {});
        getEntityStoreRegistry().registerSystem(new Placement());
        getEntityStoreRegistry().registerSystem(new CreativeBreak());
        getEntityStoreRegistry().registerSystem(new RoverDrops());
        VehicleCargo.type=getEntityStoreRegistry().registerComponent(VehicleCargo.class,"GlyphVehicleCargo",VehicleCargo.CODEC);
        getEntityStoreRegistry().registerSystem(new VehicleCargo.Spill());
        for (String id:List.of("Disk_Dock","Press","Print_Frame","Script_Stand","Rover","Quarry_Rover","Orchard_Rover","Gilded_Rover")) {
            SignalReadings.register("Glyph_"+id,(world,x,y,z,kind)->{
                if (kind!=SignalReadings.Kind.ITEMS) return null;
                var d=GlyphNode.at(world,x,y,z);
                return d==null?null:d.stand()?ScriptStand.reading(d):SignalReadings.inventory(d.inventory());
            });
        }
        for (String id:List.of("Terminal","Gilded_Terminal","Runic_Terminal","Rover","Quarry_Rover","Orchard_Rover","Gilded_Rover","Signal_Relay","Script_Stand")) {
            SignalInputs.register("Glyph_"+id);
            SignalOutputs.register("Glyph_"+id,(world,x,y,z)->{
                var d=GlyphNode.at(world,x,y,z);
                var signal=output(d==null?0:d.outputs);
                return BUNDLED && d!=null?signal.withBundled(d.bundled):signal;
            });
        }
        getCodecRegistry(Interaction.CODEC).register("GlyphHandheld",Handheld.class,Handheld.CODEC);
        getCodecRegistry(Interaction.CODEC).register("GlyphOpenCase",OpenFieldCase.class,OpenFieldCase.CODEC);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this,Console.class,"GlyphConsole",Console::open);
    }

    @Override protected void start() {
        WorldTicks.register(world->{
            LinkPlate.flush(world);
            Placement.expire(world);
            var positions=positions(world);
            for (long pos:positions) {
                var d=GlyphNode.at(world,pos);
                if (d!=null) d.tick(world,pos);
            }
            long revision=DisplayUpdates.flush(world);
            Glass.tick(world,positions,revision);
            Handheld.tick(world);
        });
        Inspector.register((world,x,y,z,lines)->{
            var d=GlyphNode.at(world,x,y,z);
            if (d==null) return;
            if (d.computer()) lines.add("Glyph  /  "+d.status()+(d.id()<0?"  Unassigned":"  #"+d.id()));
            if (d.drive!=null) lines.add(d.drive.label+"  "+d.drive.used()+" / "+Drive.INTERNAL+" bytes");
            if (d.rover()) lines.add("Travel fuel  /  "+Rover.fuelDisplay(d));
            if (d.cable()) lines.add("Data links  /  "+Integer.bitCount(Math.max(0,d.cableMask)));
            if (d.plate()) lines.add(!d.fittedCable?"Fit a Data Cable":d.shares(0)?"Sharing the mounted face":"Mounted face hidden");
            else if (d.link()) lines.add("Sharing  /  "+(6-Integer.bitCount(d.hiddenFaces))+" of 6 faces");
        });
    }

    @Override protected void shutdown() {
        TerminalActions.shutdown();
        ComputerMetrics.clear();
        Web.shutdown();
        ChimeStream.shutdown();
        RuntimePool.shutdown();
        DriveArchive.shutdown();
        GlyphSettings.close();
    }
    static long[] positions(World world) { return tracker.positions(world); }

    // A Creative break can remove the block without spawning a native drop.
    // Mark only the contacted block and only for the actual removal tick.
    private static final class CreativeBreak extends EntityEventSystem<EntityStore,BreakBlockEvent> {
        CreativeBreak() { super(BreakBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return Player.getComponentType(); }
        @Override public void handle(int i,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                    CommandBuffer<EntityStore> buffer,BreakBlockEvent event) {
            if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid() ||
                chunk.getComponent(i,Player.getComponentType()).getGameMode()!=com.hypixel.hytale.protocol.GameMode.Creative) return;
            var p=event.getTargetBlock();
            if (p==null) return;
            var world=store.getExternalData().getWorld();
            var computer=GlyphNode.at(world,p.x,p.y,p.z);
            if (computer!=null && computer.computer()) computer.creativeBreakTick=world.getTick();
        }
    }

    private static final class Placement extends EntityEventSystem<EntityStore,PlaceBlockEvent> {
        private record Owner(ItemStack item,java.util.UUID player,long tick) {}
        private static final java.util.Map<World,java.util.Map<Long,Owner>> PLACING=
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
        static void expire(World w) {
            var pending=PLACING.get(w);
            if (pending!=null) pending.values().removeIf(o->w.getTick()-o.tick>10);
        }
        static void start(World w,GlyphNode d,ItemStack placed) {
            var pending=PLACING.get(w);
            if (pending==null) return;
            var owner=pending.remove(d.pos);
            // Only an actual, paid player placement can establish the operator.
            if (owner==null || placed!=owner.item || d.runic() || !d.glass()) return;
            d.operator=owner.player.toString();
            d.autoStart=d.startPending=true;
        }
        Placement() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer,PlaceBlockEvent event) {
            ItemStack stack=event.getItemInHand();
            if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid() || ItemStack.isEmpty(stack)
                    || !stack.getItemId().startsWith("Glyph_")) return;
            var w=store.getExternalData().getWorld();
            var player=chunk.getComponent(i,PlayerRef.getComponentType());
            boolean terminal=stack.getItemId().equals("Glyph_Terminal") || stack.getItemId().equals("Glyph_Gilded_Terminal");
            if (terminal || stack.getFromMetadataOrNull(Drive.KEY)!=null) BlockDrops.placing(w,event,player,true);
            var p=event.getTargetBlock();
            if (terminal && p!=null && player!=null) PLACING.computeIfAbsent(w,k->new java.util.HashMap<>())
                .put(BlockPos.pack(p.x,p.y,p.z),new Owner(stack,player.getUuid(),w.getTick()));
        }
    }

    private static final class Tracker extends BlockTracker {
        Tracker() { super(GlyphNode.type); }
        @Override public void onEntityAdded(Ref<ChunkStore> ref,AddReason reason,Store<ChunkStore> store,
                                             CommandBuffer<ChunkStore> buffer) {
            super.onEntityAdded(ref,reason,store,buffer);
            var p=BlockEntities.position(ref,buffer);
            var d=buffer.getComponent(ref,GlyphNode.type);
            if (d==null || p==null) return;
            d.pos=BlockPos.pack(p.x,p.y,p.z);
            d.checkWall=d.monitor();
            var world=store.getExternalData().getWorld();
            if (d.wired()) LinkPlate.changed(world,d.pos);
            if (!d.computer()) return;
            d.startPending=reason==AddReason.LOAD && d.autoStart && !d.active;
            if (d.approval!=null && (reason!=AddReason.LOAD || !d.approval.matches(world,d))) d.approval=null;
            var stack=BlockDrops.placed(world,p,reason);
            if (stack!=null && stack.getItemId().equals("Glyph_"+d.kind)) {
                d.drive=stack.getFromMetadataOrNull(Drive.KEY);
                Placement.start(world,d,stack);
                buffer.getComponent(ref,BlockModule.BlockStateInfo.getComponentType()).markNeedsSaving();
            }
            if (d.drive!=null) DeviceNumbers.observe("computer",d.drive.serial);
        }

        @Override public void onEntityRemove(Ref<ChunkStore> ref,RemoveReason reason,Store<ChunkStore> store,
                                              CommandBuffer<ChunkStore> buffer) {
            var d=buffer.getComponent(ref,GlyphNode.type);
            var world=store.getExternalData().getWorld();
            if (d!=null && d.wired()) LinkPlate.changed(world,d.pos);
            if (d!=null && (d.rover() || d.press() || d.dock() || d.picture() || d.link() || d.kind.equals("Radio")
                    || d.kind.equals("Chime") || d.kind.equals("Rune_Relay")))
                BlockFrames.of(world).letGo(BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos));
            if (d!=null && reason!=RemoveReason.UNLOAD) d.approval=null;
            if (d!=null && d.monitor()) DisplayUpdates.removed(world,d);
            if (d!=null && !d.moving) {
                if (reason==RemoveReason.REMOVE && d.monitor())
                    world.execute(()->DisplayWall.neighboursChanged(world,d.pos));
                d.stop();
                if (reason==RemoveReason.REMOVE && MakerHeads.head(d.kind) && !StorageTransfer.moving(world,d.pos))
                    BlockDrops.prepare(world,d.pos,item->item.getItemId().equals("Glyph_"+d.kind),MakerHeads::signed);
                if (reason==RemoveReason.REMOVE && d.computer() && (d.drive!=null || d.creativeBreakTick==world.getTick())
                        && !StorageTransfer.moving(world,d.pos)) {
                    boolean creative=d.creativeBreakTick==world.getTick();
                    Drive saved=d.drive==null?null:d.drive.copy();
                    String key="Glyph_"+d.kind;
                    long pos=d.pos;
                    boolean[] delivered={false};
                    BlockDrops.prepare(world,pos,item->key.equals(item.getItemId()) && item.getFromMetadataOrNull(Drive.KEY)==null,
                        item->{ delivered[0]=true; return saved==null?item:saved.attach(item); });
                    if (creative) world.execute(()->{
                        if (delivered[0]) return;
                        var drop=new ItemStack(key);
                        DroppedItems.drop(world,BlockPos.x(pos)+.5,BlockPos.y(pos)+.3,BlockPos.z(pos)+.5,
                            saved==null?drop:saved.attach(drop));
                    });
                }
            }
            super.onEntityRemove(ref,reason,store,buffer);
        }
    }
}
