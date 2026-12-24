package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.PassengerMount;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Only a collision can open a gate. Each entrance serves its own realm unless both ends opt into a local route. */
public final class FieldRift implements Component<ChunkStore> {
    static final String ID = "CircuitryFieldRift";
    private static final long NONE = Long.MIN_VALUE;
    public static final BuilderCodec<FieldRift> CODEC = BuilderCodec.builder(FieldRift.class, FieldRift::new)
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (r, v) -> r.owner = v, r -> r.owner).add()
        .append(new KeyedCodec<>("Astral", Codec.BOOLEAN), (r, v) -> r.astral = v, r -> r.astral).add()
        .append(new KeyedCodec<>("Partner", Codec.LONG), (r, v) -> r.partner = v, r -> r.partner).add()
        .append(new KeyedCodec<>("Local", Codec.BOOLEAN), (r, v) -> r.local = v, r -> r.local).add()
        .append(new KeyedCodec<>("Delivery", Delivery.CODEC), (r, v) -> r.delivery = v, r -> r.delivery).add()
        .append(new KeyedCodec<>("Collapsed", Codec.BOOLEAN), (r, v) -> r.collapsed = v, r -> r.collapsed).add()
        .append(new KeyedCodec<>("Extended", Codec.BOOLEAN), (r, v) -> r.extended = v, FieldRift::extended).add()
        .append(new KeyedCodec<>("Contact", RiftContact.CODEC), (r, v) -> r.contact = v, r -> r.contact).add()
        .append(new KeyedCodec<>("UnattendedPulls", Codec.UUID_STRING), (r, v) -> r.pullRun = v, FieldRift::savedRun).add()
        .append(new KeyedCodec<>("Growth", Codec.INTEGER), (r, v) -> r.growth = Math.max(0, v), r -> r.growth).add()
        .append(new KeyedCodec<>("Delay", Codec.INTEGER), (r, v) -> r.delay = Math.max(v, 0), r -> r.delay).add()
        .append(new KeyedCodec<>("Pull", Codec.LONG), (r, v) -> r.pull = v, r -> r.pull).add()
        .append(new KeyedCodec<>("Pulls", RiftPulls.CODEC), (r, v) -> r.pulls = v,
            r -> r.pulls.size() == 0 ? null : r.pulls).add()
        .afterDecode(r -> {
            // Older saves only wrote Partner. Keep reciprocal pairs and never reroute a missing local peer abroad.
            if (r.collapsed) r.partner = NONE;
            r.local = !r.collapsed && (r.local || r.partner != NONE);
            if (r.local || r.collapsed) r.delivery = null;
            if (!r.collapsed) r.contact = null;
            if (!r.collapsed) r.pullRun = null;
        })
        .build();

    /** Bind unattended delivery to the exact operator, entrance and realm that made the trip. */
    private static final class Delivery {
        static final BuilderCodec<Delivery> CODEC = BuilderCodec.builder(Delivery.class, Delivery::new)
            .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (d, v) -> d.owner = v, d -> d.owner).add()
            .append(new KeyedCodec<>("Source", Codec.UUID_STRING), (d, v) -> d.source = v, d -> d.source).add()
            .append(new KeyedCodec<>("Gate", Codec.LONG), (d, v) -> d.gate = v, d -> d.gate).add()
            .append(new KeyedCodec<>("Realm", Codec.UUID_STRING), (d, v) -> d.realm = v, d -> d.realm).add()
            .append(new KeyedCodec<>("Marker", Codec.LONG), (d, v) -> d.marker = v, d -> d.marker).add()
            .build();
        UUID owner, source, realm;
        long gate = NONE, marker = NONE;

        private Delivery() {}
        Delivery(UUID owner, UUID source, long gate, UUID realm, long marker) {
            this.owner = owner;
            this.source = source;
            this.gate = gate;
            this.realm = realm;
            this.marker = marker;
        }
    }

    @Nullable private UUID owner;
    @Nullable private Delivery delivery;
    @Nullable private RiftContact contact;
    @Nullable private UUID pullRun, snapshot;
    private boolean confirmingPulls;
    private long confirmAfter, confirmUntil;
    @Nullable private UUID pending;
    private boolean astral, local, collapsed, extended;
    private long partner = NONE;
    private long pull = NONE;
    private RiftPulls pulls = new RiftPulls();
    private int growth, delay, cursor;
    private long cooldown, cargoReady;
    private static final List<Vector3i> RANGE = offsets();
    private static final int STANDARD = (int) RANGE.stream().takeWhile(offset -> distance(offset) <= 16).count();

    public boolean collapsed() { return collapsed; }
    public boolean astral() { return astral; }
    public boolean local() { return local; }
    public boolean linked() { return partner != NONE; }
    public long partner() { return partner; }
    public int growth() { return growth; }
    private int capacity() { return 1 + growth / 100; }
    public boolean extended() { return collapsed && extended; }

    boolean armed(World world, long pos) {
        return collapsed && contact != null && contact.matches(world, pos, owner);
    }

    boolean activeContact(World world, long pos, RiftContact approval) {
        return contact == approval && armed(world, pos) && activeHole(world, pos);
    }

    boolean unattended(World world, long pos) {
        return collapsed && pullRun != null && Accelerators.rift(world, pos) == this
            && Accelerators.RIFT.equals(Accelerators.idAt(world, pos))
            && RiftPermit.current(world, pos, owner, extended, pullRun);
    }

    private void stopPulls(World world, long pos) {
        RiftPermit.revoke(world, pos);
        pullRun = snapshot = null;
        confirmUntil = 0;
        cursor = 0;
    }

    @Nullable public Long cargoMarker(World world, long pos) {
        if (delivery == null || collapsed || local || owner == null || !owner.equals(delivery.owner)
                || !world.getWorldConfig().getUuid().equals(delivery.source) || delivery.gate != pos
                || !RiftRealm.destination(astral).id.equals(delivery.realm) || delivery.marker == NONE) return null;
        return delivery.marker;
    }

    /** A successful owner trip arms delivery only after the owner steps clear of the return marker. */
    @Nullable UUID depart(UUID traveller) {
        if (!traveller.equals(owner) || local || collapsed) return null;
        pending = UUID.randomUUID();
        return pending;
    }

    void confirm(World source, long pos, UUID traveller, UUID ticket, UUID realm, long marker) {
        if (!ticket.equals(pending) || !traveller.equals(owner) || local || !enabled(source, pos)
                || !RiftRealm.destination(astral).id.equals(realm)) return;
        delivery = new Delivery(owner, source.getWorldConfig().getUuid(), pos, realm, marker);
        pending = null;
        mark(source, pos);
    }

    /** Only the owner can change a paused gate. Switching routes also revokes the previous freight destination. */
    public boolean changeRoute(World world, long pos, UUID user) {
        if (collapsed || !wrench(world, pos, user, local ? "Realm travel" : "Local pairing")) return false;
        local = !local;
        partner = NONE;
        delivery = null;
        pending = null;
        mark(world, pos);
        return true;
    }

    public boolean changeReach(World world, long pos, UUID user) {
        if (!collapsed || !wrench(world, pos, user, extended ? "Standard pull" : "Extended pull")) return false;
        stopPulls(world, pos);
        extended = !extended;
        mark(world, pos);
        return true;
    }

    /** Each warning is for one specific control on one paused gate. */
    private boolean confirmed(World world, boolean pulls) {
        long now = world.getTick();
        if (now >= confirmUntil || confirmingPulls != pulls) {
            confirmingPulls = pulls;
            confirmAfter = now + Math.max(2, world.getTps() / 4);
            confirmUntil = now + 5L * world.getTps();
            return false;
        }
        return now >= confirmAfter;
    }

    String changePulls(World world, long pos, UUID user) {
        boolean running = unattended(world, pos);
        if (!collapsed || !wrench(world, pos, user, running ? "Stop unattended pulls" : "Allow unattended pulls")
                || running != unattended(world, pos)) return "pausePulls";
        if (running) {
            stopPulls(world, pos);
        } else {
            if (!confirmed(world, true)) return "confirmPulls";
            confirmUntil = 0;
            pullRun = RiftPermit.authorize(world, pos, user, extended);
            if (pullRun == null) return "pausePulls";
            cursor = 0;
        }
        mark(world, pos);
        return running ? "pullsOff" : "pullsOn";
    }

    /** Confirmation is transient. Neither existing reach setting consents to contact damage. */
    String changeContact(World world, long pos, UUID user) {
        boolean live = armed(world, pos);
        if (!collapsed || !wrench(world, pos, user, live ? "Disarm contact" : "Lethal contact")
                || !Accelerators.crouching(FieldImpact.actor(world, user))) return "pauseContact";
        if (live) {
            contact = null;
        } else if (!confirmed(world, false)) {
            return "confirmContact";
        } else {
            contact = new RiftContact(user, world.getWorldConfig().getUuid(), pos);
        }
        confirmUntil = 0;
        mark(world, pos);
        return live ? "contactOff" : "contactOn";
    }

    private boolean wrench(World world, long pos, UUID user, String action) {
        if (!world.isInThread() || !user.equals(owner) || !disabled(world, pos)
                || Accelerators.rift(world, pos) != this) return false;
        var ref = FieldImpact.actor(world, user);
        if (ref == null) return false;
        var store = ref.getStore();
        var body = store.getComponent(ref, TransformComponent.getComponentType());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (body == null || !(body.getPosition().distanceSquared(FieldImpact.centre(pos)) <= 64)
                || bar == null || bar.getActiveSlot() < 0) return false;
        short slot = bar.getActiveSlot();
        var held = bar.getInventory().getItemStack(slot);
        boolean wasExtended = extended, wasLocal = local, wasCollapsed = collapsed;
        var wasContact = contact;
        var wasRun = pullRun;
        boolean wasPulls = confirmingPulls;
        long wasConfirmation = confirmUntil;
        return !ItemStack.isEmpty(held) && WrenchInteraction.ID.equals(held.getItemId())
            && FieldImpact.use(world, pos, user, WrenchInteraction.ID, action)
            && ref.equals(FieldImpact.actor(world, user)) && disabled(world, pos)
            && store.getComponent(ref, TransformComponent.getComponentType()) == body
            && body.getPosition().distanceSquared(FieldImpact.centre(pos)) <= 64
            && store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()) == bar
            && bar.getActiveSlot() == slot && held.equals(bar.getInventory().getItemStack(slot))
            && wasCollapsed == collapsed && wasLocal == local && wasExtended == extended
            && wasContact == contact && wasConfirmation == confirmUntil
            && wasRun == pullRun && wasPulls == confirmingPulls
            && user.equals(owner) && Accelerators.rift(world, pos) == this;
    }

    @Nullable
    static BlockSection space(World world, int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        if (Blocks.type(world, x, y, z) != BlockType.EMPTY || Fluids.level(world, x, y, z) != 0
                || Blocks.base(world, x, y, z) != pos || Assemblies.parts(world, pos).length != 0
                || BlockMotion.occupied(world, pos)
                || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return null;
        var section = Blocks.sectionRef(world, x, y, z);
        if (section == null) return null;
        var data = section.getStore().getComponent(section, BlockComponentSection.getComponentType());
        if (data != null && data.hasBlockComponents(ChunkUtil.indexBlock(x, y, z))) return null;
        return section.getStore().getComponent(section, BlockSection.getComponentType());
    }

    static boolean open(World world, long site, boolean astral, @Nullable UUID owner, @Nullable UUID second) {
        var player = FieldImpact.actor(world, owner);
        if (player == null || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return false;
        for (int dy = 0; dy <= 1; dy++) {
            int x = BlockPos.x(site), y = BlockPos.y(site) + dy, z = BlockPos.z(site);
            var cells = space(world, x, y, z);
            if (cells == null) continue;
            short revision = cells.getLocalChangeCounter();
            long target = BlockPos.pack(x, y, z);
            if (!FieldImpact.permitted(world, site, target, owner, Kind.PLACE, Accelerators.ID, Accelerators.RIFT)) return false;
            var item = new ItemStack(Accelerators.RIFT);
            var request = new PlaceBlockEvent(world.getChunkStore(), item, new Vector3i(x, y, z), RotationTuple.NONE);
            player.getStore().invoke(player, request);
            if (request.isCancelled() || !new Vector3i(x, y, z).equals(request.getTargetBlock())
                    || request.getChunkGrid() != world.getChunkStore() || !item.equals(request.getItemInHand())
                    || !RotationTuple.NONE.equals(request.getRotation()) || !player.equals(FieldImpact.actor(world, owner))
                    || space(world, x, y, z) != cells || cells.getLocalChangeCounter() != revision
                    || !FieldImpact.permitted(world, site, target, owner, Kind.PLACE, Accelerators.ID, Accelerators.RIFT)
                    || !Blocks.place(world, x, y, z, Accelerators.RIFT, RotationTuple.NONE)) {
                return false;
            }
            var rift = Accelerators.rift(world, BlockPos.pack(x, y, z));
            if (rift == null) {
                if (Accelerators.RIFT.equals(Accelerators.idAt(world, BlockPos.pack(x, y, z)))) Blocks.place(world, x, y, z, "air", Direction.UP);
                return false;
            }
            rift.owner = owner;
            rift.astral = astral;
            Blocks.setState(world, x, y, z, astral ? "Astral" : Blocks.DEFAULT_STATE);
            BlockEntities.markChanged(world, x, y, z);
            // An unrelated launcher's operator cannot authorize terrain edits on the creator's behalf.
            if (owner.equals(second)) new RiftSite(world, target, rift, owner).form();
            return true;
        }
        return false;
    }

    boolean collapse(World world, long pos, @Nullable UUID operator) {
        if (!enabled(world, pos) || !owner.equals(operator)
                || !FieldImpact.use(world, pos, operator, Accelerators.ID, "Collapse")
                || !enabled(world, pos) || !owner.equals(operator)) return false;
        collapsed = true;
        local = false;
        delivery = null;
        pending = null;
        extended = false;
        contact = null;
        confirmUntil = 0;
        partner = NONE;
        Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), "Collapsed");
        mark(world, pos);
        // A short radial shock stops at every protected, unsupported or occupied block.
        FieldImpact.effect(world, pos);
        for (int i = 0; i < 64; i++) {
            double h = (i + .5) / 32 - 1;
            double r = Math.sqrt(1 - h * h);
            double angle = i * Math.PI * (3 - Math.sqrt(5));
            double momentum = 10;
            long last = pos;
            for (double d = .6; d <= 10 && momentum > 0; d += .5) {
                long at = BlockPos.offset(pos, (int) Math.round(r * d * Math.cos(angle)), (int) Math.round(h * d),
                    (int) Math.round(r * d * Math.sin(angle)));
                if (at == last) continue;
                // Harvesting the supporting block can pull an attached gate down with it.
                if (at == BlockPos.offset(pos, Direction.DOWN)) break;
                last = at;
                var block = type(world, at);
                if (block == null) break;
                if (block != BlockType.EMPTY) momentum -= FieldImpact.strike(world, pos, at, block, owner,
                    (int) Math.ceil(momentum), Accelerators.RIFT, () -> activeHole(world, pos));
                momentum -= .35;
            }
        }
        return true;
    }

    private static boolean disabled(World world, long pos) {
        return SignalInputs.level(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) > 0;
    }

    private boolean activeHole(World world, long pos) {
        return collapsed && Accelerators.rift(world, pos) == this && !disabled(world, pos);
    }

    boolean enabled(World world, long pos) {
        return owner != null && !collapsed && Accelerators.rift(world, pos) == this && !disabled(world, pos);
    }

    private static void mark(World world, long pos) {
        BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    @Nullable
    private static BlockType type(World world, long pos) {
        return Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    static List<Ref<EntityStore>> touching(World world, long pos) {
        var centre = FieldImpact.centre(pos);
        return Creatures.touching(world, new Vector3d(centre).sub(.55, .5, .55), new Vector3d(centre).add(.55, .65, .55));
    }

    void tick(World world, long pos, BlockTracker portals) {
        snapshot = null;
        if (pullRun != null && !unattended(world, pos)) {
            pullRun = null;
            mark(world, pos);
        }
        if (owner == null || disabled(world, pos)) return;
        if (collapsed) {
            confirmUntil = 0;
            if (armed(world, pos)) contact.tick(world, this);
            if (activeHole(world, pos)) consume(world, pos);
            return;
        }
        long now = world.getTick();
        if (now % 4 != 0 || now < cooldown) return;
        if (!local) {
            if (!RiftTransit.contact(world, pos, this) && now >= cargoReady && delivery != null) {
                cargoReady = now + Math.max(4, world.getTps() / 2);
                RiftCargo.contact(world, pos, this, owner, cargoReady);
            }
            return;
        }
        if (partner == NONE) link(world, pos, portals);
        if (partner == NONE) return;
        if (type(world, partner) == null) return;
        var other = Accelerators.rift(world, partner);
        if (other == null || !other.local || other.partner != pos || other.astral != astral || other.collapsed || !owner.equals(other.owner)) {
            partner = NONE;
            mark(world, pos);
            return;
        }
        if (other.cooldown > now || disabled(world, partner)) return;
        var touching = touching(world, pos);
        if (touching.isEmpty()) return;
        var ref = touching.getFirst();
        var player = ref.getStore().getComponent(ref, PlayerRef.getComponentType());
        if (player == null ? !PassengerMount.available(world, ref, true) : !RiftTransit.available(ref)) return;
        var shape = RiftLanding.traveller(ref);
        var access = new RiftLanding.Access(player == null ? owner : player.getUuid());
        long destination = partner;
        for (var dir : Direction.ALL) {
            if (dir.dy != 0) continue;
            var cell = BlockPos.offset(destination, dir);
            if (type(world, cell) != BlockType.EMPTY || type(world, BlockPos.offset(cell, Direction.UP)) != BlockType.EMPTY) continue;
            var arrival = shape.receive(world, cell, false);
            if (arrival == null) continue;
            if (!access.use(world, pos) || !access.use(world, destination) || !shape.approve(world, arrival, access)
                    || !access.permitted(world, pos) || !access.permitted(world, destination)
                    || !enabled(world, pos) || !other.enabled(world, destination)
                    || partner != destination || other.partner != pos || !ref.isValid()
                    || (player == null ? !PassengerMount.available(world, ref, true) : !RiftTransit.available(ref))
                    || !shape.equals(RiftLanding.traveller(ref)) || !touching(world, pos).contains(ref)) return;
            cooldown = other.cooldown = now + 2L * world.getTps();
            Creatures.put(world, ref, arrival);
            FieldImpact.effect(world, partner);
            return;
        }
    }

    private void link(World world, long pos, BlockTracker portals) {
        var start = FieldImpact.centre(pos);
        double nearest = Double.POSITIVE_INFINITY;
        for (long site : portals.positions(world)) {
            if (site == pos) continue;
            var candidate = Accelerators.rift(world, site);
            if (candidate == null || !candidate.local || candidate.collapsed || candidate.partner != NONE || candidate.astral != astral
                    || !owner.equals(candidate.owner) || disabled(world, site)) continue;
            double d = start.distanceSquared(FieldImpact.centre(site));
            if (d < nearest || d == nearest && site < partner) {
                nearest = d;
                partner = site;
            }
        }
        if (partner != NONE) {
            var other = Accelerators.rift(world, partner);
            other.partner = pos;
            mark(world, pos);
            mark(world, partner);
        }
    }

    private static List<Vector3i> offsets() {
        var offsets = new ArrayList<Vector3i>();
        for (int dx = -16; dx <= 16; dx++) {
            for (int dy = -16; dy <= 16; dy++) {
                for (int dz = -16; dz <= 16; dz++) {
                    if (dx != 0 || dy != 0 || dz != 0) offsets.add(new Vector3i(dx, dy, dz));
                }
            }
        }
        offsets.sort(Comparator.comparingInt(FieldRift::distance));
        return List.copyOf(offsets);
    }

    private static int distance(Vector3i offset) {
        return Math.abs(offset.x) + Math.abs(offset.y) + Math.abs(offset.z);
    }

    /** Scan in shells, spread over ticks. Never mine an unloaded chunk, inventory, fluid or protected site. */
    private void consume(World world, long pos) {
        if (pull != NONE) {
            // Legacy saves used one timer for both launch spacing and the block already in flight.
            if (pulls.size() == 0) pulls.start(world, pos, pull, delay);
            pull = NONE;
        }
        if (pulls.size() > 0) {
            pulls.tick(world, pos, capacity(), origin -> radiate(world, pos, origin));
            mark(world, pos);
        }
        if (delay > 0 && --delay > 0 || pulls.size() >= capacity()) return;
        boolean away = FieldImpact.actor(world, owner) == null;
        if (away && !unattended(world, pos)) {
            delay = world.getTps();
            return;
        }
        var approved = pullRun;
        for (int n = 0; n < 128; n++) {
            if (cursor >= (extended ? RANGE.size() : STANDARD)) {
                delay = world.getTps();
                cursor = 0;
                return;
            }
            var offset = RANGE.get(cursor++);
            long at = BlockPos.offset(pos, offset.x, offset.y, offset.z);
            if (at == BlockPos.offset(pos, Direction.DOWN)) continue;
            var material = type(world, at);
            if (material == null || material == BlockType.EMPTY) continue;
            if (away) {
                if (!FieldImpact.remotePull(world, pos, at, owner, material,
                        () -> approved == pullRun && unattended(world, pos) && activeHole(world, pos))) continue;
            } else if (!FieldImpact.allowed(world, pos, at, owner, material,
                    Accelerators.RIFT, () -> activeHole(world, pos))) continue;
            if (!Blocks.place(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at), "air", Direction.UP)) continue;
            int duration = RiftPulls.duration(world, pos, at);
            pulls.start(world, pos, at, duration);
            // New material at the centre takes priority over the next shell.
            cursor = 0;
            delay = Math.max(1, duration / capacity());
            mark(world, pos);
            return;
        }
    }

    private void radiate(World world, long pos, long pull) {
        var direction = FieldImpact.centre(pos).sub(FieldImpact.centre(pull)).normalize();
        // Spread in the plane across the pull. Fixed world offsets collapse into the centre
        // ray for an axial pull, leaving two opposite sides of the collector array dark.
        var side = direction.x == 0 && direction.z == 0 ? new Vector3d(1, 0, 0)
            : new Vector3d(-direction.z, 0, direction.x).normalize();
        var up = new Vector3d(direction).cross(side);
        boolean caught = false;
        for (int i = 0; i < 5; i++) {
            var ray = new Vector3d(direction);
            if (i != 0) ray.fma((i & 1) == 1 ? .2 : -.2, i <= 2 ? side : up).normalize();
            caught |= FieldImpact.cast(world, pos, ray.x, ray.y, ray.z, 12, 50_000);
        }
        if (!caught && growth < Integer.MAX_VALUE) growth++;
    }

    void inspect(World world, long pos, List<String> lines) {
        if (collapsed) {
            lines.add("Black hole · growth " + growth + (extended ? " · 16 blocks per axis" : " · 16 blocks total"));
            lines.add("Blocks in flight · " + (pull != NONE ? 1 : pulls.size()) + "/" + capacity());
            lines.add("Pause with a signal · owner can wrench to switch reach");
            lines.add(unattended(world, pos) ? "Unattended pulls on · pause and use Wrench Ability 1 to stop"
                : "Owner required for new pulls · pause and use Wrench Ability 1 twice for unattended pulls");
            lines.add(armed(world, pos) ? "Lethal contact armed · owner can crouch and wrench while paused to disarm"
                : "Safe contact · pause and crouch-wrench twice to arm lethal contact");
        } else {
            lines.add((astral ? "Astral" : "Thermal") + " portal · "
                + (linked() ? BlockPos.toString(partner) : local ? "Waiting for a local match" : RiftRealm.destination(astral).title));
            if (local) {
                lines.add(linked() ? "Stand inside · leave a clear landing at the far end"
                    : "Choose local at both ends · same owner and portal type");
            } else {
                lines.add("Stand inside to travel · return through your blue marker");
                var marker = cargoMarker(world, pos);
                lines.add(marker == null ? "Owner · cross and step two blocks clear to enable cargo"
                    : "Cargo · keep both ends loaded · " + BlockPos.toString(marker));
            }
            lines.add("Owner · pause with a signal and wrench for " + (local ? "realm travel" : "local pairing and cargo reset"));
        }
    }

    @Nullable private UUID savedRun() { return snapshot != null ? snapshot : pullRun; }

    /** A detached section snapshot can write the approval but cannot act on it directly. */
    @Override public FieldRift cloneSerializable() {
        var copy = clone();
        copy.snapshot = savedRun();
        return copy;
    }

    @Override public FieldRift clone() {
        var copy = new FieldRift();
        copy.owner = owner;
        copy.astral = astral;
        copy.local = local;
        copy.delivery = delivery;
        copy.partner = partner;
        copy.collapsed = collapsed;
        copy.extended = extended;
        copy.contact = contact == null ? null : contact.copy();
        copy.growth = growth;
        copy.delay = delay;
        copy.pull = pull;
        copy.pulls = pulls.copy();
        return copy;
    }
}
