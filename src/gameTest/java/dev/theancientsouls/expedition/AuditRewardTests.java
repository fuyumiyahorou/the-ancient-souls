package dev.theancientsouls.expedition;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.curse.retinue.Retinue;
import dev.theancientsouls.golden.GoldenSovereign;
import dev.theancientsouls.myth.king.DragonKing;
import dev.theancientsouls.souls.SkillEffects;
import dev.theancientsouls.souls.SoulOrb;
import dev.theancientsouls.souls.Souls;
import dev.theancientsouls.trauma.CareSession;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AuditRewardTests {
    private static int amount(GameTestHelper t,BlockPos point) {
        return t.getLevel().getEntitiesOfClass(SoulOrb.class,new AABB(point).inflate(1))
                .stream().mapToInt(e->e.saveWithoutId(new CompoundTag()).getInt("SoulValue")).sum();
    }

    private static void reward(GameTestHelper t,Mob mob,int expected) {
        var pos=t.absolutePos(new BlockPos(2,2,2));
        mob.setPos(pos.getBottomCenter());
        int before=amount(t,pos);
        var event=new LivingDeathEvent(mob,mob.damageSources().generic());
        Souls.onDeath(event);
        Souls.onDeath(event);
        t.assertTrue(amount(t,pos)-before==expected,"unexpected soul award for "+mob.getType());
    }

    @GameTest(template="empty",batch="audit_reward")
    public static void registeredBossAndAlly(GameTestHelper t) {
        var level=t.getLevel();
        var rules=Rules.server();
        var king=GoldenSovereign.create(level.getServer().getLevel(Level.NETHER));
        t.assertTrue(ThreatLedger.bossReward(king) && BossIdentities.of(king).apex(),"golden sovereign rank");
        reward(t,DragonKing.TYPE.get().create(level),rules.bossSouls());
        reward(t,EntityType.WARDEN.create(level),rules.bossSouls());
        reward(t,Retinue.GUARD.get().create(level),0);
        reward(t,EntityType.COW.create(level),rules.animalSouls());
        reward(t,EntityType.ZOMBIE.create(level),rules.enemySouls());
        t.succeed();
    }

    @GameTest(template="empty",batch="audit_reward")
    public static void creativeCannotExploreForTheServer(GameTestHelper t) {
        var p=CareSession.join(t);
        try {
            p.setGameMode(GameType.CREATIVE);
            t.assertTrue(!WorldPressure.mayExplore(p),"creative pressure");
            p.setGameMode(GameType.SPECTATOR);
            t.assertTrue(!WorldPressure.mayExplore(p),"spectator pressure");
            p.setGameMode(GameType.SURVIVAL);
            t.assertTrue(WorldPressure.mayExplore(p),"survival visit denied");
            var data=PressureData.load(new CompoundTag(),p.registryAccess());
            t.assertTrue(data.visit(Level.NETHER) && !data.visit(Level.NETHER)
                    && !data.visit(dev.theancientsouls.abyss.gate.AbyssGates.ABYSS),"duplicate or abyss progress");
            t.assertTrue(SkillEffects.loadLimit(21)==156 && SkillEffects.loadLimit(22)==156
                    && SkillEffects.baitReduction(22)==40 && SkillEffects.batchLimit(12)==18
                    && SkillEffects.growthChance(21)==38 && SkillEffects.brewTicks(12,0)==10,"passive caps");
        } finally { CareSession.leave(p); }
        t.succeed();
    }
}
