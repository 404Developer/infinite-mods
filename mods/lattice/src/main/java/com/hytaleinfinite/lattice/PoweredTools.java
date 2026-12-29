package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DispensedItems.Result;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

final class PoweredTools {
    private PoweredTools() {}
    static final String CANNON="Lattice_Matter_Cannon", COLOUR="Lattice_Colour_Applicator";
    static final String STAFF="Lattice_Charged_Staff", ENTROPY="Lattice_Entropy_Manipulator";
    static final KeyedCodec<Integer> SELECTED=new KeyedCodec<>("LatticeRound",Codec.INTEGER);

    static boolean magazine(String id) { return id.equals(CANNON) || id.equals(COLOUR); }
    static boolean ammo(String tool,ItemStack item) {
        if (ItemStack.isEmpty(item)) return false;
        String id=item.getItemId();
        return tool.equals(CANNON) ? Paint.paintball(id) || CannonAmmo.weight(item)>0
            : tool.equals(COLOUR) && Paint.dye(id)!=null;
    }
    static int baseCapacity(ItemStack item) {
        if (ItemStack.isEmpty(item) || item.getQuantity()!=1) return 0;
        return switch (item.getItemId()) {
            case STAFF -> LatticeSettings.staff();
            case ENTROPY -> LatticeSettings.entropy();
            case CANNON -> LatticeSettings.cannon();
            case COLOUR -> LatticeSettings.applicator();
            default -> 0;
        };
    }
    private static long capacity(ItemStack item,Cell cell) {
        if (cell!=null && cell.portable) return cell.battery();
        if (Handheld.wireless(item)) return Handheld.capacity(item);
        return baseCapacity(item)*(cell==null ? 1 : cell.batteries(0));
    }
    static int selection(ItemStack item,Cell cell) {
        Integer i=item.getFromMetadataOrNull(SELECTED);
        return i==null || i<0 || i>=cell.types() ? 0 : i;
    }
    private static final int PAINT_COST=100;

    // Called only after the native placement and the cable debit agree. Do
    // not debit an empty applicator, a swapped stack or a matching colour.
    static void tintCable(Device d,ItemContainer offhand,short slot,ItemStack tool,boolean creative) {
        if (!d.cable() || ItemStack.isEmpty(tool) || !COLOUR.equals(tool.getItemId()) || slot<0
                || slot>=offhand.getCapacity() || tool!=offhand.getItemStack(slot) || ItemEnergy.get(tool)<PAINT_COST) return;
        var cell=Cell.read(tool);
        if (cell==null || cell.types()==0) return;
        int selected=selection(tool,cell);
        var round=cell.item(selected);
        if (!IndexEntry.known(round) || Paint.dye(round.getItemId())==null) return;
        int tint=Paint.colour(round.getItemId());
        if (d.setting==tint) return;
        if (creative) { d.setting=tint; return; }
        if (cell.remove(selected,1)!=1) return;
        var spent=charged(tool,cell,ItemEnergy.get(tool)-PAINT_COST);
        if (offhand.replaceItemStackInSlot(slot,tool,spent).succeeded()) d.setting=tint;
    }

    private static String choose(Use hand,Cell cell,int index) {
        if (index<0) return "Load the matching colour";
        var next=cell.save(hand.original.withMetadata(SELECTED,index));
        return hand.valid() && hand.bar.replaceItemStackInSlot(hand.slot,hand.original,next).succeeded()
            ? status(next,cell) : "Tool moved";
    }

    static int matching(Cell cell,int index,int tint) {
        if (tint<0) return -1;
        for (int offset=0;offset<cell.types();offset++) {
            int i=(index+offset)%cell.types();
            var item=cell.item(i);
            if (IndexEntry.known(item) && Paint.dye(item.getItemId())!=null && Paint.colour(item.getItemId())==tint) return i;
        }
        return -1;
    }

    static String status(ItemStack item, Cell cell) {
        int i=selection(item,cell);
        String name=cell.types()==0 ? "Empty" : cell.item(i).getItemId().replace("Lattice_","").replace("Ingredient_","")
                .replace('_',' ')+" × "+cell.count(i);
        return ItemEnergy.get(item)+"/"+capacity(item,cell)+" E  /  "+name;
    }
    static ItemStack energize(ItemStack item,long energy,long capacity) {
        var charged=ItemEnergy.with(item,energy,capacity);
        var display=item.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var info=charged.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var description=info.getDescription();
        if (Handheld.wireless(item)) description.insert(Handheld.paired(item) ? "\nLinked" : "\nNot linked");
        else if (display==null || display.getName()==null) return charged;
        var name=display==null || display.getName()==null ? info.getName() : display.getName();
        return charged.withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(name,description));
    }

    private static ItemStack charged(ItemStack item,Cell cell,long energy) {
        var next=energize(item,energy,capacity(item,cell));
        return cell==null ? next : cell.save(next);
    }
    static Rechargeable rechargeable(ItemStack item) {
        int bank=switch (item.getItemId()) {
            case "Lattice_Energy_Cell" -> 200000;
            case "Lattice_Dense_Energy_Cell" -> 1600000;
            default -> 0;
        };
        boolean portable=Cell.portable(item);
        if (bank==0 && !portable && !Handheld.wireless(item) && baseCapacity(item)==0) return null;
        Cell cell=bank==0 ? Cell.read(item) : null;
        if ((magazine(item.getItemId()) || portable) && cell==null) return null;
        long cap=bank==0 ? capacity(item,cell) : bank;
        long energy=ItemEnergy.get(item);
        if (energy>cap) return null;
        return new Rechargeable(energy,cap,Long.MAX_VALUE,bank==0,
            amount->bank==0 ? charged(item,cell,amount) : energize(item,amount,bank));
    }

    // Derive the card count from the validated capacity without decoding
    // the entire cartridge again on every charging step.
    private static long chargeRate(ItemStack item,Rechargeable power) {
        if (Cell.portable(item)) return Cell.chargingRate(power.capacity(),LatticeSettings.portable(),80);
        if (Handheld.wireless(item)) return 800*power.capacity()/LatticeSettings.radioBattery();
        return switch (item.getItemId()) {
            case "Lattice_Energy_Cell", ENTROPY -> 800;
            case "Lattice_Dense_Energy_Cell" -> 1600;
            case STAFF -> 32;
            case CANNON -> Cell.chargingRate(power.capacity(),LatticeSettings.cannon(),800);
            case COLOUR -> Cell.chargingRate(power.capacity(),LatticeSettings.applicator(),80);
            default -> 100; // Existing cross-mod rate, subject to the tool's own limit.
        };
    }

    static boolean charge(Device charger,ItemStack item,int elapsed) {
        var power=Rechargeable.find(item);
        if (power==null) return false;
        long energy=power.stored();
        long budget=charger.chargerFraction+LatticeSettings.chargerMicros(charger.upgrades("Speed"),chargeRate(item,power),elapsed);
        long available=charger.operatingEnergy();
        long amount=power.accepts(Math.min(budget/1_000_000,available));
        var bay=charger.bays();
        if (amount>0) {
            var next=power.add(amount);
            var ticket=new Power.Ticket();
            if (!charger.operate(amount,ticket)) { ticket.settle(false); return true; }
            boolean replaced=false;
            try {
                replaced=bay.replaceItemStackInSlot((short)0,item,next).succeeded();
            } finally { ticket.settle(replaced); }
            if (!replaced) return true;
            charger.chargerFraction=(int)(budget%1_000_000);
            charger.charging=true;
            charger.changed();
            energy+=amount;
        } else if (budget<1_000_000 && available>0 && power.accepts(1)>0) {
            charger.chargerFraction=(int)budget;
            charger.charging=true;
            charger.persist();
        }
        charger.status=energy+"/"+power.capacity()+" E";
        charger.job="";
        charger.progress=0;
        if (energy>=power.capacity() && moveCharged(charger)) {
            charger.status="Charged";
            ChargerCycle.release(charger);
        }
        return true;
    }
    private static boolean moveCharged(Device charger) {
        return Machines.move(charger.grid.world,charger.pos,ContainerPort.of(charger.bays()),
            ContainerPort.of(charger.result()),1,s->true)>0;
    }

    /** The selected slot is re-checked after the interaction's deferred world task runs. */
    static void use(World world,Handheld.Handle hand,boolean secondary) {
        String reply=activate(world,hand,secondary);
        if (!reply.isEmpty()) hand.player.sendMessage(Message.raw(reply));
    }

    /** The hotbar and dispenser both reserve the actual tool before applying effects. */
    record Use(ItemContainer bar,short slot,ItemStack original,Handheld.Handle player,long dest,Direction front) {
        UUID owner() { return player==null ? null : player.player.getUuid(); }
        boolean valid() { return player==null ? bar.getItemStack(slot)==original : player.valid(); }

        boolean equipped(World world,ToolRay hit,ItemStack paid) {
            if (!paid.equals(bar.getItemStack(slot))) return false;
            var actor=hit.sight().user();
            if (actor==null) return player==null;
            if (!actor.isValid() || !actor.equals(player.player.getReference())
                    || actor.getStore().getExternalData().getWorld()!=world) return false;
            var hot=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
            return hot!=null && hot.getInventory()==bar && hot.getActiveSlot()==slot;
        }
    }

    static Result dispense(World world,long dest,Direction front,ItemContainer supply,short slot,ItemStack item) {
        var use=new Use(supply,slot,item,null,dest,front);
        return switch (item.getItemId()) {
            case CANNON, COLOUR, ENTROPY -> activate(world,use,false).isEmpty() ? Result.USED : Result.BLOCKED;
            case "Lattice_Pulse_Charge" -> PulseCharge.dispense(world,use) ? Result.USED : Result.BLOCKED;
            default -> Result.PASS;
        };
    }

    static String activate(World w,Handheld.Handle hand,boolean secondary) {
        return activate(w,new Use(hand.bar,hand.slot,hand.original,hand,0,null),secondary);
    }

    private static String activate(World w,Use hand,boolean secondary) {
        if (!hand.valid()) return "Tool moved";
        var held=hand.original;
        String id=held.getItemId();
        if (baseCapacity(held)==0) return "No tool";
        Cell cell=Cell.read(held);
        int selected=0;
        String round="";
        float weight=0;
        if (magazine(id)) {
            if (cell==null || cell.types()==0) return "Load ammunition with Ability 1 or a Cell Chest";
            selected=selection(held,cell);
            if (id.equals(COLOUR) && hand.player!=null) {
                var actor=hand.player.player.getReference();
                var motion=actor.getStore().getComponent(actor,com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent.getComponentType());
                if (motion!=null && motion.getMovementStates()!=null && motion.getMovementStates().crouching) {
                    if (secondary) return choose(hand,cell,Math.floorMod(selected-1,cell.types()));
                    var target=ToolRay.aim(w,actor,6);
                    int tint=target==null || target.block()==null ? -1 : Paint.sample(w,target.block());
                    if (tint<0) return "Aim at a painted surface";
                    return choose(hand,cell,matching(cell,selected,tint));
                }
            }
            if (secondary) return choose(hand,cell,(selected+1)%cell.types());
            var ammo=cell.item(selected);
            if (!IndexEntry.known(ammo)) return "Selected ammunition unavailable";
            round=ammo.getItemId();
            if (id.equals(CANNON)) weight=CannonAmmo.weight(ammo);
        }
        int multiplier=1;
        if (id.equals(CANNON)) {
            int available=Math.min(1+cell.rules.count("Speed"),cell.count(selected));
            multiplier=Math.clamp(ItemEnergy.get(held)/1600,1,available);
        }
        int cost=switch (id) {
            case STAFF -> 300;
            case CANNON -> 1600*multiplier;
            case COLOUR -> PAINT_COST;
            default -> 1600;
        };
        long remaining=ItemEnergy.get(held)-cost;
        if (id.equals(ENTROPY) && remaining<=0) return "Charge at a Charger  /  1,601 E needed";
        if ((id.equals(COLOUR) || id.equals(STAFF)) && remaining<=0) return "Charge at a Charger  /  "+(cost+1)+" E needed";
        if (remaining<0) return "Charge at a Charger  /  "+cost+" E needed";
        var actor=hand.player==null ? null : hand.player.player.getReference();
        if (hand.player!=null && (actor==null || actor.getStore().getExternalData().getWorld()!=w)) return "World changed";
        var hit=actor==null ? ToolRay.outlet(w,hand.dest,hand.front,id.equals(CANNON) ? 255 : 1)
            : ToolRay.aim(w,actor,id.equals(CANNON) ? 255 : id.equals(STAFF) ? 3.5 : 6,id.equals(CANNON));
        if (hit==null) return "Out of range";
        boolean clear=id.equals(CANNON) && (weight>0 || Paint.paintball(round)) && hit.clearShot(w);
        if (!clear && hit.body()==null && (hit.block()==null || hit.face()==null)) return "Out of range";
        boolean paintHit=hit.body()!=null && (id.equals(COLOUR) || id.equals(CANNON) && Paint.paintball(round));
        EntropyUse entropy=null;
        EntropyUse.Plan plan=null;
        if (id.equals(ENTROPY) && hit.body()==null) {
            entropy=EntropyUse.target(w,hit);
            if (entropy==null || (plan=entropy.plan(secondary,hand.player==null))==null) return "No valid target";
            if (plan.action()==EntropyUse.Action.PRIME) {
                if (!entropy.apply(plan,hand,held)) return "No valid target";
                entropy.show(plan);
                return "";
            }
        }
        if (cell!=null && cell.remove(selected,1)!=1) return "Empty";
        var spent=charged(held,cell,remaining);
        if (!hand.valid() || !hand.bar.replaceItemStackInSlot(hand.slot,held,spent).succeeded()) return "Tool moved";
        boolean used=false;
        ToolRay terminal=hit;
        try {
            if (clear) used=true;
            else if (id.equals(CANNON) && weight>0) {
                terminal=fire(w,hand,spent,hit,weight*multiplier);
                used=terminal!=null;
            } else if (paintHit)
                used=(!id.equals(CANNON) || attackable(w,hand,hit)) && FleeceDye.apply(w,hand,hit,round,id.equals(CANNON));
            else if (hit.body()!=null) used=id.equals(ENTROPY) ? ignite(w,hand,hit) : id.equals(STAFF) && strike(w,hand,hit,"Lightning",30);
            else if (entropy!=null) used=entropy.apply(plan,hand,spent);
            else if (id.equals(COLOUR)) used=Paint.apply(w,hand,hit,round);
            else if (id.equals(CANNON) && Paint.paintball(round)) used=Paint.splash(w,hand,hit,round);
        } finally {
            if (!used && !hand.bar.replaceItemStackInSlot(hand.slot,spent,held).succeeded()) {
                // Inventory listeners may relocate the item. Never materialise a duplicate tool.
                if (cell!=null) {
                    ItemStack refund=Cell.read(held).item(selected).withQuantity(1);
                    var p=hit.end();
                    DroppedItems.scatter(w,(int)Math.floor(p.x),(int)Math.floor(p.y),(int)Math.floor(p.z),List.of(refund));
                }
            }
        }
        if (!used) return "No valid target";
        if (paintHit) {
            int brush=SoundEvent.getAssetMap().getIndexOrDefault("SFX_Creative_Play_Brush_Stamp",-1);
            var point=hit.end();
            if (brush>=0) SoundUtil.playSoundEvent3d(brush,SoundCategory.SFX,point.x,point.y,point.z,.8f,1.15f,w.getEntityStore().getStore());
        }
        if (entropy!=null) entropy.show(plan);
        else if (id.equals(STAFF)) discharge(w,hit);
        else if (id.equals(CANNON)) CannonTrace.show(w,terminal,Paint.paintball(round));
        else ParticleUtil.spawnParticleEffect("Block_Gem_Sparks",hit.end(),w.getEntityStore().getStore());
        return "";
    }

    // The client animates the electrodes on each swing. Only a confirmed,
    // paid strike may send the lightning trail and shock wave into the world.
    private static void discharge(World world,ToolRay hit) {
        var store=world.getEntityStore().getStore();
        var end=hit.end();
        var eye=hit.sight().origin();
        var ray=hit.sight().ray();
        double distance=eye.distance(end);
        var side=new Vector3d(ray).cross(0,1,0);
        if (side.lengthSquared()<1e-6) side.set(1,0,0);
        else side.normalize();
        var up=new Vector3d(side).cross(ray);
        // Keep the first link clear of the camera. At the 3.5-block reach
        // there are at most nine links, converging on the real hit point.
        int links=(int)Math.ceil((distance-.64)/.32);
        for (int i=0;i<links;i++) {
            double t=(double)i/links;
            var p=new Vector3d(eye).fma(.64+t*(distance-.64),ray)
                .fma(.32*(1-t)+(i%2==0 ? .045 : -.045),side)
                .fma(-.12*(1-t)+.08*Math.sin(i*2.4),up);
            ParticleUtil.spawnParticleEffect("Lattice_Staff_Bolt",p,store);
        }
        ParticleUtil.spawnParticleEffect("Lattice_Staff_Impact",end,store);
        int zap=SoundEvent.getAssetMap().getIndexOrDefault("SFX_Emit_Goblin_Electric_Fence_Zap",-1);
        if (zap>=0) SoundUtil.playSoundEvent3d(zap,SoundCategory.SFX,end.x,end.y,end.z,.8f,1.15f,store);
    }

    private static boolean attackable(World world,Use hand,ToolRay hit) {
        var victim=hit.body();
        if (victim==null || !victim.isValid()) return false;
        if (!world.getWorldConfig().isPvpEnabled() && victim.getStore().getComponent(victim,Player.getComponentType())!=null)
            return false;
        var point=hit.end();
        var at=new Vector3i((int)Math.floor(point.x),(int)Math.floor(point.y),(int)Math.floor(point.z));
        return allowed(world,hand,at,Direction.DOWN,MachinePermissions.Kind.ATTACK,"") && victim.isValid();
    }

    private static boolean ignite(World world,Use hand,ToolRay hit) {
        if (!attackable(world,hand,hit)) return false;
        var target=hit.body();
        var store=target.getStore();
        var effects=store.getComponent(target,EffectControllerComponent.getComponentType());
        var fire=EntityEffect.getAssetMap().getAsset("Burn");
        return effects!=null && fire!=null
            && effects.addEffect(target,fire,8f,OverlapBehavior.OVERWRITE,store,hit.sight().user());
    }

    private static boolean strike(World world,Use hand,ToolRay hit,String cause,int damage) {
        return damage>0 && attackable(world,hand,hit)
            && Creatures.hurt(world,hit.body(),cause,damage,hit.sight().user());
    }

    /** Trace as far as the last paid impact. A wall or a refused target
     * beyond it cannot become the endpoint of a successful hit. */
    private static ToolRay fire(World world,Use hand,ItemStack paid,ToolRay hit,float weight) {
        ToolRay last=null;
        while (weight>0 && hit!=null) {
            if (hit.body()!=null) {
                var victim=hit.body();
                int damage=CannonAmmo.damage(weight);
                if (!strike(world,hand,hit,"Physical",damage)) break;
                last=hit;
                if (victim.isValid() && victim.getStore().getComponent(victim,DeathComponent.getComponentType())==null) {
                    var push=new org.joml.Vector3d(hit.sight().ray()).mul(Math.min(12,weight/20.0));
                    com.hytaleinfinite.api.entity.Pushing.push(world,victim,push,false);
                    break;
                }
                // Damage is measured in native HP. Momentum remains in projectile units.
                weight-=damage/5f;
            } else {
                float resistance=CannonBreak.pierce(world,hand,paid,hit,weight);
                if (resistance<0) break;
                last=hit;
                weight=(weight-resistance)*.6f;
            }
            hit=hit.retrace(world);
        }
        return last;
    }

    static boolean allowed(World w,Use hand,Vector3i at,Direction face,MachinePermissions.Kind kind,String product) {
        var type=Blocks.type(w,at.x,at.y,at.z);
        if (type==null || at.y<=0) return false;
        var rules=w.getGameplayConfig().getWorldConfig();
        if (kind==MachinePermissions.Kind.PLACE && !rules.isBlockPlacementAllowed()
                || kind==MachinePermissions.Kind.BREAK && (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(type))) return false;
        var contact=new MachinePermissions.Contact(w,hand.owner(),at.x,at.y,at.z,hand.front==null ? face : hand.front,kind,
            hand.original.getItemId(),type,hand.original,product);
        return MachinePermissions.check(contact)!=MachinePermissions.Decision.DENY && Blocks.type(w,at.x,at.y,at.z)==type;
    }
}
