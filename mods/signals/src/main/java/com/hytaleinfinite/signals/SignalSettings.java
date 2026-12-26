package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Loaded once per server start. */
public final class SignalSettings {
    /** These run the server itself, decide who may, or act in a player's name. No setting allows them. */
    private static final List<String> SERVER = List.of("auth", "backup", "ban", "kick", "log", "maxplayers", "network", "op", "packs", "perm",
        "pidcheck", "plugin", "refer", "server", "setgroup", "stop", "sudo", "unban", "update", "whitelist", "workpool",
        // The rest of it lists the worlds and sets the start, the seed, the clock and fighting between players.
        "world add", "world load", "world pause", "world perf", "world prune", "world remove", "world rocksdb", "world save",
        "world setdefault", "world settings", "world tps");
    public static final BuilderCodec<SignalSettings> CODEC = BuilderCodec.builder(SignalSettings.class, SignalSettings::new)
        .documentation("Server settings for Signals.")
        .append(new KeyedCodec<>("OperatorBlocks", Codec.BOOLEAN), (s, v) -> s.operatorBlocks = v, s -> s.operatorBlocks)
        .documentation("Let Command Relays run commands and Prefab Relays save and load builds. Only operators can set them up.").add()
        .append(new KeyedCodec<>("BlockedCommands", Codec.STRING_ARRAY), (s, v) -> s.blocked = v.clone(), s -> s.blocked.clone())
        .documentation("More commands that a Command Relay may not run, by their full name, or a part of one, such as \"time set\". Those that run the server itself are never allowed.").add()
        .build();

    private static volatile SignalSettings current = new SignalSettings();

    private boolean operatorBlocks;
    private String[] blocked = {};

    public static void use(SignalSettings settings) { current = settings; }

    static boolean operatorBlocks() { return current.operatorBlocks; }

    /** Full names, of whole commands and of parts such as "world save". */
    public static Set<String> blockedCommands() {
        return Stream.concat(SERVER.stream(), Arrays.stream(current.blocked).map(name -> name.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ")))
            .collect(Collectors.toSet());
    }
}
