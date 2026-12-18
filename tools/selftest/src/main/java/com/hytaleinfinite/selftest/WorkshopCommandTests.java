package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import org.joml.Vector3i;

final class WorkshopCommandTests {
    private WorkshopCommandTests() {}

    private static final class Sender implements CommandSender {
        final List<String> messages = new CopyOnWriteArrayList<>();
        final UUID id = UUID.randomUUID();
        final boolean inspect;

        Sender(boolean inspect) { this.inspect = inspect; }
        @Override public UUID getUuid() { return id; }
        @Override public String getUsername() { return inspect ? "Surveyor" : "Visitor"; }
        @Override public boolean hasPermission(String name) { return inspect && "kinetic.inspect".equals(name); }
        @Override public boolean hasPermission(String name, boolean fallback) { return hasPermission(name); }
        @Override public void sendMessage(Message message) {
            messages.add(message.getRawText() == null ? message.toString() : message.getRawText());
        }
        boolean contains(String text) { return messages.stream().anyMatch(line -> line.contains(text)); }
    }

    static void run(SelfTest test, PretendPlayer reader, Vector3i speed) {
        var manager = CommandManager.get();
        var root = manager.getCommandRegistration().get("kinetic");
        var guest = new Sender(false);
        var inspector = new Sender(true);
        if (!test.expect(root != null && root.getSubCommands().keySet().containsAll(List.of("goals", "network", "settings")),
                "register workshop commands")) return;
        test.expect(root.hasPermission(guest) && root.getSubCommand("goals").hasPermission(guest)
            && !root.getSubCommand("network").hasPermission(guest) && !root.getSubCommand("settings").hasPermission(guest)
            && root.getSubCommand("network").hasPermission(inspector) && root.getSubCommand("settings").hasPermission(inspector),
            "only inspection permission grants drive locations and server settings");
        String address = speed.x + " " + speed.y + " " + speed.z;
        String command = "kinetic network " + address;
        reader.forgetMessages();
        var result = CompletableFuture.allOf(
            manager.handleCommand(reader.ref(), "kinetic goals"),
            manager.handleCommand(guest, command),
            manager.handleCommand(inspector, command),
            manager.handleCommand(inspector, "kinetic settings rAiLsPeEd"),
            manager.handleCommand(inspector, "kinetic settings FixedBlocks"),
            manager.handleCommand(inspector, "kinetic network " + (speed.x + (1 << 26)) + " " + speed.y + " " + speed.z),
            manager.handleCommand(inspector, "kinetic network 1000000 64 1000000"));
        test.later(56, () -> {
            test.expect(result.isDone() && !result.isCompletedExceptionally(), "command manager dispatch completes");
            test.expect(reader.messages().stream().anyMatch(m -> m.contains("Workshop goals") && m.contains("/ 102")),
                "player receives personal goal progress · " + reader.messages());
            test.expect(!guest.contains("RUNNING") && !guest.contains("Largest source")
                    && inspector.contains("RUNNING") && inspector.contains("16 RPM") && inspector.contains("2 blocks")
                    && inspector.contains("Largest source") && inspector.contains((speed.x - 1) + ", " + speed.y + ", " + speed.z),
                "inspect actual running network and source coordinates · " + inspector.messages);
            test.expect(inspector.contains("[Kinetic] RailSpeed = " + KineticSettings.current().railSpeed())
                    && inspector.contains("[Kinetic] BoostedRailSpeed = " + KineticSettings.current().boostedRailSpeed())
                    && inspector.contains("FixedBlocks = 0 entries"), "settings search uses current scalar values and hides lists");
            test.expect(inspector.contains("Outside the block coordinate range") && inspector.contains("area is unloaded"),
                "command rejects wrapped coordinates and never loads new chunks");
        });
    }
}
