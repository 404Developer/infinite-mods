package com.hytaleinfinite.glyph;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Spread computers over bounded, isolated interpreter processes. Start a
 * small pool for busy worlds instead of a full JVM per computer. Within a
 * process only the active guest allocates Lua state or handles requests. */
final class RuntimePool {
    private static final AtomicInteger NEXT = new AtomicInteger();
    private static final int THREADS=Math.max(1,Integer.getInteger("infinite.glyph.computerThreads",Math.min(4,Runtime.getRuntime().availableProcessors())));
    private static final Map<Integer,RuntimePool> WORKERS=new HashMap<>();
    private static boolean stopped;

    private static final java.util.concurrent.Semaphore RUNNERS=new java.util.concurrent.Semaphore(THREADS,true);
    private static final java.util.List<RuntimePool> pools=new java.util.ArrayList<>();
    private int users;
    private static synchronized RuntimePool worker(int session,int mode) {
        if (stopped) throw new java.util.concurrent.RejectedExecutionException("Glyph stopped");
        var pool=WORKERS.get(session);
        if (mode==1 && pool==null) {
            for (var current:pools) if (pool==null || current.users<pool.users) pool=current;
            if (pool==null || pool.users>=24 || pool.users>0 && pools.size()<THREADS) {
                pool=new RuntimePool();
                pools.add(pool);
            }
            pool.users++;
            WORKERS.put(session,pool);
        } else if (mode==0 && pool!=null) {
            WORKERS.remove(session);
            pool.users--;
        }
        return pool;
    }
    private static synchronized void retire(RuntimePool pool) {
        if (pool.users==0 && pools.size()>THREADS && pools.remove(pool)) pool.stop();
    }
    private final ThreadPoolExecutor jobs=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,
        new LinkedBlockingQueue<>(),Thread.ofPlatform().daemon().name("Glyph I/O").factory());
    private final java.util.concurrent.ScheduledThreadPoolExecutor timer =
        new java.util.concurrent.ScheduledThreadPoolExecutor(1,Thread.ofPlatform().daemon().name("Glyph watchdog").factory());
    private volatile Process child;
    private DataInputStream in;
    private DataOutputStream out;

    private RuntimePool() {
        timer.setRemoveOnCancelPolicy(true);
    }

    record Session(int id,ComputerMetrics metrics,Machine owner) {
        Session(Machine owner) {
            this(NEXT.incrementAndGet(),new ComputerMetrics(owner.node.identity.number(),owner.node.id()),owner);
        }
    }

    private synchronized void launch() throws Exception {
        if (jobs.isShutdown()) throw new IOException("Glyph stopped");
        Path jar = Path.of(Interpreter.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path java = Path.of(System.getProperty("java.home"),"bin","java");
        child = new ProcessBuilder(java.toString(), "-Xms8m", "-Xmx384m", "-XX:+UseSerialGC", "-XX:ActiveProcessorCount=1", "-XX:TieredStopAtLevel=1",
            "-Dinfinite.glyph.computerSpace="+Wire.CAPACITY,
            "-Dinfinite.glyph.timeSharing=true",
            "-cp", jar.toString(), Interpreter.class.getName())
            .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        in = new DataInputStream(new BufferedInputStream(child.getInputStream()));
        out = new DataOutputStream(new BufferedOutputStream(child.getOutputStream()));
    }

    static CompletableFuture<String[]> request(Session session,int mode,String... args) {
        return request(session,mode,args,null);
    }

    static CompletableFuture<String[]> request(Session session,int mode,String[] args,byte[] body) {
        var result=new CompletableFuture<String[]>();
        var pool=worker(session.id,mode);
        if (pool==null) return CompletableFuture.completedFuture(new String[]{"halt"});
        if (mode==0) {
            pool.jobs.execute(()->{ pool.send(session,0,args,null); retire(pool); });
            result.complete(new String[0]);
        } else pool.jobs.execute(()->pool.advance(session,mode,args,body,0,result));
        return result;
    }

    private void advance(Session session,int mode,String[] args,byte[] body,long spent,CompletableFuture<String[]> result) {
        try {
            long start=System.nanoTime();
            String[] reply;
            RUNNERS.acquireUninterruptibly();
            try { reply=send(session,mode,args,body); }
            finally { RUNNERS.release(); }
            long used=spent+System.nanoTime()-start;
            if (mode!=0 && reply.length==0) {
                // Join the tail of the queue. Other computers can now consume
                // their events, including shutdown requests, on this same pipe.
                jobs.execute(()->advance(session,Wire.CONTINUE,new String[0],null,used,result));
                return;
            }
            if (mode!=0) session.metrics.add(ComputerMetrics.Metric.COMPUTER_TASKS,used);
            result.complete(reply);
        } catch (RuntimeException failure) {
            result.completeExceptionally(failure);
        }
    }

    private void writeFile(Session session) throws IOException {
        String handle=in.readUTF();
        int offset=in.readInt(),length=in.readInt();
        if (length<0 || length>Wire.MAX_VOLUME) throw new IOException("Invalid write length");
        byte[] bytes=new byte[length];
        in.readFully(bytes);
        try {
            int end=session.owner.writeHandle(handle,offset,new String(bytes,java.nio.charset.StandardCharsets.ISO_8859_1));
            out.writeInt(end);
        } catch (IllegalArgumentException invalid) {
            out.writeInt(Wire.FAILED);
            out.writeUTF(invalid.getMessage());
        }
        out.flush();
    }

    private String[] send(Session session,int mode,String[] args,byte[] body) {
        try {
            if (child == null || !child.isAlive()) {
                if (mode == 0) return new String[0];
                if (mode != 1) throw new IOException("Runtime stopped");
                launch();
            }
            Process process = child;
            var timeout = timer.schedule(process::destroyForcibly, 11, TimeUnit.SECONDS);
            try {
                out.writeInt(session.id);
                out.writeByte(mode);
                Wire.write(out,args);
                if (mode==Wire.WEB_REPLY) {
                    out.writeInt(body.length);
                    out.write(body);
                    out.flush();
                }
                int fields;
                while (true) {
                    fields=in.readInt();
                    if (fields==Wire.FILE_WRITE) writeFile(session);
                    else if (fields==Wire.WORK_WAITING) {
                        out.writeBoolean(RUNNERS.hasQueuedThreads() || !jobs.getQueue().isEmpty());
                        out.flush();
                    } else return Wire.read(in,fields);
                }
            } finally { timeout.cancel(false); }
        } catch (Exception e) {
            if (child != null) child.destroyForcibly();
            FailureReport.log(System.getLogger(RuntimePool.class.getName()),System.Logger.Level.ERROR,
                "Lua runtime unavailable",e);
            return new String[]{"error", "Lua runtime unavailable. Reboot to retry."};
        }
    }

    private synchronized void stop() {
        jobs.shutdownNow();
        timer.shutdownNow();
        if (child!=null) child.destroyForcibly();
    }

    static synchronized void shutdown() {
        stopped=true;
        pools.forEach(RuntimePool::stop);
        pools.clear();
        WORKERS.clear();
    }
}
