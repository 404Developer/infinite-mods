package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.bson.BsonDocument;

/** Register once during plug-in setup, before worlds open. IDs must belong
 * to the add-on. Registrations last for the life of the server. */
public final class LatticeAddons {
    private LatticeAddons() {}
    private static final System.Logger LOG=System.getLogger(LatticeAddons.class.getName());
    private static final KeyedCodec<BsonDocument> PAYLOAD=new KeyedCodec<>("LatticeResource",Codec.BSON_DOCUMENT);
    static void setup() { ItemMetadataValidation.registerCodec(PAYLOAD); }

    /** Fresh on each call. Use only during the callback on this world thread. */
    public record Node(World world,Device device,int x,int y,int z,Direction face) {
        private Node(Device d) {
            this(d.grid.world,d,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),d.face);
        }
        public NetworkView network() { return device.network(); }
    }
    /** Optional network service supplied by a registered block. CELL_RACK
     * exposes ten native cell bays. PATTERN_PROVIDER advertises nine installed
     * patterns and accepts returns, including recipes from registerPattern.
     * Device.bays() is saved with the block. Call Device.changed() after edits. */
    public enum MachineRole { DEVICE, CELL_RACK, PATTERN_PROVIDER }
    @FunctionalInterface public interface Machine { void step(Node node); }
    @FunctionalInterface public interface Upgrade { void step(Node host,int installed); }

    /** Sample the sender once, then deliver independent copies to receivers.
     * The sample is state, never a consumable delivery. Null means no update.
     * No mutable world object crosses a dimension boundary. */
    public interface Tunnel {
        byte[] sample(Node input);
        void receive(Node output,byte[] sample);
    }
    /** Exact ordered process inputs and outputs. Natively supported quantities,
     * tags and fluid parcels use the ordinary provider and job machinery. */
    public record Pattern(List<ItemStack> inputs,List<ItemStack> outputs) {
        public Pattern { inputs=List.copyOf(inputs); outputs=List.copyOf(outputs); }
    }

    record Media(int kib,int upkeep,boolean liquid) {}
    record Member(boolean channel,int idle,int slots,MachineRole role,Machine work) {}
    record Card(Set<String> hosts,int max,Upgrade effect) {}
    private static final Map<String,Media> CELLS=new ConcurrentHashMap<>();
    private static final Map<String,Member> MEMBERS=new ConcurrentHashMap<>();
    private static final Map<String,Card> CARDS=new ConcurrentHashMap<>();
    private static final Map<String,Tunnel> LINKS=new ConcurrentHashMap<>();
    private static final Map<String,String> ATTUNEMENT=new ConcurrentHashMap<>();
    private static final Map<String,Function<ItemStack,Pattern>> PATTERNS=new ConcurrentHashMap<>();
    private static final Map<String,ResourceKind<?>> RESOURCES=new ConcurrentHashMap<>();

    private static String key(String id) {
        if (id==null || !id.matches("[A-Za-z][A-Za-z0-9_.-]{1,127}") || id.startsWith("Lattice_"))
            throw new IllegalArgumentException("Use an add-on ID");
        return id;
    }
    private static <T> void put(Map<String,T> map,String id,T value) {
        if (map.putIfAbsent(key(id),Objects.requireNonNull(value))!=null)
            throw new IllegalArgumentException("Already registered "+id);
    }
    /** Give a single, non-stackable cartridge a byte budget and a rack
     * charge in E per power step. Data stays on the physical item. */
    public static void registerCell(String item,int kib,int upkeep,boolean liquid) {
        if (kib<1 || kib>65536 || upkeep<0 || upkeep>100000) throw new IllegalArgumentException("Cell rating");
        put(CELLS,item,new Media(kib,upkeep,liquid));
    }
    /** Add a LatticeDevice component with this exact Kind to a block asset.
     * The ordinary grid supplies channel allocation, power and lifecycle. */
    public static void registerMachine(String kind,boolean channel,int idlePerStep,int upgradeSlots,Machine work) {
        registerMachine(kind,channel,idlePerStep,upgradeSlots,MachineRole.DEVICE,work);
    }
    /** idlePerStep sets the device's base draw. Cells in an online rack
     * consume their own upkeep in addition to this amount. */
    public static void registerMachine(String kind,boolean channel,int idlePerStep,int upgradeSlots,MachineRole role,Machine work) {
        if (!key(kind).contains("_") || idlePerStep<0 || idlePerStep>100000 || upgradeSlots<0 || upgradeSlots>5)
            throw new IllegalArgumentException("Machine rating");
        put(MEMBERS,kind,new Member(channel,idlePerStep,upgradeSlots,Objects.requireNonNull(role),Objects.requireNonNull(work)));
    }
    public static void registerUpgrade(String item,Set<String> machines,int maximum,Upgrade effect) {
        if (machines.isEmpty() || maximum<1 || maximum>5) throw new IllegalArgumentException("Upgrade hosts or count");
        put(CARDS,item,new Card(Set.copyOf(machines),maximum,Objects.requireNonNull(effect)));
    }
    /** Attune any native tunnel with one of these items. Another add-on
     * may also supply its own block with the registered tunnel Kind. */
    public static synchronized void registerTunnel(String kind,Set<String> samples,Tunnel handler) {
        if (!key(kind).endsWith("_Tunnel") || Tuning.MEDIA.contains(kind) || samples.isEmpty())
            throw new IllegalArgumentException("Provide a new tunnel medium and attunement items");
        var items=Set.copyOf(samples);
        for (var item:items) if (ATTUNEMENT.containsKey(key(item))) throw new IllegalArgumentException("Already tuned "+item);
        put(LINKS,kind,handler);
        for (var item:items) ATTUNEMENT.put(item,kind);
    }
    /** Decoders should be deterministic and return null for invalid data. */
    public static void registerPattern(String item,Function<ItemStack,Pattern> decoder) { put(PATTERNS,item,decoder); }

    /** One dedicated native item per resource family keeps terminals, cells,
     * buses and recipes compatible. The payload defines the exact variant. */
    public static final class ResourceKind<T> {
        private final String item;
        private final Codec<T> codec;
        private ResourceKind(String item,Codec<T> codec) { this.item=item; this.codec=codec; }
        public String itemId() { return item; }
        public ResourceStack stack(T key,long amount) {
            var data=new BsonDocument("Key",codec.encode(Objects.requireNonNull(key),new ExtraInfo()));
            return ResourceStack.item(new ItemStack(item).withMetadata(PAYLOAD,data),amount);
        }
        public T read(ResourceStack stack) {
            if (stack==null || !stack.available() || stack.item()==null || !item.equals(stack.item().getItemId())) return null;
            var data=stack.item().getFromMetadataOrNull(PAYLOAD);
            if (data==null || !data.containsKey("Key")) return null;
            return codec.decode(data.get("Key"),new ExtraInfo());
        }
    }
    public static <T> ResourceKind<T> registerResource(String item,Codec<T> codec) {
        var type=new ResourceKind<>(item,Objects.requireNonNull(codec));
        put(RESOURCES,item,type);
        return type;
    }
    public static ResourceKind<?> resource(String item) { return RESOURCES.get(item); }
    static Media media(String id) { return CELLS.get(id); }
    static Member member(String kind) { return MEMBERS.get(kind); }
    static boolean hasRole(String kind,MachineRole role) {
        if (MEMBERS.isEmpty()) return false;
        var member=MEMBERS.get(kind);
        return member!=null && member.role==role;
    }
    static Card upgrade(String id) { return CARDS.get(id); }
    static String tuning(String item) { return ATTUNEMENT.get(item); }
    static boolean medium(String id) { return Tuning.MEDIA.contains(id) || LINKS.containsKey(id); }
    static boolean pattern(String item) { return PATTERNS.containsKey(item); }
    static ProcessSheet decode(ItemStack stack) {
        var decoder=PATTERNS.get(stack.getItemId());
        if (decoder==null) return null;
        try {
            var details=decoder.apply(stack);
            if (details==null) return null;
            var nativeSheet=ProcessSheet.encode(details.inputs(),details.outputs());
            return nativeSheet==null ? null : ProcessSheet.read(nativeSheet);
        } catch (RuntimeException invalid) { return null; }
    }

    static void step(Device d) {
        var member=member(d.kind);
        if (member==null && CARDS.isEmpty()) return;
        try {
            if (member!=null) {
                member.work.step(new Node(d));
                if ("Extension error".equals(d.status)) d.status="";
            }
            if (CARDS.isEmpty() || !d.online()) return;
            var counts=d.extensionCards();
            if (counts.isEmpty()) return;
            for (var entry:counts.entrySet()) {
                if (!d.online()) return;
                var card=upgrade(entry.getKey());
                if (card!=null && card.hosts.contains(d.kind))
                    card.effect.step(new Node(d),Math.min(card.max,entry.getValue()));
            }
        } catch (RuntimeException failure) { fault(d,failure); }
    }
    static byte[] sample(Device d) {
        var port=LINKS.get(d.medium());
        if (port==null || d.mode!=0) return null;
        try {
            byte[] data=port.sample(new Node(d));
            if (data!=null && data.length>65536) throw new IllegalArgumentException("Tunnel sample exceeds 64 KiB");
            return data==null ? null : data.clone();
        } catch (RuntimeException failure) { fault(d,failure); return null; }
    }
    static void deliver(Device d,byte[] data) {
        if (data==null) return;
        var port=LINKS.get(d.medium());
        if (port==null || d.mode!=1) return;
        try { port.receive(new Node(d),data.clone()); }
        catch (RuntimeException failure) { fault(d,failure); }
    }
    private static void fault(Device d,RuntimeException failure) {
        d.status="Extension error";
        LOG.log(System.Logger.Level.WARNING,"Lattice add-on on "+d.kind+" at "+d.pos,failure);
    }
}
