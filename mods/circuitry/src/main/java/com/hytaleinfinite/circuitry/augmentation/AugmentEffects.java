package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.Opacity;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.energy.SolarPanels;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Short, server-side pulses. Unequipping a chip leaves no modifiers or scheduled actions behind. */
final class AugmentEffects {
    private AugmentEffects() {}

    static void tick(World world) {
        int second = Math.max(1, world.getTps());
        for (var player : world.getPlayerRefs()) {
            long phase = world.getTick() + player.getUuid().hashCode();
            boolean pulse = phase % second == 0;
            boolean sense = phase % Math.max(1, second / 5) == 0;
            if (!sense && !pulse) {
                continue;
            }
            var ref = ChargeStations.live(world, player);
            var profile = ref == null ? null : Augmentations.profile(player);
            if (profile == null || profile.count() == 0) {
                continue;
            }
            var store = ref.getStore();
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null || transform.isSectionLoadPending()
                    || store.getComponent(ref, Teleport.getComponentType()) != null
                    || store.getComponent(ref, PendingTeleport.getComponentType()) != null) {
                continue;
            }
            var feet = transform.getPosition();
            if (!feet.isFinite() || Blocks.sectionRef(world, (int) Math.floor(feet.x), (int) Math.floor(feet.y),
                    (int) Math.floor(feet.z)) == null) {
                continue;
            }
            if (sense) {
                var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
                boolean crouch = motion != null && motion.getMovementStates() != null
                    && motion.getMovementStates().crouching;
                if (crouch && !profile.scanning && (world.getTick() >= profile.nextScan
                        || profile.nextScan - world.getTick() > 2L * second)) {
                    profile.nextScan = world.getTick() + 2L * second;
                    if (profile.fitted(Augment.PROSPECTOR)) {
                        prospect(world, player, feet);
                    }
                    if (profile.fitted(Augment.SURVEYOR)) {
                        survey(world, player, ref, feet);
                    }
                }
                profile.scanning = crouch;
                boolean attractor = profile.active(Implant.PULL);
                if (!crouch && (profile.fitted(Augment.MAGNET) || attractor)) {
                    attract(world, player, feet, attractor ? TargetUtil.getLook(ref, store).getPosition() : null);
                }
            }
            if (pulse) {
                var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
                if (hotbar != null) {
                    power(world, ref, profile, feet, hotbar);
                }
            }
        }
    }

    private static void prospect(World world, PlayerRef player, Vector3d feet) {
        int x = (int) Math.floor(feet.x), y = (int) Math.floor(feet.y), z = (int) Math.floor(feet.z);
        int best = 26;
        Message reading = Message.translation("circuitry.augmentation.noOre");
        for (int dy = -5; dy <= 5; dy++) {
            for (int dx = -5; dx <= 5; dx++) {
                for (int dz = -5; dz <= 5; dz++) {
                    int distance = dx * dx + dy * dy + dz * dz;
                    if (distance >= best) {
                        continue;
                    }
                    var block = Blocks.type(world, x + dx, y + dy, z + dz);
                    if (block == null || !OreDisplay.ore(block.getId())) {
                        continue;
                    }
                    best = distance;
                    var item = block.getItem();
                    String name = item == null ? block.getId().replace('_', ' ') : Format.name(item, player.getLanguage());
                    reading = Message.translation("circuitry.augmentation.ore").param("ore", name)
                        .param("x", x + dx).param("y", y + dy).param("z", z + dz);
                }
            }
        }
        player.sendMessage(reading);
    }

    private static void survey(World world, PlayerRef player, Ref<EntityStore> ref, Vector3d feet) {
        var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
        if (head == null) {
            return;
        }
        var step = new Vector3d(head.getDirection()).normalize(.125);
        if (!step.isFinite()) {
            return;
        }
        var point = new Vector3d(feet).add(0, 1.35, 0);
        for (int i = 0; i < 64; i++) {
            point.add(step);
            int x = (int) Math.floor(point.x), y = (int) Math.floor(point.y), z = (int) Math.floor(point.z);
            var block = Blocks.type(world, x, y, z);
            if (block == null) {
                break;
            }
            if (!Blocks.isClear(block)) {
                var lines = Inspector.inspect(world, x, y, z);
                if (!lines.isEmpty()) {
                    player.sendMessage(Message.translation("circuitry.augmentation.reading")
                        .param("reading", String.join(" · ", lines.subList(0, Math.min(4, lines.size())))));
                    return;
                }
                break;
            }
        }
        // A paired Prospector already gave feedback when the player crouched.
        if (!Augmentations.fitted(player, Augment.PROSPECTOR)) {
            player.sendMessage(Message.translation("circuitry.augmentation.noReading"));
        }
    }

    /** Gently draw loose stacks within reach. Only the native pickup system can add them to inventory. */
    private static void attract(World world, PlayerRef player, Vector3d feet, @Nullable Vector3d eye) {
        var store = world.getEntityStore().getStore();
        var center = new Vector3d(feet).add(0, .6, 0);
        // The printed chip keeps its spherical reach. Attractor covers the full box around the eyes.
        var search = eye == null ? center : eye;
        if (!search.isFinite()) return;
        int budget = 12;
        for (var drop : DroppedItems.within(world, new Vector3d(search).sub(8, 8, 8), new Vector3d(search).add(8, 8, 8))) {
            var item = store.getComponent(drop, ItemComponent.getComponentType());
            var body = store.getComponent(drop, TransformComponent.getComponentType());
            if (body == null || item == null || !item.canPickUp() || ItemStack.isEmpty(item.getItemStack())
                    || store.getComponent(drop, PickupItemComponent.getComponentType()) != null) {
                continue;
            }
            var at = body.getPosition();
            double distance = center.distance(at);
            if (!Double.isFinite(distance) || distance <= .9 || eye == null && distance > 8) continue;
            if (closest(world, player, at, distance) && visible(world, at, center, distance)) {
                body.setPosition(new Vector3d(at).lerp(center, .65 / distance));
                if (--budget == 0) break;
            }
        }
    }

    private static boolean closest(World world, PlayerRef player, Vector3d at, double distance) {
        for (var other : world.getPlayerRefs()) {
            if (other == player) {
                continue;
            }
            var ref = ChargeStations.live(world, other);
            var body = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (body != null) {
                var pos = body.getPosition();
                if (at.distanceSquared(pos.x, pos.y + .6, pos.z) <= distance * distance) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean visible(World world, Vector3d at, Vector3d center, double distance) {
        int steps = (int) Math.ceil(distance * 8);
        var point = new Vector3d();
        for (int step = 0; step <= steps; step++) {
            point.set(at).lerp(center, (double) step / steps);
            if (!Blocks.isClear(Blocks.type(world, (int) Math.floor(point.x),
                    (int) Math.floor(point.y), (int) Math.floor(point.z)))) {
                return false;
            }
        }
        return true;
    }

    private static void power(World world, Ref<EntityStore> ref, AugmentProfile profile,
                              Vector3d feet, InventoryComponent.Hotbar hotbar) {
        var bar = hotbar.getInventory();
        if (profile.fitted(Augment.CONDUIT) && SolarPanels.daylight(world) && exposed(world, feet)) {
            for (short i = 0; i < bar.getCapacity(); i++) {
                var stack = bar.getItemStack(i);
                if (Equipment.of(stack) == Equipment.BANK && !Equipment.alternate(stack)
                        && Equipment.energy(stack) < Equipment.BANK.capacity()) {
                    Equipment.replace(bar, i, stack, Equipment.charged(stack, Equipment.energy(stack) + 64));
                    break;
                }
            }
        }
        if (profile.fitted(Augment.RESERVE)) {
            var stats = ref.getStore().getComponent(ref, EntityStatMap.getComponentType());
            int id = DefaultEntityStatTypes.getOxygen();
            var oxygen = stats == null || id < 0 ? null : stats.get(id);
            if (oxygen != null && oxygen.getMax() > 0 && oxygen.get() < .6f * oxygen.getMax()) {
                spend(bar, 256, () -> {
                    float before = oxygen.get();
                    stats.addStatValue(id, .2f * oxygen.getMax());
                    return oxygen.get() > before;
                });
            }
        }
        if (profile.fitted(Augment.RECYCLER)) {
            short slot = hotbar.getActiveSlot();
            if (slot >= 0 && slot < bar.getCapacity()) {
                var tool = bar.getItemStack(slot);
                if (repairable(tool)) {
                    spend(bar, 128, () -> Equipment.replace(bar, slot, tool,
                        tool.withDurability(Math.min(tool.getMaxDurability(), tool.getDurability() + 1))));
                }
            }
        }
    }

    private static boolean repairable(ItemStack tool) {
        if (ItemStack.isEmpty(tool) || tool.getQuantity() != 1 || !tool.getItem().isRepairable()
                || tool.getMaxDurability() <= tool.getDurability()) {
            return false;
        }
        String id = tool.getItemId();
        return id.startsWith("Tool_Pickaxe_") || id.startsWith("Tool_Hatchet_")
            || id.startsWith("Tool_Shovel_") || id.startsWith("Tool_Hoe_");
    }

    private static void spend(ItemContainer bar, long cost, BooleanSupplier effect) {
        for (short i = 0; i < bar.getCapacity(); i++) {
            var bank = bar.getItemStack(i);
            if (Equipment.of(bank) != Equipment.BANK || Equipment.alternate(bank) || Equipment.energy(bank) < cost) {
                continue;
            }
            var paid = Equipment.charged(bank, Equipment.energy(bank) - cost);
            if (Equipment.replace(bar, i, bank, paid) && !effect.getAsBoolean()) {
                Equipment.replace(bar, i, paid, bank);
            }
            return;
        }
    }

    /** Inspect the loaded column above the player's head. Artificial light does not generate power. */
    private static boolean exposed(World world, Vector3d feet) {
        int x = (int) Math.floor(feet.x), y = (int) Math.floor(feet.y + 1.5), z = (int) Math.floor(feet.z);
        if (Blocks.section(world, x, y, z) == null) {
            return false;
        }
        var grid = world.getChunkStore();
        var store = grid.getStore();
        for (var ref : grid.getLoadedSectionReferences(ChunkUtil.chunkCoordinate(x), ChunkUtil.chunkCoordinate(z))) {
            if (ref == null || !ref.isValid()) {
                continue;
            }
            var section = store.getComponent(ref, ChunkSection.getComponentType());
            if (section == null || section.getY() < ChunkUtil.chunkCoordinate(y)) {
                continue;
            }
            var blocks = store.getComponent(ref, BlockSection.getComponentType());
            if (blocks == null || blocks.isSolidAir()) {
                continue;
            }
            int top = ChunkUtil.maxBlock(section.getY());
            for (int h = Math.max(y, ChunkUtil.minBlock(section.getY())); h <= top; h++) {
                int id = blocks.get(x, h, z);
                if (id != BlockType.EMPTY_ID) {
                    var block = BlockType.getAssetMap().getAsset(id);
                    if (block == null || block.getOpacity() == Opacity.Solid) {
                        return false;
                    }
                    String base = Blocks.withoutState(block).getId();
                    if ("Circuitry_Solar_Cell".equals(base) || "Circuitry_Solar_Panel".equals(base)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
