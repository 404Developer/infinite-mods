package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.LinkedHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** One survey per builder. Rotate large selections through a shared world-thread budget. */
final class SurveyTasks implements Resource<EntityStore> {
    static ResourceType<EntityStore, SurveyTasks> type;
    private record Task(SurveyScan scan, BooleanSupplier current, Consumer<BlueprintPlan.Survey> finish) {}
    private final LinkedHashMap<PlayerRef, Task> active = new LinkedHashMap<>();

    @Override public SurveyTasks clone() { return new SurveyTasks(); }

    static boolean begin(World world, PlayerRef player, SurveyScan scan, BooleanSupplier current,
                         Consumer<BlueprintPlan.Survey> finish) {
        var tasks = world.getEntityStore().getStore().getResource(type).active;
        var previous = tasks.get(player);
        if (previous != null && previous.current.getAsBoolean()) return false;
        tasks.put(player, new Task(scan, current, finish));
        return true;
    }

    void tick(World world) {
        // Check every hand even if its turn has not arrived. Swapping away cancels the selection.
        active.entrySet().removeIf(e -> BlueprintPreview.owner(world, e.getKey()) == null || !e.getValue().current.getAsBoolean());
        var entry = active.pollFirstEntry();
        if (entry == null) return;
        var task = entry.getValue();
        var result = task.scan.advance(world);
        if (result == null) active.put(entry.getKey(), task);
        else if (task.current.getAsBoolean()) task.finish.accept(result);
    }
}
