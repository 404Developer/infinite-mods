package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.assembly.CarriedHand;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.belt.Belt;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.joml.Vector3i;

import static com.hytaleinfinite.selftest.BlueprintScreenTests.count;

/** Two real server processes share only the saved world. No live operator or preview crosses the restart. */
record PrinterRestartTests(SelfTest test, World world, int x, int y, int z) {
    private static final String PRINTER = "Kinetic_Blueprint_Printer", STONE = "Rock_Stone";
    private static final int OWNER = 491, GUEST = 492, SPAN = 6;

    void run(boolean resume, Runnable done) {
        if (resume) {
            test.when(() -> station(0) != null && station(SPAN) != null && station(-SPAN) != null, 100, () -> resume(done));
            return;
        }
        // The loaded printing workshop begins exactly one block east of the motor section.
        new DriveStreamingTests(test, world, x - 9, y, z + 9).load(() -> build(done), done);
    }

    private void build(Runnable done) {
        test.place(x - 9, y, z + 9, "Kinetic_Creative_Motor", Direction.EAST);
        KineticSource.set(world, x - 9, y, z + 9, 33);
        test.place(x - 8, y, z + 9, "Kinetic_Shaft", Direction.EAST);
        test.place(x - 7, y, z + 9, "Kinetic_Dynamo", Direction.WEST);
        for (int dx : new int[]{6, 9, -5, -2}) {
            test.place(x + dx, y + 1, z + SPAN, Deployer.BLOCK, Direction.UP);
            test.place(x + dx, y + 2, z + SPAN, "Kinetic_Creative_Motor", Direction.DOWN);
            test.place(x + dx, y - 2, z + SPAN, STONE, Direction.UP);
            if (dx < 0) KineticSource.set(world, x + dx, y + 2, z + SPAN, 0);
            if (dx == -5) test.place(x + dx, y - 1, z + SPAN, STONE, Direction.UP);
        }
        test.place(x + 11, y, z + 2, "Kinetic_Creative_Motor", Direction.EAST);
        test.place(x + 13, y, z + 2, "Kinetic_Creative_Motor", Direction.WEST);
        KineticSource.set(world, x + 13, y, z + 2, -16);
        test.place(x + 7, y + 1, z + 2, MobileWorkshop.DEPLOYER, Direction.DOWN);
        test.place(x + 8, y + 1, z + 2, MobileWorkshop.CHEST, Direction.UP);
        for (int dz : new int[]{-4, -2}) {
            test.place(x + 4, y, z + dz, PRINTER, Direction.UP);
            test.place(x + 5, y, z + dz, "Kinetic_Depot", Direction.UP);
            test.place(x + 6, y, z + dz, "Furniture_Crude_Chest_Small", Direction.UP);
        }
        for (int dz : new int[]{1, 5}) test.place(x - 6, y, z + dz, PRINTER, Direction.UP);
        for (int i : new int[]{0, 2, 4}) test.place(x - 5 + i, y, z + 12, "Kinetic_Shaft", Direction.SOUTH);
        BeltBuilder.build(world, BeltBuilder.plan(world, new Vector3i(x - 5, y, z + 12), new Vector3i(x - 1, y, z + 12)));
        for (int dz : new int[]{-3, 1}) test.place(x, y - 3, z + dz, PRINTER, Direction.UP);
        test.place(x, y, z, PRINTER, Direction.UP);
        test.place(x, y, z + SPAN, PRINTER, Direction.UP);
        test.place(x, y, z - SPAN, PRINTER, Direction.UP);
        for (int i = 1; i <= 4; i++) test.place(x + i, y, z + 12, STONE, Direction.UP);
        test.place(x, y - 1, z + 3, STONE, Direction.UP);
        test.place(x - 1, y - 1, z + 3, STONE, Direction.UP);
        join(OWNER, player -> start(player, done), done);
    }

    private BlueprintStation recycling(int dz) { return BlueprintStation.at(world, x + 4, y, z + dz); }

    private BlueprintStation belt(int dz) { return BlueprintStation.at(world, x - 6, y, z + dz); }

    private MobileHold cargo() { return MobileHold.at(world, x + 8, y + 1, z + 2); }

    private String headState() {
        long head = BlockPos.pack(x + 7, y + 1, z + 2);
        var tool = MobileTool.at(world, head);
        return tool == null ? "missing head" : tool.operation(MobileWorkshop.DEPLOYER)
            + " facing " + MobileWorkshop.face(world, head) + " · " + tool.status() + " · supplies " + cargo().contents().stream().map(ItemStack::getItemId).toList()
            + " · target " + Blocks.type(world, x + 7, y, z + 2).getId();
    }

    private WorkshopStep.Result print() {
        long head = BlockPos.pack(x + 7, y + 1, z + 2);
        return WorkshopStep.run(world, new long[]{head, BlockPos.offset(head, Direction.EAST)},
            Direction.SOUTH, new LongOpenHashSet(), true, true);
    }

    private Deployer arm(int dx) { return Deployer.at(world, x + dx, y + 1, z + SPAN); }

    private boolean placed(int dx) { return STONE.equals(Blocks.type(world, x + dx, y - 1, z + SPAN).getId()); }

    private BlueprintStation water(int dz) { return BlueprintStation.at(world, x, y - 3, z + dz); }

    private BlueprintStation station(int dz) { return BlueprintStation.at(world, x, y, z + dz); }

    private void join(int number, java.util.function.Consumer<PretendPlayer> action, Runnable done) {
        var visitor = new PretendPlayer(number);
        visitor.join();
        test.when(visitor::hasJoined, 300, () -> {
            if (!test.expect(visitor.hasJoined(), "connect printer " + (number == OWNER ? "operator" : "visitor"))) {
                done.run();
                return;
            }
            visitor.stand(x + (number == OWNER ? .5 : -.5), y, z + 3.5);
            test.later(10, () -> action.accept(visitor));
        });
    }

    private void start(PretendPlayer owner, Runnable done) {
        var gear = new Vector3i(x + 12, y, z + 2);
        var rotation = RotationTuple.get(Blocks.rotationFacing(Direction.EAST));
        var event = new PlaceBlockEvent(world.getChunkStore(), new ItemStack("Kinetic_Gearshift"), gear, rotation);
        KineticPlacement.planned(owner.ref().getReference(), event);
        if (!event.isCancelled()) test.place(gear.x, gear.y, gear.z, "Kinetic_Gearshift", Direction.EAST);
        var first = station(0);
        var second = station(SPAN);
        if (!test.expect(first != null && second != null && station(-SPAN) != null, "all printers have live inventories")) {
            done.run();
            return;
        }
        for (int dx : new int[]{6, 9, -5, -2}) {
            arm(dx).bind(owner.ref().getUuid());
            if (dx == 6) arm(dx).insert(new ItemStack(STONE, 2), false);
            if (dx == -2) arm(dx).insert(new ItemStack(STONE), false);
            if (dx == -5) {
                com.hytaleinfinite.kinetic.assembly.Deployers.toggleMode(world, x + dx, y + 1, z + SPAN);
                arm(dx).insert(new ItemStack("Tool_Pickaxe_Iron").withMaxDurability(20).withDurability(20), false);
            }
            BlockEntities.markChanged(world, x + dx, y + 1, z + SPAN);
            if (dx > 0) KineticSource.set(world, x + dx, y + 2, z + SPAN, 256);
        }
        var source = new Vector3i(x + 1, y, z + 12);
        var scroll = BlueprintStation.survey(world, source, source)
            .withMetadata("KineticAnchor", Codec.LONG, BlockPos.pack(x + 7, y, z + 2))
            .withMetadata("KineticAnchorWorld", Codec.STRING, world.getWorldConfig().getUuid().toString());
        MobileWorkshop.configure(world, x + 7, y + 1, z + 2, scroll, false, owner.ref());
        test.expect(cargo().port(null).insert(scroll, false) == 1
                && cargo().port(null).insert(new ItemStack(STONE), false) == 1,
            "load a pinned drawing and material before saving the moving printer");
        BlockEntities.markChanged(world, x + 8, y + 1, z + 2);
        test.expect(!print().finished(), "the pinned drawing can start its stroke before saving · " + headState());
        Fluids.set(world, x + 5, y, z + 12, "Water_Source", 1);
        var mixed = BlueprintStation.survey(world, new Vector3i(x + 4, y, z + 12), new Vector3i(x + 5, y, z + 12));
        for (int dz : new int[]{-3, 1}) {
            var printer = water(dz);
            printer.inventory().setItemStackForSlot((short) 0, mixed);
            printer.inventory().setItemStackForSlot((short) 1, new ItemStack(STONE));
            printer.inventory().setItemStackForSlot((short) 2, new ItemStack(BlueprintStation.POWDER));
            printer.click(world, x, y - 3, z + dz, owner.ref(), "Preview");
            printer.click(world, x, y - 3, z + dz, owner.ref(), "Print");
            test.expect(printer.running() && printer.total() == 2, "confirm a mixed water job before restart · " + printer.status());
        }
        var pair = BlueprintStation.survey(world, source, new Vector3i(source).add(1, 0, 0));
        for (int dz : new int[]{-4, -2}) {
            var printer = recycling(dz);
            printer.inventory().setItemStackForSlot((short) 0, pair);
            printer.inventory().setItemStackForSlot((short) 2, new ItemStack(BlueprintStation.POWDER));
            printer.click(world, x + 4, y, z + dz, owner.ref(), "Preview");
            test.expect(!printer.dismantle(owner.ref()) && printer.status().startsWith("Blocked"),
                "default replacement protects the empty depot · " + printer.status());
            printer.click(world, x + 4, y, z + dz, owner.ref(), "Dismantle");
            test.expect(printer.dismantle(owner.ref()), "opt into reclaiming empty equipment for this print");
        }
        test.later(7, () -> {
            for (int dz : new int[]{-4, -2}) {
                var printer = recycling(dz);
                for (var button : new String[]{"Preview", "Print"}) printer.click(world, x + 4, y, z + dz, owner.ref(), button);
                test.expect(printer.running() && printer.total() == 2, "approve the empty depot and chest · " + printer.status());
            }
        });
        var line = BlueprintStation.survey(world, new Vector3i(x - 5, y, z + 12), new Vector3i(x - 1, y, z + 12));
        BeltDrawingTests.forbid(new Vector3i(x - 2, y, z + 5));
        for (int dz : new int[]{1, 5}) {
            var printer = belt(dz);
            printer.inventory().setItemStackForSlot((short) 0, line);
            printer.inventory().setItemStackForSlot((short) 2, new ItemStack(BeltBuilder.ITEM));
            printer.inventory().setItemStackForSlot((short) 3, new ItemStack(BlueprintStation.POWDER));
            for (var button : new String[]{"Preview", "Print"}) printer.click(world, x - 6, y, z + dz, owner.ref(), button);
            test.expect(printer.running() && printer.total() == 4, "queue three shafts and one belt at " + dz + " · " + printer.status());
        }
        for (int dz : new int[]{0, SPAN, -SPAN}) {
            var printer = station(dz);
            var sheet = BlueprintStation.survey(world, new Vector3i(x + 1, y, z + 12), new Vector3i(x + 4, y, z + 12));
            printer.inventory().setItemStackForSlot((short) 0, sheet);
            printer.inventory().setItemStackForSlot((short) 1, new ItemStack(STONE, dz == 0 ? 4 : 1));
            printer.inventory().setItemStackForSlot((short) 2, new ItemStack(BlueprintStation.POWDER));
            if (dz != SPAN) Blocks.place(world, x + (dz == 0 ? 3 : 2), y, z + dz, "Rock_Basalt", Direction.UP);
            else for (int i = 0; i < 4; i++) printer.click(world, x, y, z + dz, owner.ref(), "Obstructions");
            printer.click(world, x, y, z + dz, owner.ref(), "Preview");
            printer.click(world, x, y, z + dz, owner.ref(), "Print");
            test.expect(printer.running() && printer.total() == 4, "confirm a four-block order · " + printer.status());
        }
        test.when(() -> first.progress() == 1, 100, () -> {
            first.click(world, x, y, z, owner.ref(), "Pause");
            test.when(() -> second.status().startsWith("Need ") && placed(6), 100, () -> {
                test.expect(placed(-5) && arm(-5).hand().getDurability() == 20 && !placed(-2) && arm(-2).hand() != null,
                    "loading two stopped hands checks the sites without changing terrain or paying");
                test.expect(placed(6) && arm(6).hand().getQuantity() == 1 && !placed(9),
                    "one hand records the builder's approved stroke before the restart");
                test.expect(KineticNetworks.of(world).speed(x - 7, y, z + 9) == -33,
                    "the workshop gets power across the boundary before saving");
                test.expect(KineticNetworks.of(world).speed(x + 12, y, z + 2) == 16,
                    "both motors agree through the builder's gearshift before saving");
                test.expect(BeltDrawingTests.refused() && belt(1).progress() == 0 && belt(5).progress() == 0,
                    "the operator checks even the empty spans while waiting for shafts");
                BeltDrawingTests.forbid(null);
                test.expect(water(1).progress() == 1 && water(-3).progress() == 1
                    && water(1).running() && water(-3).running(), "both reviewed jobs still need their water payment");
                test.expect(saved(first, 0, true, 3), "pause after the first paid cell");
                test.expect(saved(second, SPAN, false, 0) && second.status().startsWith("Need "),
                    "the second order waits for materials after paying once · " + second.status());
                test.expect(saved(station(-SPAN), -SPAN, false, 0), "a separate order records a specific replacement");
                done.run();
            });
        });
    }

    private boolean saved(BlueprintStation printer, int dz, boolean paused, int left) {
        return printer != null && printer.running() && printer.paused() == paused && printer.progress() == 1
            && printer.mode() == (dz == SPAN ? BlueprintStation.Mode.FILL : BlueprintStation.Mode.REPLACE)
            && printer.shots() == 399 && count(STONE, printer.inventory()) == left && printer.projectile() == null
            && STONE.equals(Blocks.type(world, x + 1, y, z + dz).getId())
            && (dz == -SPAN ? "Rock_Basalt".equals(Blocks.type(world, x + 2, y, z + dz).getId())
                : Blocks.isClear(Blocks.type(world, x + 2, y, z + dz)));
    }

    private void resume(Runnable done) {
        var first = station(0);
        var second = station(SPAN);
        if (!test.expect(saved(first, 0, true, 3) && saved(second, SPAN, false, 0),
                "both modes, charges, inventories, orders and first blocks survive server restart")) {
            done.run();
            return;
        }
        test.expect(arm(6).owner() != null && arm(6).owner().equals(arm(9).owner()) && placed(6),
            "both deployer builders survived the restart");
        var drives = KineticNetworks.of(world);
        var load = drives.node(x - 7, y, z + 9);
        test.expect(Blocks.sectionRef(world, x - 9, y, z + 9) == null && drives.node(x - 9, y, z + 9) == null
                && load != null && load.speed() == -33 && load.network().capacity() == 33 * 16_384
                && load.network().size() == 3,
            "the saved drive powers a cold workshop without waking the source section · " + load);
        test.place(x - 8, y, z + 9, "air", Direction.UP);
        var gear = BlockEntities.get(KineticBlock.getComponentType(), world, x + 12, y, z + 2);
        test.expect(gear != null && arm(6).owner().equals(gear.builder()),
            "the drive remembers its original builder across a restart");
        KineticNetworks.of(world).setShifted(x + 12, y, z + 2, true);
        Blocks.place(world, x + 6, y - 1, z + SPAN, "air", Direction.UP);
        arm(9).insert(new ItemStack(STONE), false);
        for (int dx : new int[]{6, 9, -5, -2}) KineticSource.set(world, x + dx, y + 2, z + SPAN, 256);
        test.expect(!print().finished(), "begin a paid drawing stroke with the original builder away · " + headState());
        for (int dz : new int[]{1, 5})
            belt(dz).inventory().setItemStackForSlot((short) 1, new ItemStack("Kinetic_Shaft", 3));
        var depot = Depots.at(world, x + 5, y, z - 4);
        var bar = new ItemStack("Ingredient_Bar_Iron");
        test.expect(depot != null && depot.port(Direction.UP).insert(bar, false) == 1, "place fresh cargo into a checked depot");
        for (int dz : new int[]{-4, -2}) recycling(dz).inventory().setItemStackForSlot((short) 1, new ItemStack(STONE, 2));
        var guarded = station(-SPAN);
        test.expect(saved(guarded, -SPAN, false, 0), "the guarded order retained its original terrain");
        Blocks.place(world, x + 2, y, z - SPAN, "Rock_Marble", Direction.UP);
        guarded.inventory().setItemStackForSlot((short) 1, new ItemStack(STONE, 3));
        var denyWater = MachinePermissions.register(c -> c.world() == world && c.action().equals("POUR")
            && c.x() == x + 2 && c.y() == y - 3 && c.z() == z - 3 ? Decision.DENY : Decision.PASS);
        for (int dz : new int[]{-3, 1})
            water(dz).inventory().setItemStackForSlot((short) 1, new ItemStack(LiquidMeasure.WATER));
        int[] deniedTransfers = {0};
        var changes = water(-3).inventory().registerChangeEvent(event -> deniedTransfers[0]++);
        second.inventory().setItemStackForSlot((short) 1, new ItemStack(STONE, 3));
        join(GUEST, stranger -> test.when(() -> !second.running() && !belt(1).running()
                && belt(5).status().contains("operator"), 240, () -> {
            denyWater.close();
            changes.unregister();
            test.expect(deniedTransfers[0] == 0, "an offline refusal never withdraws payment even temporarily · " + deniedTransfers[0]);
            var poured = Fluids.fluid(world, x + 2, y - 3, z + 1);
            test.expect(water(1).progress() == 2 && !water(1).running() && water(1).shots() == 398
                    && count(LiquidMeasure.BUCKET, water(1).inventory()) == 1 && poured != null
                    && "Water_Source".equals(poured.getId()), "an approved source resumes with one water payment · " + water(1).status());
            test.expect(!water(-3).running() && water(-3).shots() == 399 && count(LiquidMeasure.WATER, water(-3).inventory()) == 1
                    && Fluids.fluid(world, x + 2, y - 3, z - 3) == null && water(-3).status().startsWith("Refused"),
                "a new claim overrides the saved pour while its owner is offline · " + water(-3).status());
            var worked = recycling(-2);
            var kept = recycling(-4);
            test.expect(!worked.running() && !worked.dismantle(stranger.ref()) && worked.shots() == 398
                    && STONE.equals(Blocks.type(world, x + 5, y, z - 2).getId())
                    && STONE.equals(Blocks.type(world, x + 6, y, z - 2).getId()),
                "the confirmed option survives restart for one job and resets after replacing two empty units · " + worked.status());
            test.expect(!kept.running() && kept.status().contains("Blocked") && kept.shots() == 0
                    && count(STONE, kept.inventory()) == 2 && count(BlueprintStation.POWDER, kept.inventory()) == 1
                    && depot == Depots.at(world, x + 5, y, z - 4) && depot.contents().equals(java.util.List.of(bar)),
                "a newly loaded depot blocks even an approved replacement with no charge · " + kept.status());
            var pulley = Belts.at(world, x - 3, y, z + 1);
            test.expect(pulley != null && pulley.kind() == Belt.Kind.PULLEY && pulley.length() == 5 && belt(1).shots() == 396
                    && belt(1).contents().size() == 1 && !belt(1).running(),
                "the absent operator's whole belt connects from fresh supplies exactly once · " + belt(1).status());
            test.expect(belt(5).status().contains("operator") && belt(5).shots() == 397 && belt(5).progress() == 3
                    && count(BeltBuilder.ITEM, belt(5).inventory()) == 1 && Belts.at(world, x - 3, y, z + 5) == null,
                "a denied span keeps its connector and waits for the original operator · " + belt(5).status());
            test.expect(drives.speed(x - 7, y, z + 9) == 0,
                "cutting the live shaft disconnects the remembered source");
            test.expect(Blocks.isClear(Blocks.type(world, x + 12, y, z + 2))
                    && KineticNetworks.of(world).speed(x + 11, y, z + 2) == 16,
                "the same prechecked gearshift releases during a fault with the builder away");
            test.expect(print().finished() && STONE.equals(Blocks.type(world, x + 7, y, z + 2).getId())
                    && cargo().contents().size() == 1 && !STONE.equals(cargo().contents().getFirst().getItemId()),
                "a prechecked moving head pays once after restart and keeps the drawing · " + headState());
            test.expect(saved(first, 0, true, 3) && complete(second, SPAN),
                "prechecked cells finish with real supplies while the original operator is absent");
            test.expect(!guarded.running() && guarded.status().contains("Site changed")
                && count(STONE, guarded.inventory()) == 3 && guarded.shots() == 399
                && "Rock_Marble".equals(Blocks.type(world, x + 2, y, z - SPAN).getId()),
                "an offline order cannot replace changed terrain or spend payment · " + guarded.status());
            test.expect(placed(-2) && arm(-2).hand() == null && !placed(-5) && arm(-5).hand().getDurability() == 19
                    && arm(-5).products().equals(java.util.List.of(new ItemStack("Rock_Stone_Cobble"))),
                "both unpowered hands can perform their first approved stroke after an offline restart · "
                    + placed(-2) + " · " + arm(-5).products());
            test.expect(placed(6) && arm(6).hand() == null && !placed(9) && arm(9).hand() != null,
                "an absent owner's exact stroke repeats without granting authority to a different hand");
            unattended();
            join(OWNER, owner -> {
                test.expect(complete(second, SPAN) && saved(first, 0, true, 3),
                    "the operator rejoining cannot replay completed work or override a manual pause");
                first.click(world, x, y, z, owner.ref(), "Pause");
                test.when(() -> !first.running(), 200, () -> {
                    test.expect(!belt(5).running() && belt(5).shots() == 396 && Belts.at(world, x - 3, y, z + 5) != null,
                        "a fresh live review can allow the waiting connector · " + belt(5).status());
                    test.expect(placed(9) && arm(9).hand() == null, "the new site gets its own approval when the builder returns");
                    test.expect(complete(first, 0) && complete(second, SPAN),
                        "after explicit resume both orders pay four blocks and four shots each, once");
                    done.run();
                });
            }, done);
        }), done);
    }

    private void unattended() {
        var open = KineticSettings.CODEC.decode(new org.bson.BsonDocument("OfflineDeployerWork",
            new org.bson.BsonString("Always")), new com.hypixel.hytale.codec.ExtraInfo());
        var typo = KineticSettings.CODEC.decode(new org.bson.BsonDocument("OfflineDeployerWork",
            new org.bson.BsonString("Alwayss")), new com.hypixel.hytale.codec.ExtraInfo());
        test.expect(open.offlineDeployerWork() && !typo.offlineDeployerWork() && !KineticSettings.current().offlineDeployerWork(),
            "dedicated servers require an explicit unattended grant and a typo cannot open new cells");
        var builder = arm(9).owner();
        var moving = arm(6).clone();
        var box = ContainerPort.of(new SimpleItemContainer((short) 1));
        box.insert(new ItemStack(STONE), false);
        long pos = BlockPos.pack(x + 9, y - 1, z + SPAN);
        test.expect(CarriedHand.mounted(world, pos, Direction.DOWN, moving, box, p -> true, () -> true) == null,
            "a different hand cannot borrow the builder's previous approval");
        try (var grant = MachinePermissions.register(contact ->
                contact.world() == world && builder.equals(contact.builder()) && contact.x() == x + 9
                    && contact.y() == y - 1 && contact.z() == z + SPAN && contact.direction() == Direction.DOWN
                    && contact.kind() == MachinePermissions.Kind.PLACE && STONE.equals(contact.product())
                    && STONE.equals(contact.hand().getItemId()) ? Decision.ALLOW : Decision.PASS)) {
            var first = CarriedHand.mounted(world, pos, Direction.DOWN, moving, box, p -> true, () -> true);
            try (var veto = MachinePermissions.register(contact -> Decision.DENY)) {
                test.expect(first != null && !first.run().getAsBoolean() && !placed(9) && moving.hand() == null
                        && box.extract(1, s -> true, true) != null,
                    "a claim change during a stroke overrides the grant before taking cargo");
            }
            var next = CarriedHand.mounted(world, pos, Direction.DOWN, moving, box, p -> true, () -> true);
            test.expect(next != null && next.run().getAsBoolean() && placed(9) && moving.hand() == null
                    && ItemStack.isEmpty(box.extract(1, s -> true, true)),
                "a claim can approve a new site for an offline builder using the actual borrowed supply");
        }
        Blocks.place(world, x + 9, y - 1, z + SPAN, "air", Direction.UP);
        box.insert(new ItemStack(STONE), false);
        test.expect(CarriedHand.mounted(world, pos, Direction.DOWN, moving, box, p -> true, () -> true) == null,
            "a one-time grant is never stored as permanent site approval");
    }

    private boolean complete(BlueprintStation printer, int dz) {
        if (printer.running() || printer.progress() != 4 || printer.shots() != 396 || count(STONE, printer.inventory()) != 0
                || count(BlueprintStation.POWDER, printer.inventory()) != 0 || !printer.status().startsWith("Complete")) return false;
        for (int i = 1; i <= 4; i++) if (!STONE.equals(Blocks.type(world, x + i, y, z + dz).getId())) return false;
        return true;
    }
}
