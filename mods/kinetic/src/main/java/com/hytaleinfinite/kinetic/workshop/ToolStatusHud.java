package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.kinetic.KineticSettings;
import javax.annotation.Nonnull;

/** Slot numbers follow the native hotbar. This layer has no input bindings or inventory slots. */
final class ToolStatusHud extends CustomUIHud {
    private static final String KEY = "Infinite_Kinetic_Tools";
    private int links;
    private Air air;

    private record Air(int tenths, int capacity, int cost, String unit) {
        static final Air NONE = new Air(0, 0, 0, "");

        static Air read(Ref<EntityStore> ref) {
            var store = ref.getStore();
            var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            var tool = bar == null || bar.getActiveSlot() < 0 || bar.getActiveSlot() >= bar.getInventory().getCapacity()
                ? null : bar.getInventory().getItemStack(bar.getActiveSlot());
            if (Backtank.valid(tool)) return gauge(tool, 0, "");
            String id = ItemStack.isEmpty(tool) ? "" : tool.getItemId();
            boolean cannon = PotatoCannon.ID.equals(id);
            if (!cannon && !WorkshopKit.GRIP.equals(id)) {
                var off = store.getComponent(ref, InventoryComponent.Utility.getComponentType());
                if (off == null || off.getActiveSlot() < 0 || off.getActiveSlot() >= off.getInventory().getCapacity()) return NONE;
                var grip = off.getInventory().getItemStack(off.getActiveSlot());
                if (ItemStack.isEmpty(grip) || !WorkshopKit.GRIP.equals(grip.getItemId())) return NONE;
            }
            var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
            if (armor == null || armor.getInventory().getCapacity() <= Backtank.CHEST) return NONE;
            var tank = armor.getInventory().getItemStack(Backtank.CHEST);
            if (!Backtank.valid(tank) || tank.isBroken()) return NONE;
            var settings = KineticSettings.current();
            return cannon ? gauge(tank, settings.cannonAirTenths(), "shot") : gauge(tank, settings.gripAirTenths(), "use");
        }

        private static Air gauge(ItemStack tank, int cost, String unit) {
            return new Air(Backtank.tenths(tank), Headgear.capacity(tank) * 10, cost, unit);
        }

        private String label() {
            int n = cost > 0 ? tenths / cost : 0;
            String time = tenths / 600 + "m " + tenths / 10 % 60 + "s";
            return cost == 0 ? time : time + "  ·  " + n + " " + unit + (n == 1 ? "" : "s");
        }
    }

    private ToolStatusHud(PlayerRef viewer, int links, Air air) {
        super(viewer, KEY);
        this.links = links;
        this.air = air;
    }

    static void refresh(Ref<EntityStore> ref, PlayerRef viewer, int marks) {
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        if (player == null) return;
        var manager = player.getHudManager();
        var previous = manager.getCustomHud(KEY);
        var air = Air.read(ref);
        if (marks == 0 && air == Air.NONE || player.getPageManager().getCustomPage() != null) {
            if (previous instanceof ToolStatusHud) manager.removeCustomHud(viewer, KEY);
        } else if (previous == null) {
            manager.addCustomHud(viewer, new ToolStatusHud(viewer, marks, air));
        } else if (previous instanceof ToolStatusHud panel && (panel.links != marks || !panel.air.equals(air))) {
            var ui = new UICommandBuilder();
            int before = panel.links;
            panel.links = marks;
            var oldAir = panel.air;
            panel.air = air;
            panel.paint(ui, before, oldAir);
            panel.update(false, ui);
        }
    }

    @Override protected void build(@Nonnull UICommandBuilder ui) {
        ui.append("Hud/Infinite/Kinetic_Tools.ui");
        paint(ui, 0, null);
    }

    private void paint(UICommandBuilder ui, int before, Air oldAir) {
        if (oldAir == null || (links == 0) != (before == 0)) ui.set("#Links.Visible", links != 0);
        if (!air.equals(oldAir)) {
            ui.set("#Air.Visible", air != Air.NONE);
            ui.set("#AirValue.Text", air == Air.NONE ? "" : air.label());
            int bars = air.capacity == 0 ? 0 : Math.ceilDiv(12 * air.tenths, air.capacity);
            for (int i = 0; i < 12; i++) ui.set("#Air" + i + ".Visible", i < bars);
        }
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
