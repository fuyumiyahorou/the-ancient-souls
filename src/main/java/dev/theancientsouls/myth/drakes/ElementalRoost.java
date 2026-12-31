package dev.theancientsouls.myth.drakes;

import static net.minecraft.world.level.block.Blocks.*;

import dev.theancientsouls.ecology.SpawnRefuge;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.landmarks.DrakeDen;
import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** Candidate and a bounded 11x11 shelf; no retrofitting, structure overlaps or writes to adjoining chunks. */
public final class ElementalRoost extends Feature<NoneFeatureConfiguration> {
    ElementalRoost() { super(NoneFeatureConfiguration.CODEC); }

    private static long roll(long seed,int cx,int cz) {
        return RandomSupport.mixStafford13(seed+Math.floorDiv(cx,5)*341873128712L+
                Math.floorDiv(cz,5)*132897987541L+0x64726b45534cL);
    }
    public static boolean candidate(long seed,int cx,int cz) {
        long n=roll(seed,cx,cz);
        return Math.floorMod(cx,5)==1+Math.floorMod(n,3) && Math.floorMod(cz,5)==1+Math.floorMod(n>>>8,3)
                && !DrakeDen.candidate(seed,cx,cz,false) && !DrakeDen.candidate(seed,cx,cz,true);
    }

    public static boolean elderAllowed(int stage) { return stage>=3; }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        var world=context.level();
        if (!(world instanceof WorldGenRegion region) || world.getLevel().dimension()!=Level.OVERWORLD
                || world.getDifficulty()==Difficulty.PEACEFUL) return false;
        var chunk=region.getCenter();
        int cx=chunk.x,cz=chunk.z;
        var origin=context.origin();
        if (cx!=origin.getX()>>4 || cz!=origin.getZ()>>4 || !candidate(world.getSeed(),cx,cz)) return false;
        if (SpawnRefuge.excludesDen(world.getLevel(),chunk.getMiddleBlockX(),chunk.getMiddleBlockZ())) return false;
        var terrain=world.getChunk(cx,cz);
        if (terrain.hasAnyStructureReferences() || !terrain.getBlockEntitiesPos().isEmpty()) return false;
        boolean high=elderAllowed(WorldPressure.generationStage(world.getLevel()));
        long roll=roll(world.getSeed(),cx,cz);
        int x=chunk.getMiddleBlockX(),z=chunk.getMiddleBlockZ();
        var at=new BlockPos(x,world.getHeight(Heightmap.Types.WORLD_SURFACE,x,z),z);
        while (at.getY()>=80 && cover(world.getBlockState(at.below()))) at=at.below();
        boolean cold=world.getBiome(at).value().coldEnoughToSnow(at);
        if (at.getY()>=(cold?80:96) && ground(world.getBlockState(at.below()))) {
            boolean elder=high && ((roll>>>16)&3)==0;
            for (int shift:new int[]{0,1,-1,2,-2})
                if (build(world,at.above(shift),cold?1:2,elder,!elder && ((roll>>>18)&3)==0)) return true;
        }
        if (!high || ((roll>>>20)&1)==0) return false;
        // An existing walkable cave entrance is mandatory. Never seal the only way in.
        for (int y=-48;y<=-18;y++) {
            var feet=new BlockPos(x,y,z);
            for (var entrance:Direction.Plane.HORIZONTAL) {
                var lip=feet.relative(entrance,6);
                if (!world.isEmptyBlock(lip) || !world.isEmptyBlock(lip.above())
                        || !ground(world.getBlockState(lip.below())) || !world.isEmptyBlock(lip.relative(entrance))) continue;
                if (!world.getBiome(feet).is(Biomes.DEEP_DARK) && build(world,feet,0,true,false)) return true;
                break;
            }
        }
        return false;
    }

    private static boolean cover(BlockState b) {
        return b.is(SNOW) || b.is(SHORT_GRASS) || b.is(FERN) || b.is(BlockTags.SMALL_FLOWERS)
                || b.is(Materials.LOOSE_STONES.get()) || b.is(Materials.DRY_BRANCHES.get());
    }
    private static boolean ground(BlockState b) {
        return b.is(BlockTags.BASE_STONE_OVERWORLD) || b.is(DIRT) || b.is(GRASS_BLOCK) || b.is(SNOW_BLOCK)
                || b.is(PACKED_ICE) || b.is(GRAVEL) || b.is(COARSE_DIRT) || b.is(POWDER_SNOW);
    }

    static boolean valid(WorldGenLevel world,BlockPos feet,boolean deep) {
        if ((feet.getX()&15)!=8 || (feet.getZ()&15)!=8 || world.isOutsideBuildHeight(feet.below(4))
                || world.isOutsideBuildHeight(feet.above(8))) return false;
        for (int x=-5;x<=5;x++) for (int z=-5;z<=5;z++) {
            var at=feet.offset(x,0,z);
            if (!world.getWorldBorder().isWithinBounds(at)) return false;
            boolean supported=false;
            for (int y=-4;y<=7;y++) {
                var pos=at.above(y);
                var state=world.getBlockState(pos);
                if (state.hasBlockEntity() || !state.getFluidState().isEmpty() || !world.ensureCanWrite(pos)
                        || state.is(net.neoforged.neoforge.common.Tags.Blocks.ORES)) return false;
                if (state.isAir() || cover(state)) continue;
                if (!ground(state) || !deep && y>2) return false;
                if (y<0 && state.isFaceSturdy(world,pos,Direction.UP) && !(state.getBlock() instanceof FallingBlock))
                    supported=true;
            }
            var roof=world.getBlockState(at.above(8));
            if (!supported || roof.getBlock() instanceof FallingBlock || !roof.getFluidState().isEmpty()
                    || !deep && !roof.isAir()) return false;
        }
        return true;
    }

    private static void set(WorldGenLevel world,BlockPos at,Block b) {
        world.setBlock(at,b.defaultBlockState(),2);
    }
    private static boolean build(WorldGenLevel world,BlockPos at,int element,boolean elder,boolean baby) {
        if (!valid(world,at,element==0)) return false;
        var dragon=ElementalDrakes.wild(element,elder).create(world.getLevel());
        if (dragon==null) return false;
        SpawnRefuge.naturalNest(dragon);
        draw(world,at,element,elder);
        dragon.moveTo(at.getX()+.5,at.getY(),at.getZ()+.5,0,0);
        dragon.bind(at);
        if (baby) dragon.setBaby(true);
        world.addFreshEntity(dragon);
        return true;
    }

    static void draw(WorldGenLevel world,BlockPos at,int element,boolean elder) {
        var stone=element==0?POLISHED_BASALT:element==1?PACKED_ICE:STONE_BRICKS;
        Block rib=element==0?POLISHED_BLACKSTONE_BRICKS:element==1?net.minecraft.world.level.block.Blocks.BLUE_ICE:EXPOSED_CUT_COPPER;
        for (int x=-5;x<=5;x++) for (int z=-5;z<=5;z++) {
            var col=at.offset(x,0,z);
            for (int y=-4;y<=-2;y++) if (world.isEmptyBlock(col.above(y)) || cover(world.getBlockState(col.above(y))))
                set(world,col.above(y),stone);
            for (int y=0;y<=7;y++) if (!world.isEmptyBlock(col.above(y))) set(world,col.above(y),AIR);
            int ax=Math.abs(x),az=Math.abs(z),d=Math.max(ax,az);
            set(world,col.below(),d==5 || x*x+z*z==5 || d==1 && elder?rib:stone);
            if (element==0 && x==0 && z==-3) {
                // Single enclosed pool; no open lava flows into adjacent cave features.
                set(world,col.below(2),LAVA);
                set(world,col.below(),ORANGE_STAINED_GLASS);
            }
            if (d<=2 || ax<=1 || az<=1 || ax==3 && z==-3) continue;
            if (element==0) caldera(world,col,ax,z,elder);
            else if (element==1) glacier(world,col,ax,z,elder);
            else spire(world,col,ax,z,elder);
        }
        // A covered incubation shelf on the sheltered side, accessible from the central platform.
        for (int x:new int[]{-4,4}) {
            for (int z=-4;z<=-2;z++) {
                var bay=at.offset(x,0,z);
                set(world,bay,AIR);
                set(world,bay.above(),AIR);
                set(world,bay.above(3),rib);
                set(world,bay.relative(x<0?Direction.WEST:Direction.EAST).above(2),
                        element==0?SHROOMLIGHT:element==1?SEA_LANTERN:OCHRE_FROGLIGHT);
            }
            set(world,at.offset(x,0,-4),element==0?BLAST_FURNACE:element==1?net.minecraft.world.level.block.Blocks.BLUE_ICE:SMITHING_TABLE);
        }
        var clutch=at.offset(4,0,-3);
        set(world,clutch,BARREL);
        if (world.getBlockEntity(clutch) instanceof BarrelBlockEntity barrel) {
            barrel.setItem(13,new ItemStack(DrakeEgg.item(element)));
            barrel.setChanged();
        }
    }

    private static void caldera(WorldGenLevel world,BlockPos p,int ax,int z,boolean elder) {
        // Fluted basalt chimneys around the fire pit. Leave a gap on every axis for cave entrances.
        if (ax<4 && Math.abs(z)<4) return;
        int height=(elder?6:4)-Math.abs(z+4)/3-(5-ax);
        for (int y=0;y<=height;y++) set(world,p.above(y),y==height?MAGMA_BLOCK:
                y==1 && ax==5?SHROOMLIGHT:y%3==2?POLISHED_BLACKSTONE_BRICKS:BASALT);
    }

    private static void glacier(WorldGenLevel world,BlockPos p,int ax,int z,boolean elder) {
        // Staggered crests slope towards the ice shelf and break apart into snow-covered outcrops.
        int distance=Math.abs(ax-5)+Math.abs(Math.abs(z)-4);
        int height=(z<0?5:3)+(elder?1:0)-distance*2;
        for (int y=0;y<=height;y++) set(world,p.above(y),y==height?SNOW_BLOCK:
                y==height-1 && distance==0?SEA_LANTERN:y%3==1?net.minecraft.world.level.block.Blocks.BLUE_ICE:PACKED_ICE);
    }

    private static void spire(WorldGenLevel world,BlockPos p,int ax,int z,boolean elder) {
        if (ax<4) return;
        if (Math.abs(z)==4) {
            int top=(elder?6:4)-(z>0?1:0);
            for (int h=0;h<=top;h++) set(world,p.above(h),h==top?EXPOSED_CUT_COPPER:
                    h==0?CHISELED_STONE_BRICKS:h==top-1?OCHRE_FROGLIGHT:STONE_BRICKS);
            if (ax==5) set(world,p.above(top+1),LIGHTNING_ROD);
        } else if (ax==5) {
            for (int y=0;y<3;y++) set(world,p.above(y),y==1?COPPER_GRATE:TUFF_BRICKS);
        } else if (z>0) set(world,p,CHISELED_STONE_BRICKS);
    }
}
