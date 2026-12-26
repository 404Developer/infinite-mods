package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hytaleinfinite.api.fluid.CanisterUse;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.fluid.FluidPump;
import com.hytaleinfinite.circuitry.fluid.TankItems;
import com.hytaleinfinite.circuitry.machine.Generators;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.interaction.MachinePermissions.Decision.*;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Twelve separated stone basins. Each pump reaches one real source through its current. */
record IndustrialLiquidTests(SelfTest test, World world, int x, int y, int z) {
    private static final String PUMP = "Circuitry_Fluid_Pump";
    private static final String STONE = "Rock_Stone";
    private static final List<String> LIQUIDS = List.of("CrudeOil", "Turbofuel", "Biofuel", "Steam", "HeavyOil",
        "Diesel", "Naphtha", "SulfuricAcid", "SiliconWash", "MineralSlurry", "SheolFire", "StrangeMatter");

    private int a(int i) { return x + 4 + 7 * (i % 4); }
    private int c(int i) { return z + 4 + 9 * (i / 4); }
    private boolean steam(int i) { return "Steam".equals(LIQUIDS.get(i)); }

    void use(PretendPlayer visitor, Runnable done) {
        boolean ready = true;
        for (String id : LIQUIDS) {
            var current = Fluid.getAssetMap().getAsset(id);
            var source = Fluid.getAssetMap().getAsset(WorldLiquids.sourceId(id));
            ready &= test.expect(WorldLiquids.hasSource(id) && source.getTicker() != null && current != null
                && !current.isUnknown() && current.getTicker() != null && !WorldLiquids.source(current)
                && WorldLiquids.source(source) && id.equals(WorldLiquids.liquid(source)) && id.equals(WorldLiquids.liquid(current)),
                id + " has distinct active world source and current assets");
        }
        // No liquid goes into a section while the game saves it, and everything below pours in this one step.
        boolean known = ready;
        test.when(this::unsaved, 20 * world.getTps(), () -> {
            if (test.expect(unsaved(), "the game is between two saves of the yard")) pour(visitor, known, done);
            else done.run();
        });
    }

    private boolean unsaved() {
        for (int a : new int[] {x, x + 30}) for (int b : new int[] {y - 2, y + 5}) for (int c : new int[] {z, z + 30}) {
            var ref = Blocks.sectionRef(world, a, b, c);
            if (ref != null && world.getChunkStore().getStore().getComponent(ref, ChunkSection.getComponentType()).isSaving()) return false;
        }
        return true;
    }

    private void pour(PretendPlayer visitor, boolean ready, Runnable done) {
        clear();
        canisters(visitor);
        if (!ready) {
            done.run();
            return;
        }
        basins();
        var claim = MachinePermissions.register(contact -> {
            if (contact.world() != world || contact.y() != y) return PASS;
            for (int i = 0; i < LIQUIDS.size(); i++) {
                if (contact.x() == a(i) && contact.z() == c(i) + 1) return DENY;
            }
            return PASS;
        });
        test.later(3 * world.getTps(), () -> {
            try {
                inspect();
            } finally {
                claim.close();
            }
            test.later(2 * world.getTps(), () ->
                new LiquidContactTests(test, world, x, y, z).run(visitor, () -> drain(visitor, done)));
        });
    }

    private void clear() {
        for (int b = y + 5; b >= y - 2; b--) {
            for (int a = x + 1; a <= x + 29; a++) for (int c = z + 1; c <= z + 29; c++) {
                if (Fluids.fluid(world, a, b, c) != null) Fluids.set(world, a, b, c, null, 0);
                if (Blocks.type(world, a, b, c) != BlockType.EMPTY) Blocks.place(world, a, b, c, "air", UP);
            }
        }
    }

    private void canisters(PretendPlayer visitor) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var origin = new Vector3d(store.getComponent(actor, TransformComponent.getComponentType()).getPosition());
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var old = new Rotation3f(head.getRotation());
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (bar.getActiveSlot() < 0) bar.setActiveSlot((byte) 0, actor, store);
        var all = InventoryComponent.getCombined(store, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        var backup = new SimpleItemContainer(all.getCapacity());
        Containers.copy(all, backup);
        var items = bar.getInventory();
        short slot = bar.getActiveSlot();
        int a = x + 5, c = z + 27;
        visitor.stand(a - 2.5, y, c + .5);
        head.setRotation(Rotation3f.lookAt(1, 0, 0));
        int b = (int) Math.floor(BlockHit.eye(store, actor).y);
        var at = new Vector3i(a, b, c);
        var empty = new ItemStack(FluidContainers.EMPTY);
        test.place(a + 1, b, c, STONE, UP);
        try {
            all.clear();
            for (String id : LIQUIDS) {
                var full = FluidContainers.fill(empty, id);
                items.setItemStackForSlot(slot, full, false);
                var section = world.getChunkStore().getStore().getComponent(Blocks.sectionRef(world, a, b, c),
                    ChunkSection.getComponentType());
                // Model the short interval in which the asynchronous saver is reading this
                // section. No save of the game's own is under way, so clear the flag right after.
                section.setSaving(true);
                try {
                    test.expect(!Fluids.writeReady(world, a, b, c, WorldLiquids.sourceId(id))
                        && !CanisterUse.use(world, actor) && full.equals(items.getItemStack(slot))
                        && Fluids.fluid(world, a, b, c) == null, id + " waits for the snapshot before accepting a bucket");
                } finally {
                    section.setSaving(false);
                }
                try (var deny = guard(visitor, at, MachinePermissions.Kind.PLACE, id)) {
                    test.expect(!CanisterUse.use(world, actor) && full.equals(items.getItemStack(slot))
                        && Fluids.fluid(world, a, b, c) == null, id + " placement claim protects this cell");
                }
                CanisterTests.FORBID.set(at);
                test.expect(!CanisterUse.use(world, actor) && full.equals(items.getItemStack(slot))
                    && Fluids.fluid(world, a, b, c) == null, id + " cancelled pour keeps the full canister");
                CanisterTests.FORBID.remove();
                boolean poured = test.expect(CanisterUse.use(world, actor) && empty.equals(items.getItemStack(slot))
                    && id.equals(WorldLiquids.liquid(Fluids.fluid(world, a, b, c))) && Fluids.level(world, a, b, c) == 1,
                    id + " pours from a held canister into a visible cell");
                if (!poured) continue;
                section.setSaving(true);
                try {
                    test.expect(!Fluids.writeReady(world, a, b, c, null)
                        && !CanisterUse.use(world, actor) && empty.equals(items.getItemStack(slot))
                        && WorldLiquids.source(Fluids.fluid(world, a, b, c)), id + " cannot be collected during a snapshot");
                } finally {
                    section.setSaving(false);
                }
                try (var deny = guard(visitor, at, MachinePermissions.Kind.USE, id)) {
                    test.expect(!CanisterUse.use(world, actor) && empty.equals(items.getItemStack(slot))
                        && WorldLiquids.source(Fluids.fluid(world, a, b, c)), id + " use claim protects the source");
                }
                CanisterTests.FORBID.set(at);
                test.expect(!CanisterUse.use(world, actor) && empty.equals(items.getItemStack(slot))
                    && WorldLiquids.source(Fluids.fluid(world, a, b, c)), id + " cancelled pickup keeps the source");
                CanisterTests.FORBID.remove();
                test.expect(CanisterUse.use(world, actor) && full.equals(items.getItemStack(slot))
                    && Fluids.fluid(world, a, b, c) == null, id + " restores the exact full canister and its label");
                items.setItemStackForSlot(slot, empty, false);
                if (Fluid.getAssetMap().getAsset(id) != null) {
                    Fluids.set(world, a, b, c, id, 3);
                    test.expect(!CanisterUse.use(world, actor) && empty.equals(items.getItemStack(slot))
                        && Fluids.level(world, a, b, c) == 3, id + " current cannot fill a canister");
                }
                Fluids.set(world, a, b, c, null, 0);
            }
        } finally {
            CanisterTests.FORBID.remove();
            Fluids.set(world, a, b, c, null, 0);
            test.place(a + 1, b, c, "air", UP);
            Containers.copy(backup, all);
            visitor.stand(origin.x, origin.y, origin.z);
            head.setRotation(old);
        }
    }

    private MachinePermissions.Registration guard(PretendPlayer player, Vector3i at, MachinePermissions.Kind kind, String liquid) {
        return MachinePermissions.register(contact -> contact.world() == world && contact.kind() == kind
            && contact.x() == at.x && contact.y() == at.y && contact.z() == at.z
            && CanisterUse.ID.equals(contact.action()) && liquid.equals(contact.product())
            && player.ref().getUuid().equals(contact.builder()) ? DENY : PASS);
    }

    private void basins() {
        for (int i = 0; i < LIQUIDS.size(); i++) {
            int a = a(i), c = c(i);
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                test.place(a + dx, dx == -1 && dz == 0 ? y - 2 : y - 1, c + dz, STONE, UP);
                if (Math.abs(dx) == 2 || Math.abs(dz) == 2) test.place(a + dx, y, c + dz, STONE, UP);
            }
            if (steam(i)) test.place(a, y + 4, c, PUMP, UP);
            else test.place(a + 1, y + 1, c, PUMP, UP);
            String id = LIQUIDS.get(i);
            test.expect(Fluids.set(world, a, y, c, WorldLiquids.sourceId(id), 1), "start one " + id + " spring");
        }
    }

    private boolean current(int i, int dx, int dy, int dz) {
        var fluid = Fluids.fluid(world, a(i) + dx, y + dy, c(i) + dz);
        return !WorldLiquids.source(fluid) && LIQUIDS.get(i).equals(WorldLiquids.liquid(fluid));
    }

    private void inspect() {
        for (int i = 0; i < LIQUIDS.size(); i++) {
            String id = LIQUIDS.get(i);
            test.expect(WorldLiquids.source(Fluids.fluid(world, a(i), y, c(i)))
                && Fluids.fluid(world, a(i), y, c(i) + 1) == null, id + " stays outside a denied cell");
            if (steam(i)) {
                test.expect(current(i, 0, 3, 0) && !current(i, 1, 0, 0) && !current(i, 0, 5, 0)
                    && Fluids.flow(world, a(i), y + 2, c(i)).y == 1, "steam rises only, stopping at the pump");
            } else {
                test.expect(current(i, 1, 0, 0) && current(i, -1, -1, 0) && !current(i, 0, 1, 0)
                    && Fluids.flow(world, a(i) - 1, y - 1, c(i)).y == -1, id + " spreads over stone and runs down the step");
            }
        }
    }

    private FluidPump pump(int i) {
        return FluidPump.at(world, a(i) + (steam(i) ? 0 : 1), y + (steam(i) ? 4 : 1), c(i));
    }

    private void drain(PretendPlayer visitor, Runnable done) {
        var claim = MachinePermissions.register(contact -> contact.world() == world && contact.y() == y
            && PUMP.equals(contact.action()) ? DENY : PASS);
        for (int i = 0; i < LIQUIDS.size(); i++) {
            var p = pump(i);
            test.expect((steam(i) || current(i, 0, 0, 1)) && p != null
                && p.insert(1000, false) == 1000 && p.insert(24, false) == 24, LIQUIDS.get(i) + " reaches its open intake");
        }
        test.later(world.getTps(), () -> {
            try {
                for (int i = 0; i < LIQUIDS.size(); i++) {
                    var p = pump(i);
                    test.expect(p.getAmount() == 1024 && p.fluidPort(UP).amount() == 0
                        && WorldLiquids.source(Fluids.fluid(world, a(i), y, c(i))), LIQUIDS.get(i) + " pump honors a denied source");
                }
            } finally {
                claim.close();
            }
            test.later(5 * world.getTps(), () -> {
                for (int i = 0; i < LIQUIDS.size(); i++) {
                    var p = pump(i);
                    var tank = p.fluidPort(UP);
                    String id = LIQUIDS.get(i);
                    test.expect(id.equals(tank.fluid()) && tank.amount() == 1000 && p.getAmount() == 512,
                        id + " yields only one paid bucket through a current, got " + tank.fluid() + " " + tank.amount());
                    boolean clear = true;
                    for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                        for (int dy = -1; dy <= 3; dy++) clear &= Fluids.fluid(world, a(i) + dx, y + dy, c(i) + dz) == null;
                    }
                    test.expect(clear, id + " has no remaining source or detached current");
                }
                clear();
                if (visitor == null) done.run();
                else rates(done);
            });
        });
    }

    /** One real second of running machines. Pump strokes and combustion follow elapsed
     * time, while the two station sockets have a budget on every server tick. */
    private void rates(Runnable done) {
        int a = x + 4, c = z + 4;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            test.place(a + dx, y - 1, c + dz, STONE, UP);
            if (dx != 0 || dz != 0) test.place(a + dx, y, c + dz, STONE, UP);
        }
        Fluids.set(world, a, y, c, "Water_Source", 1);
        test.place(a, y + 1, c, PUMP, UP);
        test.place(a + 6, y, c, "Circuitry_Fuel_Generator", UP);
        test.place(a + 12, y, c, ChargeStations.ID, UP);
        test.place(a + 18, y, c, ChargeStations.ID, UP);
        test.later(8, () -> {
            var pump = FluidPump.at(world, a, y + 1, c);
            var burner = Generators.at(world, a + 6, y, c);
            var bank = ChargeStations.at(world, a + 12, y, c);
            var fill = ChargeStations.at(world, a + 18, y, c);
            if (!test.expect(pump != null && burner != null && bank != null && fill != null,
                    "assemble four independent rate fixtures")) {
                clear();
                done.run();
                return;
            }
            test.expect(pump.getCapacity() == 20_000 && pump.fluidPort(UP).capacity() == 16_000
                && pump.insert(20_000, true) == 1_000 && pump.insert(1_000, false) == 1_000
                && pump.insert(1_000, false) == 1_000 && pump.insert(1_000, false) == 1_000,
                "give a water pump 3,000 E through its 1,000 E inlet");
            test.expect(burner.port(UP).insert(new ItemStack("Ingredient_Stick"), false) == 1,
                "start the basic generator on exactly one stick");
            bank.setEnergy(500_000);
            test.expect(bank.port(UP).insert(new ItemStack(Equipment.BANK.id()), false) == 1
                && fill.port(UP).insert(new ItemStack("Circuitry_Fluid_Tank"), false) == 1
                && fill.inlet().insert("Turbofuel", 16_000, false) == 16_000,
                "connect a portable bank and separate tank to two live stations");
            int tps = world.getTps();
            test.later(tps, () -> {
                var water = pump.fluidPort(UP);
                test.expect(water.amount() == 4_000 && "Water".equals(water.fluid()) && pump.getAmount() == 952
                    && WorldLiquids.source(Fluids.fluid(world, a, y, c)),
                    "a direct spring gives 4,000 mB per second for 2,048 E at " + tps + " TPS, got " + water.amount());
                test.expect(burner.getAmount() == 1_280, "one second of solid fuel gives 1,280 E at " + tps
                    + " TPS, got " + burner.getAmount());
                test.expect(bank.itemEnergy() == 5_000L * tps && bank.getAmount() + bank.itemEnergy() == 500_000,
                    "a bank receives exactly 5,000 E per server tick at " + tps + " TPS, got " + bank.itemEnergy());
                var fuel = TankItems.contents(fill.input().getItemStack((short) 0));
                test.expect(fuel != null && fuel.amount() == 100 * tps && "Turbofuel".equals(fuel.fluid())
                    && fill.inlet().amount() + fuel.amount() == 16_000,
                    "a tank receives exactly 100 mB per server tick at " + tps + " TPS, got "
                        + (fuel == null ? 0 : fuel.amount()));
                clear();
                done.run();
            });
        });
    }
}
