package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.asset.type.attitude.Attitude;
import com.hypixel.hytale.server.core.asset.type.gameplay.DeathConfig;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.support.WorldSupport;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Implant;
import com.hytaleinfinite.circuitry.companion.Growth;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Hunt;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import com.hytaleinfinite.circuitry.mining.MiningTargets.Site;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Players are charge targets only. A shot uses the normal damage filters and the machine owner's claims. */
final class Hunter {
    private Hunter() {}

    private record Target(Ref<EntityStore> ref, Vector3d point, boolean player, double distance) {}

    static void fire(World world, long controller, Direction front, MiningMachine machine, Vector3d aperture, MiningBeam beams) {
        if (!machine.huntReady()) return;
        int shot = machine.shotCost();
        machine.status = machine.getAmount() < shot ? Status.NO_ENERGY : Status.SCANNING;
        var run = machine.plan.run;
        if (run == null || machine.getAmount() <= 0) return;
        var owner = QuarryWork.operator(world, machine);
        var entities = world.getEntityStore().getStore();
        long lens = BlockPos.offset(controller, front);
        // Measure from the fixed lens cell so the moving emitter cannot sweep past the selected boundary.
        double range = machine.huntRadius();
        var centre = new Vector3d(BlockPos.x(lens) + .5, BlockPos.y(lens) + .5, BlockPos.z(lens) + .5);
        var candidates = new ArrayList<Target>();
        for (var ref : Creatures.touching(world, new Vector3d(centre).sub(range, range, range),
                new Vector3d(centre).add(range, range, range))) {
            var pose = entities.getComponent(ref, TransformComponent.getComponentType());
            if (pose == null || entities.getComponent(ref, DeathComponent.getComponentType()) != null) continue;
            double distance = pose.getPosition().distanceSquared(centre);
            if (distance > range * range) continue;
            var wearer = entities.getComponent(ref, PlayerRef.getComponentType());
            if (wearer != null && !visible(ref, wearer)) continue;
            boolean player = wearer != null;
            if (!player && (machine.getAmount() < shot || !eligible(ref, owner, machine))) continue;
            candidates.add(new Target(ref, new Vector3d(pose.getPosition()).add(0, player ? 1.2 : .7, 0), player, distance));
        }
        candidates.sort(Comparator.comparingDouble(Target::distance));
        for (var candidate : candidates) {
            var ref = candidate.ref();
            var point = candidate.point();
            if (!current(world, controller, lens, aperture, candidate, machine, owner)) continue;
            long cell = BlockPos.pack((int) Math.floor(point.x), (int) Math.floor(point.y), (int) Math.floor(point.z));
            boolean policy = MachinePermissions.registered();
            boolean allowed = LaserOperator.allowed(world, machine, cell, candidate.player() ? Kind.USE : Kind.ATTACK, "");
            if (policy) {
                // The authorization belongs to this shot, actor and line of sight. Even a
                // denied shot can have moved a later target, stopped the head or put up a wall.
                if (!machine.hunts() || !LaserTools.active(world, controller, front, machine, run)
                        || machine.getAmount() <= 0 || owner != QuarryWork.operator(world, machine)) return;
            }
            if (!allowed || policy && !current(world, controller, lens, aperture, candidate, machine, owner)) continue;
            long spent;
            if (candidate.player()) {
                spent = charge(ref, machine, Math.min(machine.rechargePulse(), machine.getAmount()));
            } else {
                var hit = new Damage[1];
                spent = machine.pulse(shot, () -> Creatures.hurt(world, ref, "Physical", machine.shotDamage(),
                    owner == null ? null : owner.getReference(), d -> hit[0] = d) ? shot : 0);
                if (spent > 0) {
                    ThunderCharge.apply(ref);
                    collect(world, controller, machine, ref, hit[0], point);
                }
            }
            if (!machine.current(world, controller, run)) return;
            if (spent <= 0) continue;
            if (candidate.player()) machine.recharged();
            String label = candidate.player() ? "Recharge" : "Hunter";
            machine.beam(label, cell);
            beams.aim(world, controller, aperture, new Site(cell, label, false, 0, 1, "", false), !candidate.player(), false);
            return;
        }
    }

    private static boolean current(World world, long controller, long lens, Vector3d aperture,
                                   Target target, MiningMachine machine, @Nullable PlayerRef owner) {
        var ref = target.ref();
        var store = world.getEntityStore().getStore();
        if (!ref.isValid() || ref.getStore() != store || store.getComponent(ref, DeathComponent.getComponentType()) != null) return false;
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        if (pose == null || !target.point().equals(new Vector3d(pose.getPosition()).add(0, target.player() ? 1.2 : .7, 0))) return false;
        var wearer = store.getComponent(ref, PlayerRef.getComponentType());
        if (target.player() ? wearer == null || !visible(ref, wearer)
                : wearer != null || machine.getAmount() < machine.shotCost() || !eligible(ref, owner, machine)) return false;
        var sight = new QuarryWork.Sight(world, lens);
        return MiningRay.clearPath(aperture, target.point(), p -> p == controller || BeamMaterials.hunterPass(sight.apply(p)));
    }

    /** The native livestock roles distinguish young animals by name, independent of model scale. */
    private static boolean young(@Nullable String role) {
        if (role == null) return false;
        return switch (role.substring(role.lastIndexOf('_') + 1)) {
            case "Calf", "Chick", "Foal", "Kid", "Lamb", "Piglet", "Bunny", "Cub", "Fawn", "Pup" -> true;
            default -> false;
        };
    }

    private static boolean eligible(Ref<EntityStore> ref, @Nullable PlayerRef owner, MiningMachine machine) {
        var store = ref.getStore();
        var npc = store.getComponent(ref, NPCComponent.getComponentType());
        if (npc == null || npc.isDespawning() || npc.isReserved()) return false;
        var age = Growth.of(ref);
        boolean companion = age != null && age.companion();
        if (machine.spareYoung() && (young(npc.getRoleName()) || companion && !age.mature())) return false;
        var mode = machine.huntMode();
        if (mode == Hunt.ALL) return true;
        if (companion) return false;
        var group = store.getComponent(ref, WorldSupport.getComponentType());
        if (group == null) return false;
        var attitude = owner == null ? group.getDefaultPlayerAttitude() : group.getAttitude(ref, owner.getReference(), store);
        if (attitude == Attitude.HOSTILE) return true;
        if (mode != Hunt.WILDLIFE || npc.getRoleName() == null || npc.getRoleName().startsWith("Tamed_")) return false;
        return attitude == Attitude.NEUTRAL || attitude == Attitude.IGNORE;
    }

    private static boolean visible(Ref<EntityStore> ref, PlayerRef wearer) {
        return ref.equals(wearer.getReference()) && !Augmentations.active(wearer, Implant.VEIL);
    }

    private static long charge(Ref<EntityStore> ref, MiningMachine machine, long offer) {
        // A permission callback can change the wearer after the scan.
        var wearer = ref.isValid() ? ref.getStore().getComponent(ref, PlayerRef.getComponentType()) : null;
        if (wearer == null || !visible(ref, wearer)) return 0;
        var armor = ref.getStore().getComponent(ref, InventoryComponent.Armor.getComponentType());
        if (armor == null) return 0;
        var items = armor.getInventory();
        short slot = (short) ItemArmorSlot.Chest.getValue();
        var stack = items.getItemStack(slot);
        var kind = Equipment.of(stack);
        if (kind == null || !(kind == Equipment.PACK || kind.jetpack())) return 0;
        long held = Equipment.energy(stack);
        long amount = Math.min(offer, Math.min(kind.rate(), kind.capacity() - held));
        return machine.pulse(amount, () -> Equipment.replace(items, slot, stack,
            Equipment.charged(stack, held + amount)) ? amount : 0);
    }

    /** Claim exactly this kill's native drops once. Never roll bonus copies of picked-up gear or inventories. */
    private static void collect(World world, long controller, MiningMachine machine, Ref<EntityStore> ref,
                                Damage hit, Vector3d point) {
        if (!ref.isValid()) return;
        var store = ref.getStore();
        var death = store.getComponent(ref, DeathComponent.getComponentType());
        if (death == null || death.getDeathInfo() != hit || death.getItemsLossMode() != DeathConfig.ItemsLossMode.ALL) return;
        var npc = store.getComponent(ref, NPCComponent.getComponentType());
        var role = npc == null ? null : npc.getRole();
        if (role == null || role.hasDroppedDeathItems()) return;
        var drops = new ArrayList<ItemStack>();
        String table = role.getDropListId();
        if (table != null && !table.isBlank() && ItemDropList.getAssetMap().getAsset(table) != null) {
            for (var stack : ItemModule.get().getRandomItemDrops(table)) {
                if (ItemStack.isEmpty(stack) || !stack.isValid()) continue;
                drops.add(stack);
                if (machine.yieldLevel() > 0 && stack.getItem().getMaxStack() > 1 && stack.getMaxDurability() == 0
                        && !Containers.holdsItems(stack) && stack.getMetadata() == null) {
                    drops.add(stack.withQuantity(Math.min(3, machine.yieldLevel())));
                }
            }
        }
        var discarded = machine.voidList();
        role.setDeathItemsDropped();
        if (role.isPickupDropOnDeath()) {
            var bag = store.getComponent(ref, InventoryComponent.Storage.getComponentType());
            if (bag != null) drops.addAll(bag.getInventory().dropAllItemStacks());
        }
        var bin = ContainerPort.of(machine.output());
        for (var stack : drops) {
            if (ItemStack.isEmpty(stack) || discarded.contains(stack.getItemId())) continue;
            boolean present = MiningMachines.at(world, BlockPos.x(controller), BlockPos.y(controller), BlockPos.z(controller)) == machine;
            int free = stack.getQuantity() - (present ? bin.insert(stack, false) : 0);
            if (free > 0) DroppedItems.drop(world, point.x, point.y, point.z, stack.withQuantity(free));
        }
    }
}
