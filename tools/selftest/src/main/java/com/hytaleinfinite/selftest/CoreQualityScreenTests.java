package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.ui.DronePage;
import com.hytaleinfinite.circuitry.ui.FieldPage;
import com.hytaleinfinite.circuitry.ui.FuelGeneratorPage;
import com.hytaleinfinite.circuitry.ui.FurnacePage;
import com.hytaleinfinite.circuitry.ui.LargeBatteryPage;
import com.hytaleinfinite.circuitry.ui.LargeGeneratorPage;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import com.hytaleinfinite.circuitry.ui.ProcessingPage;
import com.hytaleinfinite.circuitry.ui.SolarPage;
import com.hytaleinfinite.circuitry.ui.SteamTurbinePage;
import com.hytaleinfinite.circuitry.ui.WorkshopPage;
import java.util.Objects;
import java.util.stream.IntStream;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Read the same F menus a player gets after fitting actual cores to each kind of assembly. */
record CoreQualityScreenTests(SelfTest test, World world, int x, int y, int z) {
    private static final String COPPER = "Circuitry_Core_Copper";
    private static final String PRISM = "Circuitry_Core_Prism";

    int schedule() {
        test.step(0, this::clear);
        var assembler = machine(3, 4, WorkshopPage.ASSEMBLER, WorkshopPage::assembler, "4.50", "0/7", COPPER, PRISM);
        machine(8, 4, WorkshopPage.GRINDER, WorkshopPage::grinder, "3.67", "0/6", COPPER, COPPER, PRISM);
        machine(13, 4, WorkshopPage.FOUNDRY, WorkshopPage::foundry, "1.00", "0/4", Cores.FRAME);
        machine(18, 4, WorkshopPage.CENTRIFUGE, WorkshopPage::centrifuge, null, null);
        machine(23, 4, FurnacePage.ID, FurnacePage::open, null, null);

        machine(3, 10, LargeBatteryPage.ID, LargeBatteryPage::open, "7.00", null, PRISM);
        machine(8, 10, LargeGeneratorPage.ID, LargeGeneratorPage::open, "2.00", null, COPPER);
        machine(13, 10, FuelGeneratorPage.BIO, FuelGeneratorPage::openBio, "7.00", null, PRISM);
        machine(18, 10, FuelGeneratorPage.LAVA, FuelGeneratorPage::openLava, "2.00", null, COPPER);
        machine(23, 10, SolarPage.ID, SolarPage::open, "4.50", null, COPPER, PRISM);

        machine(3, 16, SteamTurbinePage.ID, SteamTurbinePage::open, "7.00", null, PRISM);
        machine(8, 16, ProcessingPage.CHILLER, ProcessingPage::chiller, "2.00", null, COPPER);
        machine(13, 16, ProcessingPage.REFINERY, ProcessingPage::refinery, "2.00", null, COPPER);
        // The five chamber cores average 2.60 independently of the nine copper cores below.
        machine(13, 16, FluidProcessors.CHAMBER, ProcessingPage::refinery, "2.00", null, Cores.FRAME, COPPER, PRISM);
        machine(18, 16, FieldPage.BREAKER, FieldPage::breaker, "4.00", null, Cores.FRAME, PRISM);
        machine(23, 16, FieldPage.PLACER, FieldPage::placer, null, null);

        machine(3, 22, MiningPage.DRILL, MiningPage::drill, "4.50", null, COPPER, PRISM);
        machine(8, 22, MiningPage.LASER, MiningPage::laser, "7.00", null, PRISM);
        machine(13, 22, DronePage.ID, DronePage::open, "2.00", null, COPPER);

        test.step(244, () -> {
            for (var side : new Direction[]{NORTH, SOUTH}) {
                test.expect(Blocks.place(world, assembler.x, y, assembler.z + side.dz, "Circuitry_Capacitor",
                    ModulePlacement.rotation(side.opposite())), "fit a capacitor for the slot display");
            }
        });
        test.step(260, () -> {
            read(assembler, WorkshopPage.ASSEMBLER, WorkshopPage::assembler, "4.50", "2/7");
            for (long pos : Assemblies.parts(world, BlockPos.pack(assembler.x, y, assembler.z))) {
                int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
                var part = Blocks.withoutState(Blocks.type(world, bx, by, bz));
                if (part != null && COPPER.equals(part.getId())) {
                    test.place(bx, by, bz, PRISM, UP);
                }
            }
        });
        test.step(300, () -> read(assembler, WorkshopPage.ASSEMBLER, WorkshopPage::assembler, "7.00", "2/10"));
        test.step(305, this::clear);
        return 306;
    }

    private void clear() {
        for (int dy = 2; dy >= 0; dy--) {
            for (int dx = 1; dx <= 25; dx++) {
                for (int dz = 1; dz <= 24; dz++) {
                    if (Blocks.type(world, x + dx, y + dy, z + dz) != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                    }
                }
            }
        }
    }

    private Vector3i machine(int dx, int dz, String id, BlockScreen.Maker menu, String quality, String slots, String... cores) {
        boolean deck = FluidProcessors.CHAMBER.equals(id);
        var at = new Vector3i(x + dx, deck ? y + 2 : y, z + dz);
        test.step(5, () -> test.place(at.x, at.y, at.z, id, UP));
        test.step(12, () -> {
            var plan = Assembly.of(Blocks.type(world, at.x, at.y, at.z));
            if (FieldPage.PLACER.equals(id)) {
                return;
            }
            test.expect(plan != null && (deck ? ProcessingPage.REFINERY : id).equals(plan.screen()), id + " F menu binding");
            int frame = 0;
            for (var site : Assemblies.of(world).missing(at.x, at.y, at.z)) {
                String part = site.part();
                if (Cores.FRAME.equals(part) && cores.length > 0) {
                    part = cores[frame++ % cores.length];
                }
                long pos = site.pos();
                test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), part, UP);
            }
        });
        // The grinder takes six seconds to unfold. Spread page builds across several ticks.
        test.step(210 + dz, () -> read(at, id, menu, quality, slots));
        return at;
    }

    private void read(Vector3i at, String id, BlockScreen.Maker menu, String quality, String slots) {
        var page = menu.make(InstrumentSnapshot.viewer(), world, at);
        if (!test.expect(page != null && Assemblies.isReady(world, at.x, at.y, at.z), id + " is ready to open")) {
            return;
        }
        var snapshot = InstrumentSnapshot.read(page);
        var labels = snapshot.labels();
        var visible = snapshot.visible();
        int sides = SolarPage.ID.equals(id) ? 0 : 6;
        test.expect(snapshot.controls().contains("#Close") && !labels.getOrDefault("#Capacity", "").isBlank()
                && snapshot.controls().stream().filter(s -> s.endsWith("Side")).count() == sides,
            id + " keeps the capacity display, close button and " + sides + " power controls");
        String rating = labels.get("#CoreQuality");
        String count = labels.get("#CoreSlots");
        int grade = quality == null ? 0 : (int) Double.parseDouble(quality);
        test.expect(visible.contains("#CoreGauge") == (quality != null)
                && IntStream.rangeClosed(1, 7).allMatch(n -> visible.contains("#Grade" + n) == (n <= grade))
                && Objects.equals(quality == null ? null : "Core quality " + quality + " / 7", rating)
                && visible.contains("#SlotGauge") == (slots != null)
                && Objects.equals(slots == null ? null : "Slots " + slots, count),
            id + " shows the installed grade and available slots (quality " + quality
                + ", slots " + slots + ", got " + rating + ", " + count + ")");
        boolean deck = FluidProcessors.CHAMBER.equals(id);
        test.expect(visible.contains("#DeckGauge") == deck
                && Objects.equals(deck ? "Deck 1 · 2.60" : null, labels.get("#DeckQuality")),
            id + " displays a separate deck quality only when opened on a refinery chamber");
    }
}
