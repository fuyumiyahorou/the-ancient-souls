package dev.theancientsouls.survival;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class Camp52Tests {
    @GameTest(template="empty",batch="camp_52")
    public static void glassKeepsLightButStopsRain(GameTestHelper t) {
        var level=t.getLevel();
        var feet=t.absolutePos(new BlockPos(2,1,2)).atY(231);
        var roof=feet.above(3);
        var previous=level.getBlockState(roof);
        try {
            level.setBlockAndUpdate(roof,Blocks.AIR.defaultBlockState());
            t.assertTrue(!ThermalExposure.interceptsRain(level,feet),"open sky blocked");
            level.setBlockAndUpdate(roof,Blocks.GLASS.defaultBlockState());
            t.assertTrue(ThermalExposure.interceptsRain(level,feet)
                    && ThermalExposure.cover(level,feet)==ThermalExposure.Cover.OPEN,
                    "glass must intercept rain without blocking sunlight");
            level.setBlockAndUpdate(roof,Blocks.STONE.defaultBlockState());
            t.assertTrue(ThermalExposure.interceptsRain(level,feet)
                    && ThermalExposure.cover(level,feet)==ThermalExposure.Cover.ROOF,"opaque roof");
        } finally {
            level.setBlockAndUpdate(roof,previous);
        }
        t.succeed();
    }
}
