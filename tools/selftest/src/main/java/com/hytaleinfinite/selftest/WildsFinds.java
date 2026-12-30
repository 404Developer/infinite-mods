package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.blockspawner.BlockSpawnerTable;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockEntity;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.WildsLoot;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Pick winning positions and UUIDs, leaving production odds and the server's own loot system unchanged. */
final class WildsFinds {
    static final String TABLE = "Zone1_Goblin_Tier3", ROLE = "Trork_Unarmed";
    private final World world;
    private final BiConsumer<Boolean,String> check;
    private Ref<EntityStore> scout;
    private ItemStack expected;

    WildsFinds(World world, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.check = check;
    }

    private Vector3i spot(boolean winning) {
        for (int x = 2051; x <= 2076; x++) for (int z = 2064; z <= 2076; z++) {
            if (WildsLoot.stash(world.getWorldConfig().getSeed(),x,221,z,TABLE) == winning) return new Vector3i(x,221,z);
        }
        throw new AssertionError("No stash trial position");
    }

    void generate(boolean winning) {
        generate(world,spot(winning));
    }

    static void generate(World world, Vector3i p) {
        Blocks.place(world,p.x,p.y-1,p.z,"Rock_Stone",Direction.UP);
        var entry = BlockSpawnerTable.getAssetMap().getAsset(TABLE).getEntries().get(.5);
        var section = Blocks.sectionRef(world,p.x,p.y,p.z);
        var store = world.getChunkStore().getStore();
        var type = BlockType.getAssetMap().getAsset(entry.getBlockName());
        var id = BlockType.getAssetMap().getIndex(entry.getBlockName());
        var config = world.getWorldConfig();
        boolean resolve = config.isBlockSpawnersResolved();
        config.setBlockSpawnersResolved(true);
        try {
            BlockOperations.setBlock(world.getChunkStore(),section,p.x,p.y,p.z,id,type,0,0,
                SetBlockSettings.NO_SEND_PARTICLES | SetBlockSettings.NO_UPDATE_STATE);
            BlockEntity.setBlockEntity(store,section,store.getComponent(section,BlockComponentSection.getComponentType()),
                p.x,p.y,p.z,type,0,entry.getBlockComponents().clone());
        } finally { config.setBlockSpawnersResolved(resolve); }
    }

    private void chest(boolean winning) {
        var p = spot(winning);
        var chest = BlockModule.getComponent(ItemContainerBlock.getComponentType(),world,p.x,p.y,p.z);
        check.accept(chest != null, "Wilderness / Real stash container");
        var stock = Containers.stacks(chest.getItemContainer());
        var packs = stock.stream().filter(s -> Pack.FIELD.equals(s.getItemId())).toList();
        check.accept(packs.size() == (winning ? 1 : 0) && stock.size() > packs.size(),
            "Wilderness / Preserve native loot with exactly " + (winning ? 1 : 0) + " packs / " + stock);
        if (winning) check.accept(Pack.read(packs.getFirst()).items().getItemStack((short)0).getQuantity() == 3,
            "Wilderness / Trail supplies");
    }

    void spawn() {
        UUID candidate;
        do { candidate = UUID.randomUUID(); } while (!WildsLoot.scout(candidate, ROLE));
        scout = spawn(world,candidate,new Vector3d(2059.5,221.05,2057.5));
        check.accept(scout != null && scout.isValid(), "Wilderness / Spawn rare scout");
    }

    static Ref<EntityStore> spawn(World world, UUID id, Vector3d point) {
        var npc = NPCPlugin.get();
        var mob = npc.spawnEntity(world.getEntityStore().getStore(),npc.getIndex(ROLE),point,new Rotation3f(),null,
            (body, holder, store) -> holder.putComponent(UUIDComponent.getComponentType(),new UUIDComponent(id)),null);
        return mob == null ? null : mob.first();
    }

    void kill() {
        var armour = scout.getStore().getComponent(scout, InventoryComponent.Armor.getComponentType());
        check.accept(armour != null, "Wilderness / Scout armour inventory");
        expected = armour.getInventory().getItemStack((short)ItemArmorSlot.Chest.getValue());
        var bag = Pack.read(expected);
        check.accept(bag != null && bag.fitted("Stowage_Bedroll"), "Wilderness / Real equipped pack " + expected);
        check.accept(Creatures.hurt(world,scout,"Physical",10000), "Wilderness / Ordinary scout death");
    }

    void dropped() {
        int count = 0;
        for (var ref : DroppedItems.within(world,new Vector3d(2052,218,2050),new Vector3d(2065,226,2063))) {
            var item = ref.getStore().getComponent(ref, ItemComponent.getComponentType());
            if (item != null && expected.equals(item.getItemStack())) count++;
        }
        check.accept(count == 1,"Wilderness / Exact equipped shell drops once / " + count);
    }

    void verify() { chest(true); chest(false); }
}
