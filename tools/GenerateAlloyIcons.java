import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import javax.imageio.ImageIO;

/** Run java tools/GenerateAlloyIcons.java [--check] from the project root.
 * Uses the GenerateFieldIcons palette format, with material subdirectory models. */
public final class GenerateAlloyIcons {
    private static final Path ROOT=Path.of("src/main/resources/assets/the_ancient_souls");
    private static final Set<String> ITEMS=Set.of("flame_gland","frost_marrow","storm_sac",
            "umbral_marrow","frost_flux","frost_iron_blend");

    public static void main(String[] args) throws IOException {
        boolean check=args.length==1 && args[0].equals("--check");
        if (!check && args.length!=0) throw new IllegalArgumentException("Expected [--check]");
        var rows=Files.readAllLines(Path.of("art/items/alloys.pixels"));
        var remaining=new HashSet<>(ITEMS);
        for (int index=0;index<rows.size();) {
            String header=rows.get(index++);
            if (header.isBlank() || header.startsWith("#")) continue;
            var parts=header.split(" ");
            String id=parts[0];
            if (!remaining.remove(id)) throw new IOException("Unexpected material "+id);
            int[] palette=Arrays.stream(parts,1,parts.length).mapToInt(hex->0xff000000 | Integer.parseInt(hex,16)).toArray();
            var sprite=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
            int covered=0;
            for (int y=0;y<16;y++) {
                String row=rows.get(index++);
                if (!row.matches("[.0-9a-z]{16}")) throw new IOException(id+" row "+index);
                for (int x=0;x<16;x++) if (row.charAt(x)!='.') {
                    int code=Character.digit(row.charAt(x),36);
                    if (code>=palette.length) throw new IOException(id+" palette entry "+code);
                    sprite.setRGB(x,y,palette[code]);
                    covered++;
                }
            }
            if (covered==0 || covered==256) throw new IOException("Invalid silhouette "+id);
            var png=ROOT.resolve("textures/item/materials/"+id+".png");
            var model=ROOT.resolve("models/item/"+id+".json");
            var json="""
                    {
                      "parent": "minecraft:item/generated",
                      "textures": {
                        "layer0": "the_ancient_souls:item/materials/%s"
                      }
                    }
                    """.formatted(id);
            if (!check) {
                ImageIO.write(sprite,"png",png.toFile());
                Files.writeString(model,json);
            }
            var saved=ImageIO.read(png.toFile());
            if (saved==null || saved.getWidth()!=16 || saved.getHeight()!=16 ||
                    !Arrays.equals(saved.getRGB(0,0,16,16,null,0,16),sprite.getRGB(0,0,16,16,null,0,16)))
                throw new IOException("Stale "+png);
            if (!Files.readString(model).replace("\r","").equals(json)) throw new IOException("Stale "+model);
            System.out.println(id+" verified ("+covered+" opaque pixels)");
        }
        if (!remaining.isEmpty()) throw new IOException("Missing materials "+remaining);
    }
}
