import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Run at the project root. A palette line is followed by exactly 16 unscaled pixel rows. */
public final class GenerateHudArt {
    private static final Path SOURCE=Path.of("art/ui/hud.pixels");
    private static final Path NAMES=Path.of("src/main/java/dev/theancientsouls/clienthud/HudIcons.java");
    private static final Path OUTPUT=Path.of("src/main/resources/assets/the_ancient_souls/textures/gui/sprites/hud/icons");
    private static final String PALETTE=".#-+*xXoO";
    private static void require(boolean test,String why) {
        if (!test) throw new IllegalArgumentException(why);
    }

    public static void main(String[] args) throws Exception {
        boolean check=Arrays.equals(args,new String[]{"--check"});
        require(args.length==0 || check,"usage: java tools/GenerateHudArt.java [--check]");
        var match=Pattern.compile("NAMES = \"([a-z_ ]+)\";").matcher(Files.readString(NAMES));
        require(match.find(),"missing sprite names");
        var names=Set.of(match.group(1).split(" "));
        var pixels=new HashMap<String,int[]>();
        int total=0;
        var lines=Files.readAllLines(SOURCE);
        for (int i=0;i<lines.size();) {
            var header=lines.get(i++);
            if (header.isBlank() || header.startsWith("//")) continue;
            var fields=header.split(" ");
            String id=fields[0];
            require(names.contains(id) && !pixels.containsKey(id),"unknown or duplicate "+id);
            require(fields.length==PALETTE.length() && i+16<=lines.size(),"bad palette or missing rows: "+id);
            var palette=new int[fields.length];
            for (int n=1;n<fields.length;n++) {
                require(fields[n].matches("[0-9a-fA-F]{6}"),"invalid RGB: "+id);
                palette[n]=0xff000000|Integer.parseInt(fields[n],16);
            }
            var image=new int[256];
            var colors=new HashSet<Integer>();
            int visible=0;
            for (int y=0;y<16;y++) {
                String row=lines.get(i++);
                require(row.length()==16,id+" row "+i+" exceeds or misses pixels");
                for (int x=0;x<16;x++) {
                    int n=PALETTE.indexOf(row.charAt(x));
                    require(n>=0,id+" unknown pixel at "+x+","+y);
                    if (n>0) {
                        require(x>0 && x<15 && y>0 && y<15,id+" no transparent gutter");
                        colors.add(palette[n]);
                        visible++;
                    }
                    image[16*y+x]=palette[n];
                }
            }
            require(visible>=32 && colors.size()>=4,"insufficient painted detail: "+id);
            require(pixels.values().stream().noneMatch(p -> Arrays.equals(image,p)),"duplicate artwork "+id);
            total+=visible;
            pixels.put(id,image);
        }
        require(pixels.keySet().equals(names),"source differs from client manifest");
        if (!check) Files.createDirectories(OUTPUT);
        for (String name:names) {
            var file=OUTPUT.resolve(name+".png").toFile();
            int[] expected=pixels.get(name);
            if (!check) {
                var image=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
                image.setRGB(0,0,16,16,expected,0,16);
                require(ImageIO.write(image,"png",file),"missing PNG writer");
            }
            var actual=ImageIO.read(file);
            require(actual!=null && actual.getWidth()==16 && actual.getHeight()==16
                    && Arrays.equals(expected,actual.getRGB(0,0,16,16,null,0,16)),"stale or invalid PNG "+name);
        }
        try (var files=Files.list(OUTPUT)) {
            var found=files.filter(p -> p.toString().endsWith(".png")).map(p -> p.getFileName().toString())
                    .collect(Collectors.toSet());
            require(found.equals(names.stream().map(s -> s+".png").collect(Collectors.toSet())),"unexpected PNG");
        }
        System.out.printf("HUD %s: %d sprites 16x16, %d opaque pixels, no overflow%n",check?"checked":"generated",names.size(),total);
    }
}
