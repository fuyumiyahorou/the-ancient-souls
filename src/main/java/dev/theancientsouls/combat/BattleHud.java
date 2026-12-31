package dev.theancientsouls.combat;

import dev.theancientsouls.clienthud.HudIcons;
import dev.theancientsouls.clienthud.HudLayout;
import dev.theancientsouls.clienthud.Panels;
import dev.theancientsouls.combat.BattleSync.Timer;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class BattleHud {
    private static final String[] BADGES={"drain","web","regen","frenzy","champion"};
    private static final int[] INK={0xffff8a82,0xffede2cd,0xff8bf7a0,0xffdeb1ff,0xffffde75};
    private static final int WIDTH=122, HEIGHT=38;
    private static BattleSync.Snapshot snapshot;
    private static Player owner;
    private static int received;
    private static BattleSight observed=BattleSight.NONE;

    private BattleHud() {}

    @EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent
        public static void layers(RegisterGuiLayersEvent event) {
            BattleSync.receiver=BattleHud::receive;
            event.registerAbove(VanillaGuiLayers.BOSS_OVERLAY,ResourceLocation.fromNamespaceAndPath(MOD_ID,"battle"),
                    (g,partial)->render(g));
        }
    }

    private static void receive(Player p,BattleSync.Snapshot s) {
        if (Minecraft.getInstance().player!=p) return;
        snapshot=s;
        owner=p;
        received=p.tickCount;
        observed=s.sight();
        checkSight();
    }

    private static void reset() {
        snapshot=null;
        owner=null;
        observed=BattleSight.NONE;
    }

    private static boolean valid() {
        return owner!=null && owner==Minecraft.getInstance().player && owner.isAlive() && !owner.isSpectator()
                && owner.level().dimension().location().equals(snapshot.dimension())
                && owner.tickCount>=received && owner.tickCount-received<BattleSync.LIFE;
    }

    private static void checkSight() {
        if (observed.subject()==0) return;
        // Hide a dead, obscured or despawned enemy immediately, even between server samples.
        if (owner.tickCount-received>=20 || !BattleSight.visible(owner,owner.level().getEntity(observed.subject())))
            observed=BattleSight.NONE;
    }

    @SubscribeEvent public static void leave(ClientPlayerNetworkEvent.LoggingOut event) { reset(); }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (!valid()) reset();
        else checkSight();
    }

    private static int left(Timer timer) {
        return Math.max(0,snapshot.ticks()[timer.ordinal()]-(owner.tickCount-received));
    }

    public static int remaining(String timer) {
        if (!valid()) return 0;
        for (var t:BattleSync.TIMERS) if (t.name().equalsIgnoreCase(timer)) return left(t);
        return 0;
    }
    public static int subject() { return valid()?observed.subject():0; }
    public static int affixes() { return valid()?observed.affixes():0; }
    public static int stars() { return valid()?observed.stars():0; }
    public static boolean secondPhase() { return valid() && observed.phase()==2; }
    public static boolean bossVisible() { return valid() && observed.phase()>0; }
    // Test probes can identify a committed cast without putting it on the player's HUD.
    public static String move() {
        return valid() && observed.left()>owner.tickCount-received ? observed.move().name().toLowerCase(Locale.ROOT) : "";
    }

    private static String text(String id) { return Component.translatable("battle."+MOD_ID+"."+id).getString(); }

    private static void render(GuiGraphics g) {
        var mc=Minecraft.getInstance();
        if (!valid() || mc.screen!=null || mc.options.hideGui || mc.getCameraEntity()!=owner
                || mc.getDebugOverlay().showDebugScreen()) return;
        int count=0;
        for (var timer:BattleSync.TIMERS) if (cooldown(timer) && left(timer)>0) count++;
        if (count==0 && observed.subject()==0) return;
        var at=HudLayout.anchor(g,HudLayout.Slot.COMBAT);
        g.pose().pushPose();
        g.pose().translate(at.x(),at.y(),0);
        // Only a saturated screen (e.g. four bosses and a full chat) uses the compact footprint.
        if (at.w()==16) {
            if (observed.phase()>0) HudIcons.draw(g,"boss",0,0,16);
            else if (observed.affixes()!=0) {
                int i=Integer.numberOfTrailingZeros(observed.affixes());
                if (i<BADGES.length) HudIcons.draw(g,BADGES[i],0,0,16);
            }
            else for (var t:BattleSync.TIMERS) if (cooldown(t) && left(t)>0) {
                HudIcons.draw(g,t.icon,0,0,16);
                break;
            }
        }
        else if (at.w()<WIDTH) compact(g,count);
        else {
            if (observed.phase()>0) boss(g,0,0);
            else if (observed.affixes()!=0) badges(g,0,0);
            if (count>0) timers(g,0,16,count);
        }
        g.pose().popPose();
    }

    private static void compact(GuiGraphics g,int count) {
        var font=Minecraft.getInstance().font;
        if (observed.phase()>0) {
            boss(g,0,0);
        } else if (observed.affixes()!=0) {
            int x=0;
            for (int i=0;i<BADGES.length && x<45;i++) if ((observed.affixes()&(1<<i))!=0) {
                HudIcons.draw(g,BADGES[i],x,0,15);
                x+=15;
            }
            int more=Integer.bitCount(observed.affixes())-x/15;
            if (more>0) Panels.label(g,font,"+"+more,x,4,16,0xffffff);
        } else {
            Timer next=null;
            for (var t:BattleSync.TIMERS) if (cooldown(t) && left(t)>0 && (next==null || left(t)<left(next))) next=t;
            if (next==null) return;
            HudIcons.draw(g,next.icon,0,0,16);
            Panels.label(g,font,Integer.toString(Math.ceilDiv(left(next),20)),18,4,21,color(next));
            if (count>1) Panels.label(g,font,"+"+(count-1),40,4,21,0xffffff);
        }
    }

    private static void badges(GuiGraphics g,int x,int y) {
        var font=Minecraft.getInstance().font;
        int limit=WIDTH/Integer.bitCount(observed.affixes());
        for (int i=0;i<BADGES.length;i++) {
            if ((observed.affixes()&(1<<i))==0) continue;
            HudIcons.draw(g,BADGES[i],x,y,16);
            String label=i==4 ? "★".repeat(observed.stars()) : text(BADGES[i]);
            int space=Math.min(limit,23+font.width(label));
            g.fill(x+16,y+2,x+space-3,y+14,0x72000000);
            Panels.label(g,font,label,x+17,y+4,space-21,INK[i]);
            x+=space;
        }
    }

    private static void boss(GuiGraphics g,int x,int y) {
        var font=Minecraft.getInstance().font;
        int color=secondPhase()?0xffff9066:0xffffdb75;
        HudIcons.draw(g,"boss",x,y,16);
        String phase=secondPhase()?"II":"I";
        g.fill(x+16,y+2,x+21+font.width(phase),y+14,0x80000000);
        Panels.label(g,font,phase,x+18,y+4,20,color);
    }

    private static int color(Timer timer) {
        return switch(timer) {
            case TIRED,BROKEN -> 0xffff7568;
            case RELIEF,DETOX -> 0xff86ff94;
            case RIME,DRIVE -> 0xffb6eaff;
            case PYRE,QUENCH,KINDLE -> 0xffff8950;
            case CHIME,ANCHOR -> 0xffd099ff;
            case SPIRE,PARRY -> 0xffffd661;
            case VAULT -> 0xffff95ca;
            case CURRENT,DODGE -> 0xff5af4ef;
            case BRACE -> 0xffbfb7a5;
            default -> 0xfff3f0e2;
        };
    }

    // Active conditions live in the vanilla effect corner. Keep the patch's reuse delay here.
    private static boolean cooldown(Timer timer) {
        return timer!=Timer.RELIEF && timer!=Timer.TIRED && timer!=Timer.BROKEN;
    }

    private static void timers(GuiGraphics g,int x,int y,int count) {
        int size=count>7 ? (count>10 ? 10 : 12) : 16;
        int index=0,offset=0;
        for (var timer:BattleSync.TIMERS) {
            int ticks=left(timer);
            if (ticks<=0 || !cooldown(timer)) continue;
            int dx=x+offset,dy=y+index/10*11;
            int duration=timer==Timer.DODGE ? snapshot.dodgeDuration() : timer.duration;
            int color=color(timer);
            boolean pulse=duration-ticks<5;
            boolean numbers=duration>=40 && count<=4;
            if (numbers) g.fill(dx+16,dy,dx+30,dy+17,0x78000000);
            if (pulse) g.renderOutline(dx,dy,size,size,color);
            HudIcons.draw(g,timer.icon,dx,dy,size);
            int height=ticks*(size-2)/duration;
            if (!pulse && height>0) g.fill(dx+1,dy+size-1-height,dx+size-1,dy+size-1,0x80101114);
            int stripe=count>10 ? 1 : 3;
            Panels.meter(g,dx,dy+size,size,stripe,(double)ticks/duration,color);
            if (numbers) {
                String value=Integer.toString(Math.ceilDiv(ticks,20));
                Panels.label(g,Minecraft.getInstance().font,value,dx+17,dy+4,12,color);
            }
            index++;
            offset+=numbers ? 30 : count>7 ? 12 : count>4 ? 17 : 19;
            if (index==10) offset=0;
        }
    }
}

