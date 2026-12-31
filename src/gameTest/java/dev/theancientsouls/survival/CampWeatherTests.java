package dev.theancientsouls.survival;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.survival.ThermalExposure.Cover;
import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.InteractionHand.OFF_HAND;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class CampWeatherTests {
    private static final BlockPos FEET=new BlockPos(12,4,12);

    private static Item item(String name) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID,name)).orElseThrow();
    }

    private static final class Camper extends ServerPlayer implements AutoCloseable {
        private final EmbeddedChannel channel;

        Camper(GameTestHelper t) {
            super(t.getLevel().getServer(),t.getLevel(),new GameProfile(UUID.randomUUID(),"tas-camp"),
                    ClientInformation.createDefault());
            var link=new Connection(PacketFlow.SERVERBOUND);
            channel=new EmbeddedChannel(link);
            NetworkRegistry.configureMockConnection(link);
            var cookie=new CommonListenerCookie(getGameProfile(),0,clientInformation(),false,ConnectionType.NEOFORGE);
            serverLevel().getServer().getPlayerList().placeNewPlayer(link,this,cookie);
            setGameMode(GameType.SURVIVAL);
            getInventory().clearContent();
            t.setBlock(FEET.below(),Blocks.STONE);
            setPos(t.absolutePos(FEET).getBottomCenter());
            setXRot(-90);
            PlayerState.vitals(this).putFloat("water",4);
        }

        void use(InteractionHand hand) {
            gameMode.useItem(this,level(),getItemInHand(hand),hand);
        }

        void advance(int ticks) {
            for (int i=0;i<ticks && isUsingItem();i++) {
                tickCount++;
                updateUsingItem(getUseItem());
            }
        }

        @Override public void close() {
            stopUsingItem();
            disconnect();
            serverLevel().getServer().getPlayerList().remove(this);
            channel.finishAndReleaseAll();
        }
    }

    @GameTest(template="site",skyAccess=true,batch="camp_weather")
    public static void rainAndWaterSource(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(FEET);
        var original=level.getBiome(pos).unwrapKey().orElseThrow();
        float rain=level.getRainLevel(1),previous=level.oRainLevel;
        long time=level.getDayTime();
        try (var p=new Camper(t)) {
            t.setBiome(Biomes.PLAINS);
            level.setDayTime(42L*24000);
            level.setRainLevel(1);
            var flask=item("flask");
            var clean=item("clean_water");
            p.setItemInHand(OFF_HAND,new ItemStack(flask));
            p.use(OFF_HAND);
            p.advance(159);
            t.assertTrue(!dev.theancientsouls.guide.Milestone.WATER.done(p),"rain goal before completion");
            t.assertTrue(p.isUsingItem() && p.getOffhandItem().is(flask) && Survival.water(p)==4,"early refill");
            p.advance(1);
            t.assertTrue(!p.isUsingItem() && p.getOffhandItem().is(clean) && Survival.water(p)==4,
                    "rain should only fill a flask");
            t.assertTrue(dev.theancientsouls.guide.Milestone.WATER.done(p)
                    && !dev.theancientsouls.guide.Milestone.CLEAN.done(p),"rain should count as collecting, not drinking");
            p.use(OFF_HAND);
            p.advance(32);
            t.assertTrue(p.getOffhandItem().is(flask) && Survival.water(p)==8,"drink once and return flask");
            t.assertTrue(dev.theancientsouls.guide.Milestone.CLEAN.done(p),"finished rainwater should count as drinking");
            p.setItemInHand(OFF_HAND,ItemStack.EMPTY);
            var pair=new ItemStack(flask);
            pair.set(DataComponents.MAX_STACK_SIZE,16);
            pair.setCount(2);
            p.setItemInHand(MAIN_HAND,pair);
            p.use(MAIN_HAND);
            p.advance(160);
            t.assertTrue(p.getMainHandItem().is(flask) && p.getMainHandItem().getCount()==1
                    && p.getInventory().countItem(clean)==1,"one rain fill for a stack");
            // An overhead source in the ray takes precedence even with the collector pitch.
            level.setBlockAndUpdate(pos.above(3),Blocks.WATER.defaultBlockState());
            p.use(MAIN_HAND);
            t.assertTrue(!p.isUsingItem() && p.getMainHandItem().is(item("raw_water"))
                    && p.getInventory().countItem(clean)==1 && Survival.water(p)==8,"source must stay raw");
        } finally {
            level.setDayTime(time);
            level.setRainLevel(rain);
            level.oRainLevel=previous;
            t.setBiome(original);
        }
        t.succeed();
    }

    @GameTest(template="site",skyAccess=true,batch="camp_weather")
    public static void rainInterruptedAndDenied(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(FEET);
        var original=level.getBiome(pos).unwrapKey().orElseThrow();
        float rain=level.getRainLevel(1),previous=level.oRainLevel;
        long time=level.getDayTime();
        try (var p=new Camper(t)) {
            level.setDayTime(42L*24000);
            var flask=item("flask");
            p.setItemInHand(MAIN_HAND,new ItemStack(flask));
            level.setRainLevel(1);
            for (var biome:java.util.List.of(Biomes.SNOWY_PLAINS,Biomes.DESERT)) {
                t.setBiome(biome);
                p.use(MAIN_HAND);
                t.assertTrue(!p.isUsingItem() && ThermalExposure.precipitation(level,pos)==
                        (biome==Biomes.DESERT ? Biome.Precipitation.NONE : Biome.Precipitation.SNOW),
                        "snow or dry biome "+biome);
            }
            t.setBiome(Biomes.PLAINS);
            level.setRainLevel(0);
            p.use(MAIN_HAND);
            t.assertTrue(!p.isUsingItem(),"clear weather");
            level.setRainLevel(1);
            for (int i=0;i<4;i++) {
                p.use(MAIN_HAND);
                p.advance(159);
                t.assertTrue(p.isUsingItem(),"could not start trial "+i);
                switch (i) {
                    case 0 -> p.releaseUsingItem();
                    case 1 -> p.setXRot(-44);
                    case 2 -> level.setRainLevel(0);
                    case 3 -> level.setBlockAndUpdate(pos.above(3),Blocks.GLASS.defaultBlockState());
                }
                p.advance(1);
                t.assertTrue(!p.isUsingItem() && p.getMainHandItem().is(flask)
                        && p.getInventory().countItem(flask)==1 && p.getInventory().countItem(item("clean_water"))==0
                        && Survival.water(p)==4,"late interruption "+i);
                p.setXRot(-90);
                level.setRainLevel(1);
            }
            p.use(MAIN_HAND);
            t.assertTrue(!p.isUsingItem(),"skylight through glass cannot supply rain");
        } finally {
            level.setDayTime(time);
            level.setRainLevel(rain);
            level.oRainLevel=previous;
            t.setBiome(original);
        }
        t.succeed();
    }

    @GameTest(template="site",skyAccess=true,batch="camp_weather")
    public static void campCoverAndHands(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(FEET);
        try (var p=new Camper(t)) {
            t.assertTrue(ThermalExposure.sample(p).cover()==Cover.OPEN,"open sky");
            var roof=pos.above(3);
            level.setBlockAndUpdate(roof,Blocks.OAK_LEAVES.defaultBlockState());
            t.assertTrue(ThermalExposure.sample(p).cover()==Cover.CANOPY,"leafy canopy");
            level.setBlockAndUpdate(roof,Blocks.STONE.defaultBlockState());
            t.assertTrue(ThermalExposure.sample(p).cover()==Cover.ROOF,"ventilated roof");
            for (var at:BlockPos.betweenClosed(pos.offset(-2,-1,-2),pos.offset(2,3,2))) {
                if (Math.abs(at.getX()-pos.getX())==2 || Math.abs(at.getZ()-pos.getZ())==2
                        || at.getY()==pos.getY()-1 || at.getY()==pos.getY()+3)
                    level.setBlockAndUpdate(at,Blocks.STONE.defaultBlockState());
            }
            var fire=pos.east();
            level.setBlockAndUpdate(fire,Blocks.SOUL_CAMPFIRE.defaultBlockState());
            var sample=ThermalExposure.sample(p);
            t.assertTrue(sample.cover()==Cover.ENCLOSED && sample.heat()==18
                    && Survival.environment(p)==Survival.environment(p,sample),"enclosure or source heat");
            var hit=new BlockHitResult(fire.getCenter(),Direction.WEST,fire,false);
            p.setShiftKeyDown(true);
            p.setItemInHand(OFF_HAND,new ItemStack(Items.STICK));
            var occupied=new PlayerInteractEvent.RightClickBlock(p,MAIN_HAND,fire,hit);
            NeoForge.EVENT_BUS.post(occupied);
            t.assertTrue(!occupied.isCanceled(),"occupied offhand intercepted");
            p.setItemInHand(OFF_HAND,ItemStack.EMPTY);
            var inspect=new PlayerInteractEvent.RightClickBlock(p,MAIN_HAND,fire,hit);
            NeoForge.EVENT_BUS.post(inspect);
            t.assertTrue(inspect.isCanceled() && inspect.getCancellationResult().consumesAction()
                    && Survival.water(p)==4 && level.getBlockState(fire).is(Blocks.SOUL_CAMPFIRE),
                    "survey must not drink or consume fuel");
            level.setBlockAndUpdate(pos.north(2),Blocks.AIR.defaultBlockState());
            t.assertTrue(ThermalExposure.sample(p).cover()==Cover.ROOF,"opening must remove insulation");
        }
        t.succeed();
    }
}
