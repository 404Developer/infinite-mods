package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.item.Worktop;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.workshop.DepotTools;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A single supply stack, separate from the work on the belt or depot within reach. */
public final class Deployer implements Component<ChunkStore>, ItemPorts, ItemPort, MachineOwners.Machine {
    public static final String BLOCK = "Kinetic_Deployer";
    static final short OUTPUT_SLOTS = 10;
    static final String ID = "KineticDeployer";
    static ComponentType<ChunkStore, Deployer> type;
    public static final BuilderCodec<Deployer> CODEC = BuilderCodec.builder(Deployer.class, Deployer::new)
        .append(new KeyedCodec<>("Hand", ItemStack.CODEC), (d, s) -> d.hand = ItemStack.isEmpty(s) ? null : s, d -> d.hand)
        .documentation("The ingredients or tool held by the arm.").add()
        .append(new KeyedCodec<>("Supply", Codec.STRING), (d, v) -> d.supply = v, d -> d.supply)
        .documentation("Restrict incoming supplies to a sample, without storing that sample as an item.").add()
        .append(new KeyedCodec<>("SupplyRule", HandlingFilter.CODEC), (d, v) -> d.rule = v, d -> d.rule)
        .documentation("Copied item list or attribute rule for the supply slot.").add()
        .append(new KeyedCodec<>("Returns", SimpleItemContainer.CODEC), (d, v) -> Containers.copy(v, d.returns), d -> d.returns)
        .documentation("Products collected by this hand, separate from its feed slot.").add()
        .append(new KeyedCodec<>("Punch", Codec.BOOLEAN), (d, v) -> d.punch = v, d -> d.punch)
        .documentation("Strike with a tool or weapon instead of applying items.").add()
        .append(new KeyedCodec<>("Mounted", MobileTool.CODEC), (d, v) -> d.head = v, d -> d.head)
        .documentation("Remembers a completed stroke until the platform leaves this stop.").add()
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (d, v) -> d.owner = v, d -> d.owner)
        .documentation("The player who placed this hand, used for terrain permission checks.").add().build();

    private final SimpleItemContainer returns = new SimpleItemContainer(OUTPUT_SLOTS);
    final ContainerPort output = ContainerPort.of(returns);
    @Nullable private ItemStack hand;
    private String supply = "";
    @Nullable private HandlingFilter rule;
    // Nothing has been taken until contact. An interrupted stroke can restart safely after a reload.
    @Nullable SequencedAssembly.Application pending;
    @Nullable DeployerUse action;
    @Nullable Direction aiming;
    @Nullable DeployerStrike blow;
    @Nullable String checkedStroke;
    long reviewAfter;
    private boolean retired;
    private MobileTool head = new MobileTool();
    private boolean punch;
    @Nullable UUID owner;
    @Nullable UUID served;
    @Nullable String blocked;

    @Override @Nullable public UUID owner() { return owner; }
    @Override public void bind(UUID builder) { if (owner == null) owner = builder; }

    MobileTool work() { return head; }

    static Deployer carrying(MobileTool tool) {
        var arm = new Deployer();
        arm.owner = tool.operator();
        arm.head = tool;
        return arm;
    }

    public MobileTool mounted() { return head.hand(this); }

    /** Move the hand and output slots together. A pending action belongs to the original target. */
    public boolean install(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var next = at(world, x, y, z);
        if (next == null || !next.contents().isEmpty() && !StorageTransfer.moving(world, pos)) return false;
        // Consecutive identical blocks can exchange cells without a block write.
        next.returns.clear();
        copyInto(next);
        next.retired = false;
        next.cancel();
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    public boolean punching() { return punch; }

    public boolean idleStock() {
        return !retired && hand == null && returns.isEmpty() && action == null && pending == null && blow == null;
    }

    void switchMode() {
        cancel();
        punch = !punch;
        reviewAfter = 0;
    }

    void wear() {
        if (hand != null && hand.getMaxDurability() > 0) {
            hand = hand.withDurability(Math.max(0, hand.getDurability() - 1));
        }
    }

    boolean usable(ItemStack stack) {
        return usable(stack, punch);
    }

    private static boolean usable(ItemStack stack, boolean striking) {
        return striking ? DeployerStrike.accepts(stack) : SequencedAssembly.accepts(stack) || DeployerUse.accepts(stack);
    }

    void cancel() {
        action = null;
        pending = null;
        blow = null;
        aiming = null;
        blocked = null;
    }

    @Nullable public HandlingFilter supplyRule() { return rule; }

    public String supply() {
        return supply;
    }

    boolean select(@Nullable ItemStack sample) {
        return configure(sample, punch);
    }

    /** Validate against the requested mode before cancelling an in-progress action. */
    public boolean configure(@Nullable ItemStack sample, boolean striking) {
        var card = RoutingTools.card(sample) ? HandlingFilter.read(sample) : null;
        if (card != null ? !card.ready() : !ItemStack.isEmpty(sample) && !usable(sample, striking)) return false;
        if (punch != striking) switchMode();
        rule = card;
        supply = card != null ? card.describe() : ItemStack.isEmpty(sample) ? "" : sample.getItemId();
        return true;
    }

    private boolean matches(ItemStack stack) {
        return rule != null ? rule.accepts(stack) : supply.isEmpty() || supply.equals(stack.getItemId());
    }

    /** Pause on ten occupied stacks, even if another copy could merge into one of them. */
    boolean returnsFull() {
        for (short i = 0; i < OUTPUT_SLOTS; i++) {
            if (ItemStack.isEmpty(returns.getItemStack(i))) return false;
        }
        return true;
    }

    boolean excluded() { return hand != null && !matches(hand); }

    void wearCloth() {
        var worn = DepotTools.worn(hand);
        hand = ItemStack.isEmpty(worn) ? null : worn;
    }

    void consumeOne() {
        hand = hand.getQuantity() == 1 ? null : hand.withQuantity(hand.getQuantity() - 1);
    }

    @Nullable
    public static Deployer at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    @Nullable
    public ItemStack hand() {
        return hand;
    }

    /** A travelling hand puts away its products. Remainders stay aboard even when the hold is full. */
    boolean stow(ContainerPort cargo) {
        int moved = 0;
        for (short i = 0; i < returns.getCapacity(); i++) moved += Containers.move(returns, i, cargo, Integer.MAX_VALUE);
        if (spent() || excluded()) {
            int count = cargo.insert(hand, false);
            if (count > 0) {
                moved += count;
                hand = count == hand.getQuantity() ? null : hand.withQuantity(hand.getQuantity() - count);
            }
        }
        return moved > 0;
    }

    public List<ItemStack> products() {
        return Containers.stacks(returns);
    }

    List<ItemStack> retire() {
        retired = true;
        return contents();
    }

    public List<ItemStack> contents() {
        var all = new ArrayList<>(products());
        if (hand != null) all.add(hand);
        return all;
    }

    @Nullable
    ItemStack take() {
        ItemStack product = output.extract(Integer.MAX_VALUE, any -> true, false);
        return product != null ? product : unload();
    }

    @Nullable
    private ItemStack unload() {
        ItemStack taken = hand;
        hand = null;
        cancel();
        return taken;
    }

    @Override
    @Nullable
    public ItemPort port(@Nullable Direction side) {
        return side == Direction.DOWN ? null : this;
    }

    @Override
    @Nullable
    public ItemPort port(World world, int x, int y, int z, @Nullable Direction side) {
        return side == Deployers.facing(world, x, y, z) ? null : this;
    }

    @Override public boolean canInsert() { return !retired; }

    /** Top up from chutes and funnels without overwriting a different material or a worn tool. */
    @Override
    public int insert(@Nonnull ItemStack stack, boolean simulate) {
        if (retired || ItemStack.isEmpty(stack) || !matches(stack)
                || !usable(stack)
                || hand != null && !hand.isStackableWith(stack)) {
            return 0;
        }
        int held = hand == null ? 0 : hand.getQuantity();
        int capacity = punch || SequencedAssembly.hatchet(stack.getItemId()) || WorkshopKit.CLOTH.equals(stack.getItemId())
            ? 1 : stack.getItem().getMaxStack();
        int add = Math.clamp(capacity - held, 0, stack.getQuantity());
        if (!simulate && add > 0) {
            hand = stack.withQuantity(held + add);
            if (held == 0) reviewAfter = 0;
        }
        return add;
    }

    boolean spent() {
        return hand != null && hand.getMaxDurability() > 0 && hand.isBroken();
    }

    /** Let a station accept a strike tool in Use mode. Keep it recoverable when switching modes. */
    private boolean returnable() {
        return hand != null && (excluded() || !usable(hand) || !punch && action == null && pending == null
            && DeployerStrike.tool(hand)
            && !DeployerUse.uses(hand) && !SequencedAssembly.accepts(hand));
    }

    /** Return containers, drops, spent tools and supplies excluded by a changed filter. */
    @Override
    public boolean canExtract() {
        return !retired && (!returns.isEmpty() || returnable());
    }

    @Override
    @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        if (retired || max < 1) return null;
        ItemStack product = output.extract(max, filter, simulate);
        if (product != null) return product;
        if (!returnable() || !filter.test(hand)) return null;
        if (max >= hand.getQuantity()) return simulate ? hand : unload();
        var taken = hand.withQuantity(max);
        if (!simulate) {
            hand = hand.withQuantity(hand.getQuantity() - max);
            cancel();
        }
        return taken;
    }

    /** Recheck both stacks and output space on the world thread at contact, including after a player edit. */
    boolean apply(Worktop top, SequencedAssembly.Application expected, boolean simulate) {
        if (!expected.ready(hand) || !expected.equals(SequencedAssembly.find(top.held(), hand))) {
            return false;
        }
        // Contact can be many ticks after the stroke starts. Recheck the full possible yield
        // before rolling so an edited or full worktop never chooses the outcome.
        if (!top.make(expected.batch(), expected.products(top.held(), true), true)) return false;
        if (!simulate) {
            if (!top.make(expected.batch(), expected.products(top.held(), false), false)) return false;
            if (expected.polishing()) {
                wearCloth();
            } else if (expected.cost() == 0) {
                wear();
            } else {
                int left = hand.getQuantity() - expected.cost();
                hand = left == 0 ? null : hand.withQuantity(left);
            }
        }
        return true;
    }

    @Override
    public Deployer clone() {
        Deployer copy = new Deployer();
        copyInto(copy);
        return copy;
    }

    private void copyInto(Deployer copy) {
        copy.head = head.clone();
        Containers.copy(returns, copy.returns);
        copy.hand = hand;
        copy.supply = supply;
        copy.rule = rule;
        copy.punch = punch;
        copy.owner = owner;
        copy.served = served;
    }
}
