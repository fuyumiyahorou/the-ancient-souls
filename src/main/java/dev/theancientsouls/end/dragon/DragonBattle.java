package dev.theancientsouls.end.dragon;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.feature.SpikeFeature;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

@EventBusSubscriber(modid=MOD_ID)
public final class DragonBattle {
    private static final String STATE=MOD_ID+":guardian_oath";
    private DragonBattle() {}

    public static void register(IEventBus bus) { DragonRelics.register(bus); }

    /** Commands, other dimensions and the vanilla death flight retain their own controllers. */
    public static boolean active(EnderDragon dragon) {
        if (!(dragon.level() instanceof ServerLevel level) || level.dimension()!=Level.END || dragon.isNoAi()
                || !dragon.isAlive() || dragon.dragonDeathTime!=0
                || dragon.getPhaseManager().getCurrentPhase().getPhase()==EnderDragonPhase.DYING) return false;
        var fight=dragon.getDragonFight();
        if (fight==null) fight=level.getDragonFight();
        return fight!=null && dragon.getUUID().equals(fight.getDragonUUID());
    }

    static CompoundTag state(EnderDragon dragon) {
        var root=dragon.getPersistentData();
        var state=root.getCompound(STATE);
        if (!state.hasUUID("Owner") || !state.getUUID("Owner").equals(dragon.getUUID())) {
            state=new CompoundTag();
            state.putUUID("Owner",dragon.getUUID());
            root.put(STATE,state);
        }
        return state;
    }

    /** Compare by multiplication so 70% and 30% are inclusive in the outgoing stage. */
    public static int phase(EnderDragon dragon) {
        var tag=state(dragon);
        int old=Math.clamp(tag.getInt("Phase"),1,3);
        double health=dragon.getHealth()*10d;
        int next=health<dragon.getMaxHealth()*3d ? 3 : health<dragon.getMaxHealth()*7d ? 2 : 1;
        if (next>old && dragon.isAlive()) {
            tag.putInt("Phase",next);
            return next;
        }
        return old;
    }

    // Same spike volumes as EndDragonFight, sampled at impact rather than using its 100-tick cache.
    static int crystals(ServerLevel level) {
        int count=0;
        for (var spike:SpikeFeature.getSpikesForLevel(level))
            count+=level.getEntitiesOfClass(EndCrystal.class,spike.getTopBoundingBox(),EndCrystal::isAlive).size();
        return count;
    }

    static float remaining(float damage,int live) { return damage*(1-.04f*Math.clamp(live,0,10)); }

    @SubscribeEvent public static void reduce(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof EnderDragon dragon && active(dragon))
            event.setAmount(remaining(event.getAmount(),crystals((ServerLevel)dragon.level())));
    }

    @SubscribeEvent public static void damaged(LivingDamageEvent.Post event) {
        if (event.getEntity() instanceof EnderDragon dragon && event.getNewDamage()>0 && active(dragon))
            phase(dragon);
    }

    /** Driven just before checkCrystals. Sampling here captures old saves before a healing pulse. */
    public static void step(EnderDragon dragon) {
        if (active(dragon)) DragonFlight.tick((ServerLevel)dragon.level(),dragon,state(dragon),phase(dragon));
    }
}
