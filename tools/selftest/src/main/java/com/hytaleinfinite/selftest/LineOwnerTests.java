package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import org.joml.Vector3i;

/** Native connection rules may rebuild both block entities when a neighbour changes. */
record LineOwnerTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<String> LINES = List.of("Cable", "Advanced_Cable", "Ultimate_Cable", "Item_Pipe",
        "Fluid_Pipe", "Framed_Cable", "Framed_Item_Pipe", "Framed_Fluid_Pipe");

    void run(PretendPlayer first, PretendPlayer second, Runnable next) {
        for (var player : List.of(first, second)) {
            var ref = player.ref().getReference();
            test.expect(ref.getStore().getComponent(ref, Player.getComponentType()).getGameMode() == GameMode.Adventure,
                "the line builder pays from an Adventure hotbar");
        }
        int wait = Math.max(6, world.getTps() / 2);
        for (int i = 0; i < LINES.size(); i++) {
            String id = "Circuitry_" + LINES.get(i);
            int at = x + i * 3;
            for (int dx = 0; dx < 2; dx++) test.place(at + dx, y - 1, z, "Rock_Stone", Direction.UP);
            place(first, at, id);
            test.later(wait, () -> {
                test.expect(owns(first, at) && isolated(at, id), "the first isolated " + id + " keeps its builder");
                place(second, at + 1, id);
            });
            test.later(2 * wait, () -> {
                String joined = id.endsWith("Cable") ? EnergyCable.state(EnergyCable.bit(Direction.EAST), false, false)
                    : "Pipe" + (1 << Direction.EAST.ordinal());
                test.expect(joined.equals(Blocks.state(world, at, y, z)) && owns(first, at) && owns(second, at + 1),
                    "joining " + id + " keeps both builders on their own segments");
                harvest(at + 1, id);
            });
            test.later(3 * wait, () -> {
                var prior = marker(at);
                test.expect(owns(first, at) && isolated(at, id), "separating " + id + " preserves the original builder");
                harvest(at, id);
                place(second, at, id);
                test.expect(marker(at) != prior && owns(second, at), "same-tick replacement gives " + id + " a new owner marker");
            });
            test.later(4 * wait, () -> test.expect(owns(second, at) && isolated(at, id),
                "the replacement " + id + " still belongs to the second builder"));
        }
        test.later(4 * wait + 1, next);
    }

    private PlacedByInteractionComponent marker(int at) {
        return BlockEntities.get(PlacedByInteractionComponent.getComponentType(), world, at, y, z);
    }

    private boolean owns(PretendPlayer player, int at) {
        var mark = marker(at);
        return mark != null && player.ref().getUuid().equals(mark.getWhoPlacedUuid());
    }

    private boolean isolated(int at, String id) {
        String state = id.endsWith("Cable") ? EnergyCable.state(0, false, false) : "Pipe0";
        return state.equals(Blocks.state(world, at, y, z));
    }

    private void place(PretendPlayer player, int at, String id) {
        player.stand(at + .5, y, z + 3.5);
        test.expect(player.place(new ItemStack(id), new Vector3i(at, y, z), RotationTuple.NONE), "pay for one " + id);
        test.expect(owns(player, at), "the native placement of " + id + " returns with its builder");
    }

    private void harvest(int at, String id) {
        var type = Blocks.type(world, at, y, z);
        if (type == null || type == BlockType.EMPTY) return;
        var drop = type.getGathering().getBreaking();
        BlockHarvestUtils.naturallyRemoveBlock(new Vector3i(at, y, z), type, 0, drop.getQuantity(), drop.getItemId(),
            drop.getDropListId(), 0, Blocks.sectionRef(world, at, y, z),
            world.getEntityStore().getStore(), world.getChunkStore().getStore());
        var item = EnergyDropTests.inspect(test, world, at, y, z, id, null);
        test.expect(Blocks.type(world, at, y, z) == BlockType.EMPTY && marker(at) == null && item != null
                && DroppedItems.collect(world, item, ContainerPort.of(new SimpleItemContainer((short) 1))) == 1,
            "one native break clears the marker and returns one " + id);
    }
}
