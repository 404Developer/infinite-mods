package com.hytaleinfinite.lattice;

/** One poll shares its throughput between every item and fluid key.
 * Count in mB so a partly spent unit can never pay for another whole
 * item. A tiny pour still consumes at least one operation. Energy
 * payments and their persistent credit are separate from this limit. */
final class TransferBudget {
    private int left;

    TransferBudget(int operations) { left=operations*TransferPower.LIQUID; }

    int available(boolean fluid) { return fluid ? left : left/TransferPower.LIQUID; }

    void spend(int moved,boolean fluid) {
        if (moved<=0) return;
        int cost=fluid ? Math.max(TransferPower.LIQUID,moved) : moved*TransferPower.LIQUID;
        left=Math.max(0,left-cost);
    }
}
