package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.freight.AddressPattern;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import java.util.List;
import org.bson.BsonDocument;

import static com.hytaleinfinite.kinetic.rail.RailSchedule.Action.*;

final class RoutePatternTests {
    private RoutePatternTests() {}

    static void check(SelfTest test, boolean fresh) {
        test.expect(new KineticSettings().caseSensitiveRoutes()
            && !KineticSettings.CODEC.decode(new BsonDocument(), new ExtraInfo()).caseSensitiveRoutes()
            && KineticSettings.CODEC.decode(BsonDocument.parse("{\"CaseSensitiveRoutes\":true}"), new ExtraInfo()).caseSensitiveRoutes()
            && !KineticSettings.CODEC.decode(BsonDocument.parse("{\"CaseSensitiveRoutes\":false}"), new ExtraInfo()).caseSensitiveRoutes()
            && KineticSettings.current().caseSensitiveRoutes() == fresh,
            "existing servers retain case-insensitive routing unless explicitly changed");
        var route = new RailSchedule(List.of(
            new RailSchedule.Visit("West ?", VISIT, 0),
            new RailSchedule.Visit("West [1-3]", VISIT, 0),
            new RailSchedule.Visit("{West,East} *", FETCH, 0).address("{Iron*,Gold*}"),
            new RailSchedule.Visit("Depot, West", VISIT, 0)), false);
        var restored = RailSchedule.readCard(route.write(new ItemStack(RailDispatch.TIMETABLE)));
        test.expect(restored != null && restored.visits().equals(route.visits()), "cards preserve patterns and literal commas");
        var visits = route.visits();
        test.expect(visits.getFirst().matches("West 𐐀") && !visits.getFirst().matches("West 23")
            && !visits.getFirst().matches("West ") && visits.getLast().matches("Depot, West"),
            "one wildcard consumes exactly one character");
        test.expect(visits.get(1).matches("West 1") && visits.get(1).matches("West 2") && visits.get(1).matches("West 3")
            && !visits.get(1).matches("West 4") && !visits.get(1).matches("West 13"),
            "a train may call only at stations within the specified inclusive range");
        var fetch = visits.get(2);
        test.expect(fetch.matches("West 2") && fetch.matches("East Depot") && !fetch.matches("North 2")
            && Parcel.matches(fetch.mail(), "Gold 2") && Parcel.matches("Iron", fetch.mail())
            && !Parcel.matches(fetch.mail(), "Copper 2") && !Parcel.matches("Iron*", "Cast Iron"),
            "rail and mail patterns select independent groups and support wildcards within each option");
        test.expect(Parcel.matches("{Iron*,G?ld*} [!1-3]", "Gold 4") && !Parcel.matches("{Iron*,G?ld*} [!1-3]", "Iron 3")
            && Parcel.matches("X{a*,ab}{c,?d}*", "Xabcd") && Parcel.matches("{a,*}", "All")
            && !Parcel.matches("X{a*,ab}{c,?d}*", "Xab"),
            "a prefix shared by two choices can continue from either end");
        test.expect(fetch.matches("WEST 2") != fresh && visits.getLast().matches("Depot, WEST") != fresh
            && Parcel.matches(fetch.mail(), "GOLD 2") != fresh && Parcel.matches("Iron", "IRON") != fresh
            && (AddressPattern.order().compare("West", "WEST") != 0) == fresh
            && AddressPattern.key("West").equals(AddressPattern.key("WEST")) != fresh,
            "matching and address indexes agree about the case of both literals and wildcards");
        for (String invalid : List.of("[", "West []", "West [!]", "[z-a]", "{ab}", "W{a,,b}", "{W*,E{a,b}}",
                "West{a,b", "West }", "West [1-3", "W\nX")) {
            boolean accepted;
            try {
                new RailSchedule.Visit(invalid, VISIT, 0);
                accepted = true;
            } catch (IllegalArgumentException expected) {
                accepted = false;
            }
            test.expect(!accepted && Parcel.clean(invalid).isEmpty(), "both destinations refuse malformed input " + invalid);
        }
    }
}
