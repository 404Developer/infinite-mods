package com.hytaleinfinite.glyph;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;

/** Reserve each decoded chunk before retaining it. The same reservation follows
 * the finished response through the world queue until its bytes reach Lua. */
final class Download extends SimpleChannelInboundHandler<HttpObject> implements AutoCloseable {
    private static final Semaphore BUFFER=new Semaphore(96*1024*1024);
    private final ByteArrayOutputStream buffer=new ByteArrayOutputStream();
    private final int maximum;
    private int held;

    Download(int maximum) { this.maximum=maximum; }
    private HttpResponseStatus status;
    private final HttpHeaders headers=new DefaultHttpHeaders();
    final CompletableFuture<Reply> result=new CompletableFuture<>();

    record Reply(HttpResponseStatus status,HttpHeaders headers,byte[] body,String failure) {}

    @Override protected synchronized void channelRead0(ChannelHandlerContext ctx,HttpObject part) throws IOException {
        if (result.isDone()) return;
        if (part.decoderResult().isFailure()) {
            fail("Could not connect");
            return;
        }
        if (part instanceof HttpResponse response) {
            if (response.status().code()<200 && response.status().code()!=101) return;
            status=response.status();
            headers.set(response.headers());
        }
        if (status==null || !(part instanceof HttpContent content)) return;
        int bytes=content.content().readableBytes();
        if (bytes>maximum-held) {
            fail("Response is too large");
            return;
        }
        if (!BUFFER.tryAcquire(bytes)) {
            fail("Too many pending responses");
            return;
        }
        held+=bytes;
        content.content().readBytes(buffer,bytes);
        if (content instanceof LastHttpContent end) {
            headers.add(end.trailingHeaders());
            if (headers.contains(HttpHeaderNames.CONTENT_LENGTH)) headers.setInt(HttpHeaderNames.CONTENT_LENGTH,held);
            result.complete(new Reply(status,headers,buffer.toByteArray(),null));
        }
    }

    @Override public void channelInactive(ChannelHandlerContext ctx) { fail("Could not connect"); }
    @Override public void exceptionCaught(ChannelHandlerContext ctx,Throwable cause) { fail(Web.reason(cause)); }

    void fail(String reason) { result.complete(new Reply(null,null,null,reason)); }

    synchronized void detach() { held=0; }

    static void release(byte[] data) { BUFFER.release(data.length); }

    @Override public synchronized void close() {
        result.cancel(false);
        BUFFER.release(held);
        held=0;
    }
}
