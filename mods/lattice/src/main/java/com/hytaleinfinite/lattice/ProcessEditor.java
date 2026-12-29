package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

/** A working copy of the terminal samples, never physical inventory. All samples come from
 * server-owned player slots or from a real, decoded pattern. */
final class ProcessEditor {
    private final Device terminal;
    private static final int WIDTH=9;
    final PatternTray tray;
    private final ItemStack[] inputs=new ItemStack[ProcessSheet.INPUTS],outputs=new ItemStack[ProcessSheet.OUTPUTS];
    private final ItemStack[][] alternatives=new ItemStack[ProcessSheet.INPUTS][InputOptions.LIMIT];
    private boolean output,liquid,options,fillCount;
    private int column,inputPage,outputPage;
    private String number="";

    ProcessEditor(Device terminal) { this.terminal=terminal; tray=new PatternTray(terminal); }
    private int page() { return output ? outputPage : inputPage; }
    private int index() { return page()*WIDTH+column; }
    private void turn(int delta) {
        int next=Math.floorMod(page()+delta,line().length/WIDTH);
        if (output) outputPage=next;
        else inputPage=next;
    }
    private ItemStack[] line() { return output ? outputs : inputs; }
    private ItemStack selected() { return line()[index()]; }
    private static boolean empty(ItemStack[] row) { return Arrays.stream(row).allMatch(s->ItemStack.isEmpty(s)); }
    private static List<ItemStack> icons(ItemStack[] row,int page) {
        return Arrays.stream(row,page*WIDTH,(page+1)*WIDTH).map(s->ItemStack.isEmpty(s) ? ItemStack.EMPTY : s).toList();
    }

    void count(String value) { number=value.length()<=Quantity.LENGTH ? value.strip() : ""; }
    String place(String grid,int slot,ItemStack held,boolean one) {
        if (options && grid.equals("Targets")) return "Choose an alternative below";
        choose(grid,slot,false);
        return sample(held,one,options ? slot : -1);
    }

    String sample(ItemStack held,boolean one) { return sample(held,one,-1); }

    private String sample(ItemStack held,boolean one,int target) {
        if (terminal.accepts(held)) return "Use a blank or pattern in the input bay";
        if (options) {
            var base=selected();
            if (ItemStack.isEmpty(base)) return "Select an input first";
            if (!ProcessSheet.sample(held) || FluidParcel.parcel(held)) return "Choose an item";
            if (base.isStackableWith(held)) return "Already the main sample";
            if (FluidParcel.parcel(base) && InputOptions.volume(base,held)==0)
                return "Use whole containers of this fluid";
            var row=alternatives[index()];
            for (var other:row) if (!ItemStack.isEmpty(other) && other.isStackableWith(held)) return "Already accepted";
            for (int i=0;i<row.length;i++) if ((target<0 || target==i) && ItemStack.isEmpty(row[i])) {
                row[i]=held.withQuantity(1);
                return "Alternative added";
            }
            return "Nine alternatives per input";
        }
        if (liquid || one) {
            var container=com.hytaleinfinite.api.fluid.LiquidMeasure.drain(held);
            if (container!=null && container.amount()>0 && container.amount()<=FluidParcel.LIMIT
                    && com.hytaleinfinite.api.fluid.FluidContainers.supported(container.liquid())) {
                if (!output) Arrays.fill(alternatives[index()],null);
                line()[index()]=FluidParcel.measure(container.liquid(),liquid && one ? 1 : container.amount());
                return "Fluid sample recorded";
            }
            if (liquid) return "Choose a filled container";
        }
        if (FluidParcel.parcel(held) || !ProcessSheet.sample(held)) return "Unsupported sample";
        if (!output && (ItemStack.isEmpty(selected()) || !held.isStackableWith(selected()))) Arrays.fill(alternatives[index()],null);
        line()[index()]=one ? held.withQuantity(1) : held;
        return "Sample recorded";
    }
    String pick(String grid,int slot) {
        if (slot<0 || slot>=WIDTH) return "";
        if (options && grid.equals("OnHand")) return "Set the main input count";
        options=false;
        choose(grid,slot,false);
        var stack=selected();
        number=ItemStack.isEmpty(stack) ? "" : Integer.toString(stack.getQuantity());
        fillCount=true;
        return number.isEmpty() ? "Select an inventory sample" : FluidParcel.parcel(stack)
            ? "Enter millibuckets and choose Set" : "Enter a count and choose Set";
    }

    String choose(String grid,int slot,boolean remove) {
        if (slot<0 || slot>=WIDTH || !grid.equals("Targets") && !grid.equals("OnHand")) return "";
        if (options && grid.equals("OnHand")) {
            if (remove) alternatives[index()][slot]=null;
            return remove ? "" : "Right-click to remove";
        }
        column=slot;
        output=grid.equals("OnHand");
        var stack=selected();
        if (remove && !options && !ItemStack.isEmpty(stack)) {
            if (stack.getQuantity()>1) return adjust(-1);
            line()[index()]=null;
        }
        if (!output && ItemStack.isEmpty(selected())) Arrays.fill(alternatives[index()],null);
        return "";
    }
    private String adjust(int delta) {
        var current=selected();
        if (ItemStack.isEmpty(current)) return "Pick an inventory sample";
        long size;
        try { size=delta==0 ? Quantity.parse(number) : (long)current.getQuantity()+delta; }
        catch (NumberFormatException invalid) { return Quantity.INVALID; }
        int max=ProcessSheet.limit(current);
        if (size<1 || size>max) return "Use 1 to "+max+" in one slot";
        var next=current.withQuantity((int)size);
        if (!output && FluidParcel.parcel(next))
            for (var full:alternatives[index()]) if (!ItemStack.isEmpty(full) && InputOptions.volume(next,full)==0)
                return "Clear alternatives or use whole fills";
        line()[index()]=next;
        return "";
    }
    private void reset() {
        Arrays.fill(inputs,null);
        Arrays.fill(outputs,null);
        for (var row:alternatives) Arrays.fill(row,null);
        options=false;
        column=inputPage=outputPage=0;
        output=false;
    }
    private List<ItemStack[]> rows() {
        var rows=new java.util.ArrayList<ItemStack[]>(alternatives.length+2);
        rows.add(inputs);
        rows.add(outputs);
        rows.addAll(Arrays.asList(alternatives));
        return rows;
    }
    void save(EncodingDraft design) { design.collect(rows()); }
    void restore(EncodingDraft design) { design.restore(rows()); }

    void load(ProcessSheet pattern) {
        reset();
        pattern.populate(inputs,outputs,alternatives);
    }
    private boolean multipleProducts() {
        return Arrays.stream(outputs).filter(s->!ItemStack.isEmpty(s)).limit(2).count()==2;
    }
    private String cycleProducts() {
        if (!multipleProducts()) return "Choose two or more outputs";
        int first=-1,last=-1;
        ItemStack original=null;
        for (int i=0;i<outputs.length;i++) {
            if (ItemStack.isEmpty(outputs[i])) continue;
            if (first<0) {
                first=i;
                original=outputs[i];
            } else outputs[last]=outputs[i];
            last=i;
        }
        outputs[last]=original;
        options=false;
        output=true;
        outputPage=first/WIDTH;
        column=first%WIDTH;
        return "Primary output changed";
    }
    String click(String button) {
        switch (button) {
            case "Erase" -> {
                if (tray.stale()) return "Pattern changed. Read it again";
                return tray.erase() ? "Blank pattern returned" : "Insert a pattern and check power";
            }
            case "Pace" -> { return cycleProducts(); }
            case "Previous" -> turn(-1);
            case "Next" -> turn(1);
            case "Minus" -> { return adjust(-1); }
            case "Plus" -> { return adjust(1); }
            case "Set" -> { return adjust(0); }
            case "ToolToggle" -> {
                options=!options;
                output=liquid=false;
            }
            case "Mode" -> { options=false; output=!output; }
            case "Traffic" -> liquid=!liquid;
            case "Reset" -> {
                if (!output) Arrays.fill(alternatives[index()],null);
                if (!options) line()[index()]=null;
            }
            case "Sort" -> reset();
            case "Action" -> {
                if (empty(inputs) || empty(outputs)) return "Set both inputs and outputs";
                if (tray.stale()) return "Pattern changed. Read it again";
                return tray.write(ProcessSheet.encode(inputs,outputs,alternatives))
                    ? "Process encoded" : "Check power, samples and pattern";
            }
        }
        return "";
    }

    static void visible(BlockScreen.View v,boolean active,boolean drafting) {
        for (var id:List.of("Targets","OnHand","StockCaption","StockLabel","ProcessCount"))
            v.visible("#"+id,active);
        for (var id:List.of("Samples","Example","SampleCaption")) v.visible("#"+id,drafting);
        v.visible("#StockHeader",active || drafting);
        if (!active) v.visible("#Erase",false);
        v.visible("#Index",!active && !drafting);
        v.visible("#Search",!active && !drafting);
    }

    void show(BlockScreen.View v,String reply,Function<ItemStack,String> label) {
        var current=selected();
        String where=(output ? "Output " : "Input ")+(index()+1);
        v.text("#SourceText","Custom");
        v.text("#SortText","Clear");
        v.text("#StockHeader","CUSTOM MACHINE PROCESS");
        v.text("#StockCaption","INPUTS    /    ROW "+(inputPage+1)+" OF "+inputs.length/WIDTH);
        v.text("#StockLabel",options ? "ALTERNATIVES    /    INPUT "+(index()+1)+"    /    RIGHT-CLICK TO REMOVE" : "OUTPUTS    /    ROW "+(outputPage+1)+" OF "+outputs.length/WIDTH+"    /    FIRST IS MAIN");
        v.slots("#Targets",icons(inputs,inputPage));
        v.slots("#OnHand",options ? icons(alternatives[index()],0) : icons(outputs,outputPage));
        v.text("#Page",where+" of "+line().length+(options ? "   /   choose input above" : "   /   right-click subtracts one"));
        v.visible("#Cable",terminal.host!=null);
        v.visible("#Pace",multipleProducts());
        v.text("#PaceText","Cycle main");
        v.visible("#ToolToggle",true);
        v.text("#ToolText",options ? "Done" : "Options");
        v.visible("#Traffic",!options);
        v.text("#TrafficText",liquid ? "Sample fluid" : "Sample item");
        v.visible("#Bay0",true);
        v.visible("#Output",true);
        v.text("#BayTitle","BLANKS    /    VIEW CELLS");
        v.text("#Summary","Result and sample count");
        v.text("#Detail","Only real deliveries finish a job");
        v.visible("#SlotsText",false);
        v.visible("#Amount",false);
        v.visible("#Set",true);
        v.text("#Selection",ItemStack.isEmpty(current) ? where : where+"   /   "+label.apply(current));
        v.text("#Cost",options ? "Ctrl-click to add choices" : liquid ? "Ctrl-click a filled container" : "Ctrl-click for a stack sample");
        v.text("#CostMore",options ? FluidParcel.parcel(current) ? "Filled first, then stored mB" : "Any mix pays the input count" : !output && !empty(alternatives[index()])
            ? "Substitutes enabled" : liquid ? "Right-click for 1 mB" : "Right-click for one or its liquid");
        v.visible("#Mode",true);
        v.text("#ModeText",output ? "Outputs" : "Inputs");
        v.visible("#Erase",tray.current()!=null && !tray.stale());
        v.visible("#Face",true);
        v.text("#FaceText","Read pattern");
        v.visible("#Minus",true);
        v.visible("#Plus",true);
        v.text("#Value",ItemStack.isEmpty(current) ? "Empty" : current.getQuantity()+(FluidParcel.parcel(current) ? " mB per batch" : " per batch"));
        v.visible("#Action",true);
        v.text("#ActionText","Encode process");
        v.visible("#Reset",true);
        v.text("#ResetText",options ? "Clear alternatives" : "Clear selected sample");
        if (fillCount) {
            v.inputValue("#ProcessCount",number);
            fillCount=false;
        }
        v.text("#Hint",options ? "Arrows page the selected row" : "Middle-click for exact count");
        v.text("#Reply",reply);
    }
}
