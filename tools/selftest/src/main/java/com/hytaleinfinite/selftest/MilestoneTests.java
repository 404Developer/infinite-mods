package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.journal.MilestoneTracker;
import com.hytaleinfinite.kinetic.journal.Milestones;
import com.hytaleinfinite.kinetic.journal.Milestones.Goal;
import com.hytaleinfinite.kinetic.journal.Milestones.Kind;
import com.hytaleinfinite.kinetic.journal.WorkshopJournal;
import com.hytaleinfinite.kinetic.tutorial.GuideBook;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import org.bson.BsonDocument;
import org.joml.Vector3i;

record MilestoneTests(SelfTest test) {
    private static final String CRAFTER = "Kinetic_Mechanical_Crafter";
    private static final String DEPOT = "Kinetic_Depot";

    void catalogue() {
        Set<String> lessons = GuideBook.LESSONS.stream().filter(GuideBook.Lesson::available)
            .map(GuideBook.Lesson::key).collect(Collectors.toSet());
        var ids = new HashSet<String>();
        var invalid = new HashSet<String>();
        var chapters = EnumSet.noneOf(Milestones.Chapter.class);
        var actions = EnumSet.noneOf(Milestones.Action.class);
        for (var goal : Milestones.ALL) {
            if (!ids.add(goal.key()) || goal.title().isBlank() || !lessons.contains(goal.lesson())
                    || goal.needs().isEmpty() || goal.needs().size() > 4) invalid.add(goal.key());
            boolean equipment = goal.needs().stream().anyMatch(n -> n.kind() != Kind.ACTION);
            if (equipment && GuideBook.LESSONS.stream().filter(l -> l.key().equals(goal.lesson())).flatMap(l -> l.steps().stream())
                    .noneMatch(s -> goal.needs().stream().anyMatch(n -> n.item().equals(s.item()))))
                invalid.add("missing step for " + goal.key());
            chapters.add(goal.chapter());
            for (var need : goal.needs()) {
                String id = need.item();
                var item = Item.getAssetMap().getAsset(id);
                if (item == null || !item.getId().equals(id) || need.amount() < 1
                        || need.description("en-US").isBlank()) invalid.add(id);
                if (need.kind() == Kind.ACTION) actions.add(need.action());
                if (need.kind() == Kind.PLACE || need.kind() == Kind.INSPECT) {
                    var block = BlockType.getAssetMap().getAsset(id);
                    if (block == null || !block.getId().equals(id) || !item.hasBlockType()
                            || (need.kind() == Kind.INSPECT && KineticBlock.of(block) == null)) invalid.add(id);
                }
            }
        }
        test.expect(ids.size() == 102 && chapters.size() == 12 && actions.equals(EnumSet.allOf(Milestones.Action.class))
                && invalid.isEmpty(), "all 102 workshop goals use installed items, real devices and available lessons · " + invalid);

        var loaded = WorkshopJournal.CODEC.decode(BsonDocument.parse("""
            {"Progress":[
                {"Key":"CARRY/Kinetic_Mechanical_Crafter","Peak":2},
                {"Key":"CARRY/Kinetic_Mechanical_Crafter","Peak":1},
                {"Key":"INSPECT/Kinetic_Shaft","Peak":8000},
                {"Key":"ACTION/REVERSE","Peak":-3},
                {"Key":"unrecognized","Peak":1}
            ],"Quiet":true}
            """), new ExtraInfo());
        test.expect(loaded.quiet() && loaded.count(goal("pattern").needs().getFirst()) == 2
                && loaded.count(goal("quick").needs().getFirst()) == 32 && loaded.earned(goal("turn"))
                && !loaded.earned(goal("reverse")) && loaded.total() == 2,
            "load only known progress and cap duplicate peaks and machine speeds");
        var clone = loaded.clone();
        clone.quiet(false);
        test.expect(!clone.quiet() && loaded.quiet() && clone.earned(goal("quick")),
            "a character transfer has its own complete journal");
    }

    private static Goal goal(String key) {
        return Milestones.ALL.stream().filter(g -> g.key().equals(key)).findFirst().orElseThrow();
    }

    void trial(World world, PretendPlayer reader, ItemContainer bar, short slot, short next, Vector3i at, Runnable finish) {
        var book = MilestoneTracker.journal(reader.ref());
        if (!test.expect(book != null, "the progress journal is attached to the player")) {
            finish.run();
            return;
        }
        test.expect(book.earned(goal("page")) && book.earned(goal("mark")) && book.earned(goal("write")),
            "read, bookmark and copy a real recipe list");
        test.expect(book.earned(goal("turn")) && !book.earned(goal("quick")),
            "aiming the book at the powered shaft counts the actual 16 RPM");
        test.expect(reader.milestones().stream().filter(m -> m.startsWith("Open the guide")).count() == 1,
            "opening and reopening the book sends one milestone toast · " + reader.milestones());
        int notifications = reader.milestones().size();
        book.quiet(true);
        test.place(at.x, at.y, at.z, "air", Direction.UP);
        bar.setItemStackForSlot(slot, new ItemStack(CRAFTER, 2), false);
        var need = goal("pattern").needs().getFirst();
        test.later(4, () -> {
            test.expect(book.count(need) == 2 && !book.met(need), "inventory event remembers a partial crafter set");
            bar.removeItemStackFromSlot(slot, false);
            bar.setItemStackForSlot(next, new ItemStack(CRAFTER, 2), false);
        });
        test.later(8, () -> {
            test.expect(book.count(need) == 2, "moving the same crafters between slots grants no extra credit");
            bar.setItemStackForSlot(slot, new ItemStack(CRAFTER), false);
        });
        test.later(12, () -> {
            test.expect(book.met(need) && !book.earned(goal("pattern")), "three held crafters still need a placement");
            bar.setItemStackForSlot(slot, new ItemStack(DEPOT), false);
            var event = event(world, reader, at);
            event.setCancelled(true);
            // Simulate a coincidental matching block in the same tick, after another mod refused the attempt.
            test.place(at.x, at.y, at.z, DEPOT, Direction.UP);
        });
        test.later(16, () -> {
            test.expect(!book.met(goal("platform").needs().getFirst()), "a cancelled event never counts as a build");
            test.place(at.x, at.y, at.z, "air", Direction.UP);
            event(world, reader, at);
        });
        test.later(20, () -> {
            test.expect(!book.met(goal("platform").needs().getFirst()), "an unapplied placement never counts as a build");
            var event = event(world, reader, at);
            test.expect(!event.isCancelled() && at.equals(event.getTargetBlock())
                    && Blocks.place(world, at.x, at.y, at.z, DEPOT, event.getRotation()), "a real depot is placed at the event target");
        });
        test.later(24, () -> {
            test.expect(book.met(goal("platform").needs().getFirst()), "an accepted block placement completes the matching step");
            bar.setItemStackForSlot(slot, new ItemStack("Kinetic_Seat_Red"), false);
            bar.setItemStackForSlot(next, new ItemStack("Kinetic_Toolbox_Blue"), false);
        });
        test.later(39, () -> {
            var saved = WorkshopJournal.CODEC.encode(book, new ExtraInfo());
            var copy = WorkshopJournal.CODEC.decode(saved, new ExtraInfo());
            test.expect(copy.quiet() && copy.total() == book.total() && copy.met(need)
                    && copy.met(goal("cab").needs().getLast()) && copy.met(goal("tools").needs().getFirst()),
                "carry any seat and toolbox finish, and keep progress and preferences through a save");
            test.expect(reader.milestones().size() == notifications, "muting the journal suppresses notifications");
            book.quiet(false);
            test.place(at.x, at.y, at.z, "air", Direction.UP);
            finish.run();
        });
    }

    private PlaceBlockEvent event(World world, PretendPlayer reader, Vector3i at) {
        var ref = reader.ref().getReference();
        var event = new PlaceBlockEvent(world.getChunkStore(), new ItemStack(DEPOT), new Vector3i(at), RotationTuple.NONE);
        ref.getStore().invoke(ref, event);
        return event;
    }
}
