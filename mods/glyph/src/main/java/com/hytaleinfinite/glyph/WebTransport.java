package com.hytaleinfinite.glyph;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.traffic.GlobalTrafficShapingHandler;
import io.netty.util.concurrent.DefaultThreadFactory;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.net.ssl.SSLException;

/** HTTP and WebSocket share server-wide bandwidth limits, TLS validation and
 * a dedicated event loop. Use the authorised address for the connection and
 * the original host for certificate verification. */
final class WebTransport {
    private static EventLoopGroup network;
    private static GlobalTrafficShapingHandler traffic;
    private static SslContext tls;
    private WebTransport() {}

    private static long limit(String key) {
        return Math.max(0,Long.getLong("infinite.glyph."+key,32L*1024*1024));
    }

    @SuppressWarnings("deprecation")
    static synchronized EventLoopGroup network() {
        if (network==null) {
            network=new NioEventLoopGroup(1,new DefaultThreadFactory("Glyph web",true));
            traffic=new GlobalTrafficShapingHandler(network,limit("uploadBandwidth"),limit("downloadBandwidth"));
        }
        return network;
    }

    static synchronized ChannelFuture connect(URI uri,WebRoute route,Duration timeout,Consumer<ChannelPipeline> configure)
            throws SSLException {
        boolean secure=uri.getScheme().equalsIgnoreCase("https") || uri.getScheme().equalsIgnoreCase("wss");
        String host=uri.getHost();
        int port=route.address().getPort();
        var relay=route.secureRelay();
        if ((secure || relay!=null) && tls==null)
            tls=SslContextBuilder.forClient().endpointIdentificationAlgorithm("HTTPS").build();
        var context=tls;
        var group=network();
        var shaper=traffic;
        return new Bootstrap().group(group).channel(NioSocketChannel.class)
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS,(int)timeout.toMillis())
            .handler(new ChannelInitializer<Channel>() {
                @Override protected void initChannel(Channel ch) {
                    var pipe=ch.pipeline();
                    pipe.addLast(shaper);
                    if (relay!=null) pipe.addLast("relayTls",context.newHandler(ch.alloc(),relay.getHostString(),relay.getPort()));
                    if (route.proxy()!=null) pipe.addLast("relay",route.proxy());
                    if (secure) pipe.addLast("serviceTls",context.newHandler(ch.alloc(),host,port));
                    pipe.addLast(new HttpClientCodec(4096,16384,8192));
                    configure.accept(pipe);
                }
            }).connect(route.address());
    }

    static synchronized void shutdown() {
        if (traffic!=null) traffic.release();
        if (network!=null) network.shutdownGracefully(0,2,TimeUnit.SECONDS);
        network=null;
        traffic=null;
        tls=null;
    }
}
