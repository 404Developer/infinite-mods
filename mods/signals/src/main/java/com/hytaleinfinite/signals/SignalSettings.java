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
    /**
     * No setting allows these. A relay may set the rules of the game and change what is in a world. The self-test lists
     * every command that it may run, so a new one of the game has to go here or there.
     */
    private static final List<String> SERVER = List.of(
        // Who may join, speak or do what, and acting in a player's name.
        "auth", "ban", "bindings", "discovery", "kick", "landiscovery", "maxplayers", "op", "perm", "play", "refer", "setgroup", "sudo", "unban",
        "voice", "whitelist",
        // The server itself, how fast it runs, and measuring it.
        "desyncdamage", "entity lod", "entity snapshot", "interaction snapshotsource", "lighting calculation", "lighting invalidate", "log",
        "maxviewradius", "npc benchmark", "packs", "pidcheck", "plugin", "server", "setticking", "settoolhistorysize", "sleep", "stop",
        "time dilation", "triggervolume benchmark", "update", "workpool", "worldgen", "worldgen2",
        // What goes over the network.
        "chunk maxsendrate", "lighting send", "network", "networkchunksending",
        // Saving, unloading and files.
        "backup", "chunk marksave", "chunk savequeue", "chunk storagestats", "chunk unload", "commands", "convertprefabs", "editprefab",
        "instances edit", "instances migrate", "lang", "npc descriptors", "prefab delete", "prefab save", "validatecpb", "worldpath save",
        // The payment records of shared storage.
        "stowagerecovery",
        // The file rules of Glyph computers and server-side activity measurements.
        "glyph protect", "glyph unprotect", "glyph track",
        // Lattice shares two rights across server settings, file access, monitoring and administration.
        "lattice channelmode default", "lattice channelmode x2", "lattice channelmode x3", "lattice channelmode x4",
        "lattice channelmode infinite", "lattice grids", "lattice spatial", "lattice compass", "lattice testmeteorites",
        "lattice workarea", "lattice setuptestworld", "lattice tickmonitoring", "lattice chunklogger", "lattice logging",
        // Whole worlds.
        "instances spawn", "world add", "world load", "world pause", "world perf", "world prune", "world remove", "world rocksdb", "world save",
        "world setdefault", "world tps", "world settings blockticking", "world settings chunksaving", "world settings chunkstoragetype",
        "world settings chunkunloading", "world settings disabledfluidtickers", "world settings playersaving", "world settings pregenerate",
        "world settings ticking", "world settings worldgentype", "world settings worldmaptype");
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
