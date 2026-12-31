package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class VeinborerTests {
    private static BlockPos seam(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(new BlockPos(8, 5, 8));
        for (var at : BlockPos.betweenClosed(pos.offset(-2, -1, -2), pos.offset(2, 1, 2))) {
            world.setBlock(at, (at.getY() < pos.getY() ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2);
        }
        return pos;
    }

    @GameTest(template = "site", batch = "veinborer")
    public static void mineralPocket(GameTestHelper test) {
        var world = test.getLevel();
        var pos = seam(test);
        var miner = test.makeMockPlayer(GameType.SURVIVAL);
        miner.setPos(pos.east().getBottomCenter());
        world.setBlock(pos.north(), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        world.setBlock(pos.south(), Blocks.WATER.defaultBlockState(), 2);
        world.setBlock(pos.west(), Blocks.CHEST.defaultBlockState(), 2);
        world.setBlock(pos, Blocks.COPPER_ORE.defaultBlockState(), 2);
        test.assertTrue(Veinborer.disturb(world, pos, miner) == 0 && world.getBlockState(pos).is(Blocks.COPPER_ORE),
                "spawned inside a sealed seam");
        world.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(Veinborer.disturb(world, pos, miner) == 1, "ignored occupied or flooded cells");
        var insects = world.getEntitiesOfClass(Veinborer.class, new AABB(pos).inflate(2));
        test.assertTrue(insects.size() == 1 && insects.getFirst().blockPosition().equals(pos)
                && insects.getFirst().getTarget() == miner && Veinborer.TYPE.get().is(EntityTypeTags.SENSITIVE_TO_BANE_OF_ARTHROPODS),
                "wrong target, position or arthropod tag");
        test.assertTrue(world.getBlockState(pos.north()).is(Blocks.STONE_BRICKS)
                && world.getBlockState(pos.south()).is(Blocks.WATER)
                && world.getBlockState(pos.west()).is(Blocks.CHEST), "altered surroundings");
        test.assertTrue(!Veinborer.alone(world, pos.east(11)) && Veinborer.alone(world, pos.east(15))
                && Veinborer.disturb(world, pos.east(2), miner) == 0, "unbounded mining swarm");
        insects.getFirst().hurt(world.damageSources().genericKill(), 1000);
        int nuggets = 0, flint = 0;
        for (var item : world.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2))) {
            var stack = item.getItem();
            if (stack.is(Items.IRON_NUGGET)) nuggets += stack.getCount();
            if (stack.is(Items.FLINT)) flint += stack.getCount();
        }
        test.assertTrue(nuggets >= 1 && nuggets <= 2 && flint == 1, "missing veinborer drops");
        test.assertTrue(Veinborer.disturb(world, pos.west(2), miner) == 2
                && Veinborer.disturb(world, pos, miner) == 0, "pair size or repeat limit");
        test.succeed();
    }

    private static Veinborer grounded(GameTestHelper test, BlockPos pos) {
        var insect = Veinborer.TYPE.get().create(test.getLevel());
        insect.setPos(pos.getBottomCenter());
        insect.setOnGround(true);
        return insect;
    }

    @GameTest(template = "site", batch = "veinborer")
    public static void hookedShell(GameTestHelper test) {
        var world = test.getLevel();
        var pos = seam(test);
        var miner = test.makeMockPlayer(GameType.SURVIVAL);
        miner.setPos(pos.east().getBottomCenter());
        var hit = world.damageSources().playerAttack(miner);
        var insect = grounded(test, pos);
        miner.setItemInHand(InteractionHand.MAIN_HAND, Equipment.create("sword", "stone"));
        test.assertTrue(insect.hurt(hit, 2) && insect.braced() && !insect.doHurtTarget(miner), "no defenseless interval");
        var tag = new CompoundTag();
        insect.addAdditionalSaveData(tag);
        var loaded = grounded(test, pos);
        loaded.readAdditionalSaveData(tag);
        test.assertTrue(loaded.braced(), "lost defense on reload");
        float hp = loaded.getHealth();
        loaded.invulnerableTime = 0;
        test.assertTrue(loaded.hurt(hit, 2) && Math.abs(hp - loaded.getHealth() - .6F) < .001F, "unprotected shell");
        miner.setItemInHand(InteractionHand.MAIN_HAND, Equipment.create("pickaxe", "stone"));
        hp = loaded.getHealth();
        loaded.invulnerableTime = 0;
        test.assertTrue(loaded.hurt(hit, 2) && hp - loaded.getHealth() == 3 && !loaded.braced(), "pick did not pry loose");
        miner.setItemInHand(InteractionHand.MAIN_HAND, Equipment.create("sword", "stone"));
        loaded.invulnerableTime = 0;
        test.assertTrue(loaded.hurt(hit, 1) && !loaded.braced(), "immediate reattachment");
        test.assertTrue(world.getBlockState(pos.below()).is(Blocks.STONE), "replaced anchor block");
        world.setBlock(pos.below(), Blocks.OAK_PLANKS.defaultBlockState(), 2);
        insect.aiStep();
        test.assertTrue(!insect.braced(), "retained cover on planks");
        var timber = grounded(test, pos);
        test.assertTrue(timber.hurt(hit, 2) && !timber.braced(), "attached to timber");
        world.setBlock(pos.below(), Blocks.DEEPSLATE.defaultBlockState(), 2);
        var timed = grounded(test, pos);
        timed.setPersistenceRequired();
        test.assertTrue(world.addFreshEntity(timed) && timed.hurt(hit, 2) && timed.braced(), "missing deep anchor");
        test.startSequence()
                .thenIdle(15)
                .thenExecute(() -> test.assertTrue(timed.braced(), "released early"))
                .thenIdle(16)
                .thenExecute(() -> test.assertTrue(timed.isAlive() && !timed.braced()
                        && world.getBlockState(pos.below()).is(Blocks.DEEPSLATE), "failed to leave cover"))
                .thenSucceed();
    }
}
