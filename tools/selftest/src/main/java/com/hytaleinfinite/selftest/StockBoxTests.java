package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.mining.LaserEndpoint;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import com.hytaleinfinite.kinetic.vault.ItemVaults;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Empty casing recovery must respect the provider's links, loaded contents and delayed native drops. */
final class StockBoxTests {
    private final SelfTest test;
    private final World world;
    private final List<Rig> boxes = new ArrayList<>();
    private final Rig depot, vault;

    StockBoxTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        for (var id : Toolbox.TINTS.values().stream().sorted().toList()) {
            boxes.add(survey.new Rig(boxes.size(), id, 307));
        }
        depot = survey.new Rig(17, "Kinetic_Depot", 307);
        vault = survey.new Rig(18, ItemVault.BLOCK, 307);
        boxes.add(depot);
        boxes.add(vault);
    }

    private static long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private static long floor(Rig r) { return BlockPos.offset(pos(r), Direction.DOWN); }
    private BlockType type(Rig r) { return Blocks.type(world, r.px, r.py, r.pz); }

    private boolean clean(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 1, r.py - 2, r.pz - 1),
            new Vector3d(r.px + 2, r.py + 5, r.pz + 2)).isEmpty();
    }

    void run(PretendPlayer owner) {
        test.expect(boxes.size() == 19, "all 17 toolbox finishes, Depot and Item Vault have distinct sites");
        boxes.forEach(r -> r.build(owner));
        test.later(6, () -> boxes.forEach(Rig::frame));
        test.when(() -> boxes.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> supply(owner));
    }

    private void supply(PretendPlayer owner) {
        for (var r : boxes) {
            var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
            var item = new ItemStack(r.id);
            test.expect(port != null && port.insert(ItemEnergy.with(item, 1, 2), false) == 0
                    && port.insert(item, true) == 1 && r.placer().input().isEmpty() && port.insert(item, false) == 1,
                "empty casing inlet accepts only plain " + r.id);
            r.placer().setEnergy(400);
        }
        var seen = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() == world && FieldMachines.PLACER.equals(c.action()) && c.kind() == MachinePermissions.Kind.USE
                    && c.x() == depot.px && c.y() == depot.py + 1 && c.z() == depot.pz) {
                seen.set(true);
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        test.later(2 * world.getTps(), () -> {
            policy.close();
            test.expect(seen.get() && type(depot) == BlockType.EMPTY && depot.placer().getAmount() == 400
                    && Containers.stacks(depot.placer().input()).equals(List.of(new ItemStack(depot.id))),
                "protect the air above a depot from unapproved pickup without spending its casing");
        });
        test.later(5 * world.getTps(), () -> {
            var id = owner.ref().getUuid();
            boolean ready = true;
            for (var r : boxes) {
                var slots = BlockMotion.storage(world, pos(r));
                ready &= test.expect(type(r).getId().equals(r.id) && slots != null && slots.isEmpty() && clean(r)
                        && id.equals(HandFixtureTests.owner(world, r)) && r.placer().getAmount() == 0
                        && r.placer().input().isEmpty() && Blocks.rotate(Blocks.rotation(world, r.px, r.py, r.pz), 0, 1, 0).y == 1,
                    "powered empty casing " + r.id + " paid once, upright and owned · " + type(r).getId() + " "
                        + r.placer().status() + " " + HandFixtureTests.owner(world, r));
            }
            if (ready) protect(owner);
            else if (boxes.stream().allMatch(r -> type(r) == BlockType.EMPTY)) hand(owner);
        });
    }

    private void stamp(Rig r, UUID builder) {
        var ref = BlockModule.getBlockEntity(world, r.px, r.py, r.pz);
        ref.getStore().putComponent(ref, PlacedByInteractionComponent.getComponentType(), new PlacedByInteractionComponent(builder));
    }

    private void protect(PretendPlayer owner) {
        var id = owner.ref().getUuid();
        var loaded = boxes.get(0);
        var controlled = boxes.get(1);
        var glued = boxes.get(2);
        var foreign = boxes.get(3);
        var denied = boxes.get(4);
        var full = boxes.get(5);
        var changed = boxes.get(6);
        var edited = boxes.get(7);
        var marked = boxes.get(8);
        var unowned = boxes.get(9);
        var markedRef = BlockModule.getBlockEntity(world, marked.px, marked.py, marked.pz);
        var ownerRef = BlockModule.getBlockEntity(world, unowned.px, unowned.py, unowned.pz);
        markedRef.getStore().ensureAndGetComponent(markedRef, LaserEndpoint.getComponentType());
        ownerRef.getStore().removeComponent(ownerRef, PlacedByInteractionComponent.getComponentType());
        var stored = new ItemStack("Rock_Stone", 3);
        var slots = BlockMotion.storage(world, pos(loaded));
        test.expect(slots.addItemStack(stored).succeeded(), "load a paid drawer");
        var box = Toolbox.at(world, controlled.px, controlled.py, controlled.pz);
        var mode = box.mode();
        box.cycle();
        test.expect(Bonds.join(world, floor(glued), pos(glued)) == 1, "glue one toolbox to its support");
        stamp(foreign, new UUID(113, 117));
        for (short i = 0; i < 4; i++) full.breaker().output().setItemStackForSlot(i, stored, false);
        test.place(vault.px, vault.py, vault.pz + 1, vault.id, Direction.UP);
        var claim = new AtomicBoolean();
        var late = new AtomicBoolean();
        var held = List.of(loaded, controlled, glued, foreign, denied, full, changed, edited, marked, unowned, depot, vault);
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !FieldMachines.BREAKER.equals(c.action()) || !id.equals(c.builder()))
                return MachinePermissions.Decision.PASS;
            long cell = BlockPos.pack(c.x(), c.y(), c.z());
            if (cell == pos(depot)) Depots.at(world, depot.px, depot.py, depot.pz).claim(true);
            if (cell == pos(changed) && changed.breaker().progressShare() > .9 && !late.get())
                late.set(BlockMotion.storage(world, cell).addItemStack(stored).succeeded());
            if (cell == pos(edited) && edited.breaker().progressShare() > .9 && Bonds.group(world, cell).length == 1)
                Bonds.join(world, floor(edited), cell);
            if (cell != floor(denied) || c.kind() != MachinePermissions.Kind.USE) return MachinePermissions.Decision.PASS;
            claim.set(true);
            return MachinePermissions.Decision.DENY;
        });
        for (var r : held) {
            test.expect(FieldFixtures.player(world, pos(r), type(r), id) == null
                    && FieldFixtures.optical(world, pos(r), type(r), id) == null, "only Dig handles " + r.id);
            r.breaker().setEnergy(5240);
        }
        test.later(4 * world.getTps(), () -> {
            policy.close();
            test.expect(claim.get() && late.get() && Bonds.group(world, pos(edited)).length == 2,
                "storage support permission, drawer insertion and glue checks reached the live heads");
            for (var r : held) {
                var drops = Containers.stacks(r.breaker().output());
                test.expect(r.id.equals(Blocks.withoutState(type(r)).getId()) && r.breaker().getAmount() == 5240 && clean(r)
                        && (r == full ? drops.equals(List.of(stored, stored, stored, stored)) : drops.isEmpty()),
                    "preserve protected casing, tray and power for " + r.id + " · " + type(r).getId() + " " + drops);
            }
            if (held.stream().anyMatch(r -> type(r) == BlockType.EMPTY)) return;
            for (var r : List.of(loaded, changed)) {
                var storedSlots = BlockMotion.storage(world, pos(r));
                test.expect(Containers.stacks(storedSlots).equals(List.of(stored)), "preserve exact drawer contents " + r.id);
                storedSlots.clear();
            }
            for (int i = 0; i < 8 && box.mode() != mode; i++) box.cycle();
            Bonds.release(world, pos(glued));
            Bonds.release(world, pos(edited));
            stamp(foreign, id);
            markedRef.getStore().removeComponent(markedRef, LaserEndpoint.getComponentType());
            stamp(unowned, id);
            full.breaker().output().clear();
            test.expect(ItemVault.at(world, vault.px, vault.py, vault.pz).capacity() == 2 * ItemVault.SLOTS,
                "connected vault still owns both live sections");
            test.place(vault.px, vault.py, vault.pz + 1, "air", Direction.UP);
            ItemVaults.turn(world, vault.px, vault.py, vault.pz);
            test.later(3 * world.getTps(), () -> {
                test.expect(Blocks.withoutState(type(vault)).getId().equals(vault.id) && vault.breaker().getAmount() == 5240,
                    "separated vault with a saved turn is still configured");
                ItemVaults.turn(world, vault.px, vault.py, vault.pz);
                for (var r : boxes) if (!held.contains(r)) r.breaker().setEnergy(5240);
                test.later(5 * world.getTps(), () -> {
                    if (recovered("powered")) hand(owner);
                });
            });
        });
    }

    private void hand(PretendPlayer owner) {
        for (var r : boxes) {
            r.placer().setEnergy(0);
            r.breaker().output().clear();
            r.breaker().setEnergy(0);
            test.expect(owner.place(new ItemStack(r.id), new Vector3i(r.px, r.py, r.pz), RotationTuple.NONE),
                "place plain casing by hand " + r.id);
        }
        test.later(6, () -> {
            for (var r : boxes) {
                test.expect(owner.ref().getUuid().equals(HandFixtureTests.owner(world, r)), "native casing stamp " + r.id);
                r.breaker().setEnergy(5240);
            }
            test.later(5 * world.getTps(), () -> recovered("hand"));
        });
    }

    private boolean recovered(String path) {
        boolean ok = true;
        for (var r : boxes) {
            var stock = Containers.stacks(r.breaker().output());
            ok &= test.expect(type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0
                    && stock.equals(List.of(new ItemStack(r.id))) && clean(r),
                path + " casing returns once after delayed drops " + r.id + " · " + type(r).getId() + " "
                    + r.breaker().getAmount() + " " + r.breaker().status() + " " + stock);
        }
        return ok;
    }
}
