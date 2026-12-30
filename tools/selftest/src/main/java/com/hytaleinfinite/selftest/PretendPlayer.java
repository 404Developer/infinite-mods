package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockRotation;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.BlockUpdate;
import com.hypixel.hytale.protocol.ComponentUpdate;
import com.hypixel.hytale.protocol.ComponentUpdateType;
import com.hypixel.hytale.protocol.EntityUpdate;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.ItemUpdate;
import com.hypixel.hytale.protocol.ModelUpdate;
import com.hypixel.hytale.protocol.NetworkChannel;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.ProtocolSettings;
import com.hypixel.hytale.protocol.StringParamValue;
import com.hypixel.hytale.protocol.TeleportAck;
import com.hypixel.hytale.protocol.TransformUpdate;
import com.hypixel.hytale.protocol.io.ChannelConnection;
import com.hypixel.hytale.protocol.io.ConnectionHandler;
import com.hypixel.hytale.protocol.io.PacketStatsRecorder;
import com.hypixel.hytale.protocol.packets.entities.ChangeVelocity;
import com.hypixel.hytale.protocol.packets.entities.EntityUpdates;
import com.hypixel.hytale.protocol.packets.interaction.SyncInteractionChains;
import com.hypixel.hytale.protocol.packets.interface_.CustomHud;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBinding;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.ServerMessage;
import com.hypixel.hytale.protocol.packets.player.ClientMovement;
import com.hypixel.hytale.protocol.packets.player.ClientReady;
import com.hypixel.hytale.protocol.packets.player.ClientTeleport;
import com.hypixel.hytale.protocol.packets.player.JoinWorld;
import com.hypixel.hytale.protocol.packets.world.CancelParticleSystems;
import com.hypixel.hytale.protocol.packets.player.ShowTriggerVolumePastePrefabPreview;
import com.hypixel.hytale.protocol.packets.player.HideTriggerVolumePastePrefabPreview;
import com.hypixel.hytale.protocol.packets.world.SpawnParticleSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.auth.PlayerAuthentication;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.PageManager;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.io.ProtocolVersion;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.interaction.BlockPlaceUtils;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.bson.BsonValue;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * A player who isn't there, to check what players see and what comes of what they do. They join as
 * any player does, but their connection leads nowhere: this does what their game would, at the
 * other end.
 */
final class PretendPlayer {
    /** Stable identities for the main visitor and optional simultaneous operators. */
    private final UUID id;

    PretendPlayer() { this(1); }
    PretendPlayer(int number) { id = new UUID(0, number); }

    /** Give one fixture item to the native placer, preserving the operator's previous hand. */
    boolean place(ItemStack stock, Vector3i at, RotationTuple turn) {
        return place(ref(), stock, at, turn);
    }

    static boolean place(PlayerRef user, ItemStack stock, Vector3i at, RotationTuple turn) {
        var actor = user.getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        // Some fixtures use a temporary builder without a session. Supply just the
        // inventory and entity identity the native transaction needs.
        boolean offline = bar == null;
        if (offline) {
            bar = new InventoryComponent.Hotbar(new SimpleItemContainer((short) 1), (byte) 0);
            store.addComponent(actor, InventoryComponent.Hotbar.getComponentType(), bar);
            store.addComponent(actor, UUIDComponent.getComponentType(), new UUIDComponent(user.getUuid()));
        }
        if (bar.getActiveSlot() < 0) bar.setActiveSlot((byte) 0, actor, store);
        var slot = bar.getActiveSlot();
        var hand = bar.getInventory();
        var before = hand.getItemStack(slot);
        try {
            hand.setItemStackForSlot(slot, stock, false);
            var player = store.getComponent(actor, Player.getComponentType());
            boolean creative = player != null && player.getGameMode() == GameMode.Creative;
            return placeHeld(actor, at, turn)
                && (creative ? stock.equals(hand.getItemStack(slot)) : ItemStack.isEmpty(hand.getItemStack(slot)));
        } finally {
            if (offline) {
                store.removeComponent(actor, UUIDComponent.getComponentType());
                store.removeComponent(actor, InventoryComponent.Hotbar.getComponentType());
            } else if (ItemStack.isEmpty(before)) hand.removeItemStackFromSlot(slot);
            else hand.setItemStackForSlot(slot, before, false);
        }
    }

    static boolean placeHeld(Ref<EntityStore> actor, Vector3i at, RotationTuple turn) {
        var world = actor.getStore().getExternalData().getWorld();
        var bar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var stock = bar.getActiveItem();
        var rotation = new BlockRotation(turn.yaw().toPacket(), turn.pitch().toPacket(), turn.roll().toPacket());
        return BlockPlaceUtils.placeBlock(actor, stock, stock.getBlockKey(), bar.getInventory(), new Vector3i(0, 1, 0),
            new Vector3i(at), rotation, bar.getActiveSlot(), true, Blocks.sectionRef(world, at.x, at.y, at.z),
            world.getChunkStore().getStore(), actor.getStore(), false, false, false);
    }

    /** How far they see, in chunks: not far, so that little of the world is loaded for them. */
    private static final int VIEW = 2;

    private final ChannelConnection connection = (ChannelConnection) Proxy.newProxyInstance(
        PretendPlayer.class.getClassLoader(), new Class<?>[] {ChannelConnection.class}, this::answer);
    /** What takes what they send. */
    private volatile ConnectionHandler game;
    private volatile boolean invited;
    volatile ShowTriggerVolumePastePrefabPreview blueprint;
    volatile com.hypixel.hytale.protocol.packets.player.DisplayDebug surveyOutline;
    final java.util.List<com.hypixel.hytale.protocol.packets.player.DisplayDebug> fieldOutlines =
        new java.util.concurrent.CopyOnWriteArrayList<>();
    final AtomicInteger projections = new AtomicInteger();
    private boolean readyToJoin;
    private boolean readyToPlay;

    /** What they see of the parts that come and go on the page they have open. */
    private final Set<String> seen = ConcurrentHashMap.newKeySet();
    final Set<String> layouts = ConcurrentHashMap.newKeySet();

    private void rememberLayouts(CustomUICommand[] commands) {
        if (commands == null) return;
        for (var command : commands) {
            if (command.text != null && command.text.endsWith(".ui")) layouts.add(command.text);
        }
    }
    /** What they see in each grid of slots on it, and read on each label. */
    private final Map<String, List<String>> slots = new ConcurrentHashMap<>();
    private final Map<String, String> texts = new ConcurrentHashMap<>();
    private final AtomicInteger pages = new AtomicInteger();
    final Map<String, String> compass = new ConcurrentHashMap<>();
    final Map<String, BsonDocument> compassMarks = new ConcurrentHashMap<>();
    final Map<String, String> captions = new ConcurrentHashMap<>();
    final Map<String, String> cab = new ConcurrentHashMap<>();
    final Map<String, String> instruments = new ConcurrentHashMap<>();
    final Map<String, BsonDocument> instrumentStyle = new ConcurrentHashMap<>();
    final Map<String, String> tools = new ConcurrentHashMap<>();
    final Map<Integer, com.hypixel.hytale.protocol.FluidFX> fluids = new ConcurrentHashMap<>();
    final AtomicInteger instrumentUpdates = new AtomicInteger();
    /** Effects they've seen, each as its name and where it was, and what they've been told. */
    private final List<String> particles = new CopyOnWriteArrayList<>();
    /** Those of them that haven't been taken away, though they may have faded since. */
    private final Set<String> left = ConcurrentHashMap.newKeySet();
    private final List<String> messages = new CopyOnWriteArrayList<>();
    /** How their game's been told to speed them up: by so much more, each time. */
    final List<Integer> primaryActions = new CopyOnWriteArrayList<>();
    private final List<Vector3d> pushes = new CopyOnWriteArrayList<>();
    /** How their game's been told to move them: at just so much, each time. */
    private final List<Vector3d> moves = new CopyOnWriteArrayList<>();
    /** Items they see in the world, and where each is, by the game's number for it. */
    final List<String> progressNotices = new CopyOnWriteArrayList<>();
    final List<String> orderNotices = new CopyOnWriteArrayList<>();
    private final List<String> milestones = new CopyOnWriteArrayList<>();
    List<String> milestones() { return milestones; }

    private final Map<Integer, ItemUpdate> items = new ConcurrentHashMap<>();
    private final Map<Integer, BlockUpdate> models = new ConcurrentHashMap<>();
    private final Map<Integer, ModelUpdate> actors = new ConcurrentHashMap<>();

    @Nullable
    BlockUpdate model(int id) { return models.get(id); }
    ModelUpdate actor(int id) { return actors.get(id); }

    @Nullable
    ItemUpdate item(int number) {
        return items.get(number);
    }

    @Nullable
    Position position(int number) {
        return places.get(number);
    }
    private final Map<Integer, Position> places = new ConcurrentHashMap<>();
    private boolean keepsUp;
    private int confirmed;

    private PacketFilter outbound;

    /** A later session for the same UUID must be the only one acknowledging its packets. */
    void disconnect() {
        PacketAdapters.deregisterOutbound(outbound);
        Universe.get().removePlayer(ref());
    }

    void join() {
        outbound = PacketAdapters.registerOutbound((PlayerPacketWatcher) (player, packet) -> {
            if (player.getUuid().equals(id)) {
                receive(packet);
            }
        });
        Universe.get().addPlayer(connection, I18nModule.DEFAULT_LANGUAGE, new ProtocolVersion(ProtocolSettings.PROTOCOL_CRC),
            new PlayerAuthentication(id, id.getLeastSignificantBits() == 1 ? "Nobody" : "Nobody" + id.getLeastSignificantBits()), VIEW);
    }

    /** Whether they've joined: ask each tick, as that tells the game when they're ready to. */
    boolean hasJoined() {
        PlayerRef player = ref();
        boolean joined = player != null && player.getReference() != null && player.getReference().isValid();
        if (invited && !readyToJoin) {
            readyToJoin = true;
            game.handle(new ClientReady(true, false));
        }
        if (joined && !readyToPlay) {
            readyToPlay = true;
            game.handle(new ClientReady(true, true));
        }
        return joined;
    }

    void nextWorld() {
        invited = readyToJoin = readyToPlay = false;
    }

    boolean arrived(UUID world) {
        if (invited && !readyToJoin) {
            readyToJoin = true;
            game.handle(new ClientReady(true, false));
        }
        var player = ref();
        if (player == null || !world.equals(player.getWorldUuid()) || player.getReference() == null) return false;
        if (!readyToPlay) {
            readyToPlay = true;
            game.handle(new ClientReady(true, true));
        }
        return true;
    }

    /** Stands them somewhere. */
    void stand(double x, double y, double z) {
        Ref<EntityStore> entity = ref().getReference();
        entity.getStore().getComponent(entity, TransformComponent.getComponentType()).teleportPosition(new Vector3d(x, y, z));
    }

    /** The game teleports them, and their own game confirms it. */
    void jump(double x, double y, double z) {
        Ref<EntityStore> entity = ref().getReference();
        entity.getStore().putComponent(entity, Teleport.getComponentType(), Teleport.createForPlayer(new Vector3d(x, y, z), new Rotation3f()));
    }

    @Nullable
    PlayerRef ref() {
        return Universe.get().getPlayer(id);
    }

    // --- pages --------------------------------------------------------------------------------

    void open(CustomUIPage page) {
        Ref<EntityStore> entity = ref().getReference();
        Store<EntityStore> store = entity.getStore();
        pageManager().openCustomPage(entity, store, page);
    }

    /** Whether they have a page open, as far as the game knows. */
    boolean hasPage() {
        return pageManager().getCustomPage() != null;
    }

    private PageManager pageManager() {
        Ref<EntityStore> entity = ref().getReference();
        return entity.getStore().getComponent(entity, Player.getComponentType()).getPageManager();
    }

    /** What they see of the parts that come and go on the page they have open. */
    Set<String> seen() {
        return seen;
    }

    /** What they see in each slot of a grid on it: how many of what, like "5 Ingredient_Stick", or "" in an empty one. */
    List<String> slots(String grid) {
        return slots.getOrDefault("#" + grid, List.of());
    }

    /** What they read on a label on it. */
    String text(String label) {
        return texts.getOrDefault("#" + label, "");
    }

    /** The effects they've seen: the name of each, and where it was. */
    List<String> particles() {
        return particles;
    }

    void forgetParticles() {
        particles.clear();
        left.clear();
    }

    /** As {@link #particles}; but for those that have been taken away since. */
    Set<String> particlesLeft() {
        return left;
    }

    Set<Integer> displayNumbers(String item) {
        var result = new java.util.HashSet<Integer>();
        int block = com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getIndexOrDefault(item, -1);
        models.forEach((number, seen) -> {
            if (block > 0 && seen.blockId == block && places.containsKey(number)) result.add(number);
        });
        actors.forEach((number, seen) -> {
            if (seen.model != null && item.equals(seen.model.assetId) && places.containsKey(number)) result.add(number);
        });
        items.forEach((number, seen) -> {
            if (seen.item != null && seen.item.overrideDroppedItemAnimation && item.equals(seen.item.itemId)
                    && places.containsKey(number)) result.add(number);
        });
        return result;
    }

    /** The items they see in the world near a point that lie still there, and how high each is. */
    Map<Double, String> stills(double x, double z) {
        Map<Double, String> stills = new TreeMap<>();
        items.forEach((number, seen) -> {
            Position at = places.get(number);
            if (at != null && seen.item != null && seen.item.overrideDroppedItemAnimation && Math.abs(at.x - x) < 0.1 && Math.abs(at.z - z) < 0.1) {
                stills.put(at.y, seen.item.itemId);
            }
        });
        return stills;
    }

    /** What they've been told: the name of each message, and what's filled in to it. */
    List<String> messages() {
        return messages;
    }

    void forgetMessages() {
        messages.clear();
    }

    /** How their game's been told to speed them up, each time it was: by so much more, in blocks a second. */
    List<Vector3d> pushes() {
        return pushes;
    }

    /** How their game's been told to move them, each time: at just so much, in blocks a second. */
    List<Vector3d> moves() {
        return moves;
    }

    void forgetMoves() {
        moves.clear();
    }

    void forgetPushes() {
        pushes.clear();
    }

    /** How many times they've been sent a page, or what's new on one. */
    int pagesSent() {
        return pages.get();
    }

    /** Whether their game confirms all it's sent of a page, as it's sent it; if not, it's behind. */
    void keepUp(boolean keepsUp) {
        this.keepsUp = keepsUp;
        if (keepsUp) {
            confirm();
        }
    }

    private void confirm() {
        while (confirmed < pages.get()) {
            confirmed++;
            game.handle(new CustomPageEvent(CustomPageEventType.Acknowledge, null));
        }
    }

    /** Exercise a wheel request at the hotbar interaction boundary. */
    boolean requestHotbar(int previous, int slot) {
        var actor = ref().getReference();
        var request = new com.hypixel.hytale.server.core.event.events.ecs.InventoryActiveSlotRequestEvent(
            com.hypixel.hytale.server.core.inventory.InventoryComponent.HOTBAR_SECTION_ID, previous, (byte) slot, false);
        actor.getStore().invoke(actor, request);
        return request.isCancelled();
    }

    void input(String action, com.hypixel.hytale.protocol.InputActionTrigger trigger) {
        game.handle(new com.hypixel.hytale.protocol.packets.player.ClientInputAction(action, trigger));
    }

    void type(String field, String value) {
        var edit = new BsonDocument("Button", new BsonString(field)).append("@Value", new BsonString(value));
        game.handle(new CustomPageEvent(CustomPageEventType.Data, edit.toJson()));
    }

    void hover(String button, boolean entered) {
        var edit = new BsonDocument(entered ? "Enter" : "Exit", new BsonString(button));
        game.handle(new CustomPageEvent(CustomPageEventType.Data, edit.toJson()));
    }

    void click(String button) {
        game.handle(new CustomPageEvent(CustomPageEventType.Data, "{\"Button\":\"" + button + "\"}"));
    }

    private volatile CustomUIEventBinding[] pageBindings;
    private final Map<Integer,Integer> sections = new ConcurrentHashMap<>();

    // The UI declares the first section of each grid. Later updates can
    // replace it. Capture the actual wire value before simulating a long drag.
    int dragSection(int initial) { return sections.getOrDefault(initial,initial); }

    // Exercise the destination binding actually emitted by the page. A named
    // grid alone cannot tell the test whether the client subscribed to Dropped.
    boolean release(int section,int from,String target,int to,String item,int quantity) {
        return releaseCaptured(dragSection(section),from,target,to,item,quantity);
    }

    boolean releaseCaptured(int section,int from,String target,int to,String item,int quantity) {
        var bindings=pageBindings;
        if (bindings==null) return false;
        for (var binding:bindings) {
            if (binding.type!=CustomUIEventBindingType.Dropped || !("#"+target).equals(binding.selector)) continue;
            var event=BsonDocument.parse(binding.data)
                .append("SlotIndex",new org.bson.BsonInt32(to))
                .append("SourceInventorySectionId",new org.bson.BsonInt32(section))
                .append("SourceItemGridIndex",new org.bson.BsonInt32(from))
                .append("SourceSlotId",new org.bson.BsonInt32(-1))
                .append("ItemStackId",new BsonString(item))
                .append("ItemStackQuantity",new org.bson.BsonInt32(quantity))
                .append("PressedMouseButton",new org.bson.BsonInt32(1));
            game.handle(new CustomPageEvent(CustomPageEventType.Data,event.toJson()));
            return true;
        }
        return false;
    }

    // A right drag reports the destination on SlotClickReleaseWhileDragging.
    boolean rightRelease(int section,int from,String target,int to,String item) {
        if (pageBindings==null) return false;
        for (var binding:pageBindings) {
            if (binding.type!=CustomUIEventBindingType.SlotClickReleaseWhileDragging
                    || !("#"+target).equals(binding.selector)) continue;
            var event=BsonDocument.parse(binding.data)
                .append("SlotIndex",new org.bson.BsonInt32(to))
                .append("DragSourceInventorySectionId",new org.bson.BsonInt32(dragSection(section)))
                .append("DragSourceItemGridIndex",new org.bson.BsonInt32(from))
                .append("DragSourceSlotId",new org.bson.BsonInt32(from))
                .append("DragItemStackId",new BsonString(item))
                .append("DragPressedMouseButton",new org.bson.BsonInt32(3));
            game.handle(new CustomPageEvent(CustomPageEventType.Data,event.toJson()));
            return true;
        }
        return false;
    }

    void drag(int section,int from,String target,int to,String item,boolean one) {
        drag(section,from,target,to,item,one,0);
    }

    void drag(int section,int from,String target,int to,String item,boolean one,int quantity) {
        dragCaptured(dragSection(section),from,target,to,item,one,quantity);
    }

    void dragCaptured(int section,int from,String target,int to,String item,boolean one,int quantity) {
        var event=new BsonDocument("DropGrid",new BsonString(target))
            .append("SlotIndex",new org.bson.BsonInt32(to))
            .append("DragSourceInventorySectionId",new org.bson.BsonInt32(section))
            .append("DragSourceSlotId",new org.bson.BsonInt32(from))
            .append("DragItemStackId",new BsonString(item))
            .append("DragPressedMouseButton",new org.bson.BsonInt32(one ? 3 : 1));
        if (quantity>0) event.append("DragItemStackQuantity",new org.bson.BsonInt32(quantity));
        game.handle(new CustomPageEvent(CustomPageEventType.Data,event.toJson()));
    }

    void middleClick(String grid, int slot) {
        game.handle(new CustomPageEvent(CustomPageEventType.Data,
            "{\"Grid\":\"" + grid + "\",\"SlotIndex\":" + slot + ",\"PressedMouseButton\":2}"));
    }

    void shiftClick(String grid, int slot, boolean right) {
        game.handle(new CustomPageEvent(CustomPageEventType.Data,
            "{\"Grid\":\"" + grid + "\",\"SlotIndex\":" + slot + ",\"ShiftHeld\":true,\"PressedMouseButton\":" + (right ? 3 : 1) + "}"));
    }

    /** Simulate a physical modifier through the same packet watcher as the client. */
    void control(boolean right,com.hypixel.hytale.protocol.InputActionTrigger trigger) {
        var event=new com.hypixel.hytale.protocol.packets.player.ClientInputAction(
            right ? "Lattice_Select_RCtrl" : "Lattice_Select_LCtrl",trigger);
        PacketAdapters.__handleInbound(ref().getPacketHandler(),event);
    }

    // Standalone workshops use this player without the Lattice jar. Both pages are final,
    // so checking their names preserves the exact match without loading an optional class.
    private static final Set<String> LATTICE_DRAG_PAGES = Set.of(
        "com.hytaleinfinite.lattice.Console", "com.hytaleinfinite.lattice.NetworkTool");

    /** The direct action on a slot. Lattice drag sources use Ctrl for a direct left click. */
    void click(String grid, int slot, boolean right) {
        var actor=ref().getReference();
        var page=actor.getStore().getComponent(actor,com.hypixel.hytale.server.core.entity.entities.Player.getComponentType()).getPageManager().getCustomPage();
        boolean ctrl=!right && page!=null && LATTICE_DRAG_PAGES.contains(page.getClass().getName())
                && "true".equals(text(grid+".AreItemsDraggable"));
        if (ctrl) control(false,com.hypixel.hytale.protocol.InputActionTrigger.Started);
        try { plainClick(grid,slot,right); }
        finally { if (ctrl) control(false,com.hypixel.hytale.protocol.InputActionTrigger.Completed); }
    }

    void plainClick(String grid, int slot, boolean right) {
        game.handle(new CustomPageEvent(CustomPageEventType.Data,
            "{\"Grid\":\"" + grid + "\",\"SlotIndex\":" + slot + ",\"PressedMouseButton\":" + (right ? 3 : 1) + "}"));
    }

    /** They close the page, with the Escape key. */
    void dismiss() {
        game.handle(new CustomPageEvent(CustomPageEventType.Dismiss, null));
    }

    private volatile java.util.function.Consumer<Packet> packetObserver;
    void observePackets(java.util.function.Consumer<Packet> observer) { packetObserver = observer; }

    private void receive(Packet packet) {
        var observer = packetObserver;
        if (observer != null) observer.accept(packet);
        if (packet instanceof com.hypixel.hytale.protocol.packets.assets.UpdateFluidFX update
                && update.type == com.hypixel.hytale.protocol.UpdateType.AddOrUpdate && update.fluidFX != null) {
            fluids.putAll(update.fluidFX);
        } else if (packet instanceof JoinWorld) {
            invited = true;
        } else if (packet instanceof ClientTeleport arrival) {
            // Confirm the server's destination so the visitor finishes joining the world.
            ClientMovement arrived = new ClientMovement();
            arrived.teleportAck = new TeleportAck(arrival.teleportId);
            arrived.absolutePosition = arrival.modelTransform.position;
            game.handle(arrived);
        } else if (packet instanceof CustomHud hud && ("Infinite_Kinetic_Instruments".equals(hud.hudId)
            || "Infinite_Lattice_Compass".equals(hud.hudId)
            || "Infinite_Kinetic_Tools".equals(hud.hudId)
            || "Infinite_Kinetic_Captions".equals(hud.hudId)
            || "Infinite_Kinetic_Cab".equals(hud.hudId))) {
            rememberLayouts(hud.commands);
            var readings = switch (hud.hudId) {
                case "Infinite_Lattice_Compass" -> compass;
                case "Infinite_Kinetic_Cab" -> cab;
                case "Infinite_Kinetic_Tools" -> tools;
                case "Infinite_Kinetic_Captions" -> captions;
                default -> instruments;
            };
            if (hud.clear) {
                readings.clear();
                if (readings == instruments) instrumentStyle.clear();
                if (readings == compass) compassMarks.clear();
            }
            if (hud.commands != null) {
                for (var command : hud.commands) {
                    if (readings == compass && command.selector != null && command.data != null && command.selector.endsWith(".Anchor")) {
                        var data = BsonDocument.parse(command.data).get("0");
                        if (data != null && data.isDocument()) compassMarks.put(command.selector, data.asDocument());
                    }
                    if (readings == instruments && command.selector != null && command.data != null
                            && (command.selector.endsWith(".Anchor") || command.selector.endsWith(".Background"))) {
                        var data = BsonDocument.parse(command.data).get("0");
                        if (data != null && data.isDocument()) instrumentStyle.put(command.selector, data.asDocument());
                    }
                    if (command.selector != null && command.data != null && command.selector.endsWith(".Text")) {
                        var value = BsonDocument.parse(command.data).getString("0").getValue();
                        readings.put(command.selector.substring(1, command.selector.indexOf('.')), value);
                    }
                }
            }
            if (readings == instruments) instrumentUpdates.incrementAndGet();
        } else if (packet instanceof CustomPage page) {
            rememberLayouts(page.commands);
            if (page.isInitial) {
                pageBindings=page.eventBindings;
                sections.clear();
                seen.clear();
                slots.clear();
                texts.clear();
            }
            see(page.commands, seen);
            read(page.commands);
            pages.incrementAndGet();
            if (keepsUp) {
                confirm();
            }
        } else if (packet instanceof com.hypixel.hytale.protocol.packets.player.DisplayDebug outline
                && outline.shape == com.hypixel.hytale.protocol.DebugShape.Cube
                && outline.flags == com.hypixel.hytale.server.core.modules.debug.DebugUtils.FLAG_NO_SOLID
                && outline.matrix != null && outline.matrix.length == 16) {
            if (outline.color.y() > .8f) surveyOutline = outline;
            if (outline.time == 12) fieldOutlines.add(outline);
        } else if (packet instanceof ShowTriggerVolumePastePrefabPreview model) {
            blueprint = model;
            projections.incrementAndGet();
        } else if (packet instanceof HideTriggerVolumePastePrefabPreview) {
            blueprint = null;
        } else if (packet instanceof SpawnParticleSystem effect && effect.position != null) {
            String seen = effect.particleSystemId + " " + effect.position.x + " " + effect.position.y + " " + effect.position.z;
            particles.add(seen);
            left.add(seen);
        } else if (packet instanceof CancelParticleSystems cancel) {
            left.removeIf(seen -> {
                String[] words = seen.split(" ");
                double x = Double.parseDouble(words[1]);
                double y = Double.parseDouble(words[2]);
                double z = Double.parseDouble(words[3]);
                return cancel.instant && List.of(cancel.particleSystemIds).contains(words[0])
                    && x >= cancel.regionMin.x && x <= cancel.regionMax.x
                    && y >= cancel.regionMin.y && y <= cancel.regionMax.y
                    && z >= cancel.regionMin.z && z <= cancel.regionMax.z;
            });
        } else if (packet instanceof com.hypixel.hytale.protocol.packets.interface_.Notification note
                && note.message != null && "Lattice milestone".equals(note.message.rawText)) {
            progressNotices.add(note.secondaryMessage == null ? "" : note.secondaryMessage.messageId);
        } else if (packet instanceof com.hypixel.hytale.protocol.packets.interface_.Notification note
                && note.message != null && "Lattice order complete".equals(note.message.rawText)) {
            orderNotices.add(note.secondaryMessage == null ? "" : note.secondaryMessage.rawText);
        } else if (packet instanceof com.hypixel.hytale.protocol.packets.interface_.Notification note
                && note.message != null && "Workshop milestone".equals(note.message.rawText)) {
            milestones.add(note.secondaryMessage == null ? "" : note.secondaryMessage.rawText);
        } else if (packet instanceof EntityUpdates entities) {
            for (EntityUpdate entity : entities.updates == null ? new EntityUpdate[0] : entities.updates) {
                if (entity.removed != null) for (var remove : entity.removed) {
                    if (remove == ComponentUpdateType.Item) items.remove(entity.networkId);
                    if (remove == ComponentUpdateType.Block) models.remove(entity.networkId);
                    if (remove == ComponentUpdateType.Model) actors.remove(entity.networkId);
                }
                for (ComponentUpdate update : entity.updates == null ? new ComponentUpdate[0] : entity.updates) {
                    if (update instanceof BlockUpdate model) {
                        models.put(entity.networkId, model);
                    } else if (update instanceof ModelUpdate actor) {
                        actors.put(entity.networkId, actor);
                    } else if (update instanceof ItemUpdate item) {
                        items.put(entity.networkId, item);
                    } else if (update instanceof TransformUpdate place && place.transform.position != null) {
                        places.put(entity.networkId, place.transform.position);
                    }
                }
            }
            for (int number : entities.removed == null ? new int[0] : entities.removed) {
                models.remove(number);
                actors.remove(number);
                items.remove(number);
                places.remove(number);
            }
        } else if (packet instanceof SyncInteractionChains chains && chains.updates != null) {
            for (var update : chains.updates) {
                if (update != null && update.initial && update.interactionType == com.hypixel.hytale.protocol.InteractionType.Primary) {
                    primaryActions.add(update.overrideRootInteraction);
                }
            }
        } else if (packet instanceof ChangeVelocity push && push.changeType == ChangeVelocityType.Add) {
            pushes.add(new Vector3d(push.x, push.y, push.z));
        } else if (packet instanceof ChangeVelocity move && move.changeType == ChangeVelocityType.Set) {
            moves.add(new Vector3d(move.x, move.y, move.z));
        } else if (packet instanceof ServerMessage told && told.message != null) {
            Map<String, String> filledIn = new TreeMap<>();
            if (told.message.params != null) {
                told.message.params.forEach((name, value) -> filledIn.put(name, value instanceof StringParamValue text ? text.value : String.valueOf(value)));
            }
            messages.add(told.message.rawText != null ? told.message.rawText
                : told.message.messageId + (filledIn.isEmpty() ? "" : " " + filledIn));
        }
    }

    /** Notes which parts of a page some commands show, and which they hide. */
    static void see(CustomUICommand[] commands, Set<String> seen) {
        for (CustomUICommand command : commands) {
            if (command.selector == null || !command.selector.endsWith(".Visible")) {
                continue;
            }
            String part = command.selector.substring(0, command.selector.lastIndexOf('.'));
            if (command.data.contains("true")) {
                seen.add(part);
            } else {
                seen.remove(part);
            }
        }
    }

    private void read(CustomUICommand[] commands) {
        for (CustomUICommand command : commands) {
            if (command.selector == null || command.data == null) {
                continue;
            }
            int dot = command.selector.lastIndexOf('.');
            String part = dot < 0 ? command.selector : command.selector.substring(0, dot);
            BsonValue value = BsonDocument.parse(command.data).get("0");
            if (command.selector.endsWith(".AutoFocus") || command.selector.endsWith(".AreItemsDraggable")) {
                texts.put(command.selector,Boolean.toString(value.asBoolean().getValue()));
            } else if (command.selector.endsWith(".InventorySectionId")) {
                int section=value.asNumber().intValue();
                sections.put(100+section%100,section);
                texts.put(command.selector,Integer.toString(section));
            } else if (command.selector.endsWith(".Slots")) {
                slots.put(part, value.asArray().stream().map(slot -> stack(slot.asDocument())).toList());
            } else if (command.selector.endsWith(".Text") || command.selector.endsWith(".Value") && value.isString()) {
                texts.put(part, value.asString().getValue());
            }
        }
    }

    private static String stack(BsonDocument slot) {
        BsonValue stack = slot.get("ItemStack");
        if (stack == null || !stack.isDocument()) {
            return "";
        }
        BsonDocument item = stack.asDocument();
        return item.getNumber("Quantity").intValue() + " " + item.getString("Id").getValue();
    }

    // --- the connection -----------------------------------------------------------------------

    private Object answer(Object proxy, Method method, Object[] args) {
        switch (method.getName()) {
            case "setChannelHandler" -> game = (ConnectionHandler) args[0];
            case "setupAuxiliaryChannels" -> {
                @SuppressWarnings("unchecked")
                BiConsumer<NetworkChannel, ChannelConnection> set = (BiConsumer<NetworkChannel, ChannelConnection>) args[1];
                for (NetworkChannel channel : NetworkChannel.VALUES) {
                    set.accept(channel, (ChannelConnection) proxy);
                }
                return CompletableFuture.completedFuture(null);
            }
            case "execute" -> ((Runnable) args[0]).run();
            case "getPacketStatsRecorder" -> {
                return PacketStatsRecorder.NOOP;
            }
            case "remoteAddress" -> {
                return new InetSocketAddress(InetAddress.getLoopbackAddress(), 1);
            }
            case "formatRemoteAddress", "toString" -> {
                return "nowhere";
            }
            case "equals" -> {
                return proxy == args[0];
            }
            case "hashCode" -> {
                return System.identityHashCode(proxy);
            }
            default -> {
                return method.getReturnType() == boolean.class ? true : null;
            }
        }
        return null;
    }
}
