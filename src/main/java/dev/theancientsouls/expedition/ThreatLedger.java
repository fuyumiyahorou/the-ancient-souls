package dev.theancientsouls.expedition;

import dev.theancientsouls.bosses.GuardianIdentity;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.delve.DelveBattle;
import dev.theancientsouls.delve.DelveBoss;
import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.ecology.RockBeast;
import dev.theancientsouls.materials.DrakeCatalysts;
import dev.theancientsouls.potential.LifeRewards;
import dev.theancientsouls.illager.army.IllagerArmy;
import dev.theancientsouls.illager.raid.VillageSieges;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class ThreatLedger {
    private static final String CLAIMED = MOD_ID + ":threat_recorded";
    private static final String DRAGON_PENDING=MOD_ID+":dragon_judgment";
    private static final String SPIRE = MOD_ID + ":spire_lord";
    private static final long COOLDOWN = 1200;
    record Threat(String category, String id, int tier) {}
    private record FatalHit(long time, Threat threat) {}
    private static final Map<Raider,FatalHit> RAID_HITS = new com.google.common.collect.MapMaker().weakKeys().makeMap();

    private ThreatLedger() {}

    /** A scripted second life can return to full health without ending the same fight. */
    public static void retainEncounter(Mob mob) {
        if (mob.level() instanceof ServerLevel level && mob.isAlive()
                && HuntParticipation.active(level,mob)!=null)
            mob.getPersistentData().getCompound(HuntParticipation.KEY).putLong("Hit",level.getServer().overworld().getGameTime());
    }

    public static void resetEncounter(Mob mob) {
        if (mob.level() instanceof ServerLevel && mob.isAlive()) {
            mob.getPersistentData().remove(HuntParticipation.KEY);
            dev.theancientsouls.bestiary.BestiaryLedger.reset(mob);
        }
    }

    // Raider.die detaches the raider and removes its leadership before LivingDeathEvent.
    // Never award for the hit itself (e.g. a totem or a cancelled death).
    @SubscribeEvent
    public static void fatal(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof Raider raider) || raider.getHealth() > 0
                || !(raider.level() instanceof ServerLevel level)) return;
        var threat = raidBoss(raider);
        if (threat != null) RAID_HITS.put(raider,new FatalHit(level.getGameTime(),threat));
        else RAID_HITS.remove(raider);
    }

    private static Threat raidBoss(Raider raider) {
        var raid = raider.getCurrentRaid();
        if (raid == null || !raid.isActive() || raid.isOver() || !raid.getAllRaiders().contains(raider)) return null;
        if (raider.getType() == EntityType.RAVAGER) return new Threat("boss","raid_ravager",2);
        if (raider.getType() == EntityType.EVOKER) return new Threat("boss","raid_evoker",2);
        return raid.getLeader(raider.getWave()) == raider ? new Threat("boss","raid_captain",1) : null;
    }

    /** Reward rank, not expedition eligibility. Legacy bosses can pay souls without granting a seal. */
    public static boolean bossReward(Mob mob) {
        return mob.getType()==EntityType.ENDER_DRAGON || mob.getType()==EntityType.WITHER
                || mob.getPersistentData().getBoolean(MOD_ID+":boss") || classify(mob,true)!=null;
    }

    static Threat classify(Mob mob) {
        return classify(mob,false);
    }

    private static Threat classify(Mob mob,boolean bossOnly) {
        var type = mob.getType();
        var data = mob.getPersistentData();
        if (mob instanceof DelveBoss boss) {
            if (!DelveBattle.isLord(boss)) return null;
            int rank = boss.rank();
            return rank <= 3 ? new Threat("boss","delve_" + rank,rank)
                    : new Threat("boss","realm_" + (rank-3),rank-3);
        }
        if (data.contains(SPIRE)) return TrialSpire.isLord(mob) && !data.getString(SPIRE).isBlank()
                ? new Threat("boss","spire_" + data.getString(SPIRE),3) : null;
        if (GuardianIdentity.isGuardian(mob)) {
            if (type == EntityType.STRAY) return new Threat("boss","guardian_snow",1);
            if (type == EntityType.BLAZE) return new Threat("boss","guardian_fire",2);
            if (type == EntityType.PHANTOM) return new Threat("boss","guardian_sky",3);
        }
        var identity=BossIdentities.of(mob);
        // The segmented fight persists participation and settles once after its last surviving section.
        if (identity!=null && identity.id().equals("astral_devourer")) return null;
        if (identity!=null) return new Threat("boss",identity.id(),identity.weight());
        if (type==EntityType.ENDER_DRAGON || type==EntityType.WITHER) return null;
        if (type == EntityType.WARDEN) return new Threat("boss","warden",3);
        if (type == EntityType.ELDER_GUARDIAN) return new Threat("boss","elder_guardian",2);
        if (mob instanceof RockBeast beast && beast.denChief()) return new Threat("boss","den_chief",1);
        if (mob instanceof Raider raider) {
            if (VillageSieges.member(mob)) {
                var unit=IllagerArmy.unit(mob);
                if (type==EntityType.RAVAGER && (unit==IllagerArmy.Unit.RAVAGER || unit==IllagerArmy.Unit.RIDER))
                    return new Threat("boss","raid_ravager",2);
                if (type==EntityType.EVOKER && unit==IllagerArmy.Unit.EVOKER)
                    return new Threat("boss","raid_evoker",2);
            }
            var hit = RAID_HITS.get(raider);
            if (hit != null && hit.time == mob.level().getGameTime() && mob.isDeadOrDying()) return hit.threat;
            var raid = raidBoss(raider);
            if (raid != null) return raid;
        }
        if (bossOnly) return null;
        var hunter = Hunters.Kind.of(mob);
        if (hunter != null) return new Threat("special","hunter_" + hunter.id,Math.max(1,hunter.stage));
        if (mob instanceof RedcragDrake drake && drake.denWatcher())
            return new Threat("special","deep_drake",3);
        var key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        if (MOD_ID.equals(key.getNamespace())) {
            int tier = switch (key.getPath()) {
                case "river_piranha", "cockatrice" -> 1;
                case "reef_shark", "frostcrown_drake", "thunderwing_drake", "wyvern" -> 2;
                case "chimeskate", "grainweaver", "siltjaw", "veinborer" -> 1;
                case "rock_beast", "cairnguard", "cinderback", "cragplume", "gnarled_treant", "redcrag_drake",
                        "rime_lurker" -> 2;
                case "tidecoil", "wild_bone_dragon", "lava_dragon", "magma_behemoth" -> 3;
                default -> 0;
            };
            if (tier != 0) return new Threat("special",key.getPath(),tier);
        }
        if (!data.getBoolean(Elites.ELITE)) return null;
        String kind = data.getString(MOD_ID + ":elite_kind");
        return switch (kind) {
            case "SENTINEL" -> new Threat("special","sentinel",1);
            case "CHAMPION" -> new Threat("elite","champion",3);
            case "FRENZY" -> new Threat("elite","frenzy",2);
            case "REGENERATOR" -> new Threat("elite","regenerator",1);
            case "VAMPIRE", "WEBBER" -> {
                if (data.getBoolean(MOD_ID + ":elite_vampire_webber")) yield new Threat("elite","vampire_webber",2);
                String affix = kind.equals("VAMPIRE") ? "vampire" : "webber";
                yield data.contains(MOD_ID + ":elite_regen_at") ? new Threat("elite",affix + "_regenerator",2)
                        : new Threat("elite",affix,1);
            }
            default -> null;
        };
    }

    private static boolean eligible(Mob mob) {
        var spawn = mob.getSpawnType();
        // Legacy saves and scripted site encounters may have no finalizeSpawn metadata.
        if (spawn == null) return true;
        return switch (spawn) {
            case COMMAND, SPAWN_EGG, DISPENSER, SPAWNER, TRIAL_SPAWNER, BREEDING, REINFORCEMENT -> false;
            case MOB_SUMMONED -> BossIdentities.of(mob)!=null;
            default -> true;
        };
    }

    @SubscribeEvent
    public static void preHit(LivingDamageEvent.Pre event) {
        if (event.getEntity() instanceof Mob mob && mob.level() instanceof ServerLevel level)
            HuntParticipation.checkReset(level,mob);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void participated(LivingDamageEvent.Post event) {
        if (event.getEntity() instanceof Mob mob) proxyHit(mob,event);
    }

    /** For a mounted encounter the caller validates the rider link before forwarding the mount's actual hit. */
    public static void proxyHit(Mob mob,LivingDamageEvent.Post event) {
        var victim=event.getEntity();
        if (victim!=mob) dev.theancientsouls.bestiary.BestiaryLedger.proxy(mob,event);
        if (victim.level()!=mob.level() || !victim.isAddedToLevel() || victim.isRemoved()
                || !(mob.level() instanceof ServerLevel level)
                || !(event.getSource().getEntity() instanceof ServerPlayer p) || !mob.isAddedToLevel() || mob.isRemoved()
                || !BossIdentities.mainWorld(level.dimension()) || !eligible(mob)
                || !HuntParticipation.valid(p,level,mob) || mob.getPersistentData().getBoolean(CLAIMED)) return;
        // Post reports actual health loss, after blocking, invulnerability, armor and absorption.
        float loss=event.getNewDamage();
        if (!(loss>0) || !Float.isFinite(loss) || victim.getHealth()+loss==victim.getHealth() || classify(mob)==null) return;
        HuntParticipation.contact(level,mob,p);
        if (victim!=mob) mob.getPersistentData().getCompound(HuntParticipation.KEY).putBoolean("Proxy",true);
    }

    @SubscribeEvent
    public static void expiry(EntityTickEvent.Post event) {
        if (event.getEntity() instanceof Mob mob && (mob.tickCount+mob.getId())%40==0
                && mob.isAlive() && mob.level() instanceof ServerLevel level) HuntParticipation.checkReset(level,mob);
    }

    // Drops run after an uncancelled death and the duplicate death guard, including with doMobLoot off.
    // Read site ownership before the structure removes its defender from the room.
    @SubscribeEvent(priority=EventPriority.HIGHEST,receiveCanceled=true)
    public static void died(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !BossIdentities.mainWorld(level.dimension()) || mob.isRemoved() || !mob.isAddedToLevel()
                || !mob.isDeadOrDying() || !eligible(mob)) return;
        var data=mob.getPersistentData();
        if (data.getBoolean(CLAIMED) || data.contains(DRAGON_PENDING)) return;
        var claim=HuntParticipation.active(level,mob);
        var threat=claim==null ? null : classify(mob);
        if (mob instanceof Raider raider) RAID_HITS.remove(raider);
        if (threat==null) return;
        var team=threat.id.startsWith("realm_") ? data.getCompound(HuntParticipation.KEY) : null;
        data.remove(HuntParticipation.KEY);
        boolean loot=!event.isCanceled() && level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT);
        if (mob instanceof EnderDragon) {
            // A lethal airborne hit still restores 1 HP for the trip back to the podium.
            // The dying phase and DragonDeathTime survive saving; keep one pending receipt with them.
            var pending=new CompoundTag();
            pending.putUUID("Mob",mob.getUUID());
            if (claim.recipient()!=null) pending.putUUID("Player",claim.recipient().getUUID());
            pending.putBoolean("Loot",loot);
            pending.putInt("Stage",WorldPressure.stage(level));
            data.put(DRAGON_PENDING,pending);
            return;
        }
        settle(level,mob,threat,claim.recipient(),loot,WorldPressure.stage(level),event.getDrops(),team);
    }

    @SubscribeEvent
    public static void departed(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof EnderDragon dragon) || !(event.getLevel() instanceof ServerLevel level)
                || dragon.getRemovalReason()!=Entity.RemovalReason.KILLED || dragon.dragonDeathTime!=200
                || level.dimension()!=net.minecraft.world.level.Level.END) return;
        var data=dragon.getPersistentData();
        var pending=data.getCompound(DRAGON_PENDING);
        if (!pending.hasUUID("Mob") || !dragon.getUUID().equals(pending.getUUID("Mob"))) return;
        data.remove(DRAGON_PENDING);
        var p=pending.hasUUID("Player") ? level.getServer().getPlayerList().getPlayer(pending.getUUID("Player")) : null;
        settle(level,dragon,classify(dragon),HuntParticipation.valid(p,level,dragon) ? p : null,
                pending.getBoolean("Loot") && level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT),
                Math.clamp(pending.getInt("Stage"),0,5),null,null);
    }

    private static void settle(ServerLevel level,Mob mob,Threat threat,ServerPlayer player,boolean loot,
                               int before,java.util.Collection<ItemEntity> drops,CompoundTag team) {
        if (threat==null || mob.getPersistentData().getBoolean(CLAIMED)) return;
        mob.getPersistentData().putBoolean(CLAIMED,true);
        boolean first = WorldPressure.record(level,threat.category,threat.id,threat.tier);
        if (!loot) return;
        var identity=BossIdentities.of(mob);
        if (identity!=null && identity.apex())
            SealDrop.place(level,mob,player,new ItemStack(SoulSeals.forDimension(identity.dimension())));
        if (threat.category.equals("boss")) {
            BossRewards.dispatch(mob,threat.id,before);
            dropReward(level,mob,player,drops,LifeRewards.roll(before,mob.getRandom()));
        }
        dropReward(level,mob,player,drops,DrakeCatalysts.reward(mob));
        if (team!=null) RealmPrizes.get(level).award(level,team,threat.tier,first,before);
        else if (player!=null) personalRewards(level.getServer().overworld().getGameTime(),threat,player,first,before,stack -> give(player,stack));
    }

    private static void dropReward(ServerLevel level,Mob mob,ServerPlayer player,
                                   java.util.Collection<ItemEntity> drops,ItemStack stack) {
        if (stack.isEmpty()) return;
        if (drops==null) {
            SealDrop.place(level,mob,player,stack);
            return;
        }
        var item=new ItemEntity(level,mob.getX(),mob.getY()+.25,mob.getZ(),stack);
        item.setDefaultPickUpDelay();
        drops.add(item);
    }

    public static boolean validParticipant(ServerPlayer player,ServerLevel level,Mob mob) {
        return HuntParticipation.valid(player,level,mob);
    }

    /** Only the shared battle ledger calls this for the last lethal section, after validating participation.
     * Return all prizes to the arena for a single delivery to safe ground, even after a void kill. */
    public static java.util.List<ItemStack> astralVictory(Mob mob,ServerPlayer recipient,boolean loot) {
        if (!(mob.level() instanceof ServerLevel level) || level.dimension()!=net.minecraft.world.level.Level.END
                || !mob.isDeadOrDying() || mob.getPersistentData().getBoolean(CLAIMED)) return java.util.List.of();
        var identity=BossIdentities.of(mob);
        if (identity==null || !identity.id().equals("astral_devourer") || !identity.apex()) return java.util.List.of();
        mob.getPersistentData().putBoolean(CLAIMED,true);
        var before=WorldPressure.stage(level);
        var threat=new Threat("boss",identity.id(),identity.weight());
        boolean first=WorldPressure.record(level,threat.category,threat.id,threat.tier);
        if (!loot || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) return java.util.List.of();
        var prizes=new java.util.ArrayList<ItemStack>();
        prizes.add(new ItemStack(SoulSeals.forDimension(identity.dimension())));
        var life=LifeRewards.roll(before,mob.getRandom());
        if (!life.isEmpty()) prizes.add(life);
        if (validParticipant(recipient,level,mob)) personalRewards(level.getServer().overworld().getGameTime(),threat,recipient,first,before,prizes::add);
        return prizes;
    }

    @SubscribeEvent
    public static void claimRealm(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && player.tickCount%40==0)
            claimRealm(player);
    }

    public static void claimRealm(ServerPlayer player) {
        RealmPrizes.get(player.serverLevel()).claim(player);
    }

    static void personalRewards(long now,Threat threat,ServerPlayer player,boolean first,
                                        int before,java.util.function.Consumer<ItemStack> grant) {
        var credit = PlayerState.permanent(player);
        String key = "hunt_" + threat.category + "_" + threat.id;
        if (!credit.getBoolean(key)) {
            credit.putBoolean(key,true);
            var item = switch (threat.category) {
                case "boss" -> Items.EMERALD;
                case "special" -> Items.IRON_INGOT;
                default -> Items.COPPER_INGOT;
            };
            grant.accept(new ItemStack(item,threat.tier + (first ? 1 : 0)));
        }
        String last = "hunt_echo_" + threat.category;
        if (before >= 1 && (!credit.contains(last) || now - credit.getLong(last) >= COOLDOWN)) {
            credit.putLong(last,now);
            grant.accept(new ItemStack(ExpeditionItems.ECHO_SHARD.get()));
        }
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        player.getInventory().add(stack);
        if (stack.isEmpty()) return;
        var drop = new ItemEntity(player.level(),player.getX(),player.getY(),player.getZ(),stack);
        drop.setTarget(player.getUUID());
        player.level().addFreshEntity(drop);
    }
}
