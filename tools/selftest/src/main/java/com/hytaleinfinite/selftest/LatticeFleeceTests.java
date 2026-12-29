package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.npc.storage.AlarmStore;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.glyph.GlyphNode;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Vector3d;

record LatticeFleeceTests(SelfTest test, World world, int x, int y, int z) {
    private static final String FOLDER="NPC/Infinite/Lattice/Fleece/";
    private static final String RED="Lattice_Paintball_Red", CYAN="Lattice_Lumen_Paintball_Cyan";
    private static final String GUN="Lattice_Colour_Applicator", CANNON="Lattice_Matter_Cannon";
    private static final short SLOT=0;

    private void check(boolean ok,String label) { test.expect(ok,"Lattice fleece • "+label); }
    private Device chest() { return Device.at(world,x,y,z); }

    void visit(PretendPlayer player,Runnable done) {
        test.place(x,y,z,"Lattice_Cell_Chest",Direction.UP);
        test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",Direction.UP);
        for (int i=2;i<=6;i++) test.place(x+i,y,z,"Rock_Stone",Direction.UP);
        player.stand(x+2.5,y+1,z+.5);
        test.when(()->chest()!=null && chest().online(),120,()->{
            chest().configure(Direction.UP,null,0,0);
            var ref=player.ref().getReference();
            var head=ref.getStore().getComponent(ref,HeadRotation.getComponentType());
            var facing=new Rotation3f(head.getRotation());
            check(SoundEvent.getAssetMap().getAsset("SFX_Creative_Play_Brush_Stamp")!=null
                    && CommonAssetRegistry.getByName(FOLDER+"Lamb.blockymodel")!=null
                    && List.of("Orange","Magenta","Light_Blue","Yellow","Lime","Pink","Gray","Light_Gray","Cyan","Purple",
                        "Blue","Brown","Green","Red","Black").stream().allMatch(c->CommonAssetRegistry.getByName(FOLDER+c+".png")!=null),
                "15 dye swatches, lamb coat and brush sound resolve");
            spawn(player,"Tamed_Sheep",animal->adult(player,animal,()->{
                remove(animal);
                other(player,List.of("Sheep","Sheep_Lamb","Tamed_Sheep_Lamb","Cow"),()->{
                    head.setRotation(facing);
                    for (int i=0;i<=6;i++) test.place(x+i,y,z,"air",Direction.UP);
                    check(true,"finished sheep dye inspection");
                    test.later(5,done);
                });
            }));
        });
    }

    private void spawn(PretendPlayer player,String role,Consumer<Ref<EntityStore>> run) {
        var store=world.getEntityStore().getStore();
        var target=NPCPlugin.get().spawnNPC(store,role,null,new Vector3d(x+5.5,y+1.01,z+.5),new Rotation3f());
        check(target!=null && target.first().isValid(),"spawn "+role);
        test.later(4,()->{
            player.stand(x+2.5,y+1,z+.5);
            run.accept(target.first());
        });
    }
    private static void remove(Ref<EntityStore> ref) {
        if (ref.isValid()) ref.getStore().removeEntity(ref,RemoveReason.REMOVE);
    }
    private static Model model(Ref<EntityStore> ref) {
        return ref.getStore().getComponent(ref,ModelComponent.getComponentType()).getModel();
    }
    private static String coat(Ref<EntityStore> ref) {
        var parts=model(ref).getAttachments();
        String colour="";
        if (parts!=null) for (var part:parts) if (part.getTexture()!=null && part.getTexture().startsWith(FOLDER))
            colour+=part.getTexture().substring(FOLDER.length());
        return colour;
    }

    private void shot(PretendPlayer p,Ref<EntityStore> ref,String tool,String round,int energy,boolean paid,String why) {
        var actor=p.ref().getReference();
        var store=actor.getStore();
        var head=store.getComponent(actor,HeadRotation.getComponentType());
        var box=store.getComponent(ref,BoundingBox.getComponentType()).getBoundingBox();
        var pose=store.getComponent(ref,TransformComponent.getComponentType()).getPosition();
        var aim=new Vector3d(box.min).add(box.max).mul(.5).add(pose).sub(BlockHit.eye(store,actor));
        head.setRotation(Rotation3f.lookAt(aim.x,aim.y,aim.z));
        var chest=chest();
        chest.bays().setItemStackForSlot(SLOT,ItemEnergy.with(new ItemStack(tool),energy,200000),false);
        var port=chest.port(Direction.DOWN);
        int loaded=port.insert(new ItemStack(round,2),false);
        var full=chest.bays().getItemStack(SLOT);
        chest.bays().clear();
        var hot=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short slot=hot.getActiveSlot();
        var saved=bar.getItemStack(slot);
        bar.setItemStackForSlot(slot,full,false);
        var hp=store.getComponent(ref,EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
        float initial=hp.get();
        String result=Handheld.activate(p.ref(),false);
        var spent=bar.getItemStack(slot);
        bar.setItemStackForSlot(slot,saved,false);
        chest.bays().setItemStackForSlot(SLOT,spent,false);
        var left=port.extract(3,s->s.getItemId().equals(round),true);
        chest.bays().clear();
        int count=ItemStack.isEmpty(left) ? 0 : left.getQuantity();
        int cost=paid ? (tool.equals(GUN) ? 100 : 1600) : 0;
        check(loaded==2 && result.isEmpty()==paid && initial==hp.get() && ItemEnergy.get(spent)==energy-cost
            && count==(paid ? 1 : 2) && (paid || full.equals(spent)),
            why+" ["+result+", "+count+" left, "+ItemEnergy.get(spent)+" E]");
    }

    private void shear(Ref<EntityStore> animal,boolean rover,Runnable done) {
        int a=x+5;
        // The native sheep wanders during regrowth. Centre it under each
        // machine before firing, leaving its harvest state and timer intact.
        var pose=animal.getStore().getComponent(animal,TransformComponent.getComponentType());
        pose.teleportPosition(new Vector3d(a+.5,y+1.01,z+.5));
        test.place(a,y+3,z,rover ? "Glyph_Rover" : Deployer.BLOCK,Direction.UP);
        if (!rover) test.place(a,y+4,z,"Kinetic_Creative_Motor",Direction.DOWN);
        test.later(8,()->{
            var shears=new ItemStack("Tool_Shears_Basic");
            if (rover) {
                var robot=GlyphNode.at(world,a,y+3,z);
                robot.inventory().setItemStackForSlot(SLOT,shears);
                robot.save(world,"startup.lua","""
                    print("waiting")
                    os.pullEvent("inspect_fleece")
                    local ok,why=turtle.placeDown()
                    assert(ok,why)
                    assert(turtle.getItemDetail(2).name=="Ingredient_Fabric_Scrap_Wool")
                    local again,reason=turtle.placeDown()
                    assert(not again and reason=="Animal not ready")
                    print("shorn")
                    """);
                robot.boot(world,null);
                // A new Glyph computer launches its own runtime. Separate
                // boot from the 100 ticks allowed to shear and check cooldown.
                test.when(()->robot.screen().contains("waiting") || robot.screen().contains("startup.lua:"),45*world.getTps(),()->{
                    animal.getStore().getComponent(animal,TransformComponent.getComponentType())
                        .teleportPosition(new Vector3d(a+.5,y+1.01,z+.5));
                    check(robot.screen().contains("waiting") && robot.event("inspect_fleece"),
                        "Glyph Rover ready to shear • "+robot.status());
                    test.when(()->robot.screen().contains("shorn") || robot.screen().contains("startup.lua:"),100,()->{
                        check(robot.screen().contains("shorn"),"Glyph Rover gathers the native wool once"
                            +(robot.screen().contains("shorn") ? "" : " • "+robot.status()+" "+robot.screen().strip()));
                        robot.powerOff(world);
                        robot.inventory().clear();
                        test.place(a,y+3,z,"air",Direction.UP);
                        done.run();
                    });
                });
            } else {
                var arm=Deployer.at(world,a,y+3,z);
                check(arm.insert(shears,false)==1,"fit shears to a Kinetic Deployer");
                KineticSource.set(world,a,y+4,z,256);
                test.when(()->!arm.products().isEmpty(),96,()->{
                    KineticSource.set(world,a,y+4,z,0);
                    check(arm.products().stream().anyMatch(s->s.getItemId().equals("Ingredient_Fabric_Scrap_Wool")),
                        "Kinetic Deployer gathers native wool");
                    test.place(a,y+4,z,"air",Direction.UP);
                    test.place(a,y+3,z,"air",Direction.UP);
                    done.run();
                });
            }
        });
    }

    private void regrow(Ref<EntityStore> ref,String expected,Runnable done) {
        var store=ref.getStore();
        var alarms=store.getComponent(ref,AlarmStore.getComponentType());
        var timer=alarms==null ? null : alarms.get("Harvest_Ready");
        check(timer!=null && timer.isSet() && coat(ref).isEmpty(),"native harvest cooldown keeps fleece hidden");
        if (timer!=null) timer.set(ref,store.getResource(WorldTimeResource.getResourceType()).getGameTime().minusSeconds(1),store);
        test.when(()->coat(ref).equals(expected),90,()->{
            check(timer!=null && !timer.isSet() && coat(ref).equals(expected)
                && "Wool".equals(model(ref).getRandomAttachmentIds().get("Fleece")),"regrowth restores one "+expected);
            done.run();
        });
    }

    private static <T extends Component<EntityStore>> boolean reload(Ref<EntityStore> ref,ComponentType<EntityStore,T> type) {
        var store=ref.getStore();
        if (type==null || store.getComponent(ref,type)==null) return false;
        var holder=EntityStore.REGISTRY.newHolder();
        holder.putComponent(type,store.getComponent(ref,type));
        var saved=EntityStore.REGISTRY.serialize(holder);
        var restored=EntityStore.REGISTRY.deserialize(saved);
        if (restored.getComponent(type)==null) return false;
        store.putComponent(ref,type,restored.getComponent(type));
        return true;
    }

    /** Removing a colour from a docked tool shifts the later slots. Fire the
     * actual tool to catch a selected colour drifting to the next paint. */
    private void mixed(PretendPlayer player,Ref<EntityStore> ref) {
        var actor=player.ref().getReference();
        var hot=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short slot=hot.getActiveSlot();
        var saved=bar.getItemStack(slot);
        var bays=chest().bays();
        var port=chest().port(Direction.DOWN);
        bays.setItemStackForSlot(SLOT,ItemEnergy.with(new ItemStack(GUN),400,200000),false);
        for (String id:List.of(RED,"Lattice_Paintball_White",CYAN,"Lattice_Paintball_Black"))
            check(port.insert(new ItemStack(id),false)==1,"load "+id);
        bar.setItemStackForSlot(slot,bays.getItemStack(SLOT),false);
        bays.clear();
        Handheld.activate(player.ref(),true);
        check(Handheld.activate(player.ref(),true).contains("Cyan"),"select Cyan in a four-colour tool");
        bays.setItemStackForSlot(SLOT,bar.getItemStack(slot),false);
        bar.setItemStackForSlot(slot,null,false);
        check(new ItemStack(RED).equals(port.extract(1,s->s.getItemId().equals(RED),false)),
            "a Cell Chest withdraws the first colour");
        bar.setItemStackForSlot(slot,bays.getItemStack(SLOT),false);
        bays.clear();
        check(Handheld.activate(player.ref(),false).isEmpty() && coat(ref).equals("Cyan.png"),
            "docked removal preserves the selected paint");
        check(Handheld.activate(player.ref(),false).isEmpty() && coat(ref).isEmpty() && ItemEnergy.get(bar.getItemStack(slot))==200,
            "last selected dose falls back to first remaining paint");
        bar.setItemStackForSlot(slot,saved,false);
    }

    private void adult(PretendPlayer player,Ref<EntityStore> ref,Runnable done) {
        var before=model(ref);
        check("Wool".equals(before.getRandomAttachmentIds().get("Fleece")),"adult begins with native fleece");
        shot(player,ref,GUN,RED,100,false,"applicator needs more than one dose of charge");
        shot(player,ref,GUN,"Lattice_Paintball_White",400,false,"native white does not spend a dose");
        try (var deny=MachinePermissions.register(ctx->ctx.world()==world && ctx.kind()==MachinePermissions.Kind.USE
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            shot(player,ref,GUN,RED,400,false,"blocked use returns dose and power");
        }
        mixed(player,ref);
        shot(player,ref,GUN,RED,101,true,"one dose changes fleece without injury");
        check(coat(ref).equals("Red.png") && model(ref).getScale()==before.getScale()
                && model(ref).getRandomAttachmentIds().equals(before.getRandomAttachmentIds()),
            "red retains scale and native fleece key");
        shot(player,ref,GUN,RED,400,false,"same colour returns dose and power");
        shot(player,ref,GUN,"Rootstock_Ocean_Pigment",400,true,"crop pigment is a valid dye");
        check(coat(ref).equals("Light_Blue.png"),"Ocean produces light blue fleece");
        shear(ref,false,()->{
            check(coat(ref).isEmpty() && !model(ref).getRandomAttachmentIds().containsKey("Fleece"),"harvest leaves a bare animal");
            shot(player,ref,GUN,RED,400,false,"a shorn animal refuses the applicator");
            try (var deny=MachinePermissions.register(ctx->ctx.world()==world && ctx.kind()==MachinePermissions.Kind.ATTACK
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                shot(player,ref,CANNON,CYAN,3200,false,"blocked cannon returns dose and power");
            }
            shot(player,ref,CANNON,CYAN,3200,true,"lumen shot dyes a shorn sheep without damage");
            check(coat(ref).isEmpty(),"shot does not replace harvested wool");
            var type=EntityStore.REGISTRY.getData().getComponentType("LatticeFleeceDye");
            check(reload(ref,type),"colour survives the native component save codec");
            regrow(ref,"Cyan.png",()->{
                shot(player,ref,CANNON,RED,1600,true,"a direct cannon hit dyes living fleece");
                check(coat(ref).equals("Red.png"),"direct hit replaces cyan");
                shear(ref,true,()->regrow(ref,"Red.png",()->{
                    shot(player,ref,GUN,"Lattice_Solvent",400,true,"solvent returns to native white");
                    check(coat(ref).isEmpty() && (type==null || ref.getStore().getComponent(ref,type)==null)
                        && model(ref).getRandomAttachmentIds().equals(before.getRandomAttachmentIds()),"wash removes saved dye only");
                    done.run();
                }));
            });
        });
    }
    private void other(PretendPlayer player,List<String> roles,Runnable done) {
        if (roles.isEmpty()) { done.run(); return; }
        String role=roles.getFirst();
        spawn(player,role,ref->{
            boolean sheep=!role.equals("Cow");
            shot(player,ref,GUN,RED,400,sheep,"applicator on "+role);
            check(coat(ref).equals(sheep ? "Red.png" : ""),"only sheep wear a coat on "+role);
            if (sheep) {
                shot(player,ref,GUN,"Lattice_Paintball_White",400,true,"white clears "+role);
                check(coat(ref).isEmpty(),"native coat restored on "+role);
            } else {
                try (var deny=MachinePermissions.register(ctx->ctx.world()==world && ctx.kind()==MachinePermissions.Kind.USE
                        ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                    shot(player,ref,CANNON,CYAN,1600,false,"protected livestock refunds paint and power");
                }
                shot(player,ref,CANNON,CYAN,1600,true,"paid paint shot leaves other livestock unharmed");
                check(coat(ref).isEmpty(),"a paint splash never adds a coat to "+role);
            }
            remove(ref);
            other(player,roles.subList(1,roles.size()),done);
        });
    }
}
