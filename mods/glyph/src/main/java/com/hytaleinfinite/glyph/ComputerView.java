package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.glyph.ComputerDirectory.Entry;
import java.util.*;
import java.util.concurrent.*;
import org.joml.Vector3i;

/** A server operator's remote screen. Frames and input cross worlds by value.
 * Only the target world touches the live machine, including for held keys. */
final class ComputerView extends BlockScreen {
    private record Input(String key,String value) {}
    private record Frame(String screen,String ink,String paper,String palette,int cursor,int cursorInk,
                         String state,String hint,String hold,String drag,String middle,boolean tabs,String range) {}
    private final Entry target;
    private final GlyphNode display=new GlyphNode();
    private final TerminalCells cells=new TerminalCells();
    private final List<String> buttons=new ArrayList<>();
    private final Queue<Input> pending=new ArrayBlockingQueue<>(128);
    private final TerminalInput keys=new TerminalInput();
    private CompletableFuture<Frame> loading;
    private Frame shown;
    private String command="",hint="";
    private boolean clearCommand;
    private volatile boolean closed;

    static CompletableFuture<Void> open(PlayerRef player,Entry entry) {
        World source=ComputerVisit.source(player);
        return ComputerDirectory.in(source,()->{
            var ref=player.getReference();
            if (ref==null || !ref.isValid() || ref.getStore()!=source.getEntityStore().getStore() ||
                    !player.hasPermission(GlyphCommand.PREFIX+"view")) throw new IllegalArgumentException("Player unavailable");
            if (entry.kind().equals("Runic_Terminal") && !Directives.mayUseRunic(player))
                throw new IllegalArgumentException("This Runic Terminal requires Creative mode and command permission");
            var actor=ref.getStore().getComponent(ref,Player.getComponentType());
            if (actor==null) throw new IllegalArgumentException("Player unavailable");
            var page=new ComputerView(player,source,entry);
            actor.getPageManager().openCustomPage(ref,ref.getStore(),page);
            return null;
        });
    }

    private ComputerView(PlayerRef player,World source,Entry entry) {
        super(player,source,new Vector3i(0,-1,0),"Pages/Infinite/Glyph_Computer.ui");
        target=entry;
        display.kind=entry.kind();
        buttons.addAll(List.of("Send","Halt","Power","Boot","Keys"));
        if (display.gilded()) buttons.addAll(List.of("NewTab","NextTab"));
        TerminalInput.buttons(buttons);
        TerminalViewport.buttons(buttons,display);
    }

    @Override protected boolean isThere() {
        return !closed && target.world().isAlive() && playerRef.hasPermission(GlyphCommand.PREFIX+"view")
            && (!display.runic() || Directives.mayUseRunic(playerRef));
    }
    @Override protected boolean permitInput() { return isThere(); }
    @Override protected List<String> buttons() { return buttons; }
    @Override protected List<String> textFields() { return List.of("Command","Stroke"); }
    @Override protected boolean locksInterface(String button) { return !button.startsWith("Key"); }
    @Override protected void bindControls(UIEventBuilder events) { TerminalInput.bind(events,display.pocket()); }
    @Override protected Collection<String> hoverButtons() { return TerminalInput.CELLS; }
    @Override protected void releaseView() {
        closed=true;
        pending.clear();
        if (target.world().isAlive()) target.world().execute(keys::release);
    }
    @Override protected void input(String field,String value) {
        value=Machine.clipped(value,1024);
        if (field.equals("Command")) command=value;
        else pending.offer(new Input("Stroke",value));
    }
    @Override protected void click(String key) {
        if (key.equals("Keys")) { keyboard=!keyboard; return; }
        if (!buttons.contains(key) && !key.startsWith("Tap") && !key.startsWith("Alt")) return;
        if (key.equals("Send")) {
            if (pending.offer(new Input(key,command))) { clearCommand=true; command=""; }
        } else pending.offer(new Input(key,""));
    }
    @Override protected void hover(String key,boolean entered) {
        if (entered && key.startsWith("Cell")) pending.offer(new Input(key,""));
    }

    private boolean keyboard;
    private boolean controls(GlyphNode node) {
        return node.machine!=null;
    }

    private void apply(World w,GlyphNode node,Input action) {
        String key=action.key;
        if (key.equals("Power") || key.equals("Boot")) {
            keys.release();
            if (node.active && key.equals("Power")) node.powerOff(w);
            else node.boot(w,playerRef.getUuid());
            hint=node.active?"Booting":"Off";
            return;
        }
        if (key.startsWith("Pan")) { keys.pan(node,key); return; }
        if (!controls(node)) return;
        switch (key) {
            case "Halt" -> { keys.release(); node.event("terminate"); }
            case "Send" -> hint=node.machine.input(action.value)?"Sent":"Queue full";
            case "Stroke" -> keys.type(node.machine,w,action.value);
            case "NewTab","NextTab" -> { keys.release(); if (node.machine.tabs && node.operator.equals(playerRef.getUuid().toString())) node.event("glyph_tab",key); }
            default -> {
                if (key.startsWith("Tap") || key.startsWith("Alt") || key.startsWith("Cell")) keys.pointer(node.machine,key);
                else keys.button(node.machine,w,key,true);
            }
        }
    }

    private Frame poll() {
        var w=target.world();
        var node=ComputerDirectory.resolve(target);
        if (closed || node==null || !ComputerVisit.permitted(w,playerRef,node.pos,"view")) return null;
        for (int i=0;i<128 && !closed;i++) {
            var action=pending.poll();
            if (action==null) break;
            apply(w,node,action);
        }
        if (controls(node)) keys.tick(node,w,playerRef.getUuid());
        else keys.release();
        String status=!node.active?"Press Power to start":!controls(node)?"Waiting for boot":
            keys.held.active()?keys.held.status():hint;
        var screen=keys.viewport.project(node,DisplayUpdates.Screen.of(node));
        return new Frame(screen.text(),screen.ink(),screen.paper(),screen.palette(),screen.blinkingCursor(w),screen.cursorInk(),
            "#"+node.id()+"   "+node.status()+"   /   "+w.getName(),status,keys.held.caption(),keys.caption(),keys.middleCaption(),
            node.gilded() && (node.machine==null || node.machine.tabs),keys.viewport.range(node));
    }

    @Override protected void show(View view) {
        view.text("#Title","GLYPH   /   REMOTE   /   "+target.kind().replace('_',' ').toUpperCase(Locale.ROOT));
        view.text("#ProgramTitle","KEYBOARD");
        view.visible("#Editor",true);
        view.visible("#ProgramTitle",true);
        view.visible("#Keys",true);
        view.visible("#KeyBox",keyboard);
        view.visible("#Pointer",true);
        if (clearCommand) { view.inputValue("#Command",""); clearCommand=false; }
    }
    @Override protected void showLive(View view) {
        view.visible("#KeyBox",keyboard);
        view.text("#KeyCaption",keyboard?"Hide":"Keys");
        if (loading!=null && !loading.isDone()) return;
        if (loading!=null) {
            Frame frame=loading.isCompletedExceptionally()?null:loading.getNow(null);
            if (frame==null) { closed=true; return; }
            if (!frame.equals(shown)) {
                shown=frame;
                view.text("#State",frame.state);
                view.visible("#NewTab",frame.tabs);
                view.visible("#NextTab",frame.tabs);
                TerminalViewport.show(view,frame.range);
                view.text("#Reply",frame.hint);
                view.text("#KeyHoldCaption",frame.hold);
                view.text("#HoldCaption",frame.drag);
                view.text("#MiddleCaption",frame.middle);
                display.screen=frame.screen;
                display.ink=frame.ink;
                display.paper=frame.paper;
                display.palette=frame.palette;
                display.cursorInk=frame.cursorInk;
                var lines=display.lines();
                if (Console.CELLS) cells.render(view,display,GlyphPalette.colours(display),lines,frame.cursor);
                else for (int i=0;i<20;i++) view.text("#Row"+i,i<lines.length?lines[i]:"");
            }
        }
        loading=ComputerDirectory.in(target.world(),this::poll);
    }
}
