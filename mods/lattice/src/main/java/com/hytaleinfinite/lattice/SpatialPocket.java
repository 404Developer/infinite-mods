package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.WorldConfig;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.VoidWorldGenProvider;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Fluids;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Persistent live rooms. Only the pocket world's registry knows coordinates.
 * An item from a different save can never allocate or select an existing slot. */
final class SpatialPocket implements Resource<ChunkStore> {
    private static final String NAME="lattice_spatial", TITLE="Lattice Spatial Storage", WALL="Rock_Bedrock";
    private static final KeyedCodec<String> KEY=new KeyedCodec<>("LatticePocket",Codec.STRING);
    private static ResourceType<ChunkStore,SpatialPocket> type;
    private static CompletableFuture<World> loading;
    private static final BuilderCodec<SpatialPocket> CODEC=BuilderCodec.builder(SpatialPocket.class,SpatialPocket::new)
        .append(new KeyedCodec<>("Rooms",Codec.STRING_ARRAY),(d,rows)->{
            for (String row:rows) {
                // The optional final field is a Name Press label and can
                // contain the separator. Older rows end after the actor.
                var a=row.split("/",11);
                var r=new Room(UUID.fromString(a[0]),Integer.parseInt(a[1]),Integer.parseInt(a[2]),
                    Integer.parseInt(a[3]),Integer.parseInt(a[4]),a.length==5 ? null : Origin.parse(a));
                if (d.rooms.put(r.id,r)!=null || !d.allocated.add(r.index)) throw new IllegalArgumentException("Duplicate room");
            }
        },d->d.rooms.values().stream().map(Room::row).toArray(String[]::new)).add().build();
    private final HashMap<UUID,Room> rooms=new HashMap<>();
    private final HashSet<Integer> allocated=new HashSet<>();
    private final HashSet<UUID> active=new HashSet<>();
    private final ArrayList<Wake> waking=new ArrayList<>();
    private int next;
    private record Wake(long tick,CompletableFuture<Void> future) {}

    record Origin(UUID world,long position,long when,UUID actor,int tier,String name) {
        static Origin parse(String[] row) {
            if (row.length!=9 && row.length!=11) throw new IllegalArgumentException("Invalid spatial origin");
            int tier=row.length==9 ? 0 : Integer.parseInt(row[9]);
            if (tier!=0 && tier!=2 && tier!=16 && tier!=128) throw new IllegalArgumentException("Invalid spatial tier");
            return new Origin(UUID.fromString(row[5]),Long.parseLong(row[6]),Long.parseLong(row[7]),
                row[8].equals("-") ? null : UUID.fromString(row[8]),tier,row.length==9 ? "" : row[10]);
        }
        String row() { return "/"+world+"/"+position+"/"+when+"/"+(actor==null ? "-" : actor)+"/"+tier+"/"+name; }
    }

    record Room(UUID id,int index,int w,int h,int d,Origin origin) {
        Room {
            if (index<0 || index>=1024*1024 || w<1 || w>128 || h<1 || h>128 || d<1 || d>128)
                throw new IllegalArgumentException("Invalid room");
        }
        String row() { return id+"/"+index+"/"+w+"/"+h+"/"+d+(origin==null ? "" : origin.row()); }
        SpatialField field() { return new SpatialField(257+index%1024*256,129,257+index/1024*256,w,h,d,1); }
        boolean fits(SpatialField f) { return w==f.width() && h==f.height() && d==f.depth(); }
        ItemStack recover(UUID save) {
            int edge=field().edge();
            int tier=origin!=null && origin.tier>=edge ? origin.tier : edge<=2 ? 2 : edge<=16 ? 16 : 128;
            var cell=new ItemStack("Lattice_Spatial_Cell_"+tier);
            var name=origin==null || origin.name.isEmpty() ? SpatialContents.name(cell) : Message.raw(origin.name);
            return key(cell,save,name);
        }
        private ItemStack key(ItemStack cell,UUID save,Message name) {
            var text=Message.raw("Live room #"+(index+1)+"   /   "+w+" × "+h+" × "+d);
            return cell.withMetadata(SpatialContents.KEY,null).withMetadata(SpatialContents.SERIAL,null)
                .withMetadata(KEY,save+"/"+id).withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                new ItemDisplayMetadata(name,text));
        }
    }

    @Override public SpatialPocket clone() {
        var copy=new SpatialPocket();
        copy.rooms.putAll(rooms);
        for (var r:rooms.values()) copy.allocated.add(r.index);
        return copy;
    }

    static void setup(JavaPlugin plugin) {
        type=plugin.getChunkStoreRegistry().registerResource(SpatialPocket.class,"LatticeRooms",CODEC);
        ItemMetadataValidation.registerCodec(KEY);
        WorldTicks.register(w->{
            if (!NAME.equals(w.getName())) return;
            var queue=w.getChunkStore().getStore().getResource(type).waking;
            for (int i=queue.size()-1;i>=0;i--)
                if (queue.get(i).tick<=w.getTick()) queue.remove(i).future.complete(null);
        });
    }

    record Address(UUID save,Room room,boolean busy) {}

    static CompletableFuture<Address> lookup(int number) {
        var universe=Universe.get();
        if (universe.getWorld(NAME)==null && Files.notExists(universe.validateWorldPath(NAME),LinkOption.NOFOLLOW_LINKS))
            return CompletableFuture.completedFuture(null);
        return open().thenCompose(w->{
            if (w==null || !w.isAlive() || !valid(w.getWorldConfig())) return CompletableFuture.completedFuture(null);
            return CompletableFuture.supplyAsync(()->{
                var data=w.getChunkStore().getStore().getResource(type);
                for (var room:data.rooms.values()) if (room.index==number-1)
                    return new Address(w.getWorldConfig().getUuid(),room,data.active.contains(room.id));
                return null;
            },w);
        });
    }

    static boolean isRoomWorld(World world) { return NAME.equals(world.getName()) && valid(world.getWorldConfig()); }

    static int inside(World world,org.joml.Vector3d p) {
        if (!NAME.equals(world.getName()) || !valid(world.getWorldConfig())) return 0;
        var data=world.getChunkStore().getStore().getResource(type);
        for (var room:data.rooms.values()) {
            var f=room.field();
            if (p.x>=f.x() && p.x<f.x()+room.w && p.z>=f.z() && p.z<f.z()+room.d
                && p.y>=f.y() && p.y<f.y()+room.h) return room.index+1;
        }
        return 0;
    }

    private static boolean valid(WorldConfig c) {
        return c.getWorldGenProvider() instanceof VoidWorldGenProvider && TITLE.equals(c.getDisplayName())
            && !c.isDeleteOnRemove() && !c.isDeleteOnUniverseStart();
    }

    private static synchronized CompletableFuture<World> open() {
        var universe=Universe.get();
        var current=universe.getWorld(NAME);
        if (current!=null) return CompletableFuture.completedFuture(current);
        if (loading!=null && !loading.isDone()) return loading;
        loading=CompletableFuture.completedFuture(NAME).thenComposeAsync(name->{
            var path=universe.validateWorldPath(name);
            if (!path.getParent().equals(universe.getWorldsPath()) || Files.isSymbolicLink(path)
                    || HytaleServer.get().isShuttingDown()) return CompletableFuture.completedFuture(null);
            boolean fresh=Files.notExists(path,LinkOption.NOFOLLOW_LINKS);
            if (!fresh && !universe.isWorldLoadable(name)) return CompletableFuture.completedFuture(null);
            return universe.getWorldConfigProvider().load(path,name).thenCompose(config->{
                if (HytaleServer.get().isShuttingDown()) return CompletableFuture.completedFuture(null);
                if (!fresh) return valid(config) ? universe.loadWorld(name) : CompletableFuture.completedFuture(null);
                config.setWorldGenProvider(new VoidWorldGenProvider());
                config.setUuid(UUID.randomUUID());
                config.setDisplayName(TITLE);
                config.setPvpEnabled(false);
                config.setSpawningNPC(false);
                config.setTicking(true);
                config.setBlockTicking(true);
                config.setGameMode(GameMode.Adventure);
                config.setSavingConfig(true);
                config.setSaveNewChunks(true);
                config.setCanSaveChunks(true);
                config.markChanged();
                return universe.makeWorld(name,path,config);
            });
        });
        return loading;
    }

    @SuppressWarnings("deprecation")
    static boolean bound(ItemStack cell) {
        return !ItemStack.isEmpty(cell) && cell.getMetadata()!=null && cell.getMetadata().containsKey("LatticePocket");
    }

    @SuppressWarnings("deprecation")
    static String request(Device port,ItemStack cell,SpatialField field,UUID actor) {
        World home=port.grid.world;
        if (NAME.equals(home.getName()) && !isRoomWorld(home)) return "Invalid room world";
        String address=cell.getFromMetadataOrNull(KEY);
        if (bound(cell) && (address==null || cell.getMetadata().containsKey("LatticeSpace"))) return "Invalid room key";
        int requestedMode=port.mode;
        port.swapPending=true;
        open().thenCompose(w->{
            if (w==null || !w.isAlive() || !valid(w.getWorldConfig())) return CompletableFuture.completedFuture("Room world unavailable");
            return CompletableFuture.completedFuture(w).thenComposeAsync(target->
                target.getChunkStore().getStore().getResource(type).start(target,home,port,cell,address,field,actor,requestedMode),w);
        }).whenCompleteAsync((result,error)->{
            port.swapPending=false;
            port.status=error!=null ? "Room unavailable" : result;
        },home);
        return "Opening live room";
    }

    private CompletableFuture<String> start(World world,World home,Device port,ItemStack cell,String address,
                                             SpatialField f,UUID actor,int requestedMode) {
        UUID save=world.getWorldConfig().getUuid();
        Room room;
        if (address==null) {
            while (allocated.contains(next)) next++;
            if (next>=1024*1024) return CompletableFuture.completedFuture("No rooms available");
            room=new Room(UUID.randomUUID(),next,f.width(),f.height(),f.depth(),null);
            allocated.add(next);
        } else {
            try {
                if (!address.startsWith(save+"/")) return CompletableFuture.completedFuture("Room belongs to another save");
                room=rooms.get(UUID.fromString(address.substring(37)));
            } catch (IllegalArgumentException bad) { return CompletableFuture.completedFuture("Invalid room key"); }
            if (room==null) return CompletableFuture.completedFuture("Unknown room");
            if (!room.fits(f)) return CompletableFuture.completedFuture("Room dimensions differ");
        }
        if (!active.add(room.id)) return CompletableFuture.completedFuture("Room busy");
        var field=room.field();
        var walls=new ArrayList<Long>();
        var loads=new ArrayList<CompletableFuture<?>>();
        for (int x=-1;x<=field.width();x+=32)
            for (int z=-1;z<=field.depth();z+=32)
                for (int y=-1;y<=field.height();y+=32)
                    loads.add(world.getChunkStore().getChunkSectionReferenceAtBlockAsync(
                        field.x()+x,field.y()+y,field.z()+z,GetChunkFlags.SET_TICKING));
        // Let the entity spatial index catch up with sections read from disk.
        return CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)).thenComposeAsync(n->{
            var ready=new CompletableFuture<Void>();
            waking.add(new Wake(world.getTick()+3,ready));
            return ready;
        },world).orTimeout(20,TimeUnit.SECONDS).handleAsync((n,error)->{
            try {
                if (error!=null || !home.isAlive() || HytaleServer.get().isShuttingDown()) return "Room unavailable";
                boolean fresh=address==null;
                if (world==home && overlaps(f,field)) return "Cannot exchange a room with itself";
                if (!shell(world,field,fresh,walls)) return "Room boundary unavailable";
                var name=SpatialContents.name(cell);
                var key=fresh ? room.key(cell,save,name) : cell;
                if (!bound(key)) return "Could not bind room";
                var job=new RoomExchange(home,world,port,cell,key,f,field,actor,requestedMode);
                String status=job.run();
                if (job.committed()) {
                    var origin=new Origin(home.getWorldConfig().getUuid(),BlockPos.pack(f.x(),f.y(),f.z()),
                        System.currentTimeMillis(),actor,SpatialTransfer.edge(key),java.util.Objects.toString(name.getRawText(),""));
                    rooms.put(room.id,new Room(room.id,room.index,room.w,room.h,room.d,origin));
                }
                return status;
            } finally {
                active.remove(room.id);
                if (!rooms.containsKey(room.id)) {
                    for (long p:walls) SpatialTransfer.setBlock(world,BlockPos.x(p),BlockPos.y(p),BlockPos.z(p),0);
                    allocated.remove(room.index);
                    next=Math.min(next,room.index);
                }
            }
        },world);
    }

    private static boolean overlaps(SpatialField a,SpatialField b) {
        return a.x()<b.x()+b.width()+1 && b.x()<a.x()+a.width()+1
            && a.y()<b.y()+b.height()+1 && b.y()<a.y()+a.height()+1
            && a.z()<b.z()+b.depth()+1 && b.z()<a.z()+a.depth()+1;
    }

    private static boolean shell(World world,SpatialField f,boolean fresh,ArrayList<Long> built) {
        int id=BlockType.getAssetMap().getIndexOrDefault(WALL,-1);
        if (id<1) return false;
        long wallState=SpatialContents.state(id,0,0);
        for (int x=-1;x<=f.width();x++) for (int z=-1;z<=f.depth();z++) {
            boolean side=x==-1 || z==-1 || x==f.width() || z==f.depth();
            for (int y=-1;y<=f.height();y++) {
                boolean wall=side || y==-1 || y==f.height();
                if (!wall && !fresh) continue;
                int a=f.x()+x,b=f.y()+y,c=f.z()+z;
                var block=Blocks.type(world,a,b,c);
                if (wall && block!=null && WALL.equals(block.getId())) continue;
                if (!fresh || block!=BlockType.EMPTY || Fluids.fluid(world,a,b,c)!=null) return false;
                if (wall) {
                    if (!SpatialTransfer.setBlock(world,a,b,c,wallState)) return false;
                    built.add(BlockPos.pack(a,b,c));
                }
            }
        }
        return true;
    }
}
