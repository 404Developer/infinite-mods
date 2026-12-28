package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3i;

/** A personal recipe notebook. The shown stacks are previews, never real slots. */
final class RecipePage extends BlockScreen {
    private static final int SIZE=8;
    private static final List<String> CONTROLS=List.of("Found","Bench","Cargo","Alerts","Previous","Next","Refit",
        "Row0","Row1","Row2","Row3","Row4","Row5","Row6","Row7");
    private final RecipeBook book;
    private String search="",section="";
    private boolean foundOnly;
    private int selected;
    private List<RecipeCard> visible=List.of();

    static CompletableFuture<Void> open(PlayerRef player) {
        World world=ComputerVisit.source(player);
        return ComputerDirectory.in(world,()->{
            var ref=player.getReference();
            var store=world.getEntityStore().getStore();
            if (ref==null || !ref.isValid() || ref.getStore()!=store) return null;
            var actor=store.getComponent(ref,Player.getComponentType());
            if (actor==null) return null;
            var book=store.ensureAndGetComponent(ref,RecipeBook.type);
            book.check(player,ref,store);
            actor.getPageManager().openCustomPage(ref,store,new RecipePage(player,world,book));
            return null;
        });
    }

    private RecipePage(PlayerRef player,World world,RecipeBook book) {
        super(player,world,new Vector3i(0,-1,0),"Pages/Infinite/Glyph_Recipes.ui");
        this.book=book;
    }

    @Override protected boolean isThere() {
        var ref=playerRef.getReference();
        return ref!=null && ref.isValid() && ref.getStore()==world.getEntityStore().getStore()
            && ref.getStore().getComponent(ref,RecipeBook.type)==book;
    }
    @Override protected List<String> buttons() { return CONTROLS; }
    @Override protected List<String> textFields() { return List.of("Search"); }
    @Override protected boolean requiresCurrentView(String button) { return button.startsWith("Row") || button.equals("Refit"); }
    private void reset() { visible=List.of(); selected=0; }
    @Override protected void input(String field,String value) {
        search=value.substring(0,Math.min(value.length(),64)).strip().toLowerCase(Locale.ROOT);
        reset();
    }

    @Override protected void click(String button) {
        switch (button) {
            case "Refit" -> {
                if (selected<visible.size() && visible.get(selected).station().endsWith("Refit"))
                    playerRef.sendMessage(com.hypixel.hytale.server.core.Message.raw(
                        BenchRefit.apply(world,playerRef,visible.get(selected).output())));
            }
            case "Alerts" -> book.alerts=!book.alerts;
            case "Found" -> { foundOnly=!foundOnly; reset(); }
            case "Bench","Cargo" -> { section=section.equals(button)?"":button; reset(); }
            case "Previous" -> selected=Math.max(0,(selected/SIZE-1)*SIZE);
            case "Next" -> { int start=(selected/SIZE+1)*SIZE; if (start<visible.size()) selected=start; }
            default -> {
                if (!button.startsWith("Row") || !CONTROLS.contains(button)) return;
                int row=selected/SIZE*SIZE+button.charAt(3)-'0';
                if (row<visible.size()) selected=row;
            }
        }
    }

    private String label(String id) {
        var item=Item.getAssetMap().getAsset(id);
        if (item!=null && item.getTranslationKey()!=null) {
            var i18n=I18nModule.get();
            String name=i18n.getMessage(playerRef.getLanguage(),item.getTranslationKey());
            if (name==null) name=i18n.getMessage(I18nModule.DEFAULT_LANGUAGE,item.getTranslationKey());
            if (name!=null) return name;
        }
        return RecipeCard.plain(id);
    }
    private boolean match(String text) { return text.toLowerCase(Locale.ROOT).contains(search); }
    private boolean matches(RecipeCard card) {
        if (foundOnly && !book.knows(card)) return false;
        if (!section.isEmpty() && card.bench()!=section.equals("Bench")) return false;
        if (search.isEmpty() || match(card.title()) || match(card.output()) || match(label(card.output()))) return true;
        return card.bill().stream().anyMatch(s->match(s.getItemId()) || match(label(s.getItemId())));
    }

    @Override protected void show(View view) {
        var cards=RecipeCard.all();
        var old=selected<visible.size()?visible.get(selected):null;
        var filtered=cards.stream().filter(this::matches).toList();
        if (!filtered.equals(visible)) {
            visible=filtered;
            selected=old!=null?Math.max(0,visible.indexOf(old)):0;
        }
        int page=selected/SIZE, pages=(visible.size()+SIZE-1)/SIZE;
        view.text("#Title","GLYPH   /   RECIPE NOTEBOOK");
        view.text("#State",cards.stream().filter(book::knows).count()+" / "+cards.size()+" discovered");
        view.text("#Page",pages==0?"No results":"Page "+(page+1)+" / "+pages);
        view.text("#FoundLabel",foundOnly?"Found only":"All recipes");
        view.text("#BenchLabel",section.equals("Bench")?"[ Workbench ]":"Workbench");
        view.text("#CargoLabel",section.equals("Cargo")?"[ Cargo ]":"Cargo");
        view.text("#AlertsLabel",book.alerts?"Alerts on":"Alerts off");
        for (int i=0;i<SIZE;i++) {
            int row=page*SIZE+i;
            view.visible("#Row"+i,row<visible.size());
            if (row>=visible.size()) continue;
            var item=visible.get(row);
            view.text("#Name"+i,(row==selected?">  ":"")+item.title());
            view.visible("#Mark"+i,book.knows(item));
        }
        view.visible("#Empty",visible.isEmpty());
        view.visible("#Details",!visible.isEmpty());
        if (visible.isEmpty()) return;
        var card=visible.get(selected);
        view.text("#Kind",card.station());
        view.text("#Product",card.title());
        view.text("#Yield","Makes "+card.count()+"   /   "+label(card.output()));
        view.text("#Status",book.knows(card)?"Discovered":"Preview");
        view.slots("#Result",List.of(new ItemStack(card.output(),card.count())));
        view.slots("#Bill",card.bill());
        for (int i=0;i<4;i++) {
            var cost=i<card.bill().size()?card.bill().get(i):null;
            view.text("#Ingredient"+i,cost==null?"":cost.getQuantity()+" x  "+label(cost.getItemId()));
        }
        for (int i=0;i<3;i++) view.text("#Note"+i,card.instructions().get(i));
        view.visible("#Refit",card.station().endsWith("Refit"));
        view.text("#Identifier",card.station().endsWith("Refit")?"Hotbar rows 1–3, 4–6, 7–9":card.output());
    }
}
