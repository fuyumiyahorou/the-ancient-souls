package dev.theancientsouls.clienthud;

import dev.theancientsouls.combat.BattleHud;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.trauma.Trauma;
import java.util.List;
import dev.theancientsouls.clienthud.HudLayout.Box;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

/** Append synchronized survival conditions to the vanilla rows without installing dummy effects. */
record HudConditions(int thirst,int parasites,int relief,int tired,int broken,boolean exhausted,float guard) {
    private static final ResourceLocation BACK=ResourceLocation.withDefaultNamespace("hud/effect_background");
    static final HudConditions NONE=new HudConditions(0,0,0,0,0,false,-1);

    static HudConditions read(Player p) {
        var v=PlayerState.vitals(p);
        float remaining=SurvivalHud.value(v,"stamina",100);
        boolean guarding=p.isBlocking() && remaining>0 && !Trauma.armsDisabled(p) && !Equipment.broken(p.getUseItem());
        return new HudConditions(v.getInt("thirst"),v.getInt("parasites"),Trauma.reliefTicks(p),
                BattleHud.remaining("tired"),BattleHud.remaining("broken"),remaining<=0,guarding?remaining:-1);
    }

    int positive() { return (relief>0?1:0)+(guard>=0?1:0); }
    int negative() { return (thirst>0?1:0)+(parasites>0?1:0)+(exhausted||tired>0?1:0)+(broken>0?1:0); }

    // Use vanilla's own origin while it is free. Wrap around fixed rectangles before
    // the first icon pass, so the delayed sprite and extension renderer agree with it.
    static Box box(int w,int h,Box island,Box bosses,int x,int y,List<Box> vanilla,List<Box> custom) {
        var compass=HudLayout.defaults(HudLayout.Slot.SEASON,w,h);
        if (x>=0 && free(x,y,w,h,island,bosses,compass,vanilla,custom)) return new Box(x,y,24,24);
        for (int row=1;row<=h-63;row+=25) {
            for (int col=w-25;col>=0;col-=25) {
                if (free(col,row,w,h,island,bosses,compass,vanilla,custom)) return new Box(col,row,24,24);
            }
        }
        return new Box(x,y,24,24);
    }

    private static boolean free(int x,int y,int w,int h,Box island,Box boss,Box compass,
                                List<Box> vanilla,List<Box> custom) {
        if (island.overlap(x,y,24,24)>0 || boss.overlap(x,y,24,24)>0 || compass.overlap(x,y,24,24)>0
                || x<w/2+11 && x+24>w/2-11 && y<h/2+11 && y+24>h/2-11) return false;
        for (var b:vanilla) if (b.overlap(x,y,24,24)>0) return false;
        for (var b:custom) if (b.overlap(x,y,24,24)>0) return false;
        return true;
    }

    void render(GuiGraphics g) {
        int n=0;
        if (relief>0) show(g,true,n++,HudGlyph.RELIEF,seconds(relief));
        if (guard>=0) show(g,true,n,HudGlyph.GUARD,SurvivalHud.decimal(guard));
        n=0;
        if (thirst>0) show(g,false,n++,HudGlyph.THIRST,thirst+"s");
        if (parasites>0) show(g,false,n++,HudGlyph.PARASITE,parasites+"s");
        if (exhausted || tired>0) show(g,false,n++,HudGlyph.EMPTY,exhausted?"0":seconds(tired));
        if (broken>0) show(g,false,n,null,seconds(broken));
    }

    private static String seconds(int ticks) {
        return ticks<40?SurvivalHud.decimal(Math.ceilDiv(ticks,2)/10f)+"s":Math.ceilDiv(ticks,20)+"s";
    }

    private static void show(GuiGraphics g,boolean good,int index,HudGlyph glyph,String number) {
        var b=HudLayout.effect(good,index);
        int x=b.x(),y=b.y();
        g.blitSprite(BACK,x,y,24,24);
        if (glyph==null) HudIcons.draw(g,"broken",x+6,y+2,12);
        else glyph.draw(g,x+7,y+3);
        Panels.centered(g,Minecraft.getInstance().font,number,x+12,y+13,21,good?0xdeffef:0xffe4cb);
    }
}
