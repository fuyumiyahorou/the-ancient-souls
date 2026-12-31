package dev.theancientsouls.gallery;

import dev.theancientsouls.delve.DelveGallery;
import dev.theancientsouls.expedition.SpireGallery;
import dev.theancientsouls.realms.RealmLayout;
import dev.theancientsouls.realms.RealmSite;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

public final class TowerSites {
    private TowerSites() {}

    public static void collect() {
        Gallery55.add("spire",SpireGallery::build,
                20,23,36, 0,23,0,
                3,5,13, 0,5,4,
                -3.4,20.65,3.8, .7,20.85,-1.6,
                3.7,43.5,5.2, 0,41,-.25);
        Gallery55.add("delve",DelveGallery::build,
                -7,6,-10, 0,1.7,0,
                1,2,-6, 0,1,0,
                0,-21.35,-1.55, 0,-21.5,-4,
                0,-37.3,27.9, 0,-37,22);
        Gallery55.add("tide",(level,c)->realm(level,c,1),
                -13,55,-16, 0,50,-2,
                0,50.6,-9, 0,51,0,
                3,2,3, 0,1,-4,
                20,2,20, 16,3,16);
        Gallery55.add("ember",(level,c)->realm(level,c,2),
                -9,27,-31, 16,4,13,
                0,9.7,-10, 0,9,0,
                3,2,3, 0,1,-4,
                20,2,20, 16,1,16);
        Gallery55.add("astral",(level,c)->realm(level,c,3),
                -14,30,-31, 16,4,14,
                1,10,-10, 0,11,0,
                3,2,3, 0,1,-4,
                21.7,2.15,21.7, 16,4.5,16);
    }

    private static void realm(ServerLevel level,BlockPos origin,int kind) {
        int h=kind==1?49:8;
        var site=new RealmSite(origin.offset(16,0,16),kind,3,8200,origin.above(h));
        if (kind!=1) Gallery55.pad(level,origin.offset(0,h-1,-17),5,3,kind==2?Blocks.NETHERRACK:Blocks.END_STONE);
        var c=site.center();
        RealmLayout.build(level,BoundingBox.fromCorners(c.offset(-28,-6,-28),c.offset(28,h+6,28)),site);
    }
}
