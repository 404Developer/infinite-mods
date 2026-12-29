package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Fitting-local ghost grid. The server selects a recipe, computes the bill and owns every click. */
final class ProcessingPanel {
    static final List<String> BUTTONS = List.of("WorkOpen", "WorkExit", "WorkPrev", "WorkNext", "WorkSave",
        "WorkList", "WorkPack", "WorkRun", "WorkRepeat", "WorkReset");
    private record Review(String action, Object version, String id, String price, Map<Short, ItemStack> debit) {}
    boolean open;
    private boolean refresh;
    private Fitting kind;
    private UUID id;
    private short socket;
    private String draft = "", selected = "";
    private ItemStack sample, seen;
    private int cell = -1;
    private Review review;

    private static String fit(String text) {
        return text.length() <= 42 ? text : text.substring(0, 41) + "…";
    }

    String help() {
        if (cell >= 0) return "Choose a matching item to pin it to cell " + (cell + 1) + ". Right-click a cell to clear its pin.";
        return "Click a sample to find uses. Click a cell to pin a material." + (WorkOrder.fire(kind) ? " Right-click a fuel sample to use it." : "");
    }

    void input(String value) {
        if (!open || value.length() > 42 || value.equals(draft)) return;
        draft = value;
        selected = "";
        sample = null;
        reset();
    }

    private void reset() { review = null; cell = -1; }

    private FittingRule read(ServiceHost host) {
        if (host == null || !id.equals(host.id) || Fitting.type(host.module(socket)) != kind) return null;
        return FittingRule.read(host.module(socket));
    }

    private List<ProcessRecipe> matches(ServiceHost host, WorkOrder order) {
        String query = ProcessRecipe.normal(draft);
        return ProcessRecipe.book(kind).stream().filter(recipe -> {
            if (order.running()) return recipe.id().equals(order.recipe);
            if (!recipe.search().contains(query)) return false;
            return sample == null || recipe.needs().stream().anyMatch(cost -> ProcessRecipe.matches(cost, "", sample));
        }).filter(recipe -> recipe.eligible(host.carry)).toList();
    }

    private ProcessRecipe choose(List<ProcessRecipe> options) {
        for (var recipe : options) if (recipe.id().equals(selected)) return recipe;
        return options.isEmpty() ? null : options.getFirst();
    }

    private String save(ServiceHost host, FittingRule rule, String result) {
        reset();
        return host.saveFitting(socket, rule.write(host.module(socket))) ? result : "Fitting changed. Check again.";
    }

    private FittingRule editable(ServiceHost host) {
        var rule = read(host);
        return rule == null || rule.work.running() || !host.module(socket).equals(seen) ? null : rule;
    }

    String cell(ServiceHost host, int index, boolean right) {
        reset();
        var rule = editable(host);
        if (rule == null) return "Stop the job before editing its grid.";
        var recipe = choose(matches(host, rule.work));
        if (recipe == null || index < 0 || index >= recipe.needs().size()) return "Choose an occupied recipe cell.";
        var cost = recipe.needs().get(index);
        if (!right) {
            cell = index;
            return "Cell " + (index + 1) + " needs " + cost.getQuantity() + " " + ProcessBill.label(ProcessRecipe.material(cost))
                + ". Click a sample to pin it.";
        }
        rule.work.select(recipe.id());
        rule.work.grid[index] = "";
        return save(host, rule, "Material choice cleared for this cell.");
    }

    String pick(ServiceHost host, ItemStack item, boolean right) {
        var rule = editable(host);
        if (rule == null) return "Check access or stop the current job.";
        if (!ProcessRecipe.plain(item)) return "Choose an ordinary material.";
        review = null;
        if (right && WorkOrder.fire(kind)) {
            if (ProcessRecipe.fuel(item) <= 0) return "Choose a fuel with burn time.";
            rule.work.fuel = item.getItemId();
            return save(host, rule, "Fuel saved on the fitting.");
        }
        if (cell >= 0) {
            var recipe = choose(matches(host, rule.work));
            if (recipe == null || cell >= recipe.needs().size()
                    || !ProcessRecipe.matches(recipe.needs().get(cell), "", item)) return "That material does not fit the selected cell.";
            rule.work.select(recipe.id());
            rule.work.grid[cell] = item.getItemId();
            return save(host, rule, "Recipe and material saved on the fitting.");
        }
        draft = selected = "";
        refresh = true;
        sample = item.withQuantity(1);
        return "Recipes using " + ProcessBill.label(sample.getItemId()) + ". Type to change the search.";
    }

    String click(ServiceHost host, short index, String button) {
        if (!open) {
            if (!button.equals("WorkOpen") || host == null) return "Select a local fitting.";
            kind = Fitting.type(host.module(index));
            if (!WorkOrder.role(kind)) return "Choose a processing fitting.";
            socket = index;
            id = host.id;
            var rule = read(host);
            if (rule == null) return "Check this fitting.";
            open = refresh = true;
            selected = rule.work.recipe;
            draft = "";
            sample = null;
            reset();
            return "";
        }
        if (button.equals("WorkExit")) { open = false; reset(); return ""; }
        var rule = read(host);
        if (rule == null) { open = false; return "Fitting or access changed."; }
        var item = host.module(socket);
        var order = rule.work;
        if (button.equals("WorkReset")) {
            if (order.running()) {
                if (!sameJob(order)) return "A different order is active. Review it first.";
                order.stop();
                return save(host, rule, "Stopped. No unfinished batch was charged.");
            }
            if (!item.equals(seen)) return "Fitting changed. Check again.";
            order.select("");
            sample = null;
            draft = selected = "";
            refresh = true;
            return save(host, rule, "Grid cleared. Paid heat stays on this fitting.");
        }
        if (order.running() || !item.equals(seen)) return "Check the latest order before changing it.";
        var options = matches(host, order);
        var recipe = choose(options);
        if (recipe == null || !recipe.id().equals(selected)) return "Choose an available recipe first.";
        if (button.equals("WorkPrev") || button.equals("WorkNext")) {
            int step = button.equals("WorkNext") ? 1 : -1;
            selected = options.get(Math.floorMod(options.indexOf(recipe) + step, options.size())).id();
            reset();
            return "";
        }
        order.select(recipe.id());
        if (button.equals("WorkSave")) return save(host, rule, "Grid saved. Remove the fitting to carry this recipe.");
        if (rule.paused) { reset(); return "Resume this fitting before use."; }
        if (button.equals("WorkList") || button.equals("WorkPack")) {
            var bill = new ProcessBill(recipe, rule, host, true);
            if (button.equals("WorkList")) { reset(); return bill.packList(); }
            if (!bill.error.isEmpty()) { reset(); return bill.error + " Check storage."; }
            if (bill.toPack() == 0) { reset(); return "Nothing to pack."; }
            if (!confirm(button, host, bill)) return "Move " + bill.toPack() + " missing items from storage to this host? Confirm to pack.";
            return bill.pack();
        }
        boolean repeat = button.equals("WorkRepeat");
        if (!repeat && !button.equals("WorkRun")) return "";
        if (repeat && (!kind.advanced(item) || !recipe.eligible(null) || !host.permitsRepeat()))
            return "Repeat needs an automatic fitting, open ports and an unrestricted recipe.";
        var trial = host.fresh();
        if (trial == null) return "Check host access.";
        var bill = new ProcessBill(recipe, rule, trial, false);
        if (!bill.error.isEmpty() && (!repeat || bill.unusable)) { reset(); return bill.error; }
        if (!confirm(button, host, bill)) return repeat
            ? "Confirm to keep making batches while loaded. Stop ends the order." : "Check the grid and returns. Confirm to make one batch.";
        order.start(host.carry.player().getUuid(), host.id, repeat, bill.signature);
        if (recipe.time() == 0 && !repeat)
            return Processing.deliver(trial, socket, item, rule, bill) ? "Made one batch." : "Craft cancelled. Check access and stock.";
        return save(host, rule, repeat ? "Repeat enabled. Stop to change recipes." : "One batch started. Stay nearby.");
    }

    private boolean sameJob(WorkOrder order) {
        var old = FittingRule.read(seen);
        return old != null && old.work != null && old.work.running() && old.work.owner.equals(order.owner)
            && old.work.host.equals(order.host) && old.work.recipe.equals(order.recipe) && old.work.bill.equals(order.bill);
    }

    private boolean confirm(String action, ServiceHost host, ProcessBill bill) {
        var next = new Review(action, host.version(), bill.recipe.id(), bill.signature, bill.quote());
        boolean same = next.equals(review);
        reset();
        if (!same) review = next;
        return same;
    }

    private boolean confirming(String button) { return review != null && review.action().equals(button); }

    void show(BlockScreen.View view, ServiceHost host) {
        var rule = read(host);
        if (rule == null) { view.text("#WorkStatus", "Access changed. Reopen Fittings."); return; }
        seen = host.module(socket);
        var order = rule.work;
        var options = matches(host, order);
        var recipe = choose(options);
        if (recipe != null) selected = recipe.id();
        boolean running = order.running();
        boolean automatic = kind.advanced(seen);
        if (refresh) { view.inputValue("#WorkFind", draft); refresh = false; }
        view.text("#SideTitle", ProcessBill.label(seen.getItemId()));
        view.text("#Modules", running ? order.repeat ? "Repeating while loaded" : "One batch   /   stay nearby"
            : "Recipe book    /    " + (recipe == null ? 0 : options.indexOf(recipe) + 1) + " of " + options.size());
        view.visible("#WorkSearch", !running);
        view.visible("#WorkFind", !running);
        view.visible("#WorkPrev", !running);
        view.visible("#WorkNext", !running);
        view.visible("#WorkList", !running && host.bag != null);
        view.visible("#WorkSave", !running);
        view.visible("#WorkPack", !running);
        view.visible("#WorkRun", !running);
        view.visible("#WorkRepeat", !running && automatic);
        view.text("#WorkResetText", running ? "Stop" : "Clear grid");
        view.text("#WorkPackText", confirming("WorkPack") ? "Confirm" : "Pack missing");
        view.text("#WorkRunText", confirming("WorkRun") ? "Confirm once" : "Make once");
        view.text("#WorkRepeatText", confirming("WorkRepeat") ? "Confirm repeat" : "Repeat");
        var output = new ArrayList<>(Collections.nCopies(10, ItemStack.EMPTY));
        if (recipe == null) {
            view.slots("#WorkGrid", Collections.nCopies(9, ItemStack.EMPTY));
            view.slots("#WorkOutputs", output);
            view.text("#WorkRecipe", "No matching recipe");
            view.text("#WorkBench", "");
            view.text("#WorkCost", "");
            view.text("#WorkStatus", running ? "Recipe unavailable. Stop to reselect." : "Try another material or product.");
            return;
        }
        var bill = new ProcessBill(recipe, rule, host, false);
        for (int i = 0; i < recipe.needs().size(); i++) {
            if (ItemStack.isEmpty(bill.grid.get(i))) bill.grid.set(i, ProcessRecipe.example(recipe.needs().get(i)));
        }
        for (int i = 0; i < Math.min(output.size(), bill.outputs.size()); i++) output.set(i, bill.outputs.get(i));
        view.slots("#WorkGrid", bill.grid);
        view.slots("#WorkOutputs", output);
        view.text("#WorkRecipe", fit((recipe.id().equals(order.recipe) ? "Saved   /   " : "") + ProcessBill.label(recipe.result())));
        view.text("#WorkBench", recipe.bench() + "    " + (running ? seconds(Math.max(0, order.elapsed)) + " / " : "") + seconds(recipe.time()));
        view.text("#WorkCost", !WorkOrder.fire(kind) ? "Inputs at left    /    Click a cell to inspect" :
            fit(bill.fuel + " × " + ProcessBill.label(order.fuel) + "    /    " + seconds(order.heat) + " heat left"));
        String status = rule.paused ? "Paused in Fittings" : running && !order.host.equals(host.id) ? "Host changed. Stop to rebind."
            : running && !order.bill.equals(bill.signature) ? "Recipe changed. Stop to review."
            : running && order.repeat && !host.permitsRepeat() ? "Check machine access and sides."
            : !bill.error.isEmpty() ? bill.error : running ? "Working" : "Ready for one batch";
        view.text("#WorkStatus", fit(status));
    }

    private static String seconds(int ms) { return (ms % 1000 == 0 ? Integer.toString(ms / 1000) : Float.toString(ms / 1000f)) + "s"; }
}
