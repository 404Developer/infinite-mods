package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.circuitry.ui.PhysicalPage;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.arcane.SoulMachine.Kind;
import static com.hytaleinfinite.circuitry.arcane.SoulMachine.Mode;
import static com.hytaleinfinite.circuitry.arcane.SoulMachine.Ranks;

public final class SoulPage extends PhysicalPage {
    private final SoulMachine station;
    private final List<Slot> trays;
    private final List<String> buttons;

    private SoulPage(PlayerRef player, World world, Vector3i pos, SoulMachine machine) {
        super(player, world, pos, "Pages/Infinite/Circuitry_Soul_Work.ui");
        station = machine;
        var controls = new ArrayList<>(List.of("ItemFaces", "Pipes", "Repeat", "Stop", "Start"));
        if (machine.kind() != Kind.BEACON) controls.addAll(List.of("Choice0", "Choice1"));
        controls.addAll(List.of("Choice2", "Choice3"));
        buttons = List.copyOf(controls);
        var slots = new ArrayList<Slot>();
        slots.add(new Slot("Input0", machine.input(), (short) 0, stack -> machine.accepts(0, stack)));
        if (machine.kind() != Kind.INFUSER) slots.add(new Slot("Input1", machine.input(), (short) 1, stack -> machine.accepts(1, stack)));
        if (machine.kind() != Kind.BEACON) slots.add(Slot.output("Output0", machine.output(), 0));
        trays = List.copyOf(slots);
    }

    static void setup(JavaPlugin plugin) {
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, SoulPage.class, "CircuitrySouls", SoulPage::placed);
    }

    @Nullable public static SoulPage placed(PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) return null;
        var store = block.getStore();
        var pos = BlockEntities.position(block, store);
        return pos == null ? null : open(player, store.getExternalData().getWorld(), pos);
    }

    @Nullable public static SoulPage open(PlayerRef player, World world, Vector3i pos) {
        if (!permitted(player, world, pos.x, pos.y, pos.z) || !near(player, world, pos.x, pos.y, pos.z)) return null;
        var device = SoulMachines.at(world, pos.x, pos.y, pos.z);
        if (device == null || device.kind() == Kind.BLOOM) return null;
        if (!device.owned() && device.claim(player.getUuid())) BlockEntities.markChanged(world, pos.x, pos.y, pos.z);
        if (!device.owner(player.getUuid())) {
            player.sendMessage(Message.translation("circuitry.soul.owner"));
            return null;
        }
        return new SoulPage(player, world, pos, device);
    }

    private static boolean near(PlayerRef player, World world, int x, int y, int z) {
        var ref = world.isInThread() ? ChargeStations.live(world, player) : null;
        var body = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64;
    }

    @Override protected boolean isThere() {
        return near(playerRef, world, x, y, z) && station.owner(playerRef.getUuid())
            && SoulMachines.at(world, x, y, z) == station;
    }

    @Override @Nonnull protected List<Slot> slots() { return trays; }
    @Override @Nonnull protected List<String> buttons() { return buttons; }

    @Override protected void click(@Nonnull String button) {
        if (!buttons.contains(button) || !isThere()) return;
        if ("ItemFaces".equals(button)) {
            changeItemFaces(station);
            return;
        }
        var owner = playerRef.getUuid();
        boolean changed = switch (button) {
            case "Choice0" -> fullBook() ? station.command(owner, "Max") : station.choose(owner, -1, Mode.BIND);
            case "Choice1" -> fullBook() ? station.command(owner, "Overcharge") : station.choose(owner, 1, Mode.BIND);
            case "Choice2" -> station.kind() == Kind.BEACON ? station.command(owner, "Capture")
                : station.kind() == Kind.INFUSER ? station.command(owner, "Nearest")
                : station.choose(owner, 0, Mode.BIND);
            case "Choice3" -> station.kind() == Kind.BEACON ? station.command(owner, "Forget")
                : station.kind() == Kind.INFUSER ? station.command(owner, "Group")
                : station.choose(owner, 0, Mode.AWAKEN);
            default -> station.command(owner, button);
        };
        if (changed) BlockEntities.markChanged(world, x, y, z);
    }

    private boolean fullBook() {
        if (station.kind() != Kind.CRUCIBLE || station.mode() != Mode.BIND) return false;
        var stored = Enchantments.stored(station.input().getItemStack((short) 1));
        var design = stored == null ? null : Enchantments.find(stored.id());
        return design != null && stored.rank() == design.normal();
    }

    @Override protected void show(@Nonnull View view) {
        boolean beacon = station.kind() == Kind.BEACON;
        boolean crucible = station.kind() == Kind.CRUCIBLE;
        view.visible("#Output1", false);
        view.visible("#Output1Title", false);
        view.visible("#Input1", beacon || crucible);
        view.visible("#Input1Title", beacon || crucible);
        view.visible("#Output0", !beacon);
        view.visible("#Output0Title", !beacon);
        view.text("#Choice2Text", beacon ? "Capture" : crucible ? "Bind" : "Nearest");
        view.text("#Choice3Text", beacon ? "Forget" : crucible ? "Awaken" : "Group");
        for (int i = 0; i < 4; i++) {
            view.visible("#Choice" + i, buttons.contains("Choice" + i));
            view.visible("#Chosen" + i, crucible && i == (station.mode() == Mode.BIND ? 2 : 3));
        }
        view.text("#StartText", "Start");
        view.text("#StopText", "Stop");
        view.text("#Output0Title", "Result");
        showLive(view);
    }

    @Override protected void showLive(@Nonnull View view) {
        showItemFaces(view, station);
        int frame = station.working() ? (int) (world.getTick() / 2 % 16) + 1 : 0;
        view.visible("#TopIdle", frame == 0);
        for (int i = 1; i <= 16; i++) view.visible("#Top" + i, frame == i);
        boolean beacon = station.kind() == Kind.BEACON;
        boolean crucible = station.kind() == Kind.CRUCIBLE;
        boolean awaken = station.mode() == Mode.AWAKEN;
        String title = beacon ? "Brood Beacon" : crucible ? "Soul Crucible" : "Rune Infuser";
        String detail;
        var design = station.enchantment();
        var target = station.input().getItemStack((short) 0);
        var reagent = station.input().getItemStack((short) 1);
        if (!beacon) {
            boolean fixed = Enchantments.stored(crucible ? reagent : target) != null;
            boolean book = fullBook();
            view.visible("#Choice0", !fixed || book);
            view.visible("#Choice1", !fixed || book);
            view.text("#Choice0Text", book ? "To max" : "Previous");
            view.text("#Choice1Text", book ? "Overcharge" : "Next");
            view.visible("#Chosen0", book && station.ranks() == Ranks.MAX);
            view.visible("#Chosen1", book && station.ranks() == Ranks.OVERCHARGE);
            if (!crucible) {
                view.visible("#Chosen2", !station.grouped());
                view.visible("#Chosen3", station.grouped());
            }
        }
        if (beacon) {
            var sample = station.sample();
            view.visible("#Choice2", !station.bound() && sample == null);
            view.visible("#Choice3", station.bound());
            view.visible("#Chosen2", station.capturing());
            view.visible("#Input0", !station.bound());
            view.visible("#Input0Title", !station.bound());
            detail = station.capturing() ? "The next creature on top will die. Stop to cancel."
                : sample == null ? "Insert an imprint, arm Capture or press Start to bank souls."
                : sample.role() + " · Cage below, W × H × D  " + sample.dimensions();
        } else if (awaken) {
            title += " · Awaken";
            detail = "Empty Mob Container + Phase Crystal → Unholy Intelligence";
        } else if (design == null) {
            detail = "Enchantment unavailable. Restore its provider or change the selection.";
        } else {
            int level = design.level(target);
            boolean capped = level >= (crucible ? 255 : design.normal());
            title += " · " + design.title() + (level < 0 ? "" : "  " + level + (capped ? "" : " → " + (level + 1)));
            var book = Enchantments.stored(reagent);
            if (level < 0) detail = "This item's enchantment could not be read.";
            else if (crucible && book != null) {
                detail = book.rank() != design.normal() ? "Raise the book to rank " + design.normal() + " in a Rune Infuser."
                    : capped ? "Maximum rank."
                    : station.ranks() == Ranks.OVERCHARGE ? "Bind through one overcharge. The final rank consumes the book."
                    : station.ranks() == Ranks.MAX ? "Bind through rank " + design.normal() + " and keep the book."
                    : level >= design.normal() ? "Overcharge consumes this book." : "Bind once and keep this book.";
            } else if (!crucible && Enchantments.book(target)) {
                detail = level == design.normal() ? "Ready for a Soul Crucible." : "Raise to rank " + design.normal() + " for binding.";
            } else if (!ItemStack.isEmpty(target) && !design.accepts(target)) {
                detail = "Choose a compatible glyph with Next or Previous, or bind with a full book.";
            } else detail = design.detail() + "  Normal limit " + design.normal() + ".";
        }
        view.text("#Input0Title", beacon ? "Mob" : awaken ? "Container" : crucible ? "Item" : "Gear / book");
        view.text("#Input1Title", beacon ? "Bloom" : awaken ? "Phase" : "Rune / book");
        view.text("#Selection", title);
        view.text("#Detail", detail);
        view.text("#Capacity", beacon || crucible ? "Souls  " + station.souls() + " / " + station.capacity()
            : Format.number(station.getAmount()) + " / 50,000 E");
        view.text("#In", crucible ? "20 E/t over 50" : beacon ? "Within 23" : station.sources());
        view.text("#Used", crucible ? "Each soul" : beacon ? "Below" : "512 E/step");
        view.text("#Cost", station.cost() == 0 ? "Choose materials" : station.cost() + " souls");
        float fraction = beacon ? (float) station.souls() / Math.max(1, station.capacity())
            : (float) station.progress() / station.steps();
        fraction = Math.clamp(fraction, 0, 1);
        for (int i = 1; i <= 12; i++) view.visible("#Progress" + i, i <= Math.ceil(fraction * 12));
        view.text("#Percent", Math.round(fraction * 100) + "%");
        view.text("#Status", station.overloadTicks() > 0 ? "Restore power! Explosion in "
            + (61 - station.overloadTicks()) + " ticks" : station.state().title);
        view.text("#PipesText", station.pipes() ? "Pipes on" : "Pipes off");
        view.text("#RepeatText", station.repeat() ? "Loop on" : "Loop off");
    }
}
