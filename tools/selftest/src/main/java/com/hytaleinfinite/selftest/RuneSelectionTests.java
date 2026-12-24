package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.circuitry.arcane.Enchantments;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.arcane.SoulMachines;
import com.hytaleinfinite.circuitry.arcane.SoulPage;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A connected Adventure player turns every page and orders a registered design at a live Infuser. */
final class RuneSelectionTests {
    private static final String KEY = "selftest:iridescent";
    private static final String FIELD = "TestIridescent";
    private static final String PICK = "Tool_Pickaxe_Iron";
    private static final short TARGET = 0;
    private final SelfTest test;
    private final World world;
    private final PretendPlayer pilot;
    private final Vector3i at;
    private final SoulMachine infuser;
    private final SoulMachine donor;
    private final UUID owner;
    private final Runnable done;
    private GameMode previous;
    private Enchantments.Registration design, reader;
    private List<Enchantments.Design> available;

    RuneSelectionTests(SelfTest test, World world, PretendPlayer pilot, Vector3i at, SoulMachine donor, Runnable done) {
        this.test = test;
        this.world = world;
        this.pilot = pilot;
        this.at = at;
        this.infuser = SoulMachines.at(world, at.x, at.y, at.z);
        this.donor = donor;
        this.owner = pilot.ref().getUuid();
        this.done = done;
    }

    static int read(ItemStack item) {
        var rank = item.getFromMetadataOrNull(FIELD, Codec.INTEGER);
        return rank == null ? 0 : rank;
    }

    void run() {
        var actor = pilot.ref().getReference();
        previous = actor.getStore().getComponent(actor, Player.getComponentType()).getGameMode();
        if (previous != GameMode.Adventure) Player.setGameMode(actor, GameMode.Adventure, actor.getStore());
        design = Enchantments.register(new Enchantments.Design(KEY, "Iridescent", "Registered tool finish.", 2, 1,
            item -> PICK.equals(item.getItemId()), RuneSelectionTests::read,
            (item, rank) -> item.withMetadata(FIELD, Codec.INTEGER, rank)));
        reader = Enchantments.registerBook("Deco_Scroll", item -> new Enchantments.Stored(KEY, 2));
        available = Enchantments.choices();
        pilot.stand(at.x + .5, at.y, at.z + 2.5);
        var page = SoulPage.open(pilot.ref(), world, at);
        if (!test.expect(page != null && infuser != null && infuser.owner(owner) && donor.owner(owner),
                "open an Adventure player's independent Rune Infuser beside the owned donor")) {
            close();
            return;
        }
        var scroll = new ItemStack("Deco_Scroll").withMetadata(FIELD, Codec.INTEGER, 10);
        var applied = new ItemStack("Rock_Stone").withMetadata(FIELD, Codec.INTEGER, 10);
        test.expect(Enchantments.appliedAtLeast(applied, 10) && !Enchantments.appliedAtLeast(scroll, 10)
                && !Enchantments.appliedAtLeast(applied.withQuantity(2), 10)
                && !Enchantments.appliedAtLeast(applied.withMetadata(FIELD, Codec.INTEGER, 256), 10),
            "an applied full-book override counts at rank ten while a scroll, stack and corrupt rank never do");
        var book = new ItemStack(Enchantments.BOOK);
        test.expect(!infuser.accepts(0, new ItemStack("Rock_Stone")) && !infuser.accepts(0, scroll)
                && !infuser.accepts(0, book.withQuantity(2)) && infuser.input().setItemStackForSlot(TARGET, book).succeeded(),
            "the Rune Infuser accepts a blank page but excludes rocks, read-only scrolls and multiple targets");
        pilot.open(page);
        test.later(4, () -> turn(0));
    }

    private void turn(int index) {
        var selected = available.get(index);
        test.expect(selected.equals(infuser.enchantment()) && pilot.text("Selection").contains(selected.title())
                && infuser.cost() == 1 + 5 * selected.weight(),
            "the live selector and one-rank price expose " + selected.id() + " on a blank Rune Book");
        if (index + 1 < available.size()) {
            pilot.click("Choice1");
            test.later(3, () -> turn(index + 1));
            return;
        }
        var armor = new ItemStack("Armor_Iron_Chest");
        infuser.input().setItemStackForSlot(TARGET, armor);
        var forbidden = UUID.randomUUID();
        test.expect(infuser.cost() == 0 && !infuser.choose(forbidden, 1, SoulMachine.Mode.BIND)
                && KEY.equals(infuser.enchantment().id()), "swapping gear cannot buy or silently remap an incompatible design");
        pilot.click("Choice1");
        test.later(3, () -> {
            test.expect(infuser.glyph() == Glyph.GUARD && pilot.text("Selection").contains("Guard") && infuser.cost() == 6,
                "Next skips incompatible weapons, tools and powered glyphs on a chest piece");
            pilot.click("Choice0");
        });
        test.later(6, () -> {
            test.expect(infuser.glyph() == Glyph.MEND && infuser.cost() == 21,
                "Previous wraps from Guard to the final compatible armour glyph");
            var fixed = new ItemStack(Enchantments.BOOK).withMetadata("CircuitryBookDesign", Codec.STRING, KEY)
                .withMetadata("CircuitryBookRank", Codec.INTEGER, 1);
            infuser.input().setItemStackForSlot(TARGET, fixed);
            test.expect(!infuser.choose(owner, 1, SoulMachine.Mode.BIND) && KEY.equals(infuser.enchantment().id())
                    && infuser.cost() == 11, "a delayed selector click cannot redirect a partly written book");
            var pick = new ItemStack(PICK).withMetadata("Engraved", Codec.STRING, "River");
            infuser.input().setItemStackForSlot(TARGET, pick);
            pilot.click("Choice1");
        });
        test.later(10, this::order);
    }

    private void order() {
        var saved = SoulMachine.CODEC.decode(SoulMachine.CODEC.encode(infuser, new ExtraInfo()), new ExtraInfo());
        if (!test.expect(KEY.equals(saved.enchantment().id()) && saved.cost() == 6
                && pilot.text("Selection").contains("Iridescent"), "the selected provider tool recipe survives a station save")) {
            close();
            return;
        }
        var location = new Vector3d(at.x + 1.5, at.y + .5, at.z + .5);
        for (int i = donor.souls(); i < 6; i++) SoulMachines.collect(world, location);
        int before = donor.souls();
        infuser.setEnergy(6 * 512);
        pilot.click("Start");
        test.when(() -> !infuser.output().isEmpty(), 5 * world.getTps(), () -> {
            var gear = infuser.output().getItemStack(TARGET);
            test.expect(!ItemStack.isEmpty(gear) && PICK.equals(gear.getItemId()) && read(gear) == 1
                    && "River".equals(gear.getFromMetadataOrNull("Engraved", Codec.STRING)) && infuser.input().isEmpty()
                    && !infuser.running() && infuser.getAmount() == 0 && donor.souls() == before - 6,
                "Start pays six souls and 3,072 E, keeps the name and applies the chosen registered glyph exactly once");
            close();
        });
    }

    private void close() {
        reader.close();
        design.close();
        if (pilot.hasPage()) pilot.click(BlockScreen.CLOSE);
        if (previous != GameMode.Adventure) {
            var actor = pilot.ref().getReference();
            Player.setGameMode(actor, previous, actor.getStore());
        }
        test.later(4, done);
    }
}
