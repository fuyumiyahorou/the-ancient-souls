package dev.theancientsouls.end.islands;

import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class IslandRuinTests {
    @GameTest(template="den_site",batch="island_ruins",skyAccess=true)
    public static void outerRuinsAndUntouchedCaches(GameTestHelper test) {
        var cells=new HashSet<Long>();
        for (int x=-104;x<=104;x++) for (int z=-104;z<=104;z++) {
            if (!IslandRuin.candidate(77113L,x,z)) continue;
            long bx=x*16L+8,bz=z*16L+8;
            test.assertTrue(bx*bx+bz*bz>=1056L*1056L && ((x&3)==3 || (z&3)==3)
                    && cells.add(ChunkPos.asLong(x>>3,z>>3)),"overlap or main-island ruin");
        }
        test.assertTrue(cells.size()>100,"no eligible outer cells");
        var level=test.getLevel();
        for (boolean lens:new boolean[]{true,false}) {
            var center=test.absolutePos(new BlockPos(lens?8:23,4,14));
            var site=new IslandRuin(level,center,Direction.SOUTH);
            var cache=lens?center.offset(-2,1,1):center.offset(1,2,2);
            test.assertTrue(site.build(lens) && level.getBlockEntity(cache) instanceof BarrelBlockEntity barrel
                    && barrel.getLootTable()!=null && barrel.getLootTable().location().getNamespace().equals(MOD_ID)
                    && level.getBlockState(cache.below()).isSolid() && !site.build(lens),"missing or refilled island cache");
            test.assertTrue(lens?level.getBlockState(center.offset(0,6,-1)).is(Blocks.SEA_LANTERN):
                    level.getBlockState(center.offset(-1,12,-1)).is(Blocks.END_ROD),"missing lens or sail");
            if (!lens) for (int y=5;y<=9;y++)
                test.assertTrue(level.getBlockState(center.offset(4,y,-1)).is(Blocks.WHITE_WOOL),"detached sail");
        }
        test.succeed();
    }
}
