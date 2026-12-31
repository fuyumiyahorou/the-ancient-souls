package dev.theancientsouls.clienthud;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import dev.theancientsouls.bestiary.Bestiary;
import dev.theancientsouls.end.devourer.AstralDevourer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.joml.Quaternionf;

/** One unattached specimen. No spawn hooks, level registration, AI, ticks or shared model cache. */
final class BestiaryPreview {
    private final String id;
    private LivingEntity sample;
    private Bounds projection;
    private Section[] coil;
    private float yaw = -32, pitch = 15;
    private boolean rendered;
    private ScreenRectangle occupied = ScreenRectangle.empty();

    BestiaryPreview(Bestiary.Entry entry) {
        id = entry.id();
        try {
            if (entry.type().create(Minecraft.getInstance().level) instanceof LivingEntity mob) {
                Bestiary.configure(entry, mob);
                mob.setYRot(0);
                mob.yRotO = mob.yHeadRot = mob.yHeadRotO = mob.yBodyRot = mob.yBodyRotO = 0;
                mob.setXRot(0);
                mob.xRotO = 0;
                if (mob instanceof EnderDragon) yaw += 180;
                if (mob instanceof AstralDevourer beast) {
                    yaw=8;
                    pitch=-6;
                    coil=coiledPose(beast.previewSection(1));
                }
                sample = mob;
            }
        } catch (RuntimeException | LinkageError ex) {
            fail(ex);
        }
    }

    private void fail(Throwable error) {
        sample=null;
        rendered=false;
        LogUtils.getLogger().warn("Bestiary preview unavailable for {}",id,error);
    }

    void turn(double dx,double dy) {
        yaw=(yaw+(float)dx*1.7f)%360;
        pitch=Math.clamp(pitch+(float)dy,-35f,55f);
        projection=null;
        rendered=false;
    }

    String attribute(int row) {
        if (sample==null) return "–";
        var value=sample.getAttribute(switch (row) {
            case 0 -> Attributes.MAX_HEALTH;
            case 1 -> Attributes.ARMOR;
            default -> Attributes.ATTACK_DAMAGE;
        });
        return value==null?"–":Double.toString(value.getBaseValue()).replaceFirst("\\.0$","");
    }

    boolean ready() { return rendered; }
    ScreenRectangle occupied() { return occupied; }

    private void model(PoseStack poses, MultiBufferSource buffers) {
        poses.mulPose(new Quaternionf().rotateX((float)Math.toRadians(180+pitch)).rotateY((float)Math.toRadians(yaw)));
        // Invoke the actual renderer directly on a private pose stack. No dispatcher camera,
        // debug outlines, shadow options, global inventory pose or world entities are modified.
        var renderer=Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(sample);
        if (!(sample instanceof AstralDevourer beast)) {
            renderer.render(sample,0,1,poses,buffers,LightTexture.FULL_BRIGHT);
            return;
        }
        // Reuse a single isolated specimen for every section, including in the bounds pass.
        try {
            for (int i=0;i<coil.length;i++) {
                var section=coil[i];
                beast.previewSection(i);
                poses.pushPose();
                poses.translate(section.x,section.y,section.z);
                poses.mulPose(section.turn);
                poses.translate(0,-9/16f,0); // DevourerRenderer pivots each collar at y=9.
                renderer.render(sample,0,1,poses,buffers,LightTexture.FULL_BRIGHT);
                poses.popPose();
            }
        } finally {
            beast.previewSection(1);
        }
    }

    private record Section(double x,double y,double z,Quaternionf turn) {}

    // A widening coil keeps the jaws in front of the chain. Chords are a little shorter
    // than the one-block travel along the spine so the collars stay joined through turns.
    private static Section[] coiledPose(int count) {
        var result=new Section[count];
        double x=0,y=0,z=0;
        for (int i=0;i<count;i++) {
            double angle=Math.toRadians(-14+i*(38-.8*i));
            double depth=switch (i) { case 0 -> .67; case 1 -> .5; case 2 -> .3; default -> .14; };
            double advance=Math.sqrt(1-depth*depth);
            var turn=new Quaternionf().rotateZ((float)angle).rotateY((float)-Math.acos(depth));
            result[i]=new Section(x,y,z,turn);
            x+=.94*advance*Math.cos(angle);
            y+=.94*advance*Math.sin(angle);
            z-=.94*depth;
        }
        return result;
    }

    boolean draw(GuiGraphics g,ScreenRectangle box) {
        if (sample==null) return false;
        g.flush();
        g.enableScissor(box.left(),box.top(),box.right(),box.bottom());
        try {
            Lighting.setupForEntityInInventory();
            // Measure the vertices at the requested angle, not the collision box. Dragon
            // wings, a serpent's tail and the rider's weapon all extend beyond that box.
            if (projection==null) {
                var bounds=new Bounds();
                model(new PoseStack(),bounds);
                if (!(bounds.width()>0 && bounds.height()>0)
                        || !Float.isFinite(bounds.width()+bounds.height()))
                    throw new IllegalStateException("No finite preview geometry");
                projection=bounds;
            }
            var b=projection;
            float scale=Math.min((box.width()-8f)/b.width(),(box.height()-8f)/b.height());
            int x=box.left()+box.width()/2, y=box.top()+box.height()/2;
            int w=(int)Math.ceil(b.width()*scale), h=(int)Math.ceil(b.height()*scale);
            occupied=new ScreenRectangle(x-w/2,y-h/2,w,h);
            var poses=new PoseStack();
            poses.translate(x,y,90);
            poses.scale(scale,scale,-scale);
            poses.translate(-(b.x0+b.x1)/2,-(b.y0+b.y1)/2,0);
            model(poses,g.bufferSource());
            g.flush();
            rendered=true;
        } catch (RuntimeException | LinkageError ex) {
            fail(ex);
        } finally {
            Lighting.setupFor3DItems();
            g.disableScissor();
        }
        return rendered;
    }

    /** Glint and base layers need distinct delegates, but contribute to the same projection. */
    private static final class Bounds implements MultiBufferSource {
        private final java.util.IdentityHashMap<RenderType,VertexConsumer> layers=new java.util.IdentityHashMap<>();
        float x0=Float.POSITIVE_INFINITY, y0=Float.POSITIVE_INFINITY;
        float x1=Float.NEGATIVE_INFINITY, y1=Float.NEGATIVE_INFINITY;
        float width() { return x1-x0; }
        float height() { return y1-y0; }

        @Override public VertexConsumer getBuffer(RenderType type) {
            return layers.computeIfAbsent(type,ignored -> new Layer());
        }

        private final class Layer implements VertexConsumer {
            @Override public VertexConsumer addVertex(float x,float y,float z) {
                x0=Math.min(x0,x); y0=Math.min(y0,y);
                x1=Math.max(x1,x); y1=Math.max(y1,y);
                return this;
            }
            @Override public VertexConsumer setColor(int r,int g,int b,int a) { return this; }
            @Override public VertexConsumer setUv(float u,float v) { return this; }
            @Override public VertexConsumer setUv1(int u,int v) { return this; }
            @Override public VertexConsumer setUv2(int u,int v) { return this; }
            @Override public VertexConsumer setNormal(float x,float y,float z) { return this; }
        }
    }
}
