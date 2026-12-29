package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Direction;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.List;
import org.joml.Vector3i;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.CompletableFuture;

import static com.hytaleinfinite.lattice.LatticeCommand.tell;

/** A fixed-size creative building stage. Files use the spatial palette and
 * cargo codec so asset indexes, viewers and live device handles never escape. */
final class WorkArea extends AbstractCommandCollection {
    private static final int SIZE=16;
    private final Path folder;

    WorkArea(Path folder) {
        super("workarea","Build and record 16 × 16 × 16 demonstrations from the northwest corner.");
        requirePermission(LatticeCommand.ADMIN);
        this.folder=folder;
        addSubCommand(new Controls());
        addSubCommand(new Action("create","Build a marked floor southeast of your feet.",false));
        addSubCommand(new Action("save","Save the demonstration under a name.",true));
        addSubCommand(new Action("load","Load a named demonstration into an empty area.",true));
        addSubCommand(new Action("clear","Back up the demonstration and empty the area.",false));
        addSubCommand(new Action("undo","Recover your last cleared demonstration.",false));
    }

    private final class Action extends AbstractAsyncCommand {
        private final String action;
        private final RequiredArg<String> file;

        Action(String action,String help,boolean named) {
            super(action,help);
            requirePermission(LatticeCommand.ADMIN);
            this.action=action;
            file=named ? withRequiredArg("name","Up to 32 letters, digits, underscores or hyphens",ArgTypes.STRING) : null;
        }

        @Override protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            return dispatch(ctx,action,file==null ? null : ctx.get(file));
        }
    }

    CompletableFuture<Void> dispatch(CommandContext ctx,String action,String key) {
        var user=ctx.sender() instanceof PlayerRef player ? player : null;
        var world=user==null || user.getWorldUuid()==null ? null : Universe.get().getWorld(user.getWorldUuid());
        if (world==null) {
            tell(ctx,"Use this from the northwest corner in game.");
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.runAsync(()->tell(ctx,perform(world,user,action,key)),world);
    }

    private final class Controls extends AbstractAsyncCommand {
        Controls() {
            super("controls","Open the work area controls from the northwest corner.");
            requirePermission(LatticeCommand.ADMIN);
        }
        @Override protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            var user=ctx.sender() instanceof PlayerRef player ? player : null;
            var world=user==null || user.getWorldUuid()==null ? null : Universe.get().getWorld(user.getWorldUuid());
            if (world==null) {
                tell(ctx,"Stand at the northwest corner in game.");
                return CompletableFuture.completedFuture(null);
            }
            return CompletableFuture.runAsync(()->{
                if (!user.hasPermission(LatticeCommand.ADMIN) || !Laboratory.creative(user,world)) {
                    tell(ctx,"Creative mode and admin permission required");
                    return;
                }
                var origin=corner(user);
                var field=new SpatialField(origin.x+1,origin.y,origin.z+1,SIZE,SIZE,SIZE,0);
                try { LabTerrain.platform(world,user,field,false); }
                catch (IOException error) { tell(ctx,error.getMessage()); return; }
                var ref=user.getReference();
                var player=ref.getStore().getComponent(ref,Player.getComponentType());
                if (player!=null) player.getPageManager().openCustomPage(ref,ref.getStore(),
                    new Panel(user,world,origin));
            },world);
        }
    }

    private static Vector3i corner(PlayerRef user) {
        var ref=user.getReference();
        var point=ref.getStore().getComponent(ref,TransformComponent.getComponentType()).getPosition();
        return new Vector3i((int)Math.floor(point.x),(int)Math.floor(point.y),(int)Math.floor(point.z));
    }

    private final class Panel extends BlockScreen {
        private String name="",pending="",reply="Enter a name to save. Load and Undo need an empty area.";

        Panel(PlayerRef user,World world,Vector3i origin) {
            super(user,world,origin,PanelTheme.page(user,"Pages/Infinite/Lattice_WorkArea.ui"));
        }

        @Override protected boolean isThere() {
            return Laboratory.creative(playerRef,world) && corner(playerRef).equals(x,y,z);
        }
        @Override protected boolean permitInput() { return playerRef.hasPermission(LatticeCommand.ADMIN); }
        @Override protected boolean requiresCurrentView(String button) { return true; }
        @Override protected List<String> buttons() { return List.of("Save","Clear","Load","Undo"); }
        @Override protected List<String> textFields() { return List.of("Name"); }

        @Override protected void input(String field,String value) {
            if (!name.equals(value)) {
                pending="";
                name=value;
                reply=name.isEmpty() ? "Undo restores the last area you cleared." : valid(name) ? "Save this build or load that name into an empty area." : BAD_NAME;
            }
        }

        @Override protected void click(String button) {
            if (!buttons().contains(button)) return;
            boolean confirm=pending.equals(button);
            pending="";
            boolean named=button.equals("Load") || button.equals("Save");
            if (named && !valid(name)) { reply=BAD_NAME; return; }
            if (!confirm && (button.equals("Clear") || button.equals("Save") && Files.exists(scene(name)))) {
                pending=button;
                reply=button.equals("Clear") ? "Confirm to back up and clear this area." : "Confirm to replace "+name+".";
                return;
            }
            reply=perform(world,playerRef,button.toLowerCase(java.util.Locale.ROOT),named ? name : null);
        }

        @Override protected void show(View view) {
            view.text("#Origin","X "+(x+1)+"    Y "+y+"    Z "+(z+1)+"       /       16 × 16 × 16");
            view.text("#SaveText",pending.equals("Save") ? "Confirm save" : "Save");
            view.text("#ClearText",pending.equals("Clear") ? "Confirm clear" : "Clear");
            view.text("#Reply",reply);
        }
    }

    private static final String BAD_NAME="Use 1 to 32 letters, digits, underscores or hyphens.";
    private static boolean valid(String key) { return key.matches("[a-zA-Z0-9_-]{1,32}"); }
    private Path scene(String key) { return folder.resolve("scene-"+key+".lattice"); }

    private String perform(World world,PlayerRef user,String action,String key) {
        if (key!=null && !valid(key)) return BAD_NAME;
        Path path=key==null ? folder.resolve("undo-"+user.getUuid()+".lattice") : scene(key);
        try { return edit(world,user,action,path,key); }
        catch (java.nio.file.NoSuchFileException e) { return "No saved demonstration found."; }
        catch (java.nio.file.FileSystemException e) { return "Could not access the demonstration folder."; }
        catch (IOException e) { return e.getMessage(); }
    }

    static boolean northEdge(PlayerRef user,Vector3i p) {
        var origin=corner(user);
        return p.x>origin.x && p.x<=origin.x+SIZE && p.y==origin.y-1 && p.z==origin.z;
    }

    private static String edit(World world,PlayerRef player,String action,Path file,String name) throws IOException {
        if (!player.hasPermission(LatticeCommand.ADMIN) || !Laboratory.creative(player,world))
            return "Creative mode and admin permission required";
        var origin=corner(player);
        int x=origin.x+1,y=origin.y,z=origin.z+1;
        var area=new SpatialField(x,y,z,SIZE,SIZE,SIZE,0);
        boolean create=action.equals("create");
        boolean setup=action.equals("setup");
        if (!create && !setup) LabTerrain.platform(world,player,area,false);
        try (var site=new SpatialTransfer.Site(world,area,null,null,player.getUuid(),false)) {
            var before=site.received;
            if (!before.drops.isEmpty()) return "Pick up loose items before editing the area";
            int count=0;
            for (int i=0;i<before.states.length;i++) {
                long state=before.states[i];
                if (SpatialContents.type(state)==BlockType.EMPTY_ID && SpatialContents.liquid(state)==0) continue;
                count++;
                if (!MachinePermissions.registered()) continue;
                var block=BlockType.getAssetMap().getAsset(SpatialContents.type(state));
                var contact=new MachinePermissions.Contact(world,player.getUuid(),x+i%SIZE,y+i/SIZE/SIZE,z+i/SIZE%SIZE,
                    Direction.UP,MachinePermissions.Kind.USE,"Lattice_Lab_Builder",block,ItemStack.EMPTY,block.getId());
                if (MachinePermissions.check(contact)==MachinePermissions.Decision.DENY) return "Access denied";
            }
            if (action.equals("save") || action.equals("clear")) {
                if (count==0) return "The work area is empty";
                boolean clear=action.equals("clear");
                var empty=new SpatialContents(area.volume());
                if (clear) site.validate(empty);
                save(file,before.payload(area));
                if (!clear) return "Saved "+count+" occupied spaces";
                site.stage(empty,null);
                site.commit();
                return "Cleared "+count+" occupied spaces. Use workarea undo to recover them.";
            }
            if (count!=0) return "Clear the destination first";
            if (create) return LabTerrain.platform(world,player,area,true);
            var restored=setup ? TestLayouts.layout(name,area) : null;
            boolean builtIn=restored!=null;
            if (!builtIn) {
                if (Files.size(file)>SpatialContents.MAX_TEXT) return "Demonstration is too large";
                restored=SpatialContents.decode(Files.readString(file),area);
            }
            if (!restored.drops.isEmpty()) return "Loose items cannot be loaded into a demonstration";
            LabTerrain floor=null;
            if (setup) {
                boolean empty=com.hytaleinfinite.api.world.Blocks.type(world,area.x(),area.y()-1,area.z())==BlockType.EMPTY;
                floor=LabTerrain.platformPlan(world,player,area,empty);
            }
            site.stage(restored,null);
            if (builtIn && !TestGallery.equip(world,area,name)) TestLayouts.equip(world,area,restored);
            if (floor!=null) {
                String applied=floor.apply();
                if (!applied.startsWith("Changed ")) throw new IOException(applied);
            }
            site.commit();
            return setup ? TestLayouts.finish(player,name) : "Loaded demonstration at "+x+", "+y+", "+z;
        }
    }

    private static void save(Path path,String payload) throws IOException {
        Files.createDirectories(path.getParent());
        var pending=Files.createTempFile(path.getParent(),"building-",".tmp");
        try {
            Files.writeString(pending,payload);
            Files.move(pending,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(pending); }
    }
}
