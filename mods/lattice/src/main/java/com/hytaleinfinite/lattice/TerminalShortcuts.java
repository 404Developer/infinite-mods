package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.concurrent.CompletableFuture;

/** Bind the opened page to a physical slot, leaving the selected hotbar item alone. */
enum TerminalShortcuts {
    WIRELESS("Wireless","wireless","wireless terminal"),
    CRAFTING("Crafting","crafting","wireless crafting terminal"),
    ITEMS("Items","items","portable item cell"),
    FLUIDS("Fluids","fluids","portable fluid cell");

    private final String action,command,label;

    TerminalShortcuts(String id,String command,String label) {
        action="Lattice_Open_"+id;
        this.command=command;
        this.label=label;
    }

    static void setup(JavaPlugin plugin) {
        plugin.getEventRegistry().registerGlobal(PlayerInputActionEvent.Started.class,event->{
            for (var shortcut:values()) {
                if (!shortcut.action.equals(event.getActionId())) continue;
                var player=event.getPlayerRefComponent();
                var ref=event.getPlayerRef();
                if (player==null || ref==null || !ref.isValid()) return;
                var world=ref.getStore().getExternalData().getWorld();
                world.execute(()->{
                    if (ref.equals(player.getReference())) shortcut.open(world,player);
                });
                return;
            }
        });
    }

    boolean matches(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return false;
        return switch (this) {
            case WIRELESS -> Handheld.wireless(stack);
            case CRAFTING -> stack.getItemId().equals("Lattice_Wireless_Crafting_Terminal");
            case ITEMS,FLUIDS -> Cell.portable(stack) && Cell.fluidCell(stack)==(this==FLUIDS);
        };
    }

    private void open(World world,PlayerRef player) {
        var ref=player.getReference();
        if (ref==null || !ref.isValid() || ref.getStore().getExternalData().getWorld()!=world) return;
        var store=ref.getStore();
        var body=store.getComponent(ref,Player.getComponentType());
        if (body==null) return;
        var current=body.getPageManager().getCustomPage();
        if (current!=null) {
            if (current instanceof Console console) console.toggle(this);
            else if (current instanceof RadioStandby standby) standby.toggle(this);
            return;
        }

        boolean found=false;
        for (var type:InventoryComponent.HOTBAR_STORAGE_BACKPACK) {
            var section=store.getComponent(ref,type);
            if (section==null || section.getInventory()==null) continue;
            var inventory=section.getInventory();
            int selected=section instanceof InventoryComponent.Hotbar bar ? bar.getActiveSlot() : -1;
            // Give a selected model priority, then try the rest in slot order.
            for (int i=-1;i<inventory.getCapacity();i++) {
                if (i>=0 && i==selected) continue;
                short slot=(short)(i<0 ? selected : i);
                if (slot<0 || slot>=inventory.getCapacity() || !matches(inventory.getItemStack(slot))) continue;
                found=true;
                var page=Handheld.open(player,inventory,slot,true);
                if (page==null) continue;
                body.getPageManager().openCustomPage(ref,store,page);
                return;
            }
        }
        player.sendMessage(Message.raw(!found ? "Carry a "+label+" first."
            : this==ITEMS || this==FLUIDS ? "Charge the "+label+" in a Charger."
            : "Check terminal charge, pairing, access and wireless coverage."));
    }

    static final class Open extends AbstractAsyncCommand {
        private final TerminalShortcuts target;

        Open() {
            this("open",WIRELESS);
            for (var shortcut:values()) addSubCommand(new Open(shortcut.command,shortcut));
        }

        private Open(String name,TerminalShortcuts target) {
            super(name,"Open a "+target.label+" from your inventory.");
            this.target=target;
            requireNoPermission();
        }

        @Override protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            var player=ctx.sender() instanceof PlayerRef p ? p : null;
            var world=player==null || player.getWorldUuid()==null ? null
                : Universe.get().getWorld(player.getWorldUuid());
            if (world==null) {
                LatticeCommand.tell(ctx,"Use this in game.");
                return CompletableFuture.completedFuture(null);
            }
            return CompletableFuture.runAsync(()->target.open(world,player),world);
        }
    }
}
