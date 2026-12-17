package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

final class SignPage extends BlockScreen {
    private final Instrument sign;
    private WorkshopSign original;
    private final String[] drafts = new String[WorkshopSign.ROWS];
    private String hint = "Leave a field empty to keep its current text";
    private boolean clearing;

    private SignPage(PlayerRef player, World world, Vector3i pos, Instrument sign) {
        super(player, world, pos, "Pages/Infinite/Kinetic_Workshop_Sign.ui");
        this.sign = sign;
        original = sign.sign;
    }

    @Nullable
    static SignPage open(PlayerRef player, World world, Vector3i pos) {
        var sign = Instrument.at(world, pos.x, pos.y, pos.z);
        return sign == null || !Instruments.SIGN.equals(Instruments.block(world, pos.x, pos.y, pos.z))
            ? null : new SignPage(player, world, pos, sign);
    }

    @Override protected boolean isThere() {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return false;
        var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return transform != null && transform.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 144
            && sign == Instrument.at(world, x, y, z) && sign.sign == original
            && Instruments.SIGN.equals(Instruments.block(world, x, y, z));
    }

    @Override @Nonnull protected List<String> buttons() { return List.of("Save", "Clear"); }
    @Override @Nonnull protected List<String> textFields() { return List.of("Draft0", "Draft1", "Draft2", "Draft3"); }
    @Override protected boolean requiresCurrentView(@Nonnull String name) { return true; }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        int index = textFields().indexOf(field);
        if (index < 0) return;
        clearing = false;
        drafts[index] = value;
        hint = original.edit(drafts) == null ? "Use display letters, digits or . , : - + / ? ! % # > = *" : "Save to update the sign";
    }

    @Override protected void click(@Nonnull String key) {
        if (!isThere()) return;
        WorkshopSign next;
        if ("Clear".equals(key)) {
            if (!clearing) {
                clearing = true;
                hint = "Press Erase all again to clear the sign";
                return;
            }
            next = WorkshopSign.EMPTY;
            Arrays.fill(drafts, null);
        } else if ("Save".equals(key)) {
            next = original.edit(drafts);
        } else return;
        clearing = false;
        if (next == null) {
            hint = "Check the replacement lines";
            return;
        }
        original = sign.sign = next;
        BlockEntities.markChanged(world, x, y, z);
        hint = "Saved";
    }

    @Override protected void show(@Nonnull View view) {
        for (int row = 0; row < WorkshopSign.ROWS; row++) view.text("#Line" + row, original.lines().get(row));
        String address = original.address();
        view.text("#Address", address.isEmpty() ? "No postal address" : "Postal address · " + address);
        view.text("#Hint", hint);
    }
}
