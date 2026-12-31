package dev.theancientsouls.check;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.model.HumanoidModel.ArmPose;
import net.minecraft.client.model.SkeletonModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.armortrim.*;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.neoforged.fml.ModList;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Test-only item and equipment renders driven by the installed release jar. */
final class KitShots extends Screen {
    private static final String[] METALS = {"copper","bronze","steel","frost_iron","ember_steel"};
    private static final String[] NAMES = {"铜","青铜","钢","霜铁","赤炎钢"};
    private static final String[] PARTS = {"helmet","chestplate","leggings","boots"};
    private static final String[] FILES = {"kit_armor","kit_reverse","kit_trim","kit_bow","kit_crossbow"};
    private static int scene, ticks;
    private static CompletableFuture<Void> saved;
    private static boolean viewerChecked;

    static boolean run(Minecraft mc) {
        if (scene == FILES.length) return KitRange.tick(mc);
        if (!viewerChecked && ModList.get().isLoaded("jei")) {
            viewerChecked = JeiCheck.tick(mc);
            return false;
        }
        if (saved != null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved = null;
            if (++scene == FILES.length) {
                mc.setScreen(null);
                return false;
            }
            ticks = 25;
        }
        if (ticks == 0 && mc.screen != null) return false;
        if (ticks == 10) {
            mc.getWindow().setWindowed(1440, 810);
            mc.options.guiScale().set(3);
            mc.resizeDisplay();
            mc.getToasts().clear();
        }
        if (ticks == 25) mc.setScreen(new KitShots(mc));
        if (++ticks < 39) return false;
        expect(mc.screen instanceof KitShots, "lost kit proof");
        var job = new CompletableFuture<Void>();
        saved = job;
        String file = FILES[scene];
        Screenshot.grab(mc.gameDirectory, file + ".png", mc.getMainRenderTarget(), msg -> {
            if (msg.getContents() instanceof TranslatableContents t && t.getKey().equals("screenshot.success")) {
                System.out.println("TAS_CHECK_KIT_OK " + file);
                job.complete(null);
            } else job.completeExceptionally(new IllegalStateException(msg.getString()));
        });
        return false;
    }

    private static final class Sample extends ArmorStand {
        private final int useTicks;
        Sample(Minecraft mc, int useTicks) {
            super(mc.level, 0, 0, 0);
            this.useTicks = useTicks;
            setShowArms(true);
            setNoBasePlate(true);
        }
        @Override public boolean isUsingItem() { return useTicks >= 0; }
        @Override public InteractionHand getUsedItemHand() { return InteractionHand.MAIN_HAND; }
        @Override public ItemStack getUseItem() { return isUsingItem() ? getMainHandItem() : ItemStack.EMPTY; }
        @Override public int getUseItemRemainingTicks() { return isUsingItem() ? getUseItem().getUseDuration(this) - useTicks : 0; }
    }

    private final List<Sample> mannequins = new ArrayList<>();
    private final List<List<Sample>> weapons = new ArrayList<>();
    private final List<List<ItemStack>> icons = new ArrayList<>();

    private static ItemStack assemble(ItemStack core) {
        var gear = Equipment.assemble(core, new ItemStack(Items.STICK), new ItemStack(Items.STRING));
        expect(!gear.isEmpty() && !Equipment.broken(gear), "assembly failed " + core);
        return gear;
    }

    private static void checkPose(Minecraft mc) {
        var model = new SkeletonModel<Skeleton>(mc.getEntityModels().bakeLayer(ModelLayers.SKELETON));
        Skeleton mob = EntityType.SKELETON.create(mc.level);
        var bow = assemble(Fittings.core("frost_iron_bow"));
        for (var main : List.of(true,false)) for (var left : List.of(true,false)) {
            mob.setLeftHanded(left);
            mob.setAggressive(true);
            mob.setItemInHand(InteractionHand.MAIN_HAND,main ? bow : ItemStack.EMPTY);
            mob.setItemInHand(InteractionHand.OFF_HAND,main ? ItemStack.EMPTY : bow);
            model.prepareMobModel(mob,0,0,0);
            model.setupAnim(mob,0,0,0,0,0);
            var side = main ? mob.getMainArm() : mob.getMainArm().getOpposite();
            expect((side==HumanoidArm.RIGHT ? model.rightArmPose : model.leftArmPose)==ArmPose.BOW_AND_ARROW,
                "incorrect skeleton arm");
            expect(Math.abs(model.rightArm.yRot-model.leftArm.yRot)>.2F,"melee pose overwrote bow");
            mob.setAggressive(false);
            model.prepareMobModel(mob,0,0,0);
            expect(model.rightArmPose==ArmPose.EMPTY && model.leftArmPose==ArmPose.EMPTY,"idle bow pose");
        }
        System.out.println("TAS_CHECK_KIT_POSE_OK skeleton left/right main/offhand idle/draw");
    }

    private KitShots(Minecraft mc) {
        super(Component.empty());
        if (scene == 0) checkPose(mc);
        if (scene < 3) {
            var access = mc.level.registryAccess();
            for (String metal : METALS) {
                for (int layer : List.of(1,2)) expect(mc.getResourceManager().getResource(
                    ResourceLocation.fromNamespaceAndPath("the_ancient_souls","textures/models/armor/"+metal+"_layer_"+layer+".png"))
                    .isPresent(), "missing armor layer " + metal);
                var model = new Sample(mc,-1);
                model.yBodyRotO = model.yBodyRot = scene == 1 ? 24 : 158;
                model.yHeadRotO = model.yHeadRot = model.yBodyRot;
                var column = new ArrayList<ItemStack>();
                for (String part : PARTS) {
                    var core = Fittings.core(metal+"_"+part);
                    var gear = assemble(core);
                    if (scene == 2) gear.set(DataComponents.TRIM, new ArmorTrim(
                        access.registryOrThrow(Registries.TRIM_MATERIAL).getHolderOrThrow(TrimMaterials.GOLD),
                        access.registryOrThrow(Registries.TRIM_PATTERN).getHolderOrThrow(TrimPatterns.SENTRY), true));
                    model.setItemSlot(((ArmorItem)gear.getItem()).getEquipmentSlot(), gear);
                    column.add(core);
                    column.add(gear);
                    sprite(mc, model, core);
                    sprite(mc, model, gear);
                }
                mannequins.add(model);
                icons.add(column);
            }
        } else {
            boolean cross = scene == 4;
            for (String prefix : List.of("", "steel_", "frost_iron_", "ember_steel_")) {
                var core = Fittings.core(prefix + (cross ? "crossbow" : "bow"));
                var row = new ArrayList<Sample>();
                var models = new HashSet<ResourceLocation>();
                int end = cross ? 7 : 5;
                for (int stage = 0; stage < end; stage++) {
                    int used = switch (stage) { case 2 -> 4; case 3 -> cross ? 18 : 15; case 4 -> cross ? 25 : 20; default -> -1; };
                    var hand = new Sample(mc, used);
                    var stack = stage == 0 ? core : assemble(core);
                    if (stage >= 5) stack.set(DataComponents.CHARGED_PROJECTILES,
                        ChargedProjectiles.of(new ItemStack(stage == 5 ? Items.ARROW : Items.FIREWORK_ROCKET)));
                    hand.setItemSlot(EquipmentSlot.MAINHAND, stack);
                    var texture = sprite(mc, hand, stack);
                    expect(models.add(texture), "duplicate sprite " + texture + " stage=" + stage + " " + prefix);
                    row.add(hand);
                }
                weapons.add(row);
            }
        }
    }

    private static ResourceLocation sprite(Minecraft mc, Sample actor, ItemStack stack) {
        var model = mc.getItemRenderer().getModel(stack, mc.level, actor, 0);
        var id = model.getParticleIcon().contents().name();
        expect(model != mc.getModelManager().getMissingModel() && id.getNamespace().equals("the_ancient_souls")
            && !stack.getHoverName().getString().startsWith("item.the_ancient_souls."), "invalid model or name " + stack + " " + id);
        return id;
    }
    @Override public boolean isPauseScreen() { return false; }

    @Override public void render(GuiGraphics g, int mx, int my, float tick) {
        int left = (width - 460) / 2, y = (height - 251) / 2;
        g.fill(0,0,width,height,0xff181c20);
        g.drawString(font,List.of("甲片与成品  /  正面", "甲片与成品  /  背面", "哨兵纹饰  /  金锭", "弓  /  拉弦", "弩  /  装填与弹药").get(scene),
            left+3,y+3,0xffd385,false);
        g.drawString(font,"0.6.0",left+422,y+3,0xabb6be,false);
        if (scene < 3) {
            for (int i = 0; i < METALS.length; i++) {
                int x = left+i*92;
                g.fill(x,y+19,x+90,y+251,0xff272f37);
                g.fill(x,y+19,x+90,y+38,0xff374550);
                g.drawCenteredString(font,NAMES[i],x+45,y+25,0xffefd5);
                InventoryScreen.renderEntityInInventory(g,x+45,y+167,57,new Vector3f(),
                    new Quaternionf().rotateZ((float)Math.PI),new Quaternionf(),mannequins.get(i));
                g.fill(x+2,y+180,x+88,y+181,0xff525c65);
                for (int col=0; col<4; col++) {
                    int xx=x+7+col*20;
                    g.renderItem(icons.get(i).get(col*2),xx,y+188);
                    g.renderItem(icons.get(i).get(col*2+1),xx,y+211);
                }
                g.drawCenteredString(font,"坯件 / 组装",x+45,y+234,0xc0cad3);
            }
        } else {
            int count=weapons.getFirst().size(), stride=(460-66)/count;
            var labels = List.of("坯件","成品","起拉","半张","满张","箭矢","烟花");
            for (int j=0;j<count;j++)
                g.drawCenteredString(font,labels.get(j),left+65+j*stride+stride/2,y+25,0xc0cad3);
            for (int i=0;i<weapons.size();i++) {
                int top=y+40+i*53;
                g.fill(left,top,left+460,top+51,i%2==0?0xff2a343d:0xff232c34);
                g.drawCenteredString(font,i==0?"基础":NAMES[i+1],left+32,top+21,0xffefd5);
                for(int j=0;j<count;j++) {
                    int x=left+65+j*stride+stride/2;
                    var sample = weapons.get(i).get(j);
                    g.pose().pushPose();
                    g.pose().translate(x-24,top+1,0);
                    g.pose().scale(3,3,1);
                    g.renderItem(sample, sample.getMainHandItem(), 0, 0, 0);
                    g.pose().popPose();
                }
            }
        }
    }
}
