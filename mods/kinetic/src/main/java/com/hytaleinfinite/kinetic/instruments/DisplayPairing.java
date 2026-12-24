package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A short-lived destination choice for the next successful link placement in this world. */
public final class DisplayPairing {
    private record Mark(long target, long expires) {}
    private record Attempt(PlaceBlockEvent event, long pos, @Nullable Mark mark, Direction source, long tick) {}
    private final Map<UUID, Mark> selections = new HashMap<>();
    private final Map<UUID, Attempt> placements = new HashMap<>();

    private static boolean display(World world, long pos) {
        String id = Instruments.block(world, x(pos), y(pos), z(pos));
        return Instruments.BOARD.equals(id) || Instruments.TUBE.equals(id) || Instruments.SIGN.equals(id)
            || com.hytaleinfinite.kinetic.workshop.PostedClipboard.ID.equals(id);
    }

    public static boolean select(World world, PlayerRef viewer, Vector3i at, boolean clear) {
        var ref = viewer.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return false;
        var held = InventoryComponent.getItemInHand(ref.getStore(), ref);
        var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        long pos = pack(at.x, at.y, at.z);
        if (transform == null || transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) > 144
            || ItemStack.isEmpty(held) || !Instruments.LINK.equals(held.getItemId()) || !display(world, pos)) return false;
        var pair = Radio.spectrum(world).pairing;
        pair.placements.remove(viewer.getUuid());
        if (clear) pair.selections.remove(viewer.getUuid());
        else pair.selections.put(viewer.getUuid(), new Mark(pos, world.getTick() + 180L * world.getTps()));
        viewer.sendMessage(Message.raw(clear ? "Display choice cleared" : "Display " + BlockPos.toString(pos)
            + " · Place a link on the source within " + KineticSettings.current().displayRange() + " blocks"));
        return true;
    }

    void placing(PlayerRef player, World world, PlaceBlockEvent event, Vector3i at, @Nullable Direction source) {
        if (source == null || !Blocks.isClear(Blocks.type(world, at.x, at.y, at.z))) return;
        long pos = pack(at.x, at.y, at.z);
        var id = player.getUuid();
        var mark = selections.get(id);
        if (mark != null && mark.expires < world.getTick()) {
            selections.remove(id);
            mark = null;
        }
        if (mark != null && (!Radio.withinDisplayRange(pos, mark.target) || !display(world, mark.target))) {
            event.setCancelled(true);
            Blocks.resend(world, at.x, at.y, at.z);
            player.sendMessage(Message.raw("Place within " + KineticSettings.current().displayRange() + " blocks of a loaded display · Crouch + F on a display to clear"));
            return;
        }
        placements.put(id, new Attempt(event, pos, mark, source, world.getTick()));
    }

    boolean pending(long pos, long now) {
        for (var attempt : placements.values()) {
            if (attempt.mark != null && attempt.mark.target == pos && !attempt.event.isCancelled()
                && now <= attempt.tick + 2) return true;
        }
        return false;
    }

    void tick(World world) {
        long now = world.getTick();
        if (now % 60 == 0 && !selections.isEmpty()) selections.values().removeIf(mark -> mark.expires < now);
        if (placements.isEmpty()) return;
        var pending = placements.entrySet().iterator();
        while (pending.hasNext()) {
            var entry = pending.next();
            var attempt = entry.getValue();
            var target = attempt.event.getTargetBlock();
            long pos = attempt.pos;
            if (attempt.event.isCancelled() || now > attempt.tick + 2 || target == null
                || pos != pack(target.x, target.y, target.z) || selections.get(entry.getKey()) != attempt.mark) {
                pending.remove();
                continue;
            }
            var link = Instrument.at(world, x(pos), y(pos), z(pos));
            if (link == null || !Instruments.LINK.equals(Instruments.block(world, x(pos), y(pos), z(pos)))) continue;
            var front = Instruments.front(world, x(pos), y(pos), z(pos));
            for (var port : Instrument.Port.values()) {
                if (port.side(front) == attempt.source) link.port = port;
            }
            if (attempt.mark != null) {
                if (link.mode == Instrument.Mode.PLUGIN) link.clearPublication();
                link.destination = attempt.mark.target;
                selections.remove(entry.getKey());
            }
            BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
            pending.remove();
        }
    }
}
