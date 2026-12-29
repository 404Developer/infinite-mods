package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Predicate;

/** Six incoming and six finished cells. Physical fills never use a Void
 * Card's overflow. Creative disposal requires explicit confirmation. */
final class CellIO {
    private CellIO() {}
    static final int SLOTS=6;
    static final List<String> RELEASE=List.of("When done","When empty","When full");
    static final List<String> SIGNAL=List.of("Always","Signal high","Signal low","Pulse");

    /** Keep the two queues distinct. A cached pipe rechecks the local axis
     * after a rotation or a settings change. Unsided internal access sees both. */
    record Port(Device owner,Direction side) implements ItemPort {
        private record Input(long base) {}
        private boolean combined() { return !owner.sidedCells || side==null; }
        @Override public boolean canInsert() {
            return combined() || owner.grid!=null && owner.topFace().axis()==side.axis();
        }
        @Override public boolean canExtract() {
            return combined() || owner.grid!=null && owner.topFace().axis()!=side.axis();
        }
        @Override public Object storageKey(long base) {
            return !combined() && canInsert() ? new Input(base) : base;
        }
        @Override public boolean canInsertAll(List<ItemStack> stacks) {
            return canInsert() && stacks.stream().allMatch(owner::accepts) && ContainerPort.of(owner.bays()).canInsertAll(stacks);
        }
        @Override public int insert(ItemStack stack,boolean simulate) {
            if (!canInsert() || !owner.accepts(stack)) return 0;
            int moved=ContainerPort.of(owner.bays()).insert(stack,simulate);
            if (!simulate && moved>0) owner.changed();
            return moved;
        }
        @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean simulate) {
            if (!canExtract()) return null;
            var out=ContainerPort.of(owner.result()).extract(max,filter,simulate);
            if (!simulate && !ItemStack.isEmpty(out)) owner.changed();
            return out;
        }
    }

    static SimpleItemContainer expand(SimpleItemContainer old) {
        if (old!=null && old.getCapacity()>=SLOTS) return old;
        var next=new SimpleItemContainer((short)SLOTS);
        Containers.copy(old,next);
        return next;
    }

    private static short pack(SimpleItemContainer tray) {
        short free=0;
        for (short i=0;i<SLOTS;i++) {
            if (ItemStack.isEmpty(tray.getItemStack(i))) continue;
            if (i!=free && Containers.move(tray,i,tray,free,1)!=1) return SLOTS;
            free++;
        }
        return free;
    }

    static String summary(Device d) {
        return "Input "+Containers.stacks(d.bays()).size()+"/"+SLOTS+"   /   Finished "+Containers.stacks(d.result()).size()+"/"+SLOTS;
    }

    static String detail(Device d) {
        if (!d.online()) return d.networkStatus();
        if ("Waiting for room or stock".equals(d.status)) {
            if (d.mode==1 && d.access==1 || d.mode==0 && d.access==2) return "Try When done to release";
        }
        return d.status;
    }

    private static boolean enabled(Device d) {
        if (!d.has("Signal") || d.setting==0) return true;
        if (d.setting==3) return MachineSignals.take(d);
        if (!MachineSignals.sampled(d)) return false;
        boolean high=Machines.signal(d.grid.world,d.pos);
        if (high!=d.signalWasHigh) {
            d.signalWasHigh=high;
            d.changed();
        }
        return switch (d.setting) {
            case 1 -> high;
            case 2 -> !high;
            default -> false;
        };
    }

    /** Continuous work uses the 20 Hz clock. Poll less often when no
     * compatible stock can move. Signal pulses stay on their edge queue. */
    static void tick(Device d,int ticks) {
        if (MachineSignals.armed(d) || !d.online()) {
            d.transferDelay=d.transferPeriod=0;
            return;
        }
        var polling=LatticeSettings.portPolling();
        if (d.transferDelay<=0) d.transferDelay=polling.period(true);
        d.transferDelay-=ticks;
        while (d.transferDelay<=0) {
            boolean active=work(d,false);
            if (active && d.grid!=null) d.grid.publishReceipts();
            d.transferPeriod=polling.period(active);
            d.transferDelay+=d.transferPeriod;
            if (!d.online()) break;
        }
    }

    static void pulse(Device d) { work(d,true); }

    // Give a short real transfer time to run one animation cycle. Positive
    // means Unload and negative means Fill, even if the player changes mode.
    static String display(Device d) {
        if (!d.online()) {
            d.ioFlash=0;
            return com.hytaleinfinite.api.world.Blocks.DEFAULT_STATE;
        }
        if (d.ioFlash!=0) {
            int direction=Integer.signum(d.ioFlash);
            d.ioFlash-=direction;
            return direction>0 ? "Unload" : "Fill";
        }
        if (!d.bays().isEmpty()) return "Waiting";
        return d.result().isEmpty() ? "Online" : "Finished";
    }

    private static boolean work(Device d,boolean pulse) {
        if (!enabled(d)) { d.status="Waiting for signal"; return false; }
        var in=d.bays();
        if (in.isEmpty()) { d.status="Ready"; return false; }
        var out=d.result();
        int speed=1<<d.upgrades("Speed");
        var run=new Session(d,256*speed);
        boolean active=false;
        short index=0;
        for (int slot=0;slot<(pulse ? speed : SLOTS) && run.budget.available(true)>0;slot++) {
            if (index>=pack(in)) break;
            short next=pack(out);
            // Returning the cartridge and moving its contents have separate
            // requirements. Older ports pause before drawing any power.
            if (next>=SLOTS && !d.transferWhenFull) { d.status="Collect finished cells"; break; }
            var stack=in.getItemStack(index);
            var cell=Cell.read(stack);
            if (cell==null || cell.view) {
                d.status="Check input cell";
                if (!d.eject) break;
                index++;
                continue;
            }
            if (cell.creative) {
                // A Creative Cell has fixed types, even when no keys are set.
                // Only When done can release it. Never save a virtual balance.
                boolean unload=d.mode==0, configured=!cell.rules.keys.isEmpty();
                var approved=CreativeFill.active(d);
                boolean locked=!unload && configured && (approved==null || approved.slot()!=index);
                if (!locked && configured && run.virtual(cell,unload)) {
                    d.ioFlash=unload ? 4 : -4;
                    active=true;
                }
                if (locked || run.power.starved || d.access!=0 || run.budget.available(false)==0) {
                    d.status=locked ? "Review before deleting" : run.power.starved ? "Waiting for transfer power"
                        : !configured ? "Use When done to release" : unload ? "Creative supply" : "Voiding matches";
                    if (!d.eject || run.power.starved) break;
                    index++;
                    continue;
                }
            } else {
                boolean unload=d.mode==0;
                int before=run.budget.available(cell.liquid);
                if (before==0) break;
                while (run.budget.available(cell.liquid)>0 && !run.power.starved) {
                    int moved=unload ? run.empty(cell) : run.fill(cell);
                    if (moved==0) break;
                }
                int remaining=run.budget.available(cell.liquid);
                if (before!=remaining) {
                    in.setItemStackForSlot(index,cell.save(stack),false);
                    d.ioFlash=unload ? 4 : -4;
                    d.changed();
                    active=true;
                }
                boolean complete=unload ? cell.types()==0 : cell.full();
                boolean release=switch (d.access) {
                    case 1 -> cell.types()==0;
                    case 2 -> cell.full();
                    default -> complete || remaining>0 && !run.power.starved;
                };
                if (!release) {
                    d.status=run.power.starved ? "Waiting for transfer power"
                        : remaining==0 ? cell.usage() : "Waiting for room or stock";
                    if (!d.eject || run.power.starved) break;
                    // Skip only blocked inputs. Ejection compacts the next cell into this index.
                    index++;
                    continue;
                }
            }
            if (next>=SLOTS) {
                d.status="Collect finished cells";
                if (!d.eject) break;
                index++;
                continue;
            }
            if (Containers.move(in,index,out,next,1)!=1) break;
            pack(in);
            d.status="Cell ready";
            d.changed();
            active=true;
        }
        return active;
    }

    private static final class Session {
        private final Storage storage;
        private final TransferPower power;
        private final TransferBudget budget;

        Session(Device port,int operations) {
            power=new TransferPower(port);
            storage=port.grid.storage;
            budget=new TransferBudget(operations);
        }

        private int move(int available,boolean fluid,java.util.function.IntUnaryOperator action) {
            int moved=power.move(Math.min(available,budget.available(fluid)),fluid,action);
            budget.spend(moved,fluid);
            return moved;
        }

        private boolean virtual(Cell configured,boolean unload) {
            boolean worked=false;
            for (boolean fluid:new boolean[]{false,true}) {
                var virtual=configured.copy();
                virtual.supply(fluid);
                if (virtual.types()==0) continue;
                while (budget.available(fluid)>0 && !power.starved) {
                    if ((unload ? empty(virtual) : fill(virtual))==0) break;
                    worked=true;
                }
            }
            return worked;
        }

        int empty(Cell cell) {
            for (int i=0;i<cell.types();i++) {
                int moved;
                if (cell.liquid) {
                    String id=cell.fluid(i);
                    if (!IndexEntry.knownFluid(id)) continue;
                    int room=storage.transfer(id,Math.min(cell.count(i),budget.available(true)),true,true);
                    moved=move(room,true,n->storage.transfer(id,n,true,false));
                } else {
                    var stack=cell.item(i);
                    if (!IndexEntry.known(stack)) continue;
                    // Leave enough energy for a paid destination (e.g. a
                    // Formation Plane that can only place a single block).
                    int room=storage.fromCell(stack,Math.min(cell.count(i),budget.available(false)),true);
                    moved=move(room,false,n->storage.fromCell(stack,n,false));
                }
                if (moved>0) return cell.remove(i,moved);
                if (power.starved) break;
            }
            return 0;
        }

        int fill(Cell cell) {
            if (cell.full()) return 0;
            if (cell.liquid) {
                for (var e:storage.fluids().entrySet()) {
                    String id=e.getKey();
                    int room=cell.room(null,id,Math.clamp(e.getValue(),0,budget.available(true)));
                    if (room<=0) continue;
                    int taken=move(room,true,n->storage.transfer(id,n,false,false));
                    if (taken>0) return cell.add(null,id,taken);
                    if (power.starved) break;
                }
            } else for (var e:storage.contents()) {
                var sample=e.sample();
                if (!IndexEntry.known(sample)) continue;
                int room=cell.room(sample,null,Math.clamp(e.amount(),0,budget.available(false)));
                if (room<=0) continue;
                int taken=move(room,false,n->storage.reserve(sample,n));
                if (taken>0) return cell.add(sample,null,taken);
                if (power.starved) break;
            }
            return 0;
        }
    }
}
