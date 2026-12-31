package dev.theancientsouls.end.nest;

import dev.theancientsouls.adventure.SiteClaims;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A persistent claim outlives any one resident chunk. Only a confirmed death exhausts a nest. */
@EventBusSubscriber(modid=MOD_ID)
public final class NestClaims extends SiteClaims {
    static final String HOME=MOD_ID+":void_roost";
    private static final Factory<NestClaims> FACTORY=new Factory<>(NestClaims::new,NestClaims::load);

    NestClaims() { super("Nests","Dragon"); }

    static NestClaims get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY,MOD_ID+"_void_nests");
    }

    static NestClaims load(CompoundTag tag,HolderLookup.Provider provider) {
        var claims=new NestClaims();
        claims.readClaims(tag);
        return claims;
    }

    static boolean nearby(Vec3 pos,BlockPos home,boolean ancient) {
        var offset=pos.subtract(home.getBottomCenter());
        double distance=ancient?18:12;
        return offset.y>=-5 && offset.y<=7 && offset.horizontalDistanceSqr()<=distance*distance;
    }

    @SubscribeEvent public static void approach(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount()%10!=0) return;
        var level=event.getServer().getLevel(Level.END);
        if (level==null || level.getDifficulty()==Difficulty.PEACEFUL) return;
        for (var player:level.players()) {
            if (player instanceof FakePlayer || player.isSpectator() || player.isCreative()
                    || !player.isAlive() || player.hasDisconnected()) continue;
            var at=player.chunkPosition();
            var chunk=level.getChunkSource().getChunkNow(at.x,at.z);
            if (chunk==null) continue;
            var tag=chunk.getExistingDataOrNull(VoidNests.SITE.get());
            if (tag==null || !tag.contains("Roost",Tag.TAG_LONG)) continue;
            var home=BlockPos.of(tag.getLong("Roost"));
            boolean large=tag.getBoolean("Ancient");
            if (nearby(player.position(),home,large)) enterNest(level,home,large);
        }
    }

    static VoidDragon enterNest(ServerLevel level,BlockPos home,boolean large) {
        if (level.dimension()!=Level.END || !VoidNests.outer(home) || !level.getServer().isSameThread()
                || level.getDifficulty()==Difficulty.PEACEFUL || !level.isPositionEntityTicking(home)) return null;
        var center=level.getChunkSource().getChunkNow(home.getX()>>4,home.getZ()>>4);
        if (center==null) return null;
        var saved=center.getExistingDataOrNull(VoidNests.SITE.get());
        if (saved==null || saved.getLong("Roost")!=home.asLong() || saved.getBoolean("Ancient")!=large) return null;
        var ledger=get(level);
        if (!ledger.available(home)) return null;
        var dragon=(large?VoidNests.ANCIENT:VoidNests.DRAGON).get().create(level);
        if (dragon==null) return null;
        for (int i=0;i<=9;i++) {
            dragon.moveTo(home.getBottomCenter().add(0,i+.15,0));
            if (level.noCollision(dragon) && level.getWorldBorder().isWithinBounds(dragon.getBoundingBox()))
                return ledger.enter(level,home,HOME,dragon)?dragon:null;
        }
        return null;
    }

    private static CompoundTag siteAt(ServerLevel level,BlockPos at) {
        if (level.dimension()!=Level.END) return null;
        var chunk=level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4);
        if (chunk==null) return null;
        var saved=chunk.getExistingDataOrNull(VoidNests.SITE.get());
        if (saved==null || !saved.contains("Roost",Tag.TAG_LONG)) return null;
        return onAltar(at,BlockPos.of(saved.getLong("Roost")))?saved:null;
    }

    public static boolean altar(ServerLevel level,BlockPos pos) {
        var saved=siteAt(level,pos);
        return saved!=null && get(level).readyForRematch(BlockPos.of(saved.getLong("Roost")),level.getGameTime());
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void offer(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !p.isShiftKeyDown()
                || !event.getItemStack().is(Items.AMETHYST_SHARD)) return;
        var level=p.serverLevel();
        var saved=siteAt(level,event.getPos());
        if (saved==null) return;
        var home=BlockPos.of(saved.getLong("Roost"));
        get(level).rematch(event,home,home,Items.AMETHYST_SHARD,
                ()->enterNest(level,home,saved.getBoolean("Ancient")));
    }

    private static boolean close(Entity entity,boolean defeated) {
        return entity instanceof VoidDragon dragon && dragon.level() instanceof ServerLevel level
                && level.dimension()==Level.END && dragon.getPersistentData().contains(HOME,Tag.TAG_LONG)
                && get(level).finish(dragon.home(),dragon.getUUID(),defeated,level.getGameTime());
    }

    @SubscribeEvent(receiveCanceled=true)
    public static void death(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof VoidDragon dragon)) return;
        boolean cleared=dragon.isDeadOrDying()
                && dragon.level() instanceof ServerLevel level && level.getEntity(dragon.getUUID())==dragon
                && close(dragon,true);
        NestRelics.drop(dragon,event,cleared);
    }

    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        var reason=event.getEntity().getRemovalReason();
        if (reason==Entity.RemovalReason.DISCARDED || reason==Entity.RemovalReason.KILLED)
            close(event.getEntity(),reason==Entity.RemovalReason.KILLED);
    }
}
