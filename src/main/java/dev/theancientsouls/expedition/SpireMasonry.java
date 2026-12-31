package dev.theancientsouls.expedition;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.properties.Half;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.level.block.Blocks.*;

/** A battered gatehouse, an open timber gallery, a lantern chamber and four roof beacons. */
record SpireMasonry(WorldGenLevel world, BlockPos base) {
    static final String CACHE=MOD_ID+":spire_cache";
    static final Block ALTAR=WAXED_WEATHERED_CUT_COPPER;
    static final int ROOF=5*(TrialSpire.FLOORS-1);

    private void put(int x,int y,int z,Block block) {
        world.setBlock(base.offset(x,y,z),block.defaultBlockState(),Block.UPDATE_CLIENTS);
    }

    private void stair(int x,int y,int z,Block block,Direction facing,boolean inverted) {
        world.setBlock(base.offset(x,y,z),block.defaultBlockState().setValue(StairBlock.FACING,facing)
                .setValue(StairBlock.HALF,inverted?Half.TOP:Half.BOTTOM),Block.UPDATE_CLIENTS);
    }

    private void ladder(int y,int z,Direction facing) {
        world.setBlock(base.offset(0,y,z),LADDER.defaultBlockState().setValue(LadderBlock.FACING,facing),
                Block.UPDATE_CLIENTS);
    }

    void build(int workshop,int stage,long layout) {
        foundation();
        for (int floor=0;floor<TrialSpire.FLOORS-1;floor++) {
            int h=floor*5;
            for (int x=-5;x<=5;x++) for (int z=-5;z<=5;z++) {
                int a=Math.abs(x),b=Math.abs(z);
                if (a+b>8) continue;
                if (Math.max(a,b)==5) {
                    wall(x,h,z,Math.min(a,b),floor);
                } else if (a==4 && b==4) {
                    // Recess the corner stores under a diagonal lintel.
                    put(x,h+3,z,POLISHED_DEEPSLATE);
                    put(x,h+4,z,SHROOMLIGHT);
                }
                if (floor>0) put(x,h,z,deck(a,b,floor));
            }
            interior(floor,workshop,stage,layout);
            barrel(cache(base,floor),true);
        }
        for (var side : Direction.Plane.HORIZONTAL) facade(side);
        crown();
        // Traversal goes in last. Leave headroom over every step and both landings.
        for (int flight=0;flight<TrialSpire.FLOORS-1;flight++) {
            int sign=flight%2==0?1:-1;
            for (int step=1;step<=5;step++) {
                int z=(3-step)*sign,x=-4*sign,y=5*flight+step;
                for (int i=1;i<=3;i++) put(x,y+i,z,AIR);
                stair(x,y,z,TUFF_BRICK_STAIRS,sign==1?Direction.NORTH:Direction.SOUTH,false);
            }
        }
        for (int y=1;y<=ROOF;y++) {
            ladder(y,-4,Direction.SOUTH);
            ladder(y,-6,Direction.NORTH);
        }
    }

    private void foundation() {
        for (int x=-6;x<=6;x++) for (int z=-6;z<=6;z++) {
            int a=Math.abs(x),b=Math.abs(z);
            if (a+b>10) continue;
            for (int y=1;y<=2;y++) if (!world.getBlockState(base.offset(x,y,z)).isAir()) put(x,y,z,AIR);
            if (x==0 && b==6) continue;
            // Vary the toe with the hillside. Never extend a pier through solid ground.
            int top=Math.max(a,b)==6 && Math.min(a,b)<2 ? -1 : 0;
            for (int y=top;y>=-8;y--) {
                boolean ground=world.getBlockState(base.offset(x,y,z)).isSolid();
                if (ground && y<0) break;
                put(x,y,z,y==0 ? deck(a,b,0) : Math.min(a,b)==3 ? DEEPSLATE_TILES : COBBLED_DEEPSLATE);
                if (ground) break;
            }
        }
        // Flank both climbing routes with stone treads on exposed slopes.
        for (int side:new int[]{-1,1}) {
            int z=6*side;
            for (int x:new int[]{-1,1}) if (!world.getBlockState(base.offset(x,0,z)).isSolid())
                stair(x,0,z,TUFF_BRICK_STAIRS,side==1?Direction.NORTH:Direction.SOUTH,false);
            for (int y=0;y>=-8 && !world.getBlockState(base.offset(0,y,z)).isSolid();y--)
                ladder(y,z,side==1?Direction.SOUTH:Direction.NORTH);
        }
    }

    private static Block deck(int x,int z,int floor) {
        int r=Math.max(x,z);
        if (r>=5 || x+z>=8) return floor<=2?POLISHED_DEEPSLATE:DEEPSLATE_BRICKS;
        return switch (floor) {
            case 0 -> x==2?CHISELED_TUFF_BRICKS:TUFF_BRICKS;
            case 1,2 -> z==2?STRIPPED_SPRUCE_WOOD:SPRUCE_PLANKS;
            case 3 -> r==3?WAXED_EXPOSED_CUT_COPPER:DARK_OAK_PLANKS;
            case 4 -> (x+z)%2==0?CALCITE:POLISHED_DIORITE;
            case 5 -> x==z?WAXED_OXIDIZED_CUT_COPPER:POLISHED_TUFF;
            default -> r==2 ? WAXED_CUT_COPPER : DEEPSLATE_TILES;
        };
    }

    private void wall(int x,int h,int z,int along,int floor) {
        boolean gallery=floor==3 || floor>=5;
        for (int i=1;i<=4;i++) {
            if (x==0 && z==-5) {
                put(x,h+i,z,i==2?SHROOMLIGHT:POLISHED_TUFF);
                continue;
            }
            if (x==-1 && z==-5 && floor<=2) {
                if (floor<2 || i>2) put(x,h+i,z,TUFF_BRICKS);
                continue;
            }
            if (floor==0 && z==5 && along<=1 && i<=3) continue;
            Block block;
            if (along==3) block=gallery?STRIPPED_DARK_OAK_WOOD:DEEPSLATE_BRICKS;
            else if (i==4) block=gallery?DARK_OAK_WOOD:POLISHED_DEEPSLATE;
            else if (gallery) {
                if (i>1) continue;
                block=floor==3?SPRUCE_FENCE:POLISHED_DEEPSLATE_WALL;
            } else if (floor==4 && along<3) {
                block=along==0?amberWindow(i):along==1?LIGHT_BLUE_STAINED_GLASS:CYAN_STAINED_GLASS;
            } else if (along==1 && i>=2) block=IRON_BARS;
            else block=i==1?CHISELED_TUFF_BRICKS:TUFF_BRICKS;
            put(x,h+i,z,block);
        }
    }

    private static Block amberWindow(int height) {
        return height==2 ? SHROOMLIGHT : ORANGE_STAINED_GLASS;
    }

    private void facade(Direction side) {
        int dx=side.getStepX(),dz=side.getStepZ();
        for (int sign:new int[]{-1,1}) {
            int x=6*dx+3*dz*sign,z=6*dz+3*dx*sign;
            for (int y=1;y<=12;y++) put(x,y,z,y==5 || y==10?WAXED_CUT_COPPER:
                    y==1?CHISELED_DEEPSLATE:DEEPSLATE_BRICKS);
            stair(x,13,z,DEEPSLATE_BRICK_STAIRS,side.getOpposite(),false);
            // Corbels carry the timber gallery and the much heavier roof battlements.
            for (int y:new int[]{14,24,33}) {
                stair(x,y,z,DEEPSLATE_TILE_STAIRS,side.getOpposite(),true);
                put(x,y+1,z,y==33?CHISELED_DEEPSLATE:WAXED_OXIDIZED_CUT_COPPER);
            }
            for (int y=26;y<=32;y++) put(x,y,z,y==29?SHROOMLIGHT:STRIPPED_DARK_OAK_WOOD);
            put(x,16,z,WAXED_CUT_COPPER);
            put(x,17,z,LANTERN);
        }
        for (int a=-2;a<=2;a++) {
            if (side==Direction.NORTH && (a==0 || a==1)) continue;
            int x=6*dx+a*dz,z=6*dz+a*dx;
            for (int y:new int[]{15,25,34}) stair(x,y,z,WAXED_OXIDIZED_CUT_COPPER_STAIRS,side.getOpposite(),y==34);
            if (side==Direction.SOUTH) {
                if (Math.abs(a)==2) {
                    for (int y=1;y<=3;y++) put(x,y,z,POLISHED_TUFF);
                    put(x,4,z,SHROOMLIGHT);
                } else if (a!=0) stair(x,3,z,DEEPSLATE_BRICK_STAIRS,a<0?Direction.WEST:Direction.EAST,true);
                if (Math.abs(a)<2) put(x,4,z,a==0?WAXED_CUT_COPPER:CHISELED_TUFF_BRICKS);
                stair(x,5,z,DEEPSLATE_TILE_STAIRS,Direction.NORTH,false);
            }
        }
    }

    private void crown() {
        for (int x=-6;x<=6;x++) for (int z=-6;z<=6;z++) {
            int a=Math.abs(x),b=Math.abs(z);
            if (a+b>10 || x==0 && z==-6) continue;
            put(x,ROOF,z,a==b || x==0 || z==0 ? ALTAR : POLISHED_TUFF);
            if (a==6 || b==6 || a+b==10) {
                put(x,ROOF+1,z,DEEPSLATE_BRICKS);
                if ((a+b)%2==0) put(x,ROOF+2,z,CHISELED_DEEPSLATE);
            }
        }
        for (int x:new int[]{-5,5}) for (int z:new int[]{-5,5}) {
            // Octagonal corner piers return to the main shaft in two steps.
            int a=Integer.signum(x),b=Integer.signum(z);
            // At y=31 the south-west corner belongs to the seventh-floor reward barrel.
            for (int y=32;y<=34;y++) {
                put(x-a,y,z-b,POLISHED_DEEPSLATE);
                put(x-a,y,z,DEEPSLATE_BRICKS);
                put(x,y,z-b,DEEPSLATE_BRICKS);
                if (y>=33) put(x,y,z,CHISELED_DEEPSLATE);
            }
            for (int i=1;i<=5;i++) put(x,ROOF+i,z,i<=3?DEEPSLATE_TILES:
                    i==4?WAXED_CUT_COPPER:SHROOMLIGHT);
            put(x,ROOF+6,z,WAXED_OXIDIZED_CUT_COPPER);
            put(x,ROOF+7,z,CAMPFIRE);
            for (var dir:Direction.Plane.HORIZONTAL)
                stair(x+dir.getStepX(),ROOF+6,z+dir.getStepZ(),WAXED_OXIDIZED_CUT_COPPER_STAIRS,dir.getOpposite(),true);
        }
    }

    private void interior(int floor,int workshop,int stage,long layout) {
        int y=5*floor+1;
        switch (floor) {
            case 0 -> {
                for (int x:new int[]{-2,2}) {
                    put(x,y,-2,CHISELED_TUFF_BRICKS);
                    put(x,y+1,-2,POLISHED_TUFF);
                    put(x,y+2,-2,POLISHED_TUFF);
                    put(x,y+3,-2,SHROOMLIGHT);
                    put(x,y,4,COMPOSTER);
                }
                put(-3,y,-3,HAY_BLOCK);
                put(-3,y,-4,HAY_BLOCK);
                put(-3,y+1,-4,HAY_BLOCK);
                put(3,y,-4,CRAFTING_TABLE);
            }
            case 1,2 -> furnish(floor,workshop==floor,stage,layout);
            case 3 -> {
                // Signal gallery: duck behind the timber baffles during a sentry volley.
                for (int x:new int[]{-2,2}) {
                    int z=x>0?2:-2;
                    put(x,y,z,STRIPPED_SPRUCE_WOOD);
                    put(x,y+1,z,STRIPPED_SPRUCE_WOOD);
                    put(x,y+2,z,TARGET);
                    put(x,y+3,z,DARK_OAK_WOOD);
                }
                put(3,y,-3,CARTOGRAPHY_TABLE);
                put(3,y,-4,BOOKSHELF);
            }
            case 4 -> {
                for (int x:new int[]{-3,3}) {
                    put(x,y,-3,BOOKSHELF);
                    put(x,y+1,-3,BOOKSHELF);
                    put(x,y+2,-3,LANTERN);
                    put(x,y,3,LECTERN);
                    put(x,y,4,BOOKSHELF);
                }
            }
            case 5 -> {
                for (int x:new int[]{-3,3}) {
                    put(x,y,-3,CAULDRON);
                    put(x,y,3,MOSS_BLOCK);
                    put(x,y+1,3,FLOWERING_AZALEA);
                    put(x,y,4,MOSS_BLOCK);
                }
            }
            case 6 -> {
                for (int x:new int[]{-3,3}) for (int z:new int[]{-3,3}) {
                    put(x,y,z,CHISELED_DEEPSLATE);
                    put(x,y+1,z,SOUL_LANTERN);
                    put(x,y+3,z,CHAIN);
                }
            }
        }
        for (int x:new int[]{-2,2}) put(x,y+3,0,SHROOMLIGHT);
    }

    private void furnish(int floor,boolean forge,int stage,long layout) {
        int y=5*floor+1;
        put(-3,y,3,forge?SMITHING_TABLE:FLETCHING_TABLE);
        put(-3,y,4,forge?STONECUTTER:HAY_BLOCK);
        put(3,y,3,forge?BLAST_FURNACE:TARGET);
        put(3,y,4,forge?CRAFTING_TABLE:SPRUCE_SLAB);
        put(-3,y+2,4,forge?ORANGE_STAINED_GLASS:CYAN_STAINED_GLASS);
        var barrel=barrel(stores(base,floor),false);
        if (barrel==null) return;
        if (forge) {
            barrel.setItem(0,Equipment.guard("steel"));
            barrel.setItem(1,new ItemStack(Items.LEATHER,1+(int)((layout>>>2)&1)));
            barrel.setItem(2,Materials.STEEL_INGOT.toStack(stage));
        } else {
            barrel.setItem(0,new ItemStack(Items.ARROW,5+(int)((layout>>>3)&7)));
            barrel.setItem(1,new ItemStack(Items.BREAD,2+(int)((layout>>>6)&1)));
        }
        barrel.setChanged();
    }

    private BarrelBlockEntity barrel(BlockPos pos,boolean reward) {
        if (!world.setBlock(pos,BARREL.defaultBlockState(),Block.UPDATE_CLIENTS)
                || !(world.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) return null;
        if (reward) barrel.getPersistentData().putLong(CACHE,base.asLong());
        barrel.setChanged();
        return barrel;
    }

    static BlockPos stores(BlockPos base,int floor) { return base.offset(-3,5*floor+1,-3); }

    static BlockPos cache(BlockPos base,int gate) { return base.offset((gate&1)==1?4:-4,5*gate+1,4); }

    static void unlock(WorldGenLevel world,BlockPos base) {
        var rung=LADDER.defaultBlockState().setValue(LadderBlock.FACING,Direction.NORTH);
        for (int y=1;y<=10;y++) {
            var point=base.offset(-1,y,-6);
            if (world.getBlockState(point).isAir() && rung.canSurvive(world,point))
                world.setBlock(point,rung,Block.UPDATE_CLIENTS);
        }
    }
}
