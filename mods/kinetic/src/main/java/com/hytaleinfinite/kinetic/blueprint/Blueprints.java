package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.ui.BlueprintPage;
import java.util.List;
import org.joml.Vector3i;

/** Registration and shared controls for drawing and building. */
public final class Blueprints {
    private Blueprints() {}

    public static void setup(KineticPlugin plugin) {
        BlueprintArchive.setup(plugin.getDataDirectory());
        plugin.getCodecRegistry(Interaction.CODEC).register("KineticDraftingTable", DraftingTable.Use.class, DraftingTable.Use.CODEC);
        com.hytaleinfinite.api.ui.BlockScreen.register(DraftingTable.ITEM, DraftingTable::open);
        SurveyTasks.type = plugin.getEntityStoreRegistry().registerResource(SurveyTasks.class, SurveyTasks::new);
        StorageLayers.type = plugin.getEntityStoreRegistry().registerResource(StorageLayers.class, StorageLayers::new);
        plugin.getEntityStoreRegistry().registerSystem(new StorageLayers.Observe());
        plugin.getEntityStoreRegistry().registerSystem(new SurveyBox.Wheel());
        BlueprintGhosts.type = plugin.getEntityStoreRegistry().registerResource(BlueprintGhosts.class, BlueprintGhosts::new);
        LiveMirror.type = plugin.getEntityStoreRegistry().registerResource(LiveMirror.class, LiveMirror::new);
        plugin.getEntityStoreRegistry().registerSystem(new LiveMirror.Observe());
        plugin.getEntityStoreRegistry().registerSystem(new LiveMirror.ObserveBreak());
        CraftingPlan.type = plugin.getChunkStoreRegistry().registerComponent(
            CraftingPlan.class, "KineticCraftingPlan", CraftingPlan.CODEC);
        plugin.getCodecRegistry(Interaction.CODEC)
            .register("KineticCraftingPlanUse", CraftingPlan.Use.class, CraftingPlan.Use.CODEC);
        BlueprintStation.type = plugin.getChunkStoreRegistry().registerComponent(
            BlueprintStation.class, BlueprintStation.ID, BlueprintStation.CODEC);
        var plans = new IdleStock<>(CraftingPlan.type) {
            @Override protected boolean idle(World world, long pos, CraftingPlan plan) {
                return plan.nextCraft() <= world.getTick() && plan.revision() == 0;
            }
        };
        plans.register(CraftingPlan.ID);
        var stations = new IdleStock<>(BlueprintStation.type) {
            @Override protected boolean idle(World world, long pos, BlueprintStation station) {
                return station.idle(world) && !LiveMirror.busy(world, station);
            }
        };
        stations.register(BlueprintStation.PRINTER);
        stations.register(BlueprintStation.MIRROR);
        plugin.getCodecRegistry(Interaction.CODEC)
            .register(SurveyInteraction.ID, SurveyInteraction.class, SurveyInteraction.CODEC);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, BlueprintPage.class, BlueprintPage.ID, BlueprintPage::open);
        ItemLookup.registerComponent(BlueprintStation.type);
        Inspector.register(Blueprints::inspect);
        WrenchInteraction.register(Blueprints::wrench);
        for (String id : List.of(BlueprintStation.PRINTER, BlueprintStation.MIRROR)) {
            SignalInputs.register(id);
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                var station = BlueprintStation.at(world, x, y, z);
                if (station == null) return null;
                return switch (kind) {
                    case ITEMS -> SignalReadings.inventory(station.inventory());
                    case ACTIVITY -> new SignalReadings.Reading(kind, station.working() ? 1 : 0, 1);
                    default -> null;
                };
            });
        }
    }

    public static void start(KineticPlugin plugin) {
        CraftingPlan.start(plugin);
        var stations = new BlockTracker(BlueprintStation.type) {};
        plugin.getChunkStoreRegistry().registerSystem(stations);
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(BlueprintStation.type, BlueprintStation::contents) {});
        var projections = new com.hytaleinfinite.api.item.ItemDisplays();
        WorldTicks.register(world -> {
            world.getEntityStore().getStore().getResource(SurveyTasks.type).tick(world);
            world.getEntityStore().getStore().getResource(StorageLayers.type).tick(world);
            world.getEntityStore().getStore().getResource(LiveMirror.type).tick(world);
            var showing = new it.unimi.dsi.fastutil.longs.LongArrayList();
            for (long pos : stations.positions(world)) {
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                var station = BlueprintStation.at(world, x, y, z);
                if (station == null) continue;
                station.tick(world, x, y, z);
                if (station.display(world, projections, pos)) showing.add(pos);
            }
            projections.keep(world, showing.toLongArray());
            world.getEntityStore().getStore().getResource(BlueprintGhosts.type).finish(world);
        });
    }

    private static boolean wrench(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> ref, Vector3i at) {
        var station = BlueprintStation.at(world, at.x, at.y, at.z);
        if (station == null) return false;
        var player = buffer.getComponent(ref, PlayerRef.getComponentType());
        if (player == null) return false;
        if (station.running()) {
            player.sendMessage(Message.translation("kinetic.blueprint.busy"));
            return true;
        }
        var motion = buffer.getComponent(ref, MovementStatesComponent.getComponentType());
        boolean mirror = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        station.click(world, at.x, at.y, at.z, player, mirror ? "Mirror" : "Rotate");
        player.sendMessage(Message.translation("kinetic.blueprint.adjusted")
            .param("transform", station.transform()).param("offset", station.offset()));
        return true;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var station = BlueprintStation.at(world, x, y, z);
        if (station == null) return;
        lines.add(station.status());
        lines.add(station.transform() + " · " + station.offset());
        if (station.total() > 0) {
            lines.add(station.dimensions() + " · " + station.progress() + " / " + station.total() + " blocks");
            for (var row : station.materials()) {
                int shortage = row.needed() - row.available();
                if (shortage > 0) lines.add("Need " + Format.items(new ItemStack(row.item(), shortage)));
            }
        }
        if (station.symmetry()) lines.add("Link for live building · Offset sets the centre");
        lines.add("Recipe board · Save a craft and repeat from inventory");
        lines.add("Wrench to rotate · Crouch to mirror");
    }
}
