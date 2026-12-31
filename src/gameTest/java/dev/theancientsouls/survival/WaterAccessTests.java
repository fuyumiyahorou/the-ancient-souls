package dev.theancientsouls.survival;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.trauma.Trauma;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.InteractionHand.OFF_HAND;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WaterAccessTests {
    private static ItemStack item(String name) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID, name))
                .orElseThrow().getDefaultInstance();
    }

    private static void faceWater(Player p, BlockPos pos) {
        p.setPos(pos.getX()-1.5, pos.getY()+.5-p.getEyeHeight(), pos.getZ()+.5);
        p.setYRot(-90);
        p.setXRot(0);
        p.setShiftKeyDown(true);
        PlayerState.vitals(p).putFloat("water", 3);
    }

    private static void sip(Player p, BlockPos pos) {
        var hit = new BlockHitResult(pos.getCenter(), Direction.WEST, pos, false);
        Survival.block(new PlayerInteractEvent.RightClickBlock(p, MAIN_HAND, pos, hit));
    }

    @GameTest(template = "empty", batch = "water_access")
    public static void unloadedWaterRay(GameTestHelper test) {
        var level = test.getLevel();
        var chunks = level.getChunkSource();
        var pos = new BlockPos(-1_000_000, 70, 1_000_008);
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        // An untracked test player can issue a delayed action without adding a player ticket.
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        faceWater(p, pos);
        test.assertTrue(chunks.getChunkNow(x-1,z) == null && chunks.getChunkNow(x,z) == null,
                "expected an unloaded chunk boundary");
        sip(p, pos);
        var flask = item("flask");
        p.setItemInHand(MAIN_HAND, flask);
        var result = flask.use(level, p, MAIN_HAND);
        test.assertTrue(result.getObject() == flask && flask.getCount() == 1
                && Survival.water(p) == 3 && !PlayerState.vitals(p).contains("nextSip"),
                "water action succeeded against unknown terrain");
        test.assertTrue(chunks.getChunkNow(x-1,z) == null && chunks.getChunkNow(x,z) == null,
                "water action loaded an absent chunk");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "water_access")
    public static void crossChunkDrinkWhileInjured(GameTestHelper test) {
        var level = test.getLevel();
        var middle = test.absolutePos(new BlockPos(16, 6, 16));
        var pos = new BlockPos((middle.getX()+8) & ~15, middle.getY(), middle.getZ());
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        faceWater(p, pos);
        var state = PlayerState.vitals(p);
        state.putFloat("hp_left_arm", 0);
        state.putFloat("hp_right_arm", 0);
        test.assertTrue(Trauma.armsDisabled(p) && (p.blockPosition().getX() >> 4) != (pos.getX() >> 4),
                "expected disabled arms and a water source across the boundary");
        level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(pos.west(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        sip(p, pos);
        test.assertTrue(Survival.water(p) == 3 && !state.contains("nextSip"), "drank through stone");
        level.setBlock(pos.west(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        var clean = item("clean_water");
        var flask = item("flask");
        p.setItemInHand(OFF_HAND, clean);
        p.setItemInHand(MAIN_HAND, flask);
        clean.use(level, p, OFF_HAND);
        test.assertTrue(p.isUsingItem() && flask.use(level, p, MAIN_HAND).getObject() == flask
                && !flask.isEmpty(), "filled a flask while drinking from the other hand");
        p.stopUsingItem();
        test.assertTrue(flask.use(level, p, MAIN_HAND).getObject().is(item("raw_water").getItem()),
                "injured player could not fill a flask at an exposed source");
        p.setItemInHand(MAIN_HAND, ItemStack.EMPTY);
        sip(p, pos);
        sip(p, pos);
        test.assertTrue(Survival.water(p) == 7 && state.getLong("nextSip") == level.getGameTime()+16,
                "injured player could not drink once across a loaded boundary");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "water_access")
    public static void invalidLateDrink(GameTestHelper test) {
        var p = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "water_check")) {
            boolean asleep, spectator;
            @Override public boolean isSleeping() { return asleep; }
            @Override public boolean isSpectator() { return spectator; }
        };
        var state = PlayerState.vitals(p);
        state.putFloat("water", 5);
        state.putInt("thirst", 10);
        state.putInt("parasites", 20);
        for (int i = 0; i < 3; i++) {
            p.asleep = i == 0;
            p.spectator = i == 1;
            if (i == 2) p.setHealth(0);
            Survival.bottle(new LivingEntityUseItemEvent.Finish(p,
                    PotionContents.createItemStack(Items.POTION, Potions.WATER), 0, new ItemStack(Items.GLASS_BOTTLE)));
            Survival.bottle(new LivingEntityUseItemEvent.Finish(p, new ItemStack(Items.MILK_BUCKET), 0,
                    new ItemStack(Items.BUCKET)));
            var clean = item("clean_water");
            var result = clean.finishUsingItem(test.getLevel(), p);
            test.assertTrue(result == clean && !clean.isEmpty() && Survival.water(p) == 5
                    && state.getInt("thirst") == 10 && state.getInt("parasites") == 20,
                    "late drink changed vitals during sleep, spectator mode or death: " + i);
        }
        test.succeed();
    }
}
