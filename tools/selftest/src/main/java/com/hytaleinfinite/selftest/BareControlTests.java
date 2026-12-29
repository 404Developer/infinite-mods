package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionSyncData;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import com.hytaleinfinite.circuitry.transport.ItemPipe;
import com.hytaleinfinite.circuitry.transport.ItemSplitter;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** The block's native Use chain must operate without the wrench or a second user interface. */
record BareControlTests(SelfTest test, World world, PretendPlayer visitor, InventoryComponent.Hotbar bar,
                        short slot, Vector3i at) {
    private static final List<String> PIPES = List.of("Item_Pipe", "Glass_Item_Pipe", "Framed_Item_Pipe",
        "Item_Pipe_Duct", "Fluid_Pipe", "Framed_Fluid_Pipe", "Fluid_Pipe_Duct");

    private void equip(ItemStack stack) { bar.getInventory().setItemStackForSlot(slot, stack, false); }
    private void put(int dx, String id) { test.place(at.x + dx, at.y, at.z, id, Direction.UP); }
    private ItemSplitter splitter() { return ItemSplitter.at(world, at.x, at.y, at.z); }
    private String state() { return Blocks.state(world, at.x, at.y, at.z); }

    /** Send the hit that a client would give the block interaction after the server resolves its root. */
    boolean use() { return use(true); }

    /** Native chests use the game's Open_Container root, which also accepts held Use. */
    boolean use(boolean requireNewClick) {
        var block = Blocks.type(world, at.x, at.y, at.z);
        var key = block.getInteractions() == null ? null : block.getInteractions().get(InteractionType.Use);
        var root = key == null ? null : RootInteraction.getAssetMap().getAsset(key);
        if (!test.expect(root != null && (!requireNewClick || root.toPacket().requireNewClick),
                (requireNewClick ? "a separate Use binding survives in " : "a Use binding exists in ") + block.getId() + " / " + state())) return false;
        var ref = visitor.ref().getReference();
        boolean[] queued = {false};
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!ref.equals(chunk.getReferenceTo(i))) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, ref, InteractionType.Use, buffer);
                var position = new BlockPosition(at.x, at.y, at.z);
                var meta = context.getMetaStore();
                meta.putMetaObject(Interaction.TARGET_CHUNK_GRID, world.getChunkStore());
                meta.putMetaObject(Interaction.TARGET_BLOCK, position);
                meta.putMetaObject(Interaction.TARGET_BLOCK_RAW, position);
                meta.putMetaObject(Interaction.TARGET_BLOCK_TYPE, block);
                meta.putMetaObject(Interaction.TARGET_BLOCK_ROTATION_INDEX, Blocks.rotation(world, at.x, at.y, at.z).index());
                var chain = manager.initChain(InteractionType.Use, context, root, -1, position, false);
                if (!manager.applyRules(context, chain.getChainData(), InteractionType.Use, root)) continue;
                var first = chain.getOrCreateInteractionEntry(0);
                var hit = new InteractionSyncData(first.getServerState());
                hit.blockPosition = position;
                hit.chunkGridNetworkId = context.getTargetChunkGridNetworkId();
                hit.state = InteractionState.Finished;
                hit.progress = 1;
                if (!first.setClientState(hit)) continue;
                manager.executeChain(ref, buffer, chain);
                queued[0] = !Interaction.failed(chain.getServerState());
            }
        });
        return queued[0];
    }

    void run(Runnable done) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var body = store.getComponent(ref, TransformComponent.getComponentType());
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var states = new MovementStates(motion.getMovementStates());
        var previous = bar.getInventory().getItemStack(slot);
        var old = new Vector3d(body.getPosition());
        var look = new Rotation3f(head.getRotation());
        equip(null);
        double eye = BlockHit.eye(store, ref).y - old.y;
        head.setRotation(Rotation3f.lookAt(.001, 0, -1));
        visitor.stand(at.x + .84, at.y + .5 - eye, at.z + 3.5);
        int delay = Math.max(8, world.getTps() / 2 + 3);
        int step = 1;
        for (var id : PIPES) {
            boolean fluid = id.contains("Fluid");
            test.later(step, () -> {
                put(0, "air");
                put(1, "air");
            });
            test.later(step + 2, () -> {
                put(1, fluid ? FluidTank.BLOCK : "Furniture_Crude_Chest_Small");
                put(0, "Circuitry_" + id);
            });
            test.later(step + delay, () -> test.expect(use(), "direct Use reaches the installed " + id));
            test.later(step + 2 * delay, () -> {
                test.expect(pulls(fluid), "bare Use selects the machine outlet on " + id);
                test.expect(use(), "direct Use reaches the extracting state of " + id);
            });
            test.later(step + 3 * delay, () -> test.expect(!pulls(fluid) && open(fluid),
                "second bare Use restores a connected intake on " + id));
            step += 3 * delay + 1;
        }
        test.later(step, () -> {
            int[] checks = {0};
            var claim = MachinePermissions.register(c -> {
                if (c.world() != world || c.x() != at.x + 1 || c.y() != at.y || c.z() != at.z
                        || c.kind() != MachinePermissions.Kind.USE) return MachinePermissions.Decision.PASS;
                if (visitor.ref().getUuid().equals(c.builder())) checks[0]++;
                return MachinePermissions.Decision.DENY;
            });
            use();
            test.later(delay - 1, () -> {
                claim.close();
                test.expect(!pulls(true) && checks[0] > 0, "a claim over only the adjacent tank blocks direct extraction");
            });
        });
        test.later(step + delay, () -> {
            put(0, "air");
            put(1, "air");
            put(0, "Circuitry_Item_Splitter");
        });
        test.later(step + 2 * delay, this::use);
        test.later(step + 3 * delay, () -> {
            test.expect(splitter().output(Direction.SOUTH), "bare Use of the south face selects a splitter output");
            var mode = splitter().mode();
            var crouch = new MovementStates(states);
            crouch.crouching = true;
            motion.setMovementStates(crouch);
            test.expect(use(), "the crouched operator can use a splitter that already has an output");
            test.later(delay - 1, () -> {
                test.expect(splitter().output(Direction.SOUTH) && mode != splitter().mode(),
                    "crouch Use of that same face changes only the splitter mode");
                motion.setMovementStates(states);
            });
        });
        test.later(step + 4 * delay, () -> {
            equip(new ItemStack(WrenchInteraction.ID));
            use();
        });
        test.later(step + 5 * delay, () -> {
            test.expect(splitter().output(Direction.SOUTH), "Use while holding a wrench cannot double-toggle the port");
            equip(null);
            use();
        });
        test.later(step + 6 * delay, () -> {
            test.expect(!splitter().output(Direction.SOUTH), "Use returns a splitter output to input");
            put(0, "air");
            put(0, Accelerators.CHANNEL);
        });
        test.later(step + 7 * delay, () -> {
            String before = state();
            CanisterTests.FORBID.set(new Vector3i(at));
            use();
            test.later(delay - 1, () -> {
                CanisterTests.FORBID.remove();
                test.expect(before.equals(state()), "a native Use veto leaves field steering alone");
            });
        });
        test.later(step + 8 * delay, () -> test.expect(use(), "the Field Channel receives a new Use after a denial"));
        test.later(step + 9 * delay, () -> {
            test.expect(state().startsWith("Left"), "bare Use steers the Field Channel left");
            use();
        });
        test.later(step + 10 * delay, () -> {
            test.expect(state().startsWith("Right"), "the left-hand channel retains Use for steering right");
            use();
        });
        test.later(step + 11 * delay, () -> {
            test.expect(!state().startsWith("Left") && !state().startsWith("Right"),
                "the right-hand channel retains Use for returning to straight");
            put(0, "air");
            limits(delay, () -> {
                visitor.stand(old.x, old.y, old.z);
                head.setRotation(look);
                equip(previous);
                done.run();
            });
        });
    }

    private void limits(int delay, Runnable done) {
        put(1, PortableTank.SMALL);
        put(0, "Circuitry_Fluid_Pipe_Duct");
        test.later(delay, () -> {
            test.expect(StorageUse.setFlow(world, at.x + 1, at.y, at.z, SideMode.IMPORT),
                "set the adjoining storage to accept only");
            use();
        });
        test.later(2 * delay, () -> {
            test.expect(!pulls(true) && StorageUse.flow(world, at.x + 1, at.y, at.z) == SideMode.IMPORT,
                "empty-hand control cannot change a restricted storage valve");
            StorageUse.setFlow(world, at.x + 1, at.y, at.z, SideMode.BOTH);
            var entry = new ItemStack("Rock_Stone");
            var claim = MachinePermissions.register(c -> {
                if (c.world() == world && c.x() == at.x && c.y() == at.y && c.z() == at.z
                        && c.kind() == MachinePermissions.Kind.USE) equip(entry);
                return MachinePermissions.Decision.PASS;
            });
            use();
            test.later(delay - 1, () -> {
                claim.close();
                test.expect(!pulls(true) && entry.equals(bar.getActiveItem()),
                    "a hand change during permission checks cancels the selected operation");
                equip(null);
            });
        });
        test.later(3 * delay, () -> {
            var east = new BlockHit(Direction.EAST, .5, 0, 0);
            PipeInteraction.adjust(world, at.x, at.y, at.z, east);
            PipeInteraction.adjust(world, at.x, at.y, at.z, east);
            test.expect(!open(true), "the wrench can still shut the machine end");
            use();
        });
        test.later(4 * delay, () -> {
            test.expect(!open(true), "empty-hand Use leaves a closed joint closed");
            put(0, "air");
            put(1, "air");
            done.run();
        });
    }

    private boolean pulls(boolean fluid) {
        return fluid ? FluidPipe.at(world, at.x, at.y, at.z).pulls(Direction.EAST)
            : ItemPipe.at(world, at.x, at.y, at.z).pulls(Direction.EAST);
    }

    private boolean open(boolean fluid) {
        return fluid ? FluidPipe.at(world, at.x, at.y, at.z).open(Direction.EAST)
            : ItemPipe.at(world, at.x, at.y, at.z).open(Direction.EAST);
    }
}
