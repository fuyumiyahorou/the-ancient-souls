package dev.theancientsouls.curse.tomb;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Only ordinary crypts with a generated central slice enter the explorer chart index. */
@EventBusSubscriber(modid=MOD_ID)
public final class CryptAtlas extends SavedData {
    private static final Factory<CryptAtlas> FACTORY=new Factory<>(CryptAtlas::new,CryptAtlas::load);
    private final Map<Long,Map<Long,CryptSite>> regions=new HashMap<>();

    static CryptAtlas get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY,MOD_ID+"_crypt_atlas");
    }

    @SubscribeEvent public static void loaded(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || level.dimension()!=Level.OVERWORLD || !(event.getChunk() instanceof LevelChunk chunk)) return;
        var site=CryptSite.read(chunk.getExistingDataOrNull(CursedTombs.SITE.get()));
        if (site!=null && !site.royal() && new ChunkPos(site.center()).equals(chunk.getPos())) get(level).add(site);
    }

    void add(CryptSite site) {
        if (site.royal()) return;
        var pos=site.entrance();
        var region=regions.computeIfAbsent(ChunkPos.asLong(pos.getX()>>9,pos.getZ()>>9),k->new HashMap<>());
        if (!site.equals(region.put(ChunkPos.asLong(site.center()),site))) setDirty();
    }

    CryptSite find(ServerLevel level,BlockPos origin,int preferred) {
        var ledger=CryptClaims.get(level);
        CryptSite best=null;
        long score=Long.MAX_VALUE;
        for (int x=-8;x<=8;x++) for (int z=-8;z<=8;z++) {
            var region=regions.get(ChunkPos.asLong((origin.getX()>>9)+x,(origin.getZ()>>9)+z));
            if (region==null) continue;
            for (var site:region.values()) {
                var entrance=site.entrance();
                long dx=entrance.getX()-origin.getX(),dz=entrance.getZ()-origin.getZ();
                long distance=dx*dx+dz*dz;
                if (distance>4096L*4096 || !level.getWorldBorder().isWithinBounds(entrance)
                        || ledger.cleared(CursedTombs.key(site.center()))) continue;
                if (site.kind()!=preferred) distance+=4096L*4096+1;
                if (distance<score) { best=site; score=distance; }
            }
        }
        return best;
    }

    static CryptAtlas load(CompoundTag tag,HolderLookup.Provider access) {
        var atlas=new CryptAtlas();
        for (var entry:tag.getList("Tombs",Tag.TAG_COMPOUND)) {
            var site=CryptSite.read((CompoundTag)entry);
            if (site!=null) atlas.add(site);
        }
        atlas.setDirty(false);
        return atlas;
    }

    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider access) {
        var list=new ListTag();
        for (var region:regions.values()) for (var site:region.values()) list.add(site.write(new CompoundTag()));
        tag.put("Tombs",list);
        return tag;
    }
}
