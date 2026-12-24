package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.modules.projectile.ProjectileModule;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.reactor.ChargeIgnition;
import com.hytaleinfinite.circuitry.reactor.FissionCharge;
import com.hytaleinfinite.circuitry.reactor.FissionPlants;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Use the game's actual contacts. A paid blast must never destroy a replacement at the same coordinates. */
record ReactorIgnitionTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MATCH = "Circuitry_Ember_Charge", STRIKER = "Circuitry_Igniter";

    private boolean replace(int steps) {
        return CabinGlueTests.reload(world, BlockPos.pack(x, y, z),
            ChunkStore.REGISTRY.getData().getComponentType(FissionCharge.ID),
            new BsonDocument("Fuse", new BsonInt32(steps)));
    }

    private FissionCharge device() { return FissionPlants.charge(world, x, y, z); }

    void schedule() {
        test.step(16, () -> {
            test.place(x, y, z, FissionCharge.SMALL, UP);
            test.expect(replace(2), "a saved two-step fuse loads");
            var old = device();
            boolean[] swapped = {false};
            var guard = MachinePermissions.register(c -> {
                if (c.world() == world && c.x() == x && c.y() == y && c.z() == z
                        && c.kind() == MachinePermissions.Kind.USE && !swapped[0]) swapped[0] = replace(0);
                return MachinePermissions.Decision.PASS;
            });
            test.later(9, () -> {
                guard.close();
                var current = device();
                test.expect(swapped[0] && current != null && current != old && current.fuse() == 0,
                    "a replacement of the same kind on the last fuse step survives unarmed");
                if (current != null) test.place(x, y, z, "air", UP);
            });
        });
    }

    private void launch(PretendPlayer player, String id) {
        var shooter = player.ref().getReference();
        var asset = ProjectileConfig.getAssetMap().getAsset(id);
        boolean[] launched = {false};
        shooter.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) if (shooter.equals(chunk.getReferenceTo(i))) {
                launched[0] = asset != null && ProjectileModule.get().spawnProjectile(shooter, buffer, asset,
                    new Vector3d(x + .5, y + .5, z - 4.5), new Vector3d(0, 0, 1)) != null;
            }
        });
        test.expect(launched[0], "launch " + id + " down the empty test lane");
    }

    void run(PretendPlayer player, Runnable next) {
        for (int i = 1; i <= 6; i++) test.place(x, y, z - i, "air", UP);
        test.place(x, y, z, FissionCharge.SMALL, UP);
        player.stand(x + .5, y, z - 6.5);
        int step = world.getTps();
        test.later(4, () -> {
            var denied = MachinePermissions.register(c -> c.world() == world && c.x() == x && c.y() == y && c.z() == z
                    && c.kind() == MachinePermissions.Kind.BREAK && player.ref().getUuid().equals(c.builder())
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            launch(player, "Projectile_Config_Fireball");
            test.later(step, () -> {
                denied.close();
                test.expect(device() != null && device().fuse() == 0, "an impact respects the shooter's break denial");
                launch(player, "Projectile_Config_Fireball_Charged_1");
            });
            test.later(step * 2, () -> {
                var live = device();
                test.expect(live != null && live.fuse() > 0 && live.fuse() < 100,
                    "a real fireball hitting a Fission Charge starts its countdown");
                test.place(x, y, z, "air", UP);
                hands(player, next);
            });
        });
    }

    private boolean dispatch(PretendPlayer player, int dz) {
        var actor = player.ref().getReference();
        boolean[] used = {false};
        actor.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!actor.equals(chunk.getReferenceTo(i))) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, actor, InteractionType.Secondary, buffer);
                var held = context.getHeldItem();
                var root = HeldToolAssetTests.binding(held, InteractionType.Secondary);
                if (root != null && Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]) instanceof ChargeIgnition use)
                    used[0] = use.interact(world, buffer, context, held, new Vector3i(x, y, z + dz));
            }
        });
        return used[0];
    }

    private void hands(PretendPlayer player, Runnable next) {
        if (!test.expect(Item.getAssetMap().getAsset(MATCH) != null && Item.getAssetMap().getAsset(STRIKER) != null,
                "both devices for hand ignition are present")) {
            next.run();
            return;
        }
        var actor = player.ref().getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var hand = bar.getInventory();
        if (bar.getActiveSlot() < 0) bar.setActiveSlot((byte) 0, actor, store);
        short slot = bar.getActiveSlot();
        test.place(x, y, z, FissionCharge.LARGE, UP);
        player.stand(x + .5, y - 1, z - 3.5);
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var eye = TargetUtil.getLook(actor, store).getPosition();
        head.setRotation(Rotation3f.lookAt(x + .5 - eye.x, y + .5 - eye.y, z + .5 - eye.z));
        var embers = new ItemStack(MATCH, 2);
        var striker = new ItemStack(STRIKER);
        hand.setItemStackForSlot(slot, embers, false);
        test.expect(!dispatch(player, -1) && dispatch(player, 0), "secondary only targets the charge");
        hand.setItemStackForSlot(slot, striker, false);
        test.later(3, () -> {
            test.expect(device().fuse() == 0 && striker.equals(hand.getItemStack(slot)), "a hand swap cancels a queued ember");
            CanisterTests.FORBID.set(new Vector3i(x, y, z));
            test.expect(dispatch(player, 0), "the loaded Igniter dispatches");
        });
        test.later(6, () -> {
            CanisterTests.FORBID.remove();
            test.expect(device().fuse() == 0 && striker.equals(hand.getItemStack(slot)), "a native veto costs no durability");
            test.place(x, y, z - 2, "Rock_Stone", UP);
            dispatch(player, 0);
        });
        test.later(9, () -> {
            test.expect(device().fuse() == 0 && striker.equals(hand.getItemStack(slot)), "the hand cannot ignite through a wall");
            test.place(x, y, z - 2, "air", UP);
            hand.setItemStackForSlot(slot, embers, false);
            dispatch(player, 0);
            dispatch(player, 0);
        });
        test.later(12, () -> {
            var charge = device();
            test.expect(charge.fuse() > 0 && charge.radius() == 20 && new ItemStack(MATCH).equals(hand.getItemStack(slot))
                    && !dispatch(player, 0), "only one ember pays for a Nova fuse even with repeated clicks");
            var data = FissionCharge.CODEC.encode(charge, new ExtraInfo()).asDocument();
            data.put("Fuse", new BsonInt32(2));
            test.expect(CabinGlueTests.reload(world, BlockPos.pack(x, y, z),
                ChunkStore.REGISTRY.getData().getComponentType(FissionCharge.ID), data), "reload a manual fuse just before expiry");
            var blocked = MachinePermissions.register(c -> c.world() == world && c.x() == x && c.y() == y && c.z() == z
                    && c.kind() == MachinePermissions.Kind.BREAK && player.ref().getUuid().equals(c.builder())
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            test.later(9, () -> {
                blocked.close();
                test.expect(device() != null && device().fuse() == 0, "the saved fuse rechecks the igniter's claim at expiry");
                test.place(x, y, z, "air", UP);
                test.place(x, y, z, FissionCharge.SMALL, UP);
                hand.setItemStackForSlot(slot, striker.withDurability(0), false);
                test.expect(!dispatch(player, 0), "a broken striker cannot light a fuse");
                hand.setItemStackForSlot(slot, striker, false);
                dispatch(player, 0);
            });
        });
        test.later(24, () -> {
            test.expect(device().fuse() > 0 && striker.getDurability() == 64 && hand.getItemStack(slot).getDurability() == 63,
                "a live Igniter pays one of its 64 uses on the small charge");
            test.place(x, y, z, "air", UP);
            test.place(x, y, z, FissionCharge.SMALL, UP);
            hand.setItemStackForSlot(slot, new ItemStack(MATCH), false);
            dispatch(player, 0);
        });
        test.later(27, () -> {
            test.expect(device().fuse() > 0 && ItemStack.isEmpty(hand.getItemStack(slot)), "the last ember leaves an empty hand");
            test.place(x, y, z, "air", UP);
            next.run();
        });
    }
}
