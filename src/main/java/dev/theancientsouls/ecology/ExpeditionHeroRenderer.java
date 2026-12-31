package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.abyss.heroes.ExpeditionHero;
import dev.theancientsouls.abyss.heroes.ExpeditionHeroes.Hero;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class ExpeditionHeroRenderer extends EntityRenderer<ExpeditionHero> {
    private record Part(MobCuboid.Skin skin,int w,int h,int d) {}
    private record Armor(Part tunic,Part sash,Part helm,Part shoulder,Part sleeve,Part gauntlet,Part leg,Part boot,Part cloak,Part hem,Part shaft) {}
    private static final Part IRO_TUNIC=new Part(MobCuboid.skin(
            "ironwall_general/tunic_front","ironwall_general/tunic_side","ironwall_general/tunic_top","ironwall_general/tunic_under"),12,14,7);
    private static final Part IRO_SASH=new Part(MobCuboid.skin(
            "ironwall_general/sash_front","ironwall_general/sash_side","ironwall_general/sash_top","ironwall_general/sash_under"),13,4,8);
    private static final Part IRO_HELM=new Part(MobCuboid.skin(
            "ironwall_general/helm_front","ironwall_general/helm_side","ironwall_general/helm_top","ironwall_general/helm_under"),10,10,10);
    private static final Part IRO_SHOULDER=new Part(MobCuboid.skin(
            "ironwall_general/shoulder_front","ironwall_general/shoulder_side","ironwall_general/shoulder_top","ironwall_general/shoulder_under"),7,6,9);
    private static final Part IRO_SLEEVE=new Part(MobCuboid.skin(
            "ironwall_general/sleeve_front","ironwall_general/sleeve_side","ironwall_general/sleeve_top","ironwall_general/sleeve_under"),5,10,6);
    private static final Part IRO_GAUNTLET=new Part(MobCuboid.skin(
            "ironwall_general/gauntlet_front","ironwall_general/gauntlet_side","ironwall_general/gauntlet_top","ironwall_general/gauntlet_under"),6,6,6);
    private static final Part IRO_LEG=new Part(MobCuboid.skin(
            "ironwall_general/leg_front","ironwall_general/leg_side","ironwall_general/leg_top","ironwall_general/leg_under"),5,12,6);
    private static final Part IRO_BOOT=new Part(MobCuboid.skin(
            "ironwall_general/boot_front","ironwall_general/boot_side","ironwall_general/boot_top","ironwall_general/boot_under"),6,6,8);
    private static final Part IRO_CLOAK=new Part(MobCuboid.skin(
            "ironwall_general/cloak_front","ironwall_general/cloak_side","ironwall_general/cloak_top","ironwall_general/cloak_under"),13,15,1);
    private static final Part IRO_HEM=new Part(MobCuboid.skin(
            "ironwall_general/hem_front","ironwall_general/hem_side","ironwall_general/hem_top","ironwall_general/hem_under"),13,9,1);
    private static final Part IRO_SHAFT=new Part(MobCuboid.skin(
            "ironwall_general/shaft_front","ironwall_general/shaft_side","ironwall_general/shaft_top","ironwall_general/shaft_under"),2,2,15);
    private static final Part IRO_VISOR=new Part(MobCuboid.skin(
            "ironwall_general/visor_front","ironwall_general/visor_side","ironwall_general/visor_top","ironwall_general/visor_under"),11,3,11);
    private static final Part IRO_CREST=new Part(MobCuboid.skin(
            "ironwall_general/crest_front","ironwall_general/crest_side","ironwall_general/crest_top","ironwall_general/crest_under"),3,5,10);
    private static final Part IRO_HAMMER=new Part(MobCuboid.skin(
            "ironwall_general/hammer_front","ironwall_general/hammer_side","ironwall_general/hammer_top","ironwall_general/hammer_under"),10,8,7);
    private static final Part IRO_WALL=new Part(MobCuboid.skin(
            "ironwall_general/wall_front","ironwall_general/wall_side","ironwall_general/wall_top","ironwall_general/wall_under"),14,16,2);
    private static final Part IRO_BOSS=new Part(MobCuboid.skin(
            "ironwall_general/boss_front","ironwall_general/boss_side","ironwall_general/boss_top","ironwall_general/boss_under"),6,6,2);
    private static final Part PAL_TUNIC=new Part(MobCuboid.skin(
            "pale_priest/tunic_front","pale_priest/tunic_side","pale_priest/tunic_top","pale_priest/tunic_under"),12,14,7);
    private static final Part PAL_SASH=new Part(MobCuboid.skin(
            "pale_priest/sash_front","pale_priest/sash_side","pale_priest/sash_top","pale_priest/sash_under"),13,4,8);
    private static final Part PAL_HELM=new Part(MobCuboid.skin(
            "pale_priest/helm_front","pale_priest/helm_side","pale_priest/helm_top","pale_priest/helm_under"),10,10,10);
    private static final Part PAL_SHOULDER=new Part(MobCuboid.skin(
            "pale_priest/shoulder_front","pale_priest/shoulder_side","pale_priest/shoulder_top","pale_priest/shoulder_under"),7,6,9);
    private static final Part PAL_SLEEVE=new Part(MobCuboid.skin(
            "pale_priest/sleeve_front","pale_priest/sleeve_side","pale_priest/sleeve_top","pale_priest/sleeve_under"),5,10,6);
    private static final Part PAL_GAUNTLET=new Part(MobCuboid.skin(
            "pale_priest/gauntlet_front","pale_priest/gauntlet_side","pale_priest/gauntlet_top","pale_priest/gauntlet_under"),6,6,6);
    private static final Part PAL_LEG=new Part(MobCuboid.skin(
            "pale_priest/leg_front","pale_priest/leg_side","pale_priest/leg_top","pale_priest/leg_under"),5,12,6);
    private static final Part PAL_BOOT=new Part(MobCuboid.skin(
            "pale_priest/boot_front","pale_priest/boot_side","pale_priest/boot_top","pale_priest/boot_under"),6,6,8);
    private static final Part PAL_CLOAK=new Part(MobCuboid.skin(
            "pale_priest/cloak_front","pale_priest/cloak_side","pale_priest/cloak_top","pale_priest/cloak_under"),13,15,1);
    private static final Part PAL_HEM=new Part(MobCuboid.skin(
            "pale_priest/hem_front","pale_priest/hem_side","pale_priest/hem_top","pale_priest/hem_under"),13,9,1);
    private static final Part PAL_SHAFT=new Part(MobCuboid.skin(
            "pale_priest/shaft_front","pale_priest/shaft_side","pale_priest/shaft_top","pale_priest/shaft_under"),2,2,15);
    private static final Part PAL_HOOD=new Part(MobCuboid.skin(
            "pale_priest/hood_front","pale_priest/hood_side","pale_priest/hood_top","pale_priest/hood_under"),12,6,12);
    private static final Part PAL_VEIL=new Part(MobCuboid.skin(
            "pale_priest/veil_front","pale_priest/veil_side","pale_priest/veil_top","pale_priest/veil_under"),9,6,1);
    private static final Part PAL_BELL=new Part(MobCuboid.skin(
            "pale_priest/bell_front","pale_priest/bell_side","pale_priest/bell_top","pale_priest/bell_under"),8,9,8);
    private static final Part PAL_RIM=new Part(MobCuboid.skin(
            "pale_priest/rim_front","pale_priest/rim_side","pale_priest/rim_top","pale_priest/rim_under"),10,3,10);
    private static final Part PAL_TONGUE=new Part(MobCuboid.skin(
            "pale_priest/tongue_front","pale_priest/tongue_side","pale_priest/tongue_top","pale_priest/tongue_under"),3,4,3);
    private static final Part SIE_TUNIC=new Part(MobCuboid.skin(
            "siegebreaker/tunic_front","siegebreaker/tunic_side","siegebreaker/tunic_top","siegebreaker/tunic_under"),12,14,7);
    private static final Part SIE_SASH=new Part(MobCuboid.skin(
            "siegebreaker/sash_front","siegebreaker/sash_side","siegebreaker/sash_top","siegebreaker/sash_under"),13,4,8);
    private static final Part SIE_HELM=new Part(MobCuboid.skin(
            "siegebreaker/helm_front","siegebreaker/helm_side","siegebreaker/helm_top","siegebreaker/helm_under"),10,10,10);
    private static final Part SIE_SHOULDER=new Part(MobCuboid.skin(
            "siegebreaker/shoulder_front","siegebreaker/shoulder_side","siegebreaker/shoulder_top","siegebreaker/shoulder_under"),7,6,9);
    private static final Part SIE_SLEEVE=new Part(MobCuboid.skin(
            "siegebreaker/sleeve_front","siegebreaker/sleeve_side","siegebreaker/sleeve_top","siegebreaker/sleeve_under"),5,10,6);
    private static final Part SIE_GAUNTLET=new Part(MobCuboid.skin(
            "siegebreaker/gauntlet_front","siegebreaker/gauntlet_side","siegebreaker/gauntlet_top","siegebreaker/gauntlet_under"),6,6,6);
    private static final Part SIE_LEG=new Part(MobCuboid.skin(
            "siegebreaker/leg_front","siegebreaker/leg_side","siegebreaker/leg_top","siegebreaker/leg_under"),5,12,6);
    private static final Part SIE_BOOT=new Part(MobCuboid.skin(
            "siegebreaker/boot_front","siegebreaker/boot_side","siegebreaker/boot_top","siegebreaker/boot_under"),6,6,8);
    private static final Part SIE_CLOAK=new Part(MobCuboid.skin(
            "siegebreaker/cloak_front","siegebreaker/cloak_side","siegebreaker/cloak_top","siegebreaker/cloak_under"),13,15,1);
    private static final Part SIE_HEM=new Part(MobCuboid.skin(
            "siegebreaker/hem_front","siegebreaker/hem_side","siegebreaker/hem_top","siegebreaker/hem_under"),13,9,1);
    private static final Part SIE_SHAFT=new Part(MobCuboid.skin(
            "siegebreaker/shaft_front","siegebreaker/shaft_side","siegebreaker/shaft_top","siegebreaker/shaft_under"),2,2,15);
    private static final Part SIE_HOOD=new Part(MobCuboid.skin(
            "siegebreaker/hood_front","siegebreaker/hood_side","siegebreaker/hood_top","siegebreaker/hood_under"),12,7,11);
    private static final Part SIE_MOUTH=new Part(MobCuboid.skin(
            "siegebreaker/mouth_front","siegebreaker/mouth_side","siegebreaker/mouth_top","siegebreaker/mouth_under"),9,5,3);
    private static final Part SIE_CLEAVER=new Part(MobCuboid.skin(
            "siegebreaker/cleaver_front","siegebreaker/cleaver_side","siegebreaker/cleaver_top","siegebreaker/cleaver_under"),3,10,13);
    private static final Part SIE_BLADE=new Part(MobCuboid.skin(
            "siegebreaker/blade_front","siegebreaker/blade_side","siegebreaker/blade_top","siegebreaker/blade_under"),3,8,15);
    private static final Part LAS_TUNIC=new Part(MobCuboid.skin(
            "last_monarch/tunic_front","last_monarch/tunic_side","last_monarch/tunic_top","last_monarch/tunic_under"),12,14,7);
    private static final Part LAS_SASH=new Part(MobCuboid.skin(
            "last_monarch/sash_front","last_monarch/sash_side","last_monarch/sash_top","last_monarch/sash_under"),13,4,8);
    private static final Part LAS_HELM=new Part(MobCuboid.skin(
            "last_monarch/helm_front","last_monarch/helm_side","last_monarch/helm_top","last_monarch/helm_under"),10,10,10);
    private static final Part LAS_SHOULDER=new Part(MobCuboid.skin(
            "last_monarch/shoulder_front","last_monarch/shoulder_side","last_monarch/shoulder_top","last_monarch/shoulder_under"),7,6,9);
    private static final Part LAS_SLEEVE=new Part(MobCuboid.skin(
            "last_monarch/sleeve_front","last_monarch/sleeve_side","last_monarch/sleeve_top","last_monarch/sleeve_under"),5,10,6);
    private static final Part LAS_GAUNTLET=new Part(MobCuboid.skin(
            "last_monarch/gauntlet_front","last_monarch/gauntlet_side","last_monarch/gauntlet_top","last_monarch/gauntlet_under"),6,6,6);
    private static final Part LAS_LEG=new Part(MobCuboid.skin(
            "last_monarch/leg_front","last_monarch/leg_side","last_monarch/leg_top","last_monarch/leg_under"),5,12,6);
    private static final Part LAS_BOOT=new Part(MobCuboid.skin(
            "last_monarch/boot_front","last_monarch/boot_side","last_monarch/boot_top","last_monarch/boot_under"),6,6,8);
    private static final Part LAS_CLOAK=new Part(MobCuboid.skin(
            "last_monarch/cloak_front","last_monarch/cloak_side","last_monarch/cloak_top","last_monarch/cloak_under"),13,15,1);
    private static final Part LAS_HEM=new Part(MobCuboid.skin(
            "last_monarch/hem_front","last_monarch/hem_side","last_monarch/hem_top","last_monarch/hem_under"),13,9,1);
    private static final Part LAS_SHAFT=new Part(MobCuboid.skin(
            "last_monarch/shaft_front","last_monarch/shaft_side","last_monarch/shaft_top","last_monarch/shaft_under"),2,2,15);
    private static final Part LAS_CROWN=new Part(MobCuboid.skin(
            "last_monarch/crown_front","last_monarch/crown_side","last_monarch/crown_top","last_monarch/crown_under"),12,3,12);
    private static final Part LAS_POINT=new Part(MobCuboid.skin(
            "last_monarch/point_front","last_monarch/point_side","last_monarch/point_top","last_monarch/point_under"),2,6,2);
    private static final Part LAS_SWORD=new Part(MobCuboid.skin(
            "last_monarch/sword_front","last_monarch/sword_side","last_monarch/sword_top","last_monarch/sword_under"),2,4,16);
    private static final Part LAS_GUARD=new Part(MobCuboid.skin(
            "last_monarch/guard_front","last_monarch/guard_side","last_monarch/guard_top","last_monarch/guard_under"),2,11,2);
    private static final Part LAS_ORB=new Part(MobCuboid.skin(
            "last_monarch/orb_front","last_monarch/orb_side","last_monarch/orb_top","last_monarch/orb_under"),7,7,7);
    private static final Part OAT_TUNIC=new Part(MobCuboid.skin(
            "oathbound_knight/tunic_front","oathbound_knight/tunic_side","oathbound_knight/tunic_top","oathbound_knight/tunic_under"),12,14,7);
    private static final Part OAT_SASH=new Part(MobCuboid.skin(
            "oathbound_knight/sash_front","oathbound_knight/sash_side","oathbound_knight/sash_top","oathbound_knight/sash_under"),13,4,8);
    private static final Part OAT_HELM=new Part(MobCuboid.skin(
            "oathbound_knight/helm_front","oathbound_knight/helm_side","oathbound_knight/helm_top","oathbound_knight/helm_under"),10,10,10);
    private static final Part OAT_SHOULDER=new Part(MobCuboid.skin(
            "oathbound_knight/shoulder_front","oathbound_knight/shoulder_side","oathbound_knight/shoulder_top","oathbound_knight/shoulder_under"),7,6,9);
    private static final Part OAT_SLEEVE=new Part(MobCuboid.skin(
            "oathbound_knight/sleeve_front","oathbound_knight/sleeve_side","oathbound_knight/sleeve_top","oathbound_knight/sleeve_under"),5,10,6);
    private static final Part OAT_GAUNTLET=new Part(MobCuboid.skin(
            "oathbound_knight/gauntlet_front","oathbound_knight/gauntlet_side","oathbound_knight/gauntlet_top","oathbound_knight/gauntlet_under"),6,6,6);
    private static final Part OAT_LEG=new Part(MobCuboid.skin(
            "oathbound_knight/leg_front","oathbound_knight/leg_side","oathbound_knight/leg_top","oathbound_knight/leg_under"),5,12,6);
    private static final Part OAT_BOOT=new Part(MobCuboid.skin(
            "oathbound_knight/boot_front","oathbound_knight/boot_side","oathbound_knight/boot_top","oathbound_knight/boot_under"),6,6,8);
    private static final Part OAT_CLOAK=new Part(MobCuboid.skin(
            "oathbound_knight/cloak_front","oathbound_knight/cloak_side","oathbound_knight/cloak_top","oathbound_knight/cloak_under"),13,15,1);
    private static final Part OAT_HEM=new Part(MobCuboid.skin(
            "oathbound_knight/hem_front","oathbound_knight/hem_side","oathbound_knight/hem_top","oathbound_knight/hem_under"),13,9,1);
    private static final Part OAT_SHAFT=new Part(MobCuboid.skin(
            "oathbound_knight/shaft_front","oathbound_knight/shaft_side","oathbound_knight/shaft_top","oathbound_knight/shaft_under"),2,2,15);
    private static final Part OAT_VISOR=new Part(MobCuboid.skin(
            "oathbound_knight/visor_front","oathbound_knight/visor_side","oathbound_knight/visor_top","oathbound_knight/visor_under"),11,3,11);
    private static final Part OAT_HORN=new Part(MobCuboid.skin(
            "oathbound_knight/horn_front","oathbound_knight/horn_side","oathbound_knight/horn_top","oathbound_knight/horn_under"),2,7,3);
    private static final Part OAT_SABRE=new Part(MobCuboid.skin(
            "oathbound_knight/sabre_front","oathbound_knight/sabre_side","oathbound_knight/sabre_top","oathbound_knight/sabre_under"),2,3,16);
    private static final Part OAT_SHIELD=new Part(MobCuboid.skin(
            "oathbound_knight/shield_front","oathbound_knight/shield_side","oathbound_knight/shield_top","oathbound_knight/shield_under"),11,15,2);
    private static final Part OAT_TIP=new Part(MobCuboid.skin(
            "oathbound_knight/tip_front","oathbound_knight/tip_side","oathbound_knight/tip_top","oathbound_knight/tip_under"),7,4,2);
    private static final Part STA_TUNIC=new Part(MobCuboid.skin(
            "star_chaser/tunic_front","star_chaser/tunic_side","star_chaser/tunic_top","star_chaser/tunic_under"),12,14,7);
    private static final Part STA_SASH=new Part(MobCuboid.skin(
            "star_chaser/sash_front","star_chaser/sash_side","star_chaser/sash_top","star_chaser/sash_under"),13,4,8);
    private static final Part STA_HELM=new Part(MobCuboid.skin(
            "star_chaser/helm_front","star_chaser/helm_side","star_chaser/helm_top","star_chaser/helm_under"),10,10,10);
    private static final Part STA_SHOULDER=new Part(MobCuboid.skin(
            "star_chaser/shoulder_front","star_chaser/shoulder_side","star_chaser/shoulder_top","star_chaser/shoulder_under"),7,6,9);
    private static final Part STA_SLEEVE=new Part(MobCuboid.skin(
            "star_chaser/sleeve_front","star_chaser/sleeve_side","star_chaser/sleeve_top","star_chaser/sleeve_under"),5,10,6);
    private static final Part STA_GAUNTLET=new Part(MobCuboid.skin(
            "star_chaser/gauntlet_front","star_chaser/gauntlet_side","star_chaser/gauntlet_top","star_chaser/gauntlet_under"),6,6,6);
    private static final Part STA_LEG=new Part(MobCuboid.skin(
            "star_chaser/leg_front","star_chaser/leg_side","star_chaser/leg_top","star_chaser/leg_under"),5,12,6);
    private static final Part STA_BOOT=new Part(MobCuboid.skin(
            "star_chaser/boot_front","star_chaser/boot_side","star_chaser/boot_top","star_chaser/boot_under"),6,6,8);
    private static final Part STA_CLOAK=new Part(MobCuboid.skin(
            "star_chaser/cloak_front","star_chaser/cloak_side","star_chaser/cloak_top","star_chaser/cloak_under"),13,15,1);
    private static final Part STA_HEM=new Part(MobCuboid.skin(
            "star_chaser/hem_front","star_chaser/hem_side","star_chaser/hem_top","star_chaser/hem_under"),13,9,1);
    private static final Part STA_SHAFT=new Part(MobCuboid.skin(
            "star_chaser/shaft_front","star_chaser/shaft_side","star_chaser/shaft_top","star_chaser/shaft_under"),2,2,15);
    private static final Part STA_HOOD=new Part(MobCuboid.skin(
            "star_chaser/hood_front","star_chaser/hood_side","star_chaser/hood_top","star_chaser/hood_under"),11,6,11);
    private static final Part STA_STAR=new Part(MobCuboid.skin(
            "star_chaser/star_front","star_chaser/star_side","star_chaser/star_top","star_chaser/star_under"),3,3,2);
    private static final Part STA_LIMB=new Part(MobCuboid.skin(
            "star_chaser/limb_front","star_chaser/limb_side","star_chaser/limb_top","star_chaser/limb_under"),2,15,3);
    private static final Part STA_STRING=new Part(MobCuboid.skin(
            "star_chaser/string_front","star_chaser/string_side","star_chaser/string_top","star_chaser/string_under"),1,14,1);
    private static final Part STA_SHAFT_TIP=new Part(MobCuboid.skin(
            "star_chaser/shaft_tip_front","star_chaser/shaft_tip_side","star_chaser/shaft_tip_top","star_chaser/shaft_tip_under"),2,2,6);
    private static final Part FAC_TUNIC=new Part(MobCuboid.skin(
            "faceless_hero/tunic_front","faceless_hero/tunic_side","faceless_hero/tunic_top","faceless_hero/tunic_under"),12,14,7);
    private static final Part FAC_SASH=new Part(MobCuboid.skin(
            "faceless_hero/sash_front","faceless_hero/sash_side","faceless_hero/sash_top","faceless_hero/sash_under"),13,4,8);
    private static final Part FAC_HELM=new Part(MobCuboid.skin(
            "faceless_hero/helm_front","faceless_hero/helm_side","faceless_hero/helm_top","faceless_hero/helm_under"),10,10,10);
    private static final Part FAC_SHOULDER=new Part(MobCuboid.skin(
            "faceless_hero/shoulder_front","faceless_hero/shoulder_side","faceless_hero/shoulder_top","faceless_hero/shoulder_under"),7,6,9);
    private static final Part FAC_SLEEVE=new Part(MobCuboid.skin(
            "faceless_hero/sleeve_front","faceless_hero/sleeve_side","faceless_hero/sleeve_top","faceless_hero/sleeve_under"),5,10,6);
    private static final Part FAC_GAUNTLET=new Part(MobCuboid.skin(
            "faceless_hero/gauntlet_front","faceless_hero/gauntlet_side","faceless_hero/gauntlet_top","faceless_hero/gauntlet_under"),6,6,6);
    private static final Part FAC_LEG=new Part(MobCuboid.skin(
            "faceless_hero/leg_front","faceless_hero/leg_side","faceless_hero/leg_top","faceless_hero/leg_under"),5,12,6);
    private static final Part FAC_BOOT=new Part(MobCuboid.skin(
            "faceless_hero/boot_front","faceless_hero/boot_side","faceless_hero/boot_top","faceless_hero/boot_under"),6,6,8);
    private static final Part FAC_CLOAK=new Part(MobCuboid.skin(
            "faceless_hero/cloak_front","faceless_hero/cloak_side","faceless_hero/cloak_top","faceless_hero/cloak_under"),13,15,1);
    private static final Part FAC_HEM=new Part(MobCuboid.skin(
            "faceless_hero/hem_front","faceless_hero/hem_side","faceless_hero/hem_top","faceless_hero/hem_under"),13,9,1);
    private static final Part FAC_SHAFT=new Part(MobCuboid.skin(
            "faceless_hero/shaft_front","faceless_hero/shaft_side","faceless_hero/shaft_top","faceless_hero/shaft_under"),2,2,15);
    private static final Part FAC_MASK=new Part(MobCuboid.skin(
            "faceless_hero/mask_front","faceless_hero/mask_side","faceless_hero/mask_top","faceless_hero/mask_under"),9,9,2);
    private static final Part FAC_CREST=new Part(MobCuboid.skin(
            "faceless_hero/crest_front","faceless_hero/crest_side","faceless_hero/crest_top","faceless_hero/crest_under"),2,6,5);
    private static final Part FAC_SICKLE=new Part(MobCuboid.skin(
            "faceless_hero/sickle_front","faceless_hero/sickle_side","faceless_hero/sickle_top","faceless_hero/sickle_under"),2,9,6);
    private static final Part FAC_HOOK=new Part(MobCuboid.skin(
            "faceless_hero/hook_front","faceless_hero/hook_side","faceless_hero/hook_top","faceless_hero/hook_under"),2,2,7);
    private static final Part GRA_TUNIC=new Part(MobCuboid.skin(
            "grave_keeper/tunic_front","grave_keeper/tunic_side","grave_keeper/tunic_top","grave_keeper/tunic_under"),12,14,7);
    private static final Part GRA_SASH=new Part(MobCuboid.skin(
            "grave_keeper/sash_front","grave_keeper/sash_side","grave_keeper/sash_top","grave_keeper/sash_under"),13,4,8);
    private static final Part GRA_HELM=new Part(MobCuboid.skin(
            "grave_keeper/helm_front","grave_keeper/helm_side","grave_keeper/helm_top","grave_keeper/helm_under"),10,10,10);
    private static final Part GRA_SHOULDER=new Part(MobCuboid.skin(
            "grave_keeper/shoulder_front","grave_keeper/shoulder_side","grave_keeper/shoulder_top","grave_keeper/shoulder_under"),7,6,9);
    private static final Part GRA_SLEEVE=new Part(MobCuboid.skin(
            "grave_keeper/sleeve_front","grave_keeper/sleeve_side","grave_keeper/sleeve_top","grave_keeper/sleeve_under"),5,10,6);
    private static final Part GRA_GAUNTLET=new Part(MobCuboid.skin(
            "grave_keeper/gauntlet_front","grave_keeper/gauntlet_side","grave_keeper/gauntlet_top","grave_keeper/gauntlet_under"),6,6,6);
    private static final Part GRA_LEG=new Part(MobCuboid.skin(
            "grave_keeper/leg_front","grave_keeper/leg_side","grave_keeper/leg_top","grave_keeper/leg_under"),5,12,6);
    private static final Part GRA_BOOT=new Part(MobCuboid.skin(
            "grave_keeper/boot_front","grave_keeper/boot_side","grave_keeper/boot_top","grave_keeper/boot_under"),6,6,8);
    private static final Part GRA_CLOAK=new Part(MobCuboid.skin(
            "grave_keeper/cloak_front","grave_keeper/cloak_side","grave_keeper/cloak_top","grave_keeper/cloak_under"),13,15,1);
    private static final Part GRA_HEM=new Part(MobCuboid.skin(
            "grave_keeper/hem_front","grave_keeper/hem_side","grave_keeper/hem_top","grave_keeper/hem_under"),13,9,1);
    private static final Part GRA_SHAFT=new Part(MobCuboid.skin(
            "grave_keeper/shaft_front","grave_keeper/shaft_side","grave_keeper/shaft_top","grave_keeper/shaft_under"),2,2,15);
    private static final Part GRA_COWL=new Part(MobCuboid.skin(
            "grave_keeper/cowl_front","grave_keeper/cowl_side","grave_keeper/cowl_top","grave_keeper/cowl_under"),12,8,12);
    private static final Part GRA_SKULL=new Part(MobCuboid.skin(
            "grave_keeper/skull_front","grave_keeper/skull_side","grave_keeper/skull_top","grave_keeper/skull_under"),8,7,3);
    private static final Part GRA_LANTERN=new Part(MobCuboid.skin(
            "grave_keeper/lantern_front","grave_keeper/lantern_side","grave_keeper/lantern_top","grave_keeper/lantern_under"),7,9,7);
    private static final Part GRA_CAP=new Part(MobCuboid.skin(
            "grave_keeper/cap_front","grave_keeper/cap_side","grave_keeper/cap_top","grave_keeper/cap_under"),8,2,8);
    private static final Part GRA_SPADE=new Part(MobCuboid.skin(
            "grave_keeper/spade_front","grave_keeper/spade_side","grave_keeper/spade_top","grave_keeper/spade_under"),2,6,8);

    private static final Armor[] ARMOR={
            new Armor(IRO_TUNIC,IRO_SASH,IRO_HELM,IRO_SHOULDER,IRO_SLEEVE,IRO_GAUNTLET,IRO_LEG,IRO_BOOT,IRO_CLOAK,IRO_HEM,IRO_SHAFT),
            new Armor(PAL_TUNIC,PAL_SASH,PAL_HELM,PAL_SHOULDER,PAL_SLEEVE,PAL_GAUNTLET,PAL_LEG,PAL_BOOT,PAL_CLOAK,PAL_HEM,PAL_SHAFT),
            new Armor(SIE_TUNIC,SIE_SASH,SIE_HELM,SIE_SHOULDER,SIE_SLEEVE,SIE_GAUNTLET,SIE_LEG,SIE_BOOT,SIE_CLOAK,SIE_HEM,SIE_SHAFT),
            new Armor(LAS_TUNIC,LAS_SASH,LAS_HELM,LAS_SHOULDER,LAS_SLEEVE,LAS_GAUNTLET,LAS_LEG,LAS_BOOT,LAS_CLOAK,LAS_HEM,LAS_SHAFT),
            new Armor(OAT_TUNIC,OAT_SASH,OAT_HELM,OAT_SHOULDER,OAT_SLEEVE,OAT_GAUNTLET,OAT_LEG,OAT_BOOT,OAT_CLOAK,OAT_HEM,OAT_SHAFT),
            new Armor(STA_TUNIC,STA_SASH,STA_HELM,STA_SHOULDER,STA_SLEEVE,STA_GAUNTLET,STA_LEG,STA_BOOT,STA_CLOAK,STA_HEM,STA_SHAFT),
            new Armor(FAC_TUNIC,FAC_SASH,FAC_HELM,FAC_SHOULDER,FAC_SLEEVE,FAC_GAUNTLET,FAC_LEG,FAC_BOOT,FAC_CLOAK,FAC_HEM,FAC_SHAFT),
            new Armor(GRA_TUNIC,GRA_SASH,GRA_HELM,GRA_SHOULDER,GRA_SLEEVE,GRA_GAUNTLET,GRA_LEG,GRA_BOOT,GRA_CLOAK,GRA_HEM,GRA_SHAFT)
    };
    private final BlockModelShaper blocks;
    private PoseStack pose;
    private MobCuboid model;
    private float time,swing,raise,step,breath;
    private Hero kind;
    private boolean injured;

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e) {
        for (var hero:Hero.values()) e.registerEntityRenderer(hero.type(),ExpeditionHeroRenderer::new);
    }
    private ExpeditionHeroRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        blocks=ctx.getBlockRenderDispatcher().getBlockModelShaper();
    }
    @Override public ResourceLocation getTextureLocation(ExpeditionHero mob) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(ExpeditionHero mob,float yaw,float tick,PoseStack pose,MultiBufferSource buffers,int light) {
        super.render(mob,yaw,tick,pose,buffers,light);
        if (mob.isInvisible()) return;
        this.pose=pose;
        model=new MobCuboid(pose,buffers,blocks,light,LivingEntityRenderer.getOverlayCoords(mob,0));
        time=(mob.tickCount+tick)*.15f;
        breath=Mth.sin(time)*.06f;
        int stance=mob.stance();
        raise=stance==1 || stance==2?1:0;
        swing=stance>=3?1:0;
        step=Mth.sin(mob.walkAnimation.position(tick)*.67f)*mob.walkAnimation.speed(tick)*.73f;
        kind=mob.hero();
        injured=mob.injured();
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(tick,mob.yBodyRotO,mob.yBodyRot)));
        if(mob.deathTime>0) pose.mulPose(Axis.ZP.rotation(Math.min(1.45f,mob.deathTime*.1f)));
        armor(ARMOR[kind.ordinal()],Mth.clamp(mob.getXRot(),-26,26)*Mth.DEG_TO_RAD);
        pose.popPose();
        this.pose=null;
        model=null;
    }
    private void p(Part part,float x,float y,float z) {
        model.part(part.skin,x,y,z,part.w,part.h,part.d);
    }
    private void joint(float x,float y,float z,float pitch,float yaw,float roll) {
        pose.pushPose();
        pose.translate(x/16f,y/16f,z/16f);
        if(yaw!=0)pose.mulPose(Axis.YP.rotation(yaw));
        if(pitch!=0)pose.mulPose(Axis.XP.rotation(pitch));
        if(roll!=0)pose.mulPose(Axis.ZP.rotation(roll));
    }
    private void end() { pose.popPose(); }
    private void armor(Armor a,float pitch) {
        for(int side=-1;side<=1;side+=2) {
            joint(side*3.12f,17,0,step*side,0,0);
            p(a.leg,0,-5,0);
            p(a.boot,0,-14,1);
            end();
        }
        joint(0,16,0,.14f*swing+breath*.35f,.12f*raise-.21f*swing,0);
        p(a.tunic,0,9,0);
        p(a.sash,0,1,0);
        joint(0,15,-3.7f,-.22f+breath,0,0);
        p(a.cloak,0,-7,0);
        joint(0,-14,0,-.21f+breath,0,0);
        p(a.hem,0,-4,0);
        end();end();
        joint(0,20,0,pitch+breath,0,0);
        p(a.helm,0,0,0);
        headgear();
        end();
        for(int s=-1;s<=1;s+=2) {
            boolean off=s<0;
            float lift=off?.26f+raise*1.02f+swing*.91f:.28f+raise*1.98f+swing*1.2f;
            if (kind==Hero.STAR) lift=off?1.52f:.4f+raise*1.12f;
            joint(s*8.45f,13,0,-lift-step*.36f*s,s*.06f,s*(.12f+raise*.12f));
            p(a.shoulder,0,0,0);
            p(a.sleeve,0,-6,0);
            p(a.gauntlet,0,-13.8f,0);
            joint(0,-14,0,lift*.63f-.32f,0,0);
            weapon(a,s);
            end();end();
        }
        end();
    }
    private void headgear() {
        switch(kind) {
            case GENERAL -> {p(IRO_VISOR,0,1,0);p(IRO_CREST,0,6,.2f);}
            case PRIEST -> {p(PAL_HOOD,0,3,-.7f);p(PAL_VEIL,0,-2.7f,5.3f);}
            case BREAKER -> {p(SIE_HOOD,0,4,-.75f);p(SIE_MOUTH,0,-2.8f,5);}
            case KING -> {
                p(LAS_CROWN,0,4,0);
                // Let each point project slightly past the crown's front plane.
                for(int s=-1;s<=1;s++) p(LAS_POINT,4*s,7.8f-Math.abs(s),5.125f);
            }
            case KNIGHT -> {
                p(OAT_VISOR,0,1,0);
                for(int s=-1;s<=1;s+=2) {
                    joint(s*4,4,0,-.63f,0,s*-.48f);
                    p(OAT_HORN,0,3,0);
                    end();
                }
            }
            case STAR -> {p(STA_HOOD,0,3.8f,-.6f);p(STA_STAR,0,4,5.4f);}
            case MASK -> {p(FAC_MASK,0,0,5.6f);p(FAC_CREST,0,7,0);}
            case KEEPER -> {p(GRA_COWL,0,2.3f,-.35f);p(GRA_SKULL,0,-1,5.4f);}
        }
        if (kind!=Hero.MASK || injured) {
            float z=switch(kind) {
                case GENERAL,KNIGHT->5.7f;
                case KEEPER,MASK->7;
                default->5.3f;
            };
            for(int s=-1;s<=1;s+=2) model.part(injured?Blocks.REDSTONE_BLOCK:Blocks.SEA_LANTERN,s*2,1,z,1,1,1);
        }
    }
    private void weapon(Armor a,int side) {
        if(side>0) {
            p(a.shaft,0,0,3.5f);
            switch(kind) {
                case GENERAL -> p(IRO_HAMMER,0,0,10);
                case PRIEST -> {
                    joint(0,0,10,breath*4+raise*.4f,0,0);
                    p(PAL_BELL,0,-3,0);p(PAL_RIM,0,-8.5f,0);p(PAL_TONGUE,0,-11,0);
                    end();
                }
                case BREAKER -> {p(SIE_CLEAVER,0,4,10);p(SIE_BLADE,0,-5,10);}
                case KING -> {p(LAS_SWORD,0,0,16);p(LAS_GUARD,0,0,7);}
                case KNIGHT -> p(OAT_SABRE,0,0,17);
                case STAR -> p(STA_SHAFT_TIP,0,0,14);
                case MASK -> {p(FAC_SICKLE,0,-3,10);p(FAC_HOOK,0,-7,4);}
                case KEEPER -> p(GRA_SPADE,0,0,13);
            }
        } else switch(kind) {
            case GENERAL -> {p(IRO_WALL,-.5f,2,4);p(IRO_BOSS,-.5f,2,5.5f);}
            case KNIGHT -> {p(OAT_SHIELD,-1,2,4);p(OAT_TIP,-1,-7,4.2f);}
            case KING -> p(LAS_ORB,0,0,6+breath*5);
            case STAR -> {
                for(int sign=-1;sign<=1;sign+=2) {
                    joint(0,0,3,sign*-.32f,0,0);
                    p(STA_LIMB,0,sign*7,0);
                    end();
                    joint(0,0,-2.5f-raise*5,sign*(.07f+raise*.35f),0,0);
                    p(STA_STRING,0,sign*7,0);
                    end();
                }
            }
            case MASK -> {p(a.shaft,0,0,3);p(FAC_SICKLE,0,3,10);p(FAC_HOOK,0,7,4);}
            case KEEPER -> {
                p(GRA_LANTERN,0,-4,4);
                p(GRA_CAP,0,-9,4);
                p(GRA_CAP,0,1,4);
            }
            default -> {}
        }
    }
}
