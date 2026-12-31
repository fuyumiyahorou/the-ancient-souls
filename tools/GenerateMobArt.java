import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Compile original, opaque pixel grids to block-atlas sprites. Each drawing starts at
 * the same integer origin as MobCuboid's UV crop. A one-pixel row stays one pixel wide.
 */
public final class GenerateMobArt {
    private record Tile(Path source, int first, List<String> rows, Map<Character, Integer> palette) {
        BufferedImage render() {
            int h = rows.size();
            require(h > 0 && h <= 16, source, first, "expected 1..16 rows");
            int w = rows.getFirst().length();
            require(w > 0 && w <= 16, source, first, "expected 1..16 columns");
            int[] lows = {255, 255, 255}, highs = {0, 0, 0};
            for (int y = 0; y < h; y++) {
                var row = rows.get(y);
                require(row.length() == w, source, first + y, "ragged row " + row + " expected " + w);
                for (char c : row.toCharArray()) {
                    require(palette.containsKey(c), source, first + y, "unknown palette symbol '" + c + "'");
                    int rgb = palette.get(c);
                    for (int channel = 0; channel < 3; ++channel) {
                        int value = (rgb >>> (channel * 8)) & 255;
                        lows[channel] = Math.min(lows[channel], value);
                        highs[channel] = Math.max(highs[channel], value);
                    }
                }
            }
            // Check the drawing before atlas padding. Small details are also inspected
            // separately on their actual rendered surfaces by MobPixelCheck.
            int spread = 0;
            for (int i = 0; i < 3; i++) spread = Math.max(spread, highs[i] - lows[i]);
            require(w * h == 1 || spread > 0, source, first, "solid colour on " + w + "x" + h + " tile");
            if (w >= 2 && h >= 2 && w * h >= 12) {
                require(spread >= 12, source, first, "low contrast on " + w + "x" + h + " tile, RGB spread " + spread);
                checkPatches(w, h);
                checkIslands(w, h);
            }
            var image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
            int u = (16 - w) / 2, v = (16 - h) / 2;
            int[] pixels = new int[w * h];
            int sum = 0;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int c = palette.get(rows.get(y).charAt(x));
                pixels[y * w + x] = c;
                sum += (c >> 16 & 255) + (c >> 8 & 255) + (c & 255);
            }
            // Dark surfaces need a slight lift instead of more shadow to avoid black clipping.
            int tone = sum < 3 * w * h * 96 ? 255 : 0;
            // Rounding can cancel a shallow colour ramp. Adjust the entire falloff
            // coherently in that case rather than scattering individual correction pixels.
            for (int falloff = 1; falloff <= 3; falloff++) {
                for (int y = -v; y < 16 - v; y++) for (int x = -u; x < 16 - u; x++) {
                    int color = x >= 0 && x < w && y >= 0 && y < h
                            ? pixels[y * w + x] : extend(pixels, w, h, x, y, tone, falloff);
                    image.setRGB(x + u, y + v, color);
                }
                if (!hasFlatPatch(image)) break;
            }
            return image;
        }

        private static boolean hasFlatPatch(BufferedImage image) {
            for (int width : new int[]{2, 3, 4, 6}) {
                int height = 12 / width;
                for (int y = 0; y <= 16 - height; y++) {
                    next: for (int x = 0; x <= 16 - width; x++) {
                        int c = image.getRGB(x, y);
                        for (int j = y; j < y + height; j++) for (int i = x; i < x + width; i++)
                            if (image.getRGB(i, j) != c) continue next;
                        return true;
                    }
                }
            }
            return false;
        }

        // Wider UV crops can reach the padding. Blend original texels only: the nearest
        // details dominate at the boundary, and the footprint widens with distance.
        // Neither mirrored eyes nor stripes from extruding a single row are introduced.
        private static int extend(int[] pixels, int w, int h, int x, int y, int tone, int falloff) {
            double r = 0, g = 0, b = 0, total = 0;
            for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
                int dx = x - i, dy = y - j;
                int squared = dx * dx + dy * dy;
                double weight = 1.0 / (squared * squared);
                int c = pixels[j * w + i];
                r += (c >> 16 & 255) * weight;
                g += (c >> 8 & 255) * weight;
                b += (c & 255) * weight;
                total += weight;
            }
            // A gentle bevel gives even a narrow strip a gradual tonal falloff.
            int dx = x - Math.clamp(x, 0, w - 1), dy = y - Math.clamp(y, 0, h - 1);
            double shade = falloff * Math.sqrt(dx * dx + dy * dy) / 96;
            return channel(r / total, shade, tone) << 16 | channel(g / total, shade, tone) << 8
                    | channel(b / total, shade, tone);
        }

        private static int channel(double value, double shade, int tone) {
            return (int)Math.round(value + (tone - value) * shade);
        }

        // Curved stripes and irregular solid fills can evade all rectangle probes.
        // Ignore single-pixel outlines and compare actual colours, not palette aliases.
        private void checkIslands(int width, int height) {
            if (width * height < 32) return;
            int[] queue = new int[width * height], colors = new int[queue.length];
            boolean[] seen = new boolean[queue.length];
            for (int i = 0; i < colors.length; ++i)
                colors[i] = palette.get(rows.get(i / width).charAt(i % width));
            int[] steps = {-width, -1, 1, width};
            for (int start = 0; start < colors.length; ++start) {
                if (seen[start]) continue;
                int color = colors[start], count = 1;
                boolean thick = false;
                queue[0] = start;
                seen[start] = true;
                for (int i = 0; i < count; ++i) {
                    int at = queue[i], x = at % width;
                    if (x + 1 < width && at + width < colors.length && colors[at + 1] == color
                            && colors[at + width] == color && colors[at + width + 1] == color) thick = true;
                    for (int step : steps) {
                        int next = at + step;
                        if ((step == -1 && x == 0) || (step == 1 && x == width - 1)
                                || next < 0 || next >= colors.length || seen[next] || colors[next] != color) continue;
                        seen[next] = true;
                        queue[count++] = next;
                    }
                }
                if (thick && count >= 32)
                    System.out.println("TAS_MOB_ART_REVIEW " + source + ":" + (first + start / width)
                            + " connected solid area=" + count + " at column " + (1 + start % width));
            }
        }

        // Any rectangle with both sides >=2 and area >=12 contains at least
        // one of these four windows. Check source texels, never the padding.
        private void checkPatches(int width, int height) {
            int lowest = 256, left = 0, top = 0, w = 0, h = 0;
            for (int dx : new int[]{2, 3, 4, 6}) {
                int dy = 12 / dx;
                for (int y = 0; y + dy <= height; y++) for (int x = 0; x + dx <= width; x++) {
                    int spread = 0;
                    for (int shift = 0; shift <= 16 && spread < lowest; shift += 8) {
                        int lo = 255, hi = 0;
                        for (int j = y; j < y + dy; j++) for (int i = x; i < x + dx; i++) {
                            int c = (palette.get(rows.get(j).charAt(i)) >>> shift) & 255;
                            lo = Math.min(c, lo);
                            hi = Math.max(c, hi);
                        }
                        spread = Math.max(spread, hi - lo);
                    }
                    if (spread < lowest) {
                        lowest = spread;
                        left = x;
                        top = y;
                        w = dx;
                        h = dy;
                    }
                }
            }
            if (lowest <= 16) {
                String detail = "low contrast patch " + w + "x" + h + " at column " + (left + 1)
                        + ", RGB spread " + lowest;
                require(lowest >= 12, source, first + top, detail);
                System.out.println("TAS_MOB_ART_REVIEW " + source + ":" + (first + top) + " " + detail);
            }
        }
    }

    private static void require(boolean valid, Path source, int line, String reason) {
        if (!valid) throw new IllegalArgumentException(source + ":" + line + ": " + reason);
    }

    private static Map<String, Tile> parse(Path file) throws IOException {
        var palette = new HashMap<Character, Integer>();
        var tiles = new LinkedHashMap<String, Tile>();
        Tile current = null;
        int num = 0;
        for (String raw : Files.readAllLines(file)) {
            num++;
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("[")) {
                require(!palette.isEmpty() && line.matches("\\[[a-z0-9_]+\\]"), file, num, "bad header " + line);
                String name = line.substring(1, line.length() - 1);
                current = new Tile(file, num + 1, new ArrayList<>(), palette);
                require(tiles.putIfAbsent(name, current) == null, file, num, "duplicate tile " + name);
            } else if (current == null) {
                require(line.matches("[a-zA-Z0-9]\\s+[0-9a-fA-F]{6}"), file, num, "bad palette entry " + line);
                int rgb = Integer.parseInt(line.substring(line.length() - 6), 16);
                require(palette.putIfAbsent(line.charAt(0), rgb) == null, file, num, "duplicate symbol " + line.charAt(0));
            } else current.rows.add(line);
        }
        require(!tiles.isEmpty(), file, num, "no drawings");
        return tiles;
    }

    public static void main(String[] args) throws IOException {
        Path source = Path.of(args[0]);
        Path output = Path.of(args[1]).resolve("assets/the_ancient_souls/textures/block/fauna");
        var drawings = new LinkedHashMap<Path, BufferedImage>();
        int count = 0;
        try (var files = Files.list(source)) {
            for (var file : files.sorted().toList()) {
                String name = file.getFileName().toString();
                if (!name.endsWith(".pixels")) continue;
                require(name.matches("[a-z0-9_]+\\.pixels"), file, 0, "bad species id");
                var dir = output.resolve(name.substring(0, name.length() - 7));
                for (var entry : parse(file).entrySet()) {
                    drawings.put(dir.resolve(entry.getKey() + ".png"), entry.getValue().render());
                }
                count++;
            }
        }
        require(count > 0, source, 0, "no species");
        for (var entry : drawings.entrySet()) {
            var path = entry.getKey();
            Files.createDirectories(path.getParent());
            if (!ImageIO.write(entry.getValue(), "png", path.toFile())) throw new IOException("No PNG writer");
        }
        // Only remove stale generated sprites, after successfully writing all valid drawings.
        try (var paths = Files.walk(output, 2)) {
            for (var path : paths.filter(p -> p.getFileName().toString().endsWith(".png")).toList()) {
                if (!drawings.containsKey(path) && Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    Files.delete(path);
            }
        }
        System.out.printf("TAS_MOB_ART species=%d tiles=%d%n", count, drawings.size());
    }
}
