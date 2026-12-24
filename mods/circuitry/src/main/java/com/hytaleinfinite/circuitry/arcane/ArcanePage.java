package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.circuitry.ui.PhysicalPage;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachine.Kind;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.ui.HistoryPage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A page keeps the identity of the controller. Breaking it or revoking guest access closes existing sessions. */
public abstract class ArcanePage extends PhysicalPage {
    private final ArcaneMachine station;
    private final List<Slot> trays;
    private final List<String> buttons;
    private String feedback = "";
    private long until;
    private ItemStack shownGear;
    private Runes.Action shownAction;
    private boolean shownResult;

    private ArcanePage(PlayerRef player, World world, Vector3i pos, ArcaneMachine machine, String id) {
        super(player, world, pos, "Pages/Infinite/" + id + ".ui");
        station = machine;
        buttons = switch (machine.kind()) {
            case RUNE -> List.of("Choice0", "Choice1", "Choice2", "Choice3", "ItemFaces", "Pipes", "Repeat", "Stop", "Start");
            case HATCH -> List.of("Choice0", "Choice1", "Choice2", "Pipes", "Three", "Stop", "Start");
            case VAULT -> List.of("Pipes", "Share", "Filter", "Capture", "Return", "OpenHistory");
        };
        var slots = new ArrayList<Slot>();
        for (short i = 0; i < machine.input().getCapacity(); i++) {
            int slot = i;
            slots.add(new Slot("Input" + i, machine.input(), i, stack -> machine.accepts(slot, stack)));
        }
        if (machine.kind() != Kind.HATCH) slots.add(Slot.output("Output0", machine.output(), 0));
        if (machine.kind() == Kind.RUNE) slots.add(Slot.output("Output1", machine.output(), 1));
        trays = List.copyOf(slots);
    }

    public static final class Loom extends ArcanePage {
        private Loom(PlayerRef p, World w, Vector3i at, ArcaneMachine m) { super(p, w, at, m, ArcaneMachines.LOOM); }
    }

    public static final class Projector extends ArcanePage {
        private Projector(PlayerRef p, World w, Vector3i at, ArcaneMachine m) { super(p, w, at, m, ArcaneMachines.HATCHERY); }
    }

    private static final class Archive extends ArcanePage {
        Archive(PlayerRef p, World w, Vector3i at, ArcaneMachine m) { super(p, w, at, m, ArcaneMachines.ARCHIVE); }
    }

    static void setup(JavaPlugin plugin) {
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, Loom.class, ArcaneMachines.LOOM,
            (p, b) -> (Loom) placed(p, b, Kind.RUNE));
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, Projector.class, ArcaneMachines.HATCHERY,
            (p, b) -> (Projector) placed(p, b, Kind.HATCH));
        BlockScreen.register(ArcaneMachines.ARCHIVE, (p, w, pos) -> open(p, w, pos, Kind.VAULT));
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, Archive.class, ArcaneMachines.GRAND,
            (p, b) -> (Archive) placed(p, b, Kind.VAULT));
    }

    @Nullable
    public static ArcanePage placed(PlayerRef player, @Nullable Ref<ChunkStore> block, Kind expected) {
        if (block == null || !block.isValid()) return null;
        var store = block.getStore();
        var pos = BlockEntities.position(block, store);
        return pos == null ? null : open(player, store.getExternalData().getWorld(), pos, expected);
    }

    @Nullable
    public static ArcanePage open(PlayerRef player, World world, Vector3i target, Kind expected) {
        if (!world.isInThread()) return null;
        long pos = Blocks.base(world, target.x, target.y, target.z);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        // Opening an unowned table writes its keeper before the page is built.
        if (!permitted(player, world, x, y, z)) return null;
        var machine = ArcaneMachines.at(world, x, y, z);
        if (machine == null || machine.kind() != expected || !Assemblies.isReady(world, x, y, z)
                || !near(player, world, x, y, z)) return null;
        if (!machine.owned() && machine.claim(player.getUuid())) BlockEntities.markChanged(world, x, y, z);
        if (!machine.accessible(player.getUuid())) {
            player.sendMessage(Message.translation("circuitry.arcane.private"));
            return null;
        }
        var at = new Vector3i(x, y, z);
        return switch (expected) {
            case RUNE -> new Loom(player, world, at, machine);
            case HATCH -> new Projector(player, world, at, machine);
            case VAULT -> new Archive(player, world, at, machine);
        };
    }

    private static boolean near(PlayerRef player, World world, int x, int y, int z) {
        var ref = world.isInThread() ? ChargeStations.live(world, player) : null;
        var body = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64;
    }

    @Override
    protected boolean isThere() {
        return near(playerRef, world, x, y, z) && station.accessible(playerRef.getUuid())
            && ArcaneMachines.at(world, x, y, z) == station && Assemblies.isReady(world, x, y, z);
    }

    @Override @Nonnull protected List<Slot> slots() { return trays; }
    @Override @Nonnull protected List<String> buttons() { return buttons; }

    @Override
    protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        if (station.kind() == Kind.VAULT) {
            return slot != null && slot.items() == station.output() && !station.owner(playerRef.getUuid());
        }
        if (station.kind() == Kind.RUNE && station.progress() > 0 && (slot == null || slot.items() == station.input())) {
            report("stopFirst");
            return true;
        }
        return false;
    }

    @Override
    protected void click(@Nonnull String button) {
        if (!buttons.contains(button)) return;
        if ("OpenHistory".equals(button)) {
            var at = new Vector3i(x, y, z);
            HistoryPage.open(playerRef, world, at, "archive", station::history, this::isThere,
                () -> open(playerRef, world, at, Kind.VAULT));
            return;
        }
        var user = playerRef.getUuid();
        if (!station.owner(user)) {
            report("guest");
            return;
        }
        if ("ItemFaces".equals(button)) {
            changeItemFaces(station);
            return;
        }
        until = 0;
        boolean changed = switch (button) {
            case "Pipes" -> station.togglePipes(user);
            case "Share" -> station.toggleShare(user);
            case "Filter" -> station.filter(user);
            case "Start" -> station.start(user, 1);
            case "Three" -> station.start(user, 3);
            case "Repeat" -> station.startLoop(user);
            case "Stop" -> station.stop(user);
            case "Capture" -> ArcaneMachines.capture(world, x, y, z, user);
            case "Return" -> station.release(user);
            default -> station.select(user, button.charAt(6) - '0');
        };
        if (changed) {
            BlockEntities.markChanged(world, x, y, z);
        } else {
            report(switch (button) {
                case "Filter" -> "needSample";
                case "Capture" -> "needStone";
                case "Return" -> "noReturn";
                case "Stop" -> "idle";
                default -> "stopFirst";
            });
        }
    }

    private void report(String key) {
        feedback = words(key);
        until = world.getTick() + 3L * world.getTps();
    }

    private String words(String key) {
        return Objects.requireNonNullElse(I18nModule.get().getMessage(playerRef.getLanguage(),
            "circuitry.customUI.arcane." + key), key);
    }

    private String name(String id) {
        var item = Item.getAssetMap().getAsset(id);
        if (item == null) return id;
        String text = Format.name(item, playerRef.getLanguage());
        return text.length() > 24 ? text.substring(0, 23) + "…" : text;
    }

    @Override
    protected void show(@Nonnull View view) {
        view.text("#PipesText", words(station.pipes() ? "open" : "closed"));
        switch (station.kind()) {
            case RUNE -> {
                shownAction = null;
                view.text("#RepeatText", words(station.repeat() ? "looping" : "repeat"));
                choices(view, station.action().ordinal(), 4);
            }
            case HATCH -> {
                String animal = words(station.species().toLowerCase(Locale.ROOT));
                view.text("#Selection", animal + "  ·  " + words("queued") + " " + station.remaining());
                view.text("#Detail", words("habitatInfo"));
                choices(view, Habitat.SPECIES.indexOf(station.species()), 3);
            }
            case VAULT -> {
                view.text("#Selection", words("pattern") + " " + (station.pattern().isEmpty() ? words("any") : name(station.pattern())));
                view.text("#Detail", station.captured().isEmpty() ? words("offer")
                    : words("stored") + " " + name(station.captured()) + "  ·  " + words("grade")
                        + " " + String.format(Locale.ROOT, "%.2f", station.quality()));
                view.text("#ShareText", words(station.shared() ? "shared" : "private"));
                view.text("#FilterText", words(station.pattern().isEmpty() ? "filter" : "clear"));
            }
        }
    }

    private static void choices(View view, int selected, int n) {
        for (int i = 0; i < n; i++) view.visible("#Chosen" + i, selected == i);
    }

    private static String durability(ItemStack item) {
        return Format.number((float) item.getDurability()) + " / " + Format.number((float) item.getMaxDurability());
    }

    /** A finished tool takes precedence over the next queued input. A leftover crystal is never a tool. */
    private void showRune(View view) {
        var output = station.output().getItemStack((short) 0);
        boolean finished = !ItemStack.isEmpty(output);
        var gear = finished ? output : station.input().getItemStack((short) 0);
        var action = station.action();
        if (gear == shownGear && action == shownAction && finished == shownResult) return;
        shownGear = gear;
        shownAction = action;
        shownResult = finished;
        String key = action.name().toLowerCase(Locale.ROOT);
        if (ItemStack.isEmpty(gear)) {
            view.text("#Selection", words(key) + "  ·  " + words("gear"));
            view.text("#Detail", words(key + "Info"));
            return;
        }
        var mark = Runes.mark(gear);
        String rune = mark == null ? words("blank")
            : words(mark.action().name().toLowerCase(Locale.ROOT)) + " " + "I".repeat(mark.rank());
        view.text("#Selection", words(finished ? "result" : "item") + "  ·  " + name(gear.getItemId()) + "  ·  " + rune);
        String detail = words("durability") + " " + durability(gear);
        var recipe = finished ? null : station.recipe();
        if (recipe != null && (gear.getMaxDurability() != recipe.item().getMaxDurability()
                || gear.getDurability() != recipe.item().getDurability())) {
            detail += " → " + durability(recipe.item());
        }
        if (gear.getDurability() < gear.getMaxDurability() && (finished || action == Runes.Action.TEMPER)) {
            detail += "  ·  " + words("worn");
        } else if (!finished && (recipe == null || action != Runes.Action.TEMPER)) {
            detail += "  ·  " + words(key + "Info");
        }
        view.text("#Detail", detail);
    }

    @Override
    protected void showLive(@Nonnull View view) {
        if (station.kind() == Kind.RUNE) showItemFaces(view, station);
        if (station.kind() == Kind.RUNE) showRune(view);
        int frame = station.working() ? (int) (world.getTick() / 2 % 16) + 1 : 0;
        view.visible("#TopIdle", frame == 0);
        for (int i = 1; i <= 16; i++) view.visible("#Top" + i, frame == i);
        view.text("#Capacity", Format.number(station.getAmount()) + " / " + Format.number(station.fittedCapacity()) + " E");
        view.text("#In", "+" + Format.number(station.inPerTick()) + " E/t");
        view.text("#Used", "−" + Format.number(station.outPerTick()) + " E/t");
        float share = station.kind() == Kind.VAULT ? (float) station.getAmount() / station.getCapacity() : station.progress();
        for (int i = 1; i <= 12; i++) view.visible("#Progress" + i, i <= Math.ceil(share * 12));
        view.text("#Percent", Math.round(share * 100) + "%");
        long cost = station.cost();
        String label = cost == 0 ? words("add") : Format.number(cost) + " E";
        if (station.kind() == Kind.VAULT) label = words("transfer");
        else if (station.kind() == Kind.RUNE && !station.output().isEmpty()) label = words("done");
        else if (station.kind() == Kind.HATCH || cost > 0 && station.action() != Runes.Action.RECOVER) label += " · " + words("price");
        view.text("#Cost", label);
        String message = words(station.state().name().toLowerCase(Locale.ROOT));
        if (station.kind() == Kind.HATCH && station.state() == ArcaneMachine.State.IDLE) {
            message = words("one") + "  /  " + words("three") + "  ·  " + words("habitatInfo");
        }
        if (station.kind() == Kind.VAULT && station.state() != ArcaneMachine.State.PAUSED) {
            message = words(!station.owner(playerRef.getUuid()) ? "guest"
                : station.captured().isEmpty() ? "captureInfo" : "safeInfo");
        }
        view.text("#Status", until > world.getTick() ? feedback : message);
    }
}
