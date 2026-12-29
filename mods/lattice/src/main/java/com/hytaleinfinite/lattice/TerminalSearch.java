package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Independent groups share the same redraw budget. Only a top-level bar
 * separates alternatives. Escaped bars, classes and regex groups stay intact. */
final class TerminalSearch {
    private static final String DOCS_NOTE=" More in Infinite Docs.";

    private static final class Group {
        final List<String> packs=new ArrayList<>(),tags=new ArrayList<>(),words=new ArrayList<>();
        final List<String> ids=new ArrayList<>(),hints=new ArrayList<>();
        Pattern regex;

        Group(String input) {
            for (var term:input.strip().split("\\s+")) {
                if (term.isEmpty()) continue;
                String value=lower(term.substring(1));
                switch (term.charAt(0)) {
                    case '@' -> packs.add(value);
                    case '#' -> tags.add(value);
                    case '$' -> hints.add(value);
                    case '*' -> ids.add(value);
                    default -> words.add(term);
                }
            }
            String expression=String.join(" ",words);
            if (expression.matches(".*[.\\\\|()\\[\\]^$*+?].*")
                    && !expression.matches(".*\\)\\s*[*+?{].*") && !expression.contains("{")) {
                try {
                    regex=Pattern.compile(expression,Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
                } catch (PatternSyntaxException ignored) {
                    // Treat incomplete expressions as a plain search while typing.
                }
            }
            words.replaceAll(TerminalSearch::lower);
        }
    }

    private final List<Group> groups=new ArrayList<>();
    private final String language;
    private final UUID viewer;
    private final boolean modNames;
    private final Map<String,String> translated=new HashMap<>();
    private int reads;
    private boolean limited;

    TerminalSearch(String input) { this(input,I18nModule.DEFAULT_LANGUAGE,null,false); }

    TerminalSearch(String input,String language,UUID viewer,boolean modNames) {
        this.modNames=modNames;
        this.viewer=viewer;
        this.language=language;
        int depth=0,start=0;
        boolean bracket=false;
        for (int i=0;i<input.length();i++) {
            char ch=input.charAt(i);
            if (ch=='\\') { i++; continue; }
            if (ch=='[') bracket=true;
            else if (ch==']') bracket=false;
            else if (!bracket) {
                if (ch=='(') depth++;
                if (ch==')' && depth>0) depth--;
                if (ch=='|' && depth==0) {
                    var text=input.substring(start,i);
                    if (!text.isBlank()) groups.add(new Group(text));
                    start=i+1;
                }
            }
        }
        var text=input.substring(start);
        if (groups.isEmpty() || !text.isBlank()) groups.add(new Group(text));
    }

    static String pack(String id) {
        var name=Item.getAssetMap().getAssetPack(id);
        return name==null ? "" : name;
    }
    private static String lower(String s) { return s==null ? "" : s.toLowerCase(Locale.ROOT); }
    private static boolean any(String[] values,String word) {
        return values!=null && Arrays.stream(values).anyMatch(v->lower(v).contains(word));
    }
    private static boolean tagged(Item item,String word) {
        if (item==null) return false;
        if (lower(item.getSubCategory()).contains(word) || any(item.getCategories(),word)) return true;
        var data=item.getData();
        if (data!=null && data.getRawTags()!=null) for (var entry:data.getRawTags().entrySet())
            if (lower(entry.getKey()).contains(word) || any(entry.getValue(),word)) return true;
        return false;
    }

    void begin() { reads=1_000_000; limited=false; }
    boolean limited() { return limited; }

    boolean matches(String id,String label,String key) { return matches(id,label,key,null); }

    boolean matches(ItemStack stack,String label,String key) {
        return matches(stack.getItemId(),label,key,stack);
    }

    private boolean matches(String id,String label,String key,ItemStack stack) {
        if (limited) return false;
        String tooltip=null;
        try {
            for (var group:groups) {
                if (!basic(group,id,label,key)) continue;
                if (group.hints.isEmpty()) return true;
                if (tooltip==null) tooltip=tooltip(id,label,stack);
                if (group.hints.stream().allMatch(tooltip::contains)) return true;
            }
        } catch (BudgetReached exhausted) { limited=true; }
        return false;
    }

    private boolean basic(Group group,String id,String label,String key) {
        for (String p:group.packs)
            if (!lower(pack(id)).contains(p) && !lower(id.split("_",2)[0]).contains(p)) return false;
        for (String tag:group.tags) if (!tagged(Item.getAssetMap().getAsset(id),tag)) return false;
        for (String part:group.ids) if (!lower(id).contains(part)) return false;
        if (group.words.isEmpty()) return true;
        if (group.regex!=null) return find(group.regex,id) || find(group.regex,label)
            || !key.equals(id) && find(group.regex,key) || find(group.regex,pack(id)+":"+id);
        var text=lower(id+" "+label+" "+key);
        for (var word:group.words) if (!text.contains(word)) return false;
        return true;
    }

    private String translate(String key) {
        if (key==null || key.isBlank()) return "";
        return translated.computeIfAbsent(key,k->{
            var table=I18nModule.get();
            String value=table.getMessage(language,k);
            if (value==null) value=table.getMessage(I18nModule.DEFAULT_LANGUAGE,k);
            if (value==null) return "";
            // The common help footer would make $infinite match every part
            // even with mod names off. Keep names and personal text intact.
            if (k.startsWith("lattice.items.") && k.endsWith(".description") && value.endsWith(DOCS_NOTE))
                return value.substring(0,value.length()-DOCS_NOTE.length());
            return value;
        });
    }

    private void append(StringBuilder text,Message message,int depth) {
        if (message==null || depth>=8 || text.length()>=2048) return;
        String body=message.getRawText();
        if (body==null) body=translate(message.getMessageId());
        text.append(body,0,Math.min(body.length(),2048-text.length()));
        if (message.getChildren()!=null) for (var child:message.getChildren()) {
            if (text.length()>=2048) break;
            append(text,child,depth+1);
        }
    }

    private String tooltip(String id,String label,ItemStack stack) {
        var text=new StringBuilder(label);
        if (modNames) text.append('\n').append(pack(id));
        var item=Item.getAssetMap().getAsset(id);
        if (item!=null) text.append('\n').append(translate(item.getDescriptionTranslationKey()));
        if (!ItemStack.isEmpty(stack)) {
            try {
                var display=stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
                // Search the personal tooltip. Stored metadata retains a fixed
                // fallback for exact item comparisons, independent of this view.
                var personal=viewer==null ? null : CellTooltips.describe(viewer,stack);
                if (display!=null) {
                    text.append('\n');
                    append(text,display.getName(),0);
                }
                if (personal!=null || display!=null) {
                    text.append('\n');
                    append(text,personal!=null ? personal : display.getDescription(),0);
                }
            } catch (RuntimeException unreadable) {
                // A missing provider's custom display must not hide the base item.
            }
        }
        return lower(text.toString()).replace(" ","").replace("\u00a0","");
    }

    private boolean find(Pattern regex,String text) {
        return regex.matcher(new Bounded(text.length()<=384 ? text : text.substring(0,384))).find();
    }
    private static final class BudgetReached extends RuntimeException {}
    private final class Bounded implements CharSequence {
        private final String value;
        Bounded(String value) { this.value=value; }
        @Override public int length() { return value.length(); }
        @Override public char charAt(int i) {
            if (--reads<0) throw new BudgetReached();
            return value.charAt(i);
        }
        @Override public CharSequence subSequence(int start,int end) { return new Bounded(value.substring(start,end)); }
        @Override public String toString() { return value; }
    }
}
