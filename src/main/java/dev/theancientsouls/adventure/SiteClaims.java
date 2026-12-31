package dev.theancientsouls.adventure;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Unloading never releases a claim. A rematch keeps the first clear and replaces only its active owner. */
public abstract class SiteClaims extends SavedData {
    private final String listKey,ownerKey;
    static final long COOLDOWN=24000;
    private record Claim(UUID id,boolean cleared,boolean replay,long ready) {}
    private final Map<Long,Claim> claims=new HashMap<>();
    private BlockPos opening;

    protected SiteClaims(String listKey,String ownerKey) {
        this.listKey=listKey;
        this.ownerKey=ownerKey;
    }

    public final boolean available(BlockPos pos) {
        var claim=claims.get(pos.asLong());
        return claim==null || pos.equals(opening) && claim.cleared && !claim.replay;
    }

    public final boolean cleared(BlockPos pos) {
        var claim=claims.get(pos.asLong());
        return claim!=null && claim.cleared;
    }

    public final boolean reserve(BlockPos pos,UUID id) {
        if (!available(pos)) return false;
        var old=claims.get(pos.asLong());
        claims.put(pos.asLong(),old==null ? new Claim(id,false,false,0) : new Claim(id,true,true,old.ready));
        setDirty();
        return true;
    }

    public final boolean finish(BlockPos pos,UUID id,boolean defeated) {
        return finish(pos,id,defeated,0);
    }

    public final boolean finish(BlockPos pos,UUID id,boolean defeated,long time) {
        var active=claims.get(pos.asLong());
        if (active==null || !active.id.equals(id) || active.cleared && !active.replay) return false;
        if (defeated || active.cleared)
            claims.put(pos.asLong(),new Claim(id,true,false,defeated?time+COOLDOWN:active.ready));
        else claims.remove(pos.asLong());
        setDirty();
        return true;
    }

    public final boolean readyForRematch(BlockPos key,long time) {
        var claim=claims.get(key.asLong());
        return opening==null && claim!=null && claim.cleared && !claim.replay && time>=claim.ready;
    }

    protected static boolean onAltar(BlockPos pos,BlockPos center) {
        return pos.getY()==center.getY()-1 && Math.abs(pos.getX()-center.getX())<=1
                && Math.abs(pos.getZ()-center.getZ())<=1;
    }

    // Reuse the site's original deployment checks and UUID reservation. The permission
    // exists only during this callback, and disappears as soon as the mob is reserved.
    final boolean reopen(BlockPos key,long time,Supplier<? extends Mob> spawn) {
        if (!readyForRematch(key,time)) return false;
        opening=key.immutable();
        try {
            var mob=spawn.get();
            var active=claims.get(key.asLong());
            return mob!=null && mob.isAddedToLevel() && active!=null && active.replay && active.id.equals(mob.getUUID());
        } finally {
            opening=null;
        }
    }

    protected final void rematch(PlayerInteractEvent.RightClickBlock event,BlockPos center,BlockPos key,
                                 Item offering,Supplier<? extends Mob> spawn) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.getHand()!=InteractionHand.MAIN_HAND
                || !p.isShiftKeyDown() || !p.isAlive() || p.isRemoved() || p.isSpectator() || p.isSleeping()
                || p.isUsingItem() || event.getFace()!=Direction.UP || !p.getMainHandItem().is(offering)) return;
        var level=p.serverLevel();
        var pos=event.getPos();
        var payment=p.getMainHandItem();
        if (!onAltar(pos,center)
                || !level.getServer().isSameThread() || !level.hasChunkAt(pos) || !p.canInteractWithBlock(pos,0)
                || !level.mayInteract(p,pos) || !level.getBlockState(pos).isFaceSturdy(level,pos,Direction.UP)) return;
        var claim=claims.get(key.asLong());
        if (claim==null) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        long now=level.getGameTime();
        String message;
        if (!claim.cleared || claim.replay || opening!=null) message="busy";
        else if (now<claim.ready) message="wait";
        else if (reopen(key,now,spawn)) {
            if (!p.isCreative()) payment.shrink(1);
            message="started";
        } else message="blocked";
        String keyName="rematch."+MOD_ID+"."+message;
        p.displayClientMessage(message.equals("wait")?Component.translatable(keyName,Math.ceilDiv(claim.ready-now,20))
                :Component.translatable(keyName),true);
    }

    protected final boolean enter(ServerLevel level,BlockPos center,String home,Mob mob) {
        mob.getPersistentData().putLong(home,center.asLong());
        mob.setPersistenceRequired();
        if (!reserve(center,mob.getUUID())) return false;
        boolean added=false;
        try {
            added=level.addFreshEntity(mob);
            return added;
        } finally {
            if (!added) finish(center,mob.getUUID(),false);
        }
    }

    protected final void readClaims(CompoundTag tag) {
        for (var raw:tag.getList(listKey,Tag.TAG_COMPOUND)) {
            var entry=(CompoundTag)raw;
            if (!entry.hasUUID(ownerKey) || !entry.contains("Pos",Tag.TAG_LONG)) continue;
            boolean cleared=entry.getBoolean("Cleared");
            var stored=new Claim(entry.getUUID(ownerKey),cleared,cleared && entry.getBoolean("Replay"),
                    entry.getLong("Ready"));
            claims.merge(entry.getLong("Pos"),stored,(a,b)->a.cleared?a:b);
        }
    }

    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider access) {
        var list=new ListTag();
        claims.forEach((pos,claim)->{
            var entry=new CompoundTag();
            entry.putLong("Pos",pos);
            entry.putUUID(ownerKey,claim.id);
            entry.putBoolean("Cleared",claim.cleared);
            if (claim.replay) entry.putBoolean("Replay",true);
            if (claim.ready>0) entry.putLong("Ready",claim.ready);
            list.add(entry);
        });
        tag.put(listKey,list);
        return tag;
    }
}
