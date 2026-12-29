package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3i;

final class TradePage extends BlockScreen {
    private final Device station;
    private int selected;
    private long day,revision;
    private String reply="";

    TradePage(PlayerRef viewer,Device station) {
        super(viewer,station.grid.world,new Vector3i(BlockPos.x(station.pos),BlockPos.y(station.pos),
            BlockPos.z(station.pos)),PanelTheme.page(viewer,"Pages/Infinite/Lattice_Research.ui"));
        this.station=station;
    }

    @Override protected boolean isThere() {
        var actor=playerRef.getReference();
        if (actor==null || !actor.isValid() || actor.getStore().getExternalData().getWorld()!=world
                || !station.attached() || !Researcher.present(station) || !Researcher.clear(world,station.pos)) return false;
        var body=actor.getStore().getComponent(actor,TransformComponent.getComponentType());
        return body!=null && body.getPosition().distanceSquared(x+.5,y+1,z+.5)<=64;
    }

    @Override protected boolean permitInput() {
        if (!isThere()) return false;
        if (!MachinePermissions.registered()) return true;
        var target=Blocks.type(world,x,y,z);
        return target!=null && MachinePermissions.check(new MachinePermissions.Contact(world,playerRef.getUuid(),
            x,y,z,Direction.DOWN,MachinePermissions.Kind.USE,"Lattice_Charger",target,ItemStack.EMPTY,""))
            !=MachinePermissions.Decision.DENY;
    }

    @Override protected List<String> previewGrids() { return List.of("Offers"); }
    @Override protected List<String> buttons() { return List.of("Trade"); }
    @Override protected boolean requiresCurrentView(String button) { return true; }

    @Override protected void previewClick(String grid,int slot,boolean right) {
        if (slot>=0 && slot<station.research.offers().size()) {
            selected=slot;
            reply="";
        }
    }

    @Override protected void click(String button) {
        if (!button.equals("Trade") || !permitInput()) return;
        var actor=playerRef.getReference();
        var inv=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        reply=station.research.exchange(station,selected,inv);
    }

    private String label(ItemStack stack) {
        String key=stack.getItem().getTranslationKey();
        String name=key==null ? null : I18nModule.get().getMessage(playerRef.getLanguage(),key);
        return stack.getQuantity()+" x "+(name==null ? stack.getItemId().replace('_',' ') : name);
    }

    @Override protected void showLive(View view) {
        if (revision!=station.inventoryRevision || day!=Research.today(world)) show(view);
    }

    @Override protected void show(View view) {
        var research=station.research;
        day=Research.today(world);
        revision=station.inventoryRevision;
        var options=research.offers();
        var icons=new ArrayList<ItemStack>();
        for (var offer:options) icons.add(offer.result());
        while (icons.size()<9) icons.add(ItemStack.EMPTY);
        view.slots("#Offers",icons);
        var offer=options.get(selected);
        view.text("#Rank","Rank "+research.rank()+" / 5");
        int left=research.advance();
        view.text("#Progress",left==0 ? "All offers unlocked" : left+(left==1 ? " trade" : " trades")+" to next rank");
        view.slots("#Payment",List.of(offer.cost()));
        view.slots("#Reward",List.of(offer.result()));
        view.text("#Price",label(offer.cost()));
        view.text("#Yield",label(offer.result()));
        view.text("#Stock","Offer "+(selected+1)+"    /    "+research.remaining(selected,day)+" left today");
        view.text("#Reply",reply.isEmpty() ? "Check the price, then choose Trade to pay from your bag." : reply);
    }
}
