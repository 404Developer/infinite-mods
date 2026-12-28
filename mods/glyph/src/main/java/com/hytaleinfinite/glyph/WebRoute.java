package com.hytaleinfinite.glyph;

import io.netty.handler.proxy.*;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Locale;

/** Select a transport only after WebTarget has approved the destination.
 * Perform any name lookups on the requesting worker, outside the event loop. */
record WebRoute(InetSocketAddress address,ProxyHandler proxy,InetSocketAddress secureRelay,WebRules.Limits limits) {
    static WebRoute resolve(WebTarget target,Duration timeout) throws UnknownHostException {
        var approved=target.endpoint();
        var peer=approved.peer();
        var limits=approved.limits();
        if (!limits.proxy() && !selected(target)) return new WebRoute(peer,null,null,limits);

        String host=System.getProperty("infinite.glyph.httpProxyHost","").trim();
        int port=Integer.parseInt(System.getProperty("infinite.glyph.httpProxyPort","8080"));
        if (host.isBlank() || port<1 || port>65535) throw new IllegalArgumentException("Invalid proxy address");
        var relay=new InetSocketAddress(host,port);
        if (relay.isUnresolved()) throw new UnknownHostException();
        // A relay must use the IP we selected, even if the name has several addresses.
        var ip=peer.isUnresolved()?InetAddress.getByName(peer.getHostString()):peer.getAddress();
        var destination=new InetSocketAddress(InetAddress.getByAddress(ip.getAddress()),target.port());
        String user=System.getenv("GLYPH_PROXY_USER");
        String secret=System.getenv("GLYPH_PROXY_PASSWORD");
        boolean login=user!=null && !user.isEmpty();
        var type=System.getProperty("infinite.glyph.httpProxyType","HTTP").trim().toUpperCase(Locale.ROOT);
        if (login && secret==null && !type.equals("SOCKS4")) throw new IllegalArgumentException("Incomplete proxy configuration");
        ProxyHandler handler=switch(type) {
            case "HTTP","HTTPS" -> login?new HttpProxyHandler(relay,user,secret):new HttpProxyHandler(relay);
            case "SOCKS4" -> {
                if (ip.getAddress().length!=4) throw new IllegalArgumentException("SOCKS4 requires IPv4");
                yield login?new Socks4ProxyHandler(relay,user):new Socks4ProxyHandler(relay);
            }
            case "SOCKS5" -> login?new Socks5ProxyHandler(relay,user,secret):new Socks5ProxyHandler(relay);
            default -> throw new IllegalArgumentException("Invalid proxy protocol");
        };
        handler.setConnectTimeoutMillis(timeout.toMillis());
        return new WebRoute(destination,handler,type.equals("HTTPS")?relay:null,limits);
    }

    private static boolean selected(WebTarget target) {
        String settings=System.getProperty("infinite.glyph.httpProxyOrigins","");
        for (String raw:settings.split(",")) {
            if (raw.isBlank()) continue;
            URI entry=URI.create(raw.trim());
            if (WebTarget.service(target.uri(),entry,target.port()) &&
                target.uri().getHost().equalsIgnoreCase(entry.getHost())) return true;
        }
        return false;
    }
}
