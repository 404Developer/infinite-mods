package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.BenchType;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.lattice.PhaseLoot;
import com.hytaleinfinite.lattice.PhaseYield;
import java.util.List;
import java.util.Random;
import org.joml.Vector3d;
import org.joml.Vector3i;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.interaction.MachinePermissions;

record LatticePhaseToolTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String what) { test.expect(ok,"Lattice Phase tools • "+what); }

    private boolean matching(ItemStack original,ItemStack refit,float factor) {
        var first=original.getItem().getTool();
        var second=refit.getItem().getTool();
        if (first==null || second==null) return first==second;
        if (first.getSpecs().length!=second.getSpecs().length) return false;
        for (var spec:first.getSpecs()) {
            if (java.util.Arrays.stream(second.getSpecs()).noneMatch(s->
                s.getGatherType().equals(spec.getGatherType()) && s.getQuality()==spec.getQuality()
                    && s.isIncorrect()==spec.isIncorrect()
                    && Math.abs(spec.getPower()*factor-s.getPower())<.00001)) return false;
        }
        var a=first.getDurabilityLossBlockTypes();
        var b=second.getDurabilityLossBlockTypes();
        if (a==null || b==null) return a==b;
        if (a.length!=b.length) return false;
        for (int j=0;j<a.length;j++) {
            if (a[j].getDurabilityLossOnHit()!=b[j].getDurabilityLossOnHit()
                || !java.util.Arrays.equals(a[j].getBlockSets(),b[j].getBlockSets())) return false;
        }
        return true;
    }

    private void tools() {
        var bills=MachineRecipes.automatic(BenchType.Crafting);
        for (String kind:List.of("Sword","Pickaxe","Axe","Shovel","Hoe")) {
            String key=switch(kind) {
                case "Axe" -> "Tool_Hatchet";
                case "Sword" -> "Weapon_Sword";
                default -> "Tool_"+kind;
            };
            var iron=new ItemStack(key+"_Iron");
            var phase=new ItemStack("Lattice_Phase_"+kind);
            check(phase.getMaxDurability()==3*iron.getMaxDurability() && iron.getMaxDurability()>0,
                kind+" has three times iron durability");
            if (!kind.equals("Sword")) check(matching(iron,phase,1.2f),
                kind+" retains gather types, tier, wear and 120 percent iron mining strength");
            for (String family:List.of("Prism","Ember")) {
                var source=new ItemStack("Lattice_"+family+"_"+kind);
                check(source.getMaxDurability()==iron.getMaxDurability() && matching(iron,source,1),
                    family+" "+kind+" matches iron");
                check(bills.stream().anyMatch(r->r.getPrimaryOutput()!=null
                    && phase.getItemId().equals(r.getPrimaryOutput().getItemId())
                    && MachineRecipes.ingredients(r).stream().anyMatch(q->source.getItemId().equals(q.getItemId()))
                    && MachineRecipes.ingredients(r).stream().anyMatch(q->"Lattice_Phase_Template".equals(q.getItemId()))),
                    family+" "+kind+" can refit on a template");
            }
        }
    }

    private void gathering() {
        var blocks=com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap();
        var wheat=blocks.getAsset("Plant_Crop_Wheat_Block");
        var ripe=wheat.getBlockForState("StageFinal");
        var pick=new ItemStack("Lattice_Phase_Pickaxe");
        for (String[] row:List.of(new String[]{"Ore_Copper_Stone","Pickaxe","Ore_Copper"},
                new String[]{"Lattice_Prism_Cluster","Pickaxe","Lattice_Prism"},
                new String[]{"Lattice_Amethyst_Cluster","Pickaxe","Ingredient_Crystal_Purple"},
                new String[]{"Soil_Gravel","Shovel","Rubble_Stone"})) {
            var gain=PhaseYield.bonus(blocks.getAsset(row[0]),new ItemStack("Lattice_Phase_"+row[1]),new Random(0));
            check(!ItemStack.isEmpty(gain) && gain.getItemId().equals(row[2]) && gain.getQuantity()==1,
                row[1]+" yields a single bonus material from "+row[0]+" ("+gain+")");
        }
        var hoe=new ItemStack("Lattice_Phase_Hoe");
        var wheatDrop=PhaseYield.bonus(ripe,hoe,new Random(0));
        check(!ItemStack.isEmpty(wheatDrop) && wheatDrop.getItemId().equals("Plant_Crop_Wheat_Item")
            && wheatDrop.getQuantity()==1,"ripe wheat yields just one extra crop ("+wheatDrop+")");
        check(ItemStack.isEmpty(PhaseYield.bonus(wheat,hoe,new Random(0)))
            && ItemStack.isEmpty(PhaseYield.bonus(ripe,hoe.withDurability(0),new Random(0)))
            && ItemStack.isEmpty(PhaseYield.bonus(ripe,new ItemStack("Lattice_Prism_Hoe"),new Random(0))),
            "unripe, broken and unmodified tools add nothing");
        var ore=blocks.getAsset("Ore_Copper_Stone");
        check(ItemStack.isEmpty(PhaseYield.bonus(ore,pick,new Random(2)))
            && ItemStack.isEmpty(PhaseYield.bonus(ore,new ItemStack("Lattice_Phase_Sword"),new Random(0)))
            && ItemStack.isEmpty(PhaseYield.bonus(blocks.getAsset("Lattice_Drive"),pick,new Random(0))),
            "no bonus on a missed roll, sword or Drive");
    }

    private void permissions(PretendPlayer hero,short slot,Runnable done) {
        var actor=hero.ref().getReference();
        var store=actor.getStore();
        var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType()).getInventory();
        var shovel=new ItemStack("Lattice_Phase_Shovel");
        var hoe=new ItemStack("Lattice_Phase_Hoe");
        var crop=new Vector3i(x-2,y,z);
        var gravel=new Vector3i(x+2,y,z);
        test.place(gravel.x,y,z,"Soil_Gravel",Direction.UP);
        test.place(crop.x,y-1,z,"Soil_Dirt_Tilled",Direction.UP);
        test.place(crop.x,y,z,"Plant_Crop_Wheat_Block",Direction.UP);
        check(Blocks.setState(world,crop.x,y,z,"StageFinal"),"plant and ripen real wheat");
        var ripe=Blocks.type(world,crop.x,y,z);
        var soil=Blocks.type(world,gravel.x,y,z);
        int[] checked={0,0};
        var guard=MachinePermissions.register(c->{
            if (c.world()==world && c.y()==y && c.z()==z && hero.ref().getUuid().equals(c.builder())) {
                if (c.x()==gravel.x && c.kind()==MachinePermissions.Kind.BREAK && c.action().equals(shovel.getItemId())) {
                    checked[0]++;
                    return MachinePermissions.Decision.DENY;
                }
                if (c.x()==crop.x && c.kind()==MachinePermissions.Kind.USE && c.action().equals(hoe.getItemId())) checked[1]++;
            }
            return MachinePermissions.Decision.PASS;
        });
        try {
            bar.setItemStackForSlot(slot,shovel,false);
            store.invoke(actor,new BreakBlockEvent(world.getChunkStore(),shovel,gravel,soil));
            bar.setItemStackForSlot(slot,hoe,false);
            var manager=store.getComponent(actor,InteractionModule.get().getInteractionManagerComponent());
            var context=InteractionContext.forInteraction(manager,actor,InteractionType.Use,store);
            for (int i=0;i<3;i++)
                store.invoke(actor,new UseBlockEvent.Post(world.getChunkStore(),InteractionType.Use,context,crop,ripe));
            check(checked[0]==1 && checked[1]==1,"one denied cut and one roll for three uses at a single plant "
                +checked[0]+"/"+checked[1]);
            Blocks.place(world,gravel.x,y,z,"air",Direction.UP);
        } finally { guard.close(); }
        test.later(3,()->{
            check(nearby("Rubble_Stone")==0 && nearby("Plant_Crop_Wheat_Item")==0 && Blocks.type(world,crop.x,y,z)==ripe,
                "denied and unchanged targets produce no drops");
            Blocks.place(world,crop.x,y,z,"air",Direction.UP);
            done.run();
        });
    }

    private int nearby(String id) {
        int[] total={0};
        var type=ItemComponent.getComponentType();
        world.getEntityStore().getStore().forEachChunk(type,(chunk,commands)->{
            for (int i=0;i<chunk.size();i++) {
                var item=chunk.getComponent(i,type).getItemStack();
                var tr=chunk.getComponent(i,TransformComponent.getComponentType());
                if (tr!=null && tr.getPosition().distance(x+.5,y+1,z+.5)<7 && !ItemStack.isEmpty(item)
                    && id.equals(item.getItemId())) total[0]+=item.getQuantity();
            }
        });
        return total[0];
    }

    void run(PretendPlayer hero,Runnable done) {
        tools();
        gathering();
        var meat=new ItemStack("Food_Chicken_Raw",2);
        var blade=new ItemStack("Lattice_Phase_Sword");
        var fee=new ItemStack("Rootstock_Inferium_Essence");
        var rolls=List.of(meat,meat,blade,fee);
        check(PhaseLoot.withBonus(rolls,new Random(0)).equals(List.of(meat,meat.withQuantity(1),meat,blade,fee)),
            "one extra per material without repeating weapons, essence or duplicate entries");
        check(PhaseLoot.withBonus(rolls,new Random(4096)).equals(rolls),"unlucky roll preserves the exact list");
        var actor=hero.ref().getReference();
        var store=actor.getStore();
        var mode=store.getComponent(actor,Player.getComponentType()).getGameMode();
        if (mode!=GameMode.Adventure) Player.setGameMode(actor,GameMode.Adventure,store);
        var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        if (bar.getActiveSlot()<0) bar.setActiveSlot((byte)0,actor,store);
        short slot=bar.getActiveSlot();
        var bag=bar.getInventory();
        var before=bag.getItemStack(slot);
        Runnable restore=()->{
            for (int dx=-3;dx<=3;dx++) for (int dz=-3;dz<=3;dz++)
                Blocks.place(world,x+dx,y-1,z+dz,"air",Direction.UP);
            bag.setItemStackForSlot(slot,before,false);
            if (mode!=GameMode.Adventure) Player.setGameMode(actor,mode,store);
            done.run();
        };
        for (int dx=-3;dx<=3;dx++) for (int dz=-3;dz<=3;dz++)
            test.place(x+dx,y-1,z+dz,"Rock_Stone",Direction.UP);
        var pos=new Vector3d(x+.5,y+.05,z+.5);
        var spawn=NPCPlugin.get().spawnNPC(store,"Chicken",null,pos,new Rotation3f());
        if (!test.expect(spawn!=null && spawn.first().isValid(),"Lattice Phase tools • spawned target")) { restore.run(); return; }
        var ref=spawn.first();
        var role=store.getComponent(ref,NPCComponent.getComponentType()).getRole();
        var hit=new Damage[1];
        bag.setItemStackForSlot(slot,blade,false);
        Creatures.hurt(world,ref,"Physical",1,actor,d->hit[0]=d);
        check(!PhaseLoot.marked(hit[0]),"no sword effect on a machine attributed to the wielder");
        bag.setItemStackForSlot(slot,new ItemStack("Lattice_Prism_Sword"),false);
        Creatures.hurt(world,ref,"Physical",1,actor,d->{
            d.putMetaObject(Damage.INTERACTION_TYPE,InteractionType.Primary);
            hit[0]=d;
        });
        check(!PhaseLoot.marked(hit[0]),"ordinary sword has no intrinsic bonus");
        bag.setItemStackForSlot(slot,blade.withDurability(0),false);
        Creatures.hurt(world,ref,"Physical",1,actor,d->{
            d.putMetaObject(Damage.INTERACTION_TYPE,InteractionType.Primary);
            hit[0]=d;
        });
        check(!PhaseLoot.marked(hit[0]),"broken Phase Sword grants nothing");
        bag.setItemStackForSlot(slot,blade,false);
        int count=nearby("Food_Chicken_Raw");
        Creatures.hurt(world,ref,"Physical",10000,actor,d->{
            d.putMetaObject(Damage.INTERACTION_TYPE,InteractionType.Primary);
            hit[0]=d;
        });
        bag.setItemStackForSlot(slot,null,false);
        var death=ref.isValid() ? store.getComponent(ref,DeathComponent.getComponentType()) : null;
        check(death!=null && death.getDeathInfo()==hit[0] && PhaseLoot.marked(death.getDeathInfo()),
            "the recorded killing hit remembers the equipped Phase Sword after a hand swap");
        test.when(()->role.hasDroppedDeathItems() && nearby("Food_Chicken_Raw")>count,6*world.getTps(),()->{
            int n=nearby("Food_Chicken_Raw")-count;
            check(role.hasDroppedDeathItems() && n>=1 && n<=3,"one table roll plus at most one extra ("+n+")");
            test.later(4,()->{
                check(nearby("Food_Chicken_Raw")-count==n,"a later native death tick did not repeat this roll");
                permissions(hero,slot,restore);
            });
        });
    }
}
