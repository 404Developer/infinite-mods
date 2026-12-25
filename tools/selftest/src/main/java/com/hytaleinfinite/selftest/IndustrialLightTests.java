package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;

import static com.hytaleinfinite.circuitry.machine.IndustrialLights.*;

/** Each light sees the settled signal, including handoffs and changes between nonzero levels. */
final class IndustrialLightTests {
    private static final String LEVER = "Signals_Lever";
    private static final String WIRE = "Signals_Wire";
    private static final String OFF = Blocks.DEFAULT_STATE;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    IndustrialLightTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(420, this::clear);
        test.step(425, this::build);
        test.step(431, () -> {
            checkRow(false);
            fixtures(false);
            use(0, 2, 0);
            use(3, 1, 6);
        });
        test.step(437, () -> {
            checkRow(true);
            fixtures(true);
            // Both switches change in one sample. No dark intermediate state.
            use(3, 1, 6);
            use(9, 1, 6);
            // A second feed also lifts a red tail through amber to green.
            use(7, 2, 3);
        });
        test.step(443, () -> {
            fixtures(true);
            check(7, 0, 2, 15, "Green");
            check(10, 0, 0, 10, "Amber");
            use(7, 2, 3);
            use(9, 1, 6);
        });
        test.step(449, () -> {
            checkRow(true);
            fixtures(false);
            use(0, 2, 0);
        });
        test.step(455, () -> checkRow(false));
        test.step(460, this::clear);
        return 461;
    }

    private void clear() {
        for (int i = 0; i < 12; i++) {
            for (int h = 0; h < 3; h++) {
                for (int j = 0; j <= 7; j++) {
                    Blocks.place(world, x + i, y + h, z + j, "air", Direction.UP);
                }
            }
        }
    }

    private void use(int i, int h, int j) {
        test.expect(LeverInteraction.use(world, x + i, y + h, z + j), "industrial light switch " + i + "," + j);
    }

    private void build() {
        var recipes = CraftingPlugin.getBenchRecipes(BenchType.Crafting, "Workbench", "Workbench_Tinkering");
        for (String id : new String[]{PANEL, WARNING, STATUS}) {
            String held = "Items/Infinite/Circuitry/" + id.substring("Circuitry_".length()) + "_Held";
            var item = Item.getAssetMap().getAsset(id);
            test.expect(item != null && (held + ".blockymodel").equals(item.getModel())
                    && (held + ".png").equals(item.getTexture()) && id.equals(new ItemStack(id, 1).getBlockKey()),
                id + " has a static textured model in the hand");
            test.expect(recipes.stream().anyMatch(recipe -> recipe.getPrimaryOutput() != null
                && id.equals(recipe.getPrimaryOutput().getItemId())
                && recipe.getPrimaryOutput().getQuantity() == (PANEL.equals(id) ? 6 : 1)), "workbench makes " + id);
        }
        // Wire powers the stone it lies on, and each stone the light beneath or beside it.
        floor(0, 2, 0, LEVER);
        floor(7, 2, 3, LEVER);
        for (int n = 1; n <= 15; n++) {
            int i = n <= 10 ? n : 10 - Math.max(0, n - 12);
            int j = Math.clamp(n - 10, 0, 2);
            floor(i, 2, j, WIRE);
            test.place(x + i, y, z + j, STATUS, Direction.UP);
        }
        for (int i = 3; i <= 9; i++) {
            floor(i, 1, 6, i == 3 || i == 9 ? LEVER : WIRE);
        }
        for (Direction face : Direction.ALL) {
            for (Direction along : new Direction[]{Direction.EAST, Direction.SOUTH}) {
                var pose = rotation(face, along.dx, along.dz);
                var length = Direction.of(Blocks.rotate(pose, 0, 0, 1));
                test.expect(Direction.of(Blocks.rotate(pose, 0, 1, 0)) == face.opposite()
                    && length == (face.dy == 0 ? Direction.DOWN : along),
                    "industrial fixtures mount facing away from " + face + " looking " + along);
            }
        }
        test.expect(Blocks.place(world, x + 6, y, z + 5, PANEL, rotation(Direction.NORTH, 0, 1)), "wall light");
        test.expect(Blocks.place(world, x + 6, y, z + 7, WARNING, rotation(Direction.UP, 0, 1)), "ceiling beacon");
    }

    private void floor(int i, int h, int j, String id) {
        test.place(x + i, y + h - 1, z + j, "Rock_Stone", Direction.UP);
        test.place(x + i, y + h, z + j, id, Direction.UP);
    }

    private void checkRow(boolean live) {
        for (int n = 1; n <= 15; n++) {
            int level = live ? 16 - n : 0;
            String state = !live ? OFF : n <= 5 ? "Green" : n <= 10 ? "Amber" : "Red";
            check(n <= 10 ? n : 10 - Math.max(0, n - 12), 0, Math.clamp(n - 10, 0, 2), level, state);
        }
    }

    private void fixtures(boolean live) {
        check(6, 0, 5, live ? 13 : 0, live ? "White" : OFF);
        check(6, 0, 7, live ? 13 : 0, live ? "Flashing" : OFF);
    }

    private void check(int i, int h, int j, int level, String state) {
        int a = x + i, b = y + h, c = z + j;
        var block = Blocks.type(world, a, b, c);
        var probe = Inspector.inspect(world, a, b, c);
        int input = SignalInputs.level(world, a, b, c);
        boolean active = "Flashing".equals(state);
        String mode = level == 0 ? "Off" : active ? "Flashing amber" : state;
        test.expect(block != null && SignalInputs.receiver(block) != null && input == level && state.equals(Blocks.state(world, a, b, c))
                && (block.getLight() != null) == (level > 0) && probe.contains("Light · " + mode)
                && (active ? block.isLooping() && "Blocks/Infinite/Circuitry/Lights/Warning_Beacon.blockyanim".equals(block.getCustomModelAnimation())
                : block.getCustomModelAnimation() == null),
            "industrial light " + i + "," + h + "," + j + " expected " + state + " level " + level
                + " got " + Blocks.state(world, a, b, c) + " level " + input + " " + probe);
    }
}
