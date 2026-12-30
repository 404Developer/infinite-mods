package com.hytaleinfinite.api.ui;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.system.tick.RunWhenPausedSystem;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.player.ClientInputAction;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.ItemGridSlot;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3i;

/**
 * The screen that a block opens for a player: it shows how the block is doing, and has buttons to
 * click. What changes all the time on it is brought up to date every tick, and the rest once a
 * second and after every click. It closes if the block goes.
 *
 * <p>Its layout is a {@code .ui} file, with a button called {@value #CLOSE} to close it by.
 *
 * <p>A block that holds items has slots for them on its screen (see {@link #slots}), over what the
 * player carries: a click on what they carry puts it in the block, and one on a slot takes out what
 * that has. Its layout has an {@code ItemGrid} for each slot, and two more: {@value #STORAGE}, of 36
 * slots, and {@value #HOTBAR}, of 9.
 */
public abstract class BlockScreen extends CustomUIPage {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    /** The button that closes a screen. */
    public static final String CLOSE = "Close";
    /** The grids of what its player carries, on the screen of a block with slots for items. */
    public static final String STORAGE = "Storage";
    public static final String HOTBAR = "Hotbar";
    /** How often all of a screen is brought up to date, in ticks. */
    private static final int UPDATE_EVERY = 30;

    /** Those that have an id. */
    private static final Map<String, Maker> MAKERS = new ConcurrentHashMap<>();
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
    private final Map<String, ItemGridView> grids = new HashMap<>();
    private int ticks;
    private boolean inputScheduled;

    // What's heard from its player's game, which isn't on the world's thread.
    /** Whether anything has been. */
    private volatile boolean heard;
    /** Use the acknowledgement at receipt, even if the next world tick runs later. */
    private record Incoming(String data, int acknowledged, boolean direct) {}
    // Snapshot the modifier when the packet arrives. Press, click and release
    // can all be queued before the world processes a single tick.
    private final AtomicInteger modifiers = new AtomicInteger();
    private final Set<String> pickups = new java.util.HashSet<>();
    private record Lift(int slot, int section, ItemStack key) {}
    private final Map<String, Lift> lifts = new HashMap<>();
    private volatile BooleanSupplier localModifier;
    private boolean renderedDirect;
    private int contentSent;

    private Incoming incoming(String data,int acknowledged) {
        return new Incoming(data,acknowledged,directClick());
    }

    private boolean directClick() {
        var local=localModifier;
        return local==null ? modifiers.get()!=0 : local.getAsBoolean();
    }
    private final Queue<Incoming> clicks = new ConcurrentLinkedQueue<>();
    private final AtomicInteger confirmed = new AtomicInteger();
    private volatile int sent;
    /** Last page update that changed the contents of a grid. World thread only. */
    private int slotsSent;
    private boolean suspended;
    private int resumeAt;
    /** Whether the player has closed it. */
    private volatile boolean dismissed;

    /** @param layout the path of its layout, from the game's {@code UI/Custom} folder */
    protected BlockScreen(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block, @Nonnull String layout) {
        super(player, CustomPageLifetime.CanDismissOrCloseThroughInteraction);
        this.world = world;
        this.x = block.x;
        this.y = block.y;
        this.z = block.z;
        this.layout = layout;
    }

    /** Whether the block is still there. */
    protected abstract boolean isThere();

    /** Recheck access before the initial view and each input, without polling policies on display updates. */
    protected boolean permitInput() { return true; }

    /** A temporary outage may show an inert view until isThere succeeds again.
     * Removed blocks and invalid items still close by default. */
    protected boolean canWaitForAccess() { return false; }
    protected void showUnavailable(View view) {}
    protected void accessRestored(View view) {}

    /** The names of its buttons, apart from {@value #CLOSE}. */
    @Nonnull
    protected abstract Collection<String> buttons();

    /** Its player clicked a button. */
    protected abstract void click(@Nonnull String button);

    /** Called on the world thread for an explicit Close, before dismissal. Escape skips this action. */
    protected void closeButton() {}

    /** Release a private view once, including Escape, a replaced page or a missing target. */
    protected void releaseView() {}

    /** Repeating controls can accept another press while the previous press is in flight. */
    protected boolean locksInterface(@Nonnull String button) { return true; }

    /** The text controls on this screen whose current values should reach the server. */
    @Nonnull
    protected Collection<String> textFields() { return List.of(); }

    /** Read-only item grids may act as pickers. They are never routed to the inventory mover. */
    @Nonnull protected Collection<String> previewGrids() { return List.of(); }

    protected void previewClick(@Nonnull String grid, int slot, boolean right) {}

    /** Shift is optional on native slot events. Absent modifier data leaves
     * every ordinary picker action unchanged. */
    protected void previewClick(@Nonnull String grid, int slot, boolean right, boolean shift) {
        previewClick(grid, slot, right);
    }

    /** Optional third-button action. Pages that do not handle it keep their existing click behavior. */
    protected boolean previewMiddleClick(@Nonnull String grid, int slot) { return false; }

    /** Only opted-in buttons send pointer events. Hovering never dispatches a click. */
    @Nonnull protected Collection<String> hoverButtons() { return List.of(); }
    protected void hover(@Nonnull String button, boolean entered) {}

    /** An edit to a declared text control, including an empty string when the player clears it. */
    protected void input(@Nonnull String field, @Nonnull String value) {}

    /** Optional extra bindings for controls such as alternate clicks or submitting a text field. */
    protected void bindControls(@Nonnull UIEventBuilder events) {}

    /** Opt in per layout. Section IDs in the UI start at 100, in this order.
     * A page interprets routes between real slots and its own virtual stores. */
    protected List<String> dragGrids() { return List.of(); }

    /** Pages opting in bind two input actions with suffixes LCtrl and RCtrl.
     * Ordinary left presses on movable stacks belong to the native drag. */
    @Nullable protected String clickModifierPrefix() { return null; }

    /** Optional host-only modifier when a modal page suspends gameplay input.
     * May be queried by the packet listener as well as the world thread. */
    @Nullable protected BooleanSupplier localClickModifier() { return null; }

    /** Redraw a modifier hint alongside the draggable flags, never on a timer. */
    protected void showClickModifier(View view,boolean held) {}

    /** The item's server-side identity, before applying any presentation-only badges. */
    protected ItemStack dragKey(String grid,int index) { return displayedStack(grid,index); }

    protected void drop(@Nonnull String source,int from,@Nonnull String target,int to,int count,boolean right) {}

    /** Only for fixed slots that the page can recheck against live contents.
     * Virtual rows and actions wait for the whole display by default. */
    protected boolean fixedDrop(@Nonnull String source,@Nonnull String target) { return false; }

    /** Only real inventory slots on a page that rechecks their contents on click. */
    protected boolean fixedClick(@Nonnull String grid) { return false; }

    /** Optional deliberate two-click placement. Never reserve items on the first click. */
    protected boolean targetClick(String grid,int index,boolean right,boolean current) { return false; }

    protected final boolean hasSlot(String grid,int index) {
        var image=grids.get("#"+grid);
        return image!=null && image.contains(index);
    }

    /** The real carried slots. Never resolve an arbitrary grid name as the bag. */
    @Nullable
    protected final ItemContainer carriedGrid(String grid) {
        return STORAGE.equals(grid) || HOTBAR.equals(grid) ? carried(grid) : null;
    }

    protected final boolean displayed(String grid,int index,@Nullable ItemStack stack) {
        var image=grids.get("#"+grid);
        return image!=null && image.matches(index,stack);
    }

    protected final boolean gridShown(String grid) {
        return grids.containsKey("#"+grid) && !Boolean.FALSE.equals(shown.get("#"+grid+".Visible"));
    }

    protected final ItemStack displayedStack(String grid,int index) {
        var image=grids.get("#"+grid);
        return image==null ? ItemStack.EMPTY : image.stack(index);
    }

    /** True for a button whose action depends on which results the player is seeing. */
    protected boolean requiresCurrentView(@Nonnull String button) { return false; }

    /** Sets what there is to see, once a second and after every click. The block's there. */
    protected abstract void show(@Nonnull View view);

    /** Sets what changes all the time, like an amount that's counting up, every tick. The block's there. */
    protected void showLive(@Nonnull View view) {}

    /** Called after a real inventory transfer. A moving container can report its current location. */
    protected void inventoryChanged() {
        BlockEntities.markChanged(world, x, y, z);
    }

    /** Slot identifiers are stable. A moving screen may reacquire their containers each time. */
    @Nonnull
    protected List<Slot> slots() {
        return List.of();
    }

    /** A screen can route clicks on the player's own inventory elsewhere. Return true to consume
     * the click. Current means the player acknowledged the view and its source stack still matches. */
    protected boolean carriedClick(@Nonnull ItemContainer items, short slot, boolean right, boolean current) {
        return false;
    }

    /** A screen with sample slots can handle a click without transferring any items.
     * The slot is null for a click in the player's inventory. Only server-held items are supplied. */
    protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        return false;
    }

    /**
     * A slot for items.
     *
     * @param grid what its grid, of just the one slot, is called in the layout
     * @param items the container it's a slot of
     * @param slot which of the container's slots it is
     * @param takes what players can put in it; nothing, for one that they only take things out of
     */
    public record Slot(@Nonnull String grid, @Nonnull ItemContainer items, short slot, @Nonnull Predicate<ItemStack> takes) {
        /** A slot that players only take things out of. */
        @Nonnull
        public static Slot output(@Nonnull String grid, @Nonnull ItemContainer items, int slot) {
            return new Slot(grid, items, (short) slot, stack -> false);
        }
    }

    /** Supply a viewer's description for changed icons in pack screens. Return
     * null to leave a stack alone. Slot identity and transfers continue to use
     * the original stack. Run the returned hook when unloading the provider. */
    @Nonnull
    public static Runnable registerItemTooltip(@Nonnull java.util.function.BiFunction<java.util.UUID, ItemStack,
                                              com.hypixel.hytale.server.core.Message> renderer) {
        return ItemGridView.registerTooltip(renderer);
    }

    /** Resolve each heading or paragraph with the same translation and parameter
     * handling used for grid icons. Join its styled children before splitting.
     * A missing translation is still identifiable by its key. */
    @Nonnull
    public static List<String> tooltipLines(@Nonnull String language,
                                           com.hypixel.hytale.server.core.Message... sections) {
        return java.util.Arrays.stream(sections)
            .flatMap(section -> ItemGridView.render(section.getFormattedMessage(), language, 0, true).lines())
            .toList();
    }

    /** Makes a screen for a block; null if it's no block that has that screen. */
    @FunctionalInterface
    public interface Maker {
        @Nullable
        BlockScreen make(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block);
    }

    /**
     * Gives a screen an id, for the {@code Screen} of a machine that's built from parts (see
     * {@link com.hytaleinfinite.api.assembly.Assembly}) to open it by.
     */
    public static void register(@Nonnull String id, @Nonnull Maker maker) {
        MAKERS.put(id, maker);
    }

    /** Opens for a player the screen with this id, of a block. Returns false if there's no such screen. */
    public static boolean open(
        @Nonnull String id,
        @Nonnull Ref<EntityStore> entity,
        @Nonnull Store<EntityStore> store,
        @Nonnull World world,
        @Nonnull Vector3i block
    ) {
        Maker maker = MAKERS.get(id);
        Player player = store.getComponent(entity, Player.getComponentType());
        PlayerRef ref = store.getComponent(entity, PlayerRef.getComponentType());
        BlockScreen screen = maker == null || player == null || ref == null ? null : maker.make(ref, world, block);
        if (screen == null) {
            return false;
        }
        player.getPageManager().openCustomPage(entity, store, screen);
        return true;
    }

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
        grids.clear();
        pickups.clear();
        lifts.clear();
        suspended=false;
        resumeAt=0;
        if (!permitInput()) {
            // The page manager finishes installing a new page after build returns.
            world.execute(this::shut);
            return;
        }
        if (isThere()) {
            localModifier=localClickModifier();
            renderedDirect=directClick();
            View view = new View(ui);
            showClickModifier(view,renderedDirect);
            show(view);
            showLive(view);
            List<Slot> slots = showSlots(view);
            if (!slots.isEmpty()) {
                slots.forEach(slot -> bindGrid(events, slot.grid));
                bindGrid(events, STORAGE);
                bindGrid(events, HOTBAR);
            }
        }
        for (String grid : previewGrids()) bindGrid(events, grid);
        for (String button : buttons()) {
            bindButton(events, button);
            if (hoverButtons().contains(button)) {
                events.addEventBinding(CustomUIEventBindingType.MouseEntered, "#" + button, EventData.of(Click.ENTER, button), false);
                events.addEventBinding(CustomUIEventBindingType.MouseExited, "#" + button, EventData.of(Click.EXIT, button), false);
            }
        }
        for (String field : textFields()) {
            events.addEventBinding(CustomUIEventBindingType.ValueChanged, "#" + field,
                EventData.of(Click.BUTTON, field).append(Click.VALUE, "#" + field + ".Value"), false);
        }
        for (var name:dragGrids()) {
            for (var type:List.of(CustomUIEventBindingType.Dropped,CustomUIEventBindingType.SlotMouseDragCompleted,
                    CustomUIEventBindingType.SlotClickReleaseWhileDragging))
                events.addEventBinding(type,"#"+name,EventData.of(GridDrop.TARGET,name).append(GridDrop.EVENT,type.name()),false);
        }
        bindControls(events);
        bindButton(events, CLOSE);
        confirmed.set(0);
        contentSent=slotsSent=sent=1;
        OPEN.add(this);
    }

    private void bindButton(UIEventBuilder events, String button) {
        events.addEventBinding(CustomUIEventBindingType.Activating, "#" + button, EventData.of(Click.BUTTON, button),
            CLOSE.equals(button) || locksInterface(button));
    }

    private static void bindGrid(UIEventBuilder events, String grid) {
        events.addEventBinding(CustomUIEventBindingType.SlotClicking, "#" + grid, EventData.of(Click.GRID, grid), false);
    }

    /**
     * Hears what a player's game says of the page it shows, as it comes in. The game only passes a
     * click on to the page if nothing the page has sent is still to be confirmed, and forgets any
     * other: on one that sends something every tick, that's most of them.
     */
    private static void hear(@Nonnull PlayerRef player, @Nonnull Packet packet) {
        if (!(packet instanceof CustomPageEvent) && !(packet instanceof ClientInputAction)) return;
        for (BlockScreen screen : OPEN) {
            if (screen.dismissed || !screen.playerRef.getUuid().equals(player.getUuid())) continue;
            if (packet instanceof CustomPageEvent event) screen.hear(event);
            else if (packet instanceof ClientInputAction key) screen.modifier(key);
        }
    }

    private void modifier(ClientInputAction key) {
        String prefix=clickModifierPrefix();
        if (prefix==null || key.actionId==null || !key.actionId.startsWith(prefix)) return;
        int bit=switch (key.actionId.substring(prefix.length())) {
            case "LCtrl" -> 1;
            case "RCtrl" -> 2;
            default -> 0;
        };
        if (bit==0) return;
        if (key.trigger==InputActionTrigger.Started) modifiers.getAndUpdate(n->n|bit);
        else if (key.trigger==InputActionTrigger.Completed || key.trigger==InputActionTrigger.Canceled)
            modifiers.getAndUpdate(n->n & ~bit);
    }

    private void hear(CustomPageEvent event) {
        heard = true;
        if (event.type == CustomPageEventType.Acknowledge) {
            confirmed.updateAndGet(n -> n < sent ? n + 1 : n);
        } else if (event.type == CustomPageEventType.Dismiss) {
            dismissed = true;
        } else if (event.data != null) {
            clicks.add(incoming(event.data, confirmed.get()));
        }
    }

    /** Takes a click the game passes on, in case it can't be heard as it comes in. */
    @Override
    public final void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull String click) {
        if (!heard) {
            clicks.add(incoming(click, sent));
        }
    }

    /** Crossroads skips simulation. Service only pending input, outside the ECS write lock. */
    public static final class HubInput extends TickingSystem<ChunkStore> implements RunWhenPausedSystem<ChunkStore> {
        @Override
        public void tick(float dt, int index, @Nonnull Store<ChunkStore> store) {
            if (OPEN.isEmpty()) return;
            World world = store.getExternalData().getWorld();
            if (world.isTicking() && !world.isPaused()) return;
            for (BlockScreen screen : OPEN) {
                if (screen.world != world || screen.inputScheduled || screen.clicks.isEmpty()) continue;
                screen.inputScheduled = true;
                world.execute(() -> {
                    screen.inputScheduled = false;
                    if (!screen.clicks.isEmpty() && screen.stillViewing()) screen.tickSafely();
                });
            }
        }
    }

    private boolean validSource(GridDrop move) {
        if (grids.get("#"+move.source()).acceptsSection(move.section(),move.from())) return true;
        // A stale release completes only its own pickup. Don't let it
        // block a fresh drop or clear a newer press on the same square.
        var lift=lifts.get(move.source());
        if (lift!=null && lift.slot()==move.from() && lift.section()==move.section()) lifts.remove(move.source());
        return false;
    }

    private void click(Click click, int acknowledged,boolean direct) {
        boolean current=acknowledged>=contentSent && acknowledged<=sent;
        direct|=click.control;
        if (CLOSE.equals(click.button)) {
            closeButton();
            shut();
        } else if (suspended || acknowledged<resumeAt) {
            // Even a queued direct action must wait for the new contents.
            return;
        } else if (!permitInput()) {
            if (!canWaitForAccess()) shut();
        } else if (!isThere()) {
            return;
        } else if (click.drop!=null) {
            if (dragGrids().isEmpty() || direct && clickModifierPrefix()!=null) return;
            var move=GridDrop.read(click.drop,dragGrids(),grids);
            boolean dispatch=move!=null && validSource(move) && (current || acknowledged>=slotsSent && fixedDrop(move.source(),move.target()))
                && gridShown(move.source()) && gridShown(move.target()) && !move.sameSlots(lastDrop);
            if (TRACE_DROPS && dropReports++<12)
                LOGGER.atInfo().log("Grid drop %s current=%s routed=%s",GridDrop.summary(click.drop,dragGrids()),current,dispatch);
            if (dispatch) {
                lastDrop=move;
                // The drop carries the item ID but not its custom name, cell
                // contents or other metadata. Check the original exact key
                // when the client supplied a press. Amounts can still change.
                var lift=lifts.get(move.source());
                if (lift!=null && lift.slot()==move.from()) {
                    // A different explicit ID, already checked against the displayed
                    // slot by GridDrop, proves this is a new drag even without a
                    // second press. Same-ID events can be delayed completions.
                    var id=GridDrop.reportedItem(click.drop);
                    if (ItemStack.isEmpty(lift.key())) return;
                    if (id==null || id.equals(lift.key().getItemId())) {
                        var key=dragKey(move.source(),move.from());
                        if (ItemStack.isEmpty(key) || !lift.key().isStackableWith(key)) return;
                    }
                }
                lifts.clear();
                drop(move.source(),move.from(),move.target(),move.to(),move.count(),move.right());
            }
        } else if (click.enter != null || click.exit != null) {
            String name = click.enter != null ? click.enter : click.exit;
            if (hoverButtons().contains(name)) hover(name, click.enter != null);
        } else if (click.grid != null) {
            if (TRACE_DROPS && clickModifierPrefix()!=null && direct && dropReports++<12)
                LOGGER.atInfo().log("Grid direct click current=%s",current);
            // Returning to the source can also emit SlotClicking. Never
            // quick-transfer or craft from a plain pickup or its release.
            if (clickModifierPrefix()!=null && !direct && !click.shift && !click.right && !click.middle
                    && pickups.contains("#"+click.grid) && hasSlot(click.grid,click.slot)
                    && !ItemStack.isEmpty(displayedStack(click.grid,click.slot))) {
                var key=acknowledged>=slotsSent ? dragKey(click.grid,click.slot) : ItemStack.EMPTY;
                lifts.put(click.grid,new Lift(click.slot,grids.get("#"+click.grid).section(),key));
                return;
            }
            // Like a drag between fixed slots, a click can race a cosmetic
            // progress update without racing a new image of the actual item.
            boolean confirmedSlot=current || acknowledged>=slotsSent && fixedClick(click.grid);
            if (targetClick(click.grid,click.slot,click.right,confirmedSlot)) return;
            if (previewGrids().contains(click.grid)) {
                if (current && click.slot >= 0 && (!click.middle || !previewMiddleClick(click.grid, click.slot))) {
                    previewClick(click.grid, click.slot, click.right, click.shift);
                }
            } else click(click.grid, click.slot, click.right, confirmedSlot);
        } else if (click.value != null) {
            if (click.button != null && textFields().contains(click.button)) {
                input(click.button, click.value);
            }
        } else if (click.button != null && (current || !requiresCurrentView(click.button))) {
            click(click.button);
        }
    }

    /** A click on a slot: moves up to {@code most} of what's in it from the player to the block, or the other way. */
    private void click(String grid, int index, boolean right, boolean current) {
        int most = right ? 1 : Integer.MAX_VALUE;
        List<Slot> slots = slots();
        boolean moved = false;
        if (grid.equals(STORAGE) || grid.equals(HOTBAR)) {
            ItemContainer carried = carried(grid);
            if (carried != null && index >= 0 && index < carried.getCapacity()) {
                var shownGrid = grids.get("#" + grid);
                var stack = carried.getItemStack((short) index);
                if (carriedClick(carried, (short) index, right, current && shownGrid != null && shownGrid.matches(index, stack))
                        || sampleClick(null, stack)) return;
                moved = putIn(slots, carried, (short) index, most);
            }
        } else {
            for (Slot slot : slots) {
                if (slot.grid.equals(grid)) {
                    if (sampleClick(slot, null)) {
                        return;
                    }
                    moved = Containers.move(slot.items, slot.slot, pockets(), most) > 0;
                }
            }
        }
        if (moved) inventoryChanged();
    }

    /** Puts what's in one of the player's slots in the first of the block's that has room; or, if none does, in place of what one has. */
    private static boolean putIn(List<Slot> slots, ItemContainer carried, short index, int most) {
        ItemStack stack = carried.getItemStack(index);
        if (ItemStack.isEmpty(stack)) {
            return false;
        }
        List<Slot> takers = slots.stream().filter(slot -> slot.takes.test(stack)).toList();
        for (Slot slot : takers) {
            if (Containers.move(carried, index, slot.items, slot.slot, most) > 0) {
                return true;
            }
        }
        for (Slot slot : takers) {
            if (most >= stack.getQuantity() && !ItemStack.isStackableWith(stack, slot.items.getItemStack(slot.slot))) {
                return Containers.swap(carried, index, slot.items, slot.slot);
            }
        }
        return false;
    }

    /** One of the containers that its player carries things in; null if they're gone. */
    @Nullable
    private ItemContainer carried(String grid) {
        Ref<EntityStore> player = playerRef.getReference();
        if (player == null || !player.isValid()) {
            return null;
        }
        ComponentType<EntityStore, ? extends InventoryComponent> type =
            grid.equals(HOTBAR) ? InventoryComponent.Hotbar.getComponentType() : InventoryComponent.Storage.getComponentType();
        InventoryComponent items = player.getStore().getComponent(player, type);
        return items == null ? null : items.getInventory();
    }

    /** Where what its player takes out of the block goes. */
    private ContainerPort pockets() {
        Ref<EntityStore> player = playerRef.getReference();
        return ContainerPort.of(InventoryComponent.getCombined(player.getStore(), player, InventoryComponent.STORAGE_HOTBAR_BACKPACK));
    }

    /** Shows what's in the block's slots, if it has any, and what its player carries. */
    private List<Slot> showSlots(View view) {
        List<Slot> slots = slots();
        for (Slot slot : slots) {
            view.slots("#" + slot.grid, List.of(stack(slot.items, slot.slot)));
        }
        if (!slots.isEmpty()) {
            showCarried(view, STORAGE, InventoryComponent.DEFAULT_STORAGE_CAPACITY);
            showCarried(view, HOTBAR, InventoryComponent.DEFAULT_HOTBAR_CAPACITY);
        }
        return slots;
    }

    private void showCarried(View view, String grid, int count) {
        ItemContainer carried = carried(grid);
        List<ItemStack> stacks = new ArrayList<>(count);
        for (short slot = 0; slot < count; slot++) {
            stacks.add(stack(carried, slot));
        }
        view.slots("#" + grid, stacks);
    }

    private static ItemStack stack(@Nullable ItemContainer items, short slot) {
        ItemStack stack = items == null || slot >= items.getCapacity() ? null : items.getItemStack(slot);
        return ItemStack.isEmpty(stack) ? ItemStack.EMPTY : stack;
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        if (OPEN.remove(this)) releaseView();
        super.onDismiss(ref, store);
    }

    /** Once a tick: does what's been clicked on the screens open in a world, and brings them up to date. */
    private static void tick(World world) {
        for (BlockScreen screen : OPEN) {
            if (screen.world != world) {
                continue;
            }
            screen.tickSafely();
        }
    }

    private void tickSafely() {
        try {
            tick();
        } catch (RuntimeException e) {
            LOGGER.atWarning().withCause(e).log("A screen failed, and closes: %s", layout);
            shut();
        }
    }

    private static final boolean TRACE_DROPS=BlockScreen.class.getResource("/TraceGridDrops")!=null;
    private int dropReports;
    private GridDrop lastDrop;

    private void tick() {
        lastDrop=null;
        boolean clicked = false;
        for (Incoming event = clicks.poll(); event != null && isOpen(); event = clicks.poll()) {
            click(Click.of(event.data), event.acknowledged,event.direct);
            clicked = true;
        }
        boolean direct=!dismissed && directClick();
        if (direct!=renderedDirect && stillViewing()) {
            renderedDirect=direct;
            // This update changes only the client gesture. Keep a click that
            // raced it eligible against the last confirmed contents.
            View input=new View(new UICommandBuilder());
            for (String element:pickups) input.pickup(element,!direct);
            showClickModifier(input,direct);
            if (input.changed) {
                sent++;
                sendUpdate(input.ui);
            }
        }
        boolean second = ++ticks % UPDATE_EVERY == 0;
        if (second || !dismissed && (clicked || confirmed.get() == sent)) {
            update(clicked, second || clicked);
        }
    }

    /**
     * Sends its player what has changed; unless {@code all}, only of what changes all the time. Sends
     * something, if nothing has, to {@code answer} a click: that lets the screen take the next.
     */
    private void update(boolean answer, boolean all) {
        if (!isOpen()) {
            shut();
            return;
        }
        View view = new View(new UICommandBuilder());
        if (!isThere()) {
            if (!canWaitForAccess()) {
                shut();
                return;
            }
            if (!suspended) {
                suspended=true;
                lifts.clear();
                for (var entry:grids.entrySet()) {
                    int id=entry.getValue().abandonDrags();
                    if (id!=0) view.ui.set(entry.getKey()+".InventorySectionId",id);
                }
                view.slotsChanged=view.changed=true;
            }
            showUnavailable(view);
        } else {
            if (suspended) {
                suspended=false;
                resumeAt=sent+1;
                view.slotsChanged=view.changed=true;
                accessRestored(view);
                all=true;
            }
            if (all) show(view);
            showLive(view);
            showSlots(view);
        }
        if (answer || view.changed) {
            if (view.slotsChanged) slotsSent=sent+1;
            contentSent=++sent;
            sendUpdate(view.ui);
        }
    }

    /** Closes it, unless its player already has, and may have another page open by now. */
    private void shut() {
        if (OPEN.remove(this)) releaseView();
        if (isOpen()) {
            close();
        }
    }

    /** An automated dismantler must leave a machine in place while its screen is in use. */
    public static boolean viewedAt(World world, int x, int y, int z) {
        for (var screen : OPEN) {
            if (screen.world == world && screen.x == x && screen.y == y && screen.z == z && screen.stillViewing()) return true;
        }
        return false;
    }

    /** World-thread check before committing a delayed action that originated on this page. */
    protected final boolean stillViewing() {
        return !dismissed && OPEN.contains(this) && isOpen();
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
    public final class View {
        private final UICommandBuilder ui;
        private boolean changed;
        private boolean slotsChanged;

        private View(UICommandBuilder ui) {
            this.ui = ui;
        }

        /** Set initial focus only when the page opens, without stealing focus during refreshes. */
        public void autoFocus(@Nonnull String element) {
            String property = element + ".AutoFocus";
            if (shown.putIfAbsent(property, true) == null) {
                ui.set(property, true);
                changed = true;
            }
        }

        /** Size a scrolling viewport and its children to the current page. */
        public void bounds(@Nonnull String element, int left, int top, int width, int height) {
            String property = element + ".Anchor";
            record Bounds(int left, int top, int width, int height) {}
            var next = new Bounds(left, top, width, height);
            if (next.equals(shown.put(property, next))) return;
            var anchor = new Anchor();
            anchor.setLeft(Value.of(left));
            anchor.setTop(Value.of(top));
            anchor.setWidth(Value.of(width));
            anchor.setHeight(Value.of(height));
            ui.setObject(property, anchor);
            changed = true;
        }

        /** Explicitly replace a text field after a user action. Unrelated refreshes keep typed input. */
        public void inputValue(@Nonnull String element, @Nonnull String value) {
            ui.set(element + ".Value", value);
            changed = true;
        }

        /** Rich label text. A stable value key lets frequently refreshed screens skip unchanged lines. */
        public void spans(@Nonnull String element, @Nonnull String key, @Nonnull com.hypixel.hytale.server.core.Message text) {
            String property = element + ".TextSpans";
            if (!key.equals(shown.put(property, key))) {
                ui.set(property, text);
                changed = true;
            }
        }

        /** A solid patch behind a control. Send only the colours which have changed. */
        public void background(@Nonnull String element, @Nonnull String colour) {
            String property = element + ".Background";
            if (!colour.equals(shown.put(property, colour))) {
                ui.setObject(property, new PatchStyle().setColor(Value.of(colour)));
                changed = true;
            }
        }

        /** A textured patch. Include its texture, region and tint in the stable key. */
        public void background(@Nonnull String element, @Nonnull String key, @Nonnull PatchStyle style) {
            String property = element + ".Background";
            if (!key.equals(shown.put(property, key))) {
                ui.setObject(property, style);
                changed = true;
            }
        }

        /** What a label says. */
        public void text(@Nonnull String element, @Nonnull String text) {
            String property = element + ".Text";
            if (!text.equals(shown.put(property, text))) {
                ui.set(property, text);
                changed = true;
            }
        }

        /** A button can have a short face and a description that follows the current action. */
        public void tooltip(@Nonnull String element, @Nonnull String description) {
            String property = element + ".TooltipText";
            if (!description.equals(shown.put(property, description))) {
                ui.set(property, description);
                changed = true;
            }
        }

        /** Most recent plain label, including changes made during this render. */
        public String label(@Nonnull String element) {
            return shown.get(element + ".Text") instanceof String value ? value : "";
        }

        /** For controls declared hidden whose visibility is managed by this view. */
        public boolean shown(@Nonnull String element) {
            return Boolean.TRUE.equals(shown.get(element + ".Visible"));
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

        /** Toggle a drag-capable grid between direct slot clicks and native pickup.
         * This only changes the input gesture. Drop handlers still check the source. */
        public void draggable(@Nonnull String element, boolean enabled) {
            if (clickModifierPrefix()!=null) {
                if (enabled) pickups.add(element);
                else pickups.remove(element);
                enabled&=!renderedDirect;
            }
            pickup(element,enabled);
        }

        private void pickup(String element,boolean enabled) {
            String property = element + ".AreItemsDraggable";
            if (!Boolean.valueOf(enabled).equals(shown.put(property, enabled))) {
                ui.set(property, enabled);
                slotsChanged = changed = true;
            }
        }

        /** What's in each slot of a grid: {@link ItemStack#EMPTY} in an empty one. */
        public void slots(@Nonnull String element, @Nonnull List<ItemStack> stacks) {
            ItemGridView grid = grids.computeIfAbsent(element, key -> new ItemGridView());
            ItemGridSlot[] slots = grid.update(stacks, playerRef.getLanguage(), playerRef.getUuid());
            // A same-looking replacement may change only server metadata.
            // Track it even when no new icons need to be sent.
            if (clickModifierPrefix()!=null) {
                String name=element.substring(1);
                int position=dragGrids().indexOf(name);
                if (position>=0) {
                    int section=grid.trackSection(position,i->dragKey(name,i));
                    if (section!=0) {
                        ui.set(element+".InventorySectionId",section);
                        slotsChanged=changed=true;
                    }
                }
            }
            if (slots != null) {
                ui.set(element + ".Slots", slots);
                slotsChanged = changed = true;
            }
        }
    }

    /**
     * A click, as the player's game tells of it: on a button, {"Button": "Reverse"}; or on a slot,
     * {"Grid": "Storage", "SlotIndex": 4, "PressedMouseButton": 1}.
     *
     * @param button the button, or null
     * @param grid the grid of slots, or null
     * @param slot which of the grid's slots, from 0; or -1
     * @param right whether it was with the right mouse button
     * @param middle whether it was with the middle mouse button
     * @param value the edited text for a field event, or null
     */
    private record Click(@Nullable String button, @Nullable String grid, int slot, boolean right, boolean middle, boolean shift, boolean control, @Nullable String value,
                         @Nullable String enter, @Nullable String exit, @Nullable BsonDocument drop) {
        static final String BUTTON = "Button";
        static final String ENTER = "Enter", EXIT = "Exit";
        static final String GRID = "Grid";
        static final String VALUE = "@Value";
        private static final String SLOT = "SlotIndex";
        private static final String MOUSE_BUTTON = "PressedMouseButton";
        private static final int RIGHT = 3;

        static Click of(String data) {
            BsonDocument json = BsonDocument.parse(data);
            return new Click(text(json, BUTTON), text(json, GRID), number(json, SLOT),
                number(json, MOUSE_BUTTON) == RIGHT, number(json, MOUSE_BUTTON) == 2,
                held(json,"ShiftHeld"), held(json,"CtrlHeld") || held(json,"ControlHeld") || held(json,"Ctrl"), text(json, VALUE), text(json, ENTER), text(json, EXIT),
                json.containsKey(GridDrop.TARGET) ? json : null);
        }

        @Nullable
        private static String text(BsonDocument json, String key) {
            BsonValue value = json.get(key);
            return value != null && value.isString() ? value.asString().getValue() : null;
        }

        private static boolean held(BsonDocument json,String key) {
            BsonValue value = json.get(key);
            return value != null && (value.isBoolean() ? value.asBoolean().getValue()
                : "true".equalsIgnoreCase(text(json, key)) || number(json, key) == 1);
        }

        private static int number(BsonDocument json, String key) {
            BsonValue value = json.get(key);
            if (value != null && value.isNumber()) {
                return value.asNumber().intValue();
            }
            String text = text(json, key);
            return text != null && text.matches("\\d{1,4}") ? Integer.parseInt(text) : -1;
        }
    }
}
