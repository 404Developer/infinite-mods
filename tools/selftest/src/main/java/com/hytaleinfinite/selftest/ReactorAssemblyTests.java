package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.Opacity;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.reactor.FissionGrid.Part;
import com.hytaleinfinite.circuitry.reactor.FissionPlants;
import com.hytaleinfinite.circuitry.reactor.FissionReactor;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** A rectangular shell with a roof skylight, a corner window and outward panes on every face. */
record ReactorAssemblyTests(SelfTest test, World world, int x, int y, int z) {
    void schedule() {
        int rate = world.getTps();
        test.step(7, this::build);
        test.step(7 + rate, () -> test.expect("Unfold".equals(Blocks.state(world, x, y, z))
                && !Blocks.state(world, x+2, y+3, z+2).startsWith("Unfold"),
            "closing the shell moves the bottom row before the skylight"));
        test.step(7 + 2 * rate, () -> inspect("Unfold"));
        test.step(7 + 4 * rate, () -> {
            inspect("Mounted");
            var panel = controller();
            test.expect(panel != null && panel.grid() != null && !panel.assembling(),
                "an unfuelled glass shell finishes assembly on its own");
        });
        test.step(7 + 9 * rate, () -> {
            inspect("Mounted");
            var panel = controller();
            test.expect(panel != null && !panel.assembling() && panel.production() == 0 && panel.stored() == 0
                    && panel.feed(0).remaining() == 0 && panel.feed(0).input().isEmpty(),
                "the entire build animation runs without power or fuel");
            var grid = panel.grid();
            test.expect(Blocks.reorient(world, x+5, y+2, z+2, RotationTuple.NONE), "turn a fitted pane in place");
            panel.setEnabled(true);
            test.later(5, () -> test.expect(panel.grid() == grid && !panel.assembling()
                    && "MountedEast".equals(Blocks.state(world, x+5, y+2, z+2))
                    && Blocks.rotation(world, x+5, y+2, z+2).equals(RotationTuple.NONE),
                "refit a turned window without rebuilding the core or starting a dry assembly"));
        });
        test.step(7 + 10 * rate, () -> {
            var panel = controller();
            panel.setSafety(true);
            panel.feed(0).input().addItemStack(new ItemStack("Circuitry_Uranium_Pellet"));
        });
        test.step(7 + 11 * rate, () -> test.expect(controller().production() > 0 && controller().assembling()
                && "Unfold".equals(Blocks.state(world, x, y, z))
                && "MountedUp".equals(Blocks.state(world, x+2, y+3, z+2)),
            "first paid ignition wakes a cold shell while generating normally"));
        test.step(7 + 12 * rate, () -> inspect("Unfold"));
        test.step(7 + 15 * rate, () -> {
            inspect("Mounted");
            test.expect(!controller().assembling() && controller().production() > 0,
                "the casing rests while the collector continues turning");
            test.place(x+1, y+1, z, "air", UP);
        });
        test.step(7 + 16 * rate, () -> inspect(Blocks.DEFAULT_STATE));
    }

    private FissionReactor controller() { return FissionPlants.reactor(world, x+1, y+1, z); }

    private void build() {
        for (int a = 0; a < 6; a++) for (int b = 0; b < 4; b++) for (int c = 0; c < 5; c++) {
            Part part = a == 0 || a == 5 || b == 0 || b == 3 || c == 0 || c == 4 ? Part.WALL : Part.EMPTY;
            if (a == 1 && b == 1 && c == 0) part = Part.PANEL;
            if (a == 1 && b > 0 && c == 1) part = b == 3 ? Part.FUEL : Part.SINGLE;
            if (a == 0 && b == 3 && c == 0) part = Part.WINDOW;
            if ((b == 0 || b == 3) && a == 2 && c == 2 || b == 2
                    && ((a == 0 || a == 5) && c == 2 || (c == 0 || c == 4) && a == 2)) part = Part.WINDOW;
            test.place(x+a, y+b, z+c, part == Part.EMPTY ? "air" : part.id,
                part == Part.WINDOW && a == 5 ? WEST : UP);
        }
    }

    private void inspect(String mode) {
        boolean moving = mode.equals("Unfold");
        for (Direction face : Direction.ALL) {
            int a = x + (face == EAST ? 5 : face == WEST ? 0 : 2);
            int b = y + (face == UP ? 3 : face == DOWN ? 0 : 2);
            int c = z + 2 + 2 * face.dz;
            var pane = Blocks.type(world, a, b, c);
            String state = Blocks.state(world, a, b, c);
            var local = face.toLocal(Blocks.rotation(world, a, b, c));
            boolean loose = mode.equals(Blocks.DEFAULT_STATE);
            if (!test.expect(pane != null && pane.getOpacity() == Opacity.Transparent
                    && !pane.toPacket().requiresAlphaBlending && (pane.getCustomModelAnimation() != null) == moving
                    && (!moving || !pane.isLooping()) && (loose ? state.equals(mode)
                        : state.startsWith(mode) && state.substring(mode.length()).equalsIgnoreCase(local.name()))
                    && Blocks.boxes(world, a, b, c)[0].containsPosition(.5, .5, .5),
                face + " pane faces outward through " + mode + " · " + state)) continue;
            var breaking = pane.getGathering().getBreaking();
            var drops = BlockHarvestUtils.getDrops(pane, breaking.getQuantity(), breaking.getItemId(), breaking.getDropListId());
            test.expect(drops.equals(List.of(new ItemStack(Part.WINDOW.id))), face + " " + mode + " gives one window");
        }
        test.expect(Blocks.state(world, x, y+3, z).equals(moving ? "Unfold" : Blocks.DEFAULT_STATE),
            mode + " keeps the corner frame visible from three sides");
    }
}
