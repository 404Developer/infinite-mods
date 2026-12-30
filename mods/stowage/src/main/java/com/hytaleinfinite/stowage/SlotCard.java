package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.ui.BlockScreen;

/** Independent of the personal preset. A slot sample is a filter, never payment. */
@SuppressWarnings("deprecation")
final class SlotCard {
    private static final String KEY = "StowageTrayLayout";
    static final KeyedCodec<SlotPlan> DATA = new KeyedCodec<>(KEY,SlotPlan.CODEC);
    private record Preview(ItemStack held, Cabinet store, long revision, String action, long policy, long expires) {}
    private Preview pending;

    static boolean attached(ItemStack card) {
        return StorePreset.card(card) && card.getMetadata()!=null && card.getMetadata().containsKey(KEY);
    }

    static SlotPlan read(ItemStack card) {
        if (!attached(card) || !Cargo.allowed(card)) return null;
        try {
            var raw = card.getMetadata().getDocument(KEY);
            if (raw.size()!=4) return null;
            var layout = card.getFromMetadataOrNull(DATA);
            return layout!=null && layout.portable() && raw.equals(SlotPlan.CODEC.encode(layout)) ? layout : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    static ItemStack write(ItemStack card, SlotPlan layout) {
        if (!StorePreset.card(card) || !Cargo.allowed(card) || !StorePreset.blank(card) && StorePreset.read(card)==null
                || attached(card) && read(card)==null || layout==null || !layout.portable()) return null;
        try {
            var next=card.withMetadata(DATA,layout);
            if (!RecoveryShell.fits(next)) return null;
            ItemMetadataValidation.requireValid(next.getMetadata());
            return read(next)==null ? null : next;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    void cancel() { pending=null; }

    private boolean current(ItemStack card, Cabinet target, long now) {
        return pending!=null && pending.held==card && pending.store==target && pending.revision==target.revision()
            && pending.policy==FittingProviders.revision() && pending.expires>=now;
    }

    void show(BlockScreen.View view, Carry carry, Cabinet target, ItemStack card) {
        if (!current(card,target,carry.world().getTick())) cancel();
        boolean offered = target.plannable() && StorePreset.card(card);
        view.visible("#WriteSlots",offered);
        view.visible("#ReadSlots",offered);
        if (!offered) return;
        view.text("#WriteSlotsText",pending!=null && pending.action.equals("WriteSlots") ? "Confirm save" : "Save slots");
        view.text("#ReadSlotsText",pending!=null && pending.action.equals("ReadSlots") ? "Confirm import" : "Import slots");
    }

    String edit(String button, Carry carry, StoreControls controls, ItemStack shown) {
        var wall=controls.focus;
        var target=wall.root;
        var hand=carry.hand();
        long now=carry.world().getTick();
        boolean confirm=current(shown,target,now) && button.equals(pending.action);
        cancel();
        if (shown!=hand.get() || !StorePreset.card(shown) || !target.plannable()
                || !Linking.allowed(carry,wall.pos) || !controls.current()) return "Check the tray, access and Store Card.";
        long before=target.revision();
        long policy=FittingProviders.revision();
        boolean save=button.equals("WriteSlots");
        var source=save ? target.plan() : read(shown);
        if (source==null) return save ? "Set up the tray slots before saving." : "No supported layout on this card.";
        if (!source.portable()) return "Remove nested cards or unavailable samples first.";
        if (!save && source.fit(target)==null) return "Check tray size, linked slots and conflicting reservations.";
        if (!confirm) {
            pending=new Preview(shown,target,before,button,policy,now+180);
            return save ? "Replace the card's slot settings? Personal choices stay on it."
                : "Replace this tray's reservations, samples, sort exclusions and display?";
        }
        var result=save ? write(shown,source) : null;
        if (!Linking.allowed(carry,wall.pos) || !controls.current() || hand.get()!=shown
                || policy!=FittingProviders.revision() || before!=target.revision()) return "Tray or card changed. Review again.";
        if (save) return hand.replace(shown,result) ? "Saved the slot settings. No stock moved." : "Cannot write this layout safely.";
        if (!target.importPlan(source,before)) return "Layout conflict. Tray unchanged.";
        Workshop.dirty(wall);
        return "Imported this tray's settings. No stock moved.";
    }
}
