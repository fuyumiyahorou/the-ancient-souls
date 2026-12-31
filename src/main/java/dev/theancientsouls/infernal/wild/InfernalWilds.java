package dev.theancientsouls.infernal.wild;

import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** No biome spawn weights. Only a generated lair can bind a resident. */
public final class InfernalWilds {
    private static final DeferredRegister<EntityType<?>> MOBS=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister<Feature<?>> FEATURES=DeferredRegister.create(Registries.FEATURE,MOD_ID);
    private InfernalWilds() {}

    public enum Kind {
        BONE("wild_bone_dragon","rib_nest",1.95f,1.65f,82,7,6),
        LAVA("lava_dragon","lava_nest",2.15f,1.78f,96,8,9),
        BASIN("magma_behemoth","volcanic_basin",2.50f,2.20f,124,11,14);

        public final String id;
        private final double health,power,armor;
        private final Supplier<EntityType<WildGuardian>> type;
        private final Supplier<WildNest> nest;
        Kind(String id,String site,float width,float height,int health,int power,int armor) {
            this.id=id;
            this.health=health;
            this.power=power;
            this.armor=armor;
            type=MOBS.register(id,key->EntityType.Builder.<WildGuardian>of(
                    (entity,level)->new WildGuardian(entity,level,this),MobCategory.MONSTER)
                    .sized(width,height).eyeHeight(height*.77f).fireImmune().clientTrackingRange(8)
                    .updateInterval(2).build(key.toString()));
            nest=BLOCKS.registerBlock(site,WildNest::new,BlockBehaviour.Properties.of()
                    .sound(SoundType.BASALT).strength(4,9).pushReaction(PushReaction.BLOCK));
        }
        public EntityType<WildGuardian> type() { return type.get(); }
        public Block nest() { return nest.get(); }
    }

    public static void register(IEventBus bus) {
        Kind[] kinds=Kind.values();
        MOBS.register(bus);
        BLOCKS.register(bus);
        FEATURES.register("infernal_wilds",WildFeature::new);
        FEATURES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event)->{
            for (var kind:kinds) event.put(kind.type(),Monster.createMonsterAttributes()
                    .add(Attributes.MAX_HEALTH,kind.health).add(Attributes.ARMOR,kind.armor)
                    .add(Attributes.ATTACK_DAMAGE,kind.power).add(Attributes.MOVEMENT_SPEED,.24)
                    .add(Attributes.FOLLOW_RANGE,12)
                    .add(Attributes.KNOCKBACK_RESISTANCE,kind==Kind.BASIN?.85:.42).build());
        });
    }
}
