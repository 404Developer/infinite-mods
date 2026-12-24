package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.HarvestCrops;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Compare native spread over exposed and covered soil. Keep the test heads below the seed beds. */
record MushroomFieldTests(SelfTest test, World world, int x, int y, int z) {
    private static final String ROOT = "Plant_Crop_Mushroom_";
    private static final List<String> CAPS = List.of("Cap_Brown", "Cap_Green", "Cap_Poison", "Cap_Red", "Cap_White",
        "Common_Blue", "Common_Brown", "Common_Lime", "Common_Lime_Large", "Flatcap_Blue", "Flatcap_Green");
    private record Guard(MushroomFieldTests rig, UUID owner, boolean[] denied) {}
    private static volatile Guard active;

    static void veto(World world, PlayerRef player, PlaceBlockEvent event) {
        var guard = active;
        if (guard == null || guard.rig.world != world || player == null || !guard.owner.equals(player.getUuid())) return;
        var p = event.getTargetBlock();
        var item = event.getItemInHand();
        if (p != null && p.equals(guard.rig.x(7) + 2, guard.rig.y, guard.rig.z(7))
                && !ItemStack.isEmpty(item) && (ROOT + "Cap_Red").equals(item.getItemId())) {
            guard.denied[1] = true;
            event.setCancelled(true);
        }
        if (p != null && p.equals(guard.rig.x(6) + 4, guard.rig.floor() - 2, guard.rig.z(6))
                && !ItemStack.isEmpty(item) && (ROOT + CAPS.get(6)).equals(item.getItemId())) {
            guard.denied[3] = true;
            event.setCancelled(true);
        }
    }

    private int x(int i) { return x + 6 * (i % 4); }
    private int z(int i) { return z + 6 * (i / 4); }
    private int floor() { return y - 24; }
    private FieldMachine head(int i, int dz) { return FieldMachines.at(world, x(i), floor(), z(i) + dz); }
    private BlockType target(int i) { return Blocks.type(world, x(i), floor(), z(i)); }

    void run(PretendPlayer player, Runnable next) {
        var turn = Arrays.stream(RotationTuple.VALUES).filter(pose ->
            Blocks.rotate(pose, 0, 0, 1).z == -1 && Blocks.rotate(pose, 0, 1, 0).y == 1).findFirst().orElseThrow();
        for (int i = 0; i < CAPS.size(); i++) {
            test.place(x(i), floor() - 1, z(i), "Soil_Dirt", Direction.UP);
            test.place(x(i), floor(), z(i) - 1, FieldMachines.BREAKER, Direction.UP);
            var pos = new Vector3i(x(i), floor(), z(i) + 1);
            test.expect(player.place(new ItemStack(FieldMachines.PLACER), pos, turn),
                "face paired beds " + i);
        }
        test.place(x(5) + 4, floor() + 1, z(5), "Soil_Grass", Direction.UP);
        test.place(x(6) + 4, floor() - 3, z(6), "Soil_Dirt", Direction.UP);
        for (int i = 0; i < 16; i++) {
            String soil = i % 4 < 2 ? "Soil_Dirt" : "Soil_Grass";
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                test.place(x(i) + dx, y - 1, z(i) + dz, soil, Direction.UP);
                if (i >= 8) test.place(x(i) + dx, y + 3, z(i) + dz, i < 12 ? "Rock_Stone" : soil, Direction.UP);
            }
            if (i % 2 == 1) {
                var pos = new Vector3i(x(i), y, z(i) - 1);
                test.expect(player.place(new ItemStack(FieldMachines.PLACER), pos, RotationTuple.NONE),
                    "install the authorized mushroom head at " + i);
            }
        }
        test.later(5, () -> {
            for (int i = 0; i < CAPS.size(); i++) for (int d : List.of(-1, 1))
                test.place(x(i) + d, floor(), z(i) - 1, "Circuitry_Machine_Frame", Direction.UP);
        });
        test.later(16, () -> {
            for (int i = 0; i < CAPS.size(); i++) {
                test.expect(Blocks.place(world, x(i), floor(), z(i) - 2, "Circuitry_Yield_Module",
                    ModulePlacement.rotation(Direction.SOUTH)), "add Yield behind mushroom " + i);
                test.expect(Blocks.place(world, x(i) + 2, floor(), z(i) - 1, "Circuitry_Harvest_Module",
                    ModulePlacement.rotation(Direction.WEST)), "add Harvest for mushroom " + i);
            }
        });
        test.later(world.getTps() + 16, () -> {
            sow(player, next);
            cycle(0);
        });
    }

    private int count(int i, int dy) {
        int total = 0;
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
            if ((ROOT + "Cap_Red").equals(Blocks.type(world, x(i) + dx, y + dy, z(i) + dz).getId())) total++;
        return total;
    }

    private void sow(PretendPlayer player, Runnable next) {
        int rate = world.getTps();
        var guard = new Guard(this, player.ref().getUuid(), new boolean[4]);
        active = guard;
        var claims = MachinePermissions.register(c -> {
            if (c.world() == world && guard.owner.equals(c.builder()) && c.kind() == MachinePermissions.Kind.PLACE
                    && c.x() == x(5) + 2 && c.z() == z(5) && c.y() == y && (ROOT + "Cap_Red").equals(c.product())) {
                guard.denied[0] = true;
                return MachinePermissions.Decision.DENY;
            }
            if (c.world() == world && guard.owner.equals(c.builder()) && c.kind() == MachinePermissions.Kind.PLACE
                    && c.x() == x(5) + 4 && c.z() == z(5) && c.y() == floor() + 2
                    && (ROOT + CAPS.get(5)).equals(c.product())) {
                guard.denied[2] = true;
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        var time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        long start = time.getGameTime().getEpochSecond();
        for (int i = 1; i < 16; i += 2) {
            var port = ItemLookup.find(world, x(i), y, z(i) - 1, Direction.UP);
            test.expect(port != null && port.insert(new ItemStack("Plant_Seeds_Mushroom"), false) == 1, "supply mushroom bed " + i);
            FieldMachines.at(world, x(i), y, z(i) - 1).setEnergy(400);
        }
        test.later(rate, () -> {
            for (int i = 0; i < 16; i += 2) test.place(x(i), y, z(i), ROOT + "Block", Direction.UP);
        });
        test.later(rate * 2 + 1, () -> {
            claims.close();
            active = null;
            test.expect(guard.denied[0] && guard.denied[1], "one denied spread target stops the packet under both claim and native hooks");
            for (int i : List.of(5, 6)) {
                var head = head(i, 1);
                test.expect(guard.denied[i - 3] && target(i) == BlockType.EMPTY && head.getAmount() == 400
                        && new ItemStack(ROOT + CAPS.get(i)).equals(head.input().getItemStack((short) 0)),
                    "a protected first generation at the four-block ring preserves " + CAPS.get(i) + " and its payment");
            }
        });
        for (int s : List.of(2, 5, 9, 17, 25, 35)) test.later(s * rate, () -> {
            long elapsed = time.getGameTime().getEpochSecond() - start;
            for (int i = 0; i < 16; i++) {
                var plant = BlockEntities.get(FarmingBlock.getComponentType(), world, x(i), y, z(i));
                var base = Blocks.type(world, x(i), y, z(i));
                boolean ok = true;
                if (i % 2 == 1 && (i >= 8 || s == 2 && i >= 5)) {
                    var source = FieldMachines.at(world, x(i), y, z(i) - 1);
                    ok = plant == null && base == BlockType.EMPTY && !source.input().isEmpty() && source.getAmount() == 400;
                } else if (s == 2) {
                    var source = FieldMachines.at(world, x(i), y, z(i) - 1);
                    ok = plant != null && Blocks.withoutState(base).getId().equals(ROOT + "Block")
                        && (i % 2 == 0 || source.input().isEmpty() && source.getAmount() == 0
                            && (ROOT + "Block").equals(plant.getPreviousBlockType()));
                }
                if (s == 5 && i == 3) {
                    var root = BlockModule.getBlockEntity(world, x(i), y, z(i));
                    if (test.expect(root != null && base == BlockType.EMPTY && plant != null,
                            "restore a partly grown bed after the seed disappears")) {
                        var restored = FarmingBlock.CODEC.decode(FarmingBlock.CODEC.encode(plant, new ExtraInfo()), new ExtraInfo());
                        test.expect((ROOT + "Block").equals(restored.getPreviousBlockType())
                            && restored.getGrowthProgress() >= 1, "a saved native bed remembers its spread source");
                        root.getStore().putComponent(root, FarmingBlock.getComponentType(), restored);
                    }
                }
                int caps = count(i, 0), roof = count(i, 4);
                if (s == 35 && i % 2 == 1) {
                    var source = FieldMachines.at(world, x(i), y, z(i) - 1);
                    ok &= base == BlockType.EMPTY && (i < 8 ? caps > 0 && source.input().isEmpty() && source.getAmount() == 0
                        : caps + roof == 0);
                }
                test.expect(ok, "native spread " + i + " at " + s + "s, world " + elapsed
                    + "s, ground " + caps + " roof " + roof + " origin " + base.getId() + " farming "
                    + (plant == null ? "none" : plant.getPreviousBlockType() + " " + plant.getGrowthProgress() + " "
                        + plant.getExecutions() + " " + plant.getSpreadRate()));
            }
        });
        test.later(36 * rate, () -> {
            test.expect(collect(1, player), "place a powered Pick rig beside a cap grown on dirt");
            test.expect(collect(7, player), "place a powered Pick rig beside a cap grown on grass");
        });
        test.later(43 * rate, next);
    }

    /** Stand on three free cells beside the actual random spread target. Never overwrite another cap. */
    private boolean collect(int index, PretendPlayer player) {
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            int px = x(index) + dx, pz = z(index) + dz;
            if (!(ROOT + "Cap_Red").equals(Blocks.type(world, px, y, pz).getId())) continue;
            for (var pose : RotationTuple.VALUES) {
                if (Blocks.rotate(pose, 0, 1, 0).y != 1) continue;
                var step = Blocks.rotate(pose, 0, 0, 1);
                int ax = px - step.x, az = pz - step.z;
                if (!BlockMotion.clear(world, BlockPos.pack(ax, y, az))
                        || !BlockMotion.clear(world, BlockPos.pack(ax - step.z, y, az + step.x))
                        || !BlockMotion.clear(world, BlockPos.pack(ax + step.z, y, az - step.x))) continue;
                if (!player.place(new ItemStack(FieldMachines.BREAKER), new Vector3i(ax, y, az), pose)) return false;
                test.later(6, () -> {
                    for (int side : List.of(-1, 1))
                        test.place(ax + side * step.z, y, az - side * step.x, "Circuitry_Machine_Frame", Direction.UP);
                });
                test.later(world.getTps() + 6, () -> FieldMachines.at(world, ax, y, az).setEnergy(5240));
                test.later(6 * world.getTps(), () -> {
                    var breaker = FieldMachines.at(world, ax, y, az);
                    var output = Containers.stacks(breaker.output());
                    test.expect(breaker.getAmount() == 0 && output.equals(List.of(new ItemStack(ROOT + "Cap_Red")))
                            && Blocks.type(world, px, y, pz) == BlockType.EMPTY
                            && DroppedItems.within(world, new Vector3d(px - 1, y - 1, pz - 1),
                                new Vector3d(px + 2, y + 2, pz + 2)).isEmpty(),
                        "Pick a naturally spread cap on bed " + index + " once, got " + breaker.status() + " " + output);
                });
                return true;
            }
        }
        return false;
    }

    private void cycle(int pass) {
        String mode = List.of("Pick", "Uproot", "Dig").get(pass);
        for (int i = 0; i < CAPS.size(); i++) {
            String id = ROOT + CAPS.get(i);
            var breaker = head(i, -1);
            var supply = pass == 0 || breaker.output().isEmpty() ? new ItemStack(id) : breaker.output().getItemStack((short) 0);
            breaker.output().clear();
            if (pass == 1) breaker.toggleUproot();
            if (pass == 2) {
                breaker.toggleCrops();
                breaker.cycleMode();
            }
            var port = ItemLookup.find(world, x(i), floor(), z(i) + 1, Direction.UP);
            test.expect(port != null && port.insert(supply, false) == 1, mode + " inlet " + id);
            head(i, 1).setEnergy(400);
        }
        int rate = world.getTps();
        int start = pass == 0 ? 4 : 2;
        test.later(rate * start, () -> {
            for (int i = 0; i < CAPS.size(); i++) {
                String id = ROOT + CAPS.get(i);
                var placer = head(i, 1);
                test.expect(id.equals(target(i).getId()) && placer.input().isEmpty() && placer.getAmount() == 0,
                    mode + " place " + id + " got " + target(i).getId() + " " + placer.status());
                if (target(i) == BlockType.EMPTY) test.place(x(i), floor(), z(i), id, Direction.UP);
                if (pass == 0) test.expect(HarvestCrops.matches(HarvestCrops.ALL, target(i))
                        && HarvestCrops.select(world, x(i) + 2, floor(), z(i) - 1, id),
                    "filter mushroom " + id);
                head(i, -1).setEnergy(5240);
            }
        });
        test.later(rate * (start + 4), () -> {
            for (int i = 0; i < CAPS.size(); i++) {
                String id = ROOT + CAPS.get(i);
                var harvest = head(i, -1);
                var drops = Containers.stacks(harvest.output());
                test.expect(target(i) == BlockType.EMPTY && harvest.getAmount() == 0 && drops.equals(List.of(new ItemStack(id)))
                        && DroppedItems.within(world, new Vector3d(x(i) - 1, floor() - 2, z(i) - 1),
                            new Vector3d(x(i) + 2, floor() + 2, z(i) + 2)).isEmpty(),
                    mode + " return " + id + " got " + target(i).getId() + " " + harvest.status() + " " + drops);
                harvest.setEnergy(0);
            }
            if (pass < 2) cycle(pass + 1);
        });
    }
}
