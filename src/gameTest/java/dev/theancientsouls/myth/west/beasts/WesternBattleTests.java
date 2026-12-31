package dev.theancientsouls.myth.west.beasts;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.myth.west.beasts.WesternBeasts.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WesternBattleTests {
    @GameTest(template="site",batch="west_neutral")
    public static void attackNeededAndNoCollateral(GameTestHelper t) {
        var level=t.getLevel();
        var home=t.absolutePos(new BlockPos(8,5,8));
        for (var kind:Kind.values()) {
            var boss=WesternBoss.create(level,home,kind.id,false);
            var hunter=t.makeMockPlayer(GameType.SURVIVAL);
            var passer=t.makeMockPlayer(GameType.SURVIVAL);
            hunter.setPos(home.south(3).getBottomCenter());
            passer.setPos(home.west(3).getBottomCenter());
            t.assertTrue(Affinity.MYTH.matches(boss) && Affinity.AQUATIC.matches(boss)==kind.sea()
                    && (!kind.sea() || boss.canBreatheUnderwater()),"wrong affinities "+kind.id);
            t.assertTrue(!boss.canAttack(hunter) && boss.isPersistenceRequired() && !boss.canUsePortal(false)
                    && !boss.hurt(level.damageSources().fall(),40),"unprovoked "+kind.id);
            boolean accepted=boss.hurt(level.damageSources().playerAttack(hunter),10);
            t.assertTrue(accepted && boss.canAttack(hunter) && !boss.canAttack(passer),
                    "wild hostility "+kind.id+" accepted="+accepted+" hp="+boss.getHealth()+"/"+boss.getMaxHealth()
                    +" hunter="+boss.canAttack(hunter)+" passer="+boss.canAttack(passer));
            var restored=WesternBoss.create(level,home,kind.id,false);
            restored.load(boss.saveWithoutId(new CompoundTag()));
            t.assertTrue(restored.canAttack(hunter) && !restored.canAttack(passer),"lost provocation "+kind.id);
            hunter.setPos(home.east(34).getBottomCenter());
            restored.setHealth(restored.getMaxHealth()*.8f);
            float wounded=restored.getHealth();
            for (int i=0;i<259;i++) restored.customServerAiStep();
            t.assertTrue(restored.getHealth()==wounded,"early western reset "+kind.id);
            restored.customServerAiStep();
            t.assertTrue(restored.getHealth()>wounded && restored.getHealth()<restored.getMaxHealth(),
                    "expected gradual recovery "+kind.id);
            for (int i=0;i<300;i++) restored.customServerAiStep();
            hunter.setPos(home.south(2).getBottomCenter());
            t.assertTrue(!restored.canAttack(hunter) && restored.getHealth()==restored.getMaxHealth(),
                    "did not disengage "+kind.id);
        }
        t.succeed();
    }

    @GameTest(template="site",batch="west_tactics")
    public static void eightCountersAndHits(GameTestHelper t) {
        var level=t.getLevel();
        var home=t.absolutePos(new BlockPos(9,6,8));
        for (var k:Kind.values()) {
            var boss=WesternBoss.create(level,home,k.id,!k.wild());
            var p=t.makeMockPlayer(GameType.SURVIVAL);
            p.setPos(home.south(5).getBottomCenter());
            if (k.wild()) boss.hurt(p.damageSources().playerAttack(p),12);
            var art=new WesternArts();
            boolean counter=k==Kind.MINOTAUR;
            if (counter) p.setPos(home.south(3).getBottomCenter());
            p.setYRot(0);
            art.prepare(boss,p,counter);
            t.assertTrue(boss.windup()>=27,"missing warning "+k);
            float hp=p.getHealth();
            var locked=p.position();
            if (k!=Kind.MEDUSA) p.setPos(home.east(7).south(3).getBottomCenter());
            t.assertTrue(!art.strike(boss,p) && p.getHealth()==hp,"missed counter "+k);
            p.setPos(locked);
            p.setYRot(180);
            t.assertTrue(art.strike(boss,p) && p.getHealth()<hp,"attack missing "+k+" canAttack="+boss.canAttack(p)
                    +" los="+boss.hasLineOfSight(p)+" area="+art.area(boss,p.position())+" hp="+boss.getHealth()+"/"+boss.getMaxHealth());
            if (k==Kind.MEDUSA) t.assertTrue(p.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN),"gaze");
            if (k==Kind.CERBERUS) t.assertTrue(p.isOnFire(),"fire");
            p.setPos(home.east(35).getBottomCenter());
            t.assertFalse(art.strike(boss,p),"hit outside "+k);
        }
        t.succeed();
    }

    @GameTest(template="site",batch="west_cover")
    public static void stoneStopsRushAndGaze(GameTestHelper t) {
        var level=t.getLevel();
        var home=t.absolutePos(new BlockPos(8,4,8));
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(home.south(6).getBottomCenter());
        p.setYRot(180);
        var bull=WesternBoss.create(level,home,"minotaur",true);
        var gaze=WesternBoss.create(level,home,"medusa",true);
        for (int y=0;y<5;y++) level.setBlock(home.south(3).above(y),Blocks.STONE.defaultBlockState(),2);
        var art=new WesternArts();
        art.prepare(gaze,p,false);
        t.assertFalse(art.strike(gaze,p),"gaze crossed wall");
        art.prepare(bull,p,false);
        for(int i=0;i<48;i++) art.tick(bull,p);
        t.assertTrue(bull.getZ()>home.getZ()+.6 && bull.getZ()<home.getZ()+3
                && level.getBlockState(home.south(3)).is(Blocks.STONE),"charge ignored wall "+bull.position());
        t.succeed();
    }

    @GameTest(template="empty",batch="west_books")
    public static void mutuallyExclusiveInscriptions(GameTestHelper t) {
        var registry=t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        for (var first:Kind.values()) {
            var rune=registry.getHolderOrThrow(first.rune);
            t.assertTrue(rune.value().getMaxLevel()==1,"level "+first.id);
            for (var second:Kind.values()) if (first!=second)
                t.assertFalse(Enchantment.areCompatible(rune,registry.getHolderOrThrow(second.rune)),
                        "stacked western inscriptions "+first.id+" and "+second.id);
        }
        t.succeed();
    }
}
