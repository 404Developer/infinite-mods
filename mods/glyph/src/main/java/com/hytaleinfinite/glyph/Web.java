package com.hytaleinfinite.glyph;

import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.handler.codec.TooLongFrameException;
import io.netty.handler.codec.http.*;
import io.netty.handler.codec.http.websocketx.*;
import io.netty.handler.timeout.ReadTimeoutHandler;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.ISO_8859_1;

/** Per-computer network state. Operator settings control service and destination access.
 * Workers fill a bounded mailbox. Nothing on a network thread touches the game world. */
final class Web {
    static final boolean ENABLED=!"false".equalsIgnoreCase(System.getProperty("infinite.glyph.httpEnabled"));
    private final ComputerMetrics metrics;
    Web(ComputerMetrics metrics) { this.metrics=metrics; }
    private static final int CONNECTION_LIMIT=32;
    private static final Semaphore CONNECTIONS=new Semaphore(CONNECTION_LIMIT);
    private static final Semaphore UPLOADS=new Semaphore(64*1024*1024);
    private static final int QUEUED=512;
    private static final boolean WEBSOCKETS=!"false".equalsIgnoreCase(System.getProperty("infinite.glyph.httpWebsocketEnabled"));
    private static final int SOCKETS=Math.max(1,Integer.getInteger("infinite.glyph.httpMaxWebsockets",4));
    private static final int ACTIVE=requestLimit();

    private static int requestLimit() {
        int requested=Integer.getInteger("infinite.glyph.httpMaxRequests",16);
        // Zero removes the per-computer limit. Keep work above the server capacity
        // in the bounded queue instead of creating threads waiting for permits.
        return requested==0?CONNECTION_LIMIT:Math.clamp(requested,1,CONNECTION_LIMIT);
    }
    private static final String CLOSED="attempt to use a closed websocket";
    private record Request(WebTarget target,Duration timeout,Map<String,String> headers,String[] args,int weight) {}
    private static final Set<String> RESERVED=Set.of("host","connection","content-length","upgrade","expect",
        "transfer-encoding","proxy-authorization","proxy-connection","origin");
    private final ArrayDeque<String[]> mailbox=new ArrayDeque<>();
    private final Set<Thread> workers=new HashSet<>();
    private final Map<Integer,Socket> sockets=new HashMap<>();
    private final ArrayDeque<Request> queued=new ArrayDeque<>();
    private final Map<String[],byte[]> bodies=new IdentityHashMap<>();
    private int bytes,serial;
    private boolean closed;

    static void shutdown() { WebTransport.shutdown(); }

    static String reason(Throwable failure) {
        if (failure instanceof IllegalArgumentException && WebTarget.DENIED.equals(failure.getMessage())) return WebTarget.DENIED;
        if (failure instanceof java.net.UnknownHostException) return "Unknown host";
        if (failure instanceof CorruptedWebSocketFrameException bad)
            return WebSocketCloseStatus.MESSAGE_TOO_BIG.equals(bad.closeStatus())
                ?"Received a too-large message":"Corrupted websocket message";
        if (failure instanceof TooLongFrameException) return "Message is too large";
        if (failure instanceof ConnectTimeoutException || failure instanceof io.netty.handler.timeout.ReadTimeoutException)
            return "Timed out";
        if (failure instanceof javax.net.ssl.SSLException || failure.getCause() instanceof javax.net.ssl.SSLException)
            return "Could not create a secure connection";
        return "Could not connect";
    }

    private static WebTarget allowed(String text,boolean socket) {
        if (text.length()>2048 || !text.matches("[!-~]+")) throw new IllegalArgumentException("URL malformed");
        URI uri;
        try { uri=URI.create(text); }
        catch (IllegalArgumentException bad) { throw new IllegalArgumentException("URL malformed"); }
        if (uri.getScheme()==null) throw new IllegalArgumentException(socket?"Must specify ws or wss":"Must specify http or https");
        String scheme=uri.getScheme().toLowerCase(Locale.ROOT);
        if (!(socket?scheme.equals("ws") || scheme.equals("wss"):scheme.equals("http") || scheme.equals("https")))
            throw new IllegalArgumentException("Invalid protocol '"+scheme+"'");
        if (uri.getHost()==null) throw new IllegalArgumentException("URL malformed");
        if (uri.getHost().indexOf('%')>=0) throw new IllegalArgumentException("Scoped address not permitted");
        return WebTarget.policy(uri);
    }

    // Unlisted pastes require a separate operator opt-in. Keep the developer
    // key outside the Lua runtime and send it only to this exact endpoint.
    private static void preparePaste(String[] q) {
        if (q.length!=8 || !q[4].equals("POST") || !q[2].equals("https://pastebin.com/api/api_post.php"))
            throw new IllegalArgumentException("Invalid paste request");
        var key=System.getenv("GLYPH_PASTEBIN_KEY");
        if (key==null || key.isBlank()) throw new IllegalArgumentException("Pastebin uploads disabled");
        q[5]="api_option=paste&api_paste_private=1&api_dev_key="+java.net.URLEncoder.encode(key,java.nio.charset.StandardCharsets.UTF_8)
                +"&api_paste_code="+java.net.URLEncoder.encode(q[5],ISO_8859_1);
        q[7]="false";
    }

    private static Map<String,String> headers(String[] q) {
        if (q.length>72 || q.length%2!=0) throw new IllegalArgumentException("Invalid request headers");
        var result=new TreeMap<String,String>(String.CASE_INSENSITIVE_ORDER);
        int total=0;
        for (int i=8;i<q.length;i+=2) {
            String name=q[i].toLowerCase(Locale.ROOT),value=q[i+1];
            total+=name.length()+value.length();
            if (total>8192 || !name.matches("[a-z0-9_-]+") || !value.matches("[ -~]*")
                || RESERVED.contains(name) || name.startsWith("sec-") || name.startsWith("proxy-"))
                throw new IllegalArgumentException("Unsupported request header");
            result.put(name,value);
        }
        return result;
    }

    private synchronized boolean post(String... event) {
        int n=Machine.size(event);
        if (closed || n>240000 || bytes+n>480000 || mailbox.size()>=64) return false;
        mailbox.addLast(event);
        bytes+=n;
        return true;
    }

    synchronized void poll(Machine machine) {
        int prior=mailbox.size();
        while (!mailbox.isEmpty() && machine.offer(mailbox.getFirst())) bytes-=Machine.size(mailbox.removeFirst());
        if (mailbox.size()<prior) notifyAll();
    }

    // Only HTTP workers may wait for a free event slot. The world tick and
    // the WebSocket event loop must never block behind a slow computer.
    private synchronized void complete(String... event) throws InterruptedException {
        while (!closed && !post(event)) wait();
    }

    private synchronized void respond(Download download,byte[] body,String[] event) throws InterruptedException {
        complete(event);
        if (closed) return;
        download.detach();
        bodies.put(event,body);
    }

    synchronized CompletableFuture<String[]> deliver(RuntimePool.Session session,String[] event) {
        byte[] body=bodies.remove(event);
        return RuntimePool.request(session,Wire.WEB_REPLY,Machine.result((Object[])event),body)
            .whenComplete((result,error)->Download.release(body));
    }

    synchronized void close() {
        closed=true;
        for (Thread worker:workers) worker.interrupt();
        for (Socket s:List.copyOf(sockets.values())) s.end("Computer stopped",1001);
        for (Request request:queued) UPLOADS.release(request.weight);
        queued.clear();
        bodies.values().forEach(Download::release);
        bodies.clear();
        mailbox.clear();
        notifyAll();
        bytes=0;
    }

    synchronized String[] call(String[] q) {
        if (!ENABLED) throw new IllegalArgumentException("Web access disabled");
        if (closed) throw new IllegalArgumentException("Computer stopped");
        if (q[1].equals("send") || q[1].equals("close")) {
            Socket socket=sockets.get(Integer.parseInt(q[2]));
            if (q[1].equals("close")) {
                if (socket!=null) socket.disconnect();
            } else if (socket==null) throw new IllegalArgumentException(CLOSED);
            else socket.send(q[3],Boolean.parseBoolean(q[4]));
            return Machine.result(true);
        }
        boolean ws=q[1].equals("websocket");
        if (ws && !WEBSOCKETS) throw new IllegalArgumentException("Websocket connections are disabled");
        WebTarget target=allowed(q[2],ws);
        if (q[1].equals("preflight")) return Machine.result(true);
        if (q[1].equals("check")) {
            if (target.exact() && !WebRules.server().enabled()) return Machine.result(true);
            enqueue(target,Duration.ZERO,Map.of(),q);
            return Machine.result("pending");
        }
        if (q[1].equals("paste")) {
            preparePaste(q);
        }
        else if (!ws && !q[1].equals("request")) throw new IllegalArgumentException("Unknown web operation");
        double seconds=Double.parseDouble(q[3]);
        if (!(seconds>=0 && seconds<=60)) throw new IllegalArgumentException("timeout out of range ("+q[3]+")");
        Duration timeout=Duration.ofMillis((long)(seconds*1000));
        var headers=headers(q);
        headers.putIfAbsent("User-Agent","Infinite-Glyph/0.9.0");
        if (ws) {
            if (sockets.size()>=SOCKETS) throw new IllegalArgumentException("Too many websockets already open");
            if (!CONNECTIONS.tryAcquire()) throw new IllegalArgumentException("Too many connections");
            int id=++serial;
            Socket socket=new Socket(id,target.uri().toString());
            sockets.put(id,socket);
            Thread.ofVirtual().name("Glyph socket").start(()->socket.connect(target,timeout,headers));
            return Machine.result(true);
        }
        if (q[4].equals("CONNECT")) throw new IllegalArgumentException("Unsupported HTTP method");
        if (!q[4].matches("[A-Z_-]{1,32}")) throw new IllegalArgumentException("Invalid HTTP method");
        enqueue(target,timeout,headers,q);
        return Machine.result(true);
    }

    private void enqueue(WebTarget target,Duration timeout,Map<String,String> headers,String[] q) {
        int weight=Machine.size(q);
        if (queued.size()>=QUEUED || !UPLOADS.tryAcquire(weight))
            throw new IllegalArgumentException("Too many ongoing HTTP requests");
        queued.addLast(new Request(target,timeout,headers,q,weight));
        schedule();
    }

    private void schedule() {
        while (!closed && workers.size()<ACTIVE && !queued.isEmpty()) {
            var next=queued.removeFirst();
            Thread worker=Thread.ofVirtual().name("Glyph web").unstarted(()->run(next));
            workers.add(worker);
            worker.start();
        }
    }

    private void run(Request r) {
        boolean check=r.args[1].equals("check");
        try {
            if (!CONNECTIONS.tryAcquire(30,TimeUnit.SECONDS)) {
                failed(r,check,"Too many connections");
                return;
            }
            try {
                if (check) {
                    r.target.endpoint();
                    complete("http_check",r.args[2],"true");
                } else request(r.target,r.timeout,r.headers,r.args);
            } catch (IOException | RuntimeException failure) {
                failed(r,check,reason(failure));
            } finally {
                CONNECTIONS.release();
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } finally {
            UPLOADS.release(r.weight);
            synchronized (this) {
                workers.remove(Thread.currentThread());
                schedule();
            }
        }
    }

    private void failed(Request r,boolean check,String reason) throws InterruptedException {
        if (check) complete("http_check",r.args[2],"false",reason);
        else complete("http_failure",r.args[2],reason);
    }

    private void request(WebTarget target,Duration timeout,Map<String,String> headers,String[] q)
            throws IOException,InterruptedException {
        String method=q[4];
        byte[] body=q[5].getBytes(ISO_8859_1);
        if (body.length!=0 || method.equals("POST")) {
            headers.putIfAbsent("Content-Type","application/x-www-form-urlencoded; charset=utf-8");
            headers.put("Content-Length",""+body.length);
        }
        long upload=body.length;
        for (var h:headers.entrySet()) upload+=h.getKey().length()+h.getValue().length()+1;
        headers.putIfAbsent("Accept-Charset","UTF-8");
        for (int hops=0;;hops++) {
            var route=WebRoute.resolve(target,timeout);
            if (upload>route.limits().upload()) {
                complete("http_failure",q[2],"Request body is too large");
                return;
            }
            metrics.add(ComputerMetrics.Metric.HTTP_REQUESTS,1);
            metrics.add(ComputerMetrics.Metric.HTTP_UPLOAD,upload);
            try (var download=new Download(route.limits().download())) {
                URI uri=target.uri();
                var response=exchange(target,route,method,headers,body,timeout,download);
                if (response.failure()!=null) {
                    complete("http_failure",q[2],response.failure());
                    return;
                }
                long size=response.body().length;
                for (var h:response.headers()) size+=h.getKey().length()+h.getValue().length()+1;
                metrics.add(ComputerMetrics.Metric.HTTP_DOWNLOAD,size);
                int code=response.status().code();
                var location=response.headers().get(HttpHeaderNames.LOCATION);
                if (hops<16 && Boolean.parseBoolean(q[7]) && location!=null &&
                        code>=300 && code<=308 && code!=304 && code!=306) {
                    URI next;
                    try { next=uri.resolve(location); }
                    catch (IllegalArgumentException malformed) { next=uri; }
                    if (!uri.equals(next)) {
                        var redirected=allowed(next.toString(),false);
                        if (!target.sameOrigin(redirected)) {
                            headers.remove("Authorization");
                            headers.remove("Cookie");
                        }
                        if (code==303 && !method.equals("HEAD")) {
                            method="GET";
                            body=new byte[0];
                            headers.remove("Content-Length");
                            headers.remove("Content-Type");
                        }
                        target=redirected;
                        continue;
                    }
                }
                var reason=response.status().reasonPhrase();
                var event=new ArrayList<>(List.of("web_response",q[2],""+code,reason,q[6],""));
                int length=0;
                for (var name:response.headers().names()) {
                    if (name.equalsIgnoreCase("set-cookie")) continue;
                    String value=String.join(",",response.headers().getAll(name));
                    if ((length+=name.length()+value.length())>16384 || event.size()>=262) throw new IOException("Headers too large");
                    event.add(name);
                    event.add(value);
                }
                respond(download,response.body(),event.toArray(String[]::new));
                return;
            }
        }
    }

    private static Download.Reply exchange(WebTarget target,WebRoute route,String method,Map<String,String> headers,byte[] body,
            Duration timeout,Download download) throws IOException,InterruptedException {
        URI uri=target.uri();
        String path=uri.getRawPath().isEmpty()?"/":uri.getRawPath();
        if (uri.getRawQuery()!=null) path+="?"+uri.getRawQuery();
        var connection=WebTransport.connect(uri,route,timeout,pipe->{
            if (!timeout.isZero()) pipe.addLast(new ReadTimeoutHandler(timeout.toMillis(),TimeUnit.MILLISECONDS));
            pipe.addLast(new HttpContentDecompressor(Wire.WEB_DOWNLOAD),download);
        });
        try {
            connection.await();
            if (!connection.isSuccess()) download.fail(reason(connection.cause()));
            else {
                var request=new DefaultFullHttpRequest(HttpVersion.HTTP_1_1,HttpMethod.valueOf(method),path,
                    Unpooled.wrappedBuffer(body));
                headers.forEach(request.headers()::set);
                request.headers().set(HttpHeaderNames.HOST,uri.getRawAuthority());
                request.headers().set(HttpHeaderNames.CONNECTION,HttpHeaderValues.CLOSE);
                connection.channel().writeAndFlush(request).addListener(sent->{
                    if (!sent.isSuccess()) download.fail(reason(sent.cause()));
                });
            }
            return download.result.get();
        } catch (ExecutionException failed) {
            throw new IOException("Could not connect",failed);
        } finally {
            connection.channel().close();
        }
    }

    // The server's WebSocket codec exposes the HTTP upgrade response, including custom
    // headers. Register the Lua handle before allowing an immediately arriving frame.
    private final class Socket extends SimpleChannelInboundHandler<WebSocketFrame> {
        final String url;
        final int id;
        final List<String> upgrade;
        Channel channel;
        ScheduledFuture<?> deadline;
        boolean ready,closing;
        int pending,messageLimit;

        Socket(int id,String url) {
            this.id=id;
            this.url=url;
            upgrade=new ArrayList<>(List.of("websocket_success",url,""+id));
        }

        void connect(WebTarget target,Duration timeout,Map<String,String> headers) {
            try {
                URI uri=target.uri();
                var route=WebRoute.resolve(target,timeout);
                messageLimit=route.limits().message();
                // Control frames, including a close reason, can carry up to 125 bytes.
                int frameLimit=Math.max(messageLimit,125);
                var custom=new DefaultHttpHeaders();
                headers.forEach(custom::set);
                var config=WebSocketClientProtocolConfig.newBuilder().webSocketUri(uri)
                    .generateOriginHeader(false).allowExtensions(false).handleCloseFrames(false).maxFramePayloadLength(frameLimit)
                    .handshakeTimeoutMillis(timeout.isZero()?Integer.MAX_VALUE:timeout.toMillis()).forceCloseTimeoutMillis(2000)
                    .customHeaders(custom).build();
                synchronized (Web.this) {
                    if (!sockets.containsKey(id)) return;
                    if (!timeout.isZero()) deadline=WebTransport.network().schedule(
                        ()->end("Timed out",-1),timeout.toMillis(),TimeUnit.MILLISECONDS);
                    var connect=WebTransport.connect(uri,route,timeout,pipe->
                        pipe.addLast(new HttpObjectAggregator(16384),
                            new ChannelInboundHandlerAdapter() {
                                @Override public void channelRead(ChannelHandlerContext ctx,Object msg) {
                                    if (msg instanceof io.netty.handler.codec.http.HttpResponse response) {
                                        var h=response.headers();
                                        for (String name:h.names()) {
                                            if (name.equalsIgnoreCase("set-cookie")) continue;
                                            if (upgrade.size()>=259) {
                                                io.netty.util.ReferenceCountUtil.release(msg);
                                                end("Headers too large",1009);
                                                return;
                                            }
                                            upgrade.add(name.toLowerCase(Locale.ROOT));
                                            upgrade.add(String.join(", ",h.getAll(name)));
                                        }
                                    }
                                    ctx.fireChannelRead(msg);
                                }
                            },new WebSocketClientProtocolHandler(config),
                            new WebSocketFrameAggregator(frameLimit),Socket.this));
                    channel=connect.channel();
                    connect.addListener(future->{ if (!future.isSuccess()) end(reason(future.cause()),-1); });
                }
            } catch (Exception failed) { end(reason(failed),-1); }
        }

        @Override public void userEventTriggered(ChannelHandlerContext ctx,Object event) {
            if (event==WebSocketClientProtocolHandler.ClientHandshakeStateEvent.HANDSHAKE_COMPLETE) {
                synchronized (Web.this) {
                    if (!sockets.containsKey(id)) return;
                    if (deadline!=null) deadline.cancel(false);
                    if (!post(upgrade.toArray(String[]::new))) { end("Receive limit",1009); return; }
                    ready=true;
                    upgrade.clear();
                }
            } else ctx.fireUserEventTriggered(event);
        }

        void disconnect() {
            if (!ready || closing) return;
            closing=true;
            var close=new CloseWebSocketFrame(1000,"");
            metrics.add(ComputerMetrics.Metric.WEBSOCKET_OUTGOING,close.content().readableBytes());
            deadline=channel.eventLoop().schedule(()->end("",1006),5,TimeUnit.SECONDS);
            channel.writeAndFlush(close).addListener(sent->{
                if (!sent.isSuccess()) end("Connection closed",-1);
            });
        }

        void send(String data,boolean binary) {
            if (!ready || closing || !channel.isActive()) throw new IllegalArgumentException(CLOSED);
            if (data.length()>messageLimit) throw new IllegalArgumentException("Message is too large");
            if (pending>=QUEUED) throw new IllegalArgumentException("Too many ongoing websocket messages");
            var bytes=data.getBytes(ISO_8859_1);
            String text=binary?null:new String(bytes,java.nio.charset.StandardCharsets.UTF_8);
            metrics.add(ComputerMetrics.Metric.WEBSOCKET_OUTGOING,binary?bytes.length:text.length());
            pending++;
            channel.writeAndFlush(binary?new BinaryWebSocketFrame(Unpooled.wrappedBuffer(bytes)):new TextWebSocketFrame(text)).addListener(future->{
                synchronized (Web.this) {
                    pending--;
                    if (!future.isSuccess()) end("Send failed",1006);
                }
            });
        }

        @Override protected void channelRead0(ChannelHandlerContext ctx,WebSocketFrame frame) {
            if (frame instanceof CloseWebSocketFrame close) {
                end(close.reasonText(),close.statusCode());
            } else if (frame instanceof TextWebSocketFrame || frame instanceof BinaryWebSocketFrame) {
                if (frame.content().readableBytes()>messageLimit) {
                    end("Received a too-large message",1009);
                    return;
                }
                metrics.add(ComputerMetrics.Metric.WEBSOCKET_INCOMING,frame.content().readableBytes());
                synchronized (Web.this) {
                    if (ready && !post("websocket_message",url,frame.content().toString(ISO_8859_1),
                            Boolean.toString(frame instanceof BinaryWebSocketFrame),""+id)) end("Receive limit",1009);
                }
            }
        }

        @Override public void channelInactive(ChannelHandlerContext ctx) { end("Connection closed",-1); }
        @Override public void exceptionCaught(ChannelHandlerContext ctx,Throwable error) { end(reason(error),-1); }

        void end(String reason,int code) {
            synchronized (Web.this) {
                if (sockets.remove(id)==null) return;
                if (deadline!=null) deadline.cancel(false);
                CONNECTIONS.release();
                if (ready) post("websocket_closed",url,reason,code<0?"":Integer.toString(code),""+id);
                else post("websocket_failure",url,reason);
                ready=false;
                if (channel!=null) channel.close();
            }
        }
    }
}
