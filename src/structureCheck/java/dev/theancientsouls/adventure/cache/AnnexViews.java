package dev.theancientsouls.adventure.cache;

import dev.theancientsouls.gallery.Gallery55;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

public final class AnnexViews {
    private AnnexViews() {}

    public static void collect() {
        for(var kind:new AnnexKind[]{AnnexKind.GUILD,AnnexKind.MINE,AnnexKind.TIDE,
                AnnexKind.QUAY,AnnexKind.SUN,AnnexKind.BONES}) {
            Gallery55.add("annex_"+kind.name().toLowerCase(Locale.ROOT),(level,c)->{
                Gallery55.pad(level,c,11,5,kind.nether()?Blocks.SOUL_SOIL:Blocks.STONE);
                if(kind==AnnexKind.SUN) {
                    // Sand rests on the solid plinth. Sandstone is not accepted by AnnexPiece.soil.
                    for(var pos:BlockPos.betweenClosed(c.offset(-11,0,-11),c.offset(11,0,11)))
                        level.setBlock(pos,Blocks.SAND.defaultBlockState(),18);
                }
                if(kind.wet()) {
                    for(var pos:BlockPos.betweenClosed(c.offset(-11,1,-11),c.offset(11,9,11))) {
                        boolean wall=Math.abs(pos.getX()-c.getX())==11 || Math.abs(pos.getZ()-c.getZ())==11;
                        level.setBlock(pos,(wall?Blocks.PRISMARINE:Blocks.WATER).defaultBlockState(),18);
                    }
                }
                var wing=new AnnexPiece(c.above(),kind,0,3,kind.wet());
                if(!wing.place(level))throw new IllegalStateException("rejected gallery annex "+kind);
            }, kind.wet()?8:10,kind.wet()?8:10,kind.wet()?9:14, .5,2,.5,
                    .3,kind.dig()?4:2.75,8.8, .5,kind.dig()?.5:2.6,0,
                    .5,kind.dig()?1:2.45,1.5, -2.5,kind.dig()?.2:1.8,-1.7);
        }
    }
}
