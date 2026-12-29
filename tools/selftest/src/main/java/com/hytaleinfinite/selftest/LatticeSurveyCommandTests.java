package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Meteorites;
import java.util.Set;

/** Seed a palette-only vault as if imported from an old world, without a
 * placement event. A rebuild must find the vault, then forget a cleared one. */
record LatticeSurveyCommandTests(SelfTest test,World world,int x,int y,int z,PretendPlayer player) {
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice compass audit • "+label); }
    private boolean has(String text) { return player.messages().stream().anyMatch(s->s.contains(text)); }

    private void command(String input,String answer,Runnable done) {
        player.forgetMessages();
        var future=CommandManager.get().handleCommand(player.ref(),"lattice "+input);
        test.when(future::isDone,600,()->{
            boolean ok=future.isDone() && !future.isCompletedExceptionally() && has(answer);
            check(ok,input+"   /   "+(ok ? answer : player.messages()));
            done.run();
        });
    }

    private void write(int id) {
        Blocks.section(world,x,y,z).set(ChunkUtil.indexBlock(x,y,z),id,RotationTuple.NONE_INDEX,FillerBlockUtil.NO_FILLER);
    }

    private boolean present() {
        var found=Meteorites.nearest(world,x,z);
        return found!=null && found.confirmed() && found.x()==x && found.y()==y && found.z()==z;
    }

    void cold(boolean resume,Runnable done) {
        int far=x+1792;
        var offsite=new LatticeSurveyCommandTests(test,world,far,y,z,player);
        if (!resume) {
            var first=PeerWorld.prepare(world,far,y,z,()->{
                offsite.write(BlockType.getAssetMap().getIndexOrDefault("Lattice_Meteor_Core",-1));
                var ref=Blocks.sectionRef(world,far,y,z);
                ref.getStore().getComponent(ref,com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection.getComponentType()).markNeedsSaving();
                return true;
            });
            test.when(first::isDone,400,()->{
                check(first.getNow(false) && !offsite.present(),"old core inserted without index");
                done.run();
            });
            return;
        }
        check(Blocks.section(world,far,y,z)==null && !offsite.present(),"cold column before repair");
        var perms=PermissionsModule.get();
        var rights=Set.of("lattice.admin");
        boolean grant=!player.ref().hasPermission("lattice.admin");
        if (grant) perms.addUserPermission(player.ref().getUuid(),rights);
        command("compass rebuild","Compass rebuilt",()->{
            check(Blocks.section(world,far,y,z)==null && offsite.present(),"indexed cold column, stayed unloaded "+player.messages());
            if (grant) perms.removeUserPermission(player.ref().getUuid(),rights);
            done.run();
        });
    }

    void run(Runnable done) {
        var perms=PermissionsModule.get();
        var id=player.ref().getUuid();
        var rights=Set.of("lattice.admin");
        var root=CommandManager.get().getCommandRegistration().get("lattice");
        boolean grant=!player.ref().hasPermission("lattice.admin");
        check(!grant || (!root.getSubCommand("compass").hasPermission(player.ref())
            && !root.getSubCommand("testmeteorites").hasPermission(player.ref())),"restricted survey commands");
        if (grant) perms.addUserPermission(id,rights);
        player.stand(x+2.5,y,z+.5);
        var previous=Blocks.type(world,x,y,z);
        if (!check(previous==BlockType.EMPTY,"clear space for old vault")) {
            if (grant) perms.removeUserPermission(id,rights);
            done.run();
            return;
        }
        int bottom=Math.floorDiv(y,ChunkUtil.SIZE)*ChunkUtil.SIZE;
        String range="Y "+bottom+"–"+(bottom+ChunkUtil.SIZE-1);
        write(BlockType.getAssetMap().getIndexOrDefault("Lattice_Meteor_Core",-1));
        Runnable finish=()->{
            if (grant) perms.removeUserPermission(id,rights);
            done.run();
        };
        Runnable report=()->command("testmeteorites","Checked 40401 columns",finish);
        command("tickmonitor","Tick monitoring",()->command("compass",range,()->{
            check(has("1 live") && !present(),"detect a live but not yet indexed core");
            command("compass rebuild","Compass rebuilt",()->{
                check(present(),"old vault discovered in live palette");
                command("compass",range,()->{
                    check(has("1 indexed"),"per-section survey hit");
                    write(BlockType.EMPTY_ID);
                    command("compass rebuild","Compass rebuilt",()->{
                        check(!present(),"forget a removed core");
                        report.run();
                    });
                });
            });
        }));
    }
}
