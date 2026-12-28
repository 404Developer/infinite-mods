package com.hytaleinfinite.glyph;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import static com.hytaleinfinite.glyph.Machine.*;

/** Built-in files are shared by devices of the same type. No guest path is ever a resource name. */
final class Rom {
    private Rom() {}
    private static final ConcurrentHashMap<String,Drive> images=new ConcurrentHashMap<>();
    private static final String[] ROUTES={
        "R10D7","R4D7R6","R7D3R3D4","R3D2R5D5R2","R8D3L5D4R7",
        "R2D5R4U3R4D5","R4D1R4D4L6D2R8","R7D3L5D2R7D2R1",
        "R3D3R3U2R3D4L6D2R7","R2D7R3U6R3D5R2D1","R5D4L3D3R6U6R2D6",
        "R9D2L5D2R4D2L6D1R8","R2D5R2U4R2D5R2U4R2D5"
    };

    private static void add(Drive disk,String path,String contents) {
        disk.put(path,contents,Integer.MAX_VALUE);
    }

    private static void programs(Drive disk,String prefix,String commands) {
        for (String command:commands.split(" ")) {
            String path="programs/"+prefix+command+".lua";
            // A script may provide its own shell.execute which loads this very file.
            // Dispatch once through the host, keeping the caller's folder and aliases.
            add(disk,path,"return _G.shell.runBuiltin(shell, \"/rom/"+path+"\", ...)\n");
        }
    }

    private static String contents(String key) {
        return contents("rom",key);
    }

    private static String contents(String volume,String key) {
        try (var input=Rom.class.getResourceAsStream("/glyph/"+volume+"/"+key)) {
            if (input==null) throw new IllegalStateException("Missing packaged ROM file "+key);
            return new String(input.readAllBytes(),StandardCharsets.ISO_8859_1).replace("\r\n","\n");
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private static void resource(Drive disk,String key) {
        add(disk,key,contents(key));
    }

    private static void handbook(Drive disk) {
        for (String entry:contents("help.txt").split("(?m)^@")) {
            if (entry.isBlank()) continue;
            int line=entry.indexOf('\n');
            String name=entry.substring(0,line);
            if (!name.matches("[a-z0-9_]+\\.(txt|md)") || disk.exists("help/"+name))
                throw new IllegalStateException("Invalid help file "+name);
            add(disk,"help/"+name,entry.substring(line+1).stripTrailing()+"\n");
        }
        // Keep the original playtest path usable by programs that opened it directly.
        add(disk,"help/speaker.txt",disk.read("help/speaker.md"));
    }

    private static Drive image(GlyphNode d) {
        var disk=new Drive();
        disk.serial=0;
        disk.label="rom";
        add(disk,"autorun",null);
        // A common directory tree keeps path searches portable. Only Runic
        // Terminals mount the command API and add its programs to the path.
        add(disk,"apis/command",null);
        add(disk,"modules/command",null);
        add(disk,"programs/command",null);
        add(disk,"motd.txt","Give each Terminal a label before you connect a workshop.\n"+
            "Save a program as startup.lua to run it automatically.\n"+
            "Use peripherals to check which devices your Terminal can see.\n");
        programs(disk,"","about alias apis cd clear drive eject help id import label list lua "+
            "mkdir monitor motd peripherals programs reboot set shell exit shutdown time");
        for (String key:contents("files.lst").lines().toList()) {
            if (key.isBlank() || key.contains("/advanced/") && !d.gilded()
                    || key.equals("programs/pocket/falling.lua") && !d.pocket()) continue;
            resource(disk,key);
        }
        if (d.gilded()) {
            programs(disk,"advanced/","bg fg tab tabs");
            for (int i=0;i<ROUTES.length;i++) add(disk,"programs/fun/advanced/levels/"+i+".dat",ROUTES[i]+"\n");
        }
        programs(disk,"fun/","dj hello speaker");
        programs(disk,"rednet/","chat");
        programs(disk,"http/","wget pastebin");
        add(disk,"apis/http/http.lua","if not http then return end\nlocal env = _ENV\nfor k,v in pairs(http) do env[k]=v end\nreturn http\n");
        if (d.runic()) {
            add(disk,"apis/command/commands.lua","return commands\n");
        }
        if (d.rover()) programs(disk,"turtle/","dance excavate go tunnel turn");
        for (String api:"colors colours fs help io keys paintutils parallel term textutils window".split(" "))
            add(disk,"apis/"+api+".lua","local env = _ENV\nfor k,v in pairs("+api+") do env[k]=v end\nreturn "+api+"\n");
        if (d.rover()) add(disk,"apis/turtle/turtle.lua","return turtle\n");
        add(disk,"startup.lua","if fs.exists('.settings') then settings.load() end\n");
        handbook(disk);
        return disk;
    }

    static Drive volume(GlyphNode d) { return images.computeIfAbsent(d.kind,k->image(d)); }

    static Drive archive() {
        return images.computeIfAbsent("Archive_Disk",k->{
            var disk=new Drive();
            disk.serial=-1;
            disk.label="The Archivist";
            for (String file:List.of("README","firefly.lua","survey.lua"))
                add(disk,file,contents("archive",file));
            return disk;
        });
    }

    static String[] request(GlyphNode d,String path,String op,String mode) {
        return readOnly(volume(d),"rom",path,op,mode);
    }

    static String[] readOnly(Drive disk,String name,String path,String op,String mode) {
        String source=disk.read(path);
        return switch (op) {
            case "entries" -> disk.entries(path,null);
            case "list" -> strings(disk.list(path));
            case "dir" -> result(disk.directory(path));
            case "exists" -> result(disk.exists(path));
            case "attributes" -> disk.attributes(path,true);
            case "readonly" -> result(true);
            case "drive" -> disk.exists(path)?result(name):result();
            case "free" -> result(0);
            case "capacity" -> result("");
            case "size" -> {
                if (!disk.exists(path)) throw new IllegalArgumentException("File not found");
                yield result(source==null?0:source.length());
            }
            case "open","load" -> {
                if ("open".equals(op) && !mode.equals("r") && !mode.equals("rb"))
                    throw new IllegalArgumentException("Read-only drive");
                if (source==null) throw new IllegalArgumentException(disk.directory(path)?"Is a directory":"File not found");
                yield result(source,0);
            }
            default -> throw new IllegalArgumentException("Read-only drive");
        };
    }
}
