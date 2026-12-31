package dev.theancientsouls.realms;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;

import static net.minecraft.world.level.block.Blocks.*;

/** New starts only. The shaft, lava seal, landing, controls and all five clear combat blocks
 * remain owned by RealmArchitecture. Each selection depends only on the frozen plan. */
final class RealmArcades {
    private RealmArcades() {}

    static BlockState port(RealmLayout plan,int x,int h,int z) {
        if (h< -2 || h>6) return null;
        int a=Math.abs(x);
        if (a<=1 && z<=0 || Math.abs(z)>4 && z>0) return null;
        Direction inward=x<0?Direction.EAST:Direction.WEST;
        return switch (plan.site.kind()) {
            case 1 -> harbor(a,h,z,inward);
            case 2 -> smelter(a,h,z,inward);
            default -> orrery(a,h,z,inward);
        };
    }

    // Two raised shell fins wrap around a lantern well. The seaward arms are mooring dolphins.
    private static BlockState harbor(int a,int h,int z,Direction inward) {
        int b=Math.abs(z);
        if (z< -4) {
            if (a==3 && (z==-10 || z==-6) && h<=2)
                return (h==2?SEA_LANTERN:h==-1?DARK_PRISMARINE:PRISMARINE_BRICKS).defaultBlockState();
            if (a==2 && z==-8 && h>1 && h<=3)
                return (h==3?SEA_LANTERN:POLISHED_DIORITE).defaultBlockState();
            return null;
        }
        if (a>=4 && a+b<=7) {
            if (h==-2) return DARK_PRISMARINE.defaultBlockState();
            if (h==-1) return (a+b==7?PRISMARINE:PRISMARINE_BRICKS).defaultBlockState();
            int crest=7-a-b;
            if (h>=0 && h<=crest)
                return (h==crest?SEA_LANTERN:b==0?DARK_PRISMARINE:CYAN_STAINED_GLASS).defaultBlockState();
            if (h==crest+1) return step(PRISMARINE_BRICK_STAIRS,inward,false);
        }
        if (a==3 && b<=2 && h==3) return step(DARK_PRISMARINE_STAIRS,inward.getOpposite(),true);
        if (a==2 && b==2 && h==3) return SEA_LANTERN.defaultBlockState();
        return null;
    }

    // The flues cantilever from stepped basalt feet. Nothing cuts the old bridge or opens
    // a single air cell in the lava-facing glass wall.
    private static BlockState smelter(int a,int h,int z,Direction inward) {
        if (z< -4) {
            if (a==3 && (z==-11 || z==-7) && h<=4)
                return (h==3?SHROOMLIGHT:h==0 || h==4?CHISELED_POLISHED_BLACKSTONE:POLISHED_BASALT).defaultBlockState();
            if (a==2 && (z==-11 || z==-7) && h==5)
                return step(POLISHED_BLACKSTONE_BRICK_STAIRS,inward,false);
            return null;
        }
        int b=Math.abs(z);
        if (a==5 && b<=3 && h>=-2 && h<=1) return (h==1?RED_NETHER_BRICKS:BLACKSTONE).defaultBlockState();
        if (a==5 && b<=2 && h==2) return step(NETHER_BRICK_STAIRS,inward,false);
        if (a==6 && b==3 && h<=5) return (h==4?SHROOMLIGHT:h==5 || h==1
                ?CHISELED_POLISHED_BLACKSTONE:POLISHED_BASALT).defaultBlockState();
        if (a==5 && b==3 && h>=2 && h<=5)
            return (h==3?ORANGE_STAINED_GLASS:RED_NETHER_BRICKS).defaultBlockState();
        if (a==7 && b==3 && h<=0) return h==0?step(POLISHED_BLACKSTONE_STAIRS,inward,false):BASALT.defaultBlockState();
        if (a==3 && b==3 && h==6) return SOUL_CAMPFIRE.defaultBlockState();
        if (a==2 && b<=2 && h==3) return CHISELED_POLISHED_BLACKSTONE.defaultBlockState();
        return null;
    }

    // Two intersecting arcs. The paired counterweights taper inwards toward the approach.
    private static BlockState orrery(int a,int h,int z,Direction inward) {
        if (z< -4) {
            if (a==2 && (z==-6 || z==-11) && h>=2 && h<=3)
                return (h==3?PEARLESCENT_FROGLIGHT:PURPUR_PILLAR).defaultBlockState();
            if (a==3 && z==-6 && h>=-1 && h<=1) return PURPUR_BLOCK.defaultBlockState();
            return null;
        }
        int b=Math.abs(z);
        if (a>=5 && a+b<=7 && h==-1) return (b==0?PURPUR_BLOCK:END_STONE_BRICKS).defaultBlockState();
        if (b==0 && a>=3) {
            if (a>=5 && h>=0 && h<=2) return (a==6 && h==1?PEARLESCENT_FROGLIGHT:PURPUR_PILLAR).defaultBlockState();
            if (a+h==9 || a+h==10) return (a==5?AMETHYST_BLOCK:END_STONE_BRICKS).defaultBlockState();
        }
        if (a==5 && b==1 && h<=1 && h>=0) return step(PURPUR_STAIRS,inward,h==1);
        if (a==2 && b==0 && h==6 || a+b==1 && z==1 && h==6) return PURPUR_BLOCK.defaultBlockState();
        return null;
    }

    private static BlockState step(Block block,Direction direction,boolean top) {
        return block.defaultBlockState().setValue(StairBlock.FACING,direction).setValue(StairBlock.HALF,top?Half.TOP:Half.BOTTOM);
    }

    static boolean bench(RealmLayout plan,int x,int z) {
        int a=Math.abs(x),b=Math.abs(z);
        int axis=plan.site.variant()==0?1:-1;
        return switch (plan.site.kind()) {
            case 1 -> Math.abs(a-22)==2 && b==2 || a==2 && Math.abs(b-22)==2;
            case 2 -> Math.abs(a-23)==2 && Math.abs(z-(x*axis>0?0:8))==2;
            default -> Math.abs(a-23)==2 && Math.abs(z+4*axis*Integer.signum(x))==2
                    || Math.abs(b-23)==2 && Math.abs(x-4*axis*Integer.signum(z))==2;
        };
    }

    static BlockState room(RealmLayout plan,int role,int x,int y,int z) {
        int kind=plan.site.kind();
        if (role==RealmLayout.GALLERY) {
            if (bench(plan,x,z)) {
                if (kind==1) {
                    if (y==0) return ((x+z)%4==0?CARTOGRAPHY_TABLE:PRISMARINE_BRICKS).defaultBlockState();
                    if (y==1) return LIGHT_BLUE_STAINED_GLASS.defaultBlockState();
                    if (y==2) return SEA_LANTERN.defaultBlockState();
                } else if (kind==2) {
                    if (y==0) return (x*z>0?BLAST_FURNACE:SMITHING_TABLE).defaultBlockState();
                    if (y>=2 && y<=4) return (y==2?SHROOMLIGHT:POLISHED_BASALT).defaultBlockState();
                } else if (y>=0 && y<=5) return (y==0?BOOKSHELF:y==2?PEARLESCENT_FROGLIGHT:
                        y==5?AMETHYST_BLOCK:PURPUR_PILLAR).defaultBlockState();
            }
            if (y==4 && (x+z)%4==0 && kind!=3)
                return (kind==1?DARK_PRISMARINE:CHISELED_POLISHED_BLACKSTONE).defaultBlockState();
        }
        if (role==RealmLayout.BRIDGE && y==4 && (x+z)%5==0 && kind!=3)
            return (kind==1?SEA_LANTERN:SHROOMLIGHT).defaultBlockState();
        if (role!=RealmLayout.HALL || x< -10 && z< -10) return null;
        int a=Math.abs(x),b=Math.abs(z);
        boolean side=a>=12 && b>=12;
        int u=side?Math.abs(a-16):a,v=side?Math.abs(b-16):b;
        int radius=side?4:6,r=Math.max(u,v);
        if (y==-1 && r>1 && r<radius-1 && (u==v || u*v==0)) {
            Block rune=switch(kind) {
                case 1 -> u==v?PRISMARINE:SEA_LANTERN;
                case 2 -> u==v?RED_NETHER_BRICKS:CHISELED_POLISHED_BLACKSTONE;
                default -> u==v?AMETHYST_BLOCK:PURPUR_PILLAR;
            };
            return rune.defaultBlockState();
        }
        if (kind==1 && y==5 && r==radius && Math.min(u,v)==2) return SEA_LANTERN.defaultBlockState();
        if (kind==2 && y>=6 && y<=10 && r==radius && Math.min(u,v)==2)
            return (y==10?SHROOMLIGHT:y==8?RED_NETHER_BRICKS:POLISHED_BASALT).defaultBlockState();
        if (kind==3 && y>=5 && r==radius && u==v && y<=8)
            return (y==8?PEARLESCENT_FROGLIGHT:y==7?AMETHYST_BLOCK:PURPUR_PILLAR).defaultBlockState();
        return null;
    }
}
