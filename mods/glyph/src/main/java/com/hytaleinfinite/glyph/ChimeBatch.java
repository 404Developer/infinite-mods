package com.hytaleinfinite.glyph;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.Machine.*;

/** One Chime's pending notes and effect for this tick. Only the world thread plays sounds.
 * The interpreter can add to the same batch without waiting a full tick for each note. */
final class ChimeBatch {
    private static final Set<String> VOICES=Set.of("harp","basedrum","snare","hat","bass","flute","bell",
        "guitar","chime","xylophone","iron_xylophone","cow_bell","didgeridoo","bit","banjo","pling",
        "zombie","skeleton","creeper","dragon","wither_skeleton","piglin","custom_head");
    private static final Pattern RESOURCE=Pattern.compile("(?:[a-z0-9_.-]*:)?[a-z0-9_./-]*");
    private static final Pattern NATIVE=Pattern.compile("SFX_[a-zA-Z0-9_.-]+");
    private static final Pattern WORD=Pattern.compile("(^|_)[a-z]");
    private static final String NOTE="block.note_block.";
    final long tick;
    private final boolean streaming;
    private boolean closed;
    private static final int MAX_NOTES=Math.max(1,Integer.getInteger("infinite.glyph.maxNotesPerTick",8));
    private final List<Sound> notes=new ArrayList<>(Math.min(8,MAX_NOTES));
    private Sound effect;

    ChimeBatch(long tick,boolean streaming) {
        this.tick=tick;
        this.streaming=streaming;
    }

    static float radius(float volume) { return 16*Math.clamp(volume,1f,3f); }

    private record Sound(String key,float volume,float rate) {
        boolean play(World world,long pos) {
            int index=SoundEvent.getAssetMap().getIndexOrDefault(key,-1);
            if (index<0) return false;
            if (key.startsWith("SFX_Glyph_Note_")) {
                double x=x(pos)+.5,y=y(pos)+.5,z=z(pos)+.5;
                double limit=radius(volume);
                var packet=new com.hypixel.hytale.protocol.packets.world.PlaySoundEvent3D(index,SoundCategory.SFX,null,
                    new com.hypixel.hytale.protocol.Position(x,y,z),volume,rate);
                for (var player:world.getPlayerRefs()) {
                    if (player.isValid() && player.getTransform()!=null &&
                            player.getTransform().getPosition().distanceSquared(x,y,z)<=limit*limit)
                        player.getPacketHandler().write(packet);
                }
                return true;
            }
            SoundUtil.playSoundEvent3d(index,SoundCategory.SFX,x(pos)+.5,y(pos)+.5,z(pos)+.5,volume,rate,
                world.getEntityStore().getStore());
            return true;
        }
    }

    private static String voice(String name) {
        if (!VOICES.contains(name)) return "";
        return "SFX_Glyph_Note_"+WORD.matcher(name).replaceAll(match->match.group().toUpperCase(Locale.ROOT));
    }

    private static String alias(String path) {
        if (path.startsWith(NOTE)) return voice(path.substring(NOTE.length()));
        return switch (path) {
            case "entity.creeper.primed" -> voice("creeper");
            case "entity.zombie.ambient" -> voice("zombie");
            case "entity.skeleton.ambient" -> voice("skeleton");
            case "entity.wither_skeleton.ambient" -> voice("wither_skeleton");
            case "entity.piglin.ambient" -> voice("piglin");
            case "entity.ender_dragon.ambient" -> voice("dragon");
            case "entity.experience_orb.pickup" -> voice("pling");
            case "block.bell.use" -> voice("bell");
            case "block.wooden_button.click_on","block.stone_button.click_on","ui.button.click" -> "SFX_Signals_Press";
            case "block.wooden_button.click_off","block.stone_button.click_off" -> "SFX_Signals_Release";
            case "block.lever.click" -> "SFX_Signals_On";
            case "block.chest.open" -> "SFX_Signals_Open";
            case "block.chest.close" -> "SFX_Signals_Close";
            case "block.piston.extend" -> "SFX_Signals_Piston_Out";
            case "block.piston.contract" -> "SFX_Signals_Piston_In";
            case "block.dispenser.dispense" -> "SFX_Signals_Dispense";
            case "entity.item.pickup" -> "SFX_Signals_Load";
            default -> "";
        };
    }

    private static double number(String[] q,int i) {
        double value=arg(q,i).isEmpty()?1:Double.parseDouble(q[i]);
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Expected finite number");
        return value;
    }

    synchronized String[] add(String[] q) {
        if (closed) return null;
        String name=arg(q,3);
        float volume=(float)Math.clamp(number(q,4),0,3);
        double pitch=number(q,5);
        if (q[2].equals("playNote")) {
            String instrument=name.toLowerCase(Locale.ROOT);
            if (!VOICES.contains(instrument)) throw new IllegalArgumentException("Invalid instrument, \"null\"!");
            if (notes.size()>=MAX_NOTES) return result(false);
            float rate=(float)Math.pow(2,(Math.clamp(pitch,0,24)-12)/12);
            notes.add(new Sound(voice(instrument),volume,rate));
        } else {
            if (name.length()>512) throw new IllegalArgumentException("bad argument #1 (sound name is too long)");
            boolean nativeId=NATIVE.matcher(name).matches();
            if (!nativeId && !RESOURCE.matcher(name).matches())
                throw new IllegalArgumentException("bad argument #1 (malformed sound name)");
            String path=name.startsWith("minecraft:")?name.substring(10):name.startsWith(":")?name.substring(1):name;
            if (streaming || effect!=null || path.startsWith("music_disc.")) return result(false);
            // A well-formed resource can be accepted even if this client has no corresponding effect.
            effect=new Sound(nativeId?name:alias(path),volume,(float)Math.clamp(pitch,.5,2));
        }
        return result(true);
    }

    /** Keep only successive, same-address calls here. An expired batch or another operation
     * goes back to normal world-thread resolution. There is no world access from the pipe. */
    CompletableFuture<String[]> follow(RuntimePool.Session session,String side,CompletableFuture<String[]> next,int remaining) {
        if (remaining==0) return next;
        return next.thenCompose(q->{
            if (q.length<4 || !q[0].equals("peripheral") || !q[1].equals(side)
                || !(q[2].equals("playNote") || q[2].equals("playSound")))
                return CompletableFuture.completedFuture(q);
            String[] reply;
            long start=System.nanoTime();
            try { reply=add(q); }
            catch (IllegalArgumentException invalid) { reply=new String[]{"ERR",invalid.getMessage()}; }
            if (reply==null) return CompletableFuture.completedFuture(q);
            session.metrics().add(ComputerMetrics.Metric.PERIPHERAL,System.nanoTime()-start);
            return follow(session,side,RuntimePool.request(session,2,reply),remaining-1);
        });
    }

    synchronized void close() { closed=true; }

    void flush(World world,GlyphNode node) {
        close();
        boolean played=false;
        for (var note:notes) played|=note.play(world,node.pos);
        if (effect!=null && !effect.key.isEmpty()) played|=effect.play(world,node.pos);
        if (played && !node.computer()) node.animation=Math.max(1,world.getTps()/2);
    }
}
