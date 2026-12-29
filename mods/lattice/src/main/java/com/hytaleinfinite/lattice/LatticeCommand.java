package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.util.Config;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

final class LatticeCommand extends AbstractCommandCollection {
    static final String ADMIN="lattice.admin", INSPECT="lattice.inspect";

    LatticeCommand(Config<LatticeSettings> config,Config<PanelTheme.Preferences> themes,Path path) {
        super("lattice","View channel limits and manage Lattice networks.");
        requireNoPermission();
        addSubCommand(new Channels(config));
        addSubCommand(new Grids(path));
        addSubCommand(new SpatialAdmin());
        addSubCommand(new MeteorSurvey(true,false));
        addSubCommand(new MeteorSurvey(false,false));
        addSubCommand(new Palette());
        addSubCommand(new TerminalShortcuts.Open());
        addSubCommand(new Theme(themes));
        var areas=new WorkArea(path.resolve("GuideStructures"));
        addSubCommand(areas);
        addSubCommand(new TestLayouts(areas));
        addSubCommand(new Toggle("tickmonitoring","Measure network work in the grid report.","Tick monitoring",
            ()->GridDiagnostics.session!=0,GridDiagnostics::monitor));
        addSubCommand(new Toggle("chunklogger","Log chunk arrivals and departures.","Chunk logging",
            ()->ChunkTrace.enabled,value->ChunkTrace.enabled=value));
        addSubCommand(new Logging());
    }

    static void tell(CommandContext ctx,String text) { ctx.sendMessage(Message.raw("[Lattice] "+text)); }

    private static final class Theme extends CommandBase {
        Theme(Config<PanelTheme.Preferences> config) {
            super("theme","Show your Lattice theme or choose light or dark.");
            requireNoPermission();
            for (var theme:PanelTheme.values()) {
                var choice=new CommandBase(theme.label(),"Use the "+theme.label()+" Lattice interface.") {
                    @Override protected void executeSync(CommandContext ctx) {
                        if (!(ctx.sender() instanceof com.hypixel.hytale.server.core.universe.PlayerRef viewer)) {
                            tell(ctx,"Use this in game.");
                            return;
                        }
                        try {
                            PanelTheme.select(config,viewer.getUuid(),theme);
                            tell(ctx,"Theme "+theme.label()+". Reopen the panel to apply.");
                        } catch (RuntimeException failed) { tell(ctx,"Could not save your Lattice theme."); }
                    }
                };
                choice.requireNoPermission();
                addSubCommand(choice);
            }
        }
        @Override protected void executeSync(CommandContext ctx) {
            if (ctx.sender() instanceof com.hypixel.hytale.server.core.universe.PlayerRef viewer)
                tell(ctx,"Theme "+PanelTheme.of(viewer.getUuid()).label()+". Choose light or dark.");
            else tell(ctx,"Use this in game.");
        }
    }

    private static final class Palette extends AbstractAsyncCommand {
        Palette() {
            super("palette","In Creative, receive a charged Colour Applicator with all 32 paints and solvent.");
            requireNoPermission();
        }

        @Override protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            var player=ctx.sender() instanceof com.hypixel.hytale.server.core.universe.PlayerRef p ? p : null;
            var world=player==null || player.getWorldUuid()==null ? null
                : com.hypixel.hytale.server.core.universe.Universe.get().getWorld(player.getWorldUuid());
            if (world==null) {
                tell(ctx,"Use this in game.");
                return CompletableFuture.completedFuture(null);
            }
            return CompletableFuture.runAsync(()->{
                if (!Laboratory.creative(player,world)) { tell(ctx,"Creative mode required."); return; }
                var ref=player.getReference();
                var items=InventoryComponent.getCombined(ref.getStore(),ref,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
                var tool=Paint.palette();
                if (tool==null) { tell(ctx,"Check paint supplies."); return; }
                tell(ctx,ContainerPort.of(items).insert(tool,false)==1
                    ? "Colour Applicator loaded with two Energy Cards, 128 of each paint and 128 Solvent." : "Inventory full.");
            },world);
        }
    }

    private static final class Channels extends CommandBase {
        Channels(Config<LatticeSettings> config) {
            super("channelmode","Show the current limits or select a channel mode.");
            requireNoPermission();
            for (var mode:ChannelMode.values()) {
                var choice=new CommandBase(mode.label(),mode.description()) {
                    @Override protected void executeSync(CommandContext c) {
                        try {
                            LatticeSettings.set(config,mode);
                            tell(c,"Channel mode "+mode.label()+". "+mode.description());
                        } catch (RuntimeException failed) { tell(c,"Could not save Lattice settings."); }
                    }
                };
                choice.requirePermission(ADMIN);
                addSubCommand(choice);
            }
        }
        @Override protected void executeSync(CommandContext c) {
            var mode=LatticeSettings.mode();
            tell(c,"Channel mode "+mode.label()+". "+mode.description());
        }
    }

    private static final class Logging extends CommandBase {
        Logging() {
            super("logging","Inspect or change the current Lattice logging session.");
            requirePermission(ADMIN);
            for (var topic:LatticeTrace.values()) {
                String label=topic.label();
                addSubCommand(new Toggle(label,"Temporarily change "+label+" logging.",label+" logging",
                    ()->topic.enabled,enabled->topic.enabled=enabled));
            }
        }
        @Override protected void executeSync(CommandContext c) {
            var settings=new java.util.StringJoiner(", ");
            for (var topic:LatticeTrace.values()) settings.add(topic.label()+" "+(topic.enabled ? "on" : "off"));
            tell(c,"Session logging   /   "+settings);
        }
    }

    private static final class Toggle extends CommandBase {
        private final String caption;
        private final java.util.function.BooleanSupplier read;
        Toggle(String name,String description,String caption,java.util.function.BooleanSupplier read,
               java.util.function.Consumer<Boolean> set) {
            super(name,description);
            if (name.equals("tickmonitoring")) addAliases("tickmonitor");
            this.caption=caption;
            this.read=read;
            requirePermission(ADMIN);
            addUsageVariant(new CommandBase(description) {
                private final RequiredArg<Boolean> flag=withRequiredArg("enabled","true or false",ArgTypes.BOOLEAN);
                { requirePermission(ADMIN); }
                @Override protected void executeSync(CommandContext c) {
                    set.accept(c.get(flag));
                    Toggle.this.executeSync(c);
                }
            });
        }

        @Override protected void executeSync(CommandContext c) {
            tell(c,caption+(read.getAsBoolean() ? " on" : " off"));
        }
    }

    private static final class Grids extends AbstractAsyncCommand {
        Grids(Path path) {
            super("grids","Locate the twelve busiest or largest loaded networks.");
            requirePermission(INSPECT);
            addSubCommand(new Export(path));
        }
        @Override protected CompletableFuture<Void> executeAsync(CommandContext c) {
            return GridDiagnostics.survey(c,null,0);
        }
    }

    private static final class Export extends AbstractAsyncCommand {
        private final Path path;
        Export(Path path) {
            super("export","Write a grid report on the server, optionally for one network.");
            this.path=path;
            requirePermission(INSPECT);
            addUsageVariant(new AbstractAsyncCommand("Export one network and its quantum links.") {
                private final RequiredArg<String> id=withRequiredArg("grid","Grid number",ArgTypes.STRING);
                { requirePermission(INSPECT); }
                @Override protected CompletableFuture<Void> executeAsync(CommandContext c) {
                    try {
                        long value=Long.parseLong(c.get(id));
                        if (value>0) return GridDiagnostics.survey(c,path,value);
                    } catch (NumberFormatException ignored) {}
                    tell(c,"Use a positive grid number from /lattice grids.");
                    return CompletableFuture.completedFuture(null);
                }
            });
        }
        @Override protected CompletableFuture<Void> executeAsync(CommandContext c) {
            return GridDiagnostics.survey(c,path,0);
        }
    }
}
