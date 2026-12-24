package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.circuitry.mining.QuarryGround;
import java.util.List;
import org.joml.Vector3i;

/** Native permission events for every affected model cell, shaft contact and cut limb. */
public final class FieldContacts {
    private record Placement(PlaceBlockEvent event, boolean anchor, List<Runnable> installed) {}
    private static final ScopedValue<Placement> PLACING = ScopedValue.newInstance();
    private static final ScopedValue<BreakBlockEvent> CROWN = ScopedValue.newInstance();

    private FieldContacts() {}

    /** A machine supplies its own item, so no player hotbar can be charged by a storage listener. */
    public static boolean placing(PlaceBlockEvent event) {
        return PLACING.isBound() && PLACING.get().event == event;
    }

    /** A veto, changed claim or failed placement must discard the entire installation, including its owner. */
    public static void afterPlacement(World world, PlaceBlockEvent event, Runnable action) {
        if (!placing(event)) world.execute(action);
        else if (PLACING.get().anchor) PLACING.get().installed.add(action);
    }

    /** A whole Archive operation also consults every generated crown cell under its own claim. */
    public static boolean withdrawingCrown(BreakBlockEvent event) {
        return CROWN.isBound() && CROWN.get() == event;
    }

    static boolean needed(FieldMachine machine) {
        // Old or unbound heads still use the world rules and machine policies. Do not invent an owner.
        return machine.builder != null;
    }

    static boolean approved(World world, FieldMachine machine, FieldWork.Job job, List<Runnable> installed) {
        boolean place = machine.kind() == FieldMachine.Kind.PLACER;
        boolean cutter = machine.kind() == FieldMachine.Kind.CUTTER;
        boolean grow = machine.kind() == FieldMachine.Kind.FERTILIZER;
        var owner = machine.builder;
        String name = place ? "Block Placer" : cutter ? "Tree Cutter" : grow ? "Fertilizer" : "Block Breaker";
        return MachineActor.consult(world, owner, name, actor -> {
            var ref = actor.getReference();
            var at = job.at();
            if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return false;
            if (job.mount() != null) {
                var hand = place ? job.offered() : new ItemStack(FieldMachines.BREAKER);
                for (var pad : job.mount().supports()) {
                    if (!pad.unchanged(world) || !MachineActor.use(world, ref, pad.pos(), InteractionType.Use, hand)) return false;
                }
            }
            if (grow) {
                var tool = ItemStack.isEmpty(job.offered()) ? new ItemStack(FieldMachines.FERTILIZER) : job.offered();
                if (!MachineActor.use(world, ref, at.pos(), InteractionType.Use, tool)) return false;
                for (var space : job.footprint()) {
                    if (!space.unchanged(world) || !MachineActor.use(world, ref, space.pos(), InteractionType.Use, tool)) return false;
                }
            } else if (place) {
                if (PLACING.isBound() || job.mount() == null) return false;
                var turn = job.mount().turn();
                for (var part : job.footprint()) {
                    if (!ref.isValid() || ref != actor.getReference() || !part.unchanged(world)) return false;
                    boolean primary = part.pos() == at.pos();
                    var offered = !primary && FieldSeeds.SPORES.equals(job.change()) ? new ItemStack(FieldSeeds.RED) : job.offered();
                    if (!placeAllowed(world, ref, offered, part, turn, primary, installed)) return false;
                }
            } else {
                var tool = new ItemStack(cutter ? FieldMachines.CUTTER : FieldMachines.BREAKER);
                if (!breakAllowed(world, ref, tool, at)) return false;
                for (var part : cutter ? job.drops() : job.footprint()) {
                    if (part.pos() != at.pos() && !breakAllowed(world, ref, tool, part,
                            part.source() != null && MachineFixtures.crown(world, at.pos(), part.pos()))) return false;
                }
            }
            return ref.isValid() && ref == actor.getReference() && owner.equals(machine.builder);
        });
    }

    static boolean placeAllowed(World world, Ref<EntityStore> ref, ItemStack offered, FieldWork.Cell part,
                                RotationTuple turn, boolean primary, List<Runnable> installed) {
        if (PLACING.isBound() || !ref.isValid() || !part.unchanged(world)) return false;
        var grid = world.getChunkStore();
        var cell = new Vector3i(part.x(), part.y(), part.z());
        var event = new PlaceBlockEvent(grid, offered, new Vector3i(cell), turn);
        var placement = new Placement(event, primary, installed);
        ScopedValue.where(PLACING, placement).run(() ->
            KeepEnergy.preview(event, () -> KineticPlacement.planned(ref, event)));
        return !event.isCancelled() && grid == event.getChunkGrid() && turn.equals(event.getRotation())
            && cell.equals(event.getTargetBlock()) && offered.equals(event.getItemInHand());
    }

    static boolean breakAllowed(World world, Ref<EntityStore> ref, ItemStack tool, FieldWork.Cell at) {
        return breakAllowed(world, ref, tool, at, false);
    }

    static boolean breakAllowed(World world, Ref<EntityStore> ref, ItemStack tool, FieldWork.Cell at, boolean crown) {
        if (!ref.isValid() || !at.unchanged(world)) return false;
        var grid = world.getChunkStore();
        var pos = new Vector3i(at.x(), at.y(), at.z());
        var event = new BreakBlockEvent(grid, tool, new Vector3i(pos), at.block());
        return QuarryGround.checkBreak(world, at.pos(), () -> {
            if (crown) ScopedValue.where(CROWN, event).run(() -> BlockBreaks.consult(ref, event));
            else BlockBreaks.consult(ref, event);
            return !event.isCancelled() && grid == event.getChunkGrid() && pos.equals(event.getTargetBlock())
                && event.getBlockType() == at.block() && tool.equals(event.getItemInHand());
        });
    }
}
