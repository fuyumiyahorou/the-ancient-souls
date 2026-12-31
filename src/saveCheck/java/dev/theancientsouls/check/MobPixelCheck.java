package dev.theancientsouls.check;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.theancientsouls.bosses.GuardianIdentity;
import dev.theancientsouls.ecology.GuardianAdornment;
import dev.theancientsouls.ecology.Thornhorn;
import dev.theancientsouls.ecology.ThornhornRenderer;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Blocks;
import org.joml.Vector3f;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Inspect the real rendered quads against the active pack's block scale, without touching world entities. */
final class MobPixelCheck implements VertexConsumer {
    private final Vector3f[] points = {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
    private final float[] u = new float[4], v = new float[4];
    private final float unitU, unitV;
    private int corners, faces;
    private final String name;
    private final Map<Long, TextureAtlasSprite> tiles = new HashMap<>();
    private int broad, custom, solid, faint;
    private final int[] pixels = new int[16 * 16];
    private int largestPatch;
    private int single, small, smallSolid, otherPoses;
    private java.util.Set<String> lurkerTiles;
    private double eyeY;
    private int eyeSamples;
    // Keep the historical still-frame counts comparable, but validate all frames.
    private boolean reference;

    private static long origin(int x, int y) {
        return ((long)x << 32) | (y & 0xffffffffL);
    }

    private MobPixelCheck(Minecraft mc, String name) {
        var sprite = mc.getBlockRenderer().getBlockModelShaper().getParticleIcon(Blocks.STONE.defaultBlockState());
        unitU = sprite.getU1() - sprite.getU0();
        unitV = sprite.getV1() - sprite.getV0();
        this.name = name;
        var atlas = mc.getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS);
        for (var tile : atlas.getTextures().values()) {
            int x = Math.round(tile.getU0() * 16 / unitU), y = Math.round(tile.getV0() * 16 / unitV);
            tiles.put(origin(x, y), tile);
        }
    }

    static void verify(Minecraft mc, int id) {
        var subject = mc.level.getEntity(id);
        String name = BuiltInRegistries.ENTITY_TYPE.getKey(subject.getType()).getPath();
        if (name.equals("cairnguard")) return; // Vanilla skeleton, shield and held equipment, on different atlases.
        if (!(subject.getType().create(mc.level) instanceof Mob model)) throw new IllegalStateException(name);
        if (subject instanceof Mob source && (name.equals("redcrag_drake") || name.equals("tidecoil") || name.equals("mistkirin"))) {
            model.setBaby(source.isBaby());
            expect(model.isBaby() == source.isBaby(), "model stage " + name);
            System.out.println("TAS_CHECK_AGE " + name + " baby=" + model.isBaby());
        }
        checkPoses(mc, name, model, false);
    }

    /** Only examine the custom layer. Vanilla skins, armour and the held item have separate atlases. */
    static void guardian(Minecraft mc, Mob subject) {
        expect(GuardianIdentity.isGuardian(subject), "guardian marker missing on client");
        var type = subject.getType();
        String name = type == EntityType.STRAY ? "iskar" : type == EntityType.BLAZE ? "volkar" : "celos";
        if (!(type.create(mc.level) instanceof Mob model)) throw new IllegalStateException(name);
        if (model instanceof Phantom copy && subject instanceof Phantom live)
            copy.setPhantomSize(live.getPhantomSize());
        checkPoses(mc, name, model, true);
    }

    private static void checkPoses(Minecraft mc, String name, Mob model, boolean ornaments) {
        var renderer = mc.getEntityRenderDispatcher().getRenderer(model);
        var check = new MobPixelCheck(mc, name);
        int neutral = 0;
        model.setOnGround(true);
        for (int frame = 0; frame <= 8; frame++) {
            check.reference = frame == 0;
            float phase = frame / 8f;
            model.tickCount = frame * 4;
            model.yBodyRotO = model.yBodyRot = 75 * phase;
            model.yHeadRotO = model.yHeadRot = 115 * phase;
            model.setXRot(35 * phase);
            model.attackAnim = model.oAttackAnim = phase;
            model.walkAnimation.update(frame == 0 ? 0 : .85f, 1);
            var pose = new PoseStack();
            if (ornaments)
                GuardianAdornment.draw(model, pose, check, 15728880, OverlayTexture.NO_OVERLAY, model.tickCount + 1);
            else renderer.render(model, model.yBodyRot, 1, pose, type -> check, 15728880);
            expect(pose.clear() && check.corners == 0 && check.faces > 0, "incomplete pose " + name);
            if (frame == 0) neutral = check.faces;
            expect(check.faces == neutral * (frame + 1), "unexpected change in face count " + name);
        }
        System.out.println((ornaments ? "TAS_CHECK_GUARDIAN_ART " : "TAS_CHECK_PIXELS ") + name + " poses=9 faces=" + check.faces + " model_pixels_per_block=16");
        System.out.println("TAS_CHECK_MATERIAL " + name + " broad=" + check.broad + " own=" + check.custom +
                " solid=" + check.solid + " faint=" + check.faint);
        check.checkMaterials();
        System.out.println("TAS_CHECK_ANIMATED_MATERIAL " + name + " broad=" + check.otherPoses);
    }

    // Exercise the alternate pose of the staged client mob, including its current shell state.
    static void alternate(Minecraft mc, Mob model) {
        String name = BuiltInRegistries.ENTITY_TYPE.getKey(model.getType()).getPath();
        var check = new MobPixelCheck(mc, name);
        check.reference = true;
        var pose = new PoseStack();
        mc.getEntityRenderDispatcher().getRenderer(model).render(model, model.yBodyRot, 1, pose, type -> check, 15728880);
        expect(pose.clear() && check.corners == 0 && check.faces > 0, "incomplete alternate pose " + name);
        System.out.println("TAS_CHECK_ALT " + name + " faces=" + check.faces + " broad=" + check.broad +
                " own=" + check.custom + " solid=" + check.solid + " faint=" + check.faint);
        check.checkMaterials();
    }

    /** Inspect the actual synchronized model, including one-texel details. */
    static double lurker(Minecraft mc, dev.theancientsouls.ecology.RimeLurker model, String poseName) {
        var check = new MobPixelCheck(mc,"rime_lurker");
        check.lurkerTiles = new java.util.TreeSet<>();
        check.reference = true;
        var pose = new PoseStack();
        mc.getEntityRenderDispatcher().getRenderer(model).render(model, model.yBodyRot, 1, pose, type -> check, 15728880);
        expect(pose.clear() && check.corners == 0 && check.faces > 0, "incomplete " + poseName);
        check.checkMaterials();
        expect(check.eyeSamples == 2*6*4 && check.lurkerTiles.contains("scar") == model.fractured()
                        && check.lurkerTiles.contains("flank") != model.fractured()
                        && check.lurkerTiles.containsAll(java.util.List.of("crest","fin","mantle")),
                "wrong eye or fracture sampling " + poseName + " " + check.lurkerTiles);
        double height = check.eyeY*16/check.eyeSamples;
        System.out.println("TAS_CHECK_LURKER_UV " + poseName + " faces=" + check.faces + " broad=" + check.broad
                + " own=" + check.custom + " faint=" + check.faint + " eyeHeightPx=" + height + " tiles=" + check.lurkerTiles);
        return height;
    }

    /** The living goat supplies the synchronized head drop, charge pose, and its real walk phase. */
    static void thornhorn(Minecraft mc, Thornhorn goat, boolean charging) {
        expect(goat.getType() == Thornhorn.TYPE.get() && (!charging || goat.ramming()
            && goat.ramProgress(1) > .5F), "missing Thornhorn ram pose");
        var check = new MobPixelCheck(mc, "thornhorn");
        check.reference = true;
        var pose = new PoseStack();
        ThornhornRenderer.renderModel(goat, 1, pose, type -> check,
            mc.getBlockRenderer().getBlockModelShaper(), 15728880, OverlayTexture.NO_OVERLAY);
        expect(pose.clear() && check.corners == 0 && check.faces > 0, "incomplete Thornhorn pose");
        check.checkMaterials();
        System.out.println("TAS_CHECK_THORNHORN_PIXEL charging=" + charging + " ram=" + goat.ramProgress(1)
            + " faces=" + check.faces + " broad=" + check.broad + " own=" + check.custom
            + " faint=" + check.faint + " trim=" + check.small);
    }

    // For each possible top left corner, intersect horizontal runs down the crop.
    // A one-pixel border or wing edge is an outline, not an unshaded surface.
    static int patchArea(int[] pixels, int w, int h) {
        int largest = 0;
        for (int y = 0; y < h - 1; y++) for (int x = 0; x < w - 1; x++) {
            int color = pixels[y * w + x], limit = w;
            for (int row = y; row < h; row++) {
                int right = x;
                while (right < limit && pixels[row * w + right] == color) right++;
                if (right - x < 2) break;
                limit = right;
                if (row > y) largest = Math.max(largest, (right - x) * (row - y + 1));
            }
        }
        return largest;
    }

    private void checkMaterials() {
        System.out.println("TAS_CHECK_PATCH " + name + " max_area=" + largestPatch + " min_width_height=2");
        System.out.println("TAS_CHECK_TRIM " + name + " single=" + single + " small=" + small + " solid=" + smallSolid);
        if (System.getProperty("tas.legacyRelease") == null)
            expect(broad > 0 && custom == broad && solid == 0 && faint == 0 && smallSolid == 0, "review material of " + name);
    }

    // Measure the actual visible-size crop in atlas space. Do not count unused background pixels
    // on a sprite as material variety. Include hidden faces, and audit fine trim separately.
    private static final java.util.Set<String> capturedCrops=new java.util.HashSet<>();

    private void measure() {
        int w = Math.round(Math.abs(u[1] - u[0]) * 16), h = Math.round(Math.abs(v[2] - v[1]) * 16);
        int left = Math.round(Math.min(u[0], u[1]) * 16), top = Math.round(Math.min(v[0], v[2]) * 16);
        // The renderer centres each fragment on integer UVs within a 16x16 sprite.
        int x0 = (16 - w) / 2, y0 = (16 - h) / 2;
        TextureAtlasSprite tile = tiles.get(origin(left - x0, top - y0));
        if (tile == null) throw new IllegalStateException("No tile at " + left + "," + top);
        var id = tile.contents().name();
        expect(!id.getPath().equals("missingno"), "missing texture on " + name + " face " + faces);
        if (Boolean.getBoolean("tas.adultAudit") && id.getPath().startsWith("block/fauna/")) {
            String crop=id.getPath().substring("block/fauna/".length())+" "+w+" "+h;
            if (capturedCrops.add(crop)) System.out.println("TAS_ART_CROP "+crop);
        }
        if (lurkerTiles != null) {
            String prefix="block/fauna/rime_lurker/";
            expect(id.getNamespace().equals("the_ancient_souls") && id.getPath().startsWith(prefix),
                    "unexpected lurker texture " + id);
            String tileName = id.getPath().substring(prefix.length());
            lurkerTiles.add(tileName);
            if (tileName.equals("eye")) for (var point : points) {
                eyeY += point.y;
                eyeSamples++;
            }
        }
        if (w == 1 && h == 1) {
            if (reference) single++;
            return;
        }
        boolean large = w >= 2 && h >= 2 && w * h >= 12;
        // Hatched mounts share the elemental rig. Check exactly the matching species, never a generic atlas path.
        String skin = switch (name) {
            case "tamed_redcrag_drake" -> "hearth_drake";
            case "tamed_frostcrown_drake" -> "frostcrown_drake";
            case "tamed_thunderwing_drake" -> "thunderwing_drake";
            default -> name;
        };
        boolean own = id.getNamespace().equals("the_ancient_souls") && id.getPath().startsWith("block/fauna/" + skin + "/");
        int minR = 255, minG = 255, minB = 255, maxR = 0, maxG = 0, maxB = 0;
        for (int row=0; row<h; row++) for (int col=0; col<w; col++) {
            int c = tile.getPixelRGBA(0, x0 + col, y0 + row);
            pixels[row * w + col] = c & 0xffffff;
            int r = c & 255, g = (c >>> 8) & 255, b = (c >>> 16) & 255;
            minR = Math.min(r,minR); minG = Math.min(g,minG); minB = Math.min(b,minB);
            maxR = Math.max(r,maxR); maxG = Math.max(g,maxG); maxB = Math.max(b,maxB);
        }
        int patch = patchArea(pixels, w, h);
        largestPatch = Math.max(largestPatch, patch);
        if (patch >= 12 && System.getProperty("tas.legacyRelease") == null)
            throw new IllegalStateException("Solid patch of " + patch + " texels on " + id + " " +
                    w + "x" + h + " face " + faces);
        int contrast = Math.max(maxR - minR, Math.max(maxG - minG, maxB - minB));
        if (!large) {
            if (!reference) {
                if (contrast == 0 && System.getProperty("tas.legacyRelease") == null)
                    throw new IllegalStateException("Solid animated trim " + id + " " + w + "x" + h);
                return;
            }
            small++;
            if (contrast == 0) {
                smallSolid++;
                System.out.println("TAS_TRIM_REVIEW " + name + " " + id + " " + w + "x" + h);
            }
            return;
        }
        if (!reference) {
            otherPoses++;
            if (System.getProperty("tas.legacyRelease") == null && (!own || contrast < 12))
                throw new IllegalStateException("Review animated face " + faces + " on " + name + " " + id);
            return;
        }
        broad++;
        if (own) custom++;
        if (contrast == 0) solid++;
        if (contrast < 12) faint++;
        if (System.getProperty("tas.legacyRelease") == null && (contrast < 12 || !own))
            System.out.println("TAS_MATERIAL_REVIEW " + name + " " + id + " " + w + "x" + h + " range=" + contrast);
    }

    @Override public VertexConsumer addVertex(float x, float y, float z) {
        points[corners].set(x, y, z);
        return this;
    }

    @Override public VertexConsumer setUv(float s, float t) {
        u[corners] = s / unitU;
        v[corners] = t / unitV;
        if (++corners == 4) {
            for (int i = 0; i < 4; i++) {
                int j = (i + 1) % 4;
                double length = points[i].distance(points[j]) * 16;
                double texels = Math.hypot(u[i] - u[j], v[i] - v[j]) * 16;
                if (length < .999 || Math.abs(length - Math.rint(length)) > .001 || Math.abs(length - texels) > .001)
                    throw new IllegalStateException(name + " face " + faces + " edge " + i +
                            " model units=" + length + " texels=" + texels);
            }
            measure();
            faces++;
            corners = 0;
        }
        return this;
    }

    @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
    @Override public VertexConsumer setUv1(int s, int t) { return this; }
    @Override public VertexConsumer setUv2(int s, int t) { return this; }
    @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
}
