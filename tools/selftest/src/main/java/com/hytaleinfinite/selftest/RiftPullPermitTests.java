package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.FieldRift;
import org.bson.BsonDocument;
import org.joml.Vector3i;

/** Exercise a real paused gate after a paid pull. Only the final confirmation may survive shutdown. */
record RiftPullPermitTests(SelfTest test, World world, long pos, PretendPlayer owner) {
    private FieldRift gate() { return Accelerators.rift(world, pos); }

    private Vector3i at() { return new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)); }

    private BsonDocument save() { return FieldRift.CODEC.encode(gate(), new ExtraInfo()).asDocument(); }

    @SuppressWarnings("unchecked")
    private void load(FieldRift copy) {
        var type = (ComponentType<ChunkStore, FieldRift>) ChunkStore.REGISTRY.getData().getComponentType("CircuitryFieldRift");
        var block = BlockModule.getBlockEntity(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        block.getStore().putComponent(block, type, copy);
    }

    static boolean running(World world, long pos) {
        return Inspector.inspect(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).stream()
            .anyMatch(s -> s.contains("Unattended pulls on"));
    }

    void click() {
        var ref = owner.ref().getReference();
        boolean[] sent = {false};
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (ref.equals(chunk.getReferenceTo(i))) sent[0] = Accelerators.wrenchPulls(world, buffer, ref, at());
            }
        });
        test.expect(sent[0], "dispatch the wrench's first ability at the paused gate");
    }

    void authorize(Runnable done) {
        var ref = owner.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        byte slot = bar.getActiveSlot();
        bar.setActiveSlot((byte) 0, ref, store);
        var held = bar.getInventory().getItemStack((short) 0);
        var wrench = new ItemStack(WrenchInteraction.ID);
        bar.getInventory().setItemStackForSlot((short) 0, wrench, false);
        var at = at();
        owner.stand(at.x - 2.5, at.y, at.z + .5);
        int gap = Math.max(10, world.getTps() / 2);
        var original = save();
        BsonDocument[] previous = new BsonDocument[1];
        test.expect(!running(world, pos) && original.containsKey("Contact") && original.containsKey("Pulls"),
            "neither a contact grant nor an in-flight pull authorizes unattended destruction");
        CanisterTests.FORBID.set(at);
        click();
        test.later(gap, () -> {
            CanisterTests.FORBID.remove();
            test.expect(original.equals(save()), "a native Use veto prevents unattended approval");
            click();
            bar.getInventory().setItemStackForSlot((short) 0, new ItemStack("Rock_Stone"), false);
        });
        test.later(2 * gap, () -> {
            bar.getInventory().setItemStackForSlot((short) 0, wrench, false);
            click();
        });
        test.later(3 * gap, () -> {
            test.expect(original.equals(save()) && owner.messages().contains("circuitry.accelerator.confirmPulls"),
                "a switched hand cannot prime approval and a fresh request produces only a warning");
            click();
        });
        test.later(4 * gap, () -> {
            var snapshot = save();
            previous[0] = snapshot;
            test.expect(running(world, pos) && snapshot.containsKey("UnattendedPulls"),
                "the second deliberate action authorizes the original gate");
            var gate = gate();
            load(gate.clone());
            test.expect(!running(world, pos) && !save().containsKey("UnattendedPulls"),
                "a cloned gate cannot inherit the pulling program");
            load(gate.cloneSerializable());
            test.expect(!running(world, pos) && save().equals(snapshot), "a detached save snapshot is inert if attached directly");
            load(FieldRift.CODEC.decode(snapshot, new ExtraInfo()));
            test.expect(running(world, pos), "only the original installation accepts the saved approval");
            click();
        });
        test.later(5 * gap, () -> {
            test.expect(!running(world, pos) && original.equals(save()), "one action stops unattended work without losing a paid pull");
            load(FieldRift.CODEC.decode(previous[0], new ExtraInfo()));
            test.expect(!running(world, pos), "an old program cannot restart the stopped installation at the same position");
            click();
        });
        test.later(6 * gap, this::click);
        test.later(7 * gap, () -> {
            var saved = save();
            var id = owner.ref().getUuid();
            test.expect(running(world, pos) && gate().changeReach(world, pos, id) && !running(world, pos)
                    && gate().changeReach(world, pos, id), "even a round trip through another reach revokes approval");
            load(FieldRift.CODEC.decode(saved, new ExtraInfo()));
            test.expect(!running(world, pos), "replaying the old program cannot reverse the owner's reach change");
            click();
        });
        test.later(8 * gap, this::click);
        test.later(9 * gap, () -> {
            test.expect(running(world, pos) && gate().extended() && save().containsKey("Pulls") && save().containsKey("Contact"),
                "fresh approval preserves the separate contact, range and previously committed payment");
            bar.getInventory().setItemStackForSlot((short) 0, held, false);
            bar.setActiveSlot(slot, ref, store);
            done.run();
        });
    }
}
