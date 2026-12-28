package com.hytaleinfinite.glyph;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.*;

/** Read and bind loose sheets in hotbar order. A sealed journal is read-only. */
final class Prints {
    static final KeyedCodec<String[]> PAGES=new KeyedCodec<>("GlyphPages",Codec.STRING_ARRAY);
    static final KeyedCodec<String[]> INKS=new KeyedCodec<>("GlyphPageInks",Codec.STRING_ARRAY);
    static final String[] NAMES={"White","Orange","Magenta","Light blue","Yellow","Lime","Pink","Grey",
        "Light grey","Cyan","Purple","Blue","Brown","Green","Red","Black"};
    // Darken each pigment against the reader's pale parchment.
    private static final String[] COLOURS={"#847767","#b5530b","#aa378e","#2c759f","#967008","#568312","#bb475f","#554e50",
        "#776963","#027579","#7b4299","#354daa","#834721","#286737","#b52f28","#382a2c"};
    static final int LIMIT=16;
    private final Handheld.Handle hand;
    private String[] pages;
    private String[] tones;
    private final Letters letters=new Letters();
    private int index;
    private String status="";
    private ItemStack offered;

    Prints(Handheld.Handle hand) {
        this.hand=hand;
        pages=pages(hand.stack);
        if (pages.length==0) pages=new String[]{"Untitled\nBlank page"};
        tones=inks(hand.stack,pages.length);
    }

    static String[] inks(ItemStack stack,int size) {
        String[] stored=stack.getFromMetadataOrNull(INKS);
        String[] result=new String[size];
        Arrays.fill(result,"");
        if (stored!=null && stored.length==size) for (int i=0;i<size;i++)
            if (stored[i]!=null) result[i]=Machine.clipped(stored[i],25*21);
        return result;
    }

    static ItemStack withInks(ItemStack item,String[] tones) {
        for (String tone:tones) if (!tone.isEmpty()) return item.withMetadata(INKS,tones);
        return item;
    }

    static boolean readable(String id) {
        return "Glyph_Print".equals(id) || "Glyph_Folio".equals(id) || "Glyph_Journal".equals(id);
    }

    static String[] pages(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || !readable(stack.getItemId())) return new String[0];
        if (stack.getItemId().equals("Glyph_Print")) {
            String page=stack.getFromMetadataOrNull(Drive.PAGE);
            return page==null?new String[0]:new String[]{page};
        }
        String[] contents=stack.getFromMetadataOrNull(PAGES);
        return contents==null || contents.length>LIMIT?new String[0]:contents;
    }

    static String title(String page) {
        int end=page.indexOf('\n');
        String text=end<0?page:page.substring(0,end);
        return text.isBlank()?"Untitled":Machine.clipped(text,32);
    }

    private short next() { return (short)((hand.slot+1)%hand.bar.getCapacity()); }
    private boolean bound() { return hand.stack.getItemId().equals("Glyph_Journal"); }
    private short material(boolean leather) {
        for (short i=0;i<hand.bar.getCapacity();i++) {
            ItemStack s=hand.bar.getItemStack(i);
            if (!ItemStack.isEmpty(s) && (leather?s.getItemId().startsWith("Ingredient_Leather_"):
                    s.getItemId().equals("Ingredient_Fibre"))) return i;
        }
        return -1;
    }

    void click(String action) {
        if (!hand.valid()) return;
        switch (action) {
            case "Previous" -> index=Math.max(0,index-1);
            case "Next" -> index=Math.min(pages.length-1,index+1);
            case "Gather","Bind" -> {
                if (!bound()) status=combine(action.equals("Bind"));
            }
        }
    }

    private String combine(boolean cover) {
        var bar=hand.bar;
        short other=next(), fibre=material(false), leather=cover?material(true):-1;
        var extra=bar.getItemStack(other);
        if (!cover && !Objects.equals(extra,offered)) return "The next slot changed. Check it again.";
        String[] add=cover?new String[0]:pages(extra);
        if (!cover && (add.length==0 || extra.getItemId().equals("Glyph_Journal")))
            return "Place a Print or Folio in the next slot.";
        if (pages.length+add.length>LIMIT) return "A Folio can hold up to 16 pages.";
        if (fibre<0 || cover && leather<0) return "Put the materials in your hotbar.";
        if (pages(hand.stack).length==0) return "Use a sheet from the Press.";
        var combined=Arrays.copyOf(pages,pages.length+add.length);
        System.arraycopy(add,0,combined,pages.length,add.length);
        var colours=Arrays.copyOf(tones,combined.length);
        if (!cover) System.arraycopy(inks(extra,add.length),0,colours,pages.length,add.length);
        var result=withInks(new ItemStack(cover?"Glyph_Journal":"Glyph_Folio").withMetadata(PAGES,combined),colours);

        // Re-check the held item on the same world tick and restore the charges on failure.
        var paid=new LinkedHashMap<Short,ItemStack>();
        for (short slot:new short[]{fibre,cover?leather:other}) {
            var stack=bar.getItemStack(slot);
            if (ItemStack.isEmpty(stack) || !bar.removeItemStackFromSlot(slot,1).succeeded()) {
                paid.forEach((s,old)->bar.setItemStackForSlot(s,old,false));
                return "The hotbar changed. Check it again.";
            }
            paid.put(slot,stack);
        }
        if (!bar.replaceItemStackInSlot(hand.slot,hand.stack,result).succeeded()) {
            paid.forEach((s,old)->bar.setItemStackForSlot(s,old,false));
            return "The held page changed.";
        }
        hand.stack=result;
        hand.node.kind=cover?"Journal":"Folio";
        index=cover?0:pages.length;
        pages=combined;
        tones=colours;
        return cover?"Journal bound. Its pages are now fixed.":"Added "+add.length+" page(s).";
    }

    /** Read a single 3 by 3 area anywhere in the four-wide cargo grid, in slot order. */
    static String[] bind(World world,GlyphNode rover,int limit,String requested) {
        boolean explicit=requested.equals("Glyph_Folio") || requested.equals("Glyph_Journal");
        if (!explicit && !requested.isEmpty()) return null;
        var bag=rover.inventory();
        var sheets=new ArrayList<String>();
        var colours=new ArrayList<String>();
        int fibre=-1,leather=-1,count=0;
        short output=-1;
        int minX=4,minY=4,maxX=0,maxY=0;
        for (short i=0;i<16;i++) {
            var item=bag.getItemStack(i);
            if (ItemStack.isEmpty(item)) continue;
            minX=Math.min(minX,i%4); maxX=Math.max(maxX,i%4);
            minY=Math.min(minY,i/4); maxY=Math.max(maxY,i/4);
            if (maxX-minX>2 || maxY-minY>2) return null;
            String id=item.getItemId();
            if (id.equals("Glyph_Print") || id.equals("Glyph_Folio")) {
                var page=pages(item);
                if (page.length==0 || item.getQuantity()!=1) return null;
                if (output<0) output=i;
                Collections.addAll(sheets,page);
                Collections.addAll(colours,inks(item,page.length));
                count++;
            } else if (!item.isStackableWith(new ItemStack(id))) return null;
            else if (id.equals("Glyph_Paper")) {
                sheets.add("\n"); colours.add(""); count++;
            } else if (id.equals("Ingredient_Fibre") && fibre<0) fibre=i;
            else if (id.startsWith("Ingredient_Leather_") && leather<0) leather=i;
            else return null;
        }
        boolean cover=leather>=0;
        String id=cover?"Glyph_Journal":"Glyph_Folio";
        if (explicit && !requested.equals(id) || output<0 || count<(cover?1:2) || fibre<0) return null;
        if (sheets.size()>LIMIT) return Machine.result(false,"Too many pages");
        if (limit==0) return Machine.result(true,0);
        var finished=withInks(new ItemStack(id).withMetadata(PAGES,sheets.toArray(String[]::new)),
            colours.toArray(String[]::new));
        var trial=bag.clone();
        for (short i=0;i<16;i++) if (!ItemStack.isEmpty(trial.getItemStack(i)) &&
                !trial.removeItemStackFromSlot(i,1).succeeded()) return Machine.result(false,"Missing materials");
        trial.setItemStackForSlot(output,finished);
        bag.clear();
        Containers.copy(trial,bag);
        rover.changed(world);
        return Machine.result(true,1);
    }

    // Keep the existing single-string page format and its row separators. The private range
    // represents 32 drawable control bytes, including LF and CR, only inside a printed row.
    static char store(char code) { return code<32?(char)(0xe000+code):code; }
    static char letter(char stored) {
        if (stored>=0xe000 && stored<0xe020) return (char)(stored-0xe000);
        return stored<32?' ':stored>255?'?':stored;
    }

    static final class Letters {
        private String lastText,lastTones;
        private final int[] shown=new int[25*21];
        void draw(BlockScreen.View view,String text,String inks) {
            if (text.equals(lastText) && inks.equals(lastTones)) return;
            var lines=text.split("\n",23);
            for (int row=0;row<21;row++) {
                String line=row+1<lines.length?lines[row+1]:"";
                for (int col=0;col<25;col++) {
                    char c=col<line.length()?letter(line.charAt(col)):' ';
                    int cell=row*25+col;
                    int ink=GlyphPalette.index(inks,cell,15);
                    int state=c==0 || c==' ' || c==128 || c==160?0:(ink<<8)|c;
                    if (shown[cell]==state) continue;
                    shown[cell]=state;
                    String id="#Letter"+cell,colour=COLOURS[ink];
                    if (TerminalCells.PATCHES) view.background(id,"ink"+state,TerminalCells.tile(c,colour));
                    else {
                        String value=TerminalAlphabet.letter(c);
                        if (Console.TEXT_SPANS) view.spans(id,value+colour,Message.raw(value).color(colour));
                        else view.text(id,value);
                    }
                }
            }
            lastText=text;
            lastTones=inks;
        }
    }

    void show(BlockScreen.View view) {
        view.text("#Title","GLYPH   /   "+hand.node.kind.toUpperCase(Locale.ROOT));
        view.text("#State","Page "+(index+1)+" of "+pages.length);
        view.text("#BookTitle",title(pages[index]));
        letters.draw(view,pages[index],tones[index]);
        view.visible("#Previous",index>0);
        view.visible("#Next",index+1<pages.length);
        view.visible("#Binding",!bound());
        view.visible("#Sealed",bound());
        offered=hand.bar.getItemStack(next());
        var more=pages(offered);
        view.text("#Other",more.length==0 || offered.getItemId().equals("Glyph_Journal")
            ?"Slot "+(next()+1)+" needs a Print or Folio."
            :"Slot "+(next()+1)+"   /   "+title(more[0])+"   /   "+more.length+" page(s)");
        view.text("#Result",status);
    }
}
