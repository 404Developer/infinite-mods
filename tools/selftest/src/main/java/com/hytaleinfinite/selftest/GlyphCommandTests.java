package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.glyph.GlyphNode;
import java.util.*;
import java.util.concurrent.*;

/** Exercise raw input through the command manager, including source permissions and quoted fields. */
record GlyphCommandTests(SelfTest test,World world,PretendPlayer visitor,GlyphNode terminal) {
    static final class Sender implements CommandSender {
        private final List<String> replies=new CopyOnWriteArrayList<>();
        private final UUID id=UUID.randomUUID();
        private final boolean operator;
        Sender(boolean operator) { this.operator=operator; }
        @Override public UUID getUuid() { return id; }
        @Override public String getUsername() { return operator?"Dispatcher":"Passerby"; }
        @Override public boolean hasPermission(String key) { return operator && key.startsWith("infinite.glyph."); }
        @Override public boolean hasPermission(String key,boolean fallback) { return hasPermission(key); }
        @Override public void sendMessage(Message message) {
            replies.add(Objects.requireNonNullElse(message.getRawText(),message.toString()));
        }
        boolean contains(String word) { return replies.stream().anyMatch(s->s.contains(word)); }
        CompletableFuture<Void> run(String line) { return CommandManager.get().handleCommand(this,"glyph "+line); }
    }
    private void check(boolean pass,String label) { test.expect(pass,"Glyph / "+label); }

    private List<String> choices(Sender sender,String input) {
        var tokens=List.of(("glyph "+input).split(" ",-1));
        return CommandManager.get().suggestCompletions(sender,tokens,tokens.size()-1);
    }

    private void notebook(Runnable next) {
        visitor.keepUp(true);
        var command=CommandManager.get().handleCommand(visitor.ref(),"glyph recipes");
        test.when(()->command.isDone() && visitor.hasPage() && visitor.text("Title").contains("NOTEBOOK"),100,()->{
            check(visitor.text("Identifier").equals("Glyph_Logic_Core") && visitor.text("Page").equals("Page 1 / 11"),
                "recipe notebook starts with Logic Core");
            if (!visitor.hasPage()) { next.run(); return; }
            visitor.type("Search","Glyph_Rift_Radio");
            test.when(()->visitor.text("Identifier").equals("Glyph_Rift_Radio"),65,()->{
                check(visitor.text("Kind").contains("Tinkering") && visitor.text("Note2").contains("craft 1 Glyph_Rift_Radio")
                    && visitor.slots("Bill").size()==3,"Rift Radio search shows a real bill and crafting command");
                visitor.dismiss();
                test.later(5,next);
            });
        });
    }

    void run(Runnable next) {
        var root=CommandManager.get().getCommandRegistration().get("glyph");
        var guest=new Sender(false);
        var admin=new Sender(true);
        if (!test.expect(root!=null,"Glyph / register computer management commands")) { next.run(); return; }
        check(List.of("shutdown","turn-on","dump","tp","view","track","protect","unprotect").stream().allMatch(n->
                !root.getSubCommand(n).hasPermission(guest) && root.getSubCommand(n).hasPermission(admin))
                && root.getSubCommand("queue").hasPermission(guest) && root.getSubCommand("recipes").hasPermission(guest),
            "public notebook and Runic events leave management commands restricted");
        var fields=choices(admin,"view @c[");
        var family=choices(admin,"dump @c[family=");
        var used=choices(admin,"shutdown @c[family=normal,");
        var stats=choices(admin,"track dump fs_count peripheral_");
        check(choices(admin,"view @").contains("@c[") && fields.contains("@c[family")
                && choices(admin,"view @c[family").contains("@c[family=")
                && choices(admin,"view @c[family=normal").contains("@c[family=normal,"),
            "complete selector prefix, option, equals and comma / "+fields);
        check(family.containsAll(List.of("@c[family=normal","@c[family=advanced","@c[family=command"))
                && choices(admin,"dump @c[family=n").equals(List.of("@c[family=normal"))
                && used.contains("@c[family=normal,id") && !used.contains("@c[family=normal,family"),
            "complete family by prefix without repeated fields / "+family+" / "+used);
        check(stats.contains("dump fs_count peripheral_avg") && !stats.contains("dump fs_count fs_count")
                && choices(guest,"track d").isEmpty() && choices(guest,"queue @c[f").contains("@c[family"),
            "tracking and public event completions respect permission / "+stats);
        String serial="#"+terminal.id();
        terminal.save(world,"startup.lua","""
            os.setComputerLabel("East Gate")
            print("awaiting event")
            local _,kind,where,count=os.pullEvent("computer_command")
            assert(kind=="bell" and where=="stair 2" and count=="3")
            print("gate command ok")
            """);
        var started=admin.run("turn-on "+serial);
        test.when(()->started.isDone() && terminal.screen().contains("awaiting event"),110,()->{
            check(admin.contains("Started   1 of 1") && terminal.screen().contains("awaiting event"),
                "turn-on by serial / "+admin.replies);
            var found=admin.run("dump @c[ family = runic, label = \"East Gate\", id = "+terminal.id()+" ]");
            var trailing=admin.run("dump \"@c[ id = "+terminal.id()+", ]\"");
            var bad=admin.run("dump @c[id=7,id=8]");
            var denied=guest.run("shutdown "+serial);
            var event=guest.run("queue @\"East Gate\" bell \"stair 2\" 3");
            var all=CompletableFuture.allOf(found,trailing,bad,denied,event);
            test.when(()->all.isDone() && terminal.screen().contains("gate command ok"),95,()->{
                check(admin.contains("Repeated selector field id") && admin.contains("East Gate")
                        && admin.replies.stream().filter(s->s.contains("Family command")).count()==2,
                    "combined selectors, trailing comma and duplicate field rejection / "+admin.replies);
                check(guest.contains("Events queued   1") && terminal.screen().contains("gate command ok"),
                    "guest cannot stop a Runic Terminal but can send a quoted computer_command / "+guest.replies);
                var id=admin.replies.stream().filter(s->s.contains("Instance ")).map(s->s.substring(s.lastIndexOf(' ')+1))
                    .findFirst().orElse(UUID.randomUUID().toString());
                var far=CommandManager.get().handleCommand(visitor.ref(),"glyph queue @c[family=command,distance=..0.1] ring");
                var stopped=admin.run("shutdown @c[instance="+id+"] "+serial);
                test.when(()->stopped.isDone() && far.isDone(),70,()->{
                    check(admin.contains("Shut down   1 of 1") && terminal.status().equals("Off"),
                        "shutdown deduplicates instance UUID and serial / "+admin.replies);
                    check(visitor.messages().stream().anyMatch(s->s.contains("Events queued   0")),
                        "Runic event distance filter / "+visitor.messages().stream().limit(3).toList());
                    terminal.powerOff(world);
                    tracking(next);
                });
            });
        });
    }

    private void tracking(Runnable next) {
        var admin=new Sender(true);
        var second=new Sender(true);
        var started=admin.run("track start");
        test.when(started::isDone,50,()->{
            var web=new GlyphWebFixture();
            terminal.save(world,"startup.lua","""
                local base="@origin"
                local f=assert(fs.open("counted","w")) f.write("ok") f.close()
                assert(peripheral.find("command").getCommand():find("testforblock"))
                local response=assert(http.get(base.."/hello"))
                assert(response.readAll()=="workshop") response.close()
                local socket=assert(http.websocket(base:gsub("http:","ws:").."/echo"))
                socket.send("abc")
                assert(socket.receive(2)=="abc")
                socket.close()
                local _,_,reason,code=os.pullEvent("websocket_closed")
                assert(reason==nil and code==1000)
                print("counted ops")
                os.pullEvent("test-again")
                assert(fs.exists("counted"))
                print("after stop")
                """.replace("@origin",web.origin));
            terminal.boot(world,null);
            test.when(()->terminal.screen().contains("counted ops") || terminal.status().equals("Ready"),175,()->{
                web.close();
                var first=admin.run("track dump fs_count peripheral_count http_requests http_download websocket_incoming websocket_outgoing");
                var other=second.run("track dump");
                String serial="#"+terminal.id()+"   ";
                test.when(()->first.isDone() && other.isDone(),75,()->{
                    var row=admin.replies.stream().filter(s->s.contains(serial)).findFirst().orElse("");
                    check(terminal.screen().contains("counted ops") && row.matches(".*#[0-9]+ +[1-9][0-9]* +[1-9][0-9]* +1 +[1-9][0-9]* B +3 B +5 B"),
                        "tracker counts file, peripheral, HTTP, three echo bytes and two outgoing close bytes / "+row+" / "+terminal.status());
                    check(second.contains("No computer activity") && !second.contains(serial),"independent tracking per operator");
                    admin.replies.clear();
                    var stop=admin.run("track stop");
                    test.when(stop::isDone,60,()->{
                        var before=admin.replies.stream().filter(s->s.contains(serial)).findFirst().orElse("");
                        check(admin.contains("computer_tasks_avg") && before.endsWith(" ms"),"stop reports computer timings / "+before);
                        terminal.event("test-again");
                        test.when(()->terminal.screen().contains("after stop"),55,()->{
                            admin.replies.clear();
                            var later=admin.run("track dump");
                            test.when(later::isDone,60,()->{
                                check(!before.isEmpty() && admin.replies.contains(before) && terminal.screen().contains("after stop"),
                                    "recorded timings stay fixed after stop");
                                terminal.powerOff(world);
                                notebook(next);
                            });
                        });
                    });
                });
            });
        });
    }
}
