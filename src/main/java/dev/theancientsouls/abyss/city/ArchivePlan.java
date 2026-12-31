package dev.theancientsouls.abyss.city;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import static java.lang.Math.abs;
import static net.minecraft.world.level.block.Blocks.*;

/** Rooms below the original city floor. One rune hall, one smithy, an escape passage and a memorial. */
record ArchivePlan(ArchiveSite site) {
    interface Sink {
        void put(BlockPos at,Block block);
        void store(BlockPos at,int chapter);
    }

    // Nine-bit floor inlays: shield, bell, double axe, crown, broken sword, star, mask, tombstone.
    private static final int[][] CRESTS={
            {0x038,0x1c7,0x111,0x111,0x111,0x092,0x054,0x028,0x010},
            {0x010,0x038,0x044,0x082,0x082,0x082,0x1ff,0x010,0x038},
            {0x092,0x1d7,0x1ff,0x1d7,0x092,0x010,0x010,0x010,0x038},
            {0x010,0x111,0x1bb,0x155,0x082,0x0aa,0x082,0x0fe,0x000},
            {0x004,0x00c,0x018,0x000,0x030,0x0e0,0x060,0x0b0,0x100},
            {0x010,0x092,0x054,0x038,0x1ff,0x038,0x054,0x092,0x010},
            {0x0fe,0x183,0x101,0x16d,0x101,0x082,0x044,0x028,0x010},
            {0x038,0x044,0x092,0x0ba,0x092,0x082,0x082,0x1ff,0x000}
    };

    static Block motif(int hero) {
        return switch(hero) {
            case 0 -> POLISHED_ANDESITE;
            case 1 -> CALCITE;
            case 2 -> RED_TERRACOTTA;
            case 3 -> YELLOW_GLAZED_TERRACOTTA;
            case 4 -> CRACKED_STONE_BRICKS;
            case 5 -> BLUE_ICE;
            case 6 -> WHITE_TERRACOTTA;
            default -> TUFF;
        };
    }

    static Block rune(int index) {
        return switch(index) { case 0 -> AMETHYST_BLOCK; case 1 -> CUT_COPPER; default -> LAPIS_BLOCK; };
    }

    private enum Room { ROTUNDA, FORGE, LIBRARY, RUNES, GALLERY, TUNNEL, ROCK }

    private static boolean octagon(int x,int z,int half,int cut) {
        return abs(x)<=half && abs(z)<=half && abs(x)+abs(z)<=half*2-cut;
    }

    // A diagonal cut at each corner leaves natural rock between the vaults.
    // The two loops exchange sides with the seed, keeping the four book sites.
    private static Room room(int x,int z,int hand) {
        int ax=abs(x),az=abs(z);
        if (ax>20 || z< -20 || z>13) return Room.ROCK;
        if (octagon(x,z,7,4)) return Room.ROTUNDA;
        if (octagon(x+15,z,5,2)) return Room.FORGE;
        if (octagon(x-15,z,5,2)) return Room.LIBRARY;
        if (octagon(x,z+15,5,3)) return Room.RUNES;
        if (ax<=1 && z>=-15 || az<=1 && ax<=15) return Room.GALLERY;
        if (z<=0 && z>=-16 && abs(x-hand*15)<=1 || abs(z+15)<=1 && x*hand>=0 && ax<=15
                || abs(z-10)<=1 && ax<=15 && x*hand<=0 || abs(x+hand*15)<=1 && z>=4 && z<=10)
            return Room.TUNNEL;
        // Reading alcoves and an observation bay along the evacuation route.
        if (abs(z+10)<=1 && abs(x-hand*15)<=2 || abs(z-10)<=2 && abs(x+hand*9)<=2)
            return Room.TUNNEL;
        return Room.ROCK;
    }

    private static boolean wall(int x,int z,int hand) {
        return room(x-1,z,hand)!=Room.ROCK || room(x+1,z,hand)!=Room.ROCK
                || room(x,z-1,hand)!=Room.ROCK || room(x,z+1,hand)!=Room.ROCK;
    }

    void draw(BoundingBox clip,Sink out) {
        int hand=(site.seed()&16)==0?1:-1;
        for (int dx=-1;dx<=1;dx++) {
            var below=site.anchor().relative(site.front(),3).relative(site.front().getClockWise(),dx).below();
            if (clip.isInside(below)) out.put(below,DEEPSLATE_TILES);
        }
        for (int x=-21;x<=21;x++) for (int z=-21;z<=23;z++) {
            var floor=site.at(x,0,z);
            if (!clip.isInside(floor)) continue;
            int ax=abs(x),az=abs(z);
            if (ax<=3 && z>=14) {
                shaft(out,floor,ax,z);
                continue;
            }
            var room=room(x,z,hand);
            if (room==Room.ROCK) {
                if (wall(x,z,hand)) {
                    int weather=(int)Math.floorMod(site.seed()+31*x+z*17,11);
                    for (int y=-1;y<=4;y++) {
                        var stone=y==0 || y==3 ? POLISHED_DEEPSLATE : DEEPSLATE_BRICKS;
                        if (weather==1 && y==1) stone=CRACKED_DEEPSLATE_BRICKS;
                        if (weather==2 && y>=0 && y<=1) stone=SCULK;
                        if (weather==5 && y==2) stone=CHISELED_DEEPSLATE;
                        out.put(floor.above(y),stone);
                    }
                }
                continue;
            }
            var tile=DEEPSLATE_TILES;
            if (room==Room.GALLERY || room==Room.TUNNEL || ax<=1 || az<=1)
                tile=(ax==1 || az==1)?CYAN_WOOL:GRAY_WOOL;
            if (room==Room.ROTUNDA) {
                if (ax<=4 && az<=4)
                    tile=(CRESTS[site.hero()][z+4]&(1<<(x+4)))!=0?motif(site.hero()):POLISHED_BLACKSTONE;
                else if (ax+az==8) tile=CHISELED_DEEPSLATE;
            }
            if (az==8 && ax==1 || z==-15 && ax==8 && x*hand>0) tile=OCHRE_FROGLIGHT;
            if (z<=-6 && z>=-8 && abs(x-hand*15)==(-z-6)/2) tile=CHISELED_POLISHED_BLACKSTONE;
            out.put(floor.below(),tile);
            int ceiling=switch (room) {
                case ROTUNDA -> ax+az>=9 ? 3 : 4;
                case FORGE,LIBRARY -> abs(ax-15)+az>=7 ? 3 : 4;
                case RUNES -> ax>=4 ? 3 : 4;
                default -> 3;
            };
            for (int y=0;y<ceiling;y++) out.put(floor.above(y),AIR);
            var cap=ceiling==3?POLISHED_DEEPSLATE:DEEPSLATE_TILES;
            if (room==Room.ROTUNDA && (ax==az || ax+az==7) || ax==15 && az<=4 || z==-17)
                cap=CHISELED_DEEPSLATE;
            if (ax==4 && az==4 || ax==15 && az==3 || ax==3 && z==-15 ||
                    room==Room.TUNNEL && (ax+az)%11==0) cap=OCHRE_FROGLIGHT;
            out.put(floor.above(ceiling),cap);
            switch (room) {
                case ROTUNDA -> {
                    // Four paired rib arches point out the radial doorways.
                    if (ax==6 && az==3 || ax==3 && az==6) {
                        out.put(floor,CHISELED_DEEPSLATE);
                        out.put(floor.above(),POLISHED_BASALT);
                        out.put(floor.above(2),POLISHED_BASALT);
                    }
                    if (ax==6 && az<=2 || az==6 && ax<=2)
                        out.put(floor.above(3),ax+az==6 ? OCHRE_FROGLIGHT : POLISHED_BLACKSTONE_BRICKS);
                    if (ax==5 && az==5) out.put(floor,SCULK);
                }
                case FORGE -> forge(out,floor,x,z);
                case LIBRARY -> library(out,floor,x,z);
                case RUNES -> {
                    if (z==-17 && x%3==0 && ax<=3) {
                        out.put(floor,rune(x/3+1));
                        out.put(floor.above(3),OCHRE_FROGLIGHT);
                    }
                    if (z==-18 && ax<=4) {
                        out.put(floor,CHISELED_DEEPSLATE);
                        out.put(floor.above(),POLISHED_BLACKSTONE_BRICKS);
                        if (ax==2 || ax==4) out.put(floor.above(2),CHISELED_DEEPSLATE);
                    }
                    if (ax==4 && z==-13) out.put(floor,DEEPSLATE_TILE_SLAB);
                }
                case TUNNEL -> {
                    if (abs(x+hand*9)==1 && z==12) out.put(floor,BOOKSHELF);
                    if (x==hand*17 && z==-10) out.put(floor,CARTOGRAPHY_TABLE);
                }
                default -> {}
            }
            if (x==-13 && z==-3) out.store(floor,0);
            if (x==13 && z==3) out.store(floor,1);
            if (x==0 && z==-12) out.store(floor,2);
            if (x==15*hand && z==-10) out.store(floor,3);
        }
    }

    private void shaft(Sink out,BlockPos floor,int ax,int z) {
        int rise=Math.min(z-14,8);
        var at=floor.above(rise);
        boolean mouth=z>=22;
        out.put(at.below(),ax==0?GRAY_WOOL:ax==1?CYAN_WOOL:POLISHED_DEEPSLATE);
        // Recessed entry, a stepped gable and lanterns under both shoulders.
        int crown=mouth?5-Math.min(2,ax):4;
        for (int y=0;y<=(mouth?5:4);y++) {
            Block block=AIR;
            if (y==crown) block=mouth && ax==0 ? motif(site.hero()) : CHISELED_DEEPSLATE;
            // Tie the raised keystone into the shoulders rather than touching only at corners.
            if (mouth && ax<=1 && y==crown-1)
                block=ax==0 && z==22 ? OCHRE_FROGLIGHT : POLISHED_BLACKSTONE_BRICKS;
            if (ax==3 && y<crown) block=y==1?POLISHED_BASALT:DEEPSLATE_BRICKS;
            if (ax==3 && y==2 && (mouth || z%4==2)) block=OCHRE_FROGLIGHT;
            if (mouth && z==22 && ax==2 && y==3) block=POLISHED_DEEPSLATE;
            if (mouth && z==23 && ax==3 && y==4) block=DEEPSLATE_TILE_SLAB;
            // A wool descent in the centre, climbable side steps for the return.
            if (!mouth && ax==2 && y==0) block=DEEPSLATE_TILE_STAIRS;
            if (!mouth && y==3 && ax==2 && z%3==0) block=CHISELED_DEEPSLATE;
            out.put(at.above(y),block);
        }
    }

    private static void forge(Sink out,BlockPos at,int x,int z) {
        if (x==-15 && z==0) out.put(at,ANVIL);
        if (x==-18 && z==0) out.put(at,SCULK_SENSOR);
        if (x==-18 && z==2) out.put(at,SCULK_SHRIEKER);
        if (x==-19 && abs(z)==1) {
            out.put(at,CHISELED_DEEPSLATE);
            out.put(at.above(),SCULK);
        }
        if (x==-20 && abs(z)<=2) {
            out.put(at,POLISHED_BLACKSTONE_BRICKS);
            out.put(at.above(),abs(z)==1?OCHRE_FROGLIGHT:CHISELED_DEEPSLATE);
            out.put(at.above(2),POLISHED_BASALT);
        }
        if (z==4 && x>=-18 && x<=-12) {
            out.put(at,x==-16?SMITHING_TABLE:x==-13?STONECUTTER:POLISHED_BLACKSTONE_SLAB);
            if (x==-16) out.put(at.above(3),CHAIN);
        }
    }

    private void library(Sink out,BlockPos at,int x,int z) {
        boolean memorial=(site.seed()&32)==0;
        if (x==15 && z==0) {
            out.put(at,CHISELED_DEEPSLATE);
            out.put(at.above(),motif(site.hero()));
            out.put(at.above(2),site.hero()==1?BELL:SKELETON_SKULL);
        }
        if (x==19 && abs(z)<=3 || x==17 && abs(z)==4) {
            out.put(at,POLISHED_BLACKSTONE_BRICKS);
            out.put(at.above(),z==0?OCHRE_FROGLIGHT:BOOKSHELF);
            if (z%2==0) out.put(at.above(2),BOOKSHELF);
        }
        if (x==18 && abs(z)==2) out.put(at,memorial?BOOKSHELF:SMITHING_TABLE);
        if (x==16 && z==-3) out.put(at,memorial?LECTERN:CARTOGRAPHY_TABLE);
        if (x>=12 && x<=13 && abs(z)==2) out.put(at,DEEPSLATE_BRICK_SLAB);
    }
}
