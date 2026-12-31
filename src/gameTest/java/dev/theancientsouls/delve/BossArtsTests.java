package dev.theancientsouls.delve;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class BossArtsTests {
    private static final class Arena {
        final GameTestHelper test;
        final BlockPos home;
        final List<Player> players = new ArrayList<>();
        DelveBoss boss;

        Arena(GameTestHelper test, int rank) {
            this.test = test;
            home = test.absolutePos(new BlockPos(8, 4, 8));
            boss = DelveBoss.create(test.getLevel(), rank);
            boss.setHome(home);
            boss.setPos(home.getBottomCenter());
        }

        Player add(double x, double z) {
            var player = test.makeMockPlayer(GameType.SURVIVAL);
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            player.setHealth(100);
            player.setPos(home.getBottomCenter().add(x, 0, z));
            players.add(player);
            if (players.size() == 1) boss.setTarget(player);
            return player;
        }

        void advance(int ticks) {
            for (int i = 0; i < ticks; i++) BossArts.advance(boss, players);
        }

        void start() {
            for (var p : players) {
                p.setHealth(100);
                p.invulnerableTime = 0;
            }
            for (int i = 0; i < 60 && boss.windup() == 0; i++) advance(1);
            test.assertTrue(boss.windup() == (boss.secondPhase() ? 30 : 36), "missing or shortened warning");
        }

        void impact() {
            advance(boss.windup() - 1);
            for (var p : players) test.assertTrue(p.getHealth() == 100, "hit before impact");
            advance(1);
            test.assertTrue(boss.windup() == 0, "windup did not end");
        }

        void reload() {
            var saved = boss.saveWithoutId(new CompoundTag());
            var copy = DelveBoss.create(test.getLevel(), boss.rank());
            copy.load(saved);
            test.assertTrue(copy.windup() == boss.windup() && home.equals(copy.home()), "cast timer or arena lost");
            boss = copy;
        }

        void hit(Player... victims) {
            for (var player : players) test.assertTrue((player.getHealth() < 100) == List.of(victims).contains(player),
                "unexpected damage at " + player.position().subtract(home.getBottomCenter()) + " hp=" + player.getHealth());
        }
    }

    @GameTest(template = "site", batch = "delve_arts")
    public static void gaolerLockedFaultThenJumpableRings(GameTestHelper test) {
        var arena = new Arena(test, 1);
        var marked = arena.add(0, 4);
        var standing = arena.add(0, 2);
        var jumping = arena.add(2, 2);
        var inside = arena.add(1, 0);
        var outer = arena.add(6, 0);
        arena.start();
        arena.advance(13);
        marked.setPos(arena.home.getBottomCenter().add(3, 0, 4));
        arena.boss.setHealth(arena.boss.getMaxHealth() / 2);
        arena.reload();
        arena.impact();
        arena.hit(standing);
        arena.reload();
        arena.start();
        jumping.setPos(jumping.position().add(0, 1, 0));
        arena.impact();
        arena.hit(standing, outer);
        arena.boss.setTarget(standing);
        inside.setPos(arena.home.getBottomCenter().add(1.5, 0, 3));
        arena.start();
        arena.impact();
        arena.hit(standing, marked);
        test.succeed();
    }

    @GameTest(template = "site", batch = "delve_arts")
    public static void priestLocksMultipleBrandsThenReversesBreath(GameTestHelper test) {
        var arena = new Arena(test, 2);
        var aim = arena.add(0, 4);
        var marked = arena.add(4, 0);
        var immune = arena.add(0, 3);
        immune.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 100));
        var rear = arena.add(0, -4);
        arena.start();
        aim.setPos(arena.home.getBottomCenter().add(-3, 0, 4));
        arena.reload();
        arena.impact();
        arena.hit(marked);
        aim.setPos(arena.home.getBottomCenter().add(0, 0, 4));
        arena.boss.setTarget(aim);
        arena.start();
        arena.impact();
        arena.hit(aim);
        arena.boss.setHealth(arena.boss.getMaxHealth() * .4f);
        arena.start();
        marked.setPos(marked.position().add(0, 0, 2));
        arena.impact();
        arena.hit(aim, marked);
        arena.start();
        var level = test.getLevel();
        var wall = arena.home.south(2);
        for (int i = 0; i < 3; i++) level.setBlock(wall.above(i), Blocks.OAK_PLANKS.defaultBlockState(), 3);
        arena.impact();
        arena.hit(rear);
        test.assertTrue(level.getBlockState(wall).is(Blocks.OAK_PLANKS) && level.isEmptyBlock(wall.north())
            && !rear.isOnFire(), "breath altered shelter or ignited a player");
        test.succeed();
    }

    @GameTest(template = "site", batch = "delve_arts")
    public static void weaverRotatesThreadsAndChecksGazeAtImpact(GameTestHelper test) {
        var arena = new Arena(test, 3);
        var aim = arena.add(0, 4);
        var striped = arena.add(4, 2);
        var side = arena.add(2, 4);
        var flank = arena.add(0, 2);
        arena.add(0, 7);
        arena.start();
        arena.impact();
        arena.hit(aim, striped, flank);
        arena.start();
        aim.setYRot(180);
        striped.setYRot(0);
        side.setYRot(0);
        flank.setYRot(90);
        arena.impact();
        arena.hit(aim);
        arena.boss.setHealth(arena.boss.getMaxHealth() * .4f);
        arena.start();
        arena.impact();
        arena.hit(aim, side, flank);
        arena.start();
        arena.advance(12);
        aim.setYRot(0);
        arena.reload();
        arena.impact();
        arena.hit(flank);
        test.succeed();
    }

    @GameTest(template = "site", batch = "delve_arts")
    public static void suspendedEncounterDropsPendingHit(GameTestHelper test) {
        var arena = new Arena(test, 1);
        var target = arena.add(0, 4);
        for (var mode : List.of(GameType.CREATIVE, GameType.SPECTATOR)) {
            var spectator = test.makeMockPlayer(mode);
            spectator.setPos(target.position());
            spectator.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            arena.players.add(spectator);
        }
        arena.start();
        arena.advance(35);
        arena.boss.setNoAi(true);
        BossArts.interrupt(arena.boss);
        arena.reload();
        arena.boss.setNoAi(false);
        arena.advance(20);
        arena.hit();
        test.assertTrue(arena.boss.windup() == 0, "stale attack resumed");
        arena.start();
        target.setPos(arena.home.getBottomCenter().add(0, 0, 7));
        arena.impact();
        arena.hit();
        test.succeed();
    }
}
