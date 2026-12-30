package com.hytaleinfinite.stowage;

import java.util.List;

/** Stable persisted names, independent of the order in the screen. */
enum ServiceMode {
    LOW("Health below 50%", 50), HURT("Health below 75%", 75), GRAZE("Health below 95%", 95),
    STAMINA("Stamina below 40%", 40), TIRED("Stamina below 70%", 70), ANTIDOTE("Poisoned", 0),
    TOXIC("Poison myself", 0), CONDITIONS("Item conditions", 0),
    DRAIN("Store surplus XP", 0), REFILL("Draw XP to target", 0), MEND("Mend with surplus XP", 0), BALANCE("Balance to level", 0),
    TANK_DRAIN("Store XP in tank", 0), TANK_REFILL("Draw XP from tank", 0), TANK_BALANCE("Balance XP with tank", 0),
    IRON("Repair · Iron", 0), RENAME("Rename", 0), COMBINE("Combine", 0), CRUDE("Repair · Crude", 0),
    RARE("Repair · Rare", 0), GOBLIN("Repair · Goblin", 0), UPGRADE("Upgrade to next metal", 0);

    final String title;
    final int threshold;
    ServiceMode(String title, int threshold) { this.title = title; this.threshold = threshold; }

    static List<ServiceMode> choices(Fitting role, boolean advanced) {
        if (role == null) return List.of();
        return switch (role) {
            case FEEDING -> advanced ? List.of(LOW, HURT, GRAZE, TOXIC) : List.of(LOW, HURT);
            case CONSUMABLE -> advanced ? List.of(LOW, HURT, GRAZE, STAMINA, TIRED, ANTIDOTE, CONDITIONS)
                : List.of(LOW, STAMINA, ANTIDOTE, CONDITIONS);
            case EXPERIENCE -> List.of(DRAIN, REFILL, MEND, BALANCE, TANK_DRAIN, TANK_REFILL, TANK_BALANCE);
            case ANVIL -> List.of(IRON, RENAME, COMBINE, CRUDE, RARE, GOBLIN);
            case SMITHY -> List.of(UPGRADE);
            default -> List.of();
        };
    }

    boolean liquid() { return this == TANK_DRAIN || this == TANK_REFILL || this == TANK_BALANCE; }

    boolean automatic(Fitting role) {
        return this != TOXIC && (role == Fitting.FEEDING || role == Fitting.CONSUMABLE || role == Fitting.EXPERIENCE);
    }

    ServiceJob plan(ServiceHost host, Fitting role, short slot, int level, String draft, boolean automatic, short donor,
                    PotionPlan.Entry[] conditions) {
        var rule = role.active(host.tray);
        short index = role.index(host.tray);
        if (rule == null || index < 0 || level < 0 || level > 999 || automatic && !automatic(role)
                || !choices(role, role.advanced(host.tray.getItemStack(index))).contains(this))
            return ServiceJob.stop("Check this fitting and its settings.");
        return switch (role) {
            case FEEDING, CONSUMABLE -> Rations.plan(host, role, rule, this, slot, automatic,conditions);
            case EXPERIENCE -> ExperiencePump.plan(host, rule, this, level, slot);
            case ANVIL, SMITHY -> PortableTrade.plan(host, role, this, slot, draft, donor);
            default -> ServiceJob.stop("Select a utility fitting.");
        };
    }
}
