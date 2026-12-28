package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Arrays;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** The actual sheet stays in the slot. The UI and the wall see the same open page. */
final class PrintFrame {
    private ItemStack current;
    private RoverItem rover;
    RoverItem rover() { return rover; }
    private String[] pages={},inks={};
    private int visible=-1;

    void sync(World world,GlyphNode node) {
        var stack=node.inventory().getItemStack((short)0);
        if (node.stand() && node.desk().sync(world,stack)) {
            if (visible>=0 || current!=null) {
                visible=-1;
                current=null;
                pages=inks=new String[0];
                node.screen=node.ink="";
                node.openPage=0;
            }
            return;
        }
        if (stack!=current) {
            if (current!=null) node.openPage=0;
            current=stack;
            rover=RoverItem.read(stack);
            pages=Prints.pages(stack);
            inks=pages.length==0?new String[0]:Prints.inks(stack,pages.length);
            visible=-1;
        }
        node.openPage=Math.clamp(node.openPage,0,Math.max(0,pages.length-1));
        if (visible==node.openPage) return;
        long p=node.pos;
        boolean loaded=pages.length>0 || rover!=null;
        String surface=rover!=null?"Mounted":loaded?"Loaded":Blocks.DEFAULT_STATE;
        if (!Blocks.setState(world,x(p),y(p),z(p),surface)) return;
        if (loaded) node.animate(world,0);
        visible=node.openPage;
        node.frame=null;
        if (pages.length==0) {
            node.screen=node.ink="";
            return;
        }
        String[] lines=pages[visible].split("\n",23);
        char[] cells=new char[21*26-1];
        Arrays.fill(cells,' ');
        for (int row=0;row<21;row++) {
            String text=row+1<lines.length?lines[row+1]:"";
            for (int i=0;i<Math.min(25,text.length());i++) {
                char c=text.charAt(i);
                cells[row*26+i]=Prints.letter(c);
            }
            if (row<20) cells[row*26+25]='\n';
        }
        node.screen=new String(cells);
        node.ink=inks[visible];
    }

    void flip(World world,GlyphNode node,String key) {
        sync(world,node);
        if (pages.length<2) return;
        int page=Math.clamp(node.openPage+(key.equals("Next")?1:-1),0,pages.length-1);
        if (node.openPage==page) return;
        node.openPage=page;
        if (node.stand()) node.desk().turn(world);
        sync(world,node);
        node.changed(world);
    }

    void show(BlockScreen.View view,Prints.Letters letters) {
        if (rover!=null) {
            view.text("#State","Rover on display");
            view.text("#BookTitle",rover.title());
            view.visible("#Previous",false);
            view.visible("#Next",false);
            letters.draw(view,rover.summary(),"");
            return;
        }
        boolean filled=visible>=0 && visible<pages.length;
        view.text("#State",filled?"Page "+(visible+1)+" of "+pages.length:"Empty frame");
        view.text("#BookTitle",filled?Prints.title(pages[visible]):"Choose a page");
        view.visible("#Previous",filled && visible>0);
        view.visible("#Next",filled && visible+1<pages.length);
        letters.draw(view,filled?pages[visible]:"",filled?inks[visible]:"");
    }
}
