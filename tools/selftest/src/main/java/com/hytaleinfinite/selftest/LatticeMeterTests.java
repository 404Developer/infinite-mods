package com.hytaleinfinite.selftest;

import com.google.gson.JsonParser;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.NetworkTool;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Set;
import java.util.zip.ZipFile;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Compare two viewers of the same supply, including saved units and scoped reports. */
record LatticeMeterTests(SelfTest test,World world,int x,int y,int z) {
    private static final Set<String> RIGHT=Set.of("lattice.inspect");
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice meter • "+text); }
    private Device controller() { return Device.at(world,x+1,y,z); }

    void run(boolean resume,Runnable done) {
        if (!resume) {
            String[] line={"Resonance_Generator","Controller","Smart_Cable","Interface"};
            for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],UP);
        }
        var reader=new PretendPlayer(173);
        var other=new PretendPlayer(174);
        reader.join();
        other.join();
        test.when(()->reader.hasJoined() && other.hasJoined() && controller()!=null && controller().online(),1200,()->{
            if (!check(reader.hasJoined() && other.hasJoined() && controller()!=null && controller().online(),
                "two readers on a powered Controller")) { done.run(); return; }
            for (var p:java.util.List.of(reader,other)) {
                p.keepUp(true);
                p.stand(x+1.5,y+1,z+.5);
            }
            test.later(18,()->{
                open(other);
                if (resume) tool(reader,true);
                else open(reader);
                test.later(12,()->{
                    if (resume) restored(reader,other,done);
                    else fresh(reader,other,done);
                });
            });
        });
    }

    private void open(PretendPlayer p) {
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+1,y,z)));
    }

    private void tool(PretendPlayer p,boolean connected) {
        var actor=p.ref().getReference();
        var bar=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var slot=bar.getActiveSlot();
        bar.getInventory().setItemStackForSlot(slot,new ItemStack("Lattice_Network_Tool"),false);
        p.open(NetworkTool.open(p.ref(),bar.getInventory(),slot,connected ? new Vector3i(x+2,y,z) : null));
    }

    private void original(PretendPlayer other) {
        check(other.text("Hint").endsWith("0.63 E/s") && other.text("Selection").endsWith(" E stored")
            && other.text("FaceText").equals("Show FE") && !other.seen().contains("#Action"),
            "other player still uses pack E per second "+other.text("Hint"));
    }

    private void fresh(PretendPlayer p,PretendPlayer other,Runnable done) {
        // Rewire a separate grid throughout the first meter window.
        for (int i=0;i<14;i++) {
            String item=i%2==0 ? "Lattice_Glass_Cable" : "air";
            test.later(1+i*5,()->test.place(x,y,z-3,item,UP));
        }
        var fields=p.text("Summary").trim().split("\\s+");
        String id=fields.length<2 ? "missing" : fields[1];
        original(p);
        check(p.seen().contains("#Face") && p.seen().contains("#Mode"),"both unit controls on the Controller");
        p.click("Index",p.slots("Index").indexOf("1 Lattice_Interface"),false);
        test.later(4,()->{
            check(p.seen().contains("#PartRate") && p.text("PartRate").endsWith("20.00 E/s")
                && p.slots("Focus").contains("1 Lattice_Interface"),"Controller selection "+p.text("BayTitle")+" "+p.text("PartRate"));
            p.click("Face");
        });
        test.later(10,()->{
            long capacity=controller().networkEnergy().getCapacity();
            check(p.text("Selection").endsWith(" / "+(capacity*2)+" FE stored")
                && p.text("Hint").endsWith("1.25 FE/s") && p.text("FaceText").equals("Show E")
                && p.text("State").contains(" FE ") && p.text("Reply").contains("1 FE = 0.5 E"),"unrounded route cost and native capacity "+capacity+" E, "
                    +p.text("Selection")+" "+p.text("Hint")+" "+p.text("Reply"));
            check(p.text("PartRate").endsWith("40.00 FE/s"),"selected Controller part adopts display units");
            p.click("Mode");
        });
        test.later(18,()->{
            check(p.text("Hint").endsWith("0.06 FE/tick") && p.text("Cost").endsWith(" FE/tick")
                && p.text("CostMore").endsWith(" FE/tick"),"independent time selection "+p.text("Hint"));
            check(p.text("PartRate").endsWith("2.00 FE/tick"),"selected Controller part adopts time units");
            original(other);
            other.dismiss();
            p.dismiss();
        });
        test.later(26,()->{
            // Initial player joins can take long enough to fill the generator.
            // Give it a load before opening the meter so the whole sampling
            // window measures generation at full output, not idle top-ups.
            var bank=controller().networkEnergy();
            long load=Math.max(0,bank.getAmount()-500);
            check(bank.extract(load,false)==load,"headroom for full generator output, drew "+load+" E");
            tool(p,true);
        });
        test.later(36,()->{
            check(p.text("Network").endsWith(" "+id),"unrelated edits keep the same grid number "+id+" / "+p.text("Network"));
            check(p.text("Detail").endsWith("0.06 FE/tick") && p.text("UnitText").equals("Per second")
                && p.text("EnergyText").equals("Show E") && !p.seen().contains("#ExportGrid"),
                "same units in tool without export rights "+p.text("Detail"));
            p.click("Parts",p.slots("Parts").indexOf("1 Lattice_Interface"),false);
        });
        test.later(45,()->{
            check(p.text("PartRate").endsWith("2.00 FE/tick"),"Interface idle "+p.text("PartRate"));
            p.click("Parts",p.slots("Parts").indexOf("1 Lattice_Resonance_Generator"),false);
        });
        test.later(54,()->{
            check(p.text("PartRate").endsWith("40.00 FE/tick"),"generator ceiling "+p.text("PartRate"));
            test.when(()->p.text("Supply").endsWith(" FE/tick") && !p.text("Supply").endsWith(" 0.00 FE/tick"),
                3*world.getTps(),()->{
                    check(p.text("Supply").endsWith(" 40.00 FE/tick"),"measured input "+p.text("Supply"));
                    test.place(x+3,y,z+1,"Lattice_Glass_Cable",UP);
                    test.later(10,()->{
                        p.click("Parts",p.slots("Parts").indexOf("1 Lattice_Interface"),false);
                        test.later(6,()->{
                            check(!p.text("Network").endsWith(" "+id) && p.text("Capacity").endsWith(" / 24250 FE stored")
                                && p.text("Supply").endsWith(" 0.00 FE/tick"),
                                "actual bank expansion starts a new sample "+p.text("Network")+" "+p.text("Capacity")+" "+p.text("Supply"));
                            p.dismiss();
                            test.place(x+3,y,z+1,"air",UP);
                            done.run();
                        });
                    });
                });
        });
    }

    private void restored(PretendPlayer p,PretendPlayer other,Runnable done) {
        check(p.text("Detail").endsWith("0.06 FE/tick") && p.text("Capacity").endsWith(" FE stored"),
            "preferences after restart "+p.text("Detail")+" "+p.text("Capacity"));
        original(other);
        other.dismiss();
        p.click("EnergyUnits");
        test.later(8,()->{
            check(p.text("Detail").endsWith("0.03 E/tick"),"tool changes energy unit only");
            p.click("Units");
        });
        test.later(16,()->{
            check(p.text("Detail").endsWith("0.63 E/s"),"tool restores pack defaults");
            p.dismiss();
            PermissionsModule.get().addUserPermission(p.ref().getUuid(),RIGHT);
        });
        test.later(24,()->tool(p,false));
        test.later(32,()->{
            check(!p.seen().contains("#ExportGrid") && !p.seen().contains("#Units") && !p.seen().contains("#EnergyUnits"),
                "tool in air has no diagnostics controls");
            p.dismiss();
        });
        test.later(40,()->open(p));
        test.later(50,()->{
            check(p.text("Hint").endsWith("0.63 E/s") && p.seen().contains("#Action")
                && p.text("ActionText").equals("Export grid"),"Controller follows tool and checks permission");
            PermissionsModule.get().removeUserPermission(p.ref().getUuid(),RIGHT);
            p.forgetMessages();
            p.click("Action");
        });
        test.later(60,()->{
            check(p.hasPage() && p.text("Reply").contains("inspection permission") && !p.seen().contains("#Action")
                && report(p).isEmpty(),"permission removed while the panel is open "+p.text("Reply"));
            PermissionsModule.get().addUserPermission(p.ref().getUuid(),RIGHT);
            test.later(35,()->export(p,false,false,()->{
                tool(p,true);
                test.later(12,()->export(p,true,false,()->{
                    PermissionsModule.get().removeUserPermission(p.ref().getUuid(),RIGHT);
                    done.run();
                }));
            }));
        });
    }

    private String report(PretendPlayer p) {
        return p.messages().stream().filter(s->s.contains(" grids to ")).findFirst().orElse("");
    }

    void linked(PretendPlayer p,Runnable done) {
        boolean grant=!p.ref().hasPermission("lattice.inspect");
        if (grant) PermissionsModule.get().addUserPermission(p.ref().getUuid(),RIGHT);
        test.later(35,()->export(p,false,true,()->{
            if (grant) PermissionsModule.get().removeUserPermission(p.ref().getUuid(),RIGHT);
            done.run();
        }));
    }

    private void export(PretendPlayer p,boolean tool,boolean linked,Runnable next) {
        String button=tool ? "ExportGrid" : "Action";
        check(p.seen().contains("#"+button),"inspector sees "+button);
        var labels=p.text(tool ? "Network" : "Summary").trim().split("\\s+");
        String id=labels.length<3 ? "" : labels[tool ? 2 : 1];
        p.forgetMessages();
        p.click(button);
        test.when(()->!report(p).isEmpty(),360,()->{
            String msg=report(p);
            check(!p.hasPage() && !msg.isEmpty(),"export closes "+button+" and replies "+p.messages());
            if (!msg.isEmpty()) {
                var file=Path.of(msg.substring(msg.indexOf(" grids to ")+10));
                try (var zip=new ZipFile(file.toFile())) {
                    var data=new String(zip.getInputStream(zip.getEntry("grids.json")).readAllBytes(),StandardCharsets.UTF_8);
                    int count=0,rings=0;
                    var worlds=new java.util.HashSet<String>();
                    for (var w:JsonParser.parseString(data).getAsJsonArray()) {
                        for (var row:w.getAsJsonObject().getAsJsonArray("grids")) {
                            var g=row.getAsJsonObject();
                            worlds.add(w.getAsJsonObject().get("world").getAsString());
                            var peers=g.getAsJsonArray("network");
                            check(peers.size()==(linked ? 2 : 1) && peers.get(0).getAsString().equals(id),
                                "only the displayed network "+id);
                            if (!linked) check(g.getAsJsonArray("nodes").size()==4 && id.equals(g.get("serial").getAsString()),
                                "single four-node segment "+id);
                            for (var node:g.getAsJsonArray("nodes"))
                                if (node.getAsJsonObject().get("kind").getAsString().equals("Quantum_Ring")) rings++;
                            count++;
                        }
                    }
                    if (linked) check(count==2 && worlds.size()==2 && rings==32,
                        "two linked worlds, 32 rings and no unrelated grids in Controller ZIP");
                    else check(count==1 && data.contains("Resonance_Generator") && data.contains("Interface"),
                        "one complete grid in "+button+" ZIP");
                } catch (Exception e) { check(false,"reading "+file+" "+e); }
            } else if (p.hasPage()) p.dismiss();
            test.later(8,next);
        });
    }
}
