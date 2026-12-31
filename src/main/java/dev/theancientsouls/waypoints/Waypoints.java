package dev.theancientsouls.waypoints;

import dev.theancientsouls.adventure.cache.CachePlacement;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.landmarks.RoadsideSites;
import dev.theancientsouls.world.AetherCavern;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.level.block.Blocks.*;

/** All sites fit within their own freshly decorated chunk, including buried rooms. */
public final class Waypoints extends Feature<NoneFeatureConfiguration> {
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE,MOD_ID);
    static final String MARK = MOD_ID+":waypoint";
    static final String ANCHOR = MOD_ID+":waypoint_anchor";
    static final String COMPACT = MOD_ID+":waypoint_compact";
    static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final String PREFIX = "chests/waypoints/";

    private Waypoints() { super(NoneFeatureConfiguration.CODEC); }

    public static void register(IEventBus bus) {
        FEATURES.register("waypoints",Waypoints::new);
        FEATURES.register(bus);
    }

    enum Kind {
        PAVILION(3,5), RAFT(3,6), PRESS(3,5), LOOM(3,5), KILN(3,6), SMOKEHOUSE(3,6), WINDMILL(4,10), SPRING(3,5),
        CELLAR(4,4,6,EntityType.ZOMBIE), REDOUBT(4,7,0,EntityType.PILLAGER), SIPHON(4,6,7,EntityType.SKELETON),
        FUNGUS(3,5), RELIQUARY(3,6,0,EntityType.SKELETON), SLAG_RUN(4,5,0,EntityType.MAGMA_CUBE),
        BELLOWS(4,7,0,EntityType.BLAZE), ORCHARD(3,6), ORRERY(4,8),
        SPIRE(4,9,0,EntityType.ENDERMITE), FRACTURE(4,8,0,EntityType.SHULKER);

        static final Kind[] ALL = values();
        final int radius, height, depth;
        final EntityType<? extends Mob> guard;
        final String id;
        final ResourceKey<LootTable> loot;

        Kind(int radius,int height) { this(radius,height,0,null); }
        Kind(int radius,int height,int depth,EntityType<? extends Mob> guard) {
            this.radius=radius;
            this.height=height;
            this.depth=depth;
            this.guard=guard;
            id=name().toLowerCase(Locale.ROOT);
            loot=ResourceKey.create(Registries.LOOT_TABLE,ResourceLocation.fromNamespaceAndPath(MOD_ID,PREFIX+id));
        }

        static Kind from(String id) {
            for (var kind:ALL) if (kind.id.equals(id)) return kind;
            return null;
        }
    }

    public static boolean challenge(String path) {
        var kind=Kind.from(path.startsWith(PREFIX) ? path.substring(PREFIX.length()) : path);
        return kind!=null && kind.guard!=null;
    }

    static Component text(String key,Object... args) {
        return Component.translatable("waypoint."+MOD_ID+"."+key,args);
    }

    // Chart lookup includes historical sites. New overworld generation also checks shared spacing.
    static boolean candidate(long seed,ResourceKey<Level> dim,int cx,int cz) {
        if (dim==Level.OVERWORLD)
            return RoadsideSites.legacyWaypoint(seed,cx,cz) || RoadsideSites.courtyard(seed,cx,cz);
        int width=4;
        long bits=RandomSupport.mixStafford13(seed ^ ChunkPos.asLong(Math.floorDiv(cx,width),Math.floorDiv(cz,width))
                ^ 0x4b5335859ff525adL);
        if (Math.floorMod(cx,width)!=(bits&65535)%(width-1)
                || Math.floorMod(cz,width)!=((bits>>>16)&65535)%(width-1)) return false;
        if (dim==Level.END) {
            long x=cx*16L+8,z=cz*16L+8;
            return x*x+z*z>=1050L*1050L && !AetherCavern.candidate(seed,cx,cz);
        }
        return dim==Level.NETHER;
    }

    static Kind choose(ResourceKey<Level> dim,Holder<Biome> biome,int stage,int slot) {
        if (dim==Level.END) {
            if (stage>=4 && slot%4==0) return Kind.FRACTURE;
            if (stage>=3 && slot%3==1) return Kind.SPIRE;
            return slot%2==0 || biome.is(Biomes.END_BARRENS) ? Kind.ORRERY : Kind.ORCHARD;
        }
        if (dim==Level.NETHER) {
            if (stage>=3 && slot%4==0) return Kind.BELLOWS;
            if (biome.is(Biomes.SOUL_SAND_VALLEY) || slot%4==1) return Kind.RELIQUARY;
            if (stage>=2 && (biome.is(Biomes.BASALT_DELTAS) || slot%4==2)) return Kind.SLAG_RUN;
            return Kind.FUNGUS;
        }
        if (dim!=Level.OVERWORLD || biome.is(Biomes.DEEP_DARK) || biome.is(Biomes.MUSHROOM_FIELDS)) return null;
        if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER)) return slot%2==0 ? Kind.RAFT : null;
        if (slot==0 || slot==6) return Kind.CELLAR;
        if (stage>=1 && (slot==1 || slot==7)) return Kind.REDOUBT;
        if (stage>=2 && slot==2) return Kind.SIPHON;
        if (slot==3 || slot==9) return Kind.SPRING;
        if (slot==4 || slot==10) return Kind.LOOM;
        if (slot==5) return Kind.PAVILION;
        if (biome.is(BiomeTags.IS_MOUNTAIN) || biome.is(BiomeTags.IS_HILL)) return Kind.WINDMILL;
        if (biome.value().getBaseTemperature()<.3F) return Kind.SMOKEHOUSE;
        if (biome.is(Biomes.DESERT) || biome.is(BiomeTags.IS_BADLANDS)) return Kind.KILN;
        if (biome.is(BiomeTags.IS_FOREST) || biome.is(BiomeTags.IS_TAIGA) || biome.is(BiomeTags.IS_JUNGLE))
            return Kind.PRESS;
        return slot%2==0 ? Kind.WINDMILL : Kind.PAVILION;
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        if (!(context.level() instanceof WorldGenRegion world)) return false;
        var owner=world.getCenter();
        var dim=world.getLevel().dimension();
        long seed=world.getSeed();
        if (context.origin().getX()>>4!=owner.x || context.origin().getZ()>>4!=owner.z
                || !candidate(seed,dim,owner.x,owner.z)) return false;
        if (dim==Level.OVERWORLD && (RoadsideSites.courtyard(seed,owner.x,owner.z)
                || !RoadsideSites.waypoint(seed,owner.x,owner.z))) return false;
        return placeSite(world);
    }

    /** Called by WayfarerRuin only after all possible courtyard footprints have failed. */
    public static boolean placeAtCourt(WorldGenRegion world) {
        var owner=world.getCenter();
        return world.getLevel().dimension()==Level.OVERWORLD
                && RoadsideSites.courtyard(world.getSeed(),owner.x,owner.z) && placeSite(world);
    }

    private static boolean placeSite(WorldGenRegion world) {
        var owner=world.getCenter();
        long seed=world.getSeed();
        var dim=world.getLevel().dimension();
        var chunk=world.getChunk(owner.x,owner.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.hasAnyStructureReferences() || !chunk.getBlockEntitiesPos().isEmpty()
                || chunk.getAllStarts().values().stream().anyMatch(start->start.isValid())) return false;
        int stage=WorldPressure.generationStage(world.getLevel());
        int width=dim==Level.OVERWORLD ? 6 : 4;
        int rx=Math.floorDiv(owner.x,width),rz=Math.floorDiv(owner.z,width);
        int slot=Math.floorMod(3L*rx+5L*rz+seed,12);
        int family=Math.floorMod(2L*rx+rz+seed,5);
        int spacing=Math.floorMod(rx+2L*rz+seed,5);
        // Give the full-sized site first choice. Smaller worksites are only used where that plan failed.
        int start=Math.floorMod(RandomSupport.mixStafford13(seed^owner.toLong()),CENTRES.length);
        for (int pass=0;pass<2;pass++) {
            boolean small=pass==1;
            if (small && dim==Level.OVERWORLD && !RoadsideSites.compact(seed,owner.x,owner.z)) break;
            int attempts=0;
            for (int i=0;i<CENTRES.length;i++) {
                var offset=CENTRES[(start+i)%CENTRES.length];
                var column=owner.getBlockAt(offset[0],0,offset[1]);
                if (dim==Level.NETHER) {
                    if (i>=5 || attempts>=10) break;
                    for (int y=105;y>=33 && attempts<10;y--) {
                        var p=column.atY(y);
                        if (!ground(chunk.getBlockState(p),dim) || !chunk.getBlockState(p.above()).isAir()
                                || !chunk.getBlockState(p.above(3)).isAir()) continue;
                        attempts++;
                        var kind=small ? (stage>=2 && family%2==0 ? Kind.RELIQUARY : Kind.FUNGUS)
                                : choose(dim,world.getBiome(p.above()),stage,slot);
                        if (build(world,p,kind,small)) return true;
                        y-=2;
                    }
                    continue;
                }
                int y=world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,column.getX(),column.getZ())-1;
                if (dim==Level.END ? y<26 || y>86 : y<world.getSeaLevel()-1) continue;
                var p=column.atY(y);
                for (int j=0;j<2 && cover(chunk.getBlockState(p));j++) p=p.below();
                var top=chunk.getBlockState(p);
                if (!small && dim==Level.OVERWORLD && top.is(WATER) && p.getY()==world.getSeaLevel()-1) {
                    if (family==0 && choose(dim,world.getBiome(p),stage,0)==Kind.RAFT
                            && build(world,p.above(),Kind.RAFT)) return true;
                    continue;
                }
                if (!ground(top,dim)) continue;
                var biome=world.getBiome(p.above());
                var kind=choose(dim,biome,stage,slot);
                if (kind==null || kind==Kind.RAFT) continue;
                if (small) {
                    if (dim==Level.END) kind=stage>=3 && family%2==0 ? Kind.SPIRE : Kind.ORCHARD;
                    else if (stage>=1 && (spacing==2 || kind.guard!=null || stage>=3 && family<2))
                        kind=stage>=2 && family%2==1 ? Kind.SIPHON : Kind.REDOUBT;
                    else kind=switch (family) {
                        case 0 -> Kind.PAVILION;
                        case 1 -> Kind.LOOM;
                        case 2 -> Kind.PRESS;
                        case 3 -> Kind.KILN;
                        default -> Kind.SMOKEHOUSE;
                    };
                }
                if (build(world,p,kind,small)) return true;
            }
        }
        return false;
    }

    private static final int[][] CENTRES={{8,8},{5,5},{10,10},{5,10},{10,5},{8,5},{8,10},{5,8},{10,8}};

    private static boolean ground(BlockState s,ResourceKey<Level> dim) {
        if (!s.getFluidState().isEmpty() || s.hasBlockEntity()) return false;
        if (dim==Level.END) return s.is(END_STONE);
        if (dim==Level.NETHER) return s.is(NETHERRACK) || s.is(SOUL_SOIL) || s.is(SOUL_SAND) || s.is(BLACKSTONE)
                || s.is(BASALT) || s.is(CRIMSON_NYLIUM) || s.is(WARPED_NYLIUM);
        return s.is(BlockTags.DIRT) || s.is(STONE) || s.is(ANDESITE) || s.is(SAND) || s.is(GRAVEL)
                || s.is(GRANITE) || s.is(DIORITE) || s.is(SANDSTONE) || s.is(RED_SAND) || s.is(RED_SANDSTONE)
                || s.is(BlockTags.BADLANDS_TERRACOTTA) || s.is(SNOW_BLOCK) || s.is(CLAY) || s.is(TUFF);
    }

    private static boolean cover(BlockState s) {
        return s.getFluidState().isEmpty() && !s.hasBlockEntity() && (s.isAir() || s.is(SNOW) || s.is(SHORT_GRASS)
                || s.is(TALL_GRASS) || s.is(FERN) || s.is(LARGE_FERN) || s.is(DEAD_BUSH) || s.is(BlockTags.FLOWERS)
                || s.is(BlockTags.LEAVES) || s.is(CRIMSON_ROOTS) || s.is(WARPED_ROOTS) || s.is(NETHER_SPROUTS));
    }

    static boolean build(WorldGenLevel world,BlockPos base,Kind kind) {
        return build(world,base,kind,false);
    }

    static boolean build(WorldGenLevel world,BlockPos base,Kind kind,boolean small) {
        var plan=small ? Layouts.compact(kind) : Layouts.plan(kind);
        if (plan==null) return false;
        int r=small ? (kind==Kind.SIPHON ? 2 : 1) : kind.radius;
        var dim=world.getLevel().dimension();
        var low=base.offset(-r,-Math.max(3,kind.depth),-r);
        var high=base.offset(r,kind.height,r);
        if ((base.getX()&15)<r+1 || (base.getZ()&15)<r+1 || (base.getX()&15)>14-r || (base.getZ()&15)>14-r
                || world.isOutsideBuildHeight(low) || world.isOutsideBuildHeight(high)
                || !world.getWorldBorder().isWithinBounds(low) || !world.getWorldBorder().isWithinBounds(high)
                || !world.ensureCanWrite(low) || !world.ensureCanWrite(high)) return false;
        var chunk=world.getChunk(base);
        var cursor=new BlockPos.MutableBlockPos();
        for (int x=-r;x<=r;x++) for (int z=-r;z<=r;z++) {
            int height=plan.height(x,z);
            if (height==0) continue;
            if (small && kind==Kind.SIPHON && !plan.blocks.containsKey(cursor.set(x,0,z))) {
                // The buried perimeter does not excavate through the surface above the chamber.
                for (int y=-kind.depth;y<=-4;y++) {
                    var state=chunk.getBlockState(cursor.setWithOffset(base,x,y,z));
                    if (!ground(state,dim) && !(y>-kind.depth && state.isAir())) return false;
                }
                continue;
            }
            if (kind==Kind.RAFT) {
                // Moor on open source water, never replace a fluid, shore, ice, plant or structure.
                var below=chunk.getBlockState(cursor.setWithOffset(base,x,-1,z));
                if (!below.is(WATER) || !below.getFluidState().isSource()) return false;
                for (int y=0;y<=height;y++)
                    if (!chunk.getBlockState(cursor.setWithOffset(base,x,y,z)).isAir()) return false;
                continue;
            }
            // A solid column more than two blocks above the pad would leave a cut wall or buried roof.
            boolean open=false;
            for (int y=0;y<=height;y++) {
                var state=chunk.getBlockState(cursor.setWithOffset(base,x,y,z));
                if (!open && y<=2 && ground(state,dim)) continue;
                if (!cover(state)) return false;
                open=true;
            }
            if (!open) return false;
            // Never inspect or modify rock below an intact surface footing. Buried vaults must clear
            // their entire actual volume; only natural stone/soil or dry cave air may be excavated.
            if (kind.depth>0) {
                for (int y=-kind.depth;y<0;y++) {
                    var state=chunk.getBlockState(cursor.setWithOffset(base,x,y,z));
                    if (!ground(state,dim) && !(y>-kind.depth && state.isAir())) return false;
                }
            } else if (!ground(chunk.getBlockState(cursor.setWithOffset(base,x,0,z)),dim)) {
                boolean supported=false;
                for (int y=-1;y>=-3;y--) {
                    var state=chunk.getBlockState(cursor.setWithOffset(base,x,y,z));
                    if (ground(state,dim)) { supported=true; break; }
                    if (!cover(state)) return false;
                }
                if (!supported) return false;
            }
        }
        var at=base.offset(plan.cache);
        var harvest=small && dim==Level.OVERWORLD ? Layouts.harvest(kind) : null;
        if (harvest==null) {
            var cache=CachePlacement.create(world,at,Direction.SOUTH);
            if (cache==null) return false;
            cache.applyComponents(DataComponentMap.EMPTY,DataComponentPatch.builder()
                    .set(DataComponents.CUSTOM_NAME,text(kind.id)).build());
            cache.getPersistentData().putString(MARK,kind.id);
            cache.getPersistentData().putLong(ANCHOR,at.asLong());
            if (small) cache.getPersistentData().putBoolean(COMPACT,true);
            cache.setLootTable(kind.loot,CachePlacement.seed(world.getSeed() ^ at.asLong()));
            cache.setChanged();
        } else if (!world.setBlock(at,harvest.defaultBlockState(),FLAGS)) return false;
        var support=dim==Level.NETHER ? BLACKSTONE : dim==Level.END ? END_STONE : COBBLESTONE;
        for (int x=-r;x<=r;x++) for (int z=-r;z<=r;z++) {
            if (!plan.blocks.containsKey(cursor.set(x,0,z))) continue;
            if (kind!=Kind.RAFT && kind.depth==0) {
                for (int y=0;y>=-2;y--) {
                    cursor.setWithOffset(base,x,y,z);
                    if (ground(chunk.getBlockState(cursor),dim)) break;
                    if (y<0) world.setBlock(cursor,support.defaultBlockState(),FLAGS);
                }
            }
            for (int y=plan.height(x,z);y>=1;y--) {
                cursor.setWithOffset(base,x,y,z);
                if (!cursor.equals(at) && !chunk.getBlockState(cursor).isAir())
                    world.setBlock(cursor,AIR.defaultBlockState(),FLAGS);
            }
        }
        plan.blocks.forEach((offset,state)->world.setBlock(base.offset(offset),state,FLAGS));
        return true;
    }
}
