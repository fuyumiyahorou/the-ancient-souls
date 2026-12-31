package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class GrainweaverTests {
    private static BlockPos field(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(new BlockPos(8, 5, 8));
        for (var at : BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(4, 2, 1))) {
            world.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
        }
        world.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), 2);
        world.setBlock(pos, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7), 2);
        return pos;
    }

    private static Grainweaver spider(GameTestHelper test, BlockPos pos) {
        var mob = Grainweaver.TYPE.get().create(test.getLevel());
        mob.setPos(pos.getBottomCenter().add(0, -1.0 / 16, 0));
        mob.setOnGround(true);
        return mob;
    }

    @GameTest(template = "site", batch = "field_grainweaver")
    public static void ripeFieldAtNight(GameTestHelper test) {
        var world = test.getLevel();
        var pos = field(test);
        long time = world.getDayTime();
        try {
            world.setDayTime(6000);
            test.assertTrue(!Grainweaver.naturalSite(world, pos), "daytime field spawn");
            world.setDayTime(18000);
            world.updateSkyBrightness();
            var type = Grainweaver.TYPE.get();
            test.assertTrue(SpawnPlacements.isSpawnPositionOk(type, world, pos)
                    && SpawnPlacements.checkSpawnRules(type, world, MobSpawnType.NATURAL, pos, world.random),
                    "night spawn on farmland rejected");
            var mob = spider(test, pos);
            test.assertTrue(type.is(EntityTypeTags.SENSITIVE_TO_BANE_OF_ARTHROPODS)
                    && mob.getPersistentData().getBoolean(Elites.ELITE), "missing arthropod tag or elite exclusion");
            test.assertTrue(world.addFreshEntity(mob) && !Grainweaver.alone(world, pos.east(8))
                    && Grainweaver.alone(world, pos.east(20)), "field density radius");
            var soil = world.getBlockState(pos.below());
            soil.getBlock().fallOn(world, soil, pos.below(), mob, 3);
            test.assertTrue(world.getBlockState(pos.below()).is(Blocks.FARMLAND)
                    && world.getBlockState(pos).getValue(CropBlock.AGE) == 7, "trampled crop");
            mob.hurt(world.damageSources().genericKill(), 1000);
            int silk = world.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2)).stream()
                    .map(ItemEntity::getItem).filter(stack -> stack.is(Items.STRING)).mapToInt(stack -> stack.getCount()).sum();
            test.assertTrue(silk >= 1 && silk <= 2, "missing string");
            world.setBlock(pos, Blocks.WHEAT.defaultBlockState(), 2);
            test.assertTrue(!Grainweaver.naturalSite(world, pos), "spawned on seedlings");
        } finally {
            world.setDayTime(time);
            world.updateSkyBrightness();
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = "field_grainweaver")
    public static void ambushAndCounterplay(GameTestHelper test) {
        var world = test.getLevel();
        var pos = field(test);
        long time = world.getDayTime();
        try {
            world.setDayTime(18000);
            world.updateSkyBrightness();
            var target = EntityType.COW.create(world);
            target.setPos(pos.east(3).getBottomCenter());
            var mob = spider(test, pos);
            test.assertTrue(mob.pounce(target) && mob.getDeltaMovement().x > 0 && mob.getDeltaMovement().y > 0
                    && !mob.pounce(target), "pounce direction or cooldown");
            test.assertTrue(mob.doHurtTarget(target) && target.hasEffect(MobEffects.DIG_SLOWDOWN), "missing silk bite");
            var tag = new CompoundTag();
            mob.addAdditionalSaveData(tag);
            var loaded = spider(test, pos);
            loaded.readAdditionalSaveData(tag);
            var second = EntityType.COW.create(world);
            second.setPos(target.position());
            test.assertTrue(!loaded.pounce(second) && loaded.doHurtTarget(second)
                    && !second.hasEffect(MobEffects.DIG_SLOWDOWN), "repeated silk after reload");
            var wheat = world.getBlockState(pos);
            world.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
            test.assertTrue(!spider(test, pos).pounce(second), "ambush after last cover harvested");
            world.setBlock(pos, wheat, 2);
        } finally {
            world.setDayTime(time);
            world.updateSkyBrightness();
        }
        var lamp = pos.north();
        world.setBlock(lamp, Blocks.GLOWSTONE.defaultBlockState(), 2);
        test.startSequence()
            .thenWaitUntil(() -> test.assertTrue(world.getBrightness(LightLayer.BLOCK, pos) >= 8, "waiting for light"))
            .thenExecute(() -> {
                long before = world.getDayTime();
                try {
                    world.setDayTime(18000);
                    world.updateSkyBrightness();
                    var target = EntityType.COW.create(world);
                    target.setPos(pos.east(3).getBottomCenter());
                    test.assertTrue(!Grainweaver.naturalSite(world, pos) && !spider(test, pos).pounce(target),
                            "torchlight failed to break cover");
                } finally {
                    world.setDayTime(before);
                    world.updateSkyBrightness();
                }
            })
            .thenSucceed();
    }
}
