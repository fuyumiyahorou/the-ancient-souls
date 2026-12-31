package dev.theancientsouls.food.harvest;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.food.harvest.HarvestTable.Dish;
import dev.theancientsouls.food.harvest.HarvestTable.Field;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.survival.Survival;
import dev.theancientsouls.world.Climate;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class HarvestTableTests {
    private static final class Farmer extends ServerPlayer implements AutoCloseable {
        private final EmbeddedChannel channel;
        Farmer(GameTestHelper t) {
            super(t.getLevel().getServer(),t.getLevel(),new GameProfile(UUID.randomUUID(),"FieldVisitor"),ClientInformation.createDefault());
            var conn=new Connection(PacketFlow.SERVERBOUND);
            channel=new EmbeddedChannel(conn);
            NetworkRegistry.configureMockConnection(conn);
            var cookie=new CommonListenerCookie(getGameProfile(),0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
            t.getLevel().getServer().getPlayerList().placeNewPlayer(conn,this,cookie);
            setGameMode(GameType.SURVIVAL);
            getInventory().clearContent();
            setPos(t.absolutePos(new BlockPos(2,1,2)).getBottomCenter());
        }
        void taste(GameTestHelper t,Dish dish,boolean finish) {
            getFoodData().setFoodLevel(3);
            setItemInHand(InteractionHand.MAIN_HAND,dish.meal.toStack());
            startUsingItem(InteractionHand.MAIN_HAND);
            t.assertTrue(isUsingItem(),"not edible "+dish);
            if (!finish) { stopUsingItem(); return; }
            completeUsingItem();
            t.assertTrue(dish.water>0?getMainHandItem().is(Items.BOWL) && getMainHandItem().getCount()==1
                    :getMainHandItem().isEmpty(),"container mismatch "+dish);
        }
        @Override public void close() {
            disconnect();
            serverLevel().getServer().getPlayerList().remove(this);
            channel.finishAndReleaseAll();
        }
    }

    @GameTest(template="den_site",batch="harvest_field")
    public static void seedToSeasonalHarvest(GameTestHelper t) {
        var level=t.getLevel();
        long time=level.getDayTime();
        var relative=new BlockPos(8,7,8);
        var pos=t.absolutePos(relative);
        var seen=EnumSet.noneOf(Field.class);
        try(var p=new Farmer(t)) {
            for(var block:List.of(Blocks.SHORT_GRASS,Blocks.FERN,Blocks.DEAD_BUSH)) {
                var pool=EnumSet.noneOf(Field.class);
                for(int n=0;n<1024;n++) {
                    var drops=new ArrayList<ItemEntity>();
                    level.random.setSeed(n*2857L);
                    HarvestTable.gather(new BlockDropsEvent(level,pos,block.defaultBlockState(),null,drops,p,ItemStack.EMPTY));
                    for(var f:Field.values()) if (!drops.isEmpty() && drops.getFirst().getItem().is(f.seeds.get())) pool.add(f);
                }
                t.assertTrue(pool.size()==(block==Blocks.SHORT_GRASS?8:block==Blocks.FERN?5:3),"seed source "+block+" "+pool);
                seen.addAll(pool);
            }
            p.setPos(pos.above().getBottomCenter());
            for(var f:seen) {
                t.setBlock(relative.below(),Blocks.FARMLAND);
                t.setBlock(relative,Blocks.AIR);
                var seed=f.seeds.toStack();
                p.setItemInHand(InteractionHand.MAIN_HAND,seed);
                t.useBlock(relative.below(),p,new BlockHitResult(pos.below().getCenter(),Direction.UP,pos.below(),false));
                var planted=level.getBlockState(pos);
                t.assertTrue(seed.isEmpty() && planted.is(f.crop.get()) && planted.is(BlockTags.MAINTAINS_FARMLAND)
                        && HarvestTable.bonus(planted,f.regional)==30 && HarvestTable.bonus(planted,Climate.Season.NONE)==0,
                        "plant "+f+" seed="+seed+" planted="+planted+" farmland="+planted.is(BlockTags.MAINTAINS_FARMLAND));
                level.setDayTime(f.mild.ordinal()*28L*24000L+6000);
                t.assertTrue(Climate.season(level,pos)==f.mild,"temperate plot "+f);
                var meal=new ItemStack(Items.BONE_MEAL,6);
                for(int n=0;n<4 && !f.crop.get().isMaxAge(level.getBlockState(pos));n++)
                    t.assertTrue(BoneMealItem.applyBonemeal(meal,level,pos,p),"fertilize "+f);
                t.assertTrue(f.crop.get().isMaxAge(level.getBlockState(pos)),"not ripe "+f);
                level.setDayTime(90*24000L+6000);
                t.assertTrue(level.destroyBlock(pos,true),"harvest "+f);
                int seeds=0,produce=0;
                for(var drop:level.getEntitiesOfClass(ItemEntity.class,new AABB(pos).inflate(.4))) {
                    if (drop.getItem().is(f.produce.get())) produce+=drop.getItem().getCount();
                    if (drop.getItem().is(f.seeds.get())) seeds+=drop.getItem().getCount();
                    drop.discard();
                }
                t.assertTrue(seeds>=1 && produce>=2 && produce<=3
                        && (f.mild.ordinal()>=2 || produce==3),"yield "+f+" "+seeds+"/"+produce);
            }
        } finally { level.setDayTime(time); }
        t.succeed();
    }

    @GameTest(template="empty",batch="harvest_recipes")
    public static void threeFiresAndAllRecipes(GameTestHelper t) {
        var level=t.getLevel();
        var recipes=level.getRecipeManager();
        var pie=CraftingInput.of(3,2,List.of(Potential.ESSENCE.toStack(),Field.OAT.roasted.toStack(),Field.MAIZE.roasted.toStack(),
                new ItemStack(Items.SWEET_BERRIES),new ItemStack(Items.EGG),ItemStack.EMPTY));
        var slices=recipes.getRecipeFor(RecipeType.CRAFTING,pie,level).orElseThrow().value().assemble(pie,level.registryAccess());
        t.assertTrue(slices.is(HarvestTable.HEART_PIE.get()) && slices.getCount()==3,"one essence yields three portions");
        for(var field:Field.values()) {
            var grid=new SingleRecipeInput(field.produce.toStack());
            for(var type:List.of(RecipeType.SMELTING,RecipeType.SMOKING,RecipeType.CAMPFIRE_COOKING)) {
                var meal=recipes.getRecipeFor(type,grid,level).orElseThrow().value().assemble(grid,level.registryAccess());
                t.assertTrue(meal.is(field.roasted.get()) && meal.getCount()==1,"fire "+field+" "+type);
            }
        }
        t.assertTrue(Dish.values().length==41,"sixteen farm and twenty-five wild dishes");
        for(var dish:Dish.values()) {
            var recipe=(ShapelessRecipe)recipes.byKey(ResourceLocation.fromNamespaceAndPath(MOD_ID,"harvest/"+dish.id)).orElseThrow().value();
            var inputs=new ArrayList<ItemStack>();
            for(var ingredient:recipe.getIngredients()) inputs.add(ingredient.getItems()[0].copy());
            t.assertTrue(inputs.size()<=4 && inputs.stream().filter(s->s.is(Items.BOWL)).count()==(dish.water>0?1:0),"ingredients "+dish);
            while(inputs.size()<4) inputs.add(ItemStack.EMPTY);
            var grid=CraftingInput.of(2,2,inputs);
            var found=recipes.getRecipeFor(RecipeType.CRAFTING,grid,level).orElseThrow().value();
            t.assertTrue(found.assemble(grid,level.registryAccess()).is(dish.meal.get()),"collision "+dish);
            var remains=found.getRemainingItems(grid).stream().filter(s->!s.isEmpty()).toList();
            t.assertTrue(dish==Dish.DRAKE_STEAK
                            ? remains.size()==1 && ItemStack.matches(remains.getFirst(),new ItemStack(Items.GLASS_BOTTLE))
                            : remains.isEmpty(),"incorrect container return during crafting "+dish);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="harvest_meals")
    public static void fieldDishesApplyOnlyTheirOwnEffect(GameTestHelper t) {
        try (var p=new Farmer(t)) {
            for (var dish:EnumSet.range(Dish.REPTILE_SKEWER,Dish.BUD_TOAST)) {
                p.taste(t,dish,true);
                var effect=p.getEffect(dish.effect);
                t.assertTrue(effect!=null && effect.getDuration()==dish.seconds*20 && effect.getAmplifier()==0,
                        "missing or wrong effect "+dish);
                p.taste(t,Dish.MAIZE_CAKE,true);
                if (dish.effect!=Dish.MAIZE_CAKE.effect)
                    t.assertTrue(!p.hasEffect(Dish.MAIZE_CAKE.effect),"stacked on "+dish);
                p.removeEffect(dish.effect);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="harvest_meals")
    public static void flavourCountAndNoBuffStack(GameTestHelper t) {
        try(var p=new Farmer(t)) {
            PlayerState.setPerk(p,"potential",1);
            Survival.drink(p,-8);
            p.taste(t,Dish.RADISH_BROTH,false);
            t.assertTrue(Potential.foodCount(p)==0 && Survival.water(p)==12 && !p.hasEffect(Dish.RADISH_BROTH.effect),"cancel");
            p.taste(t,Dish.RADISH_BROTH,true);
            var effect=p.getEffect(Dish.RADISH_BROTH.effect);
            t.assertTrue(effect!=null && effect.getDuration()==700 && Survival.water(p)==15,"soup");
            p.taste(t,Dish.RADISH_BROTH,true);
            p.taste(t,Dish.MAIZE_CAKE,true);
            t.assertTrue(!p.hasEffect(Dish.MAIZE_CAKE.effect) && Potential.foodCount(p)==2 && effect.getDuration()==700,"duplicate");
            p.taste(t,Dish.PEA_FRITTER,true);
            p.taste(t,Dish.CABBAGE_WRAP,true);
            p.taste(t,Dish.LEEK_ROLL,true);
            t.assertTrue(Potential.foodCount(p)==5 && Potential.spent(p)==1 && !p.hasEffect(Dish.LEEK_ROLL.effect),"five meals");
            p.removeEffect(Dish.RADISH_BROTH.effect);
            p.taste(t,Dish.LEEK_ROLL,true);
            t.assertTrue(p.hasEffect(Dish.LEEK_ROLL.effect) && Potential.foodCount(p)==5,"buff lock after removal");
        }
        try(var p=new Farmer(t)) {
            var speed=Dish.MAIZE_CAKE.effect;
            p.addEffect(new MobEffectInstance(speed,45,1));
            p.taste(t,Dish.MAIZE_CAKE,true);
            t.assertTrue(p.getEffect(speed).getAmplifier()==1 && p.getEffect(speed).getDuration()==45,"stronger potion changed");
        }
        t.succeed();
    }
}
