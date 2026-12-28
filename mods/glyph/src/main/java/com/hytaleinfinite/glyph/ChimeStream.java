package com.hytaleinfinite.glyph;

import com.hypixel.hytale.protocol.*;
import com.hypixel.hytale.protocol.packets.assets.UpdateSoundEvents;
import com.hypixel.hytale.protocol.packets.setup.*;
import com.hypixel.hytale.protocol.packets.world.PlaySoundEvent3D;
import com.hypixel.hytale.server.core.asset.common.CommonAsset;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.io.PacketHandler;
import com.hypixel.hytale.server.core.universe.world.World;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** Prepare the next buffer up to half a second early. The server can queue
 * another clip while clients load the prepared asset. Only a play packet
 * starts the sound, so a stop or ejection can still discard that asset. */
final class ChimeStream {
    private static final ThreadPoolExecutor ENCODER=new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(32),Thread.ofPlatform().name("Glyph samples").daemon().factory());
    private static final Map<World,Slots> WORLDS=Collections.synchronizedMap(new WeakHashMap<>());
    private static final int BUILTIN=8;
    private static final long PRELOAD=500_000_000L;
    private static final class Slots {
        long[] ends=new long[BUILTIN];
        boolean[] bank=new boolean[BUILTIN];
        int next;
        int take(long now) {
            for (int i=0;i<ends.length;i++) {
                int candidate=(next+i)%ends.length;
                if (ends[candidate]<=now) {
                    next=(candidate+1)%ends.length;
                    bank[candidate]=!bank[candidate];
                    return candidate;
                }
            }
            // Keep the eight preloaded IDs. Concurrent streams beyond those
            // use additional per-client events, recycled as clips finish.
            int slot=ends.length;
            ends=Arrays.copyOf(ends,slot*2);
            bank=Arrays.copyOf(bank,ends.length);
            return slot;
        }
    }
    static final class StreamAsset extends CommonAsset {
        private final byte[] data;
        StreamAsset(String path,byte[] data) { super(path,data); this.data=data; }
        @Override protected CompletableFuture<byte[]> getBlob0() { return CompletableFuture.completedFuture(data); }
        @Override protected MemorySegment readBlobPrefix(int n) {
            return MemorySegment.ofArray(data).asSlice(0,Math.min(data.length,n));
        }
    }

    private record Clip(String port,int samples,float volume,CompletableFuture<byte[]> encoded) {}
    private record Prepared(Clip clip,Slots slots,int voice,int number,ToClientPacket[] assets,Set<PacketHandler> recipients) {
        void discard() { slots.ends[voice]=0; }
    }
    private Clip queued;
    private Prepared prepared;
    private ChimeBatch batch;
    private long end;
    private float volume=1;
    private Track track;
    private long playback;

    // A Rover can leave its Dock mid-dance. Its stop button belongs to
    // the original play request, even if another computer reuses the Dock.
    Runnable stopCurrentPlayback() {
        long started=playback;
        return ()->{ if (started==playback) stop(); };
    }

    /** One DFPWM1a stream. The predictor spans successive Ogg buffers. */
    private static final class Track {
        final ItemStack medium;
        final String bytes;
        int pos,level,gain,previous,low;
        Track(ItemStack medium,String bytes) { this.medium=medium; this.bytes=bytes; }
        byte[] read(int length) {
            byte[] data=new byte[length];
            for (int i=0;i<length;i+=8) {
                int b=bytes.charAt(pos++);
                for (int k=0;k<8;k++,b>>=1) {
                    int bit=b&1,target=bit==1?127:-128,before=level;
                    int step=(gain*(target-level)+512)>>10;
                    level+=step!=0?step:Integer.compare(target,level);
                    int sample=bit==previous?level:(level+before+1)>>1;
                    low+=((sample-low)*140+128)>>8;
                    gain=Math.clamp(gain+(bit==previous?1:-1),8,1023);
                    previous=bit;
                    data[i+k]=(byte)low;
                }
            }
            return data;
        }
    }
    void playDisk(GlyphNode d,String bytes) {
        stop();
        track=new Track(d.inventory().getItemStack((short)0),bytes);
    }

    static void shutdown() { ENCODER.shutdownNow(); WORLDS.clear(); }
    void advance(World w,GlyphNode node) {
        if (batch!=null && batch.tick!=w.getTick()) {
            batch.flush(w,node);
            batch=null;
        }
    }

    ChimeBatch sounds(World w) {
        if (batch==null) batch=new ChimeBatch(w.getTick(),queued!=null || prepared!=null || end>System.nanoTime());
        return batch;
    }

    void stop() {
        playback++;
        if (batch!=null) batch.close();
        batch=null;
        track=null;
        if (queued!=null) queued.encoded.cancel(false);
        queued=null;
        if (prepared!=null) prepared.discard();
        prepared=null;
        end=0;
        volume=1;
    }

    boolean offer(String[] q) {
        if (queued!=null) return false;
        if (q[3].isEmpty() || q[3].length()>VorbisClip.MAX) throw new IllegalArgumentException("Invalid sample count");
        if (prepared==null && end<System.nanoTime()) volume=1;
        if (!Machine.arg(q,4).isEmpty()) {
            float level=Float.parseFloat(q[4]);
            if (!Float.isFinite(level)) throw new IllegalArgumentException("Invalid volume");
            volume=Math.clamp(level,0,3);
        }
        byte[] pcm=q[3].getBytes(StandardCharsets.ISO_8859_1);
        try {
            queued=new Clip(q[1],pcm.length,volume,CompletableFuture.supplyAsync(()->VorbisClip.encode(pcm),ENCODER));
            return true;
        } catch (RejectedExecutionException full) {
            throw new IllegalArgumentException("Sample encoder is busy");
        }
    }

    void tick(World w,GlyphNode node) {
        advance(w,node);
        if (track!=null) {
            if (!track.medium.equals(node.inventory().getItemStack((short)0))) { stop(); return; }
            if (queued==null) {
                var source=track;
                int n=Math.min(8192,source.bytes.length()-source.pos)*8;
                if (n==0) {
                    if (prepared==null) track=null;
                } else try {
                    queued=new Clip(null,n,1,CompletableFuture.supplyAsync(()->VorbisClip.encode(source.read(n)),ENCODER));
                } catch (RejectedExecutionException busy) { /* Try again next tick. */ }
            }
        }
        long now=System.nanoTime();
        if (prepared!=null && now>=end) play(w,node,now);
        Clip work=queued;
        if (prepared!=null || work==null || !work.encoded.isDone() || now<end-PRELOAD) return;
        Slots slots=WORLDS.computeIfAbsent(w,unused->new Slots());
        int voice=slots.take(now);
        queued=null;
        try {
            byte[] data=work.encoded.join();
            String id="SFX_Glyph_Stream_"+(voice%BUILTIN);
            int number=voice<BUILTIN?SoundEvent.getAssetMap().getIndexOrDefault(id,-1)
                    :SoundEvent.getAssetMap().getNextIndex()+(voice-BUILTIN);
            if (number<0) return;
            var base=SoundEvent.getAssetMap().getAsset(id).toPacket();
            var event=new com.hypixel.hytale.protocol.SoundEvent(base);
            var layer=new SoundEventLayer(base.layers[0]);
            event.id="SFX_Glyph_Stream_"+voice;
            event.maxDistance=ChimeBatch.radius(work.volume);
            String path="Sounds/Infinite/Glyph/Live"+voice+(slots.bank[voice]?"a":"b")+".ogg";
            layer.files=new String[]{path};
            event.layers=new SoundEventLayer[]{layer};
            var asset=new StreamAsset(path,data);
            var packets=new ToClientPacket[]{
                new AssetInitialize(asset.toPacket(),data.length),new AssetPart(data),new AssetFinalize(),
                new RequestCommonAssetsRebuild(),new UpdateSoundEvents(UpdateType.AddOrUpdate,Map.of(number,event))
            };
            prepared=new Prepared(work,slots,voice,number,packets,new HashSet<>());
            slots.ends[voice]=Long.MAX_VALUE;
            if (end<=now) play(w,node,now);
            else deliver(w,node,prepared,false);
        } catch (RuntimeException e) {
            if (prepared!=null) prepared.discard();
            prepared=null;
            FailureReport.log(System.getLogger(ChimeStream.class.getName()),System.Logger.Level.WARNING,"Unable to send samples",e);
        } finally {
            if (work.port!=null) refill(w,node,work.port);
        }
    }

    private static void refill(World w,GlyphNode node,String port) {
        if (node.computer()) {
            if (node.machine!=null) node.machine.offer("speaker_audio_empty",port);
            return;
        }
        for (var listener:node.listeners()) try {
            // A cable, permission or even the computer itself can change during encoding.
            Devices.find(w,listener).forEach((side,p)->{
                if (p.glyph()==node && p.types().equals("speaker")) listener.offer("speaker_audio_empty",side);
            });
        } catch (RuntimeException e) {
            FailureReport.log(System.getLogger(ChimeStream.class.getName()),System.Logger.Level.WARNING,"Unable to refresh Chime listener",e);
        }
    }

    private void play(World w,GlyphNode node,long now) {
        var next=prepared;
        prepared=null;
        end=now+Math.max(50_000_000L,1_000_000_000L*next.clip.samples/VorbisClip.RATE);
        next.slots.ends[next.voice]=end;
        deliver(w,node,next,true);
        if (node.kind.equals("Chime")) node.animation=Math.max(1,w.getTps()/2);
    }

    private static void deliver(World w,GlyphNode node,Prepared next,boolean play) {
        double x=x(node.pos)+.5,y=y(node.pos)+.5,z=z(node.pos)+.5;
        for (var player:w.getPlayerRefs()) try {
            if (!player.isValid() || player.getTransform()==null ||
                player.getTransform().getPosition().distanceSquared(x,y,z)>Math.pow(ChimeBatch.radius(next.clip.volume),2)) continue;
            var handler=player.getPacketHandler();
            // A late arrival needs the asset too, even on a moving Rover.
            if (!next.recipients.contains(handler)) {
                handler.write(next.assets);
                next.recipients.add(handler);
            }
            if (play) handler.write(new PlaySoundEvent3D(next.number,SoundCategory.SFX,null,
                new Position(x,y,z),next.clip.volume,1));
        } catch (RuntimeException e) {
            // A disconnect between staging and playback must not interrupt the other clients.
            FailureReport.log(System.getLogger(ChimeStream.class.getName()),System.Logger.Level.WARNING,"Unable to deliver Chime to listener",e);
        }
    }
}
