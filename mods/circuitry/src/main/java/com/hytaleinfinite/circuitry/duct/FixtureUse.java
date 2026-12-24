package com.hytaleinfinite.circuitry.duct;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.IndustrialDoors;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.FieldContacts;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.duct.IndustrialDucts.*;

public final class FixtureUse extends BlockInteraction {
    public static final String ID = "Circuitry_FixturesUse";
    public static final BuilderCodec<FixtureUse> CODEC = BuilderCodec
        .builder(FixtureUse.class, FixtureUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Operate an industrial station, rising door or duct fan.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        return operate(world, buffer, context.getEntity(), block, false);
    }

    static boolean wrench(World w, CommandBuffer<EntityStore> buffer, Ref<EntityStore> actor, Vector3i block) {
        return operate(w, buffer, actor, block, true);
    }

    public static boolean operate(World w, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor,
                                  Vector3i block, boolean wrench) {
        if (!w.isInThread() || actor == null || !actor.isValid() || actor.getStore().getExternalData().getWorld() != w) {
            return false;
        }
        var p = Blocks.origin(w, block.x, block.y, block.z);
        String kind = id(w, p);
        if (!IndustrialDoors.DOOR.equals(kind) && !ControlStation.ID.equals(kind)
                && !FAN.equals(kind) && !(wrench && duct(kind))) return false;
        var player = entities.getComponent(actor, PlayerRef.getComponentType());
        var body = entities.getComponent(actor, TransformComponent.getComponentType());
        if (player == null || body == null || body.getPosition().distanceSquared(block.x + .5, block.y + .5, block.z + .5) > 64
                || !awake(w, p)) return false;
        var states = entities.getComponent(actor, MovementStatesComponent.getComponentType());
        boolean crouch = states != null && states.getMovementStates() != null && states.getMovementStates().crouching;
        String key;
        if (IndustrialDoors.DOOR.equals(kind)) {
            key = IndustrialDoors.operate(w, p, player.getUuid(), wrench, crouch);
        } else if (ControlStation.ID.equals(kind)) {
            key = ControlStation.adjust(w, p, player.getUuid(), wrench, crouch);
        } else {
            Direction face = Direction.UP;
            if (FRAME.equals(kind)) {
                var hit = BlockHit.of(w, entities, actor, block);
                if (hit == null) return false;
                face = hit.face();
            }
            key = adjust(w, p, face, wrench, crouch);
        }
        if (key == null) return false;
        if (ControlStation.ID.equals(kind) && !"denied".equals(key) && !"unavailable".equals(key)) {
            int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Circuitry_Transmission_Link", -1);
            if (sound >= 0) SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX,
                block.x + .5, block.y + .5, block.z + .5, entities);
        }
        player.sendMessage(Message.translation("circuitry.industrial." + key));
        return true;
    }

    private static boolean duct(String id) {
        return FRAME.equals(id) || SECTION.equals(id) || COVER.equals(id) || FAN.equals(id);
    }

    /** Local +Y always faces away from the supporting face, including ceilings. */
    static final class Mount extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Mount() { super(PlaceBlockEvent.class); }

        @Override @Nonnull
        public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) return;
            var stack = event.getItemInHand();
            var pos = event.getTargetBlock();
            if (stack == null || pos == null || !duct(stack.getBlockKey()) && !ControlStation.ID.equals(stack.getBlockKey())) return;
            var w = store.getExternalData().getWorld();
            if (FieldContacts.placing(event)) return;
            var hit = KineticPlacement.clicked(w, buffer, chunk.getReferenceTo(index), pos);
            Direction support = hit == null ? null : Direction.of(hit.x - pos.x, hit.y - pos.y, hit.z - pos.z);
            if (support != null) event.setRotation(ModulePlacement.rotation(support));
        }
    }
}
