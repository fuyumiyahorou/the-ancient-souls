package dev.theancientsouls.clienthud;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Originals from art/ui/hud.pixels, in the vanilla GUI sprite atlas. */
public final class HudIcons {
    private HudIcons() {}
    static final String NAMES = "compass quill camp pick skull home star stone grave event center layers player tower seal_yellow seal_cyan seal_red altar reward drain web regen frenzy champion boss heavy dodge parry pain charm lining shaft anchor tired broken ring grip bestiary unknown_mob aff_illager aff_curse aff_myth aff_nature aff_ender aff_gold aff_aquatic form_normal form_elite form_flame form_champion form_boss form_subtype";
    private static final Map<String,ResourceLocation> SPRITES = new HashMap<>();
    static {
        for (String id:NAMES.split(" "))
            SPRITES.put(id,ResourceLocation.fromNamespaceAndPath(MOD_ID,"hud/icons/"+id));
    }

    public static void draw(GuiGraphics g,String id,int x,int y,int size) {
        ResourceLocation sprite=SPRITES.get(id);
        if (sprite==null) throw new IllegalArgumentException("Unknown HUD sprite "+id);
        if (size>0) g.blitSprite(sprite,x,y,size,size);
    }
}
