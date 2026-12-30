package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Utility tab within Fittings. A stale screen can never commit a previous quote. */
final class ServicePanel {
    static final List<String> BUTTONS = List.of("ServiceOpen", "ServiceExit", "ServiceMode", "ServiceFirst",
        "ServiceAuto", "ServiceUse", "ServiceMinus", "ServicePlus");
    boolean open;
    private boolean refresh, confirmAuto, ready;
    private com.hytaleinfinite.api.entity.ExperienceProvider offered;
    private ExperienceTank.Target autoTarget;
    private short selected = -1, donor = -1, socket;
    private UUID id;
    private Fitting role;
    private ItemStack module;
    private ServiceMode mode;
    private List<ServiceMode> modes;
    private ServiceJob.Quote quote;
    private String draft = "";
    private int level;
    private final PotionPlan potions=new PotionPlan();

    private static String label(Fitting role) {
        if (role == null) return "";
        return switch (role) {
            case FEEDING -> "Feeding";
            case CONSUMABLE -> "Consumables";
            case EXPERIENCE -> "Experience";
            case ANVIL -> "Anvil";
            case SMITHY -> "Smithy";
            default -> "";
        };
    }

    void button(BlockScreen.View view, SimpleItemContainer tray, short index, boolean outer) {
        var title = index >= tray.getCapacity() ? "" : label(Fitting.type(tray.getItemStack(index)));
        view.visible("#ServiceOpen", outer && !title.isEmpty());
        if (!title.isEmpty()) view.text("#ServiceOpenText", title);
    }

    private void reset() { quote = null; confirmAuto = ready = false; offered = null; autoTarget = null; }

    private boolean current(ServiceHost host) {
        return host != null && host.id.equals(id) && socket >= 0 && socket < host.tray.getCapacity()
            && module.equals(host.tray.getItemStack(socket));
    }

    private String enter(ServiceHost host, short index) {
        if (host == null || index < 0 || index >= host.tray.getCapacity()) return "Choose an outer pack or local store.";
        var item = host.tray.getItemStack(index);
        role = Fitting.type(item);
        if (label(role).isEmpty()) return "Choose a utility fitting.";
        module = item;
        socket = index;
        id = host.id;
        modes = ServiceMode.choices(role, role.advanced(item));
        mode = modes.getFirst();
        selected = donor = -1;
        level = 0;
        draft = "";
        var state = ServiceState.of(host.carry, false);
        var task = state == null ? null : state.binding(role);
        potions.restore(null,0);
        if (task != null && task.matches(host, role) && modes.contains(task.setting(role))) {
            mode = task.setting(role);
            level = Math.clamp(task.level, 0, 999);
            if (mode==ServiceMode.CONDITIONS) potions.restore(task.potions,FittingRule.limit(item));
        }
        reset();
        open = refresh = true;
        return "";
    }

    String select(int index, boolean right) {
        if (mode == ServiceMode.COMBINE && right) {
            donor = (short) index;
            reset();
            return index < 0 ? "Choose a donor." : "Donor slot " + (index + 1) + ". Confirming spends that item.";
        }
        selected = (short) index;
        reset();
        if (mode==ServiceMode.CONDITIONS) return "Cycle its condition. Choose Never to remove this rule.";
        return index < 0 ? "Choose a cargo slot." : "Selected slot " + (index + 1) + ". Preview to check the cost.";
    }

    void input(String value) {
        if (open && mode == ServiceMode.RENAME && !draft.equals(value.strip())) {
            draft = value.strip();
            reset();
        } else if (open && role == Fitting.EXPERIENCE) {
            int next = value.matches("[0-9]{1,3}") ? Integer.parseInt(value) : -1;
            if (next != level) { level = next; reset(); }
        }
    }

    private ItemStack selectedPotion(ServiceHost host) {
        return host==null || selected<0 || selected>=host.stock.getCapacity() ? null : host.usable(selected);
    }

    private boolean activeList(ServiceHost host) {
        var state=ServiceState.of(host.carry,false);
        var task=state==null ? null : state.binding(role);
        return task!=null && task.setting(role)==ServiceMode.CONDITIONS && task.matches(host,role);
    }

    String inspect(ServiceHost host, int index, boolean remove) {
        if (!open || !current(host) || mode!=ServiceMode.CONDITIONS || quote!=null) return "";
        var samples=potions.samples();
        if (index<0 || index>=samples.size()) return "Select a potion in cargo.";
        reset();
        var item=samples.get(index);
        if (!remove) return ServiceJob.name(item)+" · "+potions.label(item)+". Right-click to remove.";
        if (activeList(host)) return "Stop auto before changing an active rule.";
        return potions.remove(item) ? "Removed the rule. No potion was spent." : "Check the list again.";
    }

    String click(ServiceHost host, short index, String button) {
        if (!open) return button.equals("ServiceOpen") ? enter(host, index) : "";
        if ("ServiceExit".equals(button)) { reset(); open = false; return ""; }
        if (!current(host)) { open = false; reset(); return "Fitting or access changed."; }
        if (mode==ServiceMode.CONDITIONS && (button.equals("ServiceFirst") || button.equals("ServiceMinus")
                || button.equals("ServicePlus")) && activeList(host)) {
            reset();
            return "Stop auto before changing an active rule.";
        }
        switch (button) {
            case "ServiceMode" -> {
                mode = modes.get((modes.indexOf(mode) + 1) % modes.size());
                donor = -1;
                refresh = true;
            }
            case "ServiceFirst" -> {
                if (mode==ServiceMode.CONDITIONS) {
                    reset();
                    return potions.cycle(selectedPotion(host), FittingRule.limit(module));
                }
                selected = donor = -1;
            }
            case "ServiceMinus", "ServicePlus" -> {
                if (mode==ServiceMode.CONDITIONS) {
                    reset();
                    return potions.adjust(selectedPotion(host),button.equals("ServicePlus") ? 5 : -5);
                }
                if (role == Fitting.EXPERIENCE) {
                    level = Math.clamp(level + (button.equals("ServicePlus") ? 1 : -1), 0, 999);
                    refresh = true;
                }
            }
            case "ServiceAuto" -> {
                var state = ServiceState.of(host.carry, true);
                if (state.binding(role) == null) {
                    if (!mode.automatic(role) || level < 0) return "Automatic use unavailable.";
                    if (!confirmAuto) {
                        reset();
                        if (mode==ServiceMode.CONDITIONS && !PotionPlan.valid(potions.save(),FittingRule.limit(module)))
                            return "Choose conditions for at least one potion.";
                        if (role == Fitting.EXPERIENCE) {
                            offered = com.hytaleinfinite.api.entity.ExperienceProvider.current();
                            if (offered == null) return "One compatible XP provider is required.";
                            if (mode.liquid()) {
                                autoTarget = ExperienceTank.target(host);
                                if (autoTarget == null) return "No compatible XP reservoir or tank below.";
                            }
                        }
                        confirmAuto = true;
                        if (mode==ServiceMode.CONDITIONS) return potions.always()
                            ? "Warning! Always can spend every matching dose, one per cooldown. Confirm to start."
                            : "Confirm personal use of the listed potions. Only matching, unprotected stock is eligible.";
                        if (mode.liquid()) return "Confirm automatic XP transfer at level " + level + " on this tank.";
                        return "Confirm automatic use of matching cargo in this host. Close the page to start.";
                    }
                }
                var result = state.toggle(host, role, mode, level, offered, autoTarget,
                    mode==ServiceMode.CONDITIONS ? potions.save() : null);
                reset();
                module = host.tray.getItemStack(socket);
                return result;
            }
            case "ServiceUse" -> {
                confirmAuto = false;
                if (level < 0) return "Enter a whole level from 0 to 999.";
                var job = mode.plan(host, role, selected, level, draft, false, donor,
                    mode==ServiceMode.CONDITIONS ? potions.save() : null);
                if (job.commit() == null) {
                    reset();
                    quote = job.quote();
                    return quote.action();
                }
                if (!ready || !job.quote().equals(quote)) {
                    boolean stale = ready;
                    quote = job.quote();
                    ready = true;
                    if (quote.dangerous()) return "Warning! Confirm to poison yourself. This may kill you.";
                    return stale ? "The quote changed. Check the new preview." : "Review input, result and cost. Confirm once to apply.";
                }
                reset();
                boolean done = job.commit().getAsBoolean();
                if (done) donor = -1;
                return done ? "Applied · " + job.quote().action() : "Cancelled. Check access, stock and condition.";
            }
            default -> { return ""; }
        }
        reset();
        return "";
    }

    private static String fit(String line) { return line.length() <= 43 ? line : line.substring(0, 42) + "…"; }

    void show(BlockScreen.View view, ServiceHost host) {
        boolean live = current(host);
        boolean xp = role == Fitting.EXPERIENCE;
        boolean trade = role == Fitting.ANVIL || role == Fitting.SMITHY;
        boolean name = mode == ServiceMode.RENAME;
        boolean rules = mode==ServiceMode.CONDITIONS;
        var potion=rules && live ? selectedPotion(host) : null;
        boolean health=rules && potions.health(potion);
        var state = live ? ServiceState.of(host.carry, false) : null;
        var task = state == null ? null : state.binding(role);
        view.text("#SideTitle", label(role) + (live && role == Fitting.SMITHY ? "    /    Tier " + host.smithTier() : ""));
        view.text("#Modules", !live ? "Fitting or access changed" : role.active(host.tray) == null ? "Paused"
            : rules ? "Choose a potion in cargo, then set its condition."
            : xp ? fit(ExperiencePump.balance(host.carry, level))
            : trade ? "Select your equipment in cargo." : "Uses matching cargo for you only.");
        view.text("#ServiceModeText", mode.title + (modes.size() == 1 ? "" : "    ›"));
        view.visible("#ServiceMinus", xp || health);
        view.visible("#ServicePlus", xp || health);
        view.visible("#ServiceField", xp || name);
        view.visible("#ServicePrompt", xp || name || health);
        view.visible("#ServiceHelp", !xp && !name && !health);
        view.text("#ServicePrompt", xp ? "Target" : health ? "±5%" : "Name");
        if (refresh && (name || xp)) view.inputValue("#ServiceField", xp ? Integer.toString(level) : draft);
        refresh = false;
        view.text("#ServiceHelp", rules ? "Right-click a list icon to remove its rule." : switch (role) {
            case ANVIL -> mode == ServiceMode.COMBINE ? donor < 0 ? "Right-click donor or use first match."
                : "Spend donor from slot " + (donor + 1) : "Preview the kit's durability penalty.";
            case SMITHY -> "Uses gear and full crafting materials.";
            default -> mode == ServiceMode.TOXIC ? "Danger! Deliberate use only." : "Filter samples on the Fittings page.";
        });
        view.text("#ServiceFirstText", rules ? potion==null ? "Select a potion" : potions.label(potion)+"   ›"
            : mode.liquid() ? host != null && host.bag != null && Fitting.TANK.index(host.tray) >= 0
            ? "Fitted reservoir" : "Tank below" : selected >= 0 ? "Clear slot " + (selected + 1) : trade || mode == ServiceMode.TOXIC
            ? "Click a cargo slot" : "First eligible slot");
        view.visible("#ServiceAuto", task != null || mode.automatic(role));
        view.text("#ServiceAutoText", task == null ? confirmAuto ? "Confirm auto" : "Enable auto"
            : task.matches(host, role) ? "Stop auto" : "Stop other host");
        view.text("#ServiceResult", quote == null ? "Input   /   Result   /   Materials consumed" : fit(quote.action()));
        var icons = new ArrayList<ItemStack>();
        if (rules && quote==null) {
            icons.addAll(potions.samples());
            view.text("#ServiceResult","Personal list    /    "+icons.size()+" of "+FittingRule.limit(module));
        }
        if (quote!=null) {
            icons.add(quote.input() == null ? ItemStack.EMPTY : quote.input().withQuantity(1));
            icons.add(quote.result() == null ? ItemStack.EMPTY : quote.result());
        }
        if (quote != null) icons.addAll(quote.cost());
        while (icons.size() < 8) icons.add(ItemStack.EMPTY);
        StorePage.row(view, "#ServiceBill", 8, icons);
        view.text("#ServiceDetails", quote != null ? fit(quote.details())
            : rules && potion!=null ? fit(ServiceJob.name(potion)+" · "+potions.label(potion))
            : rules ? "Enable auto to save your list." : "Preview before paying.");
        view.text("#ServiceStatus", task == null ? mode.automatic(role) ? "Auto · carried or within three blocks" : "Manual use only"
            : task.setting(role) == null ? "Unknown saved setting · stop to reset"
            : !task.matches(host, role) ? "Auto active on another host" : "Auto · " + task.setting(role).title + (xp ? " · L" + task.level : ""));
        view.text("#ServiceUseText", !ready ? "Preview" : quote.dangerous() ? "Poison myself" : "Confirm");
    }
}
