package dev.theancientsouls.curse.tomb;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.world.level.block.Blocks;

public final class CryptGallery {
    private CryptGallery() {}

    public static void collect() {
        for (int variant:new int[]{CryptSite.MOON,CryptSite.ROYAL}) {
            boolean royal=variant==CryptSite.ROYAL;
            int up=royal?8:17;
            Gallery55.add(royal?"crypt_royal":"crypt_moon",(level,c)->{
                Gallery55.pad(level,c.south(36).above(up-1),17,3,royal?Blocks.NETHERRACK:Blocks.GRASS_BLOCK);
                var site=new CryptSite(c,variant,3,42L);
                new CryptPlan(site).draw(site.bounds(),new CryptPiece.Writer(level,site));
            }, 5,up+5,49,0,up+3,36, 0,up+2,royal?26:32,0,up-5,royal?19:25, 3,3,10,-1,4,-8,
                    0,2,-20,1,2,-30);
        }
    }
}
