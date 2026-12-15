package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;

/** A removable module attaches to one face of a finished machine, including its built parts. */
public final class MachineModule implements Component<ChunkStore> {
    public static final int LIMIT = 4;
    static final long EXTRA_CAPACITY = 2_000_000;
    static final long EXTRA_INPUT = 2_000;
    // Generator and chiller sockets take only the three standard fittings.
    sealed interface Upgrade permits Kind, Extra {}
    enum Kind implements Upgrade { SPEED, EFFICIENCY, CAPACITOR }
    enum Extra implements Upgrade { YIELD, PROCESSING, SPLICED, RANGE, INVENTORY }

    public static final BuilderCodec<MachineModule> CODEC = BuilderCodec.builder(MachineModule.class, MachineModule::new)
        .append(new KeyedCodec<>("Slot", Codec.INTEGER), (m, v) -> m.slot = Math.max(0, v), m -> m.slot)
        .documentation("Selected inventory port, numbered from the first input through the last output.").add()
        .build();

    private static ComponentType<ChunkStore, MachineModule> type;

    private Direction fitted;
    private boolean bank;
    int slot;

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(MachineModule.class, "CircuitryModule", CODEC);
        plugin.getEntityStoreRegistry().registerSystem(new ModulePlacement());
        InventoryModule.setup();
        Inspector.register(MachineModule::inspect);
    }

    public static BlockTracker track(JavaPlugin plugin) {
        BlockTracker tracker = new BlockTracker(type) {};
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        return tracker;
    }

    @Nullable
    static Upgrade kind(@Nullable String id) {
        return switch (id) {
            case "Circuitry_Speed_Module" -> Kind.SPEED;
            case "Circuitry_Efficiency_Module" -> Kind.EFFICIENCY;
            case Batteries.CAPACITOR -> Kind.CAPACITOR;
            case "Circuitry_Yield_Module" -> Extra.YIELD;
            case "Circuitry_Processing_Module" -> Extra.PROCESSING;
            case "Circuitry_Spliced_Module" -> Extra.SPLICED;
            case "Circuitry_Range_Module" -> Extra.RANGE;
            case "Circuitry_Inventory_Module" -> Extra.INVENTORY;
            case null, default -> null;
        };
    }

    /** Read the saved mounting direction before a tower burns, even on the first tick after loading. */
    @Nullable
    static Kind mounted(World world, int x, int y, int z, Direction face) {
        return attachment(world, x, y, z, face) instanceof Kind standard ? standard : null;
    }

    @Nullable
    static Upgrade attachment(World world, int x, int y, int z, Direction face) {
        int mx = x + face.dx, mz = z + face.dz;
        if (face.dy != 0 || BlockEntities.get(type, world, mx, y, mz) == null) {
            return null;
        }
        var block = Blocks.withoutState(Blocks.type(world, mx, y, mz));
        return block != null && outward(world, mx, y, mz) == face ? kind(block.getId()) : null;
    }

    @Nullable
    public static MachineModule at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Nullable
    Direction inventorySide(World world, int x, int y, int z) {
        var block = fitted == null ? null : Blocks.withoutState(Blocks.type(world, x, y, z));
        return block != null && kind(block.getId()) == Extra.INVENTORY && outward(world, x, y, z) == fitted.opposite()
            ? fitted : null;
    }

    private static Direction outward(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0));
    }

    /** Stable ordering for excess modules. Breaking a support releases only its own attachment. */
    static void assign(World world, long[] positions) {
        Arrays.sort(positions);
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            MachineModule module = BlockEntities.get(type, world, x, y, z);
            var block = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (module == null || block == null) {
                continue;
            }
            Upgrade kind = kind(block.getId());
            if (kind == null) {
                continue;
            }
            module.fitted = null;
            module.bank = false;
            Direction outward = outward(world, x, y, z);
            if (outward == Direction.UP) {
                // Legacy upright blocks were placed next to a machine without a stored mounting face.
                Direction side = ModulePlacement.support(world, x, y, z, block.getId(), null);
                if (side != null) {
                    Blocks.place(world, x, y, z, block.getId(), ModulePlacement.rotation(side));
                }
                continue;
            }
            Direction side = outward.opposite();
            var support = Blocks.type(world, x + side.dx, y + side.dy, z + side.dz);
            if (support == null) {
                continue; // The adjacent chunk has not loaded.
            }
            if (Blocks.isClear(support)) {
                if (Blocks.place(world, x, y, z, "air", Direction.UP)) {
                    DroppedItems.drop(world, x + .5, y + .5, z + .5, new ItemStack(block.getId(), 1));
                }
                continue;
            }
            module.bank = kind == Kind.CAPACITOR && Batteries.socket(world, x, y, z, side);
            if (module.bank) {
                continue;
            }
            PoweredMachine machine = kind == Extra.RANGE ? null : ModulePlacement.processor(world, x, y, z, side);
            boolean working = false;
            if (machine != null && machine.fit(kind)) {
                module.fitted = side;
                working = machine.status() == PoweredMachine.Status.WORKING;
            } else if (kind == Extra.RANGE) {
                FieldMachine field = ModulePlacement.field(world, x, y, z, side);
                if (field != null) {
                    module.fitted = side;
                    working = field.framed() && field.working();
                }
            } else if (machine == null && kind instanceof Kind) {
                FluidProcessor chiller = ModulePlacement.chiller(world, x, y, z, side);
                CompactGenerator tower = chiller == null ? ModulePlacement.generator(world, x, y, z, side) : null;
                if (chiller != null) {
                    module.fitted = side;
                    working = chiller.working();
                } else if (tower != null) {
                    module.fitted = side;
                    working = tower.generating();
                } else {
                    Generator large = ModulePlacement.largeGenerator(world, x, y, z, side);
                    if (large != null) {
                        module.fitted = side;
                        working = large.generatedLastTick();
                    }
                }
            }
            if (kind != Kind.CAPACITOR) {
                Blocks.setState(world, x, y, z, working ? "On" : Blocks.DEFAULT_STATE);
            }
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        MachineModule module = BlockEntities.get(type, world, x, y, z);
        if (module != null) {
            if (module.bank) {
                lines.add("Fitted to a Large Battery");
            } else if (module.fitted != null) {
                lines.add(module.fitted == Direction.UP ? "Fitted under the Powered Furnace"
                    : "Fitted to the machine to the " + module.fitted.name().toLowerCase(java.util.Locale.ROOT));
                var port = InventoryModule.find(world, x, y, z, null);
                if (port != null) {
                    lines.add(port.description() + " · use the Infinite Wrench to change slots");
                }
            } else {
                lines.add("Mount on a finished machine with a free slot");
            }
        }
    }

    @Override
    public MachineModule clone() {
        var copy = new MachineModule();
        copy.slot = slot;
        return copy;
    }
}
