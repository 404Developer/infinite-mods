package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Display-only strips shared by the two fitted wires at a step or an outside corner. */
final class SurfaceRisers {
    private final Map<Span, Strip> strips = new HashMap<>();
    private final Phase[] phases = new Phase[WirePulse.PHASES];
    private long sampledAt;

    private enum Tone {
        OFF("Off"), BASE("Base"), ON("On"), CREST("Crest");

        final String suffix;

        Tone(String suffix) {
            this.suffix = suffix;
        }

        static Tone at(int phase, long now) {
            int shade = WirePulse.edgeShade(phase, now);
            return shade < 2 ? BASE : shade < 6 ? ON : CREST;
        }
    }

    /** Adjacent wire levels differ by one step. Only six distinct phases repeat along any run. */
    private static final class Phase {
        final Set<Strip> members = new LinkedHashSet<>();
        Tone tone;
    }

    private record Span(long pos, Direction normal, Direction side, boolean bend) {
        String prefix() {
            if (bend) {
                // The conductor's width follows the remaining axis of the supporting cube.
                return "Signals_Surface_Bend_" + "XYZ".charAt(3 - normal.axis() - side.axis()) + "_";
            }
            return "Signals_Surface_Rise_" + "XYZ".charAt(normal.axis()) + "_" + "XYZ".charAt(side.axis()) + "_";
        }

        Vector3d center() {
            var at = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
            if (bend) {
                // Both 2/32 thick arms stop at the support edge. Fill exactly the square outside it.
                double reach = 17 / 32.0;
                return at.add((normal.dx + side.dx) * reach, (normal.dy + side.dy) * reach, (normal.dz + side.dz) * reach);
            }
            // A rise starts on the lower wire and ends at the top surface of the next tread.
            return at.add(normal.dx / 16.0, normal.dy / 16.0, normal.dz / 16.0)
                .add(side.dx * 15 / 32.0, side.dy * 15 / 32.0, side.dz * 15 / 32.0);
        }
    }

    // Do not retain the whole entity store after a world is closed.
    static final class Strip {
        final Span span;
        final String prefix;
        boolean used;
        @Nullable Phase phase;
        Tone tone;
        String band;
        UUID id;
        WeakReference<Ref<EntityStore>> weak;

        Strip(Span span) {
            this.span = span;
            this.prefix = span.prefix();
        }

        @Nullable
        Ref<EntityStore> live(World world) {
            if (id == null) {
                return null;
            }
            var ref = weak.get();
            if (ref == null || !ref.isValid()) {
                ref = world.getEntityStore().getRefFromUUID(id);
            }
            return ref != null && ref.isValid() && ref.getStore() == world.getEntityStore().getStore() ? ref : null;
        }

        void update(World world, Tone next, String nextBand) {
            var ref = live(world);
            if (ref != null && tone == next && nextBand.equals(band)) {
                return;
            }
            tone = next;
            band = nextBand;
            var stack = new ItemStack(prefix + band + tone.suffix, 1);
            var store = world.getEntityStore().getStore();
            if (ref != null) {
                ItemComponent item = store.getComponent(ref, ItemComponent.getComponentType());
                if (item != null) {
                    // Keep the exact transform and entity through power changes and passing crests.
                    stack.setOverrideDroppedItemAnimation(true);
                    item.setItemStack(stack);
                    return;
                }
                store.removeEntity(ref, RemoveReason.REMOVE);
            }
            id = null;
            ref = ItemDisplays.spawn(store, new ItemDisplays.Shown(stack, span.center(), 0, 2f));
            if (ref != null && ref.isValid()) {
                var uuid = store.getComponent(ref, UUIDComponent.getComponentType());
                if (uuid == null) {
                    store.removeEntity(ref, RemoveReason.REMOVE);
                } else {
                    id = uuid.getUuid();
                    weak = new WeakReference<>(ref);
                }
            }
        }
    }

    /** Take back the strips of every circuit about to be drawn again. The others stay as they are. */
    void begin(List<Strip> worn) {
        sampledAt = System.nanoTime();
        for (Strip strip : worn) {
            strip.used = false;
            if (strip.phase != null) {
                strip.phase.members.remove(strip);
                strip.phase = null;
            }
        }
    }

    private Strip use(Span span, List<Strip> owned) {
        var strip = strips.computeIfAbsent(span, Strip::new);
        if (!strip.used) {
            strip.used = true;
            owned.add(strip);
        }
        return strip;
    }

    void show(World world, long pos, Direction normal, Direction side, boolean lit, List<Strip> owned) {
        var strip = use(new Span(pos, normal, side, false), owned);
        strip.update(world, lit ? Tone.ON : Tone.OFF, "");
    }

    /** Normals in canonical order make this one shared corner even when the current reverses. */
    void bend(World world, long support, Direction normal, Direction side, int level, boolean surface, List<Strip> owned) {
        var strip = use(new Span(support, normal, side, true), owned);
        if (level == 0) {
            strip.update(world, Tone.OFF, "");
            return;
        }
        int index = level % phases.length;
        Phase phase = phases[index];
        if (phase == null) {
            phases[index] = phase = new Phase();
        }
        if (phase.members.isEmpty()) {
            phase.tone = Tone.at(index, sampledAt);
        }
        phase.members.add(strip);
        strip.phase = phase;
        // Surface Wire has one live palette. Ordinary wire has three, selected by strength.
        String band = surface || level > 10 ? "" : level > 5 ? "Warm_" : "Low_";
        strip.update(world, phase.tone, band);
    }

    /** Visit the lit strips only at shade transitions. The circuit can remain settled indefinitely. */
    void pulse(World world) {
        long now = System.nanoTime();
        for (int i = 0; i < phases.length; i++) {
            Phase phase = phases[i];
            if (phase == null || phase.members.isEmpty()) {
                continue;
            }
            Tone next = Tone.at(i, now);
            if (phase.tone != next) {
                phase.tone = next;
                for (Strip strip : phase.members) {
                    strip.update(world, next, strip.band);
                }
            }
        }
    }

    void finish(World world, List<Strip> worn) {
        for (Strip strip : worn) {
            if (strip.used || !strips.remove(strip.span, strip)) {
                continue;
            }
            var ref = strip.live(world);
            if (ref != null) {
                ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
            }
        }
    }

    /** Every strip still in the world. */
    List<Ref<EntityStore>> drawn() {
        var drawn = new ArrayList<Ref<EntityStore>>();
        for (Strip strip : strips.values()) {
            var ref = strip.weak == null ? null : strip.weak.get();
            if (ref != null) drawn.add(ref);
        }
        return drawn;
    }

    void refresh(World world) {
        for (Strip strip : strips.values()) {
            strip.update(world, strip.tone, strip.band);
        }
    }
}
