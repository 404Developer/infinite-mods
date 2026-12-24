package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.augmentation.AugmentProfile;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Implant;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Hunt;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.mining.QuarryWork.Action;
import com.hytaleinfinite.circuitry.mining.ThunderCharge;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bson.BsonDocument;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Use a real NPC and the observing player's armour after the owner disconnects. */
record HunterTests(SelfTest test, World world, int x, int y, int z) {
    void build() {
        test.place(x, y, z, MiningMachines.LASER, Direction.UP);
        for (int dx = -2; dx <= 2; dx++) for (int dz = 2; dz <= 10; dz++) {
            test.place(x + dx, y - 1, z + dz, "Rock_Stone", Direction.UP);
        }
    }

    void assemble() {
        test.place(x, y, z + 1, "Circuitry_Core_Prism", Direction.UP);
        test.later(4, () -> {
            test.expect(Blocks.place(world, x, y, z - 1, "Circuitry_Hunter_Module", ModulePlacement.rotation(Direction.SOUTH))
                && Blocks.place(world, x + 1, y, z, "Circuitry_Yield_Module", ModulePlacement.rotation(Direction.WEST))
                && Blocks.place(world, x - 1, y, z, "Circuitry_Yield_Module", ModulePlacement.rotation(Direction.EAST)),
                "fit a Hunter with two Yield Modules");
        });
    }

    private MiningMachine lens() { return MiningMachines.at(world, x, y, z); }
    private boolean act(PretendPlayer player, Action action) { return QuarryWork.configure(world, x, y, z, player.ref(), action); }

    /** A vetoed shot tells us which real NPCs the selected mode would target without killing any of them. */
    void profiles(PretendPlayer owner, Runnable next) {
        new HunterChargeTests(test, world, x, y, z, owner).run(() -> targetProfiles(owner, next));
    }

    private void targetProfiles(PretendPlayer owner, Runnable next) {
        owner.stand(x + .5, y + 1, z - 1.5);
        check(owner, Hunt.HOSTILE, "Chicken", false, () ->
            check(owner, Hunt.HOSTILE, "Zombie", true, () ->
                check(owner, Hunt.WILDLIFE, "Tamed_Chicken", false, () ->
                    check(owner, Hunt.ALL, "Tamed_Chicken", true, () ->
                        check(owner, Hunt.ALL, "Chicken_Chick", true, () -> filter(owner, next))))));
    }

    private void filter(PretendPlayer owner, Runnable next) {
        String harvest = "Circuitry_Harvest_Module";
        var support = ModulePlacement.support(world, x + 1, y, z + 1, harvest, Direction.WEST);
        test.expect(support == Direction.WEST && Blocks.place(world, x + 1, y, z + 1, harvest, ModulePlacement.rotation(support)),
            "a hunting laser accepts a Harvest Module beside its core");
        test.later(5, () -> {
            test.expect(lens().spareYoung(), "the fitted Harvest Module filters young animals");
            check(owner, Hunt.ALL, "Chicken_Chick", false, () ->
                check(owner, Hunt.ALL, "Chicken", true, () -> controls(owner, next)));
        });
    }

    private void controls(PretendPlayer owner, Runnable next) {
        test.expect(Blocks.place(world, x - 1, y, z + 1, "Circuitry_Speed_Module", ModulePlacement.rotation(Direction.EAST)),
            "fit the hunting laser with a speed upgrade");
        test.later(5, () -> {
            var page = MiningPage.laser(owner.ref(), world, new Vector3i(x, y, z));
            if (!test.expect(page != null && lens().shotCost() == 1843, "a faster hit has its own increased price")) {
                act(owner, Action.HUNT);
                next.run();
                return;
            }
            owner.open(page);
            test.later(4, () -> {
                test.expect("All NPCs".equals(owner.text("PerimeterLabel")) && "Start hunting".equals(owner.text("ExcavateLabel"))
                    && (Format.number(1843) + " E per hit").equals(owner.text("Cost"))
                    && owner.text("Advisory").contains("young animals"),
                    "the hunting page shows the selected profile, filter and real shot cost");
                owner.click("Perimeter");
            });
            test.later(9, () -> {
                test.expect(lens().huntMode() == Hunt.HOSTILE && "Hostiles".equals(owner.text("PerimeterLabel")),
                    "the target button wraps around to Hostiles");
                owner.dismiss();
                test.place(x - 1, y, z + 1, "air", Direction.UP);
                test.later(5, () -> new HunterRangeTests(test, world, x, y, z, owner).run(next));
            });
        });
    }

    private void check(PretendPlayer owner, Hunt profile, String role, boolean target, Runnable next) {
        if (profile != lens().huntMode()) act(owner, Action.HUNT);
        var store = world.getEntityStore().getStore();
        var actor = owner.ref().getUuid();
        var attempt = new AtomicBoolean();
        var guard = MachinePermissions.register(contact -> {
            if (contact.world() != world || !contact.action().equals(MiningMachines.LASER)) return MachinePermissions.Decision.PASS;
            if (contact.kind() == MachinePermissions.Kind.ATTACK && actor.equals(contact.builder())) attempt.set(true);
            return MachinePermissions.Decision.DENY;
        });
        var npc = NPCPlugin.get().spawnNPC(store, role, null, new Vector3d(x + .5, y, z + 5.5), new Rotation3f());
        lens().setEnergy(1024);
        boolean started = act(owner, Action.START);
        test.later(world.getTps(), () -> {
            guard.close();
            test.expect(started && lens().huntMode() == profile && lens().running() && lens().getAmount() == 1024
                && npc != null && npc.first().isValid() && attempt.get() == target,
                profile + (target ? " selects " : " passes over ") + role + " and honours a veto, attempted " + attempt.get());
            act(owner, Action.STOP);
            lens().setEnergy(0);
            if (npc != null && npc.first().isValid()) store.removeEntity(npc.first(), RemoveReason.REMOVE);
            next.run();
        });
    }

    void start(PretendPlayer owner) {
        owner.stand(x + .5, y + 1, z - 1.5);
        var lens = lens();
        test.expect(lens.hunts() && lens.huntMode() == Hunt.HOSTILE
            && act(owner, Action.HUNT) && lens.huntMode() == Hunt.WILDLIFE
            && act(owner, Action.HUNT) && lens.huntMode() == Hunt.ALL
            && act(owner, Action.HUNT) && lens.huntMode() == Hunt.HOSTILE
            && act(owner, Action.HUNT), "cycle all three Hunter modes before Start");
        var saved = MiningMachine.CODEC.decode(MiningMachine.CODEC.encode(lens, new ExtraInfo()), new ExtraInfo());
        test.expect(saved.huntMode() == Hunt.WILDLIFE && !saved.running() && act(owner, Action.START)
            && !act(owner, Action.HUNT) && lens.huntMode() == Hunt.WILDLIFE,
            "saved targets do not authorize a new hunt, and a live run cannot change modes");
    }

    private static AugmentProfile veiled() {
        return AugmentProfile.CODEC.decode(BsonDocument.parse("{Implants:['veil']}"), new ExtraInfo());
    }

    void verify(UUID owner, PretendPlayer observer, Runnable next) {
        var lens = lens();
        var ref = observer.ref().getReference();
        var store = ref.getStore();
        var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory();
        short chest = (short) ItemArmorSlot.Chest.getValue();
        var old = armor.getItemStack(chest);
        var pack = Equipment.charged(new ItemStack(Equipment.PACK.id()), 0);
        armor.setItemStackForSlot(chest, pack, false);
        observer.stand(x + .5, y, z + 4.5);
        @SuppressWarnings("unchecked")
        var profiles = (ComponentType<EntityStore, AugmentProfile>) EntityStore.REGISTRY.getData().getComponentType("CircuitryAugments");
        var previous = Augmentations.profile(observer.ref());
        store.putComponent(ref, profiles, veiled());
        var targeted = new AtomicBoolean();
        var interrupt = new AtomicBoolean();
        var moving = new AtomicBoolean();
        var moved = new AtomicBoolean();
        var contacts = MachinePermissions.register(c -> {
            if (c.world() == world && c.action().equals(MiningMachines.LASER) && c.x() == x + 2 && c.z() == z + 4
                    && c.kind() == MachinePermissions.Kind.USE && owner.equals(c.builder())) return MachinePermissions.Decision.DENY;
            if (c.world() == world && c.action().equals(MiningMachines.LASER) && c.x() == x && c.z() == z + 4
                    && c.kind() == MachinePermissions.Kind.USE && owner.equals(c.builder())) {
                targeted.set(true);
                if (interrupt.getAndSet(false)) store.putComponent(ref, profiles, veiled());
                if (moving.getAndSet(false)) {
                    observer.stand(x + 2.5, y, z + 4.5);
                    moved.set(true);
                }
            }
            return MachinePermissions.Decision.PASS;
        });
        lens.setEnergy(973);
        test.later(world.getTps(), () -> {
            long transferred = Equipment.energy(armor.getItemStack(chest));
            test.expect(Augmentations.active(observer.ref(), Implant.VEIL) && lens.running() && !targeted.get()
                    && transferred == 0 && lens.getAmount() == 973 && store.getComponent(ref, DeathComponent.getComponentType()) == null,
                "an active Veil hides the wearer before a Hunter requests a recharge, targeted " + targeted.get()
                    + ", pack " + transferred + ", lens " + lens.getAmount());
            targeted.set(false);
            CommandManager.get().handleCommand(observer.ref(), "augment veil");
        });
        test.later(2 * world.getTps(), () -> {
            var worn = armor.getItemStack(chest);
            test.expect(!Augmentations.active(observer.ref(), Implant.VEIL) && targeted.get() && lens.running()
                    && lens.getAmount() == 0 && Equipment.energy(worn) == 973
                    && store.getComponent(ref, DeathComponent.getComponentType()) == null,
                "switching Veil off allows the same unattended Hunter to recharge a player without attacking, got "
                    + lens.getAmount() + "/" + Equipment.energy(worn));
            interrupt.set(true);
            lens.setEnergy(51);
        });
        test.later(3 * world.getTps(), () -> {
            test.expect(!interrupt.get() && Augmentations.active(observer.ref(), Implant.VEIL)
                    && lens.getAmount() == 51 && Equipment.energy(armor.getItemStack(chest)) == 973,
                "activating Veil in a permission callback cancels the pending recharge without spending power");
            moving.set(true);
            CommandManager.get().handleCommand(observer.ref(), "augment veil");
        });
        test.later(4 * world.getTps(), () -> {
            contacts.close();
            test.expect(moved.get() && lens.getAmount() == 51 && Equipment.energy(armor.getItemStack(chest)) == 973,
                "a wearer moved across a claim boundary inside the permission callback cannot inherit a recharge");
            if (previous == null) store.tryRemoveComponent(ref, profiles);
            else store.putComponent(ref, profiles, previous);
            armor.setItemStackForSlot(chest, old, false);
            observer.stand(x - 2.5, y, z - 1.5);
            var denied = new AtomicBoolean();
            var rule = MachinePermissions.register(contact -> {
                if (contact.world() == world && contact.kind() == MachinePermissions.Kind.ATTACK
                        && contact.action().equals(MiningMachines.LASER)) {
                    denied.set(owner.equals(contact.builder()));
                    return MachinePermissions.Decision.DENY;
                }
                return MachinePermissions.Decision.PASS;
            });
            var position = new Vector3d(x + .5, y, z + 5.5);
            var bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, position, new Rotation3f());
            lens.setEnergy(1024);
            test.later(world.getTps(), () -> {
                rule.close();
                test.expect(denied.get() && bird != null && bird.first().isValid() && lens.getAmount() == 1024
                    && lens.output().isEmpty(), "a refused wildlife shot checks the disconnected owner and consumes nothing");
                if (bird != null && bird.first().isValid()) {
                    store.getComponent(bird.first(), TransformComponent.getComponentType()).setPosition(position);
                }
                long[] observed = {-1};
                var loot = lens.output().registerChangeEvent(change -> {
                    if (observed[0] == -1 && !lens.output().isEmpty()) observed[0] = lens.getAmount();
                });
                test.later(world.getTps(), () -> {
                    loot.unregister();
                    test.expect(observed[0] == 0, "the Hunter has spent the shot before publishing loot, saw " + observed[0]);
                    var goods = Containers.stacks(lens.output());
                    int meat = goods.stream().filter(stack -> "Food_Chicken_Raw".equals(stack.getItemId()))
                        .mapToInt(ItemStack::getQuantity).sum();
                    test.expect(lens.getAmount() == 0 && meat >= 3 && meat <= 4,
                        "one allowed 1024 E shot collects the natural chicken loot plus two Yield units, got " + goods
                            + " " + lens.status() + " " + lens.getAmount());
                    var golem = NPCPlugin.get().spawnNPC(store, "Golem_Crystal_Thunder", null, position, new Rotation3f());
                    lens.setEnergy(1024);
                    test.later(2 * world.getTps(), () -> {
                        test.expect(golem != null && golem.first().isValid() && ThunderCharge.active(golem.first(), store)
                                && lens.getAmount() == 0, "an unattended Hunter charges a surviving thunder golem on a paid hit");
                        if (golem != null && golem.first().isValid()) store.removeEntity(golem.first(), RemoveReason.REMOVE);
                        test.place(x, y, z + 7, "Rock_Stone", Direction.UP);
                        test.place(x, y, z - 1, "air", Direction.UP);
                        lens.setEnergy(8192);
                        test.later(world.getTps(), () -> {
                            test.expect(!lens.running() && lens.getAmount() == 8192
                                && Blocks.type(world, x, y, z + 7).getId().equals("Rock_Stone"),
                                "losing a Hunter head cannot switch an authorized run to block mining");
                            next.run();
                        });
                    });
                });
            });
        });
    }
}
