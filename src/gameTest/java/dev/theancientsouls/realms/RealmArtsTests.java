package dev.theancientsouls.realms;

import dev.theancientsouls.delve.DelveBoss;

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
public final class RealmArtsTests {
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
            for (int i = 0; i < ticks; i++) RealmArts.advance(boss, players);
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

    @GameTest(template="site", batch="realm_arts")
    public static void pressureAndReversingCurrent(GameTestHelper test) {
        var a = new Arena(test, 4);
        var heavy = a.add(4, 3);
        var light = a.add(-4, 3);
        light.setShiftKeyDown(true);
        a.start();
        a.advance(12);
        a.reload();
        var late = a.add(-2, 1);
        a.impact();
        a.hit(heavy);
        for (int x=1; x<=4; x++) test.getLevel().setBlockAndUpdate(a.home.offset(x,-1,3), Blocks.STONE.defaultBlockState());
        heavy.setOnGround(true);
        a.start();
        a.impact();
        a.hit(heavy);
        test.assertTrue(heavy.getDeltaMovement().x < 0, "current failed to push upstream");
        a.boss.setHealth(a.boss.getMaxHealth() * .4f);
        heavy.setShiftKeyDown(true);
        a.start();
        a.advance(27);
        late.setShiftKeyDown(true);
        a.impact();
        a.hit(late);
        a.start();
        a.impact();
        a.hit(light,late);
        test.succeed();
    }

    @GameTest(template="site", batch="realm_arts")
    public static void thermalShockAndCooling(GameTestHelper test) {
        var a = new Arena(test, 5);
        var moving = a.add(3, 0);
        var steady = a.add(0, 3);
        var resistant = a.add(-4, 0);
        resistant.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 100));
        a.start();
        moving.setPos(a.home.getBottomCenter().add(5,0,0));
        resistant.setPos(a.home.getBottomCenter().add(-6,0,0));
        a.impact();
        a.hit(moving);
        a.start();
        a.impact();
        a.hit(moving);
        a.boss.setHealth(a.boss.getMaxHealth() * .4f);
        a.start();
        steady.setPos(a.home.getBottomCenter().add(0,0,4));
        a.impact();
        a.hit(steady);
        a.start();
        a.impact();
        a.hit(steady);
        test.succeed();
    }

    @GameTest(template="site", batch="realm_arts")
    public static void gravityAndAlternatingOrbit(GameTestHelper test) {
        var a = new Arena(test, 6);
        a.boss.setPos(a.home.getBottomCenter().add(0,.8,0));
        var outer = a.add(-4, 4);
        var inner = a.add(2, 2);
        var hidden = a.add(5, 0);
        outer.setOnGround(true);
        a.start();
        for (int y=0; y<4; y++) test.getLevel().setBlockAndUpdate(a.home.offset(3,y,0), Blocks.STONE.defaultBlockState());
        a.impact();
        a.hit(outer);
        test.assertTrue(outer.getDeltaMovement().lengthSqr()==0, "shove over a gap");
        a.start();
        a.impact();
        a.hit(outer);
        a.boss.setHealth(a.boss.getMaxHealth() * .4f);
        a.start();
        a.impact();
        a.hit(inner,outer);
        a.start();
        a.impact();
        a.hit(inner);
        test.assertTrue(!test.getLevel().isEmptyBlock(a.home.offset(3,0,0)), "cover destroyed");
        test.succeed();
    }

    @GameTest(template="site", batch="realm_arts")
    public static void interruptAndIsolateOldCasts(GameTestHelper test) {
        for (int rank=1; rank<=3; rank++) {
            var a = new Arena(test, rank);
            a.add(2, 0);
            a.boss.setWindup(18);
            a.advance(20);
            RealmArts.interrupt(a.boss);
            test.assertTrue(a.boss.windup()==18, "overwrote old dungeon cast");
        }
        var a = new Arena(test, 4);
        a.add(2, 0);
        a.start();
        a.boss.interrupt();
        a.advance(20);
        test.assertTrue(a.boss.windup()==0, "interrupted cast continued");
        a.hit();
        test.succeed();
    }
}
