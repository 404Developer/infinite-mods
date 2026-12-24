package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.arcane.SoulMachines;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.reactor.FissionCharge;
import com.hytaleinfinite.circuitry.reactor.FissionPlants;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.UUID;
import org.bson.BsonInt32;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Isolated high above the other rigs. Each detonation goes through the normal world tick and guard. */
final class RefineryBlastTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final UUID owner = UUID.randomUUID();
    private MachinePermissions.Registration claim;
    private boolean changed, removed;
    private final int[][] pairs = {
        {5, -2, 10, -2}, {4, 5, 9, 5}, {-5, 5, -10, 5}, {-5, -5, -10, -5}, {0, -7, 0, -11},
        {-8, 0, -13, 0}, {6, -10, 10, -12}, {11, -7, 12, -6}
    };

    RefineryBlastTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        int tps = world.getTps();
        test.step(4, this::place);
        test.step(10, () -> {
            fit(-11, -11);
            fit(4, 5);
        });
        test.step(15, this::charge);
        test.step(66, () -> test.expect(Assemblies.parts(world, BlockPos.pack(x - 11, y, z - 11)).length > 0,
            "the overload trial uses a fitted refinery with real frame pieces"));
        test.step(30 + 7 * tps, this::manual);
        test.step(50 + 14 * tps, this::verify);
        return 51 + 14 * tps;
    }

    private void fit(int dx, int dz) {
        for (var part : Assemblies.of(world).missing(x + dx, y, z + dz))
            test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
    }

    private void place() {
        claim = MachinePermissions.register(c -> {
            if (c.world() == world && c.y() == y && FluidProcessors.TAINTED.equals(c.product())
                    && c.kind() == MachinePermissions.Kind.PLACE) {
                if (c.x() == x - 5 && c.z() == z + 5) return MachinePermissions.Decision.DENY;
                if (c.x() == x - 5 && c.z() == z - 5 && !changed) {
                    changed = true;
                    replace(c.x(), c.z(), ChunkStore.REGISTRY.getData().getComponentType(FluidProcessor.ID), -1);
                }
                if (c.x() == x + 11 && c.z() == z - 7 && !removed) {
                    removed = true;
                    test.place(x + 12, y, z - 6, "air", UP);
                }
            }
            return MachinePermissions.Decision.PASS;
        });
        for (var pair : pairs) {
            test.expect(Blocks.place(world, x + pair[0], y, z + pair[1], FluidProcessors.REFINERY,
                    SignalPlacement.along(1, 0)), "place a rotated refinery for the blast at " + pair[0] + "/" + pair[1]);
            test.place(x + pair[2], y, z + pair[3], SoulMachine.CRUCIBLE, UP);
        }
        // The closest cell of this pair is more than fourteen blocks from the charge.
        test.place(x - 11, y, z - 11, FluidProcessors.REFINERY, UP);
        test.place(x - 13, y, z - 11, SoulMachine.CRUCIBLE, UP);
        test.place(x, y, z, FissionCharge.SMALL, UP);
    }

    private FluidProcessor processor(int dx, int dz) {
        return FluidProcessors.at(world, x + dx, y, z + dz);
    }

    private SoulMachine crucible(int dx, int dz) {
        return SoulMachines.at(world, x + dx, y, z + dz);
    }

    private <T extends Component<ChunkStore>> void replace(int a, int b, ComponentType<ChunkStore, T> type, int souls) {
        var ref = BlockModule.getBlockEntity(world, a, y, b);
        var store = ref.getStore();
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var data = codec.encode(store.getComponent(ref, type), new ExtraInfo()).asDocument();
        if (souls >= 0) data.put("Souls", new BsonInt32(souls));
        store.replaceComponent(ref, type, codec.decode(data, new ExtraInfo()));
    }

    private void prepare(int dx, int dz, UUID id, int souls) {
        crucible(dx, dz).claim(id);
        replace(x + dx, z + dz, ChunkStore.REGISTRY.getData().getComponentType("CircuitrySouls"), souls);
    }

    private void charge() {
        for (var pair : pairs) prepare(pair[2], pair[3], pair[0] == 0 ? UUID.randomUUID() : owner, 1);
        test.expect(Blocks.setFinish(world, x + 5, y, z - 2, "Lagoon"), "paint the idle refinery before the charge");
        test.expect(crucible(-13, 0).input().setItemStackForSlot((short) 0,
            new ItemStack("Circuitry_Rune_Book"), false).succeeded(), "an occupied catalyst holds an item");
        prepare(-13, -11, owner, 54);
        var occupied = processor(4, 5);
        test.expect(occupied.inlet().insert("CrudeOil", 700, false) == 700
                && occupied.input().setItemStackForSlot((short) 0, new ItemStack("Soil_Clay")).succeeded(),
            "an occupied refinery carries both liquid and solid inputs");
        FissionPlants.charge(world, x, y, z).arm();
    }

    private boolean intact(int[] pair) {
        var p = processor(pair[0], pair[1]);
        var crucible = crucible(pair[2], pair[3]);
        return p != null && !p.tainted() && crucible != null && crucible.souls() == 1;
    }

    private void manual() {
        var p = processor(-11, -11);
        test.expect(p != null && p.tainted() && crucible(-13, -11) == null,
            "an overloaded crucible converts the idle refinery at the edge of its blast exactly once");
        test.expect(FissionPlants.charge(world, x, y, z) == null && java.util.Arrays.stream(pairs).allMatch(this::intact),
            "an anonymous charge cannot spend owned catalysts or their paired refineries");
        test.place(x, y, z, FissionCharge.SMALL, UP);
        test.later(7, () -> FissionPlants.charge(world, x, y, z).arm(owner));
    }

    private void verify() {
        claim.close();
        var transmuted = processor(5, -2);
        test.expect(transmuted != null && transmuted.tainted() && crucible(10, -2) == null
                && Blocks.rotation(world, x + 5, y, z - 2).equals(SignalPlacement.along(1, 0))
                && "Lagoon".equals(Blocks.finish(world, x + 5, y, z - 2)),
            "a hand-armed charge consumes a matched stocked crucible and retains orientation and paint");
        test.expect(intact(pairs[1]) && processor(4, 5).inlet().amount() == 700 && !processor(4, 5).input().isEmpty(),
            "a blast cannot erase a refinery's waiting inputs to make an upgrade");
        test.expect(intact(pairs[2]), "a denied upgrade leaves both machines and its catalyst stock in place");
        test.expect(changed && intact(pairs[3]), "a substituted controller cancels conversion before catalyst use");
        test.expect(intact(pairs[4]), "an unrelated operator's crucible cannot be spent");
        test.expect(intact(pairs[5]) && !crucible(-13, 0).input().isEmpty(), "a reserved catalyst item prevents consumption");
        test.expect(intact(pairs[6]), "a nearby catalyst outside the charge radius cannot be spent");
        var refused = processor(11, -7);
        test.expect(removed && refused != null && !refused.tainted() && crucible(12, -6) == null,
            "a removed catalyst cannot enable a replacement during permission checks");
        int copies = 0;
        for (var ref : DroppedItems.within(world, new Vector3d(x - 15, y - 12, z - 15), new Vector3d(x + 15, y + 4, z + 15))) {
            var component = ref.getStore().getComponent(ref, ItemComponent.getComponentType());
            var item = component == null ? null : component.getItemStack();
            if (!ItemStack.isEmpty(item) && (item.getItemId().equals(FluidProcessors.REFINERY)
                    || item.getItemId().equals(FluidProcessors.TAINTED) || item.getItemId().equals(SoulMachine.CRUCIBLE))) copies++;
        }
        test.expect(copies == 0, "conversion never drops a second machine or catalyst");
    }
}
