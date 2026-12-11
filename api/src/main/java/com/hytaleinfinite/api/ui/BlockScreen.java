package com.hytaleinfinite.api.ui;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.tick.WorldTicks;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * The screen that a block opens for a player: it shows how the block is doing, and has buttons to
 * click. What changes all the time on it is brought up to date every tick, and the rest once a
 * second and after every click. It closes if the block goes.
 *
 * <p>Its layout is a {@code .ui} file, with a button called {@value #CLOSE} to close it by.
 */
public abstract class BlockScreen extends InteractiveCustomUIPage<BlockScreen.Click> {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    /** The button that closes a screen. */
    public static final String CLOSE = "Close";
    /** How often all of a screen is brought up to date, in ticks. */
    private static final int UPDATE_EVERY = 30;

    /** All those that players have open. */
    private static final Set<BlockScreen> OPEN = ConcurrentHashMap.newKeySet();
    private static PacketFilter listener;

    protected final World world;
    protected final int x;
    protected final int y;
    protected final int z;
    private final String layout;
    /** What the screen shows, so that only what changes is sent. */
    private final Map<String, Object> shown = new HashMap<>();
    private int ticks;

    // What's heard from its player's game, which isn't on the world's thread.
    /** Whether anything has been. */
    private volatile boolean heard;
    /** What the player has clicked since the last tick. */
    private final Queue<String> clicks = new ConcurrentLinkedQueue<>();
    /** How much of what it was sent the player's game hasn't confirmed yet. */
    private final AtomicInteger unconfirmed = new AtomicInteger();
    /** Whether the player has closed it. */
    private volatile boolean dismissed;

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

    /** Sets what there is to see, once a second and after every click. The block's there. */
    protected abstract void show(@Nonnull View view);

    /** Sets what changes all the time, like an amount that's counting up, every tick. The block's there. */
    protected void showLive(@Nonnull View view) {}

    /** Starts to bring the screens that players have open up to date, and to listen to what they click. */
    public static void start() {
        WorldTicks.register(BlockScreen::tick);
        listener = PacketAdapters.registerInbound((PlayerPacketWatcher) BlockScreen::hear);
    }

    public static void stop() {
        if (listener != null) {
            PacketAdapters.deregisterInbound(listener);
            listener = null;
        }
    }

    @Override
    public final void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder ui, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        ui.append(layout);
        shown.clear();
        if (isThere()) {
            View view = new View(ui);
            show(view);
            showLive(view);
        }
        for (String button : buttons()) {
            bind(events, button);
        }
        bind(events, CLOSE);
        unconfirmed.set(1);
        OPEN.add(this);
    }

    private static void bind(UIEventBuilder events, String button) {
        events.addEventBinding(CustomUIEventBindingType.Activating, "#" + button, EventData.of(Click.BUTTON, button));
    }

    /**
     * Hears what a player's game says of the page it shows, as it comes in. The game only passes a
     * click on to the page if nothing the page has sent is still to be confirmed, and forgets any
     * other: on one that sends something every tick, that's most of them.
     */
    private static void hear(@Nonnull PlayerRef player, @Nonnull Packet packet) {
        if (!(packet instanceof CustomPageEvent event)) {
            return;
        }
        for (BlockScreen screen : OPEN) {
            if (screen.playerRef.getUuid().equals(player.getUuid())) {
                screen.hear(event);
            }
        }
    }

    private void hear(CustomPageEvent event) {
        heard = true;
        if (event.type == CustomPageEventType.Acknowledge) {
            unconfirmed.updateAndGet(updates -> Math.max(0, updates - 1));
        } else if (event.type == CustomPageEventType.Dismiss) {
            dismissed = true;
        } else if (event.data != null) {
            clicks.add(event.data);
        }
    }

    /** Takes a click the game passes on, in case it can't be heard as it comes in. */
    @Override
    public final void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull String click) {
        if (!heard) {
            clicks.add(click);
        }
    }

    @Override
    public final void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Click click) {
        if (CLOSE.equals(click.button)) {
            shut();
        } else if (isThere()) {
            click(click.button);
        }
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        OPEN.remove(this);
        super.onDismiss(ref, store);
    }

    /** Once a tick: does what's been clicked on the screens open in a world, and brings them up to date. */
    private static void tick(World world) {
        for (BlockScreen screen : OPEN) {
            if (screen.world != world) {
                continue;
            }
            try {
                screen.tick();
            } catch (RuntimeException e) {
                LOGGER.atWarning().withCause(e).log("A screen failed, and closes: %s", screen.layout);
                screen.shut();
            }
        }
    }

    private void tick() {
        boolean clicked = false;
        for (String click = clicks.poll(); click != null && isOpen(); click = clicks.poll()) {
            Ref<EntityStore> ref = playerRef.getReference();
            super.handleDataEvent(ref, ref.getStore(), click);
            clicked = true;
        }
        boolean second = ++ticks % UPDATE_EVERY == 0;
        if (second || !dismissed && (clicked || unconfirmed.get() == 0)) {
            update(clicked, second || clicked);
        }
    }

    /**
     * Sends its player what has changed; unless {@code all}, only of what changes all the time. Sends
     * something, if nothing has, to {@code answer} a click: that lets the screen take the next.
     */
    private void update(boolean answer, boolean all) {
        if (!isOpen() || !isThere()) {
            shut();
            return;
        }
        View view = new View(new UICommandBuilder());
        if (all) {
            show(view);
        }
        showLive(view);
        if (answer || view.changed) {
            unconfirmed.incrementAndGet();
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
