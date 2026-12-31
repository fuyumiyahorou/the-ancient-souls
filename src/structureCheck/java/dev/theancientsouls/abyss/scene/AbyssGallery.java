package dev.theancientsouls.abyss.scene;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

public final class AbyssGallery {
    private AbyssGallery() {}

    public static void build(ServerLevel level,BlockPos c) {
        var writer=new AbyssScene(level,c);
        var preview=new AbyssPlan.Sink() {
            @Override public void place(int x,int y,int z,Block block) { writer.place(x,y,z,block); }
            @Override public void tablet(int x,int y,int z,String name) { writer.tablet(x,y,z,name); }
            @Override public void cache(int x,int z) { writer.cache(x,z); }
            @Override public void sentry(int x,int z,boolean cantor) {} // No combat in a gallery.
        };
        for (int z=-5;z<=5;z++) for (int x=-2;x<=2;x++) AbyssPlan.draw(x,z,5,preview);
    }
}
