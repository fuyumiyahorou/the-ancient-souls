package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.theancientsouls.end.army.EndLegion;
import dev.theancientsouls.end.army.EndLegion.Kind;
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
public final class EndLegionRenderer extends MobRenderer<EndLegion,EndLegionRenderer.Model> {
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        for (var kind:Kind.values()) event.registerEntityRenderer(kind.type(),ctx->new EndLegionRenderer(ctx,kind));
    }
    private EndLegionRenderer(EntityRendererProvider.Context ctx,Kind kind) {
        super(ctx,new Model(kind),kind==Kind.CONSTRUCT?.78f:.54f);
    }
    @Override public ResourceLocation getTextureLocation(EndLegion soldier) { return InventoryMenu.BLOCK_ATLAS; }

    private record Cloth(Skin mask,Skin cowl,Skin mantle,Skin breast,Skin mail,Skin arm,Skin leg,Skin pauldron,
                         Skin gilt,Skin iris,Skin train,Skin edge) {}
    private static final Cloth[] COLORS={
        new Cloth(
                skin("end_monarch/mask","end_monarch/cowl","end_monarch/mantle"),
                skin("end_monarch/cowl"),
                skin("end_monarch/mantle"),
                skin("end_monarch/breast","end_monarch/mail","end_monarch/mantle"),
                skin("end_monarch/mail"),
                skin("end_monarch/arm"),
                skin("end_monarch/leg"),
                skin("end_monarch/pauldron"),
                skin("end_monarch/gilt"),
                skin("end_monarch/iris"),
                skin("end_monarch/train"),
                skin("end_monarch/edge")),
        new Cloth(
                skin("end_soldier/mask","end_soldier/cowl","end_soldier/mantle"),
                skin("end_soldier/cowl"),
                skin("end_soldier/mantle"),
                skin("end_soldier/breast","end_soldier/mail","end_soldier/mantle"),
                skin("end_soldier/mail"),
                skin("end_soldier/arm"),
                skin("end_soldier/leg"),
                skin("end_soldier/pauldron"),
                skin("end_soldier/gilt"),
                skin("end_soldier/iris"),
                skin("end_soldier/train"),
                skin("end_soldier/edge")),
        new Cloth(
                skin("end_construct/mask","end_construct/cowl","end_construct/mantle"),
                skin("end_construct/cowl"),
                skin("end_construct/mantle"),
                skin("end_construct/breast","end_construct/mail","end_construct/mantle"),
                skin("end_construct/mail"),
                skin("end_construct/arm"),
                skin("end_construct/leg"),
                skin("end_construct/pauldron"),
                skin("end_construct/gilt"),
                skin("end_construct/iris"),
                skin("end_construct/train"),
                skin("end_construct/edge"))
    };

    static final class Model extends EntityModel<EndLegion> {
        private final Cloth c;
        private final boolean king,golem;
        private float stride,stroke,guard,lift,sway,yaw,look;

        Model(Kind type) {
            c=COLORS[type.ordinal()];
            king=type==Kind.MONARCH;
            golem=type==Kind.CONSTRUCT;
        }

        @Override public void setupAnim(EndLegion mob,float walk,float speed,float age,float turn,float nod) {
            stride=Mth.sin(walk*.67f)*Math.min(1,speed);
            stroke=Mth.sin(Mth.sqrt(attackTime)*Mth.PI);
            guard=mob.move()==EndLegion.Move.GUARD?1:0;
            lift=switch (mob.move()) {
                case FLANK,RIPOSTE -> Mth.clamp((mob.age()+2)/6f,0,1);
                case CUT -> Mth.clamp((mob.age()+2)/13f,0,1);
                default -> 0;
            };
            sway=Mth.sin(age*.13f);
            yaw=Mth.clamp(turn,-45,45)*Mth.DEG_TO_RAD;
            look=Mth.clamp(nod,-23,20)*Mth.DEG_TO_RAD;
        }

        @Override public void renderToBuffer(PoseStack pose,VertexConsumer vertices,int light,int overlay,int color) {
            var p=new Parts(pose,vertices,light,overlay,color);
            int height=king?16:14;
            for(int s=-1;s<=1;s+=2) {
                p.joint(s*(golem?4.7f:3f),24-height,0);
                p.pitch(stride*.62f*s);
                p.box(c.leg,0,height*.5f,0,golem?7:5,height,golem?7:5);
                p.box(c.gilt,0,height-2,-(golem?4:3),golem?6:4,3,2);
                p.end();
            }
            p.joint(0,24-height,0);
            p.pitch(.26f*stroke-.1f*lift);
            p.yaw(.45f*(guard+lift)-.68f*stroke);
            p.box(c.breast,0,-height*.5f,0,golem?16:12,height,golem?10:8);
            p.box(c.gilt,0,-height*.5f-1,golem?-5.25f:-4.25f,4,4,2);
            p.box(c.mail,0,-height*.5f,golem?5.3f:4.3f,8,height,1);
            p.joint(0,-height,0);
            p.yaw(yaw);
            p.pitch(look);
            p.box(c.mask,0,-5,0,10,10,8);
            p.box(c.cowl,0,-5,4.3f,8,9,1);
            for(int s=-1;s<=1;s+=2) {
                if (!golem) p.box(c.iris,s*2.55f,-5.45f,-4.15f,2,1,1);
                if (king) {
                    p.joint(s*4.3f,-9,0);
                    p.roll(s*.27f);
                    p.box(c.gilt,0,-1.7f,0,2,5,3);
                    p.end();
                }
            }
            if (golem) p.box(c.iris,0,-5,-4.25f,2,2,1);
            if (king) p.box(c.gilt,0,-9.4f,-4,11,2,2);
            p.end();
            for (int s=-1;s<=1;s+=2) arm(p,s,height);
            p.joint(0,-height+1,golem?6:5);
            p.pitch(.19f+.04f*sway);
            p.box(c.train,0,7,0,golem?15:10,16,1);
            if (king) {
                p.joint(0,15,0);
                p.pitch(.16f+sway*.06f);
                p.box(c.train,0,6.5f,0,10,13,1);
                p.end();
            }
            p.end(); // mantle
            p.end(); // torso
        }

        private void arm(Parts p,int sign,int height) {
            p.joint((golem?11.5f:8.1f)*sign,-height+2,0);
            p.roll(-.12f*sign);
            p.pitch(-sign*.46f*stride-(sign<0?1.65f*stroke+1.12f*lift+.92f*guard:.14f));
            p.box(c.arm,0,6,0,golem?7:4,16,golem?7:4);
            p.box(c.pauldron,0,0,0,golem?10:8,7,9);
            if (golem) {
                p.box(c.mantle,0,12,-.6f,8,8,9);
                p.box(c.edge,0,12,-5.25f,4,6,1);
            } else if (sign<0) {
                p.joint(0,12,0);
                p.roll(guard*1.24f);
                p.pitch(-1.38f-lift*.86f);
                p.box(c.gilt,0,0,0,2,10,2);
                p.box(c.pauldron,0,4,0,9,2,3);
                p.box(c.edge,0,13,0,3,16,1);
                if (king) p.box(c.edge,0,25,0,2,8,1);
                p.end();
            }
            p.end();
        }
    }
}
