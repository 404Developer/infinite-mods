package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

/** One mailbox per linked grid. Listings are requested by a specific viewer.
 * Neither a player inventory nor a live block is sent to another world. */
final class LinkedProviders {
    private static final long SECOND=1_000_000_000L;
    private final ConcurrentLinkedQueue<Request> inbox=new ConcurrentLinkedQueue<>();

    record Entry(QuantumJobs owner,Object identity,String world,long pos,ProviderGroup group,String face,
                 boolean hidden,boolean named,long revision,ItemStack[] slots) {
        Entry updated(DriveSlots bank) {
            var contents=new ItemStack[slots.length];
            for (short i=0;i<contents.length;i++) contents[i]=bank.read(i);
            return new Entry(owner,identity,world,pos,group,face,hidden,named,bank.version(),contents);
        }
    }
    private record Edit(Entry provider,short slot,String action,String name,ItemStack pattern) {}
    private record Reply(List<Entry> entries,String message,DriveSlots grant) {
        Reply(String error) { this(List.of(),error,null); }
    }

    private static final class Request {
        final UUID actor;
        final QuantumJobs source;
        final ChannelGraph.Plan plan;
        final long sent=System.nanoTime();
        final Edit edit;
        volatile Reply reply;

        Request(Device terminal,UUID actor,Edit edit) {
            this.actor=actor;
            this.edit=edit;
            source=terminal.grid.orders;
            plan=terminal.grid.plan;
        }

        boolean expired() { return System.nanoTime()-sent>3*SECOND; }
        boolean connected(Grid owner) {
            return !expired() && owner.live() && plan.equals(owner.plan)
                && Interworld.boards(owner).stream().anyMatch(b->b.address()==source);
        }
    }

    void receive(Grid owner) {
        for (int i=0;i<16;i++) {
            var request=inbox.poll();
            if (request==null) break;
            if (request.expired()) continue;
            request.reply=serve(owner,request);
        }
    }

    private static Reply serve(Grid owner,Request request) {
        if (!request.connected(owner)) return new Reply("Link changed");
        var edit=request.edit;
        var entries=new ArrayList<Entry>();
        for (var d:owner.providers) {
            if (edit!=null && d.cells().identity!=edit.provider.identity) continue;
            if (!ProviderPanel.allowed(d,owner,request.actor)) continue;
            var bank=d.cells();
            if (edit==null) {
                var items=new ItemStack[d.bayCount()];
                for (short s=0;s<items.length;s++) items[s]=bank.read(s);
                entries.add(new Entry(owner.orders,bank.identity,owner.world.getName(),d.pos,ProviderGroup.discover(d),
                    ProviderRules.face(d),d.mode!=0,!d.address.isEmpty(),bank.version(),items));
                continue;
            }
            if (!request.connected(owner) || bank.version()!=edit.provider.revision
                || !edit.provider.group.equals(ProviderGroup.discover(d))
                || bank.read(edit.slot)!=edit.provider.slots[edit.slot]) return new Reply("Provider changed");
            if (edit.action.equals("Insert") || edit.action.equals("Take") || edit.action.equals("Copy") || edit.action.equals("Row")) {
                if (edit.action.equals("Insert") && !d.accepts(edit.pattern)) return new Reply("Select an encoded pattern");
                // The caller still has to claim this exact slot on its own
                // world thread. A removed cable or an intervening edit cancels it.
                return new Reply(List.of(),"",bank);
            }
            return new Reply(ProviderPanel.configure(d,edit.action,edit.name));
        }
        return edit==null ? new Reply(List.copyOf(entries),"",null) : new Reply("Provider unavailable");
    }

    /** Home-world state. The player can close the page while a request is
     * in flight. An abandoned inventory grant never moves a pattern. */
    static final class Client {
        private final Device terminal;
        private final PlayerRef player;
        private final UUID actor;
        private final HashMap<QuantumJobs,Feed> feeds=new HashMap<>();
        private Request pending;
        private ItemContainer inventory;
        private short index;
        private ItemStack held;

        Client(Device terminal,PlayerRef player) {
            this.terminal=terminal;
            this.player=player;
            this.actor=player.getUuid();
        }
        private boolean currentInventory() {
            var ref=player.getReference();
            if (ref==null || !ref.isValid()) return false;
            var storage=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType());
            var hotbar=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
            return storage!=null && storage.getInventory()==inventory || hotbar!=null && hotbar.getInventory()==inventory;
        }

        private static final class Feed {
            Request query;
            List<Entry> rows=List.of();
            long refresh;
        }

        private List<QuantumJobs> peers() {
            if (!terminal.online() || terminal.grid.links.isEmpty()) return List.of();
            return Interworld.boards(terminal.grid).stream().map(QuantumJobs.Board::address).distinct().toList();
        }

        boolean refresh() {
            var peers=peers();
            boolean changed=feeds.keySet().retainAll(peers);
            long now=System.nanoTime();
            for (var peer:peers) {
                var feed=feeds.computeIfAbsent(peer,k->new Feed());
                var q=feed.query;
                if (q!=null && (q.reply!=null || q.expired())) {
                    feed.query=null;
                    feed.rows=q.expired() || !q.plan.equals(terminal.grid.plan) ? List.of() : q.reply.entries;
                    changed=true;
                }
                if (feed.query==null && now-feed.refresh>=0) {
                    feed.refresh=now+SECOND;
                    feed.query=new Request(terminal,actor,null);
                    peer.providers.inbox.add(feed.query);
                }
            }
            return changed;
        }

        List<Entry> rows() {
            refresh();
            return feeds.values().stream().flatMap(f->f.rows.stream()).toList();
        }

        boolean current(Entry target,short slot) {
            var feed=feeds.get(target.owner);
            return feed!=null && peers().contains(target.owner) && feed.rows.stream().anyMatch(e->
                e.identity==target.identity && e.revision==target.revision && e.slots[slot]==target.slots[slot]);
        }

        String send(Entry target,short slot,String action,String name,ItemContainer from,short index) {
            if (pending!=null) return "Waiting for provider";
            if (!current(target,slot)) return "Provider changed";
            inventory=from;
            this.index=index;
            held=from==null ? null : from.getItemStack(index);
            pending=new Request(terminal,actor,new Edit(target,slot,action,name,held));
            target.owner.providers.inbox.add(pending);
            return "Waiting for provider";
        }

        boolean ready() { return pending!=null && (pending.reply!=null || pending.expired()); }

        String finish(ItemContainer pockets) {
            var request=pending;
            var edit=request.edit;
            var target=edit.provider;
            pending=null;
            // Request a new listing even if the operation was rejected.
            var feed=feeds.get(target.owner);
            if (feed!=null) { feed.query=null; feed.refresh=System.nanoTime(); }
            try {
                if (request.expired() || !terminal.online() || terminal.grid.orders!=request.source
                        || !terminal.grid.plan.equals(request.plan)) return "Link changed";
                var reply=request.reply;
                if (reply.grant==null) return reply.message;
                if (pockets==null) return "Terminal unavailable";
                if (inventory!=null && !currentInventory()) return "Inventory changed";
                var bank=reply.grant;
                synchronized (Interworld.class) {
                    if (!peers().contains(target.owner) || bank.identity!=target.identity
                            || !bank.acquire()) return "Provider unavailable";
                    try {
                        var item=bank.read(edit.slot);
                        if (item!=target.slots[edit.slot] || bank.version()!=target.revision) return "Provider changed";
                        if (edit.action.equals("Copy") && !Laboratory.creative(player,terminal.grid.world)) return "Creative only";
                        String result=edit.action.equals("Insert")
                            ? PatternMove.put(bank,edit.slot,item,inventory,index,held,true)
                            : inventory==null ? PatternMove.take(bank,edit.slot,target.slots,pockets,true,edit.action)
                            : PatternMove.take(bank,edit.slot,target.slots,new SlotPort(inventory,index),true,edit.action);
                        if (feed!=null && bank.version()!=target.revision) {
                            var next=target.updated(bank);
                            feed.rows=feed.rows.stream().map(e->e.identity==next.identity ? next : e).toList();
                        }
                        return result;
                    } finally { bank.release(); }
                }
            } finally { inventory=null; held=null; }
        }
    }
}
