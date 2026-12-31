package dev.theancientsouls.illager.city;

import dev.theancientsouls.illager.army.IllagerArmy.Unit;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import static dev.theancientsouls.illager.army.IllagerArmy.Unit.*;
import static java.lang.Math.abs;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static net.minecraft.world.level.block.Blocks.*;

/** World-space clipping never advances the RNG. Every slice sees the same shuffled districts. */
final class CityPlan {
    static final int FORGE=0,RANGE=1,KENNEL=2,LIBRARY=3,BARRACKS=4;
    private final CitySite site;

    interface Sink {
        void put(BlockPos pos,BlockState state);
        void stock(BlockPos pos,int role);
        void guard(BlockPos pos,Unit unit);
    }

    CityPlan(CitySite site) { this.site=site; }

    void draw(BoundingBox clip,Sink sink) {
        var brush=new Brush(site,clip,sink);
        brush.ground();
        if (site.kind()==CitySite.CITY) brush.palace();
        var random=RandomSource.create(site.seed());
        int[] roles={FORGE,RANGE,KENNEL,LIBRARY,BARRACKS,FORGE,RANGE,KENNEL};
        for (int i=roles.length-1;i>0;i--) {
            int swap=random.nextInt(i+1);
            int previous=roles[swap];
            roles[swap]=roles[i];
            roles[i]=previous;
        }
        if (site.kind()==CitySite.POST) {
            brush.district(0,0,roles[0],random.nextBoolean()?1:-1);
            return;
        }
        int distance=site.kind()==CitySite.CITY?31:10;
        int index=0;
        for (int x=-1;x<=1;x++) for (int z=-1;z<=1;z++) {
            if (x==0 && z==0 || site.kind()==CitySite.CAMP && (x==0 || z==0)) continue;
            brush.district(x*distance,z*distance,roles[index++],random.nextBoolean()?1:-1);
        }
    }

    private record Brush(CitySite site,BoundingBox clip,Sink sink) {
        void put(int x,int y,int z,Block block) {
            var at=site.center().offset(x,y,z);
            if (clip.isInside(at)) sink.put(at,block.defaultBlockState());
        }

        void guard(int x,int z,Unit unit) {
            var pos=site.center().offset(x,0,z);
            if (clip.isInside(pos)) sink.guard(pos,unit);
        }

        void ground() {
            int wall=site.radius()-6;
            int height=site.kind()==CitySite.CITY?8:5;
            var center=site.center();
            for (int x=clip.minX()-center.getX();x<=clip.maxX()-center.getX();x++)
                for (int z=clip.minZ()-center.getZ();z<=clip.maxZ()-center.getZ();z++) {
                    int ax=abs(x),az=abs(z),ring=max(ax,az),across=min(ax,az);
                    Direction d=ax>az?(x>0?Direction.EAST:Direction.WEST):(z>0?Direction.SOUTH:Direction.NORTH);
                    int grade=site.grade(d);
                    // Keep the outer banks intact beyond the four splayed gate ramps.
                    int bank=ring-wall;
                    if (bank>2 && across>3+bank/2) continue;
                    int floor=across<=3+bank/2?Integer.signum(grade)*min(abs(grade),max(0,bank-1)):0;
                    Block paving=across<2?POLISHED_ANDESITE:across==2?CHISELED_STONE_BRICKS:
                            ring>=wall?COARSE_DIRT:ring%7==0?MOSSY_STONE_BRICKS:STONE_BRICKS;
                    for (int y=-12;y<floor-1;y++) put(x,y,z,y>=-5?COBBLESTONE:STONE);
                    put(x,floor-1,z,paving);
                    for (int y=floor;y<=(bank>2 ? floor+4 : clip.maxY()-center.getY());y++) put(x,y,z,AIR);
                    if (ring==wall || ring==wall-1) {
                        for (int y=0;y<height;y++) {
                            if (across<=3 && y<height-1) continue;
                            put(x,y,z,across%6==4?DARK_OAK_LOG:y==height-1?POLISHED_BLACKSTONE_BRICKS:STONE_BRICKS);
                        }
                        if (ring==wall && (across==4 || across%3!=1)) put(x,height,z,DEEPSLATE_BRICKS);
                        if (ring==wall && across==4) put(x,height+1,z,LANTERN);
                    }
                    if (ax>=wall-2 && az>=wall-2 && ax<=wall+2 && az<=wall+2) {
                        int edge=max(abs(ax-wall),abs(az-wall));
                        for (int y=0;y<=height+2;y++) {
                            boolean slit=edge==2 && y==height+1 && (ax==wall || az==wall);
                            boolean entry=az==wall && ax==wall-2 && y<3;
                            boolean floorboard=y==height-1 && !(ax==wall+1 && az==wall);
                            put(x,y,z,slit?IRON_BARS:entry?AIR:edge<2?floorboard?SPRUCE_PLANKS:AIR:
                                    y>height?DARK_OAK_PLANKS:DEEPSLATE_BRICKS);
                        }
                        if (ax==wall+1 && az==wall) for (int y=0;y<=height;y++)
                            sink.put(center.offset(x,y,z),LADDER.defaultBlockState().setValue(
                                    net.minecraft.world.level.block.LadderBlock.FACING,x>0?Direction.WEST:Direction.EAST));
                        put(x,height+5-edge,z,edge==2?POLISHED_BLACKSTONE_BRICKS:DEEPSLATE_TILES);
                        if (edge==0) put(x,height+6,z,LANTERN);
                    }
                    if (bank>=-2 && bank<=2 && across<=6) {
                        int top=height+3-across/2;
                        if (across==4 || across==6) for (int y=0;y<top;y++)
                            put(x,y,z,abs(bank)==2?POLISHED_DEEPSLATE:y==2?RED_WOOL:DARK_OAK_LOG);
                        if (abs(bank)==2 && across<4)
                            for (int y=height+1-across/2;y<top;y++) put(x,y,z,y==top-1?RED_WOOL:DARK_OAK_LOG);
                        put(x,top,z,abs(bank)==2?DEEPSLATE_TILE_SLAB:DEEPSLATE_TILES);
                        if (across==0 && abs(bank)==2) put(x,top+1,z,LANTERN);
                    }
                }
        }

        void palace() {
            var c=site.center();
            for (int x=max(-18,clip.minX()-c.getX());x<=min(18,clip.maxX()-c.getX());x++)
                for (int z=max(-18,clip.minZ()-c.getZ());z<=min(18,clip.maxZ()-c.getZ());z++) {
                    int ax=abs(x),az=abs(z),ring=max(ax,az),across=min(ax,az);
                    if (ring<=15) {
                        if (ring<=1) put(x,-1,z,ring==0?CHISELED_POLISHED_BLACKSTONE:RED_GLAZED_TERRACOTTA);
                        else if (ring==2 || ring==12 && across%3==0) put(x,-1,z,CHISELED_POLISHED_BLACKSTONE);
                        else if (across<=2) put(x,-1,z,RED_TERRACOTTA);
                        if (ring==2 && across==2) put(x,-1,z,SHROOMLIGHT);
                    }
                    if (ring==16 || ring==17) for (int y=0;y<=10;y++) {
                        if (ax<=3 && y<6 || az<=2 && y<5) continue;
                        Block material=across%4==0?POLISHED_BASALT:
                                y>=4 && y<=7?RED_STAINED_GLASS:y==9?CHISELED_POLISHED_BLACKSTONE:DEEPSLATE_TILES;
                        put(x,y,z,material);
                    }
                    // Cross gables end in lit heraldic windows. A high ridge spans the king's arena.
                    int roof=11+max(0,7-across);
                    if (ring==16 || ring==17) for (int y=11;y<roof;y++)
                        put(x,y,z,across==0 || y==roof-1 ? DARK_OAK_LOG :
                                y==13 && across<=3 ? RED_STAINED_GLASS : DEEPSLATE_BRICKS);
                    if (ring==18 && across>=4 && across%4==0)
                        for (int y=0;y<=10;y++) put(x,y,z,y==7?SHROOMLIGHT:POLISHED_BASALT);
                    put(x,roof,z,ring==18 || across==0?POLISHED_BLACKSTONE_BRICKS:DEEPSLATE_TILES);
                    if (across<=6 && (ring==18 || ring%6==0)) put(x,roof-1,z,DARK_OAK_LOG);
                    if (across==0 && ring%6==0) put(x,19,z,LANTERN);
                    if (ax>=12 && az>=12) {
                        int edge=max(abs(ax-15),abs(az-15));
                        if (edge==3) for (int y=12;y<=14;y++)
                            put(x,y,z,y==13 && (ax==15 || az==15)?RED_STAINED_GLASS:DEEPSLATE_BRICKS);
                        put(x,18-edge,z,edge==3?POLISHED_BLACKSTONE_BRICKS:RED_NETHER_BRICKS);
                        if (edge==0) put(x,19,z,SHROOMLIGHT);
                    }
                }
        }

        void district(int x,int z,int role,int hand) {
            var center=site.center().offset(x,0,z);
            if (!clip.intersects(center.getX()-7,center.getZ()-7,center.getX()+7,center.getZ()+7)) return;
            Block cloth=switch(role) {
                case FORGE -> ORANGE_WOOL;
                case RANGE -> LIGHT_GRAY_WOOL;
                case KENNEL -> BROWN_WOOL;
                case LIBRARY -> PURPLE_WOOL;
                default -> RED_WOOL;
            };
            for (int dx=-7;dx<=7;dx++) for (int dz=-7;dz<=7;dz++) {
                int a=abs(dx),b=abs(dz),ring=max(a,b),across=min(a,b);
                if (ring==6) for (int y=0;y<=5;y++) {
                    if (across<=2 && y<5) continue;
                    Block block=across==3 || across==6?DARK_OAK_LOG:y==2?IRON_BARS:
                            y==0?COBBLESTONE:y==4?cloth:SPRUCE_PLANKS;
                    put(x+dx,y,z+dz,block);
                }
                int roof=switch (role) {
                    case RANGE -> 6+(7-b)/2;
                    case LIBRARY -> 6+(7-ring);
                    case KENNEL -> 6+(7+dz)/4;
                    case FORGE -> 6+(7-min(a,b))/2;
                    default -> 6+(7-a)/2;
                };
                put(x+dx,roof,z+dz,ring==7 || a%2==1?DARK_OAK_PLANKS:cloth);
                if (ring==6) for (int y=6;y<roof;y++)
                    put(x+dx,y,z+dz,across==0?DARK_OAK_LOG:across<=2 && y==7?GLASS_PANE:cloth);
                if (ring==7 && across==3) {
                    for (int h=0;h<roof;h++) put(x+dx,h,z+dz,h==4?cloth:DARK_OAK_LOG);
                }
            }
            furnish(x,z,role,hand);
            // Mirrored side bays leave a five-block through lane in both directions.
            Block desk=switch(role) {
                case FORGE -> SMITHING_TABLE;
                case RANGE -> FLETCHING_TABLE;
                case KENNEL -> HAY_BLOCK;
                case LIBRARY -> BOOKSHELF;
                default -> CRAFTING_TABLE;
            };
            put(x+4*hand,0,z-4,desk);
            put(x+4*hand,1,z-4,LANTERN);
            put(x-4*hand,0,z+4,role==LIBRARY?CARTOGRAPHY_TABLE:CRAFTING_TABLE);
            put(x-4*hand,1,z+4,LANTERN);
            put(x-3*hand,0,z-3,role==KENNEL?HAY_BLOCK:DARK_OAK_PLANKS);
            put(x-3*hand,0,z-4,DARK_OAK_PLANKS);
            put(x-4*hand,0,z-3,DARK_OAK_PLANKS);
            // A trip plate sounds a local alarm without registering a village bell POI.
            put(x+3*hand,-1,z+5,STONE);
            put(x+3*hand,0,z+4,STONE_PRESSURE_PLATE);
            put(x+3*hand,0,z+5,NOTE_BLOCK);
            var chest=center.offset(4*hand,0,4);
            if (clip.isInside(chest)) sink.stock(chest,role);
            Unit leader=site.kind()==CitySite.POST?CAPTAIN:switch(role) {
                case FORGE -> KNIGHT;
                case KENNEL -> TAMER;
                case LIBRARY -> ARCHMAGE;
                case BARRACKS -> site.kind()==CitySite.CITY?GENERAL:CAPTAIN;
                default -> CAPTAIN;
            };
            guard(x+2*hand,z-2,leader);
            guard(x-2*hand,z+2,site.kind()==CitySite.POST && site.stage()==0?BOWMAN:switch(role) {
                case FORGE -> SHIELD;
                case KENNEL -> HOUND;
                case LIBRARY -> site.stage()>=3?HEXER:EVOKER;
                case BARRACKS -> AXEMAN;
                default -> BOWMAN;
            });
            if (site.kind()!=CitySite.POST) guard(x,z-4,switch(role) {
                case FORGE -> RIDER;
                case KENNEL -> RAVAGER;
                default -> BOWMAN;
            });
        }

        void furnish(int x,int z,int role,int hand) {
            int far=x-5*hand,near=x+5*hand;
            switch (role) {
                case FORGE -> {
                    for (int y=0;y<=11;y++) put(near,y,z-4,y==0?BLAST_FURNACE:y==10?MAGMA_BLOCK:BRICKS);
                    put(near,12,z-4,STONE_BRICK_WALL);
                    put(near,0,z-3,DAMAGED_ANVIL);
                    put(far,0,z+3,CAULDRON);
                }
                case RANGE -> {
                    for (int i=3;i<=5;i++) {
                        put(far,0,z-i,HAY_BLOCK);
                        put(far,1,z-i,i==4?TARGET:HAY_BLOCK);
                    }
                    put(near,0,z-3,FLETCHING_TABLE);
                }
                case KENNEL -> {
                    for (int i=3;i<=5;i++) {
                        put(far,0,z+i,HAY_BLOCK);
                        put(x-3*hand,0,z+i,DARK_OAK_FENCE);
                    }
                    put(near,0,z-4,CAULDRON);
                }
                case LIBRARY -> {
                    for (int i=3;i<=5;i++) for (int y=0;y<4;y++) {
                        put(far,y,z-i,BOOKSHELF);
                        put(near,y,z-i,BOOKSHELF);
                    }
                    put(x-4*hand,0,z+3,LECTERN);
                }
                case BARRACKS -> {
                    for (int i=3;i<=5;i++) for (int y:new int[]{0,2}) {
                        put(far,y,z-i,i==5?WHITE_WOOL:RED_WOOL);
                        put(near,y,z-i,i==5?WHITE_WOOL:RED_WOOL);
                    }
                    put(far,0,z+3,GRINDSTONE);
                }
            }
        }
    }
}
