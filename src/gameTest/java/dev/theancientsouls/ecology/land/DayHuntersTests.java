package dev.theancientsouls.ecology.land;

import dev.theancientsouls.ecology.land.LandPredators.Habitat;
import dev.theancientsouls.ecology.land.LandPredators.Kind;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DayHuntersTests {
    private static final String BATCH="land_predators";

    @GameTest(template="den_site",batch=BATCH)
    public static void daylightOffersAndGates(GameTestHelper t) {
        int[][] percentages={{30,10,0,40,20,0},{25,0,15,25,35,0},{0,30,10,10,20,30},{10,30,0,0,0,60}};
        for (var habitat:Habitat.values()) {
            int[] counts=new int[Kind.values().length];
            for (int roll=0;roll<100;roll++) {
                counts[LandPredators.species(habitat,false,roll).ordinal()]++;
                t.assertTrue(!LandPredators.species(habitat,true,roll).hasRelentless(),"new night spawn "+habitat);
            }
            t.assertTrue(java.util.Arrays.equals(counts,percentages[habitat.ordinal()]),"day offers "+habitat);
        }
        int[] thresholds={2,2,2,3,1,4};
        for (var kind:Kind.values()) for (int stage=0;stage<6;stage++) for (int roll=0;roll<100;roll++) {
            t.assertTrue(LandPredators.prime(kind,stage,roll)==(stage>=thresholds[kind.ordinal()] && roll<(stage<4?12:25)),
                    "prime gate "+kind+" "+stage+" "+roll);
            t.assertTrue(LandPredators.relentless(kind,stage,roll)==(stage==5 && kind.ordinal()>=3 && roll<6),
                    "chain gate "+kind+" "+stage+" "+roll);
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void relentlessRequiresSecondTellAndSurvivesSave(GameTestHelper t) {
        var level=t.getLevel();
        var c=t.absolutePos(new BlockPos(12,6,12)).getBottomCenter();
        for (var kind:Kind.values()) {
            var mob=kind.type().create(level);
            var legacy=mob.saveWithoutId(new CompoundTag());
            legacy.remove("LandRelentless");
            mob.load(legacy);
            t.assertTrue(!mob.relentless() && !mob.prime(),"legacy form "+kind);
            mob.becomeRelentless();
            if (!kind.hasRelentless()) {
                t.assertTrue(!mob.relentless() && !mob.prime(),"old hunter upgraded "+kind);
                continue;
            }
            var target=t.makeMockPlayer(GameType.SURVIVAL);
            target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            target.setHealth(100);
            target.setPos(c.add(0,0,1.25));
            mob.setPos(c);
            mob.setTarget(target);
            for (int tick=0;tick<kind.windup;tick++) mob.advance(false);
            float hp=target.getHealth();
            t.assertTrue(hp<100 && mob.prime() && mob.relentless() && mob.combo() && mob.pose()==0,"first hit "+kind);
            // The fixture drives AI directly, so advance the target's ordinary damage cooldown too.
            for (int tick=1;tick<kind.windup;tick++) {
                if (target.invulnerableTime>0) target.invulnerableTime--;
                mob.advance(false);
            }
            t.assertTrue(target.getHealth()==hp && mob.pose()==kind.windup-1 && mob.combo(),"instant repeat "+kind);
            mob.advance(false);
            t.assertTrue(target.getHealth()<hp && mob.recovering() && !mob.combo(),"chain did not end "+kind);
            var saved=mob.saveWithoutId(new CompoundTag());
            var copy=kind.type().create(level);
            copy.load(saved);
            t.assertTrue(saved.getBoolean("LandPrime") && saved.getBoolean("LandRelentless") && saved.getInt("LandRest")>=49
                    && copy.relentless() && copy.prime() && copy.recovering() && !copy.combo()
                    && copy.getTarget()==null && copy.getMaxHealth()==kind.health+8,"saved recovery "+kind);
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void directionalShellAndCharge(GameTestHelper t) {
        var level=t.getLevel();
        var c=t.absolutePos(new BlockPos(12,6,12)).getBottomCenter();
        var player=t.makeMockPlayer(GameType.SURVIVAL);
        for (boolean prime:List.of(false,true)) {
            var front=Kind.BEETLE.type().create(level);
            var rear=Kind.BEETLE.type().create(level);
            for (var mob:List.of(front,rear)) {
                if (prime) mob.mature();
                mob.setPos(c);
                mob.setYBodyRot(0);
                player.setPos(c.add(0,0,mob==front?1:-1));
                t.assertTrue(mob.hurt(player.damageSources().playerAttack(player),6),"shell rejected damage");
            }
            t.assertTrue(front.getHealth()>rear.getHealth() && rear.getHealth()<rear.getMaxHealth()-6,"shell direction");
        }
        var boar=Kind.BOAR.type().create(level);
        boar.setPos(c);
        boar.setOnGround(true);
        player.setPos(c.add(0,0,5));
        boar.setTarget(player);
        for (int i=0;i<Kind.BOAR.windup;i++) boar.advance(false);
        t.assertTrue(boar.getDeltaMovement().z>.45,"boar did not sprint");
        player.setPos(c.add(4,0,0));
        boar.advance(false);
        t.assertTrue(boar.getDeltaMovement().z>.45 && Math.abs(boar.getDeltaMovement().x)<.01,"boar homed through dodge");
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void venomDodgeAndLeap(GameTestHelper t) {
        var level=t.getLevel();
        var p=t.absolutePos(new BlockPos(12,6,12));
        for (var at:BlockPos.betweenClosed(p.offset(-3,-1,-1),p.offset(3,2,6)))
            level.setBlock(at,(at.getY()<p.getY()?Blocks.GRASS_BLOCK:Blocks.AIR).defaultBlockState(),2);
        var c=p.getBottomCenter();
        for (boolean dodge:List.of(false,true)) {
            var lizard=Kind.LIZARD.type().create(level);
            lizard.setPos(c);
            lizard.setOnGround(true);
            var target=t.makeMockPlayer(GameType.SURVIVAL);
            target.setPos(c.add(0,0,4));
            lizard.setTarget(target);
            for (int tick=1;tick<Kind.LIZARD.windup;tick++) lizard.advance(false);
            if (dodge) target.setPos(c.add(3,0,4));
            lizard.advance(false);
            t.assertTrue(target.hasEffect(MobEffects.POISON)!=dodge && lizard.recovering(),"cone dodge "+dodge);
            t.assertTrue(Math.abs(lizard.getDeltaMovement().x)>.2 && lizard.getDeltaMovement().y>0,"side leap");
        }
        t.succeed();
    }
}
