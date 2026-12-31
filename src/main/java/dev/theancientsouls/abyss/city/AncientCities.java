package dev.theancientsouls.abyss.city;

import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.abyss.gate.AbyssGates.Door;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

public final class AncientCities {
    private static final DeferredRegister<StructurePieceType> PIECES=DeferredRegister.create(Registries.STRUCTURE_PIECE,MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA=DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,MOD_ID);
    static final Supplier<StructurePieceType> ARCHIVE=PIECES.register("ancient_archive",()->ArchivePiece::new);
    static final Supplier<AttachmentType<CompoundTag>> SITE=DATA.register("ancient_archive",
            ()->AttachmentType.builder(()->new CompoundTag()).serialize(CompoundTag.CODEC).build());

    public static void register(IEventBus bus) {
        PIECES.register(bus);
        DATA.register(bus);
        AbyssGates.bindDoors(AncientCities::door);
    }

    static long history(long seed,BlockPos anchor) {
        return RandomSupport.mixStafford13(seed^anchor.asLong()^0x41524348495645L);
    }

    // In all three 1.21.1 centre templates city_anchor is the top row's missing block.
    // The bottom row is 22 wide (local z=10..31), with the chosen centre at z=20.
    @Nullable static Door original(StructureTemplateManager templates,StructurePiece root,long seed) {
        if (!(root instanceof PoolElementStructurePiece jigsaw)) return null;
        var box=jigsaw.getBoundingBox();
        if (box.getYSpan()!=31 || Math.min(box.getXSpan(),box.getZSpan())!=18
                || Math.max(box.getXSpan(),box.getZSpan())!=41) return null;
        for (var block:jigsaw.getElement().getShuffledJigsawBlocks(templates,jigsaw.getPosition(),jigsaw.getRotation(),
                RandomSource.create(0))) {
            if (block.nbt()==null || !"minecraft:city_anchor".equals(block.nbt().getString("name"))) continue;
            var anchor=block.pos().below(7);
            var front=jigsaw.getRotation().rotate(Direction.WEST);
            return new Door(anchor,front,(int)history(seed,anchor)&7);
        }
        return null;
    }

    static boolean contains(Door door,BlockPos pos) {
        if (pos.getY()!=door.anchor().getY()) return false;
        var delta=pos.subtract(door.anchor());
        var direction=door.front().getCounterClockWise();
        int offset=delta.getX()*direction.getStepX()+delta.getZ()*direction.getStepZ();
        return offset>=-10 && offset<=11 && door.anchor().relative(direction,offset).equals(pos);
    }

    @Nullable public static Door door(ServerLevel level,BlockPos clicked) {
        if (level.dimension()!=Level.OVERWORLD || !level.getServer().isSameThread() || !level.isLoaded(clicked)
                || !level.getBlockState(clicked).is(Blocks.REINFORCED_DEEPSLATE)) return null;
        var city=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(BuiltinStructures.ANCIENT_CITY);
        if (city==null) return null;
        var start=level.structureManager().getStructureWithPieceAt(clicked,city);
        if (!start.isValid()) return null;
        var pieces=start.getPieces();
        Door result=pieces.getLast() instanceof ArchivePiece archive?archive.site.door():
                original(level.getStructureManager(),pieces.getFirst(),level.getSeed());
        return result!=null && contains(result,clicked) && level.isLoaded(result.anchor())
                && level.getBlockState(result.anchor()).is(Blocks.REINFORCED_DEEPSLATE)?result:null;
    }

    public static void extend(Structure.GenerationContext context,StructurePiecesBuilder pieces) {
        if (pieces.isEmpty() || context.heightAccessor() instanceof ChunkAccess chunk
                && (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.STRUCTURE_STARTS))) return;
        var original=original(context.structureTemplateManager(),pieces.build().pieces().getFirst(),context.seed());
        if (original==null) return;
        var site=choose(original,context.seed(),context.heightAccessor().getMinBuildHeight(),pieces);
        if (site!=null) pieces.addPiece(new ArchivePiece(site));
    }

    @Nullable static ArchiveSite choose(Door door,long seed,int bottom,StructurePiecesBuilder pieces) {
        long story=history(seed,door.anchor());
        int side=(story&8)==0?1:-1;
        // The gallery fits below the city floor and above bedrock. Try multiple clear stair heads
        // on all sides before declining a custom layout. Never tunnel through a vanilla room.
        for (int face:new int[]{0,side,-side,2}) {
            Direction outward=Direction.from2DDataValue((door.front().get2DDataValue()+face)&3);
            for (int distance=32;distance<=88;distance+=7) for (int shift=0;shift<=12;shift++) {
                int across=side*((shift+1)/2)*12*((shift&1)==0?1:-1);
                var center=door.anchor().relative(outward,distance).relative(outward.getCounterClockWise(),across)
                        .atY(Math.max(bottom+7,door.anchor().getY()-22));
                // Interior orientation is always relative to the original gate. Its shaft may
                // emerge at a different side of the plaza when a vanilla corridor occupies the first.
                var site=new ArchiveSite(center,door.anchor(),door.front(),door.hero(),story);
                if (pieces.findCollisionPiece(site.shaft())==null && pieces.findCollisionPiece(site.rooms())==null)
                    return site;
            }
        }
        return null;
    }

    private AncientCities() {}
}
