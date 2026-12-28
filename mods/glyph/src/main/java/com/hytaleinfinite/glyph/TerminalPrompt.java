package com.hytaleinfinite.glyph;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** A Creative building ray can reach much farther than a keyboard. */
final class TerminalPrompt extends CustomUIHud {
    private static final String KEY="Infinite_Glyph_Use";
    private static final double REACH=4;

    private TerminalPrompt(PlayerRef player) { super(player,KEY); }

    static boolean near(Ref<EntityStore> ref,Vector3i p) {
        var look=TargetUtil.getLook(ref,ref.getStore());
        if (look==null) return false;
        var eye=look.getPosition();
        return eye.distanceSquared(Math.clamp(eye.x(),p.x,p.x+1),Math.clamp(eye.y(),p.y,p.y+1),
            Math.clamp(eye.z(),p.z,p.z+1))<=REACH*REACH;
    }

    static void refresh(World world,PlayerRef viewer) {
        var ref=viewer.getReference();
        if (ref==null || !ref.isValid() || ref.getStore().getExternalData().getWorld()!=world) return;
        var player=ref.getStore().getComponent(ref,Player.getComponentType());
        if (player==null) return;
        var hud=player.getHudManager();
        var previous=hud.getCustomHud(KEY);
        boolean show=false;
        if (player.getPageManager().getCustomPage()==null) {
            var p=TargetUtil.getTargetBlock(ref,REACH,ref.getStore());
            if (p!=null && near(ref,p)) {
                var node=GlyphNode.at(world,p.x,p.y,p.z);
                show=node!=null && node.kind.endsWith("Terminal") && (!node.runic() || Directives.mayUseRunic(viewer));
            }
        }
        if (show && previous==null) hud.addCustomHud(viewer,new TerminalPrompt(viewer));
        else if (!show && previous instanceof TerminalPrompt) hud.removeCustomHud(viewer,KEY);
    }

    @Override protected void build(@Nonnull UICommandBuilder ui) {
        ui.append("Hud/Infinite/Glyph_Use.ui");
    }
}
