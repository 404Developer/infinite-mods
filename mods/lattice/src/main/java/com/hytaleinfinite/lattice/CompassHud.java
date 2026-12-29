package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.tick.WorldTicks;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/** One passive layer per player. Other mods retain their own HUD layers. */
final class CompassHud extends CustomUIHud {
    private static final String KEY="Infinite_Lattice_Compass";
    static final String SURVEY="Lattice_Survey_Compass", METEOR="Lattice_Meteorite_Compass";
    private static final String[] POINTS={"N","NE","E","SE","S","SW","W","NW"};
    private static final int[] RADII={-13,-8,5,9,13,17,21,25,28};
    private final MeteorNeedle needle=new MeteorNeedle();
    private final World world;
    private final PanelTheme theme;
    private double facing;
    private record Reading(String source,String range,String height,int angle) {}
    private Reading reading;

    private CompassHud(PlayerRef viewer,World world) {
        super(viewer,KEY);
        this.world=world;
        this.theme=PanelTheme.of(viewer.getUuid());
    }

    static void tick(World world) {
        int rate=Math.max(1,world.getTps());
        if (WorldTicks.steps(world.getTick(),rate,15)<=0) return;
        for (var viewer:world.getPlayerRefs()) {
            var ref=viewer.getReference();
            if (ref==null || !ref.isValid() || ref.getStore()!=world.getEntityStore().getStore()) continue;
            var store=ref.getStore();
            var actor=store.getComponent(ref,Player.getComponentType());
            if (actor==null) continue;
            var manager=actor.getHudManager();
            var previous=manager.getCustomHud(KEY);
            var hot=store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
            var held=hot==null || hot.getActiveSlot()<0 ? null : hot.getActiveItem();
            String id=ItemStack.isEmpty(held) ? "" : held.getItemId();
            boolean survey=SURVEY.equals(id);
            if ((!survey && !METEOR.equals(id))
                    || actor.getPageManager().getCustomPage()!=null) {
                if (previous instanceof CompassHud) {
                    manager.removeCustomHud(viewer,KEY);
                    pointer(store.getComponent(ref,EntityStatMap.getComponentType()),0);
                }
                continue;
            }
            var pose=store.getComponent(ref,TransformComponent.getComponentType());
            var aim=store.getComponent(ref,HeadRotation.getComponentType());
            if (pose==null || aim==null) continue;
            var look=aim.getDirection();
            boolean active=previous instanceof CompassHud panel && panel.world==world && panel.theme==PanelTheme.of(viewer.getUuid());
            var hud=active ? (CompassHud)previous : new CompassHud(viewer,world);
            var old=hud.reading;
            if (Math.hypot(look.x(),look.z())>1e-5) hud.facing=MeteorNeedle.bearing(look.x(),look.z());
            hud.reading=hud.read(pose.getPosition(),(double)world.getTick()/rate,survey);
            pointer(store.getComponent(ref,EntityStatMap.getComponentType()),hud.reading.angle);
            if (!active) {
                if (previous!=null) manager.removeCustomHud(viewer,KEY);
                manager.addCustomHud(viewer,hud);
            } else if (!old.equals(hud.reading)) {
                var ui=new UICommandBuilder();
                hud.draw(ui,old);
                hud.update(false,ui);
            }
        }
    }

    // Drive the native held-item appearance without swapping hotbar items,
    // changing their metadata or restarting the use animation.
    private static void pointer(EntityStatMap stats,int angle) {
        if (stats==null) return;
        int index=EntityStatType.getAssetMap().getIndexOrDefault("Lattice_Bearing",-1);
        if (index>=0 && stats.get(index)!=null && stats.get(index).get()!=angle)
            stats.setStatValue(index,angle);
    }

    private int tick(double seconds,double direction,double spin) {
        double angle=needle.advance(seconds,facing,direction,spin);
        return Math.floorMod((int)Math.round(Math.toDegrees(angle)/5),72);
    }

    private Reading read(Vector3d eye,double seconds,boolean survey) {
        if (survey) {
            int heading=Math.floorMod((int)Math.round(Math.toDegrees(facing)),360);
            return new Reading("TRUE NORTH",heading+"°   "+POINTS[((heading+22)/45)%8],
                "Y "+(int)Math.floor(eye.y),tick(seconds,0,0));
        }
        var target=Meteorites.nearest(world,(int)Math.floor(eye.x),(int)Math.floor(eye.z));
        double dx=target==null ? 0 : target.x()+.5-eye.x,dz=target==null ? 0 : target.z()+.5-eye.z;
        double distance=Math.hypot(dx,dz);
        boolean here=distance<.75;
        double direction=here ? Double.NaN : MeteorNeedle.bearing(dx,dz);
        int tick=tick(seconds,direction,target==null ? 1.8 : 6.4);
        if (target==null) return new Reading("SURVEY","No signal","Move to search",tick);
        int delta=target.y()-(int)Math.floor(eye.y);
        String height=delta==0 ? "Level" : Math.abs(delta)+(delta>0 ? " above" : " below");
        int degrees=here ? 0 : (int)Math.round(Math.toDegrees(Math.atan2(Math.sin(direction-facing),Math.cos(direction-facing))));
        String turn=Math.abs(degrees)<4 ? "Ahead" : Math.abs(degrees)>176 ? "Behind"
            : Math.abs(degrees)+"° "+(degrees>0 ? "right" : "left");
        String range=here ? "On site" : Math.round(distance)+" m   "+turn;
        return new Reading(target.confirmed() ? "METEOR CORE" : "POSSIBLE IMPACT",range,"Y "+target.y()+"   /   "+height,tick);
    }

    @Override protected void build(@Nonnull UICommandBuilder ui) {
        ui.append(theme.layout("Hud/Infinite/Lattice_Compass.ui"));
        draw(ui,null);
    }

    private void draw(UICommandBuilder ui,Reading before) {
        if (before==null || !reading.source.equals(before.source)) ui.set("#Source.Text",reading.source);
        if (before==null || !reading.range.equals(before.range)) ui.set("#Range.Text",reading.range);
        if (before==null || !reading.height.equals(before.height)) ui.set("#Height.Text",reading.height);
        if (before!=null && reading.angle==before.angle) return;
        double a=Math.toRadians(5*reading.angle);
        for (int i=0;i<RADII.length;i++) {
            int size=i<2 ? 4 : i==8 ? 7 : 5;
            var mark=new Anchor();
            mark.setLeft(Value.of((int)Math.round(46+RADII[i]*Math.sin(a)-size*.5)));
            mark.setTop(Value.of((int)Math.round(46-RADII[i]*Math.cos(a)-size*.5)));
            mark.setWidth(Value.of(size));
            mark.setHeight(Value.of(size));
            ui.setObject("#Mark"+i+".Anchor",mark);
        }
    }
}
