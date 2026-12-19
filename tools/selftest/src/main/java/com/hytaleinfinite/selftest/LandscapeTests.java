package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.gadgets.LandscapePage;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import org.joml.Vector3d;

/** Live Creative strokes, shape boundaries and interrupted work with a real hotbar and page. */
record LandscapeTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone", INK = "Rock_Stone_Brick", SHAFT = "Kinetic_Shaft";
    private static final String[] MATERIALS = {"Soil_Sand", "Soil_Gravel", "Ore_Iron_Stone", "Kinetic_Zinc_Ore_Stone",
        "Furniture_Crude_Stool", "Plant_Flower_Common_White", "Plant_Grass_Lush"};
    private static final short TOOL = 0, SAMPLE = 1;
    private static final String TABLE = "Furniture_Crude_Table";

    private static volatile LandscapeTests guarded;
    static final class Protection extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Protection() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            var site = guarded;
            if (site != null && site.world == store.getExternalData().getWorld()
                    && (event.getTargetBlock().equals(site.x - 1, site.y, site.z)
                        || event.getTargetBlock().equals(site.x + 1, site.y, site.z + 1)
                            && event.getItemInHand() != null && TABLE.equals(event.getItemInHand().getItemId())))
                event.setCancelled(true);
        }
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, Direction.UP);
    }

    private boolean is(int dx, int dy, int dz, String id) {
        var type = Blocks.type(world, x + dx, y + dy, z + dz);
        return id.equals("air") ? type == BlockType.EMPTY : type != null && id.equals(type.getId());
    }

    private int painted() {
        int total = 0;
        for (int a = -3; a <= 3; a++) for (int b = -3; b <= 3; b++) for (int c = -3; c <= 5; c++) {
            if (is(a, b, c, INK)) total++;
        }
        return total;
    }

    private void reset() {
        for (int a = -3; a <= 3; a++) for (int b = -3; b <= 3; b++) for (int c = -3; c <= 5; c++) {
            if (!is(a, b, c, "air")) put(a, b, c, "air");
        }
        put(0, 0, 0, STONE);
    }

    private ItemStack brush(int shape, int action, int pattern) {
        return brush(shape, action, pattern, 0);
    }

    private ItemStack brush(int shape, int action, int pattern, int position) {
        int data = position << 28 | shape | action << 3 | pattern << 6 | 2 << 9 | 2 << 14 | 2 << 19 | 2 << 24;
        return new ItemStack(LandscapePage.ITEM).withMetadata("LandscapeBrush", Codec.INTEGER, data);
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var oldPos = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var oldAim = new Rotation3f(head.getRotation());
        var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        var slots = bar.getInventory();
        byte active = bar.getActiveSlot();
        var tool = slots.getItemStack(TOOL);
        var sample = slots.getItemStack(SAMPLE);
        var staff = new ItemStack(LandscapePage.ITEM);
        var ink = new ItemStack(INK);
        reset();
        visitor.stand(x + .5, y - 1, z + 9.5);
        if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        bar.setActiveSlot((byte) TOOL, ref, store);
        slots.setItemStackForSlot(TOOL, staff, false);
        slots.setItemStackForSlot(SAMPLE, ink, false);
        visitor.keepUp(true);
        Runnable aim = () -> head.setRotation(Rotation3f.lookAt(BlockHit.eye(store, ref), new Vector3d(x + .5, y + .5, z + .5)));
        test.later(5, () -> {
            aim.run();
            test.expect(staff.isValid() && ink.isValid() && !WorkshopUse.primary(world, visitor.ref())
                && !WorkshopUse.activate(world, visitor.ref()), "the staff cannot be used in Adventure");
            Player.setGameMode(ref, GameMode.Creative, store);
            visitor.ref().setLanguage("fr-FR");
        });
        test.later(10, () -> test.expect(WorkshopUse.primary(world, visitor.ref()), "open the Creative brush controls"));
        test.later(16, () -> {
            test.expect(visitor.text("Summary").contains("Pavé") && visitor.text("Hint").contains("l’air"),
                "the staff shows the chosen shape and action help in French");
            visitor.ref().setLanguage("en-US");
            visitor.click("XMax");
            visitor.click("YMin");
            visitor.click("ZMax");
            visitor.click("RMax");
            visitor.click("Shape1");
            visitor.click("Pattern1");
            visitor.click("Action2");
            visitor.click("Position3");
        });
        test.later(23, () -> {
            test.expect(visitor.text("Summary").contains("Sphere  r 10") && visitor.text("Summary").contains("Checks A")
                && visitor.text("Summary").contains("Inserted")
                && visitor.text("ValueX").equals("32") && visitor.text("ValueY").equals("1")
                && visitor.text("ValueZ").equals("32") && visitor.text("Material").contains("Brick"),
                "shape controls save the maximum radius, size and mask · " + visitor.text("Summary") + " " + visitor.text("Material"));
            visitor.click("Reset");
            visitor.click("Close");
        });
        test.later(29, () -> {
            aim.run();
            slots.setItemStackForSlot(SAMPLE, new ItemStack(SHAFT), false);
            test.expect(!WorkshopUse.activate(world, visitor.ref()), "no terrain stamping with a machine sample");
            slots.setItemStackForSlot(SAMPLE, new ItemStack("Furniture_Crude_Chest_Large"), false);
            test.expect(!WorkshopUse.activate(world, visitor.ref()), "a Landscape Staff cannot stamp storage");
            slots.setItemStackForSlot(SAMPLE, ink, false);
        });
        var movement = store.getComponent(ref, MovementStatesComponent.getComponentType());
        Runnable pick = () -> {
            var states = movement.getMovementStates();
            var low = new MovementStates();
            low.crouching = true;
            try {
                movement.setMovementStates(low);
                aim.run();
                test.expect(WorkshopUse.primary(world, visitor.ref()), "sample a block with the crouched primary control");
            } finally {
                movement.setMovementStates(states);
            }
        };
        test.later(33, () -> {
            reset();
            pick.run();
            var chosen = slots.getItemStack(TOOL);
            test.expect(STONE.equals(chosen.getFromMetadataOrNull("LandscapeSample", Codec.STRING))
                    && chosen.getFromMetadataOrNull("LandscapeFacing", Codec.INTEGER) == Blocks.rotation(world, x, y, z).index(),
                "the staff remembers the targeted material and rotation · " + chosen);
            test.expect(WorkshopUse.activate(world, visitor.ref()),
                "a rejected machine or container sample does not delay a valid brush stroke");
        });
        test.later(47, () -> {
            test.expect(is(1, 0, 0, STONE) && painted() == 0 && ink.equals(slots.getItemStack(SAMPLE)),
                "a picked stone overrides a neighboring brick stack without spending it");
            reset();
            pick.run();
            test.expect("".equals(slots.getItemStack(TOOL).getFromMetadataOrNull("LandscapeSample", Codec.STRING)),
                "sampling the same block returns to the neighboring slot");
        });
        int time = 54;
        for (int i = 0; i < 16 + MATERIALS.length * 2; i++) {
            int round = i;
            test.later(time, () -> {
                reset();
                setup(round);
                if (round == 0) guarded = this;
                if (round > 0) slots.setItemStackForSlot(TOOL, choice(round), false);
                if (round == 5) slots.removeItemStackFromSlot(SAMPLE, false);
                else if (round >= 16 && round % 2 == 0)
                    slots.setItemStackForSlot(SAMPLE, new ItemStack(MATERIALS[(round - 16) / 2]), false);
                else slots.setItemStackForSlot(SAMPLE, ink, false);
                aim.run();
                test.expect(WorkshopUse.activate(world, visitor.ref()), "brush stroke " + round);
                if (round == 14) bar.setActiveSlot((byte) SAMPLE, ref, store);
                if (round == 15) Player.setGameMode(ref, GameMode.Adventure, store);
            });
            test.later(time + 13, () -> {
                guarded = null;
                check(round);
                if (round == 15) Player.setGameMode(ref, GameMode.Creative, store);
                if (round == 14) bar.setActiveSlot((byte) TOOL, ref, store);
            });
            time += 16;
        }
        test.later(time, () -> {
            reset();
            for (int u = 0; u < 2; u++) for (int v = 0; v < 2; v++) put(u, -1, v, STONE);
            slots.setItemStackForSlot(TOOL, choice(16), false);
            slots.setItemStackForSlot(SAMPLE, new ItemStack(TABLE), false);
            guarded = this;
            aim.run();
            test.expect(WorkshopUse.activate(world, visitor.ref()), "start a large decoration on a guarded corner");
        });
        test.later(time + 14, () -> {
            guarded = null;
            test.expect(is(0, 0, 0, STONE) && is(1, 0, 1, "air"),
                "denying only a filler leaves the old cell and all corners intact");
            aim.run();
            test.expect(WorkshopUse.activate(world, visitor.ref()), "repeat the four-space decoration after permission");
        });
        test.later(time + 28, () -> {
            test.expect(is(0, 0, 0, TABLE) && Blocks.spaces(world, x, y, z).length == 4
                    && Blocks.origin(world, x + 1, y, z + 1) == Blocks.origin(world, x, y, z),
                "the Creative staff fills an entire two by two table · " + Blocks.type(world, x, y, z).getId());
            slots.setItemStackForSlot(TOOL, brush(0, 3, 0), false);
            slots.setItemStackForSlot(SAMPLE, ink, false);
            aim.run();
            test.expect(WorkshopUse.activate(world, visitor.ref()), "clear the table as one decoration");
        });
        test.later(time + 43, () -> {
            test.expect(is(0, 0, 0, "air") && is(0, 0, 1, "air") && is(1, 0, 0, "air") && is(1, 0, 1, "air"),
                "clearing the table leaves no filler behind");
            test.expect(ink.equals(slots.getItemStack(SAMPLE)), "a Creative brush never spends its sample");
            reset();
            put(0, 0, 0, "air");
            slots.setItemStackForSlot(TOOL, tool, false);
            slots.setItemStackForSlot(SAMPLE, sample, false);
            if (active != TOOL) bar.setActiveSlot(active, ref, store);
            if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, store);
            visitor.stand(oldPos.x, oldPos.y, oldPos.z);
            head.setRotation(oldAim);
            then.run();
        });
    }

    private void setup(int round) {
        if (round >= 16) {
            put(0, -1, 0, "Soil_Dirt");
            put(1, -1, 0, "Soil_Dirt");
            if (round % 2 == 1) put(1, 0, 0, MATERIALS[(round - 16) / 2]);
            return;
        }
        switch (round) {
            case 3, 4 -> {
                put(1, 0, 0, STONE);
                put(0, 0, -1, STONE);
                put(-2, 0, 0, STONE);
            }
            case 5 -> put(1, 0, 0, SHAFT);
            case 6 -> put(1, 0, 0, STONE);
            case 7 -> {
                put(-1, -1, 0, STONE);
                put(1, 1, 0, STONE);
            }
            default -> { }
        }
    }

    private ItemStack choice(int round) {
        if (round >= 16) {
            int data = 2 << 3 | 2 << 9 | 1 << 24;
            return new ItemStack(LandscapePage.ITEM).withMetadata("LandscapeBrush", Codec.INTEGER, data);
        }
        return switch (round) {
            case 1 -> brush(1, 0, 0);
            case 2 -> brush(2, 1, 0);
            case 3 -> brush(3, 2, 0);
            case 4 -> brush(4, 2, 0);
            case 5 -> brush(0, 3, 0);
            case 6 -> brush(0, 4, 0);
            case 7 -> brush(0, 5, 0);
            case 8, 9 -> brush(0, 0, round - 7);
            case 10 -> brush(1, 0, 4);
            case 11 -> brush(0, 1, 0, 1);
            case 12 -> brush(1, 0, 0, 2);
            case 13 -> brush(0, 0, 0, 3);
            default -> brush(0, 0, 0);
        };
    }

    private void check(int round) {
        if (round >= 16) {
            String name = MATERIALS[(round - 16) / 2];
            boolean place = round % 2 == 0;
            test.expect(place ? is(0, 0, 0, name) : is(1, 0, 0, INK),
                (place ? "paint supported " : "replace existing ") + name + " in Creative");
            return;
        }
        int n = painted();
        boolean correct = switch (round) {
            case 0 -> n == 25 && is(0, 0, 0, STONE) && is(-1, 0, 0, "air");
            case 1 -> n == 32 && is(2, 0, 0, INK) && is(2, 1, 0, "air");
            case 2 -> n == 39 && is(0, 0, 1, INK) && is(0, 0, 5, INK) && is(0, 0, -1, "air");
            case 3 -> n == 2 && is(0, 0, -1, STONE) && is(-2, 0, 0, STONE);
            case 4 -> n == 3 && is(0, 0, -1, INK) && is(-2, 0, 0, STONE);
            case 5 -> is(0, 0, 0, "air") && is(1, 0, 0, SHAFT);
            case 6 -> n == 2 && is(0, 1, 0, INK) && is(1, 1, 0, INK);
            case 7 -> n == 1 && is(-1, 0, 0, INK) && is(1, 1, 0, "air");
            case 8 -> n == 12 || n == 14;
            case 9 -> (n == 12 || n == 14) && is(1, 0, 0, ((x ^ y ^ z) & 1) == 0 ? INK : "air");
            case 10 -> n > 0 && n < 32;
            case 11 -> n == 26 && is(0, 0, -1, INK) && is(0, 0, 1, INK);
            case 12 -> n == 33 && is(0, 0, 1, INK) && is(0, 0, 5, INK) && is(1, 0, 0, "air");
            case 13 -> n == 26 && is(1, 0, 0, INK) && is(0, 0, -2, INK) && is(0, 0, 1, "air");
            default -> n == 0;
        };
        test.expect(correct, "brush " + round + " respects shape, mode, mask and permissions · " + n + " painted");
    }
}
