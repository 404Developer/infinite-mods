package com.hytaleinfinite.glyph;

import org.xiph.vorbis.Block;
import org.xiph.vorbis.Comment;
import org.xiph.vorbis.DspState;
import org.xiph.vorbis.Info;
import org.xiph.vorbis.Packet;
import org.xiph.vorbis.Page;
import org.xiph.vorbis.StreamState;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/** One signed, mono, 48 kHz sample buffer in a self-contained Ogg stream. */
final class VorbisClip {
    private VorbisClip() {}
    static final int RATE=48000, MAX=128*1024;

    static byte[] encode(byte[] pcm) {
        if (pcm.length<1 || pcm.length>MAX) throw new IllegalArgumentException("Invalid sample count");
        var data=new ByteArrayOutputStream();
        var info=new Info();
        var tags=new Comment();
        var enc=new DspState();
        var block=new Block();
        var stream=new StreamState();
        var page=new Page();
        info.init();
        tags.init();
        check(info.encode_init_vbr(1,RATE,.25f));
        enc.analysis_init(info);
        check(enc.block_init(block));
        check(stream.init(Arrays.hashCode(pcm)));
        var ident=new Packet();
        var comment=new Packet();
        var tables=new Packet();
        check(enc.analysis_headerout(tags,ident,comment,tables));
        check(stream.packetin(ident));
        check(stream.packetin(comment));
        check(stream.packetin(tables));
        drain(data,stream,page);
        var next=new Packet();
        int pos=0;
        boolean priming=true;
        while (true) {
            int size=Math.min(1024,pcm.length-pos);
            if (size>0) {
                var buffer=enc.analysis_buffer(size);
                for (int i=0;i<size;i++) buffer.pcm[0][buffer.pcmret+i]=pcm[pos+i]/128f;
                pos+=size;
            }
            check(enc.analysis_wrote(size));
            while (enc.analysis_blockout(block)) {
                check(block.analysis(null));
                check(block.bitrate_addblock());
                while (enc.bitrate_flushpacket(next)) {
                    check(stream.packetin(next));
                    if (priming) {
                        drain(data,stream,page);
                        priming=false;
                    }
                }
            }
            if (size==0) break;
        }
        drain(data,stream,page);
        block.clear();
        enc.clear();
        stream.clear();
        tags.clear();
        info.clear();
        return data.toByteArray();
    }
    private static void drain(ByteArrayOutputStream out,StreamState stream,Page page) {
        while (stream.flush(page)>0) {
            out.write(page.header_base,page.header,page.header_len);
            out.write(page.body_base,page.body,page.body_len);
        }
    }
    private static void check(int status) {
        if (status!=0) throw new IllegalStateException("Audio encoding failed ("+status+")");
    }
}
