package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerator;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.BeamPhysics;
import com.hytaleinfinite.circuitry.accelerator.Collision;
import com.hytaleinfinite.circuitry.accelerator.FieldDetector;
import com.hytaleinfinite.circuitry.accelerator.FieldPower;
import com.hytaleinfinite.circuitry.accelerator.FieldRift;
import com.hytaleinfinite.circuitry.ui.AcceleratorPage;
import java.util.UUID;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.accelerator.Accelerators.*;

/** Independent lines in an empty loaded section. The portal shots use an actual server-side player. */
final class CollisionTests {
    private static final int LEFT = 2, RIGHT = 10, MIDDLE = 6;
    private static final String FEED = "Circuitry_Carbon_Dust";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    CollisionTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(1, this::build);
        test.step(6, this::launch);
        for (int tick = 6; tick < 72; tick++) test.step(tick, this::supply);
        test.step(12, this::measure);
        test.step(22, this::overspeed);
        test.step(72, this::products);
        test.step(10 + 4 * world.getTps(), this::openEnd);
        materials().schedule();
        int routes = new BeamRouteTests(test, world, x, y, z).schedule();
        return Math.max(routes, 11 + 4 * world.getTps());
    }

    private void put(int dx, int dy, int dz, String id) {
        test.expect(Blocks.place(world, x + dx, y + dy, z + dz, id, RotationTuple.NONE),
            "place " + id + " for collision line " + dz);
    }

    private long at(int dx, int dy, int dz) { return BlockPos.pack(x + dx, y + dy, z + dz); }
    private Accelerator launcher(int dx, int dy, int dz) { return Accelerators.at(world, x + dx, y + dy, z + dz); }
    private FieldPower supply(int dx, int dy, int dz) { return Accelerators.power(world, at(dx, dy, dz)); }

    private void build() {
        test.expect(Collision.RECIPES.size() == 11 && BeamPhysics.reach(1) == 2 && BeamPhysics.reach(100) == 5
            && BeamPhysics.reach(10_000) == 10 && !BeamPhysics.bends(100, 1, 1) && BeamPhysics.bends(100, 1, 2)
            && FieldDetector.strength(10) == 1 && FieldDetector.strength(11) == 2 && FieldDetector.strength(15_001) == 15,
            "gap, bend and detector thresholds include exact boundaries");
        for (int dx = 1; dx <= 25; dx++) for (int dy = -2; dy <= 11; dy++) for (int dz = 0; dz < 26; dz++) {
            if (Blocks.type(world, x + dx, y + dy, z + dz) != BlockType.EMPTY) {
                Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
            }
        }
        for (int i = 0; i < Collision.RECIPES.size(); i++) pair(0, i * 2 + 1);
        put(MIDDLE, 1, 1, "Kinetic_Clear_Glass");
        put(MIDDLE, 2, 1, ABSORBER);
        put(LEFT, 4, 1, ID);
        put(4, 4, 1, MOTOR);
        put(6, 4, 1, DETECTOR);
        put(LEFT, 4, 6, ID);
        put(RIGHT, 4, 6, ID);
        for (int i = 1; i < RIGHT - LEFT; i++) put(LEFT + i, 4, 6, CHANNEL);
        for (int dz : new int[]{13, 21}) {
            put(LEFT, 4, dz, ID);
            put(LEFT, 3, dz, MOTOR);
            put(4, 4, dz, CHANNEL);
            for (var rotation : RotationTuple.VALUES) {
                if (!Blocks.rotate(rotation, 1, 0, 0).equals(-1, 0, 0) || !Blocks.rotate(rotation, 0, 1, 0).equals(0, 1, 0)) continue;
                test.expect(Blocks.place(world, x + 6, y + 4, z + dz - 2, CHANNEL, rotation), "build the diagonal return");
                break;
            }
            put(8, 4, dz - 2, DETECTOR);
        }
        for (int lane : new int[]{3, 11, 19, 24}) {
            pair(9, lane);
            put(MIDDLE, 8, lane - 1, "Rock_Stone");
            put(MIDDLE, 8, lane, "Rock_Stone");
        }
    }

    private void pair(int dy, int lane) {
        for (int dx : new int[]{LEFT, RIGHT}) {
            put(dx, dy, lane, ID);
            put(dx, dy - 1, lane, MOTOR);
        }
    }

    private void start(int dx, int dy, int dz, int profile, String feed, UUID user) {
        var source = launcher(dx, dy, dz);
        if (!test.expect(source != null && source.selectRecipe(profile) && source.injector(), "select projectile " + profile)) return;
        if (dx == RIGHT && !source.reversed()) source.reverse();
        if (user != null) source.operator(user);
        var stack = new ItemStack(feed);
        test.expect(stack.isValid() && source.port(Direction.UP).insert(stack, true) == 1
            && source.input().isEmpty() && source.port(Direction.UP).insert(stack, false) == 1,
            "the launcher accepts one " + feed);
        if (!source.enabled()) source.toggle();
    }

    private void launch() {
        var motor = EnergyLookup.find(world, x + LEFT, y - 1, z + 1, Direction.DOWN);
        var absorber = EnergyLookup.find(world, x + MIDDLE, y + 2, z + 1, Direction.SOUTH);
        test.expect(motor != null && motor.insert(8_000_000, true) == 5_000_000 && motor.getAmount() == 0
                && !motor.canExtract() && absorber != null && !absorber.canInsert() && absorber.getCapacity() == 1_000_000,
            "the cable API distinguishes motors from absorbers");
        motorFaces();
        for (int i = 0; i < Collision.RECIPES.size(); i++) {
            var recipe = Collision.RECIPES.get(i);
            start(LEFT, 0, i * 2 + 1, 3 + i, recipe.second(), null);
            start(RIGHT, 0, i * 2 + 1, 3 + i, recipe.first(), null);
        }
        start(LEFT, 4, 1, 3, FEED, null);
        start(LEFT, 4, 6, 3, FEED, null);
        start(RIGHT, 4, 6, 3, FEED, null);
        supply(4, 4, 1).insert(20, false);
        for (int dz : new int[]{13, 21}) {
            test.expect(Accelerators.cycleChannel(world, x + 4, y + 4, z + dz).turn() < 0
                && Accelerators.cycleChannel(world, x + 6, y + 4, z + dz - 2).turn() < 0, "set two opposite 45 degree turns");
            var recipe = Collision.RECIPES.get(dz == 13 ? 0 : 1);
            start(LEFT, 4, dz, dz == 13 ? 3 : 4, recipe.first(), null);
        }
        var page = AcceleratorPage.open(InstrumentSnapshot.viewer(), world, new Vector3i(x + LEFT, y, z + 1));
        var labels = InstrumentSnapshot.read(page).labels();
        test.expect("500 blocks/s".equals(labels.get("#Laps")) && "Diamond".equals(labels.get("#Product")),
            "the injector screen reports the pair's minimum impact speed and result");
    }

    private void motorFaces() {
        int bx = x + LEFT, by = y - 1, bz = z + 1;
        var side = Direction.WEST;
        var input = EnergyLookup.find(world, bx, by, bz, side);
        test.expect(input.canInsert() && !input.canExtract() && input.insert(5_000_000, false) == 5_000_000
                && input.extract(1, false) == 0, "motor wiring remains import only before touching the wrench");
        var mode = BlockSides.nextEnergy(world, bx, by, bz, side);
        var out = EnergyLookup.find(world, bx, by, bz, side);
        var other = EnergyLookup.find(world, bx, by, bz, Direction.EAST);
        test.expect(mode == SideMode.EXPORT && out != null && out.canExtract() && !out.canInsert()
                && !other.canExtract() && out.extract(5_000_000, true) == 5_000_000 && out.getAmount() == 5_000_000
                && out.extract(2_000_000, false) == 2_000_000 && out.getAmount() == 3_000_000,
            "the wrench enables full motor extraction on one face, including a cost-free preview");
        mode = BlockSides.nextEnergy(world, bx, by, bz, side);
        var both = EnergyLookup.find(world, bx, by, bz, side);
        test.expect(mode == SideMode.BOTH && both.insert(5_000_000, false) == 2_000_000
                && both.extract(5_000_000, false) == 5_000_000 && both.getAmount() == 0,
            "both-way motor access never duplicates charge");
        test.expect(BlockSides.nextEnergy(world, bx, by, bz, side) == SideMode.OFF
                && EnergyLookup.find(world, bx, by, bz, side) == null
                && BlockSides.nextEnergy(world, bx, by, bz, side) == SideMode.IMPORT,
            "the motor face closes then returns to its initial direction");
    }

    private void supply() {
        for (int i = 0; i < Collision.RECIPES.size(); i++) for (int dx : new int[]{LEFT, RIGHT}) {
            var source = launcher(dx, 0, i * 2 + 1);
            if (!source.input().isEmpty()) supply(dx, -1, i * 2 + 1).insert(5_000_000, false);
        }
        for (int dz : new int[]{13, 21}) supply(LEFT, 3, dz).insert(5_000_000, false);
    }

    private void measure() {
        var absorber = supply(MIDDLE, 2, 1);
        long charge = absorber.getAmount();
        test.expect(charge >= 2_500_000 / 12 && charge <= 1_000_000 && absorber.extract(charge, true) == charge
            && absorber.getAmount() == charge && absorber.extract(charge, false) == charge && absorber.getAmount() == 0,
            "the absorber captures an axial ray through a glass shield and exposes exactly that power, got " + charge);
        test.expect(supply(LEFT, -1, 1).getAmount() == 5_000_000L - 249 * 250 * 5, "injector pays 10 E per current speed step");
        var shot = launcher(LEFT, 4, 1);
        var restored = Accelerator.CODEC.decode(Accelerator.CODEC.encode(shot, new ExtraInfo()), new ExtraInfo());
        test.expect(restored.injector() && restored.inFlight() && restored.input().isEmpty() && restored.speed() == 1,
            "the free beam preserves the spent feed and live speed on save");
        var live = InstrumentSnapshot.read(AcceleratorPage.open(InstrumentSnapshot.viewer(), world,
            new Vector3i(x + LEFT, y + 4, z + 1)));
        test.expect(live.visible().contains("#FlightReport") && "In flight".equals(live.labels().get("#FlightEvent"))
                && "Gate gap ≤ 2 blocks".equals(live.labels().get("#FlightGap"))
                && "Turn · need > 0.40".equals(live.labels().get("#FlightTurn"))
                && restored.flight().equals(shot.flight()) && FEED.equals(restored.flight().item()),
            "the live flight page gives the true low-speed gap, first turn threshold and item through save");
        var good = Accelerators.detector(world, x + 8, y + 4, z + 11);
        test.expect(good.speed() == 250 && good.charge() == 99, "a 250 block/s shot crosses two diagonal turns, got " + good.speed());
    }

    private void overspeed() {
        var bad = launcher(LEFT, 4, 21);
        test.expect(bad.event().contains("Too fast") && Accelerators.detector(world, x + 8, y + 4, z + 19).speed() == 0,
            "a beam too fast for the second bend escapes along its tangent, got " + bad.event());
        var saved = Accelerator.CODEC.decode(Accelerator.CODEC.encode(bad, new ExtraInfo()), new ExtraInfo());
        var report = InstrumentSnapshot.read(AcceleratorPage.open(InstrumentSnapshot.viewer(), world,
            new Vector3i(x + LEFT, y + 4, z + 21))).labels();
        test.expect("Turn missed".equals(report.get("#FlightEvent"))
                && BlockPos.toString(at(6, 4, 19)).equals(report.get("#FlightPos"))
                && "Turn 8.83 · need > 20.00".equals(report.get("#FlightTurn"))
                && "Gate gap ≤ 10 blocks".equals(report.get("#FlightGap"))
                && saved.flight().equals(bad.flight()) && bad.clone().flight().equals(saved.flight()),
            "turn diagnostics identify the actual failed gate before tangent travel and survive reload · " + saved.flight());
    }

    private void products() {
        var report = InstrumentSnapshot.read(AcceleratorPage.open(InstrumentSnapshot.viewer(), world,
            new Vector3i(x + LEFT, y, z + 1))).labels();
        test.expect("Collision".equals(report.get("#FlightEvent"))
                && BlockPos.toString(at(MIDDLE, 0, 1)).equals(report.get("#FlightPos"))
                && "250 blocks/s".equals(report.get("#FlightSpeed")) && "Gate gap ≤ 7 blocks".equals(report.get("#FlightGap"))
                && launcher(LEFT, 0, 1).impact() == 500, "both particles share the impact cell but retain their own speed limits");
        for (int i = 0; i < Collision.RECIPES.size(); i++) {
            var recipe = Collision.RECIPES.get(i);
            var a = launcher(LEFT, 0, i * 2 + 1);
            var b = launcher(RIGHT, 0, i * 2 + 1);
            var receiver = a.output().isEmpty() ? b : a;
            var product = receiver.port(Direction.DOWN).extract(1, s -> true, false);
            test.expect(a.impact() == recipe.threshold() && a.impact() == b.impact() && a.batches() == 1 && b.batches() == 1
                    && !ItemStack.isEmpty(product) && recipe.output().equals(product.getItemId()) && product.isValid()
                    && a.input().isEmpty() && b.input().isEmpty() && a.output().isEmpty() && b.output().isEmpty(),
                recipe.name() + " yields exactly one " + recipe.output() + " at " + recipe.threshold() + ", got "
                    + a.impact() + " and " + a.event());
        }
    }

    private void openEnd() {
        var lone = launcher(LEFT, 4, 1);
        test.expect(!lone.inFlight() && lone.impact() == 2 && lone.detectors() == 1 && supply(4, 4, 1).getAmount() == 10,
            "an inline motor adds one step for 10 E between separated gates, got " + lone.event() + " at " + lone.impact());
        test.expect("Gate missing".equals(lone.flight().stage()) && Long.valueOf(at(6, 4, 1)).equals(lone.flight().position())
                && lone.flight().speed() == 2, "a missing-gate report identifies the last guide · " + lone.flight());
        var slow = launcher(LEFT, 4, 6);
        test.expect(slow.impact() == 2 && slow.event().contains("too slow") && slow.output().isEmpty(),
            "two under-speed particles spend one feed each without creating a product");
    }

    long freightGate() { return at(MIDDLE, 9, 24); }

    private MaterialCollisionTests materials() { return new MaterialCollisionTests(test, world, x + 14, y + 3, z + 2); }

    void portals(PretendPlayer player, Runnable done) {
        new AbsorberTests(test, world, x + 14, y + 9, z + 654).run(
            () -> materials().panel(player, () -> openPortals(player, done)));
    }

    private void openPortals(PretendPlayer player, Runnable done) {
        var worlds = new RiftTests(test, world, player, done);
        long thermal = at(MIDDLE, 9, 3), astral = at(MIDDLE, 9, 19);
        long secondThermal = at(MIDDLE, 9, 11), secondAstral = freightGate();
        Runnable local = () -> secondThermal(player, () -> {
            var first = Accelerators.rift(world, thermal);
            var second = Accelerators.rift(world, secondThermal);
            test.expect(first != null && second != null && !first.linked() && !second.linked(),
                "two simultaneous Thermal gates stay independent for the same operator");
            var pair = new RiftRouteTests(test, world, player, thermal, secondThermal);
            worlds.another(thermal, secondThermal, () -> pair.run(() ->
                transit(player, () -> worlds.escape(astral, () -> worlds.offline(secondAstral)))));
        });
        new BoreTests(test, world, player, x + 2, y + 6, z + 24).run(() -> {
            put(MIDDLE - 1, 8, 3, "Rock_Stone");
            put(MIDDLE - 1, 8, 19, "Rock_Stone");
            var veto = MachinePermissions.register(contact -> contact.kind() == Kind.PLACE && ID.equals(contact.action())
                && RIFT.equals(contact.product()) && player.ref().getUuid().equals(contact.builder())
                && contact.z() == z + 3 ? Decision.DENY : Decision.PASS);
            fire(player, new int[]{3}, () -> {
                veto.close();
                test.expect(Accelerators.rift(world, thermal) == null && launcher(LEFT, 9, 3).event().equals("Portal obstructed"),
                    "a live machine claim blocks the collision portal before placement");
                test.expect("Rock_Stone".equals(Blocks.type(world, x + MIDDLE - 1, y + 8, z + 3).getId()),
                    "an obstructed portal leaves its collision site intact");
                Runnable gateway = () -> new GatewayTests(test, world, player, x + 15, y + 6, z + 15, done).run(astral, local);
                var terrain = new RiftSiteTests(test, world, player, thermal, astral);
                terrain.guard();
                fire(player, new int[]{3, 19, 24}, () -> {
                    terrain.check();
                    test.expect("Rock_Volcanic".equals(Blocks.type(world, x + MIDDLE - 1, y + 8, z + 3).getId()),
                        "a Thermal collision changes nearby stone to Volcanic");
                    test.expect("Rock_Calcite".equals(Blocks.type(world, x + MIDDLE - 1, y + 8, z + 19).getId()),
                        "an Astral collision changes nearby stone to Calcite");
                    put(MIDDLE - 1, 8, 3, "air");
                    put(MIDDLE - 1, 8, 19, "air");
                    worlds.visit(thermal, false, () -> worlds.visit(astral, true, () ->
                        worlds.another(astral, secondAstral, () -> worlds.revisit(thermal, gateway))));
                });
            });
        });
    }

    private void secondThermal(PretendPlayer player, Runnable next) {
        var site = new Vector3i(x + MIDDLE + 1, y + 8, z + 11);
        put(MIDDLE + 1, 8, 11, "Rock_Stone");
        var mutation = BreakGuard.observe(world, site, () -> {
            Blocks.place(world, site.x, site.y, site.z, "air", Direction.UP);
            Blocks.place(world, site.x, site.y, site.z, "Rock_Stone", Direction.UP);
        });
        fire(player, new int[]{11}, () -> {
            mutation.close();
            test.expect(player.ref().getUuid().equals(mutation.actor())
                    && "Rock_Stone".equals(Blocks.type(world, site.x, site.y, site.z).getId()),
                "a listener replacing stone with identical stone cancels terrain conversion at that cell");
            put(MIDDLE + 1, 8, 11, "air");
            next.run();
        });
    }

    private void fire(PretendPlayer player, int[] lanes, Runnable ready) {
        player.stand(x + 14.5, y + 9, z + 6.5);
        for (int lane : lanes) for (int dx : new int[]{LEFT, RIGHT}) {
            start(dx, 9, lane, lane >= 19 ? 15 : 14, lane >= 19 ? "Ingredient_Void_Essence" : "Ingredient_Fire_Essence",
                player.ref().getUuid());
        }
        for (int t = 1; t <= 32; t++) test.later(t, () -> {
            for (int lane : lanes) for (int dx : new int[]{LEFT, RIGHT}) {
                supply(dx, 8, lane).insert(5_000_000, false);
            }
        });
        test.later(40, ready);
    }

    private void transit(PretendPlayer player, Runnable done) {
        var a = Accelerators.rift(world, at(MIDDLE, 9, 3));
        var b = Accelerators.rift(world, at(MIDDLE, 9, 11));
        var c = Accelerators.rift(world, at(MIDDLE, 9, 19));
        if (!test.expect(a != null && b != null && c != null && a.linked() && b.linked() && !c.linked()
                && a.partner() == at(MIDDLE, 9, 11) && c.astral() && !a.astral(),
                "matching thermal gates pair separately from the astral gate, got " + launcher(LEFT, 9, 3).event())) {
            done.run();
            return;
        }
        var data = FieldRift.CODEC.encode(a, new ExtraInfo()).asDocument();
        var saved = FieldRift.CODEC.decode(data, new ExtraInfo());
        test.expect(saved.local() && saved.linked() && saved.partner() == a.partner(), "the portal keeps its reciprocal endpoint on reload");
        data.remove("Local");
        var legacy = FieldRift.CODEC.decode(data, new ExtraInfo());
        test.expect(legacy.local() && legacy.partner() == a.partner(), "an older portal save retains its local pairing");
        put(MIDDLE, 10, 10, "Rock_Stone");
        player.stand(x + MIDDLE + .5, y + 9, z + 3.5);
        test.later(10, () -> {
            var ref = player.ref().getReference();
            var at = ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
            test.expect(Math.abs(at.z - (z + 3.5)) < .5, "the portal refuses a landing with a blocked head space");
            var denied = MachinePermissions.register(contact -> contact.world() == world && contact.kind() == Kind.USE
                && RIFT.equals(contact.action()) && contact.x() == x + MIDDLE && contact.y() == y + 10
                && contact.z() == z + 10 ? Decision.DENY : Decision.PASS);
            put(MIDDLE, 10, 10, "air");
            test.later(9, () -> {
                denied.close();
                test.expect(Math.abs(ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition().z
                    - (z + 3.5)) < .5, "an upper-cell claim blocks a local gate's clear landing");
            });
        });
        test.later(30, () -> {
            var ref = player.ref().getReference();
            var at = ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
            test.expect(Math.abs(at.z - (z + 10.5)) < 1.5, "the operator steps through to the clear landing, got " + at.z);
            player.stand(x + 20.5, y + 9, z + 6.5);
            start(LEFT, 9, 3, 17, "Circuitry_Exotic_Matter", player.ref().getUuid());
            for (int t = 1; t <= 235; t++) test.later(t, () -> supply(LEFT, 8, 3).insert(5_000_000, false));
            test.later(240, () -> singularity(player, done));
        });
    }

    private void singularity(PretendPlayer player, Runnable done) {
        var rift = Accelerators.rift(world, at(MIDDLE, 9, 3));
        var source = launcher(LEFT, 9, 3);
        test.expect(rift != null && rift.collapsed() && source.impact() == 15_001,
            "the 15,001 block/s shot collapses its own active portal, got " + source.event() + " at " + source.impact()
                + ", rift " + (rift == null ? "missing" : rift.collapsed()) + ", block "
                + Blocks.type(world, x + MIDDLE, y + 9, z + 3).getId());
        put(MIDDLE, 9, 4, ABSORBER);
        if (Blocks.type(world, x + MIDDLE, y + 9, z + 2) == BlockType.EMPTY) put(MIDDLE, 9, 2, "Rock_Stone");
        test.later(12 * world.getTps(), () -> {
            test.expect(Blocks.type(world, x + MIDDLE, y + 9, z + 2) == BlockType.EMPTY
                && supply(MIDDLE, 9, 4).getAmount() >= 50_000, "black hole pulls ordinary rock and feeds radiation to a collector, got "
                + Blocks.type(world, x + MIDDLE, y + 9, z + 2).getId() + " and " + supply(MIDDLE, 9, 4).getAmount() + " E");
            if (rift != null && rift.collapsed()) reach(player, rift, done);
            else done.run();
        });
    }

    private void reach(PretendPlayer player, FieldRift hole, Runnable done) {
        long holePos = at(MIDDLE, 9, 3);
        long far = at(MIDDLE + 10, 9, 11);
        var operator = player.ref().getUuid();
        var other = new Vector3i(x + MIDDLE + 1, y + 9, z + 4);
        put(MIDDLE + 10, 9, 11, "Rock_Stone");
        put(MIDDLE + 1, 9, 4, "Rock_Stone");
        boolean[] claimed = {false};
        var shield = MachinePermissions.register(contact -> {
            if (contact.world() != world || contact.kind() != Kind.BREAK || !RIFT.equals(contact.action())) return Decision.PASS;
            if (other.equals(contact.x(), contact.y(), contact.z())) claimed[0] = operator.equals(contact.builder());
            return BlockPos.pack(contact.x(), contact.y(), contact.z()) == far ? Decision.ALLOW : Decision.DENY;
        });
        player.stand(x + MIDDLE + 3.5, y + 9, z + 3.5);
        test.later(7 * world.getTps(), () -> {
            test.expect(!hole.extended() && claimed[0] && !hole.changeReach(world, holePos, operator)
                    && Blocks.type(world, other.x, other.y, other.z) != BlockType.EMPTY
                    && Blocks.type(world, BlockPos.x(far), BlockPos.y(far), BlockPos.z(far)) != BlockType.EMPTY,
                "standard pulls preserve a claimed rock and an unclaimed rock 18 steps away");
            put(MIDDLE + 1, 9, 3, "Signals_Constant");
            test.later(10, () -> {
                var ref = player.ref().getReference();
                var store = ref.getStore();
                var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
                byte before = hotbar.getActiveSlot();
                hotbar.setActiveSlot((byte) 0, ref, store);
                var bar = hotbar.getInventory();
                var held = bar.getItemStack((short) 0);
                try {
                    bar.setItemStackForSlot((short) 0, new ItemStack(WrenchInteraction.ID), false);
                    test.expect(SignalInputs.level(world, x + MIDDLE, y + 9, z + 3) > 0
                            && !hole.changeReach(world, holePos, UUID.randomUUID()),
                        "only the original operator can change a paused black hole");
                    CanisterTests.FORBID.set(new Vector3i(x + MIDDLE, y + 9, z + 3));
                    test.expect(!hole.changeReach(world, holePos, operator), "a native Use veto blocks wider pulls");
                    CanisterTests.FORBID.remove();
                    test.expect(hole.changeReach(world, holePos, operator) && hole.extended()
                            && FieldRift.CODEC.decode(FieldRift.CODEC.encode(hole, new ExtraInfo()), new ExtraInfo()).extended()
                            && hole.changeReach(world, holePos, operator) && !hole.extended() && hole.changeReach(world, holePos, operator),
                        "the owner can switch the paused pull in either direction and the wider choice persists");
                } finally {
                    CanisterTests.FORBID.remove();
                    bar.setItemStackForSlot((short) 0, held, false);
                    hotbar.setActiveSlot(before, ref, store);
                }
                put(MIDDLE + 1, 9, 3, "air");
                test.when(() -> Blocks.type(world, BlockPos.x(far), BlockPos.y(far), BlockPos.z(far)) == BlockType.EMPTY,
                    25 * world.getTps(), () -> {
                        shield.close();
                        test.expect(Blocks.type(world, other.x, other.y, other.z) != BlockType.EMPTY
                                && Blocks.type(world, BlockPos.x(far), BlockPos.y(far), BlockPos.z(far)) == BlockType.EMPTY,
                            "expanded pull reaches the diagonal while obeying the nearer claim");
                        put(MIDDLE + 1, 9, 3, "Signals_Constant");
                        test.later(5, () -> new RiftContactTests(test, world, holePos, player).run(
                            () -> new RiftGrowthTests(test, world, holePos, operator).run(
                                () -> new RiftPullPermitTests(test, world, holePos, player).authorize(done))));
                    });
            });
        });
    }
}
