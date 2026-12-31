package dev.theancientsouls.clientmap;

import net.minecraft.client.gui.GuiGraphics;

/** Integer pixel runs, anchored to the scroll rather than the terrain under it. */
final class ScrollPaper {
    static final int INK = 0xff432516, RED = 0xff852f1c;
    private static final int[] WOOD = {
            INK, 0xff85502f, 0xffbe8245, 0xffde9e56, 0xffb47139, 0xff874125, 0xff65341e, INK
    };
    private static final int[] BRASS = {
            INK, 0xffaf6f2e, 0xfff4c163, 0xffffe399, 0xffefad42, 0xffd78d28, 0xff996024, INK
    };

    private ScrollPaper() {}

    private static int noise(int x, int y) {
        int v = x*0x7219513 + y*0x188f9ad + 279;
        v = (v ^ v>>>13)*0x45d9f3b;
        return v ^ v>>>16;
    }

    // Batch the paper and dowel strokes in one draw. The sheet never needs a texture allocation.
    @SuppressWarnings("deprecation")
    static void sheet(GuiGraphics g, int x, int y, int w, int h, boolean small) {
        g.drawManaged(() -> {
            if (!small || x+w+2<=g.guiWidth() && y+h+2<=g.guiHeight())
                g.fill(x+2,y+3,x+w+2,y+h+2,0x650e0804);
            g.fill(x,y,x+w,y+h,INK);
            g.fill(x+1,y+1,x+w-1,y+h-1,0xffa96f39);
            g.fill(x+2,y+2,x+w-2,y+h-2,0xffd49c53);
            g.fill(x+3,y+3,x+w-3,y+h-3,0xffe0b66b);
            g.fill(x+5,y+5,x+w-5,y+h-5,0xffebc884);

            // Fibres, worn spots and isolated flecks. Avoid visible periodic tiling.
            for (int j=5; j<h-6; j+=5) for (int i=5; i<w-10; i+=6) {
                int n = noise(i,j);
                int px=x+i+(n&3), py=y+j+((n>>>2)&3);
                if ((n&0x40)==0) {
                    int len = (n>>>7)&3;
                    g.fill(px,py,px+len+1,py+1,n<0 ? 0xffe2bd7c : 0xfff4d48f);
                }
                if ((n&0x300)==0) g.fill(px+1,py+1,px+2,py+2,n<0 ? 0xffd5ae68 : 0xfff7db99);
                if (!small && (n&0xfc00)==0 && px>x+10 && py>y+10 && py<y+h-10 && px<x+w-11) {
                    g.fill(px-4,py-3,px+5,py+3,0x0d944514);
                    g.fill(px-7,py-1,px+7,py+2,0x0b944514);
                    g.fill(px-2,py-4,px+2,py+4,0x0a944514);
                }
            }
            for (int j=3; j<h-4; j+=2) {
                int n=noise(17,j);
                g.fill(x+1,y+j,x+2+(n&3),y+j+2,0xffbf8546);
                g.fill(x+w-2-((n>>>4)&3),y+j,x+w-1,y+j+2,0xffc38d48);
            }
            if (!small) {
                roller(g,x-4,y+2,w+8);
                roller(g,x-4,y+h-10,w+8);
            }
        });
    }

    private static void roller(GuiGraphics g,int x,int y,int w) {
        g.fill(x+8,y+7,x+w-8,y+10,0x58241409);
        for (int i=0;i<8;i++) g.fill(x+1,y+i,x+w-1,y+i+1,WOOD[i]);
        for (int i=15;i<w-20;i+=17) {
            int n=noise(i,y);
            int row=y+2+(n&3);
            g.fill(x+i,row,x+i+3+((n>>>4)&7),row+1,n<0?0xff99512b:0xffd28f48);
        }
        for (int side=0;side<2;side++) {
            int cap=side==0?x:x+w-9;
            g.fill(cap,y-1,cap+9,y+9,INK);
            g.fill(cap+1,y-2,cap+8,y+10,INK);
            g.fill(cap+1,y,cap+8,y+8,0xff985029);
            g.fill(cap+2,y-1,cap+7,y+2,0xffcf8140);
            g.fill(cap+2,y,cap+4,y+3,0xfff2af59);
            g.fill(cap+2,y+6,cap+7,y+9,0xff63331d);
            int band=side==0?x+10:x+w-15;
            g.fill(band-1,y-1,band+6,y+9,INK);
            for (int i=0;i<8;i++) g.fill(band,y+i,band+5,y+i+1,BRASS[i]);
            g.fill(band+1,y+1,band+2,y+6,0xffffdc74);
            g.fill(band+3,y+4,band+4,y+5,0xff9d4d18);
        }
    }

    static void frame(GuiGraphics g,int x,int y,int w,int h) {
        g.renderOutline(x-3,y-3,w+6,h+6,0xffa26832);
        g.renderOutline(x-1,y-1,w+2,h+2,INK);
        for (int i=0;i<4;i++) {
            int u=(i&1)==0?x-2:x+w+1, v=i<2?y-2:y+h+1;
            g.fill(u-2,v-2,u+3,v+3,INK);
            g.fill(u-1,v-1,u+2,v+2,0xffbd7735);
            g.fill(u-1,v-1,u+1,v+1,0xffffdc7b);
        }
    }
}
