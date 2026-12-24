package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.LinkMarkInteraction;
import com.hytaleinfinite.circuitry.transmission.LinkMarks;
import com.hytaleinfinite.circuitry.transmission.LinkTool;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.circuitry.transmission.TransmissionPole;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Test both hand controls with an active player, then carry a real mark between two ticking worlds. */
record LinkMarkTests(SelfTest test, World world, PretendPlayer visitor, long pos) {
    private InventoryComponent.Hotbar bar() {
        var ref = visitor.ref().getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (bar.getActiveSlot() < 0) bar.setActiveSlot((byte) 0, ref, ref.getStore());
        return bar;
    }

    private ItemStack hand() {
        var bar = bar();
        return bar.getInventory().getItemStack(bar.getActiveSlot());
    }

    private void equip(ItemStack tool) {
        var bar = bar();
        bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), tool, false);
    }

    private void near(long hit) {
        visitor.stand(BlockPos.x(hit) + .5, BlockPos.y(hit) + 1, BlockPos.z(hit) - 1.5);
    }

    private void primary(long hit) {
        near(hit);
        LinkMarkInteraction.use(world, visitor.ref(), bar().getActiveSlot(), hand(), hit, false);
    }

    private ItemStack saved() {
        return ItemStack.CODEC.decode(ItemStack.CODEC.encode(hand(), new ExtraInfo()), new ExtraInfo());
    }

    void dispatch(Runnable next) {
        var original = hand();
        var named = new ItemStack(Transmission.TOOL).withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw("Rig A"), null));
        near(pos);
        equip(named);
        var root = HeldToolAssetTests.binding(named, InteractionType.Primary);
        var ref = visitor.ref().getReference();
        boolean[] queued = {false};
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!ref.equals(chunk.getReferenceTo(i))) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, ref, InteractionType.Primary, buffer);
                if (Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]) instanceof LinkMarkInteraction action) {
                    queued[0] = action.interact(world, buffer, context, context.getHeldItem(),
                        new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
                }
            }
        });
        test.later(4, () -> {
            var marked = saved();
            test.expect(queued[0] && !named.equals(marked), "the loaded Primary interaction marks the actual active hotbar slot");
            equip(marked);
            primary(pos);
            LinkMarkInteraction.use(world, visitor.ref(), bar().getActiveSlot(), hand(), pos, true);
            test.expect(named.equals(hand()), "remarking and clearing preserve a custom name with no custom description");
            equip(original);
            next.run();
        });
    }

    private MiningMachine laser(long at) {
        return MiningMachines.at(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at));
    }

    private MachinePermissions.Registration deny(long hit, AtomicBoolean checked) {
        var id = visitor.ref().getUuid();
        return MachinePermissions.register(c -> {
            if (c.world() != world || !c.action().equals(Transmission.TOOL) || c.kind() != MachinePermissions.Kind.USE
                    || BlockPos.pack(c.x(), c.y(), c.z()) != hit) return Decision.PASS;
            checked.set(id.equals(c.builder()));
            return Decision.DENY;
        });
    }

    /** Run a real secondary interaction in the entity command buffer. */
    private void secondary(long hit, Runnable next) {
        near(hit);
        var root = HeldToolAssetTests.binding(hand(), InteractionType.Secondary);
        var ref = visitor.ref().getReference();
        boolean[] queued = {false};
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!ref.equals(chunk.getReferenceTo(i))) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, ref, InteractionType.Secondary, buffer);
                if (Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]) instanceof LinkTool action) {
                    queued[0] = action.interact(world, buffer, context, context.getHeldItem(),
                        new Vector3i(BlockPos.x(hit), BlockPos.y(hit), BlockPos.z(hit)));
                }
            }
        });
        test.later(4, () -> {
            test.expect(queued[0], "the loaded Secondary interaction uses the live Link Tool");
            next.run();
        });
    }

    /** Isolated live-hand replay of a moved, interrupted or replaced target between policy and aim. */
    void liveLens(Runnable next) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        test.place(x, y, z, MiningMachines.LASER, Direction.UP);
        test.place(x, y, z + 7, "Circuitry_High_Capacity_Battery", Direction.UP);
        test.later(6, () -> test.place(x, y, z + 1, "Circuitry_Machine_Frame", Direction.UP));
        test.later(14, () -> test.when(() -> Assemblies.isReady(world, x, y, z), 300, () -> {
            var original = hand();
            var tool = new ItemStack(Transmission.TOOL).withMetadata("Test", Codec.STRING, "live");
            long target = BlockPos.offset(pos, 0, 0, 7);
            equip(tool);
            guardLens(target);
            contact(target, tool, 0, () -> {
                equip(tool);
                primary(target);
                var seen = new AtomicBoolean();
                var changed = new AtomicBoolean();
                var guard = MachinePermissions.register(c -> {
                    if (c.world() != world || !c.action().equals(Transmission.TOOL)) return Decision.PASS;
                    long cell = BlockPos.pack(c.x(), c.y(), c.z());
                    if (cell == target) seen.set(true);
                    if (cell == pos && seen.get() && changed.compareAndSet(false, true)) equip(new ItemStack("Rock_Stone"));
                    return Decision.PASS;
                });
                try {
                    primary(pos);
                    test.expect(changed.get() && laser(pos).aim() == 0 && !laser(pos).running(),
                        "a hand switch during the final source policy cancels a saved aim");
                } finally {
                    guard.close();
                    equip(original);
                }
                next.run();
            });
        }));
    }

    private void contact(long target, ItemStack tool, int scenario, Runnable next) {
        equip(tool);
        secondary(pos, () -> {
            var seen = new AtomicBoolean();
            var guard = MachinePermissions.register(c -> {
                if (c.world() != world || !c.action().equals(Transmission.TOOL) || c.kind() != MachinePermissions.Kind.USE
                        || BlockPos.pack(c.x(), c.y(), c.z()) != target || !seen.compareAndSet(false, true)) return Decision.PASS;
                switch (scenario) {
                    case 0 -> visitor.stand(c.x() + 16.5, c.y(), c.z() + .5);
                    case 1 -> equip(new ItemStack("Rock_Stone"));
                    case 2 -> {
                        test.place(c.x(), c.y(), c.z(), "air", Direction.UP);
                        test.place(c.x(), c.y(), c.z(), "Circuitry_High_Capacity_Battery", Direction.UP);
                    }
                }
                return Decision.ALLOW;
            });
            secondary(target, () -> {
                guard.close();
                var m = laser(pos);
                test.expect(seen.get() && !m.running() && (scenario == 3 ? m.transmitting() && m.aim() == BlockPos.pack(0, 0, 7)
                        : !m.transmitting() && m.aim() == 0),
                    "secondary aim after " + List.of("moving away", "changing hand", "same-type replacement", "live approval").get(scenario));
                near(pos);
                equip(tool);
                if (scenario == 3) {
                    var denied = new AtomicBoolean();
                    try (var ignored = deny(pos, denied)) {
                        test.expect(LinkTool.use(world, visitor.ref().getUuid(), pos, true) == LinkTool.Result.BLOCKED
                                && denied.get() && m.transmitting() && m.aim() == BlockPos.pack(0, 0, 7),
                            "a revoked claim blocks crouch-right Reset aim");
                    }
                }
                LinkTool.use(world, visitor.ref().getUuid(), pos, true);
                if (scenario == 3) next.run();
                else contact(target, tool, scenario + 1, next);
            });
        });
    }

    /** A direct two-click aim has the same per-contact protection as the saved direction. */
    void guardLens(long target) {
        var id = visitor.ref().getUuid();
        long frame = BlockPos.offset(pos, 0, 0, 1);
        var head = laser(pos);
        var seen = new AtomicBoolean();
        try {
            near(frame);
            try (var ignored = deny(pos, seen)) {
                test.expect(LinkTool.use(world, id, frame, false) == LinkTool.Result.BLOCKED
                        && seen.get() && head.aim() == 0,
                    "a denied controller blocks right-click selection through its exposed lens");
            }
            LinkTool.use(world, id, pos, true);
            for (long cell : new long[] {pos, frame, target}) {
                seen.set(false);
                near(frame);
                test.expect(LinkTool.use(world, id, frame, false) == LinkTool.Result.LENS,
                    "select the live barrel for a protected aim");
                near(target);
                try (var ignored = deny(cell, seen)) {
                    test.expect(LinkTool.use(world, id, target, false) == LinkTool.Result.BLOCKED
                            && seen.get() && head.aim() == 0 && !head.running(),
                        "right-click aim rechecks both lens cells and the destination · " + BlockPos.toString(cell));
                }
                near(pos);
                LinkTool.use(world, id, pos, true);
            }
            near(pos);
            test.expect(LinkTool.use(world, id, pos, false) == LinkTool.Result.LENS, "select for a native target veto");
            near(target);
            CanisterTests.FORBID.set(new Vector3i(BlockPos.x(target), BlockPos.y(target), BlockPos.z(target)));
            try {
                test.expect(LinkTool.use(world, id, target, false) == LinkTool.Result.BLOCKED && head.aim() == 0,
                    "a native target Use veto blocks secondary laser aiming");
            } finally {
                CanisterTests.FORBID.remove();
            }
        } finally {
            near(pos);
            LinkTool.use(world, id, pos, true);
        }
    }

    void lasers(long target, long second, long bordered) {
        guardLens(target);
        var original = hand();
        var tool = new ItemStack(Transmission.TOOL).withMetadata("PlayerNote", Codec.STRING, "keep");
        var root = HeldToolAssetTests.binding(tool, InteractionType.Primary);
        test.expect(root != null && root.toPacket().requireNewClick && root.getInteractionIds().length == 1
                && Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]) instanceof LinkMarkInteraction
                && HeldToolAssetTests.binding(tool, InteractionType.Secondary) != null,
            "the Link Tool has a distinct one-click saved target action alongside pairing");
        var id = visitor.ref().getUuid();
        try {
            equip(tool);
            primary(target);
            var saved = saved();
            var display = saved.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            test.expect(display != null && display.getDescription() != null && !LinkMarks.destination(saved),
                "a saved mineral target has a visible label and cannot masquerade as a drone station");
            equip(saved);
            var checked = new AtomicBoolean();
            try (var ignored = deny(target, checked)) {
                primary(pos);
                test.expect(checked.get() && laser(pos).aim() == 0, "saved aim rechecks target permission for this operator");
            }
            CanisterTests.FORBID.set(new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
            try {
                primary(pos);
                test.expect(laser(pos).aim() == 0, "a live use veto at the laser also blocks a saved target");
            } finally {
                CanisterTests.FORBID.remove();
            }
            primary(bordered);
            test.expect(laser(bordered).aim() == 0, "the saved target cannot replace a border program");
            primary(pos);
            primary(second);
            test.expect(laser(pos).aim() == BlockPos.pack(3, 1, 3) && laser(second).aim() == BlockPos.pack(10, 1, -8)
                    && !laser(pos).running() && !laser(second).running() && saved.equals(hand()),
                "two disconnected stopped lasers accept one saved direction without starting or consuming the tool");
            LinkMarkInteraction.use(world, visitor.ref(), bar().getActiveSlot(), hand(), second, true);
            test.expect(hand().equals(tool) && laser(second).aim() != 0 && laser(pos).aim() != 0,
                "forgetting the target restores the tool's metadata and leaves both controllers aimed");
        } finally {
            near(pos);
            LinkTool.use(world, id, pos, true);
            near(second);
            LinkTool.use(world, id, second, true);
            equip(original);
        }
    }

    private DroneStation pad(World level, long at) {
        return Transmission.at(level, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at));
    }

    void drones(Runnable done) {
        poles(() -> stations(done));
    }

    private TransmissionPole pole(long at) {
        return Transmission.poleAt(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at));
    }

    private void build(long at, String id) {
        int x = BlockPos.x(at), y = BlockPos.y(at), z = BlockPos.z(at);
        test.place(x, y, z, id, Direction.UP);
        for (var site : Assemblies.of(world).missing(x, y, z)) {
            long p = site.pos();
            test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), "Circuitry_Machine_Frame", Direction.UP);
        }
    }

    void poles(Runnable done) {
        long tower = BlockPos.offset(pos, 0, 6, 0);
        long terminal = BlockPos.offset(tower, 8, 0, 0), other = BlockPos.offset(tower, 16, 0, 0);
        build(tower, Transmission.POLE);
        build(terminal, Transmission.TERMINAL);
        build(other, Transmission.TERMINAL);
        test.when(() -> Assemblies.isReady(world, BlockPos.x(tower), BlockPos.y(tower), BlockPos.z(tower)),
                world.getTps() * 6, () -> {
            var frames = Assemblies.parts(world, tower);
            if (!test.expect(frames.length > 0 && pole(terminal) != null && pole(other) != null
                    && Assemblies.isReady(world, BlockPos.x(tower), BlockPos.y(tower), BlockPos.z(tower)),
                    "assemble a dedicated pole and two terminal sockets for saved links")) {
                done.run();
                return;
            }
            long contact = frames[0];
            var original = hand();
            var tool = new ItemStack(Transmission.TOOL).withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                new ItemDisplayMetadata(Message.raw("Line A"), null));
            try {
                equip(tool);
                primary(contact);
                var saved = saved();
                var block = TransmissionPole.CODEC.encode(pole(tower), new ExtraInfo());
                var copy = TransmissionPole.CODEC.decode(block, new ExtraInfo());
                var key = block.asDocument().get("Waypoint");
                test.expect(!LinkMarks.destination(saved) && key != null
                        && key.equals(TransmissionPole.CODEC.encode(copy, new ExtraInfo()).asDocument().get("Waypoint")),
                    "a pole frame stores an address that survives block and Link Tool serialization");
                var stale = saved.withMetadata("CircuitryTargetPole", Codec.UUID_STRING, UUID.randomUUID());
                equip(stale);
                primary(terminal);
                test.expect(stale.equals(hand()) && pole(tower).links() == 0 && pole(terminal).links() == 0,
                    "a replacement socket at the same address cannot inherit a marked link");
                var away = saved.withMetadata("CircuitryTargetWorld", Codec.UUID_STRING, UUID.randomUUID());
                equip(away);
                primary(terminal);
                test.expect(away.equals(hand()) && pole(tower).links() == 0 && pole(terminal).links() == 0,
                    "a saved transmission address does not cross worlds");
                equip(saved);
                for (long denied : new long[]{contact, tower, terminal}) {
                    var checked = new AtomicBoolean();
                    try (var ignored = deny(denied, checked)) {
                        primary(terminal);
                        test.expect(checked.get() && saved.equals(hand()) && pole(terminal).links() == 0,
                            "both contacts and their controllers must permit the operator at " + BlockPos.toString(denied));
                    }
                }
                CanisterTests.FORBID.set(new Vector3i(BlockPos.x(contact), BlockPos.y(contact), BlockPos.z(contact)));
                try {
                    primary(terminal);
                    test.expect(saved.equals(hand()) && pole(terminal).links() == 0, "a native use veto preserves the saved line");
                } finally {
                    CanisterTests.FORBID.remove();
                }
                try (var ignored = MachinePermissions.register(c -> {
                    if (c.world() == world && Transmission.TOOL.equals(c.action()) && c.kind() == MachinePermissions.Kind.USE
                            && BlockPos.pack(c.x(), c.y(), c.z()) == tower && hand().equals(saved)) equip(tool);
                    return Decision.PASS;
                })) {
                    primary(terminal);
                    test.expect(hand().equals(tool) && pole(terminal).links() == 0,
                        "changing the hand in a permission callback cancels the line");
                }
                equip(saved);
                primary(terminal);
                test.expect(tool.equals(hand()) && pole(tower).links() == 1 && pole(terminal).links() == 1
                        && pole(tower).peer(0) == terminal && pole(terminal).peer(0) == tower,
                    "a successful pole mark makes one reciprocal connection and restores the named tool");
                equip(saved);
                primary(terminal);
                test.expect(tool.equals(hand()) && pole(tower).links() == 1 && pole(terminal).links() == 1,
                    "replaying a saved link cannot unlink the live pair");
                primary(other);
                var marked = saved();
                primary(terminal);
                test.expect(marked.equals(hand()) && pole(other).links() == 0 && pole(terminal).links() == 1,
                    "a saved terminal cannot link to a second terminal");
                primary(contact);
                test.expect(tool.equals(hand()) && pole(tower).links() == 2 && pole(other).links() == 1,
                    "a terminal mark can link through a pole's assembled frame");
            } finally {
                LinkTool.use(world, visitor.ref().getUuid(), tower, true);
                equip(original);
            }
            done.run();
        });
    }

    private void stations(Runnable done) {
        var other = Universe.get().getWorld("farshore");
        var original = hand();
        equip(new ItemStack(Transmission.TOOL));
        primary(pos);
        var saved = saved();
        var receiver = pad(world, pos);
        if (!test.expect(LinkMarks.destination(saved) && !receiver.linked(), "a named drone waypoint survives a tool reload")) {
            equip(original);
            done.run();
            return;
        }
        equip(saved);
        var identity = DroneStation.CODEC.encode(receiver, new ExtraInfo()).asDocument().get("Waypoint");
        var copy = DroneStation.CODEC.decode(DroneStation.CODEC.encode(receiver, new ExtraInfo()), new ExtraInfo());
        test.expect(identity != null && identity.equals(DroneStation.CODEC.encode(copy, new ExtraInfo()).asDocument().get("Waypoint")),
            "the receiving station keeps its waypoint on save and reload");
        long first = BlockPos.offset(pos, 8, 0, 0), second = BlockPos.offset(pos, 16, 0, 0);
        int routes = pad(world, first).routes();
        primary(first);
        primary(first);
        primary(second);
        test.expect(receiver.routes() == 2 && pad(world, first).routes() == routes + 1
                && pad(world, second).target() == pos && saved.equals(hand()),
            "one mark reaches multiple local senders and repeating the click preserves all links");
        LinkTool.use(world, visitor.ref().getUuid(), pos, true);
        test.expect(!receiver.linked() && pad(world, first).routes() == routes, "secondary clear preserves unrelated routes");
        move(other);
        test.when(() -> visitor.arrived(other.getWorldConfig().getUuid()), 450, () -> test.later(10, () -> {
            var checked = new AtomicBoolean();
            var guard = deny(pos, checked);
            apply(other, false, false, denied -> {
                guard.close();
                test.expect(denied == LinkTool.Result.BLOCKED && checked.get() && !receiver.linked(),
                    "a claimed receiving pad refuses cross-world marker use by the visiting sender");
                apply(other, true, false, stale -> {
                    test.expect(stale == LinkTool.Result.MISSING && !receiver.linked(),
                        "a different waypoint at identical coordinates cannot inherit the old tool");
                    CanisterTests.FORBID.set(new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
                    apply(other, false, false, veto -> {
                        CanisterTests.FORBID.remove();
                        test.expect(veto == LinkTool.Result.BLOCKED && !receiver.linked(),
                            "a native use veto in the receiving world prevents a link after the user has left");
                        apply(other, false, true, revoked -> {
                            test.expect(revoked == LinkTool.Result.BLOCKED, "a late slot or page change cancels link delivery");
                            test.when(() -> !receiver.linked(), 100, () -> connect(other, original, done));
                        });
                    });
                });
            });
        }));
    }

    private void move(World to) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var facing = store.getComponent(ref, TransformComponent.getComponentType()).getRotation();
        visitor.nextWorld();
        store.putComponent(ref, Teleport.getComponentType(), Teleport.createForPlayer(to,
            new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + 2, BlockPos.z(pos) + .5), facing));
    }

    private void apply(World other, boolean stale, boolean revoke, Consumer<LinkTool.Result> next) {
        var future = new CompletableFuture<LinkTool.Result>();
        other.execute(() -> {
            near(pos);
            var active = new AtomicBoolean(true);
            var held = hand();
            var tool = stale ? held.withMetadata("CircuitryTargetStation", Codec.UUID_STRING, UUID.randomUUID()) : held;
            LinkMarks.apply(other, pos, pad(other, pos), tool, visitor.ref().getUuid(),
                () -> active.get() && held.equals(hand()), future::complete);
            if (revoke) active.set(false);
        });
        test.when(future::isDone, 120, () -> next.accept(future.getNow(null)));
    }

    private void connect(World other, ItemStack original, Runnable done) {
        apply(other, false, false, first -> apply(other, false, false, again -> {
            var receiver = pad(world, pos);
            test.expect(first == LinkTool.Result.LINKED && again == first && receiver.foreign()
                    && receiver.routes() == 1 && other.getName().equals(receiver.remoteWorld()),
                "reusing a cross-world destination keeps its single reciprocal route");
            var departure = CompletableFuture.supplyAsync(() -> {
                var sender = pad(other, pos);
                boolean valid = sender.routes() == 1 && sender.foreign() && sender.target() == pos
                    && world.getName().equals(sender.remoteWorld()) && LinkMarks.destination(hand());
                move(world);
                return valid;
            }, other);
            test.when(() -> departure.isDone() && visitor.arrived(world.getWorldConfig().getUuid()), 450, () -> {
                test.expect(departure.getNow(false), "the sender selected the other world with the same unconsumed mark");
                LinkTool.use(world, visitor.ref().getUuid(), pos, true);
                equip(original);
                done.run();
            });
        }));
    }
}
