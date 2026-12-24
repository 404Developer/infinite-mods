package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.selftest.StorageScreenTests.Visit;

/** Exercise the registered commands and server inventory events, including a different character in the same lab. */
record CircuitryGoalTests(SelfTest test, World world, PretendPlayer guest, PretendPlayer neighbour, int x, int y, int z) {
    private static final String[] STOCK = {
        "Circuitry_Fuel_Generator", "Circuitry_Powered_Furnace", "Circuitry_Steam_Turbine", "Circuitry_Pulverizer",
        "Circuitry_Foundry", "Circuitry_Assembler", "Circuitry_Airframe_Runners", "Circuitry_Airframe_Greaves",
        "Circuitry_Utility_Pack", "Circuitry_Airframe_Helmet", "Circuitry_Electric_Drill", "Circuitry_Centrifuge",
        "Circuitry_Plastic", "Circuitry_Augmentation_Station", "Circuitry_Soul_Crucible", "Circuitry_Mining_Laser",
        "Circuitry_Fission_Reactor", "Circuitry_Prism_Dust", "Circuitry_Atomic_Forge", "Circuitry_Ingot_Starsteel",
        "Circuitry_Core_Prism", "Circuitry_Crystal_Gold", "Circuitry_Logic_Array", "Circuitry_Unholy_Intelligence"
    };

    private static void command(PretendPlayer visitor, String suffix) {
        CommandManager.get().handleCommand(visitor.ref(), "circuitry goals" + suffix);
    }

    private boolean saw(String text) {
        return guest.messages().stream().anyMatch(line -> line.contains(text));
    }

    private long notices(PretendPlayer visitor) {
        return visitor.messages().stream().filter(line -> line.startsWith("Circuitry goal complete")).count();
    }

    void run(Runnable then) {
        var ref = guest.ref().getReference();
        var state = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
        var original = state.getMovementStates();
        var motion = new MovementStates();
        motion.onGround = true;
        state.setMovementStates(motion);
        var visit = new Visit(guest, () -> {
            state.setMovementStates(original);
            then.run();
        });
        if (!test.expect(Blocks.type(world, x, y, z) == com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY,
                "the goal walk uses a clear cell")) {
            visit.finish();
            return;
        }
        test.place(x, y, z, "Circuitry_Resource_Node_Iron", Direction.UP);
        guest.stand(x + .5, y + 2, z + .5);
        guest.forgetMessages();
        long previous = notices(neighbour);
        command(guest, "");
        test.later(5, () -> {
            test.expect(saw("Circuitry goals") && saw("0/28") && saw("Cobalt") && saw("1/4"),
                "a new character sees the first seven steps and no workshop progress from the first wearer");
            visit.give(0, new ItemStack("Ore_Cobalt"));
        });
        test.later(11, () -> {
            test.expect(notices(guest) == 0, "goal notifications start quiet");
            command(guest, " notify");
        });
        test.later(16, () -> {
            test.expect(saw("notifications on"), "the wearer opts into personal goal messages");
            visit.give(0, Equipment.charged(new ItemStack(Equipment.DEEP.id()), 8_000));
        });
        test.later(22, () -> {
            test.expect(notices(guest) == 1 && saw("Resonator"), "a charged resonator earns a single survey goal");
            visit.give(0, new ItemStack(Equipment.CRYSTAL.id()));
            visit.give(1, new ItemStack("Ore_Cobalt"));
            command(guest, " 2");
        });
        test.later(28, () -> {
            test.expect(notices(guest) == 1 && saw("2/28") && saw("2/4") && saw("Resource Node"),
                "another resonator and a repeated item keep their existing marks and standing above a node earns nothing");
            guest.stand(x + .5, y + 1, z + .5);
        });
        test.later(34, () -> {
            test.expect(notices(guest) == 2 && notices(neighbour) == previous,
                "standing directly on a Resource Node awards the grounded character alone");
            command(guest, " quiet");
            command(guest, " 3");
        });
        test.later(40, () -> {
            test.expect(saw("notifications off") && saw("3/4") && saw("Soul Crucible"),
                "the third page and silent mode are available independently");
            for (int i = 0; i < 12; i++) visit.give(i, new ItemStack(STOCK[i]));
        });
        test.later(46, () -> {
            for (int i = 0; i < 12; i++) visit.give(i, new ItemStack(STOCK[12 + i]));
            var enchanted = new ItemStack(Equipment.RAILGUN.id());
            for (int i = 0; i < 9; i++) enchanted = Glyph.HARVEST.raise(enchanted, true);
            visit.give(12, enchanted);
            var tenth = Glyph.HARVEST.raise(enchanted, true);
            test.later(9, () -> visit.give(12, tenth));
        });
        test.later(51, () -> command(guest, " 4"));
        test.later(54, () -> test.expect(saw("4/4") && saw("27/28") && saw("Logic Array") && notices(guest) == 2,
            "the fourth page counts removed items and all production branches while rank nine stays unfinished"));
        test.later(60, () -> {
            command(guest, "");
            command(neighbour, "");
        });
        test.later(65, () -> {
            test.expect(saw("28/28") && notices(guest) == 2 && notices(neighbour) == previous
                    && neighbour.messages().stream().anyMatch(line -> line.contains("Circuitry goals") && !line.contains("28/28")),
                "rank ten completes every goal for the owner without sharing or replaying a notification");
            test.place(x, y, z, "air", Direction.UP);
            visit.finish();
        });
    }
}
