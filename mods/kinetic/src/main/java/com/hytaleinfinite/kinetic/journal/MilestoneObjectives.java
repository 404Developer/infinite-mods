package com.hytaleinfinite.kinetic.journal;

import com.hypixel.hytale.builtin.adventure.objectives.Objective;
import com.hypixel.hytale.builtin.adventure.objectives.ObjectivePlugin;
import com.hypixel.hytale.builtin.adventure.objectives.config.ObjectiveAsset;
import com.hypixel.hytale.builtin.adventure.objectives.config.completion.ObjectiveCompletionAsset;
import com.hypixel.hytale.builtin.adventure.objectives.config.task.CountObjectiveTaskAsset;
import com.hypixel.hytale.builtin.adventure.objectives.config.task.ObjectiveTaskAsset;
import com.hypixel.hytale.builtin.adventure.objectives.config.task.TaskSet;
import com.hypixel.hytale.builtin.adventure.objectives.historydata.ObjectiveHistoryData;
import com.hypixel.hytale.builtin.adventure.objectives.task.CountObjectiveTask;
import com.hypixel.hytale.builtin.adventure.objectives.transaction.TransactionRecord;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.journal.Milestones.Goal;
import com.hytaleinfinite.kinetic.journal.Milestones.Need;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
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

    private static boolean enabled() {
        return available && KineticSettings.current().milestones() && ObjectivePlugin.get().isEnabled();
    }

    /** Only consider objectives owned solely by this player. Do not edit a shared or unrelated quest. */
    private static List<Objective> active(Ref<EntityStore> ref, UUID owner) {
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        if (player == null) return List.of();
        var ids = player.getPlayerConfigData().getActiveObjectiveUUIDs();
        if (ids == null || ids.isEmpty()) return List.of();
        var store = ObjectivePlugin.get().getObjectiveDataStore();
        var found = new ArrayList<Objective>();
        for (var uuid : Set.copyOf(ids)) {
            var objective = store.getObjective(uuid);
            if (objective != null && !objective.isCompleted() && GOALS.containsKey(objective.getObjectiveId())
                    && objective.getPlayerUUIDs().equals(Set.of(owner))) found.add(objective);
        }
        return found;
    }

    @Nullable public static Goal selected(PlayerRef reader) {
        var ref = reader.getReference();
        if (!enabled() || ref == null || !ref.isValid() || !ref.getStore().isInThread()) return null;
        var pinned = active(ref, reader.getUuid());
        return pinned.isEmpty() ? null : GOALS.get(pinned.getFirst().getObjectiveId());
    }

    public static boolean toggle(PlayerRef reader, Goal goal) {
        var ref = reader.getReference();
        if (!enabled() || ref == null || !ref.isValid() || !ref.getStore().isInThread()
                || goal == null || GOALS.get(id(goal)) != goal) return false;
        var store = ref.getStore();
        if (store.getComponent(ref, PlayerRef.getComponentType()) != reader) return false;
        var journal = store.getComponent(ref, WorkshopJournal.type);
        if (journal == null || journal.earned(goal)) return false;
        var plugin = ObjectivePlugin.get();
        var owner = reader.getUuid();
        var pinned = active(ref, owner);
        for (var old : pinned) {
            if (old.getObjectiveId().equals(id(goal))) {
                plugin.cancelObjective(old.getObjectiveUUID(), store);
                return true;
            }
        }
        var world = store.getExternalData().getWorld();
        var objective = plugin.startObjective(id(goal), new HashSet<>(Set.of(owner)),
            world.getWorldConfig().getUuid(), null, store);
        if (objective == null) return false;
        for (var old : pinned) plugin.cancelObjective(old.getObjectiveUUID(), store);
        update(ref, objective, journal);
        return true;
    }

    private static void update(Ref<EntityStore> ref, Objective objective, WorkshopJournal book) {
        var goal = GOALS.get(objective.getObjectiveId());
        var tasks = objective.getCurrentTasks();
        if (goal == null || tasks == null || tasks.length != goal.needs().size()) return;
        for (int i = 0; i < tasks.length && !objective.isCompleted(); i++) {
            if (tasks[i] instanceof Task step && !step.isComplete()) {
                step.observe(ref, objective, book.count(goal.needs().get(i)));
            }
        }
    }

    static void sync(Ref<EntityStore> ref, WorkshopJournal book, List<Goal> earned, boolean arriving) {
        if (!enabled()) return;
        var store = ref.getStore();
        var reader = store.getComponent(ref, PlayerRef.getComponentType());
        if (reader == null) return;
        var owner = reader.getUuid();
        // The native task records its own completion on a later world callback. Remember which
        // goals it owns before updating, since completing the final task also untracks it.
        var tracked = active(ref, owner);
        for (var objective : tracked) update(ref, objective, book);
        // Earned even without tracking. Reconcile previous journal progress on login without starting
        // a quest, sending a reward or duplicating a completion that native tracking already recorded.
        if (earned.isEmpty() && !arriving) return;
        var history = store.ensureAndGetComponent(ref, ObjectivePlugin.get().getObjectiveHistoryComponentType())
            .getObjectiveHistoryMap();
        for (Goal goal : arriving ? Milestones.ALL : earned) {
            if (!book.earned(goal) || tracked.stream().anyMatch(o -> o.getObjectiveId().equals(id(goal)))) continue;
            history.computeIfAbsent(id(goal), key -> {
                var data = new ObjectiveHistoryData(key, CATEGORY);
                if (data.getTimesCompleted() == 0) data.completed(owner, new ObjectiveHistoryData(key, CATEGORY));
                return data;
            });
        }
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

        void observe(Ref<EntityStore> ref, Objective objective, int progress) {
            if (progress > count) setTaskCompletion(ref.getStore(), ref, progress, objective);
        }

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
