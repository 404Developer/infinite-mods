package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hytaleinfinite.api.world.Fluids;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** A spatial cell owns its volume. Palette IDs are stable asset names rather than
 * runtime indexes. Each decoded volume is sized by the verified field, never the item. */
final class SpatialContents {
    static final KeyedCodec<String> KEY=new KeyedCodec<>("LatticeSpace",Codec.STRING);
    static final KeyedCodec<java.util.UUID> SERIAL=new KeyedCodec<>("LatticeSpaceId",Codec.UUID_STRING);
    private static final int DRY=1, WITH_FLUID=2, WITH_CARGO=3, WITH_DROPS=4, WITH_FILLERS=5, MAX_PALETTE=8192;
    static final int MAX_TEXT=384*1024;
    // Cargo count uses an unsigned short in the portable format. Keep a
    // decompression bound independent of the final compressed item size.
    private static final int MAX_CARGO=65535, MAX_RAW=32*1024*1024;
    final long[] states;
    // Transient exclusion mask for this exchange only. Never encode it in the cell.
    final java.util.BitSet fixed=new java.util.BitSet();
    final LinkedHashMap<Integer,Integer> fillers=new LinkedHashMap<>();
    final java.util.HashMap<Integer,int[]> members=new java.util.HashMap<>();
    int filler(int i) { return fillers.isEmpty() ? 0 : fillers.getOrDefault(i,0); }
    final LinkedHashMap<Integer,SpatialCargo> cargo=new LinkedHashMap<>();
    final ArrayList<SpatialDrops.Drop> drops=new ArrayList<>();
    private int bytesUsed;
    private final boolean live;

    /** The item format and the client packet have bounded lengths. Overflow
     * is a request for a world-backed exchange, never a partial item. */
    static final class NeedsRoom extends IOException {
        private static final long serialVersionUID=1L;
    }

    void add(SpatialDrops.Drop drop) throws IOException {
        if (!live && (drops.size()>=SpatialDrops.LIMIT || (bytesUsed+=drop.pack().length)>MAX_RAW)) throw new NeedsRoom();
        drops.add(drop);
    }

    void add(int index,SpatialCargo contents) throws IOException {
        if (!live && (cargo.size()>=MAX_CARGO || (bytesUsed+=contents.pack().length)>MAX_RAW)) throw new NeedsRoom();
        cargo.put(index,contents);
    }
    SpatialContents(int volume) { this(volume,false); }
    SpatialContents(int volume,boolean live) { this.live=live; states=new long[volume]; }

    void retainPinned(SpatialContents packed) throws IOException {
        SpatialShapes.pin(this,packed);
        for (int i=fixed.nextSetBit(0);i>=0;i=fixed.nextSetBit(i+1)) {
            states[i]=packed.states[i];
            if (packed.filler(i)==0) fillers.remove(i);
            else fillers.put(i,packed.filler(i));
            var old=cargo.remove(i);
            if (!live && old!=null) bytesUsed-=old.pack().length;
            var contents=packed.cargo.get(i);
            if (contents!=null) add(i,contents);
        }
    }

    // Two independent chunk layers share one palette entry and run length.
    // The low word keeps the original block layout so dry cells stay compatible.
    static long state(int block,int turn,int liquid) {
        return ((long)liquid<<32) | ((long)block<<8) | turn;
    }
    static int type(long state) { return (int)state>>>8; }
    static int rotation(long state) { return (int)state&255; }
    static int liquid(long state) { return (int)(state>>>32); }
    static int level(long state) { return liquid(state)&255; }
    static String fluidName(long state) {
        return liquid(state)==0 ? null : Fluid.getAssetMap().getAsset(liquid(state)>>>8).getId();
    }
    static int fluidCode(Fluid fluid,int level) {
        if (fluid==null) return level==0 ? 0 : -1;
        if (fluid==Fluid.EMPTY || fluid.isUnknown() || level<1 || level>15
            || !Fluids.isSource(fluid) && level>fluid.getMaxFluidLevel()) return -1;
        int id=Fluid.getAssetMap().getIndexOrDefault(fluid.getId(),-1);
        return id<0 || id>=1<<23 ? -1 : id<<8|level;
    }

    @SuppressWarnings("deprecation")
    static SpatialContents read(ItemStack cell,SpatialField field) throws IOException {
        var data=cell.getFromMetadataOrNull(KEY);
        if (data==null) {
            if (cell.getMetadata()!=null && cell.getMetadata().containsKey("LatticeSpace"))
                throw new IOException("Unreadable spatial cell");
            return new SpatialContents(field.volume());
        }
        return decode(data,field);
    }

    static SpatialContents decode(String data,SpatialField field) throws IOException {
        var contents=new SpatialContents(field.volume());
        if (data.isEmpty() || data.length()>MAX_TEXT) throw new IOException("Invalid cell");
        var map=BlockType.getAssetMap();
        try (var input=new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(data))))) {
            int format=input.readUnsignedByte();
            if (format<DRY || format>WITH_FILLERS) throw new IOException("Unknown cell version");
            if (input.readUnsignedByte()!=field.width() || input.readUnsignedByte()!=field.height()
                    || input.readUnsignedByte()!=field.depth()) throw new IOException("Cell dimensions differ");
            int size=input.readUnsignedShort();
            if (size<1 || size>MAX_PALETTE || size>contents.states.length) throw new IOException("Invalid palette");
            long[] palette=new long[size];
            boolean[] wide=new boolean[size],pinned=new boolean[size];
            var shapes=new java.util.BitSet();
            for (int i=0;i<size;i++) {
                String name=input.readUTF();
                int turn=input.readUnsignedByte();
                int id=name.isEmpty() ? BlockType.EMPTY_ID : map.getIndexOrDefault(name,-1);
                if (id<0 || id>=1<<23 || turn>=RotationTuple.VALUES.length || !SpatialTransfer.storable(map.getAsset(id)))
                    throw new IOException("Missing or invalid block");
                int code=0;
                if (format>=WITH_FLUID) {
                    String key=input.readUTF();
                    int level=input.readUnsignedByte();
                    var fluid=key.isEmpty() ? null : Fluid.getAssetMap().getAsset(key);
                    if (!key.isEmpty() && (fluid==null || !key.equals(fluid.getId())))
                        throw new IOException("Missing fluid");
                    code=fluidCode(fluid,level);
                    if (code<0) throw new IOException("Invalid fluid level");
                }
                palette[i]=state(id,turn,code);
                pinned[i]=!SpatialTransfer.supported(map.getAsset(id));
                wide[i]=id!=BlockType.EMPTY_ID && SpatialShapes.wide(map.getAsset(id));
            }
            var policy=new java.util.BitSet();
            int appliances=0;
            for (int index=0;index<contents.states.length;) {
                int entry=input.readUnsignedShort(),run=input.readInt();
                if (entry>=size || run<1 || run>contents.states.length-index) throw new IOException("Invalid run");
                if (SpatialCargo.supported(map.getAsset(type(palette[entry])))) appliances+=run;
                if (wide[entry]) shapes.set(index,index+run);
                if (pinned[entry]) policy.set(index,index+run);
                Arrays.fill(contents.states,index,index+run,palette[entry]);
                index+=run;
            }
            int count=format>=WITH_CARGO ? input.readUnsignedShort() : 0;
            if (count>appliances || count>MAX_CARGO) throw new IOException("Missing device data");
            int total=0;
            for (int i=0;i<count;i++) {
                int index=input.readInt(),length=input.readInt();
                if (index<0 || index>=contents.states.length || contents.cargo.containsKey(index)
                    || length<5 || length>MAX_RAW-total) throw new IOException("Invalid cargo");
                var block=map.getAsset(type(contents.states[index]));
                if (!SpatialCargo.supported(block)) throw new IOException("Missing machine");
                var bytes=new byte[length];
                input.readFully(bytes);
                contents.cargo.put(index,SpatialCargo.unpack(bytes,block));
                total+=length;
            }
            contents.bytesUsed=total;
            if (format>=WITH_DROPS) {
                int loose=input.readUnsignedShort();
                if (loose>SpatialDrops.LIMIT) throw new IOException("Too many loose items");
                for (int i=0;i<loose;i++)
                    contents.add(SpatialDrops.Drop.read(input,field,MAX_RAW-contents.bytesUsed));
            }
            if (format>=WITH_FILLERS) {
                int parts=input.readInt();
                if (parts<0 || parts>shapes.cardinality()) throw new IOException("Invalid filler count");
                for (int i=0;i<parts;i++) {
                    int index=input.readInt(),offset=input.readInt();
                    if (index<0 || index>=contents.states.length || !shapes.get(index) || offset==0
                            || contents.cargo.containsKey(index) || contents.fillers.put(index,offset)!=null)
                        throw new IOException("Invalid filler");
                    if (SpatialCargo.supported(map.getAsset(type(contents.states[index])))) appliances--;
                }
            }
            if (appliances!=count) throw new IOException("Missing device data");
            SpatialShapes.check(contents,field,shapes,true);
            contents.fixed.or(policy);
            if (input.read()!=-1) throw new IOException("Trailing cell data");
        }
        return contents;
    }

    String payload(SpatialField field) throws IOException {
        var palette=new LinkedHashMap<Long,Integer>();
        boolean wet=false;
        for (long value:states) {
            wet|=liquid(value)!=0;
            if (!palette.containsKey(value)) {
                if (palette.size()>=MAX_PALETTE) throw new NeedsRoom();
                palette.put(value,palette.size());
            }
        }
        var bytes=new ByteArrayOutputStream();
        try (var out=new DataOutputStream(new DeflaterOutputStream(bytes))) {
            int format=!fillers.isEmpty() ? WITH_FILLERS : !drops.isEmpty() ? WITH_DROPS : !cargo.isEmpty() ? WITH_CARGO : wet ? WITH_FLUID : DRY;
            out.writeByte(format);
            out.writeByte(field.width()); out.writeByte(field.height()); out.writeByte(field.depth());
            out.writeShort(palette.size());
            for (long value:palette.keySet()) {
                int id=type(value);
                out.writeUTF(id==BlockType.EMPTY_ID ? "" : BlockType.getAssetMap().getAsset(id).getId());
                out.writeByte(rotation(value));
                if (format>=WITH_FLUID) {
                    out.writeUTF(liquid(value)==0 ? "" : fluidName(value));
                    out.writeByte(level(value));
                }
            }
            for (int i=0;i<states.length;) {
                long v=states[i];
                int j=i+1;
                while (j<states.length && states[j]==v) j++;
                out.writeShort(palette.get(v));
                out.writeInt(j-i);
                i=j;
            }
            if (format>=WITH_CARGO) {
                out.writeShort(cargo.size());
                for (var entry:cargo.entrySet()) {
                    byte[] data=entry.getValue().pack();
                    out.writeInt(entry.getKey());
                    out.writeInt(data.length);
                    out.write(data);
                }
            }
            if (format>=WITH_DROPS) {
                out.writeShort(drops.size());
                for (var drop:drops) drop.write(out);
            }
            if (format>=WITH_FILLERS) {
                out.writeInt(fillers.size());
                for (var e:fillers.entrySet()) {
                    out.writeInt(e.getKey());
                    out.writeInt(e.getValue());
                }
            }
        }
        String payload=Base64.getEncoder().encodeToString(bytes.toByteArray());
        if (payload.length()>MAX_TEXT) throw new NeedsRoom();
        return payload;
    }

    static Message name(ItemStack cell) {
        var display=cell.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        return display!=null && display.getName()!=null ? display.getName() : cell.getItem().getTranslationMessage();
    }

    ItemStack encode(ItemStack cell,SpatialField field) throws IOException {
        String payload=payload(field);
        int blocks=0,wet=0;
        for (long value:states) {
            if (type(value)!=BlockType.EMPTY_ID) blocks++;
            if (liquid(value)!=0) wet++;
        }
        // Emptying the field changes the payload, never the identity. Give
        // older carried cells an identity on the next successful exchange.
        var id=cell.getFromMetadataOrNull(SERIAL);
        if (id==null) id=java.util.UUID.randomUUID();
        String serial=id.toString().substring(0,13).toUpperCase(java.util.Locale.ROOT);
        var desc=Message.raw("Cell #"+serial+"\n"+field.width()+" × "+field.height()+" × "+field.depth()+"   /   "+blocks+" blocks"+(wet==0 ? "" : "   /   "+wet+" fluid spaces")
            +(drops.isEmpty() ? "" : "   /   "+drops.size()+" loose stacks"));
        var out=cell.withMetadata(KEY,payload).withMetadata(SERIAL,id).withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(name(cell),desc));
        if (!id.equals(out.getFromMetadataOrNull(SERIAL)) || !payload.equals(out.getFromMetadataOrNull(KEY))) throw new IOException("Cell could not hold the field");
        return out;
    }
}
