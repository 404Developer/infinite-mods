package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.LinkMarkInteraction;
import com.hytaleinfinite.circuitry.transmission.LinkMarks;
import com.hytaleinfinite.circuitry.transmission.LinkTool;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.circuitry.transmission.TransmissionPole;
import com.hytaleinfinite.circuitry.transmission.Zipline;
import com.hytaleinfinite.circuitry.ui.DronePage;
import com.hytaleinfinite.circuitry.ui.TransmissionPage;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

final class TransitTests {
    private static final int RELAY = -380;
    private static final int DISTANT = 1_541;
    private static final int REMOTE_SETUP_SECONDS = 25;
    private static final String STICK = "Ingredient_Stick";
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final UUID VISITOR = new UUID(23, 9);
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private CompletableFuture<Boolean> ready;
    private CompletableFuture<Boolean> distant;
    private ChunkSection relaySection;
    private WorldChunk relayColumn;
    private boolean keep = true;

    TransitTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    private long pos(int dx, int dz) { return BlockPos.pack(x + dx, y, z + dz); }
    private TransmissionPole pole(int dx, int dz) { return Transmission.poleAt(world, x + dx, y, z + dz); }
    private DroneStation pad(World at, int dx) { return Transmission.at(at, x + dx, y, z + 18); }

    private boolean build(World at, int dx, int dz, String id) {
        for (int i = -1; i <= 1; i++) for (int j = -2; j <= 1; j++) for (int h = -1; h <= 2; h++) {
            if (Blocks.type(at, x + dx + i, y + h, z + dz + j) != BlockType.EMPTY) {
                Blocks.place(at, x + dx + i, y + h, z + dz + j, "air", UP);
            }
        }
        if (!Blocks.place(at, x + dx, y, z + dz, id, UP)) return false;
        for (var site : Assemblies.of(at).missing(x + dx, y, z + dz)) {
            long p = site.pos();
            if (!Blocks.place(at, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), FRAME, UP)) return false;
        }
        return true;
    }

    int schedule() {
        new DroneRackTests(test, world, x + 20, y, z + 25).schedule();
        test.step(3, () -> {
            for (int dx = 0; dx <= 26; dx++) for (int dz = 2; dz <= 6; dz++) {
                for (int h = -5; h <= 1; h++) Blocks.place(world, x + dx, y + h, z + dz, "air", UP);
                Blocks.place(world, x + dx, y - 5, z + dz, "Rock_Stone", UP);
            }
            for (int dx : new int[]{4, 24}) test.expect(build(world, dx, 4, POLE), "raise overhead pole " + dx);
            for (int dx : new int[]{4, 8, 12, 16, 20, 24}) test.expect(build(world, dx, 10, TERMINAL), "place terminal " + dx);
            for (int dx : new int[]{4, 12, 20}) test.expect(build(world, dx, 18, STATION), "build route pad " + dx);
            test.expect(build(world, 4, 25, STATION), "set up the long route");
            distant = PeerWorld.prepare(world, x + DISTANT, y, z + 25, () -> build(world, DISTANT, 25, STATION));
            var future = world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x + RELAY, y, z + 10);
            ready = future.thenApplyAsync(ref -> {
                if (ref == null) return false;
                var store = ref.getStore();
                var section = store.getComponent(ref, ChunkSection.getComponentType());
                relaySection = section;
                relayColumn = world.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(x + RELAY, z + 10),
                    WorldChunk.getComponentType());
                if (section == null || relayColumn == null) return false;
                relayColumn.addKeepLoaded();
                section.addKeepLoaded();
                WorldTicks.register(w -> {
                    if (w != world || !keep || !ref.isValid()) return;
                    section.resetActiveTimer();
                    var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
                    if (store.getComponent(ref, sleeping) != null) store.tryRemoveComponent(ref, sleeping);
                });
                return build(world, RELAY, 10, POLE);
            }, world);
        });
        int link = 5 * world.getTps() + 32;
        test.step(link, this::connect);
        test.step(link + 2 * world.getTps(), this::fluid);
        test.step(link + 7 * world.getTps(), this::delivery);
        test.step(link + 12 * world.getTps(), this::returnTrip);
        return link + (REMOTE_SETUP_SECONDS + 18) * world.getTps();
    }

    private void longRoute() {
        var sender = Transmission.at(world, x + 4, y, z + 25);
        test.expect(distant.getNow(false) && Assemblies.isReady(world, x + DISTANT, y, z + 25)
            && link(world, pos(4, 25), pos(DISTANT, 25)) && sender.distance() > RANGE
            && sender.port(UP).insert(new ItemStack(STICK, 11), false) == 11
            && sender.insert(sender.cost(), false) == sender.cost(), "connect a station beyond the pole span limit, built=" + distant.getNow(null));
        test.later(18 * world.getTps(), () -> {
            var dest = Transmission.at(world, x + DISTANT, y, z + 25);
            test.expect(dest != null && dest.contents().size() == 1 && dest.contents().getFirst().getQuantity() == 11,
                "an unsupervised route across more than 1,500 blocks delivers once");
        });
    }

    private boolean upgrade(World at, int dx) {
        return Blocks.place(at, x + dx, y - 1, z + 18, "Circuitry_Fluid_Module", ModulePlacement.rotation(UP))
            && Blocks.place(at, x + dx, y, z + 19, "Circuitry_Speed_Module", ModulePlacement.rotation(NORTH));
    }

    private void connect() {
        // The remote section is generated asynchronously, then the station still needs time to assemble.
        test.when(() -> distant.getNow(false) && Assemblies.isReady(world, x + DISTANT, y, z + 25),
            world.getTps() * REMOTE_SETUP_SECONDS, this::longRoute);
        test.expect(link(world, pos(4, 4), pos(24, 4)), "install the zipline");
        for (int dx = 4; dx <= 20; dx += 4) test.expect(link(world, pos(4, 4), pos(dx, 10)), "branch to terminal " + dx);
        test.when(() -> ready.getNow(false) && Assemblies.isReady(world, x + RELAY, y, z + 10),
            world.getTps() * REMOTE_SETUP_SECONDS, this::relay);
        for (int dx : new int[]{4, 12, 20}) test.expect(upgrade(world, dx), "fit fluid and speed modules on pad " + dx);
        test.expect(link(world, pos(4, 18), pos(12, 18)) && link(world, pos(4, 18), pos(20, 18))
                && link(world, pos(20, 18), pos(12, 18)), "three pads can send to and receive from multiple peers");
        pad(world, 12).address(3);
    }

    private void relay() {
        test.expect(ready.getNow(false) && Assemblies.isReady(world, x + RELAY, y, z + 10),
            "the distant pole has loaded and completed its assembly, built=" + ready.getNow(null));
        test.expect(link(world, pos(4, 4), pos(RELAY, 10)) && link(world, pos(RELAY, 10), pos(24, 10)),
            "establish the remote relay");
        var saved = TransmissionPole.CODEC.decode(TransmissionPole.CODEC.encode(pole(4, 4), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.links() == 7 && saved.clone().links() == 7, "keep seven power spans after a save");
        test.later(7, this::sleep);
        test.later(14, this::network);
    }

    private void sleep() {
        // Remove only the test's loading tickets. A ticket left by the line itself would fail this check.
        if (relaySection != null && relayColumn != null) {
            relaySection.removeKeepLoaded();
            relayColumn.removeKeepLoaded();
        }
        var ref = Blocks.sectionRef(world, x + RELAY, y, z + 10);
        if (test.expect(ref != null && !ref.getStore().getComponent(ref, ChunkSection.getComponentType()).shouldKeepLoaded(),
                "a remote relay has no forced chunk ticket")) {
            keep = false;
            world.getChunkStore().removeSection(ref, RemoveReason.UNLOAD);
        }
        pole(4, 4).insert(8_000, false);
    }

    private void network() {
        test.expect(Blocks.sectionRef(world, x + RELAY, y, z + 10) == null && pole(24, 10).networkSize() == 8
                && pole(24, 10).getAmount() == 1_000 && pole(4, 4).networkEnergy() == 8_000,
            "power crosses a sleeping relay without loading it or charging its reserve, got "
                + pole(24, 10).networkSize() + " sites and " + pole(24, 10).getAmount() + " E");
        test.expect(pole(24, 10).extract(8_000, true) == 8_000 && pole(24, 10).getAmount() == 1_000
                && Blocks.sectionRef(world, x + RELAY, y, z + 10) == null,
            "a terminal can quote the full live line through the sleeping relay without waking it");
        for (int[] coord : new int[][]{{3, 4}, {24, 10}}) {
            var page = TransmissionPage.open(InstrumentSnapshot.viewer(), world, new Vector3i(x + coord[0], y, z + coord[1]));
            if (!test.expect(page != null, "open the socket network screen")) continue;
            var screen = InstrumentSnapshot.read(page);
            test.expect("8".equals(screen.labels().get("#In")) && screen.labels().get("#Total").contains("8")
                && screen.controls().contains("#Next") && screen.controls().contains("#OpenHistory"),
                "shared network readout, history and span controls on both socket kinds");
        }
    }

    private void lineHistory(PretendPlayer player, Runnable then) {
        var line = pole(4, 4).history();
        var total = line.sample(0, line.size());
        test.expect(line == pole(24, 10).history() && total.received() == 8_000 && total.sent() == 0
            && total.stored() == 8_000, "the network counts imports once, skipping internal balancing across eight sockets");
        var terminal = pole(24, 10);
        test.expect(terminal.extract(250, true) == 250 && terminal.extract(250, false) == 250
            && pole(4, 4).insert(250, true) == 250 && pole(4, 4).insert(100, false) == 100
            && pole(24, 4).insert(150, false) == 150, "transfer equal amounts at opposite ends");
        test.later(1, () -> {
            var reading = terminal.history().reading();
            test.expect(reading.inserts() == 2 && reading.input() == 250 && reading.output() == 250,
                "the line counts two real imports across different poles and excludes balancing and simulations");
        });
        player.stand(x + 24.5, y, z + 12.5);
        player.open(TransmissionPage.open(player.ref(), world, new Vector3i(x + 24, y, z + 10)));
        test.later(4, () -> player.click("OpenHistory"));
        test.later(8, () -> {
            test.expect(player.hasPage() && "Network history".equals(player.text("Heading"))
                && "8,000 E".equals(player.text("Stored")) && "250".equals(player.text("PeakIn"))
                && "250".equals(player.text("PeakOut")) && "0".equals(player.text("Inserts")),
                "a terminal opens the shared graph and sees the peaks after the incoming tick has passed");
            player.click("Back");
        });
        test.later(13, () -> {
            test.expect("8,000 E".equals(player.text("Total")), "return to the terminal from network history");
            player.dismiss();
        });
        test.later(world.getTps() + 5, () -> {
            var updated = line.sample(0, line.size());
            test.expect(updated.received() == 8_250 && updated.sent() == 250 && updated.stored() == 8_000,
                "matched real flows are visible on the line and simulated withdrawals never count");
            test.expect(pole(4, 4).insert(25_000, false) == 25_000 && terminal.extract(Long.MAX_VALUE, true) == 25_000
                    && terminal.extract(Long.MAX_VALUE, false) == 25_000 && terminal.extract(1, true) == 0
                    && Blocks.sectionRef(world, x + RELAY, y, z + 10) == null,
                "a remote terminal drains up to its own tick limit through the sleeping relay");
            test.later(1, () -> {
                var flow = line.reading();
                test.expect(flow.inserts() == 1 && flow.input() == 25_000 && flow.output() == 25_000
                        && terminal.networkEnergy() == 8_000 && Blocks.sectionRef(world, x + RELAY, y, z + 10) == null,
                    "the extra withdrawal counts once and leaves every unspent unit on the line");
                then.run();
            });
        });
    }

    private void packTank(DroneStation pad) {
        var shell = new ItemStack(PortableTank.LARGE);
        var tank = PortableTank.unpack(shell);
        test.expect(tank != null && tank.insert("Lava", 152_379, false) == 152_379
            && pad.port(UP).insert(tank.write(shell), false) == 1, "load a labelled Portable Tank as drone cargo");
    }

    private static boolean fullTank(ItemStack stack) {
        var tank = PortableTank.unpack(stack);
        return tank != null && tank.capacity() == PortableTank.REINFORCED && tank.amount() == 152_379
            && tank.fluid().equals("Lava");
    }

    private static boolean unpackTank(DroneStation pad) {
        return fullTank(pad.port(DOWN).extract(1, s -> PortableTank.LARGE.equals(s.getItemId()), false));
    }

    private void fluid() {
        var pad = pad(world, 4);
        var feed = FluidLookup.find(world, x + 4, y, z + 18, UP);
        test.expect(pad.routes() == 2 && pad.input().getCapacity() == 15 && pad.duration() < 4
            && pad.modules() == 2 && pad.fluidEnabled() && feed != null && feed.insert("Water", 130_000, false) == 128_000,
            "an upgraded departure tray holds 15 stacks and 128 buckets, modules " + pad.modules());
        packTank(pad);
        var liquid = SignalReadings.read(world, x + 4, y, z + 18, SignalReadings.Kind.FLUID);
        test.expect(liquid != null && liquid.amount() == 128_000 && liquid.capacity() == 256_000,
            "combined liquid reading includes a full dispatch tank even when collection is empty, got " + liquid);
        for (short i = 1; i < 15; i++) {
            test.expect(pad.slotPort(i, true).insert(new ItemStack(STICK, i + 1), false) == i + 1,
                "feed dispatch position " + (i + 1) + " alongside a full tank and fluid module");
        }
        pad.insert(10_000, false);
    }

    private void delivery() {
        var dest = pad(world, 20);
        var take = FluidLookup.find(world, x + 20, y, z + 18, DOWN);
        test.expect(pad(world, 4).contents().isEmpty() && pad(world, 12).contents().isEmpty()
            && dest.contents().size() == 15 && dest.output().getItemStack((short) 14).getQuantity() == 15
            && take != null && take.amount() == 128_000 && take.extract("Water", 127_750, false) == 127_750,
            "skip a mismatched address and deliver the entire mixed manifest to the next valid destination");
        test.expect(unpackTank(dest), "the packed tank retains 152,379 mB of lava separately from the drone water tank");
        for (short i = 1; i < 15; i++) {
            var slot = dest.slotPort(i, false);
            test.expect(new ItemStack(STICK, i + 1).equals(slot.extract(64, s -> true, false))
                    && slot.extract(1, s -> true, false) == null,
                "collect only delivery position " + (i + 1) + " once beside a packed tank");
        }
        pad(world, 12).address(1);
        dest.insert(8_000, false);
        dest.input().setItemStackForSlot((short) 2, new ItemStack(STICK, 7));
        pad(world, 4).address(5);
    }

    private void returnTrip() {
        test.expect(pad(world, 12).contents().size() == 1 && pad(world, 20).contents().isEmpty()
                && new ItemStack(STICK, 7).equals(pad(world, 12).slotPort((short) 2, false).extract(8, s -> true, true)),
            "a different sender can serve the same pad");
        pad(world, 12).output().clear();
        LinkTool.use(world, VISITOR, pos(4, 18), true);
        pad(world, 4).address(1);
    }

    void ride(PretendPlayer player, Runnable finish) {
        new DroneRelayTests(test, world, x, 304, z + 4).run(player, () -> lineHistory(player, () -> board(player, finish)));
    }

    private void board(PretendPlayer player, Runnable finish) {
        var actor = player.ref().getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (bar.getActiveSlot() < 0) bar.setActiveSlot((byte) 0, actor, store);
        short slot = bar.getActiveSlot();
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(WrenchInteraction.ID), false);
        player.stand(x + 10.5, y - 4, z + 4.5);
        store.getComponent(actor, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(.2, 1, .056));
        var denied = RailWrenchTests.wrench(world, actor, true, true);
        test.expect(denied.consumed && denied.checks == 1, "a denied wrench click cannot attach a rider");
        test.later(4, () -> {
            test.expect(!Zipline.riding(world, actor), "a rejected passenger has no pivot");
            var click = RailWrenchTests.wrench(world, actor, false, true);
            test.expect(click.consumed && click.checks == 2 && click.replayed, "both line endpoints approve the wrench ray");
        });
        test.later(18, () -> {
            var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
            test.expect(Zipline.riding(world, actor) && feet.x > x + 11.5 && feet.y > y - 3,
                "ride the actual suspended wire toward the far pole, got " + feet);
            bar.getInventory().setItemStackForSlot(slot, ItemStack.EMPTY, false);
        });
        test.later(22, () -> {
            test.expect(!Zipline.riding(world, actor), "putting the wrench away releases the passenger");
            bar.getInventory().setItemStackForSlot(slot, new ItemStack(WrenchInteraction.ID), false);
            new ZiplineTests(test, world, player, x, y, z + 4).ride(() -> {
                bar.getInventory().setItemStackForSlot(slot, ItemStack.EMPTY, false);
                controls(player, () -> reader(player, () -> worlds(() ->
                    new LinkMarkTests(test, world, player, pos(4, 18)).drones(finish))));
            });
        });
    }

    private void controls(PretendPlayer player, Runnable then) {
        player.stand(x + 4.5, y + 2, z + 18.5);
        player.open(DronePage.open(player.ref(), world, new Vector3i(x + 4, y, z + 18)));
        test.later(4, () -> {
            player.click("Faces");
            player.click("Dispatch");
        });
        test.later(9, () -> {
            test.expect(pad(world, 4).direct() && pad(world, 4).allFaces() && "All faces".equals(player.text("FacesLabel"))
                    && "Direct dispatch".equals(player.text("DispatchLabel")),
                "the connected rider can select all faces and direct dispatch on the station page");
            player.click("Faces");
            player.click("Dispatch");
        });
        test.later(14, () -> {
            test.expect(!pad(world, 4).direct() && !pad(world, 4).allFaces(), "the rider restores the paired route");
            player.dismiss();
            test.later(3, then);
        });
    }

    private void reader(PretendPlayer player, Runnable then) {
        var actor = player.ref().getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var hand = bar.getInventory();
        short slot = bar.getActiveSlot();
        var pad = pad(world, 4);
        var pockets = ContainerPort.of(InventoryComponent.getCombined(store, actor, InventoryComponent.STORAGE_HOTBAR_BACKPACK));
        var shell = new ItemStack(PortableTank.SMALL);
        var reservoir = PortableTank.unpack(shell);
        test.expect(reservoir != null && reservoir.insert("Water", 10, false) == 10
                && pad.sendTank().insert("Water", 343, false) == 343 && !pad.linked(),
            "prepare a partly filled portable tank and an unlinked departure gauge");
        hand.setItemStackForSlot(slot, reservoir.write(shell), false);
        player.stand(x + 4.5, y + 2, z + 18.5);
        player.open(DronePage.open(player.ref(), world, new Vector3i(x + 4, y, z + 18)));
        test.later(4, () -> {
            player.click("CollectSend");
            player.click("CollectSend");
        });
        test.later(8, () -> {
            var filled = PortableTank.unpack(hand.getItemStack(slot));
            test.expect(filled != null && filled.amount() == 353 && filled.fluid().equals("Water")
                    && pad.sendTank().amount() == 0, "the Send gauge tops up the held tank exactly once, page " + player.hasPage() + ", left " + pad.sendTank().amount());
            player.dismiss();
            player.stand(x + 20.5, y + 2, z + 18.5);
            test.later(3, () -> player.open(DronePage.open(player.ref(), world, new Vector3i(x + 20, y, z + 18))));
        });
        test.later(15, () -> player.click("CollectTake"));
        test.later(19, () -> {
            var filled = PortableTank.unpack(hand.getItemStack(slot));
            test.expect(filled != null && filled.amount() == 603 && filled.fluid().equals("Water")
                    && pad(world, 20).takeTank().amount() == 0, "the Take gauge collects just the remaining delivered water, page " + player.hasPage()
                    + ", left " + pad(world, 20).takeTank().amount());
            player.dismiss();
            player.stand(x + 4.5, y + 2, z + 18.5);
            hand.setItemStackForSlot(slot, new ItemStack(TOOL), false);
            test.later(3, () -> player.open(DronePage.open(player.ref(), world, new Vector3i(x + 4, y, z + 18))));
        });
        test.later(26, () -> {
            player.click("Reader");
            player.click("Hotbar", slot, false);
        });
        test.later(30, () -> {
            test.expect("Add a marked tool".equals(player.text("MarkStatus")) && pad.tools().isEmpty()
                    && pad.input().isEmpty() && !ItemStack.isEmpty(hand.getItemStack(slot)),
                "the reader rejects a blank Link Tool without loading it as cargo, got " + player.text("MarkStatus"));
            LinkMarkInteraction.use(world, player.ref(), slot, hand.getItemStack(slot), pos(12, 18), false);
            test.expect(LinkMarks.destination(hand.getItemStack(slot)), "the held Link Tool records the receiving station");
            var deny = MachinePermissions.register(c -> c.world() == world && c.x() == x + 12 && TOOL.equals(c.action())
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            player.click("Hotbar", slot, false);
            test.later(4, () -> {
                deny.close();
                test.expect(!pad.linked() && ItemStack.isEmpty(hand.getItemStack(slot))
                        && LinkMarks.destination(pad.tools().getItemStack((short) 0))
                        && ItemStack.isEmpty(pad.tools().getItemStack((short) 1)) && "Busy or restricted".equals(player.text("MarkStatus")),
                    "a denied receiver leaves the tool in its own slot with an actionable refusal, got " + player.text("MarkStatus"));
                player.click("TryMark");
            });
        });
        test.later(38, () -> {
            var tool = pad.tools().getItemStack((short) 1);
            test.expect(pad.routes() == 1 && pad(world, 12).linked() && LinkMarks.destination(tool)
                    && ItemStack.isEmpty(pad.tools().getItemStack((short) 0)) && "Destination set".equals(player.text("MarkStatus"))
                    && pad.sampleType().isEmpty() && ItemStack.isEmpty(pad.port(DOWN).extract(1, s -> true, false)),
                "retry sets a route once and moves the tool into the return slot outside cargo and automation");
            var saved = DroneStation.CODEC.decode(DroneStation.CODEC.encode(pad, new ExtraInfo()), new ExtraInfo());
            var copy = pad.clone();
            test.expect(saved.contents().size() == 1 && LinkMarks.destination(saved.tools().getItemStack((short) 1))
                    && copy.tools() != pad.tools() && copy.contents().equals(saved.contents()),
                "saving, cloning and dismantling the pad preserve the marked tool exactly once");
            player.click("Reader");
            player.click("MarkOut", 0, false);
        });
        test.later(42, () -> {
            test.expect(LinkMarks.destination(pad.tools().getItemStack((short) 1)) && pad.input().isEmpty(),
                "a forged hidden grid click in cargo mode cannot remove the tool");
            player.click("Reader");
            player.click("MarkOut", 0, false);
        });
        test.later(46, () -> {
            var recovered = pockets.extract(1, LinkMarks::destination, false);
            test.expect(pad.tools().isEmpty() && LinkMarks.destination(recovered), "take the reusable marked tool back");
            if (!ItemStack.isEmpty(recovered)) hand.setItemStackForSlot(slot, recovered, false);
            player.click("Hotbar", slot, false);
        });
        test.later(50, () -> {
            test.expect(pad.routes() == 1 && LinkMarks.destination(pad.tools().getItemStack((short) 1))
                    && pad.input().isEmpty(), "reading the same target again neither disconnects it nor adds a duplicate");
            player.click("MarkOut", 0, false);
        });
        test.later(54, () -> {
            player.dismiss();
            test.expect(LinkMarks.destination(pockets.extract(1, LinkMarks::destination, false)) && pad.contents().isEmpty(),
                "the second use returns the same reusable tool without a leftover");
            LinkTool.use(world, VISITOR, pos(4, 18), true);
            then.run();
        });
    }

    private void worlds(Runnable done) {
        var other = Universe.get().getWorld("farshore");
        if (!test.expect(other != null && other != world, "a distinct world thread hosts the other endpoint")) {
            done.run();
            return;
        }
        var future = PeerWorld.prepare(other, x + 4, y, z + 18, () -> build(other, 4, 18, STATION));
        test.when(future::isDone, 420, () -> {
            if (!test.expect(future.getNow(false), "place the remote drone station and frames")) {
                done.run();
                return;
            }
            // The sender's ticks cannot tell us when another world has finished unfolding.
            PeerWorld.await(test, other, world.getTps() * REMOTE_SETUP_SECONDS, () -> {
                if (!Assemblies.isReady(other, x + 4, y, z + 18)) return null;
                return pad(other, 4) != null;
            }, unfolded -> {
                if (!test.expect(unfolded, "the remote drone station has finished unfolding")) {
                    done.run();
                    return;
                }
                var local = pad(world, 4);
                test.expect(LinkTool.use(world, VISITOR, pos(4, 18), false) == LinkTool.Result.SELECTED, "choose the first world");
                var connection = CompletableFuture.supplyAsync(() -> upgrade(other, 4) &&
                    LinkTool.use(other, VISITOR, pos(4, 18), false) == LinkTool.Result.LINKED, other);
                test.when(() -> connection.isDone() && local.foreign(), 10 * world.getTps(), () -> {
                    if (!test.expect(connection.getNow(false) && local.foreign(),
                            "join pads at identical coordinates in different worlds")) {
                        done.run();
                        return;
                    }
                    local.insert(8_000, false);
                    packTank(local);
                    test.expect(local.slotPort((short) 14, true).insert(new ItemStack(STICK, 9), false) == 9,
                        "queue sparse freight in the last slot for a cross-world route");
                    local.sendTank().insert("Water", 76_321, false);
                    test.when(() -> local.carrying() && local.progress() > 0, 10 * world.getTps(), () -> {
                        var saved = DroneStation.CODEC.decode(DroneStation.CODEC.encode(local, new ExtraInfo()), new ExtraInfo());
                        test.expect(saved.foreign() && saved.carrying() && saved.progress() > 0 && saved.progress() < 1
                            && saved.fluidCargo() == 76_321
                            && saved.cargoCount() == 10 && fullTank(saved.cargo()),
                            "a saved cross-world flight retains exactly its one paid parcel, got " + local.status());
                        test.when(() -> local.contents().isEmpty() && local.fluidCargo() == 0,
                            15 * world.getTps(), () -> verify(other, done));
                    });
                });
            });
        });
    }

    private void verify(World other, Runnable done) {
        var local = pad(world, 4);
        PeerWorld.await(test, other, 10 * world.getTps(), () -> {
            var remote = pad(other, 4);
            if (remote == null || remote.output().isEmpty()) return null;
            return unpackTank(remote) && remote.contents().size() == 1
                && new ItemStack(STICK, 9).equals(remote.slotPort((short) 14, false).extract(10, s -> true, true))
                && remote.slotPort((short) 1, false).extract(10, s -> true, false) == null
                && remote.takeTank().amount() == 76_321 && remote.takeTank().fluid().equals("Water");
        }, accepted -> {
            test.expect(accepted && local.contents().isEmpty() && local.fluidCargo() == 0,
                "the destination claims one cross-world parcel with the full Portable Tank and all its water, got " + local.status());
            var feed = FluidLookup.find(world, x + 4, y, z + 18, UP);
            test.expect(feed != null && feed.insert("Water", 700, false) == 700, "fill the return reserve before takeoff");
            var queue = local.slotPort((short) 1, true);
            test.expect(queue.insert(new ItemStack(STICK, 3), false) == 3, "queue the second slot before the return test");
            var drain = CompletableFuture.runAsync(() -> pad(other, 4).output().clear(), other);
            test.when(() -> drain.isDone() && local.carrying(), 10 * world.getTps(), () -> {
                test.expect(drain.isDone() && !drain.isCompletedExceptionally() && local.carrying()
                    && feed != null && !feed.canInsert() && feed.insert("Lava", 1, false) == 0,
                    "a retained pipe cannot occupy the departure tank while its liquid is in flight");
                test.expect(local.carrying() && !queue.canInsert() && queue.extract(3, s -> true, false) == null
                    && LinkTool.use(world, VISITOR, pos(4, 18), true) == LinkTool.Result.CLEARED
                    && !local.linked() && local.contents().size() == 1 && local.sendTank().amount() == 700
                    && new ItemStack(STICK, 3).equals(queue.extract(3, s -> true, true)),
                    "cutting the foreign link restores the undelivered load exactly once");
                PeerWorld.await(test, other, 10 * world.getTps(), () -> {
                    var remote = pad(other, 4);
                    if (remote == null || remote.linked()) return null;
                    return remote.contents().isEmpty() && remote.takeTank().amount() == 76_321;
                }, cleared -> {
                    if (test.expect(cleared, "the remote end releases the cancelled route without taking its load"))
                        direct(other, done);
                    else done.run();
                });
            });
        });
    }

    /** Repeat with the returned load, this time accepting it on the remote thread before takeoff. */
    private void direct(World other, Runnable done) {
        var local = pad(world, 4);
        local.direct(true);
        test.expect(LinkTool.use(world, VISITOR, pos(4, 18), false) == LinkTool.Result.SELECTED,
            "select the loaded pad for a direct route");
        var connection = CompletableFuture.supplyAsync(() -> !pad(other, 4).linked()
            && LinkTool.use(other, VISITOR, pos(4, 18), false) == LinkTool.Result.LINKED, other);
        test.when(() -> connection.isDone() && local.foreign(), 10 * world.getTps(), () -> {
            if (!test.expect(connection.getNow(false) && local.foreign(), "reconnect the two worlds for direct dispatch")) {
                done.run();
                return;
            }
            test.when(() -> local.linked() && local.contents().isEmpty() && local.progress() > 0, 10 * world.getTps(), () -> {
                boolean seen = local.linked() && local.contents().isEmpty() && local.progress() > 0;
                PeerWorld.await(test, other, 10 * world.getTps(), () -> {
                    var pad = pad(other, 4);
                    if (pad == null || !pad.landing() || pad.progress() <= 0 || pad.progress() >= 1
                            || !pad.output().isEmpty()) return false;
                    var copy = DroneStation.CODEC.decode(DroneStation.CODEC.encode(pad, new ExtraInfo()), new ExtraInfo());
                    return copy.landing() && copy.foreign() && copy.fluidCargo() == 700 && copy.cargoCount() == 3
                        && copy.takeTank().amount() == 76_321 && copy.progress() == pad.progress()
                        && copy.slotPort((short) 1, false).extract(3, s -> true, false) == null;
                }, accepted -> {
                    test.expect(seen && accepted && local.contents().isEmpty() && local.sendTank().amount() == 0,
                        "only the remote save owns the committed load while both worlds see the flight");
                    test.expect(LinkTool.use(world, VISITOR, pos(4, 18), true) == LinkTool.Result.CLEARED
                        && !local.linked() && local.contents().isEmpty() && local.sendTank().amount() == 0,
                        "removing a committed cross-world link cannot refund its shipment");
                    PeerWorld.await(test, other, 15 * world.getTps(), () -> {
                        var remote = pad(other, 4);
                        if (remote == null || remote.linked() || remote.landing()) return null;
                        var delivered = remote.slotPort((short) 1, false).extract(10, s -> STICK.equals(s.getItemId()), false);
                        return delivered != null && delivered.getQuantity() == 3 && remote.contents().isEmpty()
                            && remote.takeTank().amount() == 77_021 && remote.takeTank().fluid().equals("Water");
                    }, landed -> {
                        test.expect(landed, "a direct shipment lands across worlds after its link is gone");
                        done.run();
                    });
                });
            });
        });
    }
}
