package dev.theancientsouls.clientmap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.clientmap.SurveyTile.*;

/** Only allocated for visible, nonempty sheets. The owner clips the shared world projection. */
final class SurveyRaster {
    private final ResourceLocation key;
    private final DynamicTexture texture;
    private final SurveyTile tile;
    private int minX, minZ, maxX=SIZE, maxZ=SIZE;

    SurveyRaster(SurveyTile tile) {
        this.tile=tile;
        key=ResourceLocation.fromNamespaceAndPath(MOD_ID,"survey/"+tile.x+"_"+tile.z);
        texture=new DynamicTexture(SIZE,SIZE,true);
        texture.setFilter(false,false);
        Minecraft.getInstance().getTextureManager().register(key,texture);
    }

    void release() {
        var manager=Minecraft.getInstance().getTextureManager();
        manager.release(key);
        // DynamicTexture.close clears pixels only after the native image and GL id are released.
        // Don't count an attempted eviction as proof of actual release.
        if (texture.getPixels()==null && manager.getTexture(key,null)==null) MapSurvey.releases++;
    }

    void dirty(int x0,int z0,int x1,int z1) {
        int x=tile.x<<8, z=tile.z<<8;
        minX=Math.min(minX,Math.max(0,x0-x));
        minZ=Math.min(minZ,Math.max(0,z0-z));
        maxX=Math.max(maxX,Math.min(SIZE,x1-x));
        maxZ=Math.max(maxZ,Math.min(SIZE,z1-z));
    }

    void draw(GuiGraphics g,int x,int y,int zoom) {
        g.blit(key,x,y,SIZE*zoom,SIZE*zoom,0f,0f,SIZE,SIZE,SIZE,SIZE);
    }

    // Two-pass city-block distance transform on just the dirty patch plus its eight-cell halo.
    // A missing adjacent sheet fades to paper; installing that sheet invalidates the seam.
    boolean upload(int[] distance) {
        if (minX>=maxX || minZ>=maxZ) return false;
        int stride=maxX-minX+2*FADE, rows=maxZ-minZ+2*FADE;
        int x0=(tile.x<<8)+minX-FADE, z0=(tile.z<<8)+minZ-FADE;
        int i=0;
        for (int z=0;z<rows;z++) {
            for (int x=0;x<stride;x++,i++) {
                int v=MapSurvey.known(x0+x,z0+z) ? FADE+1 : 0;
                if (x>0) v=Math.min(v,distance[i-1]+1);
                if (z>0) v=Math.min(v,distance[i-stride]+1);
                distance[i]=v;
            }
        }
        for (int z=rows-1;z>=0;z--) {
            for (int x=stride-1;x>=0;x--) {
                i--;
                if (x<stride-1) distance[i]=Math.min(distance[i],distance[i+1]+1);
                if (z<rows-1) distance[i]=Math.min(distance[i],distance[i+stride]+1);
            }
        }

        var pixels=texture.getPixels();
        for (int z=minZ;z<maxZ;z++) {
            for (int x=minX;x<maxX;x++) {
                int wx=(tile.x<<8)+x,wz=(tile.z<<8)+z;
                int depth=distance[(z-minZ+FADE)*stride+x-minX+FADE];
                int ink=tile.ink[index(x,z)]&255;
                int abgr=0;
                if (show(wx,wz,depth)) {
                    if (ink==SurveyInk.VOID) {
                        if (star(wx,wz)) abgr=0xff554969; // 0x694955 ink in NativeImage ABGR order
                    } else {
                        int y=tile.height[index(x,z)];
                        int north=MapSurvey.elevation(wx,wz-1,y), west=MapSurvey.elevation(wx-1,wz,y);
                        int rgb=MapRelief.shade(SurveyInk.RGB[ink],y,north,west);
                        abgr=0xff000000 | ((rgb&255)<<16) | (rgb&0xff00) | (rgb>>>16&255);
                    }
                }
                pixels.setPixelRGBA(x,z,abgr);
            }
        }
        texture.bind();
        pixels.upload(0,minX,minZ,minX,minZ,maxX-minX,maxZ-minZ,false,false);
        minX=minZ=SIZE;
        maxX=maxZ=0;
        return true;
    }

    static boolean star(int x,int z) {
        int bits=x*0x9e3779b9 ^ z*0x45d9f3b;
        bits=(bits ^ (bits>>>16))*0x45d9f3b;
        return ((bits ^ (bits>>>16))&127)==1;
    }
}
