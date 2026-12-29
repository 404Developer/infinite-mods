package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.List;
import org.joml.Vector3i;

/** No slots or inventory actions on an interrupted link. Recover with the original
 * paid handset only, after rechecking range and both machine permissions. */
final class RadioStandby extends BlockScreen {
    private final Handheld.Handle handle;
    private final Console.RadioView previous;
    private String reason="Access point changed";
    private boolean returning;

    private RadioStandby(World world,Handheld.Handle handle,Console.RadioView previous) {
        super(handle.player,world,new Vector3i(0,-1,0),PanelTheme.page(handle.player,"Pages/Infinite/Lattice_Standby.ui"));
        this.handle=handle;
        this.previous=previous;
    }

    static void waitForSignal(World world,Handheld.Handle handle,Console.RadioView previous) {
        world.execute(()->{
            var ref=handle.player.getReference();
            if (ref==null || !ref.isValid() || ref.getStore().getExternalData().getWorld()!=world || !handle.valid()) return;
            var player=ref.getStore().getComponent(ref,Player.getComponentType());
            if (player==null || player.getPageManager().getCustomPage()!=null) return;
            player.getPageManager().openCustomPage(ref,ref.getStore(),new RadioStandby(world,handle,previous));
        });
    }

    @Override protected boolean isThere() { return handle.valid(); }
    @Override protected List<String> buttons() { return List.of(); }
    @Override protected void click(String button) {}
    void toggle(TerminalShortcuts action) { if (action.matches(handle.original)) close(); }

    @Override protected void show(View view) { view.text("#State",reason); }
    @Override protected void showLive(View view) {
        view.text("#State",reason);
        if (returning || world.getTick()%5!=0) return;
        var ref=playerRef.getReference();
        if (ref==null || !ref.isValid()) return;
        var body=ref.getStore().getComponent(ref,TransformComponent.getComponentType());
        if (body==null) return;
        var p=body.getPosition();
        var link=Handheld.connect(world,handle.original,p.x(),p.y(),p.z(),playerRef);
        if (link==null) { reason=Handheld.offline(world,handle.original); return; }
        if (!Console.permitsRadio(playerRef,world,link.access())) { reason="Access denied"; return; }
        if (!handle.prepaid(world) && ItemEnergy.get(handle.original)<link.cost()) { reason="Recharge the terminal"; return; }
        returning=true;
        world.execute(()->{
            returning=false;
            if (!stillViewing() || !handle.valid() || !ref.isValid()) return;
            var player=ref.getStore().getComponent(ref,Player.getComponentType());
            if (player==null) return;
            var d=link.access();
            var at=new Vector3i(BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos));
            var page=new Console(playerRef,world,at,d,handle);
            if (!page.permitInput()) return;
            page.restoreRadio(previous);
            player.getPageManager().openCustomPage(ref,ref.getStore(),page);
        });
    }
}