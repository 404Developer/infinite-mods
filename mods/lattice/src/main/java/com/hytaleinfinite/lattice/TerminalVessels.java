package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import java.util.List;

/** Prefer a plain bucket, then a wooden bucket, then a canister. A renamed or
 * otherwise tagged vessel is never spent by the shortcut. */
final class TerminalVessels {
    private static final List<String> TYPES=List.of(LiquidMeasure.BUCKET,LiquidMeasure.WOODEN_BUCKET,FluidContainers.EMPTY);

    static String collect(Device endpoint,Handheld.Handle radio,PlayerRef player,ItemContainer inventory,String fluid) {
        if (!endpoint.attached() || !endpoint.online()) return "Network offline";
        var recipient=TerminalRecipient.of(endpoint.grid.world,player,inventory);
        if (recipient==null) return "Player unavailable";
        var storage=endpoint.storage();
        for (String type:TYPES) {
            var empty=new ItemStack(type);
            if (!IndexEntry.known(empty)) continue;
            var move=LiquidMeasure.fill(empty,fluid);
            if (move==null || !IndexEntry.known(move.result())) continue;
            var power=new TransferPower(endpoint,radio);
            // Count the empty container as one item alongside its contents.
            int price=TransferPower.LIQUID+move.amount();
            // Cell-only payments are atomic, including through a quantum link.
            try (var tx=endpoint.beginCellTransaction()) {
                if (tx.reserveVessel(empty,fluid,move.amount())) {
                    if (recipient.pockets().insert(move.result(),true)!=1) return "Make room for a filled container";
                    if (power.preview(price,true)<price) return "Need power for both container and liquid";
                    if (power.move(price,true,n->n==price && tx.commit() ? price : 0)==0) return "Stock changed";
                    return deliver(recipient,move);
                }
            }
            // A bus can precede the first eligible drive. Use the ordinary routing
            // order for both keys, checking the whole payment before taking either.
            if (ItemStack.isEmpty(storage.extract(1,empty::isStackableWith,true))) continue;
            if (recipient.pockets().insert(move.result(),true)!=1) return "Make room for a filled container";
            if (storage.transfer(fluid,move.amount(),false,true)!=move.amount()) return "Need "+move.amount()+" mB";
            if (!endpoint.online() || !endpoint.attached()) return "Network offline";
            if (power.preview(price,true)<price) return "Need power for both container and liquid";
            int paid=power.move(price,true,n->{
                if (n<price || ItemStack.isEmpty(storage.extract(1,empty::isStackableWith,false))) return 0;
                return TransferPower.LIQUID+storage.transfer(fluid,move.amount(),false,false);
            });
            if (paid==0) return "Stock changed";
            if (paid==price) return deliver(recipient,move);
            int drained=paid-TransferPower.LIQUID;
            // An inventory event can disconnect a tank after simulation. A write
            // back through the network could feed a void filter or a formation plane.
            boolean packed=recipient.give(empty);
            if (drained>0) packed&=recipient.give(FluidParcel.seal(fluid,drained));
            return packed ? "Stock changed, returned supplies" : "Stock changed, check your feet";
        }
        return null;
    }

    private static String deliver(TerminalRecipient recipient,LiquidMeasure move) {
        return recipient.give(move.result()) ? "Filled "+move.amount()+" mB" : "Filled container at your feet";
    }
}
