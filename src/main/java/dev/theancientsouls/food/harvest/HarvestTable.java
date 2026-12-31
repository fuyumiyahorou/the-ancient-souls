package dev.theancientsouls.food.harvest;

import com.mojang.serialization.MapCodec;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.world.Climate.Season;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemNameBlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Eight local sowing windows. Food still owns the single maturity roll and farming skill. */
@EventBusSubscriber(modid=MOD_ID)
public final class HarvestTable {
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private static final String ACTIVE=MOD_ID+":meal_effect";
    private static final String TEXT="harvest."+MOD_ID+".";
    private static final String ENTITY="entity."+MOD_ID+".";
    public static final DeferredItem<Item> HEART_PIE=ITEMS.register("heart_pie",()->new Item(
            new Item.Properties().stacksTo(16).food(new FoodProperties.Builder().nutrition(7)
                    .saturationModifier(.5f).alwaysEdible().build())) {
        @Override public ItemStack finishUsingItem(ItemStack stack,Level world,LivingEntity eater) {
            if (!world.isClientSide && (!(eater instanceof ServerPlayer p) || !Potential.canEatHeartPie(p))) return stack;
            return super.finishUsingItem(stack,world,eater);
        }
    });
    private HarvestTable() {}

    public enum Field {
        RADISH(Season.SPRING,Season.THAW),
        PEA(Season.SPRING,Season.WET),
        TOMATO(Season.SUMMER,Season.WET),
        MAIZE(Season.SUMMER,Season.DRY),
        ONION(Season.AUTUMN,Season.DRY),
        OAT(Season.AUTUMN,Season.SHORT_SUMMER),
        CABBAGE(Season.WINTER,Season.LONG_WINTER),
        LEEK(Season.WINTER,Season.THAW);
        public final String id=name().toLowerCase(Locale.ROOT);
        final Season mild,regional;
        public final DeferredBlock<FieldCrop> crop;
        public final DeferredItem<ItemNameBlockItem> seeds;
        public final DeferredItem<Item> produce,roasted;
        Field(Season mild,Season regional) {
            this.mild=mild;
            this.regional=regional;
            crop=BLOCKS.register(id+"_crop",()->new FieldCrop(BlockBehaviour.Properties.ofFullCopy(Blocks.WHEAT),this));
            seeds=ITEMS.register(id+"_seeds",()->new Seed(this));
            produce=ITEMS.registerSimpleItem(id,food(2,.22f,false));
            roasted=ITEMS.registerSimpleItem("roasted_"+id,food(4,.45f,false));
        }
    }
    public static final class FieldCrop extends CropBlock {
        public final Field field;
        private final MapCodec<FieldCrop> codec;
        private FieldCrop(Properties properties,Field field) {
            super(properties);
            this.field=field;
            codec=simpleCodec(p->new FieldCrop(p,field));
        }
        @Override public MapCodec<FieldCrop> codec() { return codec; }
        @Override protected ItemLike getBaseSeedId() { return field.seeds.get(); }
    }

    private static final class Seed extends ItemNameBlockItem {
        final Field field;
        Seed(Field field) { super(field.crop.get(),new Properties()); this.field=field; }
    }
    public static int bonus(BlockState state,Season season) {
        return state.getBlock() instanceof FieldCrop c && (season==c.field.mild || season==c.field.regional)?30:0;
    }

    enum Wild {
        BOAR_MEAT(ENTITY+"bristleboar",3,8),
        BEETLE_GRUB(ENTITY+"barkbeetle",1,4),
        FRILL_MEAT(ENTITY+"sunfrill",2,5),
        STINGER_TAIL(ENTITY+"reedstinger",2,5),
        GAME_MEAT(TEXT+"source.game",3,7),
        SNARE_BUD(ENTITY+"snarebloom",2,4),
        REPTILE_MEAT(TEXT+"source.reptile",2,6),
        WILD_FOWL(TEXT+"source.fowl",2,6),
        RAY_FILLET(TEXT+"source.ray",2,5),
        DRAKE_MEAT(TEXT+"source.drake",3,9),
        BUG_MEAT(TEXT+"source.bug",1,4);

        final String id=name().toLowerCase(Locale.ROOT);
        final DeferredItem<Item> raw,cooked;
        Wild(String source,int rawFood,int cookedFood) {
            raw=ITEMS.register(id,()->new WildIngredient(source,rawFood));
            cooked=ITEMS.registerSimpleItem("cooked_"+id,food(cookedFood,.58f,false));
        }
    }

    private static final class WildIngredient extends Item {
        final String source;
        WildIngredient(String source,int nutrition) {
            super(food(nutrition,.18f,false));
            this.source=source;
        }
    }

    enum Dish {
        RADISH_BROTH(MobEffects.WATER_BREATHING,35,6,3),
        SPRING_SALAD(MobEffects.MOVEMENT_SPEED,35,6,3),
        PEA_CHOWDER(MobEffects.DIG_SPEED,45,8,3),
        PEA_FRITTER(MobEffects.JUMP,45,6,0),
        TOMATO_BISQUE(MobEffects.WATER_BREATHING,55,9,4),
        TOMATO_TOAST(MobEffects.NIGHT_VISION,45,7,0),
        MAIZE_STEW(MobEffects.DIG_SPEED,60,10,3),
        MAIZE_CAKE(MobEffects.MOVEMENT_SPEED,40,7,0),
        ONION_STOCK(MobEffects.NIGHT_VISION,60,7,3),
        ONION_FLATBREAD(MobEffects.JUMP,50,7,0),
        BERRY_OATMEAL(MobEffects.MOVEMENT_SPEED,55,8,3),
        TRAIL_BISCUIT(MobEffects.SLOW_FALLING,30,7,0),
        CABBAGE_POT(MobEffects.DIG_SPEED,60,10,3),
        CABBAGE_WRAP(MobEffects.WATER_BREATHING,60,9,0),
        LEEK_POTTAGE(MobEffects.NIGHT_VISION,60,8,4),
        LEEK_ROLL(MobEffects.SLOW_FALLING,35,7,0),
        BOAR_BROTH(MobEffects.DIG_SPEED,45,10,4),
        GRUB_BISCUIT(MobEffects.MOVEMENT_SPEED,45,7,0),
        FRILL_SKEWER(MobEffects.JUMP,50,7,0),
        STINGER_SOUP(MobEffects.NIGHT_VISION,65,8,3),
        GAME_WRAP(MobEffects.MOVEMENT_SPEED,70,10,0),
        BUD_SALAD(MobEffects.WATER_BREATHING,45,6,4),
        BOAR_PILAF(MobEffects.DAMAGE_RESISTANCE,25,12,3),
        GRUB_CHOWDER(MobEffects.DIG_SPEED,100,9,4),
        FRILL_ROLL(MobEffects.NIGHT_VISION,120,9,0),
        REEF_HOTPOT(MobEffects.DOLPHINS_GRACE,90,11,5),
        EMBER_ROAST(MobEffects.FIRE_RESISTANCE,90,12,0),
        CHORUS_PARCEL(MobEffects.SLOW_FALLING,110,10,0),
        REPTILE_SKEWER(MobEffects.MOVEMENT_SPEED,50,8,0),
        REPTILE_STEW(MobEffects.DIG_SPEED,95,10,4),
        FOWL_SANDWICH(MobEffects.JUMP,60,9,0),
        FOWL_PIE(MobEffects.SLOW_FALLING,50,11,0),
        RAY_SOUP(MobEffects.WATER_BREATHING,110,8,4),
        RAY_WRAP(MobEffects.DOLPHINS_GRACE,75,9,0),
        DRAKE_STEAK(MobEffects.FIRE_RESISTANCE,100,12,0),
        DRAKE_HOTPOT(MobEffects.DAMAGE_RESISTANCE,45,12,5),
        BUG_CRACKER(MobEffects.DIG_SPEED,35,6,0),
        BUG_SALAD(MobEffects.NIGHT_VISION,75,7,3),
        TAIL_SKEWER(MobEffects.JUMP,35,6,0),
        GAME_STEW(MobEffects.DIG_SPEED,40,9,3),
        BUD_TOAST(MobEffects.MOVEMENT_SPEED,40,7,0);
        final String id=name().toLowerCase(Locale.ROOT);
        final Holder<MobEffect> effect;
        final int seconds,water;
        final DeferredItem<Serving> meal;
        Dish(Holder<MobEffect> effect,int seconds,int nutrition,int water) {
            this.effect=effect;
            this.seconds=seconds;
            this.water=water;
            meal=ITEMS.register(id,()->new Serving(this,food(nutrition,.56f,water>0)));
        }
    }
    public static boolean isDish(ItemStack stack) {
        return stack.getItem() instanceof Serving || stack.is(HEART_PIE.get());
    }

    public static List<String> wildRecipes() {
        return EnumSet.range(Dish.BOAR_BROTH,Dish.BUD_TOAST).stream().map(d->d.id).toList();
    }

    public static List<String> wildIngredients() {
        return EnumSet.allOf(Wild.class).stream().map(w->w.id).toList();
    }

    public static int hydration(Item item) {
        if (item instanceof Serving meal) {
            // The cabbage and game wraps use fresh cabbage without a bowl.
            return switch (meal.dish) {
                case CABBAGE_WRAP, GAME_WRAP -> 1;
                default -> meal.dish.water;
            };
        }
        if (item == Wild.SNARE_BUD.raw.get()) return 2;
        if (item == Field.TOMATO.produce.get() || item == Field.CABBAGE.produce.get()) return 2;
        if (item == Field.RADISH.produce.get() || item == Field.ONION.produce.get()
                || item == Field.LEEK.produce.get() || item == Field.PEA.produce.get()
                || item == Field.MAIZE.produce.get()) return 1;
        return 0;
    }

    static final class Serving extends Item {
        final Dish dish;
        Serving(Dish dish,Properties properties) { super(properties); this.dish=dish; }
    }
    private static Item.Properties food(int nutrition,float saturation,boolean bowl) {
        var props=new Item.Properties();
        var food=new FoodProperties.Builder().nutrition(nutrition).saturationModifier(saturation);
        if (bowl) {
            props.stacksTo(1);
            food.usingConvertsTo(Items.BOWL);
        }
        return props.food(food.build());
    }
    public static void register(IEventBus bus) {
        var plants=Field.values();
        var wild=Wild.values();
        var meals=Dish.values();
        BLOCKS.register(bus);
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.NATURAL_BLOCKS)
                for (var plant:plants) event.accept(plant.seeds.get());
            if (event.getTabKey()==CreativeModeTabs.FOOD_AND_DRINKS) {
                for (var plant:plants) {
                    event.accept(plant.produce.get());
                    event.accept(plant.roasted.get());
                }
                for (var source:wild) {
                    event.accept(source.raw.get());
                    event.accept(source.cooked.get());
                }
                for(var recipe:meals) event.accept(recipe.meal.get());
                event.accept(HEART_PIE.get());
            }
        });
    }

    private static final class Seeds {
        static final List<Field> GLADE=List.of(Field.RADISH,Field.PEA,Field.OAT,Field.CABBAGE,Field.LEEK);
        static final List<Field> SCRUB=List.of(Field.TOMATO,Field.MAIZE,Field.ONION);
        static final List<Field> FIELD=List.of(Field.values());
    }
    static Field find(BlockState state,RandomSource random) {
        var pool=state.is(Blocks.FERN)?Seeds.GLADE:state.is(Blocks.DEAD_BUSH)?Seeds.SCRUB:state.is(Blocks.SHORT_GRASS)?Seeds.FIELD:null;
        if (pool==null || random.nextInt(pool==Seeds.FIELD?10:pool==Seeds.GLADE?7:5)!=0) return null;
        return pool.get(random.nextInt(pool.size()));
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void gather(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof ServerPlayer player) || player instanceof FakePlayer || !player.isAlive()
                || player.isCreative() || player.isSpectator() || !event.getTool().isEmpty()
                || !event.getLevel().getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)) return;
        var field=find(event.getState(),event.getLevel().random);
        if (field==null) return;
        var pos=event.getPos();
        event.getDrops().add(new ItemEntity(event.getLevel(),pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,field.seeds.toStack()));
    }
    private static Component season(Season season) {
        return Component.translatable("hud."+MOD_ID+".season."+season.name().toLowerCase(Locale.ROOT));
    }
    @SubscribeEvent public static void hint(ItemTooltipEvent event) {
        if (event.getItemStack().has(DataComponents.HIDE_TOOLTIP)
                || event.getItemStack().has(DataComponents.HIDE_ADDITIONAL_TOOLTIP)) return;
        var item=event.getItemStack().getItem();
        var lines=event.getToolTip();
        if (item==HEART_PIE.get()) {
            lines.add(Component.translatable(TEXT+"heart_pie").withStyle(ChatFormatting.GOLD));
        } else if (item instanceof Seed seed) {
            var f=seed.field;
            lines.add(Component.translatable(TEXT+"season",season(f.mild),season(f.regional)).withStyle(ChatFormatting.GREEN));
            lines.add(Component.translatable(TEXT+(Seeds.GLADE.contains(f)?"glade":"scrub")).withStyle(ChatFormatting.GRAY));
        } else if (item instanceof Serving meal) {
            var d=meal.dish;
            lines.add(Component.translatable(TEXT+"meal",d.effect.value().getDisplayName(),d.seconds).withStyle(ChatFormatting.AQUA));
            if (d.water>0) lines.add(Component.translatable(TEXT+"broth",d.water).withStyle(ChatFormatting.GRAY));
            else if (hydration(item)>0) lines.add(Component.translatable(TEXT+"water",hydration(item)).withStyle(ChatFormatting.AQUA));
        } else if (item instanceof WildIngredient ingredient) {
            lines.add(Component.translatable(TEXT+"wild",Component.translatable(ingredient.source))
                    .withStyle(ChatFormatting.GRAY));
            if (hydration(item)>0) lines.add(Component.translatable(TEXT+"water",hydration(item)).withStyle(ChatFormatting.AQUA));
        }
    }

    @SubscribeEvent(priority=EventPriority.LOW)
    public static void finish(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.isCreative() || p.isSpectator() || !p.isAlive()
                || !(event.getItem().getItem() instanceof Serving serving)) return;
        var result=event.getResultStack();
        if (result.is(serving) && result.getCount()>=event.getItem().getCount()) return;
        var dish=serving.dish;

        // The food is always eaten. A second dish cannot layer a new buff on top of the first,
        // refresh it, or silently extend a stronger potion through a hidden vanilla effect.
        // Vanilla pauses effects while offline, so consult the effect instead of an absolute world timer.
        var active=p.getPersistentData().getString(ACTIVE);
        if (!active.isEmpty()) for(var previous:Dish.values())
            if (previous.id.equals(active) && p.hasEffect(previous.effect)) return;
        if (p.hasEffect(dish.effect)) return;
        int ticks=dish.seconds*20;
        if (p.addEffect(new MobEffectInstance(dish.effect,ticks,0)))
            p.getPersistentData().putString(ACTIVE,dish.id);
    }
}
