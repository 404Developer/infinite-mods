package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedInventory;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Eight drawers. A drawer keeps a single stackable kind until its last stack leaves. */
public final class Toolbox implements Component<ChunkStore>, ItemPorts, ItemPort, CarriedInventory {
    public static final String ID = "KineticToolbox";
    public static final String PREFIX = "Kinetic_Toolbox_";
    public static final java.util.Map<String, String> TINTS = java.util.Map.ofEntries(
        java.util.Map.entry("Ingredient_Crystal_Red", PREFIX + "Red"),
        java.util.Map.entry("Ingredient_Crystal_Blue", PREFIX + "Blue"),
        java.util.Map.entry("Ingredient_Crystal_Green", PREFIX + "Green"),
        java.util.Map.entry("Ingredient_Bar_Copper", PREFIX + "Brass"),
        java.util.Map.entry("Ingredient_Charcoal", PREFIX + "Black"),
        java.util.Map.entry("Ingredient_Bar_Bronze", PREFIX + "Brown"),
        java.util.Map.entry("Ingredient_Crystal_Cyan", PREFIX + "Cyan"),
        java.util.Map.entry("Ingredient_Bar_Iron", PREFIX + "Gray"),
        java.util.Map.entry("Plant_Flower_Common_Blue", PREFIX + "Light_Blue"),
        java.util.Map.entry("Plant_Flower_Common_Grey", PREFIX + "Light_Gray"),
        java.util.Map.entry("Plant_Flower_Common_Lime", PREFIX + "Lime"),
        java.util.Map.entry("Plant_Flower_Common_Violet", PREFIX + "Magenta"),
        java.util.Map.entry("Plant_Flower_Common_Orange", PREFIX + "Orange"),
        java.util.Map.entry("Ingredient_Crystal_Pink", PREFIX + "Pink"),
        java.util.Map.entry("Ingredient_Crystal_Purple", PREFIX + "Purple"),
        java.util.Map.entry("Ingredient_Crystal_White", PREFIX + "White"),
        java.util.Map.entry("Ingredient_Crystal_Yellow", PREFIX + "Yellow"));
    public static final int DRAWERS = 8;
    public static final int STACKS = 4;
    static ComponentType<ChunkStore, Toolbox> type;

    public static final BuilderCodec<Toolbox> CODEC = BuilderCodec.builder(Toolbox.class, Toolbox::new)
        .documentation("A supply of components for nearby builders.")
        .append(new KeyedCodec<>("Items", SimpleItemContainer.CODEC), (b, v) -> Containers.copy(v, b.items), b -> b.items)
        .documentation("Four stacks per drawer.").add()
        .append(new KeyedCodec<>("BoxId", Codec.UUID_STRING), (b, v) -> b.linkId = v, b -> b.linkId)
        .documentation("Stable identity assigned when a player first links this box.").add()
        .append(new KeyedCodec<>("Item", Codec.STRING), (b, v) -> b.item = v, b -> b.item)
        .documentation("The finish to return when lifting this toolbox.").add()
        .append(new KeyedCodec<>("Label", ItemDisplayMetadata.CODEC), (b, v) -> b.label = v, b -> b.label)
        .documentation("Personal name and description from the placed toolbox.").add()
        .append(new KeyedCodec<>("Automation", new EnumCodec<>(SideMode.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (b, v) -> b.mode = v, Toolbox::mode)
        .documentation("Which way machines can move items.").add()
        .build();

    static final String SEALED = "KineticPackedToolbox";
    private static final KeyedCodec<Toolbox> PACKED = new KeyedCodec<>(SEALED, CODEC);
    String item = "";
    @Nullable ItemDisplayMetadata label;
    private final SimpleItemContainer items = new SimpleItemContainer((short) (DRAWERS * STACKS));
    private final ContainerPort output = ContainerPort.of(items);
    private SideMode mode = SideMode.BOTH;
    // A replacement box at the same coordinates must never inherit someone else's links.
    final Object identity = new Object();
    // Leave the asset template unassigned so every placed box starts with a fresh identity.
    @Nullable UUID linkId;
    int openTicks;
    int closingTicks;
    private boolean lifted;

    @Nullable
    public static Toolbox at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public Toolbox() {
        protectDrawers(items);
    }

    /** Keep the four cells of a drawer homogeneous when ordinary workshop cargo ports use them directly. */
    public static boolean protectDrawers(ItemContainer slots) {
        if (slots.getCapacity() != DRAWERS * STACKS) return false;
        for (short i = 0; i < slots.getCapacity(); i++) {
            var stack = slots.getItemStack(i);
            if (!ItemStack.isEmpty(stack) && !accepts(slots, i, stack)) return false;
        }
        for (short i = 0; i < slots.getCapacity(); i++) {
            slots.setSlotFilter(FilterActionType.ADD, i,
                (action, inventory, slot, stack) -> !Containers.holdsItems(stack) && accepts(inventory, slot, stack));
        }
        return true;
    }

    private static boolean accepts(ItemContainer inventory, short slot, ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getItemId().startsWith(PREFIX)) return false;
        for (short i = 0; i < inventory.getCapacity(); i++) {
            var other = inventory.getItemStack(i);
            if (!ItemStack.isEmpty(other) && (i / STACKS == slot / STACKS) != same(other, stack)) return false;
        }
        return true;
    }

    static void registerStorage() {
        var access = new BlockMotion.StockStorage() {
            @Override public boolean detached(World world, long pos) { return Bonds.detached(world, pos); }


            @Override public boolean available(World world, int x, int y, int z) {
                var box = at(world, x, y, z);
                return box != null && box.linkId == null && box.label == null && box.mode == SideMode.BOTH
                    && box.openTicks == 0 && box.closingTicks == 0;
            }

            @Override public ItemContainer slots(World world, int x, int y, int z) {
                var box = at(world, x, y, z);
                return box == null ? null : box.items;
            }

            @Override public BlockMotion.Settings details(World world, long source) {
                var shell = shellAt(world, source);
                return shell == null ? (w, pos) -> false : shell::restoreShell;
            }
        };
        for (var id : TINTS.values()) BlockMotion.registerStorage(id, DRAWERS * STACKS, access);
    }

    /** The cargo system owns the slot contents. Only the empty, named casing travels separately. */
    @Nullable
    public static Toolbox shellAt(World world, long source) {
        var box = at(world, BlockPos.x(source), BlockPos.y(source), BlockPos.z(source));
        if (box == null) return null;
        var shell = new Toolbox();
        shell.item = box.item;
        shell.label = box.label;
        shell.mode = box.mode;
        shell.linkId = box.linkId;
        return shell;
    }

    public boolean shellFor(String id) {
        return item.equals(id) && TINTS.containsValue(id) && items.isEmpty();
    }

    public boolean restoreShell(World world, long pos) {
        var box = at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (box == null || !shellFor(box.item)) return false;
        box.restore(this);
        return true;
    }

    public List<ItemStack> loadedDrops(ItemContainer cargo) {
        var box = clone();
        Containers.copy(cargo, box.items);
        return box.drops();
    }

    static boolean stores(ItemStack stack) {
        return stack.getMetadata() != null && stack.getMetadata().containsKey(SEALED);
    }

    /** A malformed payload must never partially overwrite a newly placed inventory. */
    @Nullable
    public static Toolbox packed(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getQuantity() != 1 || !stack.getItemId().startsWith(PREFIX)) return null;
        try {
            var box = stack.getFromMetadataOrNull(PACKED);
            return box != null && stack.getItemId().equals(box.item) && box.validDrawers() ? box : null;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    /** If nested metadata exceeds the game's limits, pay the individual stacks and a plain shell. */
    List<ItemStack> drops() {
        var plain = new ItemStack(item.startsWith(PREFIX) ? item : PREFIX + "Red");
        if (items.isEmpty() && mode == SideMode.BOTH && label == null && linkId == null) return List.of(plain);
        try {
            var display = label;
            if (display == null) {
                int kinds = 0, total = 0;
                for (int i = 0; i < DRAWERS; i++) {
                    if (first(i) != null) kinds++;
                    total += count(i);
                }
                display = new ItemDisplayMetadata(plain.getItem().getTranslationMessage(),
                    Message.join(Message.raw(kinds + " / " + DRAWERS + " drawers · " + total + " items\n"),
                        plain.getItem().getDescriptionTranslationMessage()));
            }
            var stack = plain.withMetadata(PACKED, this).withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
            ItemMetadataValidation.requireValid(stack.getMetadata());
            if (packed(stack) != null) return List.of(stack);
        } catch (RuntimeException tooDeep) {
            // Leave every paid stack recoverable even with a very deeply nested parcel.
        }
        var loose = new java.util.ArrayList<>(contents());
        loose.add(plain);
        return loose;
    }

    void restore(Toolbox saved) {
        mode = saved.mode;
        label = saved.label;
        linkId = saved.linkId;
        Containers.copy(saved.items, items);
    }

    public SideMode mode() {
        return mode;
    }

    public SideMode cycle() {
        return mode = mode.next(true, true, true);
    }

    @Override public boolean validCargo(String blockId) {
        return !lifted && blockId.equals(item) && TINTS.containsValue(item) && validDrawers();
    }

    private boolean validDrawers() {
        for (short i = 0; i < items.getCapacity(); i++) {
            var here = items.getItemStack(i);
            if (ItemStack.isEmpty(here)) continue;
            if (!here.isValid() || here.getQuantity() > here.getItem().getMaxStack()
                    || find(here, false) != i / STACKS) return false;
        }
        return true;
    }

    @Override public boolean readyToLift(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return !lifted && openTicks == 0 && closingTicks == 0 && at(world, x, y, z) == this
            && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y, z))
            && Bonds.detached(world, pos);
    }

    @Override public boolean releaseCargo(World world, long pos) {
        if (!StorageTransfer.moving(world, pos) || !readyToLift(world, pos)) return false;
        lifted = true;
        items.clear();
        return items.isEmpty();
    }

    @Override
    public List<ItemStack> contents() {
        return Containers.stacks(items);
    }

    @Nullable
    public ItemStack first(int drawer) {
        if (drawer >= 0 && drawer < DRAWERS) {
            for (short slot = start(drawer); slot < start(drawer + 1); slot++) {
                var stack = items.getItemStack(slot);
                if (!ItemStack.isEmpty(stack)) {
                    return stack;
                }
            }
        }
        return null;
    }

    private static short start(int drawer) {
        return (short) (drawer * STACKS);
    }

    List<ItemStack> drawer(int index) {
        var result = new java.util.ArrayList<ItemStack>(STACKS);
        for (short slot = start(index); slot < start(index + 1); slot++) {
            var stack = items.getItemStack(slot);
            result.add(ItemStack.isEmpty(stack) ? ItemStack.EMPTY : stack);
        }
        return result;
    }

    String name(String language) {
        var title = label == null || label.getName() == null ? null : label.getName().getRawText();
        if (title != null && !title.isBlank()) return title.length() > 32 ? title.substring(0, 31) + "…" : title;
        var asset = item.isEmpty() ? null : new ItemStack(item).getItem();
        return asset == null ? "Toolbox" : Format.name(asset, language);
    }

    public int count(int drawer) {
        int total = 0;
        if (drawer >= 0 && drawer < DRAWERS) {
            for (short slot = start(drawer); slot < start(drawer + 1); slot++) {
                var stack = items.getItemStack(slot);
                if (!ItemStack.isEmpty(stack)) {
                    total += stack.getQuantity();
                }
            }
        }
        return total;
    }

    int next(int from) {
        for (int offset = 1; offset <= DRAWERS; offset++) {
            int drawer = Math.floorMod(from + offset, DRAWERS);
            if (first(drawer) != null) {
                return drawer;
            }
        }
        return -1;
    }

    /** A single, non-stackable tool can still be taken from its own drawer. */
    static boolean same(ItemStack a, ItemStack b) {
        return a.equals(b) || a.isStackableWith(b);
    }

    /** Match metadata as well as the item ID. Never take a second drawer for an overflowing kind. */
    int find(ItemStack stack, boolean allocate) {
        if (ItemStack.isEmpty(stack) || stack.getItemId().startsWith(PREFIX) || allocate && Containers.holdsItems(stack)) {
            return -1;
        }
        int free = -1;
        for (int drawer = 0; drawer < DRAWERS; drawer++) {
            ItemStack here = first(drawer);
            if (here == null) {
                if (free == -1 && allocate) {
                    free = drawer;
                }
            } else if (same(here, stack)) {
                return drawer;
            }
        }
        return free;
    }

    @Override
    public ItemPort port(@Nullable Direction side) {
        return this;
    }

    @Override
    public boolean canInsert() {
        return !lifted && mode.in();
    }

    @Override
    public boolean canExtract() {
        return !lifted && mode.out();
    }

    @Override
    public int insert(@Nonnull ItemStack stack, boolean simulate) {
        return canInsert() ? store(stack, simulate) : 0;
    }

    @Override
    @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        return canExtract() ? output.extract(max, filter, simulate) : null;
    }

    /** Private machine filters are bypassed only by a player working at the box itself. */
    int store(ItemStack stack, boolean simulate) {
        int drawer = find(stack, true);
        if (drawer < 0) {
            return 0;
        }
        int accepted = 0;
        for (short i = start(drawer); i < start(drawer + 1) && accepted < stack.getQuantity(); i++) {
            var here = items.getItemStack(i);
            if (!ItemStack.isEmpty(here) && !here.isStackableWith(stack)) {
                continue;
            }
            int used = ItemStack.isEmpty(here) ? 0 : here.getQuantity();
            int amount = Math.min(stack.getQuantity() - accepted, stack.getItem().getMaxStack() - used);
            if (amount > 0 && (simulate || items.setItemStackForSlot(i, stack.withQuantity(used + amount)).succeeded())) {
                accepted += amount;
            }
        }
        return accepted;
    }

    /** Use native slot moves for a player's items. Never swap an unrelated stack out. */
    int deposit(ItemContainer bar, short slot, BooleanSupplier available) {
        return deposit(bar, slot, 0, available);
    }

    int deposit(ItemContainer bar, short slot, int keep, BooleanSupplier available) {
        var held = bar.getItemStack(slot);
        int drawer = find(held, true);
        if (drawer < 0) {
            return 0;
        }
        int offered = held.getQuantity() - Math.max(0, keep);
        int moved = 0;
        for (short i = start(drawer); i < start(drawer + 1) && moved < offered; i++) {
            var current = bar.getItemStack(slot);
            if (ItemStack.isEmpty(current) || !same(held, current)
                || current.getQuantity() != held.getQuantity() - moved || !available.getAsBoolean()) {
                break;
            }
            moved += transfer(bar, slot, items, i, offered - moved);
        }
        return moved;
    }

    /** Only the chosen hotbar slot is eligible, even when every other slot is empty. */
    public int supply(int drawer, ItemContainer bar, short slot, int target) {
        return supply(drawer, bar, slot, target, () -> true);
    }

    int supply(int drawer, ItemContainer bar, short slot, int target, BooleanSupplier available) {
        var kind = first(drawer);
        if (kind == null || slot < 0 || slot >= bar.getCapacity()) {
            return 0;
        }
        int moved = 0;
        for (short i = start(drawer); i < start(drawer + 1); i++) {
            var held = bar.getItemStack(slot);
            int needed = target - (ItemStack.isEmpty(held) ? 0 : held.getQuantity());
            if (needed <= 0 || !ItemStack.isEmpty(held) && !held.isStackableWith(kind) || !available.getAsBoolean()) {
                break;
            }
            var stack = items.getItemStack(i);
            if (!ItemStack.isEmpty(stack) && same(kind, stack)) {
                moved += transfer(items, i, bar, slot, needed);
            }
        }
        return moved;
    }

    private static int transfer(ItemContainer from, short source, ItemContainer to, short dest, int requested) {
        ItemStack stack = from.getItemStack(source);
        ItemStack here = to.getItemStack(dest);
        if (ItemStack.isEmpty(stack) || !ItemStack.isEmpty(here) && !here.isStackableWith(stack)) {
            return 0;
        }
        int room = stack.getItem().getMaxStack() - (ItemStack.isEmpty(here) ? 0 : here.getQuantity());
        int quantity = Math.min(Math.min(stack.getQuantity(), requested), room);
        if (quantity <= 0 || !to.canAddItemStackToSlot(dest, stack.withQuantity(1), false, true)) {
            return 0;
        }
        var move = from.moveItemStackFromSlotToSlot(source, quantity, to, dest);
        if (!move.succeeded()) {
            return 0;
        }
        var left = move.getRemoveTransaction().getSlotAfter();
        return stack.getQuantity() - (ItemStack.isEmpty(left) ? 0 : left.getQuantity());
    }

    String label(int drawer) {
        var here = first(drawer);
        return here == null ? "Empty" : (drawer + 1) + " · " + Format.items(here.withQuantity(count(drawer)));
    }

    void inspect(List<String> lines) {
        lines.add("Automation · " + switch (mode) {
            case IMPORT -> "Input only";
            case EXPORT -> "Output only";
            case BOTH -> "Input and output";
            case OFF -> "Off";
        });
        for (int i = 0; i < DRAWERS; i++) {
            if (first(i) != null) {
                lines.add(label(i));
            }
        }
        lines.add("F to store or open drawers · Wrench to select · Crouch + wrench for automation");
        lines.add("Crouch + F to link or unlink a hotbar slot · Range " + ToolboxLinks.range() + " blocks");
    }

    @Override
    public Toolbox clone() {
        var copy = new Toolbox();
        copy.mode = mode;
        copy.linkId = linkId;
        copy.item = item;
        copy.label = label;
        Containers.copy(items, copy.items);
        return copy;
    }
}
