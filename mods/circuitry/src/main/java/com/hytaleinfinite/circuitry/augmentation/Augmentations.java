package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.ui.UpgradeLabPage;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;

/** Stations share physical trays. The only source of personal upgrades is the wearer's saved entity. */
public final class Augmentations {
    public static final String RESEARCH = "Circuitry_Research_Station";
    public static final String AUGMENTATION = "Circuitry_Augmentation_Station";
    public static final String ARCANE = "Circuitry_Arcane_Research_Station";
    public static final int MAX_FITTED = Augment.values().length + Implant.values().length;
    public static final int FIT_COST = 2_560;
    private static final ScopedValue<Boolean> CHECKING = ScopedValue.newInstance();
    private static final Set<String> STATIONS = Set.of(RESEARCH, AUGMENTATION, ARCANE);
    private static ComponentType<ChunkStore, Lab> type;
    private static ComponentType<EntityStore, AugmentProfile> profiles;

    private Augmentations() {}

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(Lab.class, Lab.ID, Lab.CODEC);
        profiles = plugin.getEntityStoreRegistry().registerComponent(
            AugmentProfile.class, "CircuitryAugments", AugmentProfile.CODEC);
        for (var id : STATIONS) CarriedComponent.register(id, type);
        EnergyLookup.registerComponent(type);
        ItemLookup.registerComponent(type);
        Inspector.register(Augmentations::inspect);
        for (String id : STATIONS) {
            SignalInputs.register(id);
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                var lab = BlockEntities.get(type, world, x, y, z);
                if (lab == null) {
                    return null;
                }
                return switch (kind) {
                    case ACTIVITY -> new SignalReadings.Reading(kind, lab.working() ? 1 : 0, 1);
                    case ITEMS -> SignalReadings.inventory(lab.output());
                    default -> null;
                };
            });
        }
        UpgradeLabPage.setup();
        ImplantEffects.setup(plugin, profiles);
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new BlockConfigSync<>(type) {});
        registry.registerSystem(new KeepEnergy<>(type, STATIONS, Lab::setEnergy) {});
        registry.registerSystem(new ScatterOnBreak<>(type, Lab::contents, true) {});
        var tracker = new BlockTracker(type) {};
        registry.registerSystem(tracker);
        WorldTicks.register(world -> {
            long[] stations = tracker.positions(world);
            // Make simultaneous attempts to use the last socket resolve in a stable order.
            Arrays.sort(stations);
            for (long pos : stations) {
                tick(world, pos);
            }
            PadVisit.tick(world, stations);
            AugmentEffects.tick(world);
        });
    }

    @Nullable
    public static Lab at(World world, int x, int y, int z) {
        long pos = Blocks.base(world, x, y, z);
        return type == null ? null : BlockEntities.get(type, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    @Nullable
    public static AugmentProfile profile(PlayerRef player) {
        var ref = player.getReference();
        return profiles == null || ref == null || !ref.isValid() ? null : ref.getStore().getComponent(ref, profiles);
    }

    public static boolean unlocked(PlayerRef player, Augment design) {
        var known = profile(player);
        return known != null && known.unlocked(design);
    }

    public static boolean fitted(PlayerRef player, Augment design) {
        var known = profile(player);
        return known != null && known.fitted(design);
    }

    public static int count(PlayerRef player) {
        var known = profile(player);
        return known == null ? 0 : known.count();
    }

    public static boolean active(PlayerRef player, Implant design) {
        var profile = profile(player);
        return profile != null && profile.active(design);
    }

    /** A station's library is shared. A wearer also retains each discovery when moving to another station. */
    public static boolean known(Lab lab, @Nullable AugmentProfile profile, Implant design) {
        return lab.knows(design) || profile != null && profile.knows(design);
    }

    /** Visiting a working rig teaches its library the wearer's fitted designs, including paused switches. */
    public static void shareFitted(World world, int x, int y, int z, PlayerRef player) {
        if (!world.isInThread() || !near(world, player, x, y, z)) return;
        var wearer = profile(player);
        var rig = BlockEntities.get(type, world, x, y, z);
        if (wearer == null || rig == null || rig.research() || !Assemblies.isReady(world, x, y, z)
                || Assemblies.quality(world, BlockPos.pack(x, y, z)) <= 0 || SignalInputs.level(world, x, y, z) > 0) return;
        boolean changed = false;
        for (var design : Implant.values()) {
            if (!wearer.has(design) || rig.knows(design)) continue;
            rig.learn(design);
            changed = true;
        }
        if (changed) BlockEntities.markChanged(world, x, y, z);
    }

    public enum Operation { DISCOVER, INSTALL, REMOVE, SWITCH, COMBINE }

    /** A neighbouring research station may be inside a different claim from the fitting rig. */
    private static boolean allowed(World world, int x, int y, int z, PlayerRef player, String id) {
        if (!MachinePermissions.registered()) return true;
        if (CHECKING.isBound()) return false;
        var target = Blocks.type(world, x, y, z);
        if (target == null) return false;
        long pos = BlockPos.pack(x, y, z);
        var parts = Assemblies.parts(world, pos);
        var contact = new MachinePermissions.Contact(world, player.getUuid(), x, y, z, Direction.DOWN,
            MachinePermissions.Kind.USE, id, target, ItemStack.EMPTY, "");
        return ScopedValue.where(CHECKING, true).call(() -> MachinePermissions.check(contact)) != MachinePermissions.Decision.DENY
            && target == Blocks.type(world, x, y, z) && parts == Assemblies.parts(world, pos)
            && Assemblies.isReady(world, x, y, z) && Assemblies.quality(world, pos) > 0;
    }

    /** Resolve the viewer and station again before each payment, including repeated and stale UI clicks. */
    public static String operate(World world, int x, int y, int z, PlayerRef player, Implant design, Operation op) {
        if (!world.isInThread() || CHECKING.isBound()) return "Wait for the station to be ready.";
        Lab lab = BlockEntities.get(type, world, x, y, z);
        if (lab == null || lab.research() && !lab.arcane() || !Assemblies.isReady(world, x, y, z)
                || Assemblies.quality(world, BlockPos.pack(x, y, z)) <= 0) return "Finish assembly first.";
        if (!near(world, player, x, y, z)) return "Move within eight blocks.";
        long pos = BlockPos.pack(x, y, z);
        var parts = Assemblies.parts(world, pos);
        var actor = player.getReference();
        if (!allowed(world, x, y, z, player, lab.arcane() ? ARCANE : AUGMENTATION)) return "Access denied.";
        if (op == Operation.DISCOVER && !lab.arcane() && !connected(world, x, y, z, player, design.discipline)) {
            return "Use an accessible " + design.discipline.label + " within 8 blocks on this level.";
        }
        // The permission hooks above may move the player, pause the rig or replace the assembly.
        if (lab != BlockEntities.get(type, world, x, y, z) || parts != Assemblies.parts(world, pos)
                || actor != player.getReference() || !near(world, player, x, y, z)) return "Reopen the station.";
        if (lab.busy() || SignalInputs.level(world, x, y, z) > 0) return "Wait for the station to be ready.";
        var ref = player.getReference();
        var profile = ref.getStore().ensureAndGetComponent(ref, profiles);
        if (lab.arcane() && (op != Operation.DISCOVER || design.discipline != Implant.Discipline.ARCANE)) {
            return "Use an Augmentation Station.";
        }
        if (op == Operation.SWITCH || op == Operation.COMBINE) {
            return ImplantEffects.toggle(world, player, design, op == Operation.COMBINE);
        }
        if (op == Operation.REMOVE) {
            if (!profile.has(design)) return "Design is not fitted.";
            if (AugmentProfile.size(design) && profile.active(design)) {
                String problem = ImplantMotion.sizeError(world, ref, profile, design, true);
                if (problem != null) return problem;
            }
            profile.remove(design);
            return "Removed. Research stays unlocked.";
        }
        boolean discover = op == Operation.DISCOVER;
        if (known(lab, profile, design) == discover) return discover ? "Already researched." : "Research this first.";
        if (profile.has(design)) return "Already fitted.";
        boolean creative = Creatures.isCreative(ref.getStore(), ref);
        if (discover) {
            for (var required : design.requires) {
                if (!known(lab, profile, required)) return "Research " + required.title + " first.";
            }
            if (!creative && lab.getAmount() < design.energy) return "Need " + Format.number(design.energy) + " E.";
        }
        if (!creative) {
            // One checked transaction can draw a partial stack from the station and finish it from the wearer.
            var carried = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
            if (!StudyMaterials.pay(design, discover, lab.stock(), carried)) {
                return "Carry or stock all listed materials.";
            }
        }
        lab.learn(design);
        if (discover) {
            if (!creative) lab.setEnergy(lab.getAmount() - design.energy);
            profile.discover(design);
        } else {
            profile.add(design);
            if (design == Implant.GATE) ImplantEffects.anchor(world, ref, profile);
        }
        BlockEntities.markChanged(world, x, y, z);
        return discover ? "Research saved." : design.switchable ? "Fitted. Use the switch below." : "Fitted.";
    }

    private static boolean connected(World world, int x, int y, int z, PlayerRef player, Implant.Discipline station) {
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                if (dx * dx + dz * dz > 64) continue;
                var block = Blocks.withoutState(Blocks.type(world, x + dx, y, z + dz));
                if (block != null && station.block.equals(block.getId()) && Assemblies.isReady(world, x + dx, y, z + dz)
                        && Assemblies.quality(world, BlockPos.pack(x + dx, y, z + dz)) > 0
                        && allowed(world, x + dx, y, z + dz, player, station.block)) return true;
            }
        }
        return false;
    }

    public static String research(World world, int x, int y, int z, PlayerRef player, Augment design) {
        return request(world, x, y, z, player, design, Action.RESEARCH);
    }

    public static String fit(World world, int x, int y, int z, PlayerRef player, Augment design) {
        return request(world, x, y, z, player, design, Action.FIT);
    }

    public static String remove(World world, int x, int y, int z, PlayerRef player, Augment design) {
        return request(world, x, y, z, player, design, Action.REMOVE);
    }

    private enum Action { RESEARCH, FIT, REMOVE }

    private static String request(World world, int x, int y, int z, PlayerRef player, Augment design, Action action) {
        long pos = Blocks.base(world, x, y, z);
        int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
        Lab lab = BlockEntities.get(type, world, bx, by, bz);
        if (lab == null || lab.research() != (action == Action.RESEARCH)
                || !Assemblies.isReady(world, bx, by, bz) || Assemblies.quality(world, pos) == 0) {
            return "Finish assembling this station first.";
        }
        if (!near(world, player, bx, by, bz)) {
            return "Move within eight blocks of the station.";
        }
        if (lab.busy()) {
            return "The station already has a job.";
        }
        if (SignalInputs.level(world, bx, by, bz) > 0) {
            return "Switch off the signal to resume.";
        }
        var current = profile(player);
        var known = current == null ? new AugmentProfile() : current;
        if (action != Action.REMOVE && !known.canLearn(design)) {
            return "Fit " + design.prerequisite().title() + " first.";
        }
        if (action != Action.FIT && !lab.output().isEmpty()) {
            return "Collect the output chip first.";
        }
        String reply;
        switch (action) {
            case RESEARCH -> {
                if (!lab.startResearch(design, known, player.getUuid())) {
                    return "Load all three ingredients in order.";
                }
                reply = "Research started.";
            }
            case FIT -> {
                if (known.fitted(design)) {
                    return "You already have this chip fitted.";
                }
                if (!lab.supplied(design)) {
                    return "Load a " + design.title() + " chip.";
                }
                lab.calibrate(design, player.getUuid());
                reply = "Stay nearby until calibration finishes.";
            }
            case REMOVE -> {
                if (!lab.eject(design, known)) {
                    return "You have no such chip fitted.";
                }
                reply = "Collect your chip from the output.";
            }
            default -> throw new IllegalArgumentException();
        }
        BlockEntities.markChanged(world, bx, by, bz);
        return reply;
    }

    private static boolean near(World world, PlayerRef player, int x, int y, int z) {
        var ref = ChargeStations.live(world, player);
        if (ref == null) {
            return false;
        }
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64;
    }

    @Nullable
    private static PlayerRef wearer(World world, @Nullable UUID key, int x, int y, int z) {
        for (var player : world.getPlayerRefs()) {
            if (player.getUuid().equals(key) && near(world, player, x, y, z)) {
                return player;
            }
        }
        return null;
    }

    private static void tick(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var lab = BlockEntities.get(type, world, x, y, z);
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (lab == null || block == null || !(lab.arcane() ? ARCANE : lab.research() ? RESEARCH : AUGMENTATION).equals(block.getId())) {
            return;
        }
        lab.beginTick();
        String idle = Assemblies.idleState(world, x, y, z);
        float quality = Assemblies.quality(world, pos);
        Augment design = lab.job();
        boolean fitting = !lab.research() && design != null;
        var player = lab.wearer() == null ? null : wearer(world, lab.wearer(), x, y, z);
        if (fitting && player == null) {
            lab.clear(Lab.Status.MISSING);
            BlockEntities.markChanged(world, x, y, z);
        } else if (idle == null || quality == 0 || SignalInputs.level(world, x, y, z) > 0) {
            lab.pause();
        } else {
            AugmentProfile target = player == null ? null
                : world.getEntityStore().getStore().ensureAndGetComponent(player.getReference(), profiles);
            if (lab.work(world.getTps(), quality, target)) {
                BlockEntities.markChanged(world, x, y, z);
                if (fitting && player != null && !lab.busy() && lab.status() == Lab.Status.IDLE) {
                    player.sendMessage(Message.translation("circuitry.augmentation.fitted")
                        .param("chip", design.title()).param("effect", design.effect()));
                }
            }
        }
        if (idle != null) {
            Blocks.setState(world, x, y, z, lab.working() ? "Working" : idle);
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        Lab lab = BlockEntities.get(type, world, x, y, z);
        if (lab == null) {
            return;
        }
        lines.add(lab.arcane() ? "Arcane Research Station" : lab.research() ? "Research Station" : "Augmentation Station");
        lines.add(lab.operation() + " · " + switch (lab.status()) {
            case WORKING -> Math.round(lab.progressShare() * 100) + "%";
            case NO_ENERGY -> "waiting for energy";
            case FULL -> "clear the output";
            case MISSING -> "job cancelled";
            case PAUSED -> "assembly or signal pause";
            case IDLE -> lab.research() ? "select a design" : "fit or remove a chip";
        });
        lines.add(Format.number(lab.getAmount()) + " / " + Format.number(lab.getCapacity()) + " E");
        if (lab.busy()) {
            long reserved = Math.round((double) lab.progressShare() * lab.cost());
            lines.add("Reserved " + Format.number(reserved) + " / " + Format.number(lab.cost()) + " E");
        }
        lines.add(lab.itemFaces().all() ? "All faces · feed supplies and collect finished chips"
            : lab.supportsStock() ? "Feed stock from the sides and chip parts from above. Collect chips below."
            : "Feed any side except below. Collect chips below.");
    }
}
