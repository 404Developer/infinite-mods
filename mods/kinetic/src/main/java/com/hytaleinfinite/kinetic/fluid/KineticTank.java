package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.steam.BoilerPanel;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One section saves only its share of the liquid, even if part of a tank is unloaded. */
public final class KineticTank implements TankExchange.Host {
    public static final String BLOCK = "Kinetic_Fluid_Tank";
    public static final String CREATIVE = "Kinetic_Creative_Fluid_Tank";
    static final String ID = "KineticTank";
    static ComponentType<ChunkStore, KineticTank> type;
    /** Default volume for callers compiled against earlier builds. */
    public static final int CAPACITY = 8_000;

    public static int capacityPerSection() {
        return KineticSettings.current().tankCapacity();
    }

    /** New water only, net of other withdrawals since the preceding firing step. */
    public static int inflow(FluidPort port) {
        return FluidLookup.identity(port) instanceof TankVolume tank ? tank.inflow() : 0;
    }

    public static void report(FluidPort port, BoilerPanel sample) {
        if (FluidLookup.identity(port) instanceof TankVolume tank) tank.report(sample);
    }

    @Nullable
    public BoilerPanel boiler() {
        return volume == null ? null : volume.boiler;
    }

    public static int sections(FluidPort port) {
        return FluidLookup.identity(port) instanceof TankVolume tank ? tank.width * tank.width * tank.height()
            : port.capacity() / capacityPerSection();
    }

    // Keep the first three saved positions and the original wrench sequence.
    private static final List<String> MODES = List.of("Water", "Lava", "Drain",
        "CrudeOil", "HeavyOil", "Naphtha", "Diesel", "Biofuel", "Steam", "Learn");
    static final int DRAIN = 2;
    private static final int BASIC = 3;
    private static final int LEARN = 9;
    public static final BuilderCodec<KineticTank> CODEC = BuilderCodec.builder(KineticTank.class, KineticTank::new)
        .documentation("One section of a mechanical or creative fluid tank.")
        .append(new KeyedCodec<>("Creative", Codec.BOOLEAN), (t, v) -> t.creative = v, t -> t.creative)
        .documentation("Provides endless fluid or drains a line.").add()
        .append(new KeyedCodec<>("Selection", Codec.INTEGER), (t, v) -> t.selection = Math.clamp(v, 0, MODES.size() - 1), t -> t.selection)
        .documentation("Creative fluid or drain selection.").add()
        .append(new KeyedCodec<>("Sample", Codec.STRING),
            (t, v) -> t.sample = v.isBlank() || v.length() > 128 ? "" : v, t -> t.sample)
        .documentation("A sampled creative supply also accepts incoming fluids.").add()
        .append(new KeyedCodec<>("Covered", Codec.BOOLEAN), (t, v) -> t.covered = v, t -> t.covered)
        .documentation("Whether the shutters cover the windows.").add()
        .append(new KeyedCodec<>("Contents", FluidStore.CODEC), (t, v) -> t.share.set(v.fluid(), v.amount()), t -> t.share)
        .documentation("This section's share of the liquid.").add()
        .append(new KeyedCodec<>("Exchange", TankExchange.CODEC), (t, v) -> t.trays = v, t -> t.trays)
        .documentation("This creative section's container queues.").add()
        .build();

    private static final KeyedCodec<KineticTank> SEALED = new KeyedCodec<>("KineticTankSection", CODEC);

    boolean creative;
    @Nullable TankExchange trays;
    boolean covered;
    int selection;
    String sample = "";
    // Old saves can hold more than the current setting. The volume enforces the live limit.
    final FluidStore share = new FluidStore(KineticSettings.MAX_TANK_CAPACITY);

    // Only valid while loaded. A save or a clone must never copy a link to a live tank.
    long position;
    BlockModule.BlockStateInfo info;
    TankVolume volume;
    int level;

    @Nullable
    public static KineticTank at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    @Nullable
    @Override
    public FluidPort fluidPort(@Nullable Direction side) {
        return volume;
    }

    @Override public boolean isolatedEmptySection() {
        return info != null && volume != null && volume.isolatedEmpty(this) && share.amount() == 0
            && (trays == null || !trays.configured() && trays.contents().isEmpty());
    }

    @Nullable @Override public TankExchange exchange() {
        if (!creative) return null;
        if (trays == null) trays = new TankExchange();
        return trays;
    }

    @Nullable @Override public ItemPort port(@Nullable Direction side) {
        return volume == null ? null : TankExchange.Host.super.port(side);
    }

    /** Expose one port per complete tank. Never tap another section left on the ground. */
    @Nullable
    public static FluidPort cargo(World world, long pos, LongSet frame) {
        var section = at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return section != null && !section.creative && section.volume != null && section.volume.aboard(section, frame)
            ? section.volume : null;
    }

    /** A detached section owns only its saved share. No world port survives a train assembly. */
    @Nullable public static KineticTank lift(World world, long pos) {
        var live = at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return live == null || live.creative || live.volume == null ? null : live.clone();
    }

    public boolean land(World world, long pos) {
        if (creative || volume != null) return false;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var live = at(world, x, y, z);
        if (live == null || live.creative || live.volume == null) return false;
        if (live.share.amount() != 0 && (live.share.amount() != share.amount()
                || !live.share.fluid().equals(share.fluid()))) return false;
        live.restoreShare(this);
        live.volume.reconnect(live);
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    void restoreShare(KineticTank source) {
        covered = source.covered;
        share.set(source.share.fluid(), source.share.amount());
    }

    public FluidPort carriedPort() {
        if (creative || volume != null) throw new IllegalArgumentException("Expected a detached fluid tank");
        return new FluidPort() {
            @Override public int capacity() { return Math.max(share.amount(), capacityPerSection()); }
            @Override public int amount() { return share.amount(); }
            @Override @Nonnull public String fluid() { return share.fluid(); }
            @Override public int insert(@Nonnull String id, int amount, boolean simulate) {
                return share.insert(id, Math.min(amount, capacity() - amount()), simulate);
            }
            @Override public int extract(@Nonnull String id, int amount, boolean simulate) {
                return share.extract(id, amount, simulate);
            }
        };
    }

    public String carriedState() {
        if (covered) return "Covered";
        if (share.amount() == 0) return Blocks.DEFAULT_STATE;
        int cap = Math.max(share.amount(), capacityPerSection());
        int marks = share.amount() == cap ? 8 : Math.min(7, Math.ceilDiv(share.amount() * 8, cap));
        return ("Water".equals(share.fluid()) ? "Fill" : FluidContainers.skin(share.fluid())) + marks;
    }

    /** A broken carriage pays one original shell with this section's saved amount and shutters. */
    public ItemStack sealed() {
        if (creative || volume != null) throw new IllegalArgumentException("Expected a detached fluid tank");
        var shell = new ItemStack(BLOCK);
        if (share.amount() == 0 && !covered) return shell;
        String text = share.amount() == 0 ? "Empty" : FluidContainers.name(share.fluid()) + " · "
            + Format.number(share.amount()) + " mB";
        var label = new ItemDisplayMetadata(shell.getItem().getTranslationMessage(), Message.raw(text + (covered ? " · Covered" : "")));
        return shell.withMetadata(SEALED, this).withMetadata(ItemDisplayMetadata.KEYED_CODEC, label);
    }

    @Nullable public static KineticTank stored(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || !BLOCK.equals(stack.getItemId())) return null;
        var section = stack.getFromMetadataOrNull(SEALED);
        return section == null || section.creative ? null : section;
    }

    /** Positions across an end cap where another whole layer can attach. */
    public long[] layer(Direction side) {
        if (volume == null || volume.width < 2 || side.dy == 0
                || volume.height() >= KineticSettings.current().tankHeight()) return new long[0];
        var face = volume.end(side == Direction.UP);
        return face.contains(this) ? face.stream().mapToLong(c -> c.position).toArray() : new long[0];
    }

    /** The amount saved with this block, independent of its current neighbours. */
    public int storedAmount() {
        return share.amount();
    }

    @Override public boolean awaitingSample() {
        return creative && selection == LEARN && sample.isEmpty();
    }

    String mode() {
        return sample.isEmpty() ? MODES.get(selection) : sample;
    }

    void select(boolean alternate) {
        if (!sample.isEmpty()) {
            sample = "";
            selection = alternate ? BASIC : 0;
            return;
        }
        if (selection == LEARN) selection = alternate ? BASIC : 0;
        else if (alternate && selection == DRAIN) selection = LEARN;
        else if (alternate) selection = selection < BASIC ? BASIC : 0;
        else selection = selection < BASIC ? (selection + 1) % BASIC
            : selection + 1 < LEARN ? selection + 1 : BASIC;
    }

    String state() {
        if (creative) {
            if (awaitingSample()) return "Drain";
            if (sample.isEmpty()) return selection == 0 ? Blocks.DEFAULT_STATE : mode();
            return "Water".equals(sample) ? Blocks.DEFAULT_STATE : FluidContainers.skin(sample);
        }
        BoilerPanel sample = boiler();
        if (sample != null && !sample.wrongFluid() && (level == 0 || "Water".equals(volume.fluid()))) {
            return "Boiler" + sample.pressure() + (covered ? "Covered" : "Water" + level);
        }
        if (covered) return "Covered";
        if (level == 0 || volume == null) {
            return Blocks.DEFAULT_STATE;
        }
        String id = volume.fluid();
        return ("Water".equals(id) ? "Fill" : FluidContainers.skin(id)) + level;
    }

    @Override
    public KineticTank clone() {
        KineticTank copy = new KineticTank();
        copy.creative = creative;
        copy.selection = selection;
        copy.sample = sample;
        if (trays != null) copy.trays = trays.copy();
        copy.covered = covered;
        copy.share.set(share.fluid(), share.amount());
        return copy;
    }
}
