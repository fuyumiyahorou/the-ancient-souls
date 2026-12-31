package dev.theancientsouls.end.devourer;

import dev.theancientsouls.souls.SoulOrb;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Durable contents, disposable search cursor. No terrain or entity tickets, even over the void. */
final class AstralLanding {
    private static final int RADIUS=96;
    final UUID id;
    final BlockPos origin;
    final Set<UUID> players;
    final List<ItemStack> prizes;
    final int souls;
    private int radius,offset;
    private BlockPos best;
    private long retry;
    private boolean notified,delivered;

    AstralLanding(UUID id,BlockPos origin,Set<UUID> players,List<ItemStack> prizes,int souls) {
        this.id=id;
        this.origin=origin.immutable();
        this.players=Set.copyOf(players);
        this.prizes=List.copyOf(prizes);
        this.souls=souls;
    }

    static boolean safe(ServerLevel level,BlockPos feet) {
        if (feet.getY()<=level.getMinBuildHeight() || feet.getY()+1>=level.getMaxBuildHeight()
                || !level.isPositionEntityTicking(feet)) return false;
        for (int x=-1;x<=1;x++) for (int z=-1;z<=1;z++) {
            var p=feet.offset(x,0,z);
            if (!level.getWorldBorder().isWithinBounds(p)) return false;
            var chunk=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
            if (chunk==null || !chunk.getBlockState(p).isAir() || !chunk.getBlockState(p.above()).isAir()) return false;
            var base=p.below();
            var state=chunk.getBlockState(base);
            if (state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS) || state.is(Blocks.WITHER_ROSE)
                    || state.hasBlockEntity() || !state.getFluidState().isEmpty()
                    || !state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,base)) return false;
        }
        return true;
    }

    private void column(ServerLevel level,int x,int z) {
        int horizontal=x*x+z*z;
        if (best!=null && horizontal>=best.distSqr(origin)) return;
        x+=origin.getX();
        z+=origin.getZ();
        var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
        if (chunk==null) return;
        int top=Math.min(level.getMaxBuildHeight()-2,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)+1);
        if (top<=level.getMinBuildHeight()) return;
        // Include caves and player floors below overhangs. Only test a full 3x3 patch at air/solid transitions.
        var cursor=new BlockPos.MutableBlockPos();
        for (int y=top;y>level.getMinBuildHeight();y--) {
            int dy=y-origin.getY();
            if (best!=null && horizontal+dy*dy>=best.distSqr(origin)) {
                if (dy<=0) break;
                continue;
            }
            if (!chunk.getBlockState(cursor.set(x,y,z)).isAir()
                    || chunk.getBlockState(cursor.set(x,y-1,z)).isAir()) continue;
            var p=new BlockPos(x,y,z);
            if (safe(level,p)) best=p;
        }
    }

    boolean search(ServerLevel level,int budget) {
        if (delivered) return true;
        if (level.getGameTime()<retry) return false;
        if (!notified && level.getGameTime()%20==0 && radius>8) {
            notify(level,"waiting",origin);
            notified=true;
        }
        while (budget-->0) {
            if (radius==0) column(level,0,0);
            else {
                int side=offset/(2*radius),along=offset%(2*radius)-radius;
                int x=switch (side) { case 0->along; case 1->radius; case 2->-along; default->-radius; };
                int z=switch (side) { case 0->-radius; case 1->along; case 2->radius; default->-along; };
                column(level,x,z);
            }
            if (++offset<Math.max(1,8*radius)) continue;
            offset=0;
            radius++;
            if (radius<=RADIUS && (best==null || radius*radius<best.distSqr(origin))) continue;
            if (best!=null && safe(level,best) && deliver(level,best)) {
                delivered=true;
                notify(level,"landing",best);
                return true;
            }
            if (!notified) {
                notify(level,"waiting",origin);
                notified=true;
            }
            best=null;
            radius=0;
            retry=level.getGameTime()+40;
            return false;
        }
        return false;
    }

    private void notify(ServerLevel level,String key,BlockPos pos) {
        var message=Component.translatable("message."+MOD_ID+".astral."+key,pos.getX(),pos.getY(),pos.getZ());
        for (var id:players) {
            var p=level.getServer().getPlayerList().getPlayer(id);
            if (p!=null) p.sendSystemMessage(message);
        }
    }

    private boolean deliver(ServerLevel level,BlockPos feet) {
        Vec3 at=Vec3.atBottomCenterOf(feet).add(0,.18,0);
        var placed=new ArrayList<ItemEntity>();
        for (var prize:prizes) {
            var item=new ItemEntity(level,at.x,at.y,at.z,prize.copy(),0,0,0);
            item.setInvulnerable(true);
            item.setNoGravity(true);
            item.setExtendedLifetime();
            item.setDefaultPickUpDelay();
            if (!level.addFreshEntity(item) || item.isRemoved()) {
                placed.forEach(ItemEntity::discard);
                return false;
            }
            placed.add(item);
        }
        SoulOrb.drop(level,at,souls);
        return true;
    }

    CompoundTag save(HolderLookup.Provider registries) {
        var tag=new CompoundTag();
        tag.putUUID("Encounter",id);
        tag.putLong("Origin",origin.asLong());
        tag.put("Players",AstralBattle.players(players));
        var list=new ListTag();
        for (var stack:prizes) list.add(stack.save(registries));
        tag.put("Items",list);
        tag.putInt("Souls",souls);
        return tag;
    }

    static AstralLanding load(CompoundTag tag,HolderLookup.Provider registries) {
        var items=tag.getList("Items",Tag.TAG_COMPOUND);
        if (!tag.hasUUID("Encounter") || !tag.contains("Origin",Tag.TAG_LONG) || items.isEmpty() || items.size()>64)
            return null;
        var prizes=new ArrayList<ItemStack>();
        for (int i=0;i<items.size();i++) {
            var prize=ItemStack.parseOptional(registries,items.getCompound(i));
            if (prize.isEmpty()) return null;
            prizes.add(prize);
        }
        return new AstralLanding(tag.getUUID("Encounter"),BlockPos.of(tag.getLong("Origin")),
                AstralBattle.players(tag),prizes,Math.max(0,tag.getInt("Souls")));
    }
}
