package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import com.hytaleinfinite.kinetic.blueprint.BuilderEdits;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.ui.BlueprintPage;
import com.hytaleinfinite.kinetic.ui.ControllerPage;
import com.hytaleinfinite.kinetic.ui.MotorSpeedPage;
import com.hytaleinfinite.kinetic.ui.PulsePage;
import com.hytaleinfinite.kinetic.ui.SequencerPage;
import com.hytaleinfinite.kinetic.ui.ThresholdPage;
import java.util.Objects;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A grip in either hand can work on the first visible station or build against a solid face. */
final class ExtensionGrip {
    private ExtensionGrip() {}

    static boolean grip(ItemStack item) {
        return !ItemStack.isEmpty(item) && WorkshopKit.GRIP.equals(item.getItemId())
            && (item.getMaxDurability() <= 0 || !item.isBroken());
    }

    static int reach(Ref<EntityStore> ref) {
        var store = ref.getStore();
        var main = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var off = store.getComponent(ref, InventoryComponent.Utility.getComponentType());
        return main != null && off != null && main.getActiveSlot() >= 0 && off.getActiveSlot() >= 0
            && main.getActiveSlot() < main.getInventory().getCapacity() && off.getActiveSlot() < off.getInventory().getCapacity()
            && grip(main.getInventory().getItemStack(main.getActiveSlot()))
            && grip(off.getInventory().getItemStack(off.getActiveSlot()))
            ? KineticSettings.current().pairedGripReach() : KineticSettings.current().gripReach();
    }

    record Material(ItemContainer items, short slot) {
        ItemStack get() { return items.getItemStack(slot); }
    }

    /** An offhand grip works with the active hotbar slot. Paired grips leave the following slot free. */
    static Material material(WorkshopUse.Hand hand) {
        var ref = WorkshopKit.live(hand.world(), hand.player());
        var main = ref == null ? null : ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (main == null) return null;
        var items = main.getInventory();
        short slot = main.getActiveSlot();
        if (slot < 0 || slot >= items.getCapacity()) return null;
        if (items == hand.bar() || grip(items.getItemStack(slot))) slot = (short) ((slot + 1) % items.getCapacity());
        return items == hand.bar() && slot == hand.slot() ? null : new Material(items, slot);
    }

    /** A control opened at a distance stays open only while this hand can still reach it. */
    record Open(WorkshopUse.Hand hand, Vector3i at, Ref<ChunkStore> machine, BlockScreen page) {
        boolean current() {
            var ref = hand.player().getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != hand.world().getEntityStore().getStore()) return false;
            var player = ref.getStore().getComponent(ref, Player.getComponentType());
            if (player == null || player.getPageManager().getCustomPage() != page) return false;
            if (machine.isValid() && aimed(hand, at)
                    && machine.equals(BlockModule.getBlockEntity(hand.world(), at.x, at.y, at.z))) return true;
            player.getPageManager().closePage(ref, ref.getStore());
            return false;
        }
    }

    static boolean use(WorkshopUse.Hand hand, Vector3i at) {
        var context = hand.context();
        var world = hand.world();
        var block = Blocks.type(world, at.x, at.y, at.z);
        if (block == null) return false;
        if (context != null) {
            var buffer = context.getCommandBuffer();
            if (buffer == null) return false;
            var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, new Vector3i(at), block);
            buffer.invoke(context.getEntity(), event);
            if (event.isCancelled() || event.getBlockType() != block || !at.equals(event.getTargetBlock())) return hand.fail("blocked");
            // Opening a page or raising a placement event must happen outside the interaction's entity iteration.
            var request = hand.detached();
            var source = material(hand);
            if (source == null) return false;
            var chosen = source.get();
            world.execute(() -> {
                if (request.holding() && source.equals(material(request)) && Objects.equals(chosen, source.get())
                        && block == Blocks.type(world, at.x, at.y, at.z)) apply(request, at);
            });
            return true;
        }
        return MachineOwners.permitUse(world, hand.player().getUuid(), at.x, at.y, at.z, block)
            && block == Blocks.type(world, at.x, at.y, at.z) && apply(hand, at);
    }

    private static boolean aimed(WorkshopUse.Hand hand, Vector3i at) {
        var ref = WorkshopKit.live(hand.world(), hand.player());
        return ref != null && hand.holding() && at.equals(WorkshopAim.find(hand.world(), ref, reach(ref)));
    }

    private static boolean apply(WorkshopUse.Hand hand, Vector3i at) {
        var ref = WorkshopKit.live(hand.world(), hand.player());
        var actor = ref == null ? null : ref.getStore().getComponent(ref, Player.getComponentType());
        if (actor == null || hand.creative() != (actor.getGameMode() == GameMode.Creative)) return false;
        return AirTools.run(hand, paid -> reach(paid, at));
    }

    private static boolean reach(WorkshopUse.Hand hand, Vector3i at) {
        var world = hand.world();
        var ref = WorkshopKit.live(world, hand.player());
        if (ref == null || !aimed(hand, at)) return false;
        var block = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
        if (block == null || Blocks.origin(world, at.x, at.y, at.z) != BlockPos.pack(at.x, at.y, at.z)) return false;
        if (Depots.at(world, at.x, at.y, at.z) != null) return DepotTools.grip(hand, at);
        var actual = Blocks.type(world, at.x, at.y, at.z);
        if (!hand.crouch() && GripChest.ordinary(actual)) return GripChest.open(hand, ref, at, actual);
        var control = MachineControls.at(actual);
        if (control != null && !hand.crouch()) {
            if (!control.press(world, at.x, at.y, at.z)) return hand.fail("blocked");
            hand.feedback(at, "Grip", "Mark", .7);
            return true;
        }

        var machine = BlockModule.getBlockEntity(world, at.x, at.y, at.z);
        BlockScreen page = switch (block.getId()) {
            case "Kinetic_Blueprint_Printer", "Kinetic_Symmetry_Mirror" -> BlueprintPage.open(hand.player(), machine);
            case "Kinetic_Analog_Lever", "Kinetic_Timer", "Kinetic_Pulse_Repeater", "Kinetic_Pulse_Extender" ->
                PulsePage.open(hand.player(), machine);
            case ControllerPage.ID -> ControllerPage.open(hand.player(), machine);
            case SequencerPage.ID -> SequencerPage.open(hand.player(), machine);
            case ThresholdPage.ID -> ThresholdPage.open(hand.player(), machine);
            case "Kinetic_Creative_Motor" -> MotorSpeedPage.open(hand.player(), machine);
            default -> null;
        };
        if (page != null) {
            var player = ref.getStore().getComponent(ref, Player.getComponentType());
            if (player.getPageManager().getCustomPage() != null) return false;
            player.getPageManager().openCustomPage(ref, ref.getStore(), page);
            WorkshopKit.session(ref.getStore(), ref).remote = new Open(hand, new Vector3i(at), machine, page);
            hand.feedback(at, "Grip", null, .85);
            return true;
        }
        var hit = BlockHit.of(world, ref.getStore(), ref, at);
        if (block.getMaterial() != BlockMaterial.Solid || hit == null
                || hit.x() == 0 && hit.y() == 0 && hit.z() == 0) return hand.fail("reach");
        var source = material(hand);
        if (source == null) return false;
        var sample = source.get();
        if (ItemStack.isEmpty(sample) || !sample.getItem().hasBlockType()) return hand.fail("building");
        var face = hit.face();
        var aimed = new Vector3i(at).add(face.dx, face.dy, face.dz);
        var type = BlockType.getAssetMap().getAsset(sample.getItemId());
        var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
        if (type == null || head == null) return hand.fail("building");
        var look = head.getDirection();
        int angle = Math.abs(look.x()) > Math.abs(look.z()) ? (look.x() > 0 ? 270 : 90) : (look.z() > 0 ? 180 : 0);
        if (hand.crouch()) angle = (angle + 180) % 360;
        var initial = switch (type.getVariantRotation()) {
            case None -> RotationTuple.NONE;
            case Pipe, DoublePipe -> RotationTuple.get(Blocks.rotationFacing(face));
            default -> RotationTuple.of(Rotation.ofDegrees(angle), Rotation.None, Rotation.None);
        };
        var eye = BlockHit.eye(ref.getStore(), ref);
        if (eye == null) return hand.fail("reach");
        var fit = KineticPlacement.decide(world, type, aimed, initial, eye, new Vector3d(look), hand.crouch());
        if (fit.refusal() != null) return hand.fail("blocked");
        var dest = fit.target() == null ? aimed : fit.target();
        var rotation = fit.rotation() == null ? initial : fit.rotation();
        int range = reach(ref);
        if (eye.distanceSquared(dest.x + .5, dest.y + .5, dest.z + .5) > range * range) return hand.fail("reach");
        if (!BuilderEdits.place(world, hand.player(), dest, rotation, source.items(), source.slot(), true, () -> {
            if (!aimed(hand, at) || !source.equals(material(hand)) || block != Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z))) return false;
            var again = BlockHit.of(world, ref.getStore(), ref, at);
            return again != null && again.face() == face;
        })) return hand.fail("blocked");
        hand.feedback(dest, "Grip", "Mark", .7);
        return true;
    }
}
