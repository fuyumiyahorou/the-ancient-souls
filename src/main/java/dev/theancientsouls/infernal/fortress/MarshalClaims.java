package dev.theancientsouls.infernal.fortress;

import java.util.function.Function;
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

/** The rider, never the mount, owns the site through both phases and entity unloads. */
@EventBusSubscriber(modid=MOD_ID)
public final class MarshalClaims extends SiteClaims {
    static final String HOME=MOD_ID+":marshal_site";
    private static final Factory<MarshalClaims> FACTORY=new Factory<>(MarshalClaims::new,MarshalClaims::load);
    private static final String KEY=MOD_ID+"_infernal_fortresses";
    public MarshalClaims() { super("Forts","Marshal"); }

    static MarshalClaims get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY,KEY);
    }

    @Nullable static Mob deploy(ServerLevel level,FortressSite site,Function<ServerLevel,Mob> factory) {
        var center=site.center();
        if (level.dimension()!=Level.NETHER || level.getDifficulty()==Difficulty.PEACEFUL
                || !level.getServer().isSameThread() || !level.isPositionEntityTicking(center)) return null;
        var ledger=get(level);
        if (!ledger.available(center)) return null;
        // The dragon needs its entire landing area. Never force a missing slice or load a neighbour.
        for (int x=-16;x<=16;x+=16) for (int z=-16;z<=16;z+=16) {
            var chunk=level.getChunkSource().getChunkNow((center.getX()+x)>>4,(center.getZ()+z)>>4);
            if (chunk==null || !site.equals(FortressSite.read(chunk.getExistingDataOrNull(InfernalFortress.SITE.get()))))
                return null;
        }
        var mob=factory.apply(level);
        if (mob==null || mob.level()!=level || !mob.isAlive() || mob.isAddedToLevel()) return null;
        for (int i=0;i<9;i++) {
            int slot=(4+i)%9;
            var pos=center.offset((slot%3-1)*4,0,(slot/3-1)*4);
            if (!level.getBlockState(pos.below()).isSolid() || !level.getFluidState(pos).isEmpty()) continue;
            mob.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
            if (!level.noCollision(mob) || !level.getWorldBorder().isWithinBounds(mob.getBoundingBox())) continue;
            return ledger.enter(level,center,HOME,mob)?mob:null;
        }
        return null;
    }

    private static void close(Entity actor,boolean defeated) {
        if (!(actor instanceof Mob mob) || !(actor.level() instanceof ServerLevel level)
                || level.dimension()!=Level.NETHER || !mob.getPersistentData().contains(HOME,Tag.TAG_LONG)) return;
        get(level).finish(BlockPos.of(mob.getPersistentData().getLong(HOME)),mob.getUUID(),defeated,level.getGameTime());
    }

    @Nullable private static FortressSite siteAt(ServerLevel level,BlockPos pos) {
        if (level.dimension()!=Level.NETHER) return null;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if (chunk==null) return null;
        var site=FortressSite.read(chunk.getExistingDataOrNull(InfernalFortress.SITE.get()));
        return site!=null && onAltar(pos,site.center()) ? site : null;
    }

    public static boolean altar(ServerLevel level,BlockPos pos) {
        var site=siteAt(level,pos);
        return site!=null && get(level).readyForRematch(site.center(),level.getGameTime());
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void rematch(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.level().dimension()!=Level.NETHER
                || !p.isShiftKeyDown() || !event.getItemStack().is(Items.AMETHYST_SHARD)) return;
        var level=p.serverLevel();
        var site=siteAt(level,event.getPos());
        if (site==null) return;
        get(level).rematch(event,site.center(),site.center(),Items.AMETHYST_SHARD,
                ()->deploy(level,site,dev.theancientsouls.infernal.command.BoneMarshal::create));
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
        if (event.getEntity() instanceof Mob mob && mob.level().dimension()==Level.NETHER
                && mob.getPersistentData().contains(HOME,Tag.TAG_LONG)) event.setCanceled(true);
    }

    static MarshalClaims load(CompoundTag tag,HolderLookup.Provider access) {
        var ledger=new MarshalClaims();
        ledger.readClaims(tag);
        return ledger;
    }
}
