package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.UUID;

/** The fitting's media slots and this chest or pack change in the same detached edit. */
final class ReelPanel {
    private ReelPanel() {}

    static void show(BlockScreen.View view, PlayerRef player, UUID source, ItemStack module, boolean outer) {
        boolean fitted = outer && Fitting.type(module) == Fitting.PLAYER;
        view.visible("#RigDeck",fitted);
        if (!fitted) return;
        var rule = FittingRule.read(module);
        if (rule == null) return;
        var deck = rule.deck;
        var live = ReelSession.on(player,source);
        int selected = live == null ? deck.selected : live.track();
        var media = deck.media(selected);
        StorePage.row(view, "#ReelSlots", 12, Cargo.grid(deck.slots,0,deck.slots.getCapacity()));
        view.text("#ReelTrack","Reel " + (selected+1) + " / " + deck.slots.getCapacity());
        String title = media == null ? "Choose cargo" : media.title();
        if (title.codePointCount(0,title.length()) > 16) title = title.substring(0,title.offsetByCodePoints(0,15)) + "…";
        view.text("#ReelPlaying",title);
        view.text("#ReelHint",live == null ? "Right-click to eject" : live.paused() ? "Paused" : "Playing");
        view.text("#ReelPlayText",live == null ? "Play" : live.paused() ? "Resume" : "Pause");
        view.text("#ReelRepeatText",switch (deck.repeat) {
            case 1 -> "Repeat all";
            case 2 -> "Repeat one";
            default -> "Repeat off";
        });
        view.text("#ReelShuffleText",deck.shuffle ? "Shuffle on" : "Shuffle off");
        view.visible("#ReelShuffle",deck.slots.getCapacity()>1);
        view.visible("#ReelNext",deck.slots.getCapacity()>1);
    }

    static String handle(ServiceHost host, short socket, Wall wall, PlacedPack placed, ReturnTrip.Slot held,
                         String action, int slot, boolean right) {
        if (host == null || !host.live()) return "Reopen the current pack or store.";
        var module = host.module(socket);
        var rule = FittingRule.read(module);
        if (rule == null || rule.deck == null) return "Select a Reel Player first.";
        var deck = rule.deck;
        var live = ReelSession.on(host.carry.player(), host.id);
        String result;
        boolean settings = false;
        switch (action) {
            case "Cargo" -> {
                var item = host.usable((short)slot);
                int added = deck.load(item);
                if (added < 0) return "Choose a compatible unprotected reel or make room in the player.";
                host.debit((short)slot,1);
                result = "Loaded reel " + (added+1) + ".";
            }
            case "ReelSlots" -> {
                if (slot < 0 || slot >= deck.slots.getCapacity()) return "Select a media slot.";
                if (right) {
                    var reel = deck.eject(slot);
                    if (reel == null || !host.give(reel)) return "Check the reel, filters and free cargo space.";
                    result = "Returned the reel to cargo.";
                } else {
                    var recording = deck.media(slot);
                    if (recording == null) return "Empty slot or missing media provider.";
                    deck.selected = slot;
                    result = "Selected " + recording.title() + ".";
                }
            }
            case "ReelPlay" -> {
                if (rule.paused) return "Enable this fitting first.";
                return live == null ? ReelSession.start(host,socket,wall,placed,held,deck) : live.toggle();
            }
            case "ReelStop" -> {
                if (live != null) live.close();
                return "Stopped.";
            }
            case "ReelNext", "ReelReplay" -> {
                if (live == null) return "Start playback first.";
                return live.skip("ReelReplay".equals(action));
            }
            case "ReelRepeat" -> {
                deck.repeat = (deck.repeat + 1) % 3;
                settings = true;
                result = "Playback order saved.";
            }
            case "ReelShuffle" -> {
                if (deck.slots.getCapacity() == 1) return "Fit an Advanced Reel Player for shuffle.";
                deck.shuffle = !deck.shuffle;
                settings = true;
                result = "Playback order saved.";
            }
            default -> { return "Select a reel."; }
        }
        var updated = rule.write(module);
        if (updated == null || !host.saveFitting(socket,updated)) return "The host changed. No media moved.";
        if (live != null) {
            if (settings) live.settings(updated,deck);
            else live.close();
        }
        return result;
    }
}
