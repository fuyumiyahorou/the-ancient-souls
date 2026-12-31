package dev.theancientsouls.delve;

import java.util.Arrays;
import java.util.SplittableRandom;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.RandomSupport;

/** A tree on a 15 × 15 lattice, with extra cycles. All six halls are excluded from the tree,
 * so no locked encounter can cut access to another. The parent edges lead back to the entry. */
final class DelveMaze {
    private static final int SIDE=15;
    private static final Direction[] DIRS={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private final boolean[] open=new boolean[65*65];
    private final Direction[] back=new Direction[SIDE*SIDE];
    final long salt;
    final int rank;
    int loops;

    DelveMaze(long seed,int rank) {
        this(seed,rank,true);
    }

    DelveMaze(long seed,int rank,boolean carved) {
        this.rank=rank;
        salt=salt(seed,rank);
        var random=new SplittableRandom(salt);
        var stack=new int[SIDE*SIDE];
        var choices=new Direction[4];
        int depth=0;
        int start=cell(-16,-24);
        stack[0]=start;
        back[start]=Direction.WEST;
        while (depth>=0) {
            int node=stack[depth];
            int x=(node%SIDE-7)*4,z=(node/SIDE-7)*4;
            int count=0;
            for (var direction : DIRS) {
                int nx=x+4*direction.getStepX(),nz=z+4*direction.getStepZ();
                if (available(nx,nz) && back[cell(nx,nz)]==null) choices[count++]=direction;
            }
            if (count==0) {
                depth--;
                continue;
            }
            var step=choices[random.nextInt(count)];
            int next=cell(x+4*step.getStepX(),z+4*step.getStepZ());
            back[next]=step.getOpposite();
            stack[++depth]=next;
            link(x,z,step);
        }
        for (int x=-28;x<=28;x+=4) for (int z=-28;z<=28;z+=4) {
            if (!available(x,z)) continue;
            rect(x,z,1,1);
            for (int i=1;i<=2;i++) {
                var d=DIRS[i];
                int nx=x+4*d.getStepX(),nz=z+4*d.getStepZ();
                if (available(nx,nz) && !walk((x+nx)/2,(z+nz)/2) && random.nextInt(8)<rank) {
                    link(x,z,d);
                    loops++;
                }
            }
        }
        hall(0,0,6);
        hall(0,-24,4);
        for (int x : new int[]{-24,24}) for (int z : new int[]{-24,24}) hall(x,z,4);
        if (rank>1) galleries(random);
        else if (carved) {
            // Add a stepped nave around three existing return nodes. No parent edge is removed.
            for (int[] point:new int[][]{{-24,0},{24,0},{0,24}}) {
                rect(point[0],point[1],4,2);
                rect(point[0],point[1],2,4);
            }
        }
    }

    private static int cell(int x,int z) { return (z/4+7)*SIDE+(x/4+7); }
    private static boolean available(int x,int z) {
        int a=Math.abs(x),b=Math.abs(z);
        return a<=28 && b<=28 && !(a>=20 && b>=20)
                && !(a<=4 && (b<=4 || z<=-20));
    }

    private void rect(int x,int z,int dx,int dz) {
        for (int row=z-dz;row<=z+dz;row++) {
            int offset=(row+32)*65+x+32;
            Arrays.fill(open,offset-dx,offset+dx+1,true);
        }
    }

    private void link(int x,int z,Direction d) {
        int dx=d.getStepX(),dz=d.getStepZ();
        rect(x+2*dx,z+2*dz,Math.abs(dz),Math.abs(dx));
    }

    private void hall(int x,int z,int half) {
        rect(x,z,half,half);
        for (var d : DIRS) {
            int dx=d.getStepX(),dz=d.getStepZ();
            if (!available(x+8*dx,z+8*dz)) continue;
            rect(x+5*dx,z+5*dz,dx==0 ? 1 : 3,dz==0 ? 1 : 3);
        }
    }

    private void galleries(SplittableRandom random) {
        // Extended foundry aisles vs. interconnected octagonal observatories.
        for (int[] point : new int[][]{{-24,0},{24,0},{0,24},{-12,-12},{12,-12},{-12,12},{12,12}}) {
            int x=point[0],z=point[1];
            if (rank==2) {
                boolean along=random.nextBoolean();
                rect(x,z,along ? 5 : 3,along ? 3 : 5);
            } else {
                int size=random.nextBoolean() ? 4 : 5;
                for (int dz=-size;dz<=size;dz++) rect(x,z+dz,halfWidth(size,dz),0);
            }
        }
    }

    static int halfWidth(int size,int dz) { return size-Math.max(0,Math.abs(dz)-2); }

    boolean walk(int x,int z) {
        return Math.abs(x)<=32 && Math.abs(z)<=32 && open[(z+32)*65+x+32];
    }

    Direction exit(int x,int z) {
        if ((x&3)!=0 || (z&3)!=0 || !available(x,z)) return null;
        return back[cell(x,z)];
    }

    static long salt(long seed,int rank) { return RandomSupport.mixStafford13(seed+0x4c41425952494e54L*rank); }

    int variation(int x,int z) {
        return (int)RandomSupport.mixStafford13(salt+x*341873128712L+z*132897987541L);
    }
}
