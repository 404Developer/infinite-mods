package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.blueprint.MobileDrawing;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

record WaterDrawingTests(SelfTest test, World world, PretendPlayer visitor, BlueprintStation printer, Vector3i at) {
    private static final String STONE = "Rock_Stone", SOURCE = "Water_Source";
    private Vector3i source() { return new Vector3i(at).add(-5, 6, 2); }
    private Vector3i base() { return new Vector3i(at).add(1, 6, 2); }
    private Vector3i target() { return new Vector3i(base()).add(0, 0, 1); }

    private void click(String button) {
        printer.click(world, at.x, at.y, at.z, visitor.ref(), button);
    }

    private void mode(BlueprintStation.Mode value) {
        for (int i = 0; printer.mode() != value && i < 5; i++) click("Obstructions");
        test.expect(printer.mode() == value, "select the water placement rule " + value);
    }

    private int count(String id) {
        var stack = ContainerPort.of(printer.inventory()).extract(10, s -> id.equals(s.getItemId()), true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }

    private boolean water(Vector3i p) {
        var fluid = Fluids.fluid(world, p.x, p.y, p.z);
        return fluid != null && SOURCE.equals(fluid.getId()) && Fluids.level(world, p.x, p.y, p.z) == 1;
    }

    private void clear(Vector3i pos) {
        Fluids.set(world, pos.x, pos.y, pos.z, null, 0);
        Blocks.place(world, pos.x, pos.y, pos.z, "air", UP);
    }

    void run(Runnable finish) {
        var from = source();
        var stone = base();
        var to = target();
        for (var p : List.of(from, stone, to)) clear(p);
        Blocks.place(world, from.x + 1, from.y, from.z, STONE, UP);
        Fluids.set(world, from.x, from.y, from.z, SOURCE, 1);
        var plan = BlueprintStation.survey(world, from, new Vector3i(from).add(1, 0, 0));
        if (!test.expect(plan != null && water(from), "capture one source beside one stone without draining it")) {
            finish.run();
            return;
        }
        var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(plan, new ExtraInfo()), new ExtraInfo());
        printer.inventory().clear();
        if (printer.skip()) click("Missing");
        if (printer.pull()) click("Feed");
        mode(BlueprintStation.Mode.REPLACE);
        printer.inventory().setItemStackForSlot((short) 0, saved);
        var port = ItemLookup.find(world, at.x, at.y, at.z, UP);
        if (!test.expect(port != null && printer.configure(world, at, new int[]{1, 0, 1, 6, 2}) && printer.total() == 2
                && printer.shots() >= 6 && port.insert(new ItemStack(STONE), false) == 1,
                "prepare the rotated two-cell print with no water supplied · " + printer.status())) {
            finish.run();
            return;
        }
        var decoration = new Vector3i(from).add(-1, 0, 0);
        Blocks.place(world, decoration.x, decoration.y, decoration.z, LiquidMeasure.BUCKET, UP);
        var decorative = new BlueprintStation();
        decorative.inventory().setItemStackForSlot((short) 0, BlueprintStation.survey(world, decoration, from));
        var tray = decorative.port(UP);
        test.expect(decorative.total() == 2 && tray.insert(new ItemStack(LiquidMeasure.BUCKET), false) == 1
            && !tray.canExtract() && tray.extract(1, s -> true, false) == null,
            "an empty bucket needed as decoration stays reserved even in a water drawing");
        clear(decoration);
        var can = new ItemStack(FluidContainers.WATER);
        var bucket = new ItemStack(LiquidMeasure.WATER);
        int shots = printer.shots();
        for (var sample : List.of(new ItemStack(LiquidMeasure.MUG), new ItemStack(LiquidMeasure.MILK),
                new ItemStack(LiquidMeasure.BUCKET), bucket.withMetadata("Reserved", Codec.INTEGER, 1))) {
            test.expect(port.insert(sample, true) == 0, "the supply port refuses " + sample.getItemId());
        }
        test.expect(port.insert(can, true) == 1 && port.insert(bucket, true) == 1 && !port.canExtract(),
            "both full water measures fit without creating an empty container in simulation");
        click("Preview");
        click("Print");
        test.later(14, () -> {
            test.expect(printer.running() && printer.progress() == 0 && printer.shots() == shots && !water(to)
                && count(STONE) == 1, "a missing bucket waits without spending powder or placing a free source · " + printer.status());
            test.expect(port.insert(can, false) == 1 && printer.materials().contains(
                new BlueprintStation.Material(LiquidMeasure.WATER, 1, 1)), "credit the full canister against the water bill");
        });
        test.later(100, () -> {
            test.expect(!printer.running() && printer.progress() == 2 && printer.shots() == shots - 2
                    && water(to) && water(from) && STONE.equals(Blocks.type(world, stone.x, stone.y, stone.z).getId())
                    && count(STONE) == 0 && count(FluidContainers.WATER) == 0 && count(FluidContainers.EMPTY) == 1,
                "two paid strokes place the rotated source and stone and return the canister · " + printer.status());
            var empty = new ItemStack(FluidContainers.EMPTY);
            test.expect(port.canExtract() && empty.equals(port.extract(1, s -> true, true))
                && empty.equals(port.extract(1, s -> true, false)) && !port.canExtract()
                && port.insert(bucket, false) == 1 && port.extract(1, s -> true, false) == null,
                "automation removes only the empty container and never duplicates it");
            click("Preview");
            test.expect(printer.materials().stream().allMatch(row -> row.needed() == 0),
                "existing sources and solids count towards the next preview");
            click("Print");
        });
        test.later(126, () -> {
            test.expect(!printer.running() && printer.shots() == shots - 2 && count(LiquidMeasure.WATER) == 1,
                "reprinting an identical site uses no material and no powder");
            protectedPour(saved, shots - 2, finish);
        });
    }

    private void protectedPour(ItemStack saved, int shots, Runnable finish) {
        var to = target();
        clear(to);
        Blocks.place(world, to.x, to.y, to.z, "Rock_Basalt", UP);
        mode(BlueprintStation.Mode.STRICT);
        click("Preview");
        test.expect(printer.status().contains("Blocked") && count(LiquidMeasure.WATER) == 1 && printer.shots() == shots,
            "Stop refuses a solid in the water cell");
        test.later(8, () -> {
            mode(BlueprintStation.Mode.FILL);
            click("Preview");
            click("Print");
        });
        test.later(24, () -> {
            test.expect(!printer.running() && printer.shots() == shots && count(LiquidMeasure.WATER) == 1 && !water(to)
                && "Rock_Basalt".equals(Blocks.type(world, to.x, to.y, to.z).getId()), "Fill leaves a solid in the water cell");
            mode(BlueprintStation.Mode.REPLACE);
            var guard = BreakGuard.protect(world, to);
            click("Preview");
            click("Print");
            test.later(18, () -> {
                guard.close();
                test.expect(guard.denied() > 0 && !printer.running() && count(LiquidMeasure.WATER) == 1
                    && printer.shots() == shots && "Rock_Basalt".equals(Blocks.type(world, to.x, to.y, to.z).getId()),
                    "a cancelled removal cannot turn a protected solid into water · " + printer.status());
                click("Preview");
                click("Print");
                Blocks.place(world, to.x, to.y, to.z, STONE, UP);
            });
        });
        test.later(66, () -> {
            test.expect(!printer.running() && printer.shots() == shots && count(LiquidMeasure.WATER) == 1
                && STONE.equals(Blocks.type(world, to.x, to.y, to.z).getId()) && printer.status().contains("changed"),
                "a replacement still needs the exact previewed state · " + printer.status());
            clear(to);
            click("Preview");
            click("Print");
            int[] refusals = {0};
            var veto = MachinePermissions.register(check -> {
                if (check.world() != world || !to.equals(check.x(), check.y(), check.z())
                        || !visitor.ref().getUuid().equals(check.builder()) || !check.action().equals("POUR")
                        || !check.product().equals("Water") || !LiquidMeasure.WATER.equals(check.hand().getItemId()))
                    return MachinePermissions.Decision.PASS;
                refusals[0]++;
                return MachinePermissions.Decision.DENY;
            });
            test.later(18, () -> {
                veto.close();
                test.expect(refusals[0] > 0 && !printer.running() && !water(to)
                    && count(LiquidMeasure.WATER) == 1 && printer.shots() == shots,
                    "a claim added after authorization cancels the pour and preserves payment · " + printer.status());
                Blocks.place(world, to.x, to.y, to.z, "Rock_Basalt", UP);
                click("Preview");
                click("Print");
            });
        });
        test.later(123, () -> {
            test.expect(!printer.running() && printer.shots() == shots - 1 && count(LiquidMeasure.WATER) == 0
                && count(LiquidMeasure.BUCKET) == 1 && water(to) && Blocks.type(world, to.x, to.y, to.z) == BlockType.EMPTY,
                "a confirmed replacement exchanges one filled bucket for its empty and a source · " + printer.status());
            clear(to);
            var ref = visitor.ref().getReference();
            var old = ref.getStore().getComponent(ref, Player.getComponentType()).getGameMode();
            Player.setGameMode(ref, GameMode.Creative, ref.getStore());
            click("Preview");
            click("Print");
            test.later(14, () -> {
                Player.setGameMode(ref, old, ref.getStore());
                test.expect(water(to) && count(LiquidMeasure.BUCKET) == 1 && printer.shots() == shots - 1,
                    "creative water neither spends powder nor manufactures empty buckets");
                mobile(saved, to);
                for (var p : List.of(source(), source().add(1, 0, 0), base(), to)) clear(p);
                finish.run();
            });
        });
    }

    private void mobile(ItemStack saved, Vector3i to) {
        clear(to);
        long pos = BlockPos.pack(to.x, to.y, to.z);
        var pinned = saved.withMetadata("KineticAnchor", Codec.LONG, pos)
            .withMetadata("KineticAnchorWorld", Codec.STRING, world.getWorldConfig().getUuid().toString());
        var hand = MobileDrawing.bind(world, visitor.ref(), pinned);
        if (!test.expect(hand != null && LiquidMeasure.WATER.equals(hand.material(world, pinned, pos))
                && hand.fits(world, pinned, pos, p -> p == pos), "index a pinned water cell as one moving stroke")) return;
        var returns = new ArrayList<ItemStack>();
        var bucket = new ItemStack(LiquidMeasure.WATER);
        test.expect(!hand.place(world, pinned, pos, new ItemStack(LiquidMeasure.MUG), () -> true, returns::add)
            && !hand.place(world, pinned, pos, bucket, () -> false, returns::add)
            && returns.isEmpty() && !water(to), "neither a partial drink nor a cancelled stroke creates water");
        test.expect(hand.place(world, pinned, pos, bucket, () -> true, returns::add) && water(to)
            && !hand.place(world, pinned, pos, bucket, () -> true, returns::add)
            && returns.equals(List.of(new ItemStack(LiquidMeasure.BUCKET))),
            "the moving hand returns a single empty bucket and skips the restored source on a later pass");
    }
}
