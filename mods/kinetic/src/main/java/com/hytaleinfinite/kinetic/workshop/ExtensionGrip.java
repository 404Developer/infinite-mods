package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.blueprint.BuilderEdits;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.ui.BlueprintPage;
import com.hytaleinfinite.kinetic.ui.ControllerPage;
import com.hytaleinfinite.kinetic.ui.MotorSpeedPage;
import com.hytaleinfinite.kinetic.ui.PulsePage;
import com.hytaleinfinite.kinetic.ui.SequencerPage;
import com.hytaleinfinite.kinetic.ui.ThresholdPage;
import java.util.Objects;
import org.joml.Vector3i;

/** Use the first visible workstation or build against a solid face, up to ten blocks away. */
final class ExtensionGrip {
    private ExtensionGrip() {}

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
            if (event.isCancelled() || !at.equals(event.getTargetBlock())) return hand.fail("blocked");
            // Opening a page or raising a placement event must happen outside the interaction's entity iteration.
            var request = hand.detached();
            short slot = (short) ((hand.slot() + 1) % hand.bar().getCapacity());
            var chosen = hand.bar().getItemStack(slot);
            world.execute(() -> {
                if (request.holding() && Objects.equals(chosen, request.bar().getItemStack(slot))
                        && block == Blocks.type(world, at.x, at.y, at.z)) apply(request, at);
            });
            return true;
        }
        return apply(hand, at);
    }

    private static boolean aimed(WorkshopUse.Hand hand, Vector3i at) {
        var ref = WorkshopKit.live(hand.world(), hand.player());
        return ref != null && hand.holding() && at.equals(WorkshopAim.find(hand.world(), ref, WorkshopAim.REACH));
    }

    private static boolean apply(WorkshopUse.Hand hand, Vector3i at) {
        return AirTools.run(hand, AirTools.GRIP, paid -> reach(paid, at));
    }

    private static boolean reach(WorkshopUse.Hand hand, Vector3i at) {
        var world = hand.world();
        var ref = WorkshopKit.live(world, hand.player());
        if (ref == null || !aimed(hand, at)) return false;
        var block = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
        if (block == null || Blocks.origin(world, at.x, at.y, at.z) != BlockPos.pack(at.x, at.y, at.z)) return false;
        if (Depots.at(world, at.x, at.y, at.z) != null) return DepotTools.grip(hand, at);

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
        short slot = (short) ((hand.slot() + 1) % hand.bar().getCapacity());
        var sample = hand.bar().getItemStack(slot);
        if (ItemStack.isEmpty(sample) || !sample.getItem().hasBlockType()) return hand.fail("building");
        var face = hit.face();
        var dest = new Vector3i(at).add(face.dx, face.dy, face.dz);
        var type = BlockType.getAssetMap().getAsset(sample.getItemId());
        var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
        if (type == null || head == null) return hand.fail("building");
        var look = head.getDirection();
        int angle = Math.abs(look.x()) > Math.abs(look.z()) ? (look.x() > 0 ? 270 : 90) : (look.z() > 0 ? 180 : 0);
        if (hand.crouch()) angle = (angle + 180) % 360;
        var rotation = type.getVariantRotation() == VariantRotation.None ? RotationTuple.NONE
            : RotationTuple.of(Rotation.ofDegrees(angle), Rotation.None, Rotation.None);
        if (!BuilderEdits.place(world, hand.player(), dest, rotation, hand.bar(), slot, true, () -> {
            if (!aimed(hand, at) || block != Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z))) return false;
            var again = BlockHit.of(world, ref.getStore(), ref, at);
            return again != null && again.face() == face;
        })) return hand.fail("blocked");
        hand.feedback(dest, "Grip", "Mark", .7);
        return true;
    }
}
