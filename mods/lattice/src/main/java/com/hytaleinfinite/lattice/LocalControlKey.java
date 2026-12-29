package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.Options;
import com.hypixel.hytale.server.core.modules.singleplayer.SingleplayerModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import static java.lang.foreign.ValueLayout.*;

/**
 * Hytale pauses gameplay InputActions inside its inventory. For the Windows
 * single-player owner only, check Ctrl while that game's window has focus.
 * No keyboard hook, background thread, input history or access for guests.
 */
final class LocalControlKey implements BooleanSupplier {
    private final ProcessHandle client;
    private final Desktop desktop;

    private LocalControlKey(ProcessHandle client, Desktop desktop) {
        this.client=client;
        this.desktop=desktop;
    }

    @Nullable static BooleanSupplier forPlayer(PlayerRef player) {
        if (!Options.getOptionSet().has(Options.SINGLEPLAYER) || !SingleplayerModule.isOwner(player)
                || !System.getProperty("os.name","").startsWith("Windows")) return null;
        Integer pid=Options.getOptionSet().valueOf(Options.CLIENT_PID);
        if (pid==null || pid<=0) return null;
        try {
            var client=ProcessHandle.of(pid).orElse(null);
            if (client==null || !client.info().command().map(Path::of)
                    .map(p->p.getFileName().toString().equalsIgnoreCase("HytaleClient.exe")).orElse(false)) return null;
            return Desktop.INSTANCE==null ? null : new LocalControlKey(client,Desktop.INSTANCE);
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    @Override public boolean getAsBoolean() {
        try {
            return client.isAlive() && desktop.foreground()==client.pid() && desktop.controlDown();
        } catch (Throwable unavailable) {
            // A focus change or an unavailable desktop must never spend a stack.
            return false;
        }
    }

    private record Desktop(MethodHandle window,MethodHandle owner,MethodHandle control) {
        private static final Desktop INSTANCE=load();

        private static Desktop load() {
            try {
                var linker=Linker.nativeLinker();
                var api=SymbolLookup.libraryLookup(Path.of(System.getenv("SystemRoot"),"System32","User32.dll"),Arena.ofAuto());
                return new Desktop(
                    linker.downcallHandle(api.find("GetForegroundWindow").orElseThrow(),FunctionDescriptor.of(ADDRESS)),
                    linker.downcallHandle(api.find("GetWindowThreadProcessId").orElseThrow(),FunctionDescriptor.of(JAVA_INT,ADDRESS,ADDRESS)),
                    linker.downcallHandle(api.find("GetAsyncKeyState").orElseThrow(),FunctionDescriptor.of(JAVA_SHORT,JAVA_INT)));
            } catch (RuntimeException | LinkageError unavailable) {
                return null;
            }
        }

        private int foreground() throws Throwable {
            var hwnd=(MemorySegment)window.invokeExact();
            if (hwnd.address()==0) return 0;
            try (var local=Arena.ofConfined()) {
                var pid=local.allocate(JAVA_INT);
                int thread=(int)owner.invokeExact(hwnd,pid);
                return thread==0 ? 0 : pid.get(JAVA_INT,0);
            }
        }

        private boolean controlDown() throws Throwable {
            // VK_CONTROL covers either side. Only the high bit is current.
            return (short)control.invokeExact(0x11)<0;
        }
    }
}
