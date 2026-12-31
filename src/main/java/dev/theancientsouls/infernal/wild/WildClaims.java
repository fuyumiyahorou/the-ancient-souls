package dev.theancientsouls.infernal.wild;

import dev.theancientsouls.adventure.SiteClaims;
import dev.theancientsouls.infernal.wild.InfernalWilds.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The nest block becomes natural stone on first emergence. Only an actual resident
 * can register the lair. A player-built copy of the rock formation is never enough. */
@EventBusSubscriber(modid=MOD_ID)
public final class WildClaims extends SiteClaims {
    private static final String HOME=MOD_ID+":wild_lair";
    private static final Factory<WildClaims> FACTORY=new Factory<>(WildClaims::new,WildClaims::load);

    WildClaims() { super("Dens","Resident"); }

    static WildClaims load(CompoundTag tag,HolderLookup.Provider access) {
        var ledger=new WildClaims();
        ledger.readClaims(tag);
        return ledger;
    }

    static WildClaims get(ServerLevel level,Kind kind) {
        return level.getDataStorage().computeIfAbsent(FACTORY,MOD_ID+"_lair_"+kind.id);
    }

    boolean join(ServerLevel level,BlockPos home,WildGuardian resident) {
        return enter(level,home,HOME,resident);
    }

    private static void finishResident(Entity entity,boolean killed) {
        if (!(entity instanceof WildGuardian resident) || !(entity.level() instanceof ServerLevel level)
                || level.dimension()!=Level.NETHER || !resident.hasRestriction()) return;
        var home=resident.getRestrictCenter();
        if (!WildFeature.centered(home)) return;
        var claims=get(level,resident.kind);
        // Older worlds can still contain a live, bound guardian from before the ledger existed.
        if (killed && !resident.getPersistentData().contains(HOME) && claims.available(home))
            claims.reserve(home,resident.getUUID());
        claims.finish(home,resident.getUUID(),killed,level.getGameTime());
    }

    @SubscribeEvent(receiveCanceled=true)
    public static void death(LivingDropsEvent event) {
        if (event.getEntity().isDeadOrDying() && event.getEntity().isAddedToLevel())
            finishResident(event.getEntity(),true);
    }

    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        var reason=event.getEntity().getRemovalReason();
        if (reason==Entity.RemovalReason.KILLED || reason==Entity.RemovalReason.DISCARDED)
            finishResident(event.getEntity(),reason==Entity.RemovalReason.KILLED);
    }

    public static boolean altar(ServerLevel level,BlockPos pos) {
        if (level.dimension()!=Level.NETHER) return false;
        var home=pos.offset(8-(pos.getX()&15),1,8-(pos.getZ()&15));
        if (!onAltar(pos,home)) return false;
        for (var kind:Kind.values())
            if (get(level,kind).readyForRematch(home,level.getGameTime())) return true;
        return false;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void rematch(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.level().dimension()!=Level.NETHER
                || !p.isShiftKeyDown() || !event.getItemStack().is(Items.AMETHYST_SHARD)) return;
        var pos=event.getPos();
        var home=pos.offset(8-(pos.getX()&15),1,8-(pos.getZ()&15));
        if (!onAltar(pos,home)) return;
        var level=p.serverLevel();
        for (var kind:Kind.values()) {
            var ledger=get(level,kind);
            if (!ledger.cleared(home)) continue;
            ledger.rematch(event,home,home,Items.AMETHYST_SHARD,()->WildNest.deploy(level,home.below(),kind,false));
            return;
        }
    }
}
