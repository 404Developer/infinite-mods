package com.hytaleinfinite.selftest;

import com.google.gson.JsonParser;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.ZipFile;

final class LatticeCommandTests {
    private static final class Sender implements CommandSender {
        final List<String> reply=new CopyOnWriteArrayList<>();
        private final UUID id=UUID.randomUUID();
        private final Set<String> permissions;

        Sender(String... names) { permissions=Set.of(names); }
        public UUID getUuid() { return id; }
        public String getUsername() { return "LatticeTests"; }
        public boolean hasPermission(String permission) { return permissions.contains(permission); }
        public boolean hasPermission(String permission,boolean fallback) { return hasPermission(permission); }
        public void sendMessage(Message message) {
            reply.add(message.getRawText()==null ? message.toString() : message.getRawText());
        }
        CompletableFuture<Void> run(String command) {
            return CommandManager.get().handleCommand(this,"lattice "+command);
        }
        boolean has(String text) { return reply.stream().anyMatch(m->m.contains(text)); }
    }

    private final SelfTest test;
    private final Sender admin=new Sender("lattice.admin");
    private final Sender user=new Sender();
    private final Sender inspector=new Sender("lattice.inspect");

    LatticeCommandTests(SelfTest test) { this.test=test; }

    private boolean check(boolean ok,String message) { return test.expect(ok,"Lattice operators • "+message); }

    private void after(CompletableFuture<Void> command,Runnable next) {
        test.when(command::isDone,180,()->{
            if (!command.isDone() || command.isCompletedExceptionally()) check(false,"command failed "+admin.reply);
            next.run();
        });
    }

    void save(Runnable done) {
        after(admin.run("logging"),()->{
            check(admin.has("block off, grid off, crafting off, debug off, trace off"),"all log topics start disabled");
            after(CompletableFuture.allOf(admin.run("logging grid true"),admin.run("logging block true"),
                admin.run("logging crafting true"),admin.run("logging debug true"),admin.run("logging trace true")),
                ()->after(admin.run("logging"),()->{
                    check(admin.has("block on, grid on, crafting on, debug on, trace on"),"enable all five log topics "+admin.reply);
                    after(admin.run("logging grid false"),()->after(admin.run("channelmode x2"),()->{
                        check(admin.has("grid logging off") && admin.has("Channel mode x2"),"save double capacity before shutdown "+admin.reply);
                        done.run();
                    }));
                }));
        });
    }

    void restore(Runnable next) {
        after(CompletableFuture.allOf(user.run("channelmode"),admin.run("logging")),()->{
            check(admin.has("block off, grid off, crafting off, debug off, trace off"),
                "runtime log switches stay out of the saved channel defaults");
            check(user.has("Channel mode x2") && user.has("16 channels"),"public limit query survives a server restart "+user.reply);
            after(admin.run("channelmode default"),()->test.later(15,next));
        });
    }

    void verify(LatticeChannelTests line,Runnable next) {
        var root=CommandManager.get().getCommandRegistration().get("lattice");
        if (!check(root!=null,"command registration")) { next.run(); return; }
        check(root.getSubCommand("channelmode").hasPermission(user)
            && !root.getSubCommand("channelmode").getSubCommand("x3").hasPermission(inspector)
            && !root.getSubCommand("logging").hasPermission(inspector)
            && !root.getSubCommand("logging").getSubCommand("trace").hasPermission(user)
            && root.getSubCommand("logging").getSubCommand("grid").hasPermission(admin)
            && !root.getSubCommand("workarea").hasPermission(inspector)
            && root.getSubCommand("workarea").getSubCommand("clear").hasPermission(admin)
            && !root.getSubCommand("grids").hasPermission(user)
            && root.getSubCommand("grids").hasPermission(inspector),"separate read, inspect and admin permissions");
        after(CompletableFuture.allOf(user.run("channelmode x2"),user.run("grids export"),admin.run("tickmonitoring true"),
            admin.run("chunklogger true")),()->test.later(14,()->{
                check(admin.has("Tick monitoring on") && admin.has("Chunk logging on"),"enable both diagnostics "+admin.reply);
                check(!user.has("Exported") && !user.has("Channel mode x2") && line.standard(8,8,false),
                    "ordinary users cannot export or lift channel limits");
                mode(line,"x2",5,()->mode(line,"x3",3,()->mode(line,"x4",3,()->mode(line,"infinite",8,()->{
                    after(CompletableFuture.allOf(admin.run("channelmode default"),admin.run("chunklogger false")),()->
                        test.later(16,()->{
                            check(line.standard(8,8,false) && admin.has("Chunk logging off"),"default restores the bottleneck without rewiring");
                            reports(next);
                        }));
                }))));
            }));
    }

    private void mode(LatticeChannelTests line,String name,int lights,Runnable then) {
        after(admin.run("channelmode "+name),()->test.later(14,()->{
            check(admin.has("Channel mode "+name) && line.standard(9,lights,true),
                name+" keeps nine routes and lights "+lights+" segments");
            then.run();
        }));
    }

    private void reports(Runnable next) {
        after(CompletableFuture.allOf(inspector.run("grids"),inspector.run("grids export")),()->{
            check(inspector.has("samples, mean") && inspector.has("anchored sections"),"inspect live network timings");
            long id=inspectExport(inspector.reply,false);
            inspector.reply.clear();
            after(inspector.run("grids export "+id),()->{
                check(id>0 && id==inspectExport(inspector.reply,true),"select by grid number "+id);
                after(admin.run("tickmonitoring false"),()->{
                    check(admin.has("Tick monitoring off"),"stop profiling");
                    next.run();
                });
            });
        });
    }

    private long inspectExport(List<String> lines,boolean selected) {
        try {
            String reply=lines.stream().filter(m->m.contains(" grids to ")).findFirst().orElseThrow();
            var path=Path.of(reply.substring(reply.indexOf(" grids to ")+10));
            try (var zip=new ZipFile(path.toFile())) {
                var content=new String(zip.getInputStream(zip.getEntry("grids.json")).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                var worlds=JsonParser.parseString(content).getAsJsonArray();
                long id=0;
                int count=0;
                for (var world:worlds) for (var row:world.getAsJsonObject().getAsJsonArray("grids")) {
                    var g=row.getAsJsonObject();
                    int n=g.getAsJsonArray("nodes").size();
                    var edges=g.getAsJsonArray("edges");
                    var loads=g.getAsJsonArray("edgeChannels");
                    if (edges.size()<n || loads.size()!=edges.size() || g.get("devices").getAsInt()!=n) return 0;
                    for (int i=0;i<edges.size();i++) {
                        if (loads.get(i).getAsJsonArray().size()!=edges.get(i).getAsJsonArray().size()) return 0;
                        for (var load:loads.get(i).getAsJsonArray()) if (load.getAsInt()<0) return 0;
                    }
                    if (n>6 && g.getAsJsonArray("network").size()==1) id=g.get("serial").getAsLong();
                    count++;
                }
                check(worlds.size()>=2 && (selected ? count==1 : count>10) && id>0 && !content.contains("Metadata"),
                    "export numbered nodes, edges and matching channel counts across "+worlds.size()+" worlds, "+count+" grids");
                return id;
            }
        } catch (Exception error) {
            check(false,"inspect report "+error+" "+lines.stream().limit(2).toList());
            return 0;
        }
    }
}
