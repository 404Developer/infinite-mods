package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockTextures;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.protocol.ShaderType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventItemMerging;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EnvironmentSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.GlassSleeve;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import com.hytaleinfinite.kinetic.fluid.PipeFluids;
import com.hytaleinfinite.kinetic.fluid.PumpPlacement;
import java.util.HashMap;
import java.util.Map;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Exercise all six casing faces and both flow directions through opposite sight glasses. */
final class CasedPipeTests {
    // The extra fluid exercises the generic texture while keeping its own identity in the Probe.
    private static final String EXTRA = "Brine";
    private static final String[] FLUIDS = {
        "Water", "Lava", "Poison", "Slime", "Slime_Red", "Tar", "Tar_Void",
        "CrudeOil", "HeavyOil", "Naphtha", "Diesel", "Biofuel", "Steam", "SelfTest_Sap", EXTRA
    };
    private static final String[] ALIASES = {
        "Water_Source", "Water_Finite", "Water_NoRegen", "Water_Source_NoRegen", "Lava_Source",
        "Poison_Source", "Slime_Source", "Slime_Red_Source", "Tar_Source", "Tar_Void_Source"
    };
    private static final int CHARGE = 2_000;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final Map<Long, Ref<EntityStore>> sleeves = new HashMap<>();

    CasedPipeTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(1, this::registeredSurfaces);
        test.step(6, this::junction);
        for (int mask = 0; mask < 64; mask++) {
            int wanted = mask;
            test.step(12 + mask * 3, () -> adjustCase(wanted));
            test.step(14 + mask * 3, () -> test.expect(("Pipe" + wanted).equals(Blocks.state(world, x + 11, y + 2, z + 7)),
                "encased pipe displays connection mask " + wanted));
        }
        test.step(230, this::build);
        test.step(233, this::finishBend);
        test.step(237, this::prime);
        test.step(248, this::loseSleeves);
        test.step(256, () -> pair("Diesel", EAST, 640));
        test.step(264, this::forward);
        test.step(273, this::paused);
        test.step(289, this::backward);
        test.step(296, this::capped);
        test.step(309, this::reopened);
        test.step(317, this::stopped);
        int at = 322;
        for (int n = 0; n < FLUIDS.length; n++) {
            String fluid = FLUIDS[n];
            // Alternate the initial direction so each fluid replaces a moving one. Finish pumping west.
            Direction direction = (FLUIDS.length - n) % 2 == 1 ? EAST : WEST;
            test.step(at, () -> charge(fluid, direction));
            test.step(at + 8, () -> turnAround(fluid, direction));
            if (n < ALIASES.length) {
                String alias = ALIASES[n];
                test.step(at, () -> chargeBend(alias));
                test.step(at + 8, () -> checkBend(alias));
            }
            at += 14;
        }
        test.step(at, this::fillOutlet);
        test.step(at + 8, this::lastDrop);
        test.step(at + 16, this::exhausted);
        test.step(at + 22, this::closeBoth);
        test.step(at + 28, this::bothClosed);
        test.step(at + 33, this::removeWindows);
        test.step(at + 39, this::restoreWindows);
        test.step(at + 44, () -> {
            pair("Water", EAST, 640);
            KineticSource.set(world, x + 2, y + 1, z + 3, 0);
        });
        test.step(at + 48, this::noPair);
        return at + 49;
    }

    /** Include every textured fluid installed on this server, even ones added after these tests. */
    private void registeredSurfaces() {
        for (char axis : "XYZ".toCharArray()) {
            String id = "Kinetic_Glass_Sleeve_" + axis;
            var item = Item.getAssetMap().getAsset(id);
            var view = item == null ? null : item.toPacket();
            test.expect(view != null && id.equals(view.id) && view.variant && !item.hasBlockType()
                && (view.categories == null || view.categories.length == 0)
                && view.scale == 1 && ("Items/Infinite/Kinetic/GlassSleeves/Sleeve_" + axis + ".blockymodel").equals(view.model)
                && "Items/Infinite/Kinetic/Glass_Fluid_Pipe_Held.png".equals(view.texture)
                && view.itemEntity != null && !view.itemEntity.showItemParticles,
                id + " is a hidden display with the glass texture and no dropped-item particles");
        }
        var glass = BlockType.getAssetMap().getAsset(FluidPipe.GLASS);
        var colours = new java.util.HashSet<String>();
        for (Environment area : Environment.getAssetMap().getAssetMap().values()) {
            Color tint = area.getWaterTint();
            String name = waterName(tint);
            if (!colours.add(name)) {
                continue;
            }
            for (String direction : new String[]{"Forward", "Reverse"}) {
                var water = glass.getBlockForState(name + direction);
                test.expect(water != null && tinted(water, tint) && water.getCustomModelTexture()[0]
                    .getTexture().equals("BlockTextures/Fluid_Water.png") && effect(water.getEffect(), ShaderType.Water),
                    name + " keeps the game's water tile, local tint and effect " + direction);
            }
        }
        Fluid.getAssetMap().getAssetMap().forEach((id, asset) -> {
            var fluid = asset.toPacket();
            if (fluid.cubeTextures == null || fluid.cubeTextures.length == 0) {
                return;
            }
            String tile = fluid.cubeTextures[0].front;
            if (asset == Fluid.EMPTY || asset.isUnknown() || tile == null || tile.isBlank() || Fluid.UNKNOWN_TEXTURE.equals(tile)) {
                test.expect("Other".equals(PipeFluids.label(id)), "never show a missing surface for " + id);
                return;
            }
            String stem = PipeFluids.label(id);
            for (String direction : new String[]{"Forward", "Reverse"}) {
                BlockType state = glass.getBlockForState(stem + direction);
                var model = state == null ? null : state.toPacket();
                test.expect(!"Other".equals(stem) && model != null && model.modelTexture != null
                    && model.modelTexture.length == 1 && tile.equals(model.modelTexture[0].texture)
                    && (java.util.Arrays.equals(fluid.shaderEffect, model.shaderEffect)
                        || effect(fluid.shaderEffect, ShaderType.None) && effect(model.shaderEffect, ShaderType.None)),
                    "registered fluid " + id + " has its own " + direction + " surface");
            }
        });
    }

    private static String waterName(Color tint) {
        return tint == null || (tint.red == tint.green && tint.green == tint.blue) ? "Water"
            : "WaterTint_%02X%02X%02X".formatted(tint.red & 255, tint.green & 255, tint.blue & 255);
    }

    private static boolean tinted(BlockType type, Color tint) {
        boolean fallback = waterName(tint).equals("Water");
        for (Color[] side : new Color[][]{type.getTintUp(), type.getTintDown(), type.getTintEast(), type.getTintWest(),
                                         type.getTintNorth(), type.getTintSouth()}) {
            if (side == null || side.length != 1 || (fallback ? (side[0].blue & 255) <= (side[0].red & 255)
                : !side[0].equals(tint))) {
                return false;
            }
        }
        return true;
    }

    private String localWater(int x, int y, int z) {
        var section = Blocks.sectionRef(world, x, y, z);
        var areas = world.getChunkStore().getStore().getComponent(section, EnvironmentSection.getComponentType());
        if (areas == null) return "Water";
        int mask = ChunkUtil.SIZE_MASK;
        int index = areas.get(x & mask, y & mask, z & mask);
        var env = index < 0 ? null : Environment.getAssetMap().getAsset(index);
        return env == null ? "Water" : waterName(env.getWaterTint());
    }

    private void clear() {
        for (int i = 0; i <= 13; i++) {
            for (int h = 0; h <= 4; h++) {
                for (int j = 0; j <= 10; j++) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private void junction() {
        test.place(x + 11, y + 2, z + 7, FluidPipe.ENCASED, UP);
        for (Direction d : Direction.ALL) {
            test.place(x + 11 + d.dx, y + 2 + d.dy, z + 7 + d.dz, FluidPipe.BLOCK, UP);
        }
    }

    private static BlockHit hit(Direction d) {
        return new BlockHit(d, d.dx * .47, d.dy * .47, d.dz * .47);
    }

    private void adjustCase(int mask) {
        var joint = FluidPipe.at(world, x + 11, y + 2, z + 7);
        for (Direction d : Direction.ALL) {
            if (joint.open(d) != ((mask & 1 << d.ordinal()) != 0)) {
                MechanicalPumps.adjust(world, x + 11, y + 2, z + 7, joint, hit(d));
            }
        }
        if (mask == 21) {
            var saved = FluidPipe.CODEC.decode(FluidPipe.CODEC.encode(joint, new ExtraInfo()), new ExtraInfo());
            test.expect(saved != null && saved.encased() && saved.open(DOWN) && saved.open(WEST) && !saved.open(EAST),
                "the casing retains each independent wrench setting through a save");
        }
    }

    private void build() {
        test.place(x + 1, y + 1, z + 2, "Kinetic_Fluid_Tank", UP);
        test.place(x + 2, y + 1, z + 2, FluidPipe.GLASS, EAST);
        test.place(x + 2, y + 1, z + 1, FluidPipe.BLOCK, UP);
        test.place(x + 3, y + 1, z + 2, MechanicalPump.BLOCK, EAST);
        test.place(x + 3, y + 1, z + 3, "Kinetic_Cogwheel", EAST);
        test.place(x + 2, y + 1, z + 3, "Kinetic_Creative_Motor", EAST);
        test.place(x + 4, y + 1, z + 2, FluidPipe.GLASS, WEST);
        test.place(x + 5, y + 1, z + 2, FluidPipe.ENCASED, UP);
        test.place(x + 6, y + 1, z + 2, "Kinetic_Fluid_Tank", UP);

        test.place(x + 1, y + 1, z + 6, "Kinetic_Fluid_Tank", UP);
        test.place(x + 2, y + 1, z + 6, MechanicalPump.BLOCK, EAST);
        test.place(x + 2, y + 1, z + 7, "Kinetic_Cogwheel", EAST);
        test.place(x + 1, y + 1, z + 7, "Kinetic_Creative_Motor", EAST);
        test.place(x + 3, y + 1, z + 6, FluidPipe.GLASS, EAST);
        test.place(x + 5, y + 1, z + 8, "Kinetic_Fluid_Tank", UP);
    }

    private void finishBend() {
        Direction straight = PumpPlacement.align(world, x + 4, y + 1, z + 6, UP);
        Direction across = PumpPlacement.align(world, x + 5, y + 1, z + 7, UP);
        test.expect(straight.axis() == EAST.axis() && across.axis() == SOUTH.axis(),
            "glass lines up with another window or a tank on its axis");
        test.place(x + 4, y + 1, z + 6, FluidPipe.GLASS, straight);
        test.place(x + 5, y + 1, z + 7, FluidPipe.GLASS, across);
        test.place(x + 5, y + 1, z + 6, FluidPipe.BLOCK, UP);
    }

    private FluidPort tank(int i) {
        return FluidLookup.find(world, x + i, y + 1, z + 2, UP);
    }

    private void chargeBend(String alias) {
        var source = FluidLookup.find(world, x + 1, y + 1, z + 6, UP);
        var sink = FluidLookup.find(world, x + 5, y + 1, z + 8, UP);
        source.extract(source.fluid(), source.amount(), false);
        sink.extract(sink.fluid(), sink.amount(), false);
        test.expect(source.insert(alias, CHARGE, false) == CHARGE
            && KineticSource.set(world, x + 1, y + 1, z + 7, -64), "supply the elbow with " + alias);
    }

    private void checkBend(String id) {
        var sink = FluidLookup.find(world, x + 5, y + 1, z + 8, UP);
        test.expect(sink.amount() > 0 && id.equals(sink.fluid()), "the elbow preserves the exact fluid ID " + id);
        moving(3, 6, id, EAST, 640);
        moving(4, 6, id, EAST, 640);
        moving(5, 7, id, SOUTH, 640);
        if (id.equals(ALIASES[ALIASES.length - 1])) {
            KineticSource.set(world, x + 1, y + 1, z + 7, 0);
            test.later(6, this::noBend);
        }
    }

    private String state(int i) {
        return Blocks.state(world, x + i, y + 1, z + 2);
    }

    private boolean wrench(int i) {
        return MechanicalPumps.adjust(world, x + i, y + 1, z + 2, FluidPipe.at(world, x + i, y + 1, z + 2), hit(EAST));
    }

    private void prime() {
        test.expect(FluidLookup.find(world, x + 1, y + 1, z + 6, UP).insert("Water", 2_000, false) == 2_000
            && KineticSource.set(world, x + 1, y + 1, z + 7, -64), "prime the glass line with a copper bend");
        var glass = FluidPipe.at(world, x + 2, y + 1, z + 2);
        test.expect(glass.glass() && glass.open(EAST) && glass.open(WEST) && !glass.open(NORTH)
            && !MechanicalPumps.toggle(world, x + 2, y + 1, z + 2, NORTH)
            && "Pipe0".equals(Blocks.state(world, x + 2, y + 1, z + 1)), "glass keeps perpendicular pipes isolated");
        test.expect(PumpPlacement.align(world, x + 2, y + 1, z + 2, UP).axis() == EAST.axis(),
            "the glass placement axis follows an existing line");
        test.expect(tank(1).insert("Diesel", 5_000, false) == 5_000
            && KineticSource.set(world, x + 2, y + 1, z + 3, -64), "prime the diesel line");
    }

    private void forward() {
        int bend = (1 << WEST.ordinal()) | (1 << SOUTH.ordinal());
        var source = FluidLookup.find(world, x + 1, y + 1, z + 6, UP);
        var sink = FluidLookup.find(world, x + 5, y + 1, z + 8, UP);
        test.expect(("Pipe" + bend).equals(Blocks.state(world, x + 5, y + 1, z + 6))
            && sink.amount() > 0 && source.amount() + sink.amount() == 2_000,
            "two glass sections in line feed a third around an ordinary pipe elbow");
        checkBend("Water");
        pair("Diesel", EAST, 640);
        KineticSource.set(world, x + 1, y + 1, z + 7, 0);
        test.expect(tank(6).amount() > 0 && "DieselForward".equals(state(2)) && "DieselReverse".equals(state(4))
            && "Pipe48".equals(state(5)), "inlet and outlet windows both point east across the pump");
        test.expect(Inspector.inspect(world, x + 2, y + 1, z + 2).stream().anyMatch(s -> s.contains("Diesel toward EAST")),
            "the Probe identifies the moving fluid and direction");
        test.expect(wrench(5), "close the encased pipe's east face");
    }

    private void paused() {
        noPair();
        noBend();
        test.expect("Pipe16".equals(state(5)) && Blocks.DEFAULT_STATE.equals(state(2)) && Blocks.DEFAULT_STATE.equals(state(4)),
            "a blocked outlet clears both windows even though the pump is spinning");
        int before = tank(6).amount();
        test.later(5, () -> test.expect(tank(6).amount() == before && wrench(5)
            && KineticSource.set(world, x + 2, y + 1, z + 3, -32)
            && MechanicalPumps.reverse(world, x + 3, y + 1, z + 2), "reopen the casing and reverse the pump"));
    }

    private void backward() {
        pair("Diesel", WEST, 320);
        test.expect("DieselReverse".equals(state(2)) && "DieselForward".equals(state(4)),
            "reversing the pump switches both glass animations");
        test.expect(wrench(2), "close the east end of the glass");
    }

    private void capped() {
        noPair();
        test.expect("FrontClosed".equals(state(2)) && Blocks.DEFAULT_STATE.equals(state(4))
            && wrench(2), "the glass marks the correct closed end and accepts a second wrench hit");
    }

    private void reopened() {
        pair("Diesel", WEST, 320);
        test.expect("DieselReverse".equals(state(2)) && "DieselForward".equals(state(4)),
            "reopening the sight glass resumes the flow");
        KineticSource.set(world, x + 2, y + 1, z + 3, 0);
    }

    private void stopped() {
        noPair();
        test.expect(emptyWindows() && tank(1).amount() + tank(6).amount() == 5_000,
            "idle glass is transparent and every drop remains in a tank");
        test.expect(MechanicalPumps.reverse(world, x + 3, y + 1, z + 2), "restore the pump before reversing its drive");
    }

    private static String stem(String id) {
        if (id.equals("SelfTest_Sap")) {
            return "Surface_SelfTest_Sap";
        }
        if (id.equals(EXTRA)) {
            return "Other";
        }
        return id.startsWith("Water_") ? "Water" : id.endsWith("_Source") ? id.substring(0, id.length() - 7) : id;
    }

    private static boolean faces(BlockTextures[] cubes, String path) {
        if (cubes == null || cubes.length != 1) {
            return false;
        }
        var t = cubes[0];
        return path.equals(t.top) && path.equals(t.bottom) && path.equals(t.front)
            && path.equals(t.back) && path.equals(t.left) && path.equals(t.right);
    }

    private static boolean effect(ShaderType[] actual, ShaderType expected) {
        if (actual == null || actual.length == 0) {
            return expected == ShaderType.None;
        }
        return actual.length == 1 && actual[0] == expected;
    }

    /** Check both the resolved block and what the client receives against the loaded fluid. */
    private void texture(BlockType type, String id, String base, String state) {
        if (base.equals("Other")) {
            test.expect(type.getCustomModel().endsWith("/OtherFlow.blockymodel")
                && type.getCustomModelTexture()[0].getTexture().endsWith("/" + state + ".png")
                && effect(type.getEffect(), ShaderType.None), "an unknown fluid keeps the neutral combined shell");
            return;
        }
        boolean industrial = switch (base) {
            case "CrudeOil", "HeavyOil", "Naphtha", "Diesel", "Biofuel", "Steam" -> true;
            default -> false;
        };
        ShaderType shader = switch (base) {
            case "Water", "Naphtha", "Diesel", "Biofuel", "Surface_SelfTest_Sap" -> ShaderType.Water;
            case "Poison", "Lava" -> ShaderType.Lava;
            case "Steam" -> ShaderType.None;
            default -> ShaderType.Slime;
        };
        String source = industrial ? "Infinite_" + id : id;
        String path = "BlockTextures/" + (industrial ? "Infinite/" : "") + "Fluid_" + base + ".png";
        if (id.equals("SelfTest_Sap")) {
            path = "BlockTextures/Infinite/Fluid_HeavyOil.png";
        }
        Fluid fluid = Fluid.getAssetMap().getAsset(source);
        if (fluid == null) {
            test.expect(false, "load the fluid definition " + source);
            return;
        }
        var packet = fluid.toPacket();
        var block = type.toPacket();
        test.expect(faces(packet.cubeTextures, path)
            && (block.cubeTextures == null || block.cubeTextures.length == 0 || faces(block.cubeTextures, path))
            && block.modelTexture != null && block.modelTexture.length == 1
            && packet.cubeTextures[0].front.equals(block.modelTexture[0].texture)
            && path.equals(type.getCustomModelTexture()[0].getTexture()), state + " uses the loaded tile of " + source);
        if (base.equals("Water")) {
            var colours = type.getTintUp();
            test.expect(type.getCustomModel().endsWith("/WaterFlow.blockymodel")
                && colours != null && colours.length == 1 && !colours[0].equals(new Color((byte) -1, (byte) -1, (byte) -1))
                && block.tint != null && block.tint.top == block.tint.front && block.tint.top == block.tint.bottom,
                state + " receives the area water tint on the moving model");
        } else {
            test.expect(!type.getCustomModel().endsWith("/WaterFlow.blockymodel")
                && (type.getTintUp() == null || type.getTintUp().length == 0),
                state + " keeps the source surface without a water colour override");
        }
        test.expect(effect(packet.shaderEffect, shader) && effect(block.shaderEffect, shader) && effect(type.getEffect(), shader),
            state + " matches the " + shader + " effect of " + source);
    }

    private void pair(String fluid, Direction travel, int rate) {
        moving(2, 2, fluid, travel, rate);
        moving(4, 2, fluid, travel, rate);
    }

    /** Check the client-facing updates separately. A correctly configured entity can still be invisible. */
    void show(PretendPlayer player, Runnable then) {
        player.stand(x + 3.5, y + 2.0, z + 4.5);
        charge("Water", EAST);
        test.later(15, () -> {
            int first = checkView(player, 2);
            int last = checkView(player, 4);
            charge("Lava", WEST);
            test.later(12, () -> {
                test.expect(first == checkView(player, 2) && last == checkView(player, 4)
                    && GlassSleeve.direction(world, x + 2, y + 1, z + 2) == WEST,
                    "the same two casings stay visible across a fluid change and reversal");
                KineticSource.set(world, x + 2, y + 1, z + 3, 0);
                test.later(12, () -> {
                    test.expect(player.item(first) == null && player.item(last) == null && emptyWindows(),
                        "the viewer removes both temporary displays as the empty pipes return");
                    then.run();
                });
            });
        });
    }

    private int checkView(PretendPlayer player, int i) {
        var ref = GlassSleeve.at(world, x + i, y + 1, z + 2);
        if (!test.expect(ref != null, "glass is active when viewed at " + i)) {
            return -1;
        }
        var id = ref.getStore().getComponent(ref, NetworkId.getComponentType()).getId();
        var viewer = ref.getStore().getComponent(player.ref().getReference(), EntityTrackerSystems.EntityViewer.getComponentType());
        test.expect(viewer != null && viewer.sent.containsKey(ref), "tracker sent glass at " + i
            + (viewer == null ? " (no viewer)" : " (visible " + viewer.visible.contains(ref)
                + ", sent " + viewer.sent.size() + ", view " + viewer.viewRadiusBlocks + ")"));
        var update = player.item(id);
        var at = player.position(id);
        var visual = update == null ? null : update.item;
        test.expect(visual != null && "Kinetic_Glass_Sleeve_X".equals(visual.itemId)
                && visual.overrideDroppedItemAnimation && visual.quantity == 1 && update.entityScale == 2,
            "viewer receives stationary glass and fittings at " + i + " ("
                + (visual == null ? "no display" : visual.itemId + " x " + update.entityScale) + ")");
        test.expect(!DroppedItems.within(world, new Vector3d(x + i, y + 1, z + 2),
            new Vector3d(x + i + 1, y + 2, z + 3)).contains(ref), "collectors ignore the glass at " + i);
        test.expect(at != null && Math.abs(at.x - x - i - .5) < .01 && Math.abs(at.y - y - 1.5) < .01
                && Math.abs(at.z - z - 2.5) < .01,
            "viewer receives the pipe centre at " + i + " (" + at + ")");
        return id;
    }

    private void noPair() {
        sleeve(2, 2, null);
        sleeve(4, 2, null);
    }

    private void noBend() {
        sleeve(3, 6, null);
        sleeve(4, 6, null);
        sleeve(5, 7, null);
    }

    /** Count the real props independently of the pipe's own reference, including any orphaned copies. */
    private int countSleeves(int bx, int bz) {
        int[] count = {0};
        Query<EntityStore> query = Query.and(ItemComponent.getComponentType(), TransformComponent.getComponentType());
        world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var at = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                if (at.distanceSquared(bx + .5, y + 1.5, bz + .5) < .25) {
                    var stack = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack();
                    if (stack != null && stack.getItemId().startsWith("Kinetic_Glass_Sleeve_")) {
                        count[0]++;
                    }
                }
            }
        });
        return count[0];
    }

    private void sleeve(int i, int j, Direction expected) {
        int bx = x + i, by = y + 1, bz = z + j;
        long pos = BlockPos.pack(bx, by, bz);
        int count = countSleeves(bx, bz);
        var current = GlassSleeve.at(world, bx, by, bz);
        var direction = GlassSleeve.direction(world, bx, by, bz);
        var previous = sleeves.remove(pos);
        if (expected == null) {
            test.expect(count == 0 && current == null && direction == null && (previous == null || !previous.isValid()),
                "no sleeve or stale entity at " + i + ", " + j);
            return;
        }
        if (!test.expect(current != null && current.isValid() && count == 1 && direction == expected
                && (previous == null || previous.isValid() && previous.equals(current)),
                "one stable sleeve at " + i + ", " + j + " follows " + expected + " (found " + count + ")")) {
            return;
        }
        sleeves.put(pos, current);
        var store = world.getEntityStore().getStore();
        var transform = store.getComponent(current, TransformComponent.getComponentType());
        var display = store.getComponent(current, ItemComponent.getComponentType()).getItemStack();
        String axis = "Kinetic_Glass_Sleeve_" + "XYZ".charAt(expected.axis());
        var rotation = transform.getRotation();
        var network = store.getComponent(current, NetworkId.getComponentType());
        var scale = store.getComponent(current, EntityScaleComponent.getComponentType());
        test.expect(network != null && current.equals(world.getEntityStore().getRefFromNetworkId(network.getId())),
            axis + " has a live network identity for clients");
        test.expect(display != null && axis.equals(display.getItemId()) && display.getOverrideDroppedItemAnimation()
            && scale != null && scale.getScale() == 2, axis + " uses a stationary block-sized item display");
        test.expect(
            transform.getPosition().distanceSquared(bx + .5, by + .5, bz + .5) < 1e-8
            && rotation.pitch() == 0 && rotation.yaw() == 0 && rotation.roll() == 0
            && store.getComponent(current, EntityStore.REGISTRY.getNonSerializedComponentType()) != null
            && store.getComponent(current, PropComponent.getComponentType()) != null
            && store.getComponent(current, Intangible.getComponentType()) != null
            && store.getComponent(current, PreventPickup.getComponentType()) != null
            && store.getComponent(current, PreventItemMerging.getComponentType()) != null,
            axis + " is centered, temporary, intangible and cannot be picked up");
    }

    private void loseSleeves() {
        pair("Diesel", EAST, 640);
        for (int i : new int[]{2, 4}) {
            var ref = sleeves.remove(BlockPos.pack(x + i, y + 1, z + 2));
            if (ref != null) {
                world.getEntityStore().getStore().removeEntity(ref, RemoveReason.REMOVE);
                test.expect(!ref.isValid() && countSleeves(x + i, z + 2) == 0,
                    "externally removed sleeve disappears while fluid still moves at " + i);
            }
        }
    }

    private void moving(int i, int j, String fluid, Direction travel, int rate) {
        var type = Blocks.type(world, x + i, y + 1, z + j);
        var rotation = Blocks.rotation(world, x + i, y + 1, z + j);
        Direction front = Direction.of(Blocks.rotate(rotation, 0, 1, 0));
        String clip = front == travel ? "Forward" : "Reverse";
        String base = stem(fluid);
        String expected = (base.equals("Water") ? localWater(x + i, y + 1, z + j) : base) + clip;
        String actual = Blocks.state(world, x + i, y + 1, z + j);
        var lines = Inspector.inspect(world, x + i, y + 1, z + j);
        test.expect(base.equals(PipeFluids.label(fluid)) && front.axis() == travel.axis() && expected.equals(actual) && type != null
            && type.isLooping() && type.getCustomModelAnimationSpeed() > 0
            && type.getCustomModelAnimation() != null && type.getCustomModelAnimation().endsWith("/" + clip + ".blockyanim")
            && lines.contains(FluidContainers.name(fluid) + " toward " + travel)
            && lines.contains("Pipe connections 2 · " + rate + " mB/s"),
            expected + " loops at " + i + ", " + j + " with " + fluid + " moving " + travel + " (got " + actual + ")");
        if (type != null && expected.equals(actual)) {
            texture(type, fluid, base, expected);
        }
        sleeve(i, j, fluid.equals(EXTRA) ? null : travel);
    }

    private boolean emptyWindows() {
        for (int i : new int[]{2, 4}) {
            var lines = Inspector.inspect(world, x + i, y + 1, z + 2);
            if (!Blocks.DEFAULT_STATE.equals(state(i))
                || Blocks.type(world, x + i, y + 1, z + 2).getCustomModelAnimation() != null
                || !lines.contains("Sight glass empty") || !lines.contains("Pipe connections 2 · 0 mB/s")) {
                return false;
            }
        }
        return true;
    }

    private boolean aim(Direction travel) {
        MechanicalPump pump = MechanicalPump.at(world, x + 3, y + 1, z + 2);
        return pump != null && (pump.flipped() == (travel == WEST)
            || MechanicalPumps.reverse(world, x + 3, y + 1, z + 2));
    }

    /** Alternate the shaft and point the pump independently for each liquid. */
    private void charge(String fluid, Direction travel) {
        for (int i : new int[]{1, 6}) {
            FluidPort tank = tank(i);
            tank.extract(tank.fluid(), tank.amount(), false);
        }
        test.expect(aim(travel) && tank(travel == EAST ? 1 : 6).insert(fluid, CHARGE, false) == CHARGE
            && KineticSource.set(world, x + 2, y + 1, z + 3, travel == EAST ? -64 : 64),
            "start " + fluid + " toward " + travel);
    }

    private void turnAround(String fluid, Direction travel) {
        pair(fluid, travel, 640);
        int outlet = travel == EAST ? 6 : 1;
        int delivered = tank(outlet).amount();
        test.expect(delivered > 0 && fluid.equals(tank(outlet).fluid()) && aim(travel.opposite())
            && KineticSource.set(world, x + 2, y + 1, z + 3, travel == EAST ? 32 : -32),
            "wrench the pump and reverse the shaft after delivering " + fluid);
        test.later(5, () -> {
            pair(fluid, travel.opposite(), 320);
            test.expect(tank(outlet).amount() < delivered && tank(1).amount() + tank(6).amount() == CHARGE
                && fluid.equals(tank(1).fluid()) && fluid.equals(tank(6).fluid()),
                "both sight glasses follow the return flow without retaining " + fluid);
        });
    }

    private void fillOutlet() {
        FluidPort outlet = tank(1);
        outlet.insert(EXTRA, outlet.capacity(), false);
        test.expect(outlet.amount() == outlet.capacity() && tank(6).amount() > 1, "block the return by filling its tank");
    }

    private void lastDrop() {
        noPair();
        test.expect(emptyWindows(), "a full outlet clears the fluid, animation and Probe on both sides");
        FluidPort source = tank(6);
        source.extract(EXTRA, source.amount() - 1, false);
        tank(1).extract(EXTRA, 10, false);
    }

    private void exhausted() {
        noPair();
        test.expect(tank(6).amount() == 0 && tank(1).amount() == tank(1).capacity() - 9 && emptyWindows(),
            "the final millibucket arrives and the empty supply leaves no moving texture");
        KineticSource.set(world, x + 2, y + 1, z + 3, 0);
        tank(1).extract(EXTRA, tank(1).amount(), false);
        test.expect(wrench(4), "cap the back of the west-facing glass");
    }

    private void closeBoth() {
        test.expect("BackClosed".equals(state(4)) && MechanicalPumps.toggle(world, x + 4, y + 1, z + 2, WEST),
            "the rear cap follows block rotation");
    }

    private void bothClosed() {
        var glass = FluidPipe.at(world, x + 4, y + 1, z + 2);
        test.expect("BothClosed".equals(state(4)) && !glass.open(EAST) && !glass.open(WEST)
            && Blocks.type(world, x + 4, y + 1, z + 2).getCustomModelAnimation() == null,
            "two closed caps leave a stationary, isolated sight glass");
        noPair();
        MechanicalPumps.toggle(world, x + 4, y + 1, z + 2, WEST);
        MechanicalPumps.toggle(world, x + 4, y + 1, z + 2, EAST);
        charge("Water", EAST);
    }

    private void removeWindows() {
        pair("Water", EAST, 640);
        test.place(x + 2, y + 1, z + 2, "air", UP);
        test.place(x + 4, y + 1, z + 2, "air", UP);
    }

    private void restoreWindows() {
        noPair();
        test.place(x + 2, y + 1, z + 2, FluidPipe.GLASS, EAST);
        test.place(x + 4, y + 1, z + 2, FluidPipe.GLASS, WEST);
    }
}
