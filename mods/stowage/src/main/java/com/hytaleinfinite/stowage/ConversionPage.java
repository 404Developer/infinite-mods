package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StorageTransfer;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.pack;

/** A quote for one closed, single-block furniture chest. Never convert arbitrary modded ports. */
public final class ConversionPage extends BlockScreen {
    private final long pos;
    private final StorageTransfer.Watch watch;
    private final ItemContainer source;
    private final BlockType original;
    private final RotationTuple rotation;
    private final ReturnTrip.Slot hand;
    private final ItemStack kit;
    private final long policy = FittingProviders.revision();
    private final String tier;
    private final List<ItemStack> slots;
    private boolean barrel, spent;
    private String message = "Choose a shell. Your chest and one kit will become the new store.";

    private ConversionPage(Carry carry, Vector3i block, StorageTransfer.Watch watch, ItemContainer source, int grade) {
        super(carry.player(), carry.world(), block, "Pages/Infinite/Stowage_Convert.ui");
        this.watch = watch;
        this.source = source;
        pos = pack(x, y, z);
        original = Blocks.type(world, x, y, z);
        rotation = Blocks.rotation(world, x, y, z);
        hand = carry.hand();
        kit = hand.get();
        tier = StoreKind.TIERS.get(grade);
        slots = Cargo.grid(source, 0, source.getCapacity());
    }

    public static ConversionPage open(World world, PlayerRef player, Vector3i block) {
        var carry = Carry.of(world, player);
        if (carry == null || block == null || ItemStack.isEmpty(carry.hand().get())) return null;
        int grade = Refit.grade(carry.hand().get());
        if (grade < 0 || carry.at().distanceSquared(block.x + .5, block.y + .5, block.z + .5) > 36) return null;
        var watch = StorageTransfer.watch(world, pack(block.x, block.y, block.z));
        var source = watch == null ? null : watch.live();
        if (source == null || source.getCapacity() < 1 || source.getCapacity() > 27) return null;
        var page = new ConversionPage(carry, block, watch, source, grade);
        return page.isThere() ? page : null;
    }

    private static boolean plainChest(String id) {
        if (id.startsWith("Furniture_") && id.endsWith("_Chest_Small")) return true;
        return switch (id) {
            case "Furniture_Christmas_Chest_Small_Green", "Furniture_Christmas_Chest_Small_Red",
                 "Furniture_Christmas_Chest_Small_RedDotted", "Furniture_Christmas_Chest_Small_White",
                 "Furniture_Dungeon_Chest_Epic", "Furniture_Goblin_ChestStolen_Small" -> true;
            default -> false;
        };
    }

    private boolean eligible() {
        var base = Blocks.withoutState(original);
        if (base == null || !plainChest(base.getId())
                || BlockMotion.storageTemplate(original) == null || rotation == null
                || Blocks.type(world, x, y, z) != original || !rotation.equals(Blocks.rotation(world, x, y, z))
                || watch.pos() != pos || watch.live() != source || StorageTransfer.moving(world, pos)) return false;
        var ref = BlockModule.getBlockEntity(world, x, y, z);
        if (ref == null || !ref.isValid()) return false;
        var components = ref.getStore().getArchetype(ref);
        return components.count() == 2 && components.contains(BlockModule.BlockStateInfo.getComponentType())
            && components.contains(ItemContainerBlock.getComponentType())
            && Wall.permitted(world, pos, null, playerRef.getUuid());
    }

    @Override protected boolean isThere() {
        var carry = Carry.of(world, playerRef);
        return !spent && carry != null && carry.at().distanceSquared(x + .5, y + .5, z + .5) <= 36
            && hand.equals(carry.hand()) && hand.get() == kit && Refit.grade(kit) >= 0 && eligible()
            && policy == FittingProviders.revision();
    }

    @Override protected boolean permitInput() { return isThere(); }
    @Override protected boolean requiresCurrentView(String name) { return true; }
    @Override protected List<String> buttons() { return List.of("Chest", "Barrel", "Convert"); }

    private StoreKind target() {
        return StoreKind.of("Stowage_" + tier + (barrel ? "_Barrel" : "_Chest"));
    }

    private boolean current() {
        return isThere() && slots.equals(Cargo.grid(source, 0, source.getCapacity()));
    }

    private boolean safe() {
        return slots.stream().allMatch(s -> ItemStack.isEmpty(s) || Cargo.allowed(s));
    }

    @Override protected void show(View view) {
        var store = target();
        view.slots("#Contents", slots);
        view.slots("#Result", List.of(new ItemStack(store.id())));
        view.text("#Destination", store.title() + "    /    " + store.capacity() + " slots");
        view.text("#Detail", source.getCapacity() + " original slots    /    One " + tier + " Kit");
        view.text("#Notice", !current() ? "Stock changed. Reopen with the kit to review it."
            : !safe() ? "Remove bags, packed stores or unsupported cargo first." : message);
    }

    @Override protected void click(String button) {
        if (!stillViewing() || !current()) return;
        if ("Chest".equals(button) || "Barrel".equals(button)) {
            barrel = button.equals("Barrel");
            message = barrel ? "A barrel opens under a roof." : "Leave room for the chest lid.";
            return;
        }
        if (!"Convert".equals(button) || !safe()) return;
        var carry = Carry.of(world, playerRef);
        var target = target();
        message = "Cannot convert here. Check permissions and chest contents.";
        if (carry == null || !Workshop.editable(carry, pos) || !current() || !mayPlace(carry, target)
                || !current() || !hand.container().removeItemStackFromSlot(hand.index(), kit, 1, true, true).succeeded()) return;
        spent = true;
        boolean committed = false;
        try {
            // A payment listener can change the source, open a window or move the chest.
            if (Refit.near(carry,pos) && eligible() && slots.equals(Cargo.grid(source, 0, source.getCapacity()))
                    && policy == FittingProviders.revision()) {
                committed = replace(carry, target);
            }
        } finally {
            if (!committed) {
                var refund = kit.withQuantity(1);
                if (!hand.container().addItemStackToSlot(hand.index(), refund, true, false).succeeded()) carry.recover(refund);
            }
            close();
        }
    }

    private boolean permitted(StoreKind target, boolean paid) {
        if (!MachinePermissions.registered()) return true;
        for (var d : Direction.ALL) {
            // Workshop.editable consulted the break listener before payment. Recheck the policy,
            // without sending a second break or placement event, if a listener could have changed it.
            if (paid && MachinePermissions.check(new MachinePermissions.Contact(world, playerRef.getUuid(), x, y, z, d,
                    MachinePermissions.Kind.BREAK, original.getId(), original, kit, "")) == MachinePermissions.Decision.DENY)
                return false;
            var contact = new MachinePermissions.Contact(world, playerRef.getUuid(), x, y, z, d,
                MachinePermissions.Kind.PLACE, kit.getItemId(), original, kit, target.id());
            if (MachinePermissions.check(contact) == MachinePermissions.Decision.DENY) return false;
        }
        return true;
    }

    private boolean mayPlace(Carry carry, StoreKind target) {
        if (BlockType.getAssetMap().getAsset(target.id()) == null || !permitted(target, false)) return false;
        var proposed = new ItemStack(target.id());
        var at = new Vector3i(x, y, z);
        var event = new PlaceBlockEvent(world.getChunkStore(), proposed, new Vector3i(at), rotation);
        var actor = carry.player().getReference();
        actor.getStore().invoke(actor, event);
        return !event.isCancelled() && event.getChunkGrid() == world.getChunkStore() && event.isConsumeItem()
            && at.equals(event.getTargetBlock()) && rotation.equals(event.getRotation()) && proposed.equals(event.getItemInHand());
    }

    private boolean replace(Carry carry, StoreKind target) {
        // Empty the old tray before the native removal observers run. A retained port must see no cargo.
        boolean lifted = false, installed = false;
        Cabinet cabinet = null;
        try {
            if (!source.isEmpty()) {
                if (!source.clear().succeeded()) return false;
                lifted = true;
            }
            var player = Carry.of(world, playerRef);
            if (player == null || !hand.equals(player.hand()) || player.at().distanceSquared(x + .5, y + .5, z + .5) > 36
                    || !permitted(target, true) || !eligible() || !source.isEmpty()) return false;
            if (!StorageTransfer.during(world, p -> p == pos, () ->
                    Blocks.place(world, x, y, z, target.id(), rotation))) return false;
            cabinet = Cabinet.at(world, pos);
            if (cabinet == null || cabinet.spec() != target || !cabinet.available() || !cabinet.items().isEmpty()) return false;
            var trial = cabinet.clone();
            for (short i = 0; i < slots.size(); i++) {
                var stack = slots.get(i);
                if (!ItemStack.isEmpty(stack)) trial.items().setItemStackForSlot(i, stack, false);
            }
            if (!trial.intact() || !slots.equals(Cargo.grid(trial.items(), 0, slots.size()))) return false;
            cabinet.adopt(trial);
            installed = true;
            BlockEntities.markChanged(world, x, y, z);
            return true;
        } finally {
            if (!installed) {
                // Only replace our own empty shell. Never overwrite a neighbouring mod's change.
                var now = Cabinet.at(world, pos);
                boolean restored = false;
                if (now != null && now == cabinet && now.spec() == target && now.available() && now.items().isEmpty()) {
                    restored = StorageTransfer.during(world, p -> p == pos, () ->
                        Blocks.place(world, x, y, z, Blocks.withoutState(original).getId(), rotation));
                }
                if (lifted) restore(carry, restored);
            }
        }
    }

    private void restore(Carry carry, boolean restored) {
        var live = StorageTransfer.watch(world, pos);
        var tray = live == null ? null : live.live();
        boolean originalBack = Blocks.withoutState(Blocks.type(world, x, y, z)) == Blocks.withoutState(original)
            && tray != null && (tray == source || restored) && tray.getCapacity() == slots.size();
        for (short i = 0; i < slots.size(); i++) {
            var item = slots.get(i);
            if (!ItemStack.isEmpty(item) && (!originalBack || !ItemStack.isEmpty(tray.getItemStack(i))
                    || !tray.addItemStackToSlot(i, item, true, false).succeeded())) carry.recover(item);
        }
        if (originalBack) BlockEntities.markChanged(world, x, y, z);
    }
}
