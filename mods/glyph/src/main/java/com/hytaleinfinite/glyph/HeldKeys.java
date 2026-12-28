package com.hytaleinfinite.glyph;

import java.util.LinkedHashMap;

/** Key state belongs to this open console. Losing the page or changing the
 * running computer releases every key, including modifiers, in reverse order. */
final class HeldKeys {
    private static final int SHIFT=340, CTRL=341, ALT=342;
    private static final String NORMAL="1234567890-=[]\\;',./`";
    private static final String UPPER="!@#$%^&*()_+{}|:\"<>?~";
    private final LinkedHashMap<Integer,String> down=new LinkedHashMap<>();
    private Machine owner;
    private int repeating=-1;
    private long next;
    private int shortcut;
    private long fire;

    boolean active() { return owner!=null; }
    String caption() { return !active()?"Hold keys":down.isEmpty()?"Cancel":"Release"; }
    String status() {
        if (down.isEmpty()) return "Press keys to hold them";
        StringBuilder result=new StringBuilder("Held");
        for (String key:down.values()) result.append("  ").append(key);
        return result.toString();
    }

    void toggle(Machine machine) {
        if (active()) release();
        else owner=machine;
    }

    void release() {
        if (owner!=null) for (int code:down.reversed().keySet()) owner.keyUp(code);
        down.clear();
        repeating=-1;
        shortcut=0;
        owner=null;
    }

    static int code(char c) {
        int i=UPPER.indexOf(c);
        return i<0?Character.toUpperCase(c):NORMAL.charAt(i);
    }

    private String text(String typed) {
        if (typed==null || down.containsKey(CTRL) || down.containsKey(ALT)) return null;
        if (!down.containsKey(SHIFT)) return typed;
        char c=typed.charAt(0);
        int i=NORMAL.indexOf(c);
        return String.valueOf(i<0?Character.toUpperCase(c):UPPER.charAt(i));
    }

    void press(Machine machine,long tick,int rate,int code,String typed,String label) {
        if (owner!=machine) {
            release();
            machine.key(code,typed);
            return;
        }
        if (down.containsKey(code)) return;
        if (!owner.keyDown(code,text(typed),false)) return;
        down.put(code,label);
        if (down.containsKey(CTRL) && (code=='R' || code=='S' || code=='T') && shortcut==0) {
            shortcut=code;
            fire=tick+Math.ceilDiv(rate,2);
        }
        if (code!=CTRL && code!=SHIFT && code!=ALT) {
            repeating=code;
            next=tick+Math.max(1,rate/2);
        }
    }

    int tick(Machine machine,long tick,int rate) {
        if (machine!=owner) { release(); return 0; }
        if (shortcut!=0) return tick>=fire?shortcut:0;
        if (repeating<0 || tick<next) return 0;
        String typed=repeating<=255?down.get(repeating):null;
        owner.keyDown(repeating,text(typed),true);
        next=tick+Math.max(1,Math.round(rate/15f));
        return 0;
    }
}
