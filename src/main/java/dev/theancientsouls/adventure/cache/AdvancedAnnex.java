package dev.theancientsouls.adventure.cache;

import dev.theancientsouls.expedition.WorldPressure;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class AdvancedAnnex {
    private static final DeferredRegister<StructurePieceType> PIECES=DeferredRegister.create(Registries.STRUCTURE_PIECE,MOD_ID);
    static final Supplier<StructurePieceType> PIECE=PIECES.register("advanced_annex",()->AnnexPiece::new);
    private static final ConcurrentHashMap<RandomState,ServerLevel> LEVELS=new ConcurrentHashMap<>();

    private AdvancedAnnex() {}
    public static void register(IEventBus bus) { PIECES.register(bus); }

    @SubscribeEvent public static void load(LevelEvent.Load e) {
        if (e.getLevel() instanceof ServerLevel level && (level.dimension()==Level.OVERWORLD || level.dimension()==Level.NETHER))
            LEVELS.put(level.getChunkSource().randomState(),level);
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload e) {
        if (e.getLevel() instanceof ServerLevel level) LEVELS.remove(level.getChunkSource().randomState(),level);
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent e) {
        LEVELS.values().removeIf(level->level.getServer()==e.getServer());
    }

    static @Nullable AnnexKind kind(ResourceLocation id) {
        if (id==null || !id.getNamespace().equals("minecraft")) return null;
        return switch(id.getPath()) {
            case "village_desert","village_plains","village_savanna","village_snowy","village_taiga" -> AnnexKind.GUILD;
            case "buried_treasure","shipwreck_beached" -> AnnexKind.QUAY;
            case "shipwreck" -> AnnexKind.HULK;
            case "ocean_ruin_cold","ocean_ruin_warm" -> AnnexKind.DIVE;
            case "monument" -> AnnexKind.TIDE;
            case "igloo" -> AnnexKind.ICE;
            case "swamp_hut" -> AnnexKind.COVEN;
            case "desert_pyramid" -> AnnexKind.SUN;
            case "jungle_pyramid" -> AnnexKind.VINE;
            case "trail_ruins" -> AnnexKind.DIG;
            case "trial_chambers" -> AnnexKind.DRILL;
            case "mineshaft","mineshaft_mesa" -> AnnexKind.MINE;
            case "pillager_outpost" -> AnnexKind.YARD;
            case "mansion" -> AnnexKind.LODGE;
            case "ruined_portal","ruined_portal_desert","ruined_portal_jungle","ruined_portal_mountain",
                    "ruined_portal_swamp" -> AnnexKind.RIFT;
            case "ruined_portal_ocean" -> AnnexKind.DROWNED_RIFT;
            case "ruined_portal_nether" -> AnnexKind.ASH;
            case "bastion_remnant" -> AnnexKind.MINT;
            case "nether_fossil" -> AnnexKind.BONES;
            default -> null;
        };
    }

    static long roll(long world,ChunkPos pos,ResourceLocation id) {
        return RandomSupport.mixStafford13(world^pos.toLong()^id.getPath().hashCode()*0x76616e696c6c614cL);
    }

    public static StructureStart extend(RegistryAccess access,ChunkGenerator generator,RandomState state,
            long seed,LevelHeightAccessor heights,StructureStart start) {
        var level=LEVELS.get(state);
        if (level==null) return start;
        int stage=WorldPressure.generationStage(level);
        if (stage<1) return start;
        var id=access.registryOrThrow(Registries.STRUCTURE).getKey(start.getStructure());
        var kind=kind(id);
        if (kind==null || kind.nether()!=(level.dimension()==Level.NETHER)) return start;
        var origin=start.getChunkPos();
        long layout=roll(seed,origin,id);
        if (Math.floorMod(layout,3)!=0) return start;
        var pieces=start.getPieces();
        if (pieces.stream().anyMatch(p->p instanceof AnnexPiece)) return start;
        var root=pieces.getFirst().getBoundingBox();
        // Adjacent chunk, not the template footprint. Keep the whole garden in one new chunk.
        // Walk rings of candidate chunks, never generating terrain, loading chunks or touching the vanilla RNG.
        for (int radius=1;radius<=6;radius++) {
            int edge=radius*2, sides=edge*4;
            for (int i=0;i<sides;i++) {
                int index=Math.floorMod((int)(layout>>>20)+i,sides);
                int step=index%edge-radius;
                int dx=switch(index/edge) { case 0 -> step; case 1 -> radius; case 2 -> -step; default -> -radius; };
                int dz=switch(index/edge) { case 0 -> -radius; case 1 -> step; case 2 -> radius; default -> -step; };
                var chunk=new ChunkPos(origin.x+dx,origin.z+dz);
                int x=chunk.getMiddleBlockX(),z=chunk.getMiddleBlockZ();
                if (pieces.stream().anyMatch(p->p.getBoundingBox().intersects(x-10,z-10,x+10,z+10))) continue;
                int y=kind.nether()?root.minY()+1:generator.getBaseHeight(x,z,Heightmap.Types.OCEAN_FLOOR_WG,heights,state);
                if (kind.nether()) {
                    // Pick an open ledge of the same cavern instead of cutting a room into a wall.
                    var column=generator.getBaseColumn(x,z,heights,state);
                    int ceiling=Math.min(heights.getMaxBuildHeight(),generator.getMinY()+generator.getGenDepth());
                    boolean found=false;
                    for (int d=0;d<=32;d++) {
                        int floor=y+((d&1)==0 ? d/2 : -(d+1)/2);
                        if (floor+5>=ceiling || floor-4<generator.getMinY()) continue;
                        if (!column.getBlock(floor-1).isSolid() || !column.getBlock(floor).isAir()
                                || !column.getBlock(floor+5).isAir()) continue;
                        y=floor;
                        found=true;
                        break;
                    }
                    if (!found) return start;
                }
                boolean wet=kind.wet();
                if (!kind.nether() && y<generator.getSeaLevel()) {
                    if (kind==AnnexKind.QUAY) wet=true;
                    else if (kind==AnnexKind.COVEN && y>=generator.getSeaLevel()-3) y=generator.getSeaLevel()+1;
                    else if (!wet) return start;
                }
                if (wet && y+5>=generator.getSeaLevel()) return start;
                // Woodland mansion's afterPlace uses the minimum Y of the whole start for its foundations.
                if (kind==AnnexKind.LODGE) y=Math.max(y,pieces.stream().mapToInt(p->p.getBoundingBox().minY()).min().orElse(y)+3);
                if (y-3<=heights.getMinBuildHeight() || y+7>=heights.getMaxBuildHeight()) return start;
                var annex=new AnnexPiece(new BlockPos(x,y,z),kind,layout,stage,wet);
                var result=new ArrayList<>(pieces);
                result.add(annex);
                return new StructureStart(start.getStructure(),origin,start.getReferences(),new PiecesContainer(result));
            }
        }
        return start;
    }

    public static PiecesContainer restoreMonument(PiecesContainer saved,PiecesContainer rebuilt) {
        if (rebuilt.isEmpty() || rebuilt.pieces().stream().anyMatch(p->p instanceof AnnexPiece)) return rebuilt;
        for (var p:saved.pieces()) if (p instanceof AnnexPiece annex && annex.kind==AnnexKind.TIDE) {
            var pieces=new ArrayList<>(rebuilt.pieces());
            pieces.add(p);
            return new PiecesContainer(pieces);
        }
        return rebuilt;
    }
}
