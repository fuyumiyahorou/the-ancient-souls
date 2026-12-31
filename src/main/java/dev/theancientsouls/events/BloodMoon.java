package dev.theancientsouls.events;

import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.world.Climate;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.CanContinueSleepingEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.level.SleepFinishedTimeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.events.WorldEvents.text;

/** Calendar overlay. It never consumes a random window, a spawn or a reward receipt. */
@EventBusSubscriber(modid=MOD_ID)
public final class BloodMoon {
    private BloodMoon() {}

    static boolean scheduled(long time) {
        return Climate.dayAt(time) % (Climate.DAYS_PER_YEAR / 4) == 0;
    }

    private static boolean today(ServerLevel level) {
        return level.dimension()==Level.OVERWORLD && WorldEvents.rules().enabled()
                && scheduled(level.getDayTime()) && level.getServer().isSameThread()
                && !WorldEvents.data(level).readOnly();
    }

    static boolean active(ServerLevel level) {
        return today(level) && Math.floorMod(level.getDayTime(),24000)>=12000;
    }

    // The vanilla bed check has already updated the respawn position when appropriate.
    // During a daytime thunderstorm sleeping would also skip the upcoming moon.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void enter(CanPlayerSleepEvent event) {
        var player=event.getEntity();
        if (!today(player.serverLevel())) return;
        event.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);
        player.displayClientMessage(text("moon.denied"),true);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void sleeping(CanContinueSleepingEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && today(p.serverLevel())) event.setContinueSleeping(false);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void skip(SleepFinishedTimeEvent event) {
        if (event.getLevel() instanceof ServerLevel level && today(level)) event.setTimeAddition(level.getDayTime());
    }

    @SubscribeEvent public static void before(ServerTickEvent.Pre event) { step(event.getServer().overworld()); }

    static void step(ServerLevel level) {
        if (level.players().isEmpty() || !today(level)) return;
        long day=Math.floorDiv(level.getDayTime(),24000);
        boolean night=active(level);
        var ledger=WorldEvents.data(level);
        boolean first=night?day>ledger.moonStart:day>ledger.moonWarning;
        if (first) {
            ledger.moonWarning=Math.max(day,ledger.moonWarning);
            if (night) ledger.moonStart=day;
            ledger.setDirty();
        }
        for (var player:level.players()) {
            if (player.isSleeping()) {
                player.stopSleepInBed(true,true);
                player.displayClientMessage(text("moon.denied"),true);
            }
            // Personal receipts survive reconnects. The global ledger only gates the shared sound.
            if (notifyOnce(player,day,night)) {
                player.sendSystemMessage(text(night ? (first ? "moon.rise" : "moon.active") : "moon.warning"));
                if (first && night) player.playNotifySound(SoundEvents.WOLF_HOWL,SoundSource.HOSTILE,.7f,.65f);
            }
            if (night && (player.tickCount+player.getId())%80==0 && !player.isSpectator()
                    && level.canSeeSky(player.blockPosition()))
                level.sendParticles(player,ParticleTypes.CRIMSON_SPORE,false,player.getX(),player.getEyeY()+1,
                        player.getZ(),24,4,2,4,.02);
        }
    }

    static boolean notifyOnce(ServerPlayer player,long day,boolean night) {
        var data=PlayerState.permanent(player);
        String key=night ? "bloodMoonNight" : "bloodMoonDay";
        if (data.contains(key) && data.getLong(key)==day) return false;
        data.putLong(key,day);
        return true;
    }

    // Existing natural monsters only. No permanent modifier, no hidden second mob cap.
    @SubscribeEvent(priority=EventPriority.HIGH)
    public static void strike(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !active(player.serverLevel())
                || !(event.getSource().getEntity() instanceof Mob mob) || mob.level()!=player.level()
                || mob.getType().getCategory()!=MobCategory.MONSTER || mob.getSpawnType()!=MobSpawnType.NATURAL
                || event.getAmount()<=0) return;
        event.setAmount(event.getAmount()*(1.1f+.02f*WorldPressure.stage(player.serverLevel())));
    }
}
