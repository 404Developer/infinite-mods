package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingUse;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Drive the spring controls through a connected builder and test the resulting route. */
record EjectorTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String DEPOT = "Kinetic_Depot";

    private ItemStack stamped(int n) {
        return new ItemStack("Ingredient_Bar_Iron", n).withMetadata("Stamp", Codec.INTEGER, 61);
    }

    private HandlingUnit saved(HandlingUnit unit) {
        var encoded = HandlingUnit.CODEC.encode(unit, new ExtraInfo());
        test.expect(encoded.equals(HandlingUnit.CODEC.encode(unit.clone(), new ExtraInfo())), "copy the complete spring");
        return HandlingUnit.CODEC.decode(encoded, new ExtraInfo());
    }

    void use(PretendPlayer visitor, Runnable then) {
        for (int i = 0; i < 6; i++) {
            var old = new BsonDocument("Batch", new BsonInt32(i));
            var pad = HandlingUnit.CODEC.decode(old, new ExtraInfo());
            test.expect(saved(pad).launchSize() == (i == 0 ? 1 : 2 << i), "keep legacy load preset " + i);
        }
        var ref = visitor.ref().getReference();
        visitor.stand(x + .5, y, z - 1.5);
        test.place(x, y - 1, z, "Rock_Stone", UP);
        test.place(x, y, z, Handling.EJECTOR, UP);
        test.place(x, y, z + 3, DEPOT, UP);
        var pad = HandlingUnit.at(world, x, y, z);
        var in = ItemLookup.find(world, x, y, z, UP);
        test.expect(BlockScreen.open(Handling.EJECTOR, ref, ref.getStore(), world, new Vector3i(x, y, z)),
            "open the empty spring controls");
        test.later(8, () -> {
            test.expect(visitor.hasPage() && visitor.text("Load").equals("*") && visitor.text("Reach").equals("3"),
                "the empty spring starts at any load and three blocks");
            visitor.click("LoadMoreTen");
            visitor.click("LoadLess");
            visitor.click("ReachMore");
            visitor.click("RiseLessTen");
        });
        test.later(16, () -> {
            var saved = saved(pad);
            test.expect(saved.launchSize() == 9 && saved.rise() == -10 && saved.distance() == 4
                && visitor.text("Load").equals("9") && in.insert(stamped(12), true) == 9, "save an odd measured load");
            for (int i = 0; i < 10; i++) visitor.click("LoadMoreTen");
            visitor.click("ReachLess");
            visitor.click("Level");
        });
        test.later(26, () -> {
            test.expect(saved(pad).launchSize() == 99 && pad.rise() == 0 && pad.distance() == 3,
                "cap the load and return to level flight");
            visitor.click("Any");
        });
        test.later(34, () -> {
            test.expect(visitor.text("Load").equals("*") && saved(pad).launchSize() == 0 && in.insert(stamped(7), false) == 7,
                "any amount accepts the complete odd remainder");
            visitor.click("LoadMore");
            test.place(x - 1, y, z, MOTOR, EAST);
        });
        test.later(42, () -> test.expect(!visitor.hasPage() && pad.launchSize() == 0,
            "a load closes the controls and invalidates stale edits"));
        test.later(44, () -> test.when(() -> pad.delivered() == 7, 120, () -> {
            var landing = ItemLookup.find(world, x, y, z + 3, UP);
            test.expect(pad.contents().isEmpty() && stamped(7).equals(landing.extract(99, s -> true, false)),
                "send the short load once without waiting for a full stack");
            overlap(pad, () -> mark(visitor, () -> riders(visitor, then)));
        }));
    }

    private PlaceBlockEvent place(PretendPlayer visitor, ItemStack held, Vector3i at) {
        var ref = visitor.ref().getReference();
        var event = new PlaceBlockEvent(world.getChunkStore(), held, new Vector3i(at), RotationTuple.NONE);
        ref.getStore().invoke(ref, event);
        return event;
    }

    private void mark(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        bar.setActiveSlot((byte) 0, ref, store);
        var held = new ItemStack(Handling.EJECTOR, 2);
        bar.getInventory().setItemStackForSlot((short) 0, held);
        var origin = new Vector3i(x + 18, y, z);
        test.place(x + 18, y - 1, z, "Rock_Stone", UP);
        test.place(x + 18, y + 2, z + 8, "Rock_Stone", UP);
        visitor.stand(x + 18.5, y + 4, z + 8.5);
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var down = new Rotation3f();
        down.setPitch((float) (-Math.PI / 2));
        head.setRotation(down);
        if (head.getDirection().y > -.99) {
            down.setPitch((float) (Math.PI / 2));
            head.setRotation(down);
        }
        var movement = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var crouch = new MovementStates();
        crouch.crouching = true;
        movement.setMovementStates(crouch);
        test.expect(place(visitor, held, new Vector3i(x + 18, y + 3, z + 8)).isCancelled()
            && held.equals(bar.getInventory().getItemStack((short) 0)), "mark a landing without spending an ejector");
        movement.setMovementStates(new MovementStates());
        visitor.stand(x + 18.5, y + 2, z + .5);
        test.expect(place(visitor, held, new Vector3i(origin).add(1, 0, 0)).isCancelled(),
            "reject a sideways throw before placing the spring");
        var cancelled = place(visitor, held, origin);
        cancelled.setCancelled(true);
        visitor.forgetParticles();
        int pause = world.getTps() / 2 + 5;
        test.later(pause, () -> {
            test.expect(visitor.particles().stream().filter(s -> s.startsWith("Kinetic_Belt_Route ")).count() >= 6,
                "a valid course is outlined before placement, even after a cancelled attempt");
            visitor.forgetParticles();
            test.place(x + 18, y + 5, z + 4, "Rock_Stone", UP);
        });
        test.later(2 * pause, () -> {
            test.expect(visitor.particles().stream().filter(s -> s.startsWith("Kinetic_Belt_Blocked ")).count() >= 6,
                "a solid obstacle changes the arc colour");
            test.place(x + 18, y + 5, z + 4, "air", UP);
            var event = place(visitor, held, origin);
            test.expect(!event.isCancelled() && Blocks.place(world, origin.x, origin.y, origin.z, Handling.EJECTOR,
                event.getRotation()), "place the marked spring facing the course");
            visitor.forgetParticles();
            bar.getInventory().setItemStackForSlot((short) 0, new ItemStack(WrenchInteraction.ID, 1));
        });
        test.later(3 * pause, () -> {
            var placed = HandlingUnit.at(world, origin.x, origin.y, origin.z);
            test.expect(placed != null && placed.distance() == 8 && placed.rise() == 2,
                "apply the marked landing only to the successfully placed spring");
            test.expect(visitor.particles().stream().filter(s -> s.startsWith("Kinetic_Belt_Route ")).count() >= 6,
                "looking at the installed ejector with the wrench shows its course");
            var wand = new ItemStack(Handling.WAND, 1);
            bar.getInventory().setItemStackForSlot((short) 0, wand);
            var floor = new Vector3i(origin).add(0, -1, 5);
            test.place(floor.x, floor.y, floor.z, "Rock_Stone", UP);
            store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) if (chunk.getReferenceTo(i).equals(ref)) {
                    var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                    var context = InteractionContext.forInteraction(manager, ref, InteractionType.Primary, buffer);
                    test.expect(RoutingTools.markLanding(world, context, visitor.ref(), wand, floor),
                        "the Routing Wand can mark a plain stone floor");
                }
            });
            HandlingUse.adjust(world, origin.x, origin.y, origin.z, bar.getInventory().getItemStack((short) 0), false, false);
            test.expect(placed != null && placed.rise() == -1 && placed.distance() == 5,
                "retarget a placed spring to a landing without a port");
            bar.getInventory().clear();
            then.run();
        });
    }

    private void riders(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var movement = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()).getInventory();
        var player = store.getComponent(ref, Player.getComponentType());
        if (player.getGameMode() != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        int sx = x + 21;
        test.place(sx - 1, y, z, MOTOR, EAST);
        KineticSource.set(world, sx - 1, y, z, 256);
        test.place(sx, y, z, Handling.EJECTOR, UP);
        test.place(sx, y, z + 3, "Rock_Stone", UP);
        test.place(sx, y, z - 1, "Signals_Constant", UP);
        visitor.stand(sx + .5, y + .635, z + .5);
        visitor.forgetMoves();
        test.later(18, () -> {
            test.expect(visitor.moves().isEmpty(), "a locked spring never throws the rider");
            var state = new MovementStates();
            state.crouching = true;
            movement.setMovementStates(state);
            test.place(sx, y, z - 1, "air", UP);
        });
        test.later(36, () -> {
            test.expect(visitor.moves().isEmpty(), "a crouching builder can stand safely on a turning ejector");
            movement.setMovementStates(new MovementStates());
            test.place(sx, y + 3, z + 1, "Rock_Stone", UP);
        });
        test.later(54, () -> {
            test.expect(visitor.moves().isEmpty(), "rider clearance includes the head above an item arc");
            test.place(sx, y + 3, z + 1, "air", UP);
            var glider = new ItemStack("Glider_Scrap", 1);
            int action = RootInteraction.getAssetMap().getIndexOrDefault(glider.getItem().getInteractions().get(InteractionType.Primary), -1);
            bar.setItemStackForSlot((short) 0, glider);
            visitor.primaryActions.clear();
            test.when(() -> !visitor.moves().isEmpty(), 30, () -> {
                test.expect(visitor.moves().stream().anyMatch(v -> v.y > 1 && v.z > 1 && Math.abs(v.x) < .01),
                    "the builder receives a forward, rising launch");
                visitor.stand(sx + .5, y + 1.5, z + 1.1);
                movement.setMovementStates(new MovementStates());
                test.later(7, () -> {
                    test.expect(visitor.primaryActions.equals(java.util.List.of(action))
                        && bar.getItemStack((short) 0).getDurability() == glider.getDurability() - 1,
                        "one request for the equipped glider's own action and exactly one use");
                    visitor.stand(sx + .5, y + 2.1, z + 2.2);
                });
                test.later(15, () -> {
                    test.expect(visitor.moves().stream().anyMatch(v -> v.y < 0 && v.z > 1),
                        "an unsteered flight curves down over the landing");
                    visitor.stand(sx - 3, y + 1, z - 3);
                    bar.clear();
                    test.later(22, () -> creature(sx, then));
                });
            });
        });
    }

    private void creature(int sx, Runnable then) {
        var store = world.getEntityStore().getStore();
        var npc = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(sx + .5, y + .64, z + .5), new Rotation3f());
        if (!test.expect(npc != null && npc.first().isValid(), "spawn a native spring passenger")) {
            then.run();
            return;
        }
        var bird = npc.first();
        test.when(() -> bird.isValid() && store.getComponent(bird, TransformComponent.getComponentType())
            .getPosition().y > y + 1.1, 40, () -> {
            var pose = bird.isValid() ? store.getComponent(bird, TransformComponent.getComponentType()) : null;
            test.expect(pose != null && pose.getPosition().y > y + 1.1 && pose.getPosition().z > z + .55,
                "a native creature leaves the plate in the direction of the throw");
            if (bird.isValid()) store.removeEntity(bird, RemoveReason.REMOVE);
            then.run();
        });
    }

    private HandlingUnit launcher(int i) {
        test.place(x + i - 1, y, z, MOTOR, EAST);
        KineticSource.set(world, x + i - 1, y, z, 256);
        test.place(x + i, y, z, Handling.EJECTOR, UP);
        test.expect(ItemLookup.find(world, x + i, y, z, UP).insert(stamped(5), false) == 5, "load test route " + i);
        return HandlingUnit.at(world, x + i, y, z);
    }

    private void landings(Runnable then) {
        var ground = launcher(3);
        test.place(x + 3, y, z + 3, "Rock_Stone", UP);
        var air = launcher(6);
        test.place(x + 6, y - 2, z + 3, "Rock_Stone", UP);
        var intercepted = launcher(9);
        test.place(x + 9, y, z + 3, DEPOT, UP);
        test.place(x + 9, y + 2, z + 2, DEPOT, UP);
        var chained = launcher(12);
        test.place(x + 12, y, z + 3, Handling.EJECTOR, UP);
        test.place(x + 11, y, z + 3, MOTOR, EAST);
        KineticSource.set(world, x + 11, y, z + 3, 256);
        HandlingUse.adjust(world, x + 12, y, z + 3, null, false, true);
        var second = HandlingUnit.at(world, x + 12, y, z + 3);
        test.place(x + 12, y, z + 6, DEPOT, UP);
        var ontoBelt = launcher(15);
        test.place(x + 15, y, z + 2, "Kinetic_Shaft", EAST);
        test.place(x + 15, y, z + 6, "Kinetic_Shaft", EAST);
        var plan = BeltBuilder.plan(world, new Vector3i(x + 15, y, z + 2), new Vector3i(x + 15, y, z + 6));
        if (test.expect(plan.path() != null, "build a stationary landing belt")) BeltBuilder.build(world, plan);
        test.when(() -> ground.delivered() == 5 && air.delivered() == 5 && intercepted.delivered() == 5
            && ontoBelt.delivered() == 5, 90, () -> {
            var landing = ItemLookup.find(world, x + 9, y + 2, z + 2, UP);
            var beyond = ItemLookup.find(world, x + 9, y, z + 3, UP);
            test.expect(stamped(5).equals(landing.extract(99, s -> true, false))
                && beyond.extract(99, s -> true, false) == null, "the first receiver in the arc catches the load");
            var belt = ItemLookup.find(world, x + 15, y, z + 3, UP);
            test.expect(belt != null && stamped(5).equals(belt.extract(99, s -> true, false)),
                "a thrown stack can land on a stopped belt");
            test.later(15, () -> {
                for (int i : new int[]{3, 6}) {
                    var bin = ContainerPort.of(new SimpleItemContainer((short) 4));
                    DroppedItems.collect(world, new Vector3d(x + i, y - 2, z + 2),
                        new Vector3d(x + i + 1, y + 3, z + 5), bin);
                    test.expect(stamped(5).equals(bin.extract(99, s -> true, false)), "one real drop lands at " + i);
                }
                test.when(() -> second.delivered() == 5, 130, () -> {
                    var depot = ItemLookup.find(world, x + 12, y, z + 6, UP);
                    test.expect(chained.delivered() == 5 && second.launchSize() == 1 && second.contents().isEmpty()
                        && stamped(5).equals(depot.extract(99, s -> true, false)),
                        "a one-item spring splits an incoming load of five without loss");
                    then.run();
                });
            });
        });
    }

    private void overlap(HandlingUnit pad, Runnable then) {
        KineticSource.set(world, x - 1, y, z, 256);
        var in = ItemLookup.find(world, x, y, z, UP);
        test.expect(in.insert(stamped(3), false) == 3, "reload a fast spring");
        test.when(() -> pad.inFlight() == 1, 50, () -> {
            var old = HandlingUnit.CODEC.encode(pad, new ExtraInfo()).asDocument();
            var flight = old.remove("Flights").asArray().getFirst().asDocument();
            old.put("Cargo", flight.get("Cargo"));
            old.put("Progress", flight.get("Progress"));
            old.put("Stage", new org.bson.BsonString("Flight"));
            var restored = HandlingUnit.CODEC.decode(old, new ExtraInfo());
            test.expect(restored.inFlight() == 1 && restored.contents().equals(java.util.List.of(stamped(3)))
                && restored.progress() == pad.progress(), "move a legacy flight to the launch queue once");
            test.expect(in.extract(10, s -> true, false) == null && in.insert(stamped(5), false) == 5,
                "the airborne load is isolated and the spring can be fed again");
            var copy = saved(pad);
            test.expect(copy.inFlight() == 1 && copy.contents().equals(java.util.List.of(stamped(3), stamped(5))),
                "preserve the flying and waiting loads independently");
            test.when(() -> pad.inFlight() == 2, 35, () -> {
                var pair = saved(pad);
                test.expect(pair.inFlight() == 2 && pair.contents().equals(copy.contents())
                    && pair.progress() > copy.progress() && Handling.shown(world, x, y, z).size() == 2,
                    "two arcs fly at the same time, each with one display and its own clock");
                test.expect(SignalReadings.read(world, x, y, z, SignalReadings.Kind.ITEMS).amount() == 8
                    && in.extract(10, s -> true, false) == null, "read both loads once without exposing them to extraction");
                test.when(() -> pad.delivered() == 15, 80, () -> {
                    var out = ItemLookup.find(world, x, y, z + 3, UP);
                    test.expect(pad.contents().isEmpty() && stamped(8).equals(out.extract(99, s -> true, false))
                        && Handling.shown(world, x, y, z).isEmpty(), "land both loads exactly once and clear the displays");
                    landings(then);
                });
            });
        });
    }
}
