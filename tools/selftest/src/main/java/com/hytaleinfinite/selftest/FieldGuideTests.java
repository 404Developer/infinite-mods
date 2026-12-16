package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.tutorial.FieldGuide;
import com.hytaleinfinite.kinetic.tutorial.GuideBook;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.joml.Vector3d;

/** Real page packets, item grids and a bookmark on the actual held stack. */
record FieldGuideTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String MARK = "KineticFieldPage";

    int schedule() {
        test.step(1, this::catalogue);
        test.step(2, () -> {
            for (int i = 2; i <= 5; i++) test.place(x + 10, y + i, z + 12, SHAFT, Direction.EAST);
        });
        return 5;
    }

    private void catalogue() {
        Item item = Item.getAssetMap().getAsset(FieldGuide.ITEM);
        test.expect(item != null && FieldGuide.ITEM.equals(item.getId()) && item.getMaxStack() == 1
            && item.getModel() != null && item.getInteractions().containsKey(InteractionType.Secondary),
            "field guide has its own model, one bookmark per copy and a read action");
        var keys = new HashSet<String>();
        var scenes = EnumSet.noneOf(GuideBook.Scene.class);
        var problems = new HashSet<String>();
        for (var page : GuideBook.LESSONS) {
            scenes.add(page.scene());
            if (!keys.add(page.key()) || page.steps().size() != 3 || !page.available()
                    || GuideBook.lines(page.tip()).size() > 3) problems.add(page.key());
            for (var step : page.steps()) {
                if (step.text().isBlank() || GuideBook.lines(step.text()).size() > 5
                        || !page.matches(GuideBook.search(step.item()))) problems.add(page.key());
            }
        }
        test.expect(keys.size() >= 67 && problems.isEmpty() && scenes.equals(EnumSet.allOf(GuideBook.Scene.class)),
            "field guide has distinct, illustrated and searchable lessons with readable steps on every scene " + problems);
        var query = GuideBook.search("  ShAfT / GANTRY ");
        test.expect(GuideBook.LESSONS.stream().anyMatch(p -> p.key().equals("gantry") && p.matches(query))
                && !GuideBook.LESSONS.getFirst().matches(query)
                && String.join("", GuideBook.search("a".repeat(200))).length() == 48,
            "field guide accepts words out of order and bounds search input");
        var belt = GuideBook.topic(GuideBook.LESSONS, "Kinetic_Belt");
        test.expect(belt != null && "belt".equals(belt.key())
                && GuideBook.topic(List.of(), "Kinetic_Belt") == null
                && GuideBook.topic(GuideBook.LESSONS, "Rock_Stone") == null,
            "aim prioritizes the conveyor lesson and only opens topics in the installed book");
    }

    private static void search(PretendPlayer reader, String words) {
        var edit = new BsonDocument("Button", new BsonString("Search")).append("@Value", new BsonString(words));
        reader.ref().getPacketHandler().handle(new CustomPageEvent(CustomPageEventType.Data, edit.toJson()));
    }

    void use(PretendPlayer reader, Runnable then) {
        var ref = reader.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (!test.expect(hotbar != null && head != null && !reader.hasPage(), "field guide reader is ready")) {
            then.run();
            return;
        }
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var oldRotation = new Rotation3f(head.getRotation());
        byte active = hotbar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var bar = hotbar.getInventory();
        var original = bar.getItemStack(slot);
        Runnable finish = () -> {
            if (reader.hasPage()) reader.dismiss();
            if (ItemStack.isEmpty(original)) bar.removeItemStackFromSlot(slot, false);
            else bar.setItemStackForSlot(slot, original, false);
            if (active < 0) hotbar.setActiveSlot(active, ref, store);
            reader.stand(before.x, before.y, before.z);
            head.setRotation(oldRotation);
            then.run();
        };
        reader.keepUp(true);
        reader.stand(x + 5.5, y + 2, z + 16.5);
        head.setRotation(new Rotation3f());
        if (active < 0) hotbar.setActiveSlot((byte) slot, ref, store);
        bar.setItemStackForSlot(slot, new ItemStack(SHAFT), false);
        test.expect(!FieldGuide.open(world, reader.ref()), "field guide requires its book in the active slot");
        var book = new ItemStack(FieldGuide.ITEM).withMetadata("Edition", Codec.INTEGER, 73);
        bar.setItemStackForSlot(slot, book, false);
        if (!test.expect(FieldGuide.open(world, reader.ref()), "read a field guide from the hotbar")) {
            finish.run();
            return;
        }
        sequence(0, () -> {
            test.expect(reader.text("Lesson").equals("Your first drive") && reader.seen().contains("#SceneDRIVE")
                && reader.seen().contains("#Veil1") && reader.slots("Image0").equals(List.of("1 " + SHAFT))
                && !FieldGuide.open(world, reader.ref()), "field guide opens one private illustrated first lesson");
            reader.click("Next");
        }, () -> {
            test.expect(reader.text("Stage").startsWith("STEP 2") && !reader.seen().contains("#Veil1")
                && reader.seen().contains("#Veil2"), "next reveals just the second part of the machine");
            search(reader, "gantry SHAFT");
            reader.click("Read0");
        }, () -> {
            test.expect(reader.text("RowName0").equals("Build a moving workshop")
                && reader.text("Lesson").equals("Your first drive"), "a search cannot activate a stale result row");
            reader.click("Read0");
        }, () -> {
            test.expect(reader.seen().contains("#SceneTRAVEL") && !reader.seen().contains("#SceneDRIVE")
                && reader.text("Lesson").equals("Build a moving workshop"), "reading a result changes the animated scene");
            reader.click("Choose2");
        }, () -> {
            test.expect(reader.text("Stage").startsWith("STEP 3") && !reader.seen().contains("#Veil2")
                && reader.slots("Image2").equals(List.of("1 Kinetic_Mobile_Drill")), "selecting a part reveals the full assembly");
            reader.click("Save");
        }, () -> {
            var marked = bar.getItemStack(slot);
            test.expect(reader.text("MarkText").equals("Saved") && "gantry/2".equals(marked.getFromMetadataOrNull(MARK, Codec.STRING))
                && Integer.valueOf(73).equals(marked.getFromMetadataOrNull("Edition", Codec.INTEGER))
                && book.getFromMetadataOrNull(MARK, Codec.STRING) == null, "bookmark stays on that copy and preserves metadata");
            reader.click("Close");
        }, () -> {
            test.expect(!reader.hasPage() && FieldGuide.open(world, reader.ref()), "reopen the bookmarked copy");
        }, () -> {
            test.expect(reader.text("Stage").startsWith("STEP 3") && reader.seen().contains("#SceneTRAVEL"),
                "reopen at the saved step");
            reader.click("Play");
        }, () -> {
            test.expect(reader.text("Stage").startsWith("STEP 1") && reader.text("PlayText").equals("Pause"),
                "replay restarts a completed demonstration");
            reader.click("Resume");
        }, () -> {
            test.expect(reader.text("Stage").startsWith("STEP 3") && reader.text("PlayText").equals("Replay"),
                "return to bookmark stops playback");
            reader.click("Close");
        }, () -> {
            reader.stand(x + 10.5, y + 2, z + 16.5);
            head.setRotation(new Rotation3f());
            test.expect(FieldGuide.open(world, reader.ref()), "open the guide while looking at a shaft");
        }, () -> {
            test.expect(reader.text("Lesson").equals("Your first drive") && reader.text("Stage").startsWith("STEP 1")
                && reader.text("Ribbon").contains("moving workshop"), "aim chooses a matching lesson without losing the bookmark");
            reader.click("Image0", 0, false);
            reader.click("Choose99");
        }, () -> {
            test.expect("gantry/2".equals(bar.getItemStack(slot).getFromMetadataOrNull(MARK, Codec.STRING))
                && reader.text("Stage").startsWith("STEP 1"), "illustrations and forged indices cannot change the book");
            bar.setItemStackForSlot(slot, new ItemStack(SHAFT), false);
            reader.click("Save");
        }, () -> {
            test.expect(!reader.hasPage() && SHAFT.equals(bar.getItemStack(slot).getItemId())
                && bar.getItemStack(slot).getFromMetadataOrNull(MARK, Codec.STRING) == null,
                "replacing a held guide closes the page and rejects a stale save");
            finish.run();
        });
    }

    private void sequence(int index, Runnable... steps) {
        test.later(4, () -> {
            steps[index].run();
            if (index + 1 < steps.length) sequence(index + 1, steps);
        });
    }
}
