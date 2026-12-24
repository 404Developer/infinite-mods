package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.circuitry.machine.HarvestLoot;
import com.hytaleinfinite.circuitry.machine.WorkBlocks;
import com.hytaleinfinite.circuitry.mining.BeamMaterials;
import com.hytaleinfinite.circuitry.mining.ThunderCharge;
import com.hytaleinfinite.circuitry.mining.QuarryGround;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** One already paid pulse. All optical contacts are resolved on the world thread against the live shooter. */
record PulseRailgun(World world, PlayerRef player, Ref<EntityStore> ref, InventoryComponent.Hotbar bar,
                    short slot, ItemStack held, FieldRay ray, boolean beam) {
    static final long PULSE = 4_096;
    private static final long BURST = 100_000;
    private static final int FIXTURE_FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK;
    private static final int FLAGS = FIXTURE_FLAGS
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER;

    /** Accumulate only paid, authorized work on one material. Never cache a permission or drop roll. */
    static final class Focus {
        long pos, last;
        BlockType material;
        @Nullable FieldFixtures.Fixture fixture;
        float progress;

        void clear() {
            material = null;
            fixture = null;
            progress = 0;
        }
    }

    /** Induction reduces operating loss, never the price of energy delivered to another block. */
    static long operatingCost(ItemStack held, boolean beam) {
        return Equipment.operatingCost(held, beam ? PULSE : BURST);
    }

    static boolean receiver(World world, Vector3i at) {
        int x = at.x, y = at.y, z = at.z;
        return BeamMaterials.seed(Blocks.type(world, x, y, z)) || AtomicForges.at(world, x, y, z) != null
            || EnergyLookup.find(world, x, y, z, null) != null || ArcaneMachines.laser(world, x, y, z, PULSE, true) > 0;
    }

    void hit(Focus focus, boolean cutting, boolean power) {
        if (!current()) return;
        if (power) {
            focus.clear();
            transmit(ray.block());
            return;
        }
        if (cutting && ray.block() != null) {
            cut(focus, ray.block());
            return;
        }
        focus.clear();
        var enemy = ray.target();
        if (enemy != null) {
            if (!attackable(enemy) || beam && ThunderCharge.apply(enemy)) return;
            int base = beam ? 4 : 20;
            int edge = Glyph.EDGE.level(held);
            // Native Edge already adds two per rank in the damage filter. Apply only the shortfall.
            int scaled = (int) (base * Math.sqrt(1 + edge));
            if (!FieldRay.hurt(world, ref, enemy, Math.max(base, scaled - 2 * edge))) return;
        }
        if (beam || !current()) return;
        if (ray.block() != null && !burst(ray.block())) return;
        if (enemy != null || ray.block() != null) ray.explode(world, ref, this::attackable);
    }

    private boolean current() {
        return ref.equals(ChargeStations.live(world, player))
            && ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType()) == bar
            && bar.getActiveSlot() == slot && held.equals(bar.getInventory().getItemStack(slot));
    }

    private boolean aimed(Vector3i at) {
        if (!current()) return false;
        var look = TargetUtil.getLook(ref, ref.getStore());
        return EquipmentWork.validRay(look.getPosition(), look.getDirection())
            && at.equals(FieldRay.rail(world, ref, look.getPosition(), look.getDirection(), beam).block());
    }

    private boolean allowed(Vector3i at, Kind kind, String product) {
        var block = Blocks.type(world, at.x, at.y, at.z);
        if (block == null || !current()) return false;
        if (!MachinePermissions.registered()) return true;
        var f = ray.face();
        var direction = Direction.of(-f.x, -f.y, -f.z);
        return MachinePermissions.check(new MachinePermissions.Contact(world, player.getUuid(), at.x, at.y, at.z,
            direction == null ? Direction.DOWN : direction, kind, Equipment.RAILGUN.id(), block, held, product)) != MachinePermissions.Decision.DENY;
    }

    private boolean attackable(Ref<EntityStore> target) {
        if (!target.isValid() || target.getStore() != ref.getStore()) return false;
        var body = target.getStore().getComponent(target, TransformComponent.getComponentType());
        if (body == null || !body.getPosition().isFinite()) return false;
        var p = body.getPosition();
        return allowed(new Vector3i((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z)), Kind.ATTACK, "");
    }

    /** Permission listeners see the real held railgun, assembly controller and original contact cell. */
    private boolean use(Vector3i at, long base) {
        var host = new Vector3i(BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        if (!allowed(at, Kind.USE, "Power") || !host.equals(at) && !allowed(host, Kind.USE, "Power")
                || !Assemblies.isReady(world, host.x, host.y, host.z)) return false;
        var store = ref.getStore();
        var manager = store.getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
        var type = Blocks.type(world, host.x, host.y, host.z);
        if (manager == null || type == null) return false;
        var grid = world.getChunkStore();
        var context = InteractionContext.forInteraction(manager, ref, InteractionType.Primary, store);
        var meta = context.getMetaStore();
        meta.putMetaObject(Interaction.TARGET_CHUNK_GRID, grid);
        meta.putMetaObject(Interaction.TARGET_BLOCK, new BlockPosition(host.x, host.y, host.z));
        meta.putMetaObject(Interaction.TARGET_BLOCK_RAW, new BlockPosition(at.x, at.y, at.z));
        meta.putMetaObject(Interaction.TARGET_BLOCK_TYPE, type);
        var pre = new UseBlockEvent.Pre(grid, InteractionType.Primary, context, new Vector3i(host), type);
        store.invoke(ref, pre);
        var clicked = context.getTargetBlockRaw();
        var anchor = context.getTargetBlock();
        return !pre.isCancelled() && pre.getBlockType() == type && host.equals(pre.getTargetBlock())
            && context.getTargetChunkGrid() == grid && held.equals(context.getHeldItem())
            && clicked != null && clicked.x == at.x && clicked.y == at.y && clicked.z == at.z
            && anchor != null && anchor.x == host.x && anchor.y == host.y && anchor.z == host.z
            && aimed(at) && allowed(at, Kind.USE, "Power") && (host.equals(at) || allowed(host, Kind.USE, "Power"))
            && Blocks.base(world, at.x, at.y, at.z) == base && type == Blocks.type(world, host.x, host.y, host.z)
            && Assemblies.isReady(world, host.x, host.y, host.z) && aimed(at);
    }

    /** A full, paused or protected receiver never turns into a mining target. */
    private void transmit(Vector3i at) {
        int x = at.x, y = at.y, z = at.z;
        var block = Blocks.type(world, x, y, z);
        long base = Blocks.base(world, x, y, z);
        if (block == null || !use(at, base) || Blocks.type(world, x, y, z) != block) return;
        if (BeamMaterials.seed(block)) {
            var p = ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
            long source = BlockPos.pack((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z));
            BeamMaterials.energize(world, source, BlockPos.pack(x, y, z), player.getUuid(), PULSE,
                Equipment.RAILGUN.id(), () -> allowed(at, Kind.USE, "Power") && aimed(at));
            return;
        }
        var forge = AtomicForges.at(world, x, y, z);
        long inserted = forge == null ? ArcaneMachines.laser(world, x, y, z, PULSE, false) : forge.laser(PULSE, false);
        if (inserted == 0 && forge == null) {
            var storage = EnergyLookup.find(world, x, y, z, null);
            if (storage != null && storage.canInsert()) inserted = storage.insert(PULSE, false);
        }
        if (inserted > 0) BlockEntities.markChanged(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
    }

    private void cut(Focus focus, Vector3i at) {
        var type = Blocks.type(world, at.x, at.y, at.z);
        if (type == null) {
            focus.clear();
            return;
        }
        long pos = BlockPos.pack(at.x, at.y, at.z);
        if (focus.pos != pos || focus.material != type || world.getTick() - focus.last > world.getTps() / 3) {
            focus.clear();
            focus.pos = pos;
            focus.material = type;
        }
        focus.last = world.getTick();
        var target = survey(at, type, true);
        if (target == null) {
            focus.clear();
            return;
        }
        if (focus.fixture == null ? target.fixture != null : !focus.fixture.same(target.fixture)) focus.progress = 0;
        focus.fixture = target.fixture;
        float step = (float) (PULSE / Math.max(1, Math.sqrt(BlockBreaking.hardness(type)) * 8192));
        // Harvest's native damage event applies 25% per rank. Convert that bonus to one
        // extra pulse of laser work per rank without applying the event twice.
        int harvest = Glyph.HARVEST.level(held);
        float amount = damage(target, focus.progress, step * (1 + harvest) / (1 + harvest * .25f));
        if (!(amount > 0)) {
            focus.clear();
            return;
        }
        focus.progress += amount;
        if (focus.progress >= 1) {
            remove(target, true);
            focus.clear();
        } else BlockBreaking.crack(world, at.x, at.y, at.z, focus.progress);
    }

    private record Target(Vector3i at, BlockType block, BlockSection section, short revision,
                          HarvestLoot loot, String product, @Nullable FieldFixtures.Fixture fixture) {}

    /** A beam may recover a dry, empty chest or idle bench at its origin. Every part must be in range. */
    @Nullable
    private FieldFixtures.Fixture fixture(Vector3i at, BlockType block) {
        long pos = BlockPos.pack(at.x, at.y, at.z);
        if (!beam || !current() || block.isState() || block.isUnknown() || block.getBlockEntity() == null
                || BlockBreaking.hardness(block) < 0 || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()
                || Blocks.type(world, at.x, at.y, at.z) != block || Blocks.base(world, at.x, at.y, at.z) != pos
                || Assemblies.parts(world, pos).length != 0) return null;
        var fixture = FieldFixtures.laser(world, pos, block, player.getUuid());
        if (fixture == null || !fixture.spaces().contains(pos)) return null;
        var eye = TargetUtil.getLook(ref, ref.getStore()).getPosition();
        for (long cell : fixture.spaces()) {
            if (!DrillFixture.inReach(eye, FieldRay.RAIL_RANGE, cell) || !DrillFixture.dry(world, cell)) return null;
        }
        for (long cell : fixture.supports()) {
            if (!DrillFixture.inReach(eye, FieldRay.RAIL_RANGE, cell) || !DrillFixture.dry(world, cell)) return null;
        }
        return fixture;
    }

    @Nullable
    private Target survey(Vector3i at, BlockType block, boolean cutting) {
        if (block == null) return null;
        FieldFixtures.Fixture fixture = null;
        if (!WorkBlocks.ordinary(block)) {
            if (!cutting || (fixture = fixture(at, block)) == null) return null;
        }
        String product = cutting && fixture == null ? BeamMaterials.refine(block.getId()) : null;
        if (fixture == null && product == null && FieldHarvest.measure(world, at.x, at.y, at.z, false) == null) return null;
        var loot = cutting && fixture == null ? RuneHarvest.inspect(block, held, product) : null;
        if (loot == null) loot = product == null ? HarvestLoot.inspect(block, false, 0) : HarvestLoot.single(product, 0);
        if (loot == null || loot.maximum().isEmpty() || !loot.maximum().getFirst().isValid()) return null;
        var section = Blocks.sectionRef(world, at.x, at.y, at.z);
        if (section == null) return null;
        var cells = section.getStore().getComponent(section, BlockSection.getComponentType());
        return cells == null ? null : new Target(at, block, cells, cells.getLocalChangeCounter(), loot,
            loot.maximum().getFirst().getItemId(), fixture);
    }

    private boolean unchanged(Target target) {
        var at = target.at;
        long pos = BlockPos.pack(at.x, at.y, at.z);
        if (target.fixture == null) {
            if (!allowed(at, Kind.BREAK, target.product)) return false;
        } else {
            for (long p : target.fixture.spaces()) {
                if (!allowed(new Vector3i(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)), Kind.BREAK, target.product)) return false;
            }
            for (long p : target.fixture.supports()) {
                if (!allowed(new Vector3i(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)), Kind.USE, target.product)) return false;
            }
        }
        var section = Blocks.sectionRef(world, at.x, at.y, at.z);
        if (section == null || section.getStore().getComponent(section, BlockSection.getComponentType()) != target.section
                || target.section.getLocalChangeCounter() != target.revision || !current()) return false;
        if (target.fixture != null) return target.fixture.same(fixture(at, target.block));
        if (!EquipmentWork.plain(world, pos, target.block) || EquipmentWork.supportsNeighbour(world, pos, target.block)
                || Assemblies.parts(world, pos).length != 0) return false;
        var data = section.getStore().getComponent(section, BlockComponentSection.getComponentType());
        return data == null || !data.hasBlockComponents(ChunkUtil.indexBlock(at.x, at.y, at.z));
    }

    /** Keep damage and break events separate. A denied damage tick cannot advance progress. */
    private float damage(Target target, float progress, float strength) {
        if (!unchanged(target)) return 0;
        var event = new DamageBlockEvent(world.getChunkStore(), held, new Vector3i(target.at), target.block, progress, strength);
        ref.getStore().invoke(ref, event);
        if (event.isCancelled() || !Float.isFinite(event.getDamage()) || !held.equals(event.getItemInHand())
                || event.getChunkGrid() != world.getChunkStore() || !target.at.equals(event.getTargetBlock())
                || event.getBlockType() != target.block || !unchanged(target)
                || beam && !aimed(target.at)) return 0;
        return event.getDamage();
    }

    private boolean remove(Target target, boolean collect) {
        var at = target.at;
        long pos = BlockPos.pack(at.x, at.y, at.z);
        var grid = world.getChunkStore();
        boolean approved = target.fixture != null ? target.fixture.consult(world, player, held) : QuarryGround.checkBreak(world, pos, () -> {
            var event = new BreakBlockEvent(grid, held, new Vector3i(at), target.block);
            ref.getStore().invoke(ref, event);
            return !event.isCancelled() && event.getChunkGrid() == grid && at.equals(event.getTargetBlock())
                && event.getBlockType() == target.block && held.equals(event.getItemInHand());
        });
        if (!approved || !unchanged(target) || at.equals(ray.block()) && !aimed(at)) return false;
        var section = Blocks.sectionRef(world, at.x, at.y, at.z);
        if (section == null) return false;
        var drops = RuneHarvest.roll(target.loot);
        if (!BlockOperations.setBlock(grid, section, at.x, at.y, at.z, BlockType.EMPTY_ID, BlockType.EMPTY,
                RotationTuple.NONE_INDEX, FillerBlockUtil.NO_FILLER, target.fixture == null ? FLAGS : FIXTURE_FLAGS)) return false;
        if (target.fixture == null) QuarryGround.protect(world, pos);
        else for (long part : target.fixture.spaces()) QuarryGround.protect(world, part);
        // Roll once. A partially filled stack can take a prefix. Only the remainder falls at the source.
        var bag = collect && current() ? ContainerPort.of(InventoryComponent.getCombined(
            ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK)) : null;
        for (var drop : drops) {
            int sent = bag == null ? 0 : bag.insert(drop, false);
            if (sent < drop.getQuantity()) DroppedItems.drop(world, at.x + .5, at.y + .5, at.z + .5,
                drop.withQuantity(drop.getQuantity() - sent));
        }
        return true;
    }

    /** A burst must break its impact cell before reaching neighbours. Every secondary cell has its own veto. */
    private boolean burst(Vector3i center) {
        if (!shatter(center, 0)) return false;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = -3; dy <= 3; dy++) {
                    int distance = dx * dx + dy * dy + dz * dz;
                    if (distance == 0 || distance > 9) continue;
                    if (!current()) return false;
                    shatter(new Vector3i(center).add(dx, dy, dz), distance);
                }
            }
        }
        return true;
    }

    private boolean shatter(Vector3i at, int distance) {
        var block = Blocks.type(world, at.x, at.y, at.z);
        if (block == null || block == BlockType.EMPTY
                || distance > 0 && BlockBreaking.hardness(block) > 6 - Math.sqrt(distance)) return false;
        var target = survey(at, block, false);
        return target != null && damage(target, 0, 100f) > 0 && remove(target, false);
    }
}
