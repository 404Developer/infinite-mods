package com.hytaleinfinite.glyph;

import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;

/** Per-viewer keys and pointer. Run only on the computer's world thread. */
final class TerminalInput {
    // BlockScreen checks the same allowlist for manually bound MouseEntered events.
    static final java.util.Set<String> CELLS=java.util.stream.IntStream.range(0,51*20)
        .mapToObj(i->"Cell"+i).collect(java.util.stream.Collectors.toUnmodifiableSet());
    private static final int[] KEY_CODES={256,258,257,259,268,265,269,261,263,264,262,260,266,267,341,340,
        290,291,292,293,294,295,296,297,298,299,300,301,342};
    private static final String[] KEY_NAMES={"Esc","Tab","Enter","Bksp","Home","Up","End","Del","Left","Down","Right","Ins",
        "PgUp","PgDn","Ctrl","Shift","F1","F2","F3","F4","F5","F6","F7","F8","F9","F10","F11","F12","Alt"};
    final TerminalViewport viewport=new TerminalViewport();
    final HeldKeys held=new HeldKeys();
    private boolean hold,middle;
    private int mouseX=1,mouseY=1,heldButton;
    private String typed="";
    private String direct="";
    private char pending;

    private Machine dragOwner;
    static void buttons(List<String> buttons) {
        buttons.addAll(List.of("KeyHold","Hold","Middle","WheelUp","WheelDown"));
        for (int i=0;i<KEY_CODES.length;i++) buttons.add("Key"+i);
    }
    static void bind(UIEventBuilder events,boolean pocket) {
        events.addEventBinding(CustomUIEventBindingType.Validating,"#Command",EventData.of("Button","Send"),false);
        events.addEventBinding(CustomUIEventBindingType.Validating,"#Stroke",EventData.of("Button","Key2"),false);
        bindPointer(events,"#Cell",pocket?20:19);
    }

    static void bindFieldControls(UIEventBuilder events) {
        events.addEventBinding(CustomUIEventBindingType.FocusGained,"#Type",EventData.of("Button","Typing"),false);
        events.addEventBinding(CustomUIEventBindingType.FocusLost,"#Type",EventData.of("Button","Blur"),false);
        events.addEventBinding(CustomUIEventBindingType.Validating,"#Type",EventData.of("Button","Return"),false);
        events.addEventBinding(CustomUIEventBindingType.Dismissing,"#Type",EventData.of("Button","Close"),false);
        // Clients which use Tab for traversal can report the destination even
        // when gameplay input actions have been suspended by the page.
        events.addEventBinding(CustomUIEventBindingType.FocusGained,"#TabStop",EventData.of("Button","Complete"),false);
        events.addEventBinding(CustomUIEventBindingType.FocusGained,"#HistoryStop",EventData.of("Button","Earlier"),false);
        events.addEventBinding(CustomUIEventBindingType.Activating,"#Leave",EventData.of("Button","Close"),true);
    }

    static void bindScreen(UIEventBuilder events,boolean pocket) {
        bindFieldControls(events);
        if (pocket) {
            // One button per Pocket character. Even columns map to the
            // exact 26 cells in the workbench's 51-column hit surface.
            for (int row=0;row<20;row++)
                for (int col=0;col<26;col++) bindCell(events,"#Point",51*row+2*col);
        } else bindPointer(events,"#Point",19);
    }

    private static void bindPointer(UIEventBuilder events,String selector,int rows) {
        for (int i=0;i<51*rows;i++) bindCell(events,selector,i);
    }

    private static void bindCell(UIEventBuilder events,String selector,int i) {
        events.addEventBinding(CustomUIEventBindingType.Activating,selector+i,EventData.of("Button","Tap"+i),false);
        events.addEventBinding(CustomUIEventBindingType.RightClicking,selector+i,EventData.of("Button","Alt"+i),false);
        events.addEventBinding(CustomUIEventBindingType.MouseEntered,selector+i,EventData.of("Enter","Cell"+i),false);
    }

    String caption() { return hold?"Release":"Drag"; }
    String middleCaption() { return middle?"Armed":"Middle"; }

    void tick(GlyphNode node,World w,java.util.UUID actor) {
        int action=held.tick(node.machine,w.getTick(),w.getTps());
        if (action==0) return;
        release();
        switch (action) {
            case 'T' -> node.event("terminate");
            case 'S' -> node.powerOff(w);
            case 'R' -> node.boot(w,actor);
        }
    }

    void type(Machine machine,World world,String value) {
        String next=Machine.clipped(value,1024);
        change(machine,world,typed,next,false);
        typed=next;
    }

    void direct(Machine machine,World world,String value) {
        String next=Machine.clipped(value,16384);
        change(machine,world,direct,next,true);
        direct=next;
    }

    // Some clients only send field edits. A single literal tab is a key.
    // The optional pairs require two independent keystrokes at the shell.
    // Never interpret pasted commands, file contents or read() as shortcuts.
    int shortcut(Machine machine,String value) {
        char prefix=pending;
        pending=0;
        if (value.length()!=direct.length()+1 || !value.startsWith(direct)) return 0;
        char c=value.charAt(direct.length());
        if (c=='\t') return 258;
        if (!machine.ready || direct.indexOf('"')>=0 || direct.indexOf('\'')>=0) return 0;
        int code=prefix==';' && c==';'?258:prefix=='!' && c=='!'?265:prefix=='!' && c=='+'?264:0;
        if (code!=0) {
            direct=direct.substring(0,direct.length()-1);
            machine.key(259,null);
        } else if (c=='!' || c==';') pending=c;
        return code;
    }

    void clearDirect() { sync(""); }
    String directText() { return direct; }
    void sync(String text) { direct=text; pending=0; }

    private void change(Machine machine,World world,String typed,String next,boolean focused) {
        if (machine!=null) {
            int prefix=0;
            while (prefix<next.length() && prefix<typed.length() && next.charAt(prefix)==typed.charAt(prefix)) prefix++;
            int tail=0;
            if (focused) {
                // When the client and shell both move their caret, inserting a
                // character in the middle must not erase and retype the tail.
                while (typed.length()-tail>prefix && next.length()-tail>prefix &&
                        typed.charAt(typed.length()-tail-1)==next.charAt(next.length()-tail-1)) tail++;
            }
            String added=next.substring(prefix,next.length()-tail);
            String text=TerminalAlphabet.paste(added);
            int removed=typed.length()-tail-prefix;
            // The field also handles Left/Right, Home, Delete, selection and
            // Ctrl+V locally. A middle edit tells us exactly where it happened,
            // even if the client sent no separate navigation packet.
            if (focused && machine.ready && (tail>0 || removed>1)
                    && typed.chars().allMatch(c->c>=32 && c<=255)) {
                machine.offer("glyph_splice",Integer.toString(prefix),Integer.toString(removed),text);
                return;
            }
            for (int i=prefix;i<typed.length()-tail && i<prefix+64;i++) press(machine,world,3);
            if (!text.isEmpty() && added.codePointCount(0,added.length())==1) {
                char c=text.charAt(0);
                if (c<32 || c>=127 && c<160) machine.offer("char",text);
                else held.press(machine,world.getTick(),world.getTps(),HeldKeys.code(c),text,text);
            } else if (!text.isEmpty()) machine.offer("paste",text);
        }
    }

    void button(Machine machine,World world,String key,boolean keyboard) {
        if (key.equals("KeyHold")) {
            if (keyboard) held.toggle(machine);
        } else if (key.equals("Middle")) {
            if (heldButton==0) middle=!middle;
        } else if (key.equals("Hold")) {
            if (hold) releaseMouse(); else hold=true;
        } else if (key.startsWith("Wheel")) {
            machine.offer("mouse_scroll",key.equals("WheelUp")?"-1":"1",""+mouseX,""+mouseY);
        } else press(machine,world,Integer.parseInt(key.substring(3)));
    }

    private void press(Machine machine,World world,int index) {
        held.press(machine,world.getTick(),world.getTps(),KEY_CODES[index],null,KEY_NAMES[index]);
    }

    void pan(GlyphNode node,String key) {
        releaseMouse();
        viewport.pan(node,key);
        int start=viewport.target(node,0);
        int width=TerminalViewport.size(node).width();
        mouseX=1+start%width;
        mouseY=1+start/width;
    }

    void pointer(Machine machine,String key) {
        if (machine==null || key.length()>8) return;
        if (dragOwner!=null && machine!=dragOwner) releaseMouse();
        var node=machine.node;
        boolean motion=key.startsWith("Cell");
        int cell;
        try { cell=Integer.parseInt(key.substring(motion?4:3)); } catch (NumberFormatException e) { return; }
        int target=viewport.target(node,cell);
        if (target<0) return;
        int width=TerminalViewport.size(node).width();
        int lastX=mouseX,lastY=mouseY;
        mouseX=1+target%width;
        mouseY=1+target/width;
        if (motion && heldButton==0) return;
        if (heldButton==0) {
            dragOwner=machine;
            heldButton=middle?3:key.startsWith("Alt")?2:1;
            middle=false;
            machine.offer("mouse_click",""+heldButton,""+mouseX,""+mouseY);
        } else if (lastX!=mouseX || lastY!=mouseY) machine.offer("mouse_drag",""+heldButton,""+mouseX,""+mouseY);
        if (!hold) releaseMouse();
    }

    void release() {
        held.release();
        middle=false;
        releaseMouse();
    }

    private void releaseMouse() {
        if (dragOwner!=null) dragOwner.offer("mouse_up",""+heldButton,""+mouseX,""+mouseY);
        dragOwner=null;
        heldButton=0;
        hold=false;
    }
}
