package com.hytaleinfinite.stowage;

import com.hypixel.hytale.builtin.beds.sleep.components.PlayerSleep;
import com.hypixel.hytale.builtin.beds.sleep.components.PlayerSomnolence;
import com.hypixel.hytale.builtin.beds.sleep.systems.world.CanSleepInWorld;
import com.hypixel.hytale.builtin.mounts.BlockMountAPI;
import com.hypixel.hytale.builtin.mounts.BlockMountComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A mat is a temporary, two-cell extension. It never owns the fitting or creates a respawn point. */
public final class WildsCamp implements Component<ChunkStore> {
    static ComponentType<ChunkStore, WildsCamp> type;
    static final BuilderCodec<WildsCamp> CODEC = BuilderCodec.builder(WildsCamp.class, WildsCamp::new)
        .append(new KeyedCodec<>("Pack", Codec.LONG), (v, p) -> v.packPos = p, v -> v.packPos).add()
        .append(new KeyedCodec<>("Serial", Codec.UUID_STRING), (v, p) -> v.serial = p, v -> v.serial).add()
        .build();
    private long packPos;
    private UUID serial;
    private static final ScopedValue<WildsCamp> FOLD = ScopedValue.newInstance();

    @Override public WildsCamp clone() {
        var other = new WildsCamp();
        other.packPos = packPos;
        other.serial = serial;
        return other;
    }

    static WildsCamp mat(World w, long p) {
        return BlockEntities.get(type, w, x(p), y(p), z(p));
    }

    static boolean attached(World w, WildsMark receipt, long p) {
        var camp = mat(w, receipt.mat());
        return camp != null && p == camp.packPos && receipt.serial().equals(camp.serial)
            && receipt.world().equals(w.getWorldConfig().getUuid());
    }

    static boolean protectedAt(World world, Vector3i target) {
        if (type == null) return false;
        var block = Blocks.type(world, target.x, target.y, target.z);
        if (block == null || !Fitting.BEDROLL.id.equals(block.getId())) return false;
        long p = Blocks.origin(world, target.x, target.y, target.z);
        var camp = mat(world, p);
        if (camp == null || camp.serial == null || FOLD.isBound() && FOLD.get() == camp) return false;
        if (occupied(world, p)) return true;
        long host = camp.packPos;
        if (Blocks.section(world, x(host), y(host), z(host)) == null) return true;
        // A normal mat cannot be broken. A forced removal of its host must not leave an indestructible orphan.
        var placed = BlockEntities.get(PlacedPack.type, world, x(host), y(host), z(host));
        var mark = placed == null ? null : WildsMark.on(Pack.read(placed.slot().get()), Fitting.BEDROLL);
        return mark != null && p == mark.mat() && camp.serial.equals(mark.serial());
    }

    static boolean occupied(World w, long p) {
        var mount = BlockEntities.get(BlockMountComponent.getComponentType(), w, x(p), y(p), z(p));
        if (mount == null) return false;
        // A disconnect invalidates the ref. Never persist an uncheckable "occupied" flag.
        for (var rider : List.copyOf(mount.getSeatedEntities())) {
            if (rider.isValid()) return true;
            mount.removeSeatedEntity(rider);
        }
        return false;
    }

    private static boolean room(World w, long p, boolean deployed) {
        for (int z = z(p); z < z(p)+2; z++) {
            if (!WildsSite.column(w, x(p), y(p), z, 3, deployed)) return false;
            if (deployed && Blocks.origin(w, x(p), y(p), z) != p) return false;
        }
        // A separate dry, two-block-high way out remains clear for the native exit search.
        boolean exit = false;
        for (int side : new int[]{-1, 1}) {
            int x = x(p)+side;
            if (WildsSite.column(w, x, y(p), z(p), 2, false) && WildsSite.vacant(w, x, y(p), z(p), 1, 2, 1)) exit = true;
        }
        return exit && WildsSite.vacant(w, x(p), y(p), z(p), 1, 3, 2);
    }

    private static boolean consent(Carry carry, long p, Kind kind) {
        var item = new ItemStack(Fitting.BEDROLL.id);
        for (long cell : new long[]{p, offset(p, 0, 0, 1)}) {
            if (!WildsSite.permits(carry, cell, kind, item, "")) return false;
            if (kind == Kind.PLACE) {
                var event = new PlaceBlockEvent(carry.world().getChunkStore(), item, WildsSite.at(cell), RotationTuple.NONE);
                var actor = carry.player().getReference();
                BlockDrops.preview(event, () -> actor.getStore().invoke(actor, event));
                if (event.isCancelled() || !WildsSite.at(cell).equals(event.getTargetBlock())
                        || !RotationTuple.NONE.equals(event.getRotation()) || event.getChunkGrid() != carry.world().getChunkStore()) return false;
            }
        }
        return true;
    }

    static String toggle(Carry carry, PlacedPack placed, long host, ItemStack shell, Pack bag) {
        var w = carry.world();
        var player = carry.player();
        if (placed == null || !bag.fitted(Fitting.BEDROLL.id) || !WildsSite.near(w, player, host)
                || !placed.live(w, host, null, player.getUuid()) || placed.slot().get() != shell) return "Place and open a pack with an active Bedroll.";
        var mark = WildsMark.on(bag, Fitting.BEDROLL);
        if (mark != null) {
            long p = mark.mat();
            if (!mark.world().equals(w.getWorldConfig().getUuid()) || !WildsSite.near(w, player, p)
                    || Blocks.section(w, x(p), y(p), z(p)) == null) return "Return to the deployed mat first.";
            var camp = mat(w, p);
            if (camp != null && (camp.packPos != host || !mark.serial().equals(camp.serial))) return "That mat belongs to another pack.";
            if (occupied(w, p)) return "Wake the sleeper before folding the mat.";
            if (camp != null && (!consent(carry, p, Kind.BREAK)
                    || !ScopedValue.where(FOLD, camp).call(() -> Workshop.editable(carry, p)))) return "No permission to fold this mat.";
            var next = WildsMark.write(bag, shell, Fitting.BEDROLL, null);
            if (next == null || !placed.live(w, host, null, player.getUuid()) || placed.slot().get() != shell
                    || mat(w, p) != camp || occupied(w, p)) return "The camp changed. Try again.";
            if (camp != null && !Blocks.place(w, x(p), y(p), z(p), "air", RotationTuple.NONE)) return "Mat could not be folded.";
            return placed.slot().replace(shell, next) ? "Bedroll stowed." : "Mat removed. Check the pack again.";
        }
        if (!w.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return "World placement is disabled.";
        for (var p : new long[]{offset(host,1,0,0), offset(host,-1,0,0), offset(host,0,0,1), offset(host,0,0,-2)}) {
            if (!room(w, p, false) || !consent(carry, p, Kind.PLACE)) continue;
            var receipt = new WildsMark(bag.id(), player.getUuid(), w.getWorldConfig().getUuid(), UUID.randomUUID(), "", p);
            var next = WildsMark.write(bag, shell, Fitting.BEDROLL, receipt);
            if (next == null || !placed.live(w, host, null, player.getUuid()) || placed.slot().get() != shell
                    || !room(w, p, false) || !WildsSite.near(w, player, host)) return "The camp changed. Try again.";
            if (!Blocks.place(w, x(p), y(p), z(p), Fitting.BEDROLL.id, RotationTuple.NONE)) continue;
            var camp = mat(w, p);
            if (camp != null && room(w, p, true)) {
                camp.packPos = host;
                camp.serial = receipt.serial();
                BlockEntities.markChanged(w, x(p), y(p), z(p));
                if (placed.slot().replace(shell, next)) return "Bedroll deployed. Use the mat during sleep hours.";
            }
            Blocks.place(w, x(p), y(p), z(p), "air", RotationTuple.NONE);
            return "Could not attach the bedroll.";
        }
        return "Leave two clear north–south spaces beside the pack and a safe exit.";
    }

    public static String sleep(PlayerRef actor, long p, CommandBuffer<EntityStore> buffer) {
        var w = buffer.getExternalData().getWorld();
        var carry = Carry.of(w, actor);
        if (carry == null) return "Cannot sleep here.";
        var camp = mat(w, p);
        if (camp == null || camp.serial == null || !WildsSite.near(w, carry.player(), p)) return "Use the mat beside your pack.";
        long host = camp.packPos;
        var placed = BlockEntities.get(PlacedPack.type, w, x(host), y(host), z(host));
        if (placed == null || !placed.live(w, host, null, carry.player().getUuid()) || !consent(carry, p, Kind.USE)) return "No access to this camp.";
        var mark = WildsMark.on(Pack.read(placed.slot().get()), Fitting.BEDROLL);
        if (mark == null || mark.mat() != p || !mark.serial().equals(camp.serial) || mat(w, p) != camp
                || !mark.world().equals(w.getWorldConfig().getUuid())) return "This mat is no longer attached.";
        if (CanSleepInWorld.check(w) != CanSleepInWorld.Status.CAN_SLEEP) return "Wait until sleep hours.";
        var ref = carry.player().getReference();
        if (occupied(w, p) || !room(w, p, true) || buffer.getComponent(ref, MountedComponent.getComponentType()) != null)
            return "Check the mat and leave a clear exit.";
        var result = BlockMountAPI.mountOnBlock(ref, buffer, WildsSite.at(p), new Vector3d(x(p)+.5, y(p)+.1, z(p)+1));
        if (!(result instanceof BlockMountAPI.Mounted)) return "Could not settle on the mat.";
        buffer.putComponent(ref, PlayerSomnolence.getComponentType(), PlayerSleep.NoddingOff.createComponent());
        return "";
    }

    static final class Use extends BlockInteraction {
        static final BuilderCodec<Use> CODEC = BuilderCodec.builder(Use.class, Use::new, SimpleBlockInteraction.CODEC).build();

        @Override protected boolean interact(World world, CommandBuffer<EntityStore> buffer, InteractionContext context,
                                              ItemStack held, Vector3i block) {
            var ref = context.getEntity();
            var player = buffer.getComponent(ref, PlayerRef.getComponentType());
            var carry = player == null ? null : Carry.of(world, player);
            if (carry == null || BlockHit.of(world, buffer, ref, block) == null) return false;
            var message = sleep(player, Blocks.origin(world, block.x, block.y, block.z), buffer);
            if (!message.isEmpty()) player.sendMessage(Message.raw(message));
            return true;
        }
    }
}
