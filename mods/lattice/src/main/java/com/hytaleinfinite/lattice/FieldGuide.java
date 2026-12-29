package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.joml.Vector3i;

/** Read-only pages. Icon clicks follow real recipe links and never handle player stock. */
public final class FieldGuide extends BlockScreen {
    private static final int TOPICS=125, PAGE=24, ROWS=4;
    private enum Shelf { ITEMS, TOPICS, SCENE }
    private Shelf shelf=Shelf.ITEMS;
    private List<Integer> topics=List.of();
    private final String[] topicTitles=new String[TOPICS],topicText=new String[TOPICS];
    private List<GuideProcess> processes=List.of(),producing=List.of(),consuming=List.of();
    private GuideScene scene;
    private long frameStart;
    private int step;
    private boolean play;
    private int previewTopic,previewVariant,variant;
    private record Place(String id,boolean uses,int recipe) {}
    private final Handheld.Handle handle;
    private final ArrayDeque<Place> history=new ArrayDeque<>();
    private List<String> catalogue=List.of(), matched=List.of();
    private List<ItemStack> related=List.of(),shown=List.of(),bill=List.of();
    private List<CraftingRecipe> recipes=List.of(),uses=List.of();
    private int chapter=1, page, recipe;
    private long revision=-1;
    private String search="", selected="Lattice_Guide", indexed="";
    private boolean using, progress;
    private int group=1;

    private FieldGuide(PlayerRef player,World world,Handheld.Handle handle) {
        super(player,world,new Vector3i(),PanelTheme.page(player,"Pages/Infinite/Lattice_Guide.ui"));
        this.handle=handle;
    }

    public static FieldGuide open(PlayerRef player,ItemContainer bar,short slot) {
        var actor=player.getReference();
        if (actor==null || !actor.isValid() || slot<0 || slot>=bar.getCapacity()) return null;
        var book=bar.getItemStack(slot);
        if (ItemStack.isEmpty(book) || !book.getItemId().equals("Lattice_Guide")) return null;
        var handle=new Handheld.Handle(player,bar,slot,book);
        if (!handle.valid()) return null;
        return new FieldGuide(player,actor.getStore().getExternalData().getWorld(),handle);
    }

    @Override protected boolean isThere() { return handle.valid(); }
    @Override protected List<String> textFields() { return List.of("Search"); }
    @Override protected List<String> previewGrids() { return List.of("Related","Index","Bill"); }
    @Override protected List<String> buttons() {
        return List.of("Progress","Alerts","Earlier","Later","Previous","Next","Back","Before","After","Recipes","Uses",
            "Library","Diagram","Topic0","Topic1","Topic2","Topic3");
    }
    @Override protected boolean requiresCurrentView(String button) { return true; }

    private String translate(String key,String fallback) {
        if (key==null) return fallback;
        var i18n=I18nModule.get();
        String value=i18n.getMessage(playerRef.getLanguage(),key);
        if (value==null) value=i18n.getMessage(I18nModule.DEFAULT_LANGUAGE,key);
        return value==null ? fallback : String.join("\n",ItemHint.lines(value));
    }

    private String label(String id) {
        var item=Item.getAssetMap().getAsset(id);
        String plain=id.replace("Lattice_","").replace('_',' ');
        String name=item==null ? plain : translate(item.getTranslationKey(),plain);
        String finish=FacadeFinishes.material(id);
        return finish==null ? name : name+"   /   "+label(finish);
    }

    private void filter() {
        matched=search.isEmpty() ? catalogue : catalogue.stream()
            .filter(id->(label(id)+" "+id).toLowerCase(Locale.ROOT).contains(search)).toList();
        var matches=new ArrayList<Integer>();
        for (int i=0;i<TOPICS;i++) {
            if (topicTitles[i]==null) {
                String key="lattice.guide."+(i+1)+".";
                topicTitles[i]=translate(key+"title","");
                topicText[i]=(topicTitles[i]+" "+article(i+1)+" "+translate(key+"items",""))
                    .replace('\n',' ').toLowerCase(Locale.ROOT);
            }
            if (String.valueOf(i+1).equals(search)) matches.addFirst(i+1);
            else if (topicText[i].contains(search)) matches.add(i+1);
        }
        topics=matches;
        page=0;
    }

    @Override protected void input(String field,String value) {
        if (shelf==Shelf.SCENE) shelf=Shelf.ITEMS;
        search=value.substring(0,Math.min(value.length(),64)).strip().toLowerCase(Locale.ROOT);
        filter();
    }

    private void select(String id,boolean use) {
        if (id.equals(selected) && use==using) return;
        if (history.size()==32) history.removeLast();
        history.push(new Place(selected,using,recipe));
        selected=id;
        using=use;
        recipe=0;
    }

    @Override protected void previewClick(String grid,int slot,boolean right) {
        var icons=switch (grid) {
            case "Index" -> shown;
            case "Related" -> related;
            case "Bill" -> bill;
            default -> List.<ItemStack>of();
        };
        if (slot>=0 && slot<icons.size() && !ItemStack.isEmpty(icons.get(slot)) && !IndexEntry.marker(icons.get(slot).getItemId())) {
            if (shelf==Shelf.SCENE) { shelf=Shelf.ITEMS; page=0; }
            select(icons.get(slot).getItemId(),right);
        }
    }

    private void topic(int number) {
        progress=false;
        chapter=number;
        var links=links();
        if (!links.isEmpty()) select(links.getFirst().getItemId(),false);
        if (shelf==Shelf.SCENE) startScene();
    }

    private void startScene() {
        shelf=Shelf.SCENE;
        scene=GuideScene.forTopic(chapter,links());
        step=0;
        variant=0;
        frameStart=world.getTick();
        play=true;
    }

    @Override protected void click(String button) {
        if (shelf==Shelf.SCENE && (button.equals("Previous") || button.equals("Next"))) {
            play=false;
            step=Math.floorMod(step+(button.equals("Next") ? 1 : -1),scene.frames());
            return;
        }
        if (shelf==Shelf.SCENE && (button.equals("Before") || button.equals("After"))) {
            variant=Math.floorMod(variant+(button.equals("After") ? 1 : -1),GuideModel.variants(chapter));
            return;
        }
        switch (button) {
            case "Progress" -> { progress=!progress; if (progress && shelf==Shelf.SCENE) shelf=Shelf.ITEMS; }
            case "Library" -> {
                shelf=shelf==Shelf.TOPICS ? Shelf.ITEMS : Shelf.TOPICS;
                page=0;
            }
            case "Topic0","Topic1","Topic2","Topic3" -> {
                if (shelf!=Shelf.TOPICS) return;
                int row=page*ROWS+button.charAt(5)-'0';
                if (row<topics.size()) topic(topics.get(row));
            }
            case "Diagram" -> {
                if (shelf==Shelf.SCENE) { shelf=Shelf.ITEMS; page=0; }
                else { progress=false; startScene(); }
            }
            case "Alerts" -> {
                if (progress) {
                    var state=LatticeProgress.of(playerRef);
                    if (state!=null) state.alerts=state.alerts.next();
                }
            }
            case "Earlier","Later" -> {
                int distance=button.equals("Earlier") ? -1 : 1;
                if (progress) group=1+Math.floorMod(group-1+distance,Milestone.GROUPS);
                else { topic(1+Math.floorMod(chapter-1+distance,TOPICS)); return; }
                var links=links();
                if (!links.isEmpty()) select(links.getFirst().getItemId(),false);
            }
            case "Previous" -> page=Math.max(0,page-1);
            case "Next" -> page++;
            case "Before" -> recipe--;
            case "After" -> recipe++;
            case "Recipes","Uses" -> {
                if (shelf==Shelf.SCENE) { shelf=Shelf.ITEMS; page=0; }
                using=button.equals("Uses"); recipe=0;
            }
            case "Back" -> {
                if (shelf==Shelf.SCENE) { shelf=Shelf.ITEMS; page=0; }
                if (history.isEmpty()) return;
                var last=history.pop();
                selected=last.id;
                using=last.uses;
                recipe=last.recipe;
            }
        }
    }

    private List<ItemStack> links() {
        if (progress) return Milestone.page(group).stream().flatMap(s->s.links.stream())
            .map(ItemStack::new).toList();
        var names=translate("lattice.guide."+chapter+".items","Lattice_Guide");
        return Arrays.stream(names.split(",")).map(String::strip).filter(s->s.startsWith("Lattice_")
            && Item.getAssetMap().getAsset(s)!=null).limit(8).map(ItemStack::new).toList();
    }

    private void index() {
        if (revision!=MachineRecipes.revision()) {
            revision=MachineRecipes.revision();
            catalogue=Item.getAssetMap().getAssetMap().keySet().stream().filter(k->k.startsWith("Lattice_") && !IndexEntry.marker(k))
                .sorted(Comparator.comparing(this::label,String.CASE_INSENSITIVE_ORDER)).toList();
            if (Item.getAssetMap().getAsset(selected)==null) selected="Lattice_Guide";
            processes=GuideProcess.all();
            indexed="";
            filter();
        }
        if (indexed.equals(selected)) return;
        indexed=selected;
        var made=new ArrayList<CraftingRecipe>();
        var used=new ArrayList<CraftingRecipe>();
        for (var group:List.of(Crafting.recipes(),Processing.recipes())) {
            for (var r:group.values()) {
                for (var result:r.getOutputs()) if (selected.equals(result.getItemId())) { made.add(r); break; }
                for (var input:r.getInput()) if (selected.equals(input.getItemId())) { used.add(r); break; }
            }
        }
        producing=processes.stream().filter(r->r.makes(selected)).toList();
        consuming=processes.stream().filter(r->r.uses(selected)).toList();
        recipes=made;
        uses=used;
    }

    private static List<ItemStack> fill(List<ItemStack> icons,int length) {
        var list=new ArrayList<>(icons.subList(0,Math.min(icons.size(),length)));
        while (list.size()<length) list.add(ItemStack.EMPTY);
        return list;
    }

    private String article(int number) {
        String key="lattice.guide."+number+".";
        String summary=translate(key+"body","");
        String detail=translate(key+"details","").replace("\\n","\n");
        return detail.isBlank() ? summary : summary+"\n\n"+detail;
    }

    private void chapter(View view) {
        view.visible("#ProgressList",progress);
        view.visible("#Alerts",progress);
        view.visible("#ChapterScroll",!progress);
        view.visible("#Chapter",!progress);
        view.text("#ProgressText",progress ? "Topics" : "Milestones");
        view.text("#EarlierText",progress ? "Prev group" : "Prev topic");
        view.text("#LaterText",progress ? "Next group" : "Next topic");
        if (!progress) {
            view.text("#Ordinal","Topic "+chapter+" / "+TOPICS);
            view.text("#Chapter",translate("lattice.guide."+chapter+".title",label("Lattice_Guide")));
            view.text("#Body",article(chapter));
            return;
        }
        var state=LatticeProgress.of(playerRef);
        if (state==null) return;
        view.text("#AlertsText",state.alerts.label);
        view.text("#Ordinal","Group "+group+" / "+Milestone.GROUPS);
        view.text("#ProgressTitle",translate("lattice.progress.group."+group,"Milestones")
            +"     "+state.count()+" / "+Milestone.ALL.size());
        var entries=Milestone.page(group);
        for (int i=0;i<6;i++) {
            var step=i<entries.size() ? entries.get(i) : null;
            var status=step==null ? "" : state.has(step) ? "Done"
                : step==Milestone.PRESSES ? state.pressCount()+" / 4" : "Open";
            view.text("#Goal"+i,step==null ? "" : translate(step.key(),label(step.links.getFirst())));
            view.text("#State"+i,status);
        }
    }

    private void browser(View view) {
        boolean library=shelf==Shelf.TOPICS;
        view.visible("#Index",!library);
        view.text("#LibraryLabel",library ? "Items" : "Topics");
        view.text("#DiagramLabel",shelf==Shelf.SCENE ? "Items" : "Demo");
        int total=library ? topics.size() : matched.size();
        int rows=library ? ROWS : PAGE;
        int pages=Math.max(1,(total+rows-1)/rows);
        page=Math.clamp(page,0,pages-1);
        for (int i=0;i<ROWS;i++) {
            int n=page*ROWS+i;
            view.visible("#Topic"+i,library && n<topics.size());
            if (library && n<topics.size()) {
                int id=topics.get(n);
                view.text("#TopicLabel"+i,id+"    "+topicTitles[id-1]);
            }
        }
        if (shelf==Shelf.SCENE) return;
        if (!library) {
            shown=matched.subList(page*PAGE,Math.min(matched.size(),(page+1)*PAGE)).stream().map(ItemStack::new).toList();
            view.slots("#Index",fill(shown,PAGE));
        } else shown=List.of();
        view.text("#Page",total+(library ? " topics" : " items")+"      /      "+(page+1)+" of "+pages);
    }

    @Override protected void releaseView() {
        if (previewTopic==0) return;
        previewTopic=0;
        playerRef.getPacketHandler().writeNoCache(
            new com.hypixel.hytale.protocol.packets.buildertools.BuilderToolPrefabPreview());
    }

    @Override protected void showLive(View view) {
        if (shelf!=Shelf.SCENE) {
            releaseView();
            return;
        }
        // Send once after the preview component is visible. The schematic's
        // running lights must never reset a player's camera or zoom.
        if ((previewTopic!=chapter || previewVariant!=variant) && world.getTick()>frameStart) {
            playerRef.getPacketHandler().writeNoCache(GuideModel.packet(chapter,variant));
            previewVariant=variant;
            previewTopic=chapter;
        }
        if (play) step=(int)(((world.getTick()-frameStart)/Math.max(1,world.getTps()))%scene.frames());
        shown=scene.frame(step);
        view.slots("#Index",shown);
        view.text("#Page",(step+1)+" / "+scene.frames()+"    "+label(scene.part(step)));
    }

    @Override protected void show(View view) {
        index();
        related=links();
        view.text("#Title",label("Lattice_Guide").toUpperCase(Locale.ROOT));
        chapter(view);
        view.slots("#Related",fill(related,8));
        browser(view);
        view.slots("#Focus",List.of(new ItemStack(selected)));
        view.text("#Selection",label(selected));
        view.text("#Identifier",selected);
        view.text("#Description",selected.startsWith("Lattice_") ? translate("lattice.items."+selected+".description","") : "");
        view.text("#RecipesLabel","Recipes ("+(recipes.size()+producing.size())+")");
        view.text("#UsesLabel","Uses ("+(uses.size()+consuming.size())+")");
        view.visible("#Back",!history.isEmpty());
        var list=using ? uses : recipes;
        var extras=using ? consuming : producing;
        int count=list.size()+extras.size();
        boolean model=shelf==Shelf.SCENE;
        view.visible("#Blueprint",model);
        view.visible("#OrbitTip",model);
        view.visible("#Recipe",!model);
        view.visible("#Bill",!model);
        view.visible("#Cost",!model);
        view.visible("#Step",!model);
        int options=model ? GuideModel.variants(chapter) : count;
        view.visible("#Before",options>1);
        view.visible("#After",options>1);
        if (model) view.text("#OrbitTip",(options>1 ? "View "+(variant+1)+" of "+options+"    /    " : "")
            +"Drag to rotate    /    Scroll to zoom");
        var stacks=new ArrayList<ItemStack>();
        var text=new ArrayList<String>();
        String title=using ? "No direct uses" : "No bench recipe";
        if (count>0) recipe=Math.floorMod(recipe,count);
        if (count>0 && recipe>=list.size()) {
            var entry=extras.get(recipe-list.size());
            entry.icons(stacks,using);
            title=entry.title(this::label);
            text.add(entry.cost(this::label));
        } else if (!list.isEmpty()) {
            CraftingRecipe r=list.get(recipe);
            var output=Crafting.output(r);
            if (using) stacks.add(output);
            for (var q:MachineRecipes.ingredients(r)) {
                var id=q.getItemId();
                stacks.add(id==null ? IndexEntry.material(Objects.toString(q.getResourceTypeId(),"material"),q.getQuantity()).icon()
                    : IndexEntry.item(new ItemStack(id),q.getQuantity()).icon());
                text.add(q.getQuantity()+" × "+(id==null ? Objects.toString(q.getResourceTypeId(),"material") : label(id)));
            }
            String bench=Processing.station(r.getBenchRequirement()[0].id);
            title=output.getQuantity()+" × "+label(output.getItemId())+"    /    "+(bench==null ? "" : label(bench));
        }
        bill=fill(stacks,16);
        view.slots("#Bill",bill);
        view.text("#Recipe",title);
        view.text("#Cost",String.join("  +  ",text));
        view.text("#Step",count==0 ? "" : (using ? "Use " : "Recipe ")+(recipe+1)+" of "+count);
    }
}
