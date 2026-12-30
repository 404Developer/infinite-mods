package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;

/** Per-viewer socket and previews. The first section owns the hardware until a fitted section joins it. */
final class TankControls {
    static final List<String> ACTIONS = List.of("TankNext","TankFit","TankUpgrade","TankPower",
        "TankFace","TankMode","TankBatch","TankRate","TankFilter","TankArm");
    private static final List<ServiceMode> MODES = List.of(ServiceMode.TANK_DRAIN, ServiceMode.TANK_REFILL, ServiceMode.TANK_BALANCE);
    private int socket, mode, level;
    private Direction face = Direction.WEST;
    private TankOrder shown, offer;
    private Cistern.Impact joining;
    private String action;
    private TankExperience account;
    private long expires;

    void cancel() {
        joining = null;
        offer = null;
        action = null;
        account = null;
    }

    private TankGear rack() {
        var owner = shown.body().owner();
        return owner.gear() != null ? owner.gear() : new TankGear(owner.spec().sockets());
    }

    void show(BlockScreen.View view, Carry carry, Cistern.Body body, ItemStack held) {
        shown = TankOrder.capture(body, held);
        if (!shown.equals(offer) || carry.world().getTick() > expires) cancel();
        var rack = rack();
        socket %= rack.width();
        var item = rack.get(socket);
        var kind = Fitting.type(item);
        var rule = kind == null ? null : FittingRule.read(item);
        boolean pump = kind == Fitting.PUMP;
        boolean xp = kind == Fitting.EXPERIENCE;
        boolean bin = kind == Fitting.DISPOSAL;
        boolean armed = rack.armed();
        int count = body.members().size();
        view.text("#TankNextText", "Socket  " + (socket+1) + " / " + rack.width() + "  ›");
        view.text("#TankFitText", kind == null ? "Fit held upgrade" : "Remove fitting");
        view.text("#TankUpgradeText", "TankUpgrade".equals(action) ? "Confirm upgrade" : "Upgrade bank");
        view.text("#TankPart", kind == null ? "Empty    /    Stack, Pump, XP Pump or Disposal"
            : Fitting.label(item,carry.player().getLanguage()) + (rule.paused ? "    /    Paused" : ""));
        String hint = "Higher tier    /    Hold one material kit per section.";
        if (pump) hint = "Pump connects at section " + (body.members().indexOf(body.owner())+1) + " from the bottom.";
        if (xp) hint = "Level " + level + "    /    " + ExperiencePump.balance(carry, level);
        if (bin) hint = "Arm for the current liquid only. Refit to clear.";
        if (body.excess()) hint = "Excess stored. Drain first or fit more capacity.";
        if (armed) hint = "Armed    /    Matching excess is destroyed.";
        if (joining!=null && !joining.changed().isEmpty()) {
            int n=joining.changed().size();
            hint = "Regroups "+n+" adjacent section"+(n==1 ? "" : "s")
                +(joining.banks()>1 ? ". Splits this bank." : ".");
        }
        view.text("#TankInfo",hint);
        view.text("#TankScope", "TankArm".equals(action) && xp ? account.summary() : "TankUpgrade".equals(action)
            ? "Pay " + count + " kit" + (count == 1 ? "" : "s") + " for " + StoreKind.TIERS.get(StoreKind.grade(held.getItemId())) + "?"
            : "TankArm".equals(action) ? "Permanently destroy overflow of " + FluidContainers.name(body.fluid()) + "?"
            : "A column shares one rack across up to five matching sections.");
        view.visible("#TankPower",kind != null);
        if (kind != null) view.text("#TankPowerText",rule.paused ? "Resume fitting" : "Pause fitting");
        for (var name : List.of("Face","Mode","Rate","Batch","Filter")) view.visible("#Tank"+name,pump || xp);
        view.visible("#TankArm",bin || xp);
        if (pump) {
            var pipe = rule.pipe;
            view.text("#TankFaceText","Side  " + face + "  ›");
            view.text("#TankModeText",pipe.mode(face) + "  ›");
            view.text("#TankRateText",pipe.period() + " ticks");
            view.text("#TankBatchText",pipe.limit(true) + " mB");
            view.text("#TankFilterText", ItemStack.isEmpty(pipe.sample(face)) ? "Filter by hand" : "Clear filter");
        } else if (xp) {
            view.text("#TankFaceText","Reset goal");
            view.text("#TankModeText",MODES.get(mode).title);
            view.text("#TankRateText","Level  −1");
            view.text("#TankBatchText","Level  +1");
            view.text("#TankFilterText","Level  +10");
            view.text("#TankArmText","TankArm".equals(action) ? "Confirm XP" : "Preview XP");
        } else if (bin) {
            view.text("#TankArmText",armed ? "Disarm loss" : "TankArm".equals(action) ? "Confirm loss" : "Arm overflow");
        }
    }

    String edit(Carry carry, String button) {
        var order = shown;
        var previous = joining;
        var xpOffer = account;
        boolean confirm = button.equals(action) && order != null && order.equals(offer)
            && carry != null && carry.world().getTick() <= expires;
        cancel();
        if (order == null || carry == null || carry.hand().get() != order.held() || !order.valid(carry,false))
            return "The bank or your hand changed. Refresh and try again.";
        var rack = rack();
        var item = rack.get(socket);
        var kind = Fitting.type(item);
        if (button.equals("TankNext")) {
            socket = (socket+1) % rack.width();
            return "";
        }
        if (button.equals("TankUpgrade")) {
            int grade = Refit.grade(order.held());
            if (grade <= order.body().owner().spec().tier() || order.held().getQuantity() < order.body().members().size()
                    || !Cargo.allowed(order.held())) return "Hold one higher-tier kit per section.";
            if (confirm) return order.upgrade(carry,previous);
            joining=order.preview(carry,grade);
            if (joining==null) return "Check access to every affected section and try again.";
            preview(carry,button);
            return "Check the new tier and cost before confirming.";
        }
        if (button.equals("TankFit")) {
            if (kind == null && ItemStack.isEmpty(order.held())) return "Hold a compatible fitting.";
            var next = kind == null ? rack.install(socket,order.held()) : rack.replace(socket,null);
            return order.equip(carry,next,kind == null,item);
        }
        if (kind == Fitting.EXPERIENCE && !button.equals("TankPower")) {
            switch (button) {
                case "TankFace" -> level = 0;
                case "TankMode" -> mode = (mode+1) % MODES.size();
                case "TankRate" -> level = Math.max(0,level-1);
                case "TankBatch" -> level = Math.min(999,level+1);
                case "TankFilter" -> level = Math.min(999,level+10);
                case "TankArm" -> {
                    var quote = TankExperience.quote(carry, order, MODES.get(mode), level);
                    if (quote == null) return "Check XP, tank, Adventure mode and goal.";
                    if (confirm) return quote.equals(xpOffer) && quote.pay(carry,order)
                        ? "XP transfer complete." : "XP quote changed. Check levels again.";
                    preview(carry,button);
                    account = quote;
                    return "Check the XP and liquid amounts above.";
                }
                default -> { return ""; }
            }
            return "";
        }
        if (kind == Fitting.PUMP && button.equals("TankFace")) {
            face = Direction.ALL[(face.ordinal()+1)%Direction.ALL.length];
            return "";
        }
        String liquid = order.body().fluid();
        if (kind == Fitting.DISPOSAL && button.equals("TankArm") && !rack.armed() && !confirm) {
            if (liquid.isEmpty() || FittingRule.read(item).paused || order.body().excess())
                return "Fill the tank, drain excess and resume the fitting.";
            preview(carry,button);
            return "Warning! Pipes and controllers will destroy matching excess.";
        }
        var next = rack.change(socket,button,face,liquid,order.held());
        return order.equip(carry,next,false,null);
    }

    private void preview(Carry carry, String button) {
        offer = shown;
        action = button;
        expires = carry.world().getTick() + 150;
    }
}
