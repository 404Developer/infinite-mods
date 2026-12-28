package com.hytaleinfinite.glyph;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.net.InetAddress;
import java.util.*;

/** A second, optional filter on approved endpoints. Each option takes its first
 * matching value. Resolve the host once, on the worker, and connect to that IP. */
final class WebRules {
    static final int FRAME_LIMIT=128*1024;
    record Limits(int upload,int download,int message,boolean proxy) {}
    static final Limits DEFAULTS=new Limits(Wire.WEB_UPLOAD,Wire.WEB_DOWNLOAD,FRAME_LIMIT,false);
    // Validating the properties file must not cache a policy before launch options
    // and all the other file settings have been reconciled.
    private static final class Config {
        static final WebRules RULES=read(System.getProperty("infinite.glyph.httpRules",""));
    }
    static WebRules server() { return Config.RULES; }

    private interface Host {
        boolean matches(String name,InetAddress address);
    }
    private record Rule(Host host,int port,Boolean allow,int upload,int download,int message,Boolean proxy) {}
    private final List<Rule> rules;
    private WebRules(List<Rule> rules) { this.rules=rules; }

    boolean enabled() { return rules!=null; }

    Limits limits(String name,InetAddress address,int port) {
        if (!enabled()) return DEFAULTS;
        Boolean allowed=null,proxy=null;
        int upload=-1,download=-1,message=-1;
        String domain=name.toLowerCase(Locale.ROOT);
        for (Rule rule:rules) {
            if (rule.port!=0 && rule.port!=port || !rule.host.matches(domain,address)) continue;
            if (allowed==null) allowed=rule.allow;
            if (proxy==null) proxy=rule.proxy;
            if (upload<0) upload=rule.upload;
            if (download<0) download=rule.download;
            if (message<0) message=rule.message;
        }
        if (!Boolean.TRUE.equals(allowed)) throw new IllegalArgumentException(WebTarget.DENIED);
        return new Limits(cap(upload,Wire.WEB_UPLOAD),cap(download,Wire.WEB_DOWNLOAD),
            cap(message,FRAME_LIMIT),Boolean.TRUE.equals(proxy));
    }

    // A zero removes this rule's restriction. The transport still has finite buffers.
    private static int cap(int value,int ceiling) { return value<=0?ceiling:Math.min(value,ceiling); }

    static WebRules read(String input) {
        if (input.isBlank()) return new WebRules(null);
        try { return parse(input); }
        catch (IllegalArgumentException invalid) {
            System.getLogger(WebRules.class.getName()).log(System.Logger.Level.WARNING,
                "Invalid infinite.glyph.httpRules. All Glyph network requests will be denied.");
            return new WebRules(List.of());
        }
    }

    static WebRules parse(String input) {
        try (var json=new JsonReader(new StringReader(input))) {
            var rules=new ArrayList<Rule>();
            json.beginArray();
            while (json.hasNext()) rules.add(rule(json));
            json.endArray();
            expect(json,JsonToken.END_DOCUMENT);
            return new WebRules(List.copyOf(rules));
        } catch (RuntimeException | IOException e) {
            throw new IllegalArgumentException("Invalid web rules",e);
        }
    }

    private static void expect(JsonReader json,JsonToken type) throws IOException {
        if (json.peek()!=type) throw new IllegalArgumentException();
    }

    private static int number(JsonReader json) throws IOException {
        expect(json,JsonToken.NUMBER);
        long value=Long.parseLong(json.nextString());
        if (value<0) throw new IllegalArgumentException();
        return (int)Math.min(Integer.MAX_VALUE,value);
    }

    private static Rule rule(JsonReader json) throws IOException {
        json.beginObject();
        var seen=new HashSet<String>();
        Host host=null;
        Boolean allow=null,proxy=null;
        int port=0,upload=-1,download=-1,message=-1;
        while (json.hasNext()) {
            String key=json.nextName();
            if (!seen.add(key)) throw new IllegalArgumentException();
            switch (key) {
                case "host" -> {
                    expect(json,JsonToken.STRING);
                    host=predicate(json.nextString().toLowerCase(Locale.ROOT));
                }
                case "port" -> {
                    port=number(json);
                    if (port==0 || port>65535) throw new IllegalArgumentException();
                }
                case "action" -> allow=switch (json.nextString().toLowerCase(Locale.ROOT)) {
                    case "allow" -> true;
                    case "deny" -> false;
                    default -> throw new IllegalArgumentException();
                };
                case "max_upload" -> upload=number(json);
                case "max_download" -> download=number(json);
                case "max_websocket_message","websocket_message" -> {
                    if (message>=0) throw new IllegalArgumentException();
                    message=number(json);
                }
                case "use_proxy" -> proxy=json.nextBoolean();
                default -> throw new IllegalArgumentException();
            }
        }
        json.endObject();
        return new Rule(Objects.requireNonNull(host),port,allow,upload,download,message,proxy);
    }

    private static Host predicate(String host) {
        if (host.equals("$private")) return (name,ip)->!WebTarget.publicAddress(ip.getAddress());
        if (host.equals("*")) return (name,ip)->true;
        if (host.contains("/") || host.contains(":") || host.matches("[0-9.]+")) {
            int slash=host.indexOf('/');
            byte[] prefix=InetAddress.ofLiteral(slash<0?host:host.substring(0,slash)).getAddress();
            int bits=slash<0?prefix.length*8:Integer.parseInt(host.substring(slash+1));
            if (bits<0 || bits>prefix.length*8) throw new IllegalArgumentException();
            return (name,ip)->within(ip.getAddress(),prefix,bits);
        }
        if (!host.matches("[a-z0-9*.-]{1,253}")) throw new IllegalArgumentException();
        return (name,ip)->matches(host,name) || matches(host,ip.getHostAddress());
    }

    private static boolean within(byte[] bytes,byte[] prefix,int bits) {
        int whole=bits/8,part=bits%8;
        if (bytes.length!=prefix.length || !Arrays.equals(bytes,0,whole,prefix,0,whole)) return false;
        return part==0 || ((bytes[whole]^prefix[whole]) & (0xff<<(8-part)))==0;
    }

    private static boolean matches(String pattern,String name) {
        int i=0,j=0,star=-1,next=0;
        while (j<name.length()) {
            if (i<pattern.length() && pattern.charAt(i)=='*') { star=i++; next=j; }
            else if (i<pattern.length() && pattern.charAt(i)==name.charAt(j)) { i++; j++; }
            else if (star>=0) { i=star+1; j=++next; }
            else return false;
        }
        while (i<pattern.length() && pattern.charAt(i)=='*') i++;
        return i==pattern.length();
    }
}
