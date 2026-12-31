package dev.theancientsouls.curse.tomb;

import dev.theancientsouls.curse.king.UndeadKing;
import dev.theancientsouls.curse.host.CursedHost;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import dev.theancientsouls.adventure.SiteClaims;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Only the lord owns the claim. Each dimension has its own centre-chunk ledger. */
@EventBusSubscriber(modid=MOD_ID)
public final class CryptClaims extends SiteClaims {
    static final String HOME=MOD_ID+":crypt_origin";
    private static final Factory<CryptClaims> FACTORY=new Factory<>(CryptClaims::new,CryptClaims::load);
    private static final String KEY=MOD_ID+"_crypt_claims";
    public CryptClaims() { super("Crypts","Lord"); }

    static CryptClaims get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY,KEY);
    }

    @Nullable static Mob deploy(ServerLevel level,CryptSite site) {
        var center=site.center();
        if (level.dimension()!=(site.royal()?Level.NETHER:Level.OVERWORLD) || level.getDifficulty()==Difficulty.PEACEFUL
                || !level.getServer().isSameThread() || !level.isPositionEntityTicking(center)) return null;
        var ledger=get(level);
        var key=CursedTombs.key(center);
        if (!ledger.available(key)) return null;
        // Require the arena slices, not the outer vaults. Never force a missing slice or load a neighbour.
        for (int x=-16;x<=16;x+=16) for (int z=-16;z<=16;z+=16) {
            var chunk=level.getChunkSource().getChunkNow((center.getX()+x)>>4,(center.getZ()+z)>>4);
            if (chunk==null || !site.equals(CryptSite.read(chunk.getExistingDataOrNull(CursedTombs.SITE.get()))))
                return null;
        }
        var mob=site.royal()?UndeadKing.create(level):CursedHost.create(level,center,site.lord());
        if (mob==null || mob.level()!=level || !mob.isAlive() || mob.isAddedToLevel()) return null;
        if (site.royal()) UndeadKing.bind(mob,center);
        else CursedHost.setHome(mob,center);
        for (int i=0;i<49;i++) {
            int slot=(24+i)%49;
            var pos=center.offset((slot%7-3)*3,0,(slot/7-3)*3);
            if (!level.getBlockState(pos.below()).isSolid() || !level.getFluidState(pos).isEmpty()) continue;
            mob.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
            if (!level.noCollision(mob) || !level.getWorldBorder().isWithinBounds(mob.getBoundingBox())) continue;
            return ledger.enter(level,key,HOME,mob)?mob:null;
        }
        return null;
    }

    private static void close(Entity actor,boolean defeated) {
        if (!(actor instanceof Mob mob) || !(actor.level() instanceof ServerLevel level)
                || !mob.getPersistentData().contains(HOME,Tag.TAG_LONG)) return;
        get(level).finish(BlockPos.of(mob.getPersistentData().getLong(HOME)),mob.getUUID(),defeated,level.getGameTime());
    }

    public static boolean altar(ServerLevel level,BlockPos pos) {
        if (level.dimension()!=Level.OVERWORLD && level.dimension()!=Level.NETHER) return false;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if (chunk==null) return false;
        var site=CryptSite.read(chunk.getExistingDataOrNull(CursedTombs.SITE.get()));
        return site!=null && site.royal()==(level.dimension()==Level.NETHER) && onAltar(pos,site.center())
                && get(level).readyForRematch(CursedTombs.key(site.center()),level.getGameTime());
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void rematch(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !p.isShiftKeyDown()
                || !event.getItemStack().is(Items.AMETHYST_SHARD)) return;
        var level=p.serverLevel();
        if (level.dimension()!=Level.OVERWORLD && level.dimension()!=Level.NETHER) return;
        var at=event.getPos();
        var chunk=level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4);
        if (chunk==null) return;
        var site=CryptSite.read(chunk.getExistingDataOrNull(CursedTombs.SITE.get()));
        if (site==null || site.royal()!=(level.dimension()==Level.NETHER)) return;
        get(level).rematch(event,site.center(),CursedTombs.key(site.center()),Items.AMETHYST_SHARD,
                ()->deploy(level,site));
    }

    @SubscribeEvent(receiveCanceled=true)
    public static void death(LivingDropsEvent event) {
        if (event.getEntity().isDeadOrDying() && event.getEntity().isAddedToLevel()) close(event.getEntity(),true);
    }

    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        var reason=event.getEntity().getRemovalReason();
        if (reason==Entity.RemovalReason.KILLED || reason==Entity.RemovalReason.DISCARDED)
            close(event.getEntity(),reason==Entity.RemovalReason.KILLED);
    }

    @SubscribeEvent public static void portal(EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof Mob mob && mob.getPersistentData().contains(HOME,Tag.TAG_LONG)) event.setCanceled(true);
    }

    static CryptClaims load(CompoundTag tag,HolderLookup.Provider access) {
        var ledger=new CryptClaims();
        ledger.readClaims(tag);
        return ledger;
    }
}
