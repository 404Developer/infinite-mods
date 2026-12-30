package com.hytaleinfinite.api.ui;

import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.protocol.ParamValue;
import com.hypixel.hytale.protocol.StringParamValue;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.ui.ItemGridSlot;
import com.hypixel.hytale.server.core.util.MessageUtil;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;
import javax.annotation.Nullable;

/** The last contents of one grid, in the language of the player looking at it. */
final class ItemGridView {
    private static final CopyOnWriteArrayList<BiFunction<UUID, ItemStack, Message>> TOOLTIPS = new CopyOnWriteArrayList<>();

    static Runnable registerTooltip(BiFunction<UUID, ItemStack, Message> renderer) {
        TOOLTIPS.add(renderer);
        return () -> TOOLTIPS.remove(renderer);
    }

    private String language;
    private ItemStack[] sources;
    private Cell[] cells;

    // Drop events can arrive without a pickup or item metadata. The source
    // section is part of the drag. Keep a lower bound for each slot so a
    // different slot changing does not invalidate a legitimate long drag.
    private int section;
    private int[] validFrom;
    private ItemStack[] keys;

    int section() { return section; }

    /** No lift from before a connection loss may cross the outage. */
    int abandonDrags() {
        if (section!=0) {
            section=Math.addExact(section,GridDrop.SECTION_STRIDE);
            Arrays.fill(validFrom,section);
        }
        return section;
    }

    boolean acceptsSection(int id,int slot) {
        return section==0 ? id<GridDrop.FIRST_SECTION+GridDrop.SECTION_STRIDE
            : id<=section && id>=validFrom[slot];
    }

    /** Returns the new section to send, or zero when it hasn't changed. */
    int trackSection(int position,java.util.function.IntFunction<ItemStack> keyAt) {
        if (position>=GridDrop.SECTION_STRIDE) throw new IllegalArgumentException("Too many drag sections");
        if (section==0) {
            section=GridDrop.FIRST_SECTION+position;
            validFrom=new int[sources.length];
            keys=new ItemStack[sources.length];
        }
        int previous=section;
        int oldSize=keys.length;
        if (sources.length!=oldSize) {
            if (sources.length<oldSize) section=Math.addExact(section,GridDrop.SECTION_STRIDE);
            keys=Arrays.copyOf(keys,sources.length);
            validFrom=Arrays.copyOf(validFrom,sources.length);
        }
        for (int i=0;i<keys.length;i++) {
            ItemStack before=keys[i], next=keyAt.apply(i);
            if (before==next) continue;
            keys[i]=next;
            if (before==null) {
                validFrom[i]=section;
            } else if (!ItemStack.isEmpty(before) && (ItemStack.isEmpty(next) || !before.isStackableWith(next))) {
                if (section==previous) section=Math.addExact(section,GridDrop.SECTION_STRIDE);
                validFrom[i]=section;
            }
        }
        return previous==section ? 0 : section;
    }

    boolean contains(int index) { return sources!=null && index>=0 && index<sources.length; }

    ItemStack stack(int index) { return contains(index) ? sources[index] : ItemStack.EMPTY; }

    /** An inventory action must still refer to the same stack that the last view supplied. */
    boolean matches(int slot, @Nullable ItemStack stack) {
        return sources != null && slot >= 0 && slot < sources.length
            && sources[slot] == (ItemStack.isEmpty(stack) ? ItemStack.EMPTY : stack);
    }

    /** Stacks are replaced on edits. Only decode a changed stack, and only send visible changes. */
    @Nullable
    ItemGridSlot[] update(List<ItemStack> stacks, String locale, UUID viewer) {
        boolean changed = cells == null || cells.length != stacks.size();
        if (changed) {
            sources = new ItemStack[stacks.size()];
            cells = new Cell[stacks.size()];
        }
        for (int i = 0; i < cells.length; i++) {
            ItemStack stack = stacks.get(i);
            if (cells[i] != null && sources[i] == stack && locale.equals(language)) {
                continue;
            }
            Cell next = Cell.of(stack, locale, viewer);
            sources[i] = stack;
            if (!next.equals(cells[i])) {
                cells[i] = next;
                changed = true;
            }
        }
        language = locale;
        return changed ? Arrays.stream(cells).map(Cell::slot).toArray(ItemGridSlot[]::new) : null;
    }

    /** Only the public appearance travels with the icon. Device contents and other metadata stay on the server. */
    private record Cell(String id, int count, double durability, double maximum,
                        @Nullable String name, @Nullable String description) {
        private static final Cell EMPTY = new Cell("", 0, 0, 0, null, null);

        static Cell of(@Nullable ItemStack stack, String language, UUID viewer) {
            if (ItemStack.isEmpty(stack)) {
                return EMPTY;
            }
            var display = stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            String name = display == null ? null : text(display.getName(), language);
            Message custom = null;
            for (var renderer : TOOLTIPS) {
                custom = renderer.apply(viewer, stack);
                if (custom != null) break;
            }
            String description = custom != null ? text(custom, language)
                : display == null ? null : text(display.getDescription(), language);
            return new Cell(stack.getItemId(), stack.getQuantity(), stack.getDurability(),
                stack.getMaxDurability(), name, description);
        }

        ItemGridSlot slot() {
            var slot = new ItemGridSlot();
            if (count > 0) {
                // The client grid resolves quality from the item ID. An explicit quality
                // adds the server-only QualityOverride key and disconnects the client.
                slot.setItemStack(new ItemStack(id, count, durability, maximum, null));
                if (name != null) {
                    slot.setName(name);
                }
                if (description != null) {
                    slot.setDescription(description);
                }
            }
            slot.setActivatable(true);
            return slot;
        }
    }

    /** Grid tooltips take plain strings. Leave ordinary titles and descriptions to the client. */
    @Nullable
    private static String text(@Nullable Message message, String language) {
        if (message == null) {
            return null;
        }
        String text = render(message.getFormattedMessage(), language, 0, false).strip();
        return text.isEmpty() ? null : text;
    }

    static String render(FormattedMessage part, String language, int depth, boolean tooltip) {
        if (part == null || depth > 16) {
            return "";
        }
        String value = part.rawText;
        if (part.messageId != null) {
            I18nModule texts = I18nModule.get();
            value = texts.getMessage(language, part.messageId);
            if (value == null) {
                value = texts.getMessage(I18nModule.DEFAULT_LANGUAGE, part.messageId);
            }
            if (value == null && tooltip) {
                value = part.messageId;
            } else if (value != null) {
                if (tooltip) value = value.replace("\\n", "\n");
                Map<String, ParamValue> params = part.params;
                if (part.messageParams != null && !part.messageParams.isEmpty()) {
                    var resolved = new HashMap<String, ParamValue>();
                    if (params != null) {
                        resolved.putAll(params);
                    }
                    part.messageParams.forEach((key, message) ->
                        resolved.put(key, new StringParamValue(render(message, language, depth + 1, tooltip))));
                    params = resolved;
                }
                value = MessageUtil.formatText(value, params, null);
            }
        }
        StringBuilder result = new StringBuilder();
        if (value != null) {
            result.append(value);
        }
        if (part.children != null) {
            for (var child : part.children) {
                result.append(render(child, language, depth + 1, tooltip));
            }
        }
        return result.toString();
    }
}
