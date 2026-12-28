package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.command.system.ParseResult;
import com.hypixel.hytale.server.core.command.system.ParserContext;
import com.hypixel.hytale.server.core.command.system.arguments.types.SingleArgumentType;
import com.hypixel.hytale.server.core.command.system.suggestion.SuggestionResult;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.glyph.ComputerDirectory.Entry;
import java.util.*;
import java.util.concurrent.*;

/** World-independent commands for loaded computers. These never grant a program
 * the caller's native command privileges. */
final class GlyphCommand extends AbstractCommandCollection {
    static final String PREFIX="infinite.glyph.";
    GlyphCommand() {
        super("glyph","Locate or manage loaded Glyph computers.");
        requireNoPermission();
        addSubCommand(new AbstractCommand("recipes","Open your Glyph recipe notebook.") {
            { requireNoPermission(); }
            @Override protected CompletableFuture<Void> execute(CommandContext context) {
                if (context.sender() instanceof PlayerRef player && !Directives.fromProgram(player)) return RecipePage.open(player);
                tell(context,"Open the notebook as a player in a world.");
                return CompletableFuture.completedFuture(null);
            }
        });
        addSubCommand(new AbstractCommand("refit","Aim at a Workbench and arrange a single refit in hotbar rows 1–3, 4–6 and 7–9.") {
            { requireNoPermission(); }
            @Override protected CompletableFuture<Void> execute(CommandContext context) {
                if (context.sender() instanceof PlayerRef player && !Directives.fromProgram(player)) {
                    var world=ComputerVisit.source(player);
                    return ComputerDirectory.in(world,()->{ tell(context,BenchRefit.apply(world,player,"")); return null; });
                }
                tell(context,"Refit at a Workbench as a player.");
                return CompletableFuture.completedFuture(null);
            }
        });
        addSubCommand(new Action("dump","List loaded computers, or inspect one using #ID, @label, ~family or @c[...]."));
        addSubCommand(new Action("shutdown","Turn off selected computers. With no selector, turn off all."));
        addSubCommand(new Action("turn-on","Boot selected computers. With no selector, boot all."));
        addSubCommand(new Action("queue","Send a computer_command event to a running Runic Terminal."));
        addSubCommand(new Action("tp","Travel to a safe place near one computer."));
        addSubCommand(new Action("view","View one computer remotely, including across worlds."));
        addSubCommand(new Action("track","Measure computer activity. Use start, dump [fields] or stop."));
        addSubCommand(new Action("protect","Make a file or folder read-only. Use one selector and a path."));
        addSubCommand(new Action("unprotect","Remove a read-only mark. Use one selector and a path."));
    }

    private static void tell(CommandContext context,String text) {
        context.sendMessage(Message.raw("[Glyph] "+text));
    }

    @Override public CompletableFuture<Void> acceptCall(CommandSender sender,ParserContext parsed,ParseResult result) {
        // Hytale tokenises @c[...] as a list, discarding the @c prefix. Pass the
        // command path and its untouched tail through native permission checks.
        String raw=parsed.getRawInput();
        String[] words=raw.strip().split("\\s+",3);
        if (!parsed.isHelpSpecified() && words.length>=2 && getSubCommand(words[1].toLowerCase(Locale.ROOT))!=null) {
            parsed=new ParserContext(List.of(words),raw,result) {
                @Override public String getInputString() { return raw; }
            };
        }
        return super.acceptCall(sender,parsed,result);
    }

    private static final class Tail extends SingleArgumentType<String> {
        private final String action;
        Tail(String action,String help) {
            super(action.equals("track")?"activity":"computer",help);
            this.action=action;
        }
        @Override public boolean isGreedyString() { return true; }
        @Override public String parse(String input,ParseResult result) { return input; }
        @Override public void suggest(CommandSender sender,String input,int index,SuggestionResult result) {
            if (!action.equals("queue") && !sender.hasPermission(PREFIX+action.replace('-','_'))) return;
            var choices=action.equals("track")?ComputerMetrics.suggestions(input):new ComputerSelector(input).suggest();
            for (String choice:choices) {
                if (result.isFull()) break;
                if (choice.endsWith("[") || choice.endsWith("=") || choice.endsWith(",") ||
                        choice.startsWith("@c[") && !choice.endsWith("]")) result.suggestContinuation(choice);
                else result.suggest(choice);
            }
        }
    }

    private static final class Action extends AbstractCommand {
        private final String action;
        Action(String name,String help) {
            super(name,help);
            action=name;
            if (name.equals("queue")) requireNoPermission();
            else requirePermission(PREFIX+name.replace('-','_'));
            addUsageVariant(new AbstractCommand(help) {
                {
                    if (action.equals("queue")) requireNoPermission();
                    else requirePermission(PREFIX+action.replace('-','_'));
                    withRequiredArg(action.equals("track")?"activity":"selector",help,new Tail(action,help));
                }
                @Override protected CompletableFuture<Void> execute(CommandContext context) {
                    return Action.this.execute(context);
                }
            });
        }
        @Override protected CompletableFuture<Void> execute(CommandContext context) {
            try {
                return dispatch(context).exceptionally(error->{
                    Throwable problem=error instanceof CompletionException?error.getCause():error;
                    if (problem instanceof IllegalArgumentException) tell(context,problem.getMessage());
                    else {
                        tell(context,"Unable to reach the selected computers.");
                        FailureReport.log(System.getLogger(GlyphCommand.class.getName()),System.Logger.Level.WARNING,"Glyph command failed",problem);
                    }
                    return null;
                });
            } catch (IllegalArgumentException error) {
                tell(context,error.getMessage());
                return CompletableFuture.completedFuture(null);
            }
        }

        private CompletableFuture<Void> dispatch(CommandContext context) {
            var input=new ComputerSelector(context.getInputString());
            input.word(); // root, possibly qualified with the plugin name
            if (!input.word().equalsIgnoreCase(action)) throw new IllegalArgumentException("Missing command name");
            if (action.equals("track")) {
                ComputerMetrics.command(Objects.requireNonNullElse(context.sender().getUuid(),new UUID(0,0)),input,
                    text->tell(context,text));
                return CompletableFuture.completedFuture(null);
            }
            var player=context.sender() instanceof PlayerRef p?p:null;
            if (action.equals("protect") || action.equals("unprotect")) {
                if (Directives.fromProgram(context.sender())) throw new IllegalArgumentException("Operator command only");
                var selector=input.read();
                String path=input.word();
                if (input.more()) throw new IllegalArgumentException("Quote paths containing spaces");
                return ComputerDirectory.select(player,List.of(selector)).thenCompose(entries->{
                    Entry e=one(entries);
                    return ComputerDirectory.in(e.world(),()->{
                        if (!hasPermission(context.sender())) throw new IllegalArgumentException("Permission required");
                        GlyphNode node=ComputerDirectory.resolve(e);
                        if (node==null || node.machine==null) throw new IllegalArgumentException("Turn on the computer first");
                        java.util.function.Predicate<GlyphNode> permitted=target->player==null ||
                            ComputerVisit.permitted(e.world(),player,target.pos,action);
                        if (!permitted.test(node)) throw new IllegalArgumentException("Computer access denied");
                        String state=node.machine.protect(e.world(),path,action.equals("protect"),permitted);
                        tell(context,state+"   #"+node.id()+"   "+path);
                        return null;
                    });
                });
            }
            var selectors=new ArrayList<ComputerSelector.Filter>();
            String[] event;
            if (action.equals("queue")) {
                selectors.add(input.read());
                var args=new ArrayList<String>();
                args.add("computer_command");
                while (input.more()) args.add(input.word());
                event=args.toArray(String[]::new);
            } else {
                if ((action.equals("tp") || action.equals("view")) && !input.more())
                    throw new IllegalArgumentException("Choose a computer with #ID, @label or @c[...]");
                while (input.more()) selectors.add(input.read());
                event=null;
            }
            return ComputerDirectory.select(player,selectors).thenCompose(entries->{
                if (!hasPermission(context.sender())) throw new IllegalArgumentException("Permission required");
                if (action.equals("view")) return ComputerView.open(player,one(entries));
                if (action.equals("tp")) return ComputerVisit.teleport(player,one(entries));
                if (action.equals("dump")) {
                    if (!selectors.isEmpty()) {
                        Entry e=one(entries);
                        tell(context,e.describe());
                        tell(context,"Family "+e.family()+"   Instance "+e.instance());
                    } else {
                        tell(context,entries.size()+" loaded computers");
                        for (var e:entries) tell(context,e.describe());
                    }
                    return CompletableFuture.completedFuture(null);
                }
                return change(context,entries,event);
            });
        }
        private static Entry one(List<Entry> entries) {
            if (entries.isEmpty()) throw new IllegalArgumentException("No matching computer");
            if (entries.size()>1) throw new IllegalArgumentException("Several computers matched. Choose one instance.");
            return entries.getFirst();
        }

        private CompletableFuture<Void> change(CommandContext context,List<Entry> entries,String[] event) {
            Map<World,List<Entry>> groups=new LinkedHashMap<>();
            for (var entry:entries) groups.computeIfAbsent(entry.world(),k->new ArrayList<>()).add(entry);
            var results=new ArrayList<CompletableFuture<Integer>>();
            groups.forEach((world,group)->results.add(ComputerDirectory.in(world,()->{
                if (!hasPermission(context.sender())) throw new IllegalArgumentException("Permission required");
                int count=0;
                for (var e:group) {
                    GlyphNode node=ComputerDirectory.resolve(e);
                    if (node==null) continue;
                    switch (action) {
                        case "queue" -> {
                            if (node.runic() && node.active && node.event(event)) count++;
                        }
                        case "turn-on" -> {
                            if (!node.active) { node.boot(world,null); count++; }
                        }
                        case "shutdown" -> {
                            if (node.active) { node.powerOff(world); count++; }
                        }
                        default -> throw new IllegalArgumentException("Unknown action");
                    }
                }
                return count;
            })));
            return CompletableFuture.allOf(results.toArray(CompletableFuture[]::new)).thenRun(()->{
                int count=results.stream().mapToInt(CompletableFuture::join).sum();
                // Queuing an event does not confer permission to enumerate other computers.
                if (action.equals("queue")) tell(context,"Events queued   "+count);
                else tell(context,(action.equals("shutdown")?"Shut down   ":"Started   ")+count+" of "+entries.size());
            });
        }
    }
}
