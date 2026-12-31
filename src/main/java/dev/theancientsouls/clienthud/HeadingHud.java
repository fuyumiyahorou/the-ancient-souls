package dev.theancientsouls.clienthud;

import dev.theancientsouls.bestiary.Bestiary;
import dev.theancientsouls.bosses.GuardianIdentity;
import dev.theancientsouls.clientmap.CompassMarkers;
import dev.theancientsouls.clientmap.MapSurvey;
import dev.theancientsouls.delve.DelveBoss;
import dev.theancientsouls.expedition.BossIdentities;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.Tags;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** North is -Z. Increasing yaw turns right, from south through west. */
final class HeadingHud {
    private static final ResourceLocation COURT=ResourceLocation.fromNamespaceAndPath(MOD_ID,"textures/gui/dragon_court.png");
    private static final String[] CARDINALS={"south","west","north","east"};
    private static final int MAX_ICONS=32;
    private static final Bearing[] chosen=new Bearing[MAX_ICONS];
    private static final int[] places=new int[MAX_ICONS], counts=new int[MAX_ICONS];
    private static final int SIGHT=18;
    private static List<Bearing> bearings=List.of();
    private static Player owner;
    private static int tick,range,shown;
    static int lastMarkerX(int x,int z) {
        for(int i=0;i<shown;i++) if (chosen[i].mark.x()==x && chosen[i].mark.z()==z) return places[i];
        return -1;
    }
    private static long clockMinute=-1;
    private static String clock="";
    private record Bearing(CompassMarkers.Symbol mark,double distance,float degrees) {}
    private HeadingHud() {}

    static void clear() {
        owner=null;
        shown=0;
        bearings=List.of();
        Arrays.fill(chosen,null);
    }

    static float direction(double dx,double dz) {
        return (float)Math.toDegrees(Math.atan2(-dx,dz));
    }

    static int projection(int center,int span,float degrees,float yaw) {
        return center+Math.round(Mth.wrapDegrees(degrees-yaw)*span/360f);
    }

    static String time(long ticks) {
        long minute=(Math.floorMod(ticks,24000L)+6000)%24000*60/1000;
        if (minute!=clockMinute) {
            clockMinute=minute;
            clock=two(minute/60)+":"+two(minute%60);
        }
        return clock;
    }

    private static String two(long n) { return n<10?"0"+n:Long.toString(n); }

    private static void sample(Player p) {
        if (!MapSurvey.ready()) {
            if (owner!=null) clear();
            return;
        }
        int radius=HudConfig.COMPASS_RANGE.get();
        if (owner==p && tick==p.tickCount && range==radius) return;
        owner=p;
        tick=p.tickCount;
        range=radius;
        var marks=CompassMarkers.nearby(p,radius);
        if (marks.isEmpty()) { bearings=List.of(); return; }
        var found=new java.util.ArrayList<Bearing>(marks.size());
        for (var mark:marks) {
            double dx=mark.x()+.5-p.getX(),dz=mark.z()+.5-p.getZ();
            double distance=dx*dx+dz*dz;
            if (distance>.25) found.add(new Bearing(mark,distance,direction(dx,dz)));
        }
        found.sort(Comparator.comparingDouble(Bearing::distance));
        bearings=found;
    }

    static void draw(GuiGraphics g,HudLayout.Box box,Player p,float yaw) {
        if (box.w()==0) { clear(); return; }
        sample(p);
        header(g,box,yaw,false);
    }

    static void preview(GuiGraphics g,HudLayout.Box box) {
        header(g,box,180,true);
    }

    private static void header(GuiGraphics g,HudLayout.Box b,float yaw,boolean preview) {
        var font=Minecraft.getInstance().font;
        int y=b.y(),mid=b.x()+b.w()/2,half=(b.w()-1)/2;
        // Six pixels at each end keep wrapped pins, stacked signs and text shadows inside the rail.
        int span=(half-6)*2;
        // A one-pixel shadow keeps the top rule and its hanging ticks visible against the sky.
        g.fill(mid-half+1,y+1,mid+half+1,y+2,0xff373128);
        g.fill(mid-half,y,mid+half,y+1,0xffe5d9bd);
        for(int i=0;i<16;i+=span<124?2:1) {
            int px=projection(mid,span,i*22.5f,yaw);
            if ((i&3)==0) {
                String label=SurvivalHud.label("compass."+CARDINALS[i/4]).getString();
                Panels.centered(g,font,label,px,y+3,9,i==8?0xff8272:0xfff4d8);
            } else if (Math.abs(px-mid)>2) {
                int end=y+((i&1)==0?6:4);
                g.fill(px+1,y+2,px+2,end+1,0xff373128);
                g.fill(px,y+1,px+1,end,0xffe5d9bd);
            }
        }
        g.fill(mid-2,y,mid+3,y+1,0xffffdf83);
        g.fill(mid-1,y+1,mid+2,y+2,0xffffdf83);
        int size=b.h()<24?8:10, iconY=y+b.h()-size;
        if (preview) {
            HudIcons.draw(g,"home",mid-25,iconY,size);
            HudIcons.draw(g,"stone",mid+13,iconY,size);
            return;
        }
        int used=0;
        outer: for (var bearing:bearings) {
            int px=projection(mid,span,bearing.degrees,yaw);
            for (int i=0;i<used;i++) if (Math.abs(places[i]-px)<12) {
                counts[i]+=bearing.mark.count();
                continue outer;
            }
            if (used==MAX_ICONS) continue;
            places[used]=px;
            chosen[used]=bearing;
            counts[used++]=bearing.mark.count();
        }
        shown=used;
        for (int i=0;i<used;i++) {
            var mark=chosen[i].mark;
            int px=places[i]-size/2;
            if (mark.icon().equals("dragon_court")) g.blit(COURT,px,iconY,size,size,0,0,16,16,16,16);
            else HudIcons.draw(g,mark.icon(),px,iconY,size);
            if (mark.pinned()) HudIcons.draw(g,"star",px+5,iconY-1,5);
            if (counts[i]>1) {
                int bottom=iconY+size;
                g.fill(px+size-4,bottom-3,px+size+1,bottom-2,0xffffde86);
                g.fill(px+size-2,bottom-5,px+size-1,bottom,0xffffde86);
            }
        }
    }

    static boolean ordinary(Entity e,Player p) {
        if (!(e instanceof LivingEntity living) || e==p || !e.isAlive() || e.isRemoved() || e.isSpectator()
                || e.level()!=p.level() || e.isInvisibleTo(p) || living.getMaxHealth()<=0) return false;
        var type=e.getType();
        if (type==EntityType.ARMOR_STAND || type==EntityType.WITHER || type==EntityType.ENDER_DRAGON
                || type==EntityType.WARDEN || type==EntityType.ELDER_GUARDIAN || type.is(Tags.EntityTypes.BOSSES)
                || e instanceof DelveBoss || GuardianIdentity.isGuardian(e)) return false;
        if (e instanceof Mob mob) {
            if (BossIdentities.of(mob)!=null) return false;
            var entry=Bestiary.of(mob);
            if (entry!=null && entry.boss()) return false;
        }
        return true;
    }

    static LivingEntity target(Minecraft mc,Player p,float partial) {
        Entity aim=mc.crosshairPickEntity;
        if (aim==null && (mc.hitResult==null || mc.hitResult.getType()==net.minecraft.world.phys.HitResult.Type.MISS)) {
            // A block hit limits the length of the same ray used for distant bows.
            var eye=p.getEyePosition(partial);
            var end=p.pick(SIGHT,partial,false).getLocation();
            var hit=ProjectileUtil.getEntityHitResult(p,eye,end,new AABB(eye,end).inflate(1),
                    e->!e.isSpectator() && e.isPickable(),eye.distanceToSqr(end));
            if (hit!=null) aim=hit.getEntity();
        }
        return ordinary(aim,p)?(LivingEntity)aim:null;
    }

    static void health(GuiGraphics g,HudLayout.Box b,String name,float hp,float max) {
        if (b.w()==0) return;
        int x=b.x(),y=b.y(),w=b.w();
        var font=Minecraft.getInstance().font;
        g.fill(x,y,x+w,y+b.h(),0xb0101016);
        String value=Mth.ceil(hp)+"/"+Mth.ceil(max);
        int digits=Math.min(w/2,font.width(value));
        int space=w-digits-8;
        String visible=font.width(name)>space ? font.plainSubstrByWidth(name,space-font.width("…"))+"…" : name;
        Panels.label(g,font,visible,x+3,y+2,space,0xfff3da);
        Panels.label(g,font,value,x+w-digits-3,y+2,digits,0xffffff);
        Panels.meter(g,x+2,y+12,w-4,5,Mth.clamp(hp/max,0,1),0xffcd4242);
    }
}
