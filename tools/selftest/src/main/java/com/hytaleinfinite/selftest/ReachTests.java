package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.protocol.InputKey;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.type.inputaction.InputActionDefinition;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseEntityEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.modules.interaction.event.InteractionChainStartEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Implant;
import com.hytaleinfinite.circuitry.augmentation.ReachActions;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.FieldRay;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A real secondary chain, native inventory window and a creature with a registered Use action. */
record ReachTests(SelfTest test, World world, int x, int y, int z) {
    private static final String OAK = "Wood_Hardwood_Planks";
    private static final ThreadLocal<Vector3i> FORBID = new ThreadLocal<>();
    private static Ref<EntityStore> creature;
    private static boolean reject, redirect;
    private static int greetings, uses, denied;

    static void setup(JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new Placement());
        plugin.getEntityStoreRegistry().registerSystem(new Redirect());
        plugin.getEntityStoreRegistry().registerSystem(new Use());
        plugin.getCodecRegistry(Interaction.CODEC).register("SelfTestGreeting", Greeting.class, Greeting.CODEC);
    }

    static final class Placement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placement() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (event.getTargetBlock().equals(FORBID.get())) {
                denied++;
                event.setCancelled(true);
            }
        }
    }

    static final class Redirect extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        Redirect() { super(UseBlockEvent.Pre.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            if (redirect) {
                event.getContext().getTargetBlockRaw().x += 2;
                redirect = false;
            }
        }
    }

    static final class Use extends EntityEventSystem<EntityStore, UseEntityEvent.Pre> {
        Use() { super(UseEntityEvent.Pre.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseEntityEvent.Pre event) {
            if (creature != null && creature.equals(event.getTargetEntity())) {
                uses++;
                if (reject) event.setCancelled(true);
            }
        }
    }

    public static final class Greeting extends SimpleInstantInteraction {
        public static final BuilderCodec<Greeting> CODEC = BuilderCodec.builder(Greeting.class, Greeting::new, SimpleInstantInteraction.CODEC).build();
        @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }
        @Override protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context, @Nonnull CooldownHandler cooldown) {
            if (type == InteractionType.Use && creature != null && creature.equals(context.getTargetEntity())) greetings++;
            context.getState().state = InteractionState.Finished;
        }
    }

    private void put(int offset, String block) {
        test.place(x, y, z + offset, block, Direction.UP);
    }

    private void point(PretendPlayer visitor, double distance) {
        var ref = visitor.ref().getReference();
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
        head.setRotation(Rotation3f.lookAt(.001, 0, -1));
        double height = TargetUtil.getLook(ref, ref.getStore()).getPosition().y - body.getPosition().y;
        visitor.stand(x + .5, y + .5 - height, z + distance + .5);
    }

    void run(PretendPlayer visitor, Runnable toggleRemote, Runnable done) {
        var player = visitor.ref();
        var ref = player.getReference();
        var store = ref.getStore();
        var body = store.getComponent(ref, Player.getComponentType());
        var main = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var bar = main.getInventory();
        short slot = main.getActiveSlot();
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var previous = bar.getItemStack(slot);
        int gap = Math.max(8, world.getTps() / 2);
        for (int i = 0; i <= 15; i++) put(i, "air");
        test.place(x, y - 1, z, "Rock_Stone", Direction.UP);
        put(0, "Rock_Stone");
        point(visitor, 11);
        var stack = new ItemStack(OAK, 4);
        bar.setItemStackForSlot(slot, stack, false);
        test.later(gap, () -> {
            denied = 0;
            FORBID.set(new Vector3i(x, y, z + 1));
            try {
                ReachActions.activate(world, player, true);
                test.expect(denied == 1 && stack.equals(bar.getItemStack(slot)) && Blocks.isClear(Blocks.type(world, x, y, z + 1)),
                    "a cancelled Remote placement at ten blocks preserves hand and destination");
            } finally {
                FORBID.remove();
            }
        });
        test.later(gap * 2, () -> {
            var manager = store.getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
            var type = InteractionType.Secondary;
            var context = InteractionContext.forInteraction(manager, ref, type, store);
            var root = RootInteraction.getAssetMap().getAsset(context.getRootInteractionId(type));
            var start = new InteractionChainStartEvent(manager.initChain(type, context, root, false));
            store.invoke(ref, start);
            test.expect(start.isCancelled(), "a native secondary click hands off distant block placement to Remote");
        });
        test.later(gap * 3, () -> {
            test.expect(OAK.equals(Blocks.type(world, x, y, z + 1).getId()) && bar.getItemStack(slot).getQuantity() == 3,
                "Remote placed exactly one plank on the exposed face and debited exactly one plank");
            put(1, "air");
            put(0, "air");
            put(0, "Signals_Lever");
            bar.removeItemStackFromSlot(slot, false);
        });
        test.later(gap * 4, () -> {
            CanisterTests.FORBID.set(new Vector3i(x, y, z));
            try {
                boolean used = ReachActions.activate(world, player, false);
                test.expect(!used && !Blocks.state(world, x, y, z).startsWith("On"), "a protected lever remains off");
            } finally {
                CanisterTests.FORBID.remove();
            }
        });
        test.later(gap * 4 + gap / 2, () -> {
            redirect = true;
            try {
                test.expect(!ReachActions.activate(world, player, false) && !redirect && !Blocks.state(world, x, y, z).startsWith("On"),
                    "a redirected block interaction cannot escape the original aim");
            } finally {
                redirect = false;
            }
        });
        test.later(gap * 5, () -> {
            var key = InputActionDefinition.getAssetMap().getAsset("Circuitry_Reach");
            test.expect(key != null && !key.isUnknown() && key.toPacket().scancode == InputKey.J,
                "the client receives a rebindable Reach action on J");
            visitor.input("Circuitry_Reach", InputActionTrigger.Started);
        });
        test.later(gap * 6, () -> {
            visitor.input("Circuitry_Reach", InputActionTrigger.Completed);
            test.expect(Blocks.state(world, x, y, z).startsWith("On"), "the Reach shortcut operates a distant lever by its registered Use interaction");
            put(0, "air");
            put(0, "Furniture_Crude_Chest_Small");
        });
        test.later(gap * 7, () -> {
            var box = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z);
            box.getItemContainer().setItemStackForSlot((short) 0, new ItemStack(OAK, 7));
            test.expect(ReachActions.activate(world, player, false), "request a native chest window eleven blocks away");
        });
        test.later(gap * 8, () -> {
            var box = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z);
            var view = box.getWindows().get(player.getUuid());
            test.expect(view != null && body.getWindowManager().getWindow(view.getId()) == view
                    && view.getItemContainer() == box.getItemContainer() && view.validate(ref, store),
                "Remote keeps the real chest open with its original contents");
            put(5, "Rock_Stone");
        });
        test.later(gap * 9, () -> {
            var box = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z);
            test.expect(!box.getWindows().containsKey(player.getUuid()) && box.getItemContainer().getItemStack((short) 0).getQuantity() == 7,
                "a new wall closes the distant window without losing or copying its stock");
            put(5, "air");
            put(0, "air");
            point(visitor, 6);
            var mock = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + .5, y, z + .5), new Rotation3f());
            creature = mock == null ? null : mock.first();
            greetings = 0;
            uses = 0;
        });
        for (int i = 10; i <= 13; i++) {
            int step = i;
            test.later(gap * step, () -> {
                if (!test.expect(creature != null && creature.isValid(), "a live creature for extended Use " + step)) return;
                var point = new Vector3d(x + .5, y, z + .5);
                store.getComponent(creature, TransformComponent.getComponentType()).setPosition(point);
                store.ensureAndGetComponent(creature, Interactions.getComponentType()).setInteractionId(InteractionType.Use, "SelfTest_Greeting");
                point(visitor, step == 10 ? 9 : 6);
                if (step == 11) put(2, "Rock_Stone");
                reject = step == 12;
                boolean used = ReachActions.activate(world, player, false);
                reject = false;
                if (step == 11) put(2, "air");
                test.expect(uses == Math.max(0, step - 11) && used == (step == 13) && greetings == (step == 13 ? 1 : 0), switch (step) {
                    case 10 -> "Remote does not multiply Lunge's entity interaction radius";
                    case 11 -> "Lunge never operates an entity behind a wall";
                    case 12 -> "the entity use event can refuse a distant interaction";
                    default -> "Lunge calls the creature's registered action once from six blocks away";
                });
            });
        }
        test.later(gap * 14, () -> {
            if (creature != null && creature.isValid()) store.removeEntity(creature, RemoveReason.REMOVE);
            var prop = EntityStore.REGISTRY.newHolder();
            var use = new Interactions();
            use.setInteractionId(InteractionType.Use, "SelfTest_Greeting");
            prop.addComponent(TransformComponent.getComponentType(), new TransformComponent(new Vector3d(x + .5, y, z + .5), Rotation3f.ZERO));
            prop.addComponent(BoundingBox.getComponentType(), new BoundingBox(new Box(-.35, 0, -.35, .35, 1, .35)));
            prop.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
            prop.addComponent(NetworkId.getComponentType(), new NetworkId(world.getEntityStore().takeNextNetworkId()));
            prop.addComponent(Interactable.getComponentType(), Interactable.INSTANCE);
            prop.addComponent(Interactions.getComponentType(), use);
            prop.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
            creature = store.addEntity(prop, AddReason.SPAWN);
        });
        test.later(gap * 15, () -> {
            point(visitor, 6);
            test.expect(ReachActions.activate(world, player, false) && greetings == 2 && uses == 3,
                "Lunge uses the registered action on a six-block distant non-living prop");
        });
        test.later(gap * 16, () -> {
            var mace = EquipmentTests.item(Equipment.MACE, 0);
            bar.setItemStackForSlot(slot, mace, false);
            point(visitor, 9);
            var aim = TargetUtil.getLook(ref, store);
            var hit = FieldRay.interact(world, ref, aim.getPosition(), aim.getDirection(), 9.5);
            boolean used = ReachActions.activate(world, player, false);
            test.expect(used && greetings == 3 && uses == 4 && mace.equals(bar.getItemStack(slot)),
                "Lunge and a depleted Storm Mace can use a prop nine blocks away · ray " + creature.equals(hit.target())
                    + " · use " + used + " · calls " + uses + " · actions " + greetings);
            if (creature != null && creature.isValid()) store.removeEntity(creature, RemoveReason.REMOVE);
            creature = null;
            put(0, "Signals_Lever");
            bar.setItemStackForSlot(slot, stack, false);
            point(visitor, 11);
        });
        test.later(gap * 17, () -> {
            test.expect(ReachActions.activate(world, player, false) && Blocks.state(world, x, y, z).startsWith("On")
                    && stack.equals(bar.getItemStack(slot)), "Remote uses the distant lever without consuming a held plank");
            visitor.stand(before.x, before.y, before.z);
            toggleRemote.run();
            point(visitor, 11);
        });
        test.later(gap * 18, () -> {
            test.expect(!Augmentations.active(player, Implant.DISTANT) && !ReachActions.activate(world, player, false)
                    && Blocks.state(world, x, y, z).startsWith("On"), "switching Remote off removes the extra reach");
            point(visitor, 8);
            bar.setItemStackForSlot(slot, EquipmentTests.item(Equipment.MACE, 50_000), false);
            test.expect(!ReachActions.activate(world, player, false) && Blocks.state(world, x, y, z).startsWith("On"),
                "Storm Mace reach never extends block Use");
            bar.setItemStackForSlot(slot, stack, false);
            point(visitor, 6.5);
        });
        test.later(gap * 19, () -> {
            test.expect(ReachActions.activate(world, player, false) && !Blocks.state(world, x, y, z).startsWith("On")
                    && stack.equals(bar.getItemStack(slot)), "Reach alone operates a lever beyond native range");
            put(0, "air");
            put(0, "Rock_Stone");
            bar.setItemStackForSlot(slot, new ItemStack("Furniture_Crude_Torch", 2), false);
        });
        test.later(gap * 20, () -> {
            CommandManager.get().handleCommand(player, "augment place");
        });
        test.later(gap * 21, () -> {
            test.expect("Wood_Torch_Wall".equals(Blocks.withoutState(Blocks.type(world, x, y, z + 1)).getId())
                    && bar.getItemStack(slot).getQuantity() == 1, "/augment place mounts a supported wall torch and costs one floor torch");
            visitor.stand(before.x, before.y, before.z);
            toggleRemote.run();
            bar.setItemStackForSlot(slot, previous, false);
            done.run();
        });
    }
}
