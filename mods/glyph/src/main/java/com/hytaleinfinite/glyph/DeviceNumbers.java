package com.hytaleinfinite.glyph;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Shared by all server worlds. Reserve numbers before the corresponding
 * block or stack can be saved, including when two worlds boot computers at once. */
final class DeviceNumbers {
    private DeviceNumbers() {}
    private static Path file;
    private static final Properties counts=new Properties();
    private static final Map<String,Set<Integer>> imported=new HashMap<>();

    static synchronized void open(Path folder) {
        counts.clear();
        imported.clear();
        file=folder.resolve("numbers.properties");
        try {
            Files.createDirectories(folder);
            if (Files.exists(file)) try (var input=Files.newInputStream(file)) {
                counts.load(input);
                for (String kind:counts.stringPropertyNames()) {
                    if (Integer.parseInt(counts.getProperty(kind))<0) throw new IOException("Invalid count for "+kind);
                }
            }
        } catch (IOException | IllegalArgumentException error) {
            throw new IllegalStateException("Unable to load Glyph numbers from "+file,error);
        }
    }

    // Old playtests used random IDs. Keep a loaded drive's original ID without
    // jumping over a billion unused numbers in a newly created counter.
    static synchronized void observe(String kind,int id) {
        if (id>=Integer.parseInt(counts.getProperty(kind,"0"))) imported.computeIfAbsent(kind,k->new HashSet<>()).add(id);
    }

    static synchronized int next(String kind) {
        int id=Integer.parseInt(counts.getProperty(kind,"0"));
        var taken=imported.get(kind);
        while (taken!=null && taken.contains(id)) id=Math.incrementExact(id);
        counts.setProperty(kind,Integer.toString(Math.incrementExact(id)));
        Path temp=file.resolveSibling(file.getFileName()+".new");
        try {
            try (var output=Files.newOutputStream(temp)) { counts.store(output,"Infinite Glyph next numbers"); }
            try { Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Cannot reserve a Glyph "+kind+" number",error);
        }
        return id;
    }
}
