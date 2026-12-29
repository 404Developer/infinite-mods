package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/** Each row is a specific provider, including empty and duplicate slots. Keep
 * the concrete block and stack seen by this player for every remote action. */
final class ProviderPanel {
    private static final List<String> FILTERS=List.of("Listed","Room","Empty","Used","All");
    static final List<String> ROWS=java.util.stream.IntStream.range(0,24).mapToObj(i->"Provider"+i).toList();
    static final List<String> GRIDS=java.util.stream.Stream.concat(java.util.stream.Stream.of("Index"),ROWS.stream()).toList();
    private record Row(Device device,LinkedProviders.Entry remote,ProviderGroup group,ItemStack[] slots,int used) {
        String name() { return group.name(); }
        long pos() { return remote==null ? device.pos : remote.pos(); }
        boolean hidden() { return remote==null ? device.mode!=0 : remote.hidden(); }
        boolean named() { return remote==null ? !device.address.isEmpty() : remote.named(); }
        String face() { return remote==null ? ProviderRules.face(device) : remote.face(); }
        Object id() { return remote==null ? device : remote.identity(); }
        String position() {
            long pos=pos();
            return (remote==null ? "" : remote.world()+"   /   ")+BlockPos.x(pos)+", "+BlockPos.y(pos)+", "+BlockPos.z(pos);
        }
        boolean current(int slot) { return slots[slot]==device.bays().getItemStack((short)slot); }
    }
    private final Device terminal;
    private final UUID actor;
    private List<Row> shown=List.of(),catalog=List.of();
    private final java.util.HashSet<Object> pinned=new java.util.HashSet<>();
    private Row selected;
    private short slot;
    private int filter,height=3,page,pages;
    private String name="";
    private boolean clearName,expanded;
    private int visibleRows() { return expanded ? ROWS.size() : height; }
    void expand(boolean value) {
        if (expanded==value) return;
        int position=page*visibleRows();
        if (selected!=null) position+=Math.max(0,shown.indexOf(selected));
        expanded=value;
        page=position/visibleRows();
    }
    private Grid rendered;

    private final LinkedProviders.Client linked;

    ProviderPanel(Device terminal,PlayerRef player) {
        this.terminal=terminal;
        this.actor=player.getUuid();
        linked=new LinkedProviders.Client(terminal,player);
        height=PanelTheme.options(actor).providerRows;
        filter=listing();
    }

    private int listing() { return Math.clamp(terminal.setting,0,FILTERS.size()-1); }

    boolean ready() { return linked.ready(); }
    String finish(ItemContainer pockets) { return linked.finish(pockets); }

    private boolean live(Device d) {
        return terminal.online() && allowed(d,terminal.grid,actor);
    }

    static boolean allowed(Device d,Grid owner,UUID actor) {
        if (!d.online() || d.grid!=owner || !d.attached()) return false;
        if (!MachinePermissions.registered()) return true;
        int x=BlockPos.x(d.pos), y=BlockPos.y(d.pos), z=BlockPos.z(d.pos);
        var world=d.grid.world;
        var target=Blocks.type(world,x,y,z);
        return target!=null && MachinePermissions.check(new MachinePermissions.Contact(world,actor,x,y,z,Direction.DOWN,
            MachinePermissions.Kind.USE,"Lattice_Pattern_Access_Terminal",target,ItemStack.EMPTY,""))
            !=MachinePermissions.Decision.DENY && d.grid==owner && d.online() && d.attached();
    }

    private List<Row> rows(TerminalSearch query,Function<ItemStack,String> label) {
        var rows=new ArrayList<Row>();
        if (!terminal.online()) return rows;
        query.begin();
        for (var d:terminal.grid.providers) {
            if (filter!=4 && d.mode!=0 || !live(d)) continue;
            var slots=new ItemStack[d.bayCount()];
            for (short i=0;i<slots.length;i++) slots[i]=d.bays().getItemStack(i);
            add(rows,d,null,ProviderGroup.discover(d),slots,query,label);
        }
        for (var e:linked.rows()) {
            if (filter!=4 && e.hidden()) continue;
            add(rows,null,e,e.group(),e.slots(),query,label);
        }
        rows.sort(Comparator.comparing(Row::name,String.CASE_INSENSITIVE_ORDER)
            .thenComparing(r->r.remote==null ? "" : r.remote.world()).thenComparingLong(Row::pos));
        return rows;
    }

    private void add(List<Row> rows,Device local,LinkedProviders.Entry remote,ProviderGroup group,ItemStack[] slots,
                     TerminalSearch query,Function<ItemStack,String> label) {
        String location=remote==null ? Long.toString(local.pos) : remote.world()+" "+remote.pos();
        boolean match=query.matches("Lattice_Pattern_Provider",group.name()+" "+group.details(),location);
        int used=0;
        for (var s:slots) {
            if (ItemStack.isEmpty(s)) continue;
            used++;
            if (match) continue;
            var r=Crafting.pattern(s);
            if (r==null) {
                match=new PatternIssue(s).matches(query);
                continue;
            }
            var output=Crafting.output(r);
            match=query.matches(output,label.apply(output),r.getId());
        }
        if (!match || filter==2 && used>0 || filter==3 && used==0) return;
        var id=remote==null ? local : remote.identity();
        if (filter==1) {
            if (used==slots.length && !pinned.contains(id)) return;
            pinned.add(id);
        }
        rows.add(new Row(local,remote,group,slots,used));
    }

    void input(String value) { name=value.strip(); }
    void first() { page=0; selected=null; }
    private boolean valid() {
        if (selected==null) return false;
        if (selected.remote!=null) return linked.current(selected.remote,slot);
        return live(selected.device) && selected.current(slot) && selected.group.equals(ProviderGroup.discover(selected.device));
    }

    String select(String grid,int index,boolean take,ItemContainer pockets) {
        int row=ROWS.indexOf(grid);
        if (row<0 || row>=shown.size() || index<0 || index>=shown.get(row).slots.length) return "";
        selected=shown.get(row);
        slot=(short)index;
        clearName=true;
        if (!valid()) { selected=null; return "Provider changed"; }
        return take ? take("Take",pockets) : "Slot "+(slot+1)+" selected";
    }

    String take(String action,ItemContainer pockets) { return take(action,pockets,(short)-1); }

    String take(String action,ItemContainer pockets,short destination) {
        if (!valid()) return "Select a current provider slot";
        if (!action.equals("Row") && ItemStack.isEmpty(selected.slots[slot])) return "No pattern in this slot";
        if (selected.remote!=null) return linked.send(selected.remote,slot,action,"",destination<0 ? null : pockets,destination);
        var d=selected.device;
        var bank=d.cells();
        if (!bank.acquire()) return "Provider busy";
        String result;
        try {
            result=destination<0 ? PatternMove.take(bank,slot,selected.slots,pockets,false,action)
                : PatternMove.take(bank,slot,selected.slots,new SlotPort(pockets,destination),false,action);
        }
        finally { bank.release(); }
        if (result.equals("Pattern returned") || result.startsWith("Returned ")) d.changed();
        return result;
    }

    String copy(String grid,int index,ItemContainer pockets) {
        int row=ROWS.indexOf(grid);
        if (row<0 || row>=shown.size() || index<0 || index>=shown.get(row).slots.length) return "";
        selected=shown.get(row);
        slot=(short)index;
        clearName=true;
        return take("Copy",pockets);
    }

    /** Restrict quick installation to the visible search and one compatible
     * provider group. Manual selection still supports shared assemblers. */
    String quick(ItemContainer from,short index) {
        var held=from.getItemStack(index);
        var recipe=Crafting.pattern(held);
        if (recipe==null || held.getQuantity()!=1) return "Select a single encoded pattern";
        boolean crafting=!Processing.external(recipe);
        ProviderGroup group=null;
        int position=-1;
        short target=-1;
        for (int i=0;i<catalog.size();i++) {
            var r=catalog.get(i);
            if (!r.group.accepts(crafting)) continue;
            if (group==null) group=r.group;
            else if (!group.equals(r.group)) return "Narrow the search to one group";
            if (position>=0) continue;
            for (short j=0;j<r.slots.length;j++) if (ItemStack.isEmpty(r.slots[j])) {
                target=j;
                position=i;
                break;
            }
        }
        if (group==null) return "Select a compatible provider slot";
        if (position<0) return "No room in this provider group";
        selected=catalog.get(position);
        page=position/visibleRows();
        slot=target;
        clearName=true;
        return insert(from,index);
    }

    String insert(ItemContainer from,short index) {
        if (!valid()) return "Select a current provider slot";
        var held=from.getItemStack(index);
        if (Crafting.pattern(held)==null) return "Select an encoded pattern";
        if (selected.remote!=null) return linked.send(selected.remote,slot,"Insert","",from,index);
        var d=selected.device;
        if (!d.accepts(held)) return "Select an encoded pattern";
        var bank=d.cells();
        if (!bank.acquire()) return "Provider busy";
        String result;
        try { result=PatternMove.put(bank,slot,selected.slots[slot],from,index,held,false); }
        finally { bank.release(); }
        if (result.equals("Patterns exchanged") || result.equals("Pattern installed")) d.changed();
        return result;
    }

    String click(String button,ItemContainer pockets,int direction) {
        switch (button) {
            case "Next" -> page=Math.min(pages-1,page+1);
            case "Previous" -> page=Math.max(0,page-1);
            case "Traffic" -> {
                var options=PanelTheme.options(actor);
                options.providerRows=Math.floorMod(height-1+direction,3)+1;
                try { PanelTheme.save(actor,PanelTheme.of(actor),options); }
                catch (RuntimeException error) { return "Unable to save row count"; }
                height=options.providerRows;
                first();
            }
            case "Sort" -> {
                if (listing()!=filter) return "Listing changed";
                terminal.setting=Math.floorMod(filter+direction,FILTERS.size());
                terminal.changed();
            }
            case "Action" -> { return take("Take",pockets); }
            case "ToolToggle" -> { return take("Row",pockets); }
            case "Mode","Face","Set","Reset" -> {
                if (!valid()) return "Select a current provider slot";
                if (button.equals("Reset") || button.equals("Set")) clearName=true;
                String action=button.equals("Face") && direction<0 ? "BackFace" : button;
                if (selected.remote!=null) return linked.send(selected.remote,slot,action,name,null,(short)0);
                return configure(selected.device,action,name);
            }
        }
        return "";
    }

    static String configure(Device d,String button,String name) {
        if (button.equals("Face") || button.equals("BackFace")) {
            if (d.host!=null) return "Mounted providers face outwards";
            ProviderRules.rotate(d,button.equals("BackFace") ? -1 : 1);
        }
        else if (button.equals("Mode")) d.mode=d.mode==0 ? 1 : 0;
        else {
            if (button.equals("Set") && (name.isEmpty() || name.length()>24 || name.chars().anyMatch(Character::isISOControl)))
                return "Enter 1 to 24 characters";
            d.address=button.equals("Reset") ? "" : name;
            ProviderName.save(d);
        }
        d.changed();
        return "Provider updated";
    }

    boolean stale() {
        if (filter!=listing() || linked.refresh()) return true;
        if (rendered!=terminal.grid) return true;
        for (var r:shown) {
            if (r.remote!=null) continue;
            if (!live(r.device) || !r.group.equals(ProviderGroup.discover(r.device)) || filter!=4 && r.device.mode!=0) return true;
            for (int i=0;i<r.slots.length;i++) if (!r.current(i)) return true;
        }
        return false;
    }

    static void visible(BlockScreen.View v,boolean active) {
        v.visible("#Index",!active);
        if (!active) {
            v.visible("#ProviderName",false);
            for (var grid:ROWS) { v.visible("#"+grid,false); v.visible("#"+grid+"Title",false); }
        }
    }

    void show(BlockScreen.View v,TerminalSearch query,Function<ItemStack,String> label,String reply) {
        if (filter!=listing()) {
            filter=listing();
            pinned.clear();
            first();
        }
        var all=rows(query,label);
        catalog=all;
        rendered=terminal.grid;
        int count=visibleRows();
        pages=Math.max(1,Math.ceilDiv(all.size(),count));
        page=Math.clamp(page,0,pages-1);
        shown=List.copyOf(all.subList(page*count,Math.min(all.size(),(page+1)*count)));
        var previous=selected;
        selected=null;
        for (int i=0;i<ROWS.size();i++) {
            var id="#"+ROWS.get(i);
            v.visible("#ProviderBand"+i,i<shown.size());
            v.visible(id,i<shown.size());
            v.visible(id+"Title",i<shown.size());
            if (i>=shown.size()) continue;
            var row=shown.get(i);
            if (previous!=null && previous.id()==row.id()) selected=row;
            v.text(id+"Title",(row==selected ? "> " : "")+row.name()+"   /   "+row.position()+"   /   "+row.used+" of 9");
            var icons=new ArrayList<ItemStack>();
            for (var s:row.slots) icons.add(Crafting.patternIcon(s));
            v.slots(id,icons);
        }
        boolean active=selected!=null;
        var held=active ? selected.slots[slot] : null;
        var r=Crafting.pattern(held);
        var missing=r==null && !ItemStack.isEmpty(held) ? new PatternIssue(held) : null;
        v.text("#SourceText","Providers");
        v.text("#SortText",FILTERS.get(filter));
        v.text("#Page",query.limited() ? "Narrow the search" : all.size()+" providers    /    Page "+(page+1)+" of "+pages);
        v.visible("#Cable",terminal.host!=null);
        v.visible("#Traffic",!expanded);
        v.text("#TrafficText","Rows per page   /   "+height);
        v.visible("#Focus",true);
        var sample=missing!=null ? missing.icon() : r!=null ? Crafting.output(r) : held;
        v.slots("#Focus",List.of(active ? selected.group.focus(sample) : new ItemStack("Lattice_Pattern_Provider")));
        v.text("#BayTitle",active ? "PROVIDER    /    SLOT "+(slot+1) : "CHOOSE A PROVIDER SLOT");
        v.text("#Summary",active ? selected.name() : "Click an empty slot to install");
        v.text("#Detail",active ? selected.position() : "Right-click a pattern to take it");
        v.visible("#SlotsText",false);
        v.visible("#ProviderName",active);
        v.visible("#Set",active);
        if (clearName) { v.inputValue("#ProviderName",""); name=""; clearName=false; }
        v.text("#Selection",r!=null ? label.apply(Crafting.output(r)) : active ? ItemStack.isEmpty(held) ? "Empty slot" : "Unknown recipe" : "");
        v.text("#Cost",missing!=null ? missing.key() : active ? "Right-click inventory to quick install" : "");
        v.text("#CostMore",missing!=null ? missing.detail() : active ? selected.group.summary() : "");
        v.visible("#Mode",active);
        v.text("#ModeText",active && selected.hidden() ? "Hidden" : "Listed");
        v.visible("#Face",active);
        v.text("#FaceText",active ? selected.face() : "");
        v.visible("#ToolToggle",active && selected.used>0);
        v.text("#ToolText","Take row");
        v.visible("#Action",!ItemStack.isEmpty(held));
        v.text("#ActionText","Take pattern");
        v.visible("#Reset",active && selected.named());
        v.text("#ResetText","Clear provider name");
        v.text("#Hint",active && ItemStack.isEmpty(held) ? "Click a pattern in your inventory" : active ? "Click a carried pattern to swap" : "Right-click a pattern to quick install");
        v.text("#Reply",reply);
    }
}
