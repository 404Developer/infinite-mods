package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticSource;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "Kinetic_Motor_Speed": the screen a motor opens when used, for setting the speed it drives at,
 * up to {@link KineticSource#MAX_SPEED} RPM either way. It skips 0: a motor always turns.
 */
public final class MotorSpeedPage extends InteractiveCustomUIPage<MotorSpeedPage.Click> {
    public static final String ID = "Kinetic_Motor_Speed";
    private static final String LAYOUT = "Pages/Infinite/Kinetic_Motor_Speed.ui";
    private static final int[] STEPS = {-32, -8, -1, 1, 8, 32};

    private final World world;
    private final int x;
    private final int y;
    private final int z;

    private MotorSpeedPage(@Nonnull PlayerRef player, @Nonnull World world, int x, int y, int z) {
        super(player, CustomPageLifetime.CanDismissOrCloseThroughInteraction, Click.CODEC);
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** The screen for the block a player used, or null (and nothing opens) if it has no speed to set. */
    @Nullable
    public static MotorSpeedPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) {
            return null;
        }
        Store<ChunkStore> store = block.getStore();
        BlockModule.BlockStateInfo info = store.getComponent(block, BlockModule.BlockStateInfo.getComponentType());
        Vector3i pos = new Vector3i();
        if (info == null || !info.fillWorldPos(store, pos)) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        if (KineticSource.get(world, pos.x, pos.y, pos.z) == null) {
            return null;
        }
        return new MotorSpeedPage(player, world, pos.x, pos.y, pos.z);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder ui, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        ui.append(LAYOUT);
        show(ui, KineticSource.get(world, x, y, z));
        for (int step : STEPS) {
            events.addEventBinding(CustomUIEventBindingType.Activating, "#" + button(step), EventData.of(Click.ACTION, Integer.toString(step)));
        }
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Reverse", EventData.of(Click.ACTION, Click.REVERSE));
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Click click) {
        world.execute(() -> {
            Float speed = KineticSource.get(world, x, y, z);
            if (speed == null) {
                close(); // the motor was broken while the screen was open
                return;
            }
            KineticSource.set(world, x, y, z, click.apply(speed));
            UICommandBuilder ui = new UICommandBuilder();
            show(ui, KineticSource.get(world, x, y, z));
            sendUpdate(ui); // every click gets an answer, which also lets the screen take the next
        });
    }

    private static void show(@Nonnull UICommandBuilder ui, @Nullable Float speed) {
        float rpm = speed == null ? 0 : speed;
        ui.set("#Speed.Text", Math.round(Math.abs(rpm)) + " RPM");
        ui.set("#Counterclockwise.Visible", rpm >= 0);
        ui.set("#Clockwise.Visible", rpm < 0);
    }

    private static String button(int step) {
        return (step < 0 ? "Minus" : "Plus") + Math.abs(step);
    }

    /** The next speed after a step: kept within the limit either way, and over 0 to the other side. */
    static float step(float speed, int delta) {
        int max = (int) KineticSource.MAX_SPEED;
        int next = Math.max(-max, Math.min(max, Math.round(speed) + delta));
        return next != 0 ? next : delta > 0 ? 1 : -1;
    }

    /** A button press: {"Action": "-8"}, or {"Action": "Reverse"}. */
    public static final class Click {
        static final String ACTION = "Action";
        static final String REVERSE = "Reverse";

        public static final BuilderCodec<Click> CODEC = BuilderCodec.builder(Click.class, Click::new)
            .append(new KeyedCodec<>(ACTION, Codec.STRING), (c, v) -> c.action = v, c -> c.action)
            .add()
            .build();

        private String action = "";

        float apply(float speed) {
            if (REVERSE.equals(action)) {
                return speed == 0 ? 1 : -speed;
            }
            try {
                return step(speed, Integer.parseInt(action));
            } catch (NumberFormatException e) {
                return speed;
            }
        }
    }
}
