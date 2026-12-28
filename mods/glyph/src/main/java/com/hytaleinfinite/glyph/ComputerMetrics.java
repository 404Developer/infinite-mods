package com.hytaleinfinite.glyph;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Each operator has an independent recording. Keep identifiers and measurements
 * only, never screen contents, files, network data or references to worlds. */
record ComputerMetrics(int number,int serial) {
    private enum Unit { TIME, BYTES, NUMBER }
    enum Metric {
        COMPUTER_TASKS(Unit.TIME), SERVER_TASKS(Unit.TIME), FS(Unit.TIME), PERIPHERAL(Unit.TIME),
        TURTLE_OPS(Unit.NUMBER), HTTP_REQUESTS(Unit.NUMBER), HTTP_UPLOAD(Unit.BYTES), HTTP_DOWNLOAD(Unit.BYTES),
        WEBSOCKET_INCOMING(Unit.BYTES), WEBSOCKET_OUTGOING(Unit.BYTES);
        final Unit unit;
        Metric(Unit unit) { this.unit=unit; }
    }
    private enum Stat { TOTAL, COUNT, AVG, MAX }
    static List<String> suggestions(String input) {
        if (!input.startsWith("dump ")) return List.of("start","dump","stop").stream()
            .filter(s->s.startsWith(input)).toList();
        int split=input.lastIndexOf(' ')+1;
        String head=input.substring(0,split),tail=input.substring(split);
        var used=Arrays.asList(head.split(" +"));
        var choices=new ArrayList<String>();
        for (var m:Metric.values()) for (var stat:Stat.values()) {
            if (stat!=Stat.TOTAL && m.unit==Unit.NUMBER) continue;
            var label=new Field(m,stat).label();
            if (label.startsWith(tail) && !used.contains(label)) choices.add(head+label);
        }
        return choices;
    }
    private static final int SIZE=Metric.values().length;
    private static final Map<UUID,Recording> SESSIONS=new ConcurrentHashMap<>();
    private static final Set<Recording> LIVE=ConcurrentHashMap.newKeySet();
    private static final List<Field> STANDARD=List.of(new Field(Metric.COMPUTER_TASKS,Stat.COUNT),
        new Field(Metric.COMPUTER_TASKS,Stat.TOTAL),new Field(Metric.COMPUTER_TASKS,Stat.AVG));

    private record Field(Metric metric,Stat stat) {
        static Field parse(String name) {
            for (var m:Metric.values()) {
                String id=m.name().toLowerCase(Locale.ROOT);
                if (name.equals(id)) return new Field(m,Stat.TOTAL);
                if (m.unit==Unit.NUMBER) continue;
                for (var s:List.of(Stat.COUNT,Stat.MAX,Stat.AVG))
                    if (name.equals(id+"_"+s.name().toLowerCase(Locale.ROOT))) return new Field(m,s);
            }
            throw new IllegalArgumentException("Unknown tracking field "+name);
        }
        String label() {
            return (metric.name()+(stat==Stat.TOTAL?"":"_"+stat.name())).toLowerCase(Locale.ROOT);
        }
        long read(Row row) {
            int index=metric.ordinal();
            return switch (stat) {
                case TOTAL -> row.total[index];
                case COUNT -> row.count[index];
                case AVG -> row.total[index]/Math.max(1,row.count[index]);
                case MAX -> row.peak[index];
            };
        }
        String render(Row row) {
            long n=read(row);
            if (stat==Stat.COUNT || metric.unit==Unit.NUMBER) return Long.toString(n);
            if (metric.unit==Unit.BYTES) return n+" B";
            return String.format(Locale.ROOT,"%.3f ms",n/1_000_000.0);
        }
    }

    private static final class Row {
        final ComputerMetrics key;
        final long[] count=new long[SIZE],total=new long[SIZE],peak=new long[SIZE];
        Row(ComputerMetrics key) { this.key=key; }
        Row(Row src) {
            key=src.key;
            System.arraycopy(src.count,0,count,0,SIZE);
            System.arraycopy(src.total,0,total,0,SIZE);
            System.arraycopy(src.peak,0,peak,0,SIZE);
        }
    }

    private static final class Recording {
        final Map<ComputerMetrics,Row> data=new LinkedHashMap<>();
        synchronized void record(ComputerMetrics key,Metric metric,long n) {
            if (!LIVE.contains(this)) return;
            Row row=data.computeIfAbsent(key,Row::new);
            int i=metric.ordinal();
            row.count[i]++;
            row.total[i]+=n;
            row.peak[i]=Math.max(row.peak[i],n);
        }
        synchronized ArrayList<Row> snapshot() {
            var copy=new ArrayList<Row>(data.size());
            for (Row row:data.values()) copy.add(new Row(row));
            return copy;
        }
        synchronized void start() { if (LIVE.add(this)) data.clear(); }
        synchronized void stop() {
            if (!LIVE.remove(this)) throw new IllegalArgumentException("Start tracking first");
        }
    }

    void add(Metric what,long n) {
        if (!LIVE.isEmpty()) for (var session:LIVE) session.record(this,what,n);
    }
    static void clear() { LIVE.clear(); SESSIONS.clear(); }
    static void command(UUID sender,ComputerSelector input,Consumer<String> tell) {
        String mode=input.more()?input.word():"";
        if (!mode.equals("dump") && input.more()) throw new IllegalArgumentException("Only dump takes fields");
        var session=SESSIONS.computeIfAbsent(sender,k->new Recording());
        var fields=new ArrayList<Field>();
        switch (mode) {
            case "start" -> {
                session.start();
                tell.accept("Tracking loaded computers");
                return;
            }
            case "stop" -> session.stop();
            case "dump" -> {
                while (input.more()) fields.add(Field.parse(input.word()));
            }
            default -> throw new IllegalArgumentException("Use /glyph track start, dump or stop");
        }
        var rows=session.snapshot();
        if (rows.isEmpty()) { tell.accept("No computer activity recorded"); return; }
        var sort=mode.equals("stop")?STANDARD.getLast():fields.isEmpty()?STANDARD.getFirst():fields.getFirst();
        if (fields.isEmpty() || fields.size()==1 && STANDARD.contains(sort)) fields=new ArrayList<>(STANDARD);
        rows.sort(Comparator.comparingLong(sort::read).reversed().thenComparingInt(row->row.key.number));
        var header=new StringJoiner("   ").add("Instance").add("Computer");
        for (Field f:fields) header.add(f.label());
        tell.accept(header.toString());
        for (var row:rows) {
            var line=new StringJoiner("   ").add(""+row.key.number).add("#"+row.key.serial);
            for (var field:fields) line.add(field.render(row));
            tell.accept(line.toString());
        }
    }
}
