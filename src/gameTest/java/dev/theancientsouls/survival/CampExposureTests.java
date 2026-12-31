package dev.theancientsouls.survival;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.world.Climate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class CampExposureTests {
    @GameTest(template = "empty", batch = "camp_exposure")
    public static void fullGaugeDuration(GameTestHelper test) {
        for (int seconds : new int[]{1, 90, 300, 3600}) {
            var state = new CompoundTag();
            state.putFloat("water", 20); // Existing float save.
            for (int elapsed = 1; elapsed <= 20 * seconds; elapsed++) {
                Survival.drain(state, seconds, false, 37, 0);
                if (elapsed == 8 * seconds) {
                    test.assertTrue(state.getFloat("water") == 12, "wrong recovery threshold at " + seconds);
                    state = state.copy();
                }
                if (elapsed == 20 * seconds - 1)
                    test.assertTrue(state.getFloat("water") > 0, "early dehydration at " + seconds);
            }
            test.assertTrue(state.getFloat("water") == 0, "residual half-drop at " + seconds);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "camp_exposure")
    public static void waterAcrossRuleChanges(GameTestHelper test) {
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        var state = PlayerState.vitals(p);
        state.putFloat("water", 12.5f);
        for (int i = 0; i < 30; i++) Survival.drain(state, 90, true, 39, 30 - i);
        test.assertTrue(Survival.water(p) == 10.5f, "hot sprint and thirst must consume six times the resting rate");
        Survival.drink(p, 4);
        for (int i = 0; i < 45; i++) Survival.drain(state, 30, false, 38, 0);
        test.assertTrue(Survival.water(p) == 13, "new interval changed existing hydration or the heat threshold");
        Survival.drink(p, 20);
        test.assertTrue(Survival.water(p) == 20, "refill exceeded capacity");
        for (int i = 0; i < 4; i++) Survival.drain(state, 1, true, 39, 1);
        test.assertTrue(Survival.water(p) == 0, "dehydration underflow");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "camp_exposure")
    public static void oneDrinkAtATime(GameTestHelper test) {
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        var source = new BlockPos(2, 0, 2);
        test.setBlock(source, Blocks.WATER);
        var pos = test.absolutePos(source);
        p.setPos(pos.above().getBottomCenter());
        p.setXRot(90);
        p.setShiftKeyDown(true);
        var state = PlayerState.vitals(p);
        state.putFloat("water", 7);
        var clean = BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID, "clean_water")).orElseThrow();
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(clean));
        p.startUsingItem(InteractionHand.OFF_HAND);
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        Survival.block(new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, pos, hit));
        test.assertTrue(p.isUsingItem() && !state.contains("nextSip") && Survival.water(p) == 7,
                "late river sip overlapped the offhand flask");
        p.stopUsingItem();
        test.assertTrue(p.getOffhandItem().is(clean) && Survival.water(p) == 7, "interrupted flask paid out");
        Survival.block(new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, pos, hit));
        test.assertTrue(Survival.water(p) == 11 && state.contains("nextSip"), "interrupted flask blocked a fresh sip");
        long next = state.getLong("nextSip");
        var retry = new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, pos, hit);
        Survival.block(retry);
        test.assertTrue(!retry.isCanceled() && state.getLong("nextSip") == next && Survival.water(p) == 11,
                "cooldown consumed the interaction or paid twice");
        var spectator = test.makeMockPlayer(GameType.SPECTATOR);
        PlayerState.vitals(spectator).putFloat("water", 7);
        var left = new ItemStack(clean).finishUsingItem(test.getLevel(), spectator);
        test.assertTrue(left.is(clean) && Survival.water(spectator) == 7, "spectator consumed a late flask");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "camp_exposure", skyAccess = true)
    public static void roofAndFireAcrossClimates(GameTestHelper test) {
        var level = test.getLevel();
        var location = new BlockPos(16, 5, 16);
        var pos = test.absolutePos(location);
        test.setBlock(location.above(3), Blocks.STONE);
        // Hold the biome input constant at each seasonal extreme while sampling the real camp.
        float snow = 10 + Climate.offsetAt(98L * 24000, 0);
        float desert = 40 + Climate.offsetAt(42L * 24000, 2);
        float winter = ThermalExposure.shelter(level, pos, snow);
        float summer = ThermalExposure.shelter(level, pos, desert);
        float cold = settle(37, winter), hot = settle(37, summer);
        test.assertTrue(cold < 34.5f && hot < 39.5f, "roof alone should protect against sun but not deep winter");
        test.setBlock(location.east(), Blocks.CAMPFIRE);
        int heat = ThermalExposure.heat(level, pos);
        float warmed = settle(cold, winter + heat), overheated = settle(hot, summer + heat);
        test.assertTrue(heat == 18 && warmed > 36.9f && overheated > 39.5f, "same fire must affect both climates");
        test.setBlock(location.east(), Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        int residual = ThermalExposure.heat(level, pos);
        float first = Survival.nextTemperature(overheated, summer + residual);
        test.assertTrue(residual == 0 && first < overheated && first > 39.5f, "ghost heat or instant reset");
        test.assertTrue(settle(first, summer) < 39.5f && settle(warmed, winter) < 34.5f, "continued exposure after extinguishing");
        test.succeed();
    }

    private static float settle(float body, float air) {
        for (int second = 0; second < 600; second++) body = Survival.nextTemperature(body, air);
        return body;
    }
}
