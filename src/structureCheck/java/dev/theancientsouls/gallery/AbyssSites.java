package dev.theancientsouls.gallery;

import dev.theancientsouls.abyss.city.ArchiveGallery;
import dev.theancientsouls.abyss.scene.AbyssGallery;

public final class AbyssSites {
    private AbyssSites() {}

    public static void collect() {
        Gallery55.add("archive",ArchiveGallery::build,
                4.5,12,30, 0,10.3,22,
                0,9.65,22.15, 0,1,14,
                0,2.4,5.8, 0,1,-3,
                10.5,1.7,0, 18,1,0,
                -10.5,1.7,0, -16,1,-1,
                0,1.7,-12, 0,1,-17,
                -15,1.7,-5.4, -15,1,-10.6);
        Gallery55.add("abyss",AbyssGallery::build,
                47,34,-38, 0,2,-28,
                0,2,-68, 0,6,-51,
                18,2,-16, 31,3.4,-16,
                0,3,1, 0,5,20,
                0,4,29, 0,6,76,
                -11,1.75,-58.7, -12,1.5,-53);
    }
}
