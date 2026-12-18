package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hytaleinfinite.kinetic.blueprint.CraftingPlan;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.signal.SignalReadings;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Pick the mounted face or the observer's only adjacent measurement. Crouching keeps manual facing. */
public final class InstrumentPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    InstrumentPlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(new SystemDependency<>(Order.AFTER, KineticPlacement.class));
    }

    @Override
    public Query<EntityStore> getQuery() {
        return PlayerRef.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        var item = event.getItemInHand();
        Vector3i at = event.getTargetBlock();
        if (event.isCancelled() || KineticPlacement.planned(event)
                || !event.getChunkGrid().isMainChunkGrid() || item == null || at == null) {
            return;
        }
        String key = item.getBlockKey();
        if (Instruments.LINK.equals(key)) {
            var world = store.getExternalData().getWorld();
            var clicked = KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), at);
            if (clicked != null) {
                Radio.spectrum(world).pairing.placing(chunk.getComponent(index, PlayerRef.getComponentType()), world, event, at,
                    Direction.of(clicked.x - at.x, clicked.y - at.y, clicked.z - at.z));
            }
            return;
        }
        if (!Instruments.WIRELESS.equals(key) && !Instruments.isBell(key) && !Instruments.TUBE.equals(key) && !Instruments.BOARD.equals(key)
            && !Instruments.OBSERVER.equals(key) && !Instruments.SIGN.equals(key) && !Instruments.PLACARD.equals(key)
            && !CraftingPlan.ID.equals(key)) return;
        var movement = chunk.getComponent(index, MovementStatesComponent.getComponentType());
        var states = movement == null ? null : movement.getMovementStates();
        if (states != null && states.crouching) return;

        var world = store.getExternalData().getWorld();
        var hit = KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), at);
        Direction outward = hit == null ? null : Direction.of(at.x - hit.x, at.y - hit.y, at.z - hit.z);
        RotationTuple rotation = align(world, at, key, outward, event.getRotation());
        if (rotation != null) event.setRotation(rotation);
    }

    @Nullable
    public static RotationTuple align(World world, Vector3i at, String key, @Nullable Direction outward,
                                      @Nullable RotationTuple intended) {
        if (Instruments.TUBE.equals(key) || Instruments.BOARD.equals(key)) {
            // The tube has a ceiling pin, a foot and a rear wall terminal. Keep its lettering upright.
            for (Direction side : Direction.ALL) {
                if (Instruments.TUBE.equals(key) && side.dy != 0) continue;
                int x = at.x + side.dx, y = at.y + side.dy, z = at.z + side.dz;
                if (!key.equals(Instruments.block(world, x, y, z))) continue;
                Direction normal = Instruments.front(world, x, y, z);
                if (side.axis() != normal.axis() && normal.dy == 0) return Blocks.rotation(world, x, y, z);
            }
            if (outward == null || outward.dy != 0 || !Instruments.TUBE.equals(key)) return intended;
            for (var turn : RotationTuple.VALUES) {
                if (Direction.of(Blocks.rotate(turn, 0, 1, 0)) == Direction.UP
                    && Direction.of(Blocks.rotate(turn, 0, 0, 1)) == outward) return turn;
            }
            return intended;
        }
        boolean observer = Instruments.OBSERVER.equals(key);
        if (observer) {
            Direction only = null;
            for (Direction side : Direction.values()) {
                if (SignalReadings.read(world, at.x + side.dx, at.y + side.dy, at.z + side.dz,
                        SignalReadings.Kind.AUTO) == null) continue;
                if (outward == side.opposite()) {
                    only = outward;
                    break;
                }
                if (only != null) {
                    only = null; // Multiple candidates. Keep the face the player chose.
                    break;
                }
                only = side.opposite();
            }
            if (only != null) outward = only;
        }
        if (outward == null) return null;

        Direction front = intended == null ? null : Direction.of(Blocks.rotate(intended, 0, 0, 1));
        RotationTuple fallback = null;
        for (var turn : RotationTuple.VALUES) {
            Direction up = Direction.of(Blocks.rotate(turn, 0, 1, 0));
            Direction nose = Direction.of(Blocks.rotate(turn, 0, 0, 1));
            boolean panel = Instruments.SIGN.equals(key) || Instruments.PLACARD.equals(key) || CraftingPlan.ID.equals(key);
            if ((observer || panel ? nose : up) != outward) continue;
            if (panel) {
                if (outward.dy == 0 && up == Direction.UP || outward.dy != 0 && up == front) return turn;
                if (fallback == null) fallback = turn;
                continue;
            }
            if (observer ? up == Direction.UP : nose == front) return turn;
            if (fallback == null || !observer && nose == Direction.UP) fallback = turn;
        }
        return fallback;
    }
}
