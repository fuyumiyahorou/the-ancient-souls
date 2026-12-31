package dev.theancientsouls.clienthud;

import dev.theancientsouls.world.Climate;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Coordinates are in GUI pixels. The caller owns placement and the managed draw batch. */
final class VitalIsland {
    private static final int FIRST=42, PITCH=62, BAR=48, LIFE=BAR+2*PITCH, GAP=11;
    private static final int EDGE=0xff111321, LIGHT=0xfffff9eb, RIM=0xff100d0b;
    private static final ResourceLocation ARMOR=vanilla("armor_full"), AIR=vanilla("air"),
            FOOD=vanilla("food_full"), HUNGER=vanilla("food_full_hunger"),
            STAMINA=ResourceLocation.fromNamespaceAndPath(MOD_ID,"hud/stamina_full"),
            WATER=ResourceLocation.fromNamespaceAndPath(MOD_ID,"hud/water_full");

    private static ResourceLocation vanilla(String name) {
        return ResourceLocation.withDefaultNamespace("hud/"+name);
    }

    // Top bevel, lit facet, body, lower facet, base. Empty sockets have the reverse relief.
    private enum Meter {
        HEALTH(0xff8172,0xf44332,0xd71922,0xa60b18,0x740915),
        ABSORPTION(0xfff48a,0xffdc37,0xffbf12,0xe78a08,0xa14d05),
        ENERGY(0x9af550,0x5cde30,0x35bf28,0x218620,0x145417),
        MEAL(0xffb462,0xee7f2c,0xc4521b,0x913214,0x5b2015),
        DRINK(0x84cfff,0x438ff9,0x2364d8,0x1745a8,0x132665),
        BREATH(0x8af7ef,0x39e5e2,0x12c7d6,0x077eaa,0x064b6b),
        SLOT(0x171316,0x211e21,0x302d30,0x49413c,0x655c53);

        final int top,light,fill,shade,bottom;
        Meter(int top,int light,int fill,int shade,int bottom) {
            this.top=0xff000000|top;
            this.light=0xff000000|light;
            this.fill=0xff000000|fill;
            this.shade=0xff000000|shade;
            this.bottom=0xff000000|bottom;
        }

        void segment(GuiGraphics g,int left,int right,int y) {
            if (right<=left) return;
            g.fill(left,y+1,right,y+2,top);
            g.fill(left,y+2,right,y+3,light);
            g.fill(left,y+3,right,y+8,fill);
            g.fill(left,y+8,right,y+9,shade);
            g.fill(left,y+9,right,y+10,bottom);
        }
    }
    private static final VitalIsland LIVE=new VitalIsland(), SAMPLE=new VitalIsland();
    private final Amount life=new Amount(),
            energy=new Amount(), water=new Amount(), food=new Amount(), breath=new Amount(),
            armor=new Amount(), toughness=new Amount(), heat=new Amount(), souls=new Amount();
    private Language language;
    private Climate.Season season;
    private int day=-1;
    private String seasonName, date, aid;
    private String binding;

    private VitalIsland() {}

    static void draw(GuiGraphics g,HudLayout.Box box,Player p,float partial) {
        LIVE.render(g,box,p,VitalSnapshot.read(p),HudWarnings.heartOffset(partial));
    }

    @SuppressWarnings("deprecation")
    static void preview(GuiGraphics g,HudLayout.Box box) {
        g.drawManaged(()->SAMPLE.render(g,box,null,null,0));
    }

    private void render(GuiGraphics g,HudLayout.Box box,Player p,VitalSnapshot v,int offset) {
        // The box is rounded outwards. With 225 units per 100 percentage points, integer
        // division recovers the exact selected percent without stretching one axis.
        int percent=box.w()*100/HudLayout.ISLAND_WIDTH;
        if (percent<=0) return;
        if (percent==HudConfig.DEFAULT_SCALE) {
            paint(g,box.x(),box.y(),p,v,offset);
            return;
        }
        float ratio=percent/100f;
        var pose=g.pose();
        pose.pushPose();
        try {
            pose.translate(box.x(),box.y(),0);
            pose.scale(ratio,ratio,1);
            paint(g,0,0,p,v,offset);
        } finally {
            pose.popPose();
        }
    }

    private void paint(GuiGraphics g,int x,int y,Player p,VitalSnapshot v,int offset) {
        boolean sample=p==null;
        Font f=Minecraft.getInstance().font;
        int a=x+FIRST, b=a+PITCH, c=b+PITCH;
        boolean help=InjuryHud.body(g,f,x,y,v);

        calendar(g,f,a,y,sample?Climate.Season.SUMMER:Climate.season(p.level(),p.blockPosition()),
                sample?7:Climate.day(p.level()),sample?"13:41":HeadingHud.time(p.level().getDayTime()));

        boolean hardcore=!sample && p.level().getLevelData().isHardcore();
        int start=a+GAP, top=y+13;
        double hp=sample?112:v.health(), max=sample?112:v.maximum();
        meter(g,f,start,top,Meter.HEALTH,hp,max,life.ratio(hp,max),sample?0:v.absorption());
        int row=y+27;
        float stamina=sample?72:v.stamina(), drink=sample?16:v.water();
        int meal=sample?18:v.food();
        g.blitSprite(STAMINA,a,row+1,9,9);
        g.blitSprite(!sample && p.hasEffect(MobEffects.HUNGER)?HUNGER:FOOD,b,row+1,9,9);
        g.blitSprite(WATER,c,row+1,9,9);
        meter(g,f,start,row,Meter.ENERGY,stamina,100,energy.ratio(stamina,100));
        meter(g,f,b+GAP,row,Meter.MEAL,meal,20,food.ratio(meal,20));
        meter(g,f,c+GAP,row,Meter.DRINK,drink,20,water.ratio(drink,20));

        row=y+41;
        g.blitSprite(ARMOR,a,row+1,9,9);
        HudGlyph.ANVIL.draw(g,b,row+1);
        g.blitSprite(AIR,c,row+1,9,9);
        label(g,f,armor.single(sample?41:v.armor(),""),a+12,row+2,47,LIGHT);
        label(g,f,toughness.single(sample?28:v.toughness(),""),b+12,row+2,47,0xfff2dcff);
        int air=sample?100:v.oxygen();
        boolean trace=!sample && v.traceOxygen();
        meter(g,f,c+GAP,row,Meter.BREATH,trace?.5:air,100,trace?"<1%":breath.single(air,"%"));

        row=y+56;
        float temp=sample?37:v.temperature();
        int color=temp<=34.5f?0xffb4eaff:temp>=39.5f?0xffffab76:0xffffffff;
        HudGlyph.THERMAL.draw(g,a,row);
        g.fill(a+4,row+2,a+5,row+8,color);
        label(g,f,heat.temperature(temp),a+12,row+1,47,color);
        HudGlyph.SOUL.draw(g,b,row);
        String total=souls.single(sample?12846:v.souls(),"");
        label(g,f,total,b+12,row+1,109,0xff83f8ff);
        if (help && !ClientKeys.STATUS.isUnbound()) {
            String key=ClientKeys.STATUS.getKey().getName();
            if (!key.equals(binding)) {
                binding=key;
                aid=SurvivalHud.label("hint",ClientKeys.status()).getString();
            }
            int right=c+59, width=f.width(aid);
            if (width<=right-b-17-f.width(total)) label(g,f,aid,right-width,row+1,width,0xffffde8e);
        }

        // Keep the warning jump on the heart, never on the bar or its numbers.
        // The pulse rests at offset zero between beats, even while danger is still active.
        boolean red=sample || offset!=0 || HudWarnings.dangerLevel()>0;
        var type=red?Gui.HeartType.NORMAL:SurvivalHud.heartType(p);
        SurvivalHud.heart(g,a,y+14+offset,type,hardcore,2);
    }

    private void calendar(GuiGraphics g,Font f,int a,int y,Climate.Season current,int today,String time) {
        if (language!=Language.getInstance()) {
            language=Language.getInstance();
            season=null;
            day=-1;
            binding=null;
        }
        if (season!=current) {
            season=current;
            seasonName=season==Climate.Season.NONE?"":SurvivalHud.label("season."+season.name().toLowerCase(Locale.ROOT)).getString();
        }
        if (day!=today) {
            day=today;
            date=SurvivalHud.label("day",day).getString();
        }
        HudGlyph.season(current).draw(g,a,y);
        if (!seasonName.isEmpty()) label(g,f,seasonName,a+12,y+1,47,0xfffff7c9);
        label(g,f,date,a+PITCH,y+1,59,LIGHT);
        HudGlyph.CLOCK.draw(g,a+2*PITCH,y);
        label(g,f,time,a+2*PITCH+12,y+1,47,LIGHT);
    }

    private static void track(GuiGraphics g,Meter meter,int x,int y,int w,int redEnd,int cut) {
        g.fill(x+1,y,x+w-1,y+1,RIM);
        g.fill(x+1,y+10,x+w-1,y+11,RIM);
        g.fill(x,y+1,x+1,y+10,RIM);
        g.fill(x+w-1,y+1,x+w,y+10,RIM);
        meter.segment(g,x+1,redEnd,y);
        Meter.ABSORPTION.segment(g,redEnd,cut,y);
        Meter.SLOT.segment(g,cut,x+w-1,y);
    }

    private static void meter(GuiGraphics g,Font f,int x,int y,Meter meter,double value,double cap,String text) {
        meter(g,f,x,y,meter,value,cap,text,0);
    }

    /** The text origin is independent of the fill edge. Only clip when it crosses the glyphs. */
    private static void meter(GuiGraphics g,Font f,int x,int y,Meter meter,double value,double cap,String text,double absorption) {
        int w=meter==Meter.HEALTH?LIFE:BAR;
        int inner=w-2, base, total;
        if (absorption>0 && Double.isFinite(absorption)) {
            // Round the two boundaries, not the segment lengths. Reserve a visible wound at the right.
            double capacity=cap+absorption;
            int end=inner-(value<cap?1:0);
            base=value>0?Math.clamp(Math.round(inner*value/capacity),1,end-2):0;
            total=Math.clamp(Math.round(inner*(value+absorption)/capacity),base+2,end);
        } else {
            base=value<=0||cap<=0?0:value>=cap?inner:Math.clamp(Math.round(inner*value/cap),1,inner-1);
            total=base;
        }
        int cut=x+1+total;
        boolean air=meter==Meter.BREATH, low=value<=cap*(air?.2:.25);
        int width=f.width(text), size=Math.min(width,w-(air&&low?16:4));
        int tx=x+(w-size)/2;
        track(g,meter,x,y,w,x+1+base,cut);
        int filled=0xffffffff, empty=low?0xffffaa61:0xffffe2ac;
        if (cut<=tx || cut>=tx+size) {
            print(g,f,text,tx,y+2,width,size,cut<=tx?empty:filled,RIM);
        } else {
            // GuiGraphics scissors take absolute GUI coordinates, unlike the glyphs themselves.
            // Round the shared colour boundary once. Round the text outline outwards at either end.
            var m=g.pose().last().pose();
            int split=Math.round(m.m30()+m.m00()*cut);
            int left=(int)Math.floor(m.m30()+m.m00()*(tx-1));
            int right=(int)Math.ceil(m.m30()+m.m00()*(tx+size+1));
            int top=(int)Math.floor(m.m31()+m.m11()*(y+1));
            int bottom=(int)Math.ceil(m.m31()+m.m11()*(y+10));
            g.enableScissor(left,top,split,bottom);
            try {
                print(g,f,text,tx,y+2,width,size,filled,RIM);
            } finally {
                g.disableScissor();
            }
            g.enableScissor(split,top,right,bottom);
            try {
                print(g,f,text,tx,y+2,width,size,empty,RIM);
            } finally {
                g.disableScissor();
            }
        }
        if (air && low) label(g,f,"!",x+w-7,y+2,5,0xffff975b);
    }

    static void label(GuiGraphics g,Font f,String text,int x,int y,int space,int color) {
        int width=f.width(text);
        print(g,f,text,x,y,width,Math.min(width,space),color,EDGE);
    }

    private static void print(GuiGraphics g,Font f,String text,int x,int y,int width,int size,int color,int outline) {
        if (size<=0) return;
        if (size<width) {
            g.pose().pushPose();
            g.pose().translate(x,y,0);
            g.pose().scale((float)size/width,1,1);
            x=0;
            y=0;
        }
        g.drawString(f,text,x-1,y,outline,false);
        g.drawString(f,text,x+1,y,outline,false);
        g.drawString(f,text,x,y-1,outline,false);
        g.drawString(f,text,x,y+1,outline,false);
        g.drawString(f,text,x,y,color,false);
        if (size<width) g.pose().popPose();
    }

    /** One cache per reading. Never round a wounded value up to the displayed maximum. */
    private static final class Amount {
        private double last=Double.NaN, maximum;
        private String text;

        String ratio(double hp,double cap) {
            if (hp==last && cap==maximum) return text;
            last=hp;
            maximum=cap;
            // Keep small surviving amounts in real points, even under an enormous cap.
            // A unit belongs to the number immediately before it, never to the entire ratio.
            int power=hp<1 && cap<1e16?0:power(cap);
            String full=scaled(cap,power);
            int currentPower=power>0 && hp>=Math.pow(10,power)?power:power(hp);
            String current=hp<=0?"0":hp<1?"<1":hp==cap?full:scaled(hp,currentPower);
            if (hp<cap && current.equals(full)) current="<"+full;
            return text=current+"/"+full;
        }

        private static int power(double value) {
            return value<1_000_000_000?0:3*(int)(Math.log10(value)/3)-3;
        }

        private static String scaled(double value,int power) {
            if (power==0) return format(Math.round(value*10));
            String suffix=switch (power) {
                case 6 -> "M";
                case 9 -> "B";
                default -> "e"+power;
            };
            return format(Math.round(value/Math.pow(10,power)*10))+suffix;
        }

        String single(double value,String suffix) {
            if (value!=last) {
                last=value;
                String number=value>0 && value<.1?"<0.1":format(Math.round(value*10));
                text=suffix.isEmpty()?number:number+suffix;
            }
            return text;
        }

        String temperature(float value) {
            if (value!=last) {
                last=value;
                int t=Math.round(value*10);
                text=(t<0?"-":"")+Math.abs(t/10)+"."+Math.abs(t%10)
                        +(value<=34.5f || value>=39.5f?"° !":"°");
            }
            return text;
        }

        private static String format(long t) {
            return t%10==0?Long.toString(t/10):t/10+"."+t%10;
        }
    }
}
