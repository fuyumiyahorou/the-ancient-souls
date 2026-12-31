package dev.theancientsouls.abyss.city;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.abyss.city.Chronicles.text;

/** Optional workshop puzzle. No dependency on gate state, combat, advancement or a live warden. */
@EventBusSubscriber(modid=MOD_ID)
public final class ArchivePuzzle extends SavedData {
    private static final Factory<ArchivePuzzle> FACTORY=new Factory<>(ArchivePuzzle::new,ArchivePuzzle::load);
    private final Set<Long> solved=new HashSet<>();
    private final Map<UUID,Attempt> attempts=new HashMap<>();
    private final Map<Long,Answer> answers=new HashMap<>();
    private static final Map<ServerPlayer,BlockPos> GUIDED=new WeakHashMap<>();

    enum Result { WAIT, KNOCK, LISTEN, WRONG, NEXT, SOLVED, EMPTY }
    private record Attempt(long city,int count,long tick) {}
    private record Answer(BlockPos wall,long start,@Nullable UUID warden) {}

    static ArchivePuzzle get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY,MOD_ID+"_archive_puzzles");
    }

    static ArchivePuzzle load(CompoundTag tag,HolderLookup.Provider access) {
        var puzzle=new ArchivePuzzle();
        for (long key:tag.getLongArray("Solved")) puzzle.solved.add(key);
        return puzzle;
    }

    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider access) {
        tag.putLongArray("Solved",solved.stream().mapToLong(Long::longValue).toArray());
        return tag;
    }

    Result press(ArchiveSite site,UUID player,long time,int symbol) {
        long key=site.anchor().asLong();
        if (solved.contains(key)) return Result.EMPTY;
        var attempt=attempts.get(player);
        if (attempt==null || attempt.city!=key || time<attempt.tick
                || time-attempt.tick>(attempt.count<3?60:1200)) attempt=new Attempt(key,0,time);
        else if (time-attempt.tick<5) return Result.WAIT;
        int count=attempt.count;
        if (symbol<0) {
            if (count>=3) count=0;
            attempts.put(player,new Attempt(key,count+1,time));
            return count==2?Result.LISTEN:Result.KNOCK;
        }
        if (count<3 || Chronicles.symbol(site,count-3)!=symbol) {
            attempts.remove(player);
            return Result.WRONG;
        }
        if (count<5) {
            attempts.put(player,new Attempt(key,count+1,time));
            return Result.NEXT;
        }
        attempts.remove(player);
        solved.add(key);
        setDirty();
        return Result.SOLVED;
    }

    @Nullable private static ArchiveSite site(ServerLevel level,BlockPos at) {
        var chunk=level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4);
        return chunk==null?null:ArchiveSite.read(chunk.getExistingDataOrNull(AncientCities.SITE.get()));
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void click(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer || p.isSpectator() || !p.isAlive()
                || p.level().dimension()!=Level.OVERWORLD || !p.isShiftKeyDown() || !event.getItemStack().isEmpty()
                || event.getHand()!=InteractionHand.MAIN_HAND || !p.canInteractWithBlock(event.getPos(),0)) return;
        var level=p.serverLevel();
        var pos=event.getPos();
        var site=site(level,pos);
        if (site==null) return;
        var state=level.getBlockState(pos);
        int symbol=-2;
        if (pos.equals(site.anvil()) && state.is(BlockTags.ANVIL)) symbol=-1;
        for (int i=0;i<3;i++) if (pos.equals(site.rune(i)) && state.is(ArchivePlan.rune(i))) symbol=i;
        if (symbol==-2) return;
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
        var puzzle=get(level);
        long now=level.getGameTime();
        var result=puzzle.press(site,p.getUUID(),now,symbol);
        if (result==Result.WAIT) return;
        if (result!=Result.EMPTY) {
            level.playSound(null,pos,symbol<0?SoundEvents.ANVIL_LAND:SoundEvents.AMETHYST_BLOCK_CHIME,
                    SoundSource.BLOCKS,.55f,symbol<0?1.1f:.65f+symbol*.25f);
            // Let real sensors and wardens handle this sound. Never force a spawn, target or state change.
            level.gameEvent(GameEvent.BLOCK_CHANGE,pos,GameEvent.Context.of(p,state));
        }
        if (result==Result.LISTEN) {
            puzzle.answers.putIfAbsent(site.anchor().asLong(),new Answer(site.anvil(),now,null));
            p.sendSystemMessage(Chronicles.order(site));
            return;
        }
        if (result==Result.SOLVED) {
            var prize=new ItemStack(Items.ECHO_SHARD,2);
            if (!p.addItem(prize)) p.drop(prize,false);
        }
        p.displayClientMessage(text("puzzle."+result.name().toLowerCase(java.util.Locale.ROOT)),true);
    }

    private static boolean reply(ServerLevel level,Map.Entry<Long,Answer> entry,long now) {
        var answer=entry.getValue();
        long elapsed=now-answer.start;
        if (elapsed<0 || elapsed>160 || !level.isLoaded(answer.wall)) return true;
        if (elapsed<8) return false;
        Warden speaker;
        if (answer.warden==null) {
            var listeners=level.getEntitiesOfClass(Warden.class,new AABB(answer.wall).inflate(7),
                    w->w.isAlive() && !w.isNoAi() && !w.isSilent());
            if (listeners.isEmpty()) return false;
            speaker=listeners.getFirst();
            entry.setValue(new Answer(answer.wall,now,speaker.getUUID()));
        } else {
            if (!(level.getEntity(answer.warden) instanceof Warden w) || !w.isAlive() || w.isSilent()
                    || !answer.wall.closerToCenterThan(w.position(),10)) return true;
            speaker=w;
        }
        speaker.swing(InteractionHand.MAIN_HAND);
        level.playSound(null,speaker.blockPosition(),SoundEvents.ANVIL_HIT,SoundSource.HOSTILE,.85f,.72f);
        return answer.warden!=null;
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        int tick=event.getServer().getTickCount();
        if ((tick&3)!=0 || event.getServer().getPlayerCount()==0) return;
        var level=event.getServer().overworld();
        long now=level.getGameTime();
        var puzzle=get(level);
        puzzle.answers.entrySet().removeIf(entry->reply(level,entry,now));
        if (tick%40!=0) return;
        puzzle.attempts.values().removeIf(attempt->now-attempt.tick>1200);
        for (var player:level.players()) {
            if (player.getY()>0 || player.isSpectator() || player instanceof FakePlayer) continue;
            var site=site(level,player.blockPosition());
            if (site==null || !site.bounds().isInside(player.blockPosition())
                    || site.anchor().equals(GUIDED.get(player))) continue;
            GUIDED.put(player,site.anchor());
            var pos=site.entrance();
            player.displayClientMessage(text("entrance",pos.getX(),pos.getY(),pos.getZ()),true);
        }
    }
}
