package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Stream;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "Kinetic_Motor_Speed": the screen a motor opens when used, for setting the speed it drives at,
 * up to {@link KineticSource#MAX_SPEED} RPM either way. It skips 0: a motor always turns.
 */
public final class MotorSpeedPage extends BlockScreen {
    public static final String ID = "Kinetic_Motor_Speed";

    private static final String REVERSE = "Reverse";
    /** The buttons that change the speed, and by how much. */
    private static final Map<String, Integer> STEPS =
        Map.of("Minus32", -32, "Minus8", -8, "Minus1", -1, "Plus1", 1, "Plus8", 8, "Plus32", 32);
    /** The RPM from which the screen's cogs turn at each of their speeds after the first. */
    private static final int[] FASTER = {12, 48, 128};
    /** How many digits the counter has. */
    private static final int DIGITS = 3;

    private MotorSpeedPage(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        super(player, world, block, "Pages/Infinite/Kinetic_Motor_Speed.ui");
    }

    /** The screen for the block a player used, or null (and nothing opens) if it has no speed to set. */
    @Nullable
    public static MotorSpeedPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) {
            return null;
        }
        Store<ChunkStore> store = block.getStore();
        Vector3i pos = BlockEntities.position(block, store);
        World world = store.getExternalData().getWorld();
        if (pos == null || KineticSource.get(world, pos.x, pos.y, pos.z) == null) {
            return null;
        }
        return new MotorSpeedPage(player, world, pos);
    }

    @Override
    protected boolean isThere() {
        return KineticSource.get(world, x, y, z) != null;
    }

    @Nonnull
    @Override
    protected Collection<String> buttons() {
        return Stream.concat(STEPS.keySet().stream(), Stream.of(REVERSE)).toList();
    }

    @Override
    protected void click(@Nonnull String button) {
        float speed = KineticSource.get(world, x, y, z);
        KineticSource.set(world, x, y, z, after(speed, button));
    }

    /** The speed after a button's clicked. */
    static float after(float speed, @Nonnull String button) {
        if (REVERSE.equals(button)) {
            return speed == 0 ? 1 : -speed;
        }
        Integer change = STEPS.get(button);
        return change == null ? speed : step(speed, change);
    }

    /** The next speed after a step: kept within the limit either way, and over 0 to the other side. */
    static float step(float speed, int delta) {
        int max = (int) KineticSource.MAX_SPEED;
        int next = Math.max(-max, Math.min(max, Math.round(speed) + delta));
        return next != 0 ? next : delta > 0 ? 1 : -1;
    }

    @Override
    protected void show(@Nonnull View view) {
        float speed = KineticSource.get(world, x, y, z);
        boolean clockwise = speed < 0;
        view.visible("#Counterclockwise", !clockwise);
        view.visible("#Clockwise", clockwise);

        int reading = KineticAnimation.gaugeLevel(speed);
        for (int level = 0; level <= KineticAnimation.GAUGE_LEVELS; level++) {
            view.visible("#Needle" + level, level == reading);
        }

        int rpm = Math.round(Math.abs(speed));
        int left = rpm;
        for (int place = DIGITS; place >= 1; place--) {
            for (int digit = 0; digit <= 9; digit++) {
                view.visible("#Drum" + place + " #Digit" + digit, digit == left % 10 && (left > 0 || place == DIGITS));
            }
            left /= 10;
        }

        int pace = 1;
        for (int from : FASTER) {
            pace += rpm >= from ? 1 : 0;
        }
        for (int each = 1; each <= FASTER.length + 1; each++) {
            view.visible("#Clockwise" + each, clockwise && each == pace);
            view.visible("#Counterclockwise" + each, !clockwise && each == pace);
        }
    }
}
