package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.TreeSurvey;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3i;

/** Run powered planting, growth, logging and renewal on real trees grown from commercial packets. */
record FieldGroveTests(SelfTest test, World world, int x, int y, int z) {
    void run(PretendPlayer visitor, Runnable next) {
        int rate = world.getTps();
        // This native Birch shape conflicts with the three-head arrangement.
        var rigs = List.of(new Grove(x + 8, y, "Oak", false), new Grove(x + 8, y + 64, "Aspen", false),
            new Grove(x + 8, y + 32, "Birch", true));
        rigs.forEach(rig -> rig.plant(visitor));
        test.later(rate, () -> rigs.forEach(Grove::sow));
        test.later(rate * 3 / 2, () -> rigs.forEach(Grove::resume));
        test.later(rate * 3, () -> rigs.forEach(rig -> rig.grow(visitor)));
        test.later(rate * 18, () -> rigs.forEach(rig -> rig.release(visitor)));
        test.later(rate * 26, () -> rigs.getLast().clearance(visitor));
        for (int tick = rate * 18 + 1; tick < rate * 46; tick += rate / 3)
            test.later(tick, () -> rigs.forEach(Grove::unload));
        test.later(rate * 46, () -> rigs.forEach(rig -> rig.prepare(visitor)));
        test.later(rate * 56, () -> {
            rigs.forEach(Grove::verify);
            next.run();
        });
    }

    private final class Grove {
        final int px, y;
        final boolean crowded;
        final String species, packet, sapling;
        MachinePermissions.Registration guard;
        boolean denied;
        int logs;
        Direction sawSide = Direction.NORTH;
        Direction plantSide = Direction.SOUTH;
        ItemStack reserve;
        long plantPower, sawPower;
        Grove(int px, int y, String species, boolean crowded) {
            this.px = px;
            this.y = y;
            this.crowded = crowded;
            this.species = species;
            packet = "Plant_Seeds_" + species;
            sapling = "Plant_Sapling_" + species;
        }

        String at(int dy) { return Blocks.type(world, px, y + dy, z).getId(); }
        FieldMachine placer() { return FieldMachines.at(world, px + plantSide.dx, y, z + plantSide.dz); }
        FieldMachine feeder() { return FieldMachines.at(world, px - 1, y, z); }
        FieldMachine saw() { return FieldMachines.at(world, px + sawSide.dx, y, z + sawSide.dz); }
        boolean stocked() { return new ItemStack(packet).equals(placer().input().getItemStack((short) 0)); }

        void install(PretendPlayer visitor, int dx, int dz, String id) {
            install(visitor, dx, 0, dz, id);
        }

        void install(PretendPlayer visitor, int dx, int dy, int dz, String id) {
            var turn = Arrays.stream(RotationTuple.VALUES).filter(pose -> Blocks.rotate(pose, 0, 1, 0).y == 1
                && Blocks.rotate(pose, 0, 0, 1).x == -Integer.signum(dx)
                && Blocks.rotate(pose, 0, 0, 1).z == -Integer.signum(dz)).findFirst().orElseThrow();
            var anchor = new Vector3i(px + dx, y + dy, z + dz);
            test.expect(visitor.place(new ItemStack(id), anchor, turn),
                "mount " + id + " facing " + species);
        }

        void plant(PretendPlayer visitor) {
            for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++)
                test.place(px + dx, y - 1, z + dz, dx == 0 && dz == 0 ? "Soil_Dirt_Tilled" : "Soil_Dirt", Direction.UP);
            // Real roots must have soil beneath their deepest extension, including side roots.
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++)
                for (int depth = 2; depth <= 6; depth++) test.place(px + dx, y - depth, z + dz, "Soil_Dirt", Direction.UP);
            install(visitor, 0, 1, FieldMachines.PLACER);
            install(visitor, 0, -1, FieldMachines.CUTTER);
            install(visitor, -1, 0, FieldMachines.FERTILIZER);
            guard = MachinePermissions.register(c -> {
                if (c.world() != world || c.x() != px || c.z() != z || c.y() != y
                        || c.kind() != MachinePermissions.Kind.BREAK || !FieldMachines.CUTTER.equals(c.action()))
                    return MachinePermissions.Decision.PASS;
                denied = visitor.ref().getUuid().equals(c.builder());
                return MachinePermissions.Decision.DENY;
            });
        }

        void sow() {
            var input = ItemLookup.find(world, px, y, z + 1, Direction.UP);
            test.expect(input != null && input.insert(new ItemStack(packet, 2), false) == 2, "load two " + packet);
            placer().setEnergy(800);
        }

        void resume() {
            var prior = placer();
            var encoded = FieldMachine.CODEC.encode(prior, new ExtraInfo());
            var restored = FieldMachine.CODEC.decode(encoded, new ExtraInfo());
            @SuppressWarnings("unchecked")
            var type = (ComponentType<ChunkStore, FieldMachine>) ChunkStore.REGISTRY.getData().getComponentType(FieldMachine.ID);
            var ref = BlockModule.getBlockEntity(world, px, y, z + 1);
            ref.getStore().putComponent(ref, type, restored);
            test.expect(placer() == restored && restored.getAmount() == 800 && restored.progressShare() > 0
                    && restored.progressShare() == prior.progressShare()
                    && new ItemStack(packet, 2).equals(restored.input().getItemStack((short) 0)),
                "restore " + packet + " during the paid stroke at " + prior.progressShare());
        }

        void grow(PretendPlayer visitor) {
            var ref = BlockModule.getBlockEntity(world, px, y, z);
            test.expect(sapling.equals(at(0)) && placer().getAmount() == 400 && stocked() && ref != null,
                "plant exactly one " + sapling + " from the restored machine, got " + at(0));
            if (ref == null) return;
            var plant = ref.getStore().getComponent(ref, FarmingBlock.getComponentType());
            var restored = FarmingBlock.CODEC.decode(FarmingBlock.CODEC.encode(plant, new ExtraInfo()), new ExtraInfo());
            ref.getStore().putComponent(ref, FarmingBlock.getComponentType(), restored);
            var crown = new Vector3i[1];
            var check = MachinePermissions.register(c -> {
                if (c.world() != world || Math.abs(c.x() - px) > 12 || Math.abs(c.z() - z) > 12
                        || c.y() < y + 5 || c.y() > y + 25 || c.kind() != MachinePermissions.Kind.USE
                        || !FieldMachines.FERTILIZER.equals(c.action())) return MachinePermissions.Decision.PASS;
                if (visitor.ref().getUuid().equals(c.builder())) crown[0] = new Vector3i(c.x(), c.y(), c.z());
                return MachinePermissions.Decision.DENY;
            });
            feeder().inlet().insert("Water", 720, false);
            feeder().setEnergy(3 * 2640);
            saw().setEnergy(50_000);
            test.later(2 * world.getTps(), () -> {
                check.close();
                if (crowded) return;
                test.expect(crown[0] != null && sapling.equals(at(0)) && feeder().inlet().amount() == 720 && feeder().getAmount() == 7920,
                    "a claim five or more cells above the " + species + " seedling protects the full dose and power");
                if ("Aspen".equals(species)) {
                    if (crown[0] != null) CanisterTests.FORBID.set(crown[0]);
                    test.later(3 * world.getTps(), () -> {
                        CanisterTests.FORBID.remove();
                        test.expect(sapling.equals(at(0)) && feeder().inlet().amount() == 720 && feeder().getAmount() == 7920,
                            "a native Use veto on a high branch keeps the entire growth pulse");
                        foreignInventory(0);
                    });
                    return;
                }
                var side = new boolean[1];
                var roots = MachinePermissions.register(c -> {
                    if (c.world() != world || c.x() != px + 1 || c.y() != y - 1 || c.z() != z
                            || !FieldMachines.FERTILIZER.equals(c.action())) return MachinePermissions.Decision.PASS;
                    side[0] = visitor.ref().getUuid().equals(c.builder());
                    return MachinePermissions.Decision.DENY;
                });
                test.later(2 * world.getTps(), () -> {
                    roots.close();
                    test.expect(side[0] && sapling.equals(at(0)) && feeder().inlet().amount() == 720 && feeder().getAmount() == 7920,
                        "a denied buried side root keeps the original soil, Oak sapling and available charges");
                    if (crown[0] != null) lateArrival(visitor, crown[0]);
                });
            });
        }

        // Third-party components can appear after planting. Supply real contents on an
        // otherwise valid farming component, then remove only the fixture's own component.
        void foreignInventory(int dy) {
            var ref = BlockModule.getBlockEntity(world, px, y + dy, z);
            var type = ItemContainerBlock.getComponentType();
            var template = BlockType.getAssetMap().getAsset("Furniture_Crude_Chest_Small").getBlockEntity();
            if (!test.expect(ref != null && template.getComponent(type) != null,
                "native block entities are available for the " + species + " cargo test")) return;
            var hidden = new ItemContainerBlock(template.getComponent(type));
            var stock = new SimpleItemContainer((short) 1);
            var cargo = new ItemStack("Ingredient_Bar_Iron");
            stock.setItemStackForSlot((short) 0, cargo, false);
            hidden.setItemContainer(stock);
            ref.getStore().putComponent(ref, type, hidden);
            test.later(3 * world.getTps(), () -> {
                boolean present = ref.isValid() && ref == BlockModule.getBlockEntity(world, px, y + dy, z)
                    && hidden == ref.getStore().getComponent(ref, type);
                test.expect(present && cargo.equals(stock.getItemStack((short) 0)) && sapling.equals(at(0))
                        && feeder().inlet().amount() == 720 && feeder().getAmount() == 7920,
                    "growth leaves a foreign inventory untouched on the " + species + (dy == 0 ? " seedling" : " bed"));
                if (present) ref.getStore().removeComponent(ref, type);
            });
        }

        // A player arrives inside the approved crown during the final permission callback.
        // Positions change immediately, before the world's player index refreshes.
        void lateArrival(PretendPlayer visitor, Vector3i at) {
            var moved = new boolean[1];
            var arrival = MachinePermissions.register(c -> {
                if (!moved[0] && c.world() == world && c.x() == at.x && c.y() == at.y && c.z() == at.z
                        && FieldMachines.FERTILIZER.equals(c.action()) && feeder().progressShare() >= .99) {
                    moved[0] = true;
                    visitor.stand(at.x + .5, at.y + .1, at.z + .5);
                }
                return MachinePermissions.Decision.PASS;
            });
            test.later(3 * world.getTps(), () -> {
                arrival.close();
                test.expect(moved[0] && sapling.equals(at(0)) && feeder().inlet().amount() == 720
                        && feeder().getAmount() == 7920 && Blocks.type(world, at.x, at.y, at.z) == BlockType.EMPTY,
                    "a late player in a future canopy cell cancels the entire pulse at " + at);
                visitor.stand(px - 12.5, y - 20, z - 12.5);
                foreignInventory(-1);
            });
        }

        void release(PretendPlayer visitor) {
            guard.close();
            int used = 720 - feeder().inlet().amount();
            if (crowded) {
                test.expect(used == 0 && feeder().getAmount() == 7920 && sapling.equals(at(0))
                        && stocked() && placer().getAmount() == 400 && saw().output().isEmpty(),
                    "a blocked mature Birch layout cannot consume repeated doses while the sapling remains");
                relocate(visitor);
                return;
            }
            test.expect(TreeSurvey.trunk(at(0)) && TreeSurvey.trunk(at(1)) && used >= 240 && used % 240 == 0
                    && feeder().getAmount() == 3 * 2640L - (used / 240 * 2640L) && stocked() && placer().getAmount() == 400,
                "native growth accepts the restored " + sapling + " for " + used + " mB, got " + at(0) + " on " + at(-1));
            feeder().setEnergy(0);
            test.expect(denied && saw().getAmount() == 50_000 && saw().output().isEmpty(),
                "protected " + species + " is recognized beside its planter and feeder without any cut");
            var same = placer();
            var data = FieldMachine.CODEC.encode(same, new ExtraInfo()).asDocument();
            data.put("Builder", new org.bson.BsonString("00000000-0000-0000-0000-000000000233"));
            var other = FieldMachine.CODEC.decode(data, new ExtraInfo());
            @SuppressWarnings("unchecked")
            var type = (ComponentType<ChunkStore, FieldMachine>) ChunkStore.REGISTRY.getData().getComponentType(FieldMachine.ID);
            var ref = BlockModule.getBlockEntity(world, px, y, z + 1);
            ref.getStore().putComponent(ref, type, other);
            test.later(2 * world.getTps(), () -> {
                test.expect(saw().getAmount() == 50_000 && saw().output().isEmpty() && TreeSurvey.trunk(at(0)),
                    "another builder's planter keeps the " + species + " tree protected");
                ref.getStore().putComponent(ref, type, same);
            });
        }

        void relocate(PretendPlayer visitor) {
            // Clear the side cells without touching the existing sapling or its native generation.
            int water = feeder().feedReturn().extract("Water", 720, false);
            long energy = feeder().getAmount();
            feeder().setEnergy(0);
            reserve = placer().input().getItemStack((short) 0);
            plantPower = placer().getAmount();
            sawPower = saw().getAmount();
            placer().input().clear();
            placer().setEnergy(0);
            saw().setEnergy(0);
            for (var side : List.of(Direction.NORTH, Direction.SOUTH, Direction.WEST))
                test.place(px + side.dx, y, z + side.dz, "air", Direction.UP);
            install(visitor, -3, 0, FieldMachines.FERTILIZER);
            test.later(6, () -> {
                var remote = FieldMachines.at(world, px - 3, y, z);
                remote.cycleSize();
                remote.inlet().insert("Water", water, false);
                remote.setEnergy(energy);
                test.expect(water == 720 && remote.size() == 3 && sapling.equals(at(0)),
                    "relocate the same supplies to a three-wide head without replanting the Birch");
            });
        }

        Direction emptyFace() {
            for (var side : List.of(Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST)) {
                if (Blocks.type(world, px + side.dx, y, z + side.dz) == BlockType.EMPTY) return side;
            }
            return null;
        }

        void clearance(PretendPlayer visitor) {
            var remote = FieldMachines.at(world, px - 3, y, z);
            if (!test.expect(TreeSurvey.trunk(at(0)) && remote.getAmount() == 5280 && remote.inlet().amount() == 480,
                    "grow the very same Birch with clearance, got " + at(0) + " using " + (720 - remote.inlet().amount())
                        + " mB from " + remote.status())) return;
            remote.setEnergy(0);
            remote.feedReturn().extract("Water", 480, false);
            test.place(px - 3, y, z, "air", Direction.UP);
            var side = emptyFace();
            if (!test.expect(side != null, "the grown Birch has a free face for its Tree Cutter at " + side)) return;
            sawSide = side;
            install(visitor, side.dx, side.dz, FieldMachines.CUTTER);
            test.later(6, () -> saw().setEnergy(sawPower));
        }

        void unload() {
            if (saw() == null) return;
            logs += Containers.stacks(saw().output()).stream().filter(stack -> TreeSurvey.trunk(stack.getItemId()))
                .mapToInt(ItemStack::getQuantity).sum();
            saw().output().clear();
        }

        void prepare(PretendPlayer visitor) {
            if (saw() == null) return;
            unload();
            test.expect(logs >= 2 && saw().getAmount() <= 50_000 - logs * 100L && !TreeSurvey.trunk(at(0)),
                "cut the " + species + " grown from a packet, got " + logs + " trunks, " + at(0) + " on " + at(-1));
            if (TreeSurvey.trunk(at(0))) return;
            if (crowded) {
                var side = emptyFace();
                if (!test.expect(side != null, "the harvested Birch has a free face to restore its Placer at " + side)) return;
                plantSide = side;
                install(visitor, side.dx, side.dz, FieldMachines.PLACER);
                test.later(6, () -> {
                    test.expect(ItemLookup.find(world, px + side.dx, y, z + side.dz, Direction.UP).insert(reserve, false) == 1
                            && plantPower == 400, "return the remaining Birch packet and energy to the new Placer");
                    placer().setEnergy(plantPower);
                });
            }
            if (!TreeSurvey.trunk(at(-1))) return;
            test.expect(crowded ? plantPower == 400 && new ItemStack(packet).equals(reserve) : placer().getAmount() == 400 && stocked(),
                "the saw leaves the buried " + species + " root and a second packet waits for prepared soil");
            var data = BlockModule.getBlockEntity(world, px, y - 1, z);
            var root = BlockModule.getBlockEntity(world, px, y, z);
            test.expect(root == null, "the paid cut releases the original sapling component on " + species);
            if (data != null) {
                var bed = data.getStore().getComponent(data,
                    com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock.getComponentType());
                test.expect(bed != null && !bed.isPlanted() && !bed.isFertilized(),
                    "native growth leaves a spent soil component under " + species);
            }
            // Start the Dig above the root. Installing a controller at root height can
            // otherwise replace part of a broad tree before the paid stroke.
            var sides = List.of(Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST);
            var face = emptyFace();
            var bedFace = sides.stream().filter(side -> "Soil_Dirt".equals(
                Blocks.type(world, px + side.dx, y - 1, z + side.dz).getId())).findFirst().orElse(null);
            var around = sides.stream().map(side -> Blocks.type(world, px + side.dx, y - 1, z + side.dz).getId()).toList();
            if (!test.expect(face != null && bedFace != null, "free " + species + " Dig face " + face
                    + " and soil Placer face " + bedFace + " without displacing timber in " + around)) return;
            int bx = px + face.dx, bz = z + face.dz;
            int sx = px + bedFace.dx, sz = z + bedFace.dz;
            if (!test.expect(Blocks.type(world, bx - face.dz, y, bz - face.dx) == BlockType.EMPTY
                    && Blocks.type(world, bx + face.dz, y, bz + face.dx) == BlockType.EMPTY,
                "fit both Dig side frames clear of the " + species + " tree")) return;
            install(visitor, face.dx, face.dz, FieldMachines.BREAKER);
            // The side was chosen for its plain dirt. Native player placement needs a free cell.
            test.place(sx, y - 1, sz, "air", Direction.UP);
            install(visitor, bedFace.dx, -1, bedFace.dz, FieldMachines.PLACER);
            denied = false;
            guard = MachinePermissions.register(c -> {
                if (c.world() != world || c.x() != px || c.z() != z || c.y() != y - 1
                        || c.kind() != MachinePermissions.Kind.BREAK || !FieldMachines.BREAKER.equals(c.action()))
                    return MachinePermissions.Decision.PASS;
                denied = visitor.ref().getUuid().equals(c.builder());
                return MachinePermissions.Decision.DENY;
            });
            test.later(6, () -> {
                for (int n : List.of(-1, 1)) test.place(bx + n * face.dz, y, bz + n * face.dx, "Circuitry_Machine_Frame", Direction.UP);
            });
            test.later(2 * world.getTps(), () -> {
                var dig = FieldMachines.at(world, bx, y, bz);
                dig.toggleCrops();
                dig.cycleMode();
                dig.cycleMode();
                dig.setEnergy(5240);
                var bed = FieldMachines.at(world, sx, y - 1, sz);
                var inlet = ItemLookup.find(world, sx, y - 1, sz, Direction.UP);
                test.expect(inlet.insert(new ItemStack("Soil_Dirt_Tilled"), false) == 1, "load one prepared bed beneath " + species);
                bed.setEnergy(400);
            });
            test.later(4 * world.getTps(), () -> {
                guard.close();
                var dig = FieldMachines.at(world, bx, y, bz);
                test.expect(denied && TreeSurvey.trunk(at(-1)) && dig.getAmount() == 5240 && dig.output().isEmpty(),
                    "protect the buried " + species + " root while flanked by " + around);
            });
            test.later(8 * world.getTps(), () -> {
                var dig = FieldMachines.at(world, bx, y, bz);
                var bed = FieldMachines.at(world, sx, y - 1, sz);
                boolean unchanged = sides.stream().allMatch(side -> side == bedFace || around.get(sides.indexOf(side)).equals(
                    Blocks.type(world, px + side.dx, y - 1, z + side.dz).getId()));
                test.expect(unchanged && dig.getAmount() == 0
                        && Containers.stacks(dig.output()).equals(List.of(new ItemStack("Wood_" + species + "_Trunk")))
                        && bed.getAmount() == 0 && bed.input().isEmpty(),
                    "a separate paid Dig prepares space for a soil Placer under " + species + ", got " + at(-1)
                        + " and " + Containers.stacks(dig.output()) + " on " + at(-2)
                        + " status " + dig.status() + "/" + dig.digDepth() + "/" + bed.status());
            });
        }

        void verify() {
            test.expect(sapling.equals(at(0)) && placer() != null && placer().getAmount() == 0 && placer().input().isEmpty(),
                "replant " + sapling + " exactly once, got " + at(0) + " on " + at(-1));
        }
    }
}
