package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.FieldPower;
import org.joml.Vector3i;

/** Real impact sites with an empty landing, a fixture and independent break and placement vetoes. */
final class RiftSiteTests {
    private final SelfTest test;
    private final World world;
    private final PretendPlayer player;
    private final long thermal, astral;
    private MachinePermissions.Registration policy;
    private BreakGuard.Claim claim;
    private FieldPower collector;
    private boolean broke, placed;

    RiftSiteTests(SelfTest test, World world, PretendPlayer player, long thermal, long astral) {
        this.test = test;
        this.world = world;
        this.player = player;
        this.thermal = thermal;
        this.astral = astral;
    }

    private void put(long gate, int dx, int dy, int dz, String id) {
        test.place(BlockPos.x(gate) + dx, BlockPos.y(gate) + dy, BlockPos.z(gate) + dz, id, Direction.UP);
    }

    private String id(long gate, int dx, int dy, int dz) {
        var block = Blocks.type(world, BlockPos.x(gate) + dx, BlockPos.y(gate) + dy, BlockPos.z(gate) + dz);
        return block == null ? "missing" : Blocks.withoutState(block).getId();
    }

    void guard() {
        for (var gate : new long[]{thermal, astral}) put(gate, -2, 0, -2, "Rock_Stone");
        for (int dx : new int[]{-2, 1, 2}) put(thermal, dx, -1, 0, "Rock_Stone");
        put(astral, 1, -1, -1, "Rock_Stone");
        put(astral, 1, 0, -1, "Furniture_Crude_Chest_Small");
        put(astral, 1, -1, 0, Accelerators.ABSORBER);
        collector = Accelerators.power(world, BlockPos.offset(astral, 1, -1, 0));
        if (test.expect(collector != null, "place a live collector beside the Astral collision")) collector.setEnergy(137);
        var user = player.ref().getUuid();
        var guard = new Vector3i(BlockPos.x(thermal) + 2, BlockPos.y(thermal) - 1, BlockPos.z(thermal));
        claim = BreakGuard.protect(world, guard);
        policy = MachinePermissions.register(c -> {
            if (c.world() != world || !user.equals(c.builder()) || !Accelerators.ID.equals(c.action())
                    || c.y() != BlockPos.y(thermal) - 1 || c.z() != BlockPos.z(thermal)) return Decision.PASS;
            if (c.kind() == Kind.BREAK && c.x() == BlockPos.x(thermal) + 1) {
                broke = true;
                return Decision.DENY;
            }
            if (c.kind() == Kind.PLACE && c.x() == BlockPos.x(thermal) - 2 && "Rock_Volcanic".equals(c.product())) {
                placed = true;
                return Decision.DENY;
            }
            return Decision.PASS;
        });
    }

    void check() {
        policy.close();
        claim.close();
        test.expect(broke && placed && "Rock_Stone".equals(id(thermal, 1, -1, 0))
                && "Rock_Stone".equals(id(thermal, -2, -1, 0)),
            "both a break denial and a placement denial preserve the original stone");
        test.expect(claim.denied() == 1 && player.ref().getUuid().equals(claim.actor())
                && "Rock_Stone".equals(id(thermal, 2, -1, 0)), "a collision consults the operator's native break listener");
        test.expect(Accelerators.ABSORBER.equals(id(astral, 1, -1, 0))
                && collector != null && collector == Accelerators.power(world, BlockPos.offset(astral, 1, -1, 0))
                && collector.getAmount() >= 137, "terrain changes preserve the collector and its charge");
        test.expect("Rock_Stone".equals(id(astral, 1, -1, -1)) && "Furniture_Crude_Chest_Small".equals(id(astral, 1, 0, -1)),
            "terrain changes spare containers and their foundations, got " + id(astral, 1, -1, -1) + " and " + id(astral, 1, 0, -1));
        test.expect("Deco_Fire".equals(id(thermal, -2, 1, -2)) && "Rock_Volcanic".equals(id(thermal, -2, 0, -2)),
            "Thermal terrain has native fire away from the landing, got " + id(thermal, -2, 1, -2));
        test.expect("Rock_Crystal_Void_Small".equals(id(astral, -2, 1, -2)) && "Rock_Calcite".equals(id(astral, -2, 0, -2)),
            "Astral terrain grows supported void crystals, got " + id(astral, -2, 1, -2));
        for (var gate : new long[]{thermal, astral}) {
            put(gate, -2, 1, -2, "air");
            put(gate, -2, 0, -2, "air");
        }
        for (int dx : new int[]{-2, 1, 2}) put(thermal, dx, -1, 0, "air");
        put(astral, 1, 0, -1, "air");
        put(astral, 1, -1, -1, "air");
        put(astral, 1, -1, 0, "air");
    }
}
