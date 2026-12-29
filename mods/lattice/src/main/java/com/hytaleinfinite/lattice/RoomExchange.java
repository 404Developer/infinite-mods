package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Exchanger;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Two world threads stage the same operation. Only a successful second
 * rendezvous authorizes either one to keep its writes. Neither thread ever
 * waits for chunk I/O, nor does it inspect the other world's live components. */
final class RoomExchange {
    private record Offer(SpatialContents contents,List<SpatialPassengers.Landing> passengers) {}
    private record Message(Offer offer,String error) {}
    private static final Message ACCEPT=new Message(null,null);
    private final Exchanger<Message> snapshot=new Exchanger<>(),vote=new Exchanger<>();
    private final World home,away;
    private final Device port;
    private final ItemStack input,output;
    private final SpatialField field,room;
    private final UUID actor;
    private final int requestedMode;
    private volatile boolean committed;

    RoomExchange(World home,World away,Device port,ItemStack input,ItemStack output,
                 SpatialField field,SpatialField room,UUID actor,int requestedMode) {
        this.requestedMode=requestedMode;
        this.home=home;
        this.away=away;
        this.port=port;
        this.input=input;
        this.output=output;
        this.field=field;
        this.room=room;
        this.actor=actor;
    }

    boolean committed() { return committed; }

    String run() {
        if (home==away) return local();
        home.execute(()->side(true));
        return side(false);
    }

    private static Offer copy(SpatialTransfer.Site site) throws IOException {
        var from=site.received;
        var to=new SpatialContents(from.states.length,true);
        System.arraycopy(from.states,0,to.states,0,from.states.length);
        to.fixed.or(from.fixed);
        to.fillers.putAll(from.fillers);
        to.members.putAll(from.members);
        to.drops.addAll(from.drops);
        for (var e:from.cargo.entrySet()) {
            int i=e.getKey();
            var block=BlockType.getAssetMap().getAsset(SpatialContents.type(from.states[i]));
            to.cargo.put(i,SpatialCargo.unpack(e.getValue().pack(),block));
        }
        return new Offer(to,site.passengers.landings());
    }

    private boolean converting() { return !SpatialPocket.bound(input) && SpatialTransfer.filled(input); }

    private SpatialTransfer.Site prepare(boolean origin) throws IOException {
        if (origin && (!port.attached() || !port.online() || !port.swapPending
                || port.bays().getItemStack((short)0)!=input || !field.equals(SpatialField.find(port))
                || port.mode!=requestedMode && !SpatialPocket.bound(input))) throw new IOException("Port changed");
        return new SpatialTransfer.Site(origin ? home : away,origin ? field : room,origin ? port : null,
            origin ? input : null,actor,true);
    }

    // Convert the old item payload and the home field in the same transaction.
    // The new room starts empty. Pinned field positions retain the previous
    // stored block on the room side, including complete multi-block groups.
    private SpatialContents packed(boolean origin,SpatialTransfer.Site site,Offer outgoing) throws IOException {
        if (!converting()) return null;
        if (!origin) {
            if (!site.received.drops.isEmpty() || !outgoing.passengers.isEmpty() || !site.received.fixed.isEmpty())
                throw new IOException("New room occupied");
            return null;
        }
        var prior=SpatialContents.read(input,field);
        if (!prior.fixed.isEmpty()) throw new IOException("Stored block disabled");
        outgoing.contents.retainPinned(prior);
        outgoing.contents.fixed.clear();
        return prior;
    }

    private String finish(SpatialTransfer.Site here,SpatialTransfer.Site there) {
        committed=true;
        here.commit();
        there.commit();
        here.passengers.depart(away,room);
        there.passengers.depart(home,field);
        return "Exchanged "+field.volume()+" live blocks";
    }

    // One world thread can own both sites when a port is built in a room.
    // It must never wait on an exchanger with itself.
    private String local() {
        try (var here=prepare(true); var there=prepare(false)) {
            var left=copy(here);
            var right=copy(there);
            var prior=packed(true,here,left);
            packed(false,there,right);
            SpatialPassengers.arrivals(home,field,actor,right.passengers);
            SpatialPassengers.arrivals(away,room,actor,left.passengers);
            here.stage(prior==null ? right.contents : prior,output);
            there.stage(left.contents,null);
            return finish(here,there);
        } catch (IOException | RuntimeException ex) {
            if (committed) return "Check passengers";
            return ex instanceof IOException && ex.getMessage()!=null ? ex.getMessage() : "Room transfer interrupted";
        }
    }

    private String side(boolean origin) {
        var local=origin ? field : room;
        var world=origin ? home : away;
        var phase=snapshot;
        // For a late or stopped world, expire the rendezvous without taking a
        // second vote. Each side leaves its own try-with-resources to undo.
        int timeout=local.volume()>65536 ? 2500 : 500;
        try {
            try (var site=prepare(origin)) {
                var outgoing=copy(site);
                var prior=packed(origin,site,outgoing);
                var other=phase.exchange(new Message(outgoing,null),timeout,TimeUnit.MILLISECONDS);
                if (other.error!=null) return other.error;
                phase=vote;
                SpatialPassengers.arrivals(world,local,actor,other.offer.passengers);
                site.stage(prior==null ? other.offer.contents : prior,origin ? output : null);
                var decision=phase.exchange(ACCEPT,timeout,TimeUnit.MILLISECONDS);
                if (decision.error!=null) return decision.error;
                committed=true;
                site.commit();
                site.passengers.depart(origin ? away : home,origin ? room : field);
                return "Exchanged "+field.volume()+" live blocks";
            }
        } catch (TimeoutException slow) {
            return "Room timed out";
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return "Room interrupted";
        } catch (IOException | RuntimeException ex) {
            if (committed) return "Check passengers";
            String reason=ex instanceof IOException && ex.getMessage()!=null ? ex.getMessage() : "Room transfer interrupted";
            try { phase.exchange(new Message(null,reason),timeout,TimeUnit.MILLISECONDS); }
            catch (TimeoutException ignored) { /* The other site has already left. */ }
            catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
            return reason;
        }
    }
}
