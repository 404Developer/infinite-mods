package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.PreventInventoryAccess;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import java.util.List;
import org.joml.Vector3i;

/** Run the registered item abilities with real hands, look direction and two independent permission systems. */
record CreativeReserveTests(SelfTest test, World world, int x, int y, int z) {
    private static final InteractionType ACTION = InteractionType.Ability1;
    private static final String HIGH = Batteries.HIGH_CAPACITY;
    private static final String BASIC = Equipment.BATTERY.id();
    private static final List<String> IDS = List.of(HIGH, BASIC, FluidTank.BLOCK, PortableTank.SMALL, PortableTank.LARGE);

    private static boolean press(PretendPlayer player, ItemStack item) {
        var actor = player.ref().getReference();
        var root = HeldToolAssetTests.binding(item, ACTION);
        if (root == null) return false;
        boolean[] fired = {false};
        actor.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!actor.equals(chunk.getReferenceTo(i))) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, actor, ACTION, buffer);
                fired[0] = manager.tryStartChain(actor, buffer, ACTION, context, root);
            }
        });
        return fired[0];
    }

    private Battery battery() { return Batteries.at(world, x, y, z); }

    private void aim(PretendPlayer player, int range) {
        var actor = player.ref().getReference();
        var store = actor.getStore();
        player.stand(x + .5 - range, y, z + .5);
        player.stand(x + .5 - range, y + .5 - (BlockHit.eye(store, actor).y - y), z + .5);
        store.getComponent(actor, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(1, 0, 0));
    }

    private void put(String id) { test.place(x, y, z, id, Direction.UP); }

    void run(PretendPlayer player, Runnable next) {
        boolean ready = true;
        for (String id : IDS) {
            var held = new ItemStack(id);
            var action = HeldToolAssetTests.binding(held, ACTION);
            var primary = HeldToolAssetTests.binding(held, InteractionType.Primary);
            var secondary = HeldToolAssetTests.binding(held, InteractionType.Secondary);
            test.expect(primary != null && secondary != null && "Block_Secondary".equals(secondary.getId()),
                "keep the original primary and placement controls on " + id);
            ready &= test.expect(action != null && action.toPacket().requireNewClick,
                "Creative reserve matching is an explicit keypress on " + id);
        }
        if (!ready) {
            next.run();
            return;
        }
        var actor = player.ref().getReference();
        var store = actor.getStore();
        var visit = new StorageScreenTests.Visit(player, next);
        var before = store.getComponent(actor, Player.getComponentType()).getGameMode();
        var oldLook = new Rotation3f(store.getComponent(actor, HeadRotation.getComponentType()).getRotation());
        var motion = store.getComponent(actor, MovementStatesComponent.getComponentType());
        var oldMotion = new MovementStates(motion.getMovementStates());
        var pose = new MovementStates(oldMotion);
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var items = bar.getInventory();
        short slot = bar.getActiveSlot();
        var blank = new ItemStack(HIGH);
        var charged = ItemEnergy.with(blank, 730, 1_000_000);
        var labelled = blank.withMetadata("Trial", Codec.STRING, "sealed");
        var pair = blank.withQuantity(2);
        int energy = 763_501;
        var lock = PreventInventoryAccess.getComponentType();
        var marker = new ItemStack("Ingredient_Stick", 13);
        int gap = Math.max(20, world.getTps());
        class Steps {
            int index, calls, expectedCalls;
            MachinePermissions.Registration policy;
            void then(Runnable work) { test.later(++index * gap, work); }
            void tryWith(ItemStack item) {
                items.setItemStackForSlot(slot, item, false);
                test.expect(press(player, item), "invoke the equipped matching action on " + item.getItemId());
            }
            void same(ItemStack expected, String message) {
                test.expect(expected.equals(items.getItemStack(slot)) && battery().getAmount() == energy
                    && visit.count(HIGH) == expected.getQuantity(), message);
            }
            void challenge(Runnable onCommit) {
                calls = 0;
                expectedCalls = onCommit == null ? 1 : 2;
                policy = MachinePermissions.register(contact -> {
                    if (contact.world() != world || contact.x() != x || contact.y() != y || contact.z() != z
                            || !"MatchReserve".equals(contact.product())) return MachinePermissions.Decision.PASS;
                    if (contact.kind() != MachinePermissions.Kind.USE || !player.ref().getUuid().equals(contact.builder())
                            || !blank.equals(contact.hand())) return MachinePermissions.Decision.DENY;
                    if (++calls == 2 && onCommit != null) onCommit.run();
                    return onCommit == null ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.ALLOW;
                });
                tryWith(blank);
            }
            void close(ItemStack expected, String message) {
                policy.close();
                test.expect(calls == expectedCalls && expected.equals(items.getItemStack(slot)) && visit.count(HIGH) == 1,
                    message + " · policy calls " + calls);
            }
        }
        var s = new Steps();
        aim(player, 3);
        pose.crouching = true;
        motion.setMovementStates(pose);
        Player.setGameMode(actor, GameMode.Adventure, store);
        put(HIGH);
        s.then(() -> {
            battery().setEnergy(energy);
            s.tryWith(blank);
        });
        s.then(() -> {
            s.same(blank, "Adventure cannot obtain spare charge");
            Player.setGameMode(actor, GameMode.Creative, store);
            pose.crouching = false;
            s.tryWith(blank);
        });
        s.then(() -> {
            s.same(blank, "standing preserves the empty spare");
            pose.crouching = true;
            motion.setMovementStates(pose);
            store.addComponent(actor, lock, PreventInventoryAccess.INSTANCE);
            s.tryWith(blank);
        });
        s.then(() -> {
            s.same(blank, "the native inventory lock prevents Creative reserve matching");
            store.removeComponent(actor, lock);
            aim(player, 16);
            s.tryWith(blank);
        });
        s.then(() -> {
            s.same(blank, "a distant machine cannot be sampled");
            aim(player, 3);
            test.place(x - 1, y, z, "Rock_Stone", Direction.UP);
            s.tryWith(blank);
        });
        s.then(() -> {
            s.same(blank, "a wall between hand and machine prevents matching");
            test.place(x - 1, y, z, "air", Direction.UP);
            s.tryWith(charged);
        });
        s.then(() -> { s.same(charged, "never overwrite stored charge"); s.tryWith(labelled); });
        s.then(() -> { s.same(labelled, "preserve uncharged saved data"); s.tryWith(pair); });
        s.then(() -> { s.same(pair, "never charge two shells"); s.tryWith(new ItemStack(BASIC)); });
        s.then(() -> {
            test.expect(new ItemStack(BASIC).equals(items.getItemStack(slot)), "the two battery sizes cannot be interchanged");
            CanisterTests.FORBID.set(new Vector3i(x, y, z));
            s.tryWith(blank);
        });
        s.then(() -> {
            CanisterTests.FORBID.remove();
            s.same(blank, "native Use refusal survives the custom ability");
            s.challenge(null);
        });
        s.then(() -> {
            s.close(blank, "a claim can refuse the matching action");
            s.challenge(() -> store.addComponent(actor, lock, PreventInventoryAccess.INSTANCE));
        });
        s.then(() -> {
            s.close(blank, "a new inventory lock blocks completion");
            store.removeComponent(actor, lock);
            s.challenge(() -> Player.setGameMode(actor, GameMode.Adventure, store));
        });
        s.then(() -> {
            s.close(blank, "losing Creative during final approval preserves the spare");
            Player.setGameMode(actor, GameMode.Creative, store);
            s.challenge(() -> items.setItemStackForSlot(slot, charged, false));
        });
        s.then(() -> {
            s.close(charged, "a newly equipped battery cannot inherit the old approval");
            s.challenge(() -> test.place(x - 1, y, z, "Rock_Stone", Direction.UP));
        });
        s.then(() -> {
            s.close(blank, "a new obstruction invalidates the line of sight");
            test.place(x - 1, y, z, "air", Direction.UP);
            s.challenge(() -> battery().setEnergy(energy + 1));
        });
        s.then(() -> {
            s.close(blank, "a new reserve requires a new action");
            battery().setEnergy(energy);
            s.challenge(() -> {
                battery().setEnergy(0);
                put("air");
                put(HIGH);
                battery().setEnergy(energy);
            });
        });
        s.then(() -> {
            s.close(blank, "a replacement with the same reserve needs its own approval");
            battery().changeSocket(battery().socketVersion());
            battery().socket().setItemStackForSlot((short) 0, marker, false);
            s.tryWith(blank);
        });
        s.then(() -> {
            s.same(ItemEnergy.with(blank, energy, 1_000_000), "one held battery matches the exact charge without touching the source");
            test.expect(battery().buffer() && marker.equals(battery().socket().getItemStack((short) 0))
                && visit.count(marker.getItemId()) == 0, "the occupied socket stays in place");
            battery().socket().clear();
            battery().setEnergy(1_234_567);
            s.tryWith(blank);
        });
        s.then(() -> {
            test.expect(battery().getAmount() == 1_234_567 && ItemEnergy.get(items.getItemStack(slot)) == 1_000_000,
                "an enlarged bank can only match the spare's base capacity");
            battery().setEnergy(0);
            put(BASIC);
        });
        s.then(() -> {
            battery().setEnergy(87_654);
            s.tryWith(new ItemStack(BASIC));
        });
        s.then(() -> {
            test.expect(battery().getAmount() == 87_654 && ItemEnergy.get(items.getItemStack(slot)) == 87_654,
                "an ordinary battery matches a spare of its own kind");
            battery().setEnergy(0);
        });
        for (var id : List.of(FluidTank.BLOCK, PortableTank.SMALL, PortableTank.LARGE)) {
            int amount = id.equals(PortableTank.SMALL) ? 13_031 : 221_071;
            var original = new ItemStack(id);
            var queued = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), "Water");
            s.then(() -> put(id));
            s.then(() -> {
                var port = id.equals(FluidTank.BLOCK) ? FluidTank.at(world, x, y, z).fluidPort(null) : PortableTank.at(world, x, y, z);
                test.expect(port.insert("Diesel", amount, false) == amount, "prepare an exact non-bucket amount of Diesel in " + id);
                if (id.equals(FluidTank.BLOCK)) {
                    test.expect(FluidTank.at(world, x, y, z).exchange().insert(queued, false) == 1,
                        "queue an incompatible canister beside the stored liquid");
                } else {
                    test.expect(StorageUse.setFlow(world, x, y, z, SideMode.EXPORT), "set an export-only source valve");
                }
                s.tryWith(original);
            });
            s.then(() -> {
                var port = id.equals(FluidTank.BLOCK) ? FluidTank.at(world, x, y, z).fluidPort(null) : PortableTank.at(world, x, y, z);
                var vessel = TankExchange.unpack(items.getItemStack(slot));
                test.expect(vessel != null && vessel.contents().amount() == amount && "Diesel".equals(vessel.contents().fluid())
                        && port.amount() == amount && port.fluid().equals("Diesel") && visit.count(id) == 1,
                    "only the matching empty shell acquires the liquid and amount from " + id);
                if (id.equals(FluidTank.BLOCK)) {
                    var tray = FluidTank.at(world, x, y, z).exchange();
                    test.expect(tray.contents().equals(List.of(queued)) && visit.count(queued.getItemId()) == 0,
                        "the occupied tray stays in the tank");
                    tray.restore(null);
                } else {
                    var spare = PortableTank.unpack(items.getItemStack(slot));
                    test.expect(spare != null && spare.valve() == SideMode.BOTH
                            && StorageUse.flow(world, x, y, z) == SideMode.EXPORT,
                        "matching leaves the source valve unchanged and the spare on its ordinary setting");
                }
                port.extract("Diesel", amount, false);
                put("air");
            });
        }
        s.then(() -> {
            Player.setGameMode(actor, before, store);
            motion.setMovementStates(oldMotion);
            store.getComponent(actor, HeadRotation.getComponentType()).setRotation(oldLook);
            visit.finish();
        });
    }
}
