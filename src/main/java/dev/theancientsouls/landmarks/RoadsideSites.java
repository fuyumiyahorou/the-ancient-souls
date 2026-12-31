package dev.theancientsouls.landmarks;

import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.RandomSupport;

/** Seed-only arbitration. Never read neighbours or depend on their decoration order. */
public final class RoadsideSites {
    private RoadsideSites() {}

    private static long roll(long seed,int rx,int rz) {
        return RandomSupport.mixStafford13(seed + rx*341873128712L + rz*132897987541L + 0x5741594641524552L);
    }

    // Keep the old jitter except when two opposing edge rolls are only three chunks apart.
    // Move the western/northern one inward. Diagonal neighbours are already >= sqrt(18) apart.
    private static long court(long seed,int rx,int rz) {
        long bits=roll(seed,rx,rz);
        int x=1+(int)(bits&3),z=1+(int)(bits>>>2&3);
        if (x==4 && (roll(seed,rx+1,rz)&3)==0) x--;
        if (z==4 && (roll(seed,rx,rz+1)>>>2&3)==0) z--;
        return ChunkPos.asLong(rx*6+x,rz*6+z);
    }

    public static boolean courtyard(long seed,int cx,int cz) {
        return ChunkPos.asLong(cx,cz)==court(seed,Math.floorDiv(cx,6),Math.floorDiv(cz,6));
    }

    /** Charts still need the pre-0.56 three-chunk grid, even at sites now too close together. */
    public static boolean legacyWaypoint(long seed,int cx,int cz) {
        long bits=RandomSupport.mixStafford13(seed ^ ChunkPos.asLong(Math.floorDiv(cx,3),Math.floorDiv(cz,3))
                ^ 0x4b5335859ff525adL);
        return Math.floorMod(cx,3)==(bits&1) && Math.floorMod(cz,3)==(bits>>>16&1);
    }

    private static boolean gap(long seed,int cx,int cz) {
        if (!legacyWaypoint(seed,cx,cz)) return false;
        for (int rx=Math.floorDiv(cx-3,6);rx<=Math.floorDiv(cx+3,6);rx++)
            for (int rz=Math.floorDiv(cz-3,6);rz<=Math.floorDiv(cz+3,6);rz++) {
                long c=court(seed,rx,rz);
                int dx=ChunkPos.getX(c)-cx,dz=ChunkPos.getZ(c)-cz;
                if (dx*dx+dz*dz<16) return false;
            }
        return true;
    }

    public static boolean waypoint(long seed,int cx,int cz) {
        if (courtyard(seed,cx,cz)) return true;
        if (!gap(seed,cx,cz)) return false;
        // Only a local priority maximum may fill an unusually wide gap between courts.
        long rank=RandomSupport.mixStafford13(seed ^ ChunkPos.asLong(cx,cz));
        for (int dx=-3;dx<=3;dx++) for (int dz=-3;dz<=3;dz++) {
            if (dx*dx+dz*dz>=16 || dx==0 && dz==0) continue;
            if (RandomSupport.mixStafford13(seed ^ ChunkPos.asLong(cx+dx,cz+dz))>rank
                    && gap(seed,cx+dx,cz+dz)) return false;
        }
        return true;
    }

    static boolean surfaceTomb(long seed,int cx,int cz,int featureIndex) {
        // The placed feature has already passed its own rarity filter. Keep only the lowest
        // roll within two chunks, then yield to nearby roadside sites regardless of terrain.
        if (!DungeonSpacing.allows(seed,cx,cz,featureIndex,1)) return false;
        for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++)
            if (waypoint(seed,cx+dx,cz+dz)) return false;
        return true;
    }

    private static int fallback(long seed,int cx,int cz) {
        return Math.floorMod(RandomSupport.mixStafford13(seed ^ ChunkPos.asLong(cx,cz) ^ 0x5348454c544552L),12);
    }

    public static boolean stop(long seed,int cx,int cz) {
        return fallback(seed,cx,cz)<4 && courtyard(seed,cx,cz);
    }

    public static boolean compact(long seed,int cx,int cz) {
        int roll=fallback(seed,cx,cz);
        return roll>=4 && roll<6 && waypoint(seed,cx,cz);
    }
}
