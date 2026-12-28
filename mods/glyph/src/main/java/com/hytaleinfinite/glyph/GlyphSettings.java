package com.hytaleinfinite.glyph;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.*;
import java.util.*;

/** Operator settings loaded before the first machine, network or world.
 * Explicit launch options always win. Never replace another plugin's properties. */
final class GlyphSettings {
    private GlyphSettings() {}
    private static final String PREFIX="infinite.glyph.";
    private static final Map<String,String> applied=new HashMap<>();
    private static final List<String> KEYS=List.of(
        "computerSpace","diskSpace","defaultComputerSettings","maximumOpenFiles",
        "computerThreads","maxMainGlobalTime","maxMainComputerTime",
        "terminalWidth","terminalHeight","pocketWidth","pocketHeight","roverWidth","roverHeight",
        "screenDistance","displayWidth","displayHeight","displayBandwidth","maxNotesPerTick",
        "uploadMaxSize","uploadNagDelay","disabledGenericMethods","logComputerErrors",
        "roverFuel","roverFuelLimit","gildedFuelLimit","roverPush",
        "radio.range","radio.highRange","radio.stormRange","radio.stormHighRange",
        "commandBlockEnabled","commandRequireCreative","commands",
        "httpEnabled","httpWebsocketEnabled","httpMaxRequests","httpMaxWebsockets",
        "origins","destinations","httpRules","uploadBandwidth","downloadBandwidth",
        "httpProxyHost","httpProxyPort","httpProxyType","httpProxyOrigins");

    static void load(Path directory) {
        try {
            Files.createDirectories(directory);
            var path=directory.resolve("glyph.properties");
            if (Files.notExists(path)) {
                var defaults=new ArrayList<String>();
                defaults.add("# Infinite Glyph. Restart after changes. Launch options take priority.");
                defaults.add("# Remove the leading # and supply a value to change an option.");
                defaults.add("# An uncommented empty origins or destinations list disables default public access.");
                defaults.add("# An uncommented empty commands list disables native commands.");
                for (var name:KEYS) defaults.add("# "+name+"=");
                Files.write(path,defaults,StandardOpenOption.CREATE_NEW);
            }
            var settings=read(path);
            for (var name:KEYS) {
                var key=PREFIX+name;
                var value=settings.get(name);
                if (value!=null && System.getProperty(key)==null) {
                    System.setProperty(key,value.strip());
                    applied.put(key,value.strip());
                }
            }
        } catch (IOException e) {
            // An unreadable restriction file must not silently restore public access.
            throw new IllegalStateException("Cannot read glyph.properties. Check the server settings.",e);
        }
    }

    // Read logical properties separately. A broken escape must not discard later
    // restrictions. Properties still handles escaped separators and continued lines.
    private static Map<String,String> read(Path path) throws IOException {
        var values=new HashMap<String,String>();
        boolean web=false,commands=false;
        var lines=new String(Files.readAllBytes(path),java.nio.charset.StandardCharsets.UTF_8).lines().toList();
        for (int i=0;i<lines.size();i++) {
            int line=i+1;
            String raw=lines.get(i);
            if (i==0 && raw.startsWith("\ufeff")) raw=raw.substring(1);
            var first=raw.stripLeading();
            if (first.isEmpty() || first.startsWith("!") || first.startsWith("#")) continue;
            var text=new StringBuilder(raw);
            while (continued(raw) && i+1<lines.size()) text.append('\n').append(raw=lines.get(++i));
            String name=first.split("[=:\\s]",2)[0];
            try {
                if (text.indexOf("\ufffd")>=0) throw new IllegalArgumentException();
                var property=new Properties();
                property.load(new StringReader(text.toString()));
                if (property.size()!=1) throw new IllegalArgumentException();
                name=property.stringPropertyNames().iterator().next();
                String value=property.getProperty(name).strip();
                if (name.startsWith(PREFIX)) name=name.substring(PREFIX.length());
                if (!KEYS.contains(name)) throw new IllegalArgumentException();
                if (System.getProperty(PREFIX+name)!=null) continue;
                if (!valid(name,value)) throw new IllegalArgumentException();
                values.put(name,value);
            } catch (IllegalArgumentException bad) {
                // Log the option, never a value such as an endpoint or a proxy address.
                String key=name.toLowerCase(Locale.ROOT);
                if (key.startsWith(PREFIX)) key=key.substring(PREFIX.length());
                boolean unknownEscape=key.contains("\\");
                boolean network=unknownEscape || key.startsWith("http") || key.startsWith("origin")
                    || key.startsWith("destination") || key.endsWith("bandwidth");
                boolean command=unknownEscape || key.startsWith("command");
                web|=network;
                commands|=command;
                String warning="glyph.properties line "+line+" ignored, unknown or invalid option "
                    +(name.matches("[A-Za-z0-9._-]{1,80}")?name:"(invalid name)");
                if (network) warning+=". Denying web requests";
                if (command) warning+=". Disabling native commands";
                System.getLogger(GlyphSettings.class.getName()).log(System.Logger.Level.WARNING,warning);
            }
        }
        if (web) {
            values.put("httpEnabled","false");
            values.put("httpRules","[]");
        }
        if (commands) {
            values.put("commands","");
            values.put("commandBlockEnabled","false");
            values.put("commandRequireCreative","true");
        }
        return values;
    }

    private static boolean continued(String line) {
        int i=line.length();
        while (i>0 && line.charAt(i-1)=='\\') i--;
        return (line.length()-i)%2!=0;
    }

    private static boolean valid(String name,String value) {
        return switch (name) {
            case "commandBlockEnabled","commandRequireCreative","httpEnabled","httpWebsocketEnabled",
                 "roverFuel","roverPush","logComputerErrors" -> value.equalsIgnoreCase("true") || value.equalsIgnoreCase("false");
            case "commands" -> value.isEmpty() || Arrays.stream(value.split(",",-1)).allMatch(s->s.strip().matches("[A-Za-z0-9_-]+"));
            case "origins","destinations","httpProxyOrigins" -> WebTarget.validServices(value,name.equals("destinations"));
            case "httpRules" -> WebRules.parse(value).enabled();
            case "httpProxyType" -> Set.of("HTTP","HTTPS","SOCKS4","SOCKS5").contains(value.toUpperCase(Locale.ROOT));
            case "httpProxyHost" -> {
                if (value.contains(":")) yield java.net.InetAddress.ofLiteral(value) instanceof java.net.Inet6Address;
                var uri=java.net.URI.create("http://"+value);
                yield value.equalsIgnoreCase(uri.getHost());
            }
            case "httpProxyPort" -> {
                int port=Integer.parseInt(value);
                yield port>0 && port<=65535;
            }
            case "uploadBandwidth","downloadBandwidth" -> Long.decode(value)>=0;
            case "defaultComputerSettings","disabledGenericMethods" -> true;
            case "uploadNagDelay","maximumOpenFiles","displayBandwidth","httpMaxRequests",
                 "radio.range","radio.highRange","radio.stormRange","radio.stormHighRange" -> Integer.decode(value)>=0;
            default -> Integer.decode(value)>0;
        };
    }

    static void close() {
        applied.forEach((key,value)->{ if (value.equals(System.getProperty(key))) System.clearProperty(key); });
        applied.clear();
    }
}
