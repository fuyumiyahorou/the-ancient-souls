package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.materials.Materials;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class ThornhornTests {
    private static Thornhorn goat(GameTestHelper test, BlockPos pos) {
        var goat = Thornhorn.TYPE.get().create(test.getLevel());
        goat.setPos(pos.getBottomCenter());
        goat.setOnGround(true);
        test.assertTrue(test.getLevel().addFreshEntity(goat), "failed to add grazer");
        return goat;
    }

    private static BlockPos pasture(GameTestHelper test) {
        var center = test.absolutePos(new BlockPos(9, 5, 9));
        for (var at : BlockPos.betweenClosed(center.offset(-7, -1, -6), center.offset(7, 3, 6)))
            test.getLevel().setBlock(at, (at.getY() < center.getY() ? Blocks.GRASS_BLOCK : Blocks.AIR).defaultBlockState(), 2);
        return center;
    }

    @GameTest(template = "site", batch = "thornhorn_herds")
    public static void surfaceBiomeAndDensity(GameTestHelper test) {
        var level = test.getLevel();
        var type = Thornhorn.TYPE.get();
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        for (var key : List.of(Biomes.MEADOW, Biomes.WINDSWEPT_HILLS, Biomes.WINDSWEPT_GRAVELLY_HILLS,
                Biomes.WINDSWEPT_FOREST, Biomes.SAVANNA, Biomes.SAVANNA_PLATEAU, Biomes.WINDSWEPT_SAVANNA,
                Biomes.WOODED_BADLANDS, Biomes.STONY_PEAKS, Biomes.OCEAN, Biomes.DEEP_DARK)) {
            var entries = biomes.getOrThrow(key).getMobSettings().getMobs(MobCategory.CREATURE).unwrap();
            boolean listed = entries.stream().anyMatch(entry -> entry.type == type
                && entry.minCount == 2 && entry.maxCount == 4);
            test.assertTrue(listed == !(key.equals(Biomes.OCEAN) || key.equals(Biomes.DEEP_DARK)), "biome " + key);
        }
        // The GameTest barrier is a roof. Use an exposed ledge above it for the heightmap test.
        var pos = test.absolutePos(new BlockPos(9, 5, 9)).atY(120);
        var herd = new ArrayList<Thornhorn>();
        try {
            level.setBlock(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            test.assertTrue(SpawnPlacements.checkSpawnRules(type, level, MobSpawnType.NATURAL, pos, level.random),
                "open grass rejected");
            level.setBlock(pos.above(3), Blocks.STONE.defaultBlockState(), 2);
            test.assertTrue(!Thornhorn.naturalSite(level, pos), "covered pasture accepted");
            level.setBlock(pos.above(3), Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(pos.below(), Blocks.STONE_BRICKS.defaultBlockState(), 2);
            test.assertTrue(!Thornhorn.naturalSite(level, pos), "masonry accepted");
            level.setBlock(pos.below(), Blocks.TERRACOTTA.defaultBlockState(), 2);
            test.assertTrue(Thornhorn.naturalSite(level, pos), "badlands shelf rejected");
            for (int x : new int[]{-4, -2, 2, 4}) herd.add(goat(test, pos.east(x)));
            test.assertTrue(!Thornhorn.naturalSite(level, pos), "herd cap bypassed");
        } finally {
            for (var animal : herd) animal.discard();
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(pos.above(3), Blocks.AIR.defaultBlockState(), 2);
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = "thornhorn_herds")
    public static void predatorAndLimitedDefense(GameTestHelper test) {
        var pos = pasture(test);
        var level = test.getLevel();
        var first = goat(test, pos);
        var herd = List.of(first, goat(test, pos.north(3)), goat(test, pos.south(3)), goat(test, pos.west(3)));
        var wolf = EntityType.WOLF.create(level);
        wolf.setPos(pos.east(5).getBottomCenter());
        test.assertTrue(first.predator(wolf) && !first.predator(EntityType.SHEEP.create(level))
            && first.getTarget() == null && !first.ramming(), "unprovoked attack or missing predator");
        wolf.setTame(true, false);
        test.assertTrue(!first.predator(wolf), "panicked at a calm pet");
        wolf.setTame(false, false);
        test.assertTrue(first.hurt(level.damageSources().mobAttack(wolf), 1), "failed to disturb herd");
        test.assertTrue(first.getTarget() == wolf && herd.stream().filter(g -> g.getTarget() == wolf).count() == 3,
            "alarm did not reach exactly two herd mates");
        wolf.setPos(pos.east(22).getBottomCenter());
        herd.forEach(Thornhorn::defend);
        test.assertTrue(herd.stream().allMatch(g -> g.getTarget() == null && !g.ramming()),
            "pursuit continued outside pasture");
        test.succeed();
    }

    @GameTest(template = "site", batch = "thornhorn_herds")
    public static void rushSidestepAndCover(GameTestHelper test) {
        var pos = pasture(test);
        var level = test.getLevel();
        var ram = goat(test, pos);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(pos.east(5).getBottomCenter());
        test.assertTrue(ram.getTarget() == null && ram.hurt(level.damageSources().playerAttack(player), 1),
            "neutrality or incoming hit");
        ram.setDeltaMovement(Vec3.ZERO);
        for (int i = 0; i < 9; i++) ram.defend();
        test.assertTrue(!ram.ramming(), "ram started before lowering the head");
        ram.defend();
        test.assertTrue(ram.ramming() && ram.getDeltaMovement().x > .45, "no straight rush");
        player.setPos(pos.east(4).south(3).getBottomCenter());
        ram.defend();
        test.assertTrue(ram.ramming() && Math.abs(ram.getDeltaMovement().z) < .001, "rush steered after a sidestep");
        for (int y = 0; y < 3; y++) for (int z = -1; z <= 3; z++)
            level.setBlock(pos.offset(2, y, z), Blocks.STONE.defaultBlockState(), 2);
        ram.defend();
        test.assertTrue(!ram.ramming() && ram.getTarget() == null && ram.getDeltaMovement().horizontalDistance() < .1,
            "continued through cover");
        test.succeed();
    }

    @GameTest(template = "site", batch = "thornhorn_herds")
    public static void oneImpactCooldownAndLoot(GameTestHelper test) {
        var pos = pasture(test);
        var level = test.getLevel();
        var ram = goat(test, pos);
        var cow = EntityType.COW.create(level);
        cow.setPos(pos.east(5).getBottomCenter());
        ram.hurt(level.damageSources().mobAttack(cow), 1);
        ram.setDeltaMovement(Vec3.ZERO);
        for (int i = 0; i < 10; i++) ram.defend();
        test.assertTrue(ram.ramming(), "missing impact run");
        cow.setPos(pos.east().getBottomCenter());
        ram.defend();
        float health = cow.getHealth();
        test.assertTrue(health < cow.getMaxHealth() && !ram.ramming() && ram.getTarget() == null, "missed impact");
        ram.defend();
        test.assertTrue(cow.getHealth() == health, "repeated impact");
        var tag = ram.saveWithoutId(new CompoundTag());
        var reloaded = Thornhorn.TYPE.get().create(level);
        reloaded.load(tag);
        reloaded.invulnerableTime = 0;
        test.assertTrue(reloaded.hurt(level.damageSources().mobAttack(cow), 1)
            && reloaded.getTarget() == null && !reloaded.ramming(), "reload bypassed recovery");
        ram.hurt(level.damageSources().genericKill(), 1000);
        int horns = 0, sinew = 0;
        for (var entity : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2))) {
            var stack = entity.getItem();
            if (stack.is(Materials.HARD_HORN.get())) horns += stack.getCount();
            else if (stack.is(Materials.SINEW.get())) sinew += stack.getCount();
            else test.assertTrue(stack.is(Items.MUTTON) || stack.is(Items.COOKED_MUTTON), "unexpected equipment drop");
        }
        test.assertTrue(horns == 1 && sinew >= 1 && sinew <= 2, "missing horn or sinew");
        test.succeed();
    }
}
