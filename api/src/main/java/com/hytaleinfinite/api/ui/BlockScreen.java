package com.hytaleinfinite.api.ui;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * The screen that a block opens for a player: it shows how the block is doing, and has buttons to
 * click. It's brought up to date once a second and after every click, and closes if the block goes.
 *
 * <p>Its layout is a {@code .ui} file, with a button called {@value #CLOSE} to close it by.
 */
public abstract class BlockScreen extends InteractiveCustomUIPage<BlockScreen.Click> {
    /** The button that closes a screen. */
    public static final String CLOSE = "Close";
    /** How often a screen is brought up to date, in ticks. */
    private static final int UPDATE_EVERY = 30;

    /** All those that players have open. */
    private static final Set<BlockScreen> OPEN = ConcurrentHashMap.newKeySet();

    protected final World world;
    protected final int x;
    protected final int y;
    protected final int z;
    private final String layout;
    /** What the screen shows, so that only what changes is sent. */
    private final Map<String, Object> shown = new HashMap<>();
    private int ticks;

    /** @param layout the path of its layout, from the game's {@code UI/Custom} folder */
    protected BlockScreen(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block, @Nonnull String layout) {
        super(player, CustomPageLifetime.CanDismissOrCloseThroughInteraction, Click.CODEC);
        this.world = world;
        this.x = block.x;
        this.y = block.y;
        this.z = block.z;
        this.layout = layout;
    }

    /** Whether the block is still there. */
    protected abstract boolean isThere();

    /** The names of its buttons, apart from {@value #CLOSE}. */
    @Nonnull
    protected abstract Collection<String> buttons();

    /** Its player clicked a button. */
    protected abstract void click(@Nonnull String button);

    /** Sets everything there is to see. The block's there. */
    protected abstract void show(@Nonnull View view);

    @Override
    public final void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder ui, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        ui.append(layout);
        shown.clear();
        if (isThere()) {
            show(new View(ui));
        }
        for (String button : buttons()) {
            bind(events, button);
        }
        bind(events, CLOSE);
        OPEN.add(this);
    }

    private static void bind(UIEventBuilder events, String button) {
        events.addEventBinding(CustomUIEventBindingType.Activating, "#" + button, EventData.of(Click.BUTTON, button));
    }

    @Override
    public final void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Click click) {
        world.execute(() -> {
            if (CLOSE.equals(click.button)) {
                shut();
                return;
            }
            if (isThere()) {
                click(click.button);
            }
            update(true); // every click gets an answer, which also lets the screen take the next
        });
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        OPEN.remove(this);
        super.onDismiss(ref, store);
    }

    /** Once a tick: brings the screens open in a world up to date, each once a second. */
    public static void tick(@Nonnull World world) {
        for (BlockScreen screen : OPEN) {
            if (screen.world == world && ++screen.ticks % UPDATE_EVERY == 0) {
                screen.update(false);
            }
        }
    }

    /** Sends its player what has changed. If {@code answer}, sends something even if nothing has. */
    private void update(boolean answer) {
        if (!isOpen() || !isThere()) {
            shut();
            return;
        }
        View view = new View(new UICommandBuilder());
        show(view);
        if (answer || view.changed) {
            sendUpdate(view.ui);
        }
    }

    /** Closes it, unless its player already has, and may have another page open by now. */
    private void shut() {
        OPEN.remove(this);
        if (isOpen()) {
            close();
        }
    }

    /** Whether its player still has it open, in this world. */
    private boolean isOpen() {
        Ref<EntityStore> ref = playerRef.getReference();
        if (!playerRef.isValid() || ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world) {
            return false;
        }
        Player player = ref.getStore().getComponent(ref, Player.getComponentType());
        return player != null && player.getPageManager().getCustomPage() == this;
    }

    /** What a screen shows. Only what isn't as it was when last shown is sent to the player. */
    protected final class View {
        private final UICommandBuilder ui;
        private boolean changed;

        private View(UICommandBuilder ui) {
            this.ui = ui;
        }

        /** What a label says. */
        public void text(@Nonnull String element, @Nonnull String text) {
            String property = element + ".Text";
            if (!text.equals(shown.put(property, text))) {
                ui.set(property, text);
                changed = true;
            }
        }

        /** Whether an element can be seen. In the layout it can't: those that should be are shown as the screen opens. */
        public void visible(@Nonnull String element, boolean visible) {
            String property = element + ".Visible";
            Object before = shown.put(property, visible);
            if (visible != Boolean.TRUE.equals(before)) {
                ui.set(property, visible);
                changed = true;
            }
        }
    }

    /** A click on a button: {"Button": "Reverse"}. */
    public static final class Click {
        static final String BUTTON = "Button";

        static final BuilderCodec<Click> CODEC = BuilderCodec.builder(Click.class, Click::new)
            .append(new KeyedCodec<>(BUTTON, Codec.STRING), (c, v) -> c.button = v, c -> c.button)
            .add()
            .build();

        private String button = "";
    }
}
