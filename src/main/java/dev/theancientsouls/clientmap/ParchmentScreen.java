package dev.theancientsouls.clientmap;

import dev.theancientsouls.abyss.AbyssSite;
import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.cartography.MapMarkers;
import dev.theancientsouls.clienthud.ClientKeys;
import dev.theancientsouls.clienthud.HudIcons;
import dev.theancientsouls.clienthud.Panels;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.clientmap.ScrollPaper.INK;
import static dev.theancientsouls.clientmap.ScrollPaper.RED;

/** A chart of the player's own survey. Moving this view never moves the survey origin. */
public final class ParchmentScreen extends Screen {
    private static final String[] FILTERS={"stone","grave","event","layers"};
    private static final int LIMIT=29_999_984;
    private final Screen parent;
    private final LocalPlayer owner;
    private final Level level;
    private final net.minecraft.core.BlockPos site;
    private int left,top,w,h,cx,cz,scale=2,layers=15;
    private boolean ink,dragging;
    private int dragX,dragZ;
    private double startX,startY;
    private int pinId=-1,pinX,pinZ,icon,filter=-1;
    private String draft="";
    private EditBox field;
    private Button save,plus,minus,court;
    private boolean deleting;
    private Component error;
    private int errorTicks;

    static MutableComponent text(String key,Object... args) {
        return Component.translatable("map.the_ancient_souls."+key,args);
    }

    private ParchmentScreen(Screen parent,LocalPlayer player) {
        super(Component.translatable("key.the_ancient_souls.map"));
        this.parent=parent;
        owner=player;
        level=player.level();
        site=level.dimension()==AbyssGates.ABYSS ? AbyssSite.center(player.blockPosition()) : null;
        home();
    }

    public static void open(Screen parent) {
        var mc=Minecraft.getInstance();
        if (mc.player==null || mc.level==null || mc.player.isSpectator() || !mc.player.isAlive()
                || mc.getCameraEntity()!=mc.player || mc.player.level()!=mc.level) return;
        mc.setScreen(new ParchmentScreen(parent,mc.player));
        MapMarkers.request();
    }

    public int centerX() { return cx; }
    public int centerZ() { return cz; }
    public int zoom() { return scale; }
    public int mapX() { return left+8; }
    public int mapY() { return top+30; }
    public int mapWidth() { return w-16; }
    public int mapHeight() { return h-80; }
    public int screenX(int worldX) { return view().sx(worldX); }
    public int screenY(int worldZ) { return view().sy(worldZ); }
    public boolean editing() { return pinId>=0; }
    public boolean inking() { return ink; }
    public int pinFilter() { return filter; }
    public boolean layer(int i) { return i>=0 && i<FILTERS.length && (layers & (1<<i))!=0; }

    private MapInk view() { return new MapInk(mapX(),mapY(),mapWidth(),mapHeight(),cx,cz,scale,filter); }
    private void home() { cx=owner.getBlockX(); cz=owner.getBlockZ(); }
    private boolean current() {
        return minecraft.player==owner && minecraft.level==level && minecraft.getCameraEntity()==owner
                && !owner.isRemoved() && owner.isAlive() && !owner.isSpectator()
                && (site==null || AbyssSite.same(site,owner.blockPosition()));
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() {
        if (!current()) minecraft.setScreen(null);
        if (!editing() && court!=null) court.visible=view().crown(owner)!=null;
        if (errorTicks>0) errorTicks--;
    }
    @Override public void onClose() { minecraft.setScreen(current()?parent:null); }

    @Override protected void init() {
        w=Math.min(width-12,636);
        h=Math.min(height-8,448);
        left=(width-w)/2;
        top=(height-h)/2;
        dragging=false;
        if (editing()) {
            editor();
            return;
        }
        int x=mapX()+2, y=mapY()+mapHeight()+17;
        tool(x,y,"quill",text("quill"),()->ink,()->{
            ink=!ink;
            if (ink) layers|=8;
            errorTicks=0;
        });
        tool(x+22,y,"center",text("center"),()->false,this::home);
        minus=button(x+44,y,20,Component.literal("-"),()->zoomAt(-1,mapX()+mapWidth()/2,mapY()+mapHeight()/2));
        plus=button(x+88,y,20,Component.literal("+"),()->zoomAt(1,mapX()+mapWidth()/2,mapY()+mapHeight()/2));
        for (int i=0;i<FILTERS.length;i++) {
            int group=i;
            var label=text("layer."+i);
            if (i==3) {
                if (filter>=0) label.append(" · ").append(text("icon."+filter));
                label.append("\n").append(text("filter"));
            }
            tool(x+116+i*22,y,FILTERS[i],label,()->layer(group),()->{
                layers^=1<<group;
                if (!layer(3)) ink=false;
            });
        }
        court=button(x+204,y,18,Component.literal("◎"),()->{
            var target=view().crown(owner);
            if (target!=null) pan(target.getX(),target.getZ());
        });
        court.visible=view().crown(owner)!=null;
        court.setTooltip(Tooltip.create(text(ClientKeys.MAP.matches(GLFW.GLFW_KEY_G,0)?"locate":"locate_key")));
        button(mapX()+mapWidth()-66,y,64,parent==null?CommonComponents.GUI_DONE:CommonComponents.GUI_BACK,this::onClose);
        updateZoom();
    }

    @Override protected void setInitialFocus() {
        if (editing()) setInitialFocus(field);
        else super.setInitialFocus();
    }

    private Button button(int x,int y,int width,Component title,Runnable action) {
        return addRenderableWidget(Button.builder(title,b->action.run()).bounds(x,y,width,20).build());
    }

    private void tool(int x,int y,String iconId,Component title,BooleanSupplier lit,Runnable action) {
        var widget=new Button(x,y,20,20,title,b->action.run(),message->message.get()) {
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float tick) {
                int u=getX(), v=getY();
                boolean selected=lit.getAsBoolean();
                int edge=isHoveredOrFocused()?0xfffdf3bf:INK;
                g.fill(u,v,u+20,v+20,edge);
                g.fill(u+1,v+1,u+19,v+19,selected?0xffffdf92:0xff755035);
                g.fill(u+2,v+2,u+19,v+19,selected?0xffba803e:0xffac7849);
                g.fill(u+2,v+2,u+18,v+18,selected?0xfff0c778:0xffd4ac73);
                HudIcons.draw(g,iconId.equals("layers") && filter>=0?MapInk.ICONS[filter]:iconId,u+2,v+2,16);
                if (selected) g.fill(u+4,v+18,u+16,v+19,RED);
                else if (isLayer(iconId)) g.fill(u+3,v+9,u+17,v+11,0xff792b1f);
            }
        };
        widget.setTooltip(Tooltip.create(title));
        addRenderableWidget(widget);
    }

    private static boolean isLayer(String name) {
        for (String id:FILTERS) if (id.equals(name)) return true;
        return false;
    }

    private void editor() {
        int x=width/2-106, y=height/2-57;
        field=addRenderableWidget(new EditBox(font,x+10,y+22,192,18,text("name")));
        field.setMaxLength(32);
        field.setHint(text("name"));
        field.setFilter(s->s.chars().noneMatch(c->c=='§'||Character.isISOControl(c)));
        field.setValue(draft);
        for (int i=0;i<MapInk.ICONS.length;i++) {
            int n=i;
            tool(x+48+i*24,y+46,MapInk.ICONS[i],text("icon."+i),()->icon==n,()->{
                icon=n;
                deleting=false;
            });
        }
        save=button(x+10,y+84,60,text("save"),this::savePin);
        save.active=!draft.isBlank();
        field.setResponder(s->{
            draft=s;
            save.active=!s.isBlank();
            deleting=false;
            errorTicks=0;
        });
        if (pinId>0) button(x+76,y+84,60,text("delete"),()->{
            if (!deleting) { deleting=true; errorTicks=0; }
            else if (current() && MapSurvey.removePin(pinId)) finish();
            else fail("failed");
        });
        button(x+142,y+84,60,CommonComponents.GUI_CANCEL,this::finish);
    }

    private void fail(String key) {
        error=text(key);
        errorTicks=60;
    }

    private void edit(MapSurvey.Pin pin,int bx,int bz) {
        if (!MapSurvey.canMark(bx,bz)) { fail("unknown"); return; }
        pinId=pin==null?0:pin.id();
        pinX=bx;
        pinZ=bz;
        if (pin!=null) icon=pin.icon();
        draft=pin==null?"":pin.name();
        deleting=false;
        errorTicks=0;
        rebuildWidgets();
    }

    private void finish() {
        pinId=-1;
        field=null;
        draft="";
        ink=false;
        errorTicks=0;
        rebuildWidgets();
    }

    private void savePin() {
        if (!save.active || !current()) return;
        if (MapSurvey.savePin(pinId,pinX,pinZ,icon,draft.trim())) {
            if (filter>=0) filter=icon;
            finish();
        }
        else fail("failed");
    }

    private void updateZoom() {
        minus.active=scale>1;
        plus.active=scale<4;
    }

    private void zoomAt(int direction,double x,double y) {
        var before=view();
        int target=Mth.clamp(direction>0?scale*2:scale/2,1,4);
        if (scale==target) return;
        scale=target;
        var after=view();
        pan(cx+before.blockX(x)-after.blockX(x),cz+before.blockZ(y)-after.blockZ(y));
        updateZoom();
    }

    private void pan(int x,int z) {
        cx=Mth.clamp(x,-LIMIT,LIMIT);
        cz=Mth.clamp(z,-LIMIT,LIMIT);
        dragging=false;
    }

    @Override public boolean keyPressed(int key,int scan,int modifiers) {
        if (editing()) {
            if (key==GLFW.GLFW_KEY_ESCAPE) {
                if (deleting) deleting=false;
                else if (field.isFocused()) clearFocus();
                else finish();
                return true;
            }
            if (field.isFocused() && (key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER)) {
                savePin();
                return true;
            }
        }
        if (!editing() && ClientKeys.MAP.matches(key,scan)) { onClose(); return true; }
        if (!editing() && key==GLFW.GLFW_KEY_G) {
            var site=view().crown(owner);
            if (site!=null) { pan(site.getX(),site.getZ()); return true; }
        }
        return super.keyPressed(key,scan,modifiers);
    }

    @Override public boolean mouseClicked(double mx,double my,int button) {
        if (button>=2 && ClientKeys.MAP.matchesMouse(button)) {
            if (!editing()) onClose();
            else if (deleting) deleting=false;
            else if (field.isFocused()) clearFocus();
            // A mouse binding cannot discard the draft. Use Cancel or an explicit Escape.
            return true;
        }
        var v=view();
        dragging=false;
        int fx=mapX()+2+182, fy=mapY()+mapHeight()+17;
        if (!editing() && button==1 && mx>=fx && mx<fx+20 && my>=fy && my<fy+20) {
            filter=filter==MapInk.ICONS.length-1?-1:filter+1;
            layers|=8;
            rebuildWidgets();
            return true;
        }
        if (editing() || !v.contains(mx,my)) return super.mouseClicked(mx,my,button);
        clearFocus();
        int bx=v.blockX(mx), bz=v.blockZ(my);
        if (button==1) {
            var pin=layer(3)?v.pick((int)mx,(int)my):null;
            if (pin!=null) edit(pin,pin.x(),pin.z());
            else if (v.overCrown(v.crown(owner),mx,my)) {
                var site=v.crown(owner);
                pan(site.getX(),site.getZ());
            }
            else if (MapSurvey.canMark(bx,bz)) pan(bx,bz);
            else fail("unknown");
            return true;
        }
        if (button!=0) return false;
        if (ink) {
            // Revisit the existing record at this exact column, even if its category is hidden.
            for (var pin:MapSurvey.pins()) if (pin.x()==bx && pin.z()==bz) {
                edit(pin,bx,bz);
                return true;
            }
            if (filter>=0) icon=filter;
            edit(null,bx,bz);
            return true;
        }
        dragging=true;
        startX=mx;
        startY=my;
        dragX=cx;
        dragZ=cz;
        return true;
    }

    @Override public boolean mouseDragged(double mx,double my,int button,double dx,double dy) {
        if (!dragging || button!=0) return super.mouseDragged(mx,my,button,dx,dy);
        cx=Mth.clamp(dragX-(int)Math.round((mx-startX)/scale),-LIMIT,LIMIT);
        cz=Mth.clamp(dragZ-(int)Math.round((my-startY)/scale),-LIMIT,LIMIT);
        return true;
    }

    @Override public boolean mouseReleased(double mx,double my,int button) {
        if (dragging && button==0) { dragging=false; return true; }
        return super.mouseReleased(mx,my,button);
    }

    @Override public boolean mouseScrolled(double mx,double my,double horizontal,double vertical) {
        if (editing() || !view().contains(mx,my) || vertical==0) return super.mouseScrolled(mx,my,horizontal,vertical);
        zoomAt(vertical>0?1:-1,mx,my);
        return true;
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float tick) {
        super.renderBackground(g,mx,my,tick);
        if (!current()) return;
        ScrollPaper.sheet(g,left,top,w,h,false);
        var v=view();
        var tip=v.draw(g,owner,layers,mx,my,false);
        ScrollPaper.frame(g,v.x(),v.y(),v.w(),v.h());
        heading(g,v);
        if (!v.contains(mx,my) || !overCompass(v,mx,my)) compass(g,v.x()+6,v.y()+6);
        ruler(g,v);
        if (editing()) {
            int x=width/2-106,y=height/2-57;
            g.blitSprite(Panels.PANEL,x,y,212,114);
            Panels.centered(g,font,text(pinId==0?"new":"rename",pinX,pinZ).getString(),x+106,y+9,194,Panels.GOLD);
            var caption=errorTicks>0?error:deleting?text("again"):text("icon."+icon);
            Panels.centered(g,font,caption.getString(),x+106,y+71,194,
                    deleting||errorTicks>0?Panels.RED:Panels.MUTED);
            return;
        }
        int readY=v.y()+v.h()+6;
        boolean over=v.contains(mx,my);
        int bx=over?v.blockX(mx):cx, bz=over?v.blockZ(my):cz;
        int altitude=MapSurvey.height(bx,bz);
        String location=bx+" / "+(altitude==Integer.MIN_VALUE?(MapSurvey.explored(bx,bz)?"-":"?"):altitude)+" / "+bz;
        String line=location;
        if (errorTicks>0) line=error.getString();
        else if (ink) line=text("place").getString();
        else if (!MapSurvey.ready()) line=text("waiting").getString();
        else if (!over) line=text("navigate").getString();
        Panels.label(g,font,line,v.x()+3,readY,v.w()-101,errorTicks>0?RED:INK,false);
        Panels.centered(g,font,scale+"×",v.x()+78,readY+17,22,INK,false);
        if (over && ink && !dragging) {
            int color=MapSurvey.canMark(bx,bz)?INK:RED;
            g.renderOutline(mx-2,my-2,5,5,color);
            if (tip==null) tip=Component.literal(location);
        }
        if (over && !dragging && tip!=null)
            g.renderTooltip(font,font.split(tip,Math.max(80,Math.min(200,Math.max(mx,width-mx)-23))),mx,my);
    }

    private void heading(GuiGraphics g,MapInk v) {
        int y=top+15;
        var dim=level.dimension();
        String realm=dim==Level.OVERWORLD?"overworld":dim==Level.NETHER?"nether":dim==Level.END?"end":"other";
        int titleWidth=Math.min(98,v.w()/4);
        var title=site==null ? text(realm) : Component.translatable("dimension.the_ancient_souls.abyss");
        Panels.label(g,font,title.getString(),v.x()+3,y,titleWidth-4,RED,false);
        int mid=v.x()+titleWidth, right=v.x()+v.w();
        g.fill(mid,y,mid+1,y+8,0xffa26934);
        var pos=owner.blockPosition();
        // Only the player's own loaded column supplies a biome. No lookup at a pan or cursor target.
        String biome="?";
        var chunk=site==null ? minecraft.level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4) : null;
        if (chunk!=null) biome=level.getBiome(pos).unwrapKey()
                .map(k->Component.translatableWithFallback(k.location().toLanguageKey("biome"),
                        k.location().getPath().replace('_',' ')).getString()).orElse("?");
        String coords=pos.getX()+" / "+pos.getY()+" / "+pos.getZ();
        int size=Math.min((right-mid)*3/5,font.width(coords));
        Panels.label(g,font,coords,right-3-size,y,size,INK,false);
        Panels.centered(g,font,biome,mid+(right-mid-size-3)/2,y,right-mid-size-14,INK,false);
    }

    private static boolean overCompass(MapInk v,int mx,int my) {
        return mx<v.x()+38 && my<v.y()+38;
    }

    private void compass(GuiGraphics g,int x,int y) {
        // Stepped octagonal cartouche with a cardinal tick at north.
        g.fill(x+5,y,x+27,y+32,INK);
        g.fill(x,y+5,x+32,y+27,INK);
        g.fill(x+2,y+2,x+30,y+30,INK);
        g.fill(x+6,y+1,x+26,y+31,0xfff4d694);
        g.fill(x+1,y+6,x+31,y+26,0xfff4d694);
        g.fill(x+3,y+3,x+29,y+29,0xfff4d694);
        HudIcons.draw(g,"compass",x,y,32);
    }

    private void ruler(GuiGraphics g,MapInk v) {
        int y=v.y()+v.h()+8;
        int x=v.x()+v.w()-53;
        g.fill(x-1,y-1,x+50,y+4,INK);
        for (int i=1;i<4;i+=2) g.fill(x+i*12,y,x+i*12+12,y+3,0xfff7d993);
        for (int i=0;i<=4;i++) g.fill(x+i*12,y-3,x+i*12+1,y+4,INK);
        String distance=(48/scale)+" m";
        g.drawString(font,distance,x-5-font.width(distance),y-2,INK,false);
    }
}
