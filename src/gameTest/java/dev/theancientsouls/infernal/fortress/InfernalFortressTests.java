package dev.theancientsouls.infernal.fortress;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.materials.Materials;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.structures.NetherFortressPieces;
import net.minecraft.world.level.levelgen.structure.structures.NetherFortressStructure;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class InfernalFortressTests {
    private static final String BATCH="infernal_fortress";

    private static StructureStart generate(ServerLevel level,Structure structure,ChunkPos pos) {
        var source=level.getChunkSource();
        var generator=source.getGenerator();
        return structure.generate(level.registryAccess(),generator,generator.getBiomeSource(),source.randomState(),
                level.getStructureManager(),level.getSeed(),pos,0,level,structure.biomes()::contains);
    }

    @GameTest(template="empty",batch=BATCH,timeoutTicks=400)
    public static void fortressStartsAndVanillaRoutes(GameTestHelper t) {
        var level=t.getLevel().getServer().getLevel(Level.NETHER);
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var id=ResourceLocation.fromNamespaceAndPath(MOD_ID,InfernalFortress.ID);
        var fort=registry.get(id);
        var vanilla=registry.get(ResourceLocation.withDefaultNamespace("fortress"));
        t.assertTrue(fort instanceof InfernalFortress && vanilla instanceof NetherFortressStructure,"independent registrations");
        for (int stage=0;stage<=5;stage++)
            t.assertTrue(!InfernalFortress.unlocked(t.getLevel(),stage)
                    && InfernalFortress.unlocked(level,stage)==(stage>=2),"stage/dimension "+stage);
        t.assertTrue(InfernalFortress.fresh(ChunkStatus.EMPTY,false) && !InfernalFortress.fresh(ChunkStatus.FULL,false)
                && !InfernalFortress.fresh(ChunkStatus.EMPTY,true),"upgrade rewrote old chunk");
        boolean throne=false,wart=false;
        for (int i=0;i<32 && !(throne && wart);i++) {
            var start=generate(level,vanilla,new ChunkPos(i*25,11));
            for (var piece:start.getPieces()) {
                throne|=piece instanceof NetherFortressPieces.MonsterThrone;
                wart|=piece instanceof NetherFortressPieces.CastleStalkRoom;
            }
        }
        t.assertTrue(throne && wart,"vanilla blaze throne and wart garden lost");
        var set=level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).get(id);
        var spread=(RandomSpreadStructurePlacement)set.placement();
        var state=level.getChunkSource().getGeneratorState();
        try (var pressure=new DelveBattlePressure(level)) {
            for (int i=0;i<4;i++) WorldPressure.record(level,"boss","fortress_test_"+i,3);
            t.assertTrue(WorldPressure.generationStage(level)==2,"pressure fixture");
            for (int i=0;i<512;i++) {
                var pos=spread.getPotentialStructureChunk(level.getSeed(),(i%32-16)*spread.spacing(),(i/32+8)*spread.spacing());
                if (!spread.isStructureChunk(state,pos.x,pos.z)) continue;
                var start=generate(level,fort,pos);
                if (!start.isValid()) continue;
                var piece=(FortressPiece)start.getPieces().getFirst();
                var context=StructurePieceSerializationContext.fromLevel(level);
                var saved=start.createTag(context,pos);
                for (int j=0;j<5;j++) WorldPressure.record(level,"boss","fortress_after_"+j,5);
                for (String kind:new String[]{"elite","special"})
                    for (int j=0;j<4;j++) WorldPressure.record(level,kind,"fortress_after_"+j,3);
                var read=StructureStart.loadStaticStart(context,saved,level.getSeed());
                t.assertTrue(WorldPressure.generationStage(level)>2 && read!=null && read.isValid()
                        && piece.site.stage()==2 && piece.site.equals(((FortressPiece)read.getPieces().getFirst()).site),
                        "stage, site or seed changed across reload");
                t.succeed();
                return;
            }
            t.fail("no advanced fortress generated at a legal random-spread candidate");
        }
    }

    private static final class Plan implements FortressPlan.Sink {
        private static final int AREA=81*81;
        final BlockState[] blocks=new BlockState[AREA*34];
        final Set<BlockPos> troops=new HashSet<>();
        final Set<Integer> stock=new HashSet<>();
        int blazes;
        private static int index(int x,int y,int z) { return (y+12)*AREA+(z+40)*81+x+40; }
        @Override public void put(BlockPos pos,BlockState block) {
            int i=index(pos.getX(),pos.getY(),pos.getZ());
            if (blocks[i]!=null) throw new AssertionError("slice overlap at "+pos);
            blocks[i]=block;
        }
        @Override public void stock(BlockPos pos,int role) {
            if (!stock.add(role)) throw new AssertionError("repeated district "+role);
            put(pos,Blocks.BARREL.defaultBlockState());
        }
        @Override public void soldier(BlockPos pos,boolean blaze) {
            if (!troops.add(pos.immutable())) throw new AssertionError("duplicate garrison");
            if (blaze) blazes++;
        }
        boolean walk(int x,int z) {
            int i=index(x,0,z);
            return blocks[i-AREA]!=null && blocks[i-AREA].isSolid() && blocks[i]!=null
                    && (blocks[i].isAir() || blocks[i].is(Blocks.WARPED_FENCE_GATE))
                    && (blocks[i+AREA].isAir() || blocks[i+AREA].is(Blocks.WARPED_FENCE_GATE));
        }
    }

    @GameTest(template="empty",batch=BATCH)
    public static void roadsRoomsAndReverseSlices(GameTestHelper t) {
        var hashes=new HashSet<Integer>();
        for (int variant=0;variant<4;variant++) {
            var site=new FortressSite(BlockPos.ZERO,variant+2,variant);
            var plan=new FortressPlan(site);
            var whole=new Plan();
            plan.draw(site.bounds(),whole);
            t.assertTrue(whole.blocks[Plan.index(18,21,10)].is(Blocks.SHROOMLIGHT)
                    && whole.blocks[Plan.index(1,-1,1)].is(Blocks.CHISELED_NETHER_BRICKS)
                    && whole.blocks[Plan.index(0,13,37)].is(Blocks.SHROOMLIGHT),"hall ribs, altar or portal missing");
            var piece=new FortressPiece(site);
            var parts=new Plan();
            for (int x=2;x>=-3;x--) for (int z=2;z>=-3;z--) {
                var clip=piece.slice(site.bounds(),new ChunkPos(x,z));
                if (clip!=null) new FortressPlan(site).draw(clip,parts);
            }
            t.assertTrue(Arrays.equals(whole.blocks,parts.blocks) && whole.troops.equals(parts.troops)
                    && whole.troops.size()==12 && whole.blazes==4 && whole.stock.size()==4,"slice, stock or guard mismatch");
            hashes.add(Arrays.hashCode(whole.blocks));
            for (int x=-16;x<=16;x++) for (int z=-16;z<=16;z++) {
                t.assertTrue(whole.walk(x,z),"gap in landing pad");
                for (int y=0;y<19;y++) if (!whole.blocks[Plan.index(x,y,z)].isAir()) t.fail("dragon clearance");
            }
            for (int i=-40;i<=40;i++) {
                t.assertTrue(whole.walk(0,i) && whole.walk(i,0),"blocked main bridge "+i);
                if (Math.abs(i)<=27) t.assertTrue(whole.walk(i,27) && whole.walk(i,-27)
                        && whole.walk(27,i) && whole.walk(-27,i),"bypass route cut "+i);
            }
            for (var pos:whole.troops) t.assertTrue(whole.walk(pos.getX(),pos.getZ()),"obstructed soldier");
        }
        t.assertTrue(hashes.size()>1,"identical interiors for distinct layouts");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void oneMarshalPerFortress(GameTestHelper t) {
        var registry=t.getLevel().registryAccess();
        var claims=new MarshalClaims();
        BlockPos a=new BlockPos(-200,62,199), b=a.east(512);
        var owner=UUID.randomUUID();
        var other=UUID.randomUUID();
        t.assertTrue(claims.reserve(a,owner) && !claims.reserve(a,other) && claims.reserve(b,other),
                "duplicate rider or shared claim");
        claims=MarshalClaims.load(claims.save(new CompoundTag(),registry),registry);
        t.assertTrue(!claims.available(a) && !claims.finish(a,other,true) && claims.finish(a,owner,true)
                && !claims.finish(a,owner,true) && !claims.finish(a,owner,false),"mount or replay settled");
        claims=MarshalClaims.load(claims.save(new CompoundTag(),registry),registry);
        t.assertTrue(!claims.reserve(a,other) && claims.finish(b,other,false) && claims.available(b),
                "defeated marshal respawned or interrupted deployment locked site");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void issuedEquipmentAndFrozenStores(GameTestHelper t) {
        var level=t.getLevel();
        for (int stage=2;stage<=5;stage++) for (boolean spear:new boolean[]{false,true}) {
            var original=EntityType.WITHER_SKELETON.create(level);
            original.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.STONE_SWORD));
            FortressPiece.Writer.equip(original,stage,spear);
            var saved=original.saveWithoutId(new CompoundTag());
            var read=EntityType.WITHER_SKELETON.create(level);
            read.load(saved);
            var blade=read.getMainHandItem();
            t.assertTrue(GearPolicy.generated(blade) && Equipment.isSpear(blade)==spear
                    && Equipment.parts(blade).size()==3 && !Equipment.broken(blade),"illegal issued blade "+blade);
            for (var slot:EquipmentSlot.values())
                t.assertTrue(!GearPolicy.disabled(read.getItemBySlot(slot)),"disabled gear loaded "+slot);
        }
        var pos=t.absolutePos(new BlockPos(1,1,1));
        var writer=new FortressPiece.Writer(level,new FortressSite(pos,2,1020));
        writer.stock(pos,FortressPlan.ARMORY);
        var box=(BarrelBlockEntity)level.getBlockEntity(pos);
        t.assertTrue(box!=null && box.getLootTable()==null && ItemStack.matches(box.getItem(0),Equipment.guard("steel"))
                && box.countItem(Materials.FROST_FLUX.get())==1,"static armory supplies");
        box.clearContent();
        new FortressPiece.Writer(level,new FortressSite(pos,5,1020)).stock(pos,FortressPlan.ARMORY);
        t.assertTrue(box.isEmpty() && level.getBlockEntity(pos)==box,"restocked after stage change");
        t.succeed();
    }
}
