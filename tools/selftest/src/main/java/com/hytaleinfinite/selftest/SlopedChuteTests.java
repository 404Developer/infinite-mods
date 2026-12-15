package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.logistics.Chute;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import com.hytaleinfinite.kinetic.ui.FeedPage;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.ArrayList;
import java.util.Arrays;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.logistics.Chutes.Adjustment.*;

/** A two-bend line with a bypass, both mixed pairs, a smart branch and a rotated outlet. */
record SlopedChuteTests(SelfTest test, World world, int x, int y, int z) {
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String STICK = "Ingredient_Stick";
    private static final String CHUTE = "Kinetic_Chute";
    private static final String SMART = "Kinetic_Smart_Chute";

    int schedule() {
        test.step(0, () -> {
            for (int i = 1; i <= 18; i++) {
                for (int j = 1; j <= 8; j++) {
                    for (int h = 5; h >= 0; h--) {
                        Blocks.place(world, x + i, y + h, z + j, "air", UP);
                    }
                }
            }
        });
        test.step(5, this::build);
        test.step(10, this::start);
        test.step(12, this::connect);
        test.step(18, () -> reload(ChunkStore.REGISTRY.getData().getComponentType(Chute.ID)));
        test.step(24, this::locked);
        test.step(39, this::release);
        test.step(62, this::full);
        test.step(85, this::interrupt);
        test.step(101, this::reroute);
        test.step(117, this::resume);
        test.step(130, this::restore);
        test.step(176, this::finish);
        test.step(207, () -> test.expect(count(3, 2, 3, STICK) == 5,
            "straightening an incline hands the remaining load to the vertical chest"));
        return 208;
    }

    private ItemContainer chest(int i, int h, int j) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + i, y + h, z + j).getItemContainer();
    }

    private int count(int i, int h, int j, String id) {
        return Containers.stacks(chest(i, h, j)).stream().filter(a -> a.getItemId().equals(id))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private boolean aim(Direction side) {
        return Chutes.aim(world, x + 3, y + 3, z + 3, side);
    }

    private void build() {
        test.place(x + 3, y + 2, z + 3, CHEST, UP);
        test.place(x + 3, y + 3, z + 3, CHUTE, UP);
        test.place(x + 3, y + 4, z + 3, CHEST, UP);
        test.place(x + 4, y + 2, z + 3, CHUTE, UP);
        test.place(x + 4, y + 1, z + 4, SMART, UP);
        test.place(x + 4, y, z + 4, CHEST, UP);
        test.place(x + 6, y + 2, z + 6, CHUTE, UP);
        test.place(x + 5, y + 1, z + 6, CHUTE, UP);
        test.place(x + 6, y + 1, z + 5, CHUTE, UP);

        // Plain upper, smart lower with a whole cell of air between their heights.
        test.place(x + 11, y + 3, z + 3, CHUTE, UP);
        test.place(x + 11, y + 4, z + 3, CHEST, UP);
        test.place(x + 12, y, z + 3, CHEST, UP);
        test.place(x + 12, y + 1, z + 3, SMART, UP);
        test.place(x + 12, y + 2, z + 3, "Rock_Stone", UP);
        test.place(x + 13, y, z + 3, "Rock_Stone", UP);
        test.place(x + 13, y + 1, z + 3, "Signals_Lever", UP);

        // Smart upper with a plain target to the west and a smart one to the south.
        test.place(x + 16, y + 3, z + 3, SMART, UP);
        test.place(x + 16, y + 4, z + 3, CHEST, UP);
        test.place(x + 15, y, z + 3, CHEST, UP);
        test.place(x + 15, y + 1, z + 3, CHUTE, UP);
        test.place(x + 16, y + 1, z + 4, CHEST, UP);
        test.place(x + 16, y + 2, z + 4, SMART, UP);
        test.place(x + 17, y + 2, z + 3, "Rock_Stone", UP);
        test.place(x + 17, y + 3, z + 3, "Signals_Lever", UP);

        var turn = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Blocks.rotate(r, 0, 1, 0).y == 1 && Blocks.rotate(r, 0, 0, 1).x == 1)
            .findFirst().orElseThrow();
        test.expect(Blocks.place(world, x + 12, y + 3, z + 7, SMART, turn), "install a turned smart chute");
    }

    private void start() {
        test.expect(wrench(6, 2, 6, SOUTH) == AMBIGUOUS && chute(6, 2, 6).outlet() == DOWN,
            "a stray click between two branches leaves the original line intact");
        test.expect(wrench(12, 3, 7, NORTH) == MISSING, "a lone chute explains the needed offset");
        test.place(x + 12, y + 2, z + 6, CHUTE, UP);
        test.expect(!aim(WEST) && aim(EAST) && Chutes.aim(world, x + 4, y + 2, z + 3, SOUTH),
            "chutes incline only toward lower receivers");
        test.expect(Chutes.aim(world, x + 6, y + 2, z + 6, NORTH)
            && "SlopeNorth".equals(Blocks.state(world, x + 6, y + 2, z + 6))
            && Chutes.aim(world, x + 6, y + 2, z + 6, WEST)
            && "SlopeWest".equals(Blocks.state(world, x + 6, y + 2, z + 6))
            && Chutes.aim(world, x + 6, y + 2, z + 6, UP)
            && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 6, y + 2, z + 6)),
            "the rim resets either direction to a vertical run");
        Chutes.at(world, x + 4, y + 1, z + 4).sample(new ItemStack(IRON, 1));
        var supplies = chest(3, 4, 3);
        supplies.addItemStack(new ItemStack(STICK, 5));
        supplies.addItemStack(new ItemStack(IRON, 24));
    }

    private Chute chute(int i, int h, int j) {
        return Chutes.at(world, x + i, y + h, z + j);
    }

    /** Use the same hit boxes, face selection and endpoint choice as the wrench. */
    private Chutes.Adjustment wrench(int i, int h, int j, Direction side) {
        var block = new Vector3i(x + i, y + h, z + j);
        var eye = new Vector3d(block).add(.5 + side.dx, .75 + side.dy, .5 + side.dz);
        var hit = BlockHit.of(world, block, eye, new Vector3d(-side.dx, -side.dy, -side.dz));
        test.expect(hit.face() == side, "chute wrench reaches the " + side + " face");
        return Chutes.wrench(world, block.x, block.y, block.z, hit.face());
    }

    private void connect() {
        test.expect(wrench(12, 3, 7, NORTH) == SLOPE && chute(12, 3, 7).outlet() == NORTH
            && "SlopeEast".equals(Blocks.state(world, x + 12, y + 3, z + 7)),
            "model rotation puts the local east outlet over the world north receiver");
        test.expect(wrench(11, 3, 3, EAST) == BLOCKED && wrench(12, 1, 3, WEST) == BLOCKED,
            "both ends identify an obstruction in the lower half of a two-level drop");
        test.place(x + 12, y + 2, z + 3, "air", UP);
        var port = ItemLookup.find(world, x + 11, y + 3, z + 3, DOWN);
        test.expect(port.canExtract() && wrench(12, 1, 3, SOUTH) == STEEP && !port.canExtract()
            && "SteepEast".equals(Blocks.state(world, x + 11, y + 3, z + 3)),
            "a front click on the lower chute finds the only upper and closes the old bottom port");
        test.expect(wrench(12, 1, 3, WEST) == STRAIGHT && port.canExtract()
            && wrench(11, 3, 3, EAST) == STEEP && !port.canExtract(),
            "the same bend can be undone below and reconnected above");
        chute(12, 1, 3).sample(new ItemStack(STICK, 1));
        chute(12, 1, 3).amount(4);
        test.expect(LeverInteraction.use(world, x + 13, y + 1, z + 3), "pause the smart receiver");

        var upper = chute(16, 3, 3);
        upper.sample(new ItemStack(IRON, 1));
        upper.amount(6);
        upper.toggleExact();
        test.expect(wrench(15, 1, 3, EAST) == STEEP && upper.outlet() == WEST && upper.drop() == 2
            && upper.port(UP).insert(new ItemStack(STICK, 6), false) == 0
            && upper.port(UP).insert(new ItemStack(IRON, 6), false) == 6,
            "the lower plain chute aims the smart upper without bypassing its filter");
        test.expect(LeverInteraction.use(world, x + 17, y + 3, z + 3), "pause a loaded smart incline");
    }

    /** Restore this one block through its registered codec while the rest of the yard keeps running. */
    private <T extends Component<ChunkStore>> void reload(ComponentType<ChunkStore, T> component) {
        var entity = BlockModule.getBlockEntity(world, x + 16, y + 3, z + 3);
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(component);
        var before = entity.getStore().getComponent(entity, component);
        var data = codec.encode(before, new ExtraInfo()).asDocument();
        var saved = codec.decode(data, new ExtraInfo());
        entity.getStore().replaceComponent(entity, component, saved);
        var upper = chute(16, 3, 3);
        var restored = Chute.CODEC.encode(upper, new ExtraInfo()).asDocument();
        test.expect(upper != before && upper.outlet() == WEST && upper.drop() == 2 && upper.exact()
            && upper.amount() == 6 && IRON.equals(upper.sample().getItemId()) && upper.items().getQuantity() == 6
            && upper.powered() && !upper.port(UP).canInsert() && !upper.port(null).canExtract()
            && data.getInt32("FallTicks").getValue() > 0 && data.get("FallTicks").equals(restored.get("FallTicks")),
            "restore the smart bend, filter, remaining travel and signal lock before the first tick");
    }

    private void locked() {
        var upper = chute(16, 3, 3);
        var type = Blocks.type(world, x + 16, y + 3, z + 3);
        var support = type.getSupporting(Blocks.rotation(world, x + 16, y + 3, z + 3).index());
        test.expect("PausedSteepWest".equals(Blocks.state(world, x + 16, y + 3, z + 3))
            && upper.powered() && !upper.port(UP).canInsert() && !upper.port(null).canExtract()
            && support != null && support.containsKey(BlockFace.UP)
            && type.getInteractions() != null && type.getInteractions().containsKey(InteractionType.Use),
            "a paused smart incline keeps chest support and filter controls, and closes its ports");
        var page = FeedPage.open(InstrumentSnapshot.viewer(), BlockModule.getBlockEntity(world, x + 16, y + 3, z + 3));
        if (test.expect(page != null, "open the smart chute while the bend is paused")) {
            var view = InstrumentSnapshot.read(page);
            test.expect("Exactly".equals(view.labels().get("#LimitText")) && "6".equals(view.labels().get("#Amount"))
                && "Paused by signal".equals(view.labels().get("#Status")) && view.controls().contains("#Sample0"),
                "the smart chute menu shows its live lock and saved filter controls");
        }
        test.expect(wrench(16, 3, 3, WEST) == STRAIGHT && "Paused".equals(Blocks.state(world, x + 16, y + 3, z + 3))
            && wrench(16, 3, 3, SOUTH) == SLOPE && "PausedSlopeSouth".equals(Blocks.state(world, x + 16, y + 3, z + 3)),
            "retargeting a paused smart chute updates its outlet and keeps it paused");
        test.place(x + 16, y + 3, z + 4, "Rock_Stone", UP);
        chest(11, 4, 3).addItemStack(new ItemStack(IRON, 7));
        chest(11, 4, 3).addItemStack(new ItemStack(STICK, 12));
    }

    private void release() {
        var lines = new ArrayList<String>();
        Chutes.inspect(world, x + 16, y + 3, z + 3, lines);
        test.expect("PausedBlocked".equals(Blocks.state(world, x + 16, y + 3, z + 3))
            && lines.stream().anyMatch(line -> line.contains("SOUTH"))
            && lines.stream().anyMatch(line -> line.contains("Paused"))
            && lines.stream().anyMatch(line -> line.contains("Blocked")),
            "the Probe reports a blocked outlet and signal pause together");
        test.expect(chute(12, 1, 3).powered() && count(11, 4, 3, STICK) == 12 && chute(11, 3, 3).isEmpty(),
            "the paused smart receiver stops withdrawal from the upper chest");
        lines.clear();
        Chutes.inspect(world, x + 12, y + 1, z + 3, lines);
        test.expect(lines.stream().anyMatch(line -> line.contains("WEST 2 up")),
            "probing the lower mouth identifies its incoming steep connection");
        test.place(x + 16, y + 3, z + 4, "air", UP);
        test.expect(LeverInteraction.use(world, x + 17, y + 3, z + 3)
            && LeverInteraction.use(world, x + 13, y + 1, z + 3), "resume both mixed runs");
        chest(16, 4, 3).addItemStack(new ItemStack(STICK, 4));
        chest(16, 4, 3).addItemStack(new ItemStack(IRON, 5));
    }

    private void reroute() {
        test.expect(count(12, 0, 3, STICK) == 12 && count(11, 4, 3, IRON) == 7 && chute(11, 3, 3).isEmpty(),
            "the two-level drop delivers three filtered portions to the receiving chest");
        test.expect(count(16, 1, 4, IRON) == 6 && count(16, 4, 3, IRON) == 5 && count(15, 0, 3, IRON) == 0,
            "only the saved load reaches the new target, leaving a short batch upstairs");
        test.expect(wrench(16, 3, 3, WEST) == STEEP, "a facing click selects one of two valid branches");
        chest(16, 4, 3).addItemStack(new ItemStack(IRON, 1));
        test.expect(chute(11, 3, 3).port(UP).insert(new ItemStack(STICK, 3), false) == 3, "load the steep outlet");
        test.place(x + 12, y + 1, z + 3, "air", UP);
        test.place(x + 12, y + 2, z + 3, CHUTE, UP);
    }

    private void restore() {
        var upper = chute(11, 3, 3);
        test.expect("Blocked".equals(Blocks.state(world, x + 11, y + 3, z + 3)) && upper.drop() == 2
            && upper.items().getQuantity() == 3 && chute(12, 2, 3).isEmpty() && count(12, 0, 3, STICK) == 12,
            "a replacement at the wrong height cannot intercept or spill the saved load");
        test.place(x + 12, y + 2, z + 3, "air", UP);
        test.place(x + 12, y + 1, z + 3, SMART, UP);
        test.later(2, () -> chute(12, 1, 3).sample(new ItemStack(STICK, 1)));
    }

    private void full() {
        test.expect(count(4, 0, 4, IRON) == 24 && count(3, 4, 3, STICK) == 5 && count(3, 2, 3, IRON) == 0,
            "two bends follow the receiving filter, keeping other goods upstairs");
        var out = chest(4, 0, 4);
        for (short i = 0; i < out.getCapacity(); i++) {
            out.setItemStackForSlot(i, new ItemStack(STICK, 1));
        }
        chest(3, 4, 3).addItemStack(new ItemStack(IRON, 9));
    }

    private void interrupt() {
        test.expect(count(3, 4, 3, IRON) == 9, "a full chest blocks extraction across both bends");
        var first = Chutes.at(world, x + 3, y + 3, z + 3);
        test.expect(first.port(UP).insert(new ItemStack(IRON, 3), false) == 3, "load the incline by its top port");
        test.place(x + 4, y + 3, z + 3, "Rock_Stone", UP);
        chest(4, 0, 4).clear();
    }

    private void resume() {
        var first = Chutes.at(world, x + 3, y + 3, z + 3);
        var legacy = Chute.CODEC.encode(first, new ExtraInfo()).asDocument();
        legacy.remove("Drop");
        legacy.remove("FallTicks");
        Chute saved = Chute.CODEC.decode(legacy, new ExtraInfo());
        test.expect(saved.outlet() == EAST && saved.drop() == 1 && saved.items() != null && saved.items().getQuantity() == 3
            && "Blocked".equals(Blocks.state(world, x + 3, y + 3, z + 3))
            && count(3, 4, 3, IRON) == 9 && count(3, 2, 3, IRON) == 0,
            "a blocked incline from an older save keeps its one-level route and cargo");
        test.place(x + 4, y + 3, z + 3, "air", UP);
    }

    private void finish() {
        test.expect(count(12, 0, 3, STICK) == 15 && count(11, 4, 3, IRON) == 7
            && "SteepEast".equals(Blocks.state(world, x + 11, y + 3, z + 3)),
            "restoring the original mouth delivers the jammed load once");
        test.expect(count(15, 0, 3, IRON) == 6 && count(16, 1, 4, IRON) == 6 && count(16, 4, 3, STICK) == 4
            && count(16, 4, 3, IRON) == 0 && chute(16, 3, 3).isEmpty() && chute(16, 3, 3).exact(),
            "six filtered items reach each branch without loss or duplication");
        test.expect(count(4, 0, 4, IRON) == 12 && count(3, 4, 3, IRON) == 0
            && count(3, 4, 3, STICK) == 5 && count(3, 2, 3, IRON) == 0,
            "unblocking the incline delivers the exact two loads");
        test.expect(aim(EAST) && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 3, y + 3, z + 3)),
            "wrenching the same side restores straight delivery");
    }
}
