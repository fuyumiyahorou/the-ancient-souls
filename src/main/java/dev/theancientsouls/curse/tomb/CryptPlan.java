package dev.theancientsouls.curse.tomb;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import static java.lang.Math.*;
import static net.minecraft.world.level.block.Blocks.*;

/** A sealed dry hall with three independent vaults and a fourth passage rising to the entrance. */
final class CryptPlan {
    interface Sink {
        void put(BlockPos pos,BlockState state);
        void stock(BlockPos pos,int role);
        void guard(BlockPos pos,boolean archer);
    }

    private final CryptSite site;
    private final Block stone,trim,lamp,accent;
    CryptPlan(CryptSite site) {
        this.site=site;
        stone=switch(site.kind()) {
            case CryptSite.BLOOD -> RED_NETHER_BRICKS;
            case CryptSite.HAUNTED -> DEEPSLATE_BRICKS;
            case CryptSite.MOON -> MOSSY_STONE_BRICKS;
            default -> POLISHED_BLACKSTONE_BRICKS;
        };
        trim=switch(site.kind()) {
            case CryptSite.BLOOD -> BLACKSTONE;
            case CryptSite.HAUNTED -> CHISELED_STONE_BRICKS;
            case CryptSite.MOON -> CALCITE;
            default -> CHISELED_POLISHED_BLACKSTONE;
        };
        lamp=site.kind()==CryptSite.MOON?SEA_LANTERN:SHROOMLIGHT;
        accent=switch(site.kind()) {
            case CryptSite.BLOOD -> RED_GLAZED_TERRACOTTA;
            case CryptSite.HAUNTED -> SOUL_SAND;
            case CryptSite.MOON -> AMETHYST_BLOCK;
            default -> BONE_BLOCK;
        };
    }

    void draw(BoundingBox clip,Sink sink) {
        var c=site.center();
        var random=RandomSource.create(site.seed());
        int first=random.nextInt(3),step=random.nextBoolean()?1:2;
        int[] sides={random.nextBoolean()?1:-1,random.nextBoolean()?1:-1,random.nextBoolean()?1:-1};
        int r=site.room();
        for (int x=clip.minX()-c.getX();x<=clip.maxX()-c.getX();x++)
            for (int z=clip.minZ()-c.getZ();z<=clip.maxZ()-c.getZ();z++) {
                var base=c.offset(x,0,z);
                int a=abs(x),b=abs(z),ring=max(a,b),across=min(a,b);
                if (ring<=r+2) {
                    int height=site.royal()?11:8;
                    shaft(sink,base,0,height,ring>r && across>2,
                            ring==r-1 && across%5==0?lamp:across==2 || ring==4?trim:stone);
                    if (ring>r && across<=2) for (int y=5;y<height;y++) sink.put(base.above(y),trim.defaultBlockState());
                    if (ring>r && across==3) sink.put(base.above(3),lamp.defaultBlockState());
                    if (ring<=r) {
                        // Keep the entire combat volume clear. A compass on the floor
                        // and concentric vault ribs above it lead to the three galleries.
                        int radial=a*a+b*b;
                        if (ring==1 || abs(radial-49)<=6 || ring>=7 && across==1)
                            sink.put(base.below(),(a==b?lamp:trim).defaultBlockState());
                        if (a==b || across==0 || abs(radial-81)<9)
                            sink.put(base.above(height),(ring%4==0?lamp:trim).defaultBlockState());
                        if (ring==2 && across==1) sink.put(base.above(height),accent.defaultBlockState());
                    } else if (ring==r+1 && across>2) {
                        int bay=(across-3)%5;
                        for (int y=0;y<height;y++) {
                            boolean rib=bay==0 || y==0 || y>=height-2 || y==height-3 && (bay==1 || bay==4);
                            if (rib || y==3 || y==4) sink.put(base.above(y),
                                    (rib?trim:bay==2 && y==3?lamp:accent).defaultBlockState());
                        }
                    }
                    continue;
                }
                if (z>r+2 && a<=6) {
                    if (z<32 && a>3) continue;
                    int rise=min(site.rise(),z-r-2);
                    boolean outer=z>=32;
                    int height=outer?7-a/2:5;
                    boolean pier=z==32 || z==36 || z==39;
                    if (outer && a==6 && !pier) continue;
                    shaft(sink,base,rise,height,outer?a>=5 || z==32 && a>=3:a==3,
                            a==2?trim:stone);
                    if (a==3 && z%4==0) sink.put(base.above(rise+2),lamp.defaultBlockState());
                    if (outer) {
                        gate(sink,base.above(rise),a,z,height,pier);
                    }
                    continue;
                }
                if (ring<19 && across<=3) {
                    shaft(sink,base,0,5,across==3,across==2?trim:stone);
                    continue;
                }
                if (ring<19 || ring>33 || across>7 || z>0 && b>a) continue;
                int vault=b>a?0:x<0?1:2;
                int role=(first+vault*step)%3;
                int u=(b>a?x:z)*sides[vault],v=ring-26;
                boolean wall=abs(u)==7 || v==7 || v==-7 && abs(u)>2;
                shaft(sink,base,0,6,wall,abs(u)==2?trim:stone);
                if (wall) {
                    if (abs(u)==7 && abs(v)==3) sink.put(base.above(3),lamp.defaultBlockState());
                    continue;
                }
                // A ribbed apse behind the cache, with room-specific work bays.
                if (abs(u)+abs(v)>=10 && v>=4)
                    for (int y=0;y<6;y++) sink.put(base.above(y),(y==3?lamp:trim).defaultBlockState());
                if (abs(u)==5 && abs(v)==2) {
                    for (int y=0;y<6;y++) sink.put(base.above(y),(y==3?accent:trim).defaultBlockState());
                } else if (abs(v)==2) sink.put(base.above(5),trim.defaultBlockState());
                if (u==-6 && abs(v)<2) {
                    Block furnishing=switch(role) {
                        case 0 -> v==0?BLAST_FURNACE:POLISHED_BASALT;
                        case 1 -> BOOKSHELF;
                        default -> v==0?CHISELED_DEEPSLATE:BONE_BLOCK;
                    };
                    sink.put(base,furnishing.defaultBlockState());
                    if (role==1 || v==0) sink.put(base.above(),(role==1?BOOKSHELF:lamp).defaultBlockState());
                }
                if (u==4 && v==4) sink.stock(base,role);
                if (u==-4 && v==4) {
                    var desk=switch(role) { case 0 -> SMITHING_TABLE; case 1 -> BOOKSHELF; default -> CHISELED_STONE_BRICKS; };
                    sink.put(base,desk.defaultBlockState());
                    sink.put(base.above(),LANTERN.defaultBlockState());
                }
                if (u==3 && v<=1 && v>=-2 && v!=0)
                    for (int y=0;y<3;y++) sink.put(base.above(y),trim.defaultBlockState());
                if (u==-3 && v==1) sink.put(base,STONE_PRESSURE_PLATE.defaultBlockState());
                if (u==-3 && v==2) sink.put(base,NOTE_BLOCK.defaultBlockState());
                if (u==-2 && v==-2 || u==2 && v==2) sink.guard(base,u==2);
            }
    }

    private void gate(Sink sink,BlockPos foot,int a,int z,int height,boolean pier) {
        // Stepped gables, buttresses, and recessed lantern bays instead of a flat lintel.
        if (pier || a==0) sink.put(foot.above(height+1),trim.defaultBlockState());
        if (a==6 || pier && a==4 || z==39 && a==3) {
            for (int y=0;y<=height;y++)
                sink.put(foot.above(y),(y==2?accent:y==3?lamp:trim).defaultBlockState());
            if (a==6) {
                sink.put(foot.above(6),trim.defaultBlockState());
                sink.put(foot.above(7),SOUL_LANTERN.defaultBlockState());
            }
        }
        if (a==5 && !pier) {
            sink.put(foot.above(2),lamp.defaultBlockState());
            sink.put(foot.above(3),accent.defaultBlockState());
        }
        if (pier && a<=3) {
            int arch=height-(a>1?2:1);
            for (int i=arch;i<=height;i++) sink.put(foot.above(i),(i==arch?trim:stone).defaultBlockState());
            if (a==0) {
                sink.put(foot.above(height),accent.defaultBlockState());
                sink.put(foot.above(arch),lamp.defaultBlockState());
            }
        }
        if (z==39) {
            // Identify the occupant before descending. The outer two buttresses
            // support a crenellated crown, a pair of fangs or a broken lunar arc.
            switch (site.kind()) {
                case CryptSite.ROYAL -> {
                    if (a==2 || a==4) {
                        for (int y=height+1;y<=8;y++)
                            sink.put(foot.above(y),(y==8?GILDED_BLACKSTONE:trim).defaultBlockState());
                    }
                    if (a==1) sink.put(foot.above(5),BONE_BLOCK.defaultBlockState());
                }
                case CryptSite.BLOOD -> {
                    if (a==2) sink.put(foot.above(3),BONE_BLOCK.defaultBlockState());
                    if (a==1) sink.put(foot.above(5),RED_NETHER_BRICKS.defaultBlockState());
                }
                case CryptSite.MOON -> {
                    if (a==3 || a==4) for (int y=height+1;y<=8;y++)
                        sink.put(foot.above(y),(y==8?AMETHYST_BLOCK:CALCITE).defaultBlockState());
                }
                default -> {
                    if (a==1) sink.put(foot.above(7),SEA_LANTERN.defaultBlockState());
                    if (a==3) sink.put(foot.above(7),DEEPSLATE_TILE_WALL.defaultBlockState());
                }
            }
        }
    }

    private void shaft(Sink sink,BlockPos pos,int y,int height,boolean wall,Block floor) {
        var at=pos.above(y);
        sink.put(at.below(2),stone.defaultBlockState());
        sink.put(at.below(),floor.defaultBlockState());
        for (int i=0;i<height;i++)
            sink.put(at.above(i),(wall?(i==0 || i==height-1?trim:stone):AIR).defaultBlockState());
        sink.put(at.above(height),stone.defaultBlockState());
        sink.put(at.above(height+1),stone.defaultBlockState());
    }
}
