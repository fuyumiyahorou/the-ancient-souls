package dev.theancientsouls.adventure.frontier;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.FleeSunGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Only the post is persistent. Restore the sentry's own AI when its chunk arrives. */
@EventBusSubscriber(modid=MOD_ID)
public final class FrontierWatch {
    static final String POST=MOD_ID+":frontier_post";

    private FrontierWatch() {}

    @SubscribeEvent public static void join(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof PathfinderMob guard)
                || !guard.getTags().contains(POST) || !guard.getPersistentData().contains(POST,Tag.TAG_LONG)) return;
        var home=BlockPos.of(guard.getPersistentData().getLong(POST));
        guard.restrictTo(home,11);
        guard.targetSelector.removeAllGoals(goal -> true);
        guard.targetSelector.addGoal(1,new NearestAttackableTargetGoal<Player>(guard,Player.class,true,
                foe -> guard.isWithinRestriction() && guard.isWithinRestriction(foe.blockPosition())) {
            @Override public boolean canContinueToUse() {
                var target=guard.getTarget();
                return target!=null && guard.isWithinRestriction() && guard.isWithinRestriction(target.blockPosition())
                        && super.canContinueToUse();
            }
        });
        if (guard instanceof Drowned) {
            // The court is drained. Its watch must fight by day and never seek a distant river.
            guard.goalSelector.removeAllGoals(goal -> true);
            guard.goalSelector.addGoal(0,new FloatGoal(guard));
            guard.goalSelector.addGoal(2,new MeleeAttackGoal(guard,1,true));
        }
        guard.goalSelector.removeAllGoals(goal -> goal instanceof RandomStrollGoal
                || goal instanceof FleeSunGoal || goal instanceof Return);
        guard.goalSelector.addGoal(1,new Return(guard,home));
    }

    // Other raiders and retaliating undead may try to enlist a nearby sentry.
    @SubscribeEvent public static void target(LivingChangeTargetEvent event) {
        var target=event.getNewAboutToBeSetTarget();
        if (target!=null && event.getEntity() instanceof Mob guard && guard.getTags().contains(POST)
                && (!(target instanceof Player) || !guard.isWithinRestriction() || !guard.isWithinRestriction(target.blockPosition())))
            event.setNewAboutToBeSetTarget(null);
    }

    private static final class Return extends Goal {
        private final PathfinderMob guard;
        private final BlockPos home;
        private int retry;

        Return(PathfinderMob guard,BlockPos home) {
            this.guard=guard;
            this.home=home;
            setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override public boolean canUse() {
            if (guard.tickCount<retry || guard.getTarget()!=null || home.closerToCenterThan(guard.position(),1.5)) return false;
            retry=guard.tickCount+40;
            return guard.level().hasChunkAt(home);
        }

        @Override public void start() {
            guard.getNavigation().moveTo(home.getX()+.5,home.getY(),home.getZ()+.5,1);
        }

        @Override public boolean canContinueToUse() {
            return guard.getTarget()==null && !guard.getNavigation().isDone() && !home.closerToCenterThan(guard.position(),1.5);
        }

        @Override public void stop() { guard.getNavigation().stop(); }
    }
}
