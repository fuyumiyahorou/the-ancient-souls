package dev.theancientsouls.myth.west.sites;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import static java.lang.Math.*;
import static net.minecraft.world.level.block.Blocks.*;

/** A dry court, a bounded flooded court or a buried ring labyrinth, each with two independent side stores. */
final class WesternPlan {
    interface Sink {
        void put(BlockPos at,Block block);
        void store(BlockPos at,boolean workshop);
        void escort(BlockPos at);
    }
    private final WesternSite site;
    private final boolean labyrinth,cave,hell;
    private final int hand;
    private final Block wall,trim,lamp;

    WesternPlan(WesternSite site) {
        this.site=site;
        labyrinth=site.id().equals("minotaur");
        cave=site.id().equals("cyclops");
        hell=site.id().equals("cerberus");
        hand=(site.seed()&1)==0?1:-1;
        wall=labyrinth?STONE_BRICKS:cave?ANDESITE:hell?NETHER_BRICKS:SMOOTH_SANDSTONE;
        trim=labyrinth?CHISELED_STONE_BRICKS:cave?TUFF:hell?POLISHED_BLACKSTONE_BRICKS:CHISELED_SANDSTONE;
        lamp=hell?SHROOMLIGHT:GLOWSTONE;
    }

    void draw(BoundingBox clip,Sink out) {
        var c=site.center();
        for (int x=clip.minX()-c.getX();x<=clip.maxX()-c.getX();x++)
            for (int z=clip.minZ()-c.getZ();z<=clip.maxZ()-c.getZ();z++) {
                var pos=c.offset(x,0,z);
                if (site.water()) wreck(out,pos,x,z);
                else if (site.buried() && z>=30 && abs(x)<=7) portal(out,pos,x,z);
                else if (site.buried() && z>=21 && abs(x)<=3) stair(out,pos,x,z);
                else if (max(abs(x),abs(z))<=26) court(out,pos,x,z);
                else if (!site.buried() && z>26 && z<=29 && abs(x)<=4) {
                    for (int y=-7;y<=7;y++) out.put(pos.above(y),y<0?wall:AIR);
                } else if (!site.buried()) apron(out,pos,abs(x),abs(z));
            }
    }

    // The exposed end of the descent reads as a bull gate or a single cyclopean eye.
    private void portal(Sink out,BlockPos p,int x,int z) {
        int ax=abs(x),d=37-z;
        if (ax<=3) stair(out,p,x,z);
        if (ax>3 && ax+d>9) return;
        var base=p.above(16);
        if (ax>3) {
            int h=cave?max(1,13-ax-d):max(1,9-d-ax/2);
            for (int y=-7;y<=h;y++) out.put(base.above(y),y==h || y==1?trim:wall);
            if (ax==4 && d<=1) out.put(base.above(4),lamp);
        }
        if (d>=3) return;
        if (ax<=4) {
            for (int y=7;y<=10-ax/2;y++) out.put(base.above(y),y==7?trim:wall);
            if (d==0) out.put(base.above(8),ax==0?lamp:ax==1?cave?ORANGE_STAINED_GLASS:RED_TERRACOTTA:trim);
        }
        if (labyrinth && ax>=4 && d<=1) {
            int y=7+(ax-4);
            out.put(base.above(y),BONE_BLOCK);
            out.put(base.above(y-1),BONE_BLOCK);
            if (ax==7) out.put(base.above(y+1),BONE_BLOCK);
        }
    }

    // Break the edge of the artificial shelf into three descending banks and leave the corners natural.
    private void apron(Sink out,BlockPos p,int ax,int az) {
        int edge=max(max(ax,az),ax+az-17);
        if (edge>29) return;
        int top=25-edge;
        for (int y=-7;y<=top;y++) out.put(p.above(y),y==top?trim:wall);
        for (int y=top+1;y<=2;y++) out.put(p.above(y),AIR);
    }

    private void stair(Sink out,BlockPos p,int x,int z) {
        int y=min(16,z-21);
        var step=p.above(y);
        for (int i=-2;i<=7;i++) {
            Block block=i<0 || i>5?wall:abs(x)==3?trim:AIR;
            if (i==2 && abs(x)==3 && z%4==0) block=lamp;
            out.put(step.above(i),block);
        }
        if (z==37) {
            if (abs(x)==3) for (int i=8;i<11;i++) out.put(step.above(i),trim);
            if (x==0) out.put(step.above(8),lamp);
        }
    }

    private void court(Sink out,BlockPos p,int x,int z) {
        int ax=abs(x),az=abs(z),r=max(ax,az),a=min(ax,az);
        if (!site.buried() && ax+az>43) {
            apron(out,p,ax,az);
            return;
        }
        boolean outer=r>12;
        int ceiling=outer && cave?6+floorMod(31*x+z+site.seed(),4):
                site.buried()?11+max(0,3-r/4):max(10,13-r/4);
        int depth=site.buried()?3:7;
        for (int y=2;y<=depth;y++) out.put(p.below(y),wall);
        Block floor=r==12 || a==2?trim:wall;
        if (r<=1) floor=r==0?wall:trim;
        if (r==2 && a==2) floor=lamp;
        if (r==6 || r+a==10) floor=cave?POLISHED_ANDESITE:labyrinth?CRACKED_STONE_BRICKS:
                hell?RED_NETHER_BRICKS:CUT_SANDSTONE;
        if (r==12 && a%6==0) floor=lamp;
        if (hell && outer && r==16 && a>3) {
            out.put(p.below(2),MAGMA_BLOCK);
            floor=ORANGE_STAINED_GLASS;
        }
        out.put(p.below(),floor);
        boolean seal=site.buried() || r<=15;
        for (int y=0;y<=ceiling+1;y++) {
            Block block=AIR;
            if (y>=ceiling && seal) {
                block=y==ceiling?wall:trim;
                if (r==4 && a<=1 || r==10 && a==7) block=lamp;
                else if (y==ceiling && (x==0 || z==0 || ax==az)) block=trim;
            }
            else if (outer) {
                if (labyrinth) block=maze(x,z,y,r,a);
                else if (cave) {
                    if (r>=25 && r+a>42 || r==26 || r==14 && a>=3) block=y%3==0?trim:wall;
                    int horn=abs(ax-18)+abs(az-11);
                    if (horn<=2 && (y<5-horn*2 || y>=ceiling-3+horn)) block=DRIPSTONE_BLOCK;
                    if (r==14 && a==3 && y==2) block=lamp;
                } else {
                    boolean post=(r==14 || r==25) && a%5==4;
                    if (post && y<=(r==14?10:5)) block=y==4?lamp:trim;
                    if (r==25 && a>=4 && y<=1) block=wall;
                    if (r==14 && y>=8 && y<=10) block=trim;
                    if (r==14 && a>=4 && y<=7 && !post) block=y==4?PURPLE_STAINED_GLASS:wall;
                    if (r==25 && a<=5 && y==6) block=trim;
                }
            }
            out.put(p.above(y),block);
        }
        if (!outer) {
            if (cave && z==-11 && ax<=6 && ax>=4)
                out.put(p.below(),ax==5?ORANGE_STAINED_GLASS:POLISHED_ANDESITE);
            return;
        }
        if (site.buried()) workshop(out,p,x,z);
        else {
            if (hell) furnace(out,p,ax,z);
            else temple(out,p,ax,z);
            if (ax>=18 && ax<=26 && az<=9) gallery(out,p,ax,az);
        }
        if (!labyrinth && !cave && ax==19 && (az==7 || az==14)) {
            // A line of petrified sentries, or three dark gate pillars in the underworld.
            int h=hell?5:3;
            for (int i=0;i<h;i++) out.put(p.above(i),hell?POLISHED_BASALT:STONE_BRICKS);
            out.put(p.above(h),hell?SHROOMLIGHT:CHISELED_STONE_BRICKS);
            if (!hell) out.put(p.above(),ANDESITE);
        }
        if (ax==24 && z==hand*3) out.store(p,(x>0)==(hand>0));
        if (ax==24 && z==-hand*3) out.escort(p);
        if (ax==24 && z==hand*5) out.put(p,(x>0)==(hand>0)?GRINDSTONE:CRAFTING_TABLE);
        if (ax==24 && z==hand*6) out.put(p,STONE_PRESSURE_PLATE);
        if (ax==24 && z==hand*7) out.put(p,NOTE_BLOCK);
    }

    private void workshop(Sink out,BlockPos p,int x,int z) {
        int ax=abs(x),az=abs(z);
        if (ax==25 && az<=8 && az%4!=0) {
            out.put(p,labyrinth?CHISELED_STONE_BRICKS:POLISHED_ANDESITE);
            out.put(p.above(),labyrinth?BOOKSHELF:z*hand>0?IRON_BARS:BLAST_FURNACE);
            if (az==2 || az==6) out.put(p.above(2),lamp);
        }
        if (cave && ax==16 && az<=6) {
            out.put(p,az%3==0?POLISHED_ANDESITE:BRICKS);
            out.put(p.above(),az%3==0?BLAST_FURNACE:MAGMA_BLOCK);
            if (az%3==0) for (int h=2;h<=6;h++) out.put(p.above(h),h==3?lamp:BRICKS);
        }
        if (labyrinth && ax==23 && az>=10 && az<=14) {
            out.put(p,STONE_BRICKS);
            if (az!=12) out.put(p.above(),BOOKSHELF);
            else out.put(p.above(),CHISELED_STONE_BRICKS);
        }
    }

    private void gallery(Sink out,BlockPos p,int ax,int az) {
        boolean post=ax==18 && az%4==0 || ax==26 && az%3==0;
        boolean wallHere=post || ax==26 || az==9 && abs(ax-22)>1;
        if (wallHere) for (int y=0;y<=5;y++) out.put(p.above(y),post?trim:
                y==3?hell?ORANGE_STAINED_GLASS:CYAN_STAINED_GLASS:wall);
        int top=6+max(0,2-abs(ax-22)/2);
        out.put(p.above(top),trim);
        if (ax==26 || ax==18 || az==9) for (int y=5;y<top;y++) out.put(p.above(y),wall);
        if (ax==21 && az==7) {
            out.put(p,hell?SMOKER:CARTOGRAPHY_TABLE);
            out.put(p.above(5),lamp);
        }
    }

    // Double colonnade and a stepped gable with an inlaid snake eye.
    private void temple(Sink out,BlockPos p,int ax,int z) {
        int az=abs(z);
        if (ax>16 || az<15 || az>23) return;
        int roof=13-ax/3;
        boolean col=(az==17 || az==21) && ax>=3 && (ax-3)%4==0;
        boolean cap=(abs(az-17)<=1 || abs(az-21)<=1) && ax>=2 && ax%4>=2;
        if (col) for (int y=0;y<8;y++) out.put(p.above(y),y==1 || y==6?trim:QUARTZ_PILLAR);
        if (cap) {
            out.put(p,CUT_SANDSTONE);
            out.put(p.above(7),trim);
        }
        if (az<=22) out.put(p.above(8),SMOOTH_SANDSTONE);
        if (az==22) for (int y=8;y<=roof;y++) {
            int eye=ax+abs(y-10)*2;
            out.put(p.above(y),y==8?trim:eye<2?lamp:eye<=3?GREEN_TERRACOTTA:eye==4?CYAN_TERRACOTTA:wall);
        }
        out.put(p.above(roof),az==23?trim:RED_SANDSTONE);
        if (az==22 && ax%4==0) out.put(p.above(8),GLOWSTONE);
    }

    // Three arched mouths with crenellated flues. The inner passage remains five blocks wide.
    private void furnace(Sink out,BlockPos p,int ax,int z) {
        int az=abs(z),d=min(ax,abs(ax-10));
        if (ax>15 || az<16 || az>24) return;
        int top=(ax<=5?13:10)-(az==16 || az==24?1:0);
        int arch=7-max(0,d-1);
        boolean edge=az==17 || az==23 || d>=4;
        if (d>=4 || edge) {
            for (int y=d>=4?0:arch;y<=top;y++) {
                Block b=y==top || y==arch || y==1?trim:RED_NETHER_BRICKS;
                if (d==2 && y==8 || d==5 && y==3) b=SHROOMLIGHT;
                if (d==0 && y>=8 && y<top) b=ORANGE_STAINED_GLASS;
                out.put(p.above(y),b);
            }
            if (d%2==0 && (az==17 || az==23)) out.put(p.above(top+1),POLISHED_BASALT);
        }
        if (d==4 && az>=18 && az<=22) out.put(p.above(3),MAGMA_BLOCK);
    }

    // Only the side of a gate changes. Ring widths are fixed, leaving a walkable path on both sides.
    private Block maze(int x,int z,int y,int r,int a) {
        int sign=((site.seed()>>>1)&1)==0?1:-1;
        boolean wallHere=switch(r) {
            case 26 -> true;
            case 22 -> !(z<0 && a<3 || x*hand>0 && a>=6 && a<=8);
            case 18 -> !(x*hand<0 && abs(z)<=2);
            case 14 -> !(z*sign<0 && abs(x)<=2);
            default -> false;
        };
        if (!wallHere) {
            if ((r==22 || r==18 || r==14) && y>=5) return trim;
            return AIR;
        }
        return y==3 && a%6==0?lamp:y==0 || y==5?trim:MOSSY_STONE_BRICKS;
    }

    private void wreck(Sink out,BlockPos p,int x,int z) {
        int ax=abs(x),az=abs(z);
        if (ax<=14 && az<=14) {
            out.put(p.below(5),PRISMARINE);
            int ring=max(ax,az);
            out.put(p.below(4),ring==2 && ax==az || ring==13 && min(ax,az)%4==0?SEA_LANTERN:
                    ring==1 || ring==8 || ax==az?DARK_PRISMARINE:PRISMARINE_BRICKS);
            for (int y=-3;y<=9;y++) out.put(p.above(y),WATER);
            return;
        }
        // Two ships with displaced sterns, a torn aft sail and independent holds.
        int side=Integer.signum(x);
        int longitudinal=z*side*hand;
        int abeam=ax-21-(longitudinal>6?2:0);
        if (abs(abeam)>4 || abs(longitudinal)>14 || longitudinal==6) return;
        int width=abs(longitudinal)>10?14-abs(longitudinal):4;
        if (abs(abeam)>width) return;
        Block wood=side>0?DARK_OAK_PLANKS:SPRUCE_PLANKS;
        Block log=side>0?DARK_OAK_LOG:SPRUCE_LOG;
        boolean rim=abs(abeam)==width;
        if (rim || abeam==0) for (int y=-7;y<=-5;y++) out.put(p.above(y),log);
        for (int y=-4;y<=9;y++) {
            Block b=WATER;
            if (y==-4 || rim && y<=0 || y==-1 && (abs(longitudinal)>5 || abs(abeam)>2)) b=wood;
            if (rim && y<=0 && floorMod(longitudinal,4)==0) b=log;
            // Raised stern cabins with broken windows and two doors onto the quarterdeck.
            if (longitudinal>=8 && longitudinal<=12 && y>=0 && y<=3) {
                if (rim || longitudinal==12 || longitudinal==8 && abs(abeam)>1)
                    b=y==1 && longitudinal!=8?CYAN_STAINED_GLASS:log;
                if (y==3 && (longitudinal+abeam)%6!=0) b=wood;
                if (y==0 && longitudinal==11 && abs(abeam)==1) b=abeam==1?CARTOGRAPHY_TABLE:BOOKSHELF;
            }
            if (longitudinal<=-9 && (rim || y==0) && y<=1 && y>=-1) b=wood;
            if (longitudinal==-10 && abs(abeam)==2 && y==1) b=SEA_LANTERN;
            if (abs(abeam)==3 && abs(longitudinal)==3 && y>=-3 && y<0) b=log;
            if (y>=-3 && y<=8 && abeam==0 && longitudinal==-4) b=DARK_OAK_LOG;
            if (y>=3 && y<=8 && abeam!=0 && longitudinal==-4 && (y==8 || floorMod(3*x+y+hand,5)!=0))
                b=y==8?SPRUCE_LOG:abs(abeam)==3?RED_WOOL:LIGHT_GRAY_WOOL;
            if (longitudinal==-4 && abeam==0 && y==9) b=SEA_LANTERN;
            out.put(p.above(y),b);
        }
        if (abeam==1 && longitudinal==0) out.store(p.below(3),side==hand);
        if (abeam==-1 && longitudinal==2) out.escort(p.below(3));
        if (abs(abeam)==3 && longitudinal==8) out.put(p,SEA_LANTERN);
    }
}
