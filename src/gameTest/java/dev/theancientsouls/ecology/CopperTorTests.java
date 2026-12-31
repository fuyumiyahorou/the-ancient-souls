package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CopperTorTests {
    private static BlockPos patch(GameTestHelper test) {
        var level=test.getLevel();
        var c=test.absolutePos(new BlockPos(16,6,16));
        c=c.offset(8-(c.getX()&15),0,8-(c.getZ()&15));
        for (var pos:BlockPos.betweenClosed(c.offset(-6,-1,-6),c.offset(6,7,6))) {
            int y=pos.getY()-c.getY();
            level.setBlock(pos, (y<0 ? Blocks.STONE : y==0 ? Blocks.GRASS_BLOCK : Blocks.AIR).defaultBlockState(), 2);
        }
        return c;
    }

    @GameTest(template="den_site", batch="copper_tors")
    public static void fourOpenApproaches(GameTestHelper test) {
        var level=test.getLevel();
        for (int n=0;n<4;n++) {
            var c=patch(test);
            var front=Direction.from2DDataValue(n);
            var random=RandomSource.create(4597+n);
            test.assertTrue(CopperTor.build(level,c,front,random),"clear site rejected "+front);
            var nest=level.getBlockState(c);
            test.assertTrue(nest.is(RockDen.BLOCK.get()) && !nest.getValue(BlockStateProperties.OCCUPIED)
                && level.getBlockState(c.above(4)).isCollisionShapeFullBlock(level,c.above(4)), "no roof or den");
            int exits=0;
            for (int side:new int[]{-1,1}) {
                var mouth=c.relative(front.getClockWise(),side*4);
                if (level.isEmptyBlock(mouth.above()) && level.isEmptyBlock(mouth.above(2))
                        && level.getBlockState(mouth.above(3)).is(Blocks.GRANITE)) exits++;
            }
            test.assertTrue(exits==1,"missing secondary vein passage");
            for (int d=0;d<=5;d++) for (int side=-1;side<=1;side++) {
                var at=c.relative(front,d).relative(front.getClockWise(),side);
                test.assertTrue(level.getBlockState(at).isCollisionShapeFullBlock(level,at)
                    && level.isEmptyBlock(at.above()) && level.isEmptyBlock(at.above(2)),"blocked walking lane "+at);
            }
            test.assertTrue(!CopperTor.build(level,c,front,random) && level.getBlockState(c).equals(nest),
                "another tor replaced the original");
        }
        var center=test.absolutePos(new BlockPos(16,6,16));
        var last=center.offset(8-(center.getX()&15),0,8-(center.getZ()&15));
        // Lighting updates asynchronously after the last orientation has been placed.
        test.succeedWhen(()->test.assertTrue(!level.canSeeSky(last.above()), "light reaches the den"));
    }

    @GameTest(template="den_site", batch="copper_tors")
    public static void noPartialConstruction(GameTestHelper test) {
        var c=patch(test);
        var level=test.getLevel();
        var obstacle=c.south(3).east(2);
        var random=RandomSource.create(1729);
        for (Block block:new Block[]{Blocks.WATER, Blocks.AIR, Blocks.OAK_LOG, Blocks.CHEST,
            Blocks.DIAMOND_ORE, Blocks.FARMLAND, Blocks.STONE_BRICKS}) {
            var pos=block==Blocks.AIR ? obstacle.below() : obstacle;
            var previous=level.getBlockState(pos);
            level.setBlock(pos,block.defaultBlockState(),2);
            test.assertTrue(!CopperTor.build(level,c,Direction.SOUTH,random) && level.getBlockState(pos).is(block)
                && level.getBlockState(c).is(Blocks.GRASS_BLOCK) && level.isEmptyBlock(c.north(3).above()),
                "tor replaced terrain despite "+block);
            level.setBlock(pos,previous,2);
        }
        test.assertTrue(!CopperTor.build(level,c.east(5),Direction.SOUTH,random),"tor crossed chunk boundary");
        test.succeed();
    }

    @GameTest(template="den_site", batch="copper_tors")
    public static void regionalCrown(GameTestHelper test) {
        var level=test.getLevel();
        var c=patch(test);
        level.setBlock(c.above(),Blocks.SNOW.defaultBlockState(),2);
        test.assertTrue(CopperTor.build(level,c,Direction.EAST,RandomSource.create(124)), "snowy tor rejected");
        int hats=0;
        for(var p:BlockPos.betweenClosed(c.offset(-4,1,-4),c.offset(4,7,4))) {
            if (!level.getBlockState(p).is(Blocks.SNOW)) continue;
            test.assertTrue(level.getBlockState(p.below()).isCollisionShapeFullBlock(level,p.below()),"unsupported snow");
            hats++;
        }
        test.assertTrue(hats>=40 && level.isEmptyBlock(c.above()),"snow inside throat or absent crown");
        for(var sand:new Block[]{Blocks.SAND,Blocks.RED_SAND}) {
            patch(test);
            level.setBlock(c,sand.defaultBlockState(),2);
            test.assertTrue(CopperTor.build(level,c,Direction.EAST,RandomSource.create(124)), "desert tor rejected");
            Block cap=sand==Blocks.SAND ? Blocks.SANDSTONE : Blocks.RED_SANDSTONE;
            int ledges=0;
            for(var p:BlockPos.betweenClosed(c.offset(-4,1,-4),c.offset(4,7,4)))
                if(level.getBlockState(p).is(cap)) ledges++;
            test.assertTrue(ledges>0 && level.getBlockState(c).is(RockDen.BLOCK.get()), "lost local cap or nest");
        }
        test.succeed();
    }

    @GameTest(template="empty", batch="copper_tors")
    public static void spacingAcrossZero(GameTestHelper test) {
        for(long seed:new long[]{9,24,55,-2026,Long.MIN_VALUE}) {
            for (int rx=-8;rx<=8;rx++) for(int rz=-8;rz<=8;rz++) {
                int count=0;
                for (int x=0;x<5;x++) for(int z=0;z<5;z++) {
                    if(!CopperTor.candidate(seed,5*rx+x,5*rz+z)) continue;
                    count++;
                    test.assertTrue(x>0 && x<4 && z>0 && z<4,"candidate at region boundary");
                }
                test.assertTrue(count==1,"candidate spacing "+count);
            }
        }
        test.succeed();
    }
}
