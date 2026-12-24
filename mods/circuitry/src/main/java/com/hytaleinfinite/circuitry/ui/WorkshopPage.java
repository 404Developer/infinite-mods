package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.fluid.FluidAttachments;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.SplicerRack;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.ArrayList;
import java.util.Collection;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Each display shows a complete machine cycle over the course of the current recipe. */
public final class WorkshopPage extends MachinePage {
    public static final String GRINDER = "Circuitry_Grinder";
    public static final String ASSEMBLER = PoweredMachine.ASSEMBLER;
    public static final String FOUNDRY = PoweredMachine.FOUNDRY;
    public static final String CENTRIFUGE = PoweredMachine.CENTRIFUGE;
    private static final int FRAMES = 16;
    private final boolean centrifuge;
    private final boolean routesInputs;
    private final boolean hasProgram;
    private final boolean splicer;
    private SplicerRack.Preview preview;
    private boolean blocked;

    private WorkshopPage(PlayerRef player, World world, Vector3i pos, String layout, String texts) {
        super(player, world, pos, layout, texts, PoweredMachine.SPLICER.equals(layout) || ASSEMBLER.equals(layout) || FOUNDRY.equals(layout));
        splicer = PoweredMachine.SPLICER.equals(layout);
        centrifuge = CENTRIFUGE.equals(layout);
        routesInputs = ASSEMBLER.equals(layout) || FOUNDRY.equals(layout);
        hasProgram = centrifuge || GRINDER.equals(layout) || ASSEMBLER.equals(layout);
    }

    @Nullable
    public static WorkshopPage grinder(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, GRINDER, "grinder");
    }

    @Nullable
    public static WorkshopPage splicer(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null
            : new WorkshopPage(player, world, pos, PoweredMachine.SPLICER, "splicer");
    }

    @Nullable
    public static WorkshopPage assembler(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, ASSEMBLER, "assembler");
    }

    @Nullable
    public static WorkshopPage foundry(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, FOUNDRY, "foundry");
    }

    @Nullable
    public static WorkshopPage centrifuge(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, CENTRIFUGE, "centrifuge");
    }

    @Override
    @Nonnull
    protected Collection<String> buttons() {
        if (!splicer && !hasProgram && !routesInputs) {
            return super.buttons();
        }
        var buttons = new ArrayList<>(super.buttons());
        if (centrifuge) buttons.addAll(java.util.List.of("WashMode", "CollectFeed", "CollectProduct"));
        if (splicer) buttons.addAll(java.util.List.of("Press", "Signal"));
        if (routesInputs) buttons.add("InputMode");
        if (hasProgram) buttons.add("Program");
        return buttons;
    }

    @Override
    protected boolean requiresCurrentView(@Nonnull String button) {
        return splicer && ("Press".equals(button) || "Signal".equals(button)) || super.requiresCurrentView(button);
    }

    private FluidAttachments.Feed displayedFeed;

    @Override
    protected void click(@Nonnull String button) {
        if (splicer && "Press".equals(button)) {
            blocked = !SplicerRack.press(world, BlockPos.pack(x, y, z), block(), preview, playerRef);
        } else if (splicer && "Signal".equals(button)) {
            blocked = !SplicerRack.toggle(world, BlockPos.pack(x, y, z), block(), playerRef);
        } else if (hasProgram && "Program".equals(button)) {
            if (block().cycleProgram()) BlockEntities.markChanged(world, x, y, z);
        } else if (centrifuge && "WashMode".equals(button)) {
            block().toggleWashOnly();
            BlockEntities.markChanged(world, x, y, z);
        } else if (centrifuge && "CollectFeed".equals(button)) {
            var feed = displayedFeed;
            if (feed == null || !feed.equals(block().handFeed(world, x, y, z))) return;
            if (exchangeGauge(button, block().feedReturn(feed.inlet()), () ->
                    (feed.x() == x && feed.z() == z || permitted(playerRef, world, feed.x(), feed.y(), feed.z()))
                        && feed.equals(block().handFeed(world, x, y, z)) ? feed.inlet() : null)) {
                BlockEntities.markChanged(world, feed.x(), feed.y(), feed.z());
            }
        } else if (centrifuge && "CollectProduct".equals(button)) {
            if (exchangeGauge(button, block().fluidPort(null), block()::handProduct)) BlockEntities.markChanged(world, x, y, z);
        } else if (routesInputs && "InputMode".equals(button)) {
            block().cycleInputMode();
            BlockEntities.markChanged(world, x, y, z);
        } else {
            super.click(button);
        }
    }

    @Override
    protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        if (!centrifuge || slot != null || ItemStack.isEmpty(carried)) return false;
        boolean collect = LiquidMeasure.empty(carried);
        // Dedicated item inputs retain priority where a filled canister is itself an ingredient.
        var measure = collect ? null : LiquidMeasure.drain(carried);
        if (!collect && (measure == null || !com.hytaleinfinite.circuitry.fluid.FluidAttachment.accepts(measure.liquid())
                || block().takes(carried))) return false;
        var player = playerRef.getReference();
        if (player == null || !player.isValid() || !Assemblies.isReady(world, x, y, z)) return true;
        var items = InventoryComponent.getCombined(player.getStore(), player, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        for (short i = 0; i < items.getCapacity(); i++) {
            if (items.getItemStack(i) == carried) {
                if (block().exchange(items, i, carried, collect)) BlockEntities.markChanged(world, x, y, z);
                break;
            }
        }
        return true;
    }

    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        if (splicer) {
            preview = SplicerRack.inspect(world, BlockPos.pack(x, y, z), block());
            view.slots("#RackPreview", java.util.List.of(preview == null ? ItemStack.EMPTY : preview.stack()));
            view.text("#InputModeText", preview == null ? words("splicer.noRack")
                : words("splicer.press").replace("{count}", Integer.toString(preview.count())));
            view.text("#ProgramText", words(SplicerRack.enabled(block()) ? "splicer.armed" : "splicer.safe"));
        }
    }

    @Override
    protected String statusText(PoweredMachine machine) {
        if (machine.refitBlocked()) return words("assembler.refitBlocked");
        if (splicer && machine.input().isEmpty() && machine.output().isEmpty()) {
            if (preview != null && machine.getAmount() < SplicerRack.COST) return words("splicer.charge");
            if (blocked) return words("splicer.blocked");
            if (preview != null) return words("splicer.ready");
        }
        return super.statusText(machine);
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        showOne(view, "#Pass", FRAMES, (int) Math.ceil(block().progressShare() * FRAMES));
        if (routesInputs) view.text("#InputModeText", words(block().inputMode().text));
        if (hasProgram) {
            String label = routesInputs ? switch (block().minimumParts()) {
                case 3 -> "assembler.three";
                case 4 -> "assembler.four";
                default -> "assembler.all";
            } : block().selective() ? "machine.selective" : "machine.standard";
            view.text("#ProgramText", words(label));
        }
        if (centrifuge) {
            var feed = block().feed(world, x, y, z);
            boolean pour = showGauge();
            displayedFeed = feed == null && pour ? block().handFeed(world, x, y, z) : feed;
            view.visible("#CollectFeed", pour || feed != null && feed.inlet().amount() > 0);
            view.visible("#CollectProduct", pour || !block().outlet().isEmpty());
            view.text("#WashModeText", words(block().washOnly() ? "centrifuge.washOnly" : "centrifuge.auto"));
            view.text("#Water", feed == null ? words("centrifuge.noInlet")
                : feed.inlet().amount() > 0 && !feed.inlet().fluid().equals("Water")
                    ? com.hytaleinfinite.api.fluid.FluidContainers.name(feed.inlet().fluid()) + " " + Format.number(feed.inlet().amount()) + " mB"
                    : words("centrifuge.water").replace("{amount}", Format.number(feed.inlet().amount())));
        }
    }
}
