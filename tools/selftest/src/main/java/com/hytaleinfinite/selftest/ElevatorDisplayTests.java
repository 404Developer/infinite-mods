package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.DrawType;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

/** One world-thread snapshot of the actual props in a shaft, independent of the pulley's counters. */
final class ElevatorDisplayTests {
    private static final String PLATFORM = "Kinetic_Sliding_Elevator_Platform";
    private static final String CONTROLS = "Kinetic_Sliding_Elevator_Controls";
    private static final double EPS = 1e-5;

    /** Include the three old quarter-height state names used in existing saves. */
    static void shapes(SelfTest test) {
        for (String id : List.of(Elevators.CONTROLS, Elevators.PLATFORM)) {
            var block = BlockType.getAssetMap().getAsset(id);
            var bad = new ArrayList<String>();
            for (int i = 1; i <= 32; i++) {
                String name = i == 32 ? "Sliding" : i % 8 == 0 ? "Sliding" + i / 8 : "SlidingStep" + i;
                var state = block == null ? null : block.getBlockForState(name);
                var shape = state == null ? null : BlockBoundingBoxes.getAssetMap().getAsset(state.getHitboxTypeIndex());
                var box = shape == null ? null : shape.get(RotationTuple.NONE_INDEX).getBoundingBox();
                if (box == null || state.getMaterial() != BlockMaterial.Solid || state.getDrawType() != DrawType.Empty
                        || !box.min.equals(new Vector3d(), EPS) || !box.max.equals(new Vector3d(1, i / 32.0, 1), EPS)) {
                    bad.add(name);
                }
            }
            test.expect(bad.isEmpty(), id + " has 32 solid, invisible support heights. Wrong states " + bad);
        }
        for (String id : List.of("Kinetic_Elevator_Post", "Kinetic_Elevator_Girder", "Kinetic_Elevator_Anchor")) {
            var block = BlockType.getAssetMap().getAsset(id);
            var hidden = block == null ? null : block.getBlockForState("Sliding");
            test.expect(hidden != null && block.getDrawType() != DrawType.Empty && hidden.getDrawType() == DrawType.Empty
                    && block.getMaterial() == BlockMaterial.Solid && hidden.getMaterial() == BlockMaterial.Solid
                    && hidden.getHitboxTypeIndex() == block.getHitboxTypeIndex()
                    && hidden.getInteractionHitboxTypeIndex() == block.getInteractionHitboxTypeIndex(),
                id + " preserves both collision and selection when its moving model replaces the block");
        }
    }

    private record Prop(String id, Ref<EntityStore> ref, Vector3d at, float scale) {}

    private final int x, z;
    private final List<Prop> panels = new ArrayList<>(9);
    private final List<Prop> ends = new ArrayList<>(1);
    private final List<Prop> anchors = new ArrayList<>(1);
    private final List<Prop> slings = new ArrayList<>(1);
    private boolean footing;

    ElevatorDisplayTests(World world, int x, int y, int z) {
        this.x = x;
        this.z = z;
        Query<EntityStore> props = Query.and(ItemComponent.getComponentType(), TransformComponent.getComponentType(),
            PreventPickup.getComponentType(), EntityScaleComponent.getComponentType(), EntityStore.REGISTRY.getNonSerializedComponentType());
        world.getEntityStore().getStore().forEachChunk(props, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var at = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                if (at.y < y || at.y > y + 12 || Math.abs(at.x - x - .5) > 2 || Math.abs(at.z - z - .5) > 2) {
                    continue;
                }
                String id = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack().getItemId();
                if ("Kinetic_Elevator_Footing".equals(id)) footing = true;
                var group = switch (id) {
                    case PLATFORM, CONTROLS, CONTROLS + "_On", CONTROLS + "_Up", CONTROLS + "_Down" -> panels;
                    case "Kinetic_Elevator_Cable_End" -> ends;
                    case "Kinetic_Sliding_Elevator_Anchor" -> anchors;
                    case "Kinetic_Sliding_Elevator_Sling", "Kinetic_Sliding_Elevator_Sling_Wide" -> slings;
                    default -> null;
                };
                if (group != null) {
                    float scale = chunk.getComponent(i, EntityScaleComponent.getComponentType()).getScale();
                    group.add(new Prop(id, chunk.getReferenceTo(i), new Vector3d(at), scale));
                }
            }
        });
    }

    private boolean centered(List<Prop> group, double height) {
        return group.size() == 1 && group.getFirst().scale == 2
            && group.getFirst().at.equals(new Vector3d(x + .5, height, z + .5), EPS);
    }

    private List<Prop> column(List<Prop> group) {
        return group.stream().filter(p -> Math.abs(p.at.x - x - .5) < EPS && Math.abs(p.at.z - z - .5) < EPS).toList();
    }

    /** Nearby helper ropes can occupy the same search area. Check each endpoint independently. */
    boolean cable(double feet, boolean anchored) {
        return centered(column(ends), feet + (anchored ? 2.5 : .5)) && column(slings).isEmpty()
            && (anchored ? centered(column(anchors), feet + 2.5) : column(anchors).isEmpty());
    }

    /** A glued roof hides its solid anchor and draws exactly one moving copy until docking. */
    boolean roof(double feet, boolean inTransit) {
        return centered(ends, feet + 2.5) && slings.isEmpty()
            && (inTransit ? centered(anchors, feet + 2.5) : anchors.isEmpty());
    }

    boolean openDeck(double feet) {
        return centered(ends, feet + 2.5) && centered(anchors, feet + 2.5)
            && centered(slings, feet + 1) && slings.getFirst().id.equals("Kinetic_Sliding_Elevator_Sling_Wide");
    }

    boolean floor(double feet, boolean up) {
        return floor(feet, up ? "_Up" : "_Down");
    }

    private boolean floor(double feet, String lamp) {
        int mask = 0;
        for (var panel : panels) {
            int dx = (int) Math.floor(panel.at.x) - x;
            int dz = (int) Math.floor(panel.at.z) - z;
            String expected = dx == 0 && dz == 0 ? CONTROLS + lamp : PLATFORM;
            if (Math.abs(dx) > 1 || Math.abs(dz) > 1 || !panel.id.equals(expected) || panel.scale != 2
                    || !panel.at.equals(new Vector3d(x + dx + .5, feet - .5, z + dz + .5), EPS)) {
                return false;
            }
            mask |= 1 << (dx + dz * 3 + 4);
        }
        return panels.size() == 9 && mask == 511;
    }

    boolean hasFooting() {
        return footing;
    }

    boolean parked(double feet) {
        return !footing && floor(feet, "_On");
    }

    /** One continuous set of panels through departure, a brake, cell boundaries and arrival. */
    static final class Travel {
        private final java.util.Map<Integer, Ref<EntityStore>> bySlot = new java.util.HashMap<>();
        private Ref<EntityStore> controls;
        private int networkId = -1;
        private double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;

        boolean track(ElevatorDisplayTests view, PretendPlayer player) {
            for (var panel : view.panels) {
                int dx = (int) Math.floor(panel.at.x) - view.x;
                int dz = (int) Math.floor(panel.at.z) - view.z;
                var previous = bySlot.putIfAbsent(4 + dx + 3 * dz, panel.ref);
                if (previous != null && !previous.equals(panel.ref)) return false;
            }
            for (var panel : view.panels) {
                if (panel.id.equals(PLATFORM)) continue;
                if (controls != null && !controls.equals(panel.ref)) return false;
                controls = panel.ref;
                var id = controls.getStore().getComponent(controls, NetworkId.getComponentType());
                if (id == null) return networkId == -1;
                if (networkId != -1 && networkId != id.getId()) return false;
                networkId = id.getId();
                var shown = player.item(networkId);
                var at = player.position(networkId);
                if (shown != null && shown.item != null && panel.id.equals(shown.item.itemId) && at != null) {
                    low = Math.min(low, at.y);
                    high = Math.max(high, at.y);
                }
                return true;
            }
            return false;
        }

        void check(SelfTest test) {
            test.expect(high - low > 1 && controls != null && controls.isValid() && bySlot.size() == 9
                    && bySlot.values().stream().allMatch(Ref::isValid),
                "viewer follows the same nine panels including " + networkId + " from " + low + " to " + high + " through docking");
        }
    }
}
