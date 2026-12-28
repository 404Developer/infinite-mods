package com.hytaleinfinite.glyph;

import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.protocol.InputKey;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import java.util.LinkedHashSet;
import java.util.UUID;
import org.bson.BsonDocument;

/** Physical keys for a focused computer. Text and clipboard edits stay in Hytale's fields. */
final class TerminalActions {
    private static final String PREFIX="Glyph_Terminal_";
    private static final String FIELD="GlyphKeyboard";
    private static PacketFilter listener;
    private String page;
    private final LinkedHashSet<Integer> held=new LinkedHashSet<>();
    private Machine owner;
    private int repeating;
    private long next;

    static void setup(JavaPlugin plugin) {
        bind(plugin,InputKey.Tab,258);
        bind(plugin,InputKey.Insert,260);
        bind(plugin,InputKey.Delete,261);
        bind(plugin,InputKey.Right,262);
        bind(plugin,InputKey.Left,263);
        bind(plugin,InputKey.Down,264);
        bind(plugin,InputKey.Up,265);
        bind(plugin,InputKey.PageUp,266);
        bind(plugin,InputKey.PageDown,267);
        bind(plugin,InputKey.Home,268);
        bind(plugin,InputKey.End,269);
        for (int i=1;i<=12;i++) bind(plugin,InputKey.valueOf("F"+i),289+i);
        bind(plugin,InputKey.LShift,340);
        bind(plugin,InputKey.LCtrl,341);
        bind(plugin,InputKey.LAlt,342);
        bind(plugin,InputKey.RShift,344);
        bind(plugin,InputKey.RCtrl,345);
        bind(plugin,InputKey.RAlt,346);
        plugin.registerInputAction(PlayerInputActionEvent.Started.class,PREFIX+"Save",e->route(e,0));
        // A focused field suspends gameplay actions. The UI sends Keycode
        // and Repeat outside the Button and @Value fields read by BlockScreen.
        listener=PacketAdapters.registerInbound((PlayerPacketWatcher)(player,packet)->{
            if (!(packet instanceof CustomPageEvent event) || event.data==null || event.data.length()>180
                    || !event.data.contains("\"GlyphKeyboard\"")) return;
            BsonDocument data;
            try { data=BsonDocument.parse(event.data); }
            catch (RuntimeException ignored) { return; }
            if (!data.isString(FIELD) || !data.isInt32("Keycode") || !data.isBoolean("Repeat")) return;
            int code=fieldCode(data.getInt32("Keycode").getValue());
            if (code==0) return;
            var ref=player.getReference();
            if (ref==null || !ref.isValid()) return;
            String id=data.getString(FIELD).getValue();
            boolean repeat=data.getBoolean("Repeat").getValue();
            ref.getStore().getExternalData().getWorld().execute(()->{
                if (!ref.isValid() || !ref.equals(player.getReference())) return;
                var body=ref.getStore().getComponent(ref,Player.getComponentType());
                if (body!=null && body.getPageManager().getCustomPage() instanceof Console console)
                    console.fieldKey(id,code,repeat);
            });
        });
    }

    static void shutdown() {
        if (listener!=null) PacketAdapters.deregisterInbound(listener);
        listener=null;
    }

    void bindField(UIEventBuilder events) {
        page=UUID.randomUUID().toString();
        events.addEventBinding(CustomUIEventBindingType.KeyDown,"#Type",EventData.of(FIELD,page),false);
    }

    boolean accepts(String id,int code) { return id.equals(page) && !held.contains(code); }

    // SDL special keycodes have the high scancode bit set. Some keyboards
    // report navigation through the numeric keypad. Text, paste, erasure,
    // validation and Tab traversal already have their own field events.
    static int fieldCode(int key) {
        if ((key & ~0xff)!=(1<<30)) return 0;
        int scan=key & 0xff;
        if (scan>=58 && scan<=69) return 290+scan-58;
        return switch (scan) {
            case 73 -> 260;
            case 74,95 -> 268;
            case 75,97 -> 266;
            case 77,89 -> 269;
            case 78,91 -> 267;
            case 79,94 -> 262;
            case 80,92 -> 263;
            case 81,90 -> 264;
            case 82,96 -> 265;
            // SDL orders Ctrl before Shift. Lua orders Shift before Ctrl.
            // Leave system keys 227 and 231 to the operating system.
            case 224 -> 341;
            case 225 -> 340;
            case 226 -> 342;
            case 228 -> 345;
            case 229 -> 344;
            case 230 -> 346;
            default -> 0;
        };
    }

    private static void bind(JavaPlugin plugin,InputKey key,int code) {
        String id=PREFIX+key.name();
        plugin.registerInputAction(PlayerInputActionEvent.Started.class,id,e->route(e,code));
        plugin.registerInputAction(PlayerInputActionEvent.Completed.class,id,e->route(e,code));
        plugin.registerInputAction(PlayerInputActionEvent.Canceled.class,id,e->route(e,code));
    }

    private static void route(PlayerInputActionEvent event,int code) {
        var player=event.getPlayerRefComponent();
        var ref=event.getPlayerRef();
        if (player==null || ref==null || !ref.isValid()) return;
        var world=ref.getStore().getExternalData().getWorld();
        var trigger=event.getTrigger();
        Runnable apply=()->{
            if (!ref.isValid() || !ref.equals(player.getReference())) return;
            var body=ref.getStore().getComponent(ref,Player.getComponentType());
            if (body==null) return;
            var page=body.getPageManager().getCustomPage();
            if (code==0) {
                if (page instanceof TerminalDocument document) document.shortcutSave();
            } else if (page instanceof Console console) console.physical(code,trigger);
        };
        if (world.isInThread()) apply.run();
        else world.execute(apply);
    }

    void key(Machine machine,int code,InputActionTrigger trigger,long tick,int tps) {
        if (machine!=owner) { release(); owner=machine; }
        if (machine==null) return;
        if (trigger==InputActionTrigger.Started) {
            if (held.contains(code) || !machine.keyDown(code,null,false)) return;
            held.add(code);
            if (code>=261 && code<=267) {
                repeating=code;
                next=tick+Math.max(1,tps/2);
            }
        } else if (held.remove(code)) {
            machine.keyUp(code);
            if (code==repeating) repeating=0;
        }
    }

    boolean repeating() { return repeating!=0; }

    void repeat(long tick,int tps) {
        if (repeating!=0 && tick>=next) {
            owner.keyDown(repeating,null,true);
            next=tick+Math.max(1,Math.round(tps/15f));
        }
    }

    void release() {
        if (owner!=null) for (int code:held.reversed()) owner.keyUp(code);
        held.clear();
        owner=null;
        repeating=0;
    }
}
