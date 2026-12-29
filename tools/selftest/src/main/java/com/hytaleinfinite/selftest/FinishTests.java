package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Finish;
import com.hytaleinfinite.stowage.FinishPage;
import com.hytaleinfinite.stowage.Packed;
import com.hytaleinfinite.stowage.StoreKind;
import com.hytaleinfinite.stowage.StorePage;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Physical states, viewer controls, real inventory deductions and a second boot. */
final class FinishTests {
    private static final long HOME = pack(2053, 202, 2052), LEFT = offset(HOME, Direction.EAST),
        RIGHT = offset(LEFT, Direction.EAST), CASK = offset(HOME, Direction.WEST), DRAWER = offset(HOME, Direction.NORTH),
        BENCH = offset(HOME, -2, 0, -1), SAFE = offset(HOME, 3, 0, 0), MOVED = offset(HOME, 2, 0, -1);
    private static final Finish SAMPLE = new Finish(Finish.Shade.Green, Finish.Shade.Blackwood);
    private static final Finish INLAY = new Finish(Finish.Shade.Green, Finish.Shade.Red);
    private static final long OLD = pack(2050, 202, 2051), NEW = pack(2050, 202, 2053), PEER = offset(NEW, Direction.EAST);
    private static final String ORE = "Ore_Copper", TORCH = "Furniture_Crude_Torch";
    private final World world;
    private final PretendPlayer a, b;
    private final BiConsumer<Boolean, String> check;
    private ItemContainer bar, pockets, second, supplies;
    private UUID left, right, drawer;
    private ItemStack brush;
    private MachinePermissions.Registration veto;

    FinishTests(World world, PretendPlayer a, PretendPlayer b, boolean family, BiConsumer<Boolean, String> check) {
        this.world = world;
        this.a = a;
        this.b = b;
        this.check = check;
    }

    private void test(boolean passed, String why) { check.accept(passed, why); }
    private Cabinet at(long p) { return Cabinet.at(world, p); }
    private ItemPort port(long p) { return ItemLookup.find(world, x(p), y(p), z(p), Direction.SOUTH); }
    private String state(long p) { return Blocks.state(world, x(p), y(p), z(p)); }
    private boolean matches(long p, Finish finish) {
        return at(p) != null && at(p).finish().equals(finish.code())
            && Blocks.finish(world, x(p), y(p), z(p)).equals(finish.code());
    }
    private void put(long p, String id) {
        test(Blocks.place(world, x(p), y(p), z(p), id, Direction.UP), "Place " + id);
    }
    private void open(long p) { open(a, p); }
    private void open(PretendPlayer who, long p) {
        var page = FinishPage.open(world, who.ref(), new Vector3i(x(p), y(p), z(p)));
        test(page != null, "Expected a finishing page at " + p);
        who.open(page);
    }
    private void store(long p) { store(a, p); }
    private void store(PretendPlayer who, long p) {
        var page = StorePage.open(who.ref(), BlockModule.getBlockEntity(world, x(p), y(p), z(p)));
        test(page != null, "An applied finish must not prevent opening a store");
        who.open(page);
    }
    private void give(ItemStack stack) { bar.setItemStackForSlot((short) 0, stack, false); }
    private ItemStack held() { return bar.getItemStack((short) 0); }
    private int stock(String id) {
        return List.of(bar, pockets).stream().flatMap(bag -> Containers.stacks(bag).stream())
            .filter(item -> item.getItemId().equals(id)).mapToInt(ItemStack::getQuantity).sum();
    }
    private void balance(int count) {
        test(stock(Finish.BLUE) == count && stock(Finish.YELLOW) == count && stock(Finish.DARK) == count,
            "One blue, yellow and plank per change, expected " + count + " / " + a.text("Notice"));
    }

    private void catalogue() {
        var recipes = MachineRecipes.automatic(BenchType.Crafting).stream().filter(r -> r.getPrimaryOutput() != null)
            .map(r -> r.getPrimaryOutput().getItemId()).toList();
        test(recipes.containsAll(List.of(Finish.BENCH, Finish.BRUSH)), "Workbench recipes for bench and brush");
        for (String id : List.of(Finish.BLUE, Finish.RED, Finish.YELLOW, Finish.CLOTH, Finish.LIGHT, Finish.DARK)) {
            test(new ItemStack(id).isValid(), "Available finishing material " + id);
        }
        for (String id : StoreKind.blocks()) {
            var block = BlockType.getAssetMap().getAsset(id);
            var shapes = switch (StoreKind.of(id).family()) {
                case CHEST -> List.of(Blocks.DEFAULT_STATE, "JoinEast", "JoinWest");
                case BARREL -> List.of(Blocks.DEFAULT_STATE, "Flat", "Cedar", "CedarFlat");
                default -> List.of(Blocks.DEFAULT_STATE);
            };
            for (var shape : shapes) {
                int count = 0;
                var model = "/" + id.substring("Stowage_".length()) + "_"
                    + (shape.equals(Blocks.DEFAULT_STATE) ? "Default" : shape) + ".blockymodel";
                for (var body : Finish.Shade.values()) for (var trim : Finish.Shade.values()) {
                    var finish = new Finish(body, trim);
                    if (finish.equals(Finish.NATURAL)) continue;
                    var name = Blocks.finished(shape, finish.code());
                    var state = block.getBlockForState(name);
                    if (state == null || state.isUnknown() || Blocks.withoutState(state) != block
                            || !name.equals(state.getCurrentInteractionState()) || !state.getCustomModel().endsWith(model)
                            || state.getCustomModelTexture().length != 1
                            || !state.getCustomModelTexture()[0].getTexture().endsWith("/" + finish.code() + ".png")) {
                        throw new AssertionError("Missing finish " + id + " " + name);
                    }
                    count++;
                }
                test(count == 80, "Whole palette on " + id + " " + shape);
            }
        }
    }

    private void start() {
        catalogue();
        var entity = a.ref().getReference();
        Player.setGameMode(entity, GameMode.Adventure, entity.getStore());
        var hotbar = entity.getStore().getComponent(entity, InventoryComponent.Hotbar.getComponentType());
        hotbar.setActiveSlot((byte) 0, entity, entity.getStore());
        bar = hotbar.getInventory();
        pockets = entity.getStore().getComponent(entity, InventoryComponent.Storage.getComponentType()).getInventory();
        bar.clear();
        pockets.clear();
        a.stand(x(HOME) + .5, y(HOME), z(HOME) + 2.5);
        for (long p : List.of(HOME, LEFT, RIGHT, BENCH, CASK, DRAWER, SAFE, MOVED)) put(offset(p, Direction.DOWN), "Rock_Stone");
        put(HOME, Cabinet.CONTROLLER);
        put(LEFT, Cabinet.CHEST);
        put(RIGHT, Cabinet.CHEST);
        put(CASK, "Stowage_Copper_Barrel");
        put(DRAWER, "Stowage_Drawer_4");
        put(BENCH, Finish.BENCH);
        put(SAFE, "Furniture_Crude_Chest_Small");
        left = at(LEFT).id();
        right = at(RIGHT).id();
        drawer = at(DRAWER).id();
        test(port(LEFT).insert(new ItemStack(ORE, 3), false) == 3 && port(RIGHT).insert(new ItemStack(TORCH, 5), false) == 5
            && port(CASK).insert(new ItemStack(ORE, 7), false) == 7 && port(DRAWER).insert(new ItemStack(ORE, 9), false) == 9,
            "Four independent loaded trays");
        test(Cabinet.toggleLock(world, DRAWER, a.ref().getUuid(), new ItemStack(ORE)), "Lock first front before repainting");
        bar.setItemStackForSlot((short) 1, new ItemStack(Finish.BLUE), false);
        pockets.setItemStackForSlot((short) 1, new ItemStack(Finish.BLUE, 6), false);
        pockets.setItemStackForSlot((short) 2, new ItemStack(Finish.DARK, 7), false);
        pockets.setItemStackForSlot((short) 3, new ItemStack(Finish.CLOTH, 2), false);
        open(BENCH);
    }

    private void select(int index) {
        var actor = b.ref().getReference();
        actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType())
            .setActiveSlot((byte) index, actor, actor.getStore());
    }

    /** A second visitor shares the bench. Pay for one surface at a time, then move, join and upgrade. */
    private void visitor(int step) {
        switch (step) {
            case 0 -> {
                var actor = b.ref().getReference();
                Player.setGameMode(actor, GameMode.Adventure, actor.getStore());
                b.stand(x(OLD) + .5, y(OLD), z(OLD) + 1.5);
                select(0);
                second = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType()).getInventory();
                supplies = actor.getStore().getComponent(actor, InventoryComponent.Storage.getComponentType()).getInventory();
                second.clear();
                supplies.clear();
                for (long p : List.of(OLD, NEW, PEER)) put(offset(p, Direction.DOWN), "Rock_Stone");
                put(OLD, Cabinet.CHEST);
                put(PEER, Cabinet.CHEST);
                test(port(OLD).insert(new ItemStack(ORE, 11), false) == 11
                    && port(PEER).insert(new ItemStack(TORCH, 13), false) == 13, "Second visitor's loaded chests");
                second.setItemStackForSlot((short) 0, new ItemStack(Finish.BRUSH), false);
                second.setItemStackForSlot((short) 1, new ItemStack(Finish.BLUE), false);
                second.setItemStackForSlot((short) 2, new ItemStack(Finish.YELLOW), false);
                second.setItemStackForSlot((short) 3, new ItemStack(Finish.RED), false);
                second.setItemStackForSlot((short) 4, new ItemStack(Packed.TAPE), false);
                second.setItemStackForSlot((short) 5, new ItemStack(StoreKind.kit("Copper"), 2), false);
            }
            case 3, 38 -> open(b, BENCH);
            case 8 -> b.click("Green");
            case 13, 53 -> b.click("Save");
            case 18, 58, 123 -> b.dismiss();
            case 23, 63 -> open(b, OLD);
            case 28, 68 -> {
                test(b.text("Summary").endsWith("1 surface"), "Price one changed surface / " + b.text("Summary"));
                b.click("Apply");
            }
            case 33 -> {
                test(matches(OLD, new Finish(Finish.Shade.Green, Finish.Shade.Natural))
                    && ItemStack.isEmpty(second.getItemStack((short) 1)) && ItemStack.isEmpty(second.getItemStack((short) 2))
                    && !ItemStack.isEmpty(second.getItemStack((short) 3)), "Body-only charge / " + b.text("Notice"));
                b.dismiss();
            }
            case 43 -> b.click("Trim");
            case 48 -> b.click("Red");
            case 73 -> {
                test(matches(OLD, INLAY) && ItemStack.isEmpty(second.getItemStack((short) 3)),
                    "Change trim without paying again for the body / " + b.text("Notice"));
                b.dismiss();
            }
            case 78 -> {
                select(4);
                store(b, OLD);
            }
            case 83, 103 -> b.click("Controls");
            case 88 -> b.click("PackStore");
            case 93 -> {
                var shell = Containers.stacks(supplies).getFirst();
                test(at(OLD) == null && Packed.read(shell).finish().equals(INLAY.code())
                    && supplies.removeItemStack(shell).succeeded(), "Seal the two-colour chest");
                second.setItemStackForSlot((short) 4, shell, false);
                test(PretendPlayer.placeHeld(b.ref().getReference(), new Vector3i(x(NEW), y(NEW), z(NEW)), RotationTuple.NONE),
                    "Native placement of decorated chest");
            }
            case 98 -> store(b, NEW);
            case 108 -> b.click("Pair");
            case 113 -> {
                test(matches(NEW, INLAY) && matches(PEER, Finish.NATURAL) && at(NEW).partner() != null,
                    "Join differently decorated halves / " + b.text("Notice"));
                select(5);
            }
            case 118 -> b.click("Upgrade");
        }
    }

    void play(int step) {
        visitor(step);
        switch (step) {
            case 0 -> start();
            case 4 -> a.click("Save");
            case 8 -> {
                test(ItemStack.isEmpty(held()) && a.text("Notice").contains("Brush"), "No free brush from an empty hand");
                a.dismiss();
            }
            case 11 -> {
                give(new ItemStack(Finish.BRUSH));
                open(BENCH);
            }
            case 14 -> a.click("Mix");
            case 17 -> a.click("Blue");
            case 20 -> a.click("Yellow");
            case 164 -> a.click("Green");
            case 23, 167 -> a.click("Trim");
            case 26, 170 -> a.click("Blackwood");
            case 29, 146, 173 -> a.click("Save");
            case 32 -> {
                test(SAMPLE.equals(Finish.read(held())) && a.text("BodyName").equals("Fern")
                    && a.text("TrimName").equals("Blackwood"), "Brush and proof agree / " + a.text("Notice"));
                brush = held();
                a.dismiss();
            }
            case 34 -> store(LEFT);
            case 37, 91, 103, 197, 215 -> a.click("Controls");
            case 40 -> a.click("Pair");
            case 43 -> {
                test(right.equals(at(LEFT).partner()) && left.equals(at(RIGHT).partner()), "Prepare the joined chest");
                a.dismiss();
            }
            case 46, 69 -> open(LEFT);
            case 50 -> {
                test(a.text("Summary").startsWith("2 of 2") && a.text("Count0").startsWith("2 "), "Preview the physical pair");
                a.click("Apply");
            }
            case 54 -> {
                test(a.text("Notice").contains("Missing") && stock(Finish.BLUE) == 7 && stock(Finish.DARK) == 7
                    && matches(LEFT, Finish.NATURAL), "Missing second dye costs nothing / " + a.text("Notice"));
                bar.setItemStackForSlot((short) 2, new ItemStack(Finish.YELLOW, 7), false);
                veto = MachinePermissions.register(c -> c.world() == world && c.x() == x(RIGHT) && c.z() == z(RIGHT)
                    && c.kind() == MachinePermissions.Kind.BREAK ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            }
            case 58, 81, 133, 155, 182 -> a.click("Apply");
            case 62 -> {
                veto.close();
                test(matches(LEFT, Finish.NATURAL) && matches(RIGHT, Finish.NATURAL) && a.text("Notice").contains("denied"),
                    "A claim on the opposite half vetoes the whole edit");
                balance(7);
                give(new ItemStack(Finish.BRUSH));
                a.click("Apply");
            }
            case 66 -> {
                test(matches(LEFT, Finish.NATURAL) && a.text("Notice").contains("Hand changed"), "Moved brush invalidates quote");
                balance(7);
                give(brush);
                a.dismiss();
            }
            case 72 -> {
                veto = MachinePermissions.register(c -> c.world() == world && c.kind() == MachinePermissions.Kind.USE
                    && c.action().equals(Finish.BRUSH) && stock(Finish.YELLOW) < 7
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                a.click("Apply");
            }
            case 76 -> {
                veto.close();
                test(matches(LEFT, Finish.NATURAL) && matches(RIGHT, Finish.NATURAL) && a.text("Notice").contains("returned"),
                    "Permission revoked after debit refunds all materials / " + a.text("Notice"));
                balance(7);
                a.click("Apply");
            }
            case 80 -> {
                test(matches(LEFT, SAMPLE) && matches(RIGHT, SAMPLE) && state(LEFT).equals("JoinEast")
                    && state(RIGHT).equals("JoinWest"), "Visible joined finish / " + a.text("Notice"));
                balance(5);
            }
            case 85 -> {
                test(a.text("Notice").contains("Already matches"), "Repeated confirmation spends nothing");
                balance(5);
                a.dismiss();
            }
            case 88 -> {
                give(new ItemStack(StoreKind.kit("Gold"), 2));
                store(LEFT);
            }
            case 94 -> a.click("Upgrade");
            case 97 -> {
                test(ItemStack.isEmpty(held()) && at(LEFT).slots() == 81 && left.equals(at(LEFT).id())
                    && right.equals(at(RIGHT).id()) && matches(LEFT, SAMPLE) && matches(RIGHT, SAMPLE),
                    "Both upgraded halves retain their finish / " + a.text("Notice"));
                give(brush);
                a.dismiss();
            }
            case 100, 212 -> store(CASK);
            case 106, 221 -> a.click("Rotate");
            case 109, 218 -> a.click("Profile");
            case 112 -> a.click("Timber");
            case 115, 137, 224 -> a.dismiss();
            case 118, 179 -> open(HOME);
            case 121 -> {
                test(a.text("Summary").startsWith("2 of 4") && port(LEFT).insert(new ItemStack(ORE), false) == 1,
                    "Skip both already matching halves / " + a.text("Summary"));
                a.click("Apply");
            }
            case 125 -> {
                test(matches(CASK, Finish.NATURAL) && a.text("Notice").contains("changed"),
                    "Even a previously matching tray changing stock invalidates the quote");
                balance(5);
                a.click("Apply");
            }
            case 129 -> {
                test(matches(CASK, SAMPLE) && matches(DRAWER, SAMPLE) && matches(HOME, Finish.NATURAL)
                    && state(CASK).equals("CedarFlat") && Direction.UP.toWorld(Blocks.rotation(world, x(CASK), y(CASK), z(CASK)))
                    == Direction.NORTH, "Route excludes the controller, preserves the barrel profile and rotation / " + a.text("Notice"));
                balance(3);
                a.click("Scope");
            }
            case 136 -> {
                test(matches(HOME, SAMPLE), "Controller-only scope / " + a.text("Notice"));
                balance(2);
            }
            case 140, 161 -> open(BENCH);
            case 143 -> a.click("Wash");
            case 149 -> {
                test(Finish.NATURAL.equals(Finish.read(held())) && stock(Finish.CLOTH) == 2, "Wash design is free to save");
                a.dismiss();
            }
            case 152 -> open(DRAWER);
            case 158 -> {
                test(matches(DRAWER, Finish.NATURAL) && matches(CASK, SAMPLE) && stock(Finish.CLOTH) == 0,
                    "Wash one drawer with two fibres / " + a.text("Notice"));
                balance(2);
                a.dismiss();
            }
            case 176 -> {
                test(SAMPLE.equals(Finish.read(held())), "Save a replacement design");
                a.dismiss();
            }
            case 185 -> {
                test(matches(DRAWER, SAMPLE) && at(DRAWER).locked(0) && at(DRAWER).count(0) == 9,
                    "Reapply only to the washed drawer / " + a.text("Notice"));
                balance(1);
                a.dismiss();
            }
            case 188 -> {
                var blocked = MachinePermissions.register(c -> c.world() == world && c.x() == x(BENCH) && c.z() == z(BENCH)
                        ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                try {
                    test(FinishPage.open(world, a.ref(), new Vector3i(x(BENCH), y(BENCH), z(BENCH))) == null, "Bench obeys claims");
                } finally {
                    blocked.close();
                }
            }
            case 191 -> test(Containers.move(bar, (short) 0, port(SAFE), 1) == 1, "Save real brush in native storage");
            case 194 -> {
                give(new ItemStack(Packed.TAPE));
                store(DRAWER);
            }
            case 200 -> a.click("PackStore");
            case 204 -> {
                var shells = Containers.stacks(pockets).stream().filter(s -> Packed.read(s) != null).toList();
                test(at(DRAWER) == null && shells.size() == 1 && Packed.read(shells.getFirst()).finish().equals(SAMPLE.code()),
                    "Tape preserves colour / " + a.text("Notice"));
                test(pockets.removeItemStack(shells.getFirst()).succeeded(), "Pick up sealed drawer");
                give(shells.getFirst());
                test(PretendPlayer.placeHeld(a.ref().getReference(), new Vector3i(x(MOVED), y(MOVED), z(MOVED)), RotationTuple.NONE),
                    "Move finished drawer");
            }
            case 209 -> test(ItemStack.isEmpty(held()) && matches(MOVED, SAMPLE) && !drawer.equals(at(MOVED).id()),
                "Native placement restores finish with fresh identity");
            case 240 -> verify();
        }
    }

    void verify() {
        test(at(OLD) == null && matches(NEW, INLAY) && matches(PEER, Finish.NATURAL)
            && at(NEW).slots() == 45 && at(PEER).slots() == 45 && at(NEW).partner().equals(at(PEER).id())
            && at(PEER).partner().equals(at(NEW).id()) && state(NEW).equals("JoinEast") && state(PEER).equals("JoinWest")
            && at(NEW).count(0) == 11 && at(PEER).count(0) == 13, "Move, rejoin, upgrade and reload independent finishes");
        test(BlockModule.getBlockEntity(world, x(BENCH), y(BENCH), z(BENCH)) != null, "Persistent Finishing Bench");
        for (long p : List.of(HOME, LEFT, RIGHT, CASK, MOVED)) test(matches(p, SAMPLE), "Persistent finish " + p);
        test(at(LEFT).partner().equals(at(RIGHT).id()) && at(RIGHT).partner().equals(at(LEFT).id())
            && at(LEFT).slots() == 81 && at(RIGHT).slots() == 81 && state(LEFT).equals("JoinEast") && state(RIGHT).equals("JoinWest")
            && at(LEFT).count(0) == 4 && at(RIGHT).count(0) == 5, "Finished double chest retains joins and contents");
        test(state(CASK).equals("Cedar") && at(CASK).style() == 2 && at(CASK).count(0) == 7
            && Direction.UP.toWorld(Blocks.rotation(world, x(CASK), y(CASK), z(CASK))) == Direction.EAST,
            "Operating a finished barrel retains its colour");
        test(at(DRAWER) == null && at(MOVED).locked(0) && at(MOVED).count(0) == 9, "Moved stock and lock survive");
        test(SAMPLE.equals(Finish.read(port(SAFE).extract(1, s -> s.getItemId().equals(Finish.BRUSH), true))),
            "Stored brush retains both surfaces");
    }
}
