package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** Each wheel owns one hook, including its whole trip to the next wheel. Stations own a separate tray. */
public final class ChainNode implements Component<ChunkStore> {
    static final String ID = "KineticChainConveyor";
    static final int WHEEL = 0, JUNCTION = 1, STATION = 2;
    static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    static ComponentType<ChunkStore, ChainNode> type;
    public static final BuilderCodec<ChainNode> CODEC = BuilderCodec.builder(ChainNode.class, ChainNode::new)
        .documentation("Overhead routing wheel or hanging freight station.")
        .append(new KeyedCodec<>("Kind", Codec.INTEGER), (c, v) -> c.kind = Math.clamp(v, 0, STATION), c -> c.kind)
        .documentation("Wheel, junction or station.").add()
        .append(new KeyedCodec<>("North", Codec.LONG), (c, v) -> c.setLink(0, v), c -> c.links[0])
        .documentation("Signed span identity to the north.").add()
        .append(new KeyedCodec<>("East", Codec.LONG), (c, v) -> c.setLink(1, v), c -> c.links[1])
        .documentation("Signed span identity to the east.").add()
        .append(new KeyedCodec<>("South", Codec.LONG), (c, v) -> c.setLink(2, v), c -> c.links[2])
        .documentation("Signed span identity to the south.").add()
        .append(new KeyedCodec<>("West", Codec.LONG), (c, v) -> c.setLink(3, v), c -> c.links[3])
        .documentation("Signed span identity to the west.").add()
        .append(new KeyedCodec<>("Branch", Codec.INTEGER), (c, v) -> c.branch = Math.clamp(v, -1, 3), c -> c.branch)
        .documentation("Chosen exit from a junction, or -1 for automatic routing.").add()
        .append(new KeyedCodec<>("Sending", Codec.BOOLEAN), (c, v) -> c.sending = v, c -> c.sending)
        .documentation("Whether the tray loads hooks.").add()
        .append(new KeyedCodec<>("Loose", Codec.BOOLEAN), (c, v) -> c.loose = v, c -> c.loose)
        .documentation("Use ordinary items instead of sealed parcels.").add()
        .append(new KeyedCodec<>("Address", Codec.INTEGER), (c, v) -> c.address = Math.clamp(v, 1, 16), c -> c.address)
        .documentation("Station address or destination of cargo on a wheel.").add()
        .append(new KeyedCodec<>("MailName", Codec.STRING), (c, value) -> c.mailName = Parcel.clean(value), c -> c.mailName)
        .documentation("Optional text address. Empty preserves the numbered route.").add()
        .append(new KeyedCodec<>("Cargo", ItemStack.CODEC),
            (c, v) -> c.cargo = ItemStack.isEmpty(v) ? null : v, c -> c.cargo)
        .documentation("The complete stack including its label, inventory, metadata and wear.").add()
        .append(new KeyedCodec<>("Exit", Codec.INTEGER), (c, v) -> c.exit = Math.clamp(v, -1, 3), c -> c.exit)
        .documentation("Span in use, or -1 on a wheel.").add()
        .append(new KeyedCodec<>("Travel", Codec.DOUBLE),
            (c, v) -> c.distance = Double.isFinite(v) ? Math.clamp(v, 0, ChainConveyors.RANGE) : 0, c -> c.distance)
        .documentation("Blocks already travelled from the owning wheel.").add()
        .append(new KeyedCodec<>("Stroke", Codec.INTEGER), (c, v) -> c.stroke = Math.clamp(v, 0, ChainLine.STROKE), c -> c.stroke)
        .documentation("Ticks remaining before the tray can make another transfer.").add()
        .append(new KeyedCodec<>("Transfers", Codec.LONG), (c, v) -> c.transfers = Math.max(0, v), c -> c.transfers)
        .documentation("Loads handed over at this point.").add()
        .build();

    int kind;
    final long[] links = new long[4];
    int branch = -1;
    boolean sending;
    boolean loose;
    int address = 1;
    String mailName = "";
    ItemStack cargo;
    int exit = -1;
    double distance;
    long transfers;
    int stroke;

    // The rest is rebuilt from the loaded world. None of the displays can produce an item.
    float rpm;
    String status = "Idle";
    final ChainDisplays visuals = new ChainDisplays();

    @Nullable
    public static ChainNode at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public boolean station() { return kind == STATION; }
    public boolean sending() { return sending; }
    public boolean loose() { return loose; }
    public int address() { return mailName.isEmpty() ? address : 0; }
    public String destination() { return mailName.isEmpty() ? Integer.toString(address) : mailName; }

    public void address(String name) {
        name = Parcel.clean(name);
        if (name.isEmpty()) return;
        int n = Parcel.number(name);
        address = Math.max(1, n);
        mailName = n == 0 ? name : "";
    }
    @Nullable public ItemStack cargo() { return cargo; }
    public double distance() { return distance; }
    public long transfers() { return transfers; }
    public float rpm() { return rpm; }
    public String status() { return status; }
    @Nullable public Direction branch() { return branch < 0 ? null : SIDES[branch]; }
    @Nullable public Direction exit() { return exit < 0 ? null : SIDES[exit]; }

    public int connections() {
        int count = 0;
        for (long link : links) {
            if (link != 0) count++;
        }
        return count;
    }

    boolean full() { return connections() >= (kind == JUNCTION ? 4 : 2); }

    // A pair stores opposite tokens. Only the positive end can refund the spool.
    // The six low bits encode the length in blocks so stale halves can be located on reload.
    private void setLink(int side, long link) {
        int length = (int) (Math.abs(link) & 63);
        if (length >= 2 && length <= ChainConveyors.RANGE) links[side] = link;
    }

    int length(int side) { return (int) (Math.abs(links[side]) & 63); }

    long other(long pos, int side) {
        return BlockPos.offset(pos, SIDES[side].dx * length(side), 0, SIDES[side].dz * length(side));
    }

    void detach(int side) {
        links[side] = 0;
        if (exit == side) dock();
        if (branch == side) branch = -1;
    }

    void dock() {
        exit = -1;
        distance = 0;
    }

    @Nullable
    ItemStack take() {
        var held = cargo;
        cargo = null;
        dock();
        return held;
    }

    /** A sealed box keeps its own destination. The station setting addresses ordinary loads. */
    String destination(ItemStack item) {
        return Parcel.box(item) ? Parcel.destination(item) : destination();
    }

    static boolean accepts(ItemStack item, boolean loose) {
        if (ItemStack.isEmpty(item) || !item.isValid() || item.getItem() == null) return false;
        return loose ? !Parcel.box(item) && item.getQuantity() > 0
            && item.getQuantity() <= item.getItem().getMaxStack() : !Parcel.contents(item).isEmpty();
    }

    List<ItemStack> contents() {
        List<ItemStack> out = new ArrayList<>();
        if (cargo != null) out.add(cargo);
        int spools = 0;
        for (long link : links) {
            if (link > 0) spools++;
        }
        if (spools != 0) out.add(new ItemStack(ChainConveyors.SPOOL, spools));
        return out;
    }

    @Override
    public ChainNode clone() {
        ChainNode copy = new ChainNode();
        copy.kind = kind;
        System.arraycopy(links, 0, copy.links, 0, links.length);
        copy.branch = branch;
        copy.sending = sending;
        copy.loose = loose;
        copy.address = address;
        copy.mailName = mailName;
        copy.cargo = cargo;
        copy.exit = exit;
        copy.distance = distance;
        copy.transfers = transfers;
        copy.stroke = stroke;
        return copy;
    }
}
