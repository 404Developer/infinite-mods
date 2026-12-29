package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.ModelParticle;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.hypixel.hytale.server.core.asset.type.itemanimation.config.ItemPlayerAnimations;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.npc.NPCPlugin;
import org.joml.Vector3d;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;

record LatticeToolTests(SelfTest test,World world,int x,int y,int z) {
    private static final String CANNON="Lattice_Matter_Cannon", GUN="Lattice_Colour_Applicator",
        SHOT="Lattice_Lumen_Paintball_Cyan", INK="Lattice_Paintball_Red", WASH="Lattice_Solvent";
    private static final short SLOT=0;
    private void check(boolean ok,String label) { test.expect(ok,"Lattice • "+label); }
    private void place(int i,String name) { test.place(x+i,y,z,"Lattice_"+name,Direction.UP); }
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private ItemStack cartridge(int i) { return node(i).bays().getItemStack(SLOT); }
    void build() {
        place(0,"Charger");
        place(1,"Creative_Energy_Cell");
        place(2,"Cell_Chest");
        place(4,"Cell_Workbench");
        place(6,"Cell_Chest");
        place(7,"Creative_Energy_Cell");
        place(8,"Glass_Cable");
        place(9,"Smart_Cable");
        place(10,"Storage_Monitor");
        place(15,"Wireless_Access_Point");
        place(16,"Creative_Energy_Cell");
        place(17,"Charger");
        place(18,"Smart_Cable");
        place(19,"Smart_Cable");
        place(20,"Wireless_Access_Point");
        test.place(x+8,y,z+1,"Lattice_Interface",Direction.UP);
        test.later(5,()->{
            node(8).configure(Direction.UP,null,3,0);
            node(2).configure(Direction.UP,null,0,0);
            node(6).configure(Direction.UP,null,0,0);
            node(9).configure(Direction.UP,null,3,0);
            node(10).configure(Direction.UP,new ItemStack(INK),0,0);
            node(8).bays().setItemStackForSlot((short)Direction.SOUTH.ordinal(),new ItemStack("Lattice_Cable_Anchor"));
            node(8).bays().setItemStackForSlot((short)(Direction.EAST.ordinal()+6),new ItemStack("Lattice_Facade_Sky_Stone"));
            node(8).changed();
        });
    }
    void load() {
        var bench=node(4);
        bench.bays().setItemStackForSlot(SLOT,ItemEnergy.with(new ItemStack(CANNON),199800,200000));
        bench.card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Speed_Card"));
        check(CellWorkbench.apply(bench).equals("Upgrade installed"),"cannon accepts Speed Card at the workbench");
        var speed=new ItemStack("Lattice_Speed_Card");
        for (int n=2;n<=4;n++) {
            bench.card().setItemStackForSlot(SLOT,speed);
            check(CellWorkbench.apply(bench).equals("Upgrade installed"),"add cannon Speed Card "+n);
        }
        bench.card().setItemStackForSlot(SLOT,speed);
        check(CellWorkbench.apply(bench).equals("Duplicate or full") && !bench.card().isEmpty(),"four is the cannon limit");
        bench.card().clear();
        var cannon=cartridge(4);
        bench.bays().clear();
        var chest=node(2);
        chest.bays().setItemStackForSlot(SLOT,cannon);
        var port=chest.port(Direction.DOWN);
        check(port.insert(new ItemStack("Ingredient_Charcoal"),false)==0
            && port.insert(new ItemStack(SHOT,3),true)==3 && port.extract(1,s->true,true)==null
            && port.insert(new ItemStack(SHOT,3),false)==3
            && port.insert(new ItemStack("Ingredient_Bar_Gold",2),false)==2,"cannon accepts only valid ammunition");
        var loaded=cartridge(2);
        chest.bays().clear();
        check(node(0).port(Direction.DOWN).insert(loaded,false)==1,"a pipe loads a partly charged cannon");
        var dye=node(6);
        dye.bays().setItemStackForSlot(SLOT,ItemEnergy.with(new ItemStack(GUN),1000,200000));
        var fill=dye.port(Direction.DOWN);
        check(fill.insert(new ItemStack("Lattice_Matter_Ball"),false)==0
            && fill.insert(new ItemStack(INK,4),false)==4 && fill.insert(new ItemStack(WASH,3),false)==3,
            "applicator accepts paint and solvent only");
        var wireless=Handheld.pair(node(15),new ItemStack("Lattice_Wireless_Terminal"));
        check(ItemEnergy.get(wireless)==400 && Handheld.link(world,wireless,x+34.5,y+.5,z+.5)==node(15)
                && Handheld.link(world,wireless,x+37.5,y+.5,z+.5)==null,
            "pairing draws starter power and both access points extend one session");
        check(Handheld.reception(node(15),x+18.5,y+.5,z+.5)==40
            && Handheld.reception(node(15),x+34.5,y+.5,z+.5)==280
            && Handheld.reception(node(15),Double.NaN,y,z)<0,
            "charge by the nearest usable access point at two and fourteen blocks");
        bench.bays().setItemStackForSlot(SLOT,wireless);
        var upgrade=new ItemStack("Lattice_Energy_Card");
        bench.card().setItemStackForSlot(SLOT,upgrade);
        check(CellWorkbench.apply(bench).equals("Upgrade installed")
            && CellWorkbench.remove(bench,upgrade,true).equals("Card returned to tray")
            && CellWorkbench.apply(bench).equals("Upgrade installed"),"wireless battery upgrade is removable");
        bench.card().setItemStackForSlot(SLOT,upgrade);
        check(CellWorkbench.apply(bench).equals("Upgrade installed"),"add a second wireless battery");
        bench.card().setItemStackForSlot(SLOT,upgrade);
        check(CellWorkbench.apply(bench).equals("Already upgraded") && !bench.card().isEmpty(),"retain an excess third card");
        bench.card().clear();
        bench.bays().setItemStackForSlot(SLOT,ItemEnergy.with(cartridge(4),3_100_000,4_800_000));
        check(CellWorkbench.remove(bench,upgrade,true).equals("Card returned to tray")
            && ItemEnergy.get(cartridge(4))==3_100_000 && CellWorkbench.apply(bench).equals("Upgrade installed"),
            "remove just one card below its threshold");
        var high=ItemEnergy.with(cartridge(4),4_799_980,4_800_000);
        bench.bays().setItemStackForSlot(SLOT,high);
        check(CellWorkbench.remove(bench,upgrade,true).startsWith("Discharge"),"cannot discard stored power on removal");
        var add=new ItemStack("Lattice_Crafting_Terminal");
        var remove=new ItemStack("Lattice_Terminal");
        bench.card().setItemStackForSlot(SLOT,add);
        check(CellWorkbench.apply(bench).equals("Terminal exchanged") && remove.equals(bench.card().getItemStack(SLOT))
            && cartridge(4).getItemId().equals("Lattice_Wireless_Crafting_Terminal")
            && cartridge(4).getItem().getTranslationKey().equals(cartridge(4).getFromMetadataOrNull(
                ItemDisplayMetadata.KEYED_CODEC).getName().getMessageId()),"wireless crafting panel replaces the default name");
        var radio=cartridge(4);
        var tray=new SimpleItemContainer((short)9);
        tray.setItemStackForSlot(SLOT,new ItemStack("Lattice_Prism",7),false);
        var busy=radio.withMetadata("LatticeTray",SimpleItemContainer.CODEC,tray);
        bench.bays().setItemStackForSlot(SLOT,busy,false);
        check(CellWorkbench.apply(bench).startsWith("Empty") && busy.equals(cartridge(4))
                && remove.equals(bench.card().getItemStack(SLOT)),"retain a populated wireless grid on downgrade");
        var named=radio.withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(Message.raw("Shoreline"),null));
        bench.bays().setItemStackForSlot(SLOT,named,false);
        check(CellWorkbench.apply(bench).equals("Terminal exchanged") && add.equals(bench.card().getItemStack(SLOT))
            && cartridge(4).getItemId().equals("Lattice_Wireless_Terminal")
            && CellWorkbench.apply(bench).equals("Terminal exchanged") && remove.equals(bench.card().getItemStack(SLOT))
            && ItemEnergy.get(cartridge(4))==4_799_980 && Handheld.link(world,cartridge(4),x+34.5,y+.5,z+.5)==node(15),
            "reversible panel exchange keeps pairing and both cards");
        var exchanged=cartridge(4);
        bench.bays().clear();
        bench.card().clear();
        check(node(17).port(Direction.DOWN).insert(exchanged,false)==1,"Charger accepts a wireless terminal");
        check(node(10).online() && node(8).channels()==1 && Blocks.state(world,x+8,y,z).startsWith("C3Shell"),
            "only the chest consumes a channel on the painted monitor network ("+Blocks.state(world,x+8,y,z)+")");
    }

    void restart() {
        check(node(8).visibleParts()==2 && node(10).visibleParts()==1 && node(10).online()
            && !Device.at(world,x+8,y,z+1).online() && Blocks.state(world,x+8,y,z).matches("C3Shell[0-9]+Rung")
            && LatticeFacadeTests.panels(world,x+8,y,z)==1<<Direction.EAST.ordinal()
            && Blocks.type(world,x+8,y,z).getMovementSettings().isClimbable(),
            "facade, anchor and monitor props survive restart, only anchor breaks the branch ("+
                node(8).visibleParts()+", "+node(10).visibleParts()+", "+Blocks.state(world,x+8,y,z)+")");
        var terminal=node(17).result().getItemStack(SLOT);
        check(ItemEnergy.get(terminal)==4_800_000 && terminal.getItemId().equals("Lattice_Wireless_Crafting_Terminal")
            && "Shoreline".equals(terminal.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC).getName().getRawText())
            && Handheld.link(world,terminal,x+34.5,y+.5,z+.5)==node(15),
            "upgraded terminal reaches capacity without losing its network binding");
        var output=node(0).result().getItemStack(SLOT);
        check(ItemEnergy.get(output)==200000 && output.getItemId().equals(CANNON) && ItemStack.isEmpty(cartridge(0)),
            "Charger stops exactly at capacity, transfers once and survives restart");
        check(node(10).online() && Blocks.state(world,x+9,y,z).startsWith("C3Join"),
            "cable tint and signal path survive restart ("+Blocks.state(world,x+9,y,z)+", "+node(10).online()+")");
        var port=node(6).port(Direction.UP);
        var ink=port.extract(12,s->s.getItemId().equals(INK),true);
        check(!ItemStack.isEmpty(ink) && ink.getQuantity()==4 && ItemEnergy.get(cartridge(6))==1000,
            "magazine keeps both ammo and energy on disk");
    }

    void use(PretendPlayer player,Runnable done) {
        var actor=player.ref().getReference();
        var store=actor.getStore();
        var active=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=active.getInventory();
        short slot=active.getActiveSlot();
        var head=store.getComponent(actor,HeadRotation.getComponentType());
        var old=new Rotation3f(head.getRotation());
        player.stand(x+.5,y-1,z+3.5);
        head.setRotation(Rotation3f.lookAt(1,0,0));
        int h=(int)Math.floor(BlockHit.eye(store,actor).y);
        int a=x+4,b=z+3;
        test.place(a,h,b,"Rock_Stone_Cobble",Direction.UP);
        var cannon=node(0).result().getItemStack(SLOT);
        node(0).result().clear();
        bar.setItemStackForSlot(slot,cannon,false);
        check(Handheld.open(player.ref(),bar,slot)!=null,"the active cannon has a portable magazine");
        try (var deny=MachinePermissions.register(c->c.world()==world && c.x()==a-1 ?
                MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            String result=Handheld.activate(player.ref(),false);
            check(!result.isEmpty() && cannon.equals(bar.getItemStack(slot))
                && Blocks.type(world,a-1,h,b)==BlockType.EMPTY,"denied splashes return ammunition and energy");
        }
        String fired=Handheld.activate(player.ref(),false);
        var spent=bar.getItemStack(slot);
        var tint=Blocks.state(world,a-1,h,b);
        check(fired.isEmpty() && tint.equals("Lumen_Cyan") && ItemEnergy.get(spent)==195200
            && Direction.UP.toWorld(Blocks.rotation(world,a-1,h,b))==Direction.WEST,
            "luminous shot attaches to the struck face and three rounds cap a four-card shot ("+fired+" / "+tint+")");
        var layers=com.hytaleinfinite.lattice.PaintLayer.at(world,a-1,h,b);
        check(layers!=null && layers.count()==1 && layers.count(Direction.WEST)==1,
            "one boosted shot spends one round and leaves one mark");
        String again=Handheld.activate(player.ref(),false);
        layers=com.hytaleinfinite.lattice.PaintLayer.at(world,a-1,h,b);
        check(again.isEmpty() && layers!=null && layers.count()==2 && layers.count(Direction.WEST)==2
            && ItemEnergy.get(bar.getItemStack(slot))==192000,
            "second shot uses the two-round boost and preserves both marks ("+again+")");
        check(Handheld.activate(player.ref(),true).contains("Gold"),"secondary cycles ammunition types");
        var gold=bar.getItemStack(slot);
        bar.setItemStackForSlot(slot,cartridge(6),false);
        node(6).bays().clear();
        String changed=Handheld.activate(player.ref(),false);
        check(changed.isEmpty() && Blocks.state(world,a-1,h,b).equals("Ink_Red_L12"),
            "ordinary top layer keeps the previous luminous mark at level twelve ("+changed+")");
        Handheld.activate(player.ref(),true);
        var stance=store.getComponent(actor,com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent.getComponentType()).getMovementStates();
        var oldCrouch=stance.crouching;
        stance.crouching=true;
        try {
            String picked=Handheld.activate(player.ref(),false);
            String previous=Handheld.activate(player.ref(),true);
            check(picked.contains("Red") && previous.contains("Solvent") && ItemEnergy.get(bar.getItemStack(slot))==900
                && Blocks.state(world,a-1,h,b).equals("Ink_Red_L12"),"pick the mark then step back without spending paint ("+picked+" / "+previous+")");
        } finally { stance.crouching=oldCrouch; }
        String cleaned=Handheld.activate(player.ref(),false);
        check(cleaned.isEmpty() && Blocks.type(world,a-1,h,b)==BlockType.EMPTY && ItemEnergy.get(bar.getItemStack(slot))==800,
            "solvent clears the mark ("+cleaned+")");
        var applicator=bar.getItemStack(slot);
        bar.setItemStackForSlot(slot,new ItemStack("Lattice_Entropy_Manipulator"),false);
        check(Handheld.activate(player.ref(),false).contains("Charge") && Blocks.type(world,a,h,b).getId().equals("Rock_Stone_Cobble"),
            "discharged tool cannot mutate the world");
        bar.setItemStackForSlot(slot,ItemEnergy.with(bar.getItemStack(slot),9600,200000),false);
        String heat=Handheld.activate(player.ref(),false);
        check(heat.isEmpty() && Blocks.type(world,a,h,b).getId().equals("Rock_Stone"),"heat turns cobble to stone ("+heat+")");
        String kindled=Handheld.activate(player.ref(),false);
        var fire=Fluids.fluid(world,a-1,h,b);
        check(kindled.isEmpty() && Blocks.type(world,a,h,b).getId().equals("Rock_Stone")
            && fire!=null && "Fire".equals(fire.getId()) && ItemEnergy.get(bar.getItemStack(slot))==6400,
            "heat on finished rock lights only the exposed face for one payment ("+kindled+")");
        Fluids.set(world,a-1,h,b,null,0);
        test.place(a,h,b,"air",Direction.UP);
        Fluids.set(world,a,h,b,"Water_Source",9);
        String ice=Handheld.activate(player.ref(),true);
        check(ice.isEmpty() && Blocks.type(world,a,h,b).getId().equals("Rock_Ice") && Fluids.fluid(world,a,h,b)==null,
            "cooling replaces source water with ice ("+ice+")");
        String melt=Handheld.activate(player.ref(),false);
        check(melt.isEmpty() && Blocks.type(world,a,h,b)==BlockType.EMPTY && Fluids.isSource(Fluids.fluid(world,a,h,b)),
            "heating ice returns the source ("+melt+")");
        check(Handheld.activate(player.ref(),false).isEmpty() && Fluids.fluid(world,a,h,b)==null,
            "heating water evaporates it");
        player.stand(x+9.5,y-1,z+3.5);
        head.setRotation(Rotation3f.lookAt(0,0,-1));
        bar.setItemStackForSlot(slot,applicator,false);
        Handheld.activate(player.ref(),true);
        String red=Handheld.activate(player.ref(),false);
        check(red.isEmpty(),"applicator edits a cable ("+red+")");
        head.setRotation(old);
        var utility=store.getComponent(actor,InventoryComponent.Utility.getComponentType());
        var off=utility.getInventory();
        byte before=utility.getActiveSlot();
        if (before<0) utility.setActiveSlot((byte)0,actor,store);
        short selected=utility.getActiveSlot();
        var backup=off.getItemStack(selected);
        var tool=ItemEnergy.with(bar.getItemStack(slot),100,20000);
        bar.removeItemStackFromSlot(slot,false);
        var pos=new org.joml.Vector3i(a,h,b-1);
        try {
            test.place(a,h-1,b-1,"Rock_Stone",Direction.UP);
            off.setItemStackForSlot(selected,tool,false);
            boolean placed=PretendPlayer.place(player.ref(),new ItemStack("Lattice_Glass_Cable"),pos,
                com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple.NONE);
            var painted=Device.at(world,a,h,b-1);
            check(placed && painted!=null && painted.threshold()==15 && tool.getItem().getUtility().isCompatible()
                && ItemEnergy.get(off.getItemStack(selected))==ItemEnergy.get(tool)-100,"off-hand applicator spends its last 100 E on a new cable");
        } finally {
            bar.setItemStackForSlot(slot,off.getItemStack(selected),false);
            if (ItemStack.isEmpty(backup)) off.removeItemStackFromSlot(selected,false);
            else off.setItemStackForSlot(selected,backup,false);
            if (before<0) utility.setActiveSlot(before,actor,store);
            test.place(a,h,b-1,"air",Direction.UP);
            test.place(a,h-1,b-1,"air",Direction.UP);
        }
        test.later(16,()->{
            check(Blocks.state(world,x+9,y,z).startsWith("C15Join") && !node(10).online(),
                "recolouring the smart cable separates the monitor from power ("+Blocks.state(world,x+9,y,z)+")");
            node(8).bays().clear();
            node(8).changed();
            test.later(14,()->{
                check(node(8).visibleParts()==0 && Device.at(world,x+8,y,z+1).online()
                    && !Blocks.type(world,x+8,y,z).getMovementSettings().isClimbable(),
                    "returning the accessories clears both visuals and reconnects the south branch");
                staff(player,()->duel(player,gold,true,done));
            });
        });
    }

    private static boolean anchored(ModelParticle[] parts,String id) {
        return parts!=null && parts.length==1 && parts[0].systemId.equals(id)
            && parts[0].targetNodeName.equals(id.endsWith("_Aura") ? "Corona" : "Anode") && parts[0].scale>0
            && ParticleSystem.getAssetMap().getAsset(id)!=null;
    }

    private static boolean clip(String table,String animation) {
        var set=ItemPlayerAnimations.getAssetMap().getAsset(table);
        var step=set==null ? null : set.getAnimations().get(animation);
        return step!=null && !step.looping && CommonAssetRegistry.getByName(step.firstPerson)!=null
            && CommonAssetRegistry.getByName(step.thirdPerson)!=null
            && CommonAssetRegistry.getByName(step.thirdPersonMoving)!=null;
    }

    void staff(PretendPlayer player,Runnable done) {
        var iron=new ItemStack("Tool_Pickaxe_Iron").getItem();
        for (String gem:new String[]{"Prism","Ember","Phase"}) {
            var pick=new ItemStack("Lattice_"+gem+"_Pickaxe").getItem();
            check(pick.getPlayerAnimationsId().equals(iron.getPlayerAnimationsId())
                && clip(pick.getPlayerAnimationsId(),"Mine") && pick.getTool()!=null
                && iron.getInteractions().get(InteractionType.Primary).equals(pick.getInteractions().get(InteractionType.Primary))
                && CommonAssetRegistry.getByName(pick.getModel())!=null,
                gem+" pick uses native mining chain and all three swing clips");
        }
        var item=new ItemStack("Lattice_Charged_Staff").getItem();
        var held=item.toPacket();
        check("Staff".equals(held.playerAnimationsId) && anchored(held.particles,"Lattice_Staff_Aura")
            && anchored(held.firstPersonParticles,"Lattice_Staff_Aura"),"idle discharge anchored in both views");
        for (var action:new InteractionType[]{InteractionType.Primary,InteractionType.Secondary}) {
            String motion=action==InteractionType.Primary ? "SwingRight" : "CastSummonCharged";
            var root=RootInteraction.getAssetMap().getAsset(item.getInteractions().get(action));
            var effect=Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]).getEffects();
            check(clip(held.playerAnimationsId,motion) && effect!=null && motion.equals(effect.getItemAnimationId())
                && anchored(effect.toPacket().particles,"Lattice_Staff_Cast")
                && anchored(effect.toPacket().firstPersonParticles,"Lattice_Staff_Cast")
                && SoundEvent.getAssetMap().getAsset(effect.getLocalSoundEventId())!=null
                && SoundEvent.getAssetMap().getAsset(effect.getWorldSoundEventId())!=null,
                action+" staff burst, motion and local and world audio");
        }
        check(ParticleSystem.getAssetMap().getAsset("Lattice_Staff_Impact")!=null
            && ParticleSystem.getAssetMap().getAsset("Lattice_Staff_Bolt")!=null
            && SoundEvent.getAssetMap().getAsset("SFX_Emit_Goblin_Electric_Fence_Zap")!=null,
            "staff strike effects resolved");
        duel(player,null,false,done);
    }

    private void duel(PretendPlayer player,ItemStack loaded,boolean ranged,Runnable done) {
        var actor=player.ref().getReference();
        var store=actor.getStore();
        var active=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=active.getInventory();
        short slot=active.getActiveSlot();
        var before=bar.getItemStack(slot);
        var head=store.getComponent(actor,HeadRotation.getComponentType());
        var facing=new Rotation3f(head.getRotation());
        int distance=ranged ? 9 : 2, a=x+distance,b=y+6,c=z+3;
        test.place(a,b-1,c,"Rock_Stone",Direction.UP);
        var spawned=NPCPlugin.get().spawnNPC(store,ranged ? "Cow" : "Chicken",null,new Vector3d(a+.5,b+.01,c+.5),new Rotation3f());
        if (!test.expect(spawned!=null && spawned.first().isValid(),"Lattice • spawn a native target for "+(ranged ? "cannon" : "staff"))) {
            done.run(); return;
        }
        var victim=spawned.first();
        test.later(4,()->{
            if (!victim.isValid()) { check(false,"native target remains loaded"); done.run(); return; }
            player.stand(x+.5,b,c+.5);
            var box=store.getComponent(victim,BoundingBox.getComponentType()).getBoundingBox();
            var pose=store.getComponent(victim,TransformComponent.getComponentType()).getPosition();
            var aim=new Vector3d(box.min).add(box.max).mul(.5).add(pose).sub(BlockHit.eye(store,actor));
            head.setRotation(Rotation3f.lookAt(aim.x,aim.y,aim.z));
            var tool=ranged ? loaded : ItemEnergy.with(new ItemStack("Lattice_Charged_Staff"),301,8000);
            bar.setItemStackForSlot(slot,tool,false);
            int hp=DefaultEntityStatTypes.getHealth();
            var stats=store.getComponent(victim,EntityStatMap.getComponentType());
            float initial=stats.get(hp).get();
            if (ranged) {
                for (int dy=0;dy<=2;dy++) test.place(x+3,b+dy,c,"Rock_Bedrock",Direction.UP);
                check(!Handheld.activate(player.ref(),false).isEmpty() && tool.equals(bar.getItemStack(slot))
                    && stats.get(hp).get()==initial,"an unbreakable wall stops a shot without spending gold or charge");
                for (int dy=0;dy<=2;dy++) test.place(x+3,b+dy,c,"air",Direction.UP);
            }
            if (!ranged) player.forgetParticles();
            int[] calls={0};
            try (var policy=MachinePermissions.register(hit->{
                if (hit.world()!=world || hit.kind()!=MachinePermissions.Kind.ATTACK) return MachinePermissions.Decision.PASS;
                calls[0]++;
                return MachinePermissions.Decision.DENY;
            })) {
                check(!Handheld.activate(player.ref(),false).isEmpty() && calls[0]==1 && tool.equals(bar.getItemStack(slot))
                    && stats.get(hp).get()==initial,"protected target takes no damage and costs no charge or ammunition");
            }
            if (!ranged) {
                check(player.particles().stream().noneMatch(s->s.startsWith("Lattice_Staff_")),"denial has no hit burst");
                var last=ItemEnergy.with(tool,300,8000);
                bar.setItemStackForSlot(slot,last,false);
                try (var guard=new LatticeStrikeGuard.Trial(victim,true)) {
                    String refused=Handheld.activate(player.ref(),false);
                    check(refused.contains("301") && guard.hits==0 && last.equals(bar.getItemStack(slot)),
                        "a last 300 E cannot trigger a strike • "+refused+" / "+guard.hits+" hits");
                }
                bar.setItemStackForSlot(slot,tool,false);
                try (var guard=new LatticeStrikeGuard.Trial(victim,true)) {
                    String refused=Handheld.activate(player.ref(),false);
                    check(!refused.isEmpty() && guard.hits==1 && actor.equals(guard.source)
                        && stats.get(hp).get()==initial && tool.equals(bar.getItemStack(slot)),
                        "native damage veto restores all 301 E to the same tool");
                    check("Lightning".equals(guard.cause) && guard.amount==30,
                        "staff reaches the native filter as Lightning • "+guard.cause+" "+guard.amount);
                }
                check(player.particles().stream().noneMatch(s->s.startsWith("Lattice_Staff_")),
                    "no impact or bolts on a refused or undercharged strike");
                var heater=ItemEnergy.with(new ItemStack("Lattice_Entropy_Manipulator"),3200,200000);
                bar.setItemStackForSlot(slot,heater,false);
                String heated=Handheld.activate(player.ref(),false);
                var effects=store.getComponent(victim,com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent.getComponentType());
                int burn=com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect.getAssetMap().getIndex("Burn");
                var activeBurn=effects==null ? null : effects.getActiveEffects().get(burn);
                check(heated.isEmpty() && activeBurn!=null && activeBurn.getInitialDuration()==8f && ItemEnergy.get(bar.getItemStack(slot))==1600,
                    "handheld heat applies eight seconds of Burn for one payment "+heated);
                var spentHeat=bar.getItemStack(slot);
                check(Handheld.activate(player.ref(),false).contains("1,601") && spentHeat.equals(bar.getItemStack(slot))
                    && activeBurn!=null && effects.getActiveEffects().get(burn)==activeBurn,"a last 1,600 E cannot refresh the same Burn");
                bar.setItemStackForSlot(slot,tool,false);
            }
            var velocity=store.getComponent(victim,com.hypixel.hytale.server.core.modules.physics.component.Velocity.getComponentType());
            int prior=velocity==null ? -1 : velocity.getInstructions().size();
            String result;
            try (var guard=new LatticeStrikeGuard.Trial(victim,false)) {
                result=Handheld.activate(player.ref(),false);
                String cause=ranged ? "Physical" : "Lightning";
                check(guard.hits==1 && actor.equals(guard.source) && cause.equals(guard.cause) && (ranged || guard.amount==30),
                    "one "+cause+" hit from the actual user • "+guard.cause+" "+guard.amount);
            }
            if (ranged) check(prior>=0 && velocity.getInstructions().stream().skip(prior).anyMatch(v->v.getVelocity().x>0),
                "a surviving target receives the handheld cannon impulse along the shot");
            var spent=bar.getItemStack(slot);
            if (!ranged) check(ItemEnergy.get(spent)==1,"301 E yields one discharge and 1 E in reserve");
            check(result.isEmpty() && ItemEnergy.get(tool)-ItemEnergy.get(spent)==(ranged ? 3200 : 300),
                (ranged ? "cannon at nine blocks" : "staff at two blocks")+" spends one charge ("+result+")");
            head.setRotation(facing);
            bar.setItemStackForSlot(slot,before,false);
            if (ranged) {
                node(2).bays().setItemStackForSlot(SLOT,spent,false);
                var remaining=node(2).port(Direction.DOWN).extract(8,s->s.getItemId().equals("Ingredient_Bar_Gold"),true);
                check(!ItemStack.isEmpty(remaining) && remaining.getQuantity()==1,"only one gold projectile was spent");
                node(2).bays().clear();
            }
            test.later(3,()->{
                check(!victim.isValid() || stats.get(hp).get()<initial,(ranged ? "gold round" : "staff")+" damages the native target");
                if (!ranged) {
                    long bolts=player.particles().stream().filter(s->s.startsWith("Lattice_Staff_Bolt ")).count();
                    long pulses=player.particles().stream().filter(s->s.startsWith("Lattice_Staff_Impact ")).count();
                    check(bolts>0 && bolts<=9 && pulses==1,"one staff impact and bounded trail • "+pulses+" and "+bolts);
                }
                if (victim.isValid()) store.removeEntity(victim,RemoveReason.REMOVE);
                test.place(a,b-1,c,"air",Direction.UP);
                done.run();
            });
        });
    }
}
