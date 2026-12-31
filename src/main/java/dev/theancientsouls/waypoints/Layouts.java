package dev.theancientsouls.waypoints;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import static net.minecraft.world.level.block.Blocks.*;

/** Relative to the walking surface at y=0. The open approach faces +Z. */
final class Layouts {
    private static final int[] SIDES={-1,1};
    final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();
    private final int[] heights=new int[9*9];
    BlockPos cache;

    // Immutable after class initialization. World generation workers share these relative block states.
    private static final Map<Waypoints.Kind,Layouts> PLANS=new EnumMap<>(Waypoints.Kind.class);
    private static final Map<Waypoints.Kind,Layouts> SMALL=new EnumMap<>(Waypoints.Kind.class);
    static {
        for (var kind:Waypoints.Kind.ALL) PLANS.put(kind,design(kind));
        for (var kind:new Waypoints.Kind[]{Waypoints.Kind.PRESS,Waypoints.Kind.LOOM,Waypoints.Kind.PAVILION,
                Waypoints.Kind.FUNGUS,Waypoints.Kind.ORCHARD,Waypoints.Kind.KILN,Waypoints.Kind.SMOKEHOUSE,
                Waypoints.Kind.REDOUBT,Waypoints.Kind.SIPHON,Waypoints.Kind.RELIQUARY,Waypoints.Kind.SPIRE})
            SMALL.put(kind,small(kind));
    }

    static Layouts plan(Waypoints.Kind kind) {
        return PLANS.get(kind);
    }
    static Layouts compact(Waypoints.Kind kind) { return SMALL.get(kind); }
    // Keep the old cache positions for chart recognition and guarded encounters.
    static Block harvest(Waypoints.Kind kind) {
        return switch (kind) {
            case PRESS -> PUMPKIN;
            case LOOM -> LIGHT_BLUE_WOOL;
            case PAVILION, SMOKEHOUSE -> HAY_BLOCK;
            case KILN -> CLAY;
            default -> null;
        };
    }
    int height(int x,int z) { return heights[4+x+9*(z+4)]; }

    private Layouts finish() {
        for (var pos:blocks.keySet()) {
            int i=4+pos.getX()+9*(pos.getZ()+4);
            heights[i]=Math.max(Math.max(heights[i],2),pos.getY());
        }
        return this;
    }

    private static Layouts design(Waypoints.Kind kind) {
        var p=new Layouts();
        switch (kind) {
            case PAVILION -> p.pavilion();
            case RAFT -> p.raft();
            case PRESS -> p.press();
            case LOOM -> p.loom();
            case KILN -> p.kiln();
            case SMOKEHOUSE -> p.smokehouse();
            case WINDMILL -> p.windmill();
            case SPRING -> p.spring();
            case CELLAR -> p.cellar();
            case REDOUBT -> p.redoubt();
            case SIPHON -> p.siphon();
            case FUNGUS -> p.fungus();
            case RELIQUARY -> p.reliquary();
            case SLAG_RUN -> p.slag();
            case BELLOWS -> p.bellows();
            case ORCHARD -> p.orchard();
            case ORRERY -> p.orrery();
            case SPIRE -> p.spire();
            case FRACTURE -> p.fracture();
        }
        if (p.cache==null || p.blocks.containsKey(p.cache)) throw new IllegalStateException("Cache blocked: "+kind);
        // Let the natural surface run into the corners and unused edges of open sites.
        if (kind.depth==0 && kind!=Waypoints.Kind.RAFT) {
            int r=kind.radius;
            for (int x=-r;x<=r;x++) for (int z=-r;z<=r;z++) {
                if (Math.abs(x)+Math.abs(z)<2*r-1) continue;
                var foot=new BlockPos(x,0,z);
                if (!p.blocks.containsKey(foot.above()) && !foot.above().equals(p.cache)) p.blocks.remove(foot);
            }
        }
        return p.finish();
    }

    private static Layouts small(Waypoints.Kind kind) {
        var p=new Layouts();
        p.cache=new BlockPos(1,1,0);
        switch (kind) {
            case KILN -> {
                p.floor(1,TERRACOTTA,PACKED_MUD);
                for (int s:SIDES) p.column(s,-1,1,2,BRICKS);
                p.put(0,1,-1,FURNACE);
                p.column(0,-1,2,4,BRICKS);
                p.put(-1,1,0,CLAY);
            }
            case SMOKEHOUSE -> {
                p.floor(1,COBBLESTONE,SPRUCE_PLANKS);
                for (int s:SIDES) p.column(s,-1,1,2,SPRUCE_LOG);
                p.beam(-1,1,3,-1,SPRUCE_LOG);
                p.put(0,1,-1,SMOKER);
                p.put(-1,1,0,CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT,false));
            }
            case REDOUBT -> {
                p.floor(1,STONE_BRICKS,COBBLESTONE);
                for (int s:SIDES) p.column(s,-1,1,s<0 ? 4 : 2,SPRUCE_LOG);
                p.put(0,1,-1,STONE_BRICKS);
                p.put(-1,1,0,TARGET);
                p.put(-1,5,-1,LANTERN);
            }
            case SIPHON -> {
                p.floor(1,TUFF_BRICKS,POLISHED_TUFF);
                for (int s:SIDES) p.column(s,-1,1,3,TUFF_BRICKS);
                p.put(0,3,-1,OXIDIZED_COPPER_GRATE);
                // Keep the 3x3 wellhead. A sealed chamber below leaves a clear 3x3 fighting floor.
                for (int x=-2;x<=2;x++) for (int z=-2;z<=2;z++) {
                    boolean wall=Math.max(Math.abs(x),Math.abs(z))==2;
                    p.put(x,-7,z,TUFF_BRICKS);
                    p.column(x,z,-6,-5,wall?TUFF_BRICKS:AIR);
                    p.column(x,z,-4,wall?-4:-1,POLISHED_TUFF);
                }
                for (int y=-6;y<=0;y++) p.put(-1,y,0,LADDER.defaultBlockState().setValue(LadderBlock.FACING,Direction.SOUTH));
                p.column(-1,-1,-6,-5,TUFF_BRICKS);
                p.put(0,-4,0,SHROOMLIGHT);
                p.cache=new BlockPos(1,-6,-1);
                p.blocks.remove(p.cache);
            }
            case RELIQUARY -> {
                p.floor(1,BLACKSTONE,SOUL_SOIL);
                for (int s:SIDES) p.column(s,-1,1,3,BONE_BLOCK);
                p.put(0,3,-1,SOUL_SOIL);
                p.put(0,4,-1,SOUL_LANTERN);
            }
            case SPIRE -> {
                p.floor(1,END_STONE,END_STONE_BRICKS);
                p.column(0,0,1,4,PURPUR_PILLAR);
                p.put(0,5,0,END_ROD);
                p.put(-1,1,0,PURPUR_BLOCK);
                p.put(-1,2,-1,PURPUR_BLOCK);
                p.put(0,3,-1,PURPUR_BLOCK);
                p.put(1,4,-1,PURPUR_BLOCK);
                p.cache=new BlockPos(1,5,-1);
            }
            case PRESS -> {
                p.floor(1,SPRUCE_PLANKS,COARSE_DIRT);
                for (int s:SIDES) p.column(s,-1,1,2,OAK_LOG);
                p.beam(-1,1,3,-1,SPRUCE_LOG);
                p.put(0,2,-1,OAK_FENCE);
                p.put(0,1,-1,COMPOSTER);
                p.put(-1,1,0,MELON);
            }
            case LOOM -> {
                p.floor(1,BIRCH_PLANKS,COARSE_DIRT);
                for (int s:SIDES) p.column(s,-1,1,2,STRIPPED_BIRCH_LOG);
                p.beam(-1,1,3,-1,BIRCH_LOG);
                p.put(0,2,-1,CYAN_WOOL);
                p.put(0,1,-1,LOOM);
                p.put(-1,1,0,WHITE_WOOL);
            }
            case PAVILION -> {
                p.floor(1,OAK_PLANKS,COARSE_DIRT);
                for (int s:SIDES) p.column(s,-1,1,2,SPRUCE_LOG);
                for (int x=-1;x<=1;x++) for (int z=-1;z<=0;z++) p.put(x,3,z,x==0 ? WHITE_WOOL : ORANGE_WOOL);
                p.put(-1,1,0,CRAFTING_TABLE);
                p.put(0,1,-1,CAMPFIRE);
            }
            case FUNGUS -> {
                p.floor(1,CRIMSON_NYLIUM,WARPED_NYLIUM);
                p.column(-1,-1,1,2,WARPED_STEM);
                p.put(-1,3,-1,SHROOMLIGHT);
                p.put(0,1,-1,WARPED_FUNGUS);
                p.put(0,1,0,CRIMSON_FUNGUS);
            }
            case ORCHARD -> {
                p.floor(1,END_STONE,END_STONE);
                p.column(-1,-1,1,2,PURPUR_PILLAR);
                p.put(-1,3,-1,END_ROD);
                p.put(0,1,-1,CHORUS_FLOWER);
                p.put(-1,1,1,CHORUS_FLOWER);
            }
            default -> throw new IllegalArgumentException(kind.id);
        }
        return p.finish();
    }

    private void raft() {
        for (int x=-2;x<=2;x++) for (int z=-3;z<=3;z++) {
            if (Math.abs(x)==2 && Math.abs(z)==3) continue;
            put(x,0,z,Math.abs(x)==2 ? STRIPPED_SPRUCE_LOG.defaultBlockState()
                    .setValue(RotatedPillarBlock.AXIS,Direction.Axis.Z) : SPRUCE_PLANKS.defaultBlockState());
        }
        for (int s:SIDES) {
            column(s,-2,1,2,OAK_FENCE);
            column(s,0,1,2,OAK_FENCE);
        }
        for (int x=-2;x<=2;x++) for (int z=-3;z<=0;z++) put(x,3,z,x%2==0 ? RED_WOOL : WHITE_WOOL);
        column(0,-2,4,5,SPRUCE_FENCE);
        put(0,6,-2,LANTERN);
        put(-1,1,1,CRAFTING_TABLE);
        put(-2,1,1,SPRUCE_FENCE);
        put(-2,2,1,LANTERN);
        cache=new BlockPos(1,1,1);
    }

    private void put(int x,int y,int z,Block block) {
        var state=block.defaultBlockState();
        if (block==GRINDSTONE) state=state.setValue(BlockStateProperties.ATTACH_FACE,AttachFace.FLOOR);
        if (block==GRINDSTONE || block==LOOM || block==FURNACE || block==BLAST_FURNACE || block==SMOKER)
            state=state.setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.SOUTH);
        put(x,y,z,state);
    }
    private void put(int x,int y,int z,BlockState state) { blocks.put(new BlockPos(x,y,z),state); }
    private void column(int x,int z,int bottom,int top,Block block) {
        for (int y=bottom;y<=top;y++) put(x,y,z,block);
    }
    private void beam(int x1,int x2,int y,int z,Block timber) {
        for (int x=x1;x<=x2;x++) put(x,y,z,timber.defaultBlockState().setValue(RotatedPillarBlock.AXIS,Direction.Axis.X));
    }
    private void step(int x,int y,int z,Block block,Direction face) {
        put(x,y,z,block.defaultBlockState().setValue(StairBlock.FACING,face));
    }
    private void floor(int r,Block core,Block border) {
        for (int x=-r;x<=r;x++) for (int z=-r;z<=r;z++)
            put(x,0,z,Math.max(Math.abs(x),Math.abs(z))==r ? border : core);
    }
    private void water(int x,int y,int z) {
        put(x,y,z,WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL,3));
    }

    private void pavilion() {
        floor(3,SPRUCE_PLANKS,COARSE_DIRT);
        for (int side:SIDES) {
            for (int z:new int[]{-2,1}) column(side*2,z,1,3,STRIPPED_OAK_LOG);
            beam(-2,2,3,side==1 ? 1 : -2,SPRUCE_LOG);
            for (int z=-3;z<=2;z++) for (int x=1;x<=3;x++)
                put(x*side,x==3 ? 3 : 4,z,z%2==0 ? WHITE_WOOL : ORANGE_WOOL);
        }
        for (int z=-3;z<=2;z++) {
            put(0,4,z,z%2==0 ? WHITE_WOOL : ORANGE_WOOL);
            put(0,5,z,SPRUCE_SLAB);
        }
        for (int x=-1;x<=1;x++) put(x,1,-2,OAK_PLANKS);
        water(-1,2,-2);
        put(1,2,-2,LANTERN);
        put(-2,1,0,CRAFTING_TABLE);
        step(2,1,0,OAK_STAIRS,Direction.EAST);
        put(-2,1,2,CAMPFIRE);
        cache=new BlockPos(1,1,-1);
    }

    private void press() {
        floor(3,COARSE_DIRT,MOSS_BLOCK);
        for (int x:new int[]{-2,2}) column(x,-1,1,4,OAK_LOG);
        beam(-3,3,4,-1,STRIPPED_OAK_LOG);
        beam(-1,1,2,-1,SPRUCE_LOG);
        for (int x=-1;x<=1;x++) put(x,1,-1,SPRUCE_PLANKS);
        put(0,3,-1,OAK_FENCE);
        put(0,5,-1,GRINDSTONE);
        for (int z=0;z<=2;z++) {
            put(-2,1,z,z==2 ? COMPOSTER : HAY_BLOCK);
            put(2,1,z,OAK_SLAB);
            put(3,1,z,OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT,true));
        }
        water(0,1,0);
        put(-2,2,0,MELON);
        cache=new BlockPos(-1,1,1);
    }

    private void loom() {
        floor(3,BIRCH_PLANKS,COARSE_DIRT);
        for (int z:new int[]{-2,1}) {
            for (int side:SIDES) column(side*3,z,1,4,STRIPPED_BIRCH_LOG);
            beam(-2,2,4,z,SPRUCE_LOG);
            for (int x=-2;x<=2;x++) {
                if (x==0 || z>0 && x==-1) continue;
                var cloth=x<0 ? CYAN_WOOL : z<0 ? YELLOW_WOOL : RED_WOOL;
                column(x,z,x%2==0 ? 2 : 3,3,cloth);
            }
        }
        put(-2,1,-1,LOOM);
        put(-1,1,-1,LOOM);
        water(2,1,0);
        put(2,1,2,WHITE_WOOL);
        put(1,1,2,WHITE_CARPET);
        cache=new BlockPos(-2,1,0);
    }

    private void kiln() {
        floor(3,PACKED_MUD,SMOOTH_SANDSTONE);
        for (int x=-2;x<=2;x++) for (int z=-3;z<=1;z++) {
            int d=Math.abs(x)+Math.abs(z+1);
            if (d>3) continue;
            if (d>=2 && !(x==0 && z==1)) column(x,z,1,2,BRICKS);
            put(x,3,z,d>2 ? BRICK_SLAB : TERRACOTTA);
        }
        for (int x=-1;x<=1;x++) for (int z=-2;z<=0;z++) put(x,4,z,BRICK_SLAB);
        column(0,-1,4,6,BRICKS);
        put(0,1,-1,FURNACE);
        for (int x=-2;x<=-1;x++) put(x,1,2,CLAY);
        put(2,1,2,STONECUTTER);
        cache=new BlockPos(2,1,1);
    }

    private void smokehouse() {
        floor(3,SPRUCE_PLANKS,COBBLESTONE);
        for (int x:SIDES) {
            for (int z:new int[]{-2,2}) column(x*2,z,1,3,SPRUCE_LOG);
            for (int z=-3;z<=3;z++) for (int i=1;i<=3;i++)
                step(x*i,6-i,z,SPRUCE_STAIRS,x>0 ? Direction.WEST : Direction.EAST);
            for (int z=-1;z<=1;z++) put(2*x,1,z,SPRUCE_PLANKS);
        }
        for (int z=-3;z<=3;z++) put(0,6,z,SPRUCE_SLAB);
        for (int y=1;y<=3;y++) beam(-1,1,y,-2,SPRUCE_LOG);
        beam(-2,2,3,1,STRIPPED_SPRUCE_LOG);
        put(0,1,-1,SMOKER);
        put(-1,1,-1,CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT,false));
        put(2,2,0,LANTERN);
        cache=new BlockPos(1,1,-1);
    }

    private void windmill() {
        floor(4,COARSE_DIRT,GRASS_BLOCK);
        for (int side:SIDES) {
            for (int z:new int[]{-3,0}) column(side*2,z,1,5,STRIPPED_SPRUCE_LOG);
            for (int z=-2;z<0;z++) column(side*2,z,1,2,COBBLESTONE);
            for (int i=1;i<=3;i++) for (int z=-4;z<=1;z++)
                step(side*i,8-i,z,DARK_OAK_STAIRS,side>0 ? Direction.WEST : Direction.EAST);
        }
        for (int z=-4;z<=1;z++) put(0,8,z,DARK_OAK_SLAB);
        for (int z:new int[]{-3,0}) beam(-2,2,5,z,SPRUCE_LOG);
        for (int z=0;z<=2;z++) put(0,6,z,OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS,Direction.Axis.Z));
        for (int s:SIDES) for (int i=1;i<=4;i++) {
            put(s*i,6,2,SPRUCE_PLANKS);
            put(0,6+i*s,2,SPRUCE_PLANKS);
            if (i>1) {
                put(s*i,6+s,2,WHITE_WOOL);
                put(-s,6+i*s,2,WHITE_WOOL);
            }
        }
        put(-1,1,-2,GRINDSTONE);
        put(-3,1,1,HAY_BLOCK);
        put(-3,1,2,HAY_BLOCK);
        put(-3,2,1,HAY_BLOCK);
        cache=new BlockPos(1,1,-2);
    }

    private void spring() {
        floor(3,MOSSY_COBBLESTONE,GRASS_BLOCK);
        for (int x:SIDES) {
            column(x*2,-2,1,3,STONE_BRICKS);
            put(x*2,4,-2,STONE_BRICK_SLAB);
            for (int z=-1;z<=1;z++) put(x,1,z,MOSSY_STONE_BRICK_SLAB);
            put(2*x,1,2,CHISELED_STONE_BRICKS);
            put(2*x,2,2,LANTERN);
        }
        for (int x=-1;x<=1;x++) put(x,4,-2,x==0 ? CHISELED_STONE_BRICKS : STONE_BRICKS);
        put(0,5,-2,STONE_BRICK_SLAB);
        for (int z=-1;z<=1;z++) put(0,0,z,WATER);
        water(0,1,-2);
        cache=new BlockPos(-2,1,0);
    }

    private void vault(int depth,Block wall,Block paving) {
        floor(4,paving,COARSE_DIRT);
        for (int x=-4;x<=4;x++) for (int z=-4;z<=4;z++) {
            put(x,-depth,z,paving);
            column(x,z,1-depth,-1,Math.max(Math.abs(x),Math.abs(z))==4 ? wall : AIR);
        }
        for (int side:SIDES) for (int z:new int[]{-2,2}) {
            column(side*3,z,1-depth,-1,wall);
            put(side*3,-2,z,SHROOMLIGHT);
        }
    }

    private void cellar() {
        vault(6,MUD_BRICKS,SPRUCE_PLANKS);
        for (int z:new int[]{0,2}) {
            for (int x:new int[]{-3,-1}) column(x,z,1,3,OAK_LOG);
            beam(-3,-1,3,z,SPRUCE_LOG);
        }
        for (int x=-3;x<=-1;x++) for (int z=0;z<=2;z++) put(x,4,z,SPRUCE_SLAB);
        for (int y=-5;y<=0;y++) put(-2,y,1,LADDER.defaultBlockState().setValue(LadderBlock.FACING,Direction.EAST));
        column(-3,1,-5,0,SPRUCE_LOG);
        for (int x:new int[]{-2,2}) {
            for (int z=-2;z<=2;z+=2) put(x,-5,z,COMPOSTER);
            put(x,-4,-2,MELON);
            put(x,1,-2,MUD_BRICKS);
            put(x,2,-2,MUD_BRICK_SLAB);
        }
        for (int z:new int[]{-2,2}) beam(-3,3,-1,z,SPRUCE_LOG);
        put(2,-4,2,COBWEB);
        cache=new BlockPos(0,-5,-3);
        blocks.remove(cache);
    }

    private void redoubt() {
        floor(4,GRAVEL,COARSE_DIRT);
        for (int s:SIDES) {
            for (int z=-3;z<=2;z++) column(s*3,z,1,z%2==0 ? 3 : 2,COBBLESTONE);
            column(2*s,3,1,4,OAK_LOG);
            put(2*s,5,3,COBBLESTONE_SLAB);
            step(s,4,3,STONE_BRICK_STAIRS,s>0 ? Direction.EAST : Direction.WEST);
        }
        beam(-2,2,5,3,SPRUCE_LOG);
        for (int x=-3;x<=3;x++) column(x,-3,1,x%2==0 ? 3 : 2,STONE_BRICKS);
        for (int z=-3;z<=0;z++) for (int x=-3;x<=0;x++) put(x,4,z,SPRUCE_PLANKS);
        for (int z:new int[]{-3,0}) for (int x:new int[]{-3,0}) {
            column(x,z,1,6,SPRUCE_LOG);
            put(x,7,z,STONE_SLAB);
        }
        column(-1,0,1,4,SPRUCE_PLANKS);
        for (int y=1;y<=4;y++) put(-1,y,1,LADDER.defaultBlockState().setValue(LadderBlock.FACING,Direction.SOUTH));
        put(2,1,-2,FLETCHING_TABLE);
        put(2,1,0,TARGET);
        cache=new BlockPos(-2,5,-2);
    }

    private void siphon() {
        vault(7,TUFF_BRICKS,POLISHED_TUFF);
        for (int side:SIDES) {
            column(side*2,0,1,5,OXIDIZED_CUT_COPPER);
            for (int z=-3;z<=3;z++) put(side*2,-7,z,WATER);
            for (int z=-1;z<=1;z++) put(side*2,-6,z,OXIDIZED_COPPER_GRATE);
            column(side*2,0,-5,-1,CHAIN);
            put(side*3,1,2,TUFF_BRICK_SLAB);
        }
        for (int x=-2;x<=2;x++) put(x,6,0,CHISELED_TUFF_BRICKS);
        column(0,0,1,5,CHAIN);
        for (int i=0;i<=5;i++) {
            put(0,0,3-i,AIR);
            step(0,-1-i,3-i,TUFF_BRICK_STAIRS,Direction.SOUTH);
            column(0,3-i,-7,-2-i,TUFF_BRICKS);
        }
        column(0,0,1,2,AIR);
        put(2,1,-2,STONECUTTER);
        cache=new BlockPos(2,-6,-3);
        blocks.remove(cache);
    }

    private void fungus() {
        floor(3,WARPED_NYLIUM,NETHERRACK);
        for (int s:SIDES) {
            for (int z=-2;z<=2;z++) {
                put(2*s,0,z,s<0 ? CRIMSON_NYLIUM : WARPED_NYLIUM);
                put(2*s,1,z,s<0 ? CRIMSON_FUNGUS : WARPED_FUNGUS);
            }
            column(s,-2,1,3,WARPED_STEM);
            for (int x=0;x<=3;x++) put(x*s,4,-2,WARPED_WART_BLOCK);
            put(s,5,-2,SHROOMLIGHT);
        }
        put(0,1,2,COMPOSTER);
        cache=new BlockPos(0,1,-1);
    }

    private void reliquary() {
        floor(3,SOUL_SOIL,POLISHED_BLACKSTONE_BRICKS);
        for (int s:SIDES) {
            for (int z=-2;z<=2;z+=2) {
                column(s*2,z,1,3-z/2,BONE_BLOCK);
                put(s*2,4-z/2,z,CHISELED_POLISHED_BLACKSTONE);
                put(s*2,5-z/2,z,SOUL_LANTERN);
            }
            put(s,5,-2,BONE_BLOCK);
            put(s,1,-2,POLISHED_BLACKSTONE_BRICK_STAIRS);
        }
        put(0,5,-2,SHROOMLIGHT);
        put(0,1,-1,CHISELED_POLISHED_BLACKSTONE);
        cache=new BlockPos(0,2,-1);
    }

    private void slag() {
        floor(4,MAGMA_BLOCK,BASALT);
        for (int z=-4;z<=4;z++) {
            int x=z<-2 ? 0 : z<=0 ? -2 : z<=2 ? 1 : 0;
            put(x,0,z,POLISHED_BLACKSTONE);
            put(x+1,0,z,BLACKSTONE);
            if (z%2==0) {
                column(3,z,1,3,BASALT);
                put(3,4,z,SHROOMLIGHT);
            }
        }
        for (int x=-3;x<=3;x++) put(x,0,0,CRACKED_NETHER_BRICKS);
        for (int z:new int[]{-3,3}) {
            for (int s:SIDES) column(2*s,z,1,4,POLISHED_BASALT);
            for (int x=-2;x<=2;x++) put(x,5,z,POLISHED_BLACKSTONE_SLAB);
        }
        cache=new BlockPos(0,1,-4);
    }

    private void bellows() {
        floor(4,NETHER_BRICKS,BLACKSTONE);
        for (int s:SIDES) {
            for (int z=-3;z<=0;z++) column(2*s,z,1,4,RED_NETHER_BRICKS);
            column(s,-3,1,7,POLISHED_BASALT);
            for (int z=0;z<=3;z++) put(3*s,1,z,NETHER_BRICK_SLAB);
            put(s,1,0,BLAST_FURNACE);
            put(s,2,0,IRON_BARS);
        }
        for (int z=-3;z<=0;z++) for (int x=-2;x<=2;x++) put(x,5,z,NETHER_BRICKS);
        column(0,-2,1,3,MAGMA_BLOCK);
        put(0,4,-2,SHROOMLIGHT);
        put(2,1,2,SMITHING_TABLE);
        cache=new BlockPos(-2,1,2);
    }

    private void orchard() {
        floor(3,END_STONE,END_STONE_BRICKS);
        for (int s:SIDES) {
            for (int z:new int[]{-2,1}) {
                int h=3+(s>0 ? 1 : 0)+(z<0 ? 1 : 0);
                column(2*s,z,1,h,PURPUR_PILLAR);
                put(2*s,h+1,z,END_ROD);
            }
            put(s,1,-1,CHORUS_FLOWER);
            put(s,1,2,CHORUS_FLOWER);
            put(0,0,s,END_STONE_BRICKS);
        }
        cache=new BlockPos(0,1,-2);
    }

    private void orrery() {
        floor(4,END_STONE_BRICKS,END_STONE);
        for (int s:SIDES) {
            column(4*s,0,2,6,PURPUR_PILLAR);
            put(4*s,1,0,END_STONE_BRICKS);
            for (int y:new int[]{1,7}) {
                put(3*s,y,0,PURPUR_BLOCK);
                put(2*s,y,0,PURPUR_BLOCK);
                put(3*s,y==1 ? 2 : 6,0,END_STONE_BRICKS);
            }
            put(s,8,0,PURPUR_BLOCK);
            put(2*s,8,0,PURPUR_BLOCK);
            for (int z=-3;z<=3;z++) put(s,0,z,PURPUR_BLOCK);
        }
        put(0,8,0,SEA_LANTERN);
        column(0,0,1,3,PURPUR_PILLAR);
        put(0,4,0,SEA_LANTERN);
        for (int z=-2;z<=2;z++) if (z!=0) put(0,4,z,END_ROD.defaultBlockState()
                .setValue(net.minecraft.world.level.block.EndRodBlock.FACING,z<0 ? Direction.NORTH : Direction.SOUTH));
        cache=new BlockPos(0,1,-2);
    }

    private void spire() {
        floor(4,END_STONE_BRICKS,END_STONE);
        column(0,0,1,8,PURPUR_PILLAR);
        int[][] steps={{0,1},{1,1},{1,0},{1,-1},{0,-1},{-1,-1},{-1,0},{-1,1}};
        for (int i=0;i<8;i++) {
            int x=steps[i][0],z=steps[i][1];
            put(x,i+1,z,PURPUR_BLOCK);
            put(x*2,i+1,z,END_STONE_BRICKS);
            put(x*2,i+1,z*2,END_STONE_BRICKS);
        }
        for (int x=-2;x<=2;x++) put(x,8,2,PURPUR_BLOCK);
        put(-2,9,2,END_ROD);
        put(2,9,2,END_ROD);
        cache=new BlockPos(0,9,2);
    }

    private void fracture() {
        floor(4,END_STONE,PURPUR_BLOCK);
        for (int s:SIDES) {
            for (int x=-2;x<=2;x++) {
                int z=(3-Math.max(0,Math.abs(x)-1))*s;
                int h=3+(x+2)+(s>0 ? 1 : 0);
                column(x,z,1,h-1,x%2==0 ? PURPUR_PILLAR : END_STONE_BRICKS);
                put(x,h,z,x%2==0 ? END_ROD : PURPUR_SLAB);
            }
            column(s*3,0,1,3,PURPUR_PILLAR);
            put(s*3,4,0,SEA_LANTERN);
            put(s,1,0,PURPUR_SLAB);
        }
        put(0,1,0,OBSIDIAN);
        cache=new BlockPos(0,2,0);
    }
}
