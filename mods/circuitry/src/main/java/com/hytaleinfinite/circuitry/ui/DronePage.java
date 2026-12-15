package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The pad's two trays remain separate from the manifest owned by the flight. */
public final class DronePage extends ServicePage<DroneStation> {
    public static final String ID = Transmission.STATION;
    private static final int CHANNELS = 16;
    private long promptUntil;

    private DronePage(PlayerRef player, World world, Vector3i base) {
        super(player, world, base, ID, Transmission::at);
    }

    @Nullable
    public static DronePage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        long origin = Blocks.base(world, pos.x, pos.y, pos.z);
        Vector3i base = new Vector3i(BlockPos.x(origin), BlockPos.y(origin), BlockPos.z(origin));
        DronePage page = new DronePage(player, world, base);
        return page.isThere() ? page : null;
    }

    @Nonnull
    @Override
    protected List<Slot> slots() {
        DroneStation station = block();
        List<Slot> trays = new ArrayList<>(2 * DroneStation.SLOTS);
        for (short i = 0; i < DroneStation.SLOTS; i++) {
            trays.add(new Slot("Input" + (i + 1), station.input(), i, station::takes));
            trays.add(Slot.output("Output" + (i + 1), station.output(), i));
        }
        return trays;
    }

    @Nonnull
    @Override
    protected Collection<String> buttons() {
        List<String> result = new ArrayList<>(super.buttons());
        result.addAll(List.of("Previous", "Next", "CopyFilter", "ClearFilter"));
        return result;
    }

    @Override
    protected void click(@Nonnull String button) {
        DroneStation station = block();
        promptUntil = 0;
        switch (button) {
            case "Next" -> station.address(station.address() % CHANNELS + 1);
            case "Previous" -> station.address(station.address() == 1 ? CHANNELS : station.address() - 1);
            case "ClearFilter" -> station.filter("");
            case "CopyFilter" -> {
                // Resolve the current stack on the world thread. A click carries no item ID.
                String sample = station.sampleType();
                if (sample.isEmpty()) {
                    promptUntil = world.getTick() + 2L * world.getTps();
                    return;
                }
                station.filter(sample);
            }
            default -> {
                super.click(button);
                return;
            }
        }
        BlockEntities.markChanged(world, x, y, z);
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        DroneStation station = block();
        boolean flight = station.status() == DroneStation.Status.FLYING || station.status() == DroneStation.Status.RECEIVING;
        progress(view, flight, station.progress(), station.inputRate());
        view.text("#Used", station.linked() ? Format.number(station.cost()) + " E" : "—");
        view.text("#Route", !station.linked() ? words("drone.free")
            : words("drone.trip").replace("{distance}", Format.number(station.distance()))
                .replace("{seconds}", Format.number(station.duration())));
        view.text("#Address", words("drone.address").replace("{n}", Integer.toString(station.address())));
        String filter = station.filter();
        Item item = filter.isEmpty() ? null : Item.getAssetMap().getAsset(filter);
        view.text("#Filter", filter.isEmpty() ? words("drone.any") : item == null ? filter
            : Format.name(item, playerRef.getLanguage()));
        view.text("#Cargo", cargo(station));
        view.text("#Status", Objects.requireNonNullElse(
            I18nModule.get().getMessage(playerRef.getLanguage(), station.statusKey()), station.statusKey()));
    }

    private String cargo(DroneStation station) {
        if (world.getTick() < promptUntil) {
            return words("drone.empty");
        }
        int count = station.cargoCount();
        if (count == 0) {
            return words("drone.hint");
        }
        ItemStack sample = station.cargo();
        if (!ItemStack.isEmpty(sample) && count == sample.getQuantity() && sample.getItem() != null) {
            return Format.number(count) + " × " + Format.name(sample.getItem(), playerRef.getLanguage());
        }
        return words("drone.cargo").replace("{count}", Format.number(count));
    }
}
