package com.hytaleinfinite.glyph;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Explicit service origins trust a name. Destination rules instead match a resolved
 * address, transport and port. Only a worker may resolve a destination. */
record WebTarget(URI uri,int port,boolean exact,boolean internet,Set<InetAddress> addresses) {
    static final String DENIED="Domain not permitted";

    private static int port(URI uri) {
        String scheme=uri.getScheme(),host=uri.getHost();
        if (scheme==null || host==null || uri.getRawUserInfo()!=null || uri.getRawFragment()!=null
                || host.indexOf('%')>=0 || uri.getPort()>65535 || uri.getPort()==0)
            throw new IllegalArgumentException("Invalid URL");
        int standard=switch (scheme.toLowerCase(Locale.ROOT)) {
            case "https","wss" -> 443;
            case "http","ws" -> 80;
            default -> throw new IllegalArgumentException("Unsupported protocol");
        };
        return uri.getPort()<0?standard:uri.getPort();
    }

    boolean sameOrigin(WebTarget other) {
        return port==other.port && uri.getScheme().equalsIgnoreCase(other.uri.getScheme())
            && uri.getHost().equalsIgnoreCase(other.uri.getHost());
    }

    static boolean service(URI uri,URI entry,int port) {
        return port(entry)==port && uri.getScheme().equalsIgnoreCase(entry.getScheme())
            && entry.getRawQuery()==null && (entry.getRawPath().isEmpty() || entry.getRawPath().equals("/"));
    }

    static boolean validServices(String value,boolean destinations) {
        if (value.isBlank()) return true; // An explicit empty list grants nothing.
        for (String raw:value.split(",",-1)) {
            var entry=URI.create(raw.strip());
            if (!service(entry,entry,port(entry))) return false;
            if (destinations && !"public".equalsIgnoreCase(entry.getHost())) InetAddress.ofLiteral(entry.getHost());
        }
        return true;
    }

    static WebTarget policy(URI uri) {
        int port=port(uri);
        String origins=System.getProperty("infinite.glyph.origins","");
        for (String value:origins.split(",")) {
            if (value.isBlank()) continue;
            try {
                var entry=URI.create(value.strip());
                if (service(uri,entry,port) && uri.getHost().equalsIgnoreCase(entry.getHost()))
                    return new WebTarget(uri,port,true,false,Set.of());
            } catch (IllegalArgumentException ignored) { /* Invalid settings grant nothing. */ }
        }
        String rules=System.getProperty("infinite.glyph.destinations","");
        var addresses=new HashSet<InetAddress>();
        // An explicit service list remains an allow-list. With no list, pin
        // each request (and each redirect) to an approved public address.
        boolean internet=System.getProperty("infinite.glyph.origins")==null
            && System.getProperty("infinite.glyph.destinations")==null;
        for (String value:rules.split(",")) {
            if (value.isBlank()) continue;
            try {
                var entry=URI.create(value.strip());
                if (!service(uri,entry,port)) continue;
                if ("public".equalsIgnoreCase(entry.getHost())) internet=true;
                else addresses.add(InetAddress.ofLiteral(entry.getHost()));
            } catch (IllegalArgumentException ignored) { /* No DNS for operator rules. */ }
        }
        if (!internet && addresses.isEmpty())
            throw new IllegalArgumentException(origins.isBlank() && rules.isBlank()?"Web access disabled":DENIED);
        return new WebTarget(uri,port,false,internet,Set.copyOf(addresses));
    }

    record Endpoint(InetSocketAddress peer,WebRules.Limits limits) {}

    Endpoint endpoint() throws UnknownHostException {
        if (exact && !WebRules.server().enabled())
            return new Endpoint(InetSocketAddress.createUnresolved(uri.getHost(),port),WebRules.DEFAULTS);
        for (InetAddress ip:InetAddress.getAllByName(uri.getHost())) {
            if (exact || addresses.contains(ip) || internet && publicAddress(ip.getAddress())) {
                var limits=WebRules.server().limits(uri.getHost(),ip,port);
                return new Endpoint(new InetSocketAddress(ip,port),limits);
            }
        }
        throw new IllegalArgumentException(DENIED);
    }

    // Restrict the public option to ordinary unicast addresses. Keep special-use
    // networks out, including embedded IPv4 inside mapped IPv6 and 6to4 addresses.
    static boolean publicAddress(byte[] ip) {
        if (ip.length==4) return publicV4(ip,0);
        if (ip.length!=16) return false;
        if (ip[10]==-1 && ip[11]==-1) {
            boolean mapped=true;
            for (int i=0;i<10;i++) if (ip[i]!=0) mapped=false;
            if (mapped) return publicV4(ip,12);
        }
        if ((ip[0]&0xe0)!=0x20) return false;
        int prefix=(ip[0]&255)<<8 | (ip[1]&255);
        if (prefix==0x2002) return publicV4(ip,2);
        if (prefix==0x2001 && ((ip[2]&0xfe)==0 || ip[2]==0x0d && (ip[3]&255)==0xb8)) return false;
        return prefix!=0x3fff || (ip[2]&0xf0)!=0;
    }

    private static boolean publicV4(byte[] ip,int start) {
        int a=ip[start]&255,b=ip[start+1]&255,c=ip[start+2]&255;
        return a>0 && a<224 && a!=10 && a!=127
            && !(a==100 && b>=64 && b<=127) && !(a==169 && b==254)
            && !(a==172 && b>=16 && b<=31)
            && !(a==192 && (b==168 || b==0 && (c==0 || c==2) || b==88 && c==99))
            && !(a==198 && (b==18 || b==19 || b==51 && c==100))
            && !(a==203 && b==0 && c==113);
    }
}
