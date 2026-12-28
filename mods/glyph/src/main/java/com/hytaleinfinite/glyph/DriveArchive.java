package com.hytaleinfinite.glyph;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.*;
import java.util.zip.*;

/** A serial's last committed files survive the loss of the block or item.
 * Guest paths are ZIP entries only. Only numeric IDs select server paths. */
final class DriveArchive {
    private DriveArchive() {}
    private static final Map<Integer,String[]> pending=new HashMap<>();
    private static ScheduledExecutorService writer;
    private static Path root;

    static synchronized void open(Path folder) {
        root=folder.resolve("computers");
        writer=Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("Glyph disk archive").factory());
    }

    static synchronized void write(int serial,String[] entries) {
        if (serial<0 || writer==null || writer.isShutdown()) return;
        if (pending.put(serial,entries)==null) writer.schedule(()->flush(serial),200,TimeUnit.MILLISECONDS);
    }

    private static void flush(int serial) {
        String[] entries;
        synchronized (DriveArchive.class) { entries=pending.remove(serial); }
        Path folder=root.resolve(Integer.toString(serial));
        try {
            Files.createDirectories(folder);
            Path temp=folder.resolve("files.zip.tmp"), dest=folder.resolve("files.zip");
            try (var zip=new ZipOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(temp)))) {
                for (int i=0;i<entries.length;i+=2) {
                    String original=entries[i];
                    String path=Drive.clean(original);
                    if (path.isEmpty()) continue;
                    zip.putNextEntry(new ZipEntry(original.endsWith("/")?path+"/":path));
                    zip.write(entries[i+1].getBytes(StandardCharsets.ISO_8859_1));
                    zip.closeEntry();
                }
            }
            try { Files.move(temp,dest,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp,dest,StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            FailureReport.log(System.getLogger(DriveArchive.class.getName()),System.Logger.Level.ERROR,
                "Unable to save backup of computer #"+serial,e);
        }
    }

    static void shutdown() {
        if (writer==null) return;
        writer.shutdown();
        try { writer.awaitTermination(10,TimeUnit.SECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}