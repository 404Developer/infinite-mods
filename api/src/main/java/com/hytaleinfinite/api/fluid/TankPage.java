package com.hytaleinfinite.api.fluid;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.fluid.TankExchange.DRAIN;
import static com.hytaleinfinite.api.fluid.TankExchange.FILL;

/** One exchange per block. The shared liquid port can change when adjacent tank sections join. */
public final class TankPage<T extends TankExchange.Host> extends BlockScreen {
    private final ComponentType<ChunkStore, T> type;
    private final T host;
    private final TankExchange trays;
    private final boolean creative;
    private boolean topUp;
    private final String id;
    private long seen = -1;
    private FluidPort volume;

    public static <T extends TankExchange.Host> void register(
            String id, ComponentType<ChunkStore, T> type, boolean creative) {
        ItemLookup.registerComponent(type);
        BlockScreen.register(id, (player, world, pos) -> {
            var tank = BlockEntities.get(type, world, pos.x, pos.y, pos.z);
            if (tank == null || tank.exchange() == null || tank.fluidPort(null) == null) return null;
            return new TankPage<>(player, world, pos, type, tank, creative, id);
        });
    }

    private TankPage(PlayerRef viewer, World world, Vector3i pos, ComponentType<ChunkStore, T> type, T host,
                     boolean creative, String id) {
        super(viewer, world, pos, "Pages/Infinite/Infinite_Tank.ui");
        this.type = type;
        this.host = host;
        this.trays = host.exchange();
        this.creative = creative;
        this.id = id;
    }

    @Override protected boolean isThere() {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world) return false;
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 144
            && BlockEntities.get(type, world, x, y, z) == host && host.exchange() == trays && host.fluidPort(null) != null;
    }

    @Nonnull @Override protected List<String> buttons() { return List.of("Partial", "Pipes"); }
    @Override protected boolean requiresCurrentView(@Nonnull String button) { return "Pipes".equals(button); }

    @Override protected void click(@Nonnull String button) {
        if ("Partial".equals(button)) topUp = !topUp;
        if (!"Pipes".equals(button) || !TankExchange.hasReservoirs() || !current()) return;
        var target = Blocks.type(world, x, y, z);
        if (target == null || MachinePermissions.check(new MachinePermissions.Contact(world, playerRef.getUuid(),
                x, y, z, Direction.DOWN, MachinePermissions.Kind.USE, id, target, ItemStack.EMPTY, "Pipes"))
                == MachinePermissions.Decision.DENY || !current()) return;
        trays.advance();
        BlockEntities.markChanged(world, x, y, z);
    }

    private boolean current() {
        if (!isThere() || trays.revision() != seen || volume == null || host.fluidPort(null) != volume) return false;
        var base = Blocks.withoutState(Blocks.type(world, x, y, z));
        return base != null && id.equals(base.getId());
    }

    /** The choice applies only to this viewer's next deposits of partly filled, two-way reservoirs. */
    private boolean takes(ItemStack item, short slot) {
        if (!TankExchange.accepts(item, slot)) return false;
        short preferred = topUp ? FILL : DRAIN;
        return preferred == slot || !TankExchange.accepts(item, preferred);
    }

    @Nonnull @Override protected List<Slot> slots() {
        return List.of(new Slot("Fill", trays.input, FILL, item -> takes(item, FILL)),
            new Slot("Drain", trays.input, DRAIN, item -> takes(item, DRAIN)),
            Slot.output("Return", trays.output, 0));
    }

    private String words(String key) {
        return Objects.requireNonNullElse(I18nModule.get().getMessage(playerRef.getLanguage(), "infinite.tank." + key), key);
    }

    @Override protected void show(@Nonnull View view) {
        view.text("#Title", words(creative ? "creative" : "title"));
        view.visible("#Partial", TankExchange.hasReservoirs());
        view.visible("#Pipes", TankExchange.hasReservoirs());
        view.text("#Mode", words(topUp ? "partialFill" : "partialDrain"));
    }

    @Override protected void showLive(@Nonnull View view) {
        var tank = host.fluidPort(null);
        volume = tank;
        seen = trays.revision();
        view.text("#PipeMode", words(switch (trays.routing()) {
            case 1 -> "pipesFill";
            case 2 -> "pipesSplit";
            default -> "pipesEmpty";
        }));
        String liquid = tank.amount() > 0 ? FluidContainers.name(tank.fluid()) : words("empty");
        boolean learn = creative && host.awaitingSample();
        view.text("#Liquid", learn ? words("learn") : creative && !tank.canExtract() ? words("drain") : liquid);
        view.text("#Volume", learn ? words("learning")
            : creative ? words(!tank.canExtract() ? "sink" : tank.canInsert() ? "sample" : "source")
            : Format.number(tank.amount()) + " / " + Format.number(tank.capacity()) + " mB");
        int marks = tank.capacity() <= 0 ? 0 : (int) Math.ceilDiv(8L * tank.amount(), tank.capacity());
        for (int i = 1; i <= 8; i++) view.visible("#Level" + i, i <= marks);
        boolean waiting = !ItemStack.isEmpty(trays.input.getItemStack(FILL)) || !ItemStack.isEmpty(trays.input.getItemStack(DRAIN));
        boolean ready = !ItemStack.isEmpty(trays.output.getItemStack((short) 0));
        view.text("#Hint", words(ready ? "collect" : waiting ? "waiting" : "hint"));
    }
}
