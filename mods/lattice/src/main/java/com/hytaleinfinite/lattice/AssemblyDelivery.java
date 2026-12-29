package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;

/** One provider's order on a separately powered neighbouring assembler.
 * Before completion only the ingredients are real. After the last paid pulse
 * only the products are real. Breaking the machine drops exactly that stock. */
final class AssemblyDelivery {
    static final BuilderCodec<AssemblyDelivery> CODEC=BuilderCodec.builder(AssemblyDelivery.class,AssemblyDelivery::new)
        .append(new KeyedCodec<>("From",Codec.INTEGER),(a,v)->a.from=Direction.ALL[Math.clamp(v,0,5)],a->a.from.ordinal()).add()
        .append(new KeyedCodec<>("Receipt",Codec.STRING),(a,v)->a.receipt=v,a->a.receipt).add()
        .append(new KeyedCodec<>("Port",Codec.STRING),(a,v)->a.port=v,a->a.port).add()
        .append(new KeyedCodec<>("Ingredients",JobInventory.CODEC),(a,v)->a.inputs=v,a->a.inputs).add()
        .append(new KeyedCodec<>("Products",JobInventory.CODEC),(a,v)->a.products=v,a->a.products).add()
        .build();

    private Direction from=Direction.DOWN;
    private String port="",receipt="";
    private JobInventory inputs,products=new JobInventory();

    private AssemblyDelivery() {}

    AssemblyDelivery(Device provider) {
        inputs=new JobInventory();
        from=provider.face.opposite();
        port=ProviderRules.identity(provider);
    }

    void relocate(java.util.function.UnaryOperator<String> address) { port=address.apply(port); }

    AssemblyDelivery copy() {
        var a=new AssemblyDelivery();
        a.from=from;
        a.port=port;
        a.receipt=receipt;
        a.inputs=inputs==null ? null : inputs.copy();
        a.products=products.copy();
        return a;
    }

    static Device target(Device d) {
        if (ProviderRules.all(d)) return null;
        var pos=BlockPos.offset(d.pos,d.face);
        var other=Device.at(d.grid.world,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
        return other!=null && other.grid!=d.grid && other.assembler() && other.online() && other.sharedWork==null && Assembler.free(other) ? other : null;
    }

    static boolean reachable(Grid grid,CraftingRecipe recipe) {
        if (recipe==null || Processing.external(recipe)) return false;
        for (var provider:Crafting.providers(grid))
            if (target(provider)!=null && Crafting.offers(provider,recipe)) return true;
        return false;
    }

    int change(JobInventory staged,ItemStack key,int amount,boolean add) {
        if (add) return products.change(key,amount,true);
        int n=staged.change(key,amount,false);
        return inputs.change(key,n,true);
    }

    boolean send(Device cpu,Crafting.Plan plan,CraftingRecipe recipe) {
        var provider=plan.sender;
        var station=plan.station;
        if (!provider.online() || !ProviderRules.open(provider) || target(provider)!=station || products.entries.isEmpty()) {
            cpu.status="Check adjacent assembler";
            return false;
        }
        long count=products.entries.stream().mapToLong(Storage.Entry::amount).sum();
        if (count<=0 || count>Integer.MAX_VALUE-cpu.progress || inputs.entries.isEmpty()) {
            cpu.status="Check assembly quantities";
            return false;
        }
        boolean first=cpu.progress==0;
        var due=first ? products.copy() : cpu.expected.copy();
        if (!first) for (var part:products.entries)
            if (due.change(part.sample(),(int)part.amount(),true)!=part.amount()) return false;
        var result=Crafting.pay(cpu.grid,plan);
        if (!result.isEmpty()) { cpu.status=result; return false; }
        station.assembly=this;
        station.progress=0;
        station.status="Provider order";
        receipt=java.util.UUID.randomUUID().toString();
        if (first) {
            cpu.process=recipe.getId();
            cpu.destination=station.pos;
            cpu.receiptPort=port;
            cpu.assemblyReceipt=receipt;
        } else QuantumProcess.appendAssembly(cpu,recipe,station.pos,port,receipt,products);
        cpu.expected=due;
        cpu.progress+=(int)count;
        cpu.status="Waiting for assembler";
        // Bucket refunds may precede the main output in the payment log.
        // A repair, on the other hand, returns a tool with a specific wear value.
        ProviderRules.sent(provider,recipe instanceof ToolRepair
            ? products.entries.getFirst().sample() : Crafting.output(recipe));
        station.changed();
        cpu.changed();
        return true;
    }

    // An inactive section is not a broken machine. Only retire the request
    // once the destination is loaded and no longer owns this exact order.
    static boolean follow(Device cpu,long pos,String receipt) {
        var world=cpu.grid.world;
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        if (Blocks.sectionRef(world,x,y,z)==null) { cpu.status="Waiting for assembler area"; return true; }
        var station=Device.at(world,x,y,z);
        if (station!=null && station.assembly!=null && receipt.equals(station.assembly.receipt)) {
            cpu.status="Waiting for assembler";
            return true;
        }
        Crafting.cancel(cpu);
        cpu.status="Assembly interrupted. Check machine drops";
        return false;
    }

    void tick(Device station,int pulses) {
        if (inputs!=null) {
            int speed=Assembler.advance(station);
            for (int i=0;i<pulses;i++) {
                if (!station.grid.pay(Assembler.pulseCost(speed))) {
                    station.assemblyBlocked=true;
                    station.status="Waiting for power";
                    return;
                }
                Assembler.ran(station);
                station.progress+=speed;
                if (station.progress>=100) {
                    station.progress=0;
                    inputs=null;
                    station.changed();
                    break;
                }
                station.status="Provider order   /   "+station.progress+"%";
                station.persist();
            }
        }
        if (inputs!=null) return;
        station.assemblyBlocked=true;
        station.status="Waiting for provider";
        long pos=BlockPos.offset(station.pos,from);
        var d=Device.facing(station.grid.world,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos),from.opposite());
        if (d==null || !d.provider() || !d.online() || !port.equals(ProviderRules.identity(d))) return;
        boolean changed=false;
        for (var entry:List.copyOf(products.entries)) {
            var sample=entry.sample();
            int amount=(int)entry.amount();
            var id=FluidParcel.fluid(sample);
            int moved=id==null ? d.port(from.opposite()).insert(sample.withQuantity(amount),false)
                : d.fluidPort(from.opposite()).insert(id,amount,false);
            if (moved>0) {
                products.change(sample,moved,false);
                changed=true;
            }
        }
        if (products.entries.isEmpty()) {
            station.assembly=null;
            station.assemblyBlocked=false;
            station.status="Assembled";
        }
        if (changed) station.changed();
    }

    boolean returning() { return inputs==null; }

    List<ItemStack> display(boolean output) {
        var shown=new ArrayList<ItemStack>();
        var stock=output ? products : inputs;
        if (stock!=null) for (var entry:stock.entries) {
            if (shown.size()>=9) break;
            var sample=entry.sample();
            String fluid=FluidParcel.fluid(sample);
            shown.add(fluid==null ? sample.withQuantity((int)entry.amount()) : FluidParcel.seal(fluid,(int)entry.amount()));
        }
        while (shown.size()<9) shown.add(ItemStack.EMPTY);
        return shown;
    }

    void drops(List<ItemStack> out) { (inputs==null ? products : inputs).drops(out); }
}
