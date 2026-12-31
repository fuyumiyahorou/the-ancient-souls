package dev.theancientsouls.gallery;

import dev.theancientsouls.curse.tomb.CryptGallery;
import dev.theancientsouls.ecology.RockGallery;
import dev.theancientsouls.landmarks.LandmarkGallery;

public final class SkillSites {
    private SkillSites() {}

    public static void collect() {
        CryptGallery.collect();
        LandmarkGallery.collect();
        RockGallery.collect();
    }
}
