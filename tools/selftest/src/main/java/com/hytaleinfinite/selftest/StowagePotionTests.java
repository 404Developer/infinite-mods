package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import org.joml.Vector3i;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;

/** Use two different conditions and distinct native cooldowns on one paid socket. */
final class StowagePotionTests {
    private static final String HEAL="Potion_Health_Lesser", CURE="Potion_Antidote";
    private static final int X=2055, Y=253, Z=2061;
    private final World world;
    private final BiConsumer<Boolean,String> check;
    private final PretendPlayer user=new PretendPlayer(954);
    private ItemContainer bar;
    private int origin=-1;
    private boolean done;
    private Vector3i water;
    StowagePotionTests(World world,BiConsumer<Boolean,String> check) {
        this.world=world;
        this.check=check;
    }
    private void test(boolean ok,String reason) {
        check.accept(ok,"Item conditions / "+reason+" / "+user.text("Notice")+" / "+user.text("ServiceFirstText"));
    }
    private void health(float fraction) {
        var ref=user.ref().getReference();
        var stats=ref.getStore().getComponent(ref,EntityStatMap.getComponentType());
        int id=DefaultEntityStatTypes.getHealth();
        stats.setStatValue(id,stats.get(id).getMax()*fraction);
    }
    private EffectControllerComponent effects() {
        var ref=user.ref().getReference();
        return ref.getStore().getComponent(ref,EffectControllerComponent.getComponentType());
    }
    private long units(String id) {
        var bag=Pack.read(bar.getItemStack((short)0));
        long count=0;
        for (short i=0; i<bag.items().getCapacity(); i++) {
            var stack=bag.items().getItemStack(i);
            if (!ItemStack.isEmpty(stack) && id.equals(stack.getItemId())) count+=stack.getQuantity();
        }
        return count;
    }
    private void setup() {
        var ref=user.ref().getReference();
        var db=ref.getStore();
        Player.setGameMode(ref,GameMode.Adventure,db);
        user.keepUp(true);
        // Separate from the pump basin. Keep the temporary water away from other stations.
        boolean basin=Blocks.place(world,X,Y-1,Z,"Rock_Stone",Direction.UP);
        for (int i=Y; i<=Y+1; i++) for (int d : new int[]{-1,1}) {
            basin &= Blocks.place(world,X+d,i,Z,"Rock_Stone",Direction.UP);
            basin &= Blocks.place(world,X,i,Z+d,"Rock_Stone",Direction.UP);
        }
        test(basin,"Separate water basin and mining target");
        user.stand(X+.5,Y,Z+.5);
        var hot=db.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,db);
        bar=hot.getInventory();
        bar.clear();
        var item=new ItemStack(Pack.FIELD);
        var bag=Pack.read(item);
        test(bag.fit(new ItemStack("Stowage_Consumable")),"Crafted consumable fitting");
        bag.items().setItemStackForSlot((short)0,new ItemStack(HEAL,2),false);
        bag.items().setItemStackForSlot((short)1,new ItemStack(CURE),false);
        bag.items().setItemStackForSlot((short)2,new ItemStack("Potion_Stamina"),false);
        bar.setItemStackForSlot((short)0,bag.write(item),false);
        health(.92f);
        user.open(StorePage.carried(world,user.ref()));
    }

    private MovementStates motion() {
        var ref=user.ref().getReference();
        return ref.getStore().getComponent(ref,MovementStatesComponent.getComponentType()).getMovementStates();
    }
    private void quote(boolean expected,String reason) {
        test(user.text("ServiceUseText").equals(expected ? "Confirm" : "Preview")
            && units("Potion_Stamina")==1 && units("Potion_Empty")==1,reason);
    }
    private void mine(boolean cancelled, float amount) {
        var ref=user.ref().getReference();
        var pos=new Vector3i(X+1,Y,Z);
        var damage=new DamageBlockEvent(world.getChunkStore(),new ItemStack("Tool_Pickaxe_Iron"),pos,
            Blocks.type(world,pos.x,pos.y,pos.z),0,amount);
        damage.setCancelled(cancelled);
        ref.getStore().invoke(ref,damage);
        test(damage.isCancelled()==cancelled,"Observe mining without changing the event");
    }

    void play(int step) {
        if (step==0) user.join();
        if (done) return;
        if (step==529) throw new AssertionError("Potion trial timed out");
        if (origin<0) {
            if (!user.hasJoined()) return;
            origin=step+10;
        }
        switch(step-origin) {
            case 0 -> setup();
            case 4,240 -> user.click("Rig");
            case 8,244 -> user.click("ServiceOpen");
            case 12,16,20 -> user.click("ServiceMode");
            case 24 -> {
                test(user.text("ServiceModeText").contains("Item conditions"),"Open personal rules");
                user.click("ServiceAuto");
            }
            case 28 -> {
                test(user.text("Notice").contains("condition"),"No blank permission");
                user.click("Cargo",0,false);
            }
            case 32 -> user.click("ServiceFirst");
            case 36 -> {
                test(user.text("ServiceFirstText").contains("75%"),"Default threshold");
                user.click("ServiceMinus");
            }
            case 40 -> {
                test(user.text("ServiceFirstText").contains("70%"),"Lower by five points");
                health(.3f);
                user.click("ServiceUse");
            }
            case 44 -> {
                test(user.text("ServiceUseText").equals("Confirm"),"A matched dose is quoted");
                health(.95f);
                user.click("ServiceUse");
            }
            case 48 -> {
                test(units(HEAL)==2 && units("Potion_Empty_Small")==0,"Healing before confirmation cancels payment");
                user.click("Cargo",1,false);
            }
            case 52,56,60,64,68,72,76 -> user.click("ServiceFirst");
            case 80 -> {
                test(user.text("ServiceFirstText").contains("Negative") && user.text("ServiceResult").contains("2 of 4"),
                    "Independently select a cure for negative effects");
                user.click("ServiceAuto");
            }
            case 84 -> user.click("ServiceAuto");
            case 88 -> {
                test(user.text("Notice").contains("Enabled"),"Permission saved");
                user.dismiss();
            }
            case 98 -> {
                test(units(HEAL)==2 && units(CURE)==1,"Neither condition met");
                health(.3f);
            }
            case 112 -> {
                test(units(HEAL)==1 && units("Potion_Empty_Small")==1 && units(CURE)==1,
                    "Heal once and keep the second potion");
                test(effects().hasEffect(EntityEffect.getAssetMap().getAsset("Potion_Health_Regen_Lesser")),
                    "Native healing and regeneration");
            }
            case 210 -> {
                health(.42f);
                var ref=user.ref().getReference();
                test(effects().addEffect(ref,EntityEffect.getAssetMap().getAsset("Poison_T1"),12,
                    OverlapBehavior.OVERWRITE,ref.getStore()),"Poison only after the global cooldown");
            }
            case 234 -> {
                test(units(CURE)==0 && units("Potion_Empty")==1 && units(HEAL)==1 && units("Potion_Stamina")==1,
                    "The healing cooldown never hides an eligible cure");
                test(!effects().hasEffect(EntityEffect.getAssetMap().getAsset("Poison_T1"))
                    && effects().hasEffect(EntityEffect.getAssetMap().getAsset("Antidote")),"Antidote immunity");
                user.open(StorePage.carried(world,user.ref()));
            }
            case 248 -> {
                test(user.text("ServiceModeText").contains("Item conditions") && user.text("ServiceResult").contains("2 of 4"),
                    "Both rules survive closing the page");
                user.click("Cargo",0,false);
            }
            case 252 -> {
                test(user.text("ServiceFirstText").contains("70%"),"Configured threshold retained");
                user.click("ServiceBill",1,true);
            }
            case 256 -> {
                test(user.text("Notice").contains("Stop auto") && user.text("ServiceResult").contains("2 of 4"),
                    "A running rule cannot be silently edited");
                user.click("ServiceAuto");
            }
            case 260 -> {
                test(user.text("Notice").contains("stopped"),"Personal permission revoked");
                user.click("ServiceBill",1,true);
            }
            case 264 -> {
                test(user.text("ServiceResult").contains("1 of 4") && units("Potion_Empty")==1 && units(HEAL)==1,
                    "Clear the rule for a spent dose without needing another sample");
                user.click("Cargo",2,false);
            }
            case 268,272 -> user.click("ServiceFirst");
            // Wait past the global three-second cooldown from the previous antidote.
            case 332 -> {
                test(user.text("ServiceFirstText").contains("Sprint"),"Sprinting is selectable");
                motion().sprinting=false;
                user.click("ServiceUse");
            }
            case 336 -> {
                quote(false,"No sprint in progress");
                motion().sprinting=true;
                user.click("ServiceUse");
            }
            case 340 -> {
                quote(true,"Sprint preview");
                motion().sprinting=false;
                user.click("ServiceUse");
            }
            case 344 -> {
                quote(false,"Stopping the sprint cancels the quote");
                user.click("ServiceFirst");
            }
            case 348 -> {
                motion().inFluid=true;
                user.click("ServiceUse");
            }
            case 352 -> {
                quote(false,"Wet feet do not mean submerged eyes");
                var ref=user.ref().getReference();
                var eye=TargetUtil.getLook(ref,ref.getStore()).getPosition();
                water=new Vector3i((int)Math.floor(eye.x),(int)Math.floor(eye.y),(int)Math.floor(eye.z));
                test(Fluids.set(world,water.x,water.y,water.z,"Water_Source_NoRegen",1),"Fresh water at eyes");
                motion().swimming=true;
                user.click("ServiceUse");
            }
            case 356 -> {
                quote(true,"Underwater preview");
                test(Fluids.set(world,water.x,water.y,water.z,null,0),"Clear the water source");
                motion().swimming=motion().inFluid=false;
                user.click("ServiceUse");
            }
            case 360 -> {
                quote(false,"Leaving the water cancels the quote");
                user.click("ServiceFirst");
            }
            case 364 -> {
                var ref=user.ref().getReference();
                test(effects().addEffect(ref,EntityEffect.getAssetMap().getAsset("Burn"),6,
                    OverlapBehavior.OVERWRITE,ref.getStore()),"Native burning effect");
                user.click("ServiceUse");
            }
            case 368 -> {
                quote(true,"Burning preview");
                var ref=user.ref().getReference();
                effects().removeEffect(ref,EntityEffect.getAssetMap().getIndex("Burn"),ref.getStore());
                user.click("ServiceUse");
            }
            case 372 -> {
                quote(false,"Extinguishing the flames cancels the quote");
                user.click("ServiceFirst");
            }
            case 376 -> {
                var move=motion();
                move.onGround=move.flying=false;
                move.gliding=move.fallingFar=true;
                user.click("ServiceUse");
            }
            case 380 -> {
                quote(false,"Gliding safely");
                motion().gliding=false;
                user.click("ServiceUse");
            }
            case 384 -> {
                quote(true,"Uncontrolled fall preview");
                motion().onGround=true;
                motion().fallingFar=false;
                user.click("ServiceUse");
            }
            case 388 -> {
                quote(false,"Landing cancels the quote");
                user.click("ServiceFirst");
            }
            case 392,396 -> user.click("ServiceAuto");
            case 400 -> {
                test(user.text("Notice").contains("Enabled") && "Rock_Stone".equals(Blocks.type(world,X+1,Y,Z).getId()),
                    "Arm the personal list next to stone");
                mine(true,1);
                mine(false,0);
                user.click("ServiceUse");
            }
            case 404 -> {
                quote(false,"Cancelled hits and zero damage never authorise a dose");
                mine(false,1);
                user.click("ServiceUse");
            }
            case 408 -> quote(true,"Recent successful mining preview");
            case 416 -> user.click("ServiceUse");
            case 420 -> {
                quote(false,"An expired mining window cancels the quote");
                user.click("ServiceAuto");
            }
            case 424,428 -> user.click("ServiceFirst");
            case 432 -> {
                test(user.text("ServiceFirstText").contains("Always"),"Explicit unconditional rule");
                user.click("ServiceUse");
            }
            case 436 -> {
                quote(true,"Always requires a paid confirmation");
                user.click("ServiceFirst");
            }
            case 440 -> {
                quote(false,"Clearing the rule voids the pending confirmation");
                test(user.text("ServiceResult").contains("1 of 4"),"Empty the second rule by cycling to Never");
                user.dismiss();
            }
            case 444 -> {
                user.disconnect();
                done=true;
            }
        }
    }
}
