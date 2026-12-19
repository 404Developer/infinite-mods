package com.hytaleinfinite.kinetic.journal;

import com.hypixel.hytale.builtin.adventure.objectives.Objective;
import com.hypixel.hytale.builtin.adventure.objectives.ObjectivePlugin;
import com.hypixel.hytale.builtin.adventure.objectives.config.ObjectiveAsset;
import com.hypixel.hytale.builtin.adventure.objectives.config.completion.ObjectiveCompletionAsset;
import com.hypixel.hytale.builtin.adventure.objectives.config.task.CountObjectiveTaskAsset;
import com.hypixel.hytale.builtin.adventure.objectives.config.task.ObjectiveTaskAsset;
import com.hypixel.hytale.builtin.adventure.objectives.config.task.TaskSet;
import com.hypixel.hytale.builtin.adventure.objectives.task.CountObjectiveTask;
import com.hypixel.hytale.builtin.adventure.objectives.transaction.TransactionRecord;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.kinetic.journal.Milestones.Goal;
import com.hytaleinfinite.kinetic.journal.Milestones.Need;
import java.util.ArrayList;
import java.util.Map;
import java.util.stream.Collectors;

/** The journal owns evidence. Hytale's optional Objectives plugin owns tracking and objective history. */
public final class MilestoneObjectives {
    private MilestoneObjectives() {}
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String CATEGORY = "Kinetic";
    private static final Map<String, Goal> GOALS = Milestones.ALL.stream()
        .collect(Collectors.toUnmodifiableMap(MilestoneObjectives::id, goal -> goal));
    private static boolean registered;
    private static volatile boolean available;

    public static String id(Goal goal) { return "Kinetic_Milestone_" + goal.key(); }
    public static boolean available() { return available; }

    static void setup() {
        var objectives = ObjectivePlugin.get();
        if (objectives == null || objectives.isDisabled()) return;
        objectives.registerTask("KineticMilestone", Spec.class, Spec.CODEC, Task.class, Task.CODEC, Task::new);
        registered = true;
    }

    static void start() {
        if (!registered || !ObjectivePlugin.get().isEnabled()) return;
        var assets = new ArrayList<ObjectiveAsset>();
        for (Goal goal : Milestones.ALL) {
            var tasks = goal.needs().stream().map(Spec::new).toArray(ObjectiveTaskAsset[]::new);
            var chapter = "kinetic.journal.chapter." + goal.chapter().name();
            assets.add(new ObjectiveAsset(id(goal), CATEGORY, new TaskSet[]{new TaskSet(chapter, tasks)},
                new ObjectiveCompletionAsset[0], "kinetic.journal.goal." + goal.key(), chapter, false));
        }
        available = !ObjectiveAsset.getAssetStore().loadAssets("Infinite:Kinetic", assets).hasFailed();
        if (!available) LOG.atWarning().log("Could not load workshop objectives. The journal remains available.");
    }

    private static String description(Need need) {
        return "kinetic.journal." + switch (need.kind()) {
            case ACTION -> "action." + need.action().name();
            case CARRY -> "carry";
            case PLACE -> "place";
            case INSPECT -> need.amount() == 1 ? "inspect" : "speed";
        };
    }

    private static Message label(Need need) {
        var line = Message.translation(description(need));
        if (need.action() != null) return line;
        var item = Item.getAssetMap().getAsset(need.item());
        var name = switch (need.item()) {
            case "Kinetic_Toolbox_Brass" -> Message.translation("kinetic.journal.toolbox");
            case "Kinetic_Seat" -> Message.translation("kinetic.journal.seat");
            default -> item == null ? Message.raw(need.item()) : Message.translation(item.getTranslationKey());
        };
        return line.param("item", name).param("rpm", need.amount());
    }

    public static final class Spec extends CountObjectiveTaskAsset {
        public static final BuilderCodec<Spec> CODEC = BuilderCodec.builder(Spec.class, Spec::new, CountObjectiveTaskAsset.CODEC).build();
        private Spec() {}
        private Spec(Need need) { super(description(need), null, null, need.amount()); }
        @Override public TaskScope getTaskScope() { return TaskScope.PLAYER; }
    }

    public static final class Task extends CountObjectiveTask {
        public static final BuilderCodec<Task> CODEC = BuilderCodec.builder(Task.class, Task::new, CountObjectiveTask.CODEC).build();
        private Task() {}
        private Task(Spec spec, int set, int index) { super(spec, set, index); }

        @Override protected TransactionRecord[] setup0(Objective objective, World world, Store<EntityStore> store) {
            return new TransactionRecord[0];
        }

        @Override public com.hypixel.hytale.protocol.ObjectiveTask toPacket(Objective objective) {
            var packet = super.toPacket(objective);
            var goal = GOALS.get(objective.getObjectiveId());
            if (goal != null && taskIndex >= 0 && taskIndex < goal.needs().size())
                packet.taskDescriptionKey = label(goal.needs().get(taskIndex)).getFormattedMessage();
            return packet;
        }
    }
}
