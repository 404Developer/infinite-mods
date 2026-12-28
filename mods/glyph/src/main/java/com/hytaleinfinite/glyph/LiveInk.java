package com.hytaleinfinite.glyph;

import com.hypixel.hytale.protocol.ToClientPacket;
import com.hypixel.hytale.protocol.packets.setup.*;
import com.hypixel.hytale.server.core.io.PacketHandler;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;

/** Tinted 6 by 9 cells for colours outside the installed palette. Asset names
 * identify both RGB and the byte, so two walls can use different palettes. */
final class LiveInk {
    private static final String BASE="Characters/Infinite/Glyph/";
    private static final Map<String,ToClientPacket[]> CACHE=new LinkedHashMap<>(64,.75f,true);
    private static final long[] MASKS=new long[256];
    private final Set<String> sent=new LinkedHashSet<>();
    private final List<ToClientPacket> updates=new ArrayList<>();

    private static long mask(int code) throws IOException {
        if (code<0) return -1;
        if (MASKS[code]==0) {
            try (var in=LiveInk.class.getResourceAsStream("/Common/"+BASE+"Ink"+code+".png")) {
                if (in==null) throw new IOException("Missing glyph "+code);
                var image=ImageIO.read(in);
                long bits=Long.MIN_VALUE;
                for (int i=0;i<54;i++) if (image.getRGB(i%6,i/6)>>>24!=0) bits|=1L<<i;
                MASKS[code]=bits;
            }
        }
        return MASKS[code];
    }

    private static synchronized ToClientPacket[] generate(int code,String rgb,String name) throws IOException {
        var existing=CACHE.get(name);
        if (existing!=null) return existing;
        var image=new BufferedImage(32,32,BufferedImage.TYPE_INT_ARGB);
        long mask=mask(code);
        int colour=0xff000000|Integer.parseInt(rgb,16);
        for (int i=0;i<54;i++) if ((mask&(1L<<i))!=0) image.setRGB(i%6,i/6,colour);
        var stream=new ByteArrayOutputStream();
        if (!ImageIO.write(image,"PNG",stream)) throw new IOException("Missing PNG encoder");
        var bytes=stream.toByteArray();
        var file=new ChimeStream.StreamAsset(name,bytes);
        var packets=new ToClientPacket[]{new AssetInitialize(file.toPacket(),bytes.length),new AssetPart(bytes),new AssetFinalize()};
        if (CACHE.size()>=4096) CACHE.remove(CACHE.keySet().iterator().next());
        CACHE.put(name,packets);
        return packets;
    }

    String texture(int code,String rgb) {
        var name=BASE+"Live_"+(code<0?"Paper":code)+"_"+rgb+".png";
        if (!sent.contains(name)) {
            try { Collections.addAll(updates,generate(code,rgb,name)); }
            catch (IOException error) {
                return BASE+(code<0?"Paper15":"Ink"+code)+".png";
            }
            if (sent.size()>=8192) sent.remove(sent.iterator().next());
            sent.add(name);
        }
        return name;
    }
    void deliver(PacketHandler reader) {
        if (updates.isEmpty()) return;
        updates.add(new RequestCommonAssetsRebuild());
        reader.write(updates.toArray(ToClientPacket[]::new));
        updates.clear();
    }
}
