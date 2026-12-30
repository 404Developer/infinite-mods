package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.entity.entities.player.windows.ContainerBlockWindow;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.ConversionPage;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StoreKind;
import java.util.List;
import java.util.function.BiConsumer;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A kit can replace one closed native chest only while the whole quote remains current. */
final class StowageKitTests {
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean, String> check;
    private ItemContainer bar;
    private ItemPort previous;
    private MachinePermissions.Registration denial;
    private boolean vetoedAfterPayment;

    StowageKitTests(World world, PretendPlayer user, BiConsumer<Boolean, String> check) {
        this.world = world;
        this.user = user;
        this.check = check;
    }

    private static long at(int i) { return pack(2049 + i, 202, 2063); }
    private static Vector3i block(long p) { return new Vector3i(x(p), y(p), z(p)); }
    private static ItemStack ore(int i) {
        return new ItemStack("Ore_Copper", i + 1, new BsonDocument("Origin", new BsonString("Shelf " + i)));
    }

    private void put(long p, String id) {
        check.accept(Blocks.place(world, x(p), y(p), z(p), id, Direction.UP), "Place " + id);
    }

    private ItemContainer chest(long p) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x(p), y(p), z(p)).getItemContainer();
    }

    private void open(int i) {
        var p = at(i);
        var page = ConversionPage.open(world, user.ref(), block(p));
        var ref = BlockModule.getBlockEntity(world, x(p), y(p), z(p));
        check.accept(page != null, "Closed native chest accepts kit " + i + " / " + ref.getStore().getArchetype(ref));
        user.open(page);
    }

    private void setup() {
        var ref = user.ref().getReference();
        var hotbar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hotbar.setActiveSlot((byte) 0, ref, ref.getStore());
        bar = hotbar.getInventory();
        bar.clear();
        user.stand(x(at(2)) + .5, y(at(2)), z(at(2)) + 2.5);
        for (int i = 0; i < 6; i++) {
            long p = at(i);
            put(offset(p, Direction.DOWN), "Rock_Stone");
            put(p, CHEST);
            var slots = chest(p);
            slots.setItemStackForSlot((short) (slots.getCapacity() - 1), ore(i), false);
        }
        bar.setItemStackForSlot((short) 0, new ItemStack(StoreKind.kit("Field"), 2), false);
        var pos = block(at(0));
        var ordinary = bar.getItemStack((short)0);
        bar.setItemStackForSlot((short)0,ordinary.withMetadata("Owner",com.hypixel.hytale.codec.Codec.STRING,"Special"),false);
        check.accept(ConversionPage.open(world,user.ref(),pos) == null,"Do not spend a tagged Field Kit");
        bar.setItemStackForSlot((short)0,ordinary,false);
        var nativeBox = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, pos.x, pos.y, pos.z);
        var viewer = user.ref().getUuid();
        nativeBox.getWindows().put(viewer, new ContainerBlockWindow(pos.x, pos.y, pos.z,
            Blocks.rotation(world, pos.x, pos.y, pos.z).index(), Blocks.type(world, pos.x, pos.y, pos.z), chest(at(0))));
        try {
            check.accept(ConversionPage.open(world, user.ref(), pos) == null, "A chest in use cannot be converted");
        } finally {
            nativeBox.getWindows().remove(viewer);
        }
        open(0);
    }

    private void unchanged(String message) {
        check.accept(chest(at(0)) != null && bar.getItemStack((short) 0).getQuantity() == 2, message);
    }

    void play(int step) {
        switch (step) {
            case 0 -> setup();
            case 5 -> {
                chest(at(0)).setItemStackForSlot((short) 0, new ItemStack(Pack.FIELD), false);
                user.click("Convert");
            }
            case 10 -> {
                unchanged("A changed chest invalidates the preview");
                user.dismiss();
            }
            case 15 -> open(0);
            case 20 -> user.click("Convert");
            case 25 -> {
                unchanged("Refuse nested portable cargo before taking payment");
                user.dismiss();
                chest(at(0)).removeItemStackFromSlot((short) 0);
            }
            case 30 -> open(0);
            case 35 -> {
                denial = MachinePermissions.register(contact -> contact.world() == world && contact.x() == x(at(0))
                    && contact.kind() == MachinePermissions.Kind.PLACE ? MachinePermissions.Decision.DENY
                    : MachinePermissions.Decision.PASS);
                user.click("Convert");
            }
            case 40 -> {
                denial.close();
                unchanged("Placement veto preserves the kit and source");
                user.dismiss();
            }
            case 45 -> open(0);
            case 50 -> {
                denial = MachinePermissions.register(contact -> {
                    if (contact.world() == world && contact.x() == x(at(0)) && contact.z() == z(at(0))
                            && contact.kind() == MachinePermissions.Kind.PLACE && chest(at(0)).isEmpty()) {
                        vetoedAfterPayment = bar.getItemStack((short) 0).getQuantity() == 1;
                        return MachinePermissions.Decision.DENY;
                    }
                    return MachinePermissions.Decision.PASS;
                });
                user.click("Convert");
            }
            case 55 -> {
                denial.close();
                var tray = chest(at(0));
                check.accept(vetoedAfterPayment && ore(0).equals(tray.getItemStack((short) (tray.getCapacity() - 1)))
                    && ItemStack.isEmpty(tray.getItemStack((short) 0)), "Restore the same variant and gap after a late veto");
                unchanged("Refund the kit to the same slot after a late veto");
            }
            default -> {
                int k = step - 60;
                if (k < 0 || k >= 120) return;
                int i = k / 20;
                long p = at(i);
                switch (k % 20) {
                    case 0 -> {
                        previous = ItemLookup.find(world, x(p), y(p), z(p), Direction.SOUTH);
                        bar.setItemStackForSlot((short) 0, new ItemStack(StoreKind.kit(StoreKind.TIERS.get(i)), 2), false);
                        open(i);
                    }
                    case 5 -> user.click(i % 2 == 0 ? "Chest" : "Barrel");
                    case 10 -> user.click("Convert");
                    case 15 -> {
                        var cabinet = Cabinet.at(world, p);
                        check.accept(cabinet != null && bar.getItemStack((short) 0).getQuantity() == 1,
                            "Paid one kit at tier " + i + " / " + user.text("Notice"));
                        check.accept(!previous.canExtract() && previous.insert(ore(i), false) == 0,
                            "Retained native chest port expires");
                        check.accept(ConversionPage.open(world, user.ref(), block(p)) == null, "Cannot repeat a conversion");
                        verify(i);
                    }
                }
            }
        }
    }

    private void verify(int i) {
        var cabinet = Cabinet.at(world, at(i));
        var tier = StoreKind.TIERS.get(i);
        check.accept(cabinet != null && cabinet.spec().tier().equals(tier)
            && cabinet.spec().family() == (i % 2 == 0 ? StoreKind.Family.CHEST : StoreKind.Family.BARREL)
            && cabinet.contents().equals(List.of(ore(i))), "Surviving " + tier + " store and item variant");
    }

    void verify() {
        for (int i = 0; i < 6; i++) verify(i);
    }
}
