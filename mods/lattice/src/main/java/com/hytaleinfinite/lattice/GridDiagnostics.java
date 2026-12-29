package com.hytaleinfinite.lattice;

import com.google.gson.Gson;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static com.hytaleinfinite.lattice.LatticeCommand.tell;

/** Only immutable observations leave a world thread. No inventories, owner IDs
 * or link secrets are needed to inspect the wiring or measure network cost. */
final class GridDiagnostics {
    private static long generation;
    static volatile long session;

    static synchronized void monitor(boolean enabled) {
        if (!enabled) session=0;
        else if (session==0) session=++generation;
    }

    static final class Timing {
        final long epoch;
        long count,nanos,peak;
        Timing(long epoch) { this.epoch=epoch; }
    }

    static void sample(Grid g,long epoch,long nanos) {
        if (g.timing==null || g.timing.epoch!=epoch) g.timing=new Timing(epoch);
        var t=g.timing;
        t.count++;
        t.nanos+=nanos;
        t.peak=Math.max(t.peak,nanos);
    }

    private record Part(String kind,int x,int y,int z,String face,int channels,int load,boolean online) {
        Part(Device d) {
            this(d.kind,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),d.face.name(),d.used,d.channelLoad(),d.online());
        }
    }

    private record Report(String world,long serial,String mode,int devices,int online,long energy,String fault,
                          long samples,long meanNanos,long peakNanos,Part origin,List<Part> nodes,int[][] edges,int[][] edgeChannels,long[] network) {
        static Report of(Grid g,boolean detail) {
            var t=g.timing;
            boolean valid=t!=null && t.epoch==session;
            return new Report(g.world.getName(),g.segment.serial,g.mode(),g.nodes.size(),
                (int)g.nodes.stream().filter(Device::online).count(),g.energy(),g.fault,
                valid ? t.count : 0,valid ? t.nanos/t.count : 0,valid ? t.peak : 0,new Part(g.nodes.getFirst()),
                detail ? g.nodes.stream().map(Part::new).toList() : List.of(),detail ? g.segment.wiring() : null,
                detail ? g.segment.traffic() : null,
                g.plan.parts().stream().mapToLong(p->p.serial).sorted().toArray());
        }

        String summary() {
            return "#"+serial+" "+world+" "+origin.x+", "+origin.y+", "+origin.z+"   "+online+"/"+devices
                +" online   "+energy+" E"+(fault.isBlank() ? "" : "   "+fault)
                +(samples==0 ? "" : "   "+samples+" samples, mean "+meanNanos/1000+" µs, peak "+peakNanos/1000+" µs");
        }
    }

    private record Observation(String world,int anchors,List<Report> grids) {
        static Observation capture(World w,boolean detail,long serial) {
            var grids=new ArrayList<Report>();
            for (var g:Networks.inspect(w)) {
                if (serial!=0 && g.plan.parts().stream().noneMatch(p->p.serial==serial)) continue;
                grids.add(Report.of(g,detail));
            }
            return new Observation(w.getName(),NetworkAnchors.held(w),grids);
        }
    }

    static CompletableFuture<Void> survey(CommandContext ctx,Path output,long serial) {
        var tasks=new ArrayList<CompletableFuture<Observation>>();
        for (var w:Universe.get().getWorlds().values()) if (w.isAlive())
            tasks.add(CompletableFuture.supplyAsync(()->Observation.capture(w,output!=null,serial),w));
        return CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new)).orTimeout(10,TimeUnit.SECONDS)
            .thenRunAsync(()->{
                var data=tasks.stream().map(CompletableFuture::join).sorted(Comparator.comparing(Observation::world)).toList();
                var grids=data.stream().flatMap(d->d.grids.stream()).sorted(Comparator.comparingLong(Report::meanNanos)
                    .thenComparingInt(Report::devices).reversed()).toList();
                if (serial!=0 && grids.stream().noneMatch(r->r.serial==serial)) {
                    tell(ctx,"Unknown grid. Run /lattice grids for current IDs.");
                    return;
                }
                if (output!=null) {
                    try {
                        var file=write(output,data);
                        tell(ctx,"Exported "+grids.size()+" grids to "+file);
                    } catch (IOException e) { tell(ctx,"Unable to write grid export. Check server storage."); }
                    return;
                }
                tell(ctx,grids.size()+" grids, "+data.stream().mapToInt(Observation::anchors).sum()
                    +" anchored sections. Tick monitoring "+(session!=0 ? "on" : "off"));
                grids.stream().limit(12).forEach(r->tell(ctx,r.summary()));
                if (grids.size()>12) tell(ctx,"Use /lattice grids export for the complete list.");
            }).exceptionally(error->{ tell(ctx,"Could not inspect all worlds. Try again when worlds are running."); return null; });
    }

    private static Path write(Path root,List<Observation> worlds) throws IOException {
        var file=Files.createTempFile(Files.createDirectories(root.resolve("reports")),"grids-",".zip");
        try (var zip=new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
            zip.putNextEntry(new ZipEntry("grids.json"));
            zip.write(new Gson().toJson(worlds).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        } catch (IOException | RuntimeException error) {
            Files.deleteIfExists(file);
            throw error;
        }
        return file;
    }
}
