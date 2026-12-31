package dev.theancientsouls.end.islands;

import dev.theancientsouls.adventure.cache.CachePlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static java.lang.Math.abs;
import static net.minecraft.world.level.block.Blocks.*;

/** Small surface finds on intact island shelves. The plan, including its cache, stays in one new chunk. */
record IslandRuin(WorldGenLevel level,BlockPos center,Direction facing) {
    private static final int FLAGS=Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    static boolean candidate(long seed,int x,int z) {
        long bx=x*16L+8,bz=z*16L+8;
        if (bx*bx+bz*bz<1056L*1056L) return false;
        long bits=RandomSupport.mixStafford13(seed^ChunkPos.asLong(x>>3,z>>3)^0x454e4457494e47L);
        // The last row and column in each 4x4 cell are excluded from both Waypoints and
        // AetherCavern. Pick one of those corridors, then jitter along it within an 8x8 cell.
        int offset=2+(int)(bits&3);
        return (x&7)==((bits&4)==0?3:offset) && (z&7)==((bits&4)==0?offset:3);
    }

    static boolean place(WorldGenRegion level,ChunkPos chunk) {
        if (!candidate(level.getSeed(),chunk.x,chunk.z)) return false;
        int x=chunk.getMiddleBlockX(),z=chunk.getMiddleBlockZ();
        int low=Integer.MAX_VALUE,high=Integer.MIN_VALUE;
        for (int dx=-5;dx<=5;dx++) for (int dz=-5;dz<=5;dz++) {
            int y=level.getHeight(Heightmap.Types.WORLD_SURFACE_WG,x+dx,z+dz)-1;
            var ground=new BlockPos(x+dx,y,z+dz);
            if (y<42 || y>86 || !level.getBlockState(ground).is(END_STONE)
                    || !level.ensureCanWrite(ground) || !level.ensureCanWrite(ground.above(16))) return false;
            low=Math.min(y,low);
            high=Math.max(y,high);
            if (high-low>3) return false;
        }
        var c=new BlockPos(x,high,z);
        long hash=RandomSupport.mixStafford13(level.getSeed()^c.asLong());
        return new IslandRuin(level,c,Direction.from2DDataValue((int)hash&3)).build((hash&4)==0);
    }

    private BlockPos at(int x,int y,int z) {
        return center.relative(facing,z).relative(facing.getCounterClockWise(),x).above(y);
    }

    private void put(int x,int y,int z,Block block) {
        var pos=at(x,y,z);
        level.setBlock(pos,block.defaultBlockState(),FLAGS);
        if (y==0) for (int i=1;i<=3 && level.isEmptyBlock(pos.below(i));i++)
            level.setBlock(pos.below(i),i==1?END_STONE_BRICKS.defaultBlockState():END_STONE.defaultBlockState(),FLAGS);
    }

    boolean build(boolean lens) {
        var pos=lens?at(-2,1,1):at(1,2,2);
        var cache=CachePlacement.create(level,pos,facing);
        if (cache==null) return false;
        String table=lens?"chests/waypoints/orrery":"chests/waypoints/orchard";
        cache.setLootTable(ResourceKey.create(Registries.LOOT_TABLE,ResourceLocation.fromNamespaceAndPath(MOD_ID,table)),
                CachePlacement.seed(level.getSeed()^pos.asLong()));
        cache.setChanged();
        if (lens) observatory(); else wreck();
        return true;
    }

    private void observatory() {
        for (int x=-5;x<=5;x++) for (int z=-5;z<=5;z++) {
            int r=x*x+z*z;
            if (r<=26) put(x,0,z,r>19 || x==0?PURPUR_BLOCK:r==9?SEA_LANTERN:END_STONE_BRICKS);
        }
        // Two counterweights, a viewing desk, and a stained-glass focusing lens.
        for (int side:new int[]{-1,1}) {
            for (int y=1;y<=9;y++) put(4*side,y,-1,y==5?SEA_LANTERN:PURPUR_PILLAR);
            for (int z=-3;z<=1;z++) for (int y=1;y<=4-abs(z+1);y++)
                put(3*side,y,z,END_STONE_BRICKS);
            put(4*side,10,-1,END_ROD);
            for (int y=1;y<=3;y++) put(2*side,y,3,y==3?PURPUR_SLAB:PURPUR_PILLAR);
        }
        for (int x=-3;x<=3;x++) for (int y=-3;y<=3;y++) {
            int r=x*x+y*y;
            if (r<=11) put(x,y+6,-1,r>=7?PURPUR_BLOCK:r==0?SEA_LANTERN:
                    abs(x)==abs(y)?LIGHT_BLUE_STAINED_GLASS:BLUE_STAINED_GLASS);
        }
        put(0,1,2,CARTOGRAPHY_TABLE);
        put(0,1,-1,PURPUR_PILLAR);
        put(0,2,-1,SEA_LANTERN);
    }

    private void wreck() {
        // Splayed stern, exposed ribs, torn sail and a low boarding step on the starboard side.
        for (int z=-5;z<=5;z++) {
            int width=z<=-4?z+5:z<=-2?2:z>=4?2:3;
            for (int x=-width;x<=width;x++) {
                put(x,0,z,PURPUR_PILLAR);
                put(x,1,z,abs(x)==width?PURPUR_BLOCK:WARPED_PLANKS);
                if (abs(x)==width && (x<0 || z<0 || z>=4)) {
                    put(x,2,z,z%2==0?PURPUR_PILLAR:PURPUR_SLAB);
                    if (z%2==0) put(x,3,z,END_STONE_BRICK_WALL);
                }
            }
        }
        for (int y=2;y<=11;y++) put(-1,y,-1,STRIPPED_WARPED_STEM);
        for (int x=-4;x<=4;x++) {
            put(x,10,-1,PURPUR_BLOCK);
            if (x==-1) continue;
            Block cloth=x%3==0?MAGENTA_WOOL:WHITE_WOOL;
            for (int y=9;y>=5+Math.floorMod(3*x,4);y--) {
                put(x,y,-1,cloth);
                if (y==7 || y==8) put(x,y,0,cloth);
            }
        }
        put(-1,12,-1,END_ROD);
        put(-1,2,3,CRAFTING_TABLE);
        put(0,2,-4,SEA_LANTERN);
    }
}
