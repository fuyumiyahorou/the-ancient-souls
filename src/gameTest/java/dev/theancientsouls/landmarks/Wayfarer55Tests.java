package dev.theancientsouls.landmarks;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.travel.Travel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static net.minecraft.world.level.block.Blocks.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class Wayfarer55Tests {
    @GameTest(template="den_site",batch="wayfarer55")
    public static void stopOnWoodedBank(GameTestHelper t) {
        var level=t.getLevel();
        var p=t.absolutePos(new BlockPos(16,7,16));
        var c=p.offset(8-(p.getX()&15),0,8-(p.getZ()&15));
        int[] heights=new int[256];
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++) {
            int y=x<0 ? -1 : 0;
            heights[x+8+16*(z+8)]=c.getY()+y;
            for(int h=-2;h<=3;h++) level.setBlock(c.offset(x,h,z),
                    (h>y ? AIR : x<0 ? SAND : DIRT).defaultBlockState(),2);
        }
        t.assertTrue(WayfarerStop.shelf(heights,8,8,0)==0
                && WayfarerStop.shelf(heights,8,8,1)==c.getY(),"one-course bank");
        heights[7+16*7]--;
        t.assertTrue(WayfarerStop.shelf(heights,8,8,1)==0,"cliff accepted");
        var cache=c.north().above();
        var crown=c.east().above(3);
        level.setBlock(crown,OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT,true),2);
        t.assertTrue(!WayfarerStop.build(level,c,WayfarerStop.Kind.BARK)
                && level.isEmptyBlock(cache),"persistent foliage replaced");
        level.setBlock(crown,OAK_LEAVES.defaultBlockState(),2);
        level.setBlock(c.west(),WATER.defaultBlockState(),2);
        t.assertTrue(!WayfarerStop.build(level,c,WayfarerStop.Kind.BARK)
                && level.isEmptyBlock(cache),"flooded bank accepted");
        level.setBlock(c.west(),AIR.defaultBlockState(),2);
        t.assertTrue(WayfarerStop.build(level,c,WayfarerStop.Kind.BARK)
                && level.getBlockState(c.west()).is(SANDSTONE)
                && level.getBlockState(cache).is(Materials.DRY_BRANCHES.get()),"bad footing or missing supplies");
        t.succeed();
    }

    @GameTest(template="den_site",batch="wayfarer55")
    public static void beaconCourtTwoEntrancesAndLadder(GameTestHelper t) {
        var level=t.getLevel();
        var p=t.absolutePos(new BlockPos(16,7,16));
        var c=p.offset(8-(p.getX()&15),0,8-(p.getZ()&15));
        for(var climate:WayfarerRuin.Climate.values()) {
            for(var at:BlockPos.betweenClosed(c.offset(-5,-2,-5),c.offset(5,10,5))) {
                var block=at.getY()<=c.getY()?switch(climate) {
                    case HOT -> SANDSTONE;
                    case TEMPERATE -> DIRT;
                    case COLD -> SNOW_BLOCK;
                }:AIR;
                level.setBlock(at,block.defaultBlockState(),2);
            }
            t.assertTrue(WayfarerRuin.tryPlace(level,c,climate),"rejected court "+climate);
            for(int sign:new int[]{-1,1})for(int z=-3;z<=2;z++)
                t.assertTrue(Travel.clear(level,c.offset(sign*2,1,z)),"blocked gallery "+sign+"/"+z+" "+climate);
            for(int z=2;z<=5;z++)t.assertTrue(Travel.clear(level,c.offset(0,1,z)),"blocked entry "+climate);
            for(int h=1;h<=5;h++) {
                var ladder=level.getBlockState(c.offset(0,h,-1));
                t.assertTrue(ladder.is(LADDER) && ladder.getValue(LadderBlock.FACING)==Direction.NORTH,
                        "broken ladder "+h+" "+climate);
            }
            t.assertTrue(Travel.clear(level,c.offset(0,1,-2)) && Travel.clear(level,c.offset(0,5,-2))
                    && level.getBlockState(c.offset(-3,1,-3)).is(CARTOGRAPHY_TABLE)
                    && level.getBlockState(c.offset(3,1,-3)).is(CRAFTING_TABLE),"unreachable lookout "+climate);
        }
        t.succeed();
    }
}
