package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.bson.BsonString;

/** Preserve the absent builder through saving, native contact and a retry with one paid dose left. */
final class DrillOwnerTests {
    private static final String NODE = "Circuitry_Resource_Node_BlueCrystal";
    private static volatile DrillOwnerTests active;
    private final UUID owner;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private boolean veto = true;
    private int uses, approvals;
    private MachinePermissions.Registration policy;

    DrillOwnerTests(SelfTest test, World world, int x, int y, int z) {
        this(test, world, x, y, z, UUID.randomUUID());
    }

    DrillOwnerTests(SelfTest test, World world, int x, int y, int z, UUID owner) {
        this.owner = owner;
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    boolean vetoDuring(Runnable action) {
        var previous = active;
        active = this;
        try {
            action.run();
            return uses == 1;
        } finally {
            active = previous;
        }
    }

    static final class Contact extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        Contact() { super(UseBlockEvent.Pre.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            var probe = active;
            if (probe == null || store.getExternalData().getWorld() != probe.world
                    || !probe.owner.equals(chunk.getComponent(index, PlayerRef.getComponentType()).getUuid())
                    || !event.getTargetBlock().equals(probe.x, probe.y, probe.z)) return;
            var held = event.getContext().getHeldItem();
            if (ItemStack.isEmpty(held) || !held.getItemId().equals(MiningMachines.DRILL)) return;
            probe.uses++;
            if (probe.veto) event.setCancelled(true);
        }
    }

    private MiningMachine machine() { return MiningMachines.at(world, x, y + 1, z + 1); }

    private void bind() {
        test.place(x, y, z, NODE, Direction.DOWN);
        var data = MiningMachine.CODEC.encode(machine().cloneSerializable(), new ExtraInfo()).asDocument();
        data.put("Builder", new BsonString(owner.toString()));
        var bound = MiningMachine.CODEC.decode(data, new ExtraInfo());
        @SuppressWarnings("unchecked")
        var type = (ComponentType<ChunkStore, MiningMachine>) ChunkStore.REGISTRY.getData().getComponentType(MiningMachine.ID);
        var block = BlockModule.getBlockEntity(world, x, y + 1, z + 1);
        block.getStore().putComponent(block, type, bound);
        bound.output().clear();
        bound.setEnergy(19 * 1024);
        active = this;
        policy = MachinePermissions.register(c -> {
            if (c.world() == world && c.x() == x && c.y() == y && c.z() == z && owner.equals(c.builder())
                    && c.action().equals(MiningMachines.DRILL) && c.kind() == MachinePermissions.Kind.USE) {
                approvals++;
                return MachinePermissions.Decision.ALLOW;
            }
            return MachinePermissions.Decision.PASS;
        });
    }

    int schedule(int start) {
        int delay = Math.max(4, world.getTps() / 2);
        test.step(start, this::bind);
        test.step(start + delay, () -> {
            test.expect(uses > 0 && approvals > 0 && machine().getAmount() == 19 * 1024
                    && machine().output().isEmpty() && machine().progressShare() == 0,
                "an offline builder's native Use veto overrides an explicit drilling grant");
            veto = false;
        });
        test.step(start + 2 * delay, () -> {
            test.expect(machine().progressShare() == .95f && machine().getAmount() == 0 && machine().output().isEmpty(),
                "the restored builder authorizes exactly nineteen steps on the untouched node");
            veto = true;
            machine().setEnergy(1024);
        });
        test.step(start + 3 * delay, () -> {
            test.expect(machine().progressShare() == .95f && machine().getAmount() == 1024 && machine().output().isEmpty(),
                "a late native veto holds the last step of the original paid extraction");
            veto = false;
        });
        test.step(start + 4 * delay, () -> {
            active = null;
            if (policy != null) policy.close();
            test.expect(machine().progressShare() == 0 && machine().getAmount() == 0
                    && NODE.equals(Blocks.type(world, x, y, z).getId())
                    && Containers.stacks(machine().output()).equals(List.of(new ItemStack("Ingredient_Crystal_Blue")))
                    && world.getPlayerRefs().stream().noneMatch(ref -> owner.equals(ref.getUuid())),
                "lifting the veto yields a single blue crystal without a lingering builder or a spent node");
        });
        return start + 4 * delay + 1;
    }
}
