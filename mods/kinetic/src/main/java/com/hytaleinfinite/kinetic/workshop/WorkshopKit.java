package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Field instruments, their supplies and their per-world player sessions. */
public final class WorkshopKit {
    public static final String GOGGLES = "Kinetic_Engineer_Goggles";
    public static final String HELMET = "Kinetic_Diving_Helmet";
    public static final String CLIPBOARD = "Kinetic_Work_Clipboard";
    public static final String CLOTH = "Kinetic_Polishing_Cloth";
    public static final String CARDBOARD_SWORD = "Kinetic_Cardboard_Sword";
    public static final String GRIP = "Kinetic_Extension_Grip";
    public static final String LENS = "Kinetic_Polished_Lens";

    private static ResourceType<EntityStore, Sessions> sessions;
    static ToolboxTracker boxes;

    private WorkshopKit() {}

    public static void setup(JavaPlugin plugin) {
        Backtank.setup(plugin);
        RoofPatina.setup(plugin);
        PotatoCannon.setup(plugin);
        ToolboxShortcuts.setup(plugin);
        var chunks = plugin.getChunkStoreRegistry();
        PlacedParcel.type = chunks.registerComponent(PlacedParcel.class, "KineticPlacedParcel", PlacedParcel.CODEC);
        PostedClipboard.type = chunks.registerComponent(PostedClipboard.class, "KineticPostedClipboard", PostedClipboard.CODEC);
        Toolbox.type = chunks.registerComponent(Toolbox.class, Toolbox.ID, Toolbox.CODEC);
        Toolbox.registerStorage();
        ToolboxLinks.type = plugin.getEntityStoreRegistry().registerComponent(ToolboxLinks.class, ToolboxLinks.ID, ToolboxLinks.CODEC);
        WorkshopPreferences.type = plugin.getEntityStoreRegistry().registerComponent(WorkshopPreferences.class,
            "KineticWorkshopPreferences", WorkshopPreferences.CODEC);
        sessions = plugin.getEntityStoreRegistry().registerResource(Sessions.class, Sessions::new);
        var interactions = plugin.getCodecRegistry(Interaction.CODEC);
        interactions.register("KineticBacktankUse", Backtank.Use.class, Backtank.Use.CODEC);
        interactions.register("KineticPlacedParcelUse", PlacedParcel.Use.class, PlacedParcel.Use.CODEC);
        interactions.register("KineticPostedUse", PostedClipboard.Use.class, PostedClipboard.Use.CODEC);
        interactions.register("KineticToolboxUse", ToolboxUse.class, ToolboxUse.CODEC);
        interactions.register("KineticWorkshopUse", WorkshopUse.class, WorkshopUse.CODEC);
        ItemLookup.registerComponent(Toolbox.type);
        com.hytaleinfinite.api.ui.BlockScreen.register(ToolboxPage.ID, ToolboxPage::open);
        WrenchInteraction.register(ToolboxUse::wrench);
        Inspector.register((world, x, y, z, lines) -> {
            var box = Toolbox.at(world, x, y, z);
            if (box != null) {
                box.inspect(lines);
            }
        });
    }

    public static void start() {
        SoundCaptions.start();
    }

    public static void systems(JavaPlugin plugin) {
        var caps = new CrewCaps();
        WorldTicks.register(caps::show);
        Backtank.start(plugin);
        var entities = plugin.getEntityStoreRegistry();
        entities.registerSystem(new DivingSuit());
        entities.registerSystem(new FilterWheel());
        entities.registerSystem(new ParcelDamage());
        entities.registerSystem(new ParcelDamage.Strike());
        entities.registerSystem(new GripUse.MainHand());
        entities.registerSystem(new GripUse.BeforeBlock());
        entities.registerSystem(new GripUse.AfterBlock());
        entities.registerSystem(new GripUse.BeforeCreature());
        entities.registerSystem(new GripUse.AfterCreature());
        var tracker = new ToolboxTracker();
        boxes = tracker;
        entities.registerSystem(tracker.new Placing());
        entities.registerSystem(tracker.new Taking());
        entities.registerSystem(new ToolboxTracker.Strike());
        var chunks = plugin.getChunkStoreRegistry();
        chunks.registerSystem(tracker);
        var parcels = new BlockTracker(PlacedParcel.type) {};
        chunks.registerSystem(parcels);
        com.hytaleinfinite.api.world.BlockPresets.register(PostedClipboard.ID, new PostedClipboard.Notes());
        PostedClipboard.tracker = new BlockTracker(PostedClipboard.type) {};
        chunks.registerSystem(PostedClipboard.tracker);
        chunks.registerSystem(new ScatterOnBreak<>(PlacedParcel.type, PlacedParcel::spill) {});
        chunks.registerSystem(new ScatterOnBreak<>(PostedClipboard.type, PostedClipboard::contents) {});
        WorldTicks.register(world -> {
            tracker.finish(world);
            ToolboxUse.animate(world, tracker);
            var visits = world.getEntityStore().getStore().getResource(sessions).players;
            for (var visit : visits.values()) {
                if (!visit.flights.isEmpty()) visit.flights.removeIf(flight -> flight.done(world));
                if (visit.remote != null && !visit.remote.current()) visit.remote = null;
                if (visit.chest != null && !visit.chest.current()) visit.chest = null;
            }
            int period = Math.max(1, world.getTps() / 4);
            if (world.getTick() % period == 0) {
                ParcelDamage.check(world, parcels.positions(world));
            }
            tickPlayers(world, world.getTick() % period == 0);
        });
    }

    /** Temporary interaction state. Supply choices are stored separately on the player. */
    public static final class Sessions implements Resource<EntityStore> {
        private final Map<Ref<EntityStore>, Session> players = new HashMap<>();

        @Override
        public Sessions clone() {
            return new Sessions();
        }
    }

    static final class Session {
        @Nullable ExtensionGrip.Open remote;
        @Nullable GripChest chest;
        @Nullable FilterWheel.Selection filter;
        final ToolboxUse.Selection selection = new ToolboxUse.Selection();
        long nextUse;
        long nextToolbox;
        long nextShot;
        long nextThrow;
        final ArrayList<ParcelFlight> flights = new ArrayList<>();
        long nextBreath;
        boolean jumping;
        @Nullable CardboardSuit disguise;
        @Nullable SoundCaptions captions;
        long lastSeen;
    }

    static Session session(ComponentAccessor<EntityStore> entities, Ref<EntityStore> ref) {
        return entities.getResource(sessions).players.computeIfAbsent(ref, ignored -> new Session());
    }

    private static void tickPlayers(World world, boolean instruments) {
        var store = world.getEntityStore().getStore();
        var active = store.getResource(sessions).players;
        long tick = world.getTick();
        for (var player : world.getPlayerRefs()) {
            var ref = live(world, player);
            if (ref == null) {
                continue;
            }
            var current = session(store, ref);
            current.lastSeen = tick;
            if (current.filter != null) {
                var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
                if (bar == null || !current.filter.current(world, ref, bar)) current.filter = null;
            }
            var links = store.getComponent(ref, ToolboxLinks.type);
            if (links != null) links.balance(world, ref);
            if (instruments && ref.isValid()) {
                Headgear.tick(world, ref, player, current);
                ToolStatusHud.refresh(ref, player, links == null ? 0 : links.marks(world, ref));
                SoundCaptions.refresh(world, ref, player, current);
            }
        }
        active.entrySet().removeIf(entry -> {
            var visit = entry.getValue();
            if (visit.lastSeen == tick) return false;
            if (visit.captions != null) visit.captions.detach(world, entry.getKey());
            if (visit.disguise != null && entry.getKey().isValid()) visit.disguise.restore(entry.getKey());
            return true;
        });
    }

    @Nullable
    public static Ref<EntityStore> live(World world, PlayerRef player) {
        var ref = player.getReference();
        var store = world.getEntityStore().getStore();
        return player.isValid() && ref != null && ref.isValid() && ref.getStore() == store
            && store.getComponent(ref, PlayerRef.getComponentType()) == player
            && store.getComponent(ref, Player.getComponentType()) != null
            && store.getComponent(ref, DeathComponent.getComponentType()) == null ? ref : null;
    }

    static boolean crouching(ComponentAccessor<EntityStore> entities, Ref<EntityStore> ref) {
        var motion = entities.getComponent(ref, MovementStatesComponent.getComponentType());
        var states = motion == null ? null : motion.getMovementStates();
        return states != null && states.crouching;
    }

    static boolean replace(ItemContainer items, short slot, ItemStack expected, ItemStack result) {
        return slot >= 0 && slot < items.getCapacity() && expected.equals(items.getItemStack(slot))
            && items.replaceItemStackInSlot(slot, expected, result).succeeded();
    }

    static void sound(World world, String name, double x, double y, double z) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_" + name, -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x, y, z, .8f, 1f, world.getEntityStore().getStore());
        }
    }

    static void particles(World world, String name, Vector3d at) {
        ParticleUtil.spawnParticleEffect("Kinetic_Workshop_" + name, at, world.getEntityStore().getStore());
    }
}
