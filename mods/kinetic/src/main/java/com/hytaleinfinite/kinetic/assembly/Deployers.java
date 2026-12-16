package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.item.Worktop;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.logistics.Depot;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.machine.Presses;
import java.util.List;
import org.joml.Vector3d;

/** The shaft drives a single stroke, with the item exchange at the bottom of the stroke. */
public final class Deployers {
    private static final ItemDisplays DISPLAYS = new ItemDisplays();

    private Deployers() {}

    public static void setup(KineticPlugin plugin) {
        Deployer.type = plugin.getChunkStoreRegistry().registerComponent(Deployer.class, Deployer.ID, Deployer.CODEC);
        ItemLookup.registerComponent(Deployer.type);
        plugin.getCodecRegistry(Interaction.CODEC)
            .register(DeployerInteraction.ID, DeployerInteraction.class, DeployerInteraction.CODEC);
        Inspector.register(Deployers::inspect);
        SignalInputs.register(Deployer.BLOCK);
        SignalReadings.register(Deployer.BLOCK, (world, x, y, z, kind) -> {
            Deployer arm = Deployer.at(world, x, y, z);
            if (arm == null) {
                return null;
            }
            ItemStack held = arm.hand();
            return switch (kind) {
                case ITEMS -> held == null || held.getItem() == null ? new SignalReadings.Reading(kind, 0, 1)
                    : new SignalReadings.Reading(kind, held.getQuantity(), held.getItem().getMaxStack());
                case ACTIVITY -> new SignalReadings.Reading(kind, arm.pending == null && arm.action == null ? 0 : 1, 1);
                default -> null;
            };
        });
    }

    public static void start(KineticPlugin plugin) {
        BlockTracker arms = new BlockTracker(Deployer.type) {};
        plugin.getChunkStoreRegistry().registerSystem(arms);
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(Deployer.type, Deployer::contents) {});
        WorldTicks.register(world -> {
            long[] positions = arms.positions(world);
            DISPLAYS.keep(world, positions);
            for (long pos : positions) {
                tick(world, pos, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            }
        });
    }

    private static void tick(World world, long pos, int x, int y, int z) {
        Deployer arm = Deployer.at(world, x, y, z);
        if (arm == null) {
            DISPLAYS.show(world, pos);
            return;
        }
        KineticNetworks drive = KineticNetworks.of(world);
        float stroke = drive.stroke(x, y, z);
        boolean ready = drive.speed(x, y, z) != 0 && SignalInputs.level(world, x, y, z) == 0
            && Blocks.isClear(Blocks.type(world, x, y - 1, z));
        Worktop top = ready ? ItemLookup.worktop(world, x, y - 2, z) : null;
        if (!ready) {
            arm.pending = null;
            arm.action = null;
        } else if (top == null) {
            arm.pending = null;
            useBelow(world, x, y, z, arm, drive, stroke);
        } else {
            arm.action = null;
            work(world, x, y, z, arm, top, drive, stroke);
        }
        show(world, pos, x, y, z, arm, stroke);
    }

    private static void useBelow(World world, int x, int y, int z, Deployer arm, KineticNetworks drive, float stroke) {
        if (arm.action != null && (stroke < 0 || stroke >= .5f)) {
            var contact = arm.action;
            arm.action = null;
            if (contact.apply(world, x, y - 2, z, arm.hand())) {
                arm.consumeOne();
                BlockEntities.markChanged(world, x, y, z);
                contact(world, x, y, z, false);
            }
            return;
        }
        if (stroke >= 0 && arm.action == null) return;
        var next = DeployerUse.plan(world, x, y - 2, z, arm.hand());
        if (arm.action != null && !arm.action.equals(next)) arm.action = null;
        if (stroke < 0 && next != null && drive.strike(x, y, z)) arm.action = next;
    }

    public static boolean filter(World world, int x, int y, int z, ItemStack sample) {
        if (!world.isInThread()) return false;
        var arm = Deployer.at(world, x, y, z);
        if (arm == null || !arm.select(sample)) return false;
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    private static void work(World world, int x, int y, int z, Deployer arm, Worktop top, KineticNetworks drive, float stroke) {
        boolean idle = stroke < 0;
        if (arm.pending != null && (idle || stroke >= .5f)) {
            var expected = arm.pending;
            arm.pending = null;
            if (arm.apply(top, expected, false)) {
                BlockEntities.markChanged(world, x, y, z);
                contact(world, x, y, z, expected.cost() == 0);
            }
        }
        var next = SequencedAssembly.find(top.held(), arm.hand());
        if (arm.pending != null && !arm.pending.equals(next)) {
            arm.pending = null;
        }
        if (next == null) {
            return;
        }
        boolean starting = idle && arm.apply(top, next, true) && drive.strike(x, y, z);
        if (starting) {
            arm.pending = next;
        }
        // Keep a matching stack centered, including between strokes, while waiting for supplies or space.
        top.claim(starting);
    }

    private static void contact(World world, int x, int y, int z, boolean stripping) {
        var store = world.getEntityStore().getStore();
        int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Deployer", -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + .5, y - 1, z + .5, store);
        }
        ParticleUtil.spawnParticleEffect(stripping ? "Kinetic_Saw" : "Kinetic_Press",
            new Vector3d(x + .5, y - 1.1, z + .5), store);
    }

    private static void show(World world, long pos, int x, int y, int z, Deployer arm, float stroke) {
        ItemStack held = arm.hand();
        if (held == null) {
            DISPLAYS.show(world, pos);
            return;
        }
        double down = stroke < 0 ? 0 : stroke < .5 ? Math.pow(stroke * 2, 3) : Math.min(1, (1 - stroke) * 3);
        Vector3d grip = new Vector3d(x + .5, y - (12 + 25 * down) / 32, z + .5);
        DISPLAYS.show(world, pos, new ItemDisplays.Shown(held, grip, 0, .58f));
    }

    public static List<ItemStack> shown(World world, int x, int y, int z) {
        return DISPLAYS.shown(world, x, y, z);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        Deployer arm = Deployer.at(world, x, y, z);
        if (arm == null) {
            Depot depot = Depots.at(world, x, y, z);
            if (depot != null) {
                if (!SequencedAssembly.describe(depot.held(), lines)) {
                    for (var item : depot.contents()) {
                        if (SequencedAssembly.describe(item, lines)) {
                            break;
                        }
                    }
                }
            } else if (Presses.at(world, x, y, z) != null) {
                Worktop top = ItemLookup.worktop(world, x, y - 2, z);
                if (top != null) {
                    SequencedAssembly.describe(top.held(), lines);
                }
            }
            return;
        }

        ItemStack hand = arm.hand();
        if (!arm.supply().isEmpty()) lines.add("Feed only · " + arm.supply().replace('_', ' ') + " · crouch + F empty to clear");
        lines.add(hand == null ? "Empty hand · load an ingredient or a hatchet" : "Hand · " + Format.items(hand));
        if (arm.canExtract()) {
            lines.add("Broken hatchet · remove it with an empty hand");
        } else if (hand != null && hand.getMaxDurability() > 0) {
            lines.add("Durability · " + (int) hand.getDurability() + " / " + (int) hand.getMaxDurability());
        }
        if (SignalInputs.level(world, x, y, z) > 0) {
            lines.add("Paused by signal");
        } else if (KineticNetworks.of(world).speed(x, y, z) == 0) {
            lines.add("Waiting for rotation");
        }
        if (!Blocks.isClear(Blocks.type(world, x, y - 1, z))) {
            lines.add("Clear the space directly under the hand");
            return;
        }
        Worktop top = ItemLookup.worktop(world, x, y - 2, z);
        if (top == null && DeployerUse.accepts(hand)) {
            var action = DeployerUse.plan(world, x, y - 2, z, hand);
            lines.add(action == null ? "Check the support, bed, crop or burner two blocks below" : action.describe());
            return;
        }
        if (top == null || ItemStack.isEmpty(top.held())) {
            lines.add("Place work on a depot or moving belt two blocks below");
            if (hand != null && !arm.canExtract()) {
                SequencedAssembly.suggest(null, hand, lines);
            }
            return;
        }
        boolean assembly = SequencedAssembly.describe(top.held(), lines);
        var job = SequencedAssembly.find(top.held(), hand);
        if (job == null) {
            lines.add("No match for " + Format.items(top.held()));
            if (!assembly) {
                SequencedAssembly.suggest(top.held(), null, lines);
            }
        } else if (!job.ready(hand)) {
            if (hand == null && !assembly && job.cost() > 0) {
                SequencedAssembly.suggest(top.held(), null, lines);
            } else if (!assembly || hand != null) {
                lines.add("Needs " + job.requirement());
            }
        } else if (!arm.apply(top, job, true)) {
            lines.add("Waiting for output space");
        } else {
            lines.add((arm.pending == null ? "Ready to make " : "Making ") + SequencedAssembly.name(job.result()));
        }
    }
}
