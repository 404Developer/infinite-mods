package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import org.joml.Vector3i;

/** Check the actual result after the break or harvest interaction has settled. */
public final class PhaseYield extends EntityEventSystem<EntityStore,UseBlockEvent.Post> {
    private static final Map<World,Set<Long>> PENDING=Collections.synchronizedMap(new WeakHashMap<>());

    PhaseYield() { super(UseBlockEvent.Post.class); }
    @Override public Query<EntityStore> getQuery() { return Player.getComponentType(); }

    private static boolean tool(ItemStack hand) {
        return !ItemStack.isEmpty(hand) && !hand.isBroken() && switch(hand.getItemId()) {
            case "Lattice_Phase_Pickaxe","Lattice_Phase_Shovel","Lattice_Phase_Hoe","Lattice_Phase_Axe" -> true;
            default -> false;
        };
    }

    private static boolean crop(BlockType type) {
        return type!=null && type.getGathering()!=null && type.getGathering().isHarvestable()
            && type.getGathering().getHarvest()!=null && Blocks.withoutState(type).getId().startsWith("Plant_Crop_");
    }

    private static boolean eligible(BlockType block,ItemStack hand) {
        if (block==null || !tool(hand)) return false;
        if (crop(block)) return true;
        if (block.getBlockEntity()!=null) return false;
        var id=block.getId();
        if (id.startsWith("Plant_Leaves_"))
            return block.getGathering()!=null && block.getGathering().getSoft()!=null;
        return (id.startsWith("Ore_") || id.contains("_Ore_") || id.endsWith("_Ore")
            || id.equals("Lattice_Prism_Cluster") || id.equals(PrismGrowth.CLUSTER)
            || id.equals("Soil_Gravel")) && BlockBreaking.effective(block,hand);
    }

    private static List<ItemStack> table(String list,String direct) {
        if (list!=null && !list.isBlank()) return ItemModule.get().getRandomItemDrops(list);
        return direct==null || direct.isBlank() ? List.of() : List.of(new ItemStack(direct));
    }

    public static ItemStack bonus(BlockType block,ItemStack held,RandomGenerator random) {
        if (!eligible(block,held) || random.nextInt(3)!=0) return ItemStack.EMPTY;
        String id=block.getId();
        var gathering=block.getGathering();
        List<ItemStack> drops;
        if (crop(block)) {
            var harvest=gathering.getHarvest();
            drops=table(harvest.getDropListId(),harvest.getItemId());
        } else if (id.startsWith("Plant_Leaves_")) {
            var soft=gathering.getSoft();
            drops=table(soft.getDropListId(),soft.getItemId());
        } else drops=BlockBreaking.drops(block,id);
        for (var stack:drops) {
            if (ItemStack.isEmpty(stack) || !stack.isValid() || stack.getItem().getMaxStack()<=1
                || stack.getMaxDurability()>0 || Containers.holdsItems(stack) || stack.getItemId().equals(id)) continue;
            String product=stack.getItemId();
            if (crop(block) && !product.startsWith("Plant_Crop_")) continue;
            if (stack.getItem().hasBlockType() && !product.equals("Rubble_Stone") && !crop(block)) continue;
            return stack.withQuantity(1);
        }
        return ItemStack.EMPTY;
    }

    static void broken(World world,PlayerRef actor,BreakBlockEvent event) {
        if (event.getChunkGrid()!=world.getChunkStore()) return;
        submit(world,actor,event.getTargetBlock(),event.getBlockType(),event.getItemInHand(),event);
    }

    @Override public void handle(int i,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                 CommandBuffer<EntityStore> commands,UseBlockEvent.Post event) {
        if (!crop(event.getBlockType()) || chunk.getComponent(i,Player.getComponentType()).getGameMode()==GameMode.Creative)
            return;
        var world=store.getExternalData().getWorld();
        var bar=chunk.getComponent(i,InventoryComponent.Hotbar.getComponentType());
        if (event.getChunkGrid()!=world.getChunkStore() || bar==null || bar.getActiveSlot()<0) return;
        submit(world,chunk.getComponent(i,PlayerRef.getComponentType()),event.getTargetBlock(),event.getBlockType(),
            bar.getInventory().getItemStack(bar.getActiveSlot()),null);
    }

    private static void submit(World world,PlayerRef actor,Vector3i target,BlockType block,ItemStack hand,BreakBlockEvent cut) {
        if (actor==null || target==null || !eligible(block,hand)) return;
        if (cut!=null && Blocks.type(world,target.x,target.y,target.z)!=block) return;
        var p=new Vector3i(target);
        // Both use and break can report the same plant in one turn. Each world owns its set.
        var pending=PENDING.computeIfAbsent(world,w->new HashSet<>());
        long pos=BlockPos.pack(p.x,p.y,p.z);
        if (pending.contains(pos)) return;
        var contact=new MachinePermissions.Contact(world,actor.getUuid(),p.x,p.y,p.z,Direction.DOWN,
            cut==null ? MachinePermissions.Kind.USE : MachinePermissions.Kind.BREAK,hand.getItemId(),block,hand,"");
        if (MachinePermissions.check(contact)==MachinePermissions.Decision.DENY || !pending.add(pos)) return;
        world.execute(()->{
            pending.remove(pos);
            if (cut!=null && (cut.isCancelled() || cut.getBlockType()!=block || !p.equals(cut.getTargetBlock()))) return;
            var after=Blocks.type(world,p.x,p.y,p.z);
            if (after!=BlockType.EMPTY && (cut!=null || after==null || after==block || crop(after)
                || Blocks.withoutState(after)!=Blocks.withoutState(block))) return;
            var extra=bonus(block,hand,ThreadLocalRandom.current());
            if (!ItemStack.isEmpty(extra)) DroppedItems.drop(world,p.x+.5,p.y+.5,p.z+.5,extra);
        });
    }
}
