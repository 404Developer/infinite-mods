package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.modules.entity.player.ChunkTracker;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bson.BsonDocument;

/** Observe a second viewer's initial display and controls without touching the running machine. */
record InstrumentSnapshot(Set<String> visible, Set<String> controls, Map<String, String> labels) {
    static PlayerRef viewer() {
        return new PlayerRef(EntityStore.REGISTRY.newHolder(), UUID.randomUUID(), "Viewer", I18nModule.DEFAULT_LANGUAGE,
            null, new ChunkTracker());
    }

    static InstrumentSnapshot read(BlockScreen page) {
        var commands = new UICommandBuilder();
        var events = new UIEventBuilder();
        page.build(null, commands, events, null);
        Set<String> visible = new HashSet<>();
        Set<String> controls = new HashSet<>();
        Map<String, String> labels = new HashMap<>();
        PretendPlayer.see(commands.getCommands(), visible);
        for (var event : events.getEvents()) {
            controls.add(event.selector);
        }
        for (var command : commands.getCommands()) {
            if (command.selector != null && command.selector.endsWith(".Text")) {
                String field = command.selector.substring(0, command.selector.lastIndexOf('.'));
                labels.put(field, BsonDocument.parse(command.data).getString("0").getValue());
            }
        }
        return new InstrumentSnapshot(visible, controls, labels);
    }

    boolean header(boolean running) {
        var poses = visible.stream().filter(id -> id.matches("#Top(Idle|[1-9]|1[0-6])")).toList();
        return poses.size() == 1 && poses.contains("#TopIdle") != running;
    }

    boolean power() {
        return controls.stream().filter(s -> s.endsWith("Side")).count() == 6 && controls.contains("#Close")
            && !labels.getOrDefault("#Capacity", "").isBlank() && !labels.getOrDefault("#Status", "").isBlank();
    }
}
