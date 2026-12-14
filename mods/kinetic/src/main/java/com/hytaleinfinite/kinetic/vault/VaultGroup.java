package com.hytaleinfinite.kinetic.vault;

import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;

/** A loaded, rectangular view. Members are in slice order from the negative end. */
final class VaultGroup {
    final List<ItemVault> sections;
    final int width;
    final int length;
    private final ItemVaults.Changes changes;
    private SignalReadings.Reading reading;

    VaultGroup(List<ItemVault> sections, int width, int length, ItemVaults.Changes changes) {
        this.sections = sections;
        this.width = width;
        this.length = length;
        this.changes = changes;
        for (int i = 0; i < sections.size(); i++) {
            ItemVault section = sections.get(i);
            section.index = i / (width * width);
            section.group = this;
        }
        changed();
    }

    void changed() {
        reading = null;
        changes.draw.add(this);
    }

    /** Sever every link immediately, even before the next world tick chooses new shapes. */
    void split() {
        changes.draw.remove(this);
        changes.rebuild = true;
        for (ItemVault member : sections) {
            member.group = null;
        }
    }

    SignalReadings.Reading reading() {
        if (reading == null) {
            double used = 0;
            for (ItemVault section : sections) {
                used += section.filled();
            }
            reading = new SignalReadings.Reading(SignalReadings.Kind.ITEMS, used, sections.size() * ItemVault.SLOTS);
        }
        return reading;
    }

    String state(ItemVault section) {
        int index = section.front.sign() > 0 ? section.index : length - 1 - section.index;
        String cap = length == 1 ? "" : index == 0 ? "Tail" : index == length - 1 ? "Head" : "Middle";
        var fill = reading();
        String level = fill.amount() == 0 ? "" : fill.amount() >= fill.capacity() ? "Full" : "Loaded";
        String state = (section.across ? "Across" : "") + (width > 1 ? "Wide" : "") + cap + level;
        return state.isEmpty() ? Blocks.DEFAULT_STATE : state;
    }
}
