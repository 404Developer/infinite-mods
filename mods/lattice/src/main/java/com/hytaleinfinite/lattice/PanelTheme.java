package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.util.Config;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.codec.codecs.map.MapCodec;
import java.util.HashSet;
import java.util.Map;
import java.util.TreeMap;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Server-local player preferences, independent of the machine and its owner.
 * The dark layout is the default. No entry is needed until a player opts in. */
public enum PanelTheme {
    DARK, LIGHT;

    static final class Preferences {
        static final BuilderCodec<Preferences> CODEC=BuilderCodec.builder(Preferences.class,Preferences::new)
            .append(new KeyedCodec<>("Light",Codec.STRING_ARRAY),(p,v)->p.light=Set.copyOf(java.util.Arrays.asList(v)),
                p->p.light.stream().sorted().toArray(String[]::new)).add()
            .append(new KeyedCodec<>("NetworkMeters",new MapCodec<>(
                new EnumCodec<>(EnergyDisplay.Units.class,EnumCodec.EnumStyle.CAMEL_CASE),TreeMap::new)),
                (p,v)->p.meters=Map.copyOf(v),p->new TreeMap<>(p.meters)).add()
            .append(new KeyedCodec<>("Terminals",new MapCodec<>(TerminalOptions.CODEC,TreeMap::new)),
                (p,v)->p.terminals=Map.copyOf(v),p->new TreeMap<>(p.terminals)).add().build();
        volatile Map<String,EnergyDisplay.Units> meters=Map.of();
        volatile Map<String,TerminalOptions> terminals=Map.of();
        volatile Set<String> light=Set.of();
    }

    private static volatile Preferences preferences=new Preferences();
    private static Config<Preferences> settings;
    static void load(Config<Preferences> config) {
        settings=config;
        preferences=config.get();
    }

    static EnergyDisplay.Units meter(UUID player) {
        return preferences.meters.getOrDefault(player.toString(),EnergyDisplay.Units.E_SECOND);
    }

    static synchronized void meter(UUID player,EnergyDisplay.Units units) {
        var original=preferences.meters;
        var choices=new TreeMap<>(original);
        if (units==EnergyDisplay.Units.E_SECOND) choices.remove(player.toString());
        else choices.put(player.toString(),units);
        preferences.meters=Map.copyOf(choices);
        try { settings.save().join(); }
        catch (RuntimeException failure) {
            preferences.meters=original;
            throw failure;
        }
    }

    static TerminalOptions options(UUID player) {
        var options=preferences.terminals.get(player.toString());
        return options==null ? new TerminalOptions() : options.copy();
    }

    public static PanelTheme of(UUID user) {
        return preferences.light.contains(user.toString()) ? LIGHT : DARK;
    }

    public String label() { return name().toLowerCase(Locale.ROOT); }
    public String layout(String name) {
        if (!name.endsWith(".ui")) throw new IllegalArgumentException("Expected a UI layout");
        return this==DARK ? name : name.substring(0,name.length()-3)+"_Light.ui";
    }

    static String page(PlayerRef viewer,String name) { return of(viewer.getUuid()).layout(name); }

    static synchronized void select(Config<Preferences> config,UUID user,PanelTheme value) {
        if (of(user)==value) return;
        save(config,user,value,null);
    }

    static synchronized void save(UUID user,PanelTheme value,TerminalOptions options) {
        save(settings,user,value,options);
    }

    private static void save(Config<Preferences> config,UUID user,PanelTheme value,TerminalOptions options) {
        var original=preferences.light;
        var initial=preferences.terminals;
        var next=new HashSet<>(original);
        if (options!=null) {
            var choices=new TreeMap<>(initial);
            if (options.defaults()) choices.remove(user.toString());
            else choices.put(user.toString(),options.copy());
            preferences.terminals=Map.copyOf(choices);
        }
        if (value==LIGHT) next.add(user.toString());
        else next.remove(user.toString());
        preferences.light=Set.copyOf(next);
        try { config.save().join(); }
        catch (RuntimeException failure) {
            preferences.light=original;
            preferences.terminals=initial;
            throw failure;
        }
    }
}
