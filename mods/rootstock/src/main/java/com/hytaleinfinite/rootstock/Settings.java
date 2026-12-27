package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.item.config.container.SingleItemDropContainer;

/** Per-server balance. Publish one fully decoded snapshot before assets or worlds load. */
final class Settings {
    static volatile Settings live=new Settings();
    double inferiumDropChance=.2;
    int infusionCrystalUses=1000;
    int growthAcceleratorCooldown=10;
    double fertilizedEssenceChance=.1;
    boolean secondarySeedDrops=true;
    boolean requiresEffectiveFarmland=false;
    boolean bossDropsEssence=true;
    boolean bossDropsCognizant=true;
    boolean dragonDropsEssence=true;
    boolean dragonDropsCognizant=true;
    boolean essenceFarmlandConversion=true;
    boolean seedCraftingRecipes=false;
    boolean unbreakableSupremiumArmor=false;
    boolean awakenedSupremiumSetBonus=true;
    boolean fakePlayerWatering=true;
    boolean generateProsperityOre=true;
    boolean generateInferiumOre=true;
    boolean generateSoulstone=true;
    double souliumOreChance=.05;

    static final BuilderCodec<Settings> CODEC=BuilderCodec.builder(Settings.class,Settings::new)
        .append(new KeyedCodec<>("InferiumDropChance",Codec.DOUBLE),
            (s,v)->s.inferiumDropChance=Math.clamp(v,0,1),s->s.inferiumDropChance).add()
        .append(new KeyedCodec<>("InfusionCrystalUses",Codec.INTEGER),
            (s,v)->s.infusionCrystalUses=Math.max(10,v),s->s.infusionCrystalUses).add()
        .append(new KeyedCodec<>("GrowthAcceleratorCooldown",Codec.INTEGER),
            (s,v)->s.growthAcceleratorCooldown=Math.max(1,v),s->s.growthAcceleratorCooldown).add()
        .append(new KeyedCodec<>("FertilizedEssenceChance",Codec.DOUBLE),
            (s,v)->s.fertilizedEssenceChance=Math.clamp(v,0,1),s->s.fertilizedEssenceChance).add()
        .append(new KeyedCodec<>("SecondarySeedDrops",Codec.BOOLEAN),
            (s,v)->s.secondarySeedDrops=v,s->s.secondarySeedDrops).add()
        .append(new KeyedCodec<>("RequiresEffectiveFarmland",Codec.BOOLEAN),
            (s,v)->s.requiresEffectiveFarmland=v,s->s.requiresEffectiveFarmland).add()
        .append(new KeyedCodec<>("BossDropsEssence",Codec.BOOLEAN),
            (s,v)->s.bossDropsEssence=v,s->s.bossDropsEssence).add()
        .append(new KeyedCodec<>("BossDropsCognizant",Codec.BOOLEAN),
            (s,v)->s.bossDropsCognizant=v,s->s.bossDropsCognizant).add()
        .append(new KeyedCodec<>("DragonDropsEssence",Codec.BOOLEAN),
            (s,v)->s.dragonDropsEssence=v,s->s.dragonDropsEssence).add()
        .append(new KeyedCodec<>("DragonDropsCognizant",Codec.BOOLEAN),
            (s,v)->s.dragonDropsCognizant=v,s->s.dragonDropsCognizant).add()
        .append(new KeyedCodec<>("EssenceFarmlandConversion",Codec.BOOLEAN),
            (s,v)->s.essenceFarmlandConversion=v,s->s.essenceFarmlandConversion).add()
        .append(new KeyedCodec<>("SeedCraftingRecipes",Codec.BOOLEAN),
            (s,v)->s.seedCraftingRecipes=v,s->s.seedCraftingRecipes).add()
        .append(new KeyedCodec<>("UnbreakableSupremiumArmor",Codec.BOOLEAN),
            (s,v)->s.unbreakableSupremiumArmor=v,s->s.unbreakableSupremiumArmor).add()
        .append(new KeyedCodec<>("FakePlayerWatering",Codec.BOOLEAN),
            (s,v)->s.fakePlayerWatering=v,s->s.fakePlayerWatering).add()
        .append(new KeyedCodec<>("AwakenedSupremiumSetBonus",Codec.BOOLEAN),
            (s,v)->s.awakenedSupremiumSetBonus=v,s->s.awakenedSupremiumSetBonus).add()
        .append(new KeyedCodec<>("GenerateProsperityOre",Codec.BOOLEAN),
            (s,v)->s.generateProsperityOre=v,s->s.generateProsperityOre).add()
        .append(new KeyedCodec<>("GenerateInferiumOre",Codec.BOOLEAN),
            (s,v)->s.generateInferiumOre=v,s->s.generateInferiumOre).add()
        .append(new KeyedCodec<>("GenerateSoulstone",Codec.BOOLEAN),
            (s,v)->s.generateSoulstone=v,s->s.generateSoulstone).add()
        .append(new KeyedCodec<>("SouliumOreChance",Codec.DOUBLE),
            (s,v)->s.souliumOreChance=Math.clamp(v,0,1),s->s.souliumOreChance).add()
        .build();

    // Server-native harvest and breaking paths both roll the same table, including automated pickers.
    static final class Bonus extends SingleItemDropContainer {
        static final BuilderCodec<Bonus> CODEC=BuilderCodec.builder(Bonus.class,Bonus::new,SingleItemDropContainer.CODEC).build();
        @Override public double getWeight() {
            if(drop==null) return super.getWeight();
            if("Rootstock_Fertilized_Essence".equals(drop.getItemId())) return 100*live.fertilizedEssenceChance;
            return live.secondarySeedDrops ? super.getWeight() : 0;
        }
    }
}
