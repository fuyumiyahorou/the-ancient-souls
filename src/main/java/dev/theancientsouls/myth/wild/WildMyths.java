package dev.theancientsouls.myth.wild;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class WildMyths {
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    public static final Supplier<EntityType<WildMyth>> UNICORN=type("unicorn",0,1.4f,1.95f,1.66f);
    public static final Supplier<EntityType<WildMyth>> COCKATRICE=type("cockatrice",1,.95f,1.4f,1.18f);
    public static final Supplier<EntityType<WildMyth>> WYVERN=type("wyvern",2,2.1f,1.88f,1.55f);
    public static final DeferredItem<Item> PEARL=ITEMS.registerSimpleItem("unicorn_pearl");
    public static final DeferredItem<Item> IRIS=ITEMS.registerSimpleItem("cockatrice_iris");
    public static final DeferredItem<Item> PINION=ITEMS.registerSimpleItem("wyvern_pinion");
    public static final DeferredItem<MythDraught> DEW=ITEMS.register("moonlit_dew",()->new MythDraught(0));
    public static final DeferredItem<MythDraught> HIDE=ITEMS.register("granite_tonic",()->new MythDraught(1));
    public static final DeferredItem<MythDraught> LIFT=ITEMS.register("updraft_tonic",()->new MythDraught(2));

    private WildMyths() {}
    private static Supplier<EntityType<WildMyth>> type(String name,int kind,float w,float h,float eye) {
        return TYPES.register(name,key->EntityType.Builder.<WildMyth>of((type,level)->
                kind==0?new WildMyth(type,level,kind):new WildMyth.Predator(type,level,kind),
                kind==0?MobCategory.CREATURE:MobCategory.MONSTER).sized(w,h).eyeHeight(eye)
                .clientTrackingRange(9).build(key.toString()));
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if (e.getTabKey()==CreativeModeTabs.INGREDIENTS) {
                e.accept(PEARL.get()); e.accept(IRIS.get()); e.accept(PINION.get());
            }
            if (e.getTabKey()==CreativeModeTabs.FOOD_AND_DRINKS) {
                e.accept(DEW.get()); e.accept(HIDE.get()); e.accept(LIFT.get());
            }
        });
        bus.addListener((EntityAttributeCreationEvent e)->{
            for (var type:List.of(UNICORN.get(),COCKATRICE.get(),WYVERN.get())) {
                boolean serpent=type==COCKATRICE.get(),bird=type==WYVERN.get();
                e.put(type,Mob.createMobAttributes().add(Attributes.MAX_HEALTH,serpent?24:bird?48:34)
                        .add(Attributes.ARMOR,serpent?2:4).add(Attributes.ATTACK_DAMAGE,serpent?5:bird?9:1)
                        .add(Attributes.STEP_HEIGHT,1).add(Attributes.MOVEMENT_SPEED,bird?.26:.3)
                        .add(Attributes.FOLLOW_RANGE,bird?30:18).build());
            }
        });
        bus.addListener((RegisterSpawnPlacementsEvent e)->{
            for (var type:List.of(UNICORN.get(),COCKATRICE.get(),WYVERN.get()))
                e.register(type,SpawnPlacementTypes.ON_GROUND,Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        (t,world,reason,at,rng)->world.getLevel().dimension()==Level.OVERWORLD
                                && ground(t,world,at) && (t==UNICORN.get()?world.getRawBrightness(at,0)>8
                                :world.getDifficulty()!=Difficulty.PEACEFUL),
                        RegisterSpawnPlacementsEvent.Operation.REPLACE);
        });
    }

    static boolean ground(EntityType<?> type,LevelReader world,BlockPos at) {
        var block=world.getBlockState(at.below());
        if (type==UNICORN.get()) return block.is(Blocks.GRASS_BLOCK);
        if (!world.canSeeSky(at)) return false;
        if (type==COCKATRICE.get()) return block.is(BlockTags.SAND) || block.is(Blocks.GRASS_BLOCK)
                || block.is(Blocks.COARSE_DIRT) || block.is(BlockTags.BADLANDS_TERRACOTTA);
        return at.getY()>=90 && (block.is(BlockTags.BASE_STONE_OVERWORLD) || block.is(Blocks.GRASS_BLOCK)
                || block.is(Blocks.GRAVEL) || block.is(Blocks.SNOW_BLOCK));
    }
}
