package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachine.Kind;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** One set of server-side controls for the four machines that work directly ahead. */
public final class FieldPage extends GaugePage<FieldMachine> {
    public static final String BREAKER = FieldMachines.BREAKER;
    public static final String PLACER = FieldMachines.PLACER;
    public static final String CUTTER = FieldMachines.CUTTER;
    public static final String FERTILIZER = FieldMachines.FERTILIZER;
    private final Kind kind;

    /** Standalone devices open through their block entity, without an assembly controller. */
    @Nullable
    public static FieldPage placed(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return open(block, FieldMachines::at, (world, pos) -> {
            FieldMachine machine = FieldMachines.at(world, pos.x, pos.y, pos.z);
            return machine == null ? null : switch (machine.kind()) {
                case PLACER -> placer(player, world, pos);
                case CUTTER -> cutter(player, world, pos);
                case FERTILIZER -> fertilizer(player, world, pos);
                default -> null;
            };
        });
    }

    private FieldPage(PlayerRef player, World world, Vector3i base, String id, Kind kind) {
        super(player, world, base, id, connected(world, base, (w, x, y, z) -> {
            // Rebuilding a different machine in this spot invalidates the old layout and slots.
            FieldMachine machine = FieldMachines.at(w, x, y, z);
            return machine != null && machine.kind() == kind ? machine : null;
        }));
        this.kind = kind;
    }

    @Nullable
    public static FieldPage breaker(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        return openField(player, world, block, BREAKER, Kind.BREAKER);
    }

    @Nullable
    public static FieldPage placer(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        return openField(player, world, block, PLACER, Kind.PLACER);
    }

    @Nullable
    public static FieldPage cutter(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        return openField(player, world, block, CUTTER, Kind.CUTTER);
    }

    @Nullable
    public static FieldPage fertilizer(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        return openField(player, world, block, FERTILIZER, Kind.FERTILIZER);
    }

    @Nullable
    private static FieldPage openField(PlayerRef player, World world, Vector3i block, String id, Kind kind) {
        long pos = Blocks.base(world, block.x, block.y, block.z);
        Vector3i base = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        FieldPage page = new FieldPage(player, world, base, id, kind);
        return page.isThere() ? page : null;
    }

    @Override
    @Nonnull
    protected List<Slot> slots() {
        FieldMachine machine = block();
        if (machine.inputSlots() > 0) {
            return List.of(new Slot("Input", machine.input(), (short) 0, machine::takes));
        }
        List<Slot> slots = new ArrayList<>(machine.outputSlots());
        for (int i = 0; i < machine.outputSlots(); i++) {
            slots.add(Slot.output("Output" + (i + 1), machine.output(), i));
        }
        return slots;
    }

    @Override
    @Nonnull
    protected Collection<String> buttons() {
        var buttons = new ArrayList<>(super.buttons());
        buttons.add("Ports");
        if (kind != Kind.CUTTER) {
            buttons.add("Size");
        }
        if (kind == Kind.BREAKER) {
            buttons.add("Mode");
            buttons.add("Uproot");
            buttons.add("Liquids");
        } else if (kind == Kind.PLACER) {
            buttons.add("Bridge");
        } else if (kind == Kind.FERTILIZER) {
            buttons.add("CollectWater");
        }
        return buttons;
    }

    @Override
    protected void click(@Nonnull String button) {
        if ("Ports".equals(button)) {
            block().toggleFaces();
        } else if ("Size".equals(button) && kind != Kind.CUTTER) {
            block().cycleSize();
        } else if ("Mode".equals(button) && kind == Kind.BREAKER) {
            block().cycleMode();
        } else if ("Uproot".equals(button) && kind == Kind.BREAKER) {
            block().toggleUproot();
        } else if ("Liquids".equals(button) && kind == Kind.BREAKER) {
            block().toggleLiquids();
        } else if ("Bridge".equals(button) && kind == Kind.PLACER) {
            block().toggleBridge();
        } else if ("CollectWater".equals(button) && kind == Kind.FERTILIZER) {
            if (!exchangeGauge(button, block().feedReturn(), block()::inlet)) return;
        } else {
            super.click(button);
            return;
        }
        BlockEntities.markChanged(world, x, y, z);
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        FieldMachine machine = block();
        if (kind == Kind.FERTILIZER) showGauge();
        float progress = machine.progressShare();
        // Each placement carries exactly one tile. The three other mechanisms run continuously.
        int frame = kind == Kind.PLACER ? Math.max(1, (int) Math.ceil(progress * TOP_FRAMES)) : driveFrame();
        showTop(view, machine.working() ? frame : 0);
        showRate(view, "#In", machine.inPerTick());
        showRate(view, "#Used", machine.usedPerTick());
        showLit(view, "#Progress", STEPS, (int) Math.ceil(progress * STEPS));
        view.text("#Percent", (int) (100 * progress) + "%");
        view.text("#Status", words(status(machine)));
        view.text("#Ports #Caption", words(machine.allFaces() ? "field.allFaces"
            : machine.inputSlots() > 0 ? "field.input" : "field.output"));
        if (kind != Kind.CUTTER) {
            int size = machine.framed() ? 0 : machine.size();
            String dimensions = machine.plotWidth() > 0 ? "  " + machine.plotWidth() + " × " + machine.plotDepth() : "";
            view.text("#SizeText", words(machine.framed() ? "field.frame" : "field.area") + dimensions);
            view.visible("#Area1", size == 1);
            view.visible("#Area3", size == 3);
            view.visible("#Area5", size == 5 || machine.framed());
            if (kind == Kind.PLACER) {
                view.text("#Bridge #Caption", words(machine.bridge() ? "placer.bridge" : "placer.grounded"));
                view.text("#AreaLabel", words(machine.framed() ? "field.frame" : "field.area"));
                view.visible("#Plot1", size == 1);
                view.visible("#Plot3", size == 3);
                view.visible("#Plot5", size == 5 || machine.framed() && machine.plotWidth() > 0);
            }
        }
        if (kind == Kind.BREAKER) {
            view.text("#ModeText", machine.digDepth() > 0 ? words("field.dig") + " " + machine.digDepth()
                : words(machine.crops() ? "field.crops" : "field.terrain"));
            view.visible("#Uproot", machine.crops());
            view.text("#Uproot #Caption", words(machine.uproot() ? "breaker.uproot" : "breaker.pick"));
            view.visible("#Liquids", machine.digDepth() > 0);
            view.text("#Liquids #Caption", words(machine.clearLiquids() ? "breaker.clear" : "breaker.keep"));
            view.visible("#Crops", machine.crops());
            view.visible("#Terrain", !machine.crops());
        } else if (kind == Kind.FERTILIZER) {
            showTank(view, "#Water", machine.inlet());
            view.text("#Dose", words("fertilizer.dose").replace("{amount}", Format.number(FieldMachine.DOSE)));
            view.text("#Boost", words(machine.strength() == 4 ? "fertilizer.doubleBoost"
                : machine.strength() > 1 ? "fertilizer.active" : "fertilizer.boost"));
        } else if (kind == Kind.CUTTER) {
            long count = 0;
            for (short i = 0; i < machine.outputSlots(); i++) {
                ItemStack stack = machine.output().getItemStack(i);
                if (!ItemStack.isEmpty(stack)) {
                    count += stack.getQuantity();
                }
            }
            view.text("#Items", Format.number(count));
        }
    }

    private String status(FieldMachine machine) {
        return switch (machine.status()) {
            case PAUSED -> "machine.paused";
            case FRAME -> !machine.framed() ? "field.chooseFrame" : switch (machine.frameState()) {
                case UNLOADED -> "field.unloaded";
                case TOO_LARGE -> machine.extended() ? "field.limit" : "field.extend";
                default -> "field.incomplete";
            };
            case FULL -> "machine.full";
            case NO_ENERGY -> "machine.noEnergy";
            case NEED_ITEM -> "placer.needItem";
            case NEED_WATER -> "fertilizer.needWater";
            case IDLE -> switch (kind) {
                case BREAKER -> machine.crops() ? "breaker.crops" : machine.digDepth() > 0 ? "breaker.dig" : "breaker.terrain";
                case CUTTER -> "cutter.idle";
                case PLACER -> machine.bridge() ? "placer.spanning" : "placer.idle";
                case FERTILIZER -> "fertilizer.idle";
            };
            case WORKING -> switch (kind) {
                case BREAKER -> machine.crops() ? "breaker.harvest" : "breaker.break";
                case CUTTER -> "cutter.working";
                case PLACER -> "placer.working";
                case FERTILIZER -> "fertilizer.working";
            };
        };
    }
}
