package dev.theancientsouls.end.city;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import static java.lang.Math.*;
import static net.minecraft.world.level.block.Blocks.*;

/** Deterministic, world-space clipping. No terrain reads while decorating the palace. */
record PalacePlan(PalaceSite site) {
    interface Sink {
        void put(BlockPos pos,Block block);
        void guard(BlockPos pos,boolean construct);
        void store(BlockPos pos,int bay);
    }

    void draw(BoundingBox clip,Sink sink) {
        var brush=new Brush(clip,sink);
        if (site.kind()==PalaceSite.CITY) {
            // Never write to a vanilla template. Only add soldiers where exposed ground survives.
            for (int x:new int[]{-10,10}) brush.guard(site.center().offset(x,0,-5),false);
        } else if (site.kind()==PalaceSite.PALACE) {
            brush.hall();
            var rng=RandomSource.create(site.seed());
            int first=rng.nextInt(4),step=rng.nextBoolean()?1:3;
            for (var d:Direction.Plane.HORIZONTAL)
                brush.tower(d,(first+step*d.get2DDataValue())&3,rng.nextBoolean()?1:-1);
        } else brush.remnant();
    }

    // The top step ends on the centre of the east edge, adjacent to the free walking ring.
    static BlockPos step(PalaceSite site,int height) {
        int i=Math.floorMod(height-site.center().getY()+2,16);
        int dx=switch(i/4) { case 0 -> 2; case 1 -> 6-i; case 2 -> -2; default -> i-14; };
        int dz=switch(i/4) { case 0 -> i-2; case 1 -> 2; case 2 -> 10-i; default -> -2; };
        return site.stair().offset(dx,0,dz).atY(height-1);
    }

    // A procession carrying a crystal towards the dragon. Viewed from the south quay.
    private static final String[] MURAL={
        ".....................",
        ".X....X..X...........",
        "..XX.X.X.XX......XX..",
        "...XXX..XXXX...XXX...",
        "....XX..X..XXXXXX....",
        "...XX...X*..XX..XX...",
        "..X....XXXXXX....XXX.",
        "......X....X........X",
        ".....*....X..........",
        "..O.*.*..............",
        ".OOO.*...............",
        "..O..................",
        ".O.O................."
    };

    private final class Brush {
        private final BoundingBox clip;
        private final Sink sink;
        private final BlockPos c=site.center();
        Brush(BoundingBox clip,Sink sink) { this.clip=clip; this.sink=sink; }
        void put(BlockPos pos,Block block) { if (clip.isInside(pos)) sink.put(pos,block); }
        void guard(BlockPos pos,boolean construct) { if (clip.isInside(pos)) sink.guard(pos,construct); }
        void store(BlockPos pos,int bay) { if (clip.isInside(pos)) sink.store(pos,bay); }

        void hall() {
            for (int x=max(-26,clip.minX()-c.getX());x<=min(26,clip.maxX()-c.getX());x++)
                for (int z=max(-26,clip.minZ()-c.getZ());z<=min(26,clip.maxZ()-c.getZ());z++) {
                    int a=abs(x),b=abs(z),r=max(a,b),v=min(a,b);
                    var p=c.offset(x,0,z);
                    if (r>18) {
                        if (v>3) continue;
                        put(p.below(),v==3?END_STONE_BRICKS:v==0 && r%3==0?SEA_LANTERN:PURPUR_BLOCK);
                        if (v==2) for (int i=2;i<=2+abs(r-22)/2;i++)
                            put(p.below(i),i==2?END_STONE_BRICKS:PURPUR_PILLAR);
                        if (v==3) {
                            put(p,END_STONE_BRICK_WALL);
                            if (r%4==0) put(p.above(),END_ROD);
                        }
                        continue;
                    }
                    // An eight-ribbed crown above a clear 31x31 landing. Chamfer the corners,
                    // leave tall pointed portals over the bridges and split the outer walls
                    // into recessed windows between projecting buttresses.
                    if (r+v>32) continue;
                    int radial=max(r,(r+v+1)*3/5);
                    boolean rib=v==0 || v==r;
                    int depth=2+(18-r)/6+(rib?2:0);
                    for (int y=2;y<=depth;y++)
                        put(p.below(y),y==depth?(rib?PURPUR_PILLAR:PURPUR_BLOCK):END_STONE_BRICKS);
                    Block tile=END_STONE_BRICKS;
                    if (r+v==4 || r==12 || v==3 && r>6) tile=PURPUR_PILLAR;
                    if (v==r && r>=2 && r<=11 || r==1) tile=PURPUR_BLOCK;
                    if (r==1 && v==1 || r==5 && v==5 || r==12 && v%4==0) tile=SEA_LANTERN;
                    put(p.below(),tile);
                    boolean pier=v==4 || v==9 || v==14;
                    int roof=12+max(0,15-radial)/2;
                    if (r>=16) {
                        for (int y=0;y<roof;y++) {
                            if (v<=3 && y<10-v) continue;
                            if (pier) {
                                put(p.above(y),y==1 || y==9?END_STONE_BRICKS:y==8 && r==18?SEA_LANTERN:PURPUR_PILLAR);
                            } else if (r==16 || r+v==32) {
                                boolean arch=v>4 && y>=2 && y<=9-abs((v-4)%5-2);
                                put(p.above(y),arch?(y==2?PURPLE_STAINED_GLASS:MAGENTA_STAINED_GLASS)
                                        :y>=10?PURPUR_BLOCK:END_STONE_BRICKS);
                            } else if (y==0 && v>3 || y==roof-1) put(p.above(y),PURPUR_SLAB);
                        }
                    }
                    boolean skylight=radial<6 || !rib && radial>=12 && radial<=13;
                    put(p.above(roof-1),rib?END_STONE_BRICKS:skylight?PURPLE_STAINED_GLASS:PURPUR_BLOCK);
                    put(p.above(roof),rib?PURPUR_PILLAR:skylight?MAGENTA_STAINED_GLASS:PURPUR_SLAB);
                    if (r==18 && pier) {
                        int tip=v==9?15:17;
                        for (int y=roof+1;y<=tip;y++) put(p.above(y),y==tip?SEA_LANTERN:PURPUR_PILLAR);
                        put(p.above(tip+1),END_ROD);
                    }
                    if (r==7 && rib) {
                        for (int y=12;y<roof-1;y++) put(p.above(y),CHAIN);
                        put(p.above(11),SEA_LANTERN);
                    }
                    if (r==0) {
                        put(p.above(20),PURPUR_PILLAR);
                        put(p.above(21),SEA_LANTERN);
                        put(p.above(22),END_ROD);
                    }
                }
        }

        void tower(Direction d,int role,int hand) {
            var at=c.relative(d,PalaceSite.TOWER);
            if (!clip.intersects(at.getX()-8,at.getZ()-8,at.getX()+8,at.getZ()+8)) return;
            boolean stairs=d==site.approach();
            for (int x=-8;x<=8;x++) for (int z=-8;z<=8;z++) {
                var p=at.offset(x,0,z);
                if (!clip.isInside(p)) continue;
                int r=max(abs(x),abs(z)),v=min(abs(x),abs(z));
                if (r+v>13) continue;
                if (stairs && r<=4) {
                    put(p.atY(site.base()-1),PURPUR_BLOCK);
                    for (int y=site.base()-6;y<site.base()-1;y++) put(p.atY(y),END_STONE_BRICKS);
                    for (int y=site.base();y<c.getY()-1;y++) {
                        int dy=y-site.base();
                        Block b=AIR;
                        if (r==0) b=dy%6==0?SEA_LANTERN:PURPUR_PILLAR;
                        if (r==4 && (v>1 || dy>=5)) b=v==4?PURPUR_PILLAR:
                                dy%7>=3?PURPLE_STAINED_GLASS:END_STONE_BRICKS;
                        put(p.atY(y),b);
                    }
                }
                if (!stairs || r>2) put(p.below(),r==7?END_STONE_BRICKS:PURPUR_BLOCK);
                if ((!stairs || r>4) && r<=6) put(p.below(2),END_STONE_BRICKS);
                if (r==7 || r+v==13) for (int y=0;y<=6;y++) {
                    if (v<3 && y<6-v/2) continue;
                    put(p.above(y),v==3 || v==6?PURPUR_PILLAR:y>=2 && y<=4?PURPLE_STAINED_GLASS:END_STONE_BRICKS);
                }
                if (r==6 && v>=3 && v<=5) {
                    Block furnishing=switch(role) {
                        case 0 -> BOOKSHELF;
                        case 1 -> STRIPPED_WARPED_STEM;
                        case 2 -> POLISHED_BLACKSTONE_BRICKS;
                        default -> TARGET;
                    };
                    for (int y=0;y<=(v==4?1:2);y++) put(p.above(y),v==4 && y==1?SEA_LANTERN:furnishing);
                }
                int roof=7+(8-r)/2+(role==1 && r<4?1:0);
                put(p.above(roof),v==0 || r==v?PURPUR_PILLAR:role==1 && r<=4?CYAN_STAINED_GLASS:PURPUR_BLOCK);
                if (roof>7) put(p.above(roof-1),END_STONE_BRICKS);
                if (r==8 && v==3 || r==0) {
                    int top=roof+(r==0?role+3:1);
                    for (int y=roof+1;y<=top;y++) put(p.above(y),y==top?SEA_LANTERN:PURPUR_PILLAR);
                    put(p.above(top+1),END_ROD);
                }
            }
            if (stairs) for (int y=site.base()+1;y<=c.getY();y++) put(step(site,y),PURPUR_BLOCK);
            var tool=at.offset(4*hand,0,-4);
            put(tool,switch(role) {
                case 0 -> LECTERN;
                case 1 -> CARTOGRAPHY_TABLE;
                case 2 -> SMITHING_TABLE;
                default -> FLETCHING_TABLE;
            });
            put(tool.above(),END_ROD);
            store(at.offset(4*hand,0,4),role);
            guard(at.offset(-4*hand,0,-4),role==2);
            guard(at.offset(-4*hand,0,4),false);
        }

        BlockPos local(int x,int y,int z) {
            var d=site.approach();
            return c.relative(d,z).relative(d.getCounterClockWise(),x).above(y);
        }

        void remnant() {
            boolean port=site.kind()==PalaceSite.PORT;
            int hand=(site.seed()&1)==0?1:-1;
            for (int x=-13;x<=13;x++) for (int z=-13;z<=21;z++) {
                var p=local(x,0,z);
                if (!clip.isInside(p)) continue;
                boolean pier=z>12;
                if (pier && (!port || abs(abs(x)-7)>2 || x*hand<0 && z>17)) continue;
                if (!pier && abs(x)+abs(z)>22) continue;
                boolean corner=abs(x)==11 && abs(z)==10;
                for (int i=0;i<=5;i++) put(p.above(i),AIR);
                put(p.below(),pier?PURPUR_BLOCK:abs(x)%4==2?PURPUR_PILLAR:
                        abs(x)==1 && z%5==0?SEA_LANTERN:END_STONE_BRICKS);
                if (!pier) for (int i=2;i<=6;i++)
                    put(p.below(i),i<=3 || corner?END_STONE_BRICKS:END_STONE);
                if (pier && abs(abs(x)-7)==2) {
                    int brace=2+max(0,16-z);
                    for (int i=2;i<=brace;i++) put(p.below(i),i==brace?PURPUR_PILLAR:END_STONE_BRICKS);
                }
                if (corner || pier && z%4==0 && abs(abs(x)-7)==2) {
                    put(p,PURPUR_PILLAR);
                    put(p.above(),END_ROD);
                }
                if (port && z==-7 && abs(x)<=10) {
                    for (int i=0;i<MURAL.length;i++) {
                        Block pixel=switch(MURAL[i].charAt(x+10)) {
                            case 'X' -> BLACKSTONE;
                            case '*' -> SEA_LANTERN;
                            case 'O' -> PURPUR_BLOCK;
                            default -> END_STONE_BRICKS;
                        };
                        put(p.above(12-i),pixel);
                    }
                    put(p.above(13),PURPUR_BLOCK);
                }
                if (port && abs(x)==11 && z>=-9 && z<=-6) {
                    // Tapered frame on both ends of the fleet mural.
                    int h=z==-7?15:13-abs(z+7)*3;
                    for (int y=0;y<h;y++) put(p.above(y),z==-7?PURPUR_PILLAR:END_STONE_BRICKS);
                    put(p.above(h),SEA_LANTERN);
                }
                if (!port && abs(abs(x)-7)<=4 && abs(abs(z)-6)<=4) {
                    int a=abs(x)-7,b=abs(z)-6;
                    boolean intact=x*hand>0 ^ z>0;
                    boolean broken=!intact && a+b>0;
                    if (abs(a)==4 || abs(b)==4) {
                        int height=broken?1+floorMod(x*5+z*3+hand,4):6;
                        for (int y=0;y<height;y++) {
                            if (a==-4 && abs(b)<=1 && y<4) continue;
                            boolean window=abs(a)==4 && abs(b)==2 || abs(b)==4 && abs(a)<2;
                            put(p.above(y),abs(a)==4 && abs(b)==4?PURPUR_PILLAR:
                                    y==0?PURPUR_BLOCK:window && (y==2 || y==3)?CYAN_STAINED_GLASS:END_STONE_BRICKS);
                        }
                    } else if (a==3 && abs(b)<=2) {
                        // Reader's shelves, quarry benches, a collapsed loom and a way station.
                        Block desk=z<0?(x*hand>0?BOOKSHELF:LOOM):(x*hand>0?CRAFTING_TABLE:POLISHED_BLACKSTONE);
                        put(p,b==0?desk:PURPUR_SLAB);
                        if (b==0) put(p.above(),END_ROD);
                    }
                    if (!broken) {
                        int roof=6+(4-abs(b))/2;
                        put(p.above(roof),b==0 || abs(a)==4?PURPUR_PILLAR:PURPUR_BLOCK);
                        if (abs(b)<3) put(p.above(roof-1),abs(a)==4?END_STONE_BRICKS:PURPUR_SLAB);
                        if (intact && z<0 && abs(a-1)<=1 && abs(b)<=1) {
                            // The upper beacon marks the surviving archive across the street.
                            for (int y=roof+1;y<=11;y++) put(p.above(y),
                                    y==10 && (a==1 || b==0)?SEA_LANTERN:PURPUR_PILLAR);
                            put(p.above(12),a==1 && b==0?END_ROD:PURPUR_SLAB);
                        }
                        if (a==0 && b==0) {
                            put(p.above(6),CHAIN);
                            put(p.above(5),SEA_LANTERN);
                        }
                    }
                }
            }
            if (port) {
                // Staggered gantries rise above the two quays. Each crane reaches out over
                // open space beside a berth, leaving the marked centre of the pier clear.
                for (int sign:new int[]{-1,1}) {
                    int h=sign==hand?11:8;
                    for (int y=0;y<=h;y++) {
                        put(local(sign*10,y,7),PURPUR_PILLAR);
                        put(local(sign*10,y,10),PURPUR_PILLAR);
                        if (y%3==0) for (int z=8;z<=9;z++) put(local(sign*10,y,z),END_STONE_BRICKS);
                    }
                    for (int z=4;z<=16;z++) {
                        put(local(sign*10,h,z),PURPUR_BLOCK);
                        if (z>=10 && z<=14) put(local(sign*10,h+z-15,z),END_STONE_BRICKS);
                    }
                    for (int y=3;y<h;y++) put(local(sign*10,y,16),CHAIN);
                    put(local(sign*10,2,16),SEA_LANTERN);
                    put(local(sign*10,h+1,7),END_ROD);
                    // Packed cargo under the gantry and a covered customs counter.
                    for (int z=7;z<=9;z++) put(local(sign*9,0,z),STRIPPED_WARPED_STEM);
                    for (int x=5;x<=9;x++) {
                        put(local(sign*x,0,0),x==7?CARTOGRAPHY_TABLE:PURPUR_BLOCK);
                        for (int z=-1;z<=1;z++) put(local(sign*x,5,z),z==0?PURPUR_BLOCK:PURPUR_SLAB);
                        if (x==5 || x==9) for (int y=1;y<=4;y++) put(local(sign*x,y,0),PURPUR_PILLAR);
                    }
                }
                // A fleet's forked wake inlaid into the two abandoned berths.
                for (int sign:new int[]{-1,1}) for (int i=0;i<3;i++) {
                    put(local(7*sign+i,-1,14+i),CHISELED_POLISHED_BLACKSTONE);
                    put(local(7*sign-i,-1,14+i),CHISELED_POLISHED_BLACKSTONE);
                }
                store(local(8*hand,0,-5),4);
                guard(local(-7*hand,0,-3),true);
                guard(local(7*hand,0,11),false);
            } else {
                // Clip the eaves at their destination, even if a gable is in the next chunk.
                for (int x:new int[]{-2,2}) for (int z:new int[]{-6,6}) for (int b=-4;b<=4;b++) {
                    int roof=6+(4-abs(b))/2;
                    put(local(x,roof,z+b),PURPUR_SLAB);
                    if (x*hand>0 ^ z>0) put(local(6*x,roof,z+b),PURPUR_SLAB);
                    if (abs(b)<=2) {
                        var eave=local(x,4,z+b);
                        put(eave,abs(b)==2?PURPUR_PILLAR:PURPUR_SLAB);
                        if (abs(b)==2) put(eave.below(),END_ROD);
                    }
                }
                for (int x=-3;x<=3;x++) {
                    if (abs(x)==3) for (int y=0;y<7;y++) put(local(x,y,0),PURPUR_PILLAR);
                    if (abs(x)>=2) put(local(x,5,0),END_STONE_BRICKS);
                    put(local(x,6,0),PURPUR_BLOCK);
                    put(local(x,7,0),abs(x)==3?END_ROD:PURPUR_SLAB);
                }
                put(local(0,5,0),CHAIN);
                put(local(0,4,0),SEA_LANTERN);
                store(local(7*hand,0,6),5);
                put(local(-7*hand,0,-6),CARTOGRAPHY_TABLE);
                guard(local(-7*hand,0,6),false);
                guard(local(7*hand,0,-6),false);
            }
        }
    }
}
