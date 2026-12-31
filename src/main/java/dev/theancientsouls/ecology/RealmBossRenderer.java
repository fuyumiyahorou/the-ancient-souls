package dev.theancientsouls.ecology;

import dev.theancientsouls.delve.DelveBoss;
import dev.theancientsouls.ecology.DelveBossRenderer.Parts;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.ecology.MobCuboid.skin;

/** Each joint is expressed in native model pixels. The three rigs use the same clock as the arena attacks. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class RealmBossRenderer extends MobRenderer<DelveBoss, DelveBossRenderer.Model> {
    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(DelveBoss.TIDE.get(), ctx -> new RealmBossRenderer(ctx, new Regent(), 1F));
        event.registerEntityRenderer(DelveBoss.FORGE.get(), ctx -> new RealmBossRenderer(ctx, new Colossus(), 1F));
        event.registerEntityRenderer(DelveBoss.VEIL.get(), ctx -> new RealmBossRenderer(ctx, new Ray(), .85F));
    }

    private RealmBossRenderer(EntityRendererProvider.Context ctx, DelveBossRenderer.Model model, float shadow) {
        super(ctx,model,shadow);
    }

    @Override public ResourceLocation getTextureLocation(DelveBoss boss) { return InventoryMenu.BLOCK_ATLAS; }

    /** Crown coral and raised eyes sit above a scalloped carapace. The two chelae snap separately. */
    private static final class Regent extends DelveBossRenderer.Model {
        private static final MobCuboid.Skin SHELL = skin("tide_regent/rim","tide_regent/gill","tide_regent/under","tide_regent/shell");
        private static final MobCuboid.Skin EDGE = skin("tide_regent/band","tide_regent/gill","tide_regent/scale");
        private static final MobCuboid.Skin CHEST = skin("tide_regent/pearl","tide_regent/sand","tide_regent/under");
        private static final MobCuboid.Skin STALK = skin("tide_regent/stalk");
        private static final MobCuboid.Skin EYE = skin("tide_regent/eye");
        private static final MobCuboid.Skin CROWN = skin("tide_regent/coral");
        private static final MobCuboid.Skin HIP = skin("tide_regent/joint");
        private static final MobCuboid.Skin LEG = skin("tide_regent/leg");
        private static final MobCuboid.Skin CLAW = skin("tide_regent/palm","tide_regent/pincer","tide_regent/knuckle");
        private static final MobCuboid.Skin TOOTH = skin("tide_regent/fang");
        private static final MobCuboid.Skin OPEN = skin("tide_regent/opal","tide_regent/sand","tide_regent/under");

        @Override void draw(Parts p) {
            p.box(SHELL,0,9,0,16,9,16);
            p.box(phase ? OPEN : CHEST,0,12,-7,12,7,5);
            p.box(CROWN,0,1.7F,1,3,6,3);
            p.box(TOOTH,0,-2.8F,1,2,3,2);
            for (int side=-1; side<=1; side+=2) {
                p.box(EDGE,side*10.5F,10,.25F,5,8,14);
                p.joint(side*3.3F,5,1);
                p.roll(side*.43F);
                p.box(CROWN,0,-3,0,2,7,2);
                p.box(TOOTH,0,-7.5F,0,1,2,1);
                p.end();
                p.joint(side*5,6,-5);
                p.yaw(look*.5F);
                p.roll(side*(.21F+breath*.07F));
                p.pitch(pitch*.37F);
                p.box(STALK,0,-2,0,2,5,2);
                p.box(HIP,0,-5.45F,0,3,3,3);
                p.box(EYE,0,-5.45F,-1.83F,2,2,1);
                p.end();
                for (int leg=0; leg<3; leg++) {
                    float step = gait * side * (leg==1 ? -1 : 1);
                    p.joint(side*10,12.5F,-2+leg*4);
                    p.yaw(side*(.3F-.49F*leg+.14F*step));
                    float angle = 1.92F+.17F*Math.max(step,0);
                    p.roll(-side*angle);
                    p.box(HIP,0,4.5F,0,4,9,4);
                    p.joint(0,9,0);
                    p.roll(side*(angle-.42F));
                    p.box(LEG,0,6,0,3,12,3);
                    p.box(TOOTH,0,14,0,2,4,2);
                    p.end();
                    p.end();
                }
                float pinch = side==1 ? stroke : stroke*.36F;
                p.joint(side*11,10,-4);
                p.yaw(side*(-.45F+.27F*pinch-.11F*cast));
                p.pitch(-.1F-cast*.89F+pinch*.34F);
                p.box(HIP,0,0,-3,5,5,7);
                p.joint(0,0,-6);
                p.yaw(side*.64F);
                p.box(CLAW,0,1,-4.5F,7,4,10);
                p.box(TOOTH,0,.4F,-10.8F,4,2,3);
                p.joint(0,-1,-.6F);
                p.pitch(-.19F-.57F*cast+.18F*pinch);
                p.box(CLAW,0,-1.5F,-4.5F,6,3,9);
                p.box(TOOTH,0,-1,-10,3,2,2);
                p.end();
                p.end();
                p.end();
            }
        }
    }

    /** A four-armed iron foundry. The high hammers and low tongs move about different shoulder pivots. */
    private static final class Colossus extends DelveBossRenderer.Model {
        private static final MobCuboid.Skin CHEST = skin("forge_colossus/rivets","forge_colossus/bricks","forge_colossus/slab");
        private static final MobCuboid.Skin GRATE = skin("forge_colossus/vent","forge_colossus/iron","forge_colossus/iron");
        private static final MobCuboid.Skin OPEN = skin("forge_colossus/furnace","forge_colossus/iron","forge_colossus/iron");
        private static final MobCuboid.Skin HEAD = skin("forge_colossus/mask","forge_colossus/helmet","forge_colossus/slab");
        private static final MobCuboid.Skin IRON = skin("forge_colossus/iron");
        private static final MobCuboid.Skin HOT = skin("forge_colossus/core");
        private static final MobCuboid.Skin PLATE = skin("forge_colossus/buckle","forge_colossus/casing","forge_colossus/slab");
        private static final MobCuboid.Skin HAMMER = skin("forge_colossus/maul","forge_colossus/casing","forge_colossus/face");
        private static final MobCuboid.Skin EYE = skin("forge_colossus/eye");

        @Override void draw(Parts p) {
            p.box(CHEST,0,0,0,16,16,12);
            p.box(phase ? OPEN : GRATE,0,.8F,-7,10,12,2);
            p.box(PLATE,0,9,0,14,4,10);
            p.joint(0,-7.4F,-.6F);
            p.yaw(look*.7F);
            p.pitch(pitch*.46F);
            p.box(HEAD,0,-3.35F,0,8,7,8);
            p.box(IRON,0,-7.65F,0,12,2,9);
            for (int side=-1; side<=1; side+=2)
                p.box(EYE,side*1.8F,-3.7F,-4.3F,1,1,1);
            p.end();

            for (int side=-1; side<=1; side+=2) {
                p.joint(side*5.4F,-5,6.8F);
                p.roll(side*.21F);
                p.box(IRON,0,-6,0,4,14,4);
                p.box(PLATE,0,-13.5F,0,6,3,6);
                p.box(HOT,0,-15.5F,0,4,1,4);
                p.end();
                p.joint(side*4.8F,10,0);
                p.pitch(gait*side*.45F);
                p.box(IRON,0,4,0,6,8,7);
                p.box(PLATE,0,11,-1,9,6,11);
                p.end();
                p.joint(side*10.1F,-4.8F,2);
                p.roll(-side*(1.12F+.68F*cast));
                p.pitch(-.28F-stroke*.7F);
                p.box(PLATE,0,3,0,7,8,7);
                p.joint(0,6,0);
                // Roll the elbow back under the hammer before lifting. Otherwise the inward
                // rotation of the forearm buries the hammer head in the furnace at full reach.
                p.roll(side*cast*1.82F);
                p.pitch(-1.45F+.65F*stroke-1.05F*cast);
                p.box(IRON,0,3.5F,0,4,8,4);
                p.box(HAMMER,0,10.5F,0,8,7,11);
                p.box(HOT,0,10.5F,-6,6,5,1);
                p.end();
                p.end();
                p.joint(side*9,4.8F,-2);
                p.roll(-side*.32F);
                p.pitch(-.45F-gait*side*.25F-stroke*.8F);
                p.box(PLATE,0,3.5F,0,5,8,6);
                p.joint(0,7,0);
                p.pitch(-.9F-cast*.41F);
                p.box(IRON,0,3,0,4,6,4);
                for (int finger=-1; finger<=1; finger+=2) {
                    p.joint(finger*1.6F,5,0);
                    p.roll(finger*(.12F-cast*.31F));
                    p.box(HOT,0,2.5F,0,2,5,3);
                    p.end();
                }
                p.end();
                p.end();
            }
        }
    }

    /** Swept fins flex at the root and the outer veil. A travelling wave follows the taper of the tail. */
    private static final class Ray extends DelveBossRenderer.Model {
        private static final MobCuboid.Skin BODY = skin("veil_ray/lip","veil_ray/rib","veil_ray/belly","veil_ray/sky");
        private static final MobCuboid.Skin HEAD = skin("veil_ray/snout","veil_ray/gill","veil_ray/cheek","veil_ray/brow");
        private static final MobCuboid.Skin HORN = skin("veil_ray/tendril");
        private static final MobCuboid.Skin EYE = skin("veil_ray/eye");
        private static final MobCuboid.Skin WING = skin("veil_ray/rim","veil_ray/border","veil_ray/lining","veil_ray/orbit");
        private static final MobCuboid.Skin VEIL = skin("veil_ray/rim","veil_ray/border","veil_ray/lining","veil_ray/flare");
        private static final MobCuboid.Skin TIP = skin("veil_ray/fringe");
        private static final MobCuboid.Skin SPINE = skin("veil_ray/spine");
        private static final MobCuboid.Skin GEM = skin("veil_ray/lens");
        private static final MobCuboid.Skin NOVA = skin("veil_ray/nova");

        @Override void draw(Parts p) {
            p.joint(0,15,0);
            p.pitch(.05F*breath+.18F*stroke-.13F*cast);
            p.box(BODY,0,0,0,14,8,16);
            p.box(phase ? NOVA : GEM,0,-5,-1,6,2,6);
            p.joint(0,-.3F,-7.5F);
            p.yaw(look*.49F);
            p.pitch(pitch*.45F);
            p.box(HEAD,0,0,-2.5F,10,5,6);
            for (int side=-1; side<=1; side+=2) {
                p.box(EYE,side*3.15F,0,-5.8F,2,1,1);
                p.joint(side*4,1.45F,-4);
                p.yaw(-side*(.36F+cast*.34F));
                p.pitch(.25F-stroke*.38F);
                p.box(HORN,0,0,-4,2,2,8);
                p.end();
            }
            p.end();
            for (int side=-1; side<=1; side+=2) {
                float wave = time*.15F;
                p.joint(side*6.6F,0,-.4F);
                p.roll(side*(Mth.sin(wave)*.22F-.58F*cast));
                p.box(side<0 ? WING.mirrorX() : WING,side*5.9F,0,0,12,4,16);
                p.joint(side*11.6F,0,1.3F);
                p.roll(side*(Mth.sin(wave-.82F)*.29F-.24F*cast));
                p.box(side<0 ? VEIL.mirrorX() : VEIL,side*5,0,0,10,3,12);
                p.joint(side*9.7F,0,1.5F);
                p.roll(side*(Mth.sin(wave-1.48F)*.18F-.11F*cast));
                p.box(TIP,side*3.5F,0,0,7,2,8);
                p.box(HORN,side*5.6F,0,7,2,2,6);
                p.end();
                p.end();
                p.end();
            }
            p.joint(0,0,7.4F);
            for (int i=0;i<4;i++) {
                p.yaw(.18F*Mth.sin(time*.14F-i*.71F));
                p.pitch(-.13F*cast + .055F*Mth.cos(time*.14F-i*.71F));
                p.box(SPINE,0,0,3.5F,5-i,5-i,7);
                p.pose().translate(0,0,6.7F/16);
            }
            p.box(phase ? NOVA : GEM,0,0,1.7F,3,3,4);
            p.end();
            p.end();
        }
    }
}
