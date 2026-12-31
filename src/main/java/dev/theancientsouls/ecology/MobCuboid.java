package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Rigid model boxes. One model unit covers exactly 1/16 of a block and of a sprite on either axis. */
final class MobCuboid {
    private final PoseStack pose;
    private final VertexConsumer vertices;
    private final BlockModelShaper textures;
    private final int light, overlay;

    MobCuboid(PoseStack pose, MultiBufferSource buffers, BlockModelShaper textures, int light, int overlay) {
        this.pose = pose;
        this.vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS));
        this.textures = textures;
        this.light = light;
        this.overlay = overlay;
    }

    void part(Block material, float x, float y, float z, int width, int height, int depth) {
        var sprite = textures.getBlockModel(material.defaultBlockState()).getParticleIcon(ModelData.EMPTY);
        draw(pose, vertices, sprite, light, overlay, -1, x, y, z, width, height, depth);
    }

    void part(Skin skin, float x, float y, float z, int width, int height, int depth) {
        draw(pose, vertices, skin, light, overlay, -1, x, y, z, width, height, depth);
    }

    static Skin skin(String tile) { return skin(tile, tile, tile); }

    static Skin skin(String front, String side, String top) { return skin(front, side, top, top); }

    static Skin skin(String front, String side, String top, String bottom) {
        return new Skin(new ResourceLocation[]{id(front), id(side), id(top), id(bottom)}, null);
    }

    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath(dev.theancientsouls.TheAncientSouls.MOD_ID, "block/fauna/" + name);
    }

    // The paired views retain only names. Never hold atlas entries across a resource reload.
    static final class Skin {
        private final ResourceLocation[] tiles;
        private final boolean flipX;
        private final Skin other;

        private Skin(ResourceLocation[] tiles, Skin original) {
            this.tiles = tiles;
            flipX = original != null;
            other = flipX ? original : new Skin(tiles, this);
        }

        Skin mirrorX() { return other; }

        private ResourceLocation tile(Direction normal) {
            return switch (normal.getAxis()) {
                case Z -> tiles[0];
                case X -> tiles[1];
                case Y -> tiles[normal == Direction.UP ? 2 : 3];
            };
        }
    }

    // Face-local right and up form an outward-facing frame. Top and bottom sample X/Z, sides Z/Y.
    private record Face(Direction normal, Direction right, Direction up) {}
    private static final Face[] FACES = {
        new Face(Direction.SOUTH, Direction.EAST, Direction.UP),
        new Face(Direction.NORTH, Direction.WEST, Direction.UP),
        new Face(Direction.EAST, Direction.NORTH, Direction.UP),
        new Face(Direction.WEST, Direction.SOUTH, Direction.UP),
        new Face(Direction.UP, Direction.EAST, Direction.NORTH),
        new Face(Direction.DOWN, Direction.EAST, Direction.SOUTH)
    };

    static void draw(PoseStack pose, VertexConsumer vertices, TextureAtlasSprite sprite, int light, int overlay,
                     int color, float x, float y, float z, int width, int height, int depth) {
        draw(pose, vertices, sprite, null, light, overlay, color, x, y, z, width, height, depth);
    }

    static void draw(PoseStack pose, VertexConsumer vertices, Skin skin, int light, int overlay,
                     int color, float x, float y, float z, int width, int height, int depth) {
        draw(pose, vertices, null, skin, light, overlay, color, x, y, z, width, height, depth);
    }

    private static void draw(PoseStack pose, VertexConsumer vertices, TextureAtlasSprite fallback, Skin skin,
                             int light, int overlay, int color, float x, float y, float z,
                             int width, int height, int depth) {
        if (width <= 0 || height <= 0 || depth <= 0) throw new IllegalArgumentException("Empty mob part");
        var transform = pose.last();
        var atlas = skin == null ? null : Minecraft.getInstance().getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS);
        for (var face : FACES) {
            var n = face.normal;
            var sprite = skin == null ? fallback : atlas.getSprite(skin.tile(n));
            boolean reverse = skin != null && skin.flipX;
            var r = face.right;
            var t = face.up;
            float cx = x + n.getStepX() * width * .5F;
            float cy = y + n.getStepY() * height * .5F;
            float cz = z + n.getStepZ() * depth * .5F;
            int w = r.getAxis().choose(width, height, depth);
            int h = t.getAxis().choose(width, height, depth);
            // Crop on whole source pixels. Large faces tile rather than pulling in adjacent atlas entries.
            for (int j = 0; j < h; j += 16) for (int i = 0; i < w; i += 16) {
                int cols = Math.min(w - i, 16), rows = Math.min(h - j, 16);
                int u = (16 - cols) / 2, v = (16 - rows) / 2;
                for (int k = 0; k < 4; k++) {
                    int du = k == 1 || k == 2 ? cols : 0;
                    int dv = k >= 2 ? rows : 0;
                    // Mirror the complete tiled face (including the partial tile), preserving winding.
                    float dx = (reverse ? w - i - cols : i) + du - w * .5F;
                    float dy = j + dv - h * .5F;
                    vertices.addVertex(transform,
                            (cx + dx * r.getStepX() + dy * t.getStepX()) / 16,
                            (cy + dx * r.getStepY() + dy * t.getStepY()) / 16,
                            (cz + dx * r.getStepZ() + dy * t.getStepZ()) / 16)
                        .setColor(color)
                        .setUv(sprite.getU((u + (reverse ? cols - du : du)) / 16F),
                                sprite.getV((v + rows - dv) / 16F))
                        .setOverlay(overlay).setLight(light)
                        .setNormal(transform, n.getStepX(), n.getStepY(), n.getStepZ());
                }
            }
        }
    }
}
