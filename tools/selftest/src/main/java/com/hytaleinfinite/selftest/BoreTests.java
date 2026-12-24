package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerator;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.FieldDevice;
import com.hytaleinfinite.circuitry.ui.AcceleratorPage;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** One isolated line. Every shot uses the real launcher input, motor, movement and impact. */
record BoreTests(SelfTest test, World world, PretendPlayer player, int x, int y, int z) {
    private static final long ENERGY = 499L * 500 * 5;
    private static final String STONE = "Rock_Stone";
    private static final String FEED = "Circuitry_Carbon_Dust";

    private Accelerator source() { return Accelerators.at(world, x, y, z); }
    private void put(int dx, int dy, String id) { Blocks.place(world, x + dx, y + dy, z, id, RotationTuple.NONE); }
    private BlockType target() { return Blocks.type(world, x + 4, y, z); }
    private void charge() { Accelerators.power(world, BlockPos.pack(x, y - 1, z)).setEnergy(5_000_000); }
    private void load(int count) {
        charge();
        test.expect(source().port(Direction.UP).insert(new ItemStack(FEED, count), false) == count, "feed " + count + " test projectiles");
        if (!source().enabled()) source().toggle();
    }

    void run(Runnable next) {
        put(0, 0, Accelerators.ID);
        put(0, -1, Accelerators.MOTOR);
        put(-1, 0, "Signals_Constant");
        put(4, 0, STONE);
        player.stand(x + .5, y, z - 2.5);
        test.later(8, () -> {
            test.expect(source().selectRecipe(16) && source().bore() && !source().enabled() && !source().repeating(),
                "Bore shot defaults to stopped single shots");
            var page = AcceleratorPage.open(player.ref(), world, new Vector3i(x, y, z));
            player.open(page);
            test.later(5, () -> {
                test.expect(player.seen().contains("#Repeat") && "Repeat off".equals(player.text("RepeatText")),
                    "Bore panel offers an explicit repeat switch");
                test.expect(player.seen().contains("#FlightReport") && "Show power".equals(player.text("ReadingsText")),
                    "a live projectile panel starts on the flight monitor");
                player.click("Readings");
                test.later(4, () -> {
                    test.expect(!player.seen().contains("#FlightReport") && "Show flight".equals(player.text("ReadingsText"))
                        && !source().enabled(), "changing instruments keeps the stopped launcher and its power display");
                    player.click("Readings");
                });
                test.later(8, () -> {
                    test.expect(player.seen().contains("#FlightReport") && "Before launch".equals(player.text("FlightEvent")),
                        "the same viewer can return to the original flight monitor");
                    player.click("Repeat");
                });
                test.later(13, () -> {
                    var saved = Accelerator.CODEC.decode(Accelerator.CODEC.encode(source(), new ExtraInfo()), new ExtraInfo());
                    test.expect(source().repeating() && saved.repeating() && "Repeat on".equals(player.text("RepeatText")),
                        "repeat is bound to the live operator and survives save");
                    player.click("Run");
                    test.later(4, () -> {
                        player.dismiss();
                        load(3);
                        test.later(5, () -> waiting(next));
                    });
                });
            });
        });
    }

    private void waiting(Runnable next) {
        var bore = source();
        test.expect(bore.status() == FieldDevice.Status.SIGNAL && bore.input().getItemStack((short) 0).getQuantity() == 3,
            "a signal holds the paid injector before consuming repeat feed");
        put(-1, 0, "air");
        test.later(16, () -> {
            test.expect(bore.enabled() && bore.batches() == 3 && bore.input().isEmpty() && target() == BlockType.EMPTY
                    && Accelerators.power(world, BlockPos.pack(x, y - 1, z)).getAmount() == 5_000_000 - 3 * ENERGY,
                "three clear Bore shots consume three items and three charges, got " + bore.event() + " / " + bore.batches());
            CanisterTests.FORBID.set(new Vector3i(x, y, z));
            load(1);
            test.later(7, () -> {
                CanisterTests.FORBID.remove();
                test.expect(!bore.enabled() && !bore.input().isEmpty(), "a native launcher Use veto saves the next repeat item");
                put(4, 0, STONE);
                var blocked = MachinePermissions.register(c -> c.world() == world && c.kind() == Kind.BREAK
                    && player.ref().getUuid().equals(c.builder()) && c.x() == x + 4 && c.y() == y && c.z() == z
                    ? Decision.DENY : Decision.PASS);
                if (!bore.enabled()) bore.toggle();
                test.later(7, () -> {
                    blocked.close();
                    test.expect(!bore.enabled() && bore.input().isEmpty() && STONE.equals(target().getId()),
                        "a claimed impact stops repeating at the protected cell");
                    events(next);
                });
            });
        });
    }

    private void events(Runnable next) {
        var at = new Vector3i(x + 4, y, z);
        var denied = BreakGuard.protect(world, at);
        load(1);
        test.later(7, () -> {
            denied.close();
            test.expect(denied.denied() == 1 && player.ref().getUuid().equals(denied.actor()) && STONE.equals(target().getId()),
                "a live player break veto also stops the escaped shot");
            var changed = BreakGuard.observe(world, at, () -> {
                put(4, 0, "air");
                put(4, 0, STONE);
            });
            load(1);
            test.later(7, () -> {
                changed.close();
                test.expect(changed.actor() != null && STONE.equals(target().getId()),
                    "a same-material replacement during the break event is preserved");
                put(4, 1, "Furniture_Crude_Chest_Small");
                test.expect(Blocks.type(world, x + 4, y + 1, z) != BlockType.EMPTY, "put a container on the beam target");
                load(1);
                test.later(7, () -> {
                    test.expect(STONE.equals(target().getId()), "an escaped shot cannot break a container's floor");
                    put(4, 1, "air");
                    put(4, 0, "air");
                    var guest = new PretendPlayer(137);
                    guest.join();
                    test.when(guest::hasJoined, 60 * world.getTps(), () -> test.later(12, () -> pvp(guest, next)));
                });
            });
        });
    }

    private void pvp(PretendPlayer guest, Runnable next) {
        var ref = guest.ref().getReference();
        var store = ref.getStore();
        Player.setGameMode(ref, GameMode.Adventure, store);
        var hp = store.getComponent(ref, EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
        float health = hp.get();
        boolean pvp = world.getWorldConfig().isPvpEnabled();
        world.getWorldConfig().setPvpEnabled(false);
        put(4, -1, STONE);
        guest.stand(x + 4.5, y, z + .5);
        test.later(5, () -> {
            load(1);
            test.later(6, () -> {
                test.expect(hp.get() == health, "a projectile cannot harm a player with PvP disabled");
                world.getWorldConfig().setPvpEnabled(true);
                boolean[] seen = {false};
                var shield = MachinePermissions.register(c -> {
                    if (c.world() != world || c.kind() != Kind.ATTACK || !Accelerators.ID.equals(c.action())) return Decision.PASS;
                    seen[0] = player.ref().getUuid().equals(c.builder()) && c.x() == x + 4 && c.z() == z;
                    return Decision.DENY;
                });
                load(1);
                test.later(6, () -> {
                    shield.close();
                    world.getWorldConfig().setPvpEnabled(pvp);
                    test.expect(seen[0] && hp.get() == health, "an attack claim protects the same player even in a PvP world");
                    guest.stand(x + 20.5, y, z - 4.5);
                    momentum(false, next);
                });
            });
        });
    }

    private void momentum(boolean interrupt, Runnable next) {
        var store = world.getEntityStore().getStore();
        var animal = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + 4.5, y + .02, z + .5),
            new Rotation3f());
        if (!test.expect(animal != null, "put a living target in the gap")) {
            next.run();
            return;
        }
        var bird = animal.first();
        test.later(5, () -> {
            var stats = store.getComponent(bird, EntityStatMap.getComponentType());
            int stat = DefaultEntityStatTypes.getHealth();
            stats.setStatValue(stat, 11.25f);
            float hp = stats.get(stat).get();
            int[] contact = {0};
            float[] atImpact = {0};
            var bore = source();
            var hook = MachinePermissions.register(c -> {
                if (c.world() == world && c.kind() == Kind.ATTACK && Accelerators.ID.equals(c.action())
                        && c.x() == x + 4 && c.z() == z && ++contact[0] == 1) {
                    atImpact[0] = stats.get(stat).get();
                    if (interrupt) bore.toggle();
                }
                return Decision.PASS;
            });
            load(1);
            test.later(6, () -> {
                hook.close();
                if (!interrupt) {
                    long left = 500 - (long) Math.ceil(atImpact[0]);
                    test.expect(atImpact[0] > 0 && atImpact[0] < 100 && contact[0] == 1 && bore.impact() == left
                            && (!bird.isValid() || stats.get(stat).get() <= 0),
                        "a paid shot loses only the struck creature's remaining health · " + atImpact[0] + " · "
                            + contact[0] + " contact(s), " + bore.impact() + " left");
                    test.later(18, () -> momentum(true, next));
                    return;
                }
                test.expect(contact[0] == 1 && bird.isValid() && stats.get(stat).get() >= hp
                        && !bore.enabled() && bore.inFlight(),
                    "a stop during the attack check protects the target and pauses the same shot");
                if (bird.isValid()) store.removeEntity(bird, RemoveReason.REMOVE);
                put(4, -1, "air");
                if (bore.inFlight() && !bore.enabled()) bore.toggle();
                test.later(6, () -> {
                    test.expect(!bore.inFlight() && bore.input().isEmpty() && bore.impact() == 500,
                        "the unspent speed finishes the paused shot without another item");
                    if (bore.enabled()) bore.toggle();
                    bore.reverse();
                    test.expect(!bore.repeating() && bore.repeat(player.ref().getUuid(), true)
                        && bore.selectRecipe(0) && !bore.repeating(), "a new direction or recipe disarms repeating fire");
                    next.run();
                });
            });
        });
    }
}
