package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import com.hytaleinfinite.circuitry.ui.ChargeStationPage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Service occupied pads on their world thread. No player, inventory or open transfer survives a tick. */
public final class ChargeStations {
    public static final String ID = "Circuitry_Charge_Station";
    private static ComponentType<ChunkStore, ChargeStation> type;

    private ChargeStations() {}

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(ChargeStation.class, ChargeStation.ID, ChargeStation.CODEC);
        CarriedComponent.register(ID, type);
        EnergyLookup.registerComponent(type);
        ItemLookup.registerComponent(type);
        FluidLookup.registerComponent(type);
        ChargeStationPage.register();
        Inspector.register(ChargeStations::inspect);
        SignalInputs.register(ID);
        SignalReadings.register(ID, (world, x, y, z, kind) -> {
            var station = at(world, x, y, z);
            if (station == null) {
                return null;
            }
            return switch (kind) {
                case ACTIVITY -> new SignalReadings.Reading(kind, station.working() ? 1 : 0, 1);
                case ITEMS -> SignalReadings.inventory(station.output());
                default -> null;
            };
        });
        EquipmentInteraction.setup(plugin);
        FieldTools.setup(plugin);
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new KeepEnergy<>(type, ID, ChargeStation::setEnergy) {});
        registry.registerSystem(new ScatterOnBreak<>(type, ChargeStation::contents, true) {});
        var stations = new BlockTracker(type) {};
        registry.registerSystem(stations);
        WorldTicks.register(world -> tick(world, stations.positions(world)));
    }

    @Nullable
    public static ChargeStation at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Nullable
    public static Ref<EntityStore> live(World world, PlayerRef player) {
        Ref<EntityStore> ref = player.getReference();
        var store = world.getEntityStore().getStore();
        return player.isValid() && ref != null && ref.isValid() && ref.getStore() == store
            && store.getComponent(ref, PlayerRef.getComponentType()) == player
            && store.getComponent(ref, Player.getComponentType()) != null
            && store.getComponent(ref, DeathComponent.getComponentType()) == null ? ref : null;
    }

    /** Feet must be on the pad top. At a seam only the pad under the player's center is eligible. */
    public static boolean onPad(double feetY, int blockY, boolean grounded, boolean flying) {
        return grounded && !flying && Math.abs(feetY - (blockY + .5)) < .05;
    }

    private static void tick(World world, long[] stations) {
        int period = Math.max(1, world.getTps() / 2);
        boolean pulse = world.getTick() % period == 0;
        if (stations.length == 0 && !pulse) {
            return;
        }
        Map<Long, List<PlayerRef>> occupants = new HashMap<>();
        var store = world.getEntityStore().getStore();
        for (var player : world.getPlayerRefs()) {
            var ref = live(world, player);
            if (ref == null) {
                continue;
            }
            if (pulse && (world.getTick() / period + player.getUuid().hashCode()) % 4 == 0) {
                Equipment.updateMeters(InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING));
            }
            if (stations.length > 0) {
                var body = store.getComponent(ref, TransformComponent.getComponentType());
                var movement = store.getComponent(ref, MovementStatesComponent.getComponentType());
                var state = movement == null ? null : movement.getMovementStates();
                if (body != null && state != null) {
                    var p = body.getPosition();
                    int y = (int) Math.floor(p.y);
                    if (onPad(p.y, y, state.onGround, state.flying)) {
                        int x = (int) Math.floor(p.x), z = (int) Math.floor(p.z);
                        var station = at(world, x, y, z);
                        if (station != null) {
                            occupants.computeIfAbsent(BlockPos.pack(x, y, z), key -> new ArrayList<>()).add(player);
                            if (!pulse || station.getAmount() > 0 && SignalInputs.level(world, x, y, z) == 0) {
                                continue;
                            }
                        }
                    }
                }
            }
            if (pulse) {
                var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
                var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
                var storage = store.getComponent(ref, InventoryComponent.Storage.getComponentType());
                if (armor != null && bar != null && storage != null) {
                    var backpack = store.getComponent(ref, InventoryComponent.Backpack.getComponentType());
                    var carried = backpack == null ? storage.getInventory()
                        : new CombinedItemContainer(storage.getInventory(), backpack.getInventory());
                    Equipment.supply(armor.getInventory(), bar.getInventory(), carried);
                }
            }
        }
        for (long pos : stations) {
            tick(world, pos, occupants.getOrDefault(pos, List.of()));
        }
    }

    private static boolean standing(Ref<EntityStore> actor, long pos) {
        var store = actor.getStore();
        var body = store.getComponent(actor, TransformComponent.getComponentType());
        var movement = store.getComponent(actor, MovementStatesComponent.getComponentType());
        var state = movement == null ? null : movement.getMovementStates();
        if (body == null || state == null) return false;
        var feet = body.getPosition();
        return Math.floor(feet.x) == BlockPos.x(pos) && Math.floor(feet.z) == BlockPos.z(pos)
            && onPad(feet.y, BlockPos.y(pos), state.onGround, state.flying);
    }

    /** Preserve the identity of every carried slot, even if a policy replaces an entire equipment section. */
    private static boolean allowed(World world, long pos, PlayerRef player, Ref<EntityStore> actor,
                                   CombinedItemContainer inventory) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.type(world, x, y, z);
        var host = Blocks.withoutState(type);
        if (host == null || !ID.equals(host.getId())) return false;
        var before = new ItemStack[inventory.getCapacity()];
        for (short i = 0; i < before.length; i++) before[i] = inventory.getItemStack(i);
        if (!StorageUse.permitted(world, player, x, y, z, type, ItemStack.EMPTY, "Pad")
                || !actor.equals(live(world, player)) || !standing(actor, pos)) return false;
        var now = InventoryComponent.getCombined(actor.getStore(), actor, InventoryComponent.EVERYTHING);
        if (now.getCapacity() != before.length || now.getContainersSize() != inventory.getContainersSize()) return false;
        for (int i = 0; i < now.getContainersSize(); i++) {
            if (now.getContainer(i) != inventory.getContainer(i)) return false;
        }
        for (short i = 0; i < before.length; i++) if (before[i] != now.getItemStack(i)) return false;
        return true;
    }

    private static void tick(World world, long pos, List<PlayerRef> people) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        ChargeStation station = at(world, x, y, z);
        if (station == null) {
            return;
        }
        boolean wasOccupied = station.occupied();
        boolean socket = station.service(SignalInputs.level(world, x, y, z) > 0, !people.isEmpty());
        if (wasOccupied != station.occupied()) {
            sound(world, "Transfer", x + .5, y + .5, z + .5, .3f, station.occupied() ? .8f : .7f);
        }
        var entities = world.getEntityStore().getStore();
        if (socket && station.working() && !world.getPlayerRefs().isEmpty()) {
            ParticleUtil.spawnParticleEffect("Circuitry_Charge_Fleck", new Vector3d(x + .6, y + .6, z + .5), entities);
        }
        if (people.size() > 1) {
            people.sort(Comparator.comparing(PlayerRef::getUuid));
        }
        boolean changed = socket;
        for (int i = 0; i < people.size() && station.remaining() > 0; i++) {
            // Rotate the first turn and divide the remaining budget, including the final few E.
            var player = people.get(Math.floorMod(world.getTick() + i, people.size()));
            var ref = live(world, player);
            if (ref == null || !standing(ref, pos)) {
                continue;
            }
            long quota = Math.ceilDiv(station.remaining(), people.size() - i);
            var inventory = InventoryComponent.getCombined(entities, ref, InventoryComponent.EVERYTHING);
            if (MachinePermissions.registered()) {
                long energy = station.getAmount(), budget = station.remaining();
                var type = Blocks.type(world, x, y, z);
                // The network reports settled levels. A control fitted during this callback may settle next tick.
                var neighbours = new BlockType[Direction.ALL.length];
                for (var side : Direction.ALL) {
                    neighbours[side.ordinal()] = Blocks.type(world, x + side.dx, y + side.dy, z + side.dz);
                }
                boolean granted = allowed(world, pos, player, ref, inventory);
                if (station != at(world, x, y, z) || type != Blocks.type(world, x, y, z)) return;
                boolean wiringChanged = false;
                for (var side : Direction.ALL) {
                    wiringChanged |= neighbours[side.ordinal()] != Blocks.type(world, x + side.dx, y + side.dy, z + side.dz);
                }
                if (wiringChanged || SignalInputs.level(world, x, y, z) > 0) station.settleSignal(world.getTps());
                if (energy != station.getAmount() || budget != station.remaining()) {
                    if (changed) BlockEntities.markChanged(world, x, y, z);
                    return;
                }
                if (!granted) continue;
            }
            if (station.chargeCarried(inventory, quota) > 0) {
                changed = true;
                var body = entities.getComponent(ref, TransformComponent.getComponentType());
                if (body != null && world.getTick() % 4 == 0) {
                    var at = body.getPosition();
                    ParticleUtil.spawnParticleEffect("Circuitry_Charge_Spark", new Vector3d(at.x, y + .8, at.z), entities);
                }
            }
        }
        // All sides start as inputs. Only a deliberate Export or Both can draw
        // the part of this tick's allowance left after the socket and pad.
        long offered = station.remaining();
        if (offered > 0) {
            long delivered = EnergyLookup.distribute(world, x, y, z, offered, station,
                () -> at(world, x, y, z) == station);
            if (at(world, x, y, z) != station) return;
            if (delivered > 0) {
                changed = true;
            }
        }
        if (changed) {
            BlockEntities.markChanged(world, x, y, z);
        }
        Blocks.setState(world, x, y, z, station.working() ? "Working" : Blocks.DEFAULT_STATE);
    }

    public static void sound(World world, String effect, double x, double y, double z, float volume, float pitch) {
        int index = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Circuitry_" + effect, -1);
        if (index >= 0) {
            SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, x, y, z, volume, pitch, world.getEntityStore().getStore());
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var station = at(world, x, y, z);
        if (station == null) {
            return;
        }
        lines.add(switch (station.status()) {
            case IDLE -> station.occupied() ? "Pad occupied · equipment ready" : "Stand on the pad or load the socket";
            case PAUSED -> "Paused by a signal";
            case NO_ENERGY -> "Connect power to charge equipment";
            case NEED_FLUID -> "Supply matching fluid for the container";
            case BLOCKED -> "Clear the output";
            case CHARGING -> "Charging" + (station.occupied() ? " · pad occupied" : " · socket");
            case FILLING -> "Filling a container";
        });
        if (station.passSingles()) lines.add("Pass singles · ordinary items leave the socket unchanged");
        if (station.itemCapacity() > 0) {
            lines.add("Equipment · " + Format.number(station.itemEnergy()) + " / " + Format.number(station.itemCapacity()) + " E");
        }
        var supply = station.inlet();
        if (supply.amount() > 0) {
            lines.add(FluidContainers.name(supply.fluid()) + " · " + Format.number(supply.amount()) + " / "
                + Format.number(supply.capacity()) + " mB");
        }
        lines.add("Socket, pad, then outputs · " + Format.number(station.transferLimit()) + " E/t shared");
    }
}
