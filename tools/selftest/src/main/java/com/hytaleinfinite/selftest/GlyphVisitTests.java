package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

record GlyphVisitTests(SelfTest test,World world,PretendPlayer visitor,int x,int y,int z) {
    private void check(boolean pass,String label) { test.expect(pass,"Glyph / "+label); }
    private CompletableFuture<Void> command(String s) {
        return CommandManager.get().handleCommand(visitor.ref(),"glyph "+s);
    }
    void run(Runnable next) {
        var permissions=PermissionsModule.get();
        var id=visitor.ref().getUuid();
        var granted=Set.of("infinite.glyph.tp","infinite.glyph.view").stream()
            .filter(p->!visitor.ref().hasPermission(p)).collect(Collectors.toSet());
        if (!granted.isEmpty()) permissions.addUserPermission(id,granted);
        visitor.keepUp(true);
        Runnable finish=()->{
            if (visitor.hasPage()) visitor.dismiss();
            if (!granted.isEmpty()) permissions.removeUserPermission(id,granted);
            visitor.stand(x+12.5,y+1,z+11.5);
            next.run();
        };
        var other=Universe.get().getWorld("farshore");
        if (other==null) { check(false,"remote viewer world available"); finish.run(); return; }
        int a=x+5,c=z+5;
        var ready=PeerWorld.prepare(other,a,y,c,()->{
            if (!Blocks.place(other,a,y,c,"Glyph_Rover",Direction.UP)) return false;
            var rover=GlyphNode.at(other,a,y,c);
            if (rover==null) return false;
            rover.inventory().setItemStackForSlot((short)0,new ItemStack("Ingredient_Charcoal"));
            rover.save(other,"startup.lua","""
                os.setComputerLabel("Farshore")
                assert(turtle.refuel(1))
                print("ready to move")
                assert(read()=="south")
                assert(turtle.forward())
                print("moved once")
                local _,n=os.pullEvent("key")
                assert(n==keys.f1)
                print("followed rover")
                """);
            rover.boot(other,id);
            return true;
        });
        test.when(ready::isDone,1200,()->{
            if (!test.expect(ready.getNow(false),"Glyph / remote Rover world prepared")) { finish.run(); return; }
            awaitText(other,a,c,"ready to move",ok->{
                if (!test.expect(ok,"Glyph / Rover awaiting operator")) { finish.run(); return; }
                var page=command("view @Farshore");
                test.when(()->page.isDone() && visitor.hasPage() && visitor.text("State").contains("farshore"),85,()->{
                    boolean open=visitor.hasPage() && visitor.text("State").contains("farshore");
                    check(open && visitor.text("Title").contains("REMOTE"),"view Rover across worlds / "+visitor.text("State"));
                    if (!open) { finish.run(); return; }
                    visitor.type("Command","south");
                    visitor.click("Send");
                    awaitText(other,a,c+1,"moved once",moved->{
                        check(moved && visitor.hasPage(),"remote input moved the Rover without closing the viewer");
                        if (visitor.hasPage()) visitor.click("Key16");
                        awaitText(other,a,c+1,"followed rover",heard->{
                            check(heard && visitor.hasPage(),"F1 reaches the same Rover after a move");
                            var deny=MachinePermissions.register(hit->hit.action().equals("Glyph_view")?
                                MachinePermissions.Decision.DENY:MachinePermissions.Decision.PASS);
                            test.when(()->!visitor.hasPage(),50,()->{
                                check(!visitor.hasPage(),"remote view closes on denied access");
                                deny.close();
                                if (visitor.hasPage()) visitor.dismiss();
                                travel(finish);
                            });
                        });
                    });
                });
            });
        });
    }

    private void awaitText(World other,int a,int c,String word,java.util.function.Consumer<Boolean> done) {
        PeerWorld.await(test,other,120,()->{
            var n=GlyphNode.at(other,a,y,c);
            return n!=null && n.screen().contains(word)?Boolean.TRUE:null;
        },done);
    }
    private boolean arrived() {
        var ref=visitor.ref().getReference();
        var t=ref.getStore().getComponent(ref,TransformComponent.getComponentType());
        return t.getPosition().distanceSquared(x+17.5,y+.5,z+17.5)<20;
    }
    private void travel(Runnable finish) {
        test.place(x+17,y-1,z+16,"Rock_Stone",Direction.UP);
        var policy=MachinePermissions.register(hit->hit.action().equals("Glyph_tp")?
            MachinePermissions.Decision.DENY:MachinePermissions.Decision.PASS);
        String destination="tp #"+GlyphNode.at(world,x+17,y,z+17).id();
        visitor.forgetMessages();
        var denied=command(destination);
        test.when(denied::isDone,60,()->{
            check(!arrived() && visitor.messages().stream().anyMatch(s->s.contains("Computer unavailable")),
                "claimed computer rejects travel / "+visitor.messages());
            policy.close();
            var accepted=command(destination);
            test.when(()->accepted.isDone() && arrived(),80,()->{
                check(arrived(),"operator arrives at a clear landing near the computer / "+visitor.messages());
                test.later(6,finish);
            });
        });
    }
}
