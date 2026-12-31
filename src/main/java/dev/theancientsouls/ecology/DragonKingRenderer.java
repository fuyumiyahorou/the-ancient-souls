package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.ecology.DelveBossRenderer.Parts;
import dev.theancientsouls.ecology.MobCuboid.Skin;
import dev.theancientsouls.myth.king.DragonKing;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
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
public final class DragonKingRenderer extends EntityRenderer<DragonKing> {
    private static final Skin PLATE=skin("elemental_dragon_king/scute");
    private static final Skin CHEST=skin("elemental_dragon_king/belly","elemental_dragon_king/scute","elemental_dragon_king/scute");
    private static final Skin WING=skin("elemental_dragon_king/sail");
    private static final Skin RIM=skin("elemental_dragon_king/bone");
    private static final Skin CLAW=skin("elemental_dragon_king/claw");
    private static final Skin RUNE=skin("elemental_dragon_king/rune");
    private static final Skin EYE=skin("elemental_dragon_king/iris");
    private static final Skin MOUTH=skin("elemental_dragon_king/mouth");
    private static final Skin[] SCALES={skin("elemental_dragon_king/fire"),skin("elemental_dragon_king/ice"),
            skin("elemental_dragon_king/storm")};
    private static final Skin[] GEMS={skin("elemental_dragon_king/fire_light"),skin("elemental_dragon_king/ice_light"),
            skin("elemental_dragon_king/storm_light")};

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e) {
        e.registerEntityRenderer(DragonKing.TYPE.get(),DragonKingRenderer::new);
    }
    private DragonKingRenderer(EntityRendererProvider.Context ctx) { super(ctx); shadowRadius=1.65f; }
    @Override public ResourceLocation getTextureLocation(DragonKing king) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(DragonKing king,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light) {
        super.render(king,yaw,partial,pose,buffers,light);
        if (king.isInvisible()) return;
        int overlay=LivingEntityRenderer.getOverlayCoords(king,0);
        var out=buffers.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS));
        var p=new Parts(pose,out,light,overlay,-1);
        var glow=new Parts(pose,out,LightTexture.FULL_BRIGHT,overlay,-1);
        float age=king.tickCount+partial;
        float rotation=Mth.rotLerp(partial,king.yRotO,king.getYRot());
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-rotation));
        if (king.deathTime>0) pose.translate(0,-king.deathTime*.07,0);
        p.box(CHEST,0,28,0,36,27,42);
        p.box(PLATE,0,36,-4,30,17,38);
        p.box(RUNE,0,29,21,14,15,3);
        for(int side:new int[]{-1,1}) {
            for(int front:new int[]{-1,1}) {
                p.joint(side*16,24,front*15);
                p.pitch(front*.2f);
                p.box(PLATE,0,-4,0,14,20,14);
                p.box(RIM,0,-12,0,15,4,15);
                p.box(CHEST,0,-17,1,12,11,12);
                p.end();
                p.box(PLATE,side*16,3,front*17+2,14,6,15);
                for (int i=-1;i<=1;i++) p.box(CLAW,side*16+4*i,2,front*17+11,3,4,6);
            }
            wing(p,age,side,3-king.survivors());
        }
        for(int i=0;i<3;i++) head(p,glow,king,i,age,rotation);
        p.joint(0,28,-17);
        p.pitch(-.25f);
        for(int i=0;i<5;i++) {
            int width=20-3*i;
            p.yaw(.048f*Mth.sin(age*.08f-i*.4f));
            p.box(PLATE,0,0,-6,width,width,14);
            p.box(i==4?RUNE:RIM,0,width*.5f+1,-6,4,5,7);
            p.pose().translate(0,0,-12/16f);
        }
        p.end();
        pose.popPose();
    }

    private static void wing(Parts p,float age,int side,int rage) {
        p.joint(side*12,38,-4);
        p.roll(side*(.32f+.05f*Mth.sin(age*.08f)+rage*.05f));
        p.box(PLATE,side*18,0,0,39,8,8);
        p.box(RIM,side*36,0,0,10,11,10);
        p.joint(side*36,0,0);
        p.roll(-side*(.47f+.06f*Mth.sin(age*.08f+.5f)));
        p.pitch(.33f+.05f*Mth.cos(age*.08f));
        for(int i=0;i<5;i++) {
            int span=39-i*6;
            p.box(WING,side*(i*10+4),0,-span*.5f,11,2,span);
            p.box(i==0?RIM:PLATE,side*(i*10+9),0,-span*.5f,3,4,span+3);
        }
        p.box(PLATE,side*24,0,0,51,6,6);
        p.box(CLAW,side*51,0,1,8,4,5);
        p.end();
        p.end();
    }

    private static void head(Parts p,Parts glow,DragonKing king,int index,float age,float body) {
        boolean down=king.hp(index)<=0;
        var scale=down?PLATE:SCALES[index];
        var gem=down?CLAW:GEMS[index];
        int side=index-1,data=king.posture(index);
        float open=(data&255)/24f;
        float yaw=data==0?side*.14f+.055f*Mth.sin(age*.035f+index):(body+(data>>16))*Mth.DEG_TO_RAD;
        float pitch=down?1.07f:data==0?.07f*Mth.cos(age*.06f+index):((byte)(data>>8))*Mth.DEG_TO_RAD;
        // Necks radiate from the sternum. Jaw hinges rotate about the same centres used by the hit proxies.
        float x=side*36,y=index==1?60:44,z=index==1?44:40;
        for (int n=0;n<5;n++) {
            float t=n*.20f;
            float dx=side*12+(x-side*12)*t;
            float dy=34+(y-34)*t;
            float dz=12+(z-12)*t;
            p.joint(dx,dy,dz);
            p.yaw(side*.6f);
            p.pitch(index==1?-.67f:-.28f);
            p.box(n==2?RIM:scale,0,0,0,15-n,14-n,12);
            p.box(PLATE,0,6-n*.5f,0,7,6,8);
            p.end();
        }
        p.joint(x,y,z);
        p.yaw(yaw);
        p.pitch(pitch);
        p.box(scale,0,1,-3,15,12,16);
        p.box(scale,0,-1,8,11,6,14);
        p.box(MOUTH,0,-4,8,10,2,13);
        p.box(RUNE,0,7,-2,7,3,10);
        for (int s:new int[]{-1,1}) {
            p.box(PLATE,s*5.6f,4.5f,5,5,4,5);
            (down?p:glow).box(down?PLATE:EYE,s*5.6f,3.8f,7.55f,4,2,1);
            p.box(PLATE,s*3.6f,1,14.3f,2,2,2);
            p.box(CLAW,s*5,-5.3f,12,2,5,3);
            p.joint(s*5.4f,5,-7);
            p.pitch(-.55f-.18f*index);
            p.roll(-s*(index==2?.74f:.29f));
            p.box(RIM,0,4,0,4,10,4);
            p.box(gem,0,11,0,3,7+index*2,3);
            p.end();
            p.joint(s*6.7f,0,-7);
            p.yaw(-s*.54f);
            p.box(scale,0,0,-6,4,7,15);
            p.box(gem,0,0,-14,3,4,5);
            p.end();
        }
        p.joint(0,-4.6f,0);
        p.pitch(.08f+open*.59f);
        p.box(scale,0,-1,6,10,3,18);
        (down?p:glow).box(gem,0,.65f,7,8,2,13);
        p.end();
        p.end();
    }
}
