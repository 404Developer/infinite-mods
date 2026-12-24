package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.meta.state.LaunchPad;
import com.hypixel.hytale.server.core.universe.world.meta.state.LaunchPad.LaunchPadSettingsPage;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.EnumMap;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDocument;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A native launch pad stores settings on the world block, never on the ordinary drop. */
final class LaunchpadFixtureTests {
    private static final String ID = "Launchpad";
    private enum Lane { PAID, HAND, MISSING, CLAIM, OCCUPIED, PLAYER, X, Y, Z, EDITOR, UNBOUND, LEGACY, COPY, LATE, EDGE }
    private static final List<Lane> SETTINGS = List.of(Lane.X, Lane.Y, Lane.Z, Lane.PLAYER);

    private final SelfTest test;
    private final World world;
    private final EnumMap<Lane, Rig> lanes = new EnumMap<>(Lane.class);
    private boolean denied, deniedEdge, deniedDig;

    LaunchpadFixtureTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        // Keep the shafts above the water basins and occupied fishing traps at level 276.
        for (var lane : Lane.values()) lanes.put(lane, survey.new Rig(lane.ordinal(), ID, 292));
    }

    private LaunchPad pad(Rig r) {
        return BlockEntities.get(LaunchPad.getComponentType(), world, r.px, r.py, r.pz);
    }

    private boolean factory(Rig r) {
        var pad = pad(r);
        return pad != null && pad.getVelocityX() == 0 && pad.getVelocityY() == 0
            && pad.getVelocityZ() == 0 && !pad.isPlayersOnly();
    }

    private boolean footprint(Rig r, boolean empty) {
        long base = BlockPos.pack(r.px, r.py, r.pz);
        for (int x = r.px - 1; x <= r.px + 1; x++) for (int z = r.pz - 1; z <= r.pz + 1; z++) {
            var block = Blocks.type(world, x, r.py, z);
            if (empty ? block != BlockType.EMPTY || Blocks.origin(world, x, r.py, z) != BlockPos.pack(x, r.py, z)
                    : block == null || !ID.equals(block.getId()) || Blocks.origin(world, x, r.py, z) != base) return false;
        }
        return true;
    }

    void run(PretendPlayer visitor, Runnable next) {
        for (var entry : lanes.entrySet()) entry.getValue().build(visitor, entry.getKey() != Lane.UNBOUND);
        test.later(6, () -> lanes.values().forEach(Rig::frame));
        test.when(() -> lanes.values().stream().allMatch(Rig::ready), 8 * world.getTps(), () -> offer(visitor, next));
    }

    private void offer(PretendPlayer visitor, Runnable next) {
        var plain = new ItemStack(ID);
        var hand = lanes.get(Lane.HAND);
        var foot = new Vector3i(hand.px, hand.py, hand.pz);
        test.expect(visitor.place(plain, foot, RotationTuple.NONE) && factory(hand),
            "a paid native Launchpad has zero velocity and players-only off");
        var legacy = lanes.get(Lane.LEGACY);
        test.place(legacy.px, legacy.py, legacy.pz, ID, Direction.UP);
        test.expect(factory(legacy), "a plain Launchpad with no placement history has the same settings");
        var buyer = lanes.get(Lane.PAID);
        test.expect(!buyer.placer().takes(plain.withMetadata("VelocityY", Codec.FLOAT, 5f)),
            "a Placer refuses a Launchpad with attached settings");
        var missing = lanes.get(Lane.MISSING);
        test.place(missing.px, missing.py - 1, missing.pz, "air", Direction.UP);
        var claim = lanes.get(Lane.CLAIM);
        var edge = lanes.get(Lane.EDGE);
        var policy = MachinePermissions.register(c -> {
            if (c.world() == world && c.kind() == MachinePermissions.Kind.PLACE
                    && c.x() == edge.px + 1 && c.y() == edge.py && c.z() == edge.pz + 1) {
                deniedEdge = visitor.ref().getUuid().equals(c.builder());
                return MachinePermissions.Decision.DENY;
            }
            if (c.world() == world && c.kind() == MachinePermissions.Kind.USE
                    && c.x() == claim.px && c.y() == claim.py - 1 && c.z() == claim.pz) {
                denied = visitor.ref().getUuid().equals(c.builder());
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        var player = visitor.ref().getReference();
        var start = new Vector3d(player.getStore().getComponent(player, TransformComponent.getComponentType()).getPosition());
        var occupied = lanes.get(Lane.OCCUPIED);
        visitor.stand(occupied.px + 1.5, occupied.py, occupied.pz + 1.5);
        boolean accepted = true;
        for (var entry : lanes.entrySet()) {
            if (entry.getKey() == Lane.HAND || entry.getKey() == Lane.LEGACY) continue;
            var r = entry.getValue();
            var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
            if (!test.expect(port != null && port.insert(plain, false) == 1,
                    "offer one plain Launchpad to the powered arm · " + entry.getKey())) accepted = false;
            else r.placer().setEnergy(400);
        }
        boolean ready = accepted;
        test.later(2 * world.getTps(), () -> {
            visitor.stand(start.x, start.y, start.z);
            if (ready) {
                for (var r : List.of(occupied, missing, claim, edge)) test.expect(
                    footprint(r, true) && r.placer().getAmount() == 400
                        && Containers.stacks(r.placer().input()).equals(List.of(plain)),
                    "an occupied, unsupported or protected Launchpad site retains the complete payment at " + r.px);
                test.expect(denied, "use on the Launchpad floor carries the correct builder");
                test.expect(deniedEdge, "protection on an outer Launchpad cell sees the builder before placement");
                test.place(missing.px, missing.py - 1, missing.pz, "Rock_Stone", Direction.UP);
            }
            policy.close();
            test.later(2 * world.getTps(), () -> checkInstall(visitor, next, ready));
        });
    }

    private void checkInstall(PretendPlayer visitor, Runnable next, boolean ready) {
        if (ready) for (var entry : lanes.entrySet()) {
            var r = entry.getValue();
            if (!test.expect(factory(r) && footprint(r, false) && r.placer().input().isEmpty() && r.placer().getAmount() == 0
                    && Blocks.rotate(Blocks.rotation(world, r.px, r.py, r.pz), 0, 1, 0).y == 1,
                "the paid Launchpad is upright, unconfigured and charged exactly once · " + entry.getKey())) {
                next.run();
                return;
            }
        }
        if (!ready) {
            var hand = lanes.get(Lane.HAND);
            hand.breaker().setEnergy(5240);
            test.later(4 * world.getTps(), () -> { outcome(Lane.HAND, true); next.run(); });
            return;
        }
        var buyer = lanes.get(Lane.PAID);
        var type = Blocks.type(world, buyer.px, buyer.py, buyer.pz);
        long key = BlockPos.pack(buyer.px, buyer.py, buyer.pz);
        test.expect(FieldFixtures.player(world, key, type, visitor.ref().getUuid()) == null
                && FieldFixtures.optical(world, key, type, visitor.ref().getUuid()) == null,
            "the Launchpad transfer is available only to Dig");
        for (var lane : SETTINGS) edit(visitor, lane, values(lane));
        var copy = lanes.get(Lane.COPY);
        var ref = BlockModule.getBlockEntity(world, copy.px, copy.py, copy.pz);
        ref.getStore().replaceComponent(ref, LaunchPad.getComponentType(), new LaunchPad());
        var inUse = lanes.get(Lane.EDITOR);
        open(visitor, inUse);
        inUse.breaker().setEnergy(5240);
        buyer.breaker().setEnergy(5240);
        test.later(4 * world.getTps(), () -> {
            test.expect(visitor.hasPage() && factory(inUse), "the Launchpad editor stays open on the same live object");
            outcome(Lane.EDITOR, false);
            outcome(Lane.PAID, true);
            visitor.dismiss();
            test.later(5, () -> recover(visitor, next));
        });
    }

    private void open(PretendPlayer visitor, Rig r) {
        var player = visitor.ref().getReference();
        var store = player.getStore();
        var manager = store.getComponent(player, InteractionModule.get().getInteractionManagerComponent());
        var context = InteractionContext.forInteraction(manager, player, InteractionType.Use, store);
        var at = new Vector3i(r.px + 1, r.py, r.pz);
        var block = Blocks.type(world, at.x, at.y, at.z);
        var pre = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, at, block);
        store.invoke(player, pre);
        if (pre.isCancelled()) return;
        visitor.open(editor(visitor, r));
        store.invoke(player, new UseBlockEvent.Post(world.getChunkStore(), InteractionType.Use, context, at, block));
    }

    private LaunchPadSettingsPage editor(PretendPlayer visitor, Rig r) {
        return new LaunchPadSettingsPage(visitor.ref(), BlockModule.getBlockEntity(world, r.px, r.py, r.pz),
            CustomPageLifetime.CanDismissOrCloseThroughInteraction);
    }

    private LaunchPad values(Lane setting) {
        return new LaunchPad(setting == Lane.X ? -12 : 0, setting == Lane.Y ? 27 : 0,
            setting == Lane.Z ? 3 : 0, setting == Lane.PLAYER);
    }

    private boolean matches(Rig r, LaunchPad expected) {
        var pad = pad(r);
        return pad != null && LaunchPad.CODEC.encode(expected, new ExtraInfo()).equals(LaunchPad.CODEC.encode(pad, new ExtraInfo()));
    }

    private void edit(PretendPlayer visitor, Lane lane, LaunchPad values) {
        var r = lanes.get(lane);
        var player = visitor.ref().getReference();
        var page = editor(visitor, r);
        var original = pad(r);
        var fields = BsonDocument.parse("{\"@X\":" + values.getVelocityX() + ",\"@Y\":" + values.getVelocityY()
            + ",\"@Z\":" + values.getVelocityZ() + ",\"@PlayersOnly\":" + values.isPlayersOnly() + "}");
        page.handleDataEvent(player, player.getStore(), LaunchPadSettingsPage.LaunchPadSettingsPageEventData.CODEC.decode(fields, new ExtraInfo()));
        test.expect(original == pad(r) && matches(r, values),
            "native Launchpad form updates " + lane + (factory(r) ? " to defaults" : " in place"));
    }

    private void recover(PretendPlayer visitor, Runnable next) {
        var player = visitor.ref().getReference();
        var start = new Vector3d(player.getStore().getComponent(player, TransformComponent.getComponentType()).getPosition());
        var occupied = lanes.get(Lane.OCCUPIED);
        visitor.stand(occupied.px + 1.5, occupied.py + .25, occupied.pz + 1.5);
        var edge = lanes.get(Lane.EDGE);
        var policy = MachinePermissions.register(c -> {
            if (c.world() == world && c.kind() == MachinePermissions.Kind.BREAK
                    && c.x() == edge.px - 1 && c.y() == edge.py && c.z() == edge.pz - 1) {
                deniedDig = visitor.ref().getUuid().equals(c.builder());
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        var hand = lanes.get(Lane.HAND);
        var ref = BlockModule.getBlockEntity(world, hand.px, hand.py, hand.pz);
        var marker = PlacedByInteractionComponent.getComponentType();
        test.expect(visitor.ref().getUuid().equals(HandFixtureTests.owner(world, hand)),
            "the hand-placed Launchpad has the native builder marker");
        ref.getStore().putComponent(ref, marker, new PlacedByInteractionComponent(new UUID(0, 628)));
        var late = lanes.get(Lane.LATE);
        var guard = BreakGuard.observe(world, new Vector3i(late.px, late.py, late.pz), () -> edit(visitor, Lane.LATE, values(Lane.Y)));
        for (var lane : lanes.keySet()) if (lane != Lane.EDITOR && lane != Lane.PAID) lanes.get(lane).breaker().setEnergy(5240);
        test.later(4 * world.getTps(), () -> {
            guard.close();
            policy.close();
            visitor.stand(start.x, start.y, start.z);
            test.expect(deniedDig, "an outer Launchpad cell can veto Dig for the entire pad");
            test.expect(visitor.ref().getUuid().equals(guard.actor()) && pad(late) != null && pad(late).getVelocityY() == 27,
                "the builder's authorized break aborts if a launch setting changes at contact");
            for (var lane : lanes.keySet()) outcome(lane, switch (lane) {
                case PAID, MISSING, CLAIM, EDITOR -> true;
                default -> false;
            });
            for (var lane : SETTINGS) {
                test.expect(matches(lanes.get(lane), values(lane)), "Dig leaves the saved Launchpad setting unchanged · " + lane);
                edit(visitor, lane, new LaunchPad());
            }
            if (ref.isValid()) ref.getStore().putComponent(ref, marker, new PlacedByInteractionComponent(visitor.ref().getUuid()));
            test.later(4 * world.getTps(), () -> {
                outcome(Lane.HAND, true);
                outcome(Lane.EDGE, true);
                outcome(Lane.OCCUPIED, true);
                for (var lane : SETTINGS) outcome(lane, true);
                next.run();
            });
        });
    }

    private void outcome(Lane lane, boolean spent) {
        var r = lanes.get(lane);
        var loose = DroppedItems.within(world, new Vector3d(r.px - 1, r.py - 2, r.pz - 1), new Vector3d(r.px + 2, r.py + 5, r.pz + 2));
        var drops = Containers.stacks(r.breaker().output());
        test.expect(loose.isEmpty() && footprint(r, spent) && (spent ? pad(r) == null && r.breaker().getAmount() == 0
                && drops.equals(List.of(new ItemStack(ID))) : pad(r) != null
                && r.breaker().getAmount() == 5240 && drops.isEmpty()),
            (spent ? "Dig returns one exact Launchpad for 5,240 E · " : "Dig preserves Launchpad settings and full power · ")
                + lane + " · " + r.breaker().status() + " " + r.breaker().getAmount() + " E " + drops + " loose " + loose.size());
    }
}
