package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.kinetic.instruments.BellTravel;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.steam.SteamPower;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/** Follow the train from front to back. Instruments abreast play together and gaps give rests. */
final class ArrivalSong {
    private record Note(int car, int index, WagonBody.Part part) {
        void play(Train train) {
            if (car >= train.cars().size()) return;
            var frame = train.cars().get(car);
            var wagon = frame.wagon();
            if (wagon.body == null || wagon.workshop == null || index >= wagon.body.parts().size()
                || wagon.body.parts().get(index) != part) return;
            var pose = WagonPose.loadedBody(train.world(), frame.pos(), wagon);
            if (pose == null || !RailEffects.play(train.world(), wagon, pose, part)) return;
            if (Instruments.isBell(part.id())) {
                var control = wagon.workshop.control(part);
                if (control != null && control.instrument() != null) {
                    BellTravel.count(control.instrument());
                    frame.save(train.world());
                }
            }
        }
    }

    private record Chord(long tick, List<Note> notes) {}
    private final List<Chord> chords = new ArrayList<>();
    private int next;
    private boolean announced;

    void depart() { announced = false; }

    void arrive(Train train) {
        if (announced) return;
        announced = true;
        next = 0;
        chords.clear();
        var score = new TreeMap<Integer, List<Note>>();
        for (int i = 0; i < train.cars().size(); i++) {
            var wagon = train.cars().get(i).wagon();
            if (wagon.spacer || wagon.body == null || wagon.workshop == null) continue;
            var parts = wagon.body.parts();
            var front = wagon.body.forward();
            for (int j = 0; j < parts.size(); j++) {
                var part = parts.get(j);
                if (!SteamPower.WHISTLE.equals(part.id()) && !Instruments.isBell(part.id())
                    && SignalFittings.voice(part.id()) == null) continue;
                int row = i - part.dx() * front.dx - part.dz() * front.dz;
                var notes = score.computeIfAbsent(row, key -> new ArrayList<>());
                if (notes.size() < 4) notes.add(new Note(i, j, part));
            }
        }
        var world = train.world();
        if (score.isEmpty()) {
            Railways.sound(world, train.head().pos(), "Arrive");
            return;
        }
        long start = world.getTick();
        for (var row : score.entrySet()) {
            long delta = (row.getKey() - score.firstKey()) * (long) world.getTps() / 6;
            for (var note : row.getValue()) {
                if (!Instruments.isBell(note.part.id())) continue;
                var control = train.cars().get(note.car).wagon().workshop.control(note.part);
                if (control != null && control.instrument() != null) BellTravel.silenceStop(control.instrument());
            }
            chords.add(new Chord(start + delta, row.getValue()));
        }
        tick(train);
    }

    void tick(Train train) {
        if (chords.isEmpty()) return;
        long now = train.world().getTick();
        var chord = chords.get(next);
        if (chord.tick > now) return;
        if (now - chord.tick > train.world().getTps()) {
            chords.clear();
            return;
        }
        for (var note : chord.notes) note.play(train);
        if (++next == chords.size()) chords.clear();
    }
}
