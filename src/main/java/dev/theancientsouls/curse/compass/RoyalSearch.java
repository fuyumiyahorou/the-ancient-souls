package dev.theancientsouls.curse.compass;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.curse.tomb.CursedTombs;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

/** One cell or one completed metadata probe per step. No chunk futures, terrain requests or blocking joins. */
final class RoyalSearch {
    static final ResourceLocation ID=ResourceLocation.fromNamespaceAndPath(MOD_ID,"royal_crypt");
    static final int MAX_RING=16;
    private static final List<String> START=List.of("structures","starts",ID.toString());

    interface Sites {
        int spacing();
        ChunkPos placement(int x,int z);
        @Nullable BlockPos candidate(ChunkPos pos);
        boolean unavailable(BlockPos target);
        CompletableFuture<Boolean> present(BlockPos target);
    }

    record Nether(ServerLevel level,RandomSpreadStructurePlacement spread) implements Sites {
        @Nullable static Nether of(ServerLevel level) {
            if (level.dimension()!=Level.NETHER) return null;
            var set=level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).get(ID);
            return set!=null && set.placement() instanceof RandomSpreadStructurePlacement p ? new Nether(level,p) : null;
        }

        public int spacing() { return spread.spacing(); }
        public ChunkPos placement(int x,int z) {
            return spread.getPotentialStructureChunk(level.getSeed(),x*spacing(),z*spacing());
        }

        @Nullable public BlockPos candidate(ChunkPos pos) {
            var p=CursedTombs.royalCandidate(level,pos);
            return p!=null && level.getWorldBorder().isWithinBounds(p) ? p : null;
        }

        public boolean unavailable(BlockPos target) {
            if (CursedTombs.cleared(level,target) || !level.getWorldBorder().isWithinBounds(target)) return true;
            var pos=new ChunkPos(target);
            // A newly loaded centre must have the actual crypt marker, even if its noise once looked viable.
            return level.getChunkSource().getChunkNow(pos.x,pos.z)!=null && !target.equals(candidate(pos));
        }

        public CompletableFuture<Boolean> present(BlockPos target) {
            var pos=new ChunkPos(target);
            var source=level.getChunkSource();
            if (source.getChunkNow(pos.x,pos.z)!=null) return CompletableFuture.completedFuture(!unavailable(target));
            boolean fresh=level.getServer().getWorldData().worldGenOptions().generateStructures();
            var fields=selector();
            return source.chunkScanner().scanChunk(pos,fields)
                    .handle((ignored,error)->error==null && stored(fields.getResult(),pos,fresh));
        }
    }

    static CollectFields selector() {
        return new CollectFields(new FieldSelector(START,StringTag.TYPE,"id"),
                new FieldSelector(START,IntTag.TYPE,"ChunkX"),new FieldSelector(START,IntTag.TYPE,"ChunkZ"));
    }

    // An absent chunk may still generate. A saved region without this structure must never be advertised.
    static boolean stored(@Nullable Tag root,ChunkPos pos,boolean allowGeneration) {
        if (root==null) return allowGeneration;
        if (!(root instanceof CompoundTag chunk)) return false;
        var record=chunk.getCompound("structures").getCompound("starts").getCompound(ID.toString());
        return ID.toString().equals(record.getString("id")) && record.contains("ChunkX",Tag.TAG_INT)
                && record.contains("ChunkZ",Tag.TAG_INT) && record.getInt("ChunkX")==pos.x && record.getInt("ChunkZ")==pos.z;
    }

    final Sites sites;
    private final BlockPos origin;
    private final int x,z;
    private int ring,offset;
    private double distance=Double.MAX_VALUE;
    private BlockPos previous,probe,best;
    private CompletableFuture<Boolean> check;
    boolean done,redirected;
    BlockPos result;

    RoyalSearch(Sites sites,BlockPos origin,@Nullable BlockPos previous) {
        this.sites=sites;
        this.origin=origin.immutable();
        x=Math.floorDiv(origin.getX()>>4,sites.spacing());
        z=Math.floorDiv(origin.getZ()>>4,sites.spacing());
        this.previous=previous;
    }

    private ChunkPos next() {
        if (ring==0) {
            ring=1;
            return sites.placement(x,z);
        }
        int length=ring*2;
        int edge=offset/length,delta=offset%length-ring;
        int i=switch(edge) { case 0 -> delta; case 1 -> ring; case 2 -> -delta; default -> -ring; };
        int j=switch(edge) { case 0 -> -ring; case 1 -> delta; case 2 -> ring; default -> -delta; };
        if (++offset==4*length) { offset=0; ring++; }
        return sites.placement(x+i,z+j);
    }

    void step() {
        if (done) return;
        if (check!=null) {
            if (!check.isDone()) return;
            boolean valid=!check.isCompletedExceptionally() && check.getNow(false) && !sites.unavailable(probe);
            check=null;
            if (previous!=null) {
                if (valid) { result=probe; done=true; return; }
                previous=null;
                redirected=true;
            } else if (valid) {
                best=probe;
                distance=distance(probe);
            }
            return;
        }
        if (previous!=null) {
            if (sites.unavailable(previous) || !previous.equals(sites.candidate(new ChunkPos(previous)))) {
                previous=null;
                redirected=true;
                return;
            }
            probe=previous;
            check=sites.present(probe);
            return;
        }
        if (offset==0 && best!=null && sites.unavailable(best)) {
            best=null;
            distance=Double.MAX_VALUE;
        }
        double beyond=(ring-1)*16.0*sites.spacing();
        if (ring>MAX_RING || (offset==0 && best!=null && beyond*beyond>=distance)) {
            result=best;
            done=true;
            return;
        }
        var candidate=sites.candidate(next());
        if (candidate==null || distance(candidate)>=distance || sites.unavailable(candidate)) return;
        probe=candidate;
        check=sites.present(probe);
    }

    private double distance(BlockPos p) {
        double dx=(double)p.getX()-origin.getX(),dz=(double)p.getZ()-origin.getZ();
        return dx*dx+dz*dz;
    }
}
