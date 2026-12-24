package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.fluid.CanisterUse;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.augmentation.ReachActions;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.equipment.FieldTools;
import com.hytaleinfinite.circuitry.equipment.ToolHold;
import com.hytaleinfinite.circuitry.mining.Resonance;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.equipment.Equipment.*;
import static com.hytaleinfinite.selftest.EquipmentTests.item;

/** Real Adventure holds and eye rays. Use the same operator and plot as the powered tests. */
record ManualToolTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar,
                       short slot, Vector3i face) {
    private static final String CHEST = "Furniture_Crude_Chest_Small";

    private ItemStack hand() { return bar.getInventory().getItemStack(slot); }
    private void hold(ItemStack item) { bar.getInventory().setItemStackForSlot(slot, item, false); }
    private void put(String block) { test.place(face.x, face.y, face.z, block, Direction.UP); }
    private BlockType target() { return Blocks.type(world, face.x, face.y, face.z); }

    void run(Runnable done) {
        var ref = player.ref().getReference();
        var look = TargetUtil.getLook(ref, ref.getStore());
        var away = new Vector3d(look.getPosition()).fma(6, look.getDirection()).floor();
        var far = new Vector3i((int) away.x, (int) away.y, (int) away.z);
        test.place(far.x, far.y, far.z, "Soil_Dirt", Direction.UP);
        hold(new ItemStack(FieldTools.PICK));
        test.expect(FieldTools.activate(world, player.ref(), InteractionType.Primary)
            && Blocks.type(world, far.x, far.y, far.z) == BlockType.EMPTY, "Starsteel pick reaches shovel soil at six blocks");
        test.later(world.getTps(), () -> {
            test.place(far.x, far.y, far.z, "Wood_Oak_Trunk", Direction.UP);
            hold(new ItemStack(FieldTools.AXE));
            test.expect(FieldTools.activate(world, player.ref(), InteractionType.Primary)
                && Blocks.type(world, far.x, far.y, far.z) == BlockType.EMPTY, "Starsteel axe cuts an upright log at six blocks");
            test.place(far.x, far.y - 1, far.z, "Rock_Stone", Direction.UP);
            test.place(far.x, far.y, far.z, CHEST, Direction.UP);
            test.later(5, () -> {
                var box = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, far.x, far.y, far.z);
                test.expect(ReachActions.activate(world, player.ref(), false), "a held Starsteel tool grants distant Use without an implant");
                test.later(8, () -> {
                    test.expect(box != null && box.getWindows().get(player.ref().getUuid()) != null, "the extended window belongs to the actual chest");
                    hold(new ItemStack("Rock_Stone"));
                    test.later(5, () -> {
                        test.expect(box != null && !box.getWindows().containsKey(player.ref().getUuid()), "putting the axe away ends its extra reach");
                        test.place(far.x, far.y, far.z, "air", Direction.UP);
                        test.place(far.x, far.y - 1, far.z, "air", Direction.UP);
                        oil(done);
                    });
                });
            });
        });
    }

    private void oil(Runnable done) {
        var actor = player.ref().getReference();
        var look = TargetUtil.getLook(actor, actor.getStore());
        int dz = look.getDirection().z > 0 ? 1 : -1;
        // Keep the flowing liquid in the survey cell until the native canister can take it.
        var walls = new ArrayList<Vector3i>();
        for (var at : new Vector3i[]{new Vector3i(face).add(0, 0, dz), new Vector3i(face).add(0, -1, 0),
                new Vector3i(face).add(1, 0, 0), new Vector3i(face).add(-1, 0, 0)}) {
            if (Blocks.type(world, at.x, at.y, at.z) == BlockType.EMPTY) {
                test.place(at.x, at.y, at.z, "Rock_Stone", Direction.UP);
                walls.add(at);
            }
        }
        test.when(() -> Fluids.writeReady(world, face.x, face.y, face.z, WorldLiquids.sourceId("CrudeOil")),
            2 * world.getTps(), () -> oilSurvey(dz, walls, done));
    }

    private void oilSurvey(int dz, List<Vector3i> walls, Runnable done) {
        var actor = player.ref().getReference();
        hold(new ItemStack("Infinite_Canister_CrudeOil"));
        test.expect(WorldLiquids.hasSource("CrudeOil") && CanisterUse.use(world, actor) && FluidContainers.empty(hand())
            && "CrudeOil".equals(WorldLiquids.liquid(Fluids.fluid(world, face.x, face.y, face.z))),
            "a real canister places a finite crude oil source on the eye ray");
        test.place(face.x, face.y, face.z - dz, "Rock_Stone", Direction.UP);
        hold(item(OIL, 2_000));
        test.expect(Resonance.use(world, player.ref(), true, null), "rescan a real liquid source");
        test.when(() -> Resonance.fix(hand(), world) != null, world.getTps() * 4, () -> {
            var fix = Resonance.fix(hand(), world);
            test.expect(fix != null && fix == BlockPos.pack(face.x, face.y, face.z) && energy(hand()) == 1_000,
                "oil resonator finds the liquid in an air cell");
            hold(new ItemStack(FluidContainers.EMPTY));
            test.when(() -> Fluids.writeReady(world, face.x, face.y, face.z, null), 2 * world.getTps(), () -> {
                test.place(face.x, face.y, face.z - dz, "air", Direction.UP);
                boolean recovered = CanisterUse.use(world, actor);
                var rest = Fluids.fluid(world, face.x, face.y, face.z);
                test.expect(recovered && "CrudeOil".equals(FluidContainers.fluid(hand())) && rest == null,
                    "recover the same source in one canister · " + hand().getItemId() + " / " + (rest == null ? "dry" : rest.getId()));
                for (var at : walls) test.place(at.x, at.y, at.z, "air", Direction.UP);
                cancellation(done);
            });
        });
    }

    private void cancellation(Runnable done) {
        put("Rock_Stone");
        hold(item(DRILL, 0));
        var first = ToolHold.press(world, player.ref());
        test.expect(first != null && !first.update(world, player.ref(), false) && !first.update(world, player.ref(), true)
            && target() != BlockType.EMPTY, "release interrupts a manual stroke without harvesting");
        test.later(world.getTps(), () -> {
            var next = ToolHold.press(world, player.ref());
            var replacement = item(DRILL, 0);
            hold(replacement);
            test.expect(next != null && !next.update(world, player.ref(), true) && replacement.equals(hand())
                && target() != BlockType.EMPTY, "a different empty tool in the same slot cannot inherit progress");
            test.place(face.x + 1, face.y - 1, face.z, "Rock_Stone", Direction.UP);
            test.place(face.x + 1, face.y, face.z, CHEST, Direction.UP);
            test.later(world.getTps(), () -> denied(() -> cut(DRILL, 0, () -> {
                test.expect(CHEST.equals(Blocks.type(world, face.x + 1, face.y, face.z).getId()),
                    "drilling beside a freestanding chest keeps the chest");
                test.place(face.x + 1, face.y, face.z, "air", Direction.UP);
                test.place(face.x + 1, face.y - 1, face.z, "air", Direction.UP);
                nativeDrill(() -> {
                    put("Wood_Oak_Trunk");
                    test.place(face.x, face.y + 1, face.z, CHEST, Direction.UP);
                    hold(item(FORESTRY, 0));
                    test.expect(EquipmentWork.preview(world, hand(), face).blocks() == 0 && ToolHold.press(world, player.ref()) == null
                        && CHEST.equals(Blocks.type(world, face.x, face.y + 1, face.z).getId()),
                        "a trunk supporting a chest cannot start a manual cut");
                    test.place(face.x, face.y + 1, face.z, "air", Direction.UP);
                    test.later(world.getTps(), () -> cut(FORESTRY, 1, done));
                });
            })));
        });
    }

    private void nativeDrill(Runnable next) {
        put("Rock_Stone");
        hold(item(DRILL, 0));
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var root = HeldToolAssetTests.binding(hand(), InteractionType.Primary);
        var type = InteractionModule.get().getInteractionManagerComponent();
        boolean[] started = {false};
        store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) if (ref.equals(chunk.getReferenceTo(i))) {
                var manager = chunk.getComponent(i, type);
                var context = InteractionContext.forInteraction(manager, ref, InteractionType.Primary, buffer);
                started[0] = manager.tryStartChain(ref, buffer, InteractionType.Primary, context, root);
            }
        });
        int ticks = Math.ceilDiv(world.getTps() * 5, 2);
        test.later(ticks - 2, () -> test.expect(started[0] && target() != BlockType.EMPTY, "the live empty drill cannot cut early"));
        test.later(ticks + 6, () -> {
            test.expect(target() == BlockType.EMPTY && energy(hand()) == 0, "the native held interaction drives a manual drill to completion");
            if (target() != BlockType.EMPTY) put("air");
            test.later(world.getTps(), next);
        });
    }

    private void denied(Runnable next) {
        hold(item(DRILL, 1));
        var stroke = ToolHold.press(world, player.ref());
        int ticks = Math.ceilDiv(5 * world.getTps(), 2);
        var guard = BreakGuard.protect(world, face);
        for (int i = 1; i < ticks; i++) test.later(i, () -> {
            if (stroke != null) stroke.update(world, player.ref(), true);
        });
        test.later(ticks, () -> {
            try (guard) {
                test.expect(stroke != null && !stroke.update(world, player.ref(), true) && guard.denied() == 1
                    && player.ref().getUuid().equals(guard.actor()) && target() != BlockType.EMPTY && energy(hand()) == 1,
                    "manual digging checks the live player at completion and refunds a cancelled break");
            }
            test.later(world.getTps(), next);
        });
    }

    private void cut(Equipment tool, long remaining, Runnable done) {
        hold(item(tool, remaining));
        var hold = ToolHold.press(world, player.ref());
        int ticks = tool == DRILL ? Math.ceilDiv(5 * world.getTps(), 2) : 6 * world.getTps();
        test.expect(hold != null && energy(hand()) == remaining && target() != BlockType.EMPTY,
            "a manual " + tool + " hold starts with its charge untouched");
        boolean[] waiting = {true};
        for (int i = 1; i < ticks; i++) test.later(i, () -> waiting[0] &= hold != null
            && hold.update(world, player.ref(), true) && target() != BlockType.EMPTY && energy(hand()) == remaining);
        test.later(ticks, () -> {
            test.expect(waiting[0] && hold != null && !hold.update(world, player.ref(), true)
                && target() == BlockType.EMPTY && of(hand()) == tool && energy(hand()) == 0,
                "the manual " + tool + " cuts only after ten ordinary periods and never spends more than it holds");
            if (target() != BlockType.EMPTY) put("air");
            test.later(world.getTps(), done);
        });
    }
}
