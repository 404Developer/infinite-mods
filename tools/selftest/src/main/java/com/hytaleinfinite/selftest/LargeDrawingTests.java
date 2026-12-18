package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.blueprint.BlueprintArchive;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.blueprint.SurveyInteraction;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Two clicks span four sections. Only three of the 45,448 positions hold building materials. */
record LargeDrawingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SCROLL = "Kinetic_Blueprint";

    private void useScroll(PretendPlayer visitor, Vector3i target) {
        var ref = visitor.ref().getReference();
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!chunk.getReferenceTo(i).equals(ref)) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, ref, InteractionType.Secondary, buffer);
                SurveyInteraction.use(world, buffer, context, context.getHeldItem(), target);
            }
        });
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var original = motion.getMovementStates();
        var old = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        byte active = bar.getActiveSlot();
        var saved = bar.getInventory().getItemStack((short) 0);
        var states = new MovementStates();
        states.onGround = true;
        visitor.keepUp(true);
        motion.setMovementStates(states);
        visitor.stand(x + 11.5, y + 52, z + 9.5);
        var low = new Vector3i(x, y, z);
        var high = new Vector3i(x + 22, y + 103, z + 18);
        Blocks.place(world, x, y, z, "Rock_Stone", UP);
        Blocks.place(world, x + 1, y, z, "Rock_Basalt", UP);
        Blocks.place(world, high.x, high.y, high.z, "Wood_Hardwood_Planks", UP);
        test.expect(Bonds.join(world, BlockPos.pack(x, y, z), BlockPos.pack(x + 1, y, z)) == 1, "join the foot of a tall drawing");
        bar.setActiveSlot((byte) 0, ref, store);
        var hand = bar.getInventory();
        hand.setItemStackForSlot((short) 0, new ItemStack(SCROLL), false);
        useScroll(visitor, low);
        var corner = hand.getItemStack((short) 0);
        useScroll(visitor, high);
        test.expect(corner.getFromMetadataOrNull("KineticCorner", Codec.LONG) != null
            && corner.equals(hand.getItemStack((short) 0)), "a tall selection keeps its corner while surveying");
        var reader = new BlueprintStation();
        Runnable finish = () -> {
            hand.setItemStackForSlot((short) 0, saved, false);
            bar.setActiveSlot(active, ref, store);
            motion.setMovementStates(original);
            visitor.stand(old.x, old.y, old.z);
            Blocks.place(world, x, y, z, "air", UP);
            Blocks.place(world, x + 1, y, z, "air", UP);
            Blocks.place(world, high.x, high.y, high.z, "air", UP);
            then.run();
        };
        test.later(2, () -> bar.setActiveSlot((byte) 1, ref, store));
        test.later(4, () -> bar.setActiveSlot((byte) 0, ref, store));
        test.later(17, () -> {
            test.expect(corner.equals(hand.getItemStack((short) 0)), "swapping away cancels the scan even after returning to that slot");
            useScroll(visitor, high);
            test.when(() -> reader.accepts(0, hand.getItemStack((short) 0)), 60, () -> {
                var item = hand.getItemStack((short) 0);
                if (!test.expect(reader.accepts(0, item), "resume from the original corner and complete the survey")) {
                    finish.run();
                    return;
                }
                var savedSheet = ItemStack.CODEC.decode(ItemStack.CODEC.encode(item, new ExtraInfo()), new ExtraInfo());
                reader.inventory().setItemStackForSlot((short) 0, savedSheet);
                test.expect(reader.total() == 3 && "23 × 104 × 19".equals(reader.dimensions()),
                    "keep three sparse blocks in a 104-high drawing through an item save · " + reader.dimensions());
                String payload = item.getFromMetadataOrNull("KineticDrawing", Codec.STRING);
                test.expect(payload != null && payload.startsWith("KBP3:") && payload.length() < 300
                    && !reader.accepts(0, item.withMetadata("KineticDrawing", Codec.STRING, payload.substring(0, payload.length() - 4))),
                    "a compact drawing rejects a truncated checksum");
                var owner = visitor.ref().getUuid();
                var transfer = BlueprintArchive.request(owner, 9, false, true, true, savedSheet)
                    .thenCompose(done -> BlueprintArchive.request(owner, 9, false, false, false, null));
                test.when(transfer::isDone, 90, () -> {
                    var result = transfer.getNow(null);
                    var bag = new SimpleItemContainer((short) 1);
                    bag.setItemStackForSlot((short) 0, new ItemStack(SCROLL));
                    test.expect(result != null && result.copyTo(bag).startsWith("Copied 3")
                        && savedSheet.equals(bag.getItemStack((short) 0)), "large drawings keep both glued faces and distant coordinates in file 9");
                    finish.run();
                });
            });
        });
    }
}
