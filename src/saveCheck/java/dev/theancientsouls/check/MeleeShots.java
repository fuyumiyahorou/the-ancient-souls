package dev.theancientsouls.check;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.theancientsouls.combat.CombatClient;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.model.HumanoidModel.ArmPose;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Disposable client-world proof of the actual post-setupAnim player melee poses. */
final class MeleeShots extends Screen {
    private static final String[] FILES = {"melee_sword", "melee_axe", "melee_hands", "melee_interrupt",
        "melee_spear", "melee_dagger"};
    private static final String[] STROKES = {"CUT", "RETURN", "THRUST", "CLEAVE", "CHOP", "HEAVY",
        "JAB", "LUNGE", "DRIVE", "SLICE", "RIPOSTE", "PLUNGE"};
    private static final String[] LABELS = {"挥斩", "回斩", "直刺", "斜劈", "竖砍", "重击",
        "探刺", "进刺", "贯刺", "短削", "反刺", "下扎"};
    private static final int[] DURATION = {7, 7, 7, 9, 10, 11, 8, 9, 11, 5, 5, 8};
    private static final UUID WIDE_ID = skinId(false), SLIM_ID = skinId(true);
    private static int scene, ticks, previousScale;
    private static MeleeShots page;
    private static CompletableFuture<Void> saved;
    private static boolean measured;
    private static final class ProofPlayer extends RemotePlayer {
        ProofPlayer(net.minecraft.client.multiplayer.ClientLevel level, GameProfile profile) {
            super(level, profile);
        }
        @Override public boolean isModelPartShown(PlayerModelPart part) { return true; }
        void beginAim() {
            setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            startUsingItem(InteractionHand.MAIN_HAND);
            // Client-side RemotePlayer has no server packet to set the using-item bit.
            setLivingEntityFlag(1, true);
        }
    }
    private record Figure(ProofPlayer actor, String label) {}
    private final List<Figure> figures = new ArrayList<>();

    private MeleeShots(Minecraft mc, int scene) {
        super(Component.empty());
        if (scene == 0 || scene == 1 || scene >= 4) {
            int first = (scene >= 4 ? scene - 2 : scene) * 3;
            for (float phase : new float[]{.25F, .75F}) {
                for (int stroke = first; stroke < first + 3; stroke++)
                    figures.add(figure(mc, stroke, scene == 5 && stroke == 10, HumanoidArm.RIGHT, phase,
                        LABELS[stroke] + (phase < .5F ? " · 出手" : " · 收势")));
            }
            if (scene == 1) for (var figure : figures) {
                var plate = Equipment.assemble(Fittings.core("steel_chestplate"),
                    new ItemStack(Items.STICK), new ItemStack(Items.STRING));
                expect(!plate.isEmpty(), "missing steel chestplate");
                figure.actor.setItemSlot(EquipmentSlot.CHEST, plate);
            }
        } else if (scene == 2) {
            figures.add(figure(mc, 0, false, HumanoidArm.RIGHT, .25F, "右惯用·主手"));
            figures.add(figure(mc, 0, true, HumanoidArm.RIGHT, .25F, "右惯用·副手"));
            figures.add(figure(mc, 2, true, HumanoidArm.RIGHT, .25F, "右惯用·副手直刺"));
            figures.add(figure(mc, 0, false, HumanoidArm.LEFT, .25F, "左惯用·主手", true));
            figures.add(figure(mc, 0, true, HumanoidArm.LEFT, .25F, "左惯用·副手", true));
            figures.add(figure(mc, 2, true, HumanoidArm.LEFT, .25F, "左惯用·副手直刺", true));
        } else {
            figures.add(figure(mc, 0, false, HumanoidArm.RIGHT, -1, "预备"));
            figures.add(figure(mc, 0, false, HumanoidArm.RIGHT, 1.1F, "复位"));
            var swapped = figure(mc, 0, false, HumanoidArm.RIGHT, .25F, "换霜铁剑");
            swapped.actor.setItemInHand(InteractionHand.MAIN_HAND, Equipment.create("sword", "frost_iron"));
            figures.add(swapped);
            var worn = figure(mc, 0, false, HumanoidArm.RIGHT, .25F, "耐久刷新");
            worn.actor.getMainHandItem().setDamageValue(1);
            figures.add(worn);
            var swim = figure(mc, 0, false, HumanoidArm.RIGHT, .25F, "游泳中断");
            swim.actor.setSwimming(true);
            figures.add(swim);
            var aim = figure(mc, 0, true, HumanoidArm.RIGHT, .25F, "瞄弓中断");
            aim.actor.beginAim();
            expect(aim.actor.isUsingItem() && aim.actor.getOffhandItem().canPerformAction(
                net.neoforged.neoforge.common.ItemAbilities.SWORD_SWEEP), "bow proof replaced striking hand");
            figures.add(aim);
        }
    }

    static boolean tick(Minecraft mc) {
        if (saved != null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved = null;
            mc.setScreen(null);
            page = null;
            ticks = 0;
            if (++scene == FILES.length) {
                mc.options.guiScale().set(previousScale);
                mc.resizeDisplay();
                System.out.println("TAS_CHECK_MELEE_SHOTS_OK " + FILES.length + " staged screenshots");
                return true;
            }
        }
        if (page == null) {
            if (mc.screen != null) return false;
            if (!measured) {
                measureAll(mc);
                measured = true;
                previousScale = mc.options.guiScale().get();
                mc.getWindow().setWindowed(1280, 720);
                mc.options.guiScale().set(2);
                mc.resizeDisplay();
                mc.getToasts().clear();
            }
            page = new MeleeShots(mc, scene);
            mc.setScreen(page);
            return false;
        }
        expect(mc.screen == page, "lost melee proof page");
        mc.getToasts().clear();
        if (++ticks < 24) return false;
        var job = new CompletableFuture<Void>();
        saved = job;
        String file = FILES[scene];
        Screenshot.grab(mc.gameDirectory, file + ".png", mc.getMainRenderTarget(), msg -> {
            if (msg.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success")) {
                System.out.println("TAS_CHECK_MELEE_SHOT " + file + " figures=" + page.figures.size());
                job.complete(null);
            } else job.completeExceptionally(new IllegalStateException(msg.getString()));
        });
        return false;
    }

    private static UUID skinId(boolean slim) {
        for (int sample = 0; sample < 32; sample++) {
            UUID candidate = UUID.nameUUIDFromBytes(("tas-melee-" + sample).getBytes(StandardCharsets.UTF_8));
            if ((DefaultPlayerSkin.get(candidate).model() == PlayerSkin.Model.SLIM) == slim) return candidate;
        }
        throw new IllegalStateException("No deterministic melee proof skin");
    }

    private static ProofPlayer actor(Minecraft mc, HumanoidArm mainArm, boolean axe,
                                      boolean offhand, boolean slim) {
        return actor(mc, mainArm, axe ? 3 : 0, offhand, slim);
    }

    private static String weapon(int stroke) {
        return stroke < 3 ? "sword" : stroke < 6 ? "axe" : stroke < 9 ? "spear" : "dagger";
    }

    private static ProofPlayer actor(Minecraft mc, HumanoidArm mainArm, int stroke,
                                      boolean offhand, boolean slim) {
        var player = new ProofPlayer(mc.level, new GameProfile(slim ? SLIM_ID : WIDE_ID, "MeleeProof"));
        player.setMainArm(mainArm);
        ItemStack weapon = Equipment.create(weapon(stroke), "steel");
        expect(!weapon.isEmpty() && Equipment.isEquipment(weapon) && !Equipment.broken(weapon),
            "missing assembled melee weapon");
        player.setItemInHand(InteractionHand.MAIN_HAND, weapon.copy());
        player.setItemInHand(InteractionHand.OFF_HAND, offhand || stroke >= 9
            ? Equipment.create(weapon(stroke), "frost_iron") : ItemStack.EMPTY);
        player.tickCount = 100;
        player.yBodyRot = player.yBodyRotO = 202;
        player.yHeadRot = player.yHeadRotO = 202;
        player.setYRot(202);
        return player;
    }

    private static Figure figure(Minecraft mc, int stroke, boolean offhand, HumanoidArm mainArm,
                                 float phase, String label) {
        return figure(mc, stroke, offhand, mainArm, phase, label, false);
    }

    private static Figure figure(Minecraft mc, int stroke, boolean offhand, HumanoidArm mainArm,
                                 float phase, String label, boolean slim) {
        var player = actor(mc, mainArm, stroke, offhand, slim);
        if (phase >= 0) {
            CombatClient.animate(player, stroke * 2 + (offhand ? 1 : 0));
            // InventoryScreen renders entities with partialTicks=1; hold the previous integer tick.
            int elapsed = Math.max(0, Math.round(phase * DURATION[stroke]) - 1);
            player.tickCount += elapsed;
        }
        return new Figure(player, label);
    }

    private record Pose(float x, float y, float z, float bodyYaw, float bodyPitch,
                        float sleeveX, float sleeveY, float sleeveZ,
                        float sleevePX, float sleevePY, float sleevePZ, boolean active) {
        float distance(Pose other) {
            return (float)Math.sqrt(Math.pow(x-other.x,2) + Math.pow(y-other.y,2)
                + Math.pow(z-other.z,2) + Math.pow(bodyYaw-other.bodyYaw,2)
                + Math.pow(bodyPitch-other.bodyPitch,2));
        }
    }

    private static Pose pose(Minecraft mc, RemotePlayer player, boolean offhand, float partial, boolean bowPose) {
        boolean slim = DefaultPlayerSkin.get(player.getUUID()).model() == PlayerSkin.Model.SLIM;
        var model = new PlayerModel<RemotePlayer>(mc.getEntityModels().bakeLayer(
            slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER), slim);
        model.prepareMobModel(player, 0, 0, partial);
        model.rightArmPose = bowPose ? ArmPose.BOW_AND_ARROW : ArmPose.ITEM;
        model.leftArmPose = bowPose ? ArmPose.BOW_AND_ARROW : ArmPose.ITEM;
        model.setupAnim(player, 0, 0, player.tickCount + partial, 0, 0);
        HumanoidArm arm = offhand ? player.getMainArm().getOpposite() : player.getMainArm();
        var part = arm == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        var sleeve = arm == HumanoidArm.RIGHT ? model.rightSleeve : model.leftSleeve;
        float age = player.tickCount + partial;
        return new Pose(part.xRot, part.yRot, part.zRot, model.body.yRot, model.body.xRot,
            sleeve.xRot-part.xRot, sleeve.yRot-part.yRot, sleeve.zRot-part.zRot,
            sleeve.x-part.x, sleeve.y-part.y, sleeve.z-part.z,
            CombatClient.activePose(model, player, age));
    }

    private static Pose at(Minecraft mc, int stroke, boolean offhand, HumanoidArm arm, float phase) {
        return at(mc, stroke, offhand, arm, phase, false);
    }

    private static Pose at(Minecraft mc, int stroke, boolean offhand, HumanoidArm arm, float phase, boolean slim) {
        var player = actor(mc, arm, stroke, offhand, slim);
        if (phase < 0) return pose(mc, player, offhand, 0, false);
        CombatClient.animate(player, stroke * 2 + (offhand ? 1 : 0));
        float progress = phase * DURATION[stroke];
        int whole = (int)Math.floor(progress);
        player.tickCount += whole;
        return pose(mc, player, offhand, progress - whole, false);
    }

    private static Pose idleAt(Minecraft mc, int stroke, boolean offhand, HumanoidArm arm,
                               int elapsed, boolean slim) {
        var player = actor(mc, arm, stroke, offhand, slim);
        player.tickCount += elapsed;
        return pose(mc, player, offhand, 0, false);
    }

    private static void sleeves(Pose pose, String label) {
        expect(Math.abs(pose.sleeveX) < .0001F && Math.abs(pose.sleeveY) < .0001F
            && Math.abs(pose.sleeveZ) < .0001F && Math.abs(pose.sleevePX) < .0001F
            && Math.abs(pose.sleevePY) < .0001F && Math.abs(pose.sleevePZ) < .0001F,
            "sleeve missed shoulder " + label);
    }

    private static void measureAll(Minecraft mc) {
        var peak = new Pose[STROKES.length];
        var base = new Pose[STROKES.length];
        for (int stroke = 0; stroke < STROKES.length; stroke++) {
            base[stroke] = at(mc, stroke, false, HumanoidArm.RIGHT, -1);
            peak[stroke] = at(mc, stroke, false, HumanoidArm.RIGHT, .25F);
            Pose follow = at(mc, stroke, false, HumanoidArm.RIGHT, .75F);
            expect(peak[stroke].active && follow.active && peak[stroke].distance(base[stroke]) > .25F,
                "missing motion " + STROKES[stroke]);
            sleeves(peak[stroke], STROKES[stroke]);
            sleeves(follow, STROKES[stroke] + " follow");
            var finish = at(mc, stroke, false, HumanoidArm.RIGHT, 1);
            expect(!finish.active && finish.distance(idleAt(mc, stroke, false, HumanoidArm.RIGHT,
                DURATION[stroke], false)) < .03F, "failed to settle " + STROKES[stroke]);
            for (boolean slim : new boolean[] {false, true})
                for (boolean off : new boolean[] {false, true}) for (HumanoidArm arm : HumanoidArm.values()) {
                    Pose mirrored = at(mc, stroke, off, arm, .25F, slim);
                    Pose neutral = at(mc, stroke, off, arm, -1, slim);
                    expect(mirrored.active && mirrored.distance(neutral) > .25F,
                        "handed motion " + STROKES[stroke] + " " + arm + " " + off + " slim=" + slim);
                    sleeves(mirrored, STROKES[stroke] + " " + arm + " " + off + " slim=" + slim);
                    if (arm == HumanoidArm.LEFT)
                        expect(Math.abs((mirrored.x - neutral.x) - (peak[stroke].x - base[stroke].x)) < .22F,
                            "left/right pitch mismatch " + STROKES[stroke]);
            }
        }
        expect(peak[0].bodyYaw > .15F && peak[1].bodyYaw < -.15F,
            "cut and return followed same torso arc");
        expect(peak[2].x < peak[0].x - .2F && peak[5].x < peak[4].x - .15F,
            "thrust or heavy lacked reach");
        var shapes = new HashSet<String>();
        for (int stroke = 0; stroke < STROKES.length; stroke++) {
            var p = peak[stroke];
            String signature = Math.round(p.x * 10) + ":" + Math.round(p.y * 10) + ":"
                + Math.round(p.z * 10) + ":" + Math.round(p.bodyYaw * 10) + ":" + Math.round(p.bodyPitch * 10);
            expect(shapes.add(signature), "duplicate action trajectory " + STROKES[stroke]);
            System.out.printf("TAS_CHECK_MELEE_POSE %s peak=(%.3f %.3f %.3f) torso=(%.3f %.3f)%n",
                STROKES[stroke], p.x, p.y, p.z, p.bodyYaw, p.bodyPitch);
        }
        for (boolean slim : new boolean[]{false, true}) for (boolean off : new boolean[]{false, true}) {
            for (HumanoidArm arm : HumanoidArm.values())
                MeleeGripCheck.verify(mc, actor(mc, arm, false, off, slim), slim, off);
        }
        System.out.println("TAS_CHECK_MELEE_GRIP_OK 8 grips, armor, jacket, vanilla swing suppression, first-person reset");
        interrupt(mc);
        firstPerson(mc);
        System.out.println("TAS_CHECK_MELEE_NUMERIC_OK " + STROKES.length
            + " strokes x 4 hand/handedness x 2 skins, peak/follow/reset, sleeves");
    }

    private static void firstPerson(Minecraft mc) {
        var actor = mc.player;
        int tick = actor.tickCount;
        var originalArm = actor.swingingArm;
        var main = actor.getMainHandItem();
        var off = actor.getOffhandItem();
        try {
            for (int stroke = 6; stroke < STROKES.length; stroke++) for (var hand : InteractionHand.values()) {
                var item = Equipment.create(weapon(stroke), "iron");
                actor.setItemInHand(hand, item);
                boolean secondary = hand == InteractionHand.OFF_HAND;
                var arm = secondary ? actor.getMainArm().getOpposite() : actor.getMainArm();
                actor.tickCount = tick;
                CombatClient.animate(actor, stroke * 2 + (secondary ? 1 : 0));
                float peak = DURATION[stroke] * .25F;
                actor.tickCount += (int)peak;
                var extension = IClientItemExtensions.of(item);
                var stack = new PoseStack();
                expect(extension.applyForgeHandTransform(stack, actor, arm, item, peak % 1, 0, 0)
                        && stack.last().pose().isFinite() && stack.last().pose().m32() < -.8F
                        && !extension.applyForgeHandTransform(new PoseStack(), actor, arm.getOpposite(), item, 0, 0, 0),
                    "first-person contact used the wrong hand " + STROKES[stroke]);
                actor.tickCount = tick + DURATION[stroke];
                expect(!extension.applyForgeHandTransform(new PoseStack(), actor, arm, item, 0, 0, 0),
                    "first-person motion did not end " + STROKES[stroke]);
            }
        } finally {
            actor.tickCount = tick;
            actor.swingingArm = originalArm;
            actor.setItemInHand(InteractionHand.MAIN_HAND, main);
            actor.setItemInHand(InteractionHand.OFF_HAND, off);
        }
        System.out.println("TAS_CHECK_MELEE_FIRST_PERSON_OK 6 motions x 2 hands");
    }

    private static void interrupt(Minecraft mc) {
        int mid = 102;
        var changed = actor(mc, HumanoidArm.RIGHT, false, false, false);
        CombatClient.animate(changed, 0);
        changed.setItemInHand(InteractionHand.MAIN_HAND, Equipment.create("sword", "frost_iron"));
        changed.tickCount = mid;
        expect(!pose(mc, changed, false, .25F, false).active, "same-item material swap retained swing");

        var damaged = actor(mc, HumanoidArm.RIGHT, false, false, false);
        CombatClient.animate(damaged, 0);
        damaged.getMainHandItem().setDamageValue(1);
        damaged.tickCount = mid;
        expect(pose(mc, damaged, false, .25F, false).active, "durability refresh canceled swing");

        var dead = actor(mc, HumanoidArm.RIGHT, false, false, false);
        CombatClient.animate(dead, 0);
        dead.setHealth(0);
        dead.tickCount = mid;
        expect(!pose(mc, dead, false, .25F, false).active, "death retained swing");

        var swimming = actor(mc, HumanoidArm.RIGHT, false, false, false);
        CombatClient.animate(swimming, 0);
        swimming.setSwimming(true);
        swimming.tickCount = mid;
        expect(!pose(mc, swimming, false, .25F, false).active, "swimming retained swing");

        var aiming = actor(mc, HumanoidArm.RIGHT, false, true, false);
        CombatClient.animate(aiming, 1);
        aiming.beginAim();
        expect(aiming.isUsingItem() && aiming.getOffhandItem().canPerformAction(
            net.neoforged.neoforge.common.ItemAbilities.SWORD_SWEEP), "aiming did not keep offhand sword");
        aiming.tickCount = mid;
        expect(!pose(mc, aiming, false, .25F, true).active, "bow aim retained swing");
        System.out.println("TAS_CHECK_MELEE_INTERRUPT_OK material swap, wear refresh, death, swim, bow aim");
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        graphics.fill(0, 0, width, height, 0xff151820);
        graphics.drawCenteredString(font, switch (scene) {
            case 0 -> "剑式 · 出手与收势";
            case 1 -> "斧式与重击 · 出手与收势（钢甲）";
            case 2 -> "主副手、左右惯用手与宽窄手臂";
            case 4 -> "长矛 · 出手与收势";
            case 5 -> "双持短刀 · 出手与收势";
            default -> "预备、复位、换装与动作中断";
        }, width / 2, 8, 0xffe4cfae);
        // Keep vanilla player nameplates out of the arc of a raised weapon.
        var options = Minecraft.getInstance().options;
        boolean previous = options.hideGui;
        try {
            options.hideGui = true;
            renderFigures(graphics);
        } finally {
            options.hideGui = previous;
        }
    }

    private void renderFigures(GuiGraphics graphics) {
        int cardWidth = 184, cardHeight = 160;
        int left = (width - cardWidth * 3) / 2;
        for (int i = 0; i < figures.size(); i++) {
            int column = i % 3, row = i / 3;
            int x = left + column * cardWidth, y = 30 + row * cardHeight;
            graphics.fill(x + 2, y, x + cardWidth - 3, y + cardHeight - 6,
                (i & 1) == 0 ? 0xff272c38 : 0xff222733);
            graphics.drawCenteredString(font, figures.get(i).label, x + cardWidth / 2, y + 8, 0xffd7b8a0);
            var actor = figures.get(i).actor;
            InventoryScreen.renderEntityInInventory(graphics, x + cardWidth / 2F, y + 145, 52,
                new Vector3f(), new Quaternionf().rotateZ((float)Math.PI), new Quaternionf(), actor);
        }
    }
}
