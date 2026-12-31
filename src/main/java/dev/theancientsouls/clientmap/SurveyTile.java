package dev.theancientsouls.clientmap;

import java.util.BitSet;

/** One 256-square sheet. Zero is unknown, one is surveyed End void. No client classes here. */
final class SurveyTile {
    static final int SIZE = 256, AREA = SIZE * SIZE, FADE = 8, LIMIT = 30_000_000;
    private static final int[] BAYER = {0,8,2,10,12,4,14,6,3,11,1,9,15,7,13,5};
    static final short VOID = Short.MIN_VALUE;
    final int x, z;
    final byte[] ink = new byte[AREA];
    final short[] height = new short[AREA];
    final BitSet known = new BitSet(AREA);
    long revision, saved;

    SurveyTile(int x,int z) { this.x=x; this.z=z; }
    static boolean inBounds(int x,int z) {
        return x>=-LIMIT && x<LIMIT && z>=-LIMIT && z<LIMIT;
    }
    static int index(int x,int z) { return (z&255)*SIZE + (x&255); }
    static long key(int x,int z) { return ((long)x<<32) | (z&0xffffffffL); }
    static boolean show(int x,int z,int distance) {
        return distance>0 && (distance>FADE || BAYER[(z&3)*4+(x&3)] < 2*distance-1);
    }

    boolean put(int x,int z,int code,int y) {
        int i=index(x,z);
        if ((ink[i]&255)==code && height[i]==y) return false;
        ink[i]=(byte)code;
        height[i]=(short)y;
        known.set(i);
        revision++;
        return true;
    }

    SurveyTile snapshot() {
        var copy=new SurveyTile(x,z);
        System.arraycopy(ink,0,copy.ink,0,AREA);
        System.arraycopy(height,0,copy.height,0,AREA);
        copy.known.or(known);
        copy.revision=revision;
        return copy;
    }
}
