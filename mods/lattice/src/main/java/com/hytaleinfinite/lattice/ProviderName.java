package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hytaleinfinite.api.world.StorageTransfer;

/** Keep custom labels on provider and CPU hardware. Patterns remain separate drops. */
final class ProviderName {
    private ProviderName() {}

    static String read(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return "";
        var display=stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        String text=display==null || display.getName()==null ? null : display.getName().getRawText();
        // Two Name Press plates may contribute 32 characters each plus a space.
        return text==null || text.length()>65 || text.chars().anyMatch(Character::isISOControl) ? "" : text.strip();
    }

    private static ItemStack write(ItemStack stack,String value) {
        var display=stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var description=display==null ? null : display.getDescription();
        var name=value.isEmpty() ? null : Message.raw(value);
        return stack.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            name==null && description==null ? null : new ItemDisplayMetadata(name,description));
    }

    static void mount(Device d,ItemStack stack) {
        if (!d.provider() || d.socket==stack) return;
        String label=read(stack);
        boolean legacy=d.socket==null && !d.address.isEmpty() && label.isEmpty();
        d.socket=stack;
        if (legacy) save(d);
        else d.address=label;
    }

    static void save(Device d) {
        if (d.host==null || d.host.part(d.face)!=d) return;
        short slot=(short)d.face.ordinal();
        var physical=d.host.bays().getItemStack(slot);
        if (ItemStack.isEmpty(physical) || physical!=d.socket || read(physical).equals(d.address)) return;
        d.socket=write(physical,d.address);
        d.host.bays().setItemStackForSlot(slot,d.socket,false);
    }

    static void harvest(World world,long pos,Device d) {
        if (d.address.isEmpty() || StorageTransfer.moving(world,pos)) return;
        String label=d.address;
        BlockDrops.prepare(world,pos,s->s.getItemId().equals("Lattice_"+d.kind),s->write(s,label));
    }
}
