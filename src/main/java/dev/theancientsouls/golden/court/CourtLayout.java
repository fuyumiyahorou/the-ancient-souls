package dev.theancientsouls.golden.court;

import static net.minecraft.world.level.block.Blocks.*;

import dev.theancientsouls.golden.trade.PiglinTrade.Role;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Replays the same plan on each worker. Coordinates are clipped before any world access. */
final class CourtLayout {
    interface Sink {
        void block(BlockPos pos,BlockState state);
        void supplies(BlockPos pos,String district,long seed);
        void station(BlockPos pos,Role role,boolean ranged,float yaw);
    }

    private static final Block STONE=POLISHED_BLACKSTONE_BRICKS, TRIM=POLISHED_BLACKSTONE;
    private static final int[] SIGNS={-1,1};
    private static final Block[] COLORS={RED_WOOL,CRIMSON_HYPHAE,WARPED_WART_BLOCK,BLACK_WOOL,ORANGE_WOOL};
    private final CourtSite site;
    private final int left,right,back,front,mirror;
    private Sink sink;

    CourtLayout(CourtSite site,BoundingBox clip) {
        this.site=site;
        int u0=site.u(clip.minX(),clip.minZ()),u1=site.u(clip.maxX(),clip.maxZ());
        int v0=site.v(clip.minX(),clip.minZ()),v1=site.v(clip.maxX(),clip.maxZ());
        left=Math.min(u0,u1);
        right=Math.max(u0,u1);
        back=Math.min(v0,v1);
        front=Math.max(v0,v1);
        mirror=(site.seed()&1L)==0 ? 1 : -1;
    }

    void build(WorldGenLevel level) { build(new CourtWorld(level)); }

    void build(Sink out) {
        sink=out;
        if (back<=CourtSite.GATE) {
            plinth();
            palace();
            for (int side:SIGNS) {
                district(side*23,-4,side==mirror ? "treasury" : "barracks");
                district(side*23,15,side==mirror ? "mint" : "market");
                for (int i=0;i<3;i++) embassy(side,i);
                gate(side);
            }
        }
        bridge();
    }

    private boolean contains(int u,int v) {
        return u>=left && u<=right && v>=back && v<=front;
    }

    private void put(int u,int y,int v,Block block) {
        if (contains(u,v)) sink.block(site.at(u,y,v),block.defaultBlockState());
    }

    private void box(int u0,int y0,int v0,int u1,int y1,int v1,Block block) {
        u0=Math.max(u0,left);
        u1=Math.min(u1,right);
        v0=Math.max(v0,back);
        v1=Math.min(v1,front);
        var state=block.defaultBlockState();
        for (int v=v0;v<=v1;v++) for (int u=u0;u<=u1;u++)
            for (int y=y0;y<=y1;y++) sink.block(site.at(u,y,v),state);
    }

    private void cache(int u,int v,String id) {
        if (contains(u,v)) sink.supplies(site.at(u,0,v),id,site.seed());
    }

    private void guard(int u,int v,boolean royal,boolean ranged) {
        if (contains(u,v)) sink.station(site.at(u,0,v),royal ? Role.ROYAL : Role.SOLDIER,ranged,site.outward().toYRot());
    }

    private void plinth() {
        for (int v=Math.max(CourtSite.BACK,back);v<=Math.min(CourtSite.GATE,front);v++) {
            for (int u=left;u<=right;u++) {
                int x=Math.abs(u);
                int edge=Math.min(31-x,Math.min(v-CourtSite.BACK,CourtSite.GATE-v));
                if (edge<0 || x>26 && (v< -13 || v>39)) continue;
                int phase=Math.floorMod(v,12);
                boolean pier=x%12<=1 && phase<=1 || edge<=1 && (x>=29?phase:x%12)<=1;
                int skirt=edge<=1 ? -4-Math.max(0,4-Math.min(phase,12-phase)) : -3;
                box(u,pier ? -11 : skirt,v,u,-2,v,pier ? BASALT : BLACKSTONE);
                if (edge==0 && pier) put(u,-3,v,CHISELED_POLISHED_BLACKSTONE);
                int ring=x*x+v*v;
                Block floor=STONE;
                if (x<=3 && v>=8) floor=x==3 ? GILDED_BLACKSTONE : RED_NETHER_BRICKS;
                else if (ring<=95) {
                    floor=ring<=5 || ring>=80 || (x==Math.abs(v) && ring>=40)
                            ? GILDED_BLACKSTONE : ring<=40 ? CRACKED_POLISHED_BLACKSTONE_BRICKS : TRIM;
                } else if (x%8==0 || Math.floorMod(v,8)==0) floor=TRIM;
                if (x==4 && v%6==0) floor=SHROOMLIGHT;
                put(u,-1,v,floor);
                box(u,0,v,u,Math.abs(v)<15 && x<=14 ? 12 : 9,v,AIR);
                if (edge==0 && x>5 && Math.floorMod(u+v,5)!=0) put(u,0,v,STONE);
            }
        }
    }

    private void palace() {
        if (front< -14 || back>14 || right< -14 || left>14) return;
        // Four open fronts and a broad level dance floor for charges, grabs and sidesteps.
        for (int side:SIGNS) for (int p:new int[]{-12,-6,6,12}) {
            column(side*12,p,11);
            if (Math.abs(p)!=12) column(p,side*12,11);
        }
        for (int x=-14;x<=14;x++) for (int side:SIGNS) {
            int height=Math.abs(x)>=10 ? 7 : Math.abs(x)>=5 ? 8 : 10;
            box(x,height,side*12,x,11,side*12,STONE);
            box(side*12,height,x,side*12,11,x,STONE);
            put(x,11,side*13,GILDED_BLACKSTONE);
            put(side*13,11,x,GILDED_BLACKSTONE);
        }
        // Cut away the four corners of the eaves, leaving paired colonnades below.
        for (int u=-14;u<=14;u++) {
            int reach=Math.min(14,25-Math.abs(u));
            box(u,12,-reach,u,12,reach,TRIM);
            put(u,12,reach,GILDED_BLACKSTONE);
            put(u,12,-reach,GILDED_BLACKSTONE);
            if (Math.abs(u)<5) continue;
            for (int sign:SIGNS) {
                int y=7+Math.abs(Math.abs(u)-9);
                put(u,y,sign*13,Math.abs(u)==9?SHROOMLIGHT:CHISELED_POLISHED_BLACKSTONE);
                put(sign*13,y,u,Math.abs(u)==9?SHROOMLIGHT:CHISELED_POLISHED_BLACKSTONE);
            }
        }
        // Stepped octagonal crown, with four capped pinnacles and a glowing suspended sun.
        for (int u=Math.max(-13,left);u<=Math.min(13,right);u++)
            for (int v=Math.max(-13,back);v<=Math.min(13,front);v++) {
                int x=Math.abs(u),z=Math.abs(v);
                int d=Math.max(Math.max(x,z),(x+z+1)*2/3);
                if (d>12) continue;
                int top=19-(d*d+12)/24;
                box(u,12,v,u,top-1,v,AIR);
                boolean rib=x==0 || z==0 || x==z;
                if (top>13) put(u,top-1,v,rib?SHROOMLIGHT:TRIM);
                put(u,top,v,rib ? GILDED_BLACKSTONE : d%4==0 ? CUT_SANDSTONE : YELLOW_TERRACOTTA);
            }
        for (int side:SIGNS) for (int end:SIGNS) {
            int u=side*12,v=end*12;
            box(u-1,13,v-1,u+1,14,v+1,STONE);
            box(u,15,v,u,16,v,GILDED_BLACKSTONE);
            put(u,17,v,SHROOMLIGHT);
            put(u,18,v,POLISHED_BLACKSTONE_WALL);
        }
        box(0,20,0,0,21,0,GOLD_BLOCK);
        put(0,22,0,SHROOMLIGHT);
        box(0,11,0,0,18,0,CHAIN);
        box(-1,9,-1,1,10,1,SHROOMLIGHT);
        for (int side:SIGNS) {
            put(2*side,9,0,CHISELED_POLISHED_BLACKSTONE);
            put(0,9,2*side,CHISELED_POLISHED_BLACKSTONE);
            guard(9*side,10,true,false);
        }
        // Gold-backed throne against the rear arcade, away from the boss's feet position.
        box(-3,0,-11,3,0,-9,TRIM);
        box(-2,1,-11,2,4,-11,GILDED_BLACKSTONE);
        box(-1,1,-10,1,1,-10,RED_NETHER_BRICKS);
        for (int s:SIGNS) {
            box(2*s,1,-10,2*s,2,-9,CHISELED_POLISHED_BLACKSTONE);
            put(2*s,5,-11,GOLD_BLOCK);
            box(s*4,1,-11,s*4,7,-11,RED_WOOL);
        }
        put(0,5,-11,SHROOMLIGHT);
        put(0,6,-11,GOLD_BLOCK);
    }

    private void column(int u,int v,int height) {
        box(u,0,v,u,height,v,POLISHED_BASALT);
        put(u,0,v,CHISELED_POLISHED_BLACKSTONE);
        put(u,height-2,v,GILDED_BLACKSTONE);
        box(u-1,height-1,v-1,u+1,height,v+1,TRIM);
        put(u,height,v,SHROOMLIGHT);
    }

    private void district(int x,int z,String id) {
        if (right<x-7 || left>x+7 || front<z-7 || back>z+7) return;
        int side=Integer.signum(x);
        int shift=((site.seed() >>> (z<0 ? 3 : 4))&1)==0 ? 1 : -1;
        for (int dx:SIGNS) for (int dz:SIGNS) column(x+5*dx,z+5*dz,6);
        for (int u=-7;u<=7;u++) for (int v=-7;v<=7;v++) {
            int a=Math.abs(u),b=Math.abs(v),edge=Math.max(a,b);
            if (a+b>12) continue;
            int top=6+switch (id) {
                case "treasury" -> Math.min(5,7-edge);
                case "barracks" -> (7-a)/2;
                case "mint" -> (7-b)/2;
                default -> (7-Math.abs(a-3))/3;
            };
            Block tile=id.equals("market") ? (v%2==0?WARPED_PLANKS:CRIMSON_PLANKS)
                    : id.equals("treasury") ? YELLOW_TERRACOTTA : RED_NETHER_BRICKS;
            put(x+u,top,z+v,edge==7 || a==0 || b==0 ? TRIM : tile);
            if (top>6) put(x+u,top-1,z+v,edge==5?GILDED_BLACKSTONE:STONE);
        }
        for (int i=-5;i<=5;i++) {
            put(x+i,6,z+6,i%3==0 ? SHROOMLIGHT : GILDED_BLACKSTONE);
            if (Math.abs(i)<=2) continue;
            box(x+side*5,1,z+i,x+side*5,4,z+i,STONE);
            box(x+i,1,z-5,x+i,4,z-5,STONE);
        }
        for (int s:SIGNS) {
            box(x+3*s,4,z,x+3*s,5,z,CHAIN);
            put(x+3*s,3,z,SHROOMLIGHT);
        }
        if (id.equals("treasury")) {
            for (int s:SIGNS) {
                box(x+4*s,0,z-4,x+4*s,5,z+4,IRON_BARS);
                box(x+4*s,0,z-1,x+4*s,3,z+1,AIR);
                put(x+4*s,4,z,SHROOMLIGHT);
                box(x-2,0,z+3*s,x+2,0,z+3*s,GILDED_BLACKSTONE);
                put(x+shift,1,z+3*s,GOLD_BLOCK);
                box(x-3*side,0,z+3*s,x-3*side,5,z+3*s,IRON_BARS);
            }
            guard(x,z,true,false);
            // Keep this sentry off the two mirrored barrel slots along the outer wall.
            guard(x+side,z+2,true,false);
        } else if (id.equals("barracks")) {
            for (int s:SIGNS) {
                box(x-2,2,z+3*s,x+2,2,z+3*s,CRIMSON_SLAB);
                box(x-3*side,0,z+3*s,x-3*side,3,z+3*s,STRIPPED_CRIMSON_STEM);
                put(x-3*side,4,z+3*s,SHROOMLIGHT);
                box(x-2,0,z+3*s,x+2,0,z+3*s,CRIMSON_SLAB);
                put(x+3*side,0,z+3*s,SMITHING_TABLE);
                guard(x-2*side,z+s,true,false);
            }
        } else if (id.equals("mint")) {
            for (int s:SIGNS) {
                box(x-2,0,z+3*s,x+2,0,z+3*s,BLAST_FURNACE);
                put(x,1,z+3*s,SHROOMLIGHT);
                box(x,2,z+3*s,x,10,z+3*s,POLISHED_BASALT);
                put(x,11,z+3*s,MAGMA_BLOCK);
            }
            put(x-2*side,0,z,DAMAGED_ANVIL);
            guard(x,z-2,false,false);
        } else {
            for (int s:SIGNS) {
                for (int i=-3;i<=3;i++) put(x+i,3,z+3*s,i%2==0?WARPED_SLAB:CRIMSON_SLAB);
                box(x-3*side,0,z+3*s,x-3*side,2,z+3*s,WARPED_FENCE);
                box(x-2,0,z+3*s,x+2,0,z+3*s,STRIPPED_CRIMSON_STEM);
                put(x+side*3,0,z+3*s,CRAFTING_TABLE);
            }
            guard(x,z,false,false);
        }
        cache(x+3*side,z+shift,id);
        if (!id.equals("market")) cache(x+3*side,z-2*shift,id);
    }

    private void embassy(int side,int row) {
        int booth=(side==mirror ? 0 : 3)+row;
        int x=side*10,z=18+row*9;
        if (right<x-3 || left>x+3 || front<z-3 || back>z+3) return;
        int color=Math.floorMod(booth+Math.floorMod(site.seed()>>>8,5),5);
        var fabric=booth==5 ? YELLOW_WOOL : COLORS[color];
        for (int s:SIGNS) for (int end:SIGNS)
            box(x+s*3,0,z+end*3,x+s*3,4,z+end*3,POLISHED_BASALT);
        for (int i=-3;i<=3;i++) for (int j=-3;j<=3;j++) {
            int top=4+(3-Math.abs(i)+1)/2;
            put(x+i,top,z+j,(j&1)==0?fabric:TRIM);
            if (i==0) put(x,top-1,z+j,j==0?SHROOMLIGHT:fabric);
        }
        box(x+3*side,0,z-1,x+3*side,3,z+1,fabric);
        put(x+3*side,2,z,CHISELED_POLISHED_BLACKSTONE);
        box(x-side*2,0,z-1,x-side*2,0,z+1,CRIMSON_PLANKS);
        put(x+side,0,z-2,switch(color) {
            case 0 -> SMITHING_TABLE;
            case 1 -> SMOKER;
            case 2 -> CARTOGRAPHY_TABLE;
            case 3 -> FLETCHING_TABLE;
            default -> BLAST_FURNACE;
        });
        cache(x+side,z+1,booth==5 ? "market" : "embassy");
    }

    private void gate(int side) {
        int x=side*22;
        for (int u:new int[]{x-4,x+4}) for (int v:new int[]{30,38}) column(u,v,8);
        box(x-5,8,29,x+5,8,39,STONE);
        box(x-3,9,31,x+3,9,37,GILDED_BLACKSTONE);
        box(x-1,10,33,x+1,10,35,SHROOMLIGHT);
        box(x,11,34,x,14,34,POLISHED_BLACKSTONE_WALL);
        box(x-2,0,36,x+2,0,36,TRIM);
        if (side==mirror) {
            if (contains(x,35)) sink.station(site.at(x,0,35),Role.COURT,false,site.outward().toYRot());
        } else guard(x,33,false,true);
        for (int i=0;i<3;i++) {
            int u=side*(6+i);
            box(u,0,41,u,11-i,43,STONE);
            put(u,11-i,42,GILDED_BLACKSTONE);
            put(u,12-i,42,SHROOMLIGHT);
        }
        box(side*5,1,42,side*5,6,42,RED_WOOL);
        put(side*5,7,42,GILDED_BLACKSTONE);
        box(-5,8,41,5,9,43,TRIM);
        put(0,8,42,SHROOMLIGHT);
        // The same eight-rayed sun that hangs over the throne marks the shore entrance.
        for (int i=0;i<=5;i++) {
            int u=side*i;
            box(u,10,42,u,15-i,42,RED_NETHER_BRICKS);
            for (int y=9;y<=17;y++) {
                int distance=i*i+(y-13)*(y-13);
                if (distance<=4) put(u,y,43,SHROOMLIGHT);
                else if (distance<=10 || i==0 || y==13 || i==Math.abs(y-13))
                    put(u,y,43,GILDED_BLACKSTONE);
            }
        }
        guard(side*3,40,false,side==mirror);
    }

    private void bridge() {
        var stairs=POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState();
        for (int v=Math.max(CourtSite.GATE+1,back);v<=Math.min(site.span(),front);v++) {
            int h=site.ramp(v);
            int phase=(v-CourtSite.GATE)%12;
            for (int u=Math.max(-4,left);u<=Math.min(4,right);u++) {
                box(u,h-2,v,u,h+6,v,AIR);
                boolean edge=Math.abs(u)==4;
                int depth=Math.abs(u)<2 ? h-2 : phase<=1 ? -11 :
                        h-2-Math.max(0,5-Math.min(phase,12-phase));
                box(u,Math.max(-11,depth),v,u,h-2,v,BLACKSTONE);
                put(u,h-1,v,edge ? TRIM : Math.abs(u)==3 ? RED_NETHER_BRICKS : STONE);
                if (edge) {
                    put(u,h,v,phase==6?CHISELED_POLISHED_BLACKSTONE:POLISHED_BLACKSTONE_WALL);
                    if (phase==6) {
                        put(u,h+1,v,SHROOMLIGHT);
                        put(u,h+2,v,POLISHED_BLACKSTONE_SLAB);
                    }
                } else if (site.ramp(v+1)>h || site.ramp(v-1)>h) {
                    var facing=site.ramp(v+1)>h ? site.outward() : site.outward().getOpposite();
                    sink.block(site.at(u,h,v),stairs.setValue(StairBlock.FACING,facing));
                }
            }
            if (phase==1 && v<=site.span()-14) {
                for (int s:SIGNS) {
                    box(s*4,0,v,s*4,7,v,POLISHED_BASALT);
                    put(s*4,4,v,GILDED_BLACKSTONE);
                    put(s*4,8,v,SHROOMLIGHT);
                    put(s*3,6,v,CHISELED_POLISHED_BLACKSTONE);
                }
                box(-3,7,v,3,7,v,STONE);
                put(0,6,v,SHROOMLIGHT);
            }
        }
    }
}
