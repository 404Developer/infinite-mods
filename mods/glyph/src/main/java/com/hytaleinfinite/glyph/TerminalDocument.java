package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.List;
import org.joml.Vector3i;

/** An in-game text selection or an unsaved file. */
final class TerminalDocument extends BlockScreen {
    static final int LIMIT=512*1024;
    private final Console parent;
    private final Machine owner;
    private final Machine.Draft original;
    private final String path,prefix,start;
    private String text,notice;
    private boolean saveRequested,actionsReady;
    private boolean replace=true,discard;

    TerminalDocument(PlayerRef player,World world,Vector3i at,Console parent,String name,String mode) {
        super(player,world,at,"Pages/Infinite/Glyph_Document.ui");
        this.parent=parent;
        path=name;
        owner=parent.device().machine;
        if (path==null) {
            original=null;
            prefix="";
            start=parent.copyText();
            notice="Select text and press Ctrl+C. Back returns to the terminal.";
        } else {
            original=owner.draft(world,path);
            String existing=original.text()==null?"":original.text();
            prefix=mode.equals(">>")?existing:"";
            start=mode.equals("edit")?existing:"";
            if (start.length()>LIMIT || start.indexOf(0)>=0)
                throw new IllegalArgumentException("Use Tools for large files. Only plain text can be edited here.");
            notice=mode.equals(">") && original.text()!=null?"Save replaces the existing file. Back cancels.":
                mode.equals(">>")?"Save appends these lines to the file.":"Paste with Ctrl+V. Save writes the file.";
        }
        text=start;
    }

    @Override protected boolean isThere() {
        if (!parent.isThere()) return false;
        var node=parent.device();
        return path==null || owner!=null && owner==node.machine &&
            node.operator.equals(playerRef.getUuid().toString());
    }

    @Override protected boolean permitInput() { return isThere() && parent.permitInput(); }
    @Override protected List<String> buttons() {
        return path==null?List.of("Done"):List.of("Commit","Done");
    }
    void shortcutSave() {
        // BlockScreen drains queued ValueChanged events before showLive. Saving
        // immediately here can miss the final character in the same tick.
        if (actionsReady && path!=null && stillViewing() && permitInput()) saveRequested=true;
    }
    @Override protected List<String> textFields() { return path==null?List.of():List.of("Document"); }

    @Override protected void input(String id,String value) {
        if (path==null || !id.equals("Document")) return;
        text=Machine.clipped(value,LIMIT+1);
        discard=false;
        notice=text.length()>LIMIT?"Over 512 KiB. Shorten the draft before saving.":
            text.length()+" characters    /    Save to write    /    Esc discards";
    }

    private void back(String message) {
        var ref=playerRef.getReference();
        if (ref==null || !ref.isValid() || !permitInput()) return;
        var player=ref.getStore().getComponent(ref,Player.getComponentType());
        if (player!=null) {
            player.getPageManager().openCustomPage(ref,ref.getStore(),parent.restored(message));
        }
    }

    @Override protected void click(String key) {
        if (key.equals("Done")) {
            if (path!=null && !discard && !start.equals(text)) {
                discard=true;
                notice="Back again discards this draft. Save keeps it.";
            } else back("");
        } else if (path!=null && key.equals("Commit")) {
            if (text.length()>LIMIT) { notice="Over 512 KiB. Shorten the draft before saving."; return; }
            if (text.indexOf(0)>=0) { notice="Plain text only"; return; }
            try {
                owner.saveDraft(world,path,original,prefix+text);
            } catch (IllegalArgumentException e) { notice=e.getMessage(); return; }
            back("Saved "+path);
        }
    }

    @Override protected void show(View view) {
        view.text("#Filename",path==null?"Screen text":path);
        view.visible("#Commit",path!=null);
        view.text("#DoneText",discard?"Discard":"Back");
        if (replace) {
            view.inputValue("#Document",text);
            replace=false;
            world.execute(()->actionsReady=stillViewing());
        }
    }

    @Override protected void showLive(View view) {
        if (saveRequested) {
            saveRequested=false;
            if (stillViewing() && permitInput()) click("Commit");
            if (!stillViewing()) return;
        }
        view.text("#Notice",notice);
    }

    @Override protected void releaseView() {
        actionsReady=false;
    }
}
