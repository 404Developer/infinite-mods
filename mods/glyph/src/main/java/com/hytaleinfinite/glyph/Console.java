package com.hytaleinfinite.glyph;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.*;
import java.util.*;
import org.joml.Vector3i;

public final class Console extends BlockScreen {
    static final boolean TEXT_SPANS=GlyphPlugin.hasMethod(View.class,"spans",String.class,String.class,Message.class);
    static final boolean CELLS=TEXT_SPANS && GlyphPlugin.hasMethod(View.class,"background",String.class,String.class);
    private TerminalCells cells=new TerminalCells();
    private final TerminalActions actions=new TerminalActions();
    private final boolean focused;
    private boolean clearDirect,fieldFocused;
    private Machine attached;
    private long awaitingEdit=-1;
    private PromptEcho echo;
    private boolean restoreDirect;
    private boolean actionsReady;
    private enum Page { PROMPT, GLASS, PROGRAM, PANEL }
    private final Page page;
    private boolean switching,transition,loaded;
    private int busyTicks;
    private String hint="";
    private String notice="";
    private GlyphNode node;
    private final Vector3i location;
    private Machine rover;
    private final Handheld.Handle handle;
    private final Prints reader;
    private final Prints.Letters framed;
    private final CopperSign sign;
    private final LinkControls links;
    private final RadioPanel radio;
    private final DiskColours diskColours;
    private final List<Slot> slots=new ArrayList<>();
    private final List<String> buttons=new ArrayList<>();
    private ProgramBuffer program=new ProgramBuffer();
    private String path="hello.lua",command="",reply="Run executes Lua. Send help for commands.";
    private DisplayUpdates.Screen previous;
    private int previousCursor;
    private String dyeStatus="";
    private boolean cargo,initial=true,replaceSource,clearCommand;
    private final TerminalInput input=new TerminalInput();
    private boolean keyboard;

    Console(PlayerRef player,World world,Vector3i at,GlyphNode node,Handheld.Handle handle) {
        this(player,world,at,node,handle,terminal(node));
    }

    private static Page terminal(GlyphNode node) {
        if (!node.computer()) return Page.PANEL;
        return node.machine!=null && node.machine.interactive()?Page.PROGRAM:Page.PROMPT;
    }

    private Console(PlayerRef player,World world,Vector3i at,GlyphNode node,Handheld.Handle handle,Page page) {
        super(player,world,at,"Pages/Infinite/Glyph_"+(page==Page.GLASS?"Glass":
            page==Page.PROMPT?(node.pocket()?"PocketPrompt":"Prompt"):
            page==Page.PROGRAM?(node.pocket()?"PocketStation":"Station"):
            node.computer()?"Computer":handle!=null?"Reader":
            node.sign()?"Sign":node.plate()?"Plate":node.cable()?"Cable":node.link()?"Port":
            node.radio()?"Radio":node.picture()?"Frame":node.press()?"Press":node.slots()>0?"Device":"Display")+".ui");
        this.page=page;
        this.node=node;
        focused=page!=Page.PANEL;
        if (focused) {
            if (page==Page.GLASS) buttons.add("ShowUI");
            else {
                buttons.addAll(List.of("CopyScreen","Tools"));
                if (!node.pocket()) buttons.addAll(List.of("Earlier","Later"));
                if (!node.pocket() || page==Page.PROMPT) buttons.add("Complete");
                if (node.rover()) buttons.add("QuickCargo");
                else if (!node.pocket()) buttons.add("HideUI");
            }
        }
        location=new Vector3i(at);
        if (node.rover()) rover=node.machine;
        this.handle=handle;
        reader=handle!=null && !node.computer()?new Prints(handle):null;
        framed=node.picture()?new Prints.Letters():null;
        sign=node.sign()?new CopperSign(node):null;
        links=node.wired()?new LinkControls(player,world,node):null;
        radio=node.radio()?new RadioPanel(node):null;
        diskColours=node.dock()?new DiskColours():null;
        if (focused) return;
        if (diskColours!=null) buttons.add("DyeDisk");
        if (sign!=null) buttons.addAll(List.of("Write","Restore"));
        if (reader!=null) buttons.addAll(List.of("Previous","Next","Gather","Bind"));
        if (framed!=null || radio!=null) buttons.addAll(List.of("Previous","Next"));
        if (node.stand()) buttons.add("OpenPocket");
        bindSlots();
        if (node.computer()) {
            buttons.addAll(List.of("Resume","Run","Save","Load","Send","Halt","Boot","Power"));
            if (!node.pocket()) buttons.add("AutoStart");
            buttons.addAll(List.of("Keys","Transfer","Stage","ClearBatch","PageBack","PageNext"));
            TerminalInput.buttons(buttons);
            TerminalViewport.buttons(buttons,node);
            if (node.gilded()) buttons.addAll(List.of("NewTab","NextTab"));
            if (node.rover()) buttons.addAll(List.of("Cargo","Back","Dye","Refit"));
        } else if (node.press()) {
            for (int i=0;i<16;i++) buttons.add("Tint"+i);
        } else if (node.plate()) {
            buttons.addAll(List.of("Share0","Cable","Unclip"));
        } else if (links!=null) {
            for (int i=0;i<6;i++) buttons.add("Share"+i);
        } else if (node.monitor() && node.gilded()) {
            for (int i=0;i<58*24;i++) buttons.add("Touch"+i);
        }
    }

    private void bindSlots() {
        if (focused) return;
        slots.clear();
        for (short i=0;i<node.slots();i++) {
            final int index=i;
            slots.add(new Slot("Slot"+i,node.inventory(),i,s->node.dock() ? !Containers.holdsItems(s) : node.accepts(index,s)));
        }
    }

    @Override protected void inventoryChanged() {
        BlockEntities.markChanged(world,location.x,location.y,location.z);
    }

    public static Console open(PlayerRef player,Ref<ChunkStore> ref) {
        if (ref==null || !ref.isValid()) return null;
        var w=ref.getStore().getExternalData().getWorld();
        var p=BlockEntities.position(ref,ref.getStore());
        var d=p==null?null:GlyphNode.at(w,p.x,p.y,p.z);
        if (d==null || d.runic() && !Directives.mayUseRunic(player)) return null;
        var console=new Console(player,w,p,d,null);
        if (d.computer() && !console.permitInput()) return null;
        if (d.monitor() && console.permitInput() && DisplayWall.aim(w,d,player)) return null;
        return console;
    }

    @Override protected boolean isThere() {
        if (node.runic() && !Directives.mayUseRunic(playerRef)) return false;
        if (handle!=null) return handle.held();
        var ref=playerRef.getReference();
        if (ref==null || !ref.isValid() || ref.getStore().getExternalData().getWorld()!=world) return false;
        if (node.rover()) {
            // A step transfers the running machine, but the destination owns
            // a new block entity and a separate copy of the cargo container.
            if (node.machine!=null) rover=node.machine;
            if (rover!=null && rover.node!=node) {
                var moved=rover.node;
                if (node.identity==null || moved.identity!=node.identity || !moved.rover()) return false;
                location.set(BlockPos.x(moved.pos),BlockPos.y(moved.pos),BlockPos.z(moved.pos));
                node=moved;
                bindSlots();
            }
        }
        if (node.mount==null?GlyphNode.at(world,location.x,location.y,location.z)!=node:!node.mount.present(world,node)) return false;
        // Portable computers use the same typing page, but a moving Rover
        // must still follow its cargo and recheck the claim at every step.
        if (node.computer() && node.glass()) return TerminalPrompt.near(ref,location);
        var body=ref.getStore().getComponent(ref,TransformComponent.getComponentType());
        return body!=null && body.getPosition().distanceSquared(location.x+.5,location.y+.5,location.z+.5)<=64
            && (!node.rover() || canUseHere());
    }

    @Override protected boolean permitInput() {
        return isThere() && (node.rover() || canUseHere());
    }

    private boolean canUseHere() {
        if (handle!=null || !MachinePermissions.registered()) return true;
        int x=location.x,y=location.y,z=location.z;
        var block=Blocks.type(world,x,y,z);
        return block!=null && MachinePermissions.check(new MachinePermissions.Contact(world,playerRef.getUuid(),
            x,y,z,Direction.DOWN,MachinePermissions.Kind.USE,"Glyph_"+(node.mount==null?node.kind:node.mount.stand.kind),block,ItemStack.EMPTY,""))
            !=MachinePermissions.Decision.DENY;
    }

    @Override protected void releaseView() {
        actionsReady=false;
        input.release();
        detach();
        if (handle!=null) handle.releaseView();
    }

    private void detach() {
        echo=null;
        if (attached!=null && attached.focused==this) attached.focused=null;
        attached=null;
        awaitingEdit=-1;
        actions.release();
    }

    private void resumeTerminal() {
        if (!focused) { switchPage(terminal(node),false); return; }
        input.release();
        restoreDirect=true;
        fieldFocused=true;
        armActions();
        previous=null;
        cells=new TerminalCells();
        clearDirect=false;
        // Mount a fresh AutoFocus field even after an editor or keyboard button had focus.
        rebuild();
    }

    private void armActions() {
        // Input actions are queued onto the world thread. Drain any action
        // sent before F or before coming back from Tools first.
        actionsReady=false;
        world.execute(()->actionsReady=focused && stillViewing());
    }

    void physical(int code,InputActionTrigger trigger) {
        if (!actionsReady || !focused || !stillViewing() || !typing() || node.machine!=attached) {
            actions.release();
            return;
        }
        if (trigger==InputActionTrigger.Started && (code==258 || code==262 || code==264 || code==265))
            awaitingEdit=attached.promptEdit;
        actions.key(attached,code,trigger,world.getTick(),world.getTps());
    }

    void fieldKey(String id,int code,boolean repeat) {
        if (!actionsReady || !focused || !actions.accepts(id,code) || !stillViewing()
                || !typing() || node.machine!=attached) return;
        if (code==262 || code==264 || code==265) awaitingEdit=attached.promptEdit;
        // TextField has no KeyUp event. Release every press so nothing
        // remains held if focus changes or the page closes during repeat.
        if (attached.keyDown(code,null,repeat)) attached.keyUp(code);
    }

    // Only the operator's own open terminal can receive the file editor.
    // A guest may still type on a shared computer without inheriting file privileges.
    boolean document(Machine owner,String name,String mode) {
        if (!focused || owner!=node.machine || !controls() || !permitInput() || !stillViewing()) return false;
        openDocument(name,mode);
        return true;
    }

    private void openDocument(String name,String mode) {
        world.execute(()->{
            if (!focused || !stillViewing() || !permitInput()) return;
            if (name!=null && !controls()) return;
            var ref=playerRef.getReference();
            var player=ref.getStore().getComponent(ref,Player.getComponentType());
            if (player==null) return;
            try {
                var document=new TerminalDocument(playerRef,world,location,this,name,mode);
                player.getPageManager().openCustomPage(ref,ref.getStore(),document);
            } catch (IllegalArgumentException ex) { notice=ex.getMessage(); }
        });
    }

    String copyText() {
        var image=input.viewport.project(node,DisplayUpdates.visible(node));
        var result=new StringJoiner("\n");
        for (String row:node.lines(image.text(),image.ink())) {
            var text=new StringBuilder();
            for (char c:row.toCharArray()) text.append(c==' '?" ":TerminalAlphabet.letter(c));
            result.add(text.toString().stripTrailing());
        }
        return result.toString().stripTrailing();
    }
    public GlyphNode device() { return node; }

    // Only a placed Terminal with the overlay hidden needs a live block face.
    boolean glassTarget() {
        return page==Page.GLASS && node.computer() && node.glass() && isThere();
    }

    DisplayUpdates.Screen glassImage(DisplayUpdates.Screen actual) {
        if (echo!=null && (attached!=node.machine || awaitingEdit>=0 || !echo.valid(attached,world.getTick()))) echo=null;
        return echo==null?actual:echo.image();
    }

    private void watchKeyboard() {
        if (attached!=node.machine) {
            detach();
            attached=node.machine;
        }
        if (controls()) attached.focused=this;
    }

    Console restored(String message) {
        // The editor may outlive a Rover step. Use its current position
        // and preserve a held Pocket's identity and active slot checks.
        var next=nextPage(page==Page.GLASS?page:terminal(node));
        next.notice=message;
        return next;
    }

    private Console nextPage(Page target) {
        var next=new Console(playerRef,world,new Vector3i(location),node,handle,target);
        next.transition=true;
        next.program=program;
        next.path=path;
        next.loaded=loaded;
        next.command=command;
        next.reply=reply;
        next.keyboard=keyboard;
        next.replaceSource=loaded;
        return next;
    }

    // Recheck the exact page and machine on the world thread. A queued
    // transition may race Esc, a new editor, a Rover step or a change of item.
    private void switchPage(Page target,boolean openCargo) {
        if (switching) return;
        switching=true;
        world.execute(()->{
            switching=false;
            if (!stillViewing() || !permitInput()) return;
            var ref=playerRef.getReference();
            var player=ref.getStore().getComponent(ref,Player.getComponentType());
            if (player==null) return;
            Page destination=target==Page.PANEL || target==Page.GLASS?target:terminal(node);
            if (destination==page) return;
            var next=nextPage(destination);
            next.cargo=openCargo;
            if (next.focused && focused && node.machine!=null && !node.machine.ready) {
                next.input.sync(input.directText());
                next.restoreDirect=true;
            }
            player.getPageManager().openCustomPage(ref,ref.getStore(),next);
        });
    }
    @Override protected List<String> buttons() { return buttons; }
    @Override protected List<String> textFields() {
        if (sign!=null) return CopperSign.FIELDS;
        if (focused) return List.of("Type");
        return node.computer()?List.of("Source","Path","Command","Stroke"):List.of();
    }
    @Override protected boolean locksInterface(String button) {
        return !button.startsWith("Key") && !button.startsWith("Touch");
    }
    @Override protected void bindControls(UIEventBuilder events) {
        if (!node.computer()) return;
        if (!focused) { TerminalInput.bind(events,node.pocket()); return; }
        if (page==Page.PROGRAM) TerminalInput.bindScreen(events,node.pocket());
        else TerminalInput.bindFieldControls(events);
        actions.bindField(events);
    }
    @Override protected List<Slot> slots() { return slots; }
    @Override protected Collection<String> hoverButtons() { return node.computer()?TerminalInput.CELLS:Set.of(); }
    @Override protected void hover(String key,boolean entered) {
        if (entered && key.startsWith("Cell") && typing() && !cargo) input.pointer(node.machine,key);
    }
    @Override protected void input(String field,String value) {
        if (sign!=null) { sign.input(field,value); return; }
        switch (field) {
            case "Path" -> path=Machine.clipped(value,Drive.MAX_PATH);
            case "Source" -> {
                if (!program.edit(value)) {
                    replaceSource=true;
                    reply="Editor full. Add a page";
                }
            }
            case "Command" -> command=Machine.clipped(value,1024);
            case "Stroke" -> input.type(!cargo && typing()?node.machine:null,world,value);
            case "Type" -> {
                fieldFocused=focused;
                if (focused && typing() && !value.equals(input.directText())) {
                    awaitingEdit=-1;
                    int key=input.shortcut(node.machine,value);
                    if (key!=0) {
                        awaitingEdit=node.machine.promptEdit;
                        node.machine.key(key,null);
                        restoreDirect=true;
                    } else {
                        if (page==Page.GLASS && attached==node.machine)
                            echo=PromptEcho.type(node,echo,input.directText(),value,world.getTick());
                        input.direct(node.machine,world,value);
                    }
                    if (!value.isEmpty()) notice="";
                }
            }
        }
    }

    private void load() {
        String contents;
        try {
            contents=editable()==null?node.file(path):node.machine.edit(world,path,null);
        } catch (IllegalArgumentException e) {
            reply=e.getMessage();
            return;
        }
        if (contents==null) { reply="File not found"; return; }
        program.load(contents);
        replaceSource=true;
        reply="Loaded "+path;
    }

    private Machine editable() {
        if (node.active && !node.operator.equals(playerRef.getUuid().toString()))
            throw new IllegalArgumentException("Reboot under your permissions before editing");
        if (node.machine==null && Drive.clean(path).split("/",2)[0].matches("disk[0-9]*"))
            throw new IllegalArgumentException("Power on to use a disk");
        return node.machine;
    }

    // Claim checks run on every input. Sharing a keyboard does not transfer
    // ownership of the file editor, refits, upgrades or program submission.
    private boolean typing() { return node.machine!=null && permitInput(); }

    private boolean controls() {
        return node.machine!=null && node.operator.equals(playerRef.getUuid().toString());
    }

    @Override protected void click(String key) {
        if (node.computer()) {
            if (key.equals("Return")) {
                if (focused && typing()) {
                    echo=null;
                    awaitingEdit=-1;
                    input.button(node.machine,world,"Key2",false);
                    input.clearDirect();
                    clearDirect=true;
                } else if (focused && !node.active) node.boot(world,playerRef.getUuid());
                return;
            }
            if (key.equals("HideUI") || key.equals("ShowUI")) {
                if (focused && node.glass() && permitInput()) {
                    switchPage(key.equals("HideUI")?Page.GLASS:terminal(node),false);
                }
                return;
            }
            if (key.equals("CopyScreen")) { if (focused) openDocument(null,"copy"); return; }
            if (key.equals("QuickCargo")) {
                if (focused && node.rover() && permitInput()) switchPage(Page.PANEL,true);
                return;
            }
            if (key.equals("Tools")) { if (focused) switchPage(Page.PANEL,false); return; }
            if (key.equals("Resume")) { if (!focused) resumeTerminal(); return; }
            if (key.equals("Typing") || key.equals("Blur")) {
                fieldFocused=focused && key.equals("Typing");
                return;
            }
            if (key.equals("Earlier") || key.equals("Later") || key.equals("Complete")) {
                if (focused && typing()) {
                    int code=key.equals("Earlier")?265:key.equals("Later")?264:258;
                    awaitingEdit=node.machine.promptEdit;
                    node.machine.key(code,null);
                    notice="";
                    resumeTerminal();
                }
                return;
            }
        }
        if (links!=null) {
            if (buttons.contains(key)) links.click(key);
            return;
        }
        if (key.startsWith("Tap") || key.startsWith("Alt")) {
            if (typing() && !cargo) {
                if (focused && node.machine.ready && key.startsWith("Tap")) awaitingEdit=node.machine.promptEdit;
                input.pointer(node.machine,key);
            }
            return;
        }
        if (!buttons.contains(key)) return;
        if (diskColours!=null) {
            if (key.equals("DyeDisk") && permitInput()) diskColours.dye(world,playerRef,node);
            return;
        }
        if (radio!=null) { radio.click(key); return; }
        if (framed!=null) {
            if (!permitInput()) return;
            if (key.equals("OpenPocket")) {
                var target=node.mountedPocket(world);
                var actor=playerRef.getReference();
                if (target==null || actor==null || !actor.isValid()) return;
                var store=actor.getStore();
                var player=store.getComponent(actor,Player.getComponentType());
                if (player!=null) player.getPageManager().openCustomPage(actor,store,
                    new Console(playerRef,world,new Vector3i(x,y,z),target,null));
            } else node.exhibit().flip(world,node,key);
            return;
        }
        if (sign!=null) { sign.click(world,key); return; }
        if (node.press() && key.startsWith("Tint")) {
            node.pressColour=Integer.parseInt(key.substring(4));
            node.changed(world);
            return;
        }
        if (reader!=null) { reader.click(key); return; }
        if (key.startsWith("Pan")) { input.pan(node,key); return; }
        if (key.equals("Keys")) { keyboard=!keyboard; input.release(); return; }
        if (key.startsWith("Key") || key.equals("Hold") || key.equals("Middle") || key.startsWith("Wheel")) {
            if (!typing()) { reply="Press Power first"; return; }
            input.button(node.machine,world,key,keyboard && !cargo);
            return;
        }
        if (key.startsWith("Touch")) {
            int index=Integer.parseInt(key.substring(5));
            DisplayWall.touch(world,node,index);
            return;
        }
        try {
            switch (key) {
                case "Back" -> { if (cargo) resumeTerminal(); }
                case "Cargo" -> { if (!focused) { input.release(); cargo=true; dyeStatus=""; } }
                case "Refit" -> {
                    if (!cargo || !node.rover()) return;
                    if (!controls()) { dyeStatus="Reboot to take control"; return; }
                    var result=Retrofit.craft(world,node,1,"refit");
                    dyeStatus=result==null?"Check the part positions and empty mounts":
                        Boolean.parseBoolean(result[1])?"Machine refitted":result[2];
                }
                case "Dye" -> {
                    if (!cargo || !node.rover()) return;
                    if (!controls()) { dyeStatus="Reboot to take control"; return; }
                    var held=node.inventory().getItemStack((short)node.selected);
                    var result=RoverCoat.apply(world,node.machine,node,Direction.DOWN,held);
                    dyeStatus=Boolean.parseBoolean(result[1])?"Finish applied":result[2];
                }
                case "Boot" -> { node.boot(world,playerRef.getUuid()); reply="Booting"; }
                case "AutoStart" -> {
                    if (!permitInput() || node.pocket()) return;
                    if (!node.operator.equals(playerRef.getUuid().toString()) || node.runic() && node.approval==null) {
                        reply="Reboot to take control";
                        return;
                    }
                    node.autoStart(world,!node.autoStart());
                    reply=node.autoStart()?"Boot on load enabled":"Manual power after shutdown";
                }
                case "Power" -> {
                    if (node.active) node.powerOff(world); else node.boot(world,playerRef.getUuid());
                    reply=node.active?"Booting":"Off";
                }
                case "Halt" -> {
                    input.held.release();
                    reply=node.event("terminate")?"Stop requested":"Off";
                }
                case "NewTab","NextTab" -> {
                    input.held.release();
                    if (!node.operator.equals(playerRef.getUuid().toString())) reply="Reboot to run under your permissions";
                    else if (node.machine!=null && !node.machine.tabs) reply="Tabs are off in settings";
                    else reply=node.event("glyph_tab",key)?"Tab request sent":"Power off or queue full";
                }
                case "Stage","Transfer" -> {
                    if (!controls()) { reply="Reboot to take control"; return; }
                    reply=program.submit(path,key.equals("Transfer"),node.machine);
                }
                case "ClearBatch" -> { program.clear(); reply="File selection cleared"; }
                case "PageBack","PageNext" -> {
                    program.turn(key.equals("PageNext"));
                    replaceSource=true;
                }
                case "Save" -> {
                    var computer=editable();
                    if (computer==null) node.save(world,path,program.text());
                    else computer.edit(world,path,program.text());
                    reply="Saved "+path;
                }
                case "Load" -> load();
                case "Run","Send" -> {
                    if (node.machine==null) { reply="Press Power first"; return; }
                    if (key.equals("Run") && !node.machine.ready) { reply="A program is running. Stop it first."; return; }
                    if (key.equals("Run") && !controls() || key.equals("Send") && !typing()) {
                        reply="Reboot to run under your permissions";
                        return;
                    }
                    if (key.equals("Run")) reply=node.event("run",program.text(),path)?"Submitted":"Queue full";
                    else {
                        clearCommand=node.machine.input(command);
                        reply=clearCommand?"Sent":"Queue full";
                    }
                }
            }
        } catch (IllegalArgumentException error) { reply=error.getMessage(); }
    }

    @Override protected void show(View view) {
        if (reader!=null) { reader.show(view); return; }
        if (initial && node.computer()) {
            if (focused) { fieldFocused=true; armActions(); }
            if (!transition && !node.active) node.boot(world,playerRef.getUuid());
            if (focused && node.machine!=null && node.machine.ready && !node.machine.promptText.isEmpty()) {
                input.sync(node.machine.promptText);
                restoreDirect=true;
            }
            if (!focused && !loaded) {
                if (node.file("startup.lua")!=null) path="startup.lua";
                String saved=node.file(path);
                program.load(saved==null?"print('Hello, workshop!')":saved);
                replaceSource=loaded=true;
            }
            if (!focused && !command.isEmpty()) view.inputValue("#Command",command);
        }
        initial=false;
        if (focused) {
            if (clearDirect) { view.inputValue("#Type",""); clearDirect=false; }
            if (restoreDirect) { view.inputValue("#Type",input.directText()); restoreDirect=false; }
            view.visible("#Station",true);
            view.visible("#KeyboardFocus",true);
            if (page==Page.GLASS) view.visible("#ShowUI",true);
            else {
                view.visible("#Face",true);
                view.visible("#Lip",true);
                if (!node.pocket()) {
                    view.visible("#HideUI",node.glass());
                    view.visible("#QuickCargo",node.rover());
                }
            }
            return;
        }
        view.text("#Title","GLYPH   /   "+node.kind.replace('_',' ').toUpperCase(Locale.ROOT));
        if (sign!=null) { sign.show(view); return; }
        if (framed!=null) {
            if (node.stand()) view.text("#FrameLabel","PLACE A PRINT, FOLIO, JOURNAL OR POCKET");
            return;
        }
        if (links!=null || radio!=null) return;
        if (node.computer()) {
            view.visible("#Bench",true);
            view.visible("#Resume",!cargo);
            view.visible("#Editor",!cargo);
            view.visible("#Pointer",!cargo);
            view.visible("#Program",!keyboard);
            view.visible("#KeyBox",keyboard);
            view.text("#KeyCaption",keyboard?"Editor":"Keys");
            view.text("#HoldCaption",input.caption());
            view.text("#MiddleCaption",input.middleCaption());
            view.visible("#Cargo",node.rover());
            view.visible("#AutoStart",!node.pocket());
            if (!node.pocket()) view.text("#AutoCaption",node.autoStart()?"Auto-start on":"Auto-start off");
            view.visible("#Back",node.rover());
            view.visible("#Dye",node.rover());
            view.visible("#Refit",node.rover());
            for (String name:List.of("Keys","Transfer","Stage","ClearBatch","Run","Save","Load"))
                view.visible("#"+name,true);
            if (node.machine!=null && node.machine.editor!=null) {
                path=node.machine.editor;
                node.machine.editor=null;
                program.load("");
                replaceSource=true;
                load();
            }
            if (replaceSource) {
                view.inputValue("#Path",path);
                view.inputValue("#Source",program.page());
                replaceSource=false;
            }
            view.text("#PageCount",program.position());
            view.visible("#PageBack",program.canGoBack());
            view.text("#NextCaption",program.forward());
            view.text("#StageCaption",program.addCaption());
            if (clearCommand) { command=""; view.inputValue("#Command",""); clearCommand=false; }
        }
        if (node.slots()>0) {
            view.visible("#Bays",!node.computer() || cargo);
            for (int i=0;i<slots.size();i++) view.visible("#Slot"+i,true);
            view.text("#Instructions",node.dock()?"Insert a Disk, Terminal, Pocket or Rover. Click it to take it back.":
                node.press()?"Ink in slot 1. Load Paper or a Print in slots 2 to 7. Collect Prints from 8 to 13.":
                Rover.needsFuel()?"Put charcoal in the highlighted slot. Return to Terminal and run turtle.refuel(1).":
                "Slots run left to right. This server gives Rovers unlimited travel fuel.");
        }
        if (!node.computer() && node.slots()==0) view.text("#Hint",hint());
    }

    private String hint() {
        return switch (node.kind) {
            case "Gilded_Display" -> "Touch the display to send a monitor_touch event.";
            case "Rune_Relay" -> Directives.RELAYS?"Connect a terminal. Use peripheral.find('command') to set and run an approved command.":"Rune Relays are disabled on this server.";
            case "Display" -> "Write to this screen with peripheral.find('monitor').";
            case "Signal_Relay" -> "Connect to a terminal and address this relay as redstone_relay.";
            case "Chime" -> "Use peripheral.find('speaker').playNote('harp', 1, 12).";
            default -> "";
        };
    }

    @Override protected void showLive(View view) {
        if (focused) {
            if (node.machine!=null && node.machine.editor!=null && controls()) {
                switchPage(Page.PANEL,false);
                return;
            } else {
                watchKeyboard();
                if (attached!=null && awaitingEdit>=0 && attached.promptEdit!=awaitingEdit) {
                    awaitingEdit=-1;
                    if (permitInput()) {
                        input.sync(attached.promptText);
                        view.inputValue("#Type",input.directText());
                    }
                }
                if (actions.repeating()) {
                    if (typing()) actions.repeat(world.getTick(),world.getTps());
                    else actions.release();
                }
                if (page==Page.GLASS) return;
                if (page==Page.PROMPT) {
                    if (attached==null || attached.ready) busyTicks=0;
                    else if (attached.reading || ++busyTicks>=2 && attached.interactive()) switchPage(Page.PROGRAM,false);
                    showPrompt(view);
                } else if (attached!=null && attached.ready) switchPage(Page.PROMPT,false);
                view.text("#Prompt",!notice.isEmpty()?notice:!node.active?"Off    /    Enter to start":
                    !fieldFocused?"Type here":attached!=null && attached.ready?hint.isEmpty()?"Ready to type":hint:"Enter to send");
                if (page==Page.PROGRAM) showDisplay(view);
                return;
            }
        }
        if (node.computer()) {
            if (input.held.active()) {
                if (typing()) input.tick(node,world,playerRef.getUuid());
                else input.held.release();
            }
            boolean tabs=node.gilded() && (node.machine==null || node.machine.tabs);
            view.visible("#NewTab",tabs);
            view.visible("#NextTab",tabs);
            if (program.unclaimed(node.machine)) reply="Transfer unread. Run import and try again";
            view.text("#KeyHoldCaption",input.held.caption());
            view.text("#Reply",input.held.active()?input.held.status():reply);
        }
        if (sign!=null) { sign.live(view); return; }
        if (reader!=null) return;
        if (framed!=null) {
            var exhibit=node.exhibit();
            exhibit.sync(world,node);
            if (node.stand() && node.desk().show(view,framed)) return;
            exhibit.show(view,framed);
            if (node.stand() && !node.occupied(0,1)) view.text("#State","Empty stand");
            return;
        }
        if (links!=null) { links.show(view); return; }
        if (radio!=null) { radio.show(view,world,node,permitInput()); return; }
        if (node.dock()) {
            diskColours.show(playerRef,node,view);
            view.text("#State",!node.occupied(0,1)?"Removable storage":
                Devices.medium(node.inventory().getItemStack((short)0))?"Media loaded":"Unreadable item");
            return;
        }
        view.text("#State",node.computer()?"#"+node.id()+"  "+node.status()+(node.rover()?"  /  "+Rover.fuelDisplay(node)+" fuel":""):
            node.monitor()?node.gilded()?"Colour  /  Touch":"Monochrome":node.press()?"25 × 21":"");
        if (node.rover() || node.pocket()) PigmentMix.swatch(view,node.drive.rgb());
        if (node.rover() && cargo) view.text("#DyeStatus",RoverCoat.description(node.drive.coat,node.drive.bands)+"   /   "+
            (dyeStatus.isEmpty()?"Use pigment in the selected slot":dyeStatus));
        if (node.press()) {
            var page=node.page;
            view.text("#InkName","Next page   /   "+Prints.NAMES[node.pressColour]);
            view.text("#PageStatus",page==null?"Ready for a new page":
                "Page in progress   /   "+Prints.NAMES[page.colour]+"   /   "+page.x+", "+page.y);
        }
        if (node.rover() && cargo) {
            for (int i=0;i<16;i++) view.visible("#Focus"+i,i==node.selected);
            view.text("#Selected","Selected slot "+(node.selected+1)+"   /   turtle.select("+(node.selected+1)+")");
        }
        if (node.slots()>0 && !node.rover()) return;
        showDisplay(view);
    }

    private void showDisplay(View view) {
        var snapshot=DisplayUpdates.visible(node);
        if (node.computer()) {
            snapshot=input.viewport.project(node,snapshot);
            if (!focused) TerminalViewport.show(view,input.viewport.range(node));
        }
        int cursor=snapshot.blinkingCursor(world);
        if (cursor==previousCursor && snapshot.equals(previous)) return;
        previous=snapshot;
        previousCursor=cursor;
        String[] colours=GlyphPalette.colours(node,snapshot.palette());
        String[] lines=node.lines(snapshot.text(),snapshot.ink());
        if (CELLS && (node.computer() || node.monitor())) {
            cells.render(view,node,snapshot,colours,lines,cursor,focused);
            return;
        }
        int count=focused && !node.pocket()?19:node.computer()?20:24;
        String row=focused?"#WideRow":"#Row";
        drawRows(view,snapshot,lines,colours,row,count,cursor);
    }

    // A shell prompt is a local TextField, never a second copy of the
    // server's draft. Only history, Tab, and explicit submission replace it.
    // Program output and masked reads still belong to the terminal emulator.
    private void showPrompt(View view) {
        if (attached==null || !attached.ready) return;
        var image=input.viewport.project(node,DisplayUpdates.visible(node));
        if (image.equals(previous)) return;
        var size=TerminalViewport.size(node);
        int width=size.columns(),rows=size.rows();
        String[] lines=node.lines(image.text(),image.ink());
        int row=image.cursor()<0?Math.min(lines.length,rows)-1:Math.min(image.cursor()/width,rows-1);
        if (image.cursor()<0) while (row>0 && lines[row].isBlank()) row--;
        if (row<0 || row>=lines.length) return;
        String line=lines[row];
        int mark=line.indexOf("> ");
        hint=mark>0?line.substring(0,mark):"";
        int caret=image.cursor();
        if (caret>=0 && caret%width<line.length() && GlyphPalette.index(image.paper(),caret,15)==7) {
            String suffix=line.substring(caret%width).stripTrailing();
            if (!suffix.isEmpty()) hint="Tab   "+line.substring(mark<0?0:Math.min(mark+2,caret%width)).strip();
        }
        var before=previous;
        previous=image;
        int end=row*(width+1),inkEnd=row*width;
        if (before!=null && row==previousCursor && before.palette().equals(image.palette())
                && before.text().regionMatches(0,image.text(),0,end)
                && before.ink().regionMatches(0,image.ink(),0,inkEnd)
                && before.paper().regionMatches(0,image.paper(),0,inkEnd)) return;
        previousCursor=row;
        for (int i=0;i<rows-1;i++) view.visible("#WideRow"+i,i<row);
        drawRows(view,image,lines,GlyphPalette.colours(node,image.palette()),"#WideRow",row,-1);
    }

    private void drawRows(View view,DisplayUpdates.Screen snapshot,String[] lines,String[] colours,String row,int count,int cursor) {
        for (int i=0;i<count;i++) {
            String line=i<lines.length?lines[i]:"";
            if (!TEXT_SPANS) { view.text(row+i,line.stripTrailing()); continue; }
            Message rich=Message.raw("");
            int width=line.length();
            StringBuilder text=new StringBuilder(),key=new StringBuilder(snapshot.palette());
            int last=0;
            for (int j=0;j<width;j++) {
                int k=i*width+j;
                int fg=GlyphPalette.index(snapshot.ink(),k,0);
                int bg=GlyphPalette.index(snapshot.paper(),k,15);
                char c=line.charAt(j);
                if (cursor==k) { c='_'; fg=snapshot.cursorInk(); }
                if (c==' ' && bg!=15) { c='█'; fg=bg; }
                if (last!=fg && !text.isEmpty()) { rich.insert(Message.raw(text.toString()).color(colours[last])); text.setLength(0); }
                text.append(c);
                key.append((char)fg).append(c);
                last=fg;
            }
            if (!text.isEmpty()) rich.insert(Message.raw(text.toString()).color(colours[last]));
            view.spans(row+i,key.toString(),rich);
        }
    }
}
