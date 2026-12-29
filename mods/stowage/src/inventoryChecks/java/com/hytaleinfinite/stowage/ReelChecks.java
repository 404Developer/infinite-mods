package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import java.util.Random;
import org.bson.BsonDocument;
import org.bson.BsonString;
import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class ReelChecks {
    private ReelChecks() {}

    private static void reject(Runnable r, String reason) {
        try {
            r.run();
            check(false,reason);
        } catch (IllegalArgumentException expected) { check(true,reason); }
    }

    static void run(String ore) {
        var basic = new ItemStack(Fitting.PLAYER.id);
        var advanced = new ItemStack(Fitting.PLAYER.upgrade);
        var rain = new ItemStack("Stowage_Field_Reel_Rain",1,new BsonDocument("RecordedBy",new BsonString("Ari")));
        var hearth = new ItemStack("Stowage_Field_Reel_Hearth");
        var shore = new ItemStack("Stowage_Field_Reel_Shore");
        var stone = new ItemStack(ore);
        var random = new Random(44);
        var one = FittingRule.read(basic);
        var deck = one.deck;
        check(deck.slots.getCapacity()==1 && deck.valid(basic) && !deck.valid(advanced)
            && !ReelDeck.occupied(basic) && deck.first()==-1, "One media slot in a new Reel Player");
        check(deck.load(stone)==-1 && deck.load(basic)==-1 && deck.load(null)==-1
            && deck.eject(0)==null && deck.eject(-1)==null, "Reject unregistered cargo and invalid slots");
        check(deck.load(rain)==0 && deck.load(shore)<0 && deck.first()==0 && deck.next(0,1,false,random)<0
            && deck.next(0,1,true,random)==0, "Basic player ends after one track");
        var installed = one.write(basic);
        check(installed!=null && ReelDeck.occupied(installed) && FittingRule.read(installed).deck.eject(0).equals(rain)
            && deck.media(0).events().size()==8, "Eject preserves the exact paid item and its metadata");
        var shell = new ItemStack(Pack.IRON);
        var pack = Pack.read(shell);
        check(pack.fit(installed) && !pack.fit(advanced) && !pack.unfit((short)0), "A loaded player cannot leave or duplicate its socket");
        var restored = Pack.read(pack.write(shell));
        check(restored != null && !restored.removable((short)0)
            && FittingRule.read(restored.sockets().getItemStack((short)0)).deck.eject(0).equals(rain), "Mounted media survive pack round-trip");
        deck.shuffle=true;
        check(one.write(basic)==null, "A basic player cannot enable shuffle");
        deck.shuffle=false;
        deck.selected=1;
        check(one.write(basic)==null, "Bounds-check saved playback selection");
        deck.selected=0;
        deck.repeat=3;
        check(one.write(basic)==null, "Reject unknown repeat mode");
        deck.repeat=0;
        deck.slots.setItemStackForSlot((short)0,basic,false);
        check(one.write(basic)==null, "No fitting inside a reel player");

        var many = FittingRule.read(advanced);
        deck = many.deck;
        check(deck.valid(advanced) && !deck.valid(basic) && deck.slots.getCapacity()==12, "Twelve paid slots in an advanced player");
        for (int i = 0; i < 12; i++)
            check(deck.load(switch (i%3) { case 0 -> rain; case 1 -> hearth; default -> shore; })==i, "Append reel " + (i+1));
        check(deck.load(rain)==-1 && deck.eject(12)==null && deck.media(-1)==null, "No thirteenth slot");
        deck.selected = 7;
        deck.shuffle = true;
        var saved = many.write(advanced);
        check(saved!=null && FittingRule.read(saved).deck.shuffle && FittingRule.read(saved).deck.selected==7,
            "Remember shuffle and selected position");
        for (int pass = 0; pass < 12; pass++) {
            int pos = pass, heard = 0;
            while (pos >= 0) {
                int bit = 1<<pos;
                check((heard & bit)==0 && deck.media(pos)!=null, "Shuffle without replacement");
                if ((heard & bit)!=0) break;
                heard |= bit;
                pos = deck.next(pos, heard, false, random);
            }
            check(heard==4095, "Play each physical copy once then stop");
        }
        deck.shuffle=false;
        deck.repeat=1;
        check(deck.next(11,4095,false,random)==0, "Loop all twelve reels");
        deck.repeat=2;
        check(deck.next(4,16,false,random)==4 && deck.next(4,16,true,random)==5, "Repeat-one permits manual skip");
        check(deck.eject(7).equals(hearth) && deck.selected!=7 && deck.eject(7)==null, "Never duplicate an ejected reel");
        check(deck.next(6,64,true,random)==8, "Skip empty slots");

        var other = new ReelMedia.Recording("Workshop ambience",List.of("Fixture_Reel_1"),400);
        var first = ReelMedia.register(ore,other);
        reject(() -> ReelMedia.register(ore,other),"A second owner cannot override the recording");
        reject(() -> new ReelMedia.Recording("Bad",List.of("../sounds/other"),300),"Reject file paths");
        reject(() -> new ReelMedia.Recording("Bad",List.of("Fixture"),20),"Bound event rate");
        reject(() -> new ReelMedia.Recording("Bad",List.of(),300),"No empty recording");
        try {
            check(deck.load(stone.withQuantity(4))==7 && deck.media(7).equals(other), "One partner item in a free slot");
        } finally { first.close(); }
        var after = FittingRule.read(many.write(advanced)).deck;
        check(after.media(7)==null && after.eject(7).equals(stone), "An unregistered reel remains recoverable");
        try (var second = ReelMedia.register(ore,other)) {
            first.close();
            check(ReelMedia.lookup(stone)==other, "Closing an old registration twice leaves the new owner intact");
        }
        check(ReelMedia.lookup(stone)==null, "Unregister partner media on unload");
    }
}
