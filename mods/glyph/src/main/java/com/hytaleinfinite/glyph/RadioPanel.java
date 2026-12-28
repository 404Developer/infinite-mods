package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen.View;
import java.util.Arrays;
import java.util.Locale;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** Each viewer owns a page number. Listening channels belong to the placed radio. */
final class RadioPanel {
    private static final int PAGE=16;
    private final boolean rift;
    private int page;

    RadioPanel(GlyphNode node) { rift=node.kind.equals("Rift_Radio"); }

    void click(String key) {
        if (key.equals("Previous") && page>0) page--;
        if (key.equals("Next")) page++;
    }

    void show(View view,World world,GlyphNode node,boolean allowed) {
        var open=allowed && node.tuned()?node.channels.toArray(Integer[]::new):new Integer[0];
        Arrays.sort(open);
        int pages=Math.max(1,Math.ceilDiv(open.length,PAGE));
        page=Math.min(page,pages-1);
        int attached=node.listeners().size();
        view.visible("#Local",!rift);
        view.visible("#Rift",rift);
        view.text("#State",!allowed?"Access denied":(open.length==0?"Idle":"Listening")+"   /   "+open.length+" of 128 channels open");
        view.text("#Reach",rift?"One Rift Radio lets both ends reach across loaded worlds, even with a regular Radio at the other end.":
            "Higher ground can extend range. The longer range of the two radios applies in both directions.");
        view.text("#Range",rift?"All loaded worlds":distance(RadioRange.SERVER.range(world,node.pos)));
        view.text("#Position","X  "+x(node.pos)+"     Y  "+y(node.pos)+"     Z  "+z(node.pos));
        view.text("#Connected",!allowed?"":attached==0?"No active computer":attached+" active computer"+(attached==1?"":"s"));
        view.text("#PageNumber","Page "+(page+1)+" / "+pages);
        view.visible("#Previous",page>0);
        view.visible("#Next",page+1<pages);
        for (int i=0;i<PAGE;i++) {
            int index=page*PAGE+i;
            view.visible("#Lamp"+i,index<open.length);
            view.text("#Channel"+i,index<open.length?open[index].toString():"");
        }
    }

    private static String distance(double blocks) {
        return String.format(Locale.ROOT,blocks==Math.floor(blocks)?"%.0f blocks":"%.1f blocks",blocks);
    }
}
