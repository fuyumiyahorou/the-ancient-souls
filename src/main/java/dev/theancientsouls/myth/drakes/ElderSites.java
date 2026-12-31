package dev.theancientsouls.myth.drakes;

import dev.theancientsouls.adventure.SiteClaims;
import dev.theancientsouls.ecology.SpawnRefuge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** First clears originate from a bound elder, including one generated before the ledger existed. */
@EventBusSubscriber(modid=MOD_ID)
public final class ElderSites extends SiteClaims {
    private static final String REPLAY=MOD_ID+":roost_replay";
    private static final Factory<ElderSites> FACTORY=new Factory<>(ElderSites::new,ElderSites::load);

    private ElderSites() { super("Roosts","Dragon"); }

    private static ElderSites load(CompoundTag data,HolderLookup.Provider access) {
        var ledger=new ElderSites();
        ledger.readClaims(data);
        return ledger;
    }

    static ElderSites get(ServerLevel level,int element) {
        return level.getDataStorage().computeIfAbsent(FACTORY,MOD_ID+"_roost_"+ElementalDrakes.ELDERS.get(element));
    }

    private static void close(Entity entity,boolean killed) {
        if (!(entity instanceof ElementalDrake dragon) || !dragon.elder() || !dragon.hasRestriction()
                || !(dragon.level() instanceof ServerLevel level) || level.dimension()!=Level.OVERWORLD
                || !dragon.getPersistentData().getBoolean(MOD_ID+":natural_nest")) return;
        var home=dragon.getRestrictCenter();
        if ((home.getX()&15)!=8 || (home.getZ()&15)!=8) return;
        var ledger=get(level,dragon.element());
        if (killed && !dragon.getPersistentData().contains(REPLAY) && ledger.available(home))
            ledger.reserve(home,dragon.getUUID());
        ledger.finish(home,dragon.getUUID(),killed,level.getGameTime());
    }

    @SubscribeEvent(receiveCanceled=true)
    public static void killed(LivingDropsEvent event) {
        if (event.getEntity().isAddedToLevel() && event.getEntity().isDeadOrDying()) close(event.getEntity(),true);
    }

    @SubscribeEvent
    public static void removed(EntityLeaveLevelEvent event) {
        var reason=event.getEntity().getRemovalReason();
        if (reason==Entity.RemovalReason.DISCARDED || reason==Entity.RemovalReason.KILLED)
            close(event.getEntity(),reason==Entity.RemovalReason.KILLED);
    }

    public static boolean altar(ServerLevel level,BlockPos pos) {
        if (level.dimension()!=Level.OVERWORLD) return false;
        var home=pos.offset(8-(pos.getX()&15),1,8-(pos.getZ()&15));
        if (!onAltar(pos,home)) return false;
        for (int i=0;i<ElementalDrakes.ELDERS.size();i++)
            if (get(level,i).readyForRematch(home,level.getGameTime())) return true;
        return false;
    }

    public static void challenge(PlayerInteractEvent.RightClickBlock event,ServerPlayer player) {
        var pos=event.getPos();
        int dx=8-(pos.getX()&15),dz=8-(pos.getZ()&15);
        if (Math.abs(dx)>1 || Math.abs(dz)>1) return;
        var home=pos.offset(dx,1,dz);
        var level=player.serverLevel();
        for (int i=0;i<ElementalDrakes.ELDERS.size();i++) {
            int element=i;
            var ledger=get(level,element);
            if (!ledger.cleared(home)) continue;
            ledger.rematch(event,home,home,Items.AMETHYST_SHARD,()->ledger.deploy(level,home,element));
            return;
        }
    }

    private ElementalDrake deploy(ServerLevel level,BlockPos home,int element) {
        if (level.getDifficulty()==Difficulty.PEACEFUL || !level.isPositionEntityTicking(home)) return null;
        var dragon=ElementalDrakes.wild(element,true).create(level);
        if (dragon==null) return null;
        dragon.setPos(home.getBottomCenter());
        var box=dragon.getBoundingBox();
        if (!level.getWorldBorder().isWithinBounds(box) || !level.noCollision(dragon)
                || level.containsAnyLiquid(box) || !level.isUnobstructed(dragon)) return null;
        for (var p:level.players()) if (!p.isSpectator() && p.getBoundingBox().intersects(box)) return null;
        SpawnRefuge.naturalNest(dragon);
        dragon.bind(home);
        return enter(level,home,REPLAY,dragon)?dragon:null;
    }
}
