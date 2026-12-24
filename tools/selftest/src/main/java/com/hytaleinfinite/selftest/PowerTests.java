package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.CreativePower;
import com.hytaleinfinite.circuitry.ui.BatteryPage;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** A fast sink separates cable limits from the slower charge rate of real batteries. */
record PowerTests(SelfTest test, World world, int x, int y, int z) {
    private static final String BASIC = "Circuitry_Cable";
    private static final String ADVANCED = "Circuitry_Advanced_Cable";
    private static final String ULTIMATE = "Circuitry_Ultimate_Cable";
    private static final String SOURCE = "Circuitry_Creative_Power_Source";
    private static final String SINK = "SelfTest_Large_Load";

    void schedule() {
        test.step(0, () -> {
            for (int i = 0; i <= 10; i++) {
                for (int j = 0; j <= 7; j++) {
                    Blocks.place(world, x + i, y, z + j, "air", UP);
                }
            }
        });
        new EnergyDropTests(test, world, x + 2, y, z + 3).schedule();
        test.step(237, this::build);
        test.step(248, this::measure);
        test.step(254, this::export);
        test.step(260, this::disconnect);
        test.step(265, this::reconnect);
        test.step(273, this::verify);
    }

    private void put(int dx, int dz, String id) {
        test.place(x + dx, y, z + dz, id, UP);
    }

    private EnergyStorage storage(int dx, int dz) {
        return EnergyLookup.find(world, x + dx, y, z + dz, null);
    }

    private void build() {
        String[] leads = { BASIC, ADVANCED, ULTIMATE, ULTIMATE };
        for (int n = 0; n < leads.length; n++) {
            put(0, n * 2, leads[n]);
            put(1, n * 2, n == 3 ? BASIC : leads[n]);
            put(2, n * 2, leads[n]);
            put(3, n * 2, SINK);
        }
        put(7, 0, SOURCE);
        put(8, 0, ADVANCED);
        put(9, 0, Batteries.HIGH_CAPACITY);
        put(7, 1, "Circuitry_Battery");

        ItemStack charged = ItemEnergy.with(new ItemStack(Batteries.HIGH_CAPACITY), 740_000, 1_000_000);
        KeepEnergy.place(world, new PlaceBlockEvent(null, charged, new Vector3i(x + 6, y, z + 5), RotationTuple.NONE));
        put(6, 5, Batteries.HIGH_CAPACITY);
        put(7, 5, ULTIMATE);
        put(8, 5, ADVANCED);
        put(9, 5, SINK);
    }

    private void measure() {
        int[] limits = { 25_000, 100_000, 4_194_304, 25_000 };
        for (int i = 0; i < limits.length; i++) {
            EnergyStorage source = EnergyLookup.find(world, x, y, z + 2 * i, WEST);
            EnergyStorage sink = storage(3, 2 * i);
            String name = switch (i) {
                case 0 -> "basic";
                case 1 -> "advanced";
                case 2 -> "ultimate";
                default -> "ultimate with a basic middle link";
            };
            if (i < 3) {
                String label = switch (i) {
                    case 0 -> "25,000";
                    case 1 -> "100,000";
                    default -> "4,194,304";
                };
                test.expect(Inspector.inspect(world, x, y, z + 2 * i).contains("Cable limit: " + label + " E per transfer"),
                    "the Probe identifies the " + name + " cable limit while idle");
            }
            long preview = source.insert(9_999_999, true);
            test.expect(sink.getAmount() == 0, name + " cable preview leaves the load untouched");
            long moved = source.insert(9_999_999, false);
            test.expect(moved == preview && moved >= limits[i] && sink.getAmount() == limits[i],
                name + " cable delivers " + limits[i] + " E in one feed (" + sink.getAmount() + ", accepted " + moved + ")");
        }
        var cell = storage(6, 5);
        test.expect(cell.getCapacity() == 1_000_000 && cell.getAmount() == 740_000,
            "the placed high capacity battery retains a charge above the standard capacity");
        test.expect(cell.insert(80_000, true) == 10_000 && cell.insert(80_000, false) == 10_000
            && cell.getAmount() == 750_000, "the larger battery accepts up to 10,000 E at a time");
        test.expect(storage(9, 0).getAmount() == 0 && storage(7, 1).getAmount() == 0,
            "creative power is inactive in an empty world");
    }

    private SideMode wrench(double dx) {
        return WrenchInteraction.use(world, x + 7, y, z + 5, new BlockHit(UP, dx, 0.1, 0));
    }

    private void export() {
        test.expect("Charge_6".equals(Blocks.state(world, x + 6, y, z + 5)), "three quarters lights six charge rows");
        test.expect(wrench(-0.3) == SideMode.EXPORT, "an ultimate cable changes a large battery to export");
    }

    private void disconnect() {
        test.expect(storage(9, 5).getAmount() > 0 && storage(6, 5).getAmount() + storage(9, 5).getAmount() == 750_000,
            "two cable tiers deliver power from the battery without loss");
        test.expect(wrench(-0.3) == SideMode.BOTH && wrench(-0.3) == SideMode.OFF,
            "the same end cycles through sharing and off");
    }

    private void reconnect() {
        test.expect(!Blocks.state(world, x + 7, y, z + 5).contains("W"), "a disabled battery disconnects its cable");
        test.expect(wrench(-0.1) == SideMode.IMPORT, "the wrench reconnects the high capacity battery");
    }

    private void verify() {
        test.expect(Blocks.state(world, x + 7, y, z + 5).contains("W"), "the reconnected cable shows the west arm");
        Batteries.at(world, x + 6, y, z + 5).setEnergy(1_000_000);
    }

    void use(ScreenTests screens, PretendPlayer player, Runnable then) {
        var page = BatteryPage.open(player.ref(), BlockModule.getBlockEntity(world, x + 6, y, z + 5));
        screens.fullBattery(page);
        var ref = player.ref().getReference();
        var store = ref.getStore();
        GameMode before = store.getComponent(ref, Player.getComponentType()).getGameMode();
        if (before != GameMode.Creative) {
            Player.setGameMode(ref, GameMode.Creative, store);
        }
        test.later(8, () -> {
            var top = EnergyLookup.find(world, x + 7, y, z, UP);
            var hit = new BlockHit(UP, 0, .5, 0);
            test.expect(!top.canInsert() && CreativePower.adjust(world, x + 7, y, z, hit, true) == SideMode.IMPORT
                && top.insert(50_000, true) == 50_000 && top.insert(50_000, false) == 50_000
                && !top.canExtract() && top.getAmount() == 0
                && CreativePower.adjust(world, x + 7, y, z, hit, true) == SideMode.EXPORT && !top.canInsert(),
                "a selected creative load absorbs power only on the requested face");
            test.expect(storage(9, 0).getAmount() > 0 && storage(7, 1).getAmount() > 0
                && "On".equals(Blocks.state(world, x + 7, y, z)),
                "creative power charges an adjacent battery and one beyond a cable");
            long direct = storage(7, 1).getAmount();
            long linked = storage(9, 0).getAmount();
            var south = new BlockHit(SOUTH, 0, 0, .5);
            test.expect(CreativePower.adjust(world, x + 7, y, z, south, true) == SideMode.IMPORT
                    && BlockSides.setEnergy(world, x + 7, y, z + 1, NORTH, SideMode.EXPORT),
                "reverse only the south face and send energy back from the adjacent battery");
            var loads = List.of(top, EnergyLookup.find(world, x + 7, y, z, SOUTH));
            test.expect(CreativePower.adjust(world, x + 7, y, z, hit, true) == SideMode.IMPORT
                    && EnergyLookup.share(loads, Long.MAX_VALUE, true) == Long.MAX_VALUE
                    && EnergyLookup.share(loads, Long.MAX_VALUE, false) == Long.MAX_VALUE
                    && CreativePower.adjust(world, x + 7, y, z, hit, true) == SideMode.EXPORT,
                "an unlimited offer to two independent creative loads previews and transfers without overflow");
            test.later(3, () -> {
                test.expect(storage(7, 1).getAmount() < direct && storage(9, 0).getAmount() > linked
                        && storage(7, 0).getAmount() == 0,
                    "a creative load drains its physical neighbour while supplying a different cable on the same ticks");
                test.expect(CreativePower.adjust(world, x + 7, y, z, south, true) == SideMode.EXPORT
                        && BlockSides.setEnergy(world, x + 7, y, z + 1, NORTH, SideMode.IMPORT),
                    "the same physical connection returns to charging");
            });
        });
        test.later(14, () -> {
            var port = EnergyLookup.find(world, x + 7, y, z, EAST);
            test.expect(port != null && port.canExtract()
                && CreativePower.adjust(world, x + 8, y, z, new BlockHit(UP, -0.3, 0.1, 0)) == SideMode.OFF
                && !port.canExtract() && port.extract(999, false) == 0, "closing a source face also shuts a retained port");
        });
        test.later(18, () -> {
            long charge = storage(9, 0).getAmount();
            long direct = storage(7, 1).getAmount();
            test.later(5, () -> {
                test.expect(charge == storage(9, 0).getAmount() && direct < storage(7, 1).getAmount(),
                    "only the closed face stops delivering creative power");
                test.expect(CreativePower.adjust(world, x + 8, y, z, new BlockHit(UP, -0.1, 0.1, 0)) == SideMode.EXPORT,
                    "the wrench reconnects a retracted creative cable end");
            });
            test.later(10, () -> {
                test.expect(charge < storage(9, 0).getAmount(), "creative power resumes on the reopened side");
                Player.setGameMode(ref, GameMode.Adventure, store);
            });
        });
        test.later(32, () -> {
            long parked = storage(9, 0).getAmount();
            test.later(5, () -> {
                test.expect(parked == storage(9, 0).getAmount() && !"On".equals(Blocks.state(world, x + 7, y, z)),
                    "creative power shuts off after the player leaves Creative");
                new CreativeSourceTests(test, world, x + 7, y, z).run(player, before,
                    () -> new CreativeReserveTests(test, world, x + 10, y, z + 3).run(player, then));
            });
        });
    }
}
