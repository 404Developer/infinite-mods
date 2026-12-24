package com.hytaleinfinite.circuitry.forge;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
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
import com.hytaleinfinite.circuitry.ui.ForgePage;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Connections on any fitted part share one controller and one world-thread clock. */
public final class AtomicForges {
    public static final String ID = "Circuitry_Atomic_Forge";
    private static final KeyedCodec<Long> LASER = new KeyedCodec<>("CircuitryForgeLaserEnergy", Codec.LONG);
    private static ComponentType<ChunkStore, AtomicForge> type;

    private AtomicForges() {}

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(AtomicForge.class, AtomicForge.ID, AtomicForge.CODEC);
        CarriedComponent.register(ID, type);
        EnergyLookup.registerComponent(type);
        FluidLookup.registerComponent(type);
        ItemLookup.registerComponent(type);
        ForgePage.setup();
        Inspector.register(AtomicForges::inspect);
        SignalInputs.register(ID);
        SignalReadings.register(ID, (world, x, y, z, kind) -> {
            var forge = BlockEntities.get(type, world, x, y, z);
            if (forge == null) {
                return null;
            }
            return switch (kind) {
                case ACTIVITY -> new SignalReadings.Reading(kind, forge.working() ? 1 : 0, 1);
                case ITEMS -> new SignalReadings.Reading(kind, SignalReadings.filledSlots(forge.input(), 3)
                    + SignalReadings.filledSlots(forge.output(), 1), 4);
                default -> null;
            };
        });
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new KeepEnergy<>(type, ID, AtomicForge::setEnergy) {
            @Override
            protected long restoreCapacity(AtomicForge block, EnergyStorage storage) {
                return AtomicForge.MAX_STORED;
            }

            @Override
            protected UnaryOperator<ItemStack> captureEnergy(AtomicForge block, EnergyStorage storage) {
                long optical = block.laserEnergy();
                var charge = super.captureEnergy(block, storage);
                return optical == 0 ? charge : item -> charge.apply(item).withMetadata(LASER, optical);
            }

            @Override
            protected void restoreEnergy(AtomicForge block, ItemStack source, long total) {
                Long optical = source.getFromMetadataOrNull(LASER);
                long stored = ItemEnergy.get(source);
                long credit = optical != null && optical > 0 && optical <= stored && stored <= AtomicForge.MAX_STORED
                    ? optical : 0;
                block.restoreEnergy(total, credit);
            }
        });
        registry.registerSystem(new ScatterOnBreak<>(type, AtomicForge::contents, true) {});
        var tracker = new BlockTracker(type) {};
        registry.registerSystem(tracker);
        WorldTicks.register(world -> {
            for (long pos : tracker.positions(world)) {
                tick(world, pos);
            }
        });
    }

    @Nullable
    public static Vector3i controller(World world, int x, int y, int z) {
        long pos = Blocks.base(world, x, y, z);
        int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
        return type == null || BlockEntities.get(type, world, bx, by, bz) == null ? null : new Vector3i(bx, by, bz);
    }

    @Nullable
    public static AtomicForge at(World world, int x, int y, int z) {
        long pos = Blocks.base(world, x, y, z);
        return type == null ? null : BlockEntities.get(type, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private static void tick(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var forge = BlockEntities.get(type, world, x, y, z);
        var base = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (forge == null || base == null || !ID.equals(base.getId())) {
            return;
        }
        String idle = Assemblies.idleState(world, x, y, z);
        float quality = idle == null ? 0 : Assemblies.quality(world, pos);
        if (forge.tick(world.getTps(), quality, SignalInputs.level(world, x, y, z) > 0)) {
            BlockEntities.markChanged(world, x, y, z);
        }
        if (idle != null) {
            Blocks.setState(world, x, y, z, forge.status() == AtomicForge.Status.COOLING ? "Cooling"
                : forge.working() ? "Working" : idle);
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var forge = BlockEntities.get(type, world, x, y, z);
        if (forge == null || !Assemblies.isReady(world, x, y, z)) {
            return;
        }
        var r = forge.recipe();
        ItemStack stored = forge.output().getItemStack((short) 0);
        ItemStack shown = forge.status() == AtomicForge.Status.READY && !ItemStack.isEmpty(stored)
            ? stored : new ItemStack(r.product(), r.count());
        lines.add(Format.items(shown) + " · "
            + hint(forge.status().name().toLowerCase(Locale.ROOT))
            + (forge.busy() || forge.status() == AtomicForge.Status.FOCUSING
                ? " · " + Math.round(forge.progressShare() * 100) + "%" : ""));
        lines.add(ingredient(r, 0) + " + " + ingredient(r, 1) + " + " + ingredient(r, 2));
        lines.add(forge.inputMode().hint(3));
        lines.add(hint("cost").replace("{energy}", Format.number(r.energy())).replace("{beam}", Format.number(r.opticalCost()))
            .replace("{water}", Format.number(r.water())).replace("{speed}", Format.number(20 * forge.speedFactor())));
        lines.add(FluidContainers.name("Water") + " · " + Format.number(forge.water()) + " / "
            + Format.number(forge.waterCapacity()) + " mB · " + Format.number(forge.laserEnergy()) + " E optical");
        lines.add(hint("ports"));
    }

    private static String ingredient(ForgeRecipe recipe, int slot) {
        return Format.items(new ItemStack(recipe.ingredient(slot), recipe.quantity(slot)));
    }

    private static String hint(String key) {
        String text = I18nModule.get().getMessage(I18nModule.DEFAULT_LANGUAGE, "circuitry.forge.probe." + key);
        return Objects.requireNonNullElse(text, key);
    }
}
