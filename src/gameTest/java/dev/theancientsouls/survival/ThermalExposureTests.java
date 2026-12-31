package dev.theancientsouls.survival;

import dev.theancientsouls.world.Climate;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ThermalExposureTests {
    private static final String BATCH = "thermal_exposure";
    private static final int WRITE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    @GameTest(template = "den_site", batch = BATCH, skyAccess = true)
    public static void hutResistsExtremesUntilOpened(GameTestHelper t) {
        var world = t.getLevel();
        var pos = corner(t);
        for (var at : BlockPos.betweenClosed(pos.offset(-2,-1,-2),pos.offset(2,3,2))) {
            int x = Math.abs(pos.getX()-at.getX()), z = Math.abs(pos.getZ()-at.getZ());
            int y = at.getY()-pos.getY();
            boolean shell = x == 2 || z == 2 || y == -1 || y == 3;
            world.setBlock(at,(shell ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState(),WRITE);
        }
        var door = pos.east(2).north();
        var closed = Blocks.OAK_DOOR.defaultBlockState();
        world.setBlock(door,closed,WRITE);
        world.setBlock(door.above(),closed.setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER),WRITE);
        t.assertTrue(ThermalExposure.enclosed(world,pos) && ThermalExposure.shelter(world,pos,-30) >= 12
                && ThermalExposure.shelter(world,pos,55) <= 30,"cold or heat through closed hut");
        world.setBlock(door,closed.setValue(net.minecraft.world.level.block.DoorBlock.OPEN,true),WRITE);
        t.assertTrue(!ThermalExposure.enclosed(world,pos) && ThermalExposure.shelter(world,pos,-30) < 12
                && ThermalExposure.shelter(world,pos,55) > 30,"off-axis air gap");
        world.setBlock(door,closed,WRITE);
        world.setBlock(pos.west().above(3),Blocks.AIR.defaultBlockState(),WRITE);
        t.assertTrue(!ThermalExposure.enclosed(world,pos),"roof gap");
        world.setBlock(pos.west().above(3),Blocks.GLASS.defaultBlockState(),WRITE);
        t.assertTrue(ThermalExposure.enclosed(world,pos),"solid skylight");
        world.setBlock(pos.below(),Blocks.AIR.defaultBlockState(),WRITE);
        t.assertTrue(!ThermalExposure.enclosed(world,pos),"no floor");
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void thermalRingsRespectComfort(GameTestHelper t) {
        var player = t.makeMockPlayer(GameType.SURVIVAL);
        var gear = new net.minecraft.nbt.CompoundTag();
        var data = dev.theancientsouls.core.PlayerState.permanent(player);
        data.put("accessories",gear);
        gear.put("ring_one",dev.theancientsouls.accessories.Accessories.HEARTH_RING.toStack().save(player.registryAccess()));
        gear.put("ring_two",dev.theancientsouls.accessories.Accessories.BREEZE_RING.toStack().save(player.registryAccess()));
        t.assertTrue(Survival.thermalRing(player,0) == 4 && Survival.thermalRing(player,11) == 12
                && Survival.thermalRing(player,21) == 21 && Survival.thermalRing(player,31) == 30
                && Survival.thermalRing(player,45) == 41,"rings crossed comfort threshold or did not activate");
        data.remove("accessories");
        t.assertTrue(Survival.thermalRing(player,0) == 0 && Survival.thermalRing(player,45) == 45,"residual effect");
        t.succeed();
    }

    @GameTest(template = "den_site", batch = BATCH)
    public static void wallBlocksNearestHeatOnly(GameTestHelper test) {
        var world = test.getLevel();
        var pos = corner(test);
        world.setBlock(pos.east(2), Blocks.LAVA.defaultBlockState(), WRITE);
        world.setBlock(pos.east(), Blocks.STONE.defaultBlockState(), WRITE);
        test.assertTrue(ThermalExposure.heat(world, pos) == 0, "heat crossed wall");
        world.setBlock(pos.west(3), Blocks.CAMPFIRE.defaultBlockState(), WRITE);
        test.assertTrue(ThermalExposure.heat(world, pos) == 12, "wall masked exposed fire");
        world.setBlock(pos.east(), Blocks.AIR.defaultBlockState(), WRITE);
        test.assertTrue(ThermalExposure.heat(world, pos) == 15, "opened wall still blocked heat");
        test.succeed();
    }

    // The nearest section corner lies inside the 32 x 24 x 32 template with room on all sides.
    private static BlockPos corner(GameTestHelper test) {
        var center = test.absolutePos(new BlockPos(16, 12, 16));
        return new BlockPos((center.getX() + 8) & ~15, (center.getY() + 8) & ~15, (center.getZ() + 8) & ~15);
    }

    @GameTest(template = "den_site", batch = BATCH)
    public static void heatAcrossEightSections(GameTestHelper test) {
        var world = test.getLevel();
        var pos = corner(test);
        int hits = 0, total = 0;
        for (var fire : BlockPos.betweenClosed(pos.offset(-3, -2, -3), pos.offset(3, 2, 3))) {
            var source = fire.immutable();
            var before = world.getBlockState(source);
            try {
                world.setBlock(source, Blocks.LAVA.defaultBlockState(), WRITE);
                int expected = Math.max(0, 21 - pos.distManhattan(source) * 3);
                int heat = ThermalExposure.heat(world, pos);
                test.assertTrue(heat == expected, "heat " + heat + " expected " + expected + " at " + source.subtract(pos));
                if (heat > 0) hits++;
                total++;
            } finally {
                world.setBlock(source, before, WRITE);
            }
        }
        test.assertTrue(total == 245 && hits == 213 && ThermalExposure.heat(world, pos) == 0, "range changed or stale heat");
        System.out.println("TAS_THERMAL sections=8 positions=" + total + " active=" + hits);
        test.succeed();
    }

    @GameTest(template = "den_site", batch = BATCH)
    public static void closestLiveHeat(GameTestHelper test) {
        var level = test.getLevel();
        var pos = corner(test);
        var near = pos.east();
        var far = pos.north(3).west(2).below();
        var camp = Blocks.CAMPFIRE.defaultBlockState();
        var previous = level.getBlockState(near);
        var other = level.getBlockState(far);
        try {
            level.setBlock(far, Blocks.LAVA.defaultBlockState(), WRITE);
            level.setBlock(near, camp, WRITE);
            test.assertTrue(ThermalExposure.heat(level, pos) == 18, "later adjacent fire must win over distant lava");
            level.setBlock(near, camp.setValue(CampfireBlock.LIT, false), WRITE);
            test.assertTrue(ThermalExposure.heat(level, pos) == 3, "extinguished fire masked lava");
            level.setBlock(far, other, WRITE);
            test.assertTrue(ThermalExposure.heat(level, pos) == 0, "stale palette caused ghost heat");
            level.setBlock(near, Blocks.SOUL_CAMPFIRE.defaultBlockState(), WRITE);
            test.assertTrue(ThermalExposure.heat(level, pos) == 18, "soul fire not counted");
        } finally {
            level.setBlock(near, previous, WRITE);
            level.setBlock(far, other, WRITE);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void coldUnloadedBoundary(GameTestHelper test) {
        var level = test.getLevel();
        var pos = new BlockPos(-1_000_000, 63, 1_000_000);
        var chunks = level.getChunkSource();
        for (int round = 0; round < 2; round++) {
            for (int dx = -1; dx <= 0; dx++) for (int dz = -1; dz <= 0; dz++) {
                test.assertTrue(chunks.getChunkNow((pos.getX() >> 4) + dx, (pos.getZ() >> 4) + dz) == null,
                        "sample brought in an unloaded neighbor");
            }
            if (round == 0)
                test.assertTrue(ThermalExposure.heat(level, pos) == 0 && ThermalExposure.shelter(level, pos, 41) == 41,
                        "unknown terrain supplied shade or heat");
        }
        test.succeed();
    }

    @GameTest(template = "den_site", batch = BATCH, skyAccess = true)
    public static void acaciaAtNoonAndNight(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(16, 8, 16));
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(pos.getBottomCenter());
        long time = level.getDayTime();
        float rain = level.getRainLevel(1), previousRain = level.oRainLevel;
        var crown = pos.above(4);
        var roof = pos.above(3);
        var leaves = Blocks.ACACIA_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        try {
            level.setRainLevel(0);
            level.setDayTime(6000);
            level.updateSkyBrightness();
            // Fix the regional input for the desert comparison, independent of the test world's biome.
            float sun = ThermalExposure.shelter(level, pos, 43);
            test.assertTrue(sun == 47, "missing noon sunlight");
            level.setBlock(crown, leaves, WRITE);
            float shade = ThermalExposure.shelter(level, pos, 43);
            test.assertTrue(shade == 37, "acacia did not shade air");
            float air = Climate.regionalAir(level, player.getX(), player.getY(), player.getZ())
                    - Math.max(0, pos.getY() - 80) * .09f;
            float dry = ThermalExposure.environment(player);
            test.assertTrue(Math.abs(dry - ThermalExposure.shelter(level, pos, air)) < .001f, "player missed canopy");
            player.setSprinting(true);
            test.assertTrue(Math.abs(ThermalExposure.environment(player) - dry - 4) < .001f, "sprint heat");
            player.setSprinting(false);
            level.setBlock(pos, Blocks.WATER.defaultBlockState(), WRITE);
            player.baseTick();
            test.assertTrue(player.isInWater() && Math.abs(ThermalExposure.environment(player) - dry + 12) < .001f, "water cooling");
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), WRITE);
            player.baseTick();
            test.assertTrue(!player.isInWater() && Math.abs(ThermalExposure.environment(player) - dry) < .001f, "stale cooling");
            level.setBlock(roof, Blocks.STONE.defaultBlockState(), WRITE);
            float indoors = ThermalExposure.shelter(level, pos, 43);
            test.assertTrue(Math.abs(indoors - 34.6f) < .001f, "roof below tree did not take precedence");
            level.setDayTime(18000);
            level.updateSkyBrightness();
            test.assertTrue(ThermalExposure.shelter(level, pos, 43) == indoors, "roof leaked night chill");
            level.setBlock(roof, Blocks.AIR.defaultBlockState(), WRITE);
            test.assertTrue(ThermalExposure.shelter(level, pos, 43) == 33, "tree blocked all night cooling");
            level.setBlock(crown, Blocks.AIR.defaultBlockState(), WRITE);
            test.assertTrue(ThermalExposure.shelter(level, pos, 43) == 38, "missing night chill");
            test.assertTrue(Survival.nextTemperature(39.5f, sun) > 39.5f && Survival.nextTemperature(39.5f, shade) < 39.5f,
                    "peak desert shade cannot arrest heatstroke");
            System.out.println("TAS_THERMAL desert=43 noon=" + sun + " acacia=" + shade + " roof=" + indoors + " water=-12 night=38");
        } finally {
            level.setDayTime(time);
            level.setRainLevel(rain);
            level.oRainLevel = previousRain;
            level.updateSkyBrightness();
        }
        test.succeed();
    }
}
