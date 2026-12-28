package com.hytaleinfinite.selftest;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.*;
import io.netty.handler.codec.http.websocketx.*;
import io.netty.util.concurrent.DefaultThreadFactory;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Disposable, loopback-only HTTP and WebSocket service for the isolated Glyph suite. */
final class GlyphWebFixture implements AutoCloseable {
    private static final String POLICY="infinite.glyph.origins";
    private static final String DESTINATIONS="infinite.glyph.destinations";
    private final String previous=System.getProperty(POLICY);
    private final String oldDestinations=System.getProperty(DESTINATIONS);
    private final EventLoopGroup group=new NioEventLoopGroup(1,new DefaultThreadFactory("GlyphFixture",true));
    private final Batch batch=new Batch();
    private final Channel server;
    final String origin;

    GlyphWebFixture() {
        server=new ServerBootstrap().group(group).channel(NioServerSocketChannel.class)
            .childHandler(new ChannelInitializer<SocketChannel>() {
                @Override protected void initChannel(SocketChannel channel) {
                    channel.pipeline().addLast(new HttpServerCodec(),new HttpObjectAggregator(4*1024*1024),
                        new ChannelOutboundHandlerAdapter() {
                            @Override public void write(ChannelHandlerContext ctx,Object msg,ChannelPromise promise) {
                                if (msg instanceof HttpResponse reply && reply.status().code()==101) {
                                    reply.headers().add("X-Workshop","red").add("X-Workshop","blue");
                                    reply.headers().set("Set-Cookie","workshop=ignored");
                                }
                                ctx.write(msg,promise);
                            }
                        },
                        new ChannelInboundHandlerAdapter() {
                            @Override public void channelRead(ChannelHandlerContext ctx,Object msg) {
                                if (msg instanceof HttpRequest req && req.headers().contains(HttpHeaderNames.ORIGIN))
                                    batch.sawOrigin=true;
                                ctx.fireChannelRead(msg);
                            }
                        },
                        new WebSocketServerProtocolHandler(WebSocketServerProtocolConfig.newBuilder()
                            .websocketPath("/echo").handleCloseFrames(false).maxFramePayloadLength(128*1024).build()),
                        new Answer(batch));
                }
            }).bind(new InetSocketAddress("127.0.0.1",0)).syncUninterruptibly().channel();
        int port=((InetSocketAddress)server.localAddress()).getPort();
        origin="http://127.0.0.1:"+port;
        System.setProperty(POLICY,origin+",ws://127.0.0.1:"+port);
        // Match localhost through the resolved address. All public-address cases
        // below are numeric checkURL calls only, with no transport connection.
        System.setProperty(DESTINATIONS,"http://public,"+origin+",ws://127.0.0.1:"+port);
    }

    // The event loop owns all of the fixture's channels. Hold replies until
    // sixteen independent requests have arrived, then serve any queued ones.
    private static final class Batch {
        final java.util.List<ChannelHandlerContext> waiting=new java.util.ArrayList<>();
        boolean open,sawOrigin;
        void join(ChannelHandlerContext context) {
            waiting.add(context);
            if (!open && waiting.size()<16) return;
            open=true;
            for (var ctx:waiting) {
                var response=new DefaultFullHttpResponse(HttpVersion.HTTP_1_1,HttpResponseStatus.OK);
                response.headers().setInt(HttpHeaderNames.CONTENT_LENGTH,0);
                ctx.writeAndFlush(response);
            }
            waiting.clear();
        }
    }

    private static final class Answer extends SimpleChannelInboundHandler<Object> {
        final Batch batch;
        boolean quiet;
        Answer(Batch batch) { this.batch=batch; }

        @Override protected void channelRead0(ChannelHandlerContext context,Object message) throws java.io.IOException {
            if (message instanceof WebSocketFrame frame) {
                if (frame instanceof CloseWebSocketFrame close) {
                    if (!quiet) context.writeAndFlush(close.retain());
                    return;
                }
                if (frame instanceof TextWebSocketFrame text) {
                    switch(text.text()) {
                        case "finish" -> { context.writeAndFlush(new CloseWebSocketFrame(1000,"Workshop closed")); return; }
                        case "origin" -> { context.writeAndFlush(new TextWebSocketFrame(batch.sawOrigin?"present":"absent")); return; }
                        case "too long" -> { context.writeAndFlush(new BinaryWebSocketFrame(Unpooled.wrappedBuffer(new byte[131073]))); return; }
                        case "quiet" -> quiet=true;
                        case "cut" -> { context.pipeline().firstContext().close(); return; }
                    }
                }
                if (frame instanceof TextWebSocketFrame || frame instanceof BinaryWebSocketFrame)
                    context.writeAndFlush(frame.retain());
                return;
            }
            if (!(message instanceof FullHttpRequest request)) return;
            String path=request.uri();
            if (path.startsWith("/batch/")) { batch.join(context); return; }
            if (path.equals("/slow")) return;
            var status=switch(path) {
                case "/gone" -> HttpResponseStatus.NOT_FOUND;
                case "/redirect","/outside","/stay","/return" -> HttpResponseStatus.FOUND;
                case "/see" -> HttpResponseStatus.SEE_OTHER;
                case "/compressed" -> new HttpResponseStatus(219,"Glyph ready");
                default -> HttpResponseStatus.OK;
            };
            var data=switch(path) {
                case "/post" -> request.content().copy();
                case "/notes" -> Unpooled.copiedBuffer(request.content().toString(StandardCharsets.US_ASCII).equals("workshop")?"page42":"wrong",
                    StandardCharsets.US_ASCII);
                case "/notes/page42" -> Unpooled.copiedBuffer("_G.webValue=tonumber((...))",StandardCharsets.US_ASCII);
                case "/bytes" -> Unpooled.wrappedBuffer(new byte[]{0,1,127,(byte)255});
                case "/large","/overflow" -> {
                    byte[] bytes=new byte[(16<<20)+(path.equals("/overflow")?1:0)];
                    java.util.Arrays.fill(bytes,(byte)0xff);
                    bytes[0]=0;
                    bytes[bytes.length-2]=127;
                    yield Unpooled.wrappedBuffer(bytes);
                }
                case "/method" -> Unpooled.copiedBuffer(request.method().name(),StandardCharsets.US_ASCII);
                case "/compressed" -> {
                    var stream=new java.io.ByteArrayOutputStream();
                    try (var gzip=new java.util.zip.GZIPOutputStream(stream)) {
                        gzip.write("a page of ink".getBytes(StandardCharsets.US_ASCII));
                    }
                    yield Unpooled.wrappedBuffer(stream.toByteArray());
                }
                default -> Unpooled.copiedBuffer("workshop",StandardCharsets.US_ASCII);
            };
            var response=new DefaultFullHttpResponse(HttpVersion.HTTP_1_1,status,data);
            response.headers().setInt(HttpHeaderNames.CONTENT_LENGTH,data.readableBytes());
            if (path.equals("/compressed")) {
                response.headers().set(HttpHeaderNames.CONTENT_ENCODING,"gzip");
                response.headers().add("X-Ink","ruby").add("X-Ink","lime");
            }
            response.headers().set("X-Glyph",request.headers().get("X-Glyph","test"));
            if (status.codeClass()==HttpStatusClass.REDIRECTION) response.headers().set(HttpHeaderNames.LOCATION,
                switch(path) {
                    case "/redirect" -> "/hello";
                    case "/see","/return" -> "/method";
                    case "/stay" -> "/stay";
                    default -> "https://denied.invalid/";
                });
            context.writeAndFlush(response);
        }
    }

    @Override public void close() {
        if (oldDestinations==null) System.clearProperty(DESTINATIONS);
        else System.setProperty(DESTINATIONS,oldDestinations);
        if (previous==null) System.clearProperty(POLICY);
        else System.setProperty(POLICY,previous);
        server.close();
        group.shutdownGracefully(0,2,TimeUnit.SECONDS);
    }
}
