package dev.theancientsouls.landmarks;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.ecology.Cairnguard;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class TombWatchTests {
    @GameTest(template = "site", batch = "cairn_entry")
    public static void gateOnce(GameTestHelper test) {
        var level = test.getLevel();
        var spawns = level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING);
        boolean initial = spawns.get();
        spawns.set(true, level.getServer());
        try {
            checkEntry(test);
        } finally {
            spawns.set(initial, level.getServer());
        }
        test.succeed();
    }

    private static void checkEntry(GameTestHelper test) {
        var level = test.getLevel();
        var middle = test.absolutePos(new BlockPos(12,5,12));
        var cache = middle.offset(8-(middle.getX()&15),0,3-(middle.getZ()&15));
        var guard = cache.south(3);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(cache.south(8).above(3).getBottomCenter());
        Landmarks.relic(level,cache,level.random,Landmarks.Site.TOMB,false);
        var tags = level.getBlockEntity(cache).getPersistentData();
        test.assertTrue(!TombWatch.enter(player),"unmarked cache triggered guard");
        tags.putBoolean(TombWatch.PENDING,true);
        level.setBlock(guard.below(), Blocks.STONE_BRICKS.defaultBlockState(),2);
        level.setBlock(guard, Blocks.PACKED_ICE.defaultBlockState(),2);
        test.assertTrue(!TombWatch.enter(player) && tags.getBoolean(TombWatch.PENDING),"blocked hall consumed encounter");
        for (int i=0;i<4;i++) level.setBlock(guard.above(i), Blocks.AIR.defaultBlockState(),2);
        test.assertTrue(TombWatch.enter(player) && !tags.getBoolean(TombWatch.PENDING),"missing guard on entry");
        var group = level.getEntitiesOfClass(Cairnguard.class,new AABB(guard).inflate(4));
        test.assertTrue(group.size()==1,"wrong guard count");
        group.getFirst().discard();
        test.assertTrue(!TombWatch.enter(player) && Landmarks.challengeOrigin(level,cache)!=null,
                "guard spawned twice or shrine damaged");
    }
}
