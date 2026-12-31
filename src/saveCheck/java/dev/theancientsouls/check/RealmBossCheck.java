package dev.theancientsouls.check;

import dev.theancientsouls.check.DelveBossCheck.Subject;
import net.minecraft.client.Minecraft;

public final class RealmBossCheck {
    private static final Subject[] SUBJECTS = {
            new Subject("tide_regent", 1.00, 6.8, .82, -35),
            new Subject("forge_colossus", 1.45, 7.5, .43, -32),
            new Subject("veil_ray", 1.48, 7.2, 1.65, -38)
    };

    public static boolean tick(Minecraft mc) {
        return DelveBossCheck.tick(mc, SUBJECTS, 4);
    }
}
