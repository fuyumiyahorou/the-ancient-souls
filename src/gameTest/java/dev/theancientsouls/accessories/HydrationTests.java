package dev.theancientsouls.accessories;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.survival.Survival;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.accessories.Accessories.*;
import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.InteractionHand.OFF_HAND;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class HydrationTests {
    private static Item item(String name) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID,name)).orElseThrow();
    }

    // Advance only the native use action, keeping passive water loss out of the measurement.
    private static final class Drinker extends ServerPlayer implements AutoCloseable {
        private final EmbeddedChannel channel;
        private final GameTestHelper test;
        Drinker(GameTestHelper test) {
            super(test.getLevel().getServer(),test.getLevel(),new GameProfile(UUID.randomUUID(),"tas-hydration"),
                    net.minecraft.server.level.ClientInformation.createDefault());
            this.test=test;
            var link=new Connection(PacketFlow.SERVERBOUND);
            channel=new EmbeddedChannel(link);
            NetworkRegistry.configureMockConnection(link);
            var cookie=new CommonListenerCookie(getGameProfile(),0,clientInformation(),false,ConnectionType.NEOFORGE);
            serverLevel().getServer().getPlayerList().placeNewPlayer(link,this,cookie);
            setGameMode(GameType.SURVIVAL);
            setPos(test.absolutePos(new BlockPos(2,1,2)).getBottomCenter());
            getInventory().clearContent();
            resetVitals();
        }

        void resetVitals() {
            getFoodData().setFoodLevel(4);
            PlayerState.vitals(this).putFloat("water",5);
        }

        void finish(int amount) {
            var serving=getUseItem().copy();
            test.assertTrue(isUsingItem(),"did not start consumption");
            for (int i=0;i<64 && isUsingItem();i++) updateUsingItem(getUseItem());
            test.assertTrue(!isUsingItem() && Survival.water(this)==5+amount,
                    serving+" expected +"+amount+", final water "+Survival.water(this));
        }

        void consume(InteractionHand hand,ItemStack stack,int amount) {
            resetVitals();
            setItemInHand(hand,stack);
            gameMode.useItem(this,level(),stack,hand);
            finish(amount);
        }

        @Override public void close() {
            disconnect();
            serverLevel().getServer().getPlayerList().remove(this);
            channel.finishAndReleaseAll();
        }
    }

    @GameTest(template="empty",batch="hydration")
    public static void fruitsVegetablesAndDryFood(GameTestHelper t) {
        try (var p=new Drinker(t)) {
            for (var fruit:List.of(Items.APPLE,Items.GOLDEN_APPLE,Items.ENCHANTED_GOLDEN_APPLE,
                    Items.MELON_SLICE,item("tomato"),item("cabbage")))
                p.consume(MAIN_HAND,new ItemStack(fruit),2);
            for (var produce:List.of(Items.SWEET_BERRIES,Items.GLOW_BERRIES,Items.BEETROOT,Items.CARROT,
                    Items.GOLDEN_CARROT,item("radish"),item("onion"),item("leek"),item("pea"),item("maize"),
                    item("cabbage_wrap"),Items.CHORUS_FRUIT))
                p.consume(OFF_HAND,new ItemStack(produce),1);
            for (var dry:List.of(Items.BREAD,Items.DRIED_KELP,item("leek_roll"),item("trail_biscuit"),item("oat")))
                p.consume(MAIN_HAND,new ItemStack(dry),0);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="hydration")
    public static void singleServingAndBowl(GameTestHelper t) {
        try (var p=new Drinker(t)) {
            for (var meal:List.of(Items.MUSHROOM_STEW,Items.SUSPICIOUS_STEW,item("pumpkin_soup"),
                    Items.RABBIT_STEW,Items.BEETROOT_SOUP,item("hunter_stew"),item("radish_broth"),
                    item("spring_salad"),item("pea_chowder"),item("maize_stew"),item("onion_stock"),
                    item("berry_oatmeal"),item("cabbage_pot"),item("tomato_bisque"),item("leek_pottage"))) {
                int amount=meal==Items.MUSHROOM_STEW || meal==Items.SUSPICIOUS_STEW || meal==item("pumpkin_soup")
                        ? 2 : meal==item("tomato_bisque") || meal==item("leek_pottage") ? 4 : 3;
                p.consume(MAIN_HAND,new ItemStack(meal),amount);
                t.assertTrue(p.getMainHandItem().is(Items.BOWL),"missing bowl after "+meal);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="hydration")
    public static void drinkingAndInterruptedUse(GameTestHelper t) {
        try (var p=new Drinker(t)) {
            p.setItemInHand(OFF_HAND,new ItemStack(Items.APPLE,2));
            p.gameMode.useItem(p,p.level(),p.getOffhandItem(),OFF_HAND);
            t.assertTrue(p.isUsingItem(),"apple did not start");
            p.releaseUsingItem();
            t.assertTrue(Survival.water(p)==5 && p.getOffhandItem().getCount()==2,"cancelled apple");
            for (var potion:List.of(Potions.AWKWARD,Potions.THICK,Potions.MUNDANE,Potions.FIRE_RESISTANCE)) {
                p.consume(OFF_HAND,PotionContents.createItemStack(Items.POTION,potion),2);
                t.assertTrue(p.getOffhandItem().is(Items.GLASS_BOTTLE),"potion return");
            }
            t.assertTrue(p.hasEffect(MobEffects.FIRE_RESISTANCE),"lost potion effect");
            for (var drink:List.of(Items.HONEY_BOTTLE,Items.OMINOUS_BOTTLE,item("moonlit_dew"),
                    item("granite_tonic"),item("updraft_tonic"))) {
                p.consume(MAIN_HAND,new ItemStack(drink),drink==Items.HONEY_BOTTLE ? 1 : 2);
                // Vanilla shatters an ominous bottle but returns glass for the other drinks.
                t.assertTrue(drink==Items.OMINOUS_BOTTLE ? p.getMainHandItem().isEmpty()
                        : p.getMainHandItem().is(Items.GLASS_BOTTLE),"incorrect bottle return for "+drink);
            }
            var vitals=PlayerState.vitals(p);
            vitals.putInt("thirst",15);
            vitals.putInt("parasites",30);
            p.consume(OFF_HAND,new ItemStack(Items.MILK_BUCKET),3);
            t.assertTrue(p.getOffhandItem().is(Items.BUCKET) && !vitals.contains("thirst")
                    && !vitals.contains("parasites"),"milk return or cure");
            for (var thrown:List.of(Items.SPLASH_POTION,Items.LINGERING_POTION)) {
                var stack=PotionContents.createItemStack(thrown,Potions.WATER);
                p.setItemInHand(MAIN_HAND,stack);
                p.gameMode.useItem(p,p.level(),stack,MAIN_HAND);
                t.assertTrue(p.getMainHandItem().isEmpty() && Survival.water(p)==8,"thrown potion "+thrown);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="hydration")
    public static void beltPotionAndCancellation(GameTestHelper t) {
        for (boolean interrupted:new boolean[]{true,false}) try (var p=new Drinker(t)) {
            var belt=POUCH_BELT.toStack();
            AccessoriesMenu.store(belt,List.of(PotionContents.createItemStack(Items.POTION,Potions.SWIFTNESS)));
            replace(p,encode(p,List.of(ItemStack.EMPTY,belt,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY)));
            refresh(p);
            p.setItemInHand(OFF_HAND,new ItemStack(Items.STICK));
            var snap=BeltUse.quote(p,1);
            t.assertTrue(snap!=null && BeltUse.choose(p,snap.ticket(),0) && p.isUsingItem()
                    && p.getUsedItemHand()==OFF_HAND,"belt loan");
            if (interrupted) p.releaseUsingItem();
            else p.finish(2);
            BeltUse.tick(new PlayerTickEvent.Post(p));
            var returned=contents(equipped(p,1)).getStackInSlot(0);
            t.assertTrue(p.getOffhandItem().is(Items.STICK) && returned.is(interrupted?Items.POTION:Items.GLASS_BOTTLE)
                    && Survival.water(p)==(interrupted?5:7) && p.hasEffect(MobEffects.MOVEMENT_SPEED)!=interrupted,
                    "belt return, effect or hydration, interrupted="+interrupted);
        }
        t.succeed();
    }
}
