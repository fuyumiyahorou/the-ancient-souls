package dev.theancientsouls.golden.court;

import java.util.function.BiFunction;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Blocks;

/** Noise-only survey. No neighbour chunks, random walks or vertical scans of the bedrock roof. */
final class CourtSurvey {
    private CourtSurvey() {}

    @Nullable static CourtSite choose(BlockPos seat, long seed, BiFunction<Integer,Integer,NoiseColumn> columns,
            Predicate<CourtSite> accepted) {
        int floor=seat.getY();
        var center=columns.apply(seat.getX(),seat.getZ());
        if (!sea(center,floor) || !clear(center,floor,22)) return null;
        // All four approaches use this same palace footprint.
        for (int u:new int[]{-11,11}) for (int v:new int[]{-11,11})
            if (!clear(columns.apply(seat.getX()+u,seat.getZ()+v),floor,12)) return null;
        for (int turn=0;turn<4;turn++) {
            var direction=Direction.from2DDataValue(((int)seed+turn)&3);
            var axis=new CourtSite(seat,direction,CourtSite.MIN_SPAN,0,seed);
            if (!basin(axis,columns)) continue;
            for (int v=CourtSite.MIN_SPAN;v<=CourtSite.MAX_SPAN;v+=3) {
                var bank=sample(axis,columns,0,v);
                int rise=landing(bank,floor);
                if (rise==Integer.MIN_VALUE) continue;
                var plan=new CourtSite(seat,direction,v,rise,seed);
                // Require a real shore at the end, not just one isolated outcrop.
                if (!walkable(sample(axis,columns,0,v+1),floor+rise)
                        || !walkable(sample(axis,columns,0,v+2),floor+rise)
                        || !walkable(sample(axis,columns,2,v+1),floor+rise)
                        || !walkable(sample(axis,columns,-2,v+1),floor+rise)) continue;
                if (crossing(plan,columns) && accepted.test(plan)) return plan;
                break;
            }
        }
        return null;
    }

    private static NoiseColumn sample(CourtSite site, BiFunction<Integer,Integer,NoiseColumn> columns, int u, int v) {
        var p=site.at(u,0,v);
        return columns.apply(p.getX(),p.getZ());
    }

    private static boolean sea(NoiseColumn column,int feet) {
        return column.getBlock(feet-5).is(Blocks.LAVA) && column.getBlock(feet-4).isAir();
    }

    private static boolean clear(NoiseColumn column,int feet,int height) {
        for (int i=0;i<height;i++) if (!column.getBlock(feet+i).isAir()) return false;
        return true;
    }

    private static boolean basin(CourtSite site,BiFunction<Integer,Integer,NoiseColumn> columns) {
        int lava=0,y=site.seat().getY();
        for (int v:new int[]{-10,15,37}) for (int u:new int[]{-24,0,24}) {
            var col=sample(site,columns,u,v);
            if (!clear(col,y,9)) return false;
            if (sea(col,y)) lava++;
        }
        return lava>=7;
    }

    private static boolean walkable(NoiseColumn column,int feet) {
        for (int dy=0;dy<=2;dy++) {
            int y=feet+(dy==0 ? 0 : dy==1 ? 1 : -1);
            if (column.getBlock(y-1).isSolid() && clear(column,y,4)) return true;
        }
        return false;
    }

    private static int landing(NoiseColumn column,int floor) {
        for (int rise=-4;rise<=6;rise++)
            if (column.getBlock(floor+rise-1).isSolid() && clear(column,floor+rise,5)) return rise;
        return Integer.MIN_VALUE;
    }

    private static boolean crossing(CourtSite site,BiFunction<Integer,Integer,NoiseColumn> columns) {
        int sea=0;
        for (int v=CourtSite.GATE+1;v<site.span();v+=4) {
            var mid=sample(site,columns,0,v);
            if (sea(mid,site.seat().getY())) sea++;
            for (int u:new int[]{0,-3,3}) {
                var col=u==0 ? mid : sample(site,columns,u,v);
                // A short bank lip can be cut back. Never bore through a cliff or a low ceiling.
                if (!clear(col,site.seat().getY()+site.ramp(v)+2,4)) return false;
            }
        }
        return sea>=3;
    }
}
