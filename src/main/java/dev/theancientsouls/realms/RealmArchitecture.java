package dev.theancientsouls.realms;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import static net.minecraft.world.level.block.Blocks.*;
import static dev.theancientsouls.realms.RealmLayout.*;

/** Column sampling keeps vaults, piers and roofs independent of neighbouring slice order. */
final class RealmArchitecture {
    private static final Block[] STONE={PRISMARINE_BRICKS,POLISHED_BLACKSTONE_BRICKS,END_STONE_BRICKS};
    private static final Block[] TRIM={DARK_PRISMARINE,RED_NETHER_BRICKS,PURPUR_BLOCK};
    private static final Block[] GLASS={LIGHT_BLUE_STAINED_GLASS,ORANGE_STAINED_GLASS,PURPLE_STAINED_GLASS};
    private static final Block[] LIGHT={SEA_LANTERN,SHROOMLIGHT,PEARLESCENT_FROGLIGHT};
    private static final Block[] PILLAR={POLISHED_DIORITE,POLISHED_BASALT,PURPUR_PILLAR};
    private static final BlockState LADDER_NORTH=LADDER.defaultBlockState().setValue(LadderBlock.FACING,Direction.NORTH);
    // Vanilla gates force a solid material even when open (FlowingFluid checks blocksMotion).
    // The walkable outer sill stops a ceiling lavafall from running down the access bridge.
    private static final BlockState SLUICE=WARPED_FENCE_GATE.defaultBlockState().setValue(BlockStateProperties.OPEN,true);
    private RealmArchitecture() {}

    static BlockState entrance(RealmLayout plan,int x,int y,int z) {
        int t=plan.site.kind()-1,dx=x+16,dz=z+16,a=Math.abs(dx),b=Math.abs(dz),r=Math.max(a,b);
        int h=y-plan.height;
        if (y>=0 && h<0 && r==0) return LADDER_NORTH;
        if (y>=0 && h<0 && dx==0 && dz==1) return PILLAR[t].defaultBlockState();
        if (y>=5 && h< -1 && r<=1) return (y%6==0 ? LIGHT[t] : GLASS[t]).defaultBlockState();
        if (t==0 && y>=6 && h< -1 && r==2 && (a+b==4 || y%6==0))
            return (y%6==0 ? TRIM[t] : PILLAR[t]).defaultBlockState();
        if (dz< -4 && a<=2) {
            // Grab the lowest rung while swimming. The dry descent is separate from ocean water.
            if (t==0 && dz==-12 && a==0 && h>=-4 && h<0) return LADDER_NORTH;
            if (t==0 && dz==-11 && a==0 && h>=-4 && h<0) return STONE[t].defaultBlockState();
            if (h== -1) return (a==2 ? TRIM[t] : STONE[t]).defaultBlockState();
            if (h>=0) {
                if (a==2 && h<=1) return (h==1 && b%3==0 ? LIGHT[t] : TRIM[t]).defaultBlockState();
                if (t==1 && (a==2 && h<=4 || h==4)) return (h==4 ? BLACKSTONE : ORANGE_STAINED_GLASS).defaultBlockState();
                if (t==1 && dz==-12 && h<=3) return h==3 ? BLACKSTONE.defaultBlockState() : SLUICE;
                return AIR.defaultBlockState();
            }
        }
        if (r>4 || h< -1) return null;
        if (h==-1) return (r==4 ? TRIM[t] : a==b && r==2 ? LIGHT[t] : STONE[t]).defaultBlockState();
        if (r==4 && h<=1 && !(dz==-4 && a<2)) return TRIM[t].defaultBlockState();
        if (t==1 && dz==4 && h<=3) return ORANGE_STAINED_GLASS.defaultBlockState();
        return switch (t) {
            case 0 -> tideGate(a,b,h,plan.site.variant());
            case 1 -> furnaceGate(a,b,h,plan.site.variant());
            default -> starGate(a,b,h,plan.site.variant());
        };
    }

    private static BlockState tideGate(int a,int b,int h,int variant) {
        // A scalloped, hollow crown carried by four pearl-lit columns.
        if (a==3 && b==3 && h<=4) return (h==3 ? SEA_LANTERN : POLISHED_DIORITE).defaultBlockState();
        if (h==3 && Math.max(a,b)==3 && Math.min(a,b)==2) return DARK_PRISMARINE.defaultBlockState();
        if (h==4 && a+b>=4 && a+b<=6) return (a==0 || b==0 ? SEA_LANTERN : PRISMARINE_BRICKS).defaultBlockState();
        if (h==5 && a+b>=2 && a+b<=3) return (variant==0 ? CYAN_STAINED_GLASS : DARK_PRISMARINE).defaultBlockState();
        if (h==6 && a+b<=1) return (a+b==0 ? SEA_LANTERN : DARK_PRISMARINE).defaultBlockState();
        return AIR.defaultBlockState();
    }

    private static BlockState furnaceGate(int a,int b,int h,int variant) {
        if (a>=3 && b<=3) {
            if (h>=5 && b!=3) return AIR.defaultBlockState();
            if (a==3 && b==3 && h==5) return SHROOMLIGHT.defaultBlockState();
            return (h==0 || h==4 || h==6 ? CHISELED_POLISHED_BLACKSTONE : b%2==0 ? RED_NETHER_BRICKS
                    : POLISHED_BASALT).defaultBlockState();
        }
        if (b==4 && a>=2 && h<=4) return (h==2 ? SHROOMLIGHT : BLACKSTONE).defaultBlockState();
        if (h==4 || h==3 && a==2) return (a==0 && b%2==variant ? SHROOMLIGHT : POLISHED_BLACKSTONE_BRICKS).defaultBlockState();
        return AIR.defaultBlockState();
    }

    private static BlockState starGate(int a,int b,int h,int variant) {
        int span=variant==0 ? 3 : 2;
        if (b==span && a==3 && h<=3) return (h==2 ? PEARLESCENT_FROGLIGHT : PURPUR_PILLAR).defaultBlockState();
        if (b==span && h>=3 && (h+a==6 || h+a==5)) return (a==0 ? AMETHYST_BLOCK : END_STONE_BRICKS).defaultBlockState();
        if (h==5 && a==0 && b>1 && b<span) return PURPUR_PILLAR.defaultBlockState();
        if (a+b<=1 && h==5) return (a+b==0 ? PEARLESCENT_FROGLIGHT : PURPLE_STAINED_GLASS).defaultBlockState();
        return AIR.defaultBlockState();
    }

    static BlockState interior(RealmLayout plan,int role,int x,int y,int z) {
        int t=plan.site.kind()-1;
        int a=Math.abs(x),b=Math.abs(z),r=Math.max(a,b);
        boolean corner=a>=12 && b>=12;
        int u=corner ? Math.abs(a-16) : a,v=corner ? Math.abs(b-16) : b;
        int ring=Math.max(u,v);
        boolean junction=(x&3)==0 && (z&3)==0;
        if (y< -1) {
            if (t==0) return y==-2 && role>=GALLERY ? PRISMARINE.defaultBlockState() : null;
            if (t==1) {
                if (role==BRIDGE && (x+z)%5==0 && y==-2) return MAGMA_BLOCK.defaultBlockState();
                if (role==HALL || role==GALLERY || junction) return (y==-3 ? BLACKSTONE : BASALT).defaultBlockState();
                return null;
            }
            if (role==HALL && ring<=y+6 || role==GALLERY && y>=-3)
                return (y==-5 ? AMETHYST_BLOCK : END_STONE).defaultBlockState();
            return null;
        }
        if (y==-1) {
            if (role==HALL && ring==0 && (r==0 || x>0 || z>0)) return LODESTONE.defaultBlockState();
            if (role==COOL) return SMOOTH_BASALT.defaultBlockState();
            if (role==HALL && (ring==(corner ? 3 : 5) || u==v && u==1))
                return (u==v ? LIGHT[t] : TRIM[t]).defaultBlockState();
            if (role==BRIDGE && t==1 && (x+z)%5==0) return ORANGE_STAINED_GLASS.defaultBlockState();
            if (role==BRIDGE && junction) return LIGHT[t].defaultBlockState();
            if (role==EDGE || role==GALLERY && (x+z)%3==0) return TRIM[t].defaultBlockState();
            return STONE[t].defaultBlockState();
        }
        if (y<5) {
            if (role==EDGE) {
                if (z==-21 && x>=-18 && x<=-14) return STONE[t].defaultBlockState();
                if (y==0) return TRIM[t].defaultBlockState();
                if (t==2 && y>=2 && ((x+z)&3)!=0) return AIR.defaultBlockState();
                if ((x+z)%4==0) return (y==2 ? LIGHT[t] : PILLAR[t]).defaultBlockState();
                return (y==4 ? TRIM[t] : GLASS[t]).defaultBlockState();
            }
            if (role==COOL && y>=3) return BLACKSTONE.defaultBlockState();
            if (x>=-18 && x<=-14 && z==-20) return RealmRooms.controls(x,y);
            return AIR.defaultBlockState();
        }
        if (t==0) {
            if (y>10) return null;
            if (role==HALL) {
                int shell=(corner ? 9 : 10)-ring;
                if (y<shell) return AIR.defaultBlockState();
                if (y==shell || y==shell+1) return (u+v==0 ? SEA_LANTERN : u==v || u*v==0
                        ? DARK_PRISMARINE : LIGHT_BLUE_STAINED_GLASS).defaultBlockState();
            }
            if (y==5) return (junction ? SEA_LANTERN : role==BRIDGE ? CYAN_STAINED_GLASS : PRISMARINE_BRICKS).defaultBlockState();
            return null;
        }
        if (t==1) {
            if (y==5) return (junction ? SHROOMLIGHT : role==BRIDGE ? ORANGE_STAINED_GLASS : BLACKSTONE).defaultBlockState();
            // Staggered smelter stacks at the forge courts and flared central chimneys.
            if (role==HALL && u>=2 && u<=3 && v>=2 && v<=3) {
                if (y==13) return SHROOMLIGHT.defaultBlockState();
                if (y==9 || y==12 || y==14) return CHISELED_POLISHED_BLACKSTONE.defaultBlockState();
                return RED_NETHER_BRICKS.defaultBlockState();
            }
            if (role==HALL && y<=8 && ring<=2) return (y==8 ? SHROOMLIGHT : POLISHED_BASALT).defaultBlockState();
            return null;
        }
        // Seat the arch ring on the parapet piers, never in the clear combat footprint.
        if (role==EDGE && y==5 && ((x+z)&3)==0
                && (r==7 || Math.max(Math.abs(a-16),Math.abs(b-16))==5)) return PURPUR_PILLAR.defaultBlockState();
        if (role==HALL) {
            int half=corner ? 4 : 6;
            if (ring==half && y==5) return PURPUR_BLOCK.defaultBlockState();
            if (u==v && u==0 && y>=10 && y<=12)
                return (y==11 ? PEARLESCENT_FROGLIGHT : AMETHYST_BLOCK).defaultBlockState();
            if (u==0 || v==0) {
                if (ring==half && y<=14-half || ring+y==14 || ring+y==13) return (ring==1 ? PEARLESCENT_FROGLIGHT
                        : ring%2==0 ? PURPUR_BLOCK : END_STONE_BRICKS).defaultBlockState();
            }
        }
        return AIR.defaultBlockState();
    }
}
