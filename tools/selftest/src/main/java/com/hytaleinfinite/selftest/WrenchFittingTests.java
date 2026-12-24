package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.circuitry.transport.ItemPipe;
import java.util.List;
import org.bson.BsonInt32;
import org.bson.BsonInt64;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Drive the real primary wrench interaction on a server player. Only one native break may pay. */
record WrenchFittingTests(SelfTest test, World world, PretendPlayer visitor, InventoryComponent.Hotbar bar,
                          short slot, Vector3i at) {
    private static final String PIPE = "Circuitry_Item_Pipe";
    private static final String CABLE = "Circuitry_Cable";
    private static final List<String> PARTS = List.of(CABLE, "Circuitry_Advanced_Cable", "Circuitry_Ultimate_Cable",
        "Circuitry_Framed_Cable", "Circuitry_Framed_Advanced_Cable", "Circuitry_Framed_Ultimate_Cable",
        "Circuitry_Cable_Duct", "Circuitry_Advanced_Cable_Duct", "Circuitry_Ultimate_Cable_Duct",
        PIPE, "Circuitry_Framed_Item_Pipe", "Circuitry_Glass_Item_Pipe", "Circuitry_Item_Pipe_Duct",
        "Circuitry_Fluid_Pipe", "Circuitry_Framed_Fluid_Pipe", "Circuitry_Fluid_Pipe_Duct", "Circuitry_Machine_Frame");

    private void equip(ItemStack stack) { bar.getInventory().setItemStackForSlot(slot, stack, false); }
    private void put(String id) { test.place(at.x, at.y, at.z, id, Direction.UP); }
    private BlockType block() { return Blocks.type(world, at.x, at.y, at.z); }
    private void clear() { if (block() != BlockType.EMPTY) put("air"); }

    private boolean click() {
        var ref = visitor.ref().getReference();
        var root = HeldToolAssetTests.binding(new ItemStack(WrenchInteraction.ID), InteractionType.Primary);
        var action = Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]);
        boolean[] queued = {false};
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!ref.equals(chunk.getReferenceTo(i))) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, ref, InteractionType.Primary, buffer);
                if (action instanceof WrenchInteraction wrench) {
                    queued[0] = wrench.interact(world, buffer, context, context.getHeldItem(), new Vector3i(at));
                }
            }
        });
        return queued[0];
    }

    void run(Runnable done) {
        var ref = visitor.ref().getReference();
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        var before = new Vector3d(body.getPosition());
        var eye = BlockHit.eye(ref.getStore(), ref);
        var pos = new Vector3d(before).add(0, at.y + .5 - eye.y, 0);
        visitor.stand(pos.x, pos.y, pos.z);
        var motion = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
        var old = new MovementStates(motion.getMovementStates());
        var crouch = new MovementStates(old);
        crouch.crouching = true;
        var previous = bar.getInventory().getItemStack(slot);
        var tool = new ItemStack(WrenchInteraction.ID);
        equip(tool);
        put(PIPE);
        test.later(3, () -> {
            test.expect(!click(), "standing primary does not take a pipe");
            motion.setMovementStates(crouch);
            test.expect(BlockHit.of(world, ref.getStore(), ref, at) != null, "the wrench eye ray intersects a real pipe");
            var veto = BreakGuard.protect(world, at);
            boolean queued = click();
            test.later(3, () -> {
                veto.close();
                test.expect(queued && veto.denied() == 1 && visitor.ref().getUuid().equals(veto.actor())
                        && block() != BlockType.EMPTY, "one native break refusal protects a pipe from the wrench");
                var changed = BreakGuard.observe(world, at, () -> equip(new ItemStack("Ingredient_Bar_Iron")));
                click();
                test.later(3, () -> {
                    changed.close();
                    test.expect("Ingredient_Bar_Iron".equals(bar.getInventory().getItemStack(slot).getItemId())
                            && block() != BlockType.EMPTY, "the wrench must remain held through the break callbacks");
                    equip(tool);
                    var denied = MachinePermissions.register(c -> WrenchInteraction.ID.equals(c.action())
                        ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                    click();
                    test.later(3, () -> {
                        denied.close();
                        test.expect(block() != BlockType.EMPTY, "machine permissions still protect quick pickups");
                        guarded(() -> catalogue(0, () -> {
                            equip(previous);
                            motion.setMovementStates(old);
                            visitor.stand(before.x, before.y, before.z);
                            done.run();
                        }));
                    });
                });
            });
        });
    }

    @SuppressWarnings("unchecked")
    private void guarded(Runnable done) {
        var pipe = (ComponentType<ChunkStore, ItemPipe>) ChunkStore.REGISTRY.getData().getComponentType("CircuitryItemPipe");
        var ore = new ItemStack("Ingredient_Bar_Iron", 3);
        var guard = BreakGuard.observe(world, at, () -> {
            var source = BlockModule.getBlockEntity(world, at.x, at.y, at.z);
            var data = ItemPipe.CODEC.encode(ItemPipe.at(world, at.x, at.y, at.z), new ExtraInfo()).asDocument();
            data.put("Pending", ItemStack.CODEC.encode(ore, new ExtraInfo()));
            source.getStore().putComponent(source, pipe, ItemPipe.CODEC.decode(data, new ExtraInfo()));
        });
        click();
        test.later(3, () -> {
            guard.close();
            var item = ItemPipe.at(world, at.x, at.y, at.z);
            var actual = item == null ? null : ItemPipe.CODEC.encode(item, new ExtraInfo()).asDocument();
            test.expect(actual != null && actual.containsKey("Pending")
                    && ore.equals(ItemStack.CODEC.decode(actual.get("Pending"), new ExtraInfo())),
                "a remainder arriving during approval blocks pickup");
            if (actual != null) {
                var source = BlockModule.getBlockEntity(world, at.x, at.y, at.z);
                actual.remove("Pending");
                actual.put("Closed", new BsonInt32(16));
                source.getStore().putComponent(source, pipe, ItemPipe.CODEC.decode(actual, new ExtraInfo()));
                test.expect(!click(), "a player-closed pipe keeps its connection settings");
            }
            clear();
            put(CABLE);
            test.later(3, () -> {
                var changed = BreakGuard.observe(world, at, () -> {
                    var source = BlockModule.getBlockEntity(world, at.x, at.y, at.z);
                    var type = EnergyCable.getComponentType();
                    var data = EnergyCable.CODEC.encode(BlockEntities.get(type, world, at.x, at.y, at.z), new ExtraInfo()).asDocument();
                    data.put("Energy", new BsonInt64(1));
                    source.getStore().putComponent(source, type, EnergyCable.CODEC.decode(data, new ExtraInfo()));
                });
                click();
                test.later(3, () -> {
                    changed.close();
                    test.expect(changed.actor() != null && block() != BlockType.EMPTY,
                        "one E arriving during approval protects the cable");
                    clear();
                    put("Circuitry_High_Capacity_Battery");
                    test.later(3, () -> {
                        test.expect(!click() && block() != BlockType.EMPTY, "quick pickup excludes even an empty battery");
                        clear();
                        done.run();
                    });
                });
            });
        });
    }

    @SuppressWarnings("unchecked")
    private void used(String id) {
        var ref = BlockModule.getBlockEntity(world, at.x, at.y, at.z);
        if (PIPE.equals(id)) {
            var kind = (ComponentType<ChunkStore, ItemPipe>) ChunkStore.REGISTRY.getData().getComponentType("CircuitryItemPipe");
            var data = ItemPipe.CODEC.encode(ref.getStore().getComponent(ref, kind), new ExtraInfo()).asDocument();
            data.put("Origin", new BsonInt64(BlockPos.pack(at.x - 1, at.y, at.z)));
            ref.getStore().putComponent(ref, kind, ItemPipe.CODEC.decode(data, new ExtraInfo()));
        } else if ("Circuitry_Fluid_Pipe".equals(id)) {
            var kind = (ComponentType<ChunkStore, FluidPipe>) ChunkStore.REGISTRY.getData().getComponentType("CircuitryFluidPipe");
            var data = FluidPipe.CODEC.encode(ref.getStore().getComponent(ref, kind), new ExtraInfo()).asDocument();
            data.put("Next", new BsonInt32(2));
            ref.getStore().putComponent(ref, kind, FluidPipe.CODEC.decode(data, new ExtraInfo()));
        }
    }

    private void catalogue(int i, Runnable done) {
        if (i == PARTS.size()) {
            done.run();
            return;
        }
        String id = PARTS.get(i);
        boolean linked = !id.equals("Circuitry_Machine_Frame");
        if (linked) test.place(at.x + 1, at.y, at.z, id, Direction.UP);
        put(id);
        test.later(4, () -> {
            used(id);
            long cell = BlockPos.pack(at.x, at.y, at.z);
            if (linked) test.expect(FieldFixtures.player(world, cell, block(), visitor.ref().getUuid()) == null,
                "automatic and drill paths still reject the joined line · " + id);
            boolean queued = click();
            test.later(4, () -> {
                int drops = 0;
                for (var ref : DroppedItems.within(world, new Vector3d(at).sub(2, 2, 2), new Vector3d(at).add(3, 3, 3))) {
                    var stack = ref.getStore().getComponent(ref, ItemComponent.getComponentType()).getItemStack();
                    if (id.equals(stack.getItemId())) drops += stack.getQuantity();
                }
                test.expect(queued && block() == BlockType.EMPTY && drops == 1
                        && (!linked || id.equals(Blocks.withoutState(Blocks.type(world, at.x + 1, at.y, at.z)).getId())),
                    "crouch primary recovers one " + id + " and leaves its neighbor · " + queued + " / " + drops);
                clear();
                if (linked) test.place(at.x + 1, at.y, at.z, "air", Direction.UP);
                catalogue(i + 1, done);
            });
        });
    }
}
