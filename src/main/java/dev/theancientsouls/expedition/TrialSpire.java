package dev.theancientsouls.expedition;

import java.util.Set;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.level.block.Blocks.*;

/** A single-chunk feature. Its frozen version and independent floor claims travel with that chunk. */
public final class TrialSpire extends Feature<NoneFeatureConfiguration> {
    public static final int FLOORS=8;
    static final int HEIGHT=43;
    private static final DeferredRegister<Feature<?>> FEATURES=DeferredRegister.create(Registries.FEATURE,MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA=DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,MOD_ID);
    static final Supplier<AttachmentType<CompoundTag>> SITE=DATA.register("trial_spire",
            ()->AttachmentType.builder(()->new CompoundTag()).serialize(CompoundTag.CODEC).build());
    private static final Set<Block> GROUND=Set.of(GRASS_BLOCK,DIRT,COARSE_DIRT,PODZOL,ROOTED_DIRT,STONE,
            GRAVEL,SAND,RED_SAND,SANDSTONE,SNOW_BLOCK,ANDESITE,GRANITE,DIORITE,TERRACOTTA,
            RED_SANDSTONE,CALCITE,MYCELIUM,CLAY);
    private static final Set<Block> COVER=Set.of(SHORT_GRASS,TALL_GRASS,FERN,LARGE_FERN,SNOW,DEAD_BUSH);

    private TrialSpire() { super(NoneFeatureConfiguration.CODEC); }

    public static void register(IEventBus bus) {
        FEATURES.register("trial_spire",TrialSpire::new);
        FEATURES.register(bus);
        DATA.register(bus);
    }

    public static boolean candidate(long seed,int cx,int cz) {
        long x=cx*16L+8,z=cz*16L+8;
        if (x*x+z*z<256L*256L) return false;
        // One candidate in 25 chunks, leaving a one-chunk margin on every side.
        long cell=Math.floorDiv(cx,5)*341873128712L+Math.floorDiv(cz,5)*132897987541L;
        long bits=RandomSupport.mixStafford13(seed+cell+0x53504952454CL);
        return Math.floorMod(cx,5)==1+(bits>>>32)%3 && Math.floorMod(cz,5)==1+(bits&0xffffffffL)%3;
    }

    @Nullable
    static CompoundTag record(ChunkAccess chunk) { return chunk.getExistingDataOrNull(SITE.get()); }

    public static int stage(ChunkAccess chunk) {
        var data=record(chunk);
        return data==null ? 0 : data.getInt("Stage");
    }

    @Nullable
    public static BlockPos center(ChunkAccess chunk) {
        var data=record(chunk);
        return data==null ? null : chunk.getPos().getBlockAt(8,data.getInt("Y"),8);
    }

    public static boolean cleared(ChunkAccess chunk,int floor) {
        var data=record(chunk);
        return data!=null && floor>=0 && floor<floors(data) && (mask(data)&(1<<floor))!=0;
    }

    public static int floors(ChunkAccess chunk) {
        var data=record(chunk);
        return data==null ? 0 : floors(data);
    }

    static int floors(CompoundTag data) {
        return data.getInt("Floors")==FLOORS ? FLOORS : 4;
    }

    static int mask(CompoundTag data) {
        int gates=data.getInt("Gates");
        int count=floors(data), full=(1<<count)-1;
        if (gates<0 || gates>count) return full;
        return ((1<<gates)-1) | (data.getInt("Cleared")&full);
    }

    public static boolean isLord(LivingEntity entity) { return SpireBattle.isLord(entity); }

    static boolean fresh(ChunkAccess chunk) {
        return !chunk.isUpgrading() && chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                && !chunk.hasAnyStructureReferences() && chunk.getAllStarts().values().stream().noneMatch(start->start.isValid())
                && record(chunk)==null;
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        if (!(context.level() instanceof WorldGenRegion region) || region.getLevel().dimension()!=Level.OVERWORLD) return false;
        var pos=region.getCenter();
        if (!pos.equals(new net.minecraft.world.level.ChunkPos(context.origin())) || !candidate(region.getSeed(),pos.x,pos.z))
            return false;
        int stage=WorldPressure.generationStage(region.getLevel());
        if (stage<1 || !fresh(region.getChunk(pos.x,pos.z))) return false;
        int y=region.getHeight(Heightmap.Types.WORLD_SURFACE_WG,pos.getMiddleBlockX(),pos.getMiddleBlockZ())-1;
        return y>=region.getSeaLevel()-2 && build(region,pos.getBlockAt(8,y,8),stage);
    }

    /** Validate every foundation column and the complete air envelope before the first write. */
    static boolean build(WorldGenLevel world,BlockPos origin,int stage) {
        if (stage<1 || stage>5 || (origin.getX()&15)!=8 || (origin.getZ()&15)!=8) return false;
        var low=origin.offset(-6,-9,-6);
        var high=origin.offset(6,HEIGHT+8,6);
        if (world.isOutsideBuildHeight(low) || world.isOutsideBuildHeight(high) || !world.ensureCanWrite(low)
                || !world.ensureCanWrite(high) || !world.getWorldBorder().isWithinBounds(low)
                || !world.getWorldBorder().isWithinBounds(high)) return false;
        var chunk=world.getChunk(origin);
        if (record(chunk)!=null) return false;
        int min=9,max=-9;
        var cursor=new BlockPos.MutableBlockPos();
        for (int x=-6;x<=6;x++) for (int z=-6;z<=6;z++) {
            int y=HEIGHT+8;
            while (y>=-8) {
                var state=world.getBlockState(cursor.setWithOffset(origin,x,y,z));
                if (!state.isAir() && !COVER.contains(state.getBlock())) break;
                y--;
            }
            if (y< -8 || y>8 || !GROUND.contains(world.getBlockState(cursor).getBlock())
                    || !GROUND.contains(world.getBlockState(cursor.below()).getBlock())) return false;
            min=Math.min(min,y);
            max=Math.max(max,y);
            if (max-min>8) return false;
        }
        var base=origin.above(max);
        long layout=RandomSupport.mixStafford13(world.getSeed()^base.asLong());
        int workshop=1+(int)(layout&1L);
        new SpireMasonry(world,base).build(workshop,stage,layout);
        var state=new CompoundTag();
        state.putInt("Floors",FLOORS);
        state.putInt("Stage",Math.min(stage,3));
        state.putInt("RewardStage",stage);
        state.putInt("Workshop",workshop);
        state.putInt("Y",base.getY());
        chunk.setData(SITE.get(),state);
        return true;
    }
}
