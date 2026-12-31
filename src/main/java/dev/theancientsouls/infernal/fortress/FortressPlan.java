package dev.theancientsouls.infernal.fortress;

import static net.minecraft.world.level.block.Blocks.*;

import java.util.SplittableRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Four covered approaches, a patrol ring and four bastions around the aerial arena. */
final class FortressPlan {
    static final int YARD=0, ARMORY=1, MAGAZINE=2, INFIRMARY=3, FORGE=4;
    private static final Block[] INLAY={RED_NETHER_BRICKS,IRON_BLOCK,CHISELED_NETHER_BRICKS,
            CRIMSON_PLANKS,SMOOTH_BASALT};
    private static final Block[] BENCH={NETHER_BRICKS,SMITHING_TABLE,FLETCHING_TABLE,
            RED_MUSHROOM_BLOCK,BLAST_FURNACE};
    private static final BlockState DOOR=WARPED_FENCE_GATE.defaultBlockState().setValue(BlockStateProperties.OPEN,true);
    private final FortressSite site;
    private final int[] rooms={ARMORY,MAGAZINE,INFIRMARY,FORGE};
    private final boolean eastWest;
    private final int[] guardSide=new int[4];

    FortressPlan(FortressSite site) {
        this.site=site;
        var random=new SplittableRandom(site.seed());
        for (int i=3;i>=1;i--) {
            int j=random.nextInt(i+1),tmp=rooms[i];
            rooms[i]=rooms[j];
            rooms[j]=tmp;
        }
        eastWest=random.nextBoolean();
        for (int i=0;i<4;i++) guardSide[i]=random.nextBoolean()?1:-1;
    }

    interface Sink {
        void put(BlockPos pos,BlockState state);
        void stock(BlockPos pos,int role);
        void soldier(BlockPos pos,boolean blaze);
    }

    int room(int x,int z) { return rooms[quadrant(x,z)]; }
    private static int quadrant(int x,int z) { return (x<0?2:0)+(z<0?1:0); }

    // Reinforced central hall has a fixed envelope. The diagonal shortcuts trade north/south
    // and east/west approaches, but the four cardinal routes and entire ring are invariant.
    private boolean open(int a,int b) {
        if (Math.max(a,b)<=16 || Math.min(a,b)<=2) return true;
        if (Math.max(a,b)<=29 && Math.max(a,b)>=25) return true;
        if (Math.abs(a-27)<=5 && Math.abs(b-27)<=5) return true;
        int u=eastWest?a:b,v=eastWest?b:a;
        return u<=25 && v<=25 && ((u>=12 && v>=12 && Math.abs(u-v)<=2)
                || (u>=14 && v>=9 && Math.abs(v-12)<=1));
    }

    private static boolean column(int a,int b) {
        return a%9==0 && b%9==0 || a==16 && b==16 || a==31 && b==31;
    }

    void draw(BoundingBox clip,Sink sink) {
        var c=site.center();
        var cursor=new BlockPos.MutableBlockPos();
        for (int x=Math.max(-40,clip.minX()-c.getX());x<=Math.min(40,clip.maxX()-c.getX());x++)
            for (int z=Math.max(-40,clip.minZ()-c.getZ());z<=Math.min(40,clip.maxZ()-c.getZ());z++) {
                int a=Math.abs(x),b=Math.abs(z),r=Math.max(a,b);
                int cross=Math.min(a,b);
                boolean road=open(a,b);
                boolean rim=r==17;
                boolean hall=r<=16;
                int dx=a-27,dz=b-27,edge=Math.max(Math.abs(dx),Math.abs(dz));
                boolean tower=edge<=6;
                boolean fin=r>=18 && r<=20 && (cross==4 || cross==10 || cross==15);
                boolean arch=r>=35 && r<=39 && cross<=5;
                if (!road && !rim && !tower && !fin && !arch
                        && !open(a-1,b) && !open(a+1,b) && !open(a,b-1) && !open(a,b+1)) continue;
                int role=tower?room(x,z):YARD;
                int roof=hall?19+(16-r)/7:tower?switch (role) {
                    case INFIRMARY -> 9+(6-edge)/2;
                    case FORGE -> 9+(6-Math.abs(dx))/2;
                    case MAGAZINE -> 9+(6-Math.abs(dz))/2;
                    default -> 9;
                }:arch?11-cross:6;
                int high=hall || rim?21:tower?16:fin?21:arch?13:7;
                int depth=column(a,b) || arch && cross>=3 || fin || edge==6 && Math.abs(dx)==Math.abs(dz)
                        ? -12 : cross<=3 && r>17 ? -3-Math.max(0,4-Math.abs(r%9-4)) : -2;
                int sign=guardSide[quadrant(x,z)];
                for (int y=Math.max(depth,clip.minY()-c.getY());y<=Math.min(high,clip.maxY()-c.getY());y++) {
                    var at=cursor.setWithOffset(c,x,y,z);
                    if (y==0 && tower && dx==4 && dz==sign*3) {
                        sink.stock(at,role);
                        continue;
                    }
                    Block block;
                    if (y< -2) block=y==-4?CHISELED_POLISHED_BLACKSTONE:POLISHED_BASALT;
                    else if (y== -2) block=BLACKSTONE;
                    else if (y== -1) {
                        if (r==1) block=a==b?CHISELED_NETHER_BRICKS:RED_NETHER_BRICKS;
                        else if (a==0 && b==0 || a==b && a<=16 && a%4==0) block=SHROOMLIGHT;
                        else if (hall && (a==b || a==0 || b==0 || r==15)) block=RED_NETHER_BRICKS;
                        else if (tower && (Math.abs(dx)==4 || Math.abs(dz)==4))
                            block=role==ARMORY?POLISHED_BLACKSTONE_BRICKS:INLAY[role];
                        else block=NETHER_BRICKS;
                    } else if (fin && y<=21-3*(r-18)) {
                        int cap=21-3*(r-18);
                        block=y==cap?SHROOMLIGHT:y==cap-1?CHISELED_NETHER_BRICKS:POLISHED_BASALT;
                    } else if (tower && role==FORGE && dx==-4 && Math.abs(dz)==3 && y>0) {
                        block=y==1?SHROOMLIGHT:y==16?MAGMA_BLOCK:y%4==3?CHISELED_NETHER_BRICKS:RED_NETHER_BRICKS;
                    } else if (y<roof) {
                        if (arch && cross>2) block=cross==3 && y==4?SHROOMLIGHT:
                                cross==5?POLISHED_BASALT:y%4==0?CHISELED_NETHER_BRICKS:RED_NETHER_BRICKS;
                        else if (arch && y>=roof-2 && r%2==1) block=y==roof-1?RED_NETHER_BRICKS:POLISHED_BLACKSTONE_BRICKS;
                        else if (tower && edge==6 && (!road || y>=6)) block=
                                y>1 && y<6 && (Math.abs(dx)==3 || Math.abs(dz)==3)?ORANGE_STAINED_GLASS:wall(x,y,z);
                        else if (!road) block=wall(x,y,z);
                        else if (r==40) {
                            sink.put(at,y<4?DOOR:NETHER_BRICKS.defaultBlockState());
                            continue;
                        } else if (tower && y==0 && dx==-4 && Math.abs(dz)==3) block=BENCH[role];
                        else if (tower && Math.abs(dz)==4 && Math.abs(dx)>=1 && Math.abs(dx)<=3 && y<=1)
                            block=equipment(role,dx,y);
                        else if (tower && Math.abs(dx)==4 && Math.abs(dz)==4)
                            block=y==3?SHROOMLIGHT:POLISHED_BASALT;
                        else block=AIR;
                    } else if (rim && y<=19) {
                        boolean window=cross%5>=1 && cross%5<=3 && y>=9 && y<=16-Math.abs(cross%5-2)*2;
                        block=window ? y%4==0?SHROOMLIGHT:RED_STAINED_GLASS : wall(x,y,z);
                    } else if (hall && y==roof) block=a==b || cross==0?SHROOMLIGHT:
                            cross%5==0?POLISHED_BASALT:r%4==0?RED_NETHER_BRICKS:NETHER_BRICKS;
                    else if (y==roof) block=tower && (edge==6 || dx==0 || dz==0) || arch?RED_NETHER_BRICKS:
                            (a%6==0 && b%6==0)?SHROOMLIGHT:NETHER_BRICKS;
                    else if (tower && edge==6 && Math.abs(dx)==6 && Math.abs(dz)==6)
                        block=y==16?SHROOMLIGHT:POLISHED_BASALT;
                    else if (rim || tower && edge==6 && y<=roof+2) {
                        if ((y==high || y==roof+2) && (a+b)%2==1) continue;
                        block=(a+b)%6==0?CHISELED_NETHER_BRICKS:RED_NETHER_BRICKS;
                    } else if (arch && cross==0 && r%2==1) block=y==13?SHROOMLIGHT:CHISELED_NETHER_BRICKS;
                    else continue;
                    sink.put(at,block.defaultBlockState());
                }
                if (tower && (dx==2 && Math.abs(dz)==2 || dx==-2 && dz==sign*2)) {
                    var feet=c.offset(x,0,z);
                    if (clip.isInside(feet)) sink.soldier(feet,dx==-2);
                }
            }
    }

    private static Block equipment(int role,int dx,int y) {
        return switch (role) {
            case ARMORY -> y==0?POLISHED_BLACKSTONE:Math.abs(dx)==2?DAMAGED_ANVIL:IRON_BARS;
            case MAGAZINE -> y==0?CRIMSON_PLANKS:Math.abs(dx)==2?TARGET:CRIMSON_SLAB;
            case INFIRMARY -> y==0?WARPED_PLANKS:Math.abs(dx)==3?WHITE_WOOL:WARPED_SLAB;
            default -> y==0?POLISHED_BASALT:Math.abs(dx)==2?CAULDRON:POLISHED_BLACKSTONE_SLAB;
        };
    }

    private static Block wall(int x,int y,int z) {
        if (y==2 && Math.floorMod(x+z,5)==0) return SHROOMLIGHT;
        if (y==0 || y%5==4) return CHISELED_POLISHED_BLACKSTONE;
        return (x+z)%3==0?POLISHED_BASALT:NETHER_BRICKS;
    }
}
