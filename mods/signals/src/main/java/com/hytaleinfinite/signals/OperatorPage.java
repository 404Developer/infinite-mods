package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.pack;

/** Where an operator sets up a Command Relay or a Prefab Relay. */
public final class OperatorPage extends BlockScreen {
    private final SignalOperator op;
    private final boolean command;
    private String text, offset, size, notice;
    private boolean filled;

    private OperatorPage(PlayerRef player, World world, Vector3i block, SignalOperator op, String id) {
        super(player, world, block, "Pages/Infinite/" + id + ".ui");
        this.op = op;
        command = OperatorBlocks.COMMAND.equals(id);
        text = op.text;
        offset = words(op.offset);
        size = words(op.size);
        notice = SignalSettings.operatorBlocks() ? op.answer : "Turned off in the server's settings";
    }

    @Nullable
    static OperatorPage placed(PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) return null;
        var store = block.getStore();
        var pos = BlockEntities.position(block, store);
        return pos == null ? null : open(player, store.getExternalData().getWorld(), pos);
    }

    @Nullable
    public static OperatorPage open(PlayerRef player, World world, Vector3i block) {
        String id = OperatorBlocks.id(world, block.x, block.y, block.z);
        var op = SignalOperator.at(world, block.x, block.y, block.z);
        if (op == null || !OperatorBlocks.COMMAND.equals(id) && !OperatorBlocks.PREFAB.equals(id)) return null;
        if (!OperatorBlocks.allowed(player)) {
            player.sendMessage(Message.translation("signals.operatorsOnly"));
            return null;
        }
        return new OperatorPage(player, world, block, op, id);
    }

    private static String words(int[] three) { return three[0] + " " + three[1] + " " + three[2]; }

    @Nullable
    private static int[] numbers(String words, int low, int high) {
        try {
            return SignalOperator.three(Arrays.stream(words.strip().split("[\\s,]+")).mapToInt(Integer::parseInt).toArray(), low, high, null);
        } catch (NumberFormatException wrong) {
            return null;
        }
    }

    /** Someone who stops being an operator loses the open screen as well. */
    @Override protected boolean isThere() {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()
            || SignalOperator.at(world, x, y, z) != op || !OperatorBlocks.allowed(playerRef)) return false;
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 144;
    }

    @Override @Nonnull protected List<String> buttons() {
        return command ? List.of("Apply", "Run") : List.of("Apply", "Run", "Mode", "Turn");
    }

    @Override @Nonnull protected List<String> textFields() { return command ? List.of("Entry") : List.of("Entry", "Offset", "Size"); }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        String kept = value.length() > SignalOperator.LONGEST ? value.substring(0, SignalOperator.LONGEST) : value;
        switch (field) {
            case "Entry" -> text = kept;
            case "Offset" -> offset = kept;
            case "Size" -> size = kept;
            default -> { }
        }
    }

    @Override protected void click(@Nonnull String button) {
        if (!isThere()) return;
        switch (button) {
            case "Mode" -> op.load = !op.load;
            case "Turn" -> op.turn = op.turn + 1 & 3;
            case "Apply", "Run" -> {
                if (!apply()) return;
                if ("Run".equals(button)) {
                    notice = null;
                    OperatorBlocks.run(world, pack(x, y, z));
                }
            }
            default -> { return; }
        }
        BlockEntities.markChanged(world, x, y, z);
    }

    private boolean apply() {
        String entry = text.strip();
        if (!command) {
            var from = numbers(offset, -SignalOperator.REACH, SignalOperator.REACH);
            var across = numbers(size, 1, SignalOperator.SIZE);
            if (!PrefabRun.NAME.matcher(entry).matches()) {
                notice = "Use only letters, digits, - and _ in the name";
                return false;
            }
            if (from == null || across == null) {
                notice = from == null ? "The corner needs three whole numbers, -64 to 64" : "The size needs three whole numbers, 1 to 64";
                return false;
            }
            op.offset = from;
            op.size = across;
        }
        if (command) {
            var needs = CommandRun.needs(entry, playerRef);
            if (needs == null) {
                notice = "You may not run this command yourself";
                return false;
            }
            op.rights = needs.toArray(String[]::new);
        }
        op.text = entry;
        op.saver = playerRef.getUuid().toString();
        op.place = OperatorBlocks.place(world, pack(x, y, z));
        notice = "Set up";
        return true;
    }

    @Override protected void show(@Nonnull View view) {
        if (!filled) {
            view.inputValue("#Entry", text);
            if (!command) {
                view.inputValue("#Offset", offset);
                view.inputValue("#Size", size);
            }
            filled = true;
        }
        view.text("#Notice", notice != null ? notice : op.answer);
        view.visible("#Good", op.worked);
        if (!command) {
            view.text("#ModeText", op.load ? "Loads" : "Saves");
            view.text("#TurnText", 90 * op.turn + "°");
        }
    }
}
