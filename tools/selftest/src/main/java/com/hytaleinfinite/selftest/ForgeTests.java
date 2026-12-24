package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.forge.AtomicForge;
import com.hytaleinfinite.circuitry.forge.AtomicForge.Status;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.forge.ForgeRecipe;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.transmission.LinkTool;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** One physical fixture per recipe, including machines interrupted in the middle of a real batch. */
record ForgeTests(SelfTest test, World world, int x, int y, int z) {
    private static final int COLUMNS = 5;
    private static final int COUNT = ForgeRecipe.ALL.size();
    private static final int ROWS = Math.ceilDiv(COUNT, COLUMNS);
    private static final String PRISM = "Circuitry_Core_Prism";
    private static final String SILICON = "Circuitry_Silicon";
    private static final int SINGLE_BEAM = 10, FOUR_BEAMS = 11;
    private static final int HAND_FED = 12;
    private static final int LENS_TARGET = 17;
    private static final List<String> CRYSTALS = List.of("Iron", "Copper", "Silver", "Gold", "Thorium",
        "Cobalt", "Adamantite", "Mithril", "Onyxium", "Prisma");

    private int cx(int i) { return x + 3 + 5 * (i % 22 % COLUMNS); }
    // Keep the open lane for the live mining laser directly beyond station 17.
    private int cz(int i) { return z + 3 + 5 * (i % 22 / COLUMNS); }
    private int cy(int i) { return y + 6 * (i / 22); }
    private AtomicForge forge(int i) { return AtomicForges.at(world, cx(i), cy(i), cz(i)); }
    private String state(int i) { return Blocks.state(world, cx(i), cy(i), cz(i)); }
    private SignalReadings.Reading reading(int i, Kind kind) {
        return SignalReadings.read(world, cx(i) - 1, cy(i), cz(i), kind);
    }

    int schedule() {
        int rate = world.getTps(), start = 3 * rate + 40;
        test.step(0, this::clear);
        test.step(6, this::place);
        for (int row = 0; row < ROWS; row++) {
            int first = row * COLUMNS;
            test.step(12 + 2 * row, () -> assemble(first));
        }
        test.step(16, this::sealed);
        test.step(16 + rate, () -> test.expect(Assembly.UNFOLD.equals(state(0)),
            "the forge opens its induction chamber after fitting the ring"));
        test.step(start - 8, this::ports);
        test.step(start - 7, this::automatic);
        test.step(start - 5, this::load);
        test.step(start - 1, this::starved);
        int highest = ForgeRecipe.ALL.stream().mapToInt(ForgeRecipe::energy).max().orElseThrow();
        for (int paid = 0; paid < highest; paid += 4096) {
            int offset = paid;
            test.step(start + paid / 4096, () -> charge(offset));
        }
        for (int n = 0; n < 20; n++) {
            int pulse = n;
            test.step(start + n, () -> {
                if (pulse == 4) optical(); // Observe four paid pulses before depositing the fifth.
                beam(SINGLE_BEAM, 1);
                if (pulse < 5) beam(FOUR_BEAMS, 4);
            });
        }
        test.step(start + 8, () -> test.expect(forge(FOUR_BEAMS).speedFactor() == 1
            && forge(FOUR_BEAMS).status() == Status.COOLING && forge(FOUR_BEAMS).getAmount() == 0
            && forge(SINGLE_BEAM).progressShare() < forge(FOUR_BEAMS).progressShare(),
            "the optical bonus expires when the last beam stops while quenching continues"));
        test.step(start + 8, this::heating);
        test.step(start + 10, this::interrupt);
        test.step(start + 23, this::stalled);
        test.step(start + 32, this::resume);
        test.step(start + 4 * rate / 3, this::cooling);
        test.step(start + 38, () -> test.place(cx(6) - 1, y, cz(6), "air", UP));
        test.step(start + 45, this::apart);
        test.step(start + 58, () -> test.place(cx(6) - 1, y, cz(6), PRISM, UP));
        test.step(start + 70 + 3 * rate, this::refitted);
        // The longest quench must fit even on a ring with no upgraded cores.
        int longest = ForgeRecipe.ALL.stream().mapToInt(ForgeRecipe::steps).max().orElseThrow();
        int end = start + 65 + Math.ceilDiv(longest * rate, 20);
        for (int row = 0; row < ROWS; row++) {
            int first = row * COLUMNS;
            test.step(end - ROWS + row, () -> verify(first));
        }
        test.step(end - 3, () -> test.place(cx(3), y + 1, cz(3), "Signals_Constant", UP));
        test.step(end, this::dryLoad);
        test.step(end + 7, this::dryHold);
        test.step(end + 14, this::dryComplete);
        test.step(end + 16, this::breakMixed);
        test.step(end + 26, this::placeMixed);
        test.step(end + 34, () -> {
            test.expect(forge(1).getAmount() == 5120 && forge(1).laserEnergy() == 1024,
                "placing a broken mixed forge restores both balances exactly once");
            test.expect(forge(5).getAmount() == 5120 && forge(5).laserEnergy() == 0
                && forge(6).getAmount() == 5120 && forge(6).laserEnergy() == 0,
                "legacy energy and optical tags above the stored total give no optical credit");
        });
        end += 38;
        // The industry run has a dedicated operator. Other suites manage their own shared visitors.
        if ("industry".equals(System.getProperty("infinite.test"))) {
            var visitor = new PretendPlayer(57);
            test.step(8, this::lens);
            test.step(16, () -> test.place(cx(LENS_TARGET), y, cz(LENS_TARGET) + 4, Cores.FRAME, UP));
            test.step(start, () -> {
                visitor.join();
                test.when(visitor::hasJoined, 10 * rate, () -> visitor.keepUp(true));
            });
            test.step(end, () -> aim(visitor));
            end += 4 * rate;
        }
        test.step(end, this::clear);
        return end;
    }

    private void lens() {
        int bx = cx(LENS_TARGET), bz = cz(LENS_TARGET);
        for (int dz = 2; dz <= 5; dz++) clear(bx, y, bz + dz);
        for (var rotation : RotationTuple.VALUES) {
            if (Blocks.rotate(rotation, 0, 1, 0).y == 1 && Blocks.rotate(rotation, 0, 0, 1).z == -1) {
                test.expect(Blocks.place(world, bx, y, bz + 5, MiningMachines.LASER, rotation),
                    "face the optical transmitter toward the nearest forge frame");
                return;
            }
        }
        test.fail("a north-facing mining laser needs a valid rotation");
    }

    private void aim(PretendPlayer visitor) {
        int bx = cx(LENS_TARGET), bz = cz(LENS_TARGET);
        var lens = MiningMachines.at(world, bx, y, bz + 5);
        var receiver = forge(LENS_TARGET);
        if (!test.expect(visitor.hasJoined() && lens != null && receiver.getAmount() == 0,
                "the optical operator and discharged forge are ready")) return;
        visitor.stand(bx + .5, y + 1, bz + 5.5);
        var owner = visitor.ref().getUuid();
        long source = BlockPos.pack(bx, y, bz + 5), frame = BlockPos.pack(bx, y, bz + 1);
        if (!test.expect(LinkTool.use(world, owner, source, false) == LinkTool.Result.LENS
            && LinkTool.use(world, owner, frame, false) == LinkTool.Result.AIMED && !lens.running()
            && lens.aim() == BlockPos.pack(0, 0, -4) && AtomicForges.at(world, bx, y, bz + 1) == receiver,
            "the saved beam targets the exposed frame on the near side of the forge")) return;
        test.place(bx, y, bz + 3, "Rock_Stone", UP);
        lens.setEnergy(1_024);
        test.expect(QuarryWork.configure(world, bx, y, bz + 5, visitor.ref(), QuarryWork.Action.START),
            "authorize optical power from an assembled mining laser");
        test.later(6, () -> {
            test.expect(lens.status() == MiningMachine.Status.BLOCKED && receiver.getAmount() == 0
                && lens.getAmount() == 1_024 && "Rock_Stone".equals(Blocks.type(world, bx, y, bz + 3).getId()),
                "a blocked optical feed does not mine its obstruction or spend the laser reserve");
            clear(bx, y, bz + 3);
        });
        test.later(world.getTps(), () -> {
            test.expect(lens.getAmount() == 0 && receiver.getAmount() == 1_024
                && receiver.laserEnergy() == 1_024 && AtomicForges.at(world, bx, y, bz + 1) == receiver,
                "the physical beam charges through the near edge without breaking the core, got "
                    + lens.status() + " and " + receiver.getAmount() + " E");
            feedDry(LENS_TARGET);
            lens.setEnergy(receiver.opticalCost() - 1_024);
        });
        test.later(3 * world.getTps(), () -> {
            var product = receiver.output().getItemStack((short) 0);
            test.expect(lens.getAmount() == 0 && receiver.getAmount() == 0 && receiver.laserEnergy() == 0
                && receiver.water() == 0 && receiver.input().isEmpty() && !ItemStack.isEmpty(product)
                && receiver.recipe().product().equals(product.getItemId()) && product.getQuantity() == receiver.recipe().count(),
                "one physical laser pays the entire recipe and produces two dusts without pipes or a cable");
            if (lens.running()) QuarryWork.configure(world, bx, y, bz + 5, visitor.ref(), QuarryWork.Action.STOP);
            clear(bx, y, bz + 5);
            clear(bx, y, bz + 4);
        });
    }

    private void clear() {
        for (int i = 0; i < COUNT; i++) {
            clear(cx(i), cy(i) + 1, cz(i));
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    clear(cx(i) + dx, cy(i), cz(i) + dz);
                }
            }
        }
    }

    private void clear(int bx, int by, int bz) {
        if (Blocks.type(world, bx, by, bz) != BlockType.EMPTY) {
            Blocks.place(world, bx, by, bz, "air", UP);
        }
    }

    private void place() {
        for (String recipe : List.of("Reactor_Wall", "Silvered_Carbon", "Logic_Phase", "Phase_Anchor", "Anchor_Soul", "Starsteel_Anchor")) {
            test.expect(ForgeRecipe.ALL.stream().anyMatch(r -> r.id().equals(recipe)), "forge includes " + recipe);
        }
        test.expect(COUNT >= 39 && ForgeRecipe.ALL.stream().map(ForgeRecipe::id).distinct().count() == COUNT,
            "the forge has distinct persistent IDs including both uranium recipes");
        for (int i = 0; i < COUNT; i++) {
            test.place(cx(i), cy(i), cz(i), AtomicForges.ID, UP);
        }
    }

    private void assemble(int first) {
        for (int i = first; i < Math.min(COUNT, first + COLUMNS); i++) {
            if (i == 0) {
                var outlines = Assemblies.of(world).missing(cx(i), cy(i), cz(i));
                test.expect(outlines.size() == 8 && outlines.stream().allMatch(spot -> Cores.FRAME.equals(spot.part())
                    && BlockPos.y(spot.pos()) == y && spot.accepts(PRISM)), "flat forge ring outlines eight graded frames");
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dz != 0) {
                        boolean prism = i == 3 || i == 2 && dx == 1 && dz == 1;
                        test.place(cx(i) + dx, cy(i), cz(i) + dz, prism ? PRISM : Cores.FRAME, UP);
                    }
                }
            }
        }
    }

    private void sealed() {
        test.expect(Assembly.FIT.equals(state(0)) && !Assemblies.isReady(world, cx(0), y, cz(0))
            && EnergyLookup.find(world, cx(0), y, cz(0), UP) == null
            && FluidLookup.find(world, cx(0), y, cz(0), EAST) == null
            && ItemLookup.find(world, cx(0) - 1, y, cz(0), DOWN) == null,
            "the forge seals all three interfaces during fitting");
    }

    private void ports() {
        int bx = cx(0), bz = cz(0);
        var station = forge(0);
        var supply = EnergyLookup.find(world, bx + 1, y, bz, EAST);
        var top = ItemLookup.find(world, bx, y, bz - 1, UP);
        var bottom = ItemLookup.find(world, bx, y, bz + 1, DOWN);
        var side = FluidLookup.find(world, bx - 1, y, bz, WEST);
        test.expect(AtomicForges.at(world, bx - 1, y, bz + 1) == station && Assembly.BUILT.equals(state(0))
            && station.speedFactor() == 1 && forge(2).speedFactor() == 1.075f && forge(3).speedFactor() == 1.6f,
            "cores share storage and mixed grades accelerate the forge proportionally");
        test.expect(supply != null && supply.insert(Long.MAX_VALUE, true) == 4096 && supply.getAmount() == 0
            && !supply.canExtract() && BlockSides.nextEnergy(world, bx + 1, y, bz, EAST) == SideMode.OFF
            && EnergyLookup.find(world, bx, y, bz, EAST) == null
            && BlockSides.nextEnergy(world, bx, y, bz, EAST) == SideMode.IMPORT,
            "forge energy simulation, isolation and shared wrench settings");
        test.expect(top != null && top.canInsert() && !top.canExtract() && bottom != null && !bottom.canInsert()
            && bottom.canExtract() && ItemLookup.find(world, bx, y, bz, SOUTH) == null
            && top.insert(new ItemStack("Circuitry_Plastic"), true) == 1
            && top.insert(new ItemStack("Rock_Stone"), false) == 0
            && top.insert(new ItemStack(SILICON, 2), true) == 2 && station.input().isEmpty(),
            "upper trays recognise alternate recipes in simulation and reject non-ingredients");
        test.expect(side != null && side.canInsert() && !side.canExtract() && side.insert("Lava", 1, false) == 0
            && side.insert("Water", Integer.MAX_VALUE, true) == 4000 && station.water() == 0
            && FluidLookup.find(world, bx, y, bz, UP) == null && FluidLookup.find(world, bx, y, bz, DOWN) == null,
            "only horizontal faces accept water and none drain it");
    }

    private void automatic() {
        for (var recipe : ForgeRecipe.ALL) {
            boolean ok = true;
            for (int first = 0; first < 3; first++) for (int delta : new int[]{1, 2}) {
                var machine = new AtomicForge();
                var feed = machine.port(UP);
                for (int n = 0; n < 3; n++) {
                    int slot = (first + n * delta) % 3;
                    var stack = new ItemStack(recipe.ingredient(slot), recipe.quantity(slot));
                    int selected = machine.selected();
                    var held = Containers.stacks(machine.input());
                    ok &= feed.insert(stack, true) == stack.getQuantity() && machine.selected() == selected
                        && held.equals(Containers.stacks(machine.input()))
                        && feed.insert(stack, false) == stack.getQuantity();
                }
                ok &= machine.recipe() == recipe;
                for (short slot = 0; slot < 3; slot++) {
                    var item = machine.input().getItemStack(slot);
                    ok &= !ItemStack.isEmpty(item) && recipe.ingredient(slot).equals(item.getItemId())
                        && recipe.quantity(slot) == item.getQuantity();
                }
            }
            test.expect(ok, "the upper port selects " + recipe.id() + " in all six input orders without a menu click");
        }
        var forge = new AtomicForge();
        var steel = new ItemStack("Circuitry_Ingot_Starsteel");
        test.expect(forge.select(6) && !forge.takes(0, steel) && forge.takes(2, steel)
            && forge.port(UP).insert(steel, false) == 1
            && forge.selected() == 6 && !ItemStack.isEmpty(forge.input().getItemStack((short) 2)),
            "an explicit Prism Array selection keeps Starsteel in its third tray");
        test.expect(forge.insert(4096, false) == 4096 && forge.insert(1, false) == 0
            && forge.laser(Long.MAX_VALUE, true) == forge.getCapacity() - 4096 && forge.getAmount() == 4096
            && forge.laser(Long.MAX_VALUE, false) == forge.getCapacity() - 4096 && forge.laser(1, false) == 0,
            "the optical inlet respects buffer capacity and has an independent budget from the cable");
        var phases = new ItemStack("Circuitry_Phase_Processor", 2);
        var silvered = new ItemStack("Circuitry_Ingot_Silvered_Adamantite");
        var board = new ItemStack("Circuitry_Logic_Board");
        var wafers = new ItemStack("Circuitry_Silicon_Wafer", 2);
        var boardCharge = new AtomicForge();
        test.expect(boardCharge.port(UP).insert(board, false) == 1 && boardCharge.port(UP).insert(wafers, false) == 2
                && "Circuitry_Phase_Processor".equals(boardCharge.recipe().product()) && boardCharge.recipe().count() == 1
                && "Board_Phase".equals(boardCharge.recipe().id()) && boardCharge.opticalCost() == 5120,
            "one Logic Board and two Silicon Wafers can make a Phase Processor directly");
        var oldBatch = new AtomicForge();
        test.expect(oldBatch.select(4) && oldBatch.port(UP).insert(board.withQuantity(2), false) == 2,
            "choose the three-processor batch and supply two Logic Boards");
        var prior = restore(oldBatch);
        test.expect(prior.port(UP).insert(wafers, false) == 2 && prior.selected() == 4
                && prior.port(UP).insert(new ItemStack("Circuitry_Plastic"), true) == 1
                && prior.selected() == 4 && ItemStack.isEmpty(prior.input().getItemStack((short) 2)),
            "saved bulk order retains its selection and keeps the third tray free for plastic");
        var choice = new AtomicForge();
        test.expect(choice.select(5) && choice.port(UP).insert(phases, false) == 2,
            "choose the bulk Logic Array charge before delivering two processors");
        for (var saved : List.of(restore(choice), choice.clone())) {
            test.expect(saved.port(UP).insert(silvered, false) == 1 && saved.selected() == 5
                && phases.equals(saved.input().getItemStack((short) 0))
                && silvered.equals(saved.input().getItemStack((short) 1)),
                "the restored explicit bulk charge ignores a complete but different two-material recipe");
        }
        var stocked = new AtomicForge();
        var silicon = new ItemStack(SILICON, 2).withMetadata("Sample", Codec.STRING, "stored");
        var source = stocked.port(UP);
        test.expect(source.insert(silicon, false) == 2 && source.insert(new ItemStack("Circuitry_Crystal_Copper"), false) == 1
            && silicon.equals(stocked.input().getItemStack((short) 2)) && ItemStack.isEmpty(stocked.input().getItemStack((short) 1)),
            "a first split delivery can merge into the third tray without losing its label or amount");
        var blocked = new AtomicForge();
        var full = silicon.withQuantity(silicon.getItem().getMaxStack());
        blocked.port(UP).insert(full, false);
        blocked.port(UP).insert(full, false);
        test.expect(blocked.port(UP).insert(new ItemStack("Circuitry_Crystal_Copper"), false) == 0
            && full.equals(blocked.input().getItemStack((short) 1)) && full.equals(blocked.input().getItemStack((short) 2)),
            "a charge that cannot safely rearrange two full trays is rejected intact");
    }

    private void load() {
        for (int i = 0; i < COUNT; i++) {
            var f = forge(i);
            var r = ForgeRecipe.ALL.get(i);
            var items = ItemLookup.find(world, cx(i) - 1, cy(i), cz(i), UP);
            boolean fed = true;
            boolean phasePair = "Logic_Phase".equals(r.id());
            if (phasePair) {
                // Two clicks resemble part of the larger Logic Array charge until both are present.
                fed = f.input().addItemStackToSlot((short) 0, new ItemStack(r.ingredient(1), 2), false, true).succeeded()
                    && f.input().addItemStackToSlot((short) 1, new ItemStack(r.ingredient(0)), false, true).succeeded();
            }
            for (int n = 0; !phasePair && n < 3; n++) {
                int slot = i == 0 ? n : 2 - n;
                if (i == HAND_FED) {
                    // Silicon arrives first in tray two. The crystal and dust only disambiguate it later.
                    short tray = (short) (slot == 2 ? 1 : slot == 1 ? 2 : 0);
                    fed &= f.input().addItemStackToSlot(tray, new ItemStack(r.ingredient(slot)), false, true).succeeded();
                } else if (i == 0 && slot > 0) {
                    // A player can deposit both silicon pieces into a single tray in one click.
                    if (slot == 1) {
                        fed &= f.input().addItemStackToSlot((short) 1, new ItemStack(SILICON, 2), false, true).succeeded();
                    }
                } else {
                    var stack = new ItemStack(r.ingredient(slot), r.quantity(slot));
                    fed &= items != null && items.insert(stack, false) == r.quantity(slot);
                }
            }
            var bath = FluidLookup.find(world, cx(i), cy(i), cz(i) + 1, SOUTH);
            int amount = r.water() - (i == 4 ? 1 : 0);
            test.expect(fed && (i == HAND_FED || phasePair || f.recipe() == r)
                && bath != null && bath.insert("Water", amount, false) == amount,
                "load the full charge for " + r.id());
        }
    }

    private void starved() {
        for (int i = 0; i < COUNT; i++) {
            if ("Logic_Phase".equals(ForgeRecipe.ALL.get(i).id())) {
                test.expect(forge(i).selected() == i && forge(i).status() == Status.NO_ENERGY,
                    "two manually loaded processors and one silvered ingot resolve to the complete charge");
            }
        }
        test.expect(forge(HAND_FED).selected() == HAND_FED && forge(HAND_FED).status() == Status.NO_ENERGY
            && SILICON.equals(forge(HAND_FED).input().getItemStack((short) 2).getItemId()),
            "automatic detection reorders ambiguous manual deposits before spending any heat");
        test.expect(forge(0).status() == Status.NO_ENERGY && !forge(0).select(1)
            && forge(0).input().getItemStack((short) 1).getQuantity() == 1
            && forge(0).input().getItemStack((short) 2).getQuantity() == 1
            && forge(1).status() == Status.NO_ENERGY && forge(4).status() == Status.NEED_WATER,
            "a split stack or two single inserts fills both identical trays and locks incompatible choices");
    }

    private void charge(int paid) {
        boolean accepted = true;
        for (int i = 0; i < COUNT; i++) {
            if (i == SINGLE_BEAM || i == FOUR_BEAMS) continue;
            int amount = Math.min(4096, ForgeRecipe.ALL.get(i).energy() - paid);
            if (amount > 0) {
                var supply = EnergyLookup.find(world, cx(i) + 1, cy(i), cz(i), EAST);
                accepted &= supply != null && supply.insert(amount, false) == amount;
            }
        }
        if (!accepted || paid == 0) {
            test.expect(accepted && forge(0).insert(1, false) == 0,
                "all forge faces share a 4,096 E/t budget at payment " + paid);
        }
    }

    private void beam(int index, int beams) {
        var machine = AtomicForges.at(world, cx(index) + 1, y, cz(index));
        for (int n = 0; n < beams; n++) {
            if (machine == null || machine.laser(1_024, false) != 1_024) {
                test.fail("forge " + index + " rejected optical input on the fitted ring");
                break;
            }
        }
    }

    private void optical() {
        var one = forge(SINGLE_BEAM);
        var four = forge(FOUR_BEAMS);
        float extra = world.getTps() / 20f;
        int single = Math.round(one.progressShare() * one.recipe().steps());
        int combined = Math.round(four.progressShare() * four.recipe().steps());
        int cable = Math.round(forge(12).progressShare() * forge(12).recipe().steps());
        // The lens gets four 1,024 E pulses. At 20 TPS the ordinary cable also
        // funds exactly four steps, so one lens cannot spend a fifth step.
        test.expect(one.speedFactor() == 1 + extra && four.speedFactor() == 1 + 4 * extra
            && single == 4 && combined == 16 && cable == 80 / world.getTps()
            && one.getAmount() == 0 && four.getAmount() == 0,
            "four pulses buy exactly four or sixteen steps at " + one.speedFactor() + "x and "
                + four.speedFactor() + "x, delivered " + single + "/" + combined + " versus " + cable + " by cable, reserves "
                + one.getAmount() + "/" + four.getAmount());
        test.expect(one.busy() && one.port(UP).insert(new ItemStack("Circuitry_Crystal_Gold"), false) == 0
            && one.selected() == SINGLE_BEAM, "automatic matching never transfers paid heat to another recipe");
    }

    private static AtomicForge restore(AtomicForge f) {
        return AtomicForge.CODEC.decode(AtomicForge.CODEC.encode(f, new ExtraInfo()), new ExtraInfo());
    }

    private void feedDry(int i) {
        var feed = ItemLookup.find(world, cx(i), cy(i), cz(i), UP);
        var recipe = ForgeRecipe.ALL.get(i);
        for (int tray = 2; tray >= 0; tray--) {
            var stack = new ItemStack(recipe.ingredient(tray), recipe.quantity(tray));
            test.expect(feed != null && feed.insert(stack, false) == stack.getQuantity(),
                "load dry " + recipe.id() + " tray " + tray);
        }
    }

    /** Reuse all the working rings after their wet batches, with no replenishment of the bath. */
    private void dryLoad() {
        for (int i = 0; i < COUNT; i++) {
            var f = forge(i);
            test.expect(f.getAmount() == 0 && f.laserEnergy() == 0 && f.water() == 0,
                "wet processing leaves no spendable optical credit for " + f.recipe().id());
            feedDry(i);
            if (i == 1) {
                test.expect(f.insert(4096, false) == 4096 && f.fluidPort(NORTH).insert("Water", 1, false) == 1,
                    "add a cable reserve and one mB to the second dry fixture");
            }
            if (i == 2) f.setEnergy(262_144);
            if (i == 4) f.output().setItemStackForSlot((short) 0, new ItemStack("Ingredient_Stick"), false);
            int threshold = switch (f.recipe().id()) {
                case "Silicon_Wafer", "Phase_Processor", "Board_Phase", "Uranium_Gem", "Uranium_Gem_Raw" -> 5 * 1024;
                default -> f.recipe().energy();
            };
            test.expect(f.opticalCost() == threshold, "dry charge for " + f.recipe().id() + " requires " + threshold + " E");
            int dose = threshold - (i == 1 ? 1 : 0);
            long before = f.getAmount();
            test.expect(f.laser(dose, true) == dose && f.getAmount() == before && f.laserEnergy() == 0
                && f.laser(dose, false) == dose && f.getAmount() == before + dose && f.laserEnergy() == dose,
                "simulate then settle optical input for " + f.recipe().id());
        }
    }

    private void dryHold() {
        var mixed = forge(1);
        test.expect(mixed.status() == Status.FOCUSING && mixed.laserEnergy() == mixed.opticalCost() - 1
            && mixed.getAmount() == mixed.opticalCost() + 4095 && mixed.water() == 1 && mixed.output().isEmpty()
            && !mixed.input().isEmpty() && !mixed.working(), "a cable reserve cannot replace the last E of a dry optical charge");
        for (var copy : new AtomicForge[]{mixed.clone(), restore(mixed)}) {
            test.expect(copy.laserEnergy() == mixed.opticalCost() - 1 && copy.laser(1, false) == 1
                && copy.getAmount() == mixed.opticalCost() + 4096 && mixed.laserEnergy() == mixed.opticalCost() - 1,
                "partial optical and cable balances stay separate across copy and reload");
        }
        test.expect(mixed.laser(1, false) == 1, "supply the last E from a beam");
        for (int i : new int[]{3, 4}) {
            var f = forge(i);
            test.expect(f.status() == (i == 3 ? Status.PAUSED : Status.FULL) && f.laserEnergy() == f.opticalCost()
                && f.getAmount() == f.opticalCost() && !f.input().isEmpty(), "a dry charge waits for " + (i == 3 ? "the signal" : "product room"));
        }
        test.place(cx(3), y + 1, cz(3), "air", UP);
        forge(4).output().removeItemStackFromSlot((short) 0);
    }

    private void dryComplete() {
        for (int i = 0; i < COUNT; i++) {
            var f = forge(i);
            var r = ForgeRecipe.ALL.get(i);
            var output = f.port(DOWN);
            var batch = output.extract(Integer.MAX_VALUE, stack -> true, false);
            long wire = i == 1 ? 4096 : i == 2 ? 262_144 : 0;
            test.expect(f.input().isEmpty() && !f.busy() && f.laserEnergy() == 0 && f.getAmount() == wire
                && f.water() == (i == 1 ? 1 : 0) && !ItemStack.isEmpty(batch) && r.product().equals(batch.getItemId())
                && batch.getQuantity() == r.count() && output.extract(1, stack -> true, false) == null,
                "dry laser batch " + r.id() + " spends exactly " + f.opticalCost() + " optical E and leaves the bath and cable reserve intact");
        }
    }

    private void breakMixed() {
        var mixed = forge(1);
        test.expect(mixed.laser(1024, false) == 1024 && mixed.getAmount() == 5120,
            "add a partial optical charge to a cable reserve before breaking the controller");
        var pos = new Vector3i(cx(1), y, cz(1));
        var type = Blocks.type(world, pos.x, y, pos.z);
        var drops = type.getGathering().getBreaking();
        BlockHarvestUtils.naturallyRemoveBlock(pos, type, 0, drops.getQuantity(), drops.getItemId(),
            drops.getDropListId(), 0, Blocks.sectionRef(world, pos.x, y, pos.z),
            world.getEntityStore().getStore(), world.getChunkStore().getStore());
        clear(cx(5), y, cz(5));
        clear(cx(6), y, cz(6));
    }

    private void placeMixed() {
        var items = new SimpleItemContainer((short) 12);
        DroppedItems.collect(world, new Vector3d(cx(1) - 2, y - 30, cz(1) - 2),
            new Vector3d(cx(1) + 3, y + 4, cz(1) + 3), ContainerPort.of(items));
        var found = Containers.stacks(items).stream().filter(s -> AtomicForges.ID.equals(s.getItemId())).toList();
        if (!test.expect(found.size() == 1 && ItemEnergy.get(found.getFirst()) == 5120,
                "the broken controller carries one complete 5,120 E reserve")) return;
        placeController(1, found.getFirst());
        var old = ItemEnergy.with(new ItemStack(AtomicForges.ID), 5120, 262_144);
        placeController(5, old);
        placeController(6, old.withMetadata("CircuitryForgeLaserEnergy", Codec.LONG, 5121L));
    }

    private void placeController(int i, ItemStack item) {
        var pos = new Vector3i(cx(i), cy(i), cz(i));
        KeepEnergy.place(world, new PlaceBlockEvent(null, item, pos, RotationTuple.NONE));
        test.place(pos.x, y, pos.z, AtomicForges.ID, UP);
    }

    private void heating() {
        var f = forge(0);
        test.expect(f.status() == Status.HEATING && f.busy() && f.working() && !f.canCancel()
            && !f.select(1) && f.inPerTick() > 0 && f.usedPerTick() > 0 && f.heatShare() > 0
            && "Working".equals(state(0)) && reading(0, Kind.ACTIVITY).level() == 15
            && reading(0, Kind.ITEMS).level() > 0 && reading(0, Kind.FLUID).amount() == f.requiredWater()
            && reading(0, Kind.ENERGY).amount() == f.getAmount()
            && Inspector.inspect(world, cx(0) + 1, y, cz(0)).stream().anyMatch(line -> line.contains("Heating")),
            "heating, Probe, rates and all comparator modes agree on a fitted core");
        var partial = forge(1);
        for (var copy : new AtomicForge[]{partial.clone(), restore(partial)}) {
            test.expect(copy.progressShare() == partial.progressShare() && copy.getAmount() == partial.getAmount()
                && copy.selected() == 1 && copy.water() == partial.water() && copy.input() != partial.input()
                && copy.input().removeItemStackFromSlot((short) 0).succeeded() && copy.cancel() && !copy.busy()
                && copy.getAmount() == partial.getAmount() && copy.water() == partial.water() && partial.busy()
                && !ItemStack.isEmpty(partial.input().getItemStack((short) 0)),
                "venting a separate restored batch keeps materials and never refunds paid heat");
        }
    }

    private void interrupt() {
        test.place(cx(1), y + 1, cz(1), "Signals_Constant", UP);
        var jam = forge(5);
        var one = new ItemStack(jam.recipe().product());
        jam.output().setItemStackForSlot((short) 0, one.withQuantity(one.getItem().getMaxStack() - jam.recipe().count() + 1), false);
        forge(7).input().removeItemStackFromSlot((short) 1);
    }

    private void stalled() {
        var dry = forge(4);
        test.expect(dry.status() == Status.NEED_WATER && !dry.busy() && dry.getAmount() == dry.cost()
            && FluidLookup.find(world, cx(4), y, cz(4) + 1, SOUTH).insert("Water", 1, false) == 1,
            "one missing mB prevents heating and topping up admits the batch");
        for (int i : new int[]{1, 5, 7}) {
            var f = forge(i);
            Status expected = i == 1 ? Status.PAUSED : i == 5 ? Status.FULL : Status.NEED_ITEMS;
            float work = f.progressShare();
            test.expect(f.status() == expected && f.busy() && !f.working() && Assembly.BUILT.equals(state(i))
                && reading(i, Kind.ACTIVITY).level() == 0 && !f.select(0), "forge halts safely on " + expected);
            test.later(6, () -> test.expect(forge(i).progressShare() == work && forge(i).water() == f.requiredWater(),
                "forge keeps paid work and the entire bath on " + expected));
        }
    }

    private void resume() {
        test.place(cx(1), y + 1, cz(1), "air", UP);
        var out = ItemLookup.find(world, cx(5), y, cz(5), DOWN);
        var feed = ItemLookup.find(world, cx(7), y, cz(7), UP);
        var r = forge(7).recipe();
        test.expect(out.extract(1, stack -> true, false) != null
            && feed.insert(new ItemStack(r.ingredient(1), r.quantity(1)), false) == r.quantity(1),
            "free one space for the whole yield and replace a withdrawn ingredient");
    }

    private void cooling() {
        var f = forge(0);
        var copy = restore(f);
        test.expect(f.status() == Status.COOLING && "Cooling".equals(state(0)) && f.heatShare() > 0
            && f.heatShare() < 1 && copy.heatShare() == f.heatShare() && copy.getAmount() == 0
            && copy.water() == 125 && !copy.input().isEmpty() && copy.output().isEmpty(),
            "cooling retains the full charge until commit and requires no extra energy");
    }

    private void apart() {
        var f = forge(6);
        float progress = f.progressShare();
        long energy = f.getAmount();
        test.expect(progress > 0 && f.status() == Status.PAUSED && !Assemblies.isReady(world, cx(6), y, cz(6))
            && ItemLookup.find(world, cx(6), y, cz(6), DOWN) == null, "a lost frame disconnects the forge");
        test.later(8, () -> test.expect(forge(6).progressShare() == progress && forge(6).getAmount() == energy
            && !forge(6).input().isEmpty(), "the incomplete frame spends nothing and keeps its charge"));
    }

    private void refitted() {
        var f = forge(6);
        test.expect(f.status() == Status.HEATING && f.speedFactor() == 1.075f && f.busy(),
            "a higher grade replacement continues the same batch");
    }

    private void verify(int first) {
        for (int i = first; i < Math.min(COUNT, first + COLUMNS); i++) {
            var f = forge(i);
            var saved = restore(f);
            var r = ForgeRecipe.ALL.get(i);
            int expected = i == 5 ? new ItemStack(r.product()).getItem().getMaxStack() : r.count();
            var out = ItemLookup.find(world, cx(i), cy(i), cz(i) + 1, DOWN);
            var preview = out.extract(expected, stack -> r.product().equals(stack.getItemId()), true);
            var stack = out.extract(expected, item -> true, false);
            if (i >= 10 && i < 10 + CRYSTALS.size()) {
                var metal = CRYSTALS.get(i - 10);
                test.expect(r.ingredient(0).equals("Circuitry_Crystal_" + metal) && r.quantity(0) == 1
                    && r.ingredient(1).equals("Circuitry_Carbon_Dust") && r.quantity(1) == 1
                    && r.ingredient(2).equals(SILICON) && r.quantity(2) == 1 && !ItemStack.isEmpty(stack)
                    && ("Circuitry_Dust_" + metal).equals(stack.getItemId()) && stack.getQuantity() == 2,
                    "one " + metal + " crystal, carbon dust and silicon yield exactly two dusts");
            }
            test.expect(saved.selected() == i && !saved.busy() && saved.getAmount() == 0 && saved.water() == 0
                && saved.input().isEmpty() && !saved.output().isEmpty() && preview != null && preview.getQuantity() == expected
                && stack != null && r.product().equals(stack.getItemId()) && stack.getQuantity() == expected
                && out.extract(1, item -> true, false) == null && f.output().isEmpty(),
                r.id() + " costs exactly " + r.energy() + " E and " + r.water() + " mB and delivers once (" + f.status() + ")");
        }
    }
}
