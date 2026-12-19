package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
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
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.logistics.Depot;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.machine.Presses;
import com.hytaleinfinite.kinetic.workshop.DepotTools;
import java.util.List;
import org.joml.Vector3d;

/** The shaft drives a single stroke, with the item exchange at full extension. */
public final class Deployers {
    private static final ItemDisplays DISPLAYS = new ItemDisplays();

    private Deployers() {}

    private static Runnable unregisterTools;

    public static void shutdown() {
        if (unregisterTools != null) unregisterTools.run();
        unregisterTools = null;
    }

    public static void setup(KineticPlugin plugin) {
        shutdown();
        unregisterTools = HandTools.register();
        Deployer.type = plugin.getChunkStoreRegistry().registerComponent(Deployer.class, Deployer.ID, Deployer.CODEC);
        MachineOwners.type = plugin.getEntityStoreRegistry().registerResource(MachineOwners.class, MachineOwners::new);
        ItemLookup.registerComponent(Deployer.type);
        plugin.getCodecRegistry(Interaction.CODEC)
            .register(DeployerInteraction.ID, DeployerInteraction.class, DeployerInteraction.CODEC);
        Inspector.register(Deployers::inspect);
        WrenchInteraction.register((world, buffer, player, pos) -> {
            if (Deployer.at(world, pos.x, pos.y, pos.z) == null) return false;
            var state = buffer.getComponent(player, MovementStatesComponent.getComponentType());
            if (state == null || state.getMovementStates() == null || !state.getMovementStates().crouching) {
                return turn(world, pos.x, pos.y, pos.z);
            }
            if (!toggleMode(world, pos.x, pos.y, pos.z)) return false;
            var actor = buffer.getComponent(player, PlayerRef.getComponentType());
            if (actor != null) actor.sendMessage(Message.raw(Deployer.at(world, pos.x, pos.y, pos.z).punching()
                ? "Deployer · Strike with a tool or melee weapon" : "Deployer · Use items or operate a control"));
            return true;
        });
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
                case ACTIVITY -> new SignalReadings.Reading(kind, arm.pending == null && arm.action == null && arm.blow == null ? 0 : 1, 1);
                default -> null;
            };
        });
    }

    public static void start(KineticPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new MachineOwners.Observe());
        BlockTracker arms = new BlockTracker(Deployer.type) {};
        plugin.getChunkStoreRegistry().registerSystem(arms);
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(Deployer.type, Deployer::retire, true) {});
        WorldTicks.register(world -> {
            world.getEntityStore().getStore().getResource(MachineOwners.type).bind(world);
            long[] positions = arms.positions(world);
            DISPLAYS.keep(world, positions);
            for (long pos : positions) {
                tick(world, pos, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            }
        });
    }

    /** The hand points away from the drive shaft in the local model. */
    public static Direction facing(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, -1, 0));
    }

    public static boolean toggleMode(World world, int x, int y, int z) {
        if (!world.isInThread()) return false;
        var arm = Deployer.at(world, x, y, z);
        if (arm == null) return false;
        arm.switchMode();
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    public static boolean turn(World world, int x, int y, int z) {
        if (!world.isInThread()) return false;
        Deployer arm = Deployer.at(world, x, y, z);
        if (arm == null) return false;
        Direction next = Direction.ALL[(facing(world, x, y, z).ordinal() + 1) % Direction.ALL.length];
        if (!Blocks.reorient(world, x, y, z, RotationTuple.get(Blocks.rotationFacing(next.opposite())))) return false;
        arm.cancel();
        KineticNetworks.of(world).markDirtyAround(x, y, z);
        KineticNetworks.of(world).refreshLater(x, y, z);
        return true;
    }

    private static void tick(World world, long pos, int x, int y, int z) {
        Deployer arm = Deployer.at(world, x, y, z);
        if (arm == null) {
            DISPLAYS.show(world, pos);
            return;
        }
        KineticNetworks drive = KineticNetworks.of(world);
        float stroke = drive.stroke(x, y, z);
        Direction d = facing(world, x, y, z);
        if (arm.aiming != d) arm.cancel();
        boolean ready = drive.speed(x, y, z) != 0 && SignalInputs.level(world, x, y, z) == 0
            && Blocks.isClear(Blocks.type(world, x + d.dx, y + d.dy, z + d.dz));
        if (!ready) {
            arm.cancel();
            if (arm.owner != null && (arm.hand() != null || arm.punching()) && world.getTick() >= arm.reviewAfter) {
                arm.reviewAfter = world.getTick() + 20;
                if (!arm.excluded() && !arm.returnsFull() && Blocks.isClear(Blocks.type(world, x + d.dx, y + d.dy, z + d.dz))
                        && MachineOwners.player(world, arm.owner) != null) {
                    int tx = x + 2 * d.dx, ty = y + 2 * d.dy, tz = z + 2 * d.dz;
                    if (arm.punching()) {
                        if (!Blocks.isClear(Blocks.type(world, tx, ty, tz)))
                            MachineOwners.review(world, arm, DeployerStrike.plan(world, tx, ty, tz, d, arm));
                    } else if (ItemLookup.worktop(world, tx, ty, tz) == null) {
                        MachineOwners.review(world, arm, DeployerUse.plan(world, tx, ty, tz, d, arm.hand()), tx, ty, tz);
                    }
                }
            }
        } else if (arm.returnsFull() || arm.excluded()) {
            arm.cancel();
            arm.blocked = arm.excluded() ? "Remove the supply excluded by the filter" : "Empty an output slot to resume";
            if (!arm.punching()) {
                var top = ItemLookup.worktop(world, x + 2 * d.dx, y + 2 * d.dy, z + 2 * d.dz);
                if (top != null && SequencedAssembly.find(top.held(), arm.hand()) != null) top.claim(false);
            }
        } else if (arm.punching()) {
            arm.aiming = d;
            strike(world, x, y, z, arm, drive, stroke);
        } else {
            arm.aiming = d;
            Worktop top = ItemLookup.worktop(world, x + 2 * d.dx, y + 2 * d.dy, z + 2 * d.dz);
            if (top == null) {
                arm.pending = null;
                useWorld(world, x, y, z, arm, drive, stroke);
            } else {
                arm.action = null;
                work(world, x, y, z, arm, top, drive, stroke);
            }
        }
        show(world, pos, x, y, z, arm, d, stroke);
    }

    /** A protection listener can turn, unload or remove the machine during the callback. */
    private static boolean current(World world, int x, int y, int z, Deployer arm, Direction d, ItemStack hand) {
        return Deployer.at(world, x, y, z) == arm && arm.aiming == d && facing(world, x, y, z) == d
            && !arm.returnsFull() && !arm.excluded() && java.util.Objects.equals(hand, arm.hand())
            && SignalInputs.level(world, x, y, z) == 0
            && Blocks.isClear(Blocks.type(world, x + d.dx, y + d.dy, z + d.dz));
    }

    private static void strike(World world, int x, int y, int z, Deployer arm, KineticNetworks drive, float stroke) {
        Direction d = arm.aiming;
        if (arm.blow != null && (stroke < 0 || stroke >= .5f)) {
            var hit = arm.blow;
            arm.blow = null;
            if (!hit.equals(DeployerStrike.plan(world, x + 2 * d.dx, y + 2 * d.dy, z + 2 * d.dz, d, arm))) return;
            if (!MachineOwners.permit(world, arm, hit)) {
                arm.blocked = "Waiting for permission to break the target";
                return;
            }
            arm.blocked = null;
            if (current(world, x, y, z, arm, d, hit.tool()) && hit.apply(world, arm)) {
                BlockEntities.markChanged(world, x, y, z);
                contact(world, x, y, z, d, false);
            }
        } else if (stroke < 0) {
            var hit = DeployerStrike.plan(world, x + 2 * d.dx, y + 2 * d.dy, z + 2 * d.dz, d, arm);
            if (hit != null && !MachineOwners.available(world, arm, hit)) {
                arm.blocked = "New work · builder needed for permission";
                return;
            }
            if (hit == null) arm.blocked = null;
            if (hit != null && drive.strike(x, y, z)) {
                arm.blow = hit;
                MachineOwners.review(world, arm, hit);
            }
        }
    }

    private static void useWorld(World world, int x, int y, int z, Deployer arm, KineticNetworks drive, float stroke) {
        Direction d = arm.aiming;
        int tx = x + 2 * d.dx, ty = y + 2 * d.dy, tz = z + 2 * d.dz;
        if (arm.served != null && !MealService.crouching(MachineOwners.player(world, arm.served))) arm.served = null;
        if (arm.action != null && (stroke < 0 || stroke >= .5f)) {
            var contact = arm.action;
            arm.action = null;
            var input = arm.hand();
            if (!contact.equals(DeployerUse.plan(world, tx, ty, tz, d, input)) || !contact.fits(world, arm)) return;
            if (!MachineOwners.permit(world, arm, contact, tx, ty, tz)) {
                arm.blocked = "Waiting for permission to change the target";
                return;
            }
            arm.blocked = null;
            if (current(world, x, y, z, arm, d, input) && contact.apply(world, tx, ty, tz, arm)) {
                BlockEntities.markChanged(world, x, y, z);
                contact(world, x, y, z, d, false);
            }
            return;
        }
        if (stroke >= 0 && arm.action == null) return;
        var next = DeployerUse.plan(world, tx, ty, tz, d, arm.hand());
        if (next != null && !next.fits(world, arm)) next = null;
        if (next != null && !MachineOwners.available(world, arm, next, tx, ty, tz)) {
            arm.action = null;
            arm.blocked = "New work · builder needed for permission";
            return;
        }
        if (next == null) arm.blocked = null;
        if (arm.action != null && !arm.action.equals(next)) arm.action = null;
        if (stroke < 0 && next != null && drive.strike(x, y, z)) {
            arm.action = next;
            MachineOwners.review(world, arm, next, tx, ty, tz);
        }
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
                contact(world, x, y, z, arm.aiming, expected.cost() == 0);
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

    private static Vector3d along(int x, int y, int z, Direction d, double distance) {
        return new Vector3d(x + .5 + d.dx * distance, y + .5 + d.dy * distance, z + .5 + d.dz * distance);
    }

    private static void contact(World world, int x, int y, int z, Direction d, boolean stripping) {
        var tip = along(x, y, z, d, 1.6);
        var store = world.getEntityStore().getStore();
        int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Deployer", -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, tip.x, tip.y, tip.z, store);
        }
        ParticleUtil.spawnParticleEffect(stripping ? "Kinetic_Saw" : "Kinetic_Press",
            tip, store);
    }

    private static void show(World world, long pos, int x, int y, int z, Deployer arm, Direction d, float stroke) {
        ItemStack held = arm.hand();
        if (held == null) {
            DISPLAYS.show(world, pos);
            return;
        }
        double extension = stroke < 0 ? 0 : stroke < .5 ? Math.pow(stroke * 2, 3) : Math.min(1, (1 - stroke) * 3);
        Vector3d grip = along(x, y, z, d, (28 + 25 * extension) / 32);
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
        lines.add(hand == null ? "Empty hand · load a supply, tool or polishing cloth" : "Hand · " + Format.items(hand));
        var products = arm.products();
        if (!products.isEmpty()) {
            lines.add("Output · " + products.size() + " / " + Deployer.OUTPUT_SLOTS + " stacks · empty-hand F to take " + Format.items(products.getFirst()));
        }
        if (arm.spent()) {
            lines.add("Broken tool · remove it with an empty hand");
        } else if (DepotTools.remaining(hand) > 0) {
            lines.add("Polishing uses · " + DepotTools.remaining(hand) + " / " + DepotTools.USES);
        } else if (hand != null && hand.getMaxDurability() > 0) {
            lines.add("Durability · " + (int) hand.getDurability() + " / " + (int) hand.getMaxDurability());
        }
        if (SignalInputs.level(world, x, y, z) > 0) {
            lines.add("Paused by signal");
        } else if (KineticNetworks.of(world).speed(x, y, z) == 0) {
            lines.add("Waiting for rotation");
        }
        Direction d = facing(world, x, y, z);
        lines.add("Facing " + d.name().toLowerCase(java.util.Locale.ROOT) + " · wrench to turn");
        lines.add((arm.punching() ? "Strike" : "Use") + " · crouch and wrench to switch");
        if (arm.blocked != null) {
            lines.add(arm.blocked);
            return;
        }
        if (!Blocks.isClear(Blocks.type(world, x + d.dx, y + d.dy, z + d.dz))) {
            lines.add("Clear the space directly in front of the hand");
            return;
        }
        int tx = x + 2 * d.dx, ty = y + 2 * d.dy, tz = z + 2 * d.dz;
        if (arm.punching()) {
            if (arm.blow != null) lines.add("Striking");
            else if (ItemStack.isEmpty(hand) && !arm.supply().isEmpty()) lines.add("Waiting for the selected tool");
            else if (!DeployerStrike.tool(hand)) lines.add("Light punch · use a tool for harder blocks");
            else if (products.size() >= 10) lines.add("Make room for drops");
            else lines.add("Aim at a suitable block or creature two blocks ahead");
            return;
        }
        Worktop top = ItemLookup.worktop(world, tx, ty, tz);
        if (top == null && (ItemStack.isEmpty(hand) || DeployerUse.accepts(hand))) {
            var action = DeployerUse.plan(world, tx, ty, tz, d, hand);
            lines.add(action == null ? "Check the work or control two blocks ahead"
                : action.fits(world, arm) ? action.describe()
                : action.action() == DeployerUse.Action.THROW ? "Waiting for the builder or the next throw"
                : "Make room for the returned container");
            return;
        }
        if (top == null || ItemStack.isEmpty(top.held())) {
            lines.add("Place work on a depot or moving belt two blocks ahead");
            if (hand != null && !arm.spent()) {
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
