package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.world.Direction;
import java.util.UUID;

/** A tank or cell lives on its installed fitting. A new mounting gets a new coupling identity. */
final class PackUnit {
    static final BuilderCodec<PackUnit> CODEC = BuilderCodec.builder(PackUnit.class, PackUnit::new)
        .append(new KeyedCodec<>("Id", Codec.UUID_STRING), (u,v) -> u.id = v, u -> u.id).add()
        .append(new KeyedCodec<>("Kind", Codec.STRING), (u,v) -> u.kind = v, u -> u.kind).add()
        .append(new KeyedCodec<>("Stored", Codec.LONG), (u,v) -> u.stored = v, u -> u.stored).add()
        .append(new KeyedCodec<>("Liquid", Codec.STRING), (u,v) -> u.liquid = v, u -> u.liquid).add()
        .append(new KeyedCodec<>("Side", Codec.INTEGER), (u,v) -> u.side = v, u -> u.side).add()
        .append(new KeyedCodec<>("Flow", Codec.INTEGER), (u,v) -> u.flow = v, u -> u.flow).add()
        .append(new KeyedCodec<>("Automatic", Codec.BOOLEAN), (u,v) -> u.automatic = v, u -> u.automatic).add()
        .append(new KeyedCodec<>("ServiceSlot", Codec.INTEGER), (u,v) -> u.slot = v, u -> u.slot == 0 ? null : u.slot).add()
        .build();

    UUID id = UUID.randomUUID();
    private String kind = "";
    long stored;
    String liquid = "";
    int side = -1, flow, slot;
    boolean automatic;

    static boolean role(Fitting type) { return type == Fitting.CELL || type == Fitting.TANK; }
    static int cost(Fitting type) { return role(type) ? 9 : 0; }
    static int cost(ItemStack item) {
        var kind = Fitting.type(item);
        return kind == Fitting.CARRIER ? (kind.advanced(item) ? 18 : 9) : cost(kind);
    }

    static int space(SimpleItemContainer tray) {
        int used = 0;
        for (short i = 0; i < tray.getCapacity(); i++) used += cost(tray.getItemStack(i));
        return used;
    }

    @SuppressWarnings("deprecation")
    static ItemStack mount(ItemStack fitting) {
        var type = Fitting.type(fitting);
        // Only a newly installed, unconfigured Advanced Pump starts with hand intake.
        // Existing sockets and saved side settings keep their exact previous behaviour.
        if (type == Fitting.PUMP && type.advanced(fitting)
                && (fitting.getMetadata() == null || !fitting.getMetadata().containsKey(FittingRule.KEY))) {
            var rule = FittingRule.read(FittingProviders.mount(fitting));
            if (rule == null) return null;
            rule.pipe.hand = 1;
            return rule.write(fitting);
        }
        if (!role(type)) return FittingProviders.mount(fitting);
        var rule = FittingRule.read(fitting);
        if (rule == null || rule.unit != null && rule.unit.stored != 0) return null;
        if (rule.unit == null) rule.unit = new PackUnit();
        rule.unit.kind = fitting.getItemId();
        rule.unit.id = UUID.randomUUID();
        rule.unit.slot = 0;
        rule.unit.automatic = false;
        return rule.write(fitting);
    }

    static PackUnit of(Pack bag, Fitting role) {
        if (bag == null || !role(role)) return null;
        var rule = role.active(bag.sockets());
        return rule == null ? null : rule.unit;
    }

    boolean tank() { return Fitting.ITEMS.get(kind) == Fitting.TANK; }
    boolean advanced() { return kind.equals(Fitting.ITEMS.get(kind).upgrade); }
    int capacity() { return tank() ? advanced() ? 32_000 : 8_000 : advanced() ? 500_000 : 100_000; }
    int rate() { return advanced() ? 4096 : 1024; }
    boolean allows(Direction face) { return face == null || side == -1 || side == face.ordinal(); }
    boolean input() { return flow == 0 || flow == 1; }
    boolean output() { return flow == 0 || flow == 2; }

    static boolean fluid(String id) {
        return id != null && !id.isBlank() && id.length() <= 160 && id.codePoints().noneMatch(Character::isISOControl);
    }

    boolean valid(ItemStack item) {
        return item.getItemId().equals(kind) && role(Fitting.type(item)) && id != null && side >= -1 && slot >= 0 && slot < Short.MAX_VALUE
            && side < Direction.ALL.length && flow >= 0 && flow <= 3 && stored >= 0 && stored <= capacity()
            && (tank() && stored > 0 ? fluid(liquid) : liquid.isEmpty());
    }

    boolean save(Pack pack) {
        var type = Fitting.ITEMS.get(kind);
        short slot = type.index(pack.sockets());
        if (slot < 0) return false;
        var module = pack.sockets().getItemStack(slot);
        var rule = FittingRule.read(module);
        if (!valid(module) || rule == null || rule.unit == null || !id.equals(rule.unit.id)) return false;
        rule.unit = this;
        return pack.configure(slot, rule);
    }

    String amount() {
        return (tank() && !liquid.isEmpty() ? liquid + "   " : "") + stored + " / " + capacity() + (tank() ? " mB" : " E");
    }

    String face() { return side == -1 ? "All faces" : Direction.ALL[side].name(); }
    String mode() { return switch (flow) { case 1 -> "Input"; case 2 -> "Output"; case 3 -> "Off"; default -> "Both"; }; }

    /** Either lookup and the writer can call another mod. A rejected charge must
     * leave this slot alone and let the remaining packs continue their pulse. */
    private ItemStack charge(ItemStack item) {
        long policy = FittingProviders.revision();
        try {
            var target = Rechargeable.find(item);
            if (target == null) return null;
            long supplied = target.accepts(Math.min(rate(), stored));
            if (supplied == 0) return null;
            var next = target.add(supplied);
            // A partner may select a different native model for each charge band.
            if (!Cargo.allowed(next) || next.getQuantity() != 1) return null;
            var credited = Rechargeable.find(next);
            if (credited == null || credited.capacity() != target.capacity() || credited.stored() != target.stored() + supplied
                    || policy != FittingProviders.revision()) return null;
            stored -= supplied;
            return next;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** The container and its contents change in the same detached pack edit. */
    ItemStack service(ItemStack item, boolean auto) {
        if (!Cargo.allowed(item) || item.getQuantity() != 1) return null;
        if (!tank()) return charge(item);
        long policy = FittingProviders.revision();
        var from = LiquidMeasure.drain(item);
        if (policy != FittingProviders.revision()) return null;
        if (from != null && (!auto || flow == 1)) {
            if (!fluid(from.liquid()) || !liquid.isEmpty() && !liquid.equals(from.liquid())
                    || from.amount() > capacity() - stored || !Cargo.allowed(from.result())) return null;
            liquid = from.liquid();
            stored += from.amount();
            return from.result();
        }
        if (auto && flow != 2) return null;
        var to = LiquidMeasure.fill(item, liquid);
        if (to == null || to.amount() > stored || !Cargo.allowed(to.result()) || policy != FittingProviders.revision()) return null;
        stored -= to.amount();
        if (stored == 0) liquid = "";
        return to.result();
    }

    boolean service(Pack pack, short index, boolean auto) {
        if (index < 0 || index >= pack.items().getCapacity() || pack.protectedSlot(index)) return false;
        var stack = pack.items().getItemStack(index);
        if (ItemStack.isEmpty(stack) || pack.units(index) != 1 || auto && (flow == 3 || !pack.output(stack))) return false;
        var next = service(stack, auto);
        if (next == null || auto && !pack.input(next) || !save(pack)) return false;
        pack.items().setItemStackForSlot(index, next, false);
        return true;
    }

    /** Resolve the provider before paying, then take the one original item out of circulation.
     * A listener may change the pack, revoke access or refill the source slot at either write. */
    boolean direct(Carry carry, ReturnTrip.Slot owner, ItemStack shell, Pack bag,
                   ReturnTrip.Slot source, ItemStack item, java.util.function.BooleanSupplier current) {
        if (owner.equals(source) || source.get() != item || owner.get() != shell) return false;
        long policy = FittingProviders.revision();
        var next = service(item, false);
        if (next == null || !save(bag)) return false;
        var changed = bag.write(shell);
        if (changed == null || !current.getAsBoolean() || owner.get() != shell || source.get() != item
                || !source.container().removeItemStackFromSlot(source.index(), item, 1, true, true).succeeded()) return false;
        boolean paid = current.getAsBoolean() && policy == FittingProviders.revision() && owner.replace(shell, changed);
        var returned = paid ? next : item;
        if (!ItemStack.isEmpty(source.get())
                || !source.container().addItemStackToSlot(source.index(), returned, true, true).succeeded()) carry.recover(returned);
        return paid;
    }
}
