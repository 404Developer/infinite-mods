package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.List;
import org.joml.Vector3i;

/** Settings are edited on a separate native page. Until Save, all changes
 * are local to the page, including the chosen colour scheme. */
final class TerminalSettings extends BlockScreen {
    private final Console source;
    private static final List<String> START=List.of("Automatic","Items","Liquids","All");
    private final StockLayout initial;
    private final TerminalOptions local;
    private boolean here;
    private TerminalOptions edit;
    private PanelTheme theme;
    private boolean returning;
    private String note="Click to change. Save to apply. X discards edits.";

    TerminalSettings(Console source,PlayerRef viewer,World world,Vector3i block) {
        super(viewer,world,block,PanelTheme.page(viewer,"Pages/Infinite/Lattice_Settings.ui"));
        this.source=source;
        theme=PanelTheme.of(viewer.getUuid());
        edit=PanelTheme.options(viewer.getUuid());
        initial=source.stockLayout();
        local=edit.copy();
        here=initial!=null;
        if (here) {
            initial.apply(local);
            note=targetNote();
        }
    }

    private String targetNote() {
        if (here) return source.wirelessLayout() ? "Stock defaults travel with this wireless terminal." :
            "Stock defaults apply to everyone using this terminal.";
        return initial==null ? "Save to apply. Right-click a choice to go back." : "Save to remove this terminal's stock defaults.";
    }

    private TerminalOptions stock() { return here ? local : edit; }

    @Override protected boolean isThere() { return source.isThere(); }
    @Override protected boolean permitInput() { return source.permitInput(); }
    @Override protected boolean requiresCurrentView(String button) { return true; }
    @Override protected List<String> buttons() {
        return List.of("Theme","AutoPin","Notice","Recall","FocusSearch","LargeCounts","ModNames","Cleanup","Half","Rows","Scope","Sort","View","Start","Upgrades","Contents","Fewer","More","Defaults","Save");
    }

    private static final List<String> CYCLES=List.of("Rows","Start","Sort","View","Theme","AutoPin","Notice",
        "Recall","FocusSearch","LargeCounts","ModNames","Cleanup","Half","Upgrades","Contents","Scope");

    @Override protected void bindControls(UIEventBuilder events) {
        for (var button:CYCLES)
            events.addEventBinding(CustomUIEventBindingType.RightClicking,"#"+button,EventData.of("Button","Back"+button),false);
    }

    @Override protected void click(String button) {
        if (returning) return;
        int direction=1;
        if (button.startsWith("Back")) {
            button=button.substring(4);
            if (!CYCLES.contains(button)) return;
            direction=-1;
        }
        switch (button) {
            case "Theme" -> theme=theme==PanelTheme.DARK ? PanelTheme.LIGHT : PanelTheme.DARK;
            case "AutoPin" -> edit.pin=!edit.pin;
            case "Notice" -> edit.notify=!edit.notify;
            case "ModNames" -> edit.modNames=!edit.modNames;
            case "Recall" -> edit.remember=!edit.remember;
            case "FocusSearch" -> edit.focus=!edit.focus;
            case "LargeCounts" -> edit.large=!edit.large;
            case "Cleanup" -> edit.clear=!edit.clear;
            case "Half" -> edit.half=!edit.half;
            case "Upgrades" -> edit.upgrades=!edit.upgrades;
            case "Contents" -> edit.contents=!edit.contents;
            case "Fewer" -> edit.entries=edit.entries==1 ? 32 : edit.entries-1;
            case "More" -> edit.entries=edit.entries==32 ? 1 : edit.entries+1;
            case "Rows" -> edit.rows=Math.floorMod(edit.rows-2+direction,3)+2;
            case "Scope" -> here=!here;
            case "Sort" -> stock().sort=Math.floorMod(stock().sort+direction,Console.SORTS.size());
            case "View" -> {
                if (here && source.mountedLayout()) note="Only the mounted cell is available here.";
                else stock().view=Math.floorMod(stock().view-direction,Console.VIEWS.size());
            }
            case "Start" -> stock().start=Math.floorMod(stock().start+direction,START.size());
            case "Defaults" -> {
                edit=new TerminalOptions();
                theme=PanelTheme.DARK;
                here=false;
                new StockLayout(edit).apply(local);
            }
            case "Save" -> {
                if (!java.util.Objects.equals(source.stockLayout(),initial)) {
                    note="Stock defaults changed. Reopen settings.";
                    return;
                }
                var next=here ? new StockLayout(local) : null;
                boolean changed=!java.util.Objects.equals(initial,next);
                if (changed && !source.saveLayout(next)) { note="Terminal moved. Reopen settings."; return; }
                try { PanelTheme.save(playerRef.getUuid(),theme,edit); }
                catch (RuntimeException error) {
                    if (changed) source.saveLayout(initial);
                    note="Could not save settings.";
                    return;
                }
                CellTooltips.refresh(playerRef);
                source.saveSearchSetting(edit.remember);
                returning=true;
                world.execute(this::resume);
                return;
            }
        }
        note=targetNote();
    }

    private void resume() {
        if (!stillViewing() || !permitInput()) return;
        var ref=playerRef.getReference();
        var player=ref.getStore().getComponent(ref,Player.getComponentType());
        if (player!=null) player.getPageManager().openCustomPage(ref,ref.getStore(),source.reopen());
    }

    @Override protected void releaseView() {
        if (!returning) source.returnGrid();
    }

    @Override protected void show(View view) {
        view.text("#ThemeText",theme==PanelTheme.DARK ? "Dark" : "Light");
        view.text("#AutoPinText",edit.pin ? "On" : "Off");
        view.text("#NoticeText",edit.notify ? "On" : "Off");
        view.text("#ModNamesText",edit.modNames ? "On" : "Off");
        view.text("#RecallText",edit.remember ? "On" : "Off");
        view.text("#FocusSearchText",edit.focus ? "Auto-focus on" : "Auto-focus off");
        view.text("#LargeCountsText",edit.large ? "Large counts" : "Normal counts");
        view.text("#CleanupText",edit.clear ? "Return to network" : "Keep in grid");
        view.text("#HalfText",edit.half ? "Half stack" : "One");
        view.text("#UpgradesText",edit.upgrades ? "On" : "Off");
        view.text("#ContentsText",edit.contents ? "On" : "Off");
        view.text("#EntriesText",edit.entries+(edit.entries==1 ? " entry" : " entries"));
        view.text("#RowsText",edit.rows+" rows   /   "+9*edit.rows+" slots");
        view.text("#ScopeText",here ? source.wirelessLayout() ? "This wireless terminal" : "This terminal" : "My profile");
        view.text("#StartText",START.get(stock().start));
        view.text("#SortText",Console.SORTS.get(stock().sort));
        view.text("#ViewText",here && source.mountedLayout() ? "Mounted cell" : Console.VIEWS.get(stock().view));
        view.text("#Note",note);
    }
}
