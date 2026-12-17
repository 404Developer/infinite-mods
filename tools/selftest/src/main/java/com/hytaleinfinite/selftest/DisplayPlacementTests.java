package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.instruments.InstrumentPlacement;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

record DisplayPlacementTests(SelfTest test, World world, Vector3i at) {
    void run(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var hand = bar.getInventory();
        short slot = bar.getActiveSlot();
        var before = hand.getItemStack(slot);
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var initial = new Rotation3f(head.getRotation());
        int x = at.x, y = at.y, z = at.z;
        for (int i = -1; i <= 4; i++) for (int j = -1; j <= 4; j++) test.place(x + i, y, z + j, "air", UP);
        visitor.stand(x + .5, y - 1, z + 3.5);
        for (var side : Direction.ALL) {
            var turn = InstrumentPlacement.align(world, at, Instruments.TUBE, side, RotationTuple.NONE);
            test.expect(turn != null && Direction.of(Blocks.rotate(turn, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(turn, 0, 0, 1)) == (side.dy == 0 ? side : SOUTH),
                "tube stays upright on " + side);
        }
        var ids = List.of(Instruments.BOARD, Instruments.TUBE, LinearMotion.CONTACT);
        int delay = 6;
        for (var id : ids) {
            boolean contact = LinearMotion.CONTACT.equals(id);
            test.later(delay, () -> {
                hand.setItemStackForSlot(slot, new ItemStack(id, 3), false);
                var rotation = contact ? RotationTuple.get(Blocks.rotationFacing(SOUTH)) : RotationTuple.NONE;
                for (int i = 0; i < (contact ? 1 : 2); i++) {
                    test.expect(Blocks.place(world, x + i, y, z, id, rotation), "align a starting " + id);
                }
                var eye = BlockHit.eye(store, ref);
                var target = new Vector3d(x + (contact ? .5 : .8), y + .5, z + 1);
                head.setRotation(Rotation3f.lookAt(target.sub(eye)));
                visitor.forgetParticles();
            });
            delay += Math.max(12, world.getTps() / 2);
            test.later(delay, () -> {
                var event = new PlaceBlockEvent(world.getChunkStore(), hand.getItemStack(slot),
                    new Vector3i(x, y, z + 1), RotationTuple.NONE);
                store.invoke(ref, event);
                var target = contact ? new Vector3i(x, y, z + 1) : new Vector3i(x + 2, y, z);
                var facing = Direction.of(contact ? Blocks.rotate(event.getRotation(), 0, 1, 0)
                    : Blocks.rotate(event.getRotation(), 0, 0, 1));
                test.expect(visitor.particles().stream().anyMatch(p -> p.startsWith("Kinetic_Blueprint_Outline")),
                    "private preview for " + id + " · " + visitor.particles());
                test.expect(!event.isCancelled() && event.getTargetBlock().equals(target) && facing == (contact ? NORTH : SOUTH)
                    && hand.getItemStack(slot).getQuantity() == 3,
                    "native placement chooses the matching end of " + id + " · " + event.getTargetBlock() + " " + facing);
                if (!contact) {
                    test.place(x + 2, y, z, "Rock_Stone", UP);
                    var blocked = new PlaceBlockEvent(world.getChunkStore(), hand.getItemStack(slot),
                        new Vector3i(x, y, z + 1), RotationTuple.NONE);
                    store.invoke(ref, blocked);
                    test.expect(blocked.isCancelled(), "a solid stop blocks the extension of " + id);
                }
                for (int i = 0; i <= 2; i++) test.place(x + i, y, z, "air", UP);
            });
            delay += 4;
        }
        test.later(delay, () -> {
            hand.setItemStackForSlot(slot, before, false);
            head.setRotation(initial);
            new BoardLetterTests(test, world, at).run(() -> new DisplayPairingTests(test, world, at).run(visitor, then));
        });
    }
}
