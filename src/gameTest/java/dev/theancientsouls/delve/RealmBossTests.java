package dev.theancientsouls.delve;

import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class RealmBossTests {
    private static final String BATCH = "realm_boss";

    @GameTest(template = "site", batch = BATCH)
    public static void realmIdentityAndRecovery(GameTestHelper test) {
        var center = test.absolutePos(new BlockPos(8,4,8));
        var names = new String[]{"tide_regent","forge_colossus","veil_ray"};
        var colors = new HashSet<BossEvent.BossBarColor>();
        for (int rank=4; rank<=6; rank++) {
            var boss = DelveBoss.create(test.getLevel(),rank);
            var key = BuiltInRegistries.ENTITY_TYPE.getKey(boss.getType());
            test.assertTrue(key.getNamespace().equals(MOD_ID) && key.getPath().equals(names[rank-4])
                    && boss.rank()==rank && boss.isPersistenceRequired(), "realm entity identity " + key);
            test.assertTrue(boss.fireImmune()==(rank==5) && boss.canBreatheUnderwater()==(rank==4)
                    && boss.getType().is(EntityTypeTags.ARTHROPOD)==(rank==4)
                    && boss.isNoGravity()==(rank==6), "realm physiology " + key);
            boss.setHome(center);
            boss.setPos(center.getBottomCenter());
            boss.setHealth(.375F*boss.getMaxHealth());
            boss.setWindup(12);
            var copy = DelveBoss.type(rank).create(test.getLevel());
            copy.load(boss.saveWithoutId(new CompoundTag()));
            test.assertTrue(copy.rank()==rank && copy.getUUID().equals(boss.getUUID()) && copy.home().equals(center)
                    && copy.secondPhase() && copy.windup()==12 && colors.add(copy.bar().getColor())
                    && copy.bar().getProgress()==.375F && copy.isNoGravity()==(rank==6), "lost realm phase " + key);
            copy.interrupt();
            test.assertTrue(copy.windup()==0 && copy.secondPhase(), "bad realm interrupt " + key);
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void realmAiRoutes(GameTestHelper test) {
        var home = test.absolutePos(new BlockPos(8,4,8));
        for (int rank=1; rank<=6; rank++) {
            var boss = DelveBoss.create(test.getLevel(),rank);
            boss.setHome(home);
            boss.setPos(home.getBottomCenter());
            boss.customServerAiStep();
            var data = boss.getPersistentData();
            test.assertTrue(data.contains(MOD_ID+":realm_cast")==(rank>=4)
                    && data.contains(MOD_ID+":delve_arts")==(rank<=3), "overlapping combat state " + rank);
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void rayHoverAndBoundary(GameTestHelper test) {
        var level = test.getLevel();
        var home = test.absolutePos(new BlockPos(8,4,8));
        var ray = DelveBoss.create(level,6);
        ray.setHome(home);
        ray.setPos(home.getBottomCenter());
        var prey = test.makeMockPlayer(GameType.SURVIVAL);
        prey.setPos(home.east(5).getBottomCenter());
        ray.setTarget(prey);
        for (int i=0;i<10;i++) {
            ray.customServerAiStep();
            ray.move(MoverType.SELF,ray.getDeltaMovement());
        }
        test.assertTrue(ray.getY()>home.getY()+.6 && ray.getY()<home.getY()+1
                && ray.getX()>home.getX()+1.5, "ray failed to lift off and track player");
        ray.interrupt();
        test.assertTrue(ray.getDeltaMovement().equals(Vec3.ZERO), "idle ray continued drifting");
        prey.setPos(home.east(7).getBottomCenter());
        ray.customServerAiStep();
        test.assertTrue(ray.getTarget()==null && !ray.doHurtTarget(prey), "ray followed a bystander");
        ray.move(MoverType.SELF,new Vec3(12,12,0));
        test.assertTrue(ray.getBoundingBox().maxX <= home.getX()+7.0001
                && ray.getBoundingBox().maxY <= home.getY()+5.0001, "ray escaped chamber");
        test.succeed();
    }
}
