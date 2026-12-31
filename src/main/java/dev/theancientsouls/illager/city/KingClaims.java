package dev.theancientsouls.illager.city;

import dev.theancientsouls.illager.king.WarKing;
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

/** City identity survives broken floors, retreats and save/reload independently of the districts. */
@EventBusSubscriber(modid=MOD_ID)
public final class KingClaims extends SiteClaims {
    static final String HOME=MOD_ID+":king_site";
    private static final Factory<KingClaims> FACTORY=new Factory<>(KingClaims::new,KingClaims::load);
    private static final String KEY=MOD_ID+"_illager_cities";
    public KingClaims() { super("Cities","King"); }

    static KingClaims get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY,KEY);
    }

    @Nullable static Mob deploy(ServerLevel level,CitySite site) {
        var center=site.center();
        if (site.kind()!=CitySite.CITY || level.dimension()!=Level.OVERWORLD || level.getDifficulty()==Difficulty.PEACEFUL
                || !level.getServer().isSameThread() || !level.isPositionEntityTicking(center)) return null;
        var ledger=get(level);
        if (!ledger.available(center)) return null;
        // Wait for the whole palace, not the districts. Never force a missing slice or load a neighbour.
        for (int x=-16;x<=16;x+=16) for (int z=-16;z<=16;z+=16) {
            var chunk=level.getChunkSource().getChunkNow((center.getX()+x)>>4,(center.getZ()+z)>>4);
            if (chunk==null || !site.equals(CitySite.read(chunk.getExistingDataOrNull(IllagerCity.SITE.get()))))
                return null;
        }
        var mob=WarKing.create(level);
        if (mob==null || mob.level()!=level || !mob.isAlive() || mob.isAddedToLevel()) return null;
        WarKing.bind(mob,center);
        for (int i=0;i<49;i++) {
            int slot=(24+i)%49;
            var pos=center.offset((slot%7-3)*4,0,(slot/7-3)*4);
            if (!level.getBlockState(pos.below()).isSolid() || !level.getFluidState(pos).isEmpty()) continue;
            mob.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
            if (!level.noCollision(mob) || !level.getWorldBorder().isWithinBounds(mob.getBoundingBox())) continue;
            return ledger.enter(level,center,HOME,mob)?mob:null;
        }
        return null;
    }

    private static void close(Entity actor,boolean defeated) {
        if (!(actor instanceof Mob mob) || !(actor.level() instanceof ServerLevel level)
                || level.dimension()!=Level.OVERWORLD || !mob.getPersistentData().contains(HOME,Tag.TAG_LONG)) return;
        get(level).finish(BlockPos.of(mob.getPersistentData().getLong(HOME)),mob.getUUID(),defeated,level.getGameTime());
    }

    @Nullable private static CitySite siteAt(ServerLevel level,BlockPos pos) {
        if (level.dimension()!=Level.OVERWORLD) return null;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if (chunk==null) return null;
        var site=CitySite.read(chunk.getExistingDataOrNull(IllagerCity.SITE.get()));
        return site!=null && site.kind()==CitySite.CITY && onAltar(pos,site.center()) ? site : null;
    }

    public static boolean altar(ServerLevel level,BlockPos pos) {
        var site=siteAt(level,pos);
        return site!=null && get(level).readyForRematch(site.center(),level.getGameTime());
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void rematch(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.level().dimension()!=Level.OVERWORLD
                || !p.isShiftKeyDown() || !event.getItemStack().is(Items.AMETHYST_SHARD)) return;
        var level=p.serverLevel();
        var site=siteAt(level,event.getPos());
        if (site==null) return;
        get(level).rematch(event,site.center(),site.center(),Items.AMETHYST_SHARD,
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
        if (event.getEntity() instanceof Mob mob && mob.level().dimension()==Level.OVERWORLD
                && mob.getPersistentData().contains(HOME,Tag.TAG_LONG)) event.setCanceled(true);
    }

    static KingClaims load(CompoundTag tag,HolderLookup.Provider access) {
        var ledger=new KingClaims();
        ledger.readClaims(tag);
        return ledger;
    }
}
