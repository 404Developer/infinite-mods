package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.SimpleInteraction;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.side.WrenchRay;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.FieldRift;
import java.util.UUID;
import org.joml.Vector3i;

/** Switch both entrances explicitly using the registered wrench callback from an active server-side hotbar. */
record RiftRouteTests(SelfTest test, World world, PretendPlayer player, long first, long second) {
    private void signal(long pos, boolean pause) {
        test.place(BlockPos.x(pos) + 1, BlockPos.y(pos), BlockPos.z(pos), pause ? "Signals_Constant" : "air", Direction.UP);
    }

    private void near(long pos) {
        player.stand(BlockPos.x(pos) + .5, BlockPos.y(pos), BlockPos.z(pos) + 3.5);
    }

    private Vector3i block(long pos) { return new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)); }

    private void click(long pos) {
        var ref = player.ref().getReference();
        var eye = BlockHit.eye(ref.getStore(), ref);
        var hit = block(pos);
        var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
        head.setRotation(Rotation3f.lookAt(hit.x + .5 - eye.x, hit.y + .5 - eye.y, hit.z + .5 - eye.z));
        boolean[] dispatched = {false};
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (chunk.getReferenceTo(i).equals(ref)) {
                    var face = BlockHit.of(world, buffer, ref, hit);
                    dispatched[0] = !WrenchRay.hit(world, buffer, ref) && face != null && face.face() == Direction.SOUTH
                        && Accelerators.wrenchRift(world, buffer, ref, hit);
                }
            }
        });
        test.expect(dispatched[0], "the wrench handler recognizes a paused portal");
    }

    void run(Runnable next) {
        var a = Accelerators.rift(world, first);
        var b = Accelerators.rift(world, second);
        var owner = player.ref().getUuid();
        var ref = player.ref().getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        byte old = bar.getActiveSlot();
        bar.setActiveSlot((byte) 0, ref, ref.getStore());
        var prior = bar.getInventory().getItemStack((short) 0);
        var tool = new ItemStack(WrenchInteraction.ID);
        bar.getInventory().setItemStackForSlot((short) 0, tool, false);
        near(first);
        var root = HeldToolAssetTests.binding(tool, InteractionType.Secondary);
        var launch = root == null ? null : Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]);
        test.expect(root != null && root.toPacket().requireNewClick && launch instanceof WrenchRay
                && launch.toPacket() instanceof SimpleInteraction ray && ray.failed >= 0
                && Interaction.getAssetMap().getAsset(ray.failed) instanceof WrenchInteraction
                && Inspector.inspect(world, BlockPos.x(first), BlockPos.y(first), BlockPos.z(first)).stream()
                    .anyMatch(line -> line.contains("signal") && line.contains("wrench") && line.contains("local")),
            "Probe explains the local route switch on a fresh wrench click");
        test.expect(!a.changeRoute(world, first, owner), "an active route cannot be rerouted under a traveller");
        signal(first, true);
        test.later(10, () -> {
            test.expect(!a.changeRoute(world, first, UUID.randomUUID()), "a visitor cannot reroute another player's portal");
            CanisterTests.FORBID.set(block(first));
            try {
                test.expect(!a.changeRoute(world, first, owner), "a native Use veto blocks the gate's local setting");
            } finally {
                CanisterTests.FORBID.remove();
            }
            var policy = MachinePermissions.register(c -> owner.equals(c.builder()) && c.world() == world
                && WrenchInteraction.ID.equals(c.action()) ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            try {
                test.expect(!a.changeRoute(world, first, owner), "local pairing respects the wrench claim");
            } finally {
                policy.close();
            }
            click(first);
            bar.getInventory().setItemStackForSlot((short) 0, new ItemStack("Rock_Stone"), false);
            test.later(5, () -> {
                test.expect(!a.local() && a.cargoMarker(world, first) != null, "a changed hand cancels the queued wrench action");
                bar.getInventory().setItemStackForSlot((short) 0, tool, false);
                click(first);
            });
            test.later(10, () -> {
                var restored = FieldRift.CODEC.decode(FieldRift.CODEC.encode(a, new ExtraInfo()), new ExtraInfo());
                test.expect(a.local() && restored.local() && !restored.linked() && restored.cargoMarker(world, first) == null,
                    "a waiting local route survives reload and revokes the old cargo destination");
                signal(first, false);
            });
            test.later(23, () -> {
                test.expect(a.local() && !a.linked() && !b.local() && !b.linked(),
                    "one local request cannot take the second gate out of realm travel");
                signal(first, true);
                signal(second, true);
            });
            test.later(34, () -> {
                test.expect(a.changeRoute(world, first, owner) && !a.local() && a.cargoMarker(world, first) == null
                        && a.changeRoute(world, first, owner), "wrenching back to realm travel does not restore old cargo authorization");
                near(second);
                click(second);
            });
            test.later(41, () -> {
                test.expect(a.local() && b.local() && !a.linked() && !b.linked(),
                    "matching gates wait for both pause signals to clear");
                bar.getInventory().setItemStackForSlot((short) 0, prior, false);
                bar.setActiveSlot(old, ref, ref.getStore());
                signal(first, false);
                signal(second, false);
                test.later(12, next);
            });
        });
    }
}
