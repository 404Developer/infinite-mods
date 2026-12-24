package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.audio.components.MusicEmitterBlock;
import com.hypixel.hytale.builtin.audio.components.MusicPlayerBlock;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.windows.ContainerBlockWindow;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StockFitting;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.kinetic.control.Control;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.gadgets.WorkshopDoor;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import com.hytaleinfinite.signals.SignalLogic;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Standalone panels and empty native players. A Timer always has a saved next pulse. */
final class WorkshopStockTests {
    private static final String DOOR = "Kinetic_Workshop_Door", BOX = "Kinetic_Music_Box", TIMER = "Signals_Timer";
    private static final String KINETIC_TIMER = "Kinetic_Timer";
    private static final String STONE = "Rock_Stone", LAMP = "Signals_Lamp";
    private static final ItemStack SONG = new ItemStack("Kinetic_Sunrise_Cylinder");
    private enum Lane {
        PANEL(DOOR), PLAYER(BOX), CLOCK(TIMER), HAND_PANEL(DOOR), HAND_PLAYER(BOX),
        UPPER_CLAIM(DOOR), TOP_OCCUPIED(DOOR), RECEIVER(TIMER), DENIED_FACE(TIMER), NEW_RECEIVER(TIMER),
        TRAIN(DOOR), LATCH(DOOR), SETTING(DOOR), PAIR(DOOR), BOND(DOOR),
        HAND_CLOCK(TIMER), DENIED_CUT(DOOR), OTHER_OWNER(DOOR), TOP_WIRE(DOOR), OCCUPANT(DOOR),
        LOADED(BOX), ARRIVAL(BOX), ENDING(BOX), RESERVED(BOX), LABEL(BOX),
        NO_OWNER(BOX), GLUED(BOX), DENIED_FLOOR(BOX), CONNECTED(BOX), DELAYED(TIMER), VIEWED(BOX),
        KINETIC(KINETIC_TIMER), HAND_KINETIC(KINETIC_TIMER), KINETIC_RECEIVER(KINETIC_TIMER),
        KINETIC_FAR(KINETIC_TIMER), KINETIC_LATE(KINETIC_TIMER), KINETIC_CLAIM(KINETIC_TIMER), TUNED(KINETIC_TIMER);
        final String id;
        Lane(String id) { this.id = id; }
    }
    private static final List<Lane> STOCK = List.of(Lane.PANEL, Lane.PLAYER, Lane.CLOCK, Lane.KINETIC);
    private static final List<Lane> BLOCKED = List.of(Lane.UPPER_CLAIM, Lane.TOP_OCCUPIED, Lane.RECEIVER,
        Lane.DENIED_FACE, Lane.NEW_RECEIVER, Lane.DELAYED,
        Lane.KINETIC_RECEIVER, Lane.KINETIC_FAR, Lane.KINETIC_LATE, Lane.KINETIC_CLAIM);
    private final ConstructionCatalogueTests plot;
    private final SelfTest test;
    private final World world;
    private final EnumMap<Lane, Rig> rigs = new EnumMap<>(Lane.class);
    private final EnumSet<Lane> observed = EnumSet.noneOf(Lane.class);
    private int high, low, kineticHigh, kineticLow;

    WorkshopStockTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        plot = new ConstructionCatalogueTests(test, world, survey.x(), survey.z() + 256);
        for (var lane : Lane.values())
            rigs.put(lane, plot.new Rig(lane.ordinal() % 20, lane.id, lane.ordinal() < 20 ? 268 : 300));
    }

    static boolean stock(String id) { return DOOR.equals(id) || BOX.equals(id) || TIMER.equals(id) || KINETIC_TIMER.equals(id); }

    void run(PretendPlayer owner, Runnable done) {
        var loaded = PeerWorld.prepare(world, plot.x(), 268, plot.z(), () -> true)
            .thenCombine(PeerWorld.prepare(world, plot.x(), 300, plot.z(), () -> true), (a, b) -> a && b);
        test.when(loaded::isDone, 15 * world.getTps(), () -> {
            if (!test.expect(loaded.getNow(false), "load the workshop stock lanes")) {
                done.run();
                return;
            }
            var ref = owner.ref().getReference();
            var store = ref.getStore();
            var start = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
            Player.setGameMode(ref, GameMode.Adventure, store);
            owner.stand(plot.x() + 1.5, 315, plot.z() + 1.5);
            test.later(12, () -> {
                rigs.values().forEach(r -> r.build(owner));
                test.later(6, () -> rigs.values().forEach(Rig::frame));
                test.when(() -> rigs.values().stream().allMatch(Rig::ready), 12 * world.getTps(),
                    () -> exercise(owner, () -> {
                        Player.setGameMode(ref, mode, store);
                        owner.stand(start.x, start.y, start.z);
                        done.run();
                    }));
            });
        });
    }

    private Rig r(Lane lane) { return rigs.get(lane); }
    private long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private long floor(Rig r) { return BlockPos.offset(pos(r), Direction.DOWN); }
    private BlockType at(Rig r, int dy) { return Blocks.type(world, r.px, r.py + dy, r.pz); }
    private static Vector3i point(Rig r) { return new Vector3i(r.px, r.py, r.pz); }
    private boolean whole(Rig r) {
        var base = at(r, 0);
        return r.id.equals(Blocks.withoutState(base).getId()) && (!DOOR.equals(r.id)
            || at(r, 1) == base && Blocks.origin(world, r.px, r.py + 1, r.pz) == pos(r));
    }
    private int loose(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 2),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).size();
    }

    private void exercise(PretendPlayer owner, Runnable done) {
        var builder = owner.ref().getUuid();
        var head = r(Lane.PLAYER).placer();
        test.expect(!head.takes(new ItemStack("Kinetic_Posted_Clipboard"))
                && !head.takes(new ItemStack("Kinetic_Work_Clipboard")),
            "neither an empty display shell nor a handheld board is ordinary building stock");
        for (var lane : Lane.values()) {
            var r = r(lane);
            var item = new ItemStack(r.id);
            if (STOCK.contains(lane) || BLOCKED.contains(lane)) {
                var inlet = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
                test.expect(inlet != null && inlet.insert(item.withMetadata("Setting", Codec.INTEGER, 3), false) == 0
                        && inlet.insert(item, true) == 1 && r.placer().input().isEmpty() && inlet.insert(item, false) == 1,
                    STOCK.contains(lane) ? "catalogue inlet " + r.id : "feed guarded workshop lane " + lane);
            } else {
                test.expect(owner.place(item, point(r), RotationTuple.NONE), "Adventure placement " + lane);
            }
        }
        var mate = r(Lane.PAIR);
        test.place(mate.px + 1, mate.py - 1, mate.pz, STONE, Direction.UP);
        test.expect(owner.place(new ItemStack(DOOR), point(mate).add(1, 0, 0), RotationTuple.NONE),
            "pay for the second panel of a pair");
        var floor = r(Lane.TOP_WIRE);
        test.place(floor.px + 1, floor.py + 1, floor.pz, LAMP, Direction.UP);
        for (var near : List.of(r(Lane.RECEIVER), r(Lane.KINETIC_RECEIVER)))
            test.place(near.px + 1, near.py, near.pz, LAMP, Direction.UP);
        for (var far : List.of(r(Lane.DELAYED), r(Lane.KINETIC_FAR)))
            test.place(far.px, far.py, far.pz + 2, LAMP, Direction.UP);
        var tuned = r(Lane.TUNED);
        Controls.configure(world, tuned.px, tuned.py, tuned.pz, 37);
        var connected = r(Lane.CONNECTED);
        test.place(connected.px + 1, connected.py, connected.pz, LAMP, Direction.UP);
        configure(owner);
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !builder.equals(c.builder())) return MachinePermissions.Decision.PASS;
            long cell = BlockPos.pack(c.x(), c.y(), c.z());
            if (FieldMachines.PLACER.equals(c.action())) {
                if (c.kind() == MachinePermissions.Kind.PLACE) {
                    var claim = r(Lane.UPPER_CLAIM);
                    if (cell == BlockPos.offset(pos(claim), Direction.UP) && claim.placer().progressShare() > .9) {
                        observed.add(Lane.UPPER_CLAIM);
                        return MachinePermissions.Decision.DENY;
                    }
                    var changed = r(Lane.TOP_OCCUPIED);
                    if (cell == BlockPos.offset(pos(changed), Direction.UP) && changed.placer().progressShare() > .9
                            && observed.add(Lane.TOP_OCCUPIED)) test.place(c.x(), c.y(), c.z(), STONE, Direction.UP);
                    for (var lane : List.of(Lane.NEW_RECEIVER, Lane.KINETIC_LATE)) {
                        var late = r(lane);
                        if (cell == pos(late) && late.placer().progressShare() > .9 && observed.add(lane))
                            test.place(c.x() + 1, c.y(), c.z(), LAMP, Direction.UP);
                    }
                }
                for (var lane : List.of(Lane.DENIED_FACE, Lane.KINETIC_CLAIM)) {
                    var face = r(lane);
                    if (c.kind() == MachinePermissions.Kind.USE && cell == BlockPos.offset(pos(face), Direction.EAST)
                            && face.placer().progressShare() > .9) {
                        observed.add(lane);
                        return MachinePermissions.Decision.DENY;
                    }
                }
            } else if (FieldMachines.BREAKER.equals(c.action())) {
                if (c.kind() == MachinePermissions.Kind.BREAK) {
                    var cut = r(Lane.DENIED_CUT);
                    if (cell == BlockPos.offset(pos(cut), Direction.UP) && cut.breaker().progressShare() > .9) {
                        observed.add(Lane.DENIED_CUT);
                        return MachinePermissions.Decision.DENY;
                    }
                    var door = r(Lane.TRAIN);
                    if (cell == BlockPos.offset(pos(door), Direction.UP) && door.breaker().progressShare() > .9
                            && observed.add(Lane.TRAIN)) WorkshopDoor.platform(world, pos(door));
                    var box = r(Lane.ARRIVAL);
                    if (cell == pos(box) && box.breaker().progressShare() > .9 && observed.add(Lane.ARRIVAL))
                        test.expect(insert(box), "load a real cylinder at final Dig contact");
                }
                var denied = r(Lane.DENIED_FLOOR);
                if (c.kind() == MachinePermissions.Kind.USE && cell == floor(denied) && denied.breaker().progressShare() > .9) {
                    observed.add(Lane.DENIED_FLOOR);
                    return MachinePermissions.Decision.DENY;
                }
            }
            return MachinePermissions.Decision.PASS;
        });
        for (var lane : STOCK) r(lane).placer().setEnergy(400);
        for (var lane : BLOCKED) r(lane).placer().setEnergy(400);
        test.later(3 * world.getTps(), () -> installed(builder));
        test.later(7 * world.getTps(), () -> {
            policy.close();
            inspect(owner, done);
        });
    }

    private boolean insert(Rig r) {
        var port = ItemLookup.find(world, r.px, r.py, r.pz, Direction.UP);
        return port != null && port.insert(SONG, false) == 1;
    }

    private MusicPlayerBlock player(Rig r) {
        return BlockEntities.get(MusicPlayerBlock.getComponentType(), world, r.px, r.py, r.pz);
    }

    private ItemContainerBlock slot(Rig r) {
        return BlockEntities.get(ItemContainerBlock.getComponentType(), world, r.px, r.py, r.pz);
    }

    private boolean fresh(Rig r, UUID owner) {
        var ref = BlockModule.getBlockEntity(world, r.px, r.py, r.pz);
        var stock = StockFitting.of(r.id);
        return ref != null && stock != null && stock.pristine(world, pos(r), Blocks.withoutState(at(r, 0)), ref, owner);
    }

    private void configure(PretendPlayer owner) {
        var open = r(Lane.LATCH);
        var spring = r(Lane.SETTING);
        test.expect(WorkshopDoor.toggle(world, open.px, open.py, open.pz)
                && WorkshopDoor.cycle(world, spring.px, spring.py, spring.pz) != null,
            "latch and select auto-close on separate workshop panels");
        var door = r(Lane.OTHER_OWNER);
        var other = BlockModule.getBlockEntity(world, door.px, door.py, door.pz);
        other.getStore().putComponent(other, PlacedByInteractionComponent.getComponentType(),
            new PlacedByInteractionComponent(new UUID(0, 798)));
        var bare = r(Lane.NO_OWNER);
        var unused = BlockModule.getBlockEntity(world, bare.px, bare.py, bare.pz);
        unused.getStore().removeComponent(unused, PlacedByInteractionComponent.getComponentType());
        for (var r : List.of(r(Lane.BOND), r(Lane.GLUED)))
            test.expect(Bonds.join(world, floor(r), pos(r)) == 1, "glue the fresh " + r.id + " to its support");
        var viewed = r(Lane.VIEWED);
        slot(viewed).getWindows().put(owner.ref().getUuid(), new ContainerBlockWindow(viewed.px, viewed.py, viewed.pz,
            Blocks.rotation(world, viewed.px, viewed.py, viewed.pz).index(), at(viewed, 0), slot(viewed).getItemContainer()));
        slot(r(Lane.RESERVED)).setStayOpenWhenEmpty(true);
        slot(r(Lane.LABEL)).setDroplist("Empty");
        test.expect(insert(r(Lane.LOADED)), "stock the player through its real slot");
        var waiting = r(Lane.ENDING);
        var before = player(waiting);
        var id = owner.ref().getUuid();
        var future = Instant.ofEpochSecond(4_102_444_800L);
        test.expect(fresh(waiting, id), "a new one-slot player has no pending sounds");
        before.setPendingStartDeadline(future);
        test.expect(!fresh(waiting, id), "a scheduled start blocks collection before playback");
        before.setPendingStartDeadline(null);
        before.setPendingRemoveSoundDeadline(future);
        test.expect(!fresh(waiting, id), "an empty slot can still have a scheduled stop");
        var occupied = r(Lane.OCCUPANT);
        owner.stand(occupied.px + .5, occupied.py + 1, occupied.pz + .5);
    }

    private void installed(UUID builder) {
        for (var lane : STOCK) {
            var r = r(lane);
            test.expect(whole(r) && r.placer().input().isEmpty() && r.placer().getAmount() == 0 && loose(r) == 0
                    && builder.equals(HandFixtureTests.owner(world, r))
                    && Direction.UP.toWorld(Blocks.rotation(world, r.px, r.py, r.pz)) == Direction.UP,
                "catalogue install " + r.id + " got " + Blocks.withoutState(at(r, 0)).getId() + " " + r.placer().status());
        }
        for (var lane : BLOCKED) {
            var r = r(lane);
            test.expect(at(r, 0) == BlockType.EMPTY && r.placer().getAmount() == 400 && loose(r) == 0
                    && Containers.stacks(r.placer().input()).equals(List.of(new ItemStack(r.id))),
                "keep payment on a blocked installation " + lane);
            r.placer().setEnergy(0);
        }
        test.expect(STONE.equals(at(r(Lane.TOP_OCCUPIED), 1).getId()), "do not remove a new obstruction in the upper cell");
        test.expect(observed.containsAll(List.of(Lane.UPPER_CLAIM, Lane.TOP_OCCUPIED, Lane.NEW_RECEIVER, Lane.DENIED_FACE,
                Lane.KINETIC_LATE, Lane.KINETIC_CLAIM)),
            "revalidate the upper panel and all potential Timer outputs at contact " + observed);
        var playing = r(Lane.LOADED);
        test.expect(SONG.getItemId().equals(player(playing).getObservedItemId())
                && BlockEntities.get(MusicEmitterBlock.getComponentType(), world, playing.px, playing.py, playing.pz) != null,
            "a real cylinder starts the native music emitter");
        for (var lane : Lane.values()) if (!BLOCKED.contains(lane)) r(lane).breaker().setEnergy(5240);
        var clock = r(Lane.CLOCK);
        var kinetic = r(Lane.KINETIC);
        for (int i = 1; i <= 2 * world.getTps(); i++) test.later(i, () -> {
            var logic = SignalLogic.at(world, clock.px, clock.py, clock.pz);
            if (logic != null && logic.remaining() > 0) {
                if (logic.output() == 15) high++;
                if (logic.output() == 0) low++;
            }
            var control = Control.at(world, kinetic.px, kinetic.py, kinetic.pz);
            if (control != null) {
                var saved = Control.CODEC.encode(control, new ExtraInfo()).asDocument();
                int output = Controls.output(world, kinetic.px, kinetic.py, kinetic.pz);
                if (output == 15 && saved.getInt32("Active").getValue() > 0) kineticHigh++;
                if (output == 0 && saved.getInt32("Phase").getValue() > 0) kineticLow++;
            }
        });
    }

    private boolean protectedStock(Rig r) {
        return whole(r) && r.breaker().getAmount() == 5240 && r.breaker().output().isEmpty() && loose(r) == 0;
    }

    private void returned(Rig r, boolean catalogue) {
        var drops = Containers.stacks(r.breaker().output());
        var count = loose(r);
        test.expect(at(r, 0) == BlockType.EMPTY && at(r, 1) == BlockType.EMPTY && r.breaker().getAmount() == 0
                && drops.equals(List.of(new ItemStack(r.id))) && count == 0 && STONE.equals(at(r, -1).getId()),
            catalogue ? "catalogue recover " + r.id + " as " + r.id + " got " + at(r, 0).getId() + " "
                + r.breaker().status() + " " + drops + " loose " + count
                : "one paid " + r.id + " returns from Dig at " + r.px + "/" + r.py + "/" + r.pz);
    }

    private void inspect(PretendPlayer owner, Runnable done) {
        returned(r(Lane.PANEL), true);
        returned(r(Lane.PLAYER), true);
        returned(r(Lane.HAND_PANEL), false);
        returned(r(Lane.HAND_PLAYER), false);
        test.expect(high > 0 && low > 0 && protectedStock(r(Lane.CLOCK)) && protectedStock(r(Lane.HAND_CLOCK)),
            "catalogue placement only " + TIMER + " no Dig payout or charge");
        test.expect(kineticHigh > 0 && kineticLow > 0 && protectedStock(r(Lane.KINETIC))
                && protectedStock(r(Lane.HAND_KINETIC)),
            "catalogue placement only " + KINETIC_TIMER + " no Dig payout or charge");
        var tuned = r(Lane.TUNED);
        test.expect(Controls.setting(world, tuned.px, tuned.py, tuned.pz) == 37, "retain a custom Kinetic Timer period");
        test.expect(observed.containsAll(List.of(Lane.TRAIN, Lane.DENIED_CUT, Lane.ARRIVAL, Lane.DENIED_FLOOR)),
            "the final Dig checks saw the train, upper claim, cylinder and floor claim " + observed);
        for (var lane : Lane.values()) {
            if (STOCK.contains(lane) || BLOCKED.contains(lane) || lane == Lane.HAND_PANEL || lane == Lane.HAND_PLAYER)
                continue;
            var r = r(lane);
            test.expect(protectedStock(r), "protected workshop stock " + lane);
            r.breaker().setEnergy(0);
        }
        slot(r(Lane.VIEWED)).getWindows().remove(owner.ref().getUuid());
        for (var r : List.of(r(Lane.BOND), r(Lane.GLUED))) Bonds.release(world, pos(r));
        r(Lane.CLOCK).breaker().setEnergy(0);
        r(Lane.KINETIC).breaker().setEnergy(0);
        for (var r : List.of(r(Lane.LOADED), r(Lane.ARRIVAL))) {
            test.expect(SONG.equals(slot(r).getItemContainer().getItemStack((short) 0))
                    && SONG.getItemId().equals(player(r).getObservedItemId()), "retain one live cylinder at " + r.px);
        }
        var occupied = r(Lane.OCCUPANT);
        owner.stand(plot.x() + 1.5, 315, plot.z() + 1.5);
        var box = r(Lane.LOADED);
        var port = ItemLookup.find(world, box.px, box.py, box.pz, Direction.UP);
        test.expect(SONG.equals(port.extract(1, s -> true, false)) && slot(box).getItemContainer().isEmpty()
                && !fresh(box, owner.ref().getUuid()), "the player remains protected while the last cylinder stops");
        test.later(world.getTps(), () -> {
            test.expect(fresh(box, owner.ref().getUuid()), "the native emitter and its stop deadline have cleared");
            box.breaker().setEnergy(5240);
            occupied.breaker().setEnergy(5240);
            test.later(4 * world.getTps(), () -> {
                returned(box, false);
                returned(occupied, false);
                done.run();
            });
        });
    }
}
