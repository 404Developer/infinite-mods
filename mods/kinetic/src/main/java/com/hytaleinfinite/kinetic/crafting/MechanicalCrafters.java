package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ParcelHandlers;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockAnimations;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticPlugin;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;

/** Mechanical crafting walls. All inventory changes happen on the owning world's thread. */
public final class MechanicalCrafters {
    public static final String BLOCK = "Kinetic_Mechanical_Crafter";
    private static final ItemDisplays DISPLAYS = new ItemDisplays();

    private MechanicalCrafters() {}

    public static void setup(KineticPlugin plugin) {
        MechanicalCrafter.type = plugin.getChunkStoreRegistry().registerComponent(
            MechanicalCrafter.class, MechanicalCrafter.ID, MechanicalCrafter.CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register(CrafterInteraction.ID, CrafterInteraction.class, CrafterInteraction.CODEC);
        ItemLookup.registerComponent(MechanicalCrafter.type);
        CarriedComponent.register(BLOCK, MechanicalCrafter.type);
        ParcelHandlers.registerReceiver(BLOCK, (world, pos, face, delivery, simulate) ->
            CraftingParcels.load(world, pos, delivery.contents(), delivery.product(), delivery.pattern(), simulate));
        SignalInputs.register(BLOCK, MechanicalCrafters::signal);
        WrenchInteraction.register((world, buffer, player, block) -> {
            int x = block.x, y = block.y, z = block.z;
            if (MechanicalCrafter.at(world, x, y, z) == null) return false;
            var hit = BlockHit.of(world, buffer, player, block);
            String info = hit == null ? null : seam(world, x, y, z, hit);
            if (info == null) return turn(world, x, y, z);
            var user = buffer.getComponent(player, PlayerRef.getComponentType());
            if (user != null) user.sendMessage(Message.raw(info));
            return true;
        });
        Inspector.register(MechanicalCrafters::inspect);
    }

    public static void start(KineticPlugin plugin) {
        BlockTracker faces = new BlockTracker(MechanicalCrafter.type) {};
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(faces);
        registry.registerSystem(new ScatterOnBreak<>(MechanicalCrafter.type, MechanicalCrafter::contents, true) {});
        WorldTicks.register(world -> {
            long[] positions = faces.positions(world);
            DISPLAYS.keep(world, positions);
            if (positions.length == 0) {
                return;
            }
            // Two outlets competing for the last free inventory slot always try in the same order.
            Arrays.sort(positions);
            CraftingWall.run(world, KineticNetworks.of(world), positions, DISPLAYS);
        });
    }

    static Direction front(World world, int x, int y, int z) {
        return front(Blocks.rotation(world, x, y, z));
    }

    public static Direction front(RotationTuple rotation) {
        Direction front = Direction.of(Blocks.rotate(rotation, 0, 0, 1));
        return front != null && front.dy == 0 ? front : Direction.SOUTH;
    }

    @Nullable
    public static String seam(World world, int x, int y, int z, BlockHit hit) {
        var face = MechanicalCrafter.at(world, x, y, z);
        return face == null ? null : CrafterInputs.toggle(world, BlockPos.pack(x, y, z), face, hit);
    }

    public static boolean select(World world, int x, int y, int z, @Nullable ItemStack sample) {
        return select(world, x, y, z, sample, java.util.Set.of());
    }

    static boolean select(World world, int x, int y, int z, @Nullable ItemStack sample, java.util.Set<String> learned) {
        MechanicalCrafter face = MechanicalCrafter.at(world, x, y, z);
        if (face == null || !outlet(world, x, y, z, face) || !select(face, sample, learned)) return false;
        BlockEntities.markChanged(world, x, y, z);
        sound(world, BlockPos.pack(x, y, z), "SFX_Kinetic_Shift");
        return true;
    }

    static boolean outlet(World world, int x, int y, int z, MechanicalCrafter face) {
        Direction front = front(world, x, y, z);
        Direction arrow = face.arrow().direction(front);
        int nx = x + arrow.dx, ny = y + arrow.dy, nz = z + arrow.dz;
        return MechanicalCrafter.at(world, nx, ny, nz) == null || front(world, nx, ny, nz) != front;
    }

    static boolean select(MechanicalCrafter face, @Nullable ItemStack sample, java.util.Set<String> learned) {
        if (face.finished() || !ItemStack.isEmpty(sample) && !sample.isValid()) return false;
        face.product = ItemStack.isEmpty(sample) ? "" : sample.getItemId();
        face.lessons = WallCrafts.lessons(face.product, learned);
        face.cancel();
        return true;
    }

    public static boolean turn(World world, int x, int y, int z) {
        MechanicalCrafter face = MechanicalCrafter.at(world, x, y, z);
        if (face == null) {
            return false;
        }
        face.turn();
        BlockEntities.markChanged(world, x, y, z);
        paint(world, x, y, z, face.state());
        sound(world, BlockPos.pack(x, y, z), "SFX_Kinetic_Shift");
        return true;
    }

    /** A texture or clamp animation change can rebuild the model in each nearby player's game. */
    static void paint(World world, int x, int y, int z, String state) {
        if (state.equals(Blocks.state(world, x, y, z)) || !Blocks.setState(world, x, y, z, state)) {
            return;
        }
        var node = KineticNetworks.of(world).node(x, y, z);
        BlockAnimationModule module = BlockAnimationModule.get();
        if (node == null || module == null) {
            return;
        }
        float rate = node.speed() / KineticAnimation.ANIMATION_RPM;
        float phase = KineticAnimation.frame(node, front(world, x, y, z), 0, false, rate < 0, KineticAnimation.seconds());
        if (module.setBlockAnimationSpeed(world.getChunkStore(), x, y, z, rate, phase)
            && BlockAnimations.afterChange(world, x, y, z)) {
            module.setBlockAnimationPhase(world.getChunkStore(), x, y, z, phase);
            BlockAnimations.afterChange(world, x, y, z);
        }
    }

    /** Pressing Use with an empty hand on an empty square covers or uncovers that space. */
    public static boolean cover(World world, int x, int y, int z) {
        MechanicalCrafter face = MechanicalCrafter.at(world, x, y, z);
        if (face == null || !face.toggleCover()) {
            return false;
        }
        BlockEntities.markChanged(world, x, y, z);
        sound(world, BlockPos.pack(x, y, z), "SFX_Kinetic_Engage");
        return true;
    }

    public static void signal(World world, int x, int y, int z, int before, int level) {
        if (before == 0 && level > 0) {
            MechanicalCrafter face = MechanicalCrafter.at(world, x, y, z);
            if (face != null) {
                face.pulse = true;
            }
        }
    }

    @Nullable
    public static ItemStack take(World world, int x, int y, int z) {
        MechanicalCrafter face = MechanicalCrafter.at(world, x, y, z);
        if (face == null || face.item() == null) {
            return null;
        }
        ItemStack taken = face.take();
        BlockEntities.markChanged(world, x, y, z);
        return taken;
    }

    public static List<ItemStack> shown(World world, int x, int y, int z) {
        return DISPLAYS.shown(world, x, y, z);
    }

    static void sound(World world, long pos, String id) {
        int index = SoundEvent.getAssetMap().getIndexOrDefault(id, -1);
        if (index >= 0) {
            SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, BlockPos.x(pos) + .5, BlockPos.y(pos) + .5,
                BlockPos.z(pos) + .5, world.getEntityStore().getStore());
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        MechanicalCrafter face = MechanicalCrafter.at(world, x, y, z);
        if (face == null) {
            return;
        }
        String held = face.item() != null ? Format.items(face.item()) : face.covered() ? "Covered" : "Empty";
        lines.add(held + " · arrow " + face.arrow().label);
        if (face.required() > 1) lines.add("Supplied · " + face.supplied() + " / " + face.required());
        if (!face.product.isBlank()) lines.add("Outlet filter · " + Format.items(new ItemStack(face.product)));
        if (face.joins != 0) lines.add(new CrafterInputs(world, BlockPos.pack(x, y, z), face).describe());
        if (!face.status().isBlank()) {
            lines.add(face.status());
        }
        if (face.item() == null && !face.busy) {
            lines.add(face.covered() ? "Use an empty hand to uncover" : "Use an empty hand to cover a blank");
        }
    }
}
