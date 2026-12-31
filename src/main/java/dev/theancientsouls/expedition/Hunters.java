package dev.theancientsouls.expedition;

import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.events.EventEncounters;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.event.entity.living.MobSplitEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Replace a share of natural spawns in place. No population additions or chunk-generation dependency. */
@EventBusSubscriber(modid = MOD_ID)
public final class Hunters {
    public static final String HUNTER = MOD_ID + ":hunter";
    private static final String BOSS = MOD_ID + ":boss";
    private static final String CHECKED = MOD_ID + ":elite_checked";

    private Hunters() {}

    enum Kind {
        NIGHT("nightweaver", 0, ChatFormatting.DARK_AQUA, ParticleTypes.GLOW, 8, 15, 80),
        ECHO("echo_sentry", 1, ChatFormatting.GOLD, ParticleTypes.ELECTRIC_SPARK, 15, 25, 120),
        EMBER("ember_bell", 2, ChatFormatting.RED, ParticleTypes.SMALL_FLAME, 6, 20, 100),
        RIFT("rift_walker", 3, ChatFormatting.LIGHT_PURPLE, ParticleTypes.REVERSE_PORTAL, 12, 20, 140);

        final String id;
        final ChatFormatting color;
        final ParticleOptions particle;
        final int stage, reach, windup, cooldown;

        Kind(String id, int stage, ChatFormatting color, ParticleOptions particle,
             int reach, int windup, int cooldown) {
            this.id = id;
            this.stage = stage;
            this.color = color;
            this.particle = particle;
            this.reach = reach;
            this.windup = windup;
            this.cooldown = cooldown;
        }

        static Kind species(EntityType<?> type) {
            if (type == EntityType.SPIDER) return NIGHT;
            if (type == EntityType.SKELETON) return ECHO;
            if (type == EntityType.MAGMA_CUBE) return EMBER;
            if (type == EntityType.ENDERMAN) return RIFT;
            return null;
        }

        static Kind of(Mob mob) {
            var kind = mob.getType() == EntityType.STRAY ? ECHO : species(mob.getType());
            return kind != null && mob.hasCustomName() && kind.id.equals(mob.getPersistentData().getString(HUNTER)) ? kind : null;
        }

        boolean habitat(ResourceKey<Level> dimension, boolean night, boolean sky, int y) {
            return switch (this) {
                case NIGHT -> dimension == Level.OVERWORLD && night && sky;
                case ECHO -> dimension == Level.OVERWORLD && !sky && y < 32;
                case EMBER -> dimension == Level.NETHER;
                case RIFT -> dimension == Level.END;
            };
        }
    }

    static boolean eligible(Mob mob, MobSpawnType source, Kind kind, int stage) {
        if (source != MobSpawnType.NATURAL || kind == null || stage < kind.stage || mob.hasCustomName()
                || mob.isPersistenceRequired() || mob.isPassenger() || mob.isNoAi()) return false;
        // Keep vanilla group and elite RNG untouched. Repeating the spawn callback cannot reroll a UUID.
        int roll = Math.floorMod(mob.getUUID().hashCode(), 10_000);
        int sample = (roll % 100) * 100 + roll / 100;
        // The original four hunters reach their full natural share at the Rift unlock.
        // Later milestones must leave room for the event multiplier and its population cap.
        int base = (6 + 3 * Math.min(stage,Kind.RIFT.stage)) * 100;
        if (sample >= base && (sample >= 2000 || kind != Kind.EMBER && kind != Kind.RIFT
                || sample >= EventEncounters.threshold(mob,base))) return false;
        var data = mob.getPersistentData();
        return !data.contains(HUNTER) && !data.getBoolean(CHECKED) && !data.getBoolean(Elites.ELITE)
                && !data.getBoolean(BOSS) && !mob.getTags().contains(BOSS);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void spawn(FinalizeSpawnEvent event) {
        if (event.getSpawnType() != MobSpawnType.NATURAL || event.getSpawner() != null || event.isSpawnCancelled()
                || !(event.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        var mob = event.getEntity();
        var kind = Kind.species(mob.getType());
        if (kind == null || !eligible(mob, event.getSpawnType(), kind, WorldPressure.stage(level))) return;
        var pos = mob.blockPosition();
        if (!kind.habitat(level.dimension(), level.isNight(), level.canSeeSky(pos), pos.getY())
                || level.isCloseToVillage(pos, 2)
                || !level.getEntitiesOfClass(AbstractVillager.class, mob.getBoundingBox().inflate(24)).isEmpty()) return;
        mark(mob, kind);
    }

    static void mark(Mob mob, Kind kind) {
        mob.getPersistentData().putString(HUNTER, kind.id);
        mob.setCustomName(Component.translatable("hunter." + MOD_ID + "." + kind.id).withStyle(kind.color));
    }

    public static boolean eventSpecies(Mob mob) {
        var kind = Kind.of(mob);
        return kind == Kind.EMBER || kind == Kind.RIFT;
    }

    public static void interrupt(Mob mob) {
        var data = mob.getPersistentData();
        data.remove(HUNTER + "_aim");
        data.putLong(HUNTER + "_ready", mob.level().getGameTime()+100);
    }

    @SubscribeEvent
    public static void freeze(LivingConversionEvent.Post event) {
        if (event.getEntity().getType() == EntityType.SKELETON && event.getOutcome().getType() == EntityType.STRAY
                && Kind.ECHO.id.equals(event.getEntity().getPersistentData().getString(HUNTER))) {
            event.getOutcome().getPersistentData().putString(HUNTER, Kind.ECHO.id);
        }
    }

    @SubscribeEvent
    public static void split(MobSplitEvent event) {
        // Vanilla copies the parent's custom name, but the fragments must not masquerade as hunters.
        if (Kind.of(event.getParent()) == Kind.EMBER)
            for (var child : event.getChildren()) child.setCustomName(null);
    }

    @SubscribeEvent
    public static void protect(EntityMobGriefingEvent event) {
        if (event.getEntity() instanceof Mob mob && mob.getType() == EntityType.ENDERMAN && Kind.of(mob) == Kind.RIFT)
            event.setCanGrief(false);
    }

    @SubscribeEvent
    public static void target(LivingChangeTargetEvent event) {
        if (event.getNewAboutToBeSetTarget() instanceof AbstractVillager
                && event.getEntity() instanceof Mob mob && Kind.of(mob) != null) event.setNewAboutToBeSetTarget(null);
    }

    @SubscribeEvent
    public static void tick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || (mob.tickCount + mob.getId()) % 5 != 0
                || !(mob.level() instanceof ServerLevel level) || !mob.isAlive() || mob.isNoAi()) return;
        var kind = Kind.of(mob);
        if (kind != null) HunterTactics.tick(mob, level, kind, level.getGameTime());
    }
}
