package dev.theancientsouls.clienthud;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/** Six independent parts, viewed from the front. Returns whether the aid key should be offered. */
final class InjuryHud {
    private static final Part[] BODY={
            new Part(10,0,16,16),new Part(10,17,16,24),
            new Part(27,17,8,24),new Part(1,17,8,24),
            new Part(19,42,9,23),new Part(9,42,9,23)
    };
    private record Part(int x,int y,int w,int h) {}

    private InjuryHud() {}

    static boolean critical(VitalSnapshot v,int index) {
        return v.hp(index)<.4f*v.max(index);
    }

    static boolean body(GuiGraphics g,Font f,int left,int top,VitalSnapshot v) {
        boolean help=false;
        for (int i=0;i<BODY.length;i++) {
            Part p=BODY[i];
            int x=left+p.x, y=top+p.y, right=x+p.w, bottom=y+p.h;
            float hp=v==null?1:v.hp(i), max=v==null?1:v.max(i);
            boolean full=hp>=max, bad=i<2 && v!=null && critical(v,i);
            g.fill(x,y,right,bottom,0xff090910);
            g.fill(x+1,y+1,right-1,bottom-1,bad?0xff81231f:0xff443238);
            if (hp>0) {
                int height=full?p.h-2:Math.min(p.h-3,(int)Math.ceil((p.h-2)*hp/max));
                int line=bottom-1-height;
                g.fill(x+1,line,right-1,bottom-1,full?0xff82d87a:bad?0xffff5941:0xffffbc45);
                g.fill(x+1,line,right-1,line+1,full?0xffb2f28d:bad?0xffffaf77:0xffffdc80);
                g.fill(right-2,line,right-1,bottom-1,full?0xff378054:bad?0xffb92b21:0xffab561d);
            }
            int cx=x+p.w/2, cy=y+p.h/2;
            if (bad) {
                help=true;
                VitalIsland.label(g,f,"!",cx-f.width("!")/2,cy-3,7,0xfffff9eb);
            } else if (hp<=0) {
                help=true;
                for (int j=-2;j<=2;j++) {
                    g.fill(cx+j,cy+j,cx+j+1,cy+j+1,0xfffff9eb);
                    g.fill(cx+j,cy-j,cx+j+1,cy-j+1,0xfffff9eb);
                }
            }
        }
        return help;
    }

    static void temperature(GuiGraphics g, float celsius) {
        float risk = Mth.clamp(Math.abs(celsius-37)-1.5f,0,1);
        if (!(risk > 0)) return;
        int rgb = celsius < 37 ? 0x71cbff : 0xff6231;
        int w = g.guiWidth(), h = g.guiHeight();
        for (int i=0; i<8; i++) {
            int color = (int)((8-i)*9*risk)<<24 | rgb;
            g.renderOutline(i,i,w-2*i,h-2*i,color);
        }
    }
}
