package dev.theancientsouls.myth.drakes;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.BossRewards;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ElementalDrakes {
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    private static final DeferredRegister<Feature<?>> SITES=DeferredRegister.create(Registries.FEATURE,MOD_ID);
    static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    public static final List<String> SPECIES=List.of("redcrag_drake","frostcrown_drake","thunderwing_drake");
    public static final List<String> ELDERS=List.of("cataclysm_drake","permafrost_drake","tempest_drake");
    private static final List<Supplier<EntityType<ElementalDrake>>> WILD=List.of(type(1,false),type(2,false));
    private static final List<Supplier<EntityType<ElementalDrake>>> BOSS=List.of(type(0,true),type(1,true),type(2,true));

    private ElementalDrakes() {}

    static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath(MOD_ID,name); }

    private static Supplier<EntityType<ElementalDrake>> type(int i,boolean elder) {
        return TYPES.register((elder?ELDERS:SPECIES).get(i),id->{
            var builder=EntityType.Builder.<ElementalDrake>of((type,world)->new ElementalDrake(type,world,i,elder),
                    MobCategory.MONSTER).sized(elder?4.6f:3.8f,elder?4.2f:3.55f).eyeHeight(elder?3.45f:2.92f)
                    .clientTrackingRange(10);
            if (i==0) builder.fireImmune();
            return builder.build(id.toString());
        });
    }

    public static EntityType<ElementalDrake> wild(int element,boolean elder) {
        return (elder?BOSS.get(element):WILD.get(element-1)).get();
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        SITES.register("elemental_roost",ElementalRoost::new);
        SITES.register(bus);
        for (int i=0;i<3;i++) {
            String name=ELDERS.get(i);
            BossIdentities.registerBoss(id(name),new BossIdentities.Identity(name,4,Level.OVERWORLD,false));
            BossRewards.register(name,ElderTreasures::reward);
        }
        DrakeEgg.register(bus);
        ElderTreasures.register();
        ITEMS.register(bus);
        bus.addListener((EntityAttributeCreationEvent event)->{
            for (var type:WILD) event.put(type.get(),ElementalDrake.attributes(false));
            for (var type:BOSS) event.put(type.get(),ElementalDrake.attributes(true));
        });
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if (e.getTabKey()==CreativeModeTabs.FUNCTIONAL_BLOCKS)
                for (int i=0;i<3;i++) e.accept(DrakeEgg.item(i));
            ElderTreasures.creative(e);
        });
    }

    static int breedingSpecies(Mob mob) {
        if (mob instanceof RedcragDrake) return 0;
        return mob instanceof ElementalDrake drake && !drake.elder() ? drake.element() : -1;
    }
}
