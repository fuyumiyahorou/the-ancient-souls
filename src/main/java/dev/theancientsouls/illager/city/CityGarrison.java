package dev.theancientsouls.illager.city;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Districts do not answer neighbouring officers' calls or pursue a raid party into the throne room. */
@EventBusSubscriber(modid=MOD_ID)
public final class CityGarrison {
    private static final String POST=MOD_ID+":garrison_post";

    static void assign(Mob unit,BlockPos pos) {
        unit.getSelfAndPassengers().forEach(entity->{
            if (entity instanceof Mob mob) {
                mob.addTag(POST);
                mob.getPersistentData().putLong(POST,pos.asLong());
                mob.restrictTo(pos,11);
            }
        });
    }

    @SubscribeEvent public static void joined(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof Mob mob && mob.getTags().contains(POST)
                && mob.getPersistentData().contains(POST,Tag.TAG_LONG))
            mob.restrictTo(BlockPos.of(mob.getPersistentData().getLong(POST)),11);
    }

    @SubscribeEvent public static void protect(LivingChangeTargetEvent event) {
        var foe=event.getNewAboutToBeSetTarget();
        if (foe!=null && event.getEntity() instanceof Mob mob && mob.getTags().contains(POST)
                && !mob.isWithinRestriction(foe.blockPosition())) event.setNewAboutToBeSetTarget(null);
    }

    @SubscribeEvent public static void returnToPost(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.tickCount%10!=0 || mob.level().isClientSide
                || mob.getTarget()==null || !mob.getTags().contains(POST)) return;
        if (!mob.isWithinRestriction() || !mob.isWithinRestriction(mob.getTarget().blockPosition())) {
            mob.setTarget(null);
            mob.getNavigation().stop();
        }
    }

    private CityGarrison() {}
}
