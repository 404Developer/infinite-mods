package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.CropHarvest;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.HarvestCrops;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.api.world.Direction.WEST;

/** Hytale retires the farming entity at natural maturity. Exercise the remaining block and a second crop. */
record NaturalCropTests(SelfTest test, World world, int x, int y, int z) {
    private static final String BERRY = "Plant_Crop_Berry_Block";
    private static final String WHEAT = "Plant_Crop_Wheat_Block_Eternal";
    private static final int POWER = 5_240;
    private static final int BARE = 63;

    private ArrayList<Bed> plots() {
        var beds = new ArrayList<Bed>();
        for (var seed : ConstructionSeedTests.crops()) {
            if (!seed.floor().equals("Soil_Dirt_Crystal") && !seed.item().equals("Plant_Seeds_Sunflower")) {
                beds.add(new Bed(beds.size(), seed.planted(), false));
            }
        }
        for (var id : List.of(BERRY, "Plant_Crop_Berry_Wet_Block", "Plant_Crop_Berry_Winter_Block",
                "Plant_Crop_Apple_Block", "Plant_Crop_Apple_Block_Wall")) beds.add(new Bed(beds.size(), id, false));
        return beds;
    }

    private List<Bed> untouched() {
        return List.of(new Bed(52, "Plant_Crop_Wheat_Block", false),
            new Bed(53, WHEAT, false, true), new Bed(54, BERRY, false, true));
    }

    void run(PretendPlayer player, Runnable done) {
        var beds = plots();
        test.expect(beds.size() == 34, "all 34 native crops with a terminal harvest state");
        beds.add(new Bed(48, BERRY, true));
        beds.add(new Bed(BARE, BERRY, true));
        var blocked = new Bed(49, WHEAT, false);
        var denied = new Bed(50, BERRY, false);
        var whole = new Bed(51, WHEAT, false);
        beds.addAll(List.of(blocked, denied, whole));
        var saved = untouched();
        var all = new ArrayList<>(beds);
        all.addAll(saved);
        all.forEach(bed -> bed.build(player));
        test.later(6, () -> all.forEach(Bed::frame));
        test.later(16, () -> all.forEach(bed -> bed.plant(player)));
        test.later(16 + 2 * world.getTps(), () -> {
            for (var bed : saved) if (bed.powered) {
                var placer = FieldMachines.at(world, bed.a, bed.b, bed.c - 1);
                test.expect(placer.input().isEmpty() && placer.getAmount() == 0 && bed.plant() != null,
                    "direct Placer stock becomes a paid plant before advancing the clock for " + bed.id);
            }
            test.expect(all.stream().allMatch(bed -> bed.plant() != null && !bed.ready()),
                "paid starts are living crops before the native clock advances");
            mature(all, 18, () -> {
                all.forEach(Bed::inspect);
                for (short i = 0; i < 4; i++) blocked.head().output().setItemStackForSlot(i, new ItemStack("Rock_Stone"));
                var claim = MachinePermissions.register(c -> c.world() == world && c.x() == denied.a && c.y() == denied.b
                        && c.z() == denied.c && c.kind() == MachinePermissions.Kind.BREAK
                        ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                whole.head().toggleUproot();
                beds.forEach(bed -> bed.start(player));
                test.later(5 * world.getTps(), () -> {
                    claim.close();
                    test.expect(blocked.ready() && blocked.head().getAmount() == POWER
                            && Containers.stacks(blocked.head().output()).size() == 4,
                        "a full tray protects a naturally ripe perennial and its payment");
                    test.expect(denied.ready() && denied.head().output().isEmpty() && denied.head().getAmount() == POWER,
                        "a claim protects a naturally ripe berry bush without a farming entity");
                    blocked.head().output().clear();
                    test.later(5 * world.getTps(), () -> {
                        var again = new ArrayList<Bed>();
                        for (var bed : beds) {
                            if (bed.check(false) && bed.regrows() && bed != whole) again.add(bed);
                        }
                        if (!test.expect(again.size() == 23, "separate living regrowth on all 23 repeating beds, got " + again.size())) {
                            done.run();
                            return;
                        }
                        mature(again, 18, () -> {
                            again.forEach(bed -> bed.start(player));
                            test.later(5 * world.getTps(), () -> {
                                again.forEach(bed -> bed.check(true));
                                test.expect(saved.stream().allMatch(bed -> bed.ready() && bed.head().output().isEmpty()),
                                    "save three unpaid ripe crops and 23 regrowing plots together");
                                // A random berry harvest can occupy every laser slot. Let the
                                // empty output become visible before the server serializes its aim.
                                test.later(world.getTps(), () -> {
                                    var bare = new Bed(BARE, BERRY, true);
                                    test.expect(bare.laser().running() && bare.laser().status() == MiningMachine.Status.NO_ENERGY,
                                        "the empty bare laser targets an unripe berry before shutdown");
                                    done.run();
                                });
                            });
                        });
                    });
                });
            });
        });
    }

    /** Second process on the same yard. Keep the chunks loaded without joining a player. */
    void resume(Runnable done) {
        var plots = plots();
        plots.removeIf(bed -> !bed.regrows());
        plots.addAll(List.of(new Bed(48, BERRY, true), new Bed(49, WHEAT, false), new Bed(50, BERRY, false)));
        var bare = new Bed(BARE, BERRY, true);
        plots.add(bare);
        test.expect(plots.size() == 23 && world.getPlayerRefs().isEmpty(), "reopen the 23 repeating beds without a player");
        for (var bed : plots) {
            var farm = bed.plant();
            test.expect(farm != null && "Harvested".equals(farm.getCurrentStageSet())
                    && bed.id.equals(Blocks.withoutState(bed.crop()).getId())
                    && (bed.lens ? bed.laser().running() && bed.laser().output().isEmpty() : bed.head().output().isEmpty()),
                "retain the living post-harvest stage and empty tray on reload for " + bed.label() + " got "
                    + bed.crop().getId() + " · " + (farm == null ? "retired" : farm.getCurrentStageSet()) + " · "
                    + Containers.stacks(bed.lens ? bed.laser().output() : bed.head().output())
                    + (bed.lens ? " · running " + bed.laser().running() + " " + bed.laser().status() : ""));
        }
        var saved = untouched();
        for (var bed : saved) test.expect(bed.ready() && bed.head().output().isEmpty(),
            "reload an uncollected mature " + bed.label());
        mature(plots, 18, () -> {
            plots.addAll(saved);
            for (var bed : plots) {
                test.expect(bed.ready(), "native growth completes after restart for " + bed.label());
                bed.power();
            }
            test.later(6 * world.getTps(), () -> {
                // The unfiltered laser had already targeted an immature block before saving. A
                // different stage cannot inherit the stroke. Only Harvest + Repeat waited for it.
                test.expect(!bare.laser().running() && bare.laser().status() == MiningMachine.Status.BLOCKED
                        && bare.ready() && bare.laser().getAmount() == MiningMachine.laserCost(bare.crop().getId())
                        && bare.laser().output().isEmpty(),
                    "a changed growth stage cannot inherit the unfiltered laser's saved stroke");
                plots.stream().filter(bed -> bed != bare).forEach(bed -> bed.check(true));
                test.expect(world.getPlayerRefs().isEmpty(), "no visitor was needed to collect a saved crop");
                done.run();
            });
        });
    }

    private void mature(List<Bed> beds, int left, Runnable next) {
        if (beds.stream().allMatch(Bed::ready) || left == 0) {
            next.run();
            return;
        }
        // Advance only the clock in this isolated server. Native schedules choose the actual stage and retire it.
        var clock = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        clock.setGameTime0(clock.getGameTime().plusSeconds(47_500));
        test.later(35, () -> mature(beds, left - 1, next));
    }

    private final class Bed {
        final int a, b, c;
        final String id;
        final boolean lens;
        final boolean waitForRipe;
        final boolean powered;
        CropHarvest.Crop previous;
        private String product() {
            if (apple()) return "Plant_Fruit_Apple";
            if (id.contains("_Berry_")) return "Plant_Fruit_Berries_Red";
            if (id.contains("Wild_Grass")) return "Ingredient_Fibre";
            return id.replace("_Eternal", "").replace("_Block", "_Item");
        }

        Bed(int index, String id, boolean lens) {
            this(index, id, lens, false);
        }

        Bed(int index, String id, boolean lens, boolean powered) {
            a = x + (index % 4) * 6;
            b = y + (index / 16) * 16;
            c = z + 3 + (index / 4 % 4) * 6;
            this.id = id;
            this.lens = lens;
            waitForRipe = lens && index != BARE;
            this.powered = powered;
        }

        boolean apple() { return id.startsWith("Plant_Crop_Apple_"); }
        boolean regrows() { return apple() || id.contains("_Berry_") || id.endsWith("_Eternal"); }
        FieldMachine head() { return FieldMachines.at(world, a, b, c + 1); }
        MiningMachine laser() { return MiningMachines.at(world, a, b, c - 4); }
        BlockType crop() { return Blocks.type(world, a, b, c); }
        FarmingBlock plant() { return BlockEntities.get(FarmingBlock.getComponentType(), world, a, b, c); }
        boolean ready() {
            return crop().isState() && crop().getGathering() != null && crop().getGathering().isHarvestable()
                && BlockModule.getBlockEntity(world, a, b, c) == null;
        }
        String label() { return (waitForRipe ? "harvest laser " : lens ? "laser " : "breaker ") + id + " at " + b + "/" + a + "/" + c; }

        void build(PretendPlayer visitor) {
            if (apple()) {
                int height = id.endsWith("Wall") ? 0 : 1;
                int row = c + height - 1;
                test.place(a + 1, b - 1, row, "Soil_Dirt", UP);
                for (int dy = 0; dy <= height; dy++) test.place(a + 1, b + dy, row, "Wood_Oak_Trunk", UP);
                test.place(a, b + height, row, "Plant_Leaves_Oak", UP);
            } else test.place(a, b - 1, c, id.contains("Berry") || id.contains("Wild") ? "Soil_Dirt" : "Soil_Dirt_Tilled", UP);
            if (lens) test.place(a, b, c - 4, MiningMachines.LASER, UP);
            else test.expect(visitor.place(new ItemStack(FieldMachines.BREAKER), new Vector3i(a, b, c + 1),
                FieldCropTests.face(0, -1)), "mount a selective head for " + label());
            if (powered) test.expect(visitor.place(new ItemStack(FieldMachines.PLACER), new Vector3i(a, b, c - 1),
                FieldCropTests.face(0, 1)), "mount an opposing Placer for " + label());
        }

        void frame() {
            if (lens) test.place(a, b, c - 3, Cores.FRAME, UP);
            else for (int dx : List.of(-1, 1)) test.place(a + dx, b, c + 1, Cores.FRAME, UP);
        }

        void plant(PretendPlayer visitor) {
            if (waitForRipe) test.expect(Blocks.place(world, a, b, c - 5, "Circuitry_Harvest_Module", ModulePlacement.rotation(SOUTH)),
                "mount Harvest to wait for the native berry to ripen");
            if (!lens) test.expect(Blocks.place(world, a + 2, b, c + 1, "Circuitry_Harvest_Module", ModulePlacement.rotation(WEST)),
                "attach a harvest selector for " + label());
            if (powered) {
                var port = ItemLookup.find(world, a, b, c - 1, UP);
                test.expect(port != null && port.insert(new ItemStack(id), false) == 1, "offer one direct start for " + id);
                FieldMachines.at(world, a, b, c - 1).setEnergy(400);
            } else {
                test.expect(visitor.place(new ItemStack(id), new Vector3i(a, b, c), RotationTuple.NONE), "plant a paid " + label());
            }
        }

        void inspect() {
            test.expect(ready() && HarvestCrops.matches(HarvestCrops.ALL, crop()), "server ripens and retires " + label());
            if (!lens) test.expect(HarvestCrops.select(world, a + 2, b, c + 1, id.replace("_Eternal", "")),
                "select a naturally ripe " + label());
            for (var mode : CropHarvest.Mode.values()) {
                var plan = CropHarvest.inspect(world, BlockPos.pack(a, b, c), mode, 0, List.of());
                test.expect(plan != null, "recognize a retired native crop for " + mode + " " + label());
            }
        }

        void start(PretendPlayer visitor) {
            if (lens) {
                visitor.stand(a + .5, b + 1, c - 5.5);
                if (previous != null) {
                    test.expect(laser().running() && ready(), "the running laser keeps its aim for the second berry harvest");
                } else {
                    if (waitForRipe) test.expect(laser().spareYoung()
                            && QuarryWork.configure(world, a, b, c - 4, visitor.ref(), QuarryWork.Action.REPEAT),
                        "use Repeat on a laser that waits for naturally ripe berries");
                    test.expect(QuarryWork.configure(world, a, b, c - 4, visitor.ref(), QuarryWork.Action.START),
                        "arm an optical harvest for a naturally ripe berry bush");
                }
            }
            power();
        }

        void power() {
            var mode = !lens && head().uproot() ? CropHarvest.Mode.UPROOT : CropHarvest.Mode.PICK;
            previous = CropHarvest.inspect(world, BlockPos.pack(a, b, c), mode, 0, List.of());
            if (lens) laser().setEnergy(MiningMachine.laserCost(crop().getId()));
            else head().setEnergy(POWER);
        }

        boolean check(boolean repeat) {
            boolean living = regrows() && (lens || !head().uproot());
            var bin = lens ? laser().output() : head().output();
            var charged = lens ? laser().getAmount() : head().getAmount();
            var items = Containers.stacks(bin);
            var farm = plant();
            boolean valid = living ? farm != null && id.equals(Blocks.withoutState(crop()).getId()) && !ready()
                && "Harvested".equals(farm.getCurrentStageSet()) : crop() == BlockType.EMPTY;
            var empty = new SimpleItemContainer((short) 4);
            test.expect(previous != null && !previous.collect(world, empty) && empty.isEmpty(),
                "a completed crop cannot pay twice for " + label());
            boolean accepted = test.expect(valid && charged == 0 && items.stream().anyMatch(s -> s.getItemId().equals(product()))
                    && DroppedItems.within(world, new Vector3d(a - 1, b - 1, c - 1), new Vector3d(a + 2, b + 3, c + 2)).isEmpty(),
                (repeat ? "repeat " : "") + "paid natural harvest of " + label() + " got " + crop().getId()
                    + " · " + charged + " E · " + (farm == null ? "no plant" : farm.getCurrentStageSet())
                    + " · " + product() + " · " + items.stream().map(i -> i.getQuantity() + "x" + i.getItemId()).toList());
            var port = ItemLookup.find(world, a, b, c + (lens ? -4 : 1), DOWN);
            test.expect(port != null && items.stream().allMatch(item ->
                    item.equals(port.extract(item.getQuantity(), offered -> offered.getItemId().equals(item.getItemId()), false)))
                    && bin.isEmpty(), "withdraw the exact harvest through the output port for " + label()
                    + (lens ? " · running " + laser().running() + " " + laser().status() : ""));
            return accepted;
        }
    }
}
