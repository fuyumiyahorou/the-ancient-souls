package dev.theancientsouls.bosses;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public class GuardianSpaceTests {
    @GameTest(template = "site", batch = "guardian_space")
    public static void occupiedAltarKeepsOffering(GameTestHelper test) {
        var world = test.getLevel();
        var ground = test.absolutePos(new BlockPos(10, 3, 10));
        var cache = ground.north(2);
        world.setBlock(cache, Blocks.BARREL.defaultBlockState(), 2);
        world.getBlockEntity(cache).getPersistentData().putString(MOD_ID + ":shrine", "snow_tomb");
        world.setBlock(ground, Blocks.STONE.defaultBlockState(), 2);
        var player = new FakePlayer(world, new GameProfile(UUID.randomUUID(), "AltarTester"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(cache.east().getBottomCenter());
        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.AMETHYST_SHARD, 2));
        Runnable offer = () -> Bosses.summon(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND,
                cache, new BlockHitResult(cache.getCenter(), Direction.UP, cache, false)));
        var cow = EntityType.COW.create(world);
        cow.setPos(ground.above().getBottomCenter());
        test.assertTrue(world.addFreshEntity(cow), "missing bystander");
        offer.run();
        test.assertTrue(player.getMainHandItem().getCount() == 2 && !GuardianRoster.get(world).occupied(world, ground),
                "occupied altar consumed offering or opened an encounter");
        cow.discard();
        offer.run();
        test.assertTrue(player.getMainHandItem().getCount() == 1 && GuardianRoster.get(world).occupied(world, ground),
                "cleared altar failed to open an encounter");
        test.findOneEntity(EntityType.STRAY).discard();
        test.succeed();
    }
}
