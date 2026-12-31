package dev.theancientsouls.waypoints;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

public final class WaypointGallery {
    private WaypointGallery() {}

    public static void collect() {
        for (var kind:Waypoints.Kind.values()) {
            double[] views=switch (kind) {
                case PAVILION -> new double[]{6,5,9, 0,2,0, 0,2.5,4, 0,1.7,-1};
                case KILN -> new double[]{6,6,9, 0,2,0, 0,2.4,4, 0,1.4,-1};
                case SMOKEHOUSE -> new double[]{6,5,10, 0,2.5,0, 0,2.3,2.6, 0,1.5,-1};
                case WINDMILL -> new double[]{6,6.5,13, 0,5,0, -1,2.4,2, 0,1.8,-2};
                case CELLAR -> new double[]{6,6,9, 0,1.5,0, -2,3.4,3, -2,0,1, 1,-3.5,2.7, 0,-4,-2};
                case REDOUBT -> new double[]{8,8,11, 0,3,0, 0,2.5,4, -1,3,0, -1.5,6.5,0, -2,5,-2};
                case SIPHON -> new double[]{7,7,10, 0,2,0, .1,2,4, 0,-1,1, 1,-4.3,2.8, 1,-5,-2};
                case FUNGUS -> new double[]{6,5,9, 0,2,0, -.5,2.4,3, 0,1.7,-1};
                case SLAG_RUN -> new double[]{7,7,11, 0,2,0, 0,2.4,3, 0,1,-3};
                case BELLOWS -> new double[]{7,6,11, 0,3,0, 0,2.4,3, 0,2,-2};
                case ORRERY -> new double[]{7,7,12, 0,4,0, -1,3,4, 0,3,0};
                case FRACTURE -> new double[]{7,7,12, 0,4,0, 2.1,3.2,1.1, 0,2.3,0};
                case SPIRE -> new double[]{8,8,12, 0,4,0, 2,2.5,4, 0,3,0, -1,10.5,4, 0,9,2};
                default -> new double[]{6,5.5,9, 0,2,0};
            };
            Gallery55.add("wp_"+kind.id,(level,c)->build(level,c,kind,false),views);
        }
        for (var kind:Waypoints.Kind.values()) {
            if (Layouts.compact(kind)==null) continue;
            double[] views=switch (kind) {
                case SIPHON -> new double[]{-2.4,5.3,3.8, -.25,1.4,-.2, -.25,-4.45,1.32, .1,-5.15,-.65};
                case SPIRE -> new double[]{-3.7,5.5,4.6, 0,2.8,-.5};
                case REDOUBT -> new double[]{2.5,4.2,4.6, 0,2.7,-.5};
                case RELIQUARY, KILN -> new double[]{2.2,3.8,4.3, 0,2.3,-.5};
                case PAVILION -> new double[]{1.7,2.9,4.1, 0,2,-.3};
                case FUNGUS, ORCHARD -> new double[]{2.5,3.7,3.7, 0,1.8,-.2};
                default -> new double[]{1.8,3.5,3.9, 0,1.9,-.35};
            };
            Gallery55.add("wp_small_"+kind.id,(level,c)->build(level,c,kind,true),views);
        }
    }

    private static void build(ServerLevel level,BlockPos c,Waypoints.Kind kind,boolean small) {
        Gallery55.pad(level,c,9,kind.depth+3,Blocks.STONE);
        if (kind==Waypoints.Kind.RAFT) {
            for (int x=-8;x<=8;x++) for (int z=-8;z<=8;z++) {
                level.setBlock(c.offset(x,0,z),Blocks.AIR.defaultBlockState(),Waypoints.FLAGS);
                level.setBlock(c.offset(x,-1,z),Blocks.WATER.defaultBlockState(),Waypoints.FLAGS);
            }
        }
        if (!Waypoints.build(level,c,kind,small))
            throw new IllegalStateException("Could not stage "+(small?"small ":"")+kind.id);
        if (kind==Waypoints.Kind.RAFT) return;
        var around=switch (kind) {
            case RELIQUARY, SLAG_RUN, BELLOWS, FUNGUS -> Blocks.NETHERRACK;
            case ORCHARD, ORRERY, SPIRE, FRACTURE -> Blocks.END_STONE;
            case KILN -> Blocks.SANDSTONE;
            case SMOKEHOUSE -> Blocks.SNOW_BLOCK;
            default -> Blocks.GRASS_BLOCK;
        };
        int radius=small?1:kind.radius;
        for (int x=-9;x<=9;x++) for (int z=-9;z<=9;z++)
            if (Math.abs(x)>radius || Math.abs(z)>radius)
                level.setBlock(c.offset(x,0,z),around.defaultBlockState(),Waypoints.FLAGS);
    }
}
