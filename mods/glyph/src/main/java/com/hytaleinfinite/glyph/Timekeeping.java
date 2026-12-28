package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import static com.hytaleinfinite.glyph.Machine.*;

/** Wall time uses the server's zone. In-game alarms continue to run from the world's clock. */
final class Timekeeping {
    private Timekeeping() {}
    static long epoch(String which,long game) {
        var now=Instant.now();
        return switch (which.toLowerCase(Locale.ROOT)) {
            case "ingame" -> game-WorldTimeResource.ZERO_YEAR.toEpochMilli()+86_400_000L;
            // The Unix epoch names the same instant in all zones. Only the
            // calendar day and clock face are offset for local time.
            case "utc","local" -> now.toEpochMilli();
            case "wall" -> now.toEpochMilli()+ZoneId.systemDefault().getRules().getOffset(now).getTotalSeconds()*1000L;
            default -> throw new IllegalArgumentException("Unsupported operation");
        };
    }

    static String[] call(String[] q) {
        try {
            if (q[0].equals("timestamp")) {
                var date=LocalDateTime.of(integer(q,1,1970,-999999999,999999999),
                    integer(q,2,1,1,12),integer(q,3,1,1,31),integer(q,4,12,0,23),
                    integer(q,5,0,0,59),integer(q,6,0,0,59));
                var zone=ZoneId.systemDefault();
                // On a fall-back day the same clock reading can occur twice.
                // Honour the daylight flag from the original date table.
                if (!arg(q,7).isEmpty()) {
                    boolean daylight=Boolean.parseBoolean(q[7]);
                    var rules=zone.getRules();
                    for (var offset:rules.getValidOffsets(date)) {
                        var instant=date.toInstant(offset);
                        if (rules.isDaylightSavings(instant)==daylight) return result(instant.getEpochSecond());
                    }
                }
                return result(date.atZone(zone).toEpochSecond());
            }
            var zone=arg(q,1).equals("utc")?ZoneId.of("UTC"):ZoneId.systemDefault();
            Instant when=arg(q,2).isEmpty()?Instant.now():Instant.ofEpochSecond(Long.parseLong(q[2]));
            var d=when.atZone(zone);
            return result(d.getYear(),d.getMonthValue(),d.getDayOfMonth(),d.getHour(),d.getMinute(),d.getSecond(),
                d.getDayOfWeek().getValue()%7+1,d.getDayOfYear(),zone.getRules().isDaylightSavings(when),
                d.format(DateTimeFormatter.ofPattern("z",Locale.ENGLISH)),d.format(DateTimeFormatter.ofPattern("xx",Locale.ENGLISH)),
                d.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR),d.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR),
                d.get(java.time.temporal.WeekFields.ISO.weekOfYear()),d.getChronology().getId());
        } catch (DateTimeException | ArithmeticException e) {
            throw new IllegalArgumentException("Date outside supported range");
        }
    }
}
