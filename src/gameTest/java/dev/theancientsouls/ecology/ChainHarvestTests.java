package dev.theancientsouls.ecology;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class ChainHarvestTests {
    private static ServerPlayer farmer(ServerLevel world, BlockPos pos) {
        var profile = new GameProfile(UUID.randomUUID(), "Farmer");
        var client = CommonListenerCookie.createInitial(profile, false).clientInformation();
        var player = new ServerPlayer(world.getServer(),world,profile,client);
        player.setPos(pos.east(3).getBottomCenter());
        return player;
    }

    // Deterministic rolls only in this disposable, isolated GameTest batch.
    private static void harvest(ServerPlayer player, BlockPos pos, int seed, boolean cancelled) {
        var world = player.serverLevel();
        var state = ((net.minecraft.world.level.block.CropBlock) Blocks.WHEAT).getStateForAge(7);
        var drop = new BlockDropsEvent(world, pos, state, null, new ArrayList<>(), player, ItemStack.EMPTY);
        if (cancelled) drop.setCanceled(true);
        world.random.setSeed(seed);
        Ecology.harvested(drop);
    }

    private static int winningSeed() {
        for (int i=1; i<10000; i++) if (RandomSource.create(i).nextInt(120)==0) return i;
        throw new AssertionError("No crop roll");
    }

    @GameTest(template="site", batch="berry_encounter")
    public static void pickAndBreakShareOneRoll(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(9, 5, 9));
        var area = new AABB(pos).inflate(4);
        var picker = farmer(level, pos);
        var age = net.minecraft.world.level.block.SweetBerryBushBlock.AGE;
        var bush = Blocks.SWEET_BERRY_BUSH.defaultBlockState();
        var spawns = level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        boolean prior = spawns.get();
        try {
            spawns.set(true, level.getServer());
            level.setBlock(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            level.setBlock(pos.east().below(), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            level.setBlock(pos.east(), Blocks.AIR.defaultBlockState(), 2);
            var hit = new net.minecraft.world.phys.BlockHitResult(pos.getCenter(), net.minecraft.core.Direction.UP, pos, false);
            for (int stage : new int[] {2, 3}) {
                var before = bush.setValue(age, stage);
                level.setBlock(pos, before, 2);
                test.assertTrue(Ecology.encounter(level, pos, before) ==
                        (stage == 3 ? Ecology.Encounter.CROP : Ecology.Encounter.NONE), "incorrect berry maturity");
                level.random.setSeed(1611);
                before.useWithoutItem(level, picker, hit);
                test.assertTrue(level.getBlockState(pos).getValue(age) == 1, "berry pick failed");
                // Whether this real pick hit or missed, the next harvest only
                // gets a roll if the first bush was still immature.
                for (var spider : level.getEntitiesOfClass(Grainweaver.class, area)) spider.discard();
                harvest(picker, pos, winningSeed(), false);
                var group = level.getEntitiesOfClass(Grainweaver.class, area);
                test.assertTrue(group.size() == (stage == 2 ? 1 : 0), "wrong shared roll after berry age " + stage);
                for (var spider : group) spider.discard();
                picker = farmer(level, pos);
            }
        } finally {
            spawns.set(prior, level.getServer());
        }
        test.succeed();
    }

    @GameTest(template="site", batch="chain_harvest")
    public static void oneRollPerHarvester(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(9, 5, 9));
        var area = new AABB(pos).inflate(4);
        level.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), 2);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        int win = winningSeed();
        var first = farmer(level,pos);
        var second = farmer(level,pos);
        var spawns = level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        boolean original = spawns.get();
        try {
            spawns.set(false,level.getServer());
            harvest(first,pos,win,false);
            spawns.set(true,level.getServer());
            harvest(first,pos,win,true);
            test.assertTrue(RandomSource.create(1).nextInt(120)!=0, "fixture must miss");
            harvest(first,pos,1,false);
            for (int i=0;i<32;i++) harvest(first,pos,win,false);
            test.assertTrue(level.getEntitiesOfClass(Grainweaver.class,area).isEmpty(),
                    "cancelled or chain harvest spawned a spider after a miss");
            // A crystal alerts nearby residents only. Its harvest must leave the crop roll available.
            var crystal = Blocks.AMETHYST_CLUSTER.defaultBlockState();
            var bot = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "CrystalBot"));
            var automatic = new BlockDropsEvent(level, pos, crystal, null, new ArrayList<>(), bot, ItemStack.EMPTY);
            test.assertTrue(Ecology.harvester(automatic) == null, "fake player qualified for a crystal alert");
            var drop = new BlockDropsEvent(level, pos, crystal, null, new ArrayList<>(), second, ItemStack.EMPTY);
            drop.setCanceled(true);
            test.assertTrue(Ecology.harvester(drop) == null, "cancelled crystal drop qualified");
            drop.setCanceled(false);
            test.assertTrue(Ecology.harvester(drop) == second, "survival miner rejected");
            Ecology.harvested(drop);
            harvest(second,pos,win,false);
            var group = level.getEntitiesOfClass(Grainweaver.class,area);
            test.assertTrue(group.size()==1 && group.getFirst().getTarget()==second,"second player shared the roll");
            group.getFirst().discard();
            harvest(second,pos,win,false);
            test.assertTrue(level.getEntitiesOfClass(Grainweaver.class,area).isEmpty(),"second roll after a hit");
        } finally {
            spawns.set(original,level.getServer());
        }
        test.runAfterDelay(2, () -> {
            try {
                spawns.set(true,level.getServer());
                harvest(first,pos,win,false);
                var group = level.getEntitiesOfClass(Grainweaver.class,area);
                test.assertTrue(group.size()==1 && group.getFirst().getTarget()==first,"next tick remained locked");
                group.getFirst().discard();
            } finally {
                spawns.set(original,level.getServer());
            }
            test.succeed();
        });
    }
}
