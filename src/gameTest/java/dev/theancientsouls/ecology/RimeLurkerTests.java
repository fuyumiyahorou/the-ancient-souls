package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.food.MobFoodDrops;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RimeLurkerTests {
    private static final String BATCH = "expedition_lurker";

    private static BlockPos shelf(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(7, 4, 7));
        for (int x=-4; x<=6; x++) for (int z=-2; z<=2; z++) {
            var at = pos.offset(x,0,z);
            level.setBlockAndUpdate(at.below(), Blocks.SNOW_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
        }
        return pos;
    }

    private static RimeLurker animal(GameTestHelper test, BlockPos pos) {
        var mob = RimeLurker.TYPE.get().create(test.getLevel());
        mob.setPos(pos.getBottomCenter());
        mob.setOnGround(true);
        mob.setYBodyRot(0);
        return mob;
    }

    @GameTest(template = "site", batch = BATCH, skyAccess = true)
    public static void mountainEncounter(GameTestHelper test) {
        var level = test.getLevel();
        var registry = level.registryAccess().registryOrThrow(Registries.BIOME);
        var type = RimeLurker.TYPE.get();
        for (var key : List.of(Biomes.GROVE, Biomes.FROZEN_PEAKS, Biomes.JAGGED_PEAKS, Biomes.SNOWY_SLOPES, Biomes.PLAINS)) {
            var entries = registry.getOrThrow(key).getMobSettings().getMobs(MobCategory.MONSTER).unwrap().stream()
                    .filter(spawn -> spawn.type == type).toList();
            test.assertTrue(key.equals(Biomes.PLAINS) ? entries.isEmpty()
                    : entries.size() == 1 && entries.getFirst().maxCount == 1, "bad cold range: " + key);
        }
        var pos = shelf(test);
        test.assertTrue(!RimeLurker.habitat(level,pos,0) && RimeLurker.habitat(level,pos,1), "missing stage gate");
        var mob = type.create(level, null, pos, MobSpawnType.NATURAL, false, false);
        test.assertTrue(mob != null && level.addFreshEntity(mob) && !RimeLurker.habitat(level,pos.east(2),3)
                && !mob.getPersistentData().getBoolean(Elites.ELITE) && !mob.canFreeze(), "duplicate or elite resident");
        level.getRandomSequence(MobFoodDrops.SEQUENCE).setSeed(6L); // retained food branch
        mob.hurt(level.damageSources().genericKill(), 1000);
        var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2));
        var meat = BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(
                TheAncientSouls.MOD_ID, "reptile_meat")).orElseThrow();
        int snowballs = 0, cuts = 0;
        for (var drop : drops) {
            var stack = drop.getItem();
            if (stack.is(Items.SNOWBALL)) snowballs += stack.getCount();
            else if (stack.is(meat)) cuts += stack.getCount();
            else test.fail("unexpected unassisted drop: " + stack);
        }
        test.assertTrue(drops.size() == 2 && snowballs >= 1 && snowballs <= 3 && cuts >= 1 && cuts <= 2,
                "unassisted drops: snowballs=" + snowballs + ", reptile meat=" + cuts);
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void slideDirectionAndHeat(GameTestHelper test) {
        var level = test.getLevel();
        var pos = shelf(test);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(pos.east(5).getBottomCenter());
        var mob = animal(test,pos);
        mob.setTarget(player);
        mob.advance();
        test.assertTrue(mob.sliding() && mob.getDeltaMovement().x > .5, "snow slide did not start");
        var copy = animal(test,pos);
        copy.load(mob.saveWithoutId(new CompoundTag()));
        player.setPos(pos.east(4).north(2).getBottomCenter());
        copy.setTarget(player);
        copy.advance();
        test.assertTrue(copy.sliding() && copy.getDeltaMovement().x > .5 && Math.abs(copy.getDeltaMovement().z)<.001,
                "saved slide homed in on sidestepping player");
        var fire = pos.east(2);
        level.setBlockAndUpdate(fire, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT,false));
        copy.advance();
        test.assertTrue(copy.sliding() && !copy.retreating(), "cold hearth caused retreat");
        level.setBlockAndUpdate(fire, Blocks.CAMPFIRE.defaultBlockState());
        copy.advance();
        test.assertTrue(copy.retreating() && !copy.sliding() && copy.getDeltaMovement().x < 0
                && !copy.doHurtTarget(player) && CampfireBlock.isLitCampfire(level.getBlockState(fire)),
                "failed heat retreat or changed heat source");
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void scaleFracture(GameTestHelper test) {
        var level = test.getLevel();
        var pos = shelf(test);
        var attacker = EntityType.ZOMBIE.create(level);
        var front = animal(test,pos);
        var side = animal(test,pos);
        attacker.setPos(pos.south(2).getBottomCenter());
        front.hurt(level.damageSources().mobAttack(attacker), 6);
        attacker.setPos(pos.east(2).getBottomCenter());
        side.hurt(level.damageSources().mobAttack(attacker), 6);
        test.assertTrue(!front.fractured() && side.fractured() && side.getHealth() < front.getHealth(),
                "broadside did not open the scales");
        var restored = animal(test,pos);
        restored.load(side.saveWithoutId(new CompoundTag()));
        test.assertTrue(restored.fractured(), "lost injury across reload");
        restored.invulnerableTime = 0;
        restored.setYBodyRot(0);
        float before = restored.getHealth();
        attacker.setPos(pos.south(2).getBottomCenter());
        restored.hurt(level.damageSources().mobAttack(attacker), 6);
        test.assertTrue(before - restored.getHealth() > front.getMaxHealth() - front.getHealth(), "armor still active");
        for (int i=0; i<100; i++) restored.advance();
        test.assertTrue(!restored.fractured(), "fracture did not recover");
        test.succeed();
    }
}
