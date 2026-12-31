package dev.theancientsouls.clientmap;

import com.mojang.math.Axis;
import dev.theancientsouls.cartography.MapMarkers;
import dev.theancientsouls.clienthud.HudIcons;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.events.EventKind;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

import static dev.theancientsouls.clientmap.ParchmentScreen.text;

/** One projection for the parchment, the miniature, picking and cursor-centred zoom. */
record MapInk(int x, int y, int w, int h, int cx, int cz, int zoom, int filter) {
    static final String[] ICONS = {"camp","pick","skull","home","star"};
    private static final int[] INKS = {0xff2a7771,0xff972f24,0xff9a590e,0xff694070};
    private static final EventKind[] EVENTS = EventKind.values();

    int sx(int block) { return x+w/2+(block-cx)*zoom+zoom/2; }
    int sy(int block) { return y+h/2+(block-cz)*zoom+zoom/2; }
    int blockX(double px) { return cx+Mth.floor((px-x-w/2)/zoom); }
    int blockZ(double py) { return cz+Mth.floor((py-y-h/2)/zoom); }
    boolean contains(double px, double py) { return px>=x && px<x+w && py>=y && py<y+h; }

    MapSurvey.Pin pick(int mx,int my) {
        MapSurvey.Pin found = null;
        int best=8*8;
        for (var pin:MapSurvey.pins()) {
            if (filter>=0 && filter!=pin.icon()) continue;
            int px=sx(pin.x()), py=sy(pin.z());
            if (!contains(px,py) || !MapSurvey.canMark(pin.x(),pin.z())) continue;
            int distance=(mx-px)*(mx-px)+(my-py)*(my-py);
            if (distance<=best) { best=distance; found=pin; }
        }
        return found;
    }

    Component draw(GuiGraphics g,Player p,int layers,int mx,int my,boolean mini) {
        MapSurvey.draw(g,x,y,w,h,cx,cz,zoom);
        g.enableScissor(x,y,x+w,y+h);
        Component tip = (layers&4)!=0 ? event(g,p,mx,my) : null;
        int size=mini?8:16, r=size/2;
        int best=Integer.MAX_VALUE;
        MapMarkers.Icon hover=null,under=null;
        if ((layers&3)!=0) for (var icon:MapMarkers.visible(
                blockX(x),blockZ(y),blockX(x+w-1),blockZ(y+h-1))) {
            var mark=icon.mark();
            int px=sx(mark.x()),py=sy(mark.z());
            boolean stone=mark.kind()==0;
            if ((layers & (stone?1:2))==0 || !contains(px,py)
                    || !(stone?MapSurvey.explored(mark.x(),mark.z()):MapSurvey.canMark(mark.x(),mark.z()))) continue;
            HudIcons.draw(g,stone?"stone":"grave",px-r,py-r,size);
            if (stone && mark.pinned()) HudIcons.draw(g,"star",px,py-r-1,r);
            if (!stone) {
                // A short tally also distinguishes the three states without relying on colour.
                g.fill(px-r,py+r-2,px+r,py+r+1,0xff34251e);
                g.fill(px-r+1,py+r-1,px+r-1,py+r,INKS[mark.kind()]);
                for (int i=0;i<mark.kind();i++) g.fill(px-r+1+i*2,py+r-2,px-r+2+i*2,py+r,0xffffde87);
            }
            if (!mini && Math.abs(mx-px)<=r && Math.abs(my-py)<=r) {
                int distance=(mx-px)*(mx-px)+(my-py)*(my-py);
                if (distance<best || distance==best && !stone && hover.mark().kind()==0) {
                    under=hover!=null && hover.mark().x()==mark.x() && hover.mark().z()==mark.z()?hover:null;
                    hover=icon;
                    best=distance;
                }
            }
        }
        if (hover!=null) {
            var mark=hover.mark();
            var label=text("mark."+mark.kind());
            if (!mark.alias().isEmpty()) label.append(" · ").append(mark.alias());
            if (mark.pinned()) label.append(" · ").append(text("favorite"));
            label.append("\n"+mark.x()+" / "+mark.y()+" / "+mark.z());
            int total=hover.count()+(under==null?0:under.count());
            if (total>1) {
                label.append("\n").append(text("overlap",total));
                var other=hover.other()!=null?hover.other():under==null?null:under.mark();
                if (other!=null) label.append("\n").append(text("mark."+other.kind())).append(" · Y "+other.y());
                if (mark.kind()!=0 && hover.count()>1) label.append("\n").append(text("overlap.graves"));
            }
            tip=label;
        }
        if ((layers&8)!=0) {
            for (var pin:MapSurvey.pins()) {
                if (filter>=0 && filter!=pin.icon()) continue;
                int px=sx(pin.x()), py=sy(pin.z());
                if (contains(px,py) && MapSurvey.canMark(pin.x(),pin.z()))
                    HudIcons.draw(g,ICONS[pin.icon()],px-r,py-r,size);
            }
            if (!mini && contains(mx,my)) {
                var pin=pick(mx,my);
                if (pin!=null) {
                    int dx=mx-sx(pin.x()),dy=my-sy(pin.z());
                    var edit=Component.literal(pin.name()+" · "+pin.x()+" / "+pin.z()+"\n").append(text("edit"));
                    if (dx*dx+dy*dy<best) tip=edit;
                    else if (hover!=null && hover.mark().x()==pin.x() && hover.mark().z()==pin.z())
                        tip=tip.copy().append("\n").append(edit);
                }
            }
        }
        var crown=crown(p);
        if (crown!=null && (!mini || contains(sx(crown.getX()),sy(crown.getZ())))) {
            int u=crownX(crown),v=crownY(crown);
            g.blit(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("the_ancient_souls",
                    "textures/gui/dragon_court.png"),u-r,v-r,size,size,0,0,16,16,16,16);
            if (!mini && overCrown(crown,mx,my)) {
                var label=Component.translatable("map.the_ancient_souls.dragon_court",crown.getX(),crown.getZ());
                tip=tip==null?label:label.append("\n").append(tip);
            }
        }
        int px=sx(p.getBlockX()), py=sy(p.getBlockZ());
        if (contains(px,py)) {
            var pose=g.pose();
            pose.pushPose();
            pose.translate(px,py,0);
            // The painted arrow points north. Minecraft yaw zero points south.
            pose.mulPose(Axis.ZP.rotationDegrees(180+p.getYRot()));
            HudIcons.draw(g,"player",-r,-r,size);
            pose.popPose();
        }
        g.disableScissor();
        return tip;
    }

    net.minecraft.core.BlockPos crown(Player player) {
        var mc=net.minecraft.client.Minecraft.getInstance();
        return dev.theancientsouls.myth.king.DragonCourt.marker(mc.getConnection(),player.level());
    }
    private int crownX(net.minecraft.core.BlockPos site) { return Mth.clamp(sx(site.getX()),x+8,x+w-8); }
    private int crownY(net.minecraft.core.BlockPos site) { return Mth.clamp(sy(site.getZ()),y+8,y+h-8); }
    boolean overCrown(net.minecraft.core.BlockPos site,double mx,double my) {
        return site!=null && Math.abs(mx-crownX(site))<=8 && Math.abs(my-crownY(site))<=8;
    }

    @SuppressWarnings("deprecation")
    private Component event(GuiGraphics g,Player p,int mx,int my) {
        var tag=PlayerState.event(p);
        int radius=tag.getInt("radius"), seconds=tag.getInt("seconds");
        if (seconds<=0 || radius<=0 || !tag.contains("centerX") || !tag.contains("centerZ")) return null;
        String kind=tag.getString("kind");
        for (var event:EVENTS) if (event.id().equals(kind) && event.dimension()==p.level().dimension()) {
            int u=sx(tag.getInt("centerX")), v=sy(tag.getInt("centerZ")), reach=radius*zoom;
            boolean warning=tag.getBoolean("warning");
            // Walk only the two on-screen spans of the circle. Large radii cost no extra work.
            int color=warning?0xffffc44c:0xffc53e26;
            g.drawManaged(()->{
                for (int i=x;i<x+w;i++) {
                    int d=offset(i-u,reach);
                    if (d<0 || d<Math.abs(i-u)) continue;
                    dash(g,i,v-d,i-u,color);
                    dash(g,i,v+d,i-u,color);
                }
                for (int j=y;j<y+h;j++) {
                    int d=offset(j-v,reach);
                    if (d<0 || d<=Math.abs(j-v)) continue;
                    dash(g,u-d,j,j-v,color);
                    dash(g,u+d,j,j-v,color);
                }
            });
            if (contains(mx,my) && Math.abs(Math.hypot(mx-u,my-v)-reach)<4
                    && MapSurvey.explored(blockX(mx),blockZ(my)))
                return Component.translatable("event.the_ancient_souls."+kind).append("\n")
                        .append(text(warning?"warning":"running",seconds/60,seconds%60<10?"0"+seconds%60:seconds%60));
        }
        return null;
    }

    private static int offset(int delta,int radius) {
        if (Math.abs(delta)>radius) return -1;
        return (int)Math.round(Math.sqrt((double)radius*radius-(double)delta*delta));
    }

    private void dash(GuiGraphics g,int px,int py,int step,int tint) {
        if ((step&7)>=5 || !contains(px,py) || !MapSurvey.explored(blockX(px),blockZ(py))) return;
        g.fill(px,py,px+1,py+1,tint);
        if (py+1<y+h && MapSurvey.explored(blockX(px),blockZ(py+1)))
            g.fill(px,py+1,px+1,py+2,0xff662e1e);
    }
}
