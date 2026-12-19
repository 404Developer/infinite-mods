package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/** Slot numbers follow the native hotbar. This layer has no input bindings or inventory slots. */
final class ToolStatusHud extends CustomUIHud {
    private static final String KEY = "Infinite_Kinetic_Tools";
    private int links;

    private ToolStatusHud(PlayerRef viewer, int links) {
        super(viewer, KEY);
        this.links = links;
    }

    static void refresh(Ref<EntityStore> ref, PlayerRef viewer, int marks) {
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        if (player == null) return;
        var manager = player.getHudManager();
        var previous = manager.getCustomHud(KEY);
        if (marks == 0 || player.getPageManager().getCustomPage() != null) {
            if (previous instanceof ToolStatusHud) manager.removeCustomHud(viewer, KEY);
        } else if (previous == null) {
            manager.addCustomHud(viewer, new ToolStatusHud(viewer, marks));
        } else if (previous instanceof ToolStatusHud panel && panel.links != marks) {
            var ui = new UICommandBuilder();
            int before = panel.links;
            panel.links = marks;
            panel.paint(ui, before);
            panel.update(false, ui);
        }
    }

    @Override protected void build(@Nonnull UICommandBuilder ui) {
        ui.append("Hud/Infinite/Kinetic_Tools.ui");
        paint(ui, 0);
    }

    private void paint(UICommandBuilder ui, int before) {
        for (int i = 0; i < 9; i++) {
            int bit = 1 << i;
            if (((links ^ before) & (bit | bit << 9)) == 0) continue;
            boolean linked = (links & bit) != 0;
            boolean ready = (links & bit << 9) != 0;
            String slot = Integer.toString(i + 1);
            ui.set("#Ready" + slot + ".Text", linked && ready ? slot : "");
            ui.set("#Away" + slot + ".Text", linked && !ready ? slot : "");
        }
    }
}
