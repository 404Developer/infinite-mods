package com.hytaleinfinite.glyph;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractWorldCommand;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.*;
import java.util.*;
import java.util.concurrent.*;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.Machine.*;

/** An authorised local boot approves one placed Runic Terminal. A drive,
 * saved operator UUID or visitor's keystroke cannot grant command access. */
final class Directives {
    static final boolean RELAYS=!"false".equalsIgnoreCase(System.getProperty("infinite.glyph.commandBlockEnabled"));
    private static final boolean CREATIVE_ONLY=Boolean.getBoolean("infinite.glyph.commandRequireCreative");

    /** Called in the player's world for both a local console and a remote view. */
    static boolean mayUseRunic(PlayerRef player) {
        if (!player.hasPermission("infinite.glyph.commands")) return false;
        if (!CREATIVE_ONLY) return true;
        var ref=player.getReference();
        if (ref==null || !ref.isValid()) return false;
        var actor=ref.getStore().getComponent(ref,Player.getComponentType());
        return actor!=null && actor.getGameMode()==GameMode.Creative;
    }

    private final Machine computer;
    private final UUID actor;
    private final Map<Integer,CompletableFuture<Reply>> tasks=new LinkedHashMap<>();
    private CompletableFuture<String[]> inspection;
    private int sequence;

    private final Authority boot;
    private record Authority(UUID uuid,String name) {
        Authority(PlayerRef player) { this(player.getUuid(),player.getUsername()); }
    }
    record Approval(UUID world,long pos,int serial,UUID owner,String name) {
        boolean matches(World w,GlyphNode node) {
            return node.runic() && serial>=0 && serial==node.id() && pos==node.pos && world.equals(w.getWorldConfig().getUuid());
        }
        String[] save() {
            return new String[]{world.toString(),Long.toString(pos),Integer.toString(serial),owner.toString(),name};
        }
        static Approval read(String[] fields) {
            if (fields.length!=5 || fields[4].isBlank()) return null;
            try {
                return new Approval(UUID.fromString(fields[0]),Long.parseLong(fields[1]),Integer.parseInt(fields[2]),
                    UUID.fromString(fields[3]),fields[4]);
            } catch (IllegalArgumentException ignored) { return null; }
        }
    }
    Directives(World world,Machine computer,UUID actor) {
        this.computer=computer;
        this.actor=actor;
        var node=computer.node;
        if (node.runic() && actor!=null) {
            var player=Universe.get().getPlayer(actor);
            node.approval=player!=null && mayUseRunic(player) && GlyphNode.at(world,node.pos)==node
                ?new Approval(world.getWorldConfig().getUuid(),node.pos,node.id(),actor,player.getUsername()):null;
        }
        var approval=node.approval;
        if (approval!=null && !approval.matches(world,node)) node.approval=approval=null;
        boot=approval==null?null:new Authority(approval.owner,approval.name);
    }

    private record Reply(boolean ok,List<String> lines) {
        Reply(boolean ok,String line) { this(ok,List.of(line)); }
    }
    private static final class Sender implements CommandSender {
        private final Authority player;
        private final List<String> lines=new CopyOnWriteArrayList<>();
        Sender(Authority player) { this.player=player; }
        public String getUsername() { return player.name; }
        public UUID getUuid() { return player.uuid; }
        public boolean hasPermission(String key) { return hasPermission(key,false); }
        public boolean hasPermission(String key,boolean fallback) {
            return com.hypixel.hytale.server.core.permissions.PermissionsModule.get().hasPermission(player.uuid,key,fallback);
        }
        public void sendMessage(Message message) {
            if (lines.size()>=64) return;
            String text=message.getRawText();
            if (text==null) text=message.getAnsiMessage();
            lines.add(clipped(Objects.toString(text,"").replaceAll("\033\\[[0-9;]*m",""),512));
        }
    }

    static boolean fromProgram(CommandSender sender) { return sender instanceof Sender; }

    private Sender operator(World w) {
        if (computer.node.runic()) {
            var node=computer.node;
            if (boot==null || node.approval==null || !boot.uuid.equals(node.approval.owner)
                    || !node.approval.matches(w,node) || GlyphNode.at(w,node.pos)!=node) return null;
            var sender=new Sender(boot);
            return sender.hasPermission("infinite.glyph.commands")?sender:null;
        }
        // A relay connected to an ordinary terminal is not an offline administrator.
        if (actor!=null) for (PlayerRef player:w.getPlayerRefs()) {
            if (actor.equals(player.getUuid()) && player.hasPermission("infinite.glyph.commands"))
                return new Sender(new Authority(player));
        }
        return null;
    }

    private Set<String> permitted() {
        if (boot!=null && System.getProperty("infinite.glyph.commands")==null)
            return CommandManager.get().getCommandRegistration().keySet();
        Set<String> names=new TreeSet<>();
        for (String name:System.getProperty("infinite.glyph.commands","").split(",")) {
            String value=name.strip().toLowerCase(Locale.ROOT);
            if (value.matches("[a-z0-9_-]+")) names.add(value);
        }
        return names;
    }

    private static AbstractCommand child(AbstractCommand root,String word) {
        var children=root.getSubCommands();
        return children==null?null:children.get(word.toLowerCase(Locale.ROOT));
    }

    private String[] list(World w,String[] request) {
        var names=new TreeSet<String>();
        boolean roots=request.length==2;
        if (roots) names.addAll(List.of("dimension","getpos","getblock","testforblock"));
        var player=operator(w);
        if (player==null) return strings(names);
        for (String command:permitted()) {
            if (!roots && !command.equalsIgnoreCase(request[2])) continue;
            var entry=CommandManager.get().getCommandRegistration().get(command);
            if (entry==null || !entry.hasPermission(player)) continue;
            if (roots) { names.add(command); continue; }
            for (int i=3;i<request.length;i++) {
                entry=child(entry,request[i]);
                if (entry==null || !entry.hasPermission(player)) return result();
            }
            if (entry.getSubCommands()!=null) entry.getSubCommands().forEach((key,value)->{
                if (value.hasPermission(player)) names.add(key);
            });
        }
        return strings(names);
    }

    // Only immutable identity data crosses the world boundary. Look up both the
    // asset and the claim on the target thread, separately for every cell.
    record Reader(UUID owner,String action) {
        private BlockType allowed(World w,int x,int y,int z) {
            var type=Blocks.type(w,x,y,z);
            if (type==null || MachinePermissions.registered() &&
                MachinePermissions.check(new MachinePermissions.Contact(w,owner,x,y,z,Direction.DOWN,
                    MachinePermissions.Kind.USE,action,type,ItemStack.EMPTY,""))==MachinePermissions.Decision.DENY)
                return null;
            return type;
        }

        boolean visible(World w,int x,int y,int z) {
            return y>=0 && y<320 && x>=-30000000 && x<=30000000 && z>=-30000000 && z<=30000000
                && allowed(w,x,y,z)!=null;
        }

        String read(World w,int x,int y,int z,List<String> fields) {
            if (y<0 || y>=320 || x< -30000000 || x>30000000 || z< -30000000 || z>30000000)
                throw new IllegalArgumentException("Co-ordinates out of range");
            var type=allowed(w,x,y,z);
            if (type==null) throw new IllegalArgumentException("Block unavailable");
            return Inspection.block(w,x,y,z,type,fields);
        }

        String[] batch(World w,String[] request) {
            var fields=new ArrayList<String>();
            for (int i=3;i<request.length;i+=3)
                read(w,Integer.parseInt(request[i]),Integer.parseInt(request[i+1]),Integer.parseInt(request[i+2]),fields);
            return strings(fields);
        }
    }

    private Reader reader() {
        var node=computer.node;
        return new Reader(node.operator.isBlank()?null:UUID.fromString(node.operator),"Glyph_"+node.kind);
    }

    private String[] inspect(World here,String[] request,ComputerMetrics metrics) {
        if (request.length>3+128*3 || request.length<6 || (request.length-3)%3!=0)
            throw new IllegalArgumentException("Invalid inspection range");
        String name=request[2];
        var reader=reader();
        if (name.isEmpty() || name.equals(here.getName())) return reader.batch(here,request);
        if (name.isBlank() || name.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid dimension name");
        World target=Universe.get().getWorld(name);
        if (target==null || !target.isAlive()) throw new IllegalArgumentException("Unknown dimension");
        if (target==here) return reader.batch(here,request);

        // One synchronous Lua call at a time, without holding up either world.
        // An unloaded world must never leave the calling Terminal stuck.
        var reply=new CompletableFuture<String[]>();
        try {
            target.execute(()->{
                if (reply.isDone()) return;
                long start=System.nanoTime();
                try {
                    if (!target.isAlive() || Universe.get().getWorld(name)!=target)
                        throw new IllegalArgumentException("Unknown dimension");
                    reply.complete(reader.batch(target,request));
                } catch (IllegalArgumentException e) {
                    reply.complete(new String[]{"ERR",clipped(String.valueOf(e.getMessage()),160)});
                } catch (RuntimeException e) {
                    reply.complete(new String[]{"ERR","Block unavailable"});
                } finally {
                    metrics.add(ComputerMetrics.Metric.SERVER_TASKS,System.nanoTime()-start);
                }
            });
        } catch (RejectedExecutionException e) {
            throw new IllegalArgumentException("World unavailable");
        }
        inspection=reply.completeOnTimeout(new String[]{"ERR","World unavailable"},10,TimeUnit.SECONDS);
        return null;
    }

    String[] takeInspection() {
        if (inspection==null || !inspection.isDone()) return null;
        var result=inspection.getNow(null);
        inspection=null;
        return result;
    }

    void close() {
        if (inspection!=null) inspection.cancel(false);
        inspection=null;
    }

    private static int coord(String value,int origin) {
        if (value.equals("~")) return origin;
        if (value.startsWith("~")) return Math.addExact(origin,Integer.parseInt(value.substring(1)));
        return Integer.parseInt(value);
    }

    private CompletableFuture<Reply> execute(World w,long pos,String command) {
        String line=command.strip();
        if (line.startsWith("/")) line=line.substring(1);
        if (line.isEmpty() || line.length()>512 || line.chars().anyMatch(c->c<32 || c==127 || c==';' || c=='|'))
            throw new IllegalArgumentException("Invalid command");
        String[] words=line.split(" +");
        String name=words[0].toLowerCase(Locale.ROOT);
        if (name.equals("getpos"))
            return CompletableFuture.completedFuture(new Reply(true,x(pos)+" "+y(pos)+" "+z(pos)));
        if (name.equals("dimension")) return CompletableFuture.completedFuture(new Reply(true,w.getName()));
        if (name.equals("getblock") || name.equals("testforblock")) {
            boolean test=name.equals("testforblock");
            if (words.length!=(test?5:4)) throw new IllegalArgumentException("Expected x y z"+(test?" and block ID":""));
            String block=reader().read(w,coord(words[1],x(pos)),coord(words[2],y(pos)),coord(words[3],z(pos)),null);
            return CompletableFuture.completedFuture(new Reply(!test || words[4].equals(block),block));
        }
        Sender player=operator(w);
        if (player==null || !permitted().contains(name)) throw new IllegalArgumentException("Command not permitted");
        var manager=CommandManager.get();
        var nativeCommand=manager.getCommandRegistration().get(name);
        if (nativeCommand==null || !nativeCommand.hasPermission(player))
            throw new IllegalArgumentException("Command unavailable");
        for (int i=1;i<words.length;i++) {
            var sub=child(nativeCommand,words[i]);
            if (sub==null) break;
            nativeCommand=sub;
            if (!nativeCommand.hasPermission(player)) throw new IllegalArgumentException("Command unavailable");
        }
        // World commands cannot infer a target from a non-player sender. Supply the
        // machine's world, leaving an explicitly supplied option to the native parser.
        if (nativeCommand instanceof AbstractWorldCommand && Arrays.stream(words).noneMatch(s->
                s.equalsIgnoreCase("--world") || s.regionMatches(true,0,"--world=",0,8))) {
            String world=w.getName();
            if (world.matches("[a-zA-Z0-9._-]+")) line+=" --world="+world;
        }
        Sender sender=player;
        return manager.handleCommand(sender,line).orTimeout(15,TimeUnit.SECONDS).handle((unused,error)->{
            if (error==null) return new Reply(true,List.copyOf(sender.lines));
            return sender.lines.isEmpty()?new Reply(false,"Command failed"):new Reply(false,List.copyOf(sender.lines));
        });
    }

    String[] submit(World w,GlyphNode source,String line) {
        if (tasks.size()>=16) throw new IllegalArgumentException("Too many commands in progress");
        int id=++sequence;
        try {
            var future=execute(w,source.pos,line);
            tasks.put(id,future);
            if (source!=computer.node) source.animate(w,0);
        } catch (IllegalArgumentException | ArithmeticException e) {
            tasks.put(id,CompletableFuture.completedFuture(new Reply(false,Objects.toString(e.getMessage(),"Invalid command"))));
        }
        return result(id);
    }

    void poll() {
        tasks.entrySet().removeIf(entry->{
            Reply reply=entry.getValue().getNow(null);
            if (reply==null) return false;
            var packet=new ArrayList<>(List.of("task_complete",entry.getKey().toString(),""+reply.ok));
            packet.addAll(reply.lines);
            return computer.offer(packet.toArray(String[]::new));
        });
    }

    String[] call(World w,String[] q,ComputerMetrics metrics) {
        if (!computer.node.runic()) throw new IllegalArgumentException("Runic Terminal required");
        long pos=computer.node.pos;
        return switch(q[1]) {
            case "position" -> result(x(pos),y(pos),z(pos));
            case "dimension" -> result(w.getName());
            case "entities" -> {
                var search=EntityQuery.find(w,reader(),actor,arg(q,2),pos,metrics);
                if (search.isDone()) yield search.join();
                inspection=search.completeOnTimeout(new String[]{"ERR","World unavailable"},10,TimeUnit.SECONDS);
                yield null;
            }
            case "submit" -> submit(w,computer.node,arg(q,2));
            case "list" -> list(w,q);
            case "inspect" -> inspect(w,q,metrics);
            default -> throw new IllegalArgumentException("Unknown command operation");
        };
    }
}
