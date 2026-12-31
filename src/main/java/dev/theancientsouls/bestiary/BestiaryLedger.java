package dev.theancientsouls.bestiary;

import dev.theancientsouls.abyss.fragment.SoulFragment;
import dev.theancientsouls.abyss.heroes.ExpeditionHero;
import dev.theancientsouls.abyss.heroes.ExpeditionHeroes.Hero;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.delve.DelveBattle;
import dev.theancientsouls.delve.DelveBoss;
import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.end.devourer.AstralDevourer;
import dev.theancientsouls.events.EventEncounters;
import dev.theancientsouls.expedition.ThreatLedger;
import dev.theancientsouls.illager.raid.VillageSieges;
import dev.theancientsouls.myth.mount.FlightMount;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.raid.Raider;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.common.util.FakePlayer;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** No inventories, advancements, world progression or loot mutations. Only positive health loss
 * can register a contributor. Victory belongs to a single mob life or the encounter's final segment. */
@EventBusSubscriber(modid=MOD_ID)
public final class BestiaryLedger {
    private BestiaryLedger() {}
    static final String BOOK="bestiary";
    private static final String CONTACT=MOD_ID+":bestiary_fight", PAID=MOD_ID+":bestiary_defeated";
    private static final int QUIET=600;

    static BestiarySync.Row read(CompoundTag book,String id) {
        var record=book.getCompound(id);
        int kills=record.getBoolean("firstDefeated") ? Math.max(0,record.getInt("kills")) : 0;
        return new BestiarySync.Row(id,kills,kills>0 ? record.getInt("variants") & 63 : 0);
    }

    public static int kills(ServerPlayer player,String id) {
        return read(PlayerState.permanent(player).getCompound(BOOK),id).kills();
    }

    static List<BestiarySync.Row> snapshot(ServerPlayer player) {
        var book=PlayerState.permanent(player).getCompound(BOOK);
        var rows=new ArrayList<BestiarySync.Row>();
        for (String id:book.getAllKeys()) {
            if (Bestiary.byId(id)==null) continue;
            var row=read(book,id);
            if (row.kills()>0) rows.add(row);
        }
        return rows;
    }

    static BestiarySync.Row increment(CompoundTag book,String id,int flags) {
        return increment(book,id,flags,1);
    }

    private static BestiarySync.Row increment(CompoundTag book,String id,int flags,int amount) {
        var prev=read(book,id);
        int count=(int)Math.min(Integer.MAX_VALUE,(long)prev.kills()+amount);
        int variants=prev.variants() | (flags & 63);
        var record=book.getCompound(id);
        record.putInt("kills",count);
        record.putBoolean("firstDefeated",true);
        record.putInt("variants",variants);
        book.put(id,record);
        return new BestiarySync.Row(id,count,variants);
    }

    private static int flags(Mob mob,Bestiary.Entry entry) {
        int result=entry.subtype()?32:0;
        if (entry.boss() || mob.getPersistentData().getCompound(CONTACT).getBoolean("raidBoss")) result|=16;
        if (mob.getPersistentData().getBoolean(Elites.ELITE)) {
            int marks=Elites.badges(mob);
            result|=2;
            if ((marks&8)!=0) result|=4;
            if ((marks&16)!=0) result|=8;
        }
        return result==0?1:result;
    }

    private static ServerPlayer owner(Entity source) {
        if (source instanceof Projectile shot) source=shot.getOwner();
        if (source instanceof FlightMount mount && mount.ownerId()!=null && mount.level() instanceof ServerLevel level)
            return level.getServer().getPlayerList().getPlayer(mount.ownerId());
        if (source instanceof OwnableEntity companion) source=companion.getOwner();
        return source instanceof ServerPlayer p?p:null;
    }

    private static boolean separate(Mob mob) {
        return mob instanceof ExpeditionHero || mob instanceof SoulFragment || mob instanceof AstralDevourer;
    }

    private static boolean raidBoss(Mob mob) {
        if (!(mob instanceof Raider raider)) return false;
        boolean heavy=mob.getType()==EntityType.RAVAGER || mob.getType()==EntityType.EVOKER;
        var raid=raider.getCurrentRaid();
        return heavy && VillageSieges.member(mob)
                || raid!=null && raid.isActive() && !raid.isOver() && raid.getAllRaiders().contains(raider)
                && (heavy || raid.getLeader(raider.getWave())==raider);
    }

    private static boolean group(Mob mob,Bestiary.Entry entry) {
        return entry.boss() || raidBoss(mob) || VillageSieges.member(mob) || mob.getTags().contains(MOD_ID+":delve_guard")
                || mob.getPersistentData().getCompound(CONTACT).getBoolean("raidBoss")
                || EventEncounters.id(mob)>0 || mob.getPersistentData().contains(MOD_ID+":spire_home")
                || mob.getPersistentData().getBoolean(Elites.ELITE) && (Elites.badges(mob)&16)!=0;
    }

    public static void reset(Mob mob) { mob.getPersistentData().remove(CONTACT); }

    @SubscribeEvent public static void before(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || mob.getHealth()<mob.getMaxHealth() || !mob.getPersistentData().contains(CONTACT)) return;
        var data=mob.getPersistentData().getCompound(CONTACT);
        if (!data.getBoolean("proxy") && level.getGameTime()-data.getLong("last")>=QUIET) reset(mob);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void hit(LivingDamageEvent.Post event) {
        if (event.getEntity() instanceof Mob mob) proxy(mob,event);
    }

    public static void proxy(Mob mob,LivingDamageEvent.Post event) {
        var victim=event.getEntity();
        float loss=event.getNewDamage();
        if (!(mob.level() instanceof ServerLevel level) || separate(mob) || !mob.isAddedToLevel() || mob.isRemoved()
                || victim.level()!=level || !victim.isAddedToLevel() || victim.isRemoved()
                || !(loss>0) || !Float.isFinite(loss) || victim.getHealth()+loss==victim.getHealth()) return;
        var p=owner(event.getSource().getEntity());
        if (!ThreatLedger.validParticipant(p,level,mob)) return;
        var entry=Bestiary.of(mob);
        if (entry==null || !group(mob,entry)) return;
        var data=mob.getPersistentData();
        var hit=data.getCompound(CONTACT);
        if (!hit.hasUUID("mob") || !mob.getUUID().equals(hit.getUUID("mob"))) {
            hit=new CompoundTag();
            hit.putUUID("mob",mob.getUUID());
            data.put(CONTACT,hit);
        }
        hit.putLong("last",level.getGameTime());
        if (raidBoss(mob)) hit.putBoolean("raidBoss",true);
        hit.putBoolean("proxy",victim!=mob);
        hit.putBoolean(p.getStringUUID(),true);
    }

    private static boolean present(ServerLevel level,Mob mob,ServerPlayer p) {
        if (!ThreatLedger.validParticipant(p,level,mob)) return false;
        if (mob instanceof DelveBoss boss) return DelveBattle.inArena(p,boss.home());
        int radius=mob instanceof EnderDragon?192:EventEncounters.id(mob)>0?64:96;
        return mob.distanceToSqr(p)<=radius*radius;
    }

    private static void collective(ServerLevel level,Mob mob,Bestiary.Entry entry) {
        var hit=mob.getPersistentData().getCompound(CONTACT);
        if (!hit.hasUUID("mob") || !mob.getUUID().equals(hit.getUUID("mob"))) return;
        settle(level,mob,entry,level.players().stream().filter(p->hit.getBoolean(p.getStringUUID())
                && present(level,mob,p)).toList());
    }

    /** The death event itself can still be cancelled. Drops are emitted by the confirmed
     * death path, including doMobLoot=false. Suppressing items must not suppress knowledge. */
    @SubscribeEvent(priority=EventPriority.HIGHEST,receiveCanceled=true)
    public static void drops(LivingDropsEvent e) {
        if (!(e.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !mob.isDeadOrDying() || !mob.isAddedToLevel() || mob.isRemoved()
                || separate(mob) || mob instanceof EnderDragon) return;
        var entry=Bestiary.of(mob);
        if (entry==null) return;
        if (group(mob,entry)) collective(level,mob,entry);
        else {
            Entity killer=e.getSource().getEntity();
            var p=owner(killer==null?mob.getKillCredit():killer);
            if (ThreatLedger.validParticipant(p,level,mob)) settle(level,mob,entry,List.of(p));
        }
    }

    @SubscribeEvent public static void departed(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof EnderDragon mob) || !(event.getLevel() instanceof ServerLevel level)
                || level.dimension()!=Level.END || mob.getRemovalReason()!=Entity.RemovalReason.KILLED
                || mob.dragonDeathTime!=200) return;
        collective(level,mob,Bestiary.of(mob));
    }

    /** Called only after the Abyss/segmented fight verifies its instance and commits victory. */
    public static void victory(Mob mob,Collection<ServerPlayer> contributors) {
        if (!separate(mob) || !mob.isDeadOrDying() || !(mob.level() instanceof ServerLevel level)) return;
        settle(level,mob,Bestiary.of(mob),contributors);
    }

    /** Already-verified personal contributions from the gate's persistent receipt ledger. */
    public static boolean abyssVictory(ServerPlayer p,int kind,int due) {
        var server=p.serverLevel().getServer();
        if (kind<0 || kind>8 || due<=0 || !server.isSameThread() || p instanceof FakePlayer
                || !p.isAlive() || p.isRemoved() || p.isSpectator() || p.isCreative() || p.hasDisconnected()
                || server.getPlayerList().getPlayer(p.getUUID())!=p) return false;
        var entry=Bestiary.byId(kind==8?"soul_fragment":Hero.values()[kind].id);
        if (entry==null || !entry.boss()) return false;
        record(p,entry,16,due);
        return true;
    }

    private static void record(ServerPlayer p,Bestiary.Entry entry,int variants,int amount) {
        var root=PlayerState.permanent(p);
        if (!root.contains(BOOK,Tag.TAG_COMPOUND)) root.put(BOOK,new CompoundTag());
        BestiarySync.send(p,increment(root.getCompound(BOOK),entry.id(),variants,amount));
    }

    private static void settle(ServerLevel level,Mob mob,Bestiary.Entry entry,Collection<ServerPlayer> players) {
        if (entry==null || !level.getServer().isSameThread() || mob.getPersistentData().getBoolean(PAID)) return;
        mob.getPersistentData().putBoolean(PAID,true);
        var seen=new HashSet<UUID>();
        int variants=flags(mob,entry);
        reset(mob);
        for (var p:players) if (ThreatLedger.validParticipant(p,level,mob) && seen.add(p.getUUID()))
            record(p,entry,variants,1);
    }
}
