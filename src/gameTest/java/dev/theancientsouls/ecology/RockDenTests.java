package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.myth.drakes.ElementalDrakes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class RockDenTests {
    @GameTest(template = "empty", batch = "rock_dens")
    public static void sharedSpawnRefuge(GameTestHelper test) {
        var level = test.getLevel();
        var spawn = level.getLevelData().getSpawnPos();
        test.assertTrue(SpawnRefuge.excludesDen(level, spawn.getX() - 64, spawn.getZ())
                && !SpawnRefuge.excludesDen(level, spawn.getX() - 65, spawn.getZ())
                && !SpawnRefuge.excludesDen(level, spawn.getX() + 46, spawn.getZ() + 46),
                "den exclusion must be circular, inclusive and relative to shared spawn");
        test.assertTrue(SpawnRefuge.protects(level, spawn.south(24).above(24))
                && !SpawnRefuge.protects(level, spawn.south(25))
                && !SpawnRefuge.protects(level, spawn.below(25)),
                "spawn protection must leave deep caves and distant targets alone");
        var visitor = test.makeMockPlayer(GameType.SURVIVAL);
        var wild = RockBeast.TYPE.get().create(level);
        var dragon = ElementalDrakes.wild(1, false).create(level);
        test.assertTrue(SpawnRefuge.opening(71999) && !SpawnRefuge.opening(72000),"three-day refuge boundary");
        wild.setPos(spawn.east(25).getBottomCenter());
        dragon.setPos(wild.position());
        visitor.setPos(spawn.east(24).getBottomCenter());
        test.assertTrue(wild.canAttack(visitor) && dragon.canAttack(visitor),"scripted monsters protected");
        net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(wild,level, level.getCurrentDifficultyAt(spawn), net.minecraft.world.entity.MobSpawnType.NATURAL,null);
        SpawnRefuge.naturalNest(dragon);
        test.assertTrue(!wild.canAttack(visitor) && !wild.doHurtTarget(visitor) && !dragon.canAttack(visitor),
                "a returning player remained vulnerable to an already spawned rock beast");
        visitor.setPos(spawn.east(26).getBottomCenter());
        test.assertTrue(wild.canAttack(visitor) && dragon.canAttack(visitor), "protection followed the player out of spawn");
        dragon.setTarget(visitor);
        visitor.setPos(spawn.east(24).getBottomCenter());
        test.assertTrue(dragon.canAttack(visitor),"returning to spawn broke aggro");
        dragon.setTarget(null);
        test.assertTrue(dragon.canAttack(visitor),"target reset restored refuge");
        var elder=ElementalDrakes.wild(1,true).create(level);
        elder.setPos(wild.position());
        SpawnRefuge.naturalNest(elder);
        test.assertTrue(elder.canAttack(visitor),"elder became a practice dummy");
        test.assertTrue(wild.hurt(level.damageSources().playerAttack(visitor),5) && wild.canAttack(visitor),
                "player damage did not cancel protection");
        test.succeed();
    }

    private static BlockPos chamber(GameTestHelper test) {
        var world = test.getLevel();
        var center = test.absolutePos(new BlockPos(12, 6, 12));
        var floor = center.offset(8 - (center.getX() & 15), 0, 8 - (center.getZ() & 15));
        for (var at : BlockPos.betweenClosed(floor.offset(-6, 0, -6), floor.offset(5, 4, 5))) {
            int dy = at.getY() - floor.getY();
            world.setBlock(at, (dy == 0 || dy == 4 ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2);
        }
        return floor;
    }

    @GameTest(template = "site", batch = "rock_dens")
    public static void stoneGallery(GameTestHelper test) {
        var world = test.getLevel();
        var floor = chamber(test);
        var random = RandomSource.create(1196);
        var obstacle = floor.east();
        for (var block : new Block[]{Blocks.CHEST, Blocks.DIAMOND_ORE, Blocks.WATER, Blocks.STONE_BRICKS}) {
            world.setBlock(obstacle, block.defaultBlockState(), 2);
            test.assertTrue(!DenFeature.inset(world, floor, random) && world.getBlockState(obstacle).is(block)
                    && world.getBlockState(floor).is(Blocks.STONE), "den replaced "+block);
        }
        world.setBlock(obstacle, Blocks.STONE.defaultBlockState(), 2);
        var id = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, "rock_den");
        var configured = world.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).get(id);
        test.assertTrue(world.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).containsKey(id)
                && configured != null && configured.place(world, world.getChunkSource().getGenerator(), random, floor.above(4)),
                "missing registered den feature or no gallery selected");
        int count = 0;
        for (var at : BlockPos.betweenClosed(floor.offset(-6, 0, -6), floor.offset(5, 0, 5))) {
            test.assertTrue(world.isEmptyBlock(at.above()) && world.isEmptyBlock(at.above(2)), "blocked passage");
            var state = world.getBlockState(at);
            if (!state.is(RockDen.BLOCK.get())) continue;
            count++;
            test.assertTrue(world.getBlockTicks().hasScheduledTick(at, RockDen.BLOCK.get()), "no first check");
            test.assertTrue(Equipment.create("pickaxe", "stone").isCorrectToolForDrops(state), "stone pick cannot clear den");
            var drops = Block.getDrops(state, world, at, null);
            var shell = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, "rock_shell");
            test.assertTrue(drops.size() == 1 && drops.getFirst().is(BuiltInRegistries.ITEM.get(shell)), "den loot");
        }
        test.assertTrue(count == 1, "wrong number of dens");
        test.succeed();
    }

    @GameTest(template = "site", batch = "rock_dens")
    public static void residentAndRecovery(GameTestHelper test) {
        var world = test.getLevel();
        var floor = chamber(test);
        var source = floor.above().east(2);
        var visitor = test.makeMockPlayer(GameType.SURVIVAL);
        visitor.setPos(floor.above().west(5).getBottomCenter());
        world.setBlock(floor, RockDen.BLOCK.get().defaultBlockState(), 2);
        world.setBlock(source, Blocks.GLOWSTONE.defaultBlockState(), 2);
        test.startSequence()
                .thenWaitUntil(() -> test.assertTrue(world.getBrightness(LightLayer.BLOCK, floor.above()) > 7
                        && !world.canSeeSky(floor.above()), "waiting for gallery lighting"))
                .thenExecute(() -> {
                    test.assertTrue(!RockDen.wake(world, floor, visitor), "spawned under a lamp");
                    world.setBlock(source, Blocks.AIR.defaultBlockState(), 2);
                })
                .thenWaitUntil(() -> test.assertTrue(world.getBrightness(LightLayer.BLOCK, floor.above()) <= 7,
                        "waiting for lamp removal"))
                .thenExecute(() -> checkResident(test, floor))
                .thenSucceed();
    }

    private static void checkResident(GameTestHelper test, BlockPos floor) {
        var world = test.getLevel();
        var random = RandomSource.create(3);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(floor.above().east().getBottomCenter());
        test.assertTrue(!RockDen.wake(world, floor, player), "spawned inside a player's reach");
        player.setPos(floor.above().west(5).getBottomCenter());
        world.setBlock(floor.west(2).above(), Blocks.STONE.defaultBlockState(), 2);
        world.setBlock(floor.west(2).above(2), Blocks.STONE.defaultBlockState(), 2);
        test.assertTrue(!RockDen.wake(world, floor, player), "spawned through a wall");
        world.setBlock(floor.west(2).above(), Blocks.AIR.defaultBlockState(), 2);
        world.setBlock(floor.west(2).above(2), Blocks.AIR.defaultBlockState(), 2);
        var wild = RockBeast.TYPE.get().create(world);
        wild.setPos(floor.above().east(3).getBottomCenter());
        test.assertTrue(world.addFreshEntity(wild) && !RockDen.wake(world, floor, player), "ignored nearby wild beast");
        wild.discard();
        test.assertTrue(RockDen.wake(world, floor, player) && !RockDen.wake(world, floor, player), "missing or duplicate guard");
        var residents = world.getEntitiesOfClass(RockBeast.class, new AABB(floor).inflate(2), RockBeast::isAlive);
        test.assertTrue(residents.size() == 1 && world.getBlockState(floor).getValue(BlockStateProperties.OCCUPIED),
                "guard occupancy");
        var guard = residents.getFirst();
        EcologyTestsHealth.check(test, guard, 40);
        test.assertTrue(guard.denChief() && guard.hasCustomName() && guard.getHealth() == guard.getMaxHealth(),
                "den woke a wild beast instead of a chief");
        test.assertTrue(guard.getTarget() == player && guard.canAttack(player), "guard did not defend home");
        var saved = new CompoundTag();
        guard.saveWithoutId(saved);
        var reloaded = RockBeast.TYPE.get().create(world);
        reloaded.load(saved);
        player.setPos(floor.above().west(RockDen.TERRITORY + 1).getBottomCenter());
        test.assertTrue(!reloaded.canAttack(player) && reloaded.getRestrictCenter().equals(floor), "lost guard territory");
        test.assertTrue(RockDen.check(world, floor, random) < RockDen.RECOVERY, "abandoned living guard");
        guard.discard();
        test.assertTrue(RockDen.check(world, floor, random) == RockDen.RECOVERY
                && !world.getBlockState(floor).getValue(BlockStateProperties.OCCUPIED), "missing recovery interval");
        player.setPos(floor.above().west(5).getBottomCenter());
        world.destroyBlock(floor, false);
        test.assertTrue(RockDen.check(world, floor, random) == 0 && !RockDen.wake(world, floor, player), "cleared den woke");
    }
}
