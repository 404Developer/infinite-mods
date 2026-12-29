package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.ExplosionConfig;
import com.hypixel.hytale.server.core.entity.ExplosionUtils;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import com.hytaleinfinite.api.world.Direction;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import org.bson.BsonDocument;
import org.joml.Vector3d;

/** Exercise the engine's selector, damage dispatch and drop handling, including a clock from Kinetic. */
record LatticeBlastTests(SelfTest test,World world,int x,int y,int z) {
    private static final String CASE="Kinetic_Toolbox_Red", LABEL="Field samples", ORE="Ingredient_Bar_Copper";
    private static final String INPUT="Lattice_Singularity", OUTPUT="Lattice_Entangled_Singularity";

    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice blast • "+label); }

    private Vector3d at(int offset) { return new Vector3d(x+.5,y+.5,z+offset+.5); }

    private Ref<EntityStore> drop(int offset,String id) {
        return DroppedItems.spawn(world,at(offset).add(.7,0,0),new Vector3d(),new ItemStack(id));
    }

    private void inspect(int offset,boolean paired,String label) {
        var items=new ArrayList<ItemStack>();
        for (var ref:DroppedItems.within(world,at(offset).sub(3,2,3),at(offset).add(3,3,3))) {
            if (!ref.isValid()) continue;
            var item=ref.getStore().getComponent(ref,ItemComponent.getComponentType());
            if (item!=null && item.getItemStack().getItemId().startsWith("Lattice_")) items.add(item.getItemStack());
        }
        boolean intact=items.size()==2 && items.stream().anyMatch(s->INPUT.equals(s.getItemId()))
            && items.stream().anyMatch(s->"Lattice_Rift_Dust".equals(s.getItemId()));
        // The two physical keys can merge before this delayed inspection.
        int quantity=items.stream().mapToInt(ItemStack::getQuantity).sum();
        var pair=new com.hypixel.hytale.codec.KeyedCodec<>("LatticePair",com.hypixel.hytale.codec.Codec.STRING);
        String id=items.isEmpty() ? null : items.getFirst().getFromMetadataOrNull(pair);
        boolean keys=quantity==2 && id!=null && id.length()==36 && items.stream().allMatch(s->
            OUTPUT.equals(s.getItemId()) && id.equals(s.getFromMetadataOrNull(pair))
            && s.withQuantity(1).equals(items.getFirst().withQuantity(1)));
        check(paired ? keys : intact,label+" ("+quantity+" items in "+items.size()+" drops)");
    }

    /** Isolate destructive mode to the disposable second process, then restore its settings. */
    void terrain() {
        final String key="infinite.lattice.chargeBlockDamage",chest="Lattice_Sky_Stone_Chest",cargo="Ingredient_Bar_Iron";
        if (!check(Blocks.type(world,x,y-1,z)!=null,"blast samples are in a loaded section")) return;
        String before=System.getProperty(key);
        for (int i=-4;i<=4;i++) for (int j=-4;j<=4;j++)
            test.place(x+i,y-1,z+j,"Rock_Bedrock",Direction.UP);
        for (int gap:new int[]{0,13}) {
            test.place(x,y,z+gap,"Lattice_Pulse_Charge",Direction.UP);
            test.place(x-1,y,z+gap,"Signals_Constant",Direction.UP);
        }
        test.place(x+1,y,z,chest,Direction.UP);
        test.place(x,y,z-1,CASE,Direction.UP);
        test.place(x,y,z+3,"Rock_Stone",Direction.UP);
        test.place(x,y,z+1,"Rock_Stone",Direction.UP);
        test.place(x,y+1,z,"Rock_Volcanic",Direction.UP);
        test.place(x,y-1,z+14,"Rock_Bedrock",Direction.UP);
        test.place(x,y,z+14,"Throwable_Explosive_Barrel",Direction.UP);
        // Three blocks from the Pulse Charge and two from the barrel. Only
        // the barrel has a four-block radius and a tool for the Metals group.
        test.place(x,y,z+16,"Metal_Goblin_Iron",Direction.UP);
        test.when(()->"Exploding".equals(Blocks.state(world,x,y,z+14)),world.getTps()*4+18,()->check(
            "Exploding".equals(Blocks.state(world,x,y,z+14)) && "Metal_Goblin_Iron".equals(Blocks.type(world,x,y,z+16).getId()),
            "the native barrel enters the primed state before its own blast"));
        test.later(5,()->{
            var source=ItemLookup.find(world,x+1,y,z,null);
            check(source!=null && source.insert(new ItemStack(cargo,17),false)==17,"load the blast sample with seventeen bars");
            var pos=BlockPos.pack(x,y,z-1);
            var shell=Toolbox.CODEC.encode(Toolbox.shellAt(world,pos),new ExtraInfo()).asDocument();
            var display=new ItemDisplayMetadata(Message.raw(LABEL),null);
            shell.put("Label",ItemDisplayMetadata.CODEC.encode(display,new ExtraInfo()));
            check(Toolbox.CODEC.decode(shell,new ExtraInfo()).restoreShell(world,pos)
                && Toolbox.at(world,x,y,z-1).insert(new ItemStack(ORE,17),false)==17,
                "prepare a named Kinetic toolbox with seventeen copper bars");
            System.setProperty(key,"true");
        });
        test.later(world.getTps()*4+19,()->{
            if (before==null) System.clearProperty(key);
            else System.setProperty(key,before);
            check(Blocks.isClear(Blocks.type(world,x,y,z)) && Blocks.isClear(Blocks.type(world,x+1,y,z))
                && Blocks.isClear(Blocks.type(world,x,y,z+1)) && "Rock_Stone".equals(Blocks.type(world,x,y,z+3).getId())
                && "Rock_Volcanic".equals(Blocks.type(world,x,y+1,z).getId())
                && "Rock_Bedrock".equals(Blocks.type(world,x,y-1,z).getId()),
                "break ordinary stone but preserve volcanic rock, bedrock and stone three blocks away (chest "+Blocks.type(world,x+1,y,z).getId()
                    +", stone "+Blocks.type(world,x,y,z+1).getId()+", hard rock "+Blocks.type(world,x,y+1,z).getId()+", claims "+MachinePermissions.registered()+")");
            int chests=0,bars=0,cases=0,loose=0;
            ItemStack packed=null;
            for (var ref:DroppedItems.within(world,at(0).sub(5,2,5),at(0).add(5,5,5))) {
                if (!ref.isValid()) continue;
                var item=ref.getStore().getComponent(ref,ItemComponent.getComponentType());
                if (item==null) continue;
                var stack=item.getItemStack();
                if (cargo.equals(stack.getItemId())) bars+=stack.getQuantity();
                if (chest.equals(stack.getItemId())) chests+=stack.getQuantity();
                if (ORE.equals(stack.getItemId())) loose+=stack.getQuantity();
                if (CASE.equals(stack.getItemId())) { packed=stack; cases+=stack.getQuantity(); }
            }
            check(chests==1 && bars==17,"the native container scatters exactly one chest and all its contents ("+chests+", "+bars+")");
            var box=packed==null ? null : Toolbox.packed(packed);
            var title=packed==null ? null : packed.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            check(Blocks.isClear(Blocks.type(world,x,y,z-1)) && cases==1 && loose==0 && box!=null
                && box.contents().equals(java.util.List.of(new ItemStack(ORE,17))) && title!=null
                && title.getName()!=null && LABEL.equals(title.getName().getRawText()),
                "one named toolbox retains seventeen copper bars with no loose copy ("+cases+" boxes, "+loose+" loose)");
            var barrel=Blocks.type(world,x,y,z+14);
            check(Blocks.isClear(barrel) && Blocks.isClear(Blocks.type(world,x,y,z+16)),
                "only the second blast reaches the iron beyond charge range ("+barrel.getId()+")");
        });
    }

    private void fuses() {
        final String charge="Lattice_Pulse_Charge";
        int a=x+8,b=x+14;
        for (int i=a-2;i<=b+2;i++) for (int k=-2;k<=2;k++)
            test.place(i,y-1,z+k,"Rock_Stone",Direction.UP);
        test.place(a,y,z,charge,Direction.UP);
        test.place(a,y,z-1,"Signals_Constant",Direction.UP);
        test.place(a+2,y,z,charge,Direction.UP);
        test.place(a-1,y,z,"Rock_Stone",Direction.UP);
        test.place(a-2,y,z,charge,Direction.UP);
        test.place(a,y,z+2,charge,Direction.UP);
        for (var d:new Direction[]{Direction.NORTH,Direction.EAST,Direction.WEST,Direction.SOUTH})
            test.place(b+d.dx,y,z+d.dz,d==Direction.WEST ? "Signals_Constant" : "Rock_Stone",Direction.UP);
        test.place(b,y,z,charge,Direction.UP);
        test.later(17,()->{
            check(java.util.Set.of("Armed","Fuse").contains(Blocks.state(world,a,y,z))
                && Blocks.DEFAULT_STATE.equals(Blocks.state(world,a+2,y,z)),"only the directly powered fuse flashes");
            check(Fluids.set(world,b,y,z,"Water_Source",9),"submerge an already lit charge");
        });
        test.later(36,()->{
            var drops=DroppedItems.within(world,new Vector3d(b-1,y-1,z-1),new Vector3d(b+2,y+3,z+2));
            var stack=drops.size()==1 ? drops.getFirst().getStore().getComponent(drops.getFirst(),ItemComponent.getComponentType()) : null;
            check(Blocks.isClear(Blocks.type(world,b,y,z)) && Fluids.isSource(Fluids.fluid(world,b,y,z))
                && stack!=null && new ItemStack(charge).equals(stack.getItemStack()),"water extinguishes the fuse and returns exactly one charge");
        });
        test.later(world.getTps()*3,()->check(charge.equals(Blocks.withoutState(Blocks.type(world,a,y,z)).getId())
            && java.util.Set.of("Armed","Fuse").contains(Blocks.state(world,a,y,z)),"ordinary fuse is still armed at three seconds"));
        test.later(world.getTps()+8,()->{
            var deny=MachinePermissions.register(c->c.world()==world && c.x()==a && c.y()==y && c.z()==z+2
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            test.later(world.getTps()*4,()->{
                deny.close();
                check(Blocks.isClear(Blocks.type(world,a,y,z)) && Blocks.isClear(Blocks.type(world,a+2,y,z)),
                    "a nearby charge burns on a short fuse even with terrain damage disabled");
                check(charge.equals(Blocks.type(world,a-2,y,z).getId()) && charge.equals(Blocks.type(world,a,y,z+2).getId()),
                    "the chain stops at a wall or a denied claim");
            });
        });
        int c=x+20;
        test.place(c+1,y,z,charge,Direction.UP);
        test.later(9,()->{
            var blast=ExplosionConfig.CODEC.decode(BsonDocument.parse("""
                {"DamageEntities":false,"BlockDamageRadius":3,"DamageBlocks":true,"DetonateExplosiveBlocks":true}
                """),new ExtraInfo());
            ExplosionUtils.performExplosion(Damage.NULL_SOURCE,new Vector3d(c+.5,y+.5,z+.5),new Rotation3f(),
                blast,null,world.getEntityStore().getStore(),world.getChunkStore().getStore());
            check("Struck".equals(Blocks.state(world,c+1,y,z)),"native block damage triggers the reaction state");
        });
        test.later(45,()->check(Blocks.isClear(Blocks.type(world,c+1,y,z)),"a native blast ignites the short fuse"));
    }

    void build() {
        fuses();
        var store=world.getEntityStore().getStore();
        for (int i=-2;i<=2;i++) for (int j=-3;j<=17;j++)
            test.place(x+i,y-1,z+j,"Rock_Bedrock",Direction.UP);
        var raw=drop(0,INPUT);
        drop(0,"Lattice_Phase_Pearl");
        var control=drop(7,INPUT);
        drop(7,"Lattice_Rift_Dust");
        drop(14,INPUT);
        drop(14,"Lattice_Rift_Dust");
        test.place(x,y,z+14,"Kinetic_Surprise_Clock",Direction.UP);
        test.later(9,()->{
            var time=store.getResource(WorldTimeResource.getResourceType());
            var original=time.getGameTime();
            test.later(13,()->{
                time.setGameTime0(original);
                check(Blocks.isClear(Blocks.type(world,x,y,z+14)),"the powered clock exploded at noon");
                inspect(14,true,"clock reacts with Rift Dust");
                inspect(0,true,"native blast reacts with a Phase Pearl");
                inspect(7,false,"environment damage without a blast leaves the pair intact");
                test.place(x,y,z+13,"air",Direction.UP);
            });
            check(raw.isValid() && control.isValid(),"world contains both exposed singularities");
            DamageSystems.executeDamage(control,store,new Damage(Damage.NULL_SOURCE,
                DamageCause.getAssetMap().getAsset("Environment"),6));
            var blast=ExplosionConfig.CODEC.decode(BsonDocument.parse("""
                {"DamageEntities":true,"EntityDamage":6.0,"EntityDamageRadius":2,
                 "DamageBlocks":false,"DetonateExplosiveBlocks":false}
                """),new ExtraInfo());
            ExplosionUtils.performExplosion(Damage.NULL_SOURCE,at(0),new Rotation3f(),blast,null,store,world.getChunkStore().getStore());
            test.later(4,()->{
                // Apply the noon stimulus when the motor is fitted. The
                // preceding native explosion can stall a tick past 12:00.
                time.setGameTime0(original.truncatedTo(ChronoUnit.DAYS).plusSeconds(12*3600));
                test.place(x,y,z+13,"Kinetic_Creative_Motor",Direction.SOUTH);
            });
        });
    }
}
