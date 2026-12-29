package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.CisternPage;
import com.hytaleinfinite.stowage.Finish;
import com.hytaleinfinite.stowage.FinishPage;
import com.hytaleinfinite.stowage.StoreKind;
import com.hytaleinfinite.stowage.StorePage;
import java.util.List;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Second user of the bulk workshop. Two simultaneous pages must never share a draft or a fitting. */
final class FrameTests {
    private static final long HOME = pack(2055, 215, 2069), BENCH = pack(2053, 215, 2070),
        BARREL = offset(HOME, Direction.WEST), LIQUID = offset(HOME, Direction.EAST),
        PRESS = offset(HOME, Direction.SOUTH), DRAWER = offset(HOME, Direction.NORTH),
        DRIP = pack(2060, 215, 2070), SINK = offset(DRIP, Direction.NORTH);
    private static final String FLUID = "Stowage_Fluid_Drawer";
    private static final Finish FRAME = Finish.frame(Finish.Timber.Redwood);
    private final World world;
    private final PretendPlayer player;
    private final BiConsumer<Boolean, String> check;
    private ItemContainer bar;
    private MachinePermissions.Registration deny;

    FrameTests(World world, PretendPlayer player, BiConsumer<Boolean, String> check) {
        this.world = world;
        this.player = player;
        this.check = check;
    }

    private void test(boolean ok, String text) { check.accept(ok, text); }
    private void place(long p, String id) {
        test(Blocks.place(world, x(p), y(p), z(p), id, Direction.UP), "Place frame fixture " + id);
    }
    private FluidPort fluid(long p) { return FluidLookup.find(world, x(p), y(p), z(p), Direction.UP); }
    private void open(long p) {
        var page = FinishPage.open(world, player.ref(), new Vector3i(x(p), y(p), z(p)));
        test(page != null, "Open finish page at " + p);
        player.open(page);
    }
    private void utility(String name) {
        bar.setItemStackForSlot((short) 0, new ItemStack("Stowage_Drawer_" + name), false);
        var page = CisternPage.open(player.ref(), BlockModule.getBlockEntity(world, x(DRIP), y(DRIP), z(DRIP)));
        test(page != null, "Open fluid automation");
        player.open(page);
    }
    private int left(int slot) {
        var s = bar.getItemStack((short) slot);
        return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
    }
    private void replace(long p) {
        var drops = new java.util.ArrayList<ItemStack>();
        test(ScatterOnBreak.collect(world, p, () -> Blocks.place(world, x(p), y(p), z(p), "air", Direction.UP),
            drops::add) && drops.size() == 1, "Recover exactly one loaded shell");
        place(offset(p, Direction.DOWN), "Rock_Stone");
        bar.setItemStackForSlot((short) 0, drops.getFirst(), false);
        test(PretendPlayer.placeHeld(player.ref().getReference(), new Vector3i(x(p), y(p), z(p)), RotationTuple.NONE)
            && left(0) == 0, "Place the paid shell once");
    }
    private boolean matches(long p, Finish finish) {
        return Blocks.finish(world, x(p), y(p), z(p)).equals(finish.code())
            && (p == LIQUID || Cabinet.at(world, p).finish().equals(finish.code()));
    }
    private void catalogue() {
        for (var timber : Finish.Timber.values()) test(new ItemStack(timber.plank()).isValid(), "Available plank " + timber);
        var hosts = new java.util.ArrayList<>(List.of(FLUID, FLUID + "_2", FLUID + "_4", Cabinet.DRAWER,
            Cabinet.DRAWER + "_2", Cabinet.DRAWER + "_3", Cabinet.DRAWER + "_4", StoreKind.COMPACT + 2,
            StoreKind.COMPACT + 3, Cabinet.CONTROLLER, "Stowage_Store_Access", "Stowage_Store_Input",
            "Stowage_Store_Output", "Stowage_Store_IO", "Stowage_Store_Connector", "Stowage_Wall_Link"));
        for (var tier : StoreKind.TIERS) hosts.add("Stowage_" + tier + "_Cistern");
        for (String id : hosts) {
            var block = BlockType.getAssetMap().getAsset(id);
            for (var timber : Finish.Timber.values()) {
                var code = Finish.frame(timber).code();
                var state = block.getBlockForState(Blocks.finished(Blocks.DEFAULT_STATE, code));
                if (state == null || state.isUnknown() || Blocks.withoutState(state) != block
                        || !state.getCustomModelTexture()[0].getTexture().endsWith("/" + code + ".png")) {
                    throw new AssertionError("Missing frame " + id + " / " + code);
                }
            }
            test(true, "All frames " + id);
        }
        for (var tier : StoreKind.TIERS) {
            var block = BlockType.getAssetMap().getAsset("Stowage_" + tier + "_Barrel");
            for (String shape : List.of(Blocks.DEFAULT_STATE, "Cedar", "Flat", "CedarFlat")) {
                for (int bits = 0; bits < 128; bits++) {
                    var code = Finish.barrel(bits).code();
                    var state = block.getBlockForState(Blocks.finished(shape, code));
                    if (state == null || state.isUnknown() || Blocks.withoutState(state) != block
                            || !state.getCustomModelTexture()[0].getTexture().endsWith("/" + code + ".png")) {
                        throw new AssertionError("Missing inlay " + tier + " / " + shape + " / " + code);
                    }
                }
            }
            test(true, "All inlays " + tier);
        }
    }
    private void rotations(long p, Finish design) {
        for (var rotation : RotationTuple.VALUES) {
            if (p != BARREL && Direction.UP.toWorld(rotation) != Direction.UP) continue;
            if (Blocks.rotation(world, x(p), y(p), z(p)).equals(rotation)) continue;
            if (!Blocks.reorient(world, x(p), y(p), z(p), rotation) || !matches(p, design)) {
                throw new AssertionError("Frame lost during turn " + p + " / " + rotation);
            }
        }
        test(matches(p, design), "Turn " + p);
    }

    private void start() {
        catalogue();
        var ref = player.ref().getReference();
        Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
        var hotbar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hotbar.setActiveSlot((byte) 0, ref, ref.getStore());
        bar = hotbar.getInventory();
        bar.clear();
        ref.getStore().getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory().clear();
        bar.setItemStackForSlot((short) 0, new ItemStack(Finish.BRUSH), false);
        bar.setItemStackForSlot((short) 1, new ItemStack(Finish.Timber.Redwood.plank(), 10), false);
        bar.setItemStackForSlot((short) 2, new ItemStack(Finish.LIGHT, 6), false);
        bar.setItemStackForSlot((short) 3, new ItemStack(Finish.DARK, 2), false);
        player.stand(x(HOME)+.5, y(HOME), z(HOME)+2.5);
        place(BENCH, Finish.BENCH);
        place(BARREL, "Stowage_Copper_Barrel");
        place(LIQUID, FLUID + "_4");
        place(PRESS, StoreKind.COMPACT + "3");
        place(DRAWER, Cabinet.DRAWER + "_4");
        place(HOME, Cabinet.CONTROLLER);
        var cells = FluidLookup.findAll(world, x(LIQUID), y(LIQUID), z(LIQUID), Direction.UP);
        test(cells.size() == 4 && cells.stream().map(FluidLookup::identity).distinct().count() == 4
            && cells.stream().map(port -> FluidLookup.storageKey(port, LIQUID)).distinct().count() == 1,
            "Four distinct compartment views share one physical bank");
        test(fluid(LIQUID).insert("Water", 4210, false) == 4210
            && ItemLookup.find(world, x(PRESS), y(PRESS), z(PRESS), Direction.UP)
            .insert(new ItemStack("Stowage_Copper_Crate"), false) == 1, "Loaded frame samples");
        open(BENCH);
    }
    void play(int step) {
        switch (step) {
            case 0 -> start();
            case 5 -> player.click("Woods");
            case 10 -> player.click("Frame" + Finish.Timber.Redwood.ordinal());
            case 15, 99, 134 -> player.click("Save");
            case 20 -> {
                test(FRAME.equals(Finish.read(bar.getItemStack((short) 0))), "Save timber frame");
                player.dismiss();
            }
            case 25, 105 -> open(HOME);
            case 30 -> {
                test(player.text("Summary").contains("4 of 4"), "Include liquid drawers / " + player.text("Summary"));
                deny = MachinePermissions.register(c -> c.world() == world && c.x() == x(LIQUID) && c.z() == z(LIQUID)
                    && c.kind() == MachinePermissions.Kind.BREAK ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                player.click("Apply");
            }
            case 35 -> {
                deny.close();
                test(left(1) == 10 && matches(PRESS, Finish.NATURAL), "Protected liquid vetoes entire group");
                fluid(LIQUID).insert("Water", 1, false);
                player.click("Apply");
            }
            case 40 -> {
                test(left(1) == 10 && player.text("Notice").contains("changed"), "Stale volume cancels payment");
                player.click("Apply");
            }
            case 45 -> {
                test(left(1) == 2 && matches(PRESS, FRAME) && matches(LIQUID, FRAME) && matches(BARREL, FRAME)
                    && matches(DRAWER, FRAME), "Paid mixed group / " + player.text("Notice"));
                player.click("Scope");
            }
            case 50, 65, 110, 148 -> player.click("Apply");
            case 55 -> {
                test(left(1) == 0 && matches(HOME, FRAME), "Frame the controller separately");
                player.dismiss();
            }
            case 60 -> open(LIQUID);
            case 70 -> {
                test(player.text("Notice").contains("Already matches") && fluid(LIQUID).amount() == 4211, "Direct frame no-op");
                player.dismiss();
            }
            case 75, 124 -> open(BENCH);
            case 80 -> player.click("Inlay");
            case 85 -> player.click("Region2");
            case 89, 129 -> player.click("Region5");
            case 92 -> player.click("Woods");
            case 95 -> player.click("Inlay");
            case 102, 139 -> player.dismiss();
            case 115 -> {
                test(matches(BARREL, Finish.barrel(36)) && left(2) == 1 && left(3) == 0 && matches(PRESS, FRAME),
                    "Inlay skips other shapes / " + player.text("Notice"));
                player.dismiss();
            }
            case 143 -> open(BARREL);
            case 153 -> {
                test(matches(BARREL, Finish.barrel(4)) && left(2) == 0, "Charge for one changed clinch material");
                player.dismiss();
            }
            case 158 -> {
                for (long p : List.of(LIQUID, HOME, PRESS, DRAWER)) rotations(p, FRAME);
                rotations(BARREL, Finish.barrel(4));
            }
            case 168 -> {
                player.stand(x(DRIP)+.5, y(DRIP), z(DRIP)+2.5);
                place(DRIP, FLUID + "_2");
                place(SINK, FLUID);
                test(fluid(SINK).insert("Lava", 32000, false) == 32000, "Full lava reservoir");
                utility("Drip");
            }
            case 173, 198, 211, 246, 259 -> player.click("UtilityFit");
            case 178, 216, 264 -> player.click("UtilityFace");
            case 183, 221, 269 -> player.click("UtilityCell");
            case 188, 226, 236, 274 -> player.click("UtilityPulse");
            case 193 -> test(second() == 25 && fluid(DRIP).amount() == 0, "Drip into chosen front");
            case 202, 250, 284 -> player.dismiss();
            case 206 -> utility("Pusher");
            case 231 -> {
                test(second() == 25 && fluid(SINK).amount() == 32000, "Full destination leaves source alone");
                fluid(SINK).extract("Lava", 17, false);
            }
            case 241 -> test(second() == 8 && fluid(SINK).amount() == 32000, "Move only the accepted 17 mB");
            case 254 -> utility("Puller");
            case 279 -> test(second() == 258 && fluid(SINK).amount() == 31750, "Directional pull into front two");
            case 290 -> {
                player.stand(x(HOME)+.5, y(HOME), z(HOME)+2.5);
                bar.setItemStackForSlot((short) 0, new ItemStack("Stowage_Drawer_Signal"), false);
                var first = ItemLookup.find(world, x(DRAWER), y(DRAWER), z(DRAWER), Direction.UP);
                test(first.insert(new ItemStack("Ore_Copper"), false) == 1, "Supply first framed drawer front");
                player.open(StorePage.open(player.ref(), BlockModule.getBlockEntity(world, x(DRAWER), y(DRAWER), z(DRAWER))));
            }
            case 295 -> player.click("Controls");
            case 300 -> player.click("Arrange");
            case 305 -> player.click("UtilityFit");
            case 310 -> player.click("UtilityCell");
            case 315 -> player.click("UtilityRun");
            case 320 -> player.dismiss();
            case 328 -> {
                var old = fluid(LIQUID);
                replace(LIQUID);
                test(old.extract("Water", 1, false) == 0 && fluid(LIQUID).amount() == 4211,
                    "Close the previous liquid port and keep the new volume");
            }
            case 338 -> {
                var old = ItemLookup.find(world, x(DRAWER), y(DRAWER), z(DRAWER), Direction.UP);
                var id = Cabinet.at(world, DRAWER).id();
                replace(DRAWER);
                test(old.extract(1, stack -> true, false) == null && !id.equals(Cabinet.at(world, DRAWER).id())
                    && Cabinet.at(world, DRAWER).count(0) == 1, "Replace a fitted drawer with a fresh identity");
            }
            case 348 -> {
                test(matches(DRAWER, FRAME) && matches(LIQUID, FRAME), "Reapply the two paid frames after placement");
                replace(PRESS);
            }
        }
    }

    private int second() {
        return FluidLookup.find(world, x(DRIP), y(DRIP), z(DRIP), Direction.EAST).amount();
    }
    void verify() {
        var signal = SignalReadings.read(world, x(DRAWER), y(DRAWER), z(DRAWER), SignalReadings.Kind.ITEMS);
        test(signal != null && signal.level() == 0 && signal.amount() > 0, "Item signal on a framed store");
        test(matches(BARREL, Finish.barrel(4)) && matches(PRESS, FRAME) && matches(DRAWER, FRAME)
            && matches(HOME, FRAME) && Cabinet.at(world, PRESS).count(0) == 81, "Persistent inlay, frames and compact units");
        test(matches(LIQUID, FRAME) && fluid(LIQUID).amount() == 4211, "Persistent liquid frame");
        test(second() == 258 && fluid(SINK).amount() == 31750, "Preserve both sides of a liquid exchange");
    }
}
