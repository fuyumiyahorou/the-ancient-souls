package dev.theancientsouls.expedition.deposits;

import dev.theancientsouls.expedition.WorldPressure;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.expedition.deposits.ExpeditionDeposits.Seam;

/** One local reading on use. Nothing is cached, transmitted as a position or added to the map. */
public final class ProspectingRod extends Item {
    private static final int RADIUS=12;
    ProspectingRod(Properties properties) { super(properties.stacksTo(1)); }

    record Signal(Seam ore,Direction heading) {}

    @Nullable private static Seam mineral(net.minecraft.world.level.block.state.BlockState state) {
        for (var seam:Seam.ALL) if (state.is(seam.block())) return seam;
        return null;
    }

    @Nullable static Signal sample(LevelChunk chunk,BlockPos origin,int stage) {
        if (stage<4 || !chunk.getPos().equals(new net.minecraft.world.level.ChunkPos(origin))) return null;
        var cursor=new BlockPos.MutableBlockPos();
        int best=RADIUS*RADIUS+1;
        Signal found=null;
        int x0=chunk.getPos().getMinBlockX(),z0=chunk.getPos().getMinBlockZ();
        int low=Math.max(chunk.getMinBuildHeight(),origin.getY()-RADIUS);
        int high=Math.min(chunk.getMaxBuildHeight()-1,origin.getY()+RADIUS);
        for (int section=low>>4;section<=(high>>4);section++) {
            var data=chunk.getSection(chunk.getSectionIndexFromSectionY(section));
            if (data.hasOnlyAir() || !data.maybeHas(s->mineral(s)!=null)) continue;
            for (int y=Math.max(section*16,low);y<=Math.min(section*16+15,high);y++)
                for (int z=z0;z<z0+16;z++) for (int x=x0;x<x0+16;x++) {
                    int dx=x-origin.getX(),dy=y-origin.getY(),dz=z-origin.getZ();
                    int dist=dx*dx+dy*dy+dz*dz;
                    if (dist>=best) continue;
                    var seam=mineral(chunk.getBlockState(cursor.set(x,y,z)));
                    if (seam==null || !seam.active(chunk.getLevel().dimension(),stage)) continue;
                    best=dist;
                    found=new Signal(seam,Direction.getNearest(dx,dy,dz));
                }
        }
        return found;
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level,Player user,InteractionHand hand) {
        var item=user.getItemInHand(hand);
        if (user.isSpectator() || user.getCooldowns().isOnCooldown(this)) return InteractionResultHolder.fail(item);
        if (user instanceof ServerPlayer player) {
            var pos=player.blockPosition();
            var chunk=player.serverLevel().getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            if (chunk==null) return InteractionResultHolder.fail(item);
            player.getCooldowns().addCooldown(this,100);
            var hit=sample(chunk,pos,WorldPressure.generationStage(player.serverLevel()));
            player.displayClientMessage(hit==null ? text("quiet") :
                    text("signal",hit.ore.block().getName(),text(hit.heading.getName())).copy().withStyle(ChatFormatting.AQUA),true);
        }
        return InteractionResultHolder.sidedSuccess(item,level.isClientSide);
    }

    private static Component text(String key,Object... args) {
        return Component.translatable("prospecting."+MOD_ID+"."+key,args);
    }

    @Override public void appendHoverText(ItemStack stack,TooltipContext context,List<Component> lines,TooltipFlag flag) {
        lines.add(text("use",Component.keybind("key.use")).copy().withStyle(ChatFormatting.GRAY));
        lines.add(text("border").copy().withStyle(ChatFormatting.DARK_GRAY));
    }
}
