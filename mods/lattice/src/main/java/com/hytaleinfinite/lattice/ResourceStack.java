package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import java.util.Objects;
import org.bson.BsonDocument;
import org.bson.BsonInt64;
import org.bson.BsonString;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;
import org.bson.json.JsonMode;
import org.bson.json.JsonWriterSettings;

/** An exact item or fluid key with a separate signed count (mB for liquids).
 * Unknown types retain their original document for a later load. They cannot
 * be used to supply stock or substituted with a different known key. */
public final class ResourceStack {
    /** Stable storage names and wire values. Changing enum order never changes
     * a saved world or a partner mod's byte stream. */
    public enum Type {
        ITEM("Item",1), FLUID("Fluid",2);

        private final String name;
        private final byte code;
        Type(String name,int code) { this.name=name; this.code=(byte)code; }

        public BsonString tag() { return new BsonString(name); }
        public String json() { return "\""+name+"\""; }
        public byte wire() { return code; }
        public static Type fromTag(BsonString key) {
            for (var type:values()) if (type.name.equals(key.getValue())) return type;
            throw new IllegalArgumentException("Unknown resource type: "+key.getValue());
        }
        public static Type fromJson(String json) {
            try (var reader=new org.bson.json.JsonReader(json)) {
                return fromTag(new BsonString(reader.readString()));
            }
        }
        public static Type fromWire(byte code) {
            for (var type:values()) if (type.code==code) return type;
            throw new IllegalArgumentException("Unknown resource code: "+Byte.toUnsignedInt(code));
        }
    }

    static final KeyedCodec<BsonDocument> WRAPPED=new KeyedCodec<>("LatticeDisplayKey",Codec.BSON_DOCUMENT);
    private static final JsonWriterSettings JSON=JsonWriterSettings.builder().outputMode(JsonMode.EXTENDED).build();
    private static final int MAX_BYTES=1<<20;
    private final ItemStack item;
    private final String fluid;
    private final long amount;
    private final BsonDocument extra;
    private final BsonDocument missing;

    private ResourceStack(ItemStack item,String fluid,long amount,BsonDocument extra,BsonDocument missing) {
        this.item=item;
        this.fluid=fluid;
        this.amount=amount;
        this.extra=extra;
        this.missing=missing;
    }

    public static ResourceStack item(ItemStack key,long count) {
        if (!IndexEntry.known(key) || IndexEntry.marker(key.getItemId()) || FluidParcel.fluid(key)!=null)
            throw new IllegalArgumentException("Expected an item");
        var result=new ResourceStack(key.getQuantity()==1 ? key : key.withQuantity(1),null,count,null,null);
        try {
            ResourceItems.check(result.item);
            return result;
        } catch (RuntimeException invalidContents) {
            return new ResourceStack(null,null,count,null,result.save());
        }
    }

    static ResourceStack target(ItemStack key,String liquid,long amount) {
        if (liquid==null && IndexEntry.known(key)) return item(key,amount);
        if (liquid!=null && FluidContainers.supported(liquid)) return fluid(liquid,amount);
        var original=new ResourceStack(liquid==null ? key : null,liquid,amount,null,null);
        return new ResourceStack(null,null,amount,null,original.save());
    }

    public static ResourceStack fluid(String id,long volume) { return fluid(id,null,volume); }

    /** Extra liquid attributes travel with the key. Plain tanks reject tagged fluids. */
    public static ResourceStack fluid(String id,BsonDocument attributes,long volume) {
        if (id==null || !FluidContainers.supported(id)) throw new IllegalArgumentException("Unknown liquid");
        var data=attributes==null || attributes.isEmpty() ? null : attributes.clone();
        return new ResourceStack(null,id,volume,data,null);
    }

    public ItemStack item() { return item; }
    public String fluid() { return fluid; }
    public long amount() { return amount; }
    public boolean available() { return missing==null; }
    public boolean taggedFluid() { return extra!=null; }
    public BsonDocument attributes() { return extra==null ? new BsonDocument() : extra.clone(); }
    public boolean damaged() { return wear()>0; }
    public boolean sameKey(ResourceStack other) {
        return other!=null && Objects.equals(item,other.item) && Objects.equals(fluid,other.fluid)
            && Objects.equals(extra,other.extra) && Objects.equals(missing,other.missing);
    }

    public ResourceStack withAmount(long next) {
        if (next==amount) return this;
        if (!available()) throw new IllegalStateException("Cannot edit an unknown resource");
        return new ResourceStack(item,fluid,next,extra,null);
    }

    @Override public boolean equals(Object other) {
        return other instanceof ResourceStack that && amount==that.amount && sameKey(that);
    }
    @Override public int hashCode() { return Objects.hash(item,fluid,extra,amount,missing); }

    /** Null for an unavailable entry. Preserve the original data in that case. */
    public Type type() { return !available() ? null : item==null ? Type.FLUID : Type.ITEM; }
    public boolean hasAttributes() {
        return extra!=null || item!=null && !item.equals(new ItemStack(item.getItemId()));
    }
    public double maximumWear() { return item==null ? 0 : ToolWear.of(item).maximum(); }
    public double wear() { return item==null ? 0 : ToolWear.of(item).used(); }
    public boolean matches(ResourceStack sample,int threshold) {
        if (!available() || sample==null || !sample.available()) return false;
        return item==null || sample.item==null ? sameKey(sample) : CellRules.similar(item,sample.item,threshold);
    }

    /** A resource identity contains no count. Unknown keys are round-tripped
     * as supplied, without inventing a type or silently substituting a key. */
    public BsonDocument saveKey() {
        if (missing!=null) return missing.clone();
        return encode(new BsonDocument("Type",type().tag()));
    }

    private BsonDocument encode(BsonDocument data) {
        if (item!=null) data.put("Key",ResourceItems.save(item));
        else {
            data.put("Key",new BsonString(fluid));
            if (extra!=null) data.put("Attributes",extra.clone());
        }
        return data;
    }

    public static ResourceStack readKey(BsonDocument data) {
        var key=read(data.clone().append("Amount",new BsonInt64(0)));
        return key.available() ? key : new ResourceStack(null,null,0,null,data.clone());
    }

    public String keyJson() { return saveKey().toJson(JSON); }
    public static ResourceStack keyFromJson(String json) { return readKey(BsonDocument.parse(json)); }

    public BsonDocument save() {
        if (missing!=null) return missing.clone();
        return encode(new BsonDocument("Type",type().tag()).append("Amount",new BsonInt64(amount)));
    }

    public static ResourceStack read(BsonDocument data) {
        Objects.requireNonNull(data);
        long count=0;
        try {
            var quantity=data.get("Amount");
            if (quantity!=null && (quantity.isInt32() || quantity.isInt64())) {
                count=quantity.asNumber().longValue();
                var type=Type.fromTag(data.getString("Type"));
                if (type==Type.ITEM) {
                    var stack=ResourceItems.read(data.getDocument("Key"));
                    if (!IndexEntry.marker(stack.getItemId()) && stack.getQuantity()==1 && FluidParcel.fluid(stack)==null)
                        return new ResourceStack(stack,null,count,null,null);
                } else if (type==Type.FLUID) {
                    return fluid(data.getString("Key").getValue(),data.getDocument("Attributes",null),count);
                }
            }
        } catch (RuntimeException unavailable) {
            // A missing codec or asset may become available after the next pack update.
        }
        return new ResourceStack(null,null,count,null,data.clone());
    }

    public String json() { return save().toJson(JSON); }
    public static ResourceStack fromJson(String json) { return read(BsonDocument.parse(json)); }

    /** The ordered JSON format preserves null slots, signed amounts and
     * the original documents for add-ons that are currently unavailable. */
    public static String listJson(java.util.List<ResourceStack> values) {
        var entries=new java.util.StringJoiner(",","[","]");
        for (var value:values) entries.add(value==null ? "null" : value.json());
        return entries.toString();
    }

    public static java.util.List<ResourceStack> listFromJson(String json) {
        var values=org.bson.BsonArray.parse(json);
        var entries=new java.util.ArrayList<ResourceStack>(values.size());
        for (var value:values) entries.add(value.isNull() ? null : read(value.asDocument()));
        return java.util.Collections.unmodifiableList(entries);
    }

    /** Machine-readable identity remains in save(). This diagnostic describes
     * why the entry cannot currently be used as a supply. */
    public String issue() {
        if (available()) return "";
        var type=missing.get("Type");
        if (type==null) return "Missing resource type";
        if (!type.isString()) return "Invalid resource type";
        var id=type.asString().getValue();
        if (!id.equals(Type.ITEM.name) && !id.equals(Type.FLUID.name)) return "Unknown resource type "+id;
        var key=missing.get("Key");
        if (key==null) return "Missing "+id+" key";
        if (key.isDocument() && id.equals(Type.ITEM.name)) {
            var problem=ResourceItems.issue(ResourceItems.read(key.asDocument()));
            if (!problem.isEmpty()) return problem;
            key=key.asDocument().get("Id");
        }
        return "Unavailable "+id+" key"+(key!=null && key.isString() ? " "+key.asString().getValue() : "");
    }

    public byte[] bytes() {
        var buffer=new RawBsonDocument(save(),new BsonDocumentCodec()).getByteBuffer();
        try {
            if (buffer.remaining()>MAX_BYTES) throw new IllegalArgumentException("Resource too large");
            var out=new byte[buffer.remaining()];
            buffer.get(out);
            return out;
        } finally { buffer.release(); }
    }

    public static ResourceStack fromBytes(byte[] bytes) {
        if (bytes.length<5 || bytes.length>MAX_BYTES ||
                java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt()!=bytes.length)
            throw new IllegalArgumentException("Invalid resource length");
        return read(new RawBsonDocument(bytes).decode(new BsonDocumentCodec()));
    }

    /** A single non-storable display token, also valid for a zero-count key. */
    public ItemStack wrap() {
        return new ItemStack(available() ? IndexEntry.ENTRY : IndexEntry.MISSING).withMetadata(WRAPPED,save());
    }

    public static ResourceStack unwrap(ItemStack token) {
        if (ItemStack.isEmpty(token) || !IndexEntry.marker(token.getItemId())) return null;
        var saved=token.getFromMetadataOrNull(WRAPPED);
        return saved==null ? null : read(saved);
    }
}
