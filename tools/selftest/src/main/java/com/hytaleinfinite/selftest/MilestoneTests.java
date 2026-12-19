package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.objectives.ObjectivePlugin;
import com.hypixel.hytale.builtin.adventure.objectives.config.ObjectiveAsset;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.entity.entities.Player;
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
import com.hytaleinfinite.kinetic.journal.MilestoneObjectives;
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
        test.expect(MilestoneObjectives.available() && Milestones.ALL.stream().allMatch(goal -> {
            var asset = ObjectiveAsset.getAssetMap().getAsset(MilestoneObjectives.id(goal));
            return asset != null && "Kinetic".equals(asset.getCategory())
                && asset.getTaskSets().length == 1 && asset.getTaskSets()[0].getTasks().length == goal.needs().size()
                && asset.getCompletionHandlers().length == 0;
        }), "every journal goal has its own native objective without extra rewards");
        Set<String> lessons = GuideBook.LESSONS.stream().filter(GuideBook.Lesson::available)
            .map(GuideBook.Lesson::key).collect(Collectors.toSet());
        var ids = new HashSet<String>();
        var invalid = new HashSet<String>();
        var chapters = EnumSet.noneOf(Milestones.Chapter.class);
        var actions = EnumSet.noneOf(Milestones.Action.class);
        for (var goal : Milestones.ALL) {
            if (!ids.add(goal.key()) || goal.title().isBlank() || !goal.title().equals(goal.title("en-US"))
                    || !lessons.contains(goal.lesson())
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

        var catalogue = new KineticLanguageTests(test);
        var titles = new HashSet<String>();
        for (String lang : java.util.List.of("en-US", "es-ES", "fr-FR", "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN")) {
            var name = goal("page").title(lang);
            var speed = goal("quick").needs().getFirst().description(lang);
            catalogue.check(lang, speed);
            test.expect(titles.add(name) && !name.startsWith("journal.") && !speed.contains("{") && speed.contains("32")
                && Milestones.ALL.stream().allMatch(g -> !g.title(lang).isBlank() && !g.title(lang).startsWith("journal.")
                    && g.needs().stream().allMatch(n -> !n.description(lang).contains("{"))),
                "resolve localized journal titles, requirements and speed targets in " + lang + " · " + name + " · " + speed);
        }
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

    private int completions(PretendPlayer reader, String key) {
        var ref = reader.ref().getReference();
        var history = ref.getStore().getComponent(ref, ObjectivePlugin.get().getObjectiveHistoryComponentType());
        if (history == null) return 0;
        var id = MilestoneObjectives.id(goal(key));
        var data = history.getObjectiveHistoryMap().get(id);
        return data == null || !id.equals(data.getId()) || !"Kinetic".equals(data.getCategory())
            || data.getLastCompletionTimestamp() == null ? 0 : data.getTimesCompleted();
    }

    private void objectiveText(PretendPlayer reader, Goal goal) {
        var ref = reader.ref().getReference();
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        var plugin = ObjectivePlugin.get();
        for (var uuid : player.getPlayerConfigData().getActiveObjectiveUUIDs()) {
            var objective = plugin.getObjectiveDataStore().getObjective(uuid);
            if (objective == null || !objective.getObjectiveId().equals(MilestoneObjectives.id(goal))) continue;
            var packet = objective.toPacket();
            var parts = java.util.Arrays.stream(packet.tasks)
                .map(task -> task.taskDescriptionKey.messageId).toList();
            test.expect(("kinetic.journal.goal." + goal.key()).equals(packet.objectiveTitleKey.messageId)
                && ("kinetic.journal.chapter." + goal.chapter().name()).equals(packet.objectiveDescriptionKey.messageId)
                && parts.equals(java.util.List.of("kinetic.journal.carry", "kinetic.journal.place")),
                "native objective uses the goal, chapter and both different task labels · "
                    + packet.objectiveTitleKey.messageId + " · " + packet.objectiveDescriptionKey.messageId + " · " + parts);
            var encoded = com.hypixel.hytale.builtin.adventure.objectives.Objective.CODEC.encode(objective, new ExtraInfo());
            var loaded = com.hypixel.hytale.builtin.adventure.objectives.Objective.CODEC.decode(encoded, new ExtraInfo());
            test.expect(loaded.getObjectiveId().equals(objective.getObjectiveId()) && loaded.getCurrentTasks().length == 2
                && loaded.toPacket().tasks[0].currentCompletion == 2 && loaded.toPacket().tasks[1].currentCompletion == 0,
                "the native objective saves the partially met carry step independently of placement");
            return;
        }
        test.expect(false, "the selected objective should be active when checking its task labels");
    }

    static int progress(PretendPlayer reader, Goal goal) {
        var ref = reader.ref().getReference();
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        var service = ObjectivePlugin.get().getObjectiveDataStore();
        var ids = player.getPlayerConfigData().getActiveObjectiveUUIDs();
        if (ids != null) for (var uuid : ids) {
            var objective = service.getObjective(uuid);
            if (objective != null && objective.getObjectiveId().equals(MilestoneObjectives.id(goal))) {
                var packet = objective.toPacket();
                if (packet.tasks.length == goal.needs().size() && packet.tasks[0].taskDescriptionKey != null
                        && packet.tasks[0].completionNeeded == goal.needs().getFirst().amount())
                    return packet.tasks[0].currentCompletion;
            }
        }
        return -1;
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
        test.expect(completions(reader, "page") == 1 && completions(reader, "quick") == 0
            && !MilestoneObjectives.toggle(reader.ref(), goal("page")),
            "earned goals enter objective history once and cannot be restarted");
        int notifications = reader.milestones().size();
        book.quiet(true);
        test.expect(MilestoneObjectives.toggle(reader.ref(), goal("pattern")), "track a goal with two requirements");
        test.place(at.x, at.y, at.z, "air", Direction.UP);
        bar.setItemStackForSlot(slot, new ItemStack(CRAFTER, 2), false);
        var need = goal("pattern").needs().getFirst();
        test.later(4, () -> {
            test.expect(book.count(need) == 2 && !book.met(need), "inventory event remembers a partial crafter set");
            test.expect(progress(reader, goal("pattern")) == 2, "the objective packet carries the two verified crafters");
            objectiveText(reader, goal("pattern"));
            bar.removeItemStackFromSlot(slot, false);
            bar.setItemStackForSlot(next, new ItemStack(CRAFTER, 2), false);
        });
        test.later(8, () -> {
            test.expect(book.count(need) == 2, "moving the same crafters between slots grants no extra credit");
            bar.setItemStackForSlot(slot, new ItemStack(CRAFTER), false);
        });
        test.later(12, () -> {
            test.expect(book.met(need) && !book.earned(goal("pattern")), "three held crafters still need a placement");
            test.expect(progress(reader, goal("pattern")) == 3 && completions(reader, "pattern") == 0
                && MilestoneObjectives.toggle(reader.ref(), goal("cab")) && progress(reader, goal("pattern")) == -1
                && MilestoneObjectives.selected(reader.ref()) == goal("cab"),
                "switching a pin retires the old objective without completing it");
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
        test.later(31, () -> bar.setItemStackForSlot(next, new ItemStack("Kinetic_Train_Controls"), false));
        test.later(39, () -> {
            test.expect(book.earned(goal("cab")) && MilestoneObjectives.selected(reader.ref()) == null
                && completions(reader, "cab") == 1 && completions(reader, "pattern") == 0,
                "the tracked goal finishes once in native history even with journal alerts muted · earned "
                    + book.earned(goal("cab")) + " · pin " + MilestoneObjectives.selected(reader.ref())
                    + " · tracked " + progress(reader, goal("cab")) + " · history " + completions(reader, "cab")
                    + " · prior " + completions(reader, "pattern"));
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
