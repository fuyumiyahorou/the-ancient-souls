package dev.theancientsouls.souls;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.core.StateSync;
import dev.theancientsouls.curse.king.Necromancy;
import dev.theancientsouls.curse.retinue.GraveGuard;
import dev.theancientsouls.ecology.Mistkirin;
import dev.theancientsouls.infernal.command.MarshalWyrm;
import dev.theancientsouls.abyss.scene.AbyssWard;
import dev.theancientsouls.myth.mount.FlightMount;
import dev.theancientsouls.myth.wild.WildMyth;
import dev.theancientsouls.events.WorldEvents;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.workshop.Workshop;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.player.PlayerWakeUpEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class Souls {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<SoulOrb>> ORB = TYPES.register("soul_orb", id ->
        EntityType.Builder.<SoulOrb>of(SoulOrb::new, MobCategory.MISC)
            .sized(0.3F, 0.3F).fireImmune().clientTrackingRange(4).updateInterval(2).build(id.toString()));
    public static final List<String> IDS = List.of("attack", "defense", "agility", "mining", "gathering",
        "farming", "crafting", "enchanting", "recovery", "potential",
        "slayer_illager", "slayer_curse", "slayer_myth", "slayer_nature", "slayer_ender",
        "slayer_gold", "slayer_aquatic");
    public static final String PANEL = MOD_ID + ":soul_panel";
    private static final String REWARDED = MOD_ID + ":souls_dropped";
    // Highest grade across all template combinations, including horn grips and boss bindings.
    // SkillPreviewTests checks these limits against every assemblable gear combination.
    private static final List<Integer> SKILL_CAPS = List.of(21, 20, 16, 20, 21, 20, 11, 11);
    private static final List<Integer> PERK_CAPS = List.of(10, 10, 10, 10, 10, 7, 10, 10, 5, 3);
    // Keep the original low nibble, perk bit, and target encoding for all previous offers.
    private static final int ROW_BANK = 1 << 30;
    private Souls() {}

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener(Souls::network);
    }

    // Check the encounter's persisted owner, not just the vanilla type: ordinary crypt sentries
    // and naturally occurring enemies must still earn their normal rewards.
    private static boolean temporarySummon(Mob mob) {
        if (mob instanceof GraveGuard) return true;
        if (mob.getType()==EntityType.SKELETON) return Necromancy.summoned(mob);
        return mob.getType()==EntityType.VEX && (mob.getPersistentData().hasUUID(MOD_ID+":king_summoner")
                || mob.getPersistentData().hasUUID(MOD_ID+":siege_caster"));
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void summonedDrops(LivingDropsEvent event) {
        if (event.getEntity() instanceof Mob mob && temporarySummon(mob)) event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void summonedExperience(LivingExperienceDropEvent event) {
        if (event.getEntity() instanceof Mob mob && temporarySummon(mob)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof Mob mob)
                || mob.isRemoved() || !(mob.level() instanceof ServerLevel level)) return;
        // NeoForge fires LivingDeathEvent before LivingEntity.die's duplicate-death guard.
        var data = mob.getPersistentData();
        if (data.getBoolean(REWARDED) || temporarySummon(mob)
                || mob instanceof MarshalWyrm || mob instanceof AbyssWard || mob instanceof Mistkirin
                || mob instanceof WildMyth wild && wild.kind()==0
                || mob instanceof FlightMount mount && !mount.wildHarvest()) return;
        data.putBoolean(REWARDED, true);
        var rules = Rules.server();
        int reward = dev.theancientsouls.expedition.ThreatLedger.bossReward(mob) ? rules.bossSouls()
            : data.getBoolean(MOD_ID + ":elite") || data.contains(dev.theancientsouls.expedition.Hunters.HUNTER) ? rules.eliteSouls()
            : mob instanceof Enemy ? rules.enemySouls() : rules.animalSouls();
        SoulOrb.drop(level, mob.position().add(0, 0.4, 0), reward);
    }

    @SubscribeEvent
    public static void wake(PlayerWakeUpEvent event) {
        event.getEntity().getPersistentData().remove(PANEL);
    }

    // A disconnected player can briefly remain in the level. Respawn also reuses the listener.
    static boolean connected(ServerPlayer player) {
        return !player.hasDisconnected() && !player.isChangingDimension() && player.connection != null
                && player.connection.player == player && player.connection.isAcceptingMessages();
    }

    public static boolean choosing(ServerPlayer p) {
        return p.isSleeping() && connected(p) && p.getPersistentData().getLong(PANEL) > p.level().getGameTime();
    }

    public static int price(boolean perk, int targetLevel) {
        return Rules.server().price(perk, targetLevel);
    }

    public static int limit(boolean perk, int index) {
        if (perk) return index < PERK_CAPS.size() ? PERK_CAPS.get(index) : SlayerSkills.MAX_RANK;
        return Math.max(SKILL_CAPS.get(index), SkillCeilings.get(Workshop.current(), index));
    }

    public static int level(Player player, boolean perk, int index) {
        String id = IDS.get(index);
        return perk ? PlayerState.perk(player, id) : PlayerState.skill(player, id);
    }

    // The row, exact target level and displayed fee form one offer. No legacy unpriced packet.
    record Intent(int code, int quotedFee) implements CustomPacketPayload {
        static final Type<Intent> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "spend_souls_quoted"));
        @Override public Type<Intent> type() { return TYPE; }
    }

    record CampIntent(ResourceLocation dimension, BlockPos fire, int code, int quotedFee) implements CustomPacketPayload {
        static final Type<CampIntent> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "camp_skill"));
        @Override public Type<CampIntent> type() { return TYPE; }
    }

    public static int encode(boolean perk, int index, int target) {
        if (index < 0 || index >= (perk ? IDS : SKILL_CAPS).size() || target < 1 || target >= ROW_BANK / 32)
            return -2;
        return (index >= 16 ? ROW_BANK : 0) | (target << 5) | (perk ? 16 : 0) | (index & 15);
    }

    private static int row(int code) { return (code & 15) + ((code & ROW_BANK) == 0 ? 0 : 16); }
    private static int target(int code) { return (code & ~ROW_BANK) >>> 5; }

    private static void network(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(CampIntent.TYPE, StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, CampIntent::dimension, BlockPos.STREAM_CODEC, CampIntent::fire,
            ByteBufCodecs.VAR_INT, CampIntent::code, ByteBufCodecs.VAR_INT, CampIntent::quotedFee, CampIntent::new),
            (msg, ctx) -> {
                if (ctx.player() instanceof ServerPlayer player && StateSync.owner(ctx, player)) camp(player, msg);
            });
        event.registrar("1").playToServer(Intent.TYPE, StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Intent::code, ByteBufCodecs.VAR_INT, Intent::quotedFee, Intent::new),
            (msg, ctx) -> {
                if (ctx.player() instanceof ServerPlayer p && dev.theancientsouls.core.StateSync.owner(ctx,p))
                    handleIntent(p, msg.code(), msg.quotedFee());
            });
    }

    static void camp(ServerPlayer player, CampIntent msg) {
        if (msg.code() <= 0 || !connected(player) || !player.isAlive() || player.isSpectator() || player.isSleeping()
                || !player.level().dimension().location().equals(msg.dimension())
                || CampRest.recovering(player) || !CampRest.lit(player, msg.fire())) return;
        spend(player, msg.code(), msg.quotedFee());
    }

    /** Trusted direct calls request the current server price. Network callers must supply their own quote. */
    public static void handleIntent(ServerPlayer p, int code) {
        handleIntent(p, code, quote(code));
    }

    private static int quote(int code) {
        int index = row(code);
        boolean perk = (code & 16) != 0;
        int target = target(code);
        if (code <= 0 || target == 0 || index >= (perk ? IDS : SKILL_CAPS).size()
                || target > limit(perk, index)) return -1;
        return price(perk, target);
    }

    public static void handleIntent(ServerPlayer p, int code, int quotedFee) {
        if (code == -1) {
            p.getPersistentData().remove(PANEL);
            return;
        }
        if (!p.isSleeping() || !p.isAlive() || p.isSpectator() || !connected(p)) return;
        if (WorldEvents.bloodMoon(p.serverLevel())) {
            p.getPersistentData().remove(PANEL);
            if (code > 0) p.displayClientMessage(Component.translatable("event." + MOD_ID + ".moon.denied"), true);
            return;
        }
        var bed = p.getSleepingPos().orElse(null);
        // Moving a sleeping player can leave the old sleeping position until the next tick.
        // Invalidate the offer before looking up an old or unloaded bed.
        if (bed == null || !bed.closerToCenterThan(p.position(), 2)
                || p.serverLevel().getChunkSource().getChunkNow(bed.getX() >> 4, bed.getZ() >> 4) == null
                || !p.level().getBlockState(bed).isBed(p.level(), bed, p)) {
            p.getPersistentData().remove(PANEL);
            return;
        }
        if (code == 0) {
            // Refreshed while the panel is visible, expires even if the close packet never arrives.
            p.getPersistentData().putLong(PANEL, p.level().getGameTime() + 100);
            return;
        }
        if (code < 0 || !choosing(p)) return;
        spend(p, code, quotedFee);
    }

    private static void spend(ServerPlayer p, int code, int quotedFee) {
        int fee = quote(code);
        if (fee < 0) return;
        int index = row(code);
        boolean perk = (code & 16) != 0;
        int target = target(code);
        if (target != level(p, perk, index) + 1) return;
        if (quotedFee != fee) {
            StateSync.send(p);
            return;
        }
        if (PlayerState.souls(p) < fee) return;
        PlayerState.setSouls(p, PlayerState.souls(p) - fee);
        if (perk) {
            PlayerState.setPerk(p, IDS.get(index), target);
            Milestone.PERK.mark(p);
        } else {
            PlayerState.setSkill(p, IDS.get(index), target);
            Milestone.SKILL.mark(p);
        }
        StateSync.send(p);
    }
}
