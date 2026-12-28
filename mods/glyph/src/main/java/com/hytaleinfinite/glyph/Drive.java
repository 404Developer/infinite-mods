package com.hytaleinfinite.glyph;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.Message;
import java.util.ArrayList;
import java.util.TreeMap;
import java.util.TreeSet;

/** Virtual volumes live in component or item data. A name never becomes a host path. */
final class Drive {
    static final BuilderCodec<Drive> CODEC = BuilderCodec.builder(Drive.class,Drive::new)
        .append(new KeyedCodec<>("Serial",Codec.INTEGER),(d,v)->d.serial=v,d->d.serial).add()
        .append(new KeyedCodec<>("Title",Codec.STRING),(d,v)->d.label=v,d->d.label).add()
        .append(new KeyedCodec<>("EmptyLabel",Codec.BOOLEAN),(d,v)->d.emptyLabel=v,d->d.emptyLabel).add()
        .append(new KeyedCodec<>("Fuel",Codec.INTEGER),(d,v)->d.fuel=Math.clamp(v,0,100000),d->d.fuel).add()
        .append(new KeyedCodec<>("Enamel",Codec.INTEGER),(d,v)->d.coat=Math.clamp(v,0,16),d->d.coat).add()
        .append(new KeyedCodec<>("Mixed",Codec.INTEGER),(d,v)->d.mixed=Math.clamp(v,-1,0xffffff),d->d.mixed).add()
        .append(new KeyedCodec<>("Bands",Codec.INTEGER),(d,v)->d.bands=Math.clamp(v,0,2),d->d.bands).add()
        .append(new KeyedCodec<>("Configured",Codec.BOOLEAN),(d,v)->d.configured=v,d->d.configured).add()
        .append(new KeyedCodec<>("Left",ItemStack.CODEC),(d,v)->d.left=v,d->d.left).add()
        .append(new KeyedCodec<>("Right",ItemStack.CODEC),(d,v)->d.right=v,d->d.right).add()
        .append(new KeyedCodec<>("Back",ItemStack.CODEC),(d,v)->d.back=v,d->d.back).add()
        .append(new KeyedCodec<>("Files",Codec.STRING_ARRAY),Drive::load,Drive::save).add()
        .append(new KeyedCodec<>("Dates",Codec.STRING_ARRAY),Drive::loadDates,Drive::saveDates).add()
        .append(new KeyedCodec<>("Protected",Codec.STRING_ARRAY),
            (d,v)->java.util.Collections.addAll(d.protectedPaths,v),d->d.protectedPaths.toArray(String[]::new)).add()
        .build();
    static final KeyedCodec<Drive> KEY = new KeyedCodec<>("GlyphDrive",CODEC);
    static final KeyedCodec<String> PAGE = new KeyedCodec<>("GlyphPage",Codec.STRING);
    static final int INTERNAL=Wire.CAPACITY;
    static final int FLOPPY=Math.clamp(Integer.getInteger("infinite.glyph.diskSpace",125_000),500,Wire.MAX_VOLUME);
    static final int MAX_PATH=32_767;
    /** All handles see the same live bytes. Only readers, copies and saves need
     * an immutable snapshot. The common append path keeps its spare capacity. */
    private static final class FileData {
        private String snapshot;
        private StringBuilder bytes;
        FileData(String data) { snapshot=data; }
        int length() { return bytes==null?snapshot.length():bytes.length(); }
        String read() {
            if (snapshot==null) snapshot=bytes.toString();
            return snapshot;
        }
        void write(int offset,String part) {
            if (bytes==null) bytes=new StringBuilder(snapshot);
            snapshot=null;
            if (offset>bytes.length()) bytes.setLength(offset);
            if (offset==bytes.length()) bytes.append(part);
            else {
                int end=offset+part.length();
                if (end>bytes.length()) bytes.setLength(end);
                for (int i=0;i<part.length();i++) bytes.setCharAt(offset+i,part.charAt(i));
            }
        }
    }
    private final TreeMap<String,FileData> files = new TreeMap<>();
    private final TreeSet<String> dirs = new TreeSet<>();
    private final TreeSet<String> protectedPaths = new TreeSet<>();
    private int allocated,nameBytes;
    private boolean archived;
    synchronized void backup() {
        if (serial<0 || archived) return;
        DriveArchive.write(serial,save());
        archived=true;
    }

    ItemStack attach(ItemStack stack) {
        var previous=stack.getFromMetadataOrNull(KEY);
        var old=stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var result=stack.withMetadata(KEY,this);
        if (label.isBlank() && (previous==null || previous.label.isBlank())) return result;
        var display=new ItemDisplayMetadata(label.isBlank()?null:Message.raw(label),old==null?null:old.getDescription());
        return result.withMetadata(ItemDisplayMetadata.KEYED_CODEC,display);
    }
    private record Dates(long created,long modified) {}
    private final TreeMap<String,Dates> dates=new TreeMap<>();
    int serial=-1;
    boolean assign(boolean floppy) {
        String kind=floppy?"disk":"computer";
        if (serial>=0) { DeviceNumbers.observe(kind,serial); return false; }
        serial=DeviceNumbers.next(kind);
        return true;
    }
    int fuel,coat,bands;
    int mixed=-1;
    int rgb() { return coat!=0 && mixed>=0?mixed:PigmentMix.colour(coat); }
    int finish() { return coat+17*bands; }
    boolean configured;
    ItemStack left,right,back;
    String label = "";
    // Older saves used an empty Title for an unlabelled device.
    private boolean emptyLabel;
    boolean hasLabel() { return emptyLabel || !label.isEmpty(); }
    void setLabel(String value) {
        emptyLabel=value!=null && value.isEmpty();
        label=value==null?"":TerminalAlphabet.label(value);
    }
    boolean inverted() { return "Dinnerbone".equals(label) || "Grumm".equals(label); }

    private void load(String[] entries) {
        for (int i=0;i+1<entries.length;i+=2) {
            String path=entries[i];
            if (path.endsWith("/")) dirs.add(path.substring(0,path.length()-1));
            else files.put(path,new FileData(entries[i+1]));
        }
        recount();
    }

    private synchronized String[] save() {
        var entries=new ArrayList<String>();
        for (String dir:dirs) { entries.add(dir+"/"); entries.add(""); }
        files.forEach((path,data)->{ entries.add(path); entries.add(data.read()); });
        return entries.toArray(String[]::new);
    }

    private void loadDates(String[] entries) {
        for (int i=0;i+2<entries.length;i+=3) {
            try { dates.put(entries[i],new Dates(Long.parseLong(entries[i+1]),Long.parseLong(entries[i+2]))); }
            catch (NumberFormatException ignored) { /* Older or malformed metadata should not discard files. */ }
        }
    }

    private synchronized String[] saveDates() {
        var fields=new ArrayList<String>();
        dates.forEach((path,t)->{ fields.add(path); fields.add(""+t.created); fields.add(""+t.modified); });
        return fields.toArray(String[]::new);
    }

    synchronized String[] attributes(String path,boolean readOnly) {
        if (!exists(path)) throw new IllegalArgumentException("File not found");
        Dates t=readOnly?new Dates(0,0):dates.getOrDefault(path,new Dates(0,0));
        return Machine.result(size(path),directory(path),readOnly || readOnly(path),t.created,t.modified);
    }

    /** Marks belong to the volume, independent of its current mount name. */
    synchronized boolean protect(String path,boolean enabled) {
        if (!exists(path)) throw new IllegalArgumentException("File not found");
        return enabled?protectedPaths.add(path):protectedPaths.remove(path);
    }

    synchronized boolean readOnly(String path) {
        for (String marked:protectedPaths) {
            if (marked.isEmpty() || path.equals(marked) ||
                    path.startsWith(marked) && path.charAt(marked.length())=='/') return true;
        }
        return false;
    }

    synchronized void requireWritable(String path) {
        if (readOnly(path)) throw new IllegalArgumentException("Read-only drive");
    }

    private void requireRemovable(String path) {
        requireWritable(path);
        String prefix=path+"/";
        String first=protectedPaths.ceiling(prefix);
        if (first!=null && first.startsWith(prefix)) throw new IllegalArgumentException("Read-only drive");
    }

    private void stamp(String path) {
        long now=System.currentTimeMillis();
        dates.compute(path,(p,old)->new Dates(old==null?now:old.created,now));
    }

    synchronized Drive copy() {
        var other=new Drive();
        files.forEach((path,data)->other.files.put(path,new FileData(data.read())));
        other.dirs.addAll(dirs);
        other.protectedPaths.addAll(protectedPaths);
        other.allocated=allocated;
        other.nameBytes=nameBytes;
        other.dates.putAll(dates);
        other.serial=serial;
        other.archived=archived;
        other.label=label;
        other.emptyLabel=emptyLabel;
        other.fuel=fuel;
        other.coat=coat;
        other.mixed=mixed;
        other.bands=bands;
        other.configured=configured;
        other.left=left;
        other.right=right;
        other.back=back;
        return other;
    }

    static String clean(String path) {
        if (path.length()>MAX_PATH) throw new IllegalArgumentException("Name too long");
        var result=new ArrayList<String>();
        for (String s:path.replace('\\','/').split("/")) {
            s=s.strip();
            if (s.length()>255) s=s.substring(0,255).stripTrailing();
            if (s.equals("..") || s.chars().anyMatch(c->c<32 || c>255 || "\"*:?<>|".indexOf(c)>=0))
                throw new IllegalArgumentException("Invalid file name");
            if (s.isEmpty() || s.chars().allMatch(c->c=='.' || c==' ')) continue;
            result.add(s);
        }
        return String.join("/",result);
    }

    synchronized String read(String path) {
        FileData data=files.get(path);
        return data==null?null:data.read();
    }
    synchronized int size(String path) {
        FileData data=files.get(path);
        return data==null?0:data.length();
    }

    /** Commit one file operation only after checking both the sparse gap and
     * the new bytes. Reusing existing space is legal even after a quota cut. */
    synchronized int update(String path,int offset,String part,int capacity) {
        FileData data=files.get(path);
        if (data==null) return -1;
        requireWritable(path);
        int length=data.length();
        if (offset<0) offset=length;
        if (part.isEmpty()) return offset;
        if (part.length()>Math.max(capacity,length)-offset) throw new IllegalArgumentException("Drive full");
        int end=offset+part.length();
        int extra=Math.max(0,end-Math.max(500,length));
        if (extra>0 && extra>capacity-allocated) throw new IllegalArgumentException("Drive full");
        for (int i=0;i<part.length();i++)
            if (part.charAt(i)>255) throw new IllegalArgumentException("Use Latin-1 text");
        data.write(offset,part);
        allocated+=extra;
        archived=false;
        stamp(path);
        return end;
    }
    synchronized String audioFile() {
        for (var item:files.entrySet())
            if (item.getValue().length()>0 && item.getKey().toLowerCase(java.util.Locale.ROOT).endsWith(".dfpwm"))
                return item.getKey();
        return null;
    }
    synchronized boolean directory(String p) { return p.isEmpty() || dirs.contains(p); }
    synchronized boolean exists(String p) { return directory(p) || files.containsKey(p); }

    synchronized TreeSet<String> list(String path) {
        if (!directory(path)) throw new IllegalArgumentException(exists(path)?"Not a directory":"File not found");
        var result=new TreeSet<String>();
        String prefix=path.isEmpty() ? "" : path+"/";
        for (var source:java.util.List.of(dirs,files.keySet())) for (String p:source) {
            if (p.startsWith(prefix)) result.add(p.substring(prefix.length()).split("/",2)[0]);
        }
        return result;
    }

    /** A single directory snapshot for the shell. Mark directories after sorting
     * so a folder named "bin" still comes before a file named "bin.lua". */
    synchronized String[] entries(String path,java.util.Set<String> mounts) {
        if (!directory(path)) return Machine.result(""); // An empty name cannot be a child.
        var names=list(path);
        if (mounts!=null) {
            names.add("rom");
            names.addAll(mounts);
        }
        String prefix=path.isEmpty()?"":path+"/";
        var result=Machine.strings(names);
        for (int i=1;i<result.length;i++) {
            String name=result[i];
            if (directory(prefix+name) || mounts!=null && (name.equals("rom") || mounts.contains(name)))
                result[i]=name+"/";
        }
        return result;
    }

    synchronized void delete(String path) {
        if (path.isEmpty()) throw new IllegalArgumentException("Cannot delete root");
        requireRemovable(path);
        archived=false;
        dirs.removeIf(s->s.equals(path) || s.startsWith(path+"/"));
        files.keySet().removeIf(s->s.equals(path) || s.startsWith(path+"/"));
        dates.keySet().removeIf(s->s.equals(path) || s.startsWith(path+"/"));
        recount();
    }

    synchronized int used() { return allocated; }

    private void recount() {
        allocated=dirs.size()*500;
        for (var data:files.values()) allocated+=Math.max(500,data.length());
        nameBytes=0;
        for (String dir:dirs) nameBytes+=dir.length();
        for (String name:files.keySet()) nameBytes+=name.length();
    }

    /** Prepare the whole tree before changing either volume. Renames on a full
     * drive reuse the source's allocation and preserve the original file dates. */
    synchronized Drive transfer(String from,Drive target,String to,int capacity,boolean move) {
        if (!exists(from)) throw new IllegalArgumentException("File not found");
        if (to.isEmpty() || target.exists(to)) throw new IllegalArgumentException("Already exists");
        if (this==target && (from.isEmpty() || to.regionMatches(true,0,from+"/",0,from.length()+1)))
            throw new IllegalArgumentException("Recursive copy");
        if (move && from.isEmpty()) throw new IllegalArgumentException("Cannot move a drive");
        // A cross-volume move commits the destination first. Reject a protected
        // source subtree before any new copy can become visible.
        if (move && this!=target) requireRemovable(from);
        target.requireWritable(to);
        var staged=target.copy();
        if (move && this==target) {
            capacity=Math.max(capacity,used());
            staged.delete(from);
        }
        staged.transferEntry(this,from,to,capacity,move);
        if (directory(from)) {
            String prefix=from.isEmpty()?"":from+"/";
            for (String path:dirs) if (path.startsWith(prefix))
                staged.transferEntry(this,path,to+"/"+path.substring(prefix.length()),capacity,move);
            for (String path:files.keySet()) if (path.startsWith(prefix))
                staged.transferEntry(this,path,to+"/"+path.substring(prefix.length()),capacity,move);
        }
        return staged;
    }

    private void transferEntry(Drive source,String from,String to,int capacity,boolean move) {
        put(clean(to),source.read(from),capacity);
        if (move && source.dates.containsKey(from)) dates.put(to,source.dates.get(from));
    }

    synchronized void put(String path,String data,int capacity) {
        requireWritable(path);
        if (data!=null && directory(path) || data==null && files.containsKey(path))
            throw new IllegalArgumentException("Name already in use");
        var parents=new ArrayList<String>();
        // Save data contains each full parent name. Bound the aggregate separately
        // from the file quota so a single very deep path cannot exhaust the server.
        int added=exists(path)?0:path.length();
        for (int i=path.indexOf('/'); i>=0; i=path.indexOf('/',i+1)) {
            String parent=path.substring(0,i);
            if (files.containsKey(parent)) throw new IllegalArgumentException("Parent is a file");
            if (!dirs.contains(parent)) {
                added+=i;
                if (added>Wire.MAX_VOLUME-nameBytes) throw new IllegalArgumentException("Drive full");
                parents.add(parent);
            }
        }
        if (added>0 && added>Wire.MAX_VOLUME-nameBytes) throw new IllegalArgumentException("Drive full");
        if (data==null && !directory(path)) parents.add(path);
        int extra=parents.size()*500;
        if (data!=null) {
            extra+=Math.max(500,data.length());
            if (files.containsKey(path)) extra-=Math.max(500,files.get(path).length());
            if (data.chars().anyMatch(c->c>255)) throw new IllegalArgumentException("Use Latin-1 text");
        }
        if (extra>0 && extra>capacity-allocated) throw new IllegalArgumentException("Drive full");
        archived=false;
        allocated+=extra;
        nameBytes+=added;
        dirs.addAll(parents);
        parents.forEach(this::stamp);
        if (data!=null) {
            files.put(path,new FileData(data));
            stamp(path);
        }
    }
}
