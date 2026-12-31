package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.theancientsouls.curse.host.CursedHost;
import dev.theancientsouls.ecology.DelveBossRenderer.Parts;
import dev.theancientsouls.ecology.MobCuboid.Skin;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.ecology.MobCuboid.skin;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class CursedHostRenderer extends MobRenderer<CursedHost,CursedHostRenderer.Model> {
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        for (var kind:CursedHost.Kind.values())
            event.registerEntityRenderer(kind.type(),ctx->new CursedHostRenderer(ctx,kind));
    }

    private CursedHostRenderer(EntityRendererProvider.Context ctx,CursedHost.Kind kind) {
        super(ctx,new Model(kind),kind.boss?.55f:.4f);
    }

    @Override public ResourceLocation getTextureLocation(CursedHost host) { return InventoryMenu.BLOCK_ATLAS; }

    private record Coat(Skin face,Skin temple,Skin mantle,Skin chest,Skin flank,Skin sleeve,Skin boot,
                        Skin accent,Skin edge,Skin eye,Skin crest,Skin mark) {}
    private static final Coat[] COATS={
        new Coat(
                skin("vampire_lord/face","vampire_lord/temple","vampire_lord/mantle"),
                skin("vampire_lord/temple"),
                skin("vampire_lord/mantle"),
                skin("vampire_lord/chest","vampire_lord/flank","vampire_lord/mantle"),
                skin("vampire_lord/flank"),
                skin("vampire_lord/sleeve"),
                skin("vampire_lord/boot"),
                skin("vampire_lord/accent"),
                skin("vampire_lord/edge"),
                skin("vampire_lord/eye"),
                skin("vampire_lord/crest"),
                skin("vampire_lord/mark")),
        new Coat(
                skin("hollow_knight/face","hollow_knight/temple","hollow_knight/mantle"),
                skin("hollow_knight/temple"),
                skin("hollow_knight/mantle"),
                skin("hollow_knight/chest","hollow_knight/flank","hollow_knight/mantle"),
                skin("hollow_knight/flank"),
                skin("hollow_knight/sleeve"),
                skin("hollow_knight/boot"),
                skin("hollow_knight/accent"),
                skin("hollow_knight/edge"),
                skin("hollow_knight/eye"),
                skin("hollow_knight/crest"),
                skin("hollow_knight/mark")),
        new Coat(
                skin("moon_wolf/face","moon_wolf/temple","moon_wolf/mantle"),
                skin("moon_wolf/temple"),
                skin("moon_wolf/mantle"),
                skin("moon_wolf/chest","moon_wolf/flank","moon_wolf/mantle"),
                skin("moon_wolf/flank"),
                skin("moon_wolf/sleeve"),
                skin("moon_wolf/boot"),
                skin("moon_wolf/accent"),
                skin("moon_wolf/edge"),
                skin("moon_wolf/eye"),
                skin("moon_wolf/crest"),
                skin("moon_wolf/mark")),
        new Coat(
                skin("blood_thrall/face","blood_thrall/temple","blood_thrall/mantle"),
                skin("blood_thrall/temple"),
                skin("blood_thrall/mantle"),
                skin("blood_thrall/chest","blood_thrall/flank","blood_thrall/mantle"),
                skin("blood_thrall/flank"),
                skin("blood_thrall/sleeve"),
                skin("blood_thrall/boot"),
                skin("blood_thrall/accent"),
                skin("blood_thrall/edge"),
                skin("blood_thrall/eye"),
                skin("blood_thrall/crest"),
                skin("blood_thrall/mark")),
        new Coat(
                skin("bound_armor/face","bound_armor/temple","bound_armor/mantle"),
                skin("bound_armor/temple"),
                skin("bound_armor/mantle"),
                skin("bound_armor/chest","bound_armor/flank","bound_armor/mantle"),
                skin("bound_armor/flank"),
                skin("bound_armor/sleeve"),
                skin("bound_armor/boot"),
                skin("bound_armor/accent"),
                skin("bound_armor/edge"),
                skin("bound_armor/eye"),
                skin("bound_armor/crest"),
                skin("bound_armor/mark")),
        new Coat(
                skin("feral_wolf/face","feral_wolf/temple","feral_wolf/mantle"),
                skin("feral_wolf/temple"),
                skin("feral_wolf/mantle"),
                skin("feral_wolf/chest","feral_wolf/flank","feral_wolf/mantle"),
                skin("feral_wolf/flank"),
                skin("feral_wolf/sleeve"),
                skin("feral_wolf/boot"),
                skin("feral_wolf/accent"),
                skin("feral_wolf/edge"),
                skin("feral_wolf/eye"),
                skin("feral_wolf/crest"),
                skin("feral_wolf/mark"))
    };

    static final class Model extends EntityModel<CursedHost> {
        private final Coat c;
        private final int faction;
        private final boolean boss;
        private float step,stroke,turn,nod,cast,sway;

        Model(CursedHost.Kind kind) {
            c=COATS[kind.ordinal()];
            faction=kind.faction;
            boss=kind.boss;
        }

        @Override public void setupAnim(CursedHost mob,float stride,float speed,float time,float yaw,float pitch) {
            step=Mth.sin(stride*.65f)*Math.min(speed,1);
            stroke=Mth.sin(Mth.sqrt(attackTime)*Mth.PI);
            turn=Mth.clamp(yaw,-48,48)*Mth.DEG_TO_RAD;
            nod=Mth.clamp(pitch,-26,30)*Mth.DEG_TO_RAD;
            cast=mob.windup()==0?0:Mth.sin(Mth.PI*mob.windup()/(faction==1?26f:20f));
            sway=Mth.sin(time*.12f);
        }

        @Override public void renderToBuffer(PoseStack pose,VertexConsumer out,int light,int overlay,int color) {
            var p=new Parts(pose,out,light,overlay,color);
            for (int sign=-1;sign<=1;sign+=2) {
                p.joint(sign*2.4f,12,0);
                p.pitch(sign*step*.82f-(faction==2?cast*.46f:0));
                p.box(c.boot,0,6,0,4,12,4);
                p.box(c.accent,0,10.52f,-2.85f,5,3,2);
                p.end();
            }
            p.joint(0,12,0);
            p.pitch(faction==2?.18f+.38f*cast:.11f*stroke);
            p.box(c.chest,0,-6,0,10,12,6);
            p.box(c.flank,0,-5.9f,3.3f,6,12,1);
            p.box(c.edge,0,-7,-3.4f,3,3,1);
            p.joint(0,-12,0);
            p.yaw(turn);
            p.pitch(nod-.1f*cast);
            p.box(c.face,0,-4,-.5f,8,8,7);
            p.box(c.temple,0,-4,3.5f,8,8,1);
            for (int sign=-1;sign<=1;sign+=2) {
                p.box(c.eye,sign*2.4f,-3.5f,-4.3f,1,1,1);
                if (faction==0) p.box(c.mark,sign*1.45f,-1.1f,-4.45f,1,2,1);
                if (faction==2) {
                    p.joint(sign*2.7f,-7,0);
                    p.roll(sign*(.22f+cast*.75f));
                    p.box(c.accent,0,-1,0,2,4,2);
                    p.end();
                }
            }
            if (faction==2) {
                p.box(c.mark,0,-1.6f,-5.3f,4,3,3);
                p.box(c.temple,0,-2.5f,-6.9f,3,1,1);
            } else if (faction==1) {
                p.box(c.edge,0,-5.3f,-4.3f,9,2,1);
                if (boss) p.box(c.crest,0,-9,1,2,3,6);
            } else if (boss) p.box(c.edge,0,-7.4f,-4.1f,8,2,1);
            p.end();
            for (int sign=-1;sign<=1;sign+=2) arm(p,sign);
            if (faction==2) {
                p.joint(0,-1,3);
                p.pitch(.78f+cast*.4f);
                p.roll(.21f*sway);
                p.box(c.crest,0,5,0,3,11,3);
                p.box(c.mark,0,11,0,2,3,2);
                p.end();
            }
            p.end();
        }

        private void arm(Parts p,int sign) {
            p.joint(sign*6.8f,-10,0);
            p.pitch(-sign*step*.65f-(sign<0?1.8f*stroke:0)-cast*(faction==1?2.65f:1.25f));
            p.roll(sign*(faction==0?-.23f-.72f*cast:-.12f));
            p.box(c.sleeve,0,4,0,4,12,4);
            p.box(c.accent,0,-.3f,-.12f,boss?6:5,boss?5:4,6);
            if (faction==1) {
                p.joint(0,8,0);
                if (sign<0) {
                    p.pitch(-1.32f);
                    p.box(c.edge,0,1,0,2,9,2);
                    p.box(c.mantle,0,8,0,boss?7:5,6,5);
                } else p.box(c.crest,2,0,-2,2,14,7);
                p.end();
            } else if (faction==2) {
                for (int i=-1;i<=1;i++) p.box(c.mark,i*1.3f,10.5f,-1.2f,1,3,1);
            }
            p.end();
            if (faction==0) {
                p.joint(sign*2,-11,3.4f);
                p.yaw(-sign*(.31f+.75f*cast));
                p.pitch(.12f+.025f*sway);
                p.box(c.crest,sign*3,6,0,7,14,1);
                if (boss) {
                    p.joint(sign*6.5f,0,0);
                    p.roll(sign*(.25f+.36f*cast));
                    p.box(c.mantle,sign*3,3.5f,0,6,9,1);
                    p.end();
                }
                p.end();
            }
        }
    }
}
