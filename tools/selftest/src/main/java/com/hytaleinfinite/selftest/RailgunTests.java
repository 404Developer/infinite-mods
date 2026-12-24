package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.equipment.FieldRay;
import com.hytaleinfinite.circuitry.equipment.FieldTools;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.mining.ThunderCharge;
import com.hytaleinfinite.selftest.StorageScreenTests.Visit;
import java.util.Arrays;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.equipment.Equipment.*;
import static com.hytaleinfinite.selftest.EquipmentTests.item;

/** Actual server eye rays, a real charging interaction, and live use and break listeners. */
record RailgunTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar,
                    short slot, Vector3i window) {
    private static final int E = 4096;
    private static final String STONE = "Rock_Stone", COBBLE = "Rock_Stone_Cobble";
    private static final String GLASS = "Kinetic_Clear_Glass";
    private ItemStack hand() { return bar.getInventory().getItemStack(slot); }
    private void hold(ItemStack item) { bar.getInventory().setItemStackForSlot(slot, item, false); }
    private void put(Vector3i pos, String id) { test.place(pos.x, pos.y, pos.z, id, Direction.UP); }
    private BlockType block(Vector3i pos) { return Blocks.type(world, pos.x, pos.y, pos.z); }
    private boolean fire() { return FieldTools.activate(world, player.ref(), InteractionType.Primary); }

    private static ItemStack induction(ItemStack gun, int rank) {
        for (int i = 0; i < rank; i++) gun = Glyph.INDUCTION.raise(gun, true);
        return gun;
    }

    void run(Runnable then) {
        var visit = new Visit(player, then);
        var ref = player.ref().getReference();
        var look = TargetUtil.getLook(ref, ref.getStore());
        var cell = new Vector3d(look.getPosition()).fma(6, look.getDirection()).floor();
        var at = new Vector3i((int) cell.x, (int) cell.y, (int) cell.z);
        put(window, GLASS);
        put(at, Batteries.HIGH_CAPACITY);
        var motion = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
        var before = motion.getMovementStates();
        var crouch = new MovementStates();
        crouch.onGround = true;
        crouch.crouching = true;
        motion.setMovementStates(crouch);
        hold(item(RAILGUN, 250_000));
        test.expect(FieldTools.activate(world, player.ref(), InteractionType.Secondary) && alternate(hand())
            && energy(hand()) == 250_000, "crouch and secondary switch to cutting with no payment");
        motion.setMovementStates(before);
        test.later(world.getTps() / 2, () -> power(at, visit));
    }

    private void power(Vector3i at, Visit visit) {
        var battery = Batteries.at(world, at.x, at.y, at.z);
        if (!test.expect(battery != null, "a live battery sits beyond the railgun window")) {
            put(window, "air");
            put(at, "air");
            visit.finish();
            return;
        }
        boolean[] visited = {false};
        try (var claim = MachinePermissions.register(contact -> {
            if (contact.kind() == Kind.USE && RAILGUN.id().equals(contact.action())) {
                visited[0] = player.ref().getUuid().equals(contact.builder()) && of(contact.hand()) == RAILGUN
                    && at.equals(contact.x(), contact.y(), contact.z());
                return Decision.DENY;
            }
            return Decision.PASS;
        })) {
            test.expect(fire() && visited[0] && battery.getAmount() == 0,
                "a claimed receiver denies the actual gun and operator through glass");
        }
        test.later(4, () -> {
            CanisterTests.FORBID.set(at);
            try {
                test.expect(fire() && battery.getAmount() == 0, "a native player Use veto blocks power independently");
            } finally {
                CanisterTests.FORBID.remove();
            }
        });
        test.later(8, () -> {
            put(window, "air");
            try {
                var ref = player.ref().getReference();
                var look = TargetUtil.getLook(ref, ref.getStore());
                test.expect(Fluids.set(world, window.x, window.y, window.z, "Water_Source", 1)
                        && FieldRay.aim(world, ref, look.getPosition(), look.getDirection(), 20).block() == null
                        && fire() && battery.getAmount() == E && energy(hand()) == 250_000 - 3 * E
                        && Fluids.isSource(Fluids.fluid(world, window.x, window.y, window.z)),
                    "an optical beam crosses water without consuming it or extending ordinary tool reach");
            } finally {
                Fluids.set(world, window.x, window.y, window.z, null, 0);
                put(window, GLASS);
            }
        });
        test.later(12, () -> {
            var ref = player.ref().getReference();
            var look = TargetUtil.getLook(ref, ref.getStore());
            var normal = FieldRay.aim(world, ref, look.getPosition(), look.getDirection(), 20);
            test.expect(fire() && battery.getAmount() == 2 * E && energy(hand()) == 250_000 - 4 * E
                    && window.equals(normal.block()) && GLASS.equals(block(window).getId()),
                "only an optical ray crosses glass and a fired pulse debits exactly 4096 E");
        });
        test.later(16, () -> {
            int[] approvals = {0};
            var other = item(MACE, 0);
            try (var claim = MachinePermissions.register(contact -> {
                if (contact.kind() == Kind.USE && RAILGUN.id().equals(contact.action())
                        && at.equals(contact.x(), contact.y(), contact.z()) && ++approvals[0] == 2) hold(other);
                return Decision.PASS;
            })) {
                test.expect(fire() && approvals[0] == 2 && other.equals(hand()) && battery.getAmount() == 2 * E,
                    "a hand swap in the final receiver check blocks the delivery and preserves the replacement");
            }
        });
        test.later(20, () -> {
            long initial = 1_700_000;
            hold(toggle(item(RAILGUN, initial)));
            var ref = player.ref().getReference();
            var store = ref.getStore();
            var managers = InteractionModule.get().getInteractionManagerComponent();
            var root = HeldToolAssetTests.binding(hand(), InteractionType.Primary);
            boolean[] started = {false};
            store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) if (ref.equals(chunk.getReferenceTo(i))) {
                    var manager = chunk.getComponent(i, managers);
                    var context = InteractionContext.forInteraction(manager, ref, InteractionType.Primary, buffer);
                    started[0] = manager.tryStartChain(ref, buffer, InteractionType.Primary, context, root);
                }
            });
            int duration = world.getTps() / 2;
            test.later(duration, () -> {
                var manager = store.getComponent(ref, managers);
                var chain = manager.getChains().values().stream().filter(c -> c.getInitialRootInteraction() == root)
                    .findFirst().orElse(null);
                long spent = initial - energy(hand());
                test.expect(started[0] && chain != null && spent % E == 0 && spent >= 8 * E && spent <= 11 * E
                        && battery.getAmount() == 2 * E + spent && hand().getItemId().endsWith("_Low"),
                    "one native press pays at 20 Hz through a model change and deposits exactly what was spent · "
                        + spent + " E, stored " + battery.getAmount());
                if (chain != null) manager.cancelChains(chain);
                test.later(3, () -> {
                    long stop = energy(hand());
                    test.later(7, () -> {
                        test.expect(energy(hand()) == stop && battery.getAmount() == 2 * E + initial - stop,
                            "cancelling the native cutting interaction stops both debit and delivery");
                        put(at, "air");
                        test.later(3, () -> mining(at, visit));
                    });
                });
            });
        });
    }

    private void mining(Vector3i at, Visit visit) {
        put(at, STONE);
        visit.give(0, new ItemStack(COBBLE, 3));
        hold(toggle(item(RAILGUN, 150_000)));
        test.expect(fire() && STONE.equals(block(at).getId()), "unmodified cutting takes multiple pulses on stone");
        var tool = hand();
        for (int i = 0; i < 5; i++) tool = Glyph.HARVEST.raise(tool, false);
        hold(tool);
        int pause = world.getTps() / 2;
        test.later(pause, () -> {
            try (var guard = BreakGuard.protect(world, at)) {
                test.expect(fire() && guard.denied() == 1 && player.ref().getUuid().equals(guard.actor())
                        && STONE.equals(block(at).getId()) && visit.count(COBBLE) == 3,
                    "Harvest shortens a cut while the native break veto still belongs to the shooter");
            }
        });
        test.later(pause + 4, () -> {
            try (var guard = BreakGuard.observe(world, at, () -> {
                put(at, "air");
                put(at, STONE);
            })) {
                test.expect(fire() && guard.actor() != null && STONE.equals(block(at).getId()) && visit.count(COBBLE) == 3,
                    "replacement with identical stone during the break event cannot award stale drops");
            }
        });
        test.later(pause + 8, () -> {
            var saved = hand();
            var other = item(RAILGUN, 31);
            try (var guard = BreakGuard.observe(world, at, () -> hold(other))) {
                test.expect(fire() && guard.actor() != null && STONE.equals(block(at).getId()) && other.equals(hand())
                        && visit.count(COBBLE) == 3, "a substituted held railgun invalidates the cut");
            }
            hold(charged(saved, energy(saved) - E));
        });
        test.later(pause + 12, () -> {
            var ref = player.ref().getReference();
            var storage = ref.getStore().getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
            test.expect(fire() && block(at) == BlockType.EMPTY && visit.count(COBBLE) == 4
                    && storage.getItemStack((short) 0).getQuantity() == 4 && Glyph.HARVEST.level(hand()) == 5,
                "a completed cut adds exactly one natural drop to an existing matching stack");
            put(new Vector3i(at).add(0, -1, 0), STONE);
            put(at, "Rock_Crystal_Purple_Large");
        });
        test.later(pause + 16, () -> {
            test.expect(fire() && block(at) == BlockType.EMPTY && visit.count("Circuitry_Prism_Dust") == 1,
                "a large purple crystal becomes exactly one Prism Dust");
            put(at, "Circuitry_Uranite_Crystal");
        });
        test.later(pause + 20, () -> {
            test.expect(fire() && block(at) == BlockType.EMPTY && visit.count("Circuitry_Dust_Plutonium") == 1
                    && visit.count("Circuitry_Raw_Uranium") == 0,
                "a Uranite Crystal becomes plutonium dust without a second raw drop");
            hold(RuneCutTests.rune(hand(), "Yield", 4));
            put(at, "Rock_Crystal_Purple_Large");
        });
        test.later(pause + 24, () -> {
            test.expect(fire() && block(at) == BlockType.EMPTY && visit.count("Circuitry_Prism_Dust") == 6,
                "an overcharged Yield beam returns five Prism Dust from the second crystal");
            hold(RuneCutTests.rune(hand(), "Specimen", 1));
            put(at, STONE);
        });
        test.later(pause + 28, () -> {
            test.expect(fire() && block(at) == BlockType.EMPTY && visit.count(STONE) == 1 && visit.count(COBBLE) == 4,
                "the cutting beam keeps one intact specimen even when Yield is also present");
            put(at, "Circuitry_Prism_Seed");
            test.later(5, () -> grow(at, visit));
        });
    }

    private void grow(Vector3i at, Visit visit) {
        var top = new Vector3i(at).add(0, 1, 0);
        long initial = energy(hand());
        for (int wave = 0; wave < 3; wave++) test.later(1 + wave * 4, this::fire);
        test.later(13, () -> {
            hold(induction(hand(), 3));
            test.expect(block(top) == BlockType.EMPTY && energy(hand()) == initial - 3L * E && fire()
                    && energy(hand()) == initial - 4L * E && "Rock_Crystal_Purple_Small".equals(block(top).getId()),
                "one seed grows a stage on the fourth pulse for exactly 16,384 E even with Induction");
            put(top, "air");
            put(at, "air");
            fixtures(at, visit);
        });
    }

    private void fixtures(Vector3i at, Visit visit) {
        var chest = "Furniture_Crude_Chest_Small";
        var bench = "Bench_WorkBench";
        var support = new Vector3i(at).add(-1, -1, 0);
        put(window, "air");
        put(support, STONE);
        put(at, chest);
        hold(item(RAILGUN, 180_000));
        test.later(6, () -> {
            var ref = player.ref().getReference();
            var look = TargetUtil.getLook(ref, ref.getStore());
            var hit = FieldRay.aim(world, ref, look.getPosition(), look.getDirection(), 20);
            test.expect(at.equals(hit.block()) && fire() && chest.equals(block(at).getId()) && visit.count(chest) == 0,
                "a direct burst leaves even an empty chest intact");
            put(window, GLASS);
        });
        int start = 8 + 2 * world.getTps();
        test.later(start, () -> {
            var cutting = toggle(item(RAILGUN, 250_000));
            for (int i = 0; i < 8; i++) cutting = Glyph.HARVEST.raise(cutting, true);
            hold(cutting);
            var box = BlockEntities.get(ItemContainerBlock.getComponentType(), world, at.x, at.y, at.z);
            if (!test.expect(box != null, "cutting sees a native container through the glass")) return;
            var bin = box.getItemContainer();
            var coin = new ItemStack("Ingredient_Bar_Iron");
            try (var observer = BreakGuard.observe(world, at, () -> bin.setItemStackForSlot((short) 0, coin, false))) {
                test.expect(fire() && observer.actor() != null && chest.equals(block(at).getId())
                        && coin.equals(bin.getItemStack((short) 0)) && visit.count(chest) == 0,
                    "a deposit during the final beam callback protects the chest and its contents");
            }
            test.later(4, () -> {
                test.expect(fire() && chest.equals(block(at).getId()) && coin.equals(bin.getItemStack((short) 0))
                        && visit.count(chest) == 0, "beam mining cannot cut a stocked chest");
                bin.removeItemStackFromSlot((short) 0, false);
            });
        });
        test.later(start + 8, () -> {
            test.expect(fire() && block(at) == BlockType.EMPTY && visit.count(chest) == 1
                    && alternate(hand()) && GLASS.equals(block(window).getId()),
                "a cutting pulse collects one emptied chest and leaves its optical window and mode intact");
            if (block(at) != BlockType.EMPTY) put(at, "air");
            put(at, bench);
        });
        test.later(start + 13, () -> {
            var spaces = Blocks.spaces(world, at.x, at.y, at.z);
            long base = BlockPos.pack(at.x, at.y, at.z);
            long other = Arrays.stream(spaces).filter(p -> p != base).findFirst().orElse(base);
            var filler = new Vector3i(BlockPos.x(other), BlockPos.y(other), BlockPos.z(other));
            boolean[] asked = {false};
            try (var claim = MachinePermissions.register(c -> {
                if (RAILGUN.id().equals(c.action()) && c.kind() == Kind.BREAK && filler.equals(c.x(), c.y(), c.z())) {
                    asked[0] = true;
                    return Decision.DENY;
                }
                return Decision.PASS;
            })) {
                test.expect(fire() && asked[0] && other != base && bench.equals(block(at).getId()) && visit.count(bench) == 0,
                    "a beam claim on the second bench cell protects both cells");
            }
            test.later(4, () -> {
                try (var guard = BreakGuard.protect(world, filler)) {
                    test.expect(fire() && guard.denied() == 1 && player.ref().getUuid().equals(guard.actor())
                            && bench.equals(block(at).getId()) && visit.count(bench) == 0,
                        "a second-cell break listener sees the actual beam operator and prevents the cut");
                }
            });
            test.later(8, () -> test.expect(fire() && block(at) == BlockType.EMPTY && block(filler) == BlockType.EMPTY
                    && visit.count(bench) == 1 && visit.count(chest) == 1,
                "a paid beam removes an idle bench and its filler for one item"));
        });
        test.later(start + 26, () -> {
            test.expect(visit.count(bench) == 1 && visit.count(chest) == 1, "fixture drops are delivered once after native cleanup");
            if (block(at) != BlockType.EMPTY) put(at, "air");
            put(support, "air");
            put(new Vector3i(at).add(0, -1, 0), "air");
            put(window, "air");
            test.later(6, () -> economy(at, visit));
        });
    }

    private void economy(Vector3i at, Visit visit) {
        put(at, STONE);
        var ref = player.ref().getReference();
        var motion = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
        int[] prices = {3584, 3072, 2560, 2048, 1536, 1024, 1024};
        for (int i = 0; i < prices.length; i++) {
            int rank = i + 1, price = prices[i];
            test.later(1 + 4 * i, () -> {
                hold(induction(item(RAILGUN, price), rank));
                var before = motion.getMovementStates();
                var crouch = new MovementStates();
                crouch.crouching = true;
                motion.setMovementStates(crouch);
                test.expect(fire() && energy(hand()) == 0 && Glyph.INDUCTION.level(hand()) == rank
                        && STONE.equals(block(at).getId()),
                    "Induction " + rank + " reduces a non-transfer pulse to " + price + " E");
                motion.setMovementStates(before);
            });
        }
        test.later(4 * prices.length + world.getTps(), () -> {
            test.expect(energy(hand()) >= 7 * 128, "Induction still regenerates 128 E per rank each second");
            put(at, "air");
            burst(at, visit);
        });
    }

    private void burst(Vector3i at, Visit visit) {
        var side = new Vector3i(at).add(1, 0, 0);
        put(at, STONE);
        put(side, STONE);
        hold(item(RAILGUN, 300_000));
        var ref = player.ref().getReference();
        var motion = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
        var before = motion.getMovementStates();
        var crouch = new MovementStates();
        crouch.crouching = true;
        motion.setMovementStates(crouch);
        test.expect(fire() && energy(hand()) == 300_000 - E && STONE.equals(block(at).getId()) && !alternate(hand()),
            "crouched primary in burst mode uses a non-mining beam and leaves blocks intact");
        motion.setMovementStates(before);
        test.later(5, () -> {
            hold(induction(item(RAILGUN, 300_000), 2));
            try (var denied = MachinePermissions.register(c -> c.kind() == Kind.BREAK
                    && side.equals(c.x(), c.y(), c.z()) ? Decision.DENY : Decision.PASS)) {
                test.expect(FieldTools.activate(world, player.ref(), InteractionType.Secondary)
                        && block(at) == BlockType.EMPTY && STONE.equals(block(side).getId())
                        && energy(hand()) == 225_000 && !fire(),
                    "the 75,000 E Induction II burst honors per-cell claims and a shared cooldown");
            }
            put(side, "air");
            test.later(world.getTps() * 2, () -> entity(at, visit));
        });
    }

    private void entity(Vector3i at, Visit visit) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var look = TargetUtil.getLook(ref, store);
        var point = new Vector3d(look.getPosition()).fma(5, look.getDirection()).sub(0, .25, 0);
        var enemy = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(point), new Rotation3f());
        hold(Glyph.EDGE.raise(toggle(item(RAILGUN, 50_000)), false));
        var actor = enemy == null ? null : enemy.first();
        test.when(() -> actor == null || !actor.isValid() || EquipmentTests.lineUp(world, ref, actor, point, 128),
                world.getTps(), () -> {
            if (test.expect(actor != null && EquipmentTests.lineUp(world, ref, actor, point, 128),
                    "a live target is available for the charged beam")) {
                var health = store.getComponent(actor, EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
                float initial = health.get();
                int[] attacks = {0};
                try (var claim = MachinePermissions.register(c -> {
                    if (c.world() == world && c.kind() == Kind.ATTACK && RAILGUN.id().equals(c.action())
                            && player.ref().getUuid().equals(c.builder())) attacks[0]++;
                    return Decision.PASS;
                })) {
                    test.expect(fire() && attacks[0] == 1 && health.get() == initial - 6 && energy(hand()) == 50_000 - E,
                        "Edge applies once to the four-point beam through the native damage filter");
                }
            }
            if (actor != null && actor.isValid()) store.removeEntity(actor, RemoveReason.REMOVE);
            thunder(at, point, visit);
        });
    }

    private void thunder(Vector3i at, Vector3d point, Visit visit) {
        var store = player.ref().getReference().getStore();
        // Keep a heavy grounded NPC on the sightline while its spatial index updates.
        var floor = new Vector3i((int) Math.floor(point.x), (int) Math.floor(point.y) - 2, (int) Math.floor(point.z));
        var feet = new Vector3d(point.x, floor.y + 1, point.z);
        boolean added = block(floor) == BlockType.EMPTY;
        if (added) put(floor, STONE);
        var golem = NPCPlugin.get().spawnNPC(store, "Golem_Crystal_Thunder", null, new Vector3d(feet), new Rotation3f());
        if (!test.expect(golem != null && golem.first().isValid(), "spawn an uncharged thunder golem")) {
            if (added) put(floor, "air");
            forge(at, visit);
            return;
        }
        var target = golem.first();
        hold(toggle(item(RAILGUN, 4 * E)));
        test.later(4, () -> {
            var health = store.getComponent(target, EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
            var body = store.getComponent(target, TransformComponent.getComponentType());
            float initial = health.get();
            int[] denied = {0};
            try (var deny = MachinePermissions.register(c -> {
                if (c.world() != world || c.kind() != Kind.ATTACK || !RAILGUN.id().equals(c.action())
                        || !player.ref().getUuid().equals(c.builder())) return Decision.PASS;
                denied[0]++;
                return Decision.DENY;
            })) {
                body.setPosition(new Vector3d(feet));
                test.expect(fire() && denied[0] == 1 && !ThunderCharge.active(target, store)
                        && health.get() == initial && energy(hand()) == 3 * E,
                    "an attack veto prevents electrical conversion");
            }
            test.later(3, () -> {
                body.setPosition(new Vector3d(feet));
                test.expect(fire() && ThunderCharge.active(target, store) && health.get() == initial
                        && energy(hand()) == 2 * E, "the first permitted beam charges a golem in place of damage");
                test.later(3, () -> {
                    body.setPosition(new Vector3d(feet));
                    boolean second = fire();
                    var latest = store.getComponent(target, EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
                    test.expect(second && ThunderCharge.active(target, store) && latest.get() < initial
                            && energy(hand()) == E, "a second permitted beam hurts the charged golem without stacking · " + initial + " to " + latest.get()
                                + " · " + energy(hand()) + " E · hit " + second);
                    var bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(point).add(3, 0, 0), new Rotation3f());
                    if (test.expect(bird != null && bird.first().isValid(), "spawn a neutral target for the charged strike")) {
                        var victim = store.getComponent(bird.first(), EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
                        float before = victim.get();
                        test.expect(Creatures.hurt(world, bird.first(), "Physical", 2, target) && before - victim.get() == 4,
                            "the elemental deals double damage through the native combat filter");
                        if (bird.first().isValid()) store.removeEntity(bird.first(), RemoveReason.REMOVE);
                    }
                    if (target.isValid()) store.removeEntity(target, RemoveReason.REMOVE);
                    if (added) put(floor, "air");
                    forge(at, visit);
                });
            });
        });
    }

    private void forge(Vector3i at, Visit visit) {
        var frame = new Vector3i(at).add(0, 0, Integer.signum(window.z - at.z));
        put(at, AtomicForges.ID);
        test.later(8, () -> UpgradeLabScreenTests.assemble(test, world, at, 8));
        test.later(world.getTps() * 5 + 15, () -> {
            var forge = AtomicForges.at(world, at.x, at.y, at.z);
            if (!test.expect(forge != null && Assemblies.isReady(world, at.x, at.y, at.z)
                    && forge == AtomicForges.at(world, frame.x, frame.y, frame.z),
                    "a sealed eight-frame forge sits in the beam path")) {
                visit.finish();
                return;
            }
            hold(toggle(item(RAILGUN, 4 * E)));
            boolean[] seen = new boolean[2];
            try (var claim = MachinePermissions.register(contact -> {
                if (contact.kind() != Kind.USE || !RAILGUN.id().equals(contact.action())) return Decision.PASS;
                if (frame.equals(contact.x(), contact.y(), contact.z())) seen[0] = true;
                if (!at.equals(contact.x(), contact.y(), contact.z())) return Decision.PASS;
                seen[1] = true;
                return Decision.DENY;
            })) {
                test.expect(fire() && seen[0] && seen[1] && forge.getAmount() == 0,
                    "both the optical contact and the resolved forge controller are subject to claims");
            }
            test.later(4, () -> {
                hold(induction(hand(), 3));
                test.expect(fire() && energy(hand()) == 2 * E && forge.getAmount() == E && forge.laserEnergy() == E,
                    "a pulse through a frame pays full cost and supplies dry forging exactly once despite Induction");
            });
            test.later(8, () -> {
                hold(induction(toggle(item(RAILGUN, E - 1)), 6));
                test.expect(!fire() && energy(hand()) == E - 1 && forge.getAmount() == E,
                    "an overcharged railgun cannot transmit more energy than it holds");
                put(at, "air");
                test.later(4, () -> {
                    for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                        var cell = new Vector3i(at).add(dx, 0, dz);
                        if (!Blocks.isClear(block(cell))) put(cell, "air");
                    }
                    visit.finish();
                });
            });
        });
    }
}
