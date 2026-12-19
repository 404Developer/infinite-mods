package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.BeltChange;
import com.hytaleinfinite.kinetic.gadgets.PrinterEdit;
import com.hytaleinfinite.kinetic.logistics.SupplyCrate;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.workshop.ControlNotes;
import java.util.List;
import org.joml.Vector3i;

/** Every stroke rechecks the site and accounts for its own materials and powder. */
final class BlueprintPlacement {
    private BlueprintPlacement() {}

    static void sound(World world, int x, int y, int z) {
        sound(world, x, y, z, "SFX_Kinetic_Blueprint");
    }

    static void sound(World world, int x, int y, int z, String name) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault(name, -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + .5, y + .5, z + .5, world.getEntityStore().getStore());
        }
    }

    enum Step {
        LAUNCH(false), PLACED(false), WAITING(true), OPERATOR(true), FUEL(true), OCCUPIED(true), DENIED(false), CHANGED(false), BLOCKED(false), SETTINGS(false);

        final boolean retry;
        Step(boolean retry) { this.retry = retry; }

        String reason(BlueprintPlan.Cell cell, Vector3i at) {
            String reason = switch (this) {
                case WAITING -> "Need " + Format.items(new ItemStack(cell.material(), 1));
                case OPERATOR -> "Waiting for the operator";
                case FUEL -> "Need Boom Powder in Supply";
                case OCCUPIED -> "Stand clear of " + BlueprintPreview.coordinates(at);
                case DENIED -> "Refused at " + BlueprintPreview.coordinates(at);
                case CHANGED -> "Site changed · Preview again";
                case BLOCKED -> "Blocked at " + BlueprintPreview.coordinates(at);
                case LAUNCH -> "In flight";
                case PLACED -> "Printing";
                case SETTINGS -> "Check settings at " + BlueprintPreview.coordinates(at);
            };
            return reason.length() <= 42 ? reason : reason.substring(0, 41) + "…";
        }
    }

    private static ItemPort supply(BlueprintStation station, World world, int x, int y, int z,
                                   Predicate<ItemStack> accepts) {
        ItemPort tray = ContainerPort.of(station.inventory());
        if (offers(tray, accepts)) return tray;
        if (!station.pull()) return null;
        for (var face : Direction.ALL) {
            int bx = x + face.dx, by = y + face.dy, bz = z + face.dz;
            if (!BlueprintPlan.loaded(world, bx, by, bz)) continue;
            var port = ItemLookup.find(world, bx, by, bz, face.opposite());
            if (port != null && port.storageBase(Blocks.base(world, bx, by, bz)) != BlockPos.pack(x, y, z)
                && offers(port, accepts)) return port;
        }
        return null;
    }

    private static boolean offers(ItemPort port, Predicate<ItemStack> accepts) {
        return port.canExtract() && !ItemStack.isEmpty(port.extract(1, accepts, true));
    }

    static boolean creative(World world, BlueprintPreview job) {
        var player = BlueprintPreview.owner(world, job.viewer);
        return player != null && player.getStore().getComponent(player, Player.getComponentType()).getGameMode() == GameMode.Creative;
    }

    /** A neighboring crate supplies the drawing directly, without changing its sample or exporting an item. */
    static boolean crate(World world, int x, int y, int z) {
        for (var face : Direction.ALL) {
            int bx = x + face.dx, by = y + face.dy, bz = z + face.dz;
            if (BlueprintPlan.loaded(world, bx, by, bz) && SupplyCrate.at(world, bx, by, bz) != null) {
                return SupplyCrate.enabled(world);
            }
        }
        return false;
    }

    private static boolean free(World world, BlueprintPreview job, int x, int y, int z) {
        return creative(world, job) || crate(world, x, y, z);
    }

    /** Either a single block or one complete connector. Use the same payment and refund path for both. */
    private record Placement(BlueprintPlan.Cell cell, Vector3i at, PrinterEdit block, BeltChange belt) {
        static Placement prepare(World world, BlueprintPlan.Cell cell, Vector3i at, boolean replace, boolean dismantle) {
            if (cell.mount()) return new Placement(cell, at, null, null);
            if (cell.connector()) return new Placement(cell, at, null, cell.belt().prepare(world, at));
            return new Placement(cell, at, PrinterEdit.prepare(world, BlockPos.pack(at.x, at.y, at.z),
                cell.item(), cell.rotation(), replace, dismantle), null);
        }

        boolean allowed(World world) {
            if (cell.mount()) return PlanDisplays.clear(world, cell, at, false);
            if (cell.connector()) return belt != null && belt.equals(cell.belt().prepare(world, at));
            return block != null && block.allowed(world)
                && (cell.water() || BlueprintMaterials.supported(world, BlockPos.pack(at.x, at.y, at.z), cell.item(), cell.rotation()));
        }

        boolean pourAllowed(World world, BlueprintPreview job) {
            return !cell.water() || job.authorization != null && PlanWater.allowed(world, job.authorization.builder(), at);
        }

        boolean permit(World world, Ref<EntityStore> player, ItemStack sheet, ItemStack unit) {
            if (cell.mount()) return BlueprintPlacement.permit(world, player, unit, at, cell);
            if (cell.connector()) return PlanBelts.permit(world, player, unit, belt);
            return block.permitBreak(world, player, sheet) && player.isValid() && block.allowed(world)
                && BlueprintPlacement.permit(world, player, unit, at, cell);
        }

        boolean write(World world, int x, int y, int z, boolean free) {
            if (cell.mount()) return PlanDisplays.mount(world, cell, at);
            return cell.connector() ? belt.apply(world) : block.write(world, x, y, z, free);
        }
    }

    /** Review each proposed cell with its actual item, orientation and any existing material. */
    static boolean review(World world, BlueprintPreview job, int index, Ref<EntityStore> actor, ItemStack sheet) {
        var at = job.target(index);
        if (!BlueprintPlan.loaded(world, at.x, at.y, at.z) || job.matches(world, index, at)
                || job.ignore(world, index, at) || !job.unchanged(world, index, at)) return false;
        var cell = job.layout.cells().get(index);
        // PrintOrder reviews each segment of a connector against the same per-tick budget.
        if (cell.connector()) return false;
        if (cell.mount()) {
            if (!PlanDisplays.clear(world, cell, at, true)) return false;
        } else {
            var block = Placement.prepare(world, cell, at, job.replacement(world, index, at), job.dismantle).block();
            if (block == null || !block.allowed(world) || !block.permitBreak(world, actor, sheet)
                    || !actor.isValid() || !block.allowed(world)) return false;
        }
        var unit = new ItemStack(cell.placementItem());
        var event = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(at), cell.rotation());
        try {
            return permit(actor, unit, at, cell, event);
        } finally {
            // Observers which bind a machine after a successful placement must ignore this probe.
            event.setCancelled(true);
        }
    }

    static Step place(BlueprintStation station, BlueprintPreview job, World world, int x, int y, int z,
                      int index, Vector3i target, boolean launch) {
        var cell = job.layout.cells().get(index);
        long pos = BlockPos.pack(target.x, target.y, target.z);
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return Step.DENIED;
        if (BlockMotion.occupied(world, pos)) return Step.OCCUPIED;
        if (!job.unchanged(world, index, target)) return Step.CHANGED;
        var edit = Placement.prepare(world, cell, target, job.replacement(world, index, target), job.dismantle);
        if (!edit.allowed(world)) return Step.BLOCKED;
        var player = BlueprintPreview.owner(world, job.viewer);
        if (player == null && (job.authorization == null || !job.authorization.approved(index))) return Step.OPERATOR;
        boolean free = free(world, job, x, y, z);
        if (!free && supply(station, world, x, y, z, cell::pays) == null) return Step.WAITING;
        int rate = free ? 0 : KineticSettings.current().printerPlacementsPerPowder();
        boolean reload = rate > 0 && station.shots() == 0;
        if (reload && supply(station, world, x, y, z, BlueprintStation::powder) == null) return Step.FUEL;

        if (launch) return Step.LAUNCH;

        // Reacquire the port after both permission checks. An event listener may move inventory,
        // remove the machine, revise the layout or redirect the requested block.
        var sheet = station.inventory().getItemStack((short) 0);
        var unit = new ItemStack(cell.placementItem());
        if (player != null && !edit.permit(world, player, sheet, unit)) return Step.DENIED;
        if (BlueprintStation.at(world, x, y, z) != station || !station.stillPrinting(job)
                || !java.util.Objects.equals(player, BlueprintPreview.owner(world, job.viewer)) || free != free(world, job, x, y, z)
                || SignalInputs.level(world, x, y, z) != 0 || !edit.allowed(world)) return Step.CHANGED;
        // An output-only supply cannot take a refund. Check live claims before withdrawing,
        // even when the operator is offline, then recheck after any inventory callbacks.
        if (!edit.pourAllowed(world, job)) return Step.DENIED;
        ItemPort source = free ? null : supply(station, world, x, y, z, cell::pays);
        if (source == null && !free) return Step.WAITING;
        ItemStack paid = source == null ? null : source.extract(1, cell::pays, false);
        if (!free && ItemStack.isEmpty(paid)) return Step.WAITING;
        boolean attempted = false, placed = false;
        ItemPort hopper = null;
        ItemStack cartridge = null;
        try {
            if (!free && (paid.getQuantity() != 1 || !cell.pays(paid))) return Step.WAITING;
            if (reload) {
                hopper = supply(station, world, x, y, z, BlueprintStation::powder);
                if (hopper == null) return Step.FUEL;
                cartridge = hopper.extract(1, BlueprintStation::powder, false);
                if (!BlueprintStation.powder(cartridge) || cartridge.getQuantity() != 1) return Step.FUEL;
            }
            if (BlueprintStation.at(world, x, y, z) != station || !station.stillPrinting(job)
                    || free != free(world, job, x, y, z) || !edit.allowed(world)
                    || !java.util.Objects.equals(player, BlueprintPreview.owner(world, job.viewer)) || SignalInputs.level(world, x, y, z) != 0)
                return Step.CHANGED;
            if (!edit.pourAllowed(world, job)) return Step.DENIED;
            attempted = true;
            placed = edit.write(world, x, y, z, free);
            if (!placed) return Step.BLOCKED;
            if (cell.water() && !free) {
                var empty = PlanWater.remainder(paid);
                if (BlueprintStation.at(world, x, y, z) != station || ContainerPort.of(station.inventory()).insert(empty, false) != 1)
                    refund(world, station, x, y, z, source, empty);
            }
            if (player == null && !cell.water()) job.authorization.installed(world, cell.item(), target);
            if (rate > 0) {
                station.fired(reload ? rate : 0);
                BlockEntities.markChanged(world, x, y, z);
            }
            return restore(world, cell, target);
        } finally {
            if (!placed && (!attempted || !job.matches(world, index, target))) {
                refund(world, station, x, y, z, hopper, cartridge);
                refund(world, station, x, y, z, source, paid);
            }
        }
    }

    private static boolean permit(World world, Ref<EntityStore> player, ItemStack unit, Vector3i target, BlueprintPlan.Cell cell) {
        var event = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(target), cell.rotation());
        return permit(player, unit, target, cell, event);
    }

    private static boolean permit(Ref<EntityStore> player, ItemStack unit, Vector3i target,
                                  BlueprintPlan.Cell cell, PlaceBlockEvent event) {
        if (cell.water() && !PlanWater.consult(player.getStore().getExternalData().getWorld(), player, target, unit))
            return false;
        if (PlanWires.face(cell)) {
            com.hytaleinfinite.api.signal.WireFaces.planned(event, () -> LiveMirror.generated(player, event));
        } else LiveMirror.generated(player, event);
        return !event.isCancelled() && target.equals(event.getTargetBlock()) && cell.rotation().equals(event.getRotation())
            && unit.equals(event.getItemInHand());
    }

    private static Step restore(World world, BlueprintPlan.Cell cell, Vector3i target) {
        if (cell.mount() || cell.settings().isEmpty()) return Step.PLACED;
        boolean restored = CraftingPlan.ID.equals(cell.item()) ? CraftingPlan.restore(world, target, cell.settings())
            : ControlNotes.restore(world, target, cell.item(), cell.settings());
        return restored ? Step.PLACED : Step.SETTINGS;
    }

    /** A direct creative placement must still pass the site and event checks for every cell. */
    static Step direct(World world, BlueprintPreview job, int index, Vector3i at, ItemStack sheet, BooleanSupplier active) {
        if (!creative(world, job) || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return Step.DENIED;
        var player = BlueprintPreview.owner(world, job.viewer);
        if (player == null) return Step.CHANGED;
        if (!job.unchanged(world, index, at)) return Step.CHANGED;
        return direct(world, player, job.layout.cells().get(index), at, sheet, job.replacement(world, index, at), true,
            () -> active.getAsBoolean()
            && player.equals(BlueprintPreview.owner(world, job.viewer)) && creative(world, job));
    }

    static Step mobile(World world, @javax.annotation.Nullable Ref<EntityStore> player, BlueprintPlan.Cell cell, Vector3i at, ItemStack sheet,
                       boolean replace, BooleanSupplier active) {
        return direct(world, player, cell, at, sheet, replace, false, active);
    }

    private static Step direct(World world, @javax.annotation.Nullable Ref<EntityStore> player, BlueprintPlan.Cell cell, Vector3i at,
                               ItemStack sheet, boolean replace, boolean creative, BooleanSupplier active) {
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return Step.DENIED;
        if (!BlueprintPlan.loaded(world, at.x, at.y, at.z)) return Step.CHANGED;
        var pos = BlockPos.pack(at.x, at.y, at.z);
        if (BlockMotion.occupied(world, pos)) return Step.OCCUPIED;
        var edit = Placement.prepare(world, cell, at, replace, false);
        if (!edit.allowed(world)) return Step.BLOCKED;
        var unit = new ItemStack(cell.placementItem());
        if (player != null && !edit.permit(world, player, sheet, unit)) return Step.DENIED;
        if (!active.getAsBoolean() || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
            || BlockMotion.occupied(world, pos) || !edit.allowed(world)) return Step.CHANGED;
        return edit.write(world, at.x, at.y, at.z, creative) ? restore(world, cell, at) : Step.BLOCKED;
    }

    /** Clearing a previewed air cell uses one shot and the same live approval as replacing a solid block. */
    static Step clear(BlueprintStation station, BlueprintPreview job, World world, int x, int y, int z, PrinterEdit edit) {
        var actor = BlueprintPreview.owner(world, job.viewer);
        if (!edit.allowed(world)) return Step.CHANGED;
        if (actor == null && (job.authorization == null || job.air == null
                || !job.authorization.removal(job.air.cleared))) return Step.OPERATOR;
        boolean free = free(world, job, x, y, z);
        int rate = free ? 0 : KineticSettings.current().printerPlacementsPerPowder();
        boolean reload = rate > 0 && station.shots() == 0;
        if (reload && supply(station, world, x, y, z, BlueprintStation::powder) == null) return Step.FUEL;
        if (actor != null && !edit.permitBreak(world, actor, station.inventory().getItemStack((short) 0))) return Step.DENIED;
        var target = edit.position();
        BooleanSupplier current = () -> BlueprintStation.at(world, x, y, z) == station && station.stillPrinting(job)
            && java.util.Objects.equals(actor, BlueprintPreview.owner(world, job.viewer)) && free == free(world, job, x, y, z)
            && SignalInputs.level(world, x, y, z) == 0 && edit.allowed(world)
            && Fluids.fluid(world, target.x, target.y, target.z) == null;
        if (!current.getAsBoolean()) return Step.CHANGED;
        ItemPort hopper = null;
        ItemStack cartridge = null;
        boolean cleared = false;
        try {
            if (reload) {
                hopper = supply(station, world, x, y, z, BlueprintStation::powder);
                if (hopper == null) return Step.FUEL;
                cartridge = hopper.extract(1, BlueprintStation::powder, false);
                if (!BlueprintStation.powder(cartridge) || cartridge.getQuantity() != 1) return Step.FUEL;
                if (!current.getAsBoolean()) return Step.CHANGED;
            }
            cleared = edit.write(world, x, y, z, free);
            if (!cleared) return Step.BLOCKED;
            if (rate > 0) {
                station.fired(reload ? rate : 0);
                BlockEntities.markChanged(world, x, y, z);
            }
            return Step.PLACED;
        } finally {
            if (!cleared) refund(world, station, x, y, z, hopper, cartridge);
        }
    }

    private static void refund(World world, BlueprintStation station, int x, int y, int z, ItemPort port, ItemStack item) {
        if (ItemStack.isEmpty(item)) return;
        int given = port != null && port.canInsert() && BlueprintStation.at(world, x, y, z) == station
            ? port.insert(item, false) : 0;
        if (given < item.getQuantity()) DroppedItems.scatter(world, x, y, z,
            List.of(item.withQuantity(item.getQuantity() - given)));
    }
}
