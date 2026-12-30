package com.hytaleinfinite.circuitry.storage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.side.SideMode;
import javax.annotation.Nullable;

/** Each packed item carries a complete snapshot. No coordinates or live inventory handles escape. */
abstract class StorageBlock<T extends StorageBlock<T>> implements Component<ChunkStore> {
    static final String DATA = "CircuitryStorage";
    static final EnumCodec<SideMode> FLOW = new EnumCodec<>(SideMode.class, EnumCodec.EnumStyle.CAMEL_CASE);

    boolean detached;
    boolean dirty = true;
    // BOTH delegates direction to the individual pipe ends. The other modes take
    // precedence without rewriting a pipe's saved directions or reconnecting it.
    SideMode mode = SideMode.BOTH;

    boolean needsTick() { return dirty; }

    abstract String item();
    abstract boolean validContents();
    abstract boolean pristine();
    abstract String describe();
    abstract void copyFrom(T source);
    abstract String appearance(World world, int x, int y, int z);
    abstract ItemStack write(ItemStack shell);
    @Override public abstract T clone();

    public final ItemStack packed() {
        ItemStack shell = new ItemStack(item(), 1);
        return pristine() ? shell : write(shell);
    }

    final <S extends StorageBlock<S>> ItemStack label(ItemStack shell, Codec<S> codec, S value) {
        var details = Message.join(Message.raw(describe() + "\n"), shell.getItem().getDescriptionTranslationMessage());
        var old = shell.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var name = old == null || old.getName() == null ? shell.getItem().getTranslationMessage() : old.getName();
        var display = new ItemDisplayMetadata(name, details);
        return shell.withMetadata(DATA, codec, value).withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
    }

    @SuppressWarnings("deprecation") // Test for a payload without decoding arbitrary nested stacks.
    static boolean hasData(ItemStack stack) {
        var metadata = stack.getMetadata();
        return metadata != null && metadata.containsKey(DATA);
    }

    /** Deny both shells and manifests. In particular a parcel containing a case cannot go in a case. */
    @SuppressWarnings("deprecation")
    static boolean packable(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getQuantity() <= 0 || IndustrialStorage.isStorage(stack.getItemId())) {
            return false;
        }
        String id = stack.getItemId();
        if (id.startsWith("Stowage_") && (id.endsWith("_Pack") || id.endsWith("_Travel_Trunk"))) return false;
        // A fresh, unfilled second-colour shell is a native item state with no StowagePack data yet.
        if (id.startsWith("*Stowage_") && id.contains("_Pack_State_Trim")) return false;
        if (id.startsWith("Kinetic_") && (id.endsWith("_Package") || id.startsWith("Kinetic_Toolbox_"))) {
            return false;
        }
        var data = stack.getMetadata();
        return (data == null || !data.containsKey(DATA) && !data.containsKey("StowagePack")
            && !data.containsKey("StowageStore") && !data.containsKey("KineticFreightItems")
            && !data.containsKey("KineticShoppingList"))
            && stack.isValid() && stack.getItem() != null && stack.getQuantity() <= stack.getItem().getMaxStack();
    }

    final void cycleFlow() {
        mode = switch (mode) {
            case BOTH -> SideMode.EXPORT;
            case EXPORT -> SideMode.IMPORT;
            case IMPORT -> SideMode.OFF;
            case OFF -> SideMode.BOTH;
        };
    }

    final String flowText() {
        return switch (mode) {
            case BOTH -> "In and out";
            case IMPORT -> "Input only";
            case EXPORT -> "Output only";
            case OFF -> "Sealed";
        };
    }

    final String flowHint() {
        return switch (mode) {
            case BOTH -> "Wrench this block for output on all open pipes, or set one pipe end";
            case EXPORT -> "Open pipes draw here · Wrench this block for input";
            case IMPORT -> "Wrench this block to seal, or an open pipe end to draw";
            case OFF -> "Wrench this block to restore each pipe end's saved setting";
        };
    }
}
