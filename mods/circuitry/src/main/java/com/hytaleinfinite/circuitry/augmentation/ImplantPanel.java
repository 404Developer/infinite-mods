package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.circuitry.accelerator.RiftTransit;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** A personal, station-independent view of the wearer's fitted switches, passives and printed chips. */
final class ImplantPanel extends BlockScreen {
    private final Ref<EntityStore> actor;
    private final AugmentProfile profile;
    private final List<String> passive = new ArrayList<>();
    private final Map<String, Implant> actions = new HashMap<>();
    private final Map<String, Boolean> displayed = new HashMap<>();
    private Feeder.Diet displayedDiet;
    private final int fitted;
    private long last = -1;
    private boolean finished;
    private String hint = "Combine keeps your other size switches on. The main switch selects one size.";

    static void setup(JavaPlugin plugin) {
        plugin.getEventRegistry().registerGlobal(PlayerInputActionEvent.Started.class, event -> {
            if (!"Circuitry_Implants".equals(event.getActionId())) return;
            var ref = event.getPlayerRef();
            var player = event.getPlayerRefComponent();
            if (ref == null || !ref.isValid() || player == null) return;
            var world = ref.getStore().getExternalData().getWorld();
            world.execute(() -> {
                if (ref.equals(ChargeStations.live(world, player))) open(world, player);
            });
        });
    }

    static boolean open(World world, PlayerRef player) {
        var actor = ChargeStations.live(world, player);
        if (actor == null || !RiftTransit.available(actor)) return false;
        var profile = Augmentations.profile(player);
        if (profile == null || profile.count() == 0) return false;
        var store = actor.getStore();
        var wearer = store.getComponent(actor, Player.getComponentType());
        wearer.getPageManager().openCustomPage(actor, store, new ImplantPanel(world, player, actor, profile));
        return true;
    }

    private ImplantPanel(World world, PlayerRef player, Ref<EntityStore> actor, AugmentProfile profile) {
        super(player, world, new Vector3i(), "Pages/Infinite/Circuitry_Implants.ui");
        this.actor = actor;
        this.profile = profile;
        this.fitted = profile.count();
        int i = 0;
        for (var design : Implant.values()) {
            if (!profile.has(design)) continue;
            if (!design.switchable) {
                passive.add(design.title);
                continue;
            }
            actions.put("Switch" + ++i, design);
            if (AugmentProfile.size(design) || design == Implant.FEED) actions.put("Combine" + i, design);
        }
        for (var chip : Augment.values()) if (profile.fitted(chip)) passive.add(chip.title() + " · chip");
        if (actions.isEmpty()) hint = "Your fitted upgrades work automatically.";
    }

    @Override protected boolean isThere() {
        return !finished && actor.equals(ChargeStations.live(world, playerRef)) && RiftTransit.available(actor, this)
            && profile == Augmentations.profile(playerRef) && profile.count() == fitted;
    }

    @Override protected Collection<String> buttons() { return actions.keySet(); }
    @Override protected boolean requiresCurrentView(@Nonnull String button) { return true; }

    @Override protected void click(@Nonnull String button) {
        var design = actions.get(button);
        boolean combine = button.startsWith("Combine");
        if (design == null || !profile.has(design) || last == world.getTick()
                || !Boolean.valueOf(profile.active(design)).equals(displayed.get(button))) return;
        if (combine && design == Implant.FEED) {
            if (displayedDiet != Feeder.Diet.of(profile)) return;
            last = world.getTick();
            displayedDiet.cycle(profile);
            hint = "Feeder · " + Feeder.Diet.of(profile).label;
            return;
        }
        if (combine && profile.active(design)) return;
        last = world.getTick();
        var before = profile.motion.gate;
        hint = ImplantEffects.toggle(world, playerRef, design, combine);
        if (design == Implant.GATE && before == null && profile.motion.gate != null) {
            playerRef.sendMessage(Message.raw(hint));
            finished = true;
        }
    }

    @Override protected void show(@Nonnull View view) {
        view.text("#Count", fitted + " fitted");
        view.text("#Hint", hint);
        displayedDiet = Feeder.Diet.of(profile);
        for (var item : actions.entrySet()) {
            var name = item.getKey();
            var design = item.getValue();
            boolean active = profile.active(design);
            displayed.put(name, active);
            if (name.startsWith("Combine")) {
                view.visible("#" + name, design == Implant.FEED || !active);
                if (design == Implant.FEED) view.text("#" + name + " #Action", "Diet");
                continue;
            }
            String key = "#" + name;
            String state = design == Implant.GATE ? "Open" : active ? "On" : "Off";
            view.visible(key, true);
            view.visible(key + " #Active", active && design != Implant.GATE);
            view.text(key + " #Caption", design.title + " · " + state);
            view.text("#Detail" + name.substring(6), design == Implant.FEED ? displayedDiet.label : design.effect);
        }
        for (int i = 0; i < passive.size(); i++) view.text("#Passive" + (i + 1), passive.get(i));
        if (passive.isEmpty()) view.text("#Passive1", "None fitted");
        if (actions.isEmpty()) view.text("#Detail1", "No switches fitted");
    }
}
