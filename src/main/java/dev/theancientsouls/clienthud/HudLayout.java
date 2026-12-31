package dev.theancientsouls.clienthud;

import dev.theancientsouls.mixin.ChatLines;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** One solver for all independent HUD layers. Coordinates and offsets are scaled GUI pixels. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class HudLayout {
    public enum Slot {
        SEASON,TEMP,SOUL,BODY,EVENT,CHALLENGE,COMBAT,MINIMAP,TARGET,ISLAND;
        private final String key=name().toLowerCase(Locale.ROOT);
        String key() { return key; }
    }
    public record Point(int x,int y) {}
    public record Box(int x,int y,int w,int h) {
        public boolean contains(double mx,double my) { return mx>=x && mx<x+w && my>=y && my<y+h; }
        int overlap(int px,int py,int width,int height) {
            return Math.max(0,Math.min(px+width,x+w)-Math.max(px,x))
                    * Math.max(0,Math.min(py+height,y+h)-Math.max(py,y));
        }
    }
    private static final List<Slot> ORDER=List.of(Slot.ISLAND,Slot.SEASON,Slot.TARGET,Slot.COMBAT,
            Slot.CHALLENGE,Slot.MINIMAP);
    private static final List<Slot> CROWDED=List.of(Slot.SEASON,Slot.TARGET,Slot.COMBAT,
            Slot.CHALLENGE,Slot.MINIMAP);
    private static final Box EMPTY=new Box(0,0,0,0);
    private static final Point ORIGIN=new Point(0,0);
    private HudLayout() {}
    public static List<Slot> slots() { return ORDER; }

    static final int ISLAND_WIDTH=225, ISLAND_HEIGHT=65;
    private static final int COMPASS_FLOOR=25, AIM_RADIUS=11;

    /** Leave a lane for effects and bosses even when the island is dragged to the centre.
     * The height limit fits between the compass and the crosshair at any horizontal position. */
    public static int islandScale(int width,int height,int requested) {
        int horizontal=(width-60)*100/ISLAND_WIDTH;
        int vertical=(height/2-AIM_RADIUS-COMPASS_FLOOR)*100/ISLAND_HEIGHT;
        int limit=Math.min(HudConfig.MAX_SCALE,Math.min(horizontal,vertical));
        return Math.clamp(requested,HudConfig.MIN_SCALE,Math.max(HudConfig.MIN_SCALE,limit));
    }

    public static Box defaults(Slot slot,int width,int height) {
        return defaults(slot,width,height,slot==Slot.ISLAND?HudConfig.ISLAND_SCALE.get():HudConfig.DEFAULT_SCALE);
    }

    public static Box defaults(Slot slot,int width,int height,int scalePercent) {
        int banner=width>=640?Math.min(338,width-470):Math.clamp(width-122,198,338);
        return switch (slot) {
            case ISLAND -> {
                int scale=islandScale(width,height,scalePercent);
                int w=Math.ceilDiv(ISLAND_WIDTH*scale,100);
                int h=Math.ceilDiv(ISLAND_HEIGHT*scale,100);
                int top=width>=640 && 6+w+2<=(width-banner)/2?5:COMPASS_FLOOR;
                yield new Box(6,top,w,h);
            }
            case SEASON -> new Box((width-banner)/2,2,banner,21);
            case TARGET -> new Box((width-banner)/2,26,Math.min(116,banner/2-11),19);
            case TEMP,SOUL,BODY,EVENT -> EMPTY;
            case CHALLENGE -> new Box(4,height/2-24,124,32);
            case COMBAT -> new Box(width/2+15,height/2-19,122,38);
            case MINIMAP -> new Box(width-58,4,54,54);
        };
    }

    /** Fixed constraints only. Never feed changing bars, effects or chat into this calculation. */
    public static Box island(int width,int height) {
        return island(width,height,new Point(HudConfig.dx("island").get(),HudConfig.dy("island").get()),
                HudConfig.ISLAND_SCALE.get());
    }
    private static Box island(int width,int height,Point delta,int scalePercent) {
        var b=defaults(Slot.ISLAND,width,height,scalePercent);
        int x=Math.clamp(b.x+delta.x,0,Math.max(0,width-b.w));
        var compass=defaults(Slot.SEASON,width,height);
        int top=x<compass.x+compass.w+2 && x+b.w+2>compass.x?COMPASS_FLOOR:0;
        // Keep a full line of chat even with maximum line spacing above a three-row mount.
        int bottom=Math.max(0,height-b.h-91);
        top=Math.min(top,bottom);
        int y=Math.clamp(b.y+delta.y,top,bottom);
        if (x<width/2+AIM_RADIUS && x+b.w>width/2-AIM_RADIUS
                && y<height/2+AIM_RADIUS && y+b.h>height/2-AIM_RADIUS) {
            int above=height/2-AIM_RADIUS-b.h,below=height/2+AIM_RADIUS;
            y=below<=bottom && y-above>below-y?below:Math.max(top,above);
        }
        return new Box(x,y,b.w,b.h);
    }

    public static Box bossRegion(int width,int height) {
        return bossSpace(width,height,SurvivalHud.islandVisible()?island(width,height):EMPTY);
    }
    private static Box bossSpace(int w,int h,Box island) {
        int rows=Math.max(1,Math.ceilDiv(h/3-12,19));
        int y=26,span=182,x=w/2-91;
        int height=rows*19;
        if (island.overlap(x,y,span,height)>0) {
            int left=island.x-6,right=w-island.x-island.w-6;
            if (Math.max(left,right)>=80 || island.y+island.h+2+height>h-91) {
                span=Math.clamp(Math.max(left,right),1,182);
                x=right>=left?island.x+island.w+3:island.x-3-span;
            } else {
                y=island.y+island.h+2;
                span=Math.min(182,w/2-16);
                x=w-span-3;
            }
        }
        return new Box(x,y,span,height);
    }
    static int editorTop(int width,int height) { return height-61; }

    static EnumMap<Slot,Point> offsets() {
        var result=new EnumMap<Slot,Point>(Slot.class);
        for (var slot:ORDER) result.put(slot,new Point(HudConfig.dx(slot.key()).get(),HudConfig.dy(slot.key()).get()));
        return result;
    }

    // NeoForge draws bosses after AIR_LEVEL. Reserve gauges early and solve once bosses are known.
    private static int vitalHeight;
    static void reserve(int height) { vitalHeight=height; }
    public static boolean wasDrawn(Slot slot) { return (drawn & (1<<slot.ordinal()))!=0; }
    public static int lastBossBottom() { return bossBottom; }
    public static int lastBossTop() { return bossTop; }
    private static int bossTop;
    private static int bossBottom,drawn,recent;
    private static boolean placed;
    private static View previous;
    private static EnumMap<Slot,Box> live;
    public record VitalRow(int x,int y,int baseline,int chatTop) {}
    private static VitalRow vitals;
    private static int floor;
    private static int margin=40;
    public static int chatMargin() { return margin; }
    public static VitalRow lastVitalRow() { return vitals; }
    public static int chatFloor() { return floor; }
    public static Box lastBossRegion() { return previous==null?EMPTY:previous.boss; }
    public static List<Box> lastVanillaEffects() { return previous==null?List.of():previous.vanilla; }
    public static boolean obscures(int x,int y) {
        if (previous==null || live==null || vitals==null || !placed) return true;
        if (y>=vitals.chatTop && x<=previous.chatW) return true;
        for (var slot:ORDER) if (wasDrawn(slot) && live.get(slot).contains(x,y)) return true;
        for (var box:obstacles(previous)) if (box.contains(x,y)) return true;
        return false;
    }
    public static int lastMarkerX(int x,int z) { return HeadingHud.lastMarkerX(x,z); }
    public static List<Box> lastEffects() { return previous==null?List.of():previous.custom; }
    public static Box lastBox(Slot slot) { return live==null ? null : live.get(slot); }
    @SubscribeEvent public static void frame(RenderGuiEvent.Pre event) {
        vanilla.clear();
        // A debug/creative/container frame can skip all island layers, including prepare().
        if (!SurvivalHud.islandVisible()) {
            margin=40;
            floor=0;
        }
        recent=drawn;
        drawn=0;
        placed=false;
        bossTop=bossBottom=vitalHeight=0;
    }
    @SubscribeEvent public static void boss(CustomizeGuiOverlayEvent.BossEventProgress event) {
        if (bossBottom==0) bossTop=Math.max(0,event.getY()-12);
        bossBottom=Math.max(bossBottom,event.getY()+7);
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        bossTop=bossBottom=drawn=recent=0;
        previous=null;
        margin=40;
        HeadingHud.clear();
        conditions=HudConditions.NONE;
        live=null;
        vitals=null;
        floor=0;
    }
    static void invalidate() { previous=null; placed=false; }

    private static HudConditions conditions=HudConditions.NONE;
    private static final ArrayList<Box> vanilla=new ArrayList<>();
    public static Box vanillaEffect(int x,int y) {
        var window=Minecraft.getInstance().getWindow();
        int w=window.getGuiScaledWidth(),h=window.getGuiScaledHeight();
        var island=island(w,h);
        // Effects precede boss events. Leave the entire possible stack free until its
        // actual size is available. Both vanilla passes then capture these same locals.
        var box=HudConditions.box(w,h,island,bossSpace(w,h,island),x,y,vanilla,List.of());
        vanilla.add(box);
        return box;
    }
    private record View(int width,int height,Box island,Box boss,List<Box> vanilla,List<Box> custom,
                        int reserved,int chatW,int chatH,int active,boolean bossVisible,boolean editor) {}
    private static View view(int width,int height) {
        var mc=Minecraft.getInstance();
        boolean active=SurvivalHud.islandVisible();
        var island=active?island(width,height):EMPTY;
        var stack=bossSpace(width,height,island);
        var boss=bossBottom==0?EMPTY:new Box(stack.x,bossTop,stack.w,bossBottom-bossTop);
        int reserved=vitalHeight>0?vitalHeight:Math.max(mc.gui.leftHeight,mc.gui.rightHeight);
        conditions=active && mc.screen==null?HudConditions.read(mc.player):HudConditions.NONE;
        var custom=new ArrayList<Box>();
        for (int i=0;i<conditions.positive()+conditions.negative();i++) {
            int y=(i<conditions.positive()?1:27)+(mc.isDemo()?15:0);
            custom.add(HudConditions.box(width,height,island,boss,width-25,y,vanilla,custom));
        }
        int chatW=0,chatH=0;
        margin=active?Math.max(40,reserved+2):40;
        floor=0;
        if (mc.player!=null && mc.options.chatVisibility().get()!=ChatVisiblity.HIDDEN) {
            var chat=mc.gui.getChat();
            int span=chat.getWidth()+8;
            if (active) {
                // Restrict the number of visible chat lines, not history or scrollback.
                floor=Math.max(edgeBottom(island,span),edgeBottom(boss,span));
                for (Box b:vanilla) floor=Math.max(floor,edgeBottom(b,span));
                for (Box b:custom) floor=Math.max(floor,edgeBottom(b,span));
                if (span>width/2-11) floor=Math.max(floor,height/2+11);
            }
            var lines=((ChatLines)chat).ancient$lines();
            int now=mc.gui.getGuiTicks(),rows=0,limit=Math.min(chat.getLinesPerPage(),lines.size());
            for (int i=0;i<limit;i++)
                if (chat.isChatFocused() || now-lines.get(i).addedTime()<200) rows=i+1;
            if (rows>0) {
                chatW=span;
                int lineHeight=(int)(9*(1+mc.options.chatLineSpacing().get()));
                chatH=(int)Math.ceil(rows*lineHeight*chat.getScale())+4;
            }
        }
        return new View(width,height,island,boss,List.copyOf(vanilla),List.copyOf(custom),
                reserved,chatW,chatH,recent,dev.theancientsouls.combat.BattleHud.bossVisible(),false);
    }
    private static int edgeBottom(Box box,int width) {
        return box.x<width?box.y+box.h:0;
    }

    private static void prepare(GuiGraphics g) {
        int width=g.guiWidth(),height=g.guiHeight();
        if (!placed || live==null || previous==null || previous.width!=width || previous.height!=height) {
            var state=view(width,height);
            if (!state.equals(previous) || changed()) {
                current=offsets();
                var plan=solve(state,current);
                live=plan.boxes;
                vitals=plan.gauges;
                margin=plan.margin;
                previous=state;
            }
            placed=true;
        }
    }

    public static Box anchor(GuiGraphics g,Slot slot) {
        prepare(g);
        drawn|=1<<slot.ordinal();
        return live.get(slot);
    }

    static void conditions(GuiGraphics g) {
        prepare(g);
        conditions.render(g);
    }

    static Box effect(boolean good,int index) {
        return previous.custom.get(good?index:conditions.positive()+index);
    }

    static VitalRow vitals(GuiGraphics g) {
        prepare(g);
        return vitals;
    }

    public static Point place(GuiGraphics g,Slot slot,int x,int y,int w,int h) {
        prepare(g);
        drawn|=1<<slot.ordinal();
        int width=g.guiWidth(),height=g.guiHeight();
        var box=live.get(slot);
        if (box.w==w && box.h==h && defaults(slot,width,height).equals(new Box(x,y,w,h))) return new Point(box.x,box.y);
        // Respect a caller with an atypical footprint, without disturbing already rendered slots.
        var blocked=obstacles(previous);
        if (slot==Slot.ISLAND) return new Point(box.x,box.y);
        if (previous.chatH>0) blocked.add(new Box(0,vitals.chatTop,previous.chatW,previous.chatH));
        blocked.add(new Box(vitals.x,vitals.y,182,9));
        for (var other:ORDER) if (other!=slot) blocked.add(live.get(other));
        var adapted=fit(width,height,new Box(x,y,w,h),current.get(slot),blocked);
        return new Point(adapted.x,adapted.y);
    }

    private static EnumMap<Slot,Point> current;
    private static boolean changed() {
        for (var slot:ORDER) {
            var p=current.get(slot);
            if (p.x!=HudConfig.dx(slot.key()).get() || p.y!=HudConfig.dy(slot.key()).get()) return true;
        }
        return false;
    }

    private static ArrayList<Box> obstacles(View v) {
        var reserved=new ArrayList<Box>();
        int mid=v.width/2;
        if (v.island.w>0) reserved.add(v.island);
        if (v.boss.w>0) reserved.add(v.boss);
        reserved.add(new Box(mid-11,v.height/2-11,22,22));
        if (v.editor) {
            reserved.add(new Box(mid-99,editorTop(v.width,v.height),198,34));
        } else {
            reserved.add(new Box(mid-123,v.height-29,246,29));
            reserved.add(new Box(mid-94,v.height-v.reserved,188,v.reserved));
        }
        reserved.addAll(v.vanilla);
        reserved.addAll(v.custom);
        return reserved;
    }

    public static EnumMap<Slot,Box> preview(int width,int height,EnumMap<Slot,Point> offsets) {
        return preview(width,height,offsets,HudConfig.ISLAND_SCALE.get());
    }

    public static EnumMap<Slot,Box> preview(int width,int height,EnumMap<Slot,Point> offsets,int scalePercent) {
        return solve(new View(width,height,island(width,height,offsets.get(Slot.ISLAND),scalePercent),EMPTY,List.of(),List.of(),
                39,0,0,0,false,true),offsets).boxes;
    }

    private record Plan(EnumMap<Slot,Box> boxes,VitalRow gauges,int margin) {}
    private static Plan solve(View view,EnumMap<Slot,Point> offsets) {
        var plan=arrange(view,offsets,false);
        return plan!=null ? plan : arrange(view,offsets,true);
    }

    private static Plan arrange(View view,EnumMap<Slot,Point> offsets,boolean crowded) {
        int x=view.width/2-91,baseline=view.height-view.reserved;
        int bottom=view.island.w>0?Math.max(40,view.reserved+2):40,top=view.height;
        var boxes=new EnumMap<Slot,Box>(Slot.class);
        boxes.put(Slot.ISLAND,view.island);
        boxes.put(Slot.BODY,EMPTY);
        boxes.put(Slot.TEMP,EMPTY);
        boxes.put(Slot.SOUL,EMPTY);
        boxes.put(Slot.EVENT,EMPTY);
        var reserved=obstacles(view);
        if (view.chatH>0) {
            top=view.height-bottom+2-view.chatH;
            reserved.add(new Box(0,top,view.chatW,view.chatH));
        }
        for (int pass=0;pass<=(crowded?1:0);pass++) {
            for (var slot:crowded && !view.editor?CROWDED:ORDER) {
                if (slot==Slot.ISLAND) continue;
                if (crowded) {
                    boolean active=slot==Slot.SEASON || (view.active & (1<<slot.ordinal()))!=0;
                    if (active!=(pass==0)) continue;
                }
                var base=defaults(slot,view.width,view.height);
                if (slot==Slot.TARGET) {
                    var banner=boxes.get(Slot.SEASON);
                    base=new Box(banner.x,banner.y+banner.h+2,base.w,base.h);
                }
                boolean dock=slot==Slot.COMBAT && !view.bossVisible && offsets.get(slot).equals(ORIGIN);
                if (dock) {
                    base=new Box(view.width-base.w-4,60,base.w,base.h);
                    reserved.add(sight(view));
                }
                var box=fit(view.width,view.height,base,offsets.get(slot),reserved);
                if (slot==Slot.SEASON && box.y>3 && offsets.get(slot).equals(ORIGIN)) {
                    for(int span=base.w-8;span>=130;span-=8) {
                        var reduced=new Box((view.width-span)/2,2,span,base.h);
                        if(!collides(reduced,reserved)) { box=reduced; break; }
                    }
                }
                // On a narrow screen the extra combat keep-out may force the preview onto
                // the island. Relax only this preference, keeping the actual crosshair blocked.
                if (dock && view.editor && collides(box,reserved)) {
                    reserved.removeLast();
                    dock=false;
                    box=fit(view.width,view.height,base,offsets.get(slot),reserved);
                }
                if (!crowded && collides(box,reserved)) return null;
                if (crowded && !view.editor) {
                    if (slot==Slot.COMBAT && collides(box,reserved))
                        box=fit(view.width,view.height,new Box(base.x,base.y,61,19),offsets.get(slot),reserved);
                    if (slot==Slot.CHALLENGE && collides(box,reserved))
                        box=fit(view.width,view.height,new Box(base.x,base.y,56,16),offsets.get(slot),reserved);
                    if ((slot==Slot.CHALLENGE || slot==Slot.COMBAT) && collides(box,reserved))
                        box=fit(view.width,view.height,new Box(base.x,base.y,16,16),offsets.get(slot),reserved);
                    if (slot==Slot.TARGET && collides(box,reserved))
                        box=fit(view.width,view.height,new Box(base.x,base.y,68,19),offsets.get(slot),reserved);
                }
                if (dock) reserved.removeLast();
                if (collides(box,reserved) && (slot==Slot.TARGET || slot==Slot.MINIMAP)) {
                    boxes.put(slot,EMPTY);
                    continue;
                }
                reserved.add(box);
                boxes.put(slot,box);
            }
        }
        return new Plan(boxes,new VitalRow(x,baseline,baseline,top),bottom);
    }

    private static Box sight(View v) {
        return new Box(v.width/2-50,v.height/2-37,100,74);
    }

    private static boolean collides(Box box,List<Box> blocked) {
        for (var other:blocked) if (other.overlap(box.x,box.y,box.w,box.h)>0) return true;
        return false;
    }

    // The nearest non-intersecting rectangle lies at the requested point or on an obstacle edge.
    // If a tiny viewport is saturated, minimize overlap before considering travel distance.
    private static Box fit(int width,int height,Box base,Point offset,List<Box> blocked) {
        int maxX=Math.max(0,width-base.w),maxY=Math.max(0,height-base.h-25);
        int tx=Math.clamp(base.x+offset.x,0,maxX),ty=Math.clamp(base.y+offset.y,0,maxY);
        int bestX=tx,bestY=ty,least=Integer.MAX_VALUE;
        long best=Long.MAX_VALUE;
        int count=3+2*blocked.size();
        for (int i=0;i<count;i++) {
            int x=edge(i,tx,maxX,base.w,blocked,true);
            if (x<0 || x>maxX) continue;
            for (int j=0;j<count;j++) {
                int y=edge(j,ty,maxY,base.h,blocked,false);
                if (y<0 || y>maxY) continue;
                long distance=(long)(x-tx)*(x-tx)+(long)(y-ty)*(y-ty);
                if (least==0 && distance>=best) continue;
                int area=0;
                for (var obstacle:blocked) area+=obstacle.overlap(x,y,base.w,base.h);
                if (area==0 && distance==0) return new Box(tx,ty,base.w,base.h);
                if (area<least || area==least && distance<best) {
                    bestX=x; bestY=y; least=area; best=distance;
                }
            }
        }
        return new Box(bestX,bestY,base.w,base.h);
    }
    private static int edge(int index,int target,int max,int size,List<Box> blocked,boolean horizontal) {
        if (index<3) return index==0 ? target : index==1 ? 0 : max;
        var obstacle=blocked.get((index-3)/2);
        int start=horizontal?obstacle.x:obstacle.y;
        return (index&1)==1 ? start-size : start+(horizontal?obstacle.w:obstacle.h);
    }
}

