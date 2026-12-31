import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import java.util.*;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/**
 * Item art build, JDK 21, run at project root.
 * java tools/GenerateGearArt.java [--check] [--textures PATH] [--jar PATH]
 *
 * Read only alpha occupancy from the user's local inventory textures. All colors,
 * surfaces, cuts and material details below are authored here. No vanilla texture
 * or extracted stencil is ever written. The masks are reconstructed on demand.
 */
public final class GenerateGearArt {
    private static final Path ASSETS = Path.of("src/main/resources/assets/the_ancient_souls");
    private static final Path MODELS = ASSETS.resolve("models/item"), PNG = ASSETS.resolve("textures/item");
    private static final String ITEM = "the_ancient_souls:item/";
    private static final List<String> BLOCKS = List.of("assembly_table","tin_ore","frost_iron_ore","deepslate_tin_ore","deepslate_frost_iron_ore","aether_ore",
            "rime_ore","pyre_ore","chime_ore","astral_ore","skyheart_ore","ancient_vein","inferno_ore",
            "glowcap","stargrass","glowcap_lantern","redcrag_drake_egg","frostcrown_drake_egg","thunderwing_drake_egg");
    private static final Map<String, Mask> sources = new TreeMap<>();
    private static final Set<String> fallback = new TreeSet<>();
    private static final Map<String, Sprite> sprites = new TreeMap<>();
    private static final Map<String, String> models = new TreeMap<>();
    private static final Set<String> originalModels = new HashSet<>();
    private static final Map<String, Preview> atlas = new LinkedHashMap<>();
    private static Path supplied = Path.of("../textures/item");
    private static ZipFile resources;
    private static boolean check;
    private static int painted;
    private record Mask(String id, boolean[] pixels) {
        boolean has(int x,int y) {
            return x>=0 && y>=0 && x<16 && y<16 && pixels[y*16+x];
        }
        boolean edge(int x,int y) {
            return !has(x-1,y)||!has(x+1,y)||!has(x,y-1)||!has(x,y+1);
        }
        Mask cut(BiPredicate<Integer,Integer> predicate) {
            boolean[] result=pixels.clone();
            for(int i=0;i<256;i++) result[i] &= predicate.test(i%16,i/16);
            return new Mask(id,result);
        }
    }
    private record Sprite(Mask mask, BufferedImage image) {}
    private record Preview(String id, Mask mask, BufferedImage image, String category) {}
    private interface Ink { int pixel(int x,int y); }

    private static void require(boolean condition, String message) {
        if(!condition) throw new IllegalStateException(message);
    }

    private static boolean[] occupancy(String id, BufferedImage texture) {
        require(texture!=null && texture.getWidth()==16 && texture.getHeight()==16,
                id+" must be a 16x16 source");
        boolean[] bits = new boolean[256];
        for(int i=0;i<256;i++) bits[i]=(texture.getRGB(i%16,i/16)>>>24)!=0;
        return bits;
    }

    private static Mask read(String id) throws IOException {
        Path path = supplied.resolve(id+".png");
        boolean[] local = Files.isRegularFile(path) ? occupancy(id, ImageIO.read(path.toFile())) : null;
        String entry="assets/minecraft/textures/item/"+id+".png";
        if(resources != null && resources.getEntry(entry) != null) {
            try(var input = resources.getInputStream(resources.getEntry(entry))) {
                var runtime = occupancy(id, ImageIO.read(input));
                if(local == null) {
                    fallback.add(id);
                    local=runtime;
                } else require(Arrays.equals(runtime,local), "Mismatched source mask "+path+
                        ". Supply unmodified 1.21.1 references or --textures pointing to an empty directory.");
            }
        }
        if(local==null) throw new IOException("No reference mask for "+id+
                ". Prepare Minecraft 1.21.1 resources via Gradle or specify --jar.");
        return new Mask(id,local);
    }

    private static Mask mask(String name) throws IOException {
        if(!sources.containsKey(name)) sources.put(name,read(name));
        return sources.get(name);
    }

    // Leather equipment uses a base and an overlay, just as its in-game item model does.
    private static Mask armorMask(String id) throws IOException {
        var base=mask(id);
        if(!id.startsWith("leather_")) return base;
        var trim=mask(id+"_overlay");
        var union=base.pixels.clone();
        for(int i=0;i<256;i++) union[i]|=trim.pixels[i];
        return new Mask(id+"+"+trim.id,union);
    }

    private static BufferedImage paint(Mask mask, Ink ink) {
        var img=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<16;y++) for(int x=0;x<16;x++)
            if(mask.has(x,y)) img.setRGB(x,y,ink.pixel(x,y));
        return img;
    }

    private static int validate(String id, Mask mask, BufferedImage image, boolean exact) {
        require(image.getWidth()==16 && image.getHeight()==16,"Invalid sprite size "+id);
        int count=0;
        for(int i=0;i<256;i++) {
            int alpha=image.getRGB(i%16,i/16)>>>24;
            require(alpha==0||alpha==255,"Translucent pixel "+id);
            require(alpha==0 || mask.pixels[i], id+" exceeds "+mask.id+" at "+i%16+","+i/16);
            if(exact) require((alpha!=0)==mask.pixels[i],id+" has a gap at "+i%16+","+i/16);
            if(alpha!=0)count++;
        }
        require(count>0,"Empty layer "+id);
        return count;
    }

    private static void layer(String name, Mask mask, BufferedImage image) {
        validate(name,mask,image,false);
        require(sprites.put(name,new Sprite(mask,image))==null,"Repeated sprite "+name);
    }

    // Detached parts share their source coordinates with assembled tools. Move only the
    // inventory model. GUI Y points up, while the first row of the sprite is at the top.
    record GuiOffset(float x, float y) {
        String display() {
            if (x == 0 && y == 0) return "";
            return "  \"display\": {\"gui\": {\"translation\": ["+x+", "+y+", 0]}},\n";
        }
    }

    static GuiOffset centerPart(String id, BufferedImage icon) {
        if (!(id.startsWith("core_") || id.endsWith("_sword_blade") || id.endsWith("_sword_guard")
                || id.endsWith("_axe_head") || id.endsWith("_pickaxe_head")
                || id.endsWith("_spear_head") || id.endsWith("_dagger_blade")
                || id.endsWith("_grip") || id.endsWith("long_shaft"))) return new GuiOffset(0,0);
        int left=16, top=16, right=-1, bottom=-1;
        for (int y=0;y<16;y++) for (int x=0;x<16;x++) {
            if ((icon.getRGB(x,y) >>> 24) == 0) continue;
            left=Math.min(left,x);
            right=Math.max(right,x);
            top=Math.min(top,y);
            bottom=Math.max(bottom,y);
        }
        require(right>=left && bottom>=top, "Empty part "+id);
        return new GuiOffset((15-left-right)*0.5f,(top+bottom-15)*0.5f);
    }

    private static void model(String id, String parent, String variants,String... layers) {
        var refs=new StringJoiner(",\n");
        for(int i=0;i<layers.length;i++) {
            require(sprites.containsKey(layers[i]),"Unresolved "+layers[i]);
            refs.add("    \"layer"+i+"\": \""+ITEM+layers[i]+"\"");
        }
        String pose="";
        if (layers.length==1 && parent.equals("generated") && pose.isEmpty())
            pose=centerPart(id,sprites.get(layers[0]).image).display();
        String json="{\n  \"parent\": \"minecraft:item/"+parent+"\",\n"+pose+"  \"textures\": {\n"+refs+"\n  }"+
                (variants.isBlank()?"":",\n  \"overrides\": [\n"+variants+"\n  ]")+"\n}\n";
        require(models.put(id,json)==null,"Repeated item model "+id);
    }

    private static void show(String id,Mask mask,BufferedImage image,String category) {
        validate(id,mask,image,false);
        require(atlas.put(id,new Preview(id,mask,image,category))==null,"Repeated preview "+id);
    }

    private static void single(String id,String folder, String parent,Mask mask,BufferedImage img) {
        String name=folder+"/"+id;
        layer(name,mask,img);
        model(id,parent,"",name);
        show(id,mask,img,folder);
    }

    private static int[] ramp(String colors) {
        return Arrays.stream(colors.split(" ")).mapToInt(s->0xff000000|Integer.parseInt(s,16)).toArray();
    }

    // Seven values of light, then an accent for seams, grain and mineral inclusions.
    private static final Map<String,int[]> PALETTES=new LinkedHashMap<>();
    static {
        PALETTES.put("iron",        ramp("242230 434356 777d92 a5afc0 d7dbdf f3f5f1 ffffff e6b872"));
        PALETTES.put("stone",       ramp("2a242a 493c3c 645755 837870 9e978a b7b3a6 d9d0be 9c7d51"));
        PALETTES.put("flint",       ramp("171627 302744 4f455e 756781 928998 bfb4c8 e7d9f2 d1bbef"));
        PALETTES.put("copper",      ramp("461f29 712d29 9a4534 c6613e e78556 f7956a ffdb9b 5cada0"));
        PALETTES.put("bronze",      ramp("342329 673b29 865329 b47736 d89c4b f4c570 ffeaa0 6ec9aa"));
        PALETTES.put("steel",       ramp("151623 253048 354867 516886 7995ac b8ccd6 e3fcfc ebbb74"));
        PALETTES.put("diamond",     ramp("0f3144 0a5162 09848a 13aea8 48dad2 92f8e4 e4ffff 8cf6ff"));
        PALETTES.put("gold",        ramp("542821 904420 bb7515 eaa81a ffda39 fff580 fffff0 35aa98"));
        PALETTES.put("netherite",   ramp("120f1b 241825 372733 503748 735566 9c8193 c9adb3 e29065"));
        PALETTES.put("frost_iron",  ramp("15224a 283e8a 3b6cbb 599edf 7adaff c4f2ff f6ffff a7eeff"));
        PALETTES.put("ember_steel", ramp("300f21 621827 a22a26 d44227 f56922 ffa237 ffe9a1 ffe44b"));
        PALETTES.put("leather",     ramp("26151a 45232a 6a3426 934628 b95c32 df904e ffb87a f9db84"));
        PALETTES.put("wooden",      ramp("2d1c1c 513126 70422b 996038 c0864f cd8a4f ffd789 6aab68"));
        PALETTES.put("violet_steel",ramp("160f32 372360 5735a2 754fda 9878f5 bda1ff ece1ff 80eaff"));
        PALETTES.put("dark_steel",  ramp("091322 112738 17394c 224962 336788 5b95ba 94d8ee 93d8ee"));
        PALETTES.put("white_gold",  ramp("223244 465961 6a989f 96d2d9 c4f5ef ecfff5 ffffff ffdc84"));
        PALETTES.put("red_gold",    ramp("480e26 7c1e32 b82e3c e94e42 ff8161 ffb577 fff4cd ffdb47"));
        PALETTES.put("violet_gold", ramp("381038 631e61 903292 be4bc3 e37dec f6adff ffeaff ffdf63"));
        PALETTES.put("dark_gold",   ramp("171017 332022 5a3a29 815931 ad813b daac5c ffe09a fff0b6"));
        PALETTES.put("royal",       ramp("210d1c 521829 923327 cc6824 f4a734 ffed90 fffbd6 ad1235"));
        PALETTES.put("regal",       ramp("160f26 2d284a 535383 707fac 81bec3 88ffd1 e7fff2 75e8b6"));
        PALETTES.put("hardwood",    ramp("321718 56211b 803324 a64d2c cb673a de8852 ffa864 ffca78"));
        PALETTES.put("ebony",       ramp("150f12 311e1b 4b3025 65432b 895b31 b47b49 d9ad6d f3c886"));
        PALETTES.put("chainmail",   ramp("1d202e 333341 4a4f63 6b7282 919daf b3bdcb e2e8f8 e8d4aa"));
        PALETTES.put("turtle",      ramp("113329 225434 38834b 54aa53 7fd86b aaf179 e7ffc0 e6db7f"));
        PALETTES.put("tin",         ramp("242634 495066 7e8da9 96b8c0 d6f2e6 effffa ffffff 96a7bc"));
    }
    private static final List<String> ALLOYS=List.of("violet_steel","dark_steel","white_gold","red_gold","violet_gold","dark_gold");
    private static final List<String> TIMBERS=List.of("hardwood","ebony");
    // Keep the order and exact binary fractions in sync with GearModels.
    private static final int FINISH_STEPS=32;
    private static final List<String> FINISHES=List.of("iron","stone","flint","copper","bronze",
            "steel","diamond","gold","netherite","frost_iron","ember_steel","wooden",
            "violet_steel","dark_steel","white_gold","red_gold","violet_gold","dark_gold","hardwood","ebony","royal","regal");
    // The catalogue can group related materials without changing predicate indices.
    private static final List<String> DISPLAY=List.of("wooden","hardwood","ebony","stone","flint","copper","bronze",
            "iron","steel","frost_iron","ember_steel","violet_steel","dark_steel","gold","white_gold","red_gold",
            "violet_gold","dark_gold","diamond","netherite","royal","regal");
    // Match GearModels.ACCENTS for the offline previews only.
    private static final int[] EXTRA_TINTS={0xefefe8,0xb7b3a6,0xbfb4d9,0xf7956a,0xf4c570,0xb4cdd1,
            0x92f8e4,0xffe55c,0x9c8193,0x7bcffa,0xff7729,0xcd8a4f,
            0xa98eff,0x5296bf,0x94f5ed,0xff7390,0xec91fc,0xc78635,0xde8050,0xa97243,0xffb548,0x83f5b6};
    private static final int[] GRIP=ramp("392e38 695166 b58f84 e7b997 ffe7d0 fff7e4 ffffff ffffce");
    private static final int[] ACCENT=ramp("282336 504759 83758c aaa6b6 d8d6dd f5f5f8 ffffff f7f3df");
    private static final int[] WOOD=PALETTES.get("wooden"), HIDE=PALETTES.get("leather"), GOLD=PALETTES.get("gold"),
            STEEL=PALETTES.get("steel"), WHITE=PALETTES.get("iron"), GREEN=PALETTES.get("turtle"),
            EMBER=PALETTES.get("ember_steel"), FROST=PALETTES.get("frost_iron");

    private static int[] color(String key) {
        return PALETTES.get(key.equals("golden")?"gold":key);
    }
    private static int edge(Mask mask,int x,int y,int inner) {
        if(!mask.has(x-1,y) || !mask.has(x,y-1)) return 1;
        if(!mask.has(x+1,y) || !mask.has(x,y+1)) return 0;
        return inner;
    }

    // Internal paint routes. 0..7 = primary, a..h = grip, A..H = binding, k..r = fourth part.
    // Routes are clipped to the silhouette before stamping; a part never moves or enlarges its pixels.
    private static final String CODES="01234567abcdefghABCDEFGHklmnopqr";
    private static BufferedImage route(Mask m,String[] rows,int channel,int[] palette) {
        return paint(m,(x,y)->{
            int index=CODES.indexOf(rows[y].charAt(x));
            require(index>=0,"Missing route on "+m.id+" at "+x+","+y);
            if(index/8!=channel) return 0;
            // The two tiny inset pegs belong to the detached wooden sword guard.
            if(channel==3 && index%8==5) {
                if(palette==WOOD) return palette[x==4?2:x==7?4:5];
                if(palette==color("hardwood") || palette==color("ebony"))
                    return palette[x==4?6:x==7?2:5];
            }
            return grain(palette,x,y,index%8);
        });
    }

    private static int tint(int argb,int tint) {
        int r=(argb>>>16&255)*(tint>>>16&255)/255;
        int g=(argb>>>8&255)*(tint>>>8&255)/255;
        int b=(argb&255)*(tint&255)/255;
        return 0xff000000|r<<16|g<<8|b;
    }

    private static BufferedImage combine(String id, Mask mask, int tint, String... names) {
        var out=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        int[] shades={0xffffff,0xeda963,0xfff1d9,tint};
        for(int i=0;i<names.length;i++) {
            var src=sprites.get(names[i]).image;
            for(int y=0;y<16;y++) for(int x=0;x<16;x++) {
                int c=src.getRGB(x,y);
                if(c==0) continue;
                require(out.getRGB(x,y)==0,"Overlapping layers on "+id);
                out.setRGB(x,y,tint(c,shades[i]));
            }
        }
        validate(id,mask,out,true);
        return out;
    }

    private static String variant(String property,String layer) {
        return "    {\"predicate\": {"+property+"}, \"model\": \""+ITEM+layer+"\"}";
    }
    private static final Map<String,String[]> ROUTE=Map.of(
        "sword",new String[]{
            ".............110",
            "............1650",
            "...........16630",
            "..........16530.",
            ".........15530..",
            "........16420...",
            "..kk...15430....",
            "..lqk.15430.....",
            "...lpk5430......",
            "...klqk30.......",
            "....Blpk........",
            "...aFClpk.......",
            "..aeb.klpk......",
            "00cb....kk......",
            "170.............",
            "000............."},
        "axe",new String[]{
            "................",
            ".........11.....",
            "........1650....",
            ".......16540....",
            "......15532lk...",
            "......1533loq...",
            ".......14lmoqk..",
            "........BFnpqk..",
            ".......aEA.kk...",
            "......aeb.......",
            ".....adb........",
            "....aeb.........",
            "...adb..........",
            "..aeb...........",
            "..ab............",
            "................"},
        "pickaxe",new String[]{
            "................",
            "................",
            "......11110.....",
            ".....156554210..",
            "......00004340..",
            "..........0140..",
            ".........BF0340.",
            "........aEA.040.",
            ".......adb..040.",
            "......aeb...040.",
            ".....adb....030.",
            "....aeb......0..",
            "...adb..........",
            "..aeb...........",
            "..ab............",
            "................"});

    // A single bevel follows the shaft axis. Keep longitudinal grain together,
    // especially on the narrow wooden sword and pick edges.
    private static int grain(int[] palette,int x,int y,int level) {
        if(level>=2 && (palette==WOOD || palette==color("hardwood") || palette==color("ebony"))) {
            int tone=Math.min(5,level);
            if(x+y==14 && x>=7 && x<=12) tone=Math.min(5,tone+1);
            if(x+y==17 && y<=7) tone=Math.max(2,tone-1);
            return palette[tone];
        }
        if(level>=3 && (palette==color("violet_steel")||palette==color("white_gold")
                ||palette==color("red_gold")||palette==color("violet_gold")||palette==color("dark_gold"))) {
            // Short bright seams inside the three cutting edges. Leave dark bevels intact.
            if(x+y==14 && x>=8 && x<=10 || x+y==11 && x>=7 && x<=9 || x==12 && y==6)
                return palette[7];
        }
        return palette[level];
    }

    // The centre pixels of the axe grip lie on x+y=16. Reflect the cutting side
    // across that diagonal, leaving the shared eye, binding and shaft in place.
    private static Mask twinMask(Mask axe) {
        boolean[] pixels=new boolean[256];
        for(int y=0;y<16;y++) for(int x=0;x<16;x++)
            pixels[y*16+x]=x+y<=16 ? axe.has(x,y) : axe.has(16-y,16-x);
        return new Mask("iron_axe mirrored",pixels);
    }

    private static String rearLayer(String finish) {
        return "fittings/axe_rear"+(finish.equals("iron") ? "" : "_"+finish);
    }

    private static void twinModels(StringJoiner variants,Mask mask,String grip,String tie) {
        for(int i=0;i<FINISHES.size();i++) {
            String front="fittings/"+FINISHES.get(i)+"_axe";
            for(int j=0;j<FINISHES.size();j++) {
                String rear=FINISHES.get(j);
                String id=i==j ? front : front+"_with_"+rear;
                String back=rearLayer(rear);
                model(id,"handheld","",front,grip,tie,back);
                variants.add(variant("\"the_ancient_souls:extra\": "+(j+1)/(float)FINISH_STEPS+
                        ", \"the_ancient_souls:finish\": "+i/(float)FINISH_STEPS,id));
                var image=combine(id,mask,0xffffff,front,grip,tie,back);
                if(i==j) show(id,mask,image,"assembled");
            }
        }
    }

    private static void weapons() throws IOException {
        require(FINISHES.size()==EXTRA_TINTS.length && FINISHES.size()<=FINISH_STEPS,"Unexpected finish count");
        require(FINISHES.size()==DISPLAY.size() && DISPLAY.containsAll(FINISHES),"Missing finish in preview");
        for(String tool:List.of("sword","axe","pickaxe")) {
            boolean sword=tool.equals("sword"), extra=!tool.equals("pickaxe");
            Mask m=mask("iron_"+tool);
            var code=ROUTE.get(tool);
            for(int y=0;y<16;y++) for(int x=0;x<16;x++) {
                require(m.has(x,y)==(code[y].charAt(x)!='.'),tool+" route mismatch "+x+","+y);
            }
            String grip="gear/"+tool+"_grip",tie="gear/"+tool+"_binding";
            String optional="fittings/"+(sword?"sword_guard":"axe_rear");
            layer(grip,m,route(m,code,1,GRIP));
            layer(tie,m,route(m,code,2,GRIP));
            boolean axe=tool.equals("axe");
            Mask twin=axe ? twinMask(m) : null;
            if(sword) layer(optional,m,route(m,code,3,ACCENT));
            var base=new StringJoiner(",\n");
            var extensions=new StringJoiner(",\n");
            for(int i=0;i<FINISHES.size();i++) {
                String finish=FINISHES.get(i);
                String id=finish+"_"+tool;
                String head="gear/"+id;
                int[] metal=color(finish);
                // The loose rendering is a crop at exactly the original coordinates.
                // Re-bevel the exposed join so the detached part has a finished edge.
                Mask loose=m.cut((x,y)-> {
                    int role=CODES.indexOf(code[y].charAt(x))/8;
                    if(sword) return role==0&&y<10;
                    return role==0||role==3;
                });
                var detached=paint(loose,(x,y)-> {
                    int index=CODES.indexOf(code[y].charAt(x));
                    if(loose.edge(x,y)) return metal[edge(loose,x,y,0)];
                    return mark(finish,metal,x,y,grain(metal,x,y,index%8));
                });
                String part=id+(sword?"_blade":"_head");
                boolean royalAxe=axe && finish.equals("royal");
                if(royalAxe) {
                    var both=twinMask(loose);
                    single(part,"gear","generated",both,paint(both,(x,y)->x+y<=16
                            ?detached.getRGB(x,y):detached.getRGB(16-y,16-x)));
                } else single(part,"gear","generated",loose,detached);

                var full=paint(m,(x,y)-> {
                    int index=CODES.indexOf(code[y].charAt(x));
                    if(index/8==3) {
                        // An unfitted hilt has a dark metal flange. An axe with one blade
                        // has a flat poll instead of a sharpened rear face.
                        if(sword) return metal[Math.min(4,index%8)];
                        if(m.edge(x,y)) return metal[0];
                        return metal[x+y<=16?3:2];
                    }
                    return index/8==0?mark(finish,metal,x,y,grain(metal,x,y,index%8)):0;
                });
                layer(head,m,full);
                var complete=combine(head,m,0xffffff,head,grip,tie);
                show(head,m,complete,"assembled");
                if(i==0) show("modular_"+tool,m,complete,"gear");
                else {
                    model(head,"handheld","",head,grip,tie);
                    base.add(variant("\"the_ancient_souls:finish\": "+i/(float)FINISH_STEPS,
                            royalAxe ? "fittings/royal_axe" : head));
                }
                if(!extra) continue;
                String alt="fittings/"+id;
                if(axe) {
                    layer(alt,twin,paint(twin,(x,y)->x+y<=16 ? full.getRGB(x,y) : 0));
                    layer(rearLayer(finish),twin,paint(twin,(x,y)->x+y>16 ? full.getRGB(16-y,16-x) : 0));
                    continue;
                }
                var surface=route(m,code,0,metal);
                surface.setRGB(1,14,metal[6]);
                layer(alt,m,surface);
                model(alt,"handheld","",alt,grip,tie,optional);
                extensions.add(variant("\"the_ancient_souls:extra\": 1, \"the_ancient_souls:finish\": "+i/(float)FINISH_STEPS,alt));
                show(alt,m,combine(alt,m,EXTRA_TINTS[i],alt,grip,tie,optional),"assembled");
            }
            if (sword) {
                base.add(variant("\"the_ancient_souls:finish\": "+22/(float)FINISH_STEPS,"gear/sepulchral_sword"));
                extensions.add(variant("\"the_ancient_souls:extra\": 1, \"the_ancient_souls:finish\": "+22/(float)FINISH_STEPS,"fittings/sepulchral_sword"));
            }
            if(axe) twinModels(extensions,twin,grip,tie);
            String overrides=base.toString()+(extra?",\n"+extensions:"");
            model("modular_"+tool,"handheld",overrides,"gear/iron_"+tool,grip,tie);
        }
    }


    // Dedicated 16 px cutouts for loose components and alternate silhouettes.
    private static BufferedImage glyph(int[] colors, String... rows) {
        require(rows.length<=16,"Icon too tall");
        var image=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<rows.length;y++) {
            String row=rows[y];
            require(row.length()<=16,"Icon too wide: "+row);
            for(int x=0;x<row.length();x++) if(row.charAt(x)!='.')
                image.setRGB(x+(16-row.length())/2,y+(16-rows.length)/2,colors[Character.digit(row.charAt(x),16)]);
        }
        return image;
    }

    private static void independent(String id,String folder,BufferedImage image) {
        single(id,folder,"generated",new Mask("cut:"+id,occupancy(id,image)),image);
    }

    // Both icon generators share this heavier articulated shell and override key.
    static BufferedImage heavyArmor(String slot,int[] metal) {
        int[] colors=Arrays.copyOf(metal,10);
        colors[8]=0xff532f29;
        colors[9]=0xffffc960;
        return switch(slot) {
            case "helmet" -> glyph(colors,
                ".....0000.....","...00544500...","..0544554430..",".054445543320.",
                ".044345543320.","05455599554430","04322244222120","03000033000020",
                "04342133123230","04324133132320",".032413313220.",".032323323220.",
                "..0123223210..","....011110....");
            case "chestplate" -> glyph(colors,
                "....000..000....",".00005400430000.","0544355443323430","0543443994322320",
                "0431355444331210","0320455444332020","0120433443322010",".00033455432200.",
                "...0433223320...","...0323443220...","...0291881920...","..043339933220..",
                "..032211112210..","...0000000000...");
            case "leggings" -> glyph(colors,
                "..0000000000..",".044399993320.",".028843328820.","05444322333220",
                "04332044023220","03220433402210","04320322302220",".034201102320.",
                ".04440..03330.",".05230..04320.",".04320..03220.",".02320..02210.",
                ".03430..02320.","..000....000..");
            case "boots" -> glyph(colors,
                ".000000..000000.",".054430..044330.",".043320..033220.",".039920..029920.",
                ".043220..032220.",".033320..022320.",".054430..044330.","0544330..0334320",
                "0433220..0223320","0322110..0112220","0000000..0000000");
            default -> throw new IllegalArgumentException(slot);
        };
    }

    static String heavyOverride(String path) {
        return variant("\"the_ancient_souls:heavy\": 1",path);
    }

    private static void plated(String id,Mask shape,BufferedImage base,String slot,int[] metal) {
        String heavy="armor/heavy/"+id;
        var shell=heavyArmor(slot,metal);
        layer(heavy,new Mask("heavy:"+slot,occupancy(id,shell)),shell);
        model(heavy,"generated","",heavy);
        layer("armor/"+id,shape,base);
        model(id,"generated",heavyOverride(heavy),"armor/"+id);
        show(id,shape,base,"armor");
    }

    // Loose blades use a larger blank than the socket on the assembled weapon.
    // Material marks are continuous facets, so they survive reduction to a 16px slot.
    private static int mark(String mat,int[] p,int x,int y,int base) {
        int s=x+y,d=x-y;
        return switch(mat) {
            case "wooden" -> s==15||s==19?p[2]:base;
            case "hardwood" -> (s==14||s==18)&&d>0?p[5]:base;
            case "ebony" -> s==16||s==12?p[7]:s==15?p[1]:base;
            case "stone" -> d==3||d==4&&s<15?p[2]:base;
            case "flint" -> (d>=1&&d<=5&&s<=15||d>=8&&s>=15)?p[5]:d==6?p[1]:base;
            case "netherite" -> d==3||d==4?p[7]:s==14?p[4]:base;
            case "copper" -> d>=4&&d<=6?p[7]:d==3?p[1]:base;
            case "bronze" -> d==2||d==3?p[6]:d==1?p[2]:base;
            case "dark_steel","steel","violet_steel","frost_iron","ember_steel" ->
                    s==15||s==16?p[5]:s==17?p[1]:base;
            case "royal","regal" -> Math.abs(s-15)+Math.abs(d-4)<=3?p[7]:s==15?p[5]:base;
            case "white_gold","red_gold","dark_gold","violet_gold" -> d>=1&&d<=3||s==13?p[7]:base;
            default -> base;
        };
    }

    private static void looseBlades() {
        for(String mat:FINISHES) {
            int[] p=color(mat);
            for(String form:List.of("dagger_blade","spear_head","sword_guard")) {
                var image=switch(form) {
                    case "dagger_blade" -> glyph(p,
                            "..........00",".......00530",".....0065430","....06554320",
                            "...065443210","..065443320.",".065443320..",".03443320...",
                            "..033220....",".020000.....","0420........","030.........");
                    case "spear_head" -> glyph(p,
                            ".....0.....","....060....","....050....","...06530...",
                            "...05430...","..0654320..",".065544320.",".054543320.",
                            "05434533220","03202420210","00.05530.00","...03220...",
                            "...05430...","....000....");
                    default -> glyph(p,
                            "00..........00","0540......0540","04530000004320",
                            ".0455544554320","..00325742300.","....043320....",
                            ".....0000.....");
                };
                for(int y=0;y<16;y++) for(int x=0;x<16;x++) {
                    int rgb=image.getRGB(x,y);
                    if(rgb==0||rgb==p[0]) continue;
                    if(form.equals("sword_guard")) {
                        int d=Math.abs(2*x-15);
                        if(d<=3) image.setRGB(x,y,d==1?p[7]:p[2]);
                        else if(d>=9) image.setRGB(x,y,mat.endsWith("gold")?GOLD[5]:p[5]);
                        else if(mat.endsWith("steel")) image.setRGB(x,y,p[3]);
                    } else image.setRGB(x,y,mark(mat,p,x,y,rgb));
                }
                independent(mat+"_"+form,form.equals("sword_guard")?"fittings":"forged",image);
            }
        }
        for(String id:List.of("short_grip","bone_short_grip","steel_short_grip","frost_iron_short_grip",
                "steel_grip","frost_iron_grip","long_shaft","bone_long_shaft","steel_long_shaft",
                "frost_iron_long_shaft","rime_long_shaft")) {
            int[] p=id.startsWith("bone")?LINEN:id.startsWith("steel")?STEEL:id.startsWith("frost")?FROST:
                    id.startsWith("rime")?AETHER:WOOD;
            boolean bone=id.startsWith("bone"), rime=id.startsWith("rime");
            int[] c=Arrays.copyOf(p,12);
            c[8]=HIDE[1]; c[9]=HIDE[4]; c[10]=bone?LINEN[6]:rime?AETHER[6]:GOLD[5]; c[11]=HIDE[2];
            var handle=id.endsWith("long_shaft")?glyph(c,
                    "...........00.","..........0a40",".........05420","........08220.",
                    ".......05480..","......05420...",".....05420....","....05420.....",
                    "...08920......","..089b0.......",".089b0........","0a2b0.........",
                    "0420..........",".00..........."):
                id.endsWith("short_grip")?glyph(c,
                    ".....000...","....0a430..","....084430.","...0988420.",
                    "..0589b820.",".0589b800..","0899b80....","04bb80.....","03440......",".000......."):
                glyph(c,"......00.....","......040....","......05400..",".....0544530.",
                        "....05480530.","...089200430.","..089b0..020.",".089b0....0..",
                        "0a2b0........","0440.........",".00..........");
            if(bone) {
                handle.setRGB(1,12,LINEN[1]); handle.setRGB(1,13,LINEN[4]);
                handle.setRGB(2,13,LINEN[2]);handle.setRGB(3,13,LINEN[1]);
            }
            if(rime) for(int i=5;i<=8;i++) handle.setRGB(i,15-i,AETHER[6]);
            independent(id,"forged/loose",handle);
        }
    }
    private static void armor() throws IOException {
        for(String mat:List.of("leather","chainmail","iron","golden","diamond","netherite",
                               "frost_iron","ember_steel","turtle")) {
            String source=mat.endsWith("steel")||mat.equals("frost_iron")?"iron":mat;
            for(String slot:List.of("helmet","chestplate","leggings","boots")) {
                if(mat.equals("turtle")&&!slot.equals("helmet")) continue;
                Mask outer=armorMask(source+"_"+slot);
                int[] palette=color(mat);
                for(boolean core:List.of(true,false)) {
                    Mask shape=core?outer.cut((x,y)->switch(slot) {
                        case "helmet" -> y<=8;
                        case "chestplate" -> x>=3 && x<=12 && y>=4 && y<=12;
                        case "leggings" -> y<=7;
                        default -> y>=6;
                    }):outer;
                    var surface=paint(shape,(x,y)->{
                        int d=Math.min(x,15-x);
                        boolean left=x<8;
                        if(shape.edge(x,y)) return palette[edge(shape,x,y,0)];
                        int light=left?4:3;
                        if(mat.equals("chainmail")) light=(y==6 || y==9)?2:(left?4:3);
                        switch(slot) {
                            case "helmet" -> {
                                if(!core&&y==9&&d>=5) return palette[0];
                                if(!core&&y==8&&d>=5) return palette[d==7?3:1];
                                if(y==7 && d>=5) return GOLD[d==7?5:2];
                                if(d==7) return palette[left?6:3];
                                if(d==6) return palette[left?3:2];
                                if(y==5&&left) return palette[6];
                                if(y>7) return palette[left?3:2];
                            }
                            case "chestplate" -> {
                                int row=y-Math.max(0,d-4)/2;
                                if(!core && d<=3 && y==4) return palette[left?6:4];
                                if(!core && d==4 && y<=6) return palette[1];
                                if(!core && y>=11) return y==11?HIDE[1]:d==7?GOLD[4]:HIDE[3];
                                if(row==6) return palette[left?6:5];
                                if(row==8) return palette[2];
                                if(d==7&&y>=7&&y<=8) return GOLD[left?5:3];
                                if(row>=9) return palette[left?3:2];
                            }
                            case "leggings" -> {
                                if(y==4) return d>=7?GOLD[left?5:3]:HIDE[2];
                                if(y==5 && d>=7) return HIDE[1];
                                if(y>=8 && d==5) return palette[2];
                                if(y==9||y==10) return palette[(y==9?5:3)+(left?1:0)];
                                if(y==11) return palette[1];
                            }
                            case "boots" -> {
                                if(!core&&y==5) return GOLD[d==4?5:3];
                                if(!core&&y==6) return HIDE[1];
                                if(y==8) return palette[2];
                                if(y==10) return palette[d==3?6:left?5:4];
                                if(y>=11) return HIDE[2];
                                if(d==5) return palette[2];
                            }
                        }
                        return palette[light];
                    });
                    if(core) single("core_"+mat+"_"+slot,"armor","generated",shape,surface);
                    else plated("fitted_"+mat+"_"+slot,shape,surface,slot,palette);
                }
            }
        }
    }

    private static int shaft(int x,int y,int diagonal,int[] palette) {
        int sum=x+y;
        return palette[sum<diagonal?1:sum>diagonal?0:(x&3)==1?5:3];
    }
    private static final Map<String,Preview> cuts=new HashMap<>();
    private static void tools() throws IOException {
        for(String mat:List.of("wooden","hardwood","ebony","stone","iron","golden","diamond","netherite")) {
            int[] p=color(mat);
            boolean timber=TIMBERS.contains(mat);
            for(String kind:List.of("hoe","shovel")) {
                String tool=mat+"_"+kind;
                Mask m=mask(timber?"wooden_"+kind:tool);
                boolean shovel=kind.equals("shovel");
                for(boolean core:List.of(false,true)) {
                    Mask bit=m.cut((x,y)->shovel?x-y>=3:y<=5);
                    Mask shape=core?bit:m;
                    var image=paint(shape,(x,y)->{
                        if(!bit.has(x,y)) {
                            if(shovel?x-y>=0:y<=7) return shaft(x,y,16,GOLD);
                            return shaft(x,y,16,timber?p:WOOD);
                        }
                        int light=shovel ? (x+y==15?6:x+y==16?4:x+y<=16?5:3)
                                : (y<=3?5:y==4?3:2);
                        int shade=edge(bit,x,y,light);
                        return bit.edge(x,y)?p[shade]:mark(mat,p,x,y,timber?grain(p,x,y,shade):p[shade]);
                    });
                    if(core) {
                        // The mounted bit retains the original cut; the loose blank faces the player.
                        String part="core_"+tool;
                        cuts.put(part,new Preview(part,shape,image,"tools"));
                        var blank=shovel?glyph(p,
                                "..000000..",".06555430.","0655444330","0544543320",
                                "0443423320","0343423320","0233423220",".02243220.",
                                "..004300..","...0320...","...0000..."):
                                glyph(p,"..00000000..",".06555443300","054443222430",
                                        "043220001220","03200...0540","030.....0000","00..........");
                        for(int y=0;y<16;y++) for(int x=0;x<16;x++) {
                            int v=blank.getRGB(x,y);
                            if(v!=0&&v!=p[0]) blank.setRGB(x,y,mark(mat,p,x,y,v));
                        }
                        independent(part,"tools",blank);
                    } else single("fitted_"+tool,"tools","handheld",shape,image);
                }
            }
        }
        for(String tool:List.of("bow","crossbow","fishing_rod","brush","trident","shears","mace")) {
            String reference=tool.equals("crossbow")?"crossbow_standby":tool;
            Mask frame=mask(reference);
            Mask part=switch(tool) {
                case "bow" -> frame.cut((x,y)->x+y<16);
                case "crossbow" -> frame.cut((x,y)->x+y<=13);
                case "fishing_rod" -> mask("fishing_rod_cast").cut((x,y)->y<10);
                case "brush" -> frame.cut((x,y)->x-y>=0);
                case "trident" -> frame.cut((x,y)->x>=y);
                case "shears" -> frame.cut((x,y)->y<=8);
                case "mace" -> frame.cut((x,y)->x>=8||y<=7);
                default -> frame.cut((x,y)->!frame.edge(x,y));
            };
            single("core_"+tool,"tools","generated",part,toolImage(tool,part,true));
            String parent=switch(tool) {
                case "bow","crossbow","fishing_rod" -> tool;
                case "shears" -> "generated";
                default -> "handheld";
            };
            Map<String,String> states=new LinkedHashMap<>();
            if(tool.equals("bow")||tool.equals("crossbow")) {
                String pulling="\"pulling\": 1";
                states.put(tool+"_pulling_0",pulling);
                states.put(tool+"_pulling_1",pulling+", \"pull\": "+(tool.equals("bow")?"0.65":"0.58"));
                states.put(tool+"_pulling_2",pulling+", \"pull\": "+(tool.equals("bow")?"0.9":"1"));
            }
            if(tool.equals("crossbow")) {
                states.put("crossbow_arrow","\"charged\": 1");
                states.put("crossbow_firework","\"charged\": 1, \"firework\": 1");
            }
            if(tool.equals("fishing_rod")) states.put("fishing_rod_cast","\"cast\": 1");
            var variants=new StringJoiner(",\n");
            for(String state:states.keySet()) {
                String id="animated/"+state;
                Mask pose=mask(state);
                single(id,"tools",parent,pose,toolImage(state,pose,false));
                variants.add(variant(states.get(state),id));
            }
            String id="fitted_"+tool, path="tools/"+id;
            var image=toolImage(tool,frame,false);
            layer(path,frame,image);
            model(id,parent,variants.toString(),path);
            show(id,frame,image,"tools");
        }
    }

    private static BufferedImage toolImage(String name,Mask m,boolean core) {
        return paint(m,(x,y)->{
            int sum=x+y,d=x-y;
            if(name.startsWith("crossbow")) {
                if(!name.equals("crossbow")&&(name.endsWith("arrow")||name.endsWith("firework"))
                        && d>=-1&&d<=1 && x<=9) {
                    if(x<=5) return (name.endsWith("arrow")?WHITE:EMBER)[d==0?6:3];
                    return WOOD[d==0?5:1];
                }
                if(!core&&Math.abs(d)<=2) return (sum<=17?STEEL:WOOD)[edge(m,x,y,d==0?5:3)];
                if(!core&&sum>13) return WHITE[2];
                if(Math.abs(d)<=4) return GOLD[edge(m,x,y,4)];
                return HIDE[edge(m,x,y,5)];
            }
            if(name.startsWith("bow")) {
                if(!name.equals("bow")&&Math.abs(d)<=1&&x>=3) {
                    if(x<=4) return WHITE[d==0?6:2];
                    return WOOD[d==0?5:1];
                }
                if(sum>=16&&Math.abs(d)<=10) return WHITE[2];
                int[] p=Math.abs(d)<3?HIDE:Math.abs(d)<5||Math.abs(d)>10?GOLD:WOOD;
                return p[edge(m,x,y,sum<=11?5:3)];
            }
            if(name.startsWith("fishing_rod")) {
                if(sum>=19) return y>=13?WHITE[1]:STEEL[2];
                if(x>=6&&x<=8&&y>=11) return GOLD[edge(m,x,y,4)];
                return (y>9?HIDE:WOOD)[edge(m,x,y,sum==16?5:3)];
            }
            return switch(name) {
                case "mace" -> {
                    if(x<8&&y>7) yield shaft(x,y,15,STEEL);
                    if(d==3||d==4) yield GOLD[edge(m,x,y,d==3?2:5)];
                    if(d<3) yield STEEL[edge(m,x,y,3)];
                    yield WHITE[edge(m,x,y,(sum<=13?5:sum<=16?3:2))];
                }
                case "brush" -> {
                    if(d<0) yield WOOD[edge(m,x,y,sum==14?5:3)];
                    if(d<=3) yield color("copper")[edge(m,x,y,d==2?5:3)];
                    yield WHITE[edge(m,x,y,(sum%3==0?5:3))];
                }
                case "trident" -> {
                    if(x<y) yield shaft(x,y,15,color("diamond"));
                    if(d==3||d==4) yield GOLD[edge(m,x,y,4)];
                    yield color("diamond")[edge(m,x,y,5)];
                }
                default -> {
                    if(!core&&y==9) yield GOLD[3];
                    yield (y<=8?WHITE:HIDE)[edge(m,x,y,sum<15?5:3)];
                }
            };
        });
    }

    private static final int[] LINEN=ramp("40333c 60504d 927562 b49a78 d7c099 f7e1b8 fff9e5 ffb463");
    private static final int[] INK=ramp("19132d 301d54 4c2b7e 7543a9 9a63dc d79df9 fce8ff ffd275");
    private static void item(String id,String source,Ink ink) throws IOException {
        Mask shape=mask(source);
        single(id,"materials","generated",shape,paint(shape,ink));
    }

    private static void materials() throws IOException {
        // Two pieces of sawn stock. Both end grain and the seam between boards stay
        // legible at inventory size, even with ebony's much darker palette.
        String[] boards={
                "................",
                ".........11.....",
                ".......11560....",
                ".....11555430...",
                "...11554444330..",
                "..1554465443320.",
                ".1766544333210..",
                "..1643222100....",
                "...1310004510...",
                "..150045554320..",
                ".174655332110...",
                "..1543322110....",
                "...14521100.....",
                "....12100.......",
                ".....00.........",
                "................"};
        Mask plank=mask("netherite_scrap");
        for(int y=0;y<16;y++) for(int x=0;x<16;x++)
            require(plank.has(x,y)==(boards[y].charAt(x)!='.'),"Sawn wood silhouette at "+x+","+y);
        for(String wood:TIMBERS) item(wood,plank.id,(x,y)->color(wood)[boards[y].charAt(x)-'0']);
        Mask horn=mask("goat_horn");
        int[] hornRamp=ramp("362435 593b37 7a5140 97684b bc8a57 dbb471 f1d696 ffeeb9");
        item("hard_horn",horn.id,(x,y)->{
            if(horn.edge(x,y)) return hornRamp[edge(horn,x,y,0)];
            // Follow the curve around the hollow root. Growth bands narrow towards the tip.
            if(y<=6 && x<=6) return hornRamp[y<=4 ? 6 : x==4 ? 0 : 2];
            int ring=x<6 ? y : x>9 ? x-y/2 : x+y/2;
            int shade=switch (Math.floorMod(ring,4)) { case 0 -> 2; case 1 -> 6; default -> 4; };
            return hornRamp[y>11 ? Math.max(2,shade-2) : Math.min(7,shade+(x>=11?1:0))];
        });
        Mask coil=mask("string");
        int[] tendon=ramp("582d32 81433a 995538 b96546 da875e edae75 f5cb94 ffe0af");
        item("sinew",coil.id,(x,y)->{
            // A narrow coil needs some light edge pixels, otherwise a one-pixel fold goes dark.
            if(!coil.has(x,y-1)) return tendon[(x+y)%3==0?7:5];
            if(!coil.has(x,y+1)) return tendon[(x+y)%4==0?1:0];
            return tendon[x<6?4:3];
        });
        Mask shard=mask("amethyst_shard");
        single("aether_crystal","minerals","generated",shard,paint(shard,(x,y)->{
            int ridge=x+y, facet=x-y;
            if (shard.edge(x,y)) return AETHER[ridge<14?1:0];
            if (ridge==13 && facet>0 || ridge==16 && facet==-4) return AETHER[6];
            if (ridge==14 || (ridge==17 && facet<0)) return AETHER[facet>0?5:4];
            if (ridge<=12) return AETHER[facet>3?4:3];
            if (facet==-6 || facet==5) return AETHER[7];
            return AETHER[ridge<16?3:2];
        }));
        Mask bar=mask("iron_ingot");
        var bars=new ArrayList<>(List.of("tin","steel","bronze","ember_steel","frost_iron"));
        bars.addAll(ALLOYS);
        bars.add("royal");
        bars.add("regal");
        for(String metal:bars) {
            int[] p=color(metal);
            item(metal+"_ingot",bar.id,(x,y)->{
                int slope=x+3*y;
                if(!bar.edge(x,y)) {
                    // Steel is cold folded. Gold has a diagonal rolled face. The two
                    // sovereign alloys have a contrasting crown and a stepped seal.
                    if(metal.equals("royal")||metal.equals("regal")) {
                        int u=Math.abs(2*x-15);
                        if(metal.equals("royal") && (y==8&&u<=5||y==7&&(u==1||u==5))) return p[7];
                        if(metal.equals("regal") && u+2*Math.abs(y-7)==5) return p[7];
                        if(y==9&&u<=5) return p[1];
                    } else if(metal.endsWith("gold")) {
                        if(x-y==0||x-y==1) return p[7];
                        if(x-y==2) return p[2];
                    } else if(metal.endsWith("steel")||metal.equals("frost_iron")) {
                        if(slope>=26&&slope<=28) return p[1];
                        if(slope>=23&&slope<26) return p[6];
                        if(x==7&&y>=7&&y<=9) return p[7];
                    }
                }
                if(bar.edge(x,y)) return p[edge(bar,x,y,0)];
                if(x-y<-4) return p[x-y==-5?2:3];
                if(slope>=28) {
                    if(x==10&&y==7||x==9&&y==8) return p[7];
                    return p[slope<30?4:slope<33?3:2];
                }
                if(slope>=25) return p[6];
                if(x+y==12||x+y==13) return p[5];
                return p[slope<=19?5:4];
            });
        }
        Mask dust=mask("gunpowder");
        var blends=new ArrayList<>(List.of("steel","bronze","ember_steel"));
        blends.addAll(ALLOYS);
        for(String metal:blends) {
            int[] p=color(metal);
            int[] base=switch(metal) {
                case "bronze" -> color("copper");
                case "steel" -> WHITE;
                case "violet_steel","dark_steel" -> STEEL;
                default -> GOLD;
            };
            item(metal+"_blend",dust.id,(x,y)->{
                if(dust.edge(x,y)) return p[edge(dust,x,y,0)];
                // Loose stock separates into a lit crest and two darker slopes.
                // A single patch of the parent metal stays visible in the mix.
                if(metal.endsWith("gold")&&x>=7&&x<=11&&y>=9&&y<=11)
                    return base[y==9?6:y==10?4:2];
                if(metal.endsWith("steel")&&x>=9&&y>=8&&y<=10)
                    return STEEL[y==8?6:y==9?4:2];
                if(y>=8 && y<=10 && x>=13-y && x<=15-y)
                    return base[y==8?5:3];
                if(y==7 && x>=8 && x<=9 && ALLOYS.contains(metal)) return p[7];
                if(y>=11) return p[x<8?3:2];
                if(x>9 || (x>=8 && y>=9)) return p[x>=11?2:3];
                return p[x+y<=13?5:4];
            });
        }
        Mask ore=mask("raw_iron");
        for(String metal:List.of("tin","frost_iron")) {
            int[] p=color(metal);
            item("raw_"+metal,ore.id,(x,y)->{
                if(ore.edge(x,y)) return p[edge(ore,x,y,0)];
                int[] stone=color("stone");
                // Host rock at the exposed ends. The raised left chunk overlaps
                // a smaller right facet, with an unbroken dark cleavage plane.
                if(y>=9 && x<7) return stone[x+y<15?4:y<11?3:2];
                if(x>=9 && y<=6) return stone[x+y<15?4:y<6?3:2];
                if(metal.equals("frost_iron")&&x+y>=13&&x+y<=16)
                    return p[x+y==13?1:x+y==14?6:x+y==15?4:2];
                int split=8-Math.max(0,y-5)/2;
                if(x==split) return p[2];
                if(x<split) return p[x+y<=7?6:x+y<=10?5:x<5?4:3];
                return p[y<=8?5:x+y<20?4:3];
            });
        }
        for(String id:List.of("rock_shell","frost_plate","ember_scale","wind_membrane")) {
            int[] p=switch(id) {
                case "rock_shell" -> color("stone");
                case "frost_plate" -> FROST;
                case "ember_scale" -> EMBER;
                default -> color("diamond");
            };
            Mask m=mask(id.equals("wind_membrane")?"phantom_membrane":"armadillo_scute");
            item(id,m.id,(x,y)->{
                if(id.equals("rock_shell")&&!m.edge(x,y)) {
                    int u=Math.abs(2*x-15);
                    if(y==7+u/3) return p[6];
                    if(y==8+u/3) return p[1];
                }
                int scale=(Math.abs(x-7)+y*2)%7;
                return p[edge(m,x,y,scale==6?2:scale<=1?5:x<8?4:3)];
            });
        }
        Mask orb=mask("fire_charge");
        item("ember_core",orb.id,(x,y)->{
            int center=Math.abs(x-7)+Math.abs(y-8);
            if(orb.edge(x,y)) return EMBER[edge(orb,x,y,0)];
            if(center<=2||x==8&&y==5) return GOLD[6];
            if(center<=4) return GOLD[center<4?5:3];
            return EMBER[x+y<=13?5:x+y<=17?4:3];
        });
        independent("stone_blank","materials",glyph(
                ramp("292535 504750 71666a 8c8278 b2a58e cfbfa5 f2e6ce 94724c"),
                ".......0000..",".....0055520.","...005654320.","..0544544320.",
                ".054324332210","0543242223210","043342555320.","03243544220..",
                ".032545310...",".0155420.....","..01100......","...00........"));
        independent("plant_fiber","materials",glyph(
                ramp("31261b 756030 b08e3d d6bb61 fde69a fff4c4 3d572c 82994d"),
                ".........60..70",".......6704.670","......704540740",".....704543430.",
                "....670354340..",".....0434340...","....0043400....","...04700670....",
                "..034077000....",".0344704450....","0344045340.....","024035440......",
                ".0.04340.......","..0430.........","..00..........."));
        independent("fire_drill","materials",glyph(
                ramp("261a1d 523529 844728 ae6932 dc9d4e ffd38a 8a8487 d9e3ef"),
                "...........00",".........0070","........0760.",".......0440..",
                "......0540...",".....0230....","....0540.....","...0540......",
                "...040.......","..040...000..","..4000005430.","00455543320..",
                "0533222000...",".00000......."));
    }
    private static void supplies() throws IOException {
        Mask jar=mask("honey_bottle");
        for(String id:List.of("clay_flask","flask","raw_water","clean_water")) {
            int[] p=id.equals("clay_flask")?LINEN:HIDE;
            int[] fluid=switch(id) {
                case "clean_water" -> FROST;
                case "raw_water" -> ramp("192c2e 294c51 3d7165 568876 72aa93 97c79d bbeeb8 ae8536");
                default -> p;
            };
            item(id,jar.id,(x,y)->{
                if(jar.edge(x,y)) return p[edge(jar,x,y,0)];
                if(id.equals("clay_flask")) {
                    if(y<5) return HIDE[1];
                    if(y==10&&x>=5&&x<=8||x==9&&y==9) return HIDE[3];
                }
                if(y<=4) return WOOD[4];
                if(y<=7) return GOLD[4];
                if(y==8) return LINEN[x<=8?5:3];
                if(id.equals("clean_water")&&Math.abs(x-9)+Math.abs(y-10)<=1) return 0xfff4ffff;
                if(id.equals("raw_water")&&y>=11+(x<9?1:0)) return y==12?HIDE[4]:HIDE[2];
                if(id.equals("flask")&&y==10) return GOLD[x<7?6:4];
                if(x==6&&y<12) return fluid[6];
                return fluid[y==9?5:y>=12?2:x<=8?4:3];
            });
        }
        Mask wrap=mask("paper");
        item("pain_patch",wrap.id,(x,y)->{
            if(wrap.edge(x,y)) return HIDE[edge(wrap,x,y,0)];
            int d=Math.abs(2*x-15)+Math.abs(2*y-15);
            if(d<=4) return GOLD[x+y<=14?6:x<=7?4:3];
            if(d<=8) return GREEN[x+y<=14?5:3];
            return LINEN[x+y<=14?6:x+y<=18?5:4];
        });
        independent("bandage","materials",glyph(
                ramp("372531 795044 b89073 d6b69c ffe4bf fff9d9 a5292d e94b33"),
                "......00000...","....00554430..","..00555544430.",".055550003430.",
                "0555404440230.","0544303230240.","0544302120240.","0444302220340.",
                ".033320003350.","..022221023540","...0000..02340","..........000."));
        independent("field_patch","materials",glyph(
                ramp("291b26 583533 905035 cb753e e7a95e fce59c 8594a0 d2dfd8"),
                "...00000000...","..0554444430..",".043222222330.",
                "04310000001330","04310677601330","03210766701220",
                "02110722701120","02110677601120","01321000012310",
                "01343222224310",".012222222210.","..0000000000.."));
        Mask root=mask("carrot");
        item("baked_carrot",root.id,(x,y)->{
            if(x>=10&&y<=5) return HIDE[edge(root,x,y,4)];
            if((x-y==0||x-y==5)&&!root.edge(x,y)) return HIDE[1];
            return color("copper")[edge(root,x,y,(x-y+16)%5==0?2:x+y<16?5:4)];
        });
        Mask stew=mask("rabbit_stew");
        item("hunter_stew",stew.id,(x,y)->{
            if(stew.edge(x,y)) return WOOD[edge(stew,x,y,0)];
            if(y<=9) {
                if(x<=5) return GREEN[y<=7?5:3];
                if(x>=10) return LINEN[y<7?6:3];
                return y==7?HIDE[1]:EMBER[x<8?5:3];
            }
            return WOOD[y==10?5:y>=12?2:3];
        });
        int[] pumpkin=ramp("612b18 8b401a b75719 db7516 f49624 ffb23d ffd16a fff1aa");
        item("pumpkin_soup",stew.id,(x,y)->{
            if(stew.edge(x,y)) return WOOD[edge(stew,x,y,0)];
            if(y>=10) {
                if(y==10) return WOOD[x<8?5:4];
                if(y>=12) return WOOD[x<7?3:2];
                return WOOD[x<6?4:x<10?3:2];
            }
            if((x==7 && y==6)||(x==8 && y==5)||(x==9 && y==5)) return GREEN[x==9?3:5];
            if(y>=6&&y<=8&&x>=4&&x<=11&&x%3==1) return pumpkin[2];
            if((y==7 && (x==5 || x==6 || x==10)) || (y==8 && x>=7 && x<=9))
                return pumpkin[7];
            return pumpkin[y==9?2:x+y<11?6:x+y<16?5:x+y<19?4:3];
        });
        Mask book=mask("book");
        item("enchantment_ledger",book.id,(x,y)->{
            if(book.edge(x,y)) return INK[edge(book,x,y,0)];
            if(x+2*y>=28) return LINEN[x+2*y>=33?3:5];
            if(y-x>=5) return GOLD[y-x==6?5:2];
            if(Math.abs(x-8)+Math.abs(y-6)==3) return GOLD[x<8?5:3];
            if(Math.abs(x-8)+2*Math.abs(y-6)<=2) return FROST[x<9?6:4];
            return INK[y-x>=3?2:x+2*y<18?4:3];
        });
    }

    private static void accessory(String id,Mask m,Ink ink) {
        single(id,"accessories","generated",m,paint(m,ink));
    }

    private static final int[] AETHER=ramp("143044 204c59 317785 4eaaa9 90dbca b0f6e4 fff3b8 e5c778");

    private static void accessories() throws IOException {
        Mask circle=mask("snowball");
        for(String id:List.of("hearth_ring","breeze_ring","antidote_ring","stride_ring")) {
            int[] gem=switch(id) {
                case "hearth_ring" -> EMBER;
                case "breeze_ring" -> FROST;
                case "antidote_ring" -> GREEN;
                default -> color("violet_steel");
            };
            Mask band=circle.cut((x,y)-> {
                int d=Math.abs(2*x-15);
                if(y<=6) return switch(id) {
                    case "hearth_ring" -> d<=5 || y>=5;
                    case "breeze_ring" -> d<=3 || y>=4;
                    case "antidote_ring" -> d+2*Math.abs(y-5)<=7 || y==6;
                    default -> d<=3 || d>=7 || y>=5;
                };
                return d*d+(2*y-17)*(2*y-17)>30;
            });
            accessory(id,band,(x,y)-> {
                if(y<=6 && Math.abs(2*x-15)<=5) {
                    if(band.edge(x,y)) return gem[0];
                    if(x==6 && y==4 || x==7 && y==3) return gem[6];
                    return gem[y==6?2:x+y<=11?5:x<=8?4:3];
                }
                if(band.edge(x,y)) return GOLD[edge(band,x,y,0)];
                if(y==7 || y==10) return gem[x<8?5:3];
                return GOLD[x<6?5:y>=11?3:4];
            });
        }
        models.put("base_waystone","{\n  \"parent\": \"the_ancient_souls:block/waystone\"\n}\n");
        for(String id:List.of("miner_ring","guard_ring")) {
            boolean mine=id.equals("miner_ring");
            int[] p=mine?GOLD:WHITE;
            int[] gem=mine?EMBER:FROST;
            Mask ring=circle.cut((x,y)->(2*x-15)*(2*x-15)+(2*y-17)*(2*y-17)>30||y<=6);
            var setting=ring.cut((x,y)->y>5 || (mine?x+y>5&&15-x+y>5:Math.abs(2*x-15)<=7));
            accessory(id,setting,(x,y)->{
                if(setting.edge(x,y)) return p[edge(setting,x,y,0)];
                if(y<=6&&x>=5&&x<=10) {
                    if(mine && (x==6||x==9)&&y<=5) return GOLD[6];
                    if(!mine && (x==7||x==8)&&y>=4) return WHITE[6];
                    if(y==6||x==5||x==10) return p[2];
                    return gem[y==3?6:x<8?5:y==4?3:2];
                }
                return p[x<=5?5:y>10?3:4];
            });
        }
        Mask coin=mask("heart_of_the_sea");
        Mask drop=coin.cut((x,y)->{
            int d=Math.abs(2*x-15);
            return (y<=7&&d>=13-2*y&&d<=17-2*y) || (y>=6&&d+Math.abs(y-10)*2<=9);
        });
        accessory("aether_amulet",drop,(x,y)->{
            if (y<6) return GOLD[(x+y)%3==0?2:5];
            int d=Math.abs(2*x-15)+2*Math.abs(y-10);
            if (y==6 || y==13 || (d==7 && y==10)) return GOLD[x<8?5:3];
            if (drop.edge(x,y)) return AETHER[0];
            if (x==7 && y==9) return AETHER[6];
            if (x+y==17 || y==8 && x<9) return AETHER[5];
            return AETHER[x<=7?4:y<=10?3:2];
        });
        independent("wind_amulet","accessories",glyph(
                ramp("193238 295969 3ba6ae 70dbc2 cffff4 b97022 ffd357 fffff2"),
                "56..........65",".56........65.","..56......65..","...56....65...",
                "....56..65....","00...0660...00","04300277200340","02344477444320",
                ".012333333210.","...01233210...",".....0110....."));
    }
    private static Map<String,String> itemNames() throws IOException {
        Map<String,String> names=new HashMap<>();
        var keys=Pattern.compile("\"item[.]the_ancient_souls[.]([a-z0-9_]+)\"\\s*:\\s*\"([^\"]+)\"")
                .matcher(Files.readString(ASSETS.resolve("lang/zh_cn.json")));
        while(keys.find()) names.put(keys.group(1),keys.group(2));
        return names;
    }


    private static boolean solid(BufferedImage image,int x,int y) {
        return x>=0&&x<16&&y>=0&&y<16 && (image.getRGB(x,y)>>>24)!=0;
    }

    // Reflection about x + y = axis checks alignment, independently of surface shading.
    private static void symmetric(String id,BufferedImage image,int axis) {
        for(int y=0;y<16;y++) for(int x=0;x<16;x++) {
            require(!solid(image,x,y) || solid(image,axis-y,axis-x),
                    id+" is off axis at "+x+","+y);
        }
    }

    // Reject isolated islands, including one-pixel diagonals detached from a core.
    private static void connected(String id,BufferedImage image) {
        int count=0;
        var queue=new ArrayDeque<Integer>();
        var seen=new BitSet(256);
        for(int i=0;i<256;i++) {
            if(solid(image,i%16,i/16)) {
                if(count++==0) {
                    queue.add(i);
                    seen.set(i);
                }
            }
        }
        while(!queue.isEmpty()) {
            int pos=queue.remove(),px=pos%16,py=pos/16;
            for(int y=py-1;y<=py+1;y++) for(int x=px-1;x<=px+1;x++) {
                if(!solid(image,x,y)) continue;
                int index=x+y*16;
                if(!seen.get(index)) {
                    queue.add(index);
                    seen.set(index);
                }
            }
        }
        require(seen.cardinality()==count,"Disconnected fragment on "+id);
    }

    private static void checkParts() {
        for(String tool:List.of("sword","axe","pickaxe")) {
            int axis=tool.equals("sword")?15:16;
            var grip=sprites.get("gear/"+tool+"_grip").image;
            var tie=sprites.get("gear/"+tool+"_binding").image;
            symmetric(tool+" handle",grip,axis);
            symmetric(tool+" binding",tie,axis);
            for(String finish:FINISHES) {
                String base=finish+"_"+tool;
                var bit=atlas.get(base+(tool.equals("sword")?"_blade":"_head")).image;
                connected(base,bit);
                if(!tool.equals("axe")) symmetric(base,bit,axis);
                else {
                    var twin=atlas.get("fittings/"+base).image;
                    var single=atlas.get("gear/"+base).image;
                    symmetric(base+" twin",twin,axis);
                    connected(base+" twin",twin);
                    for(int y=0;y<16;y++) for(int x=0;x<16;x++) {
                        if(!solid(single,x,y) || x+y>axis || solid(grip,x,y) || solid(tie,x,y)) continue;
                        int c=single.getRGB(x,y);
                        require(twin.getRGB(x,y)==c && twin.getRGB(axis-y,axis-x)==c,
                                base+" twin is not a mirror at "+x+","+y);
                    }
                }
                for(int y=0;y<16;y++) for(int x=0;x<16;x++) {
                    boolean shaft=solid(grip,x,y)||solid(tie,x,y);
                    if(shaft) require(Math.abs(x+y-axis)<=1 && !solid(bit,x,y),
                            base+" handle residue at "+x+","+y);
                    if(tool.equals("pickaxe")&&solid(bit,x,y)&&Math.abs(x+y-axis)<=1)
                        require(x-y>=5,"Pickaxe head extends into handle");
                    if(tool.equals("sword")) {
                        var guard=sprites.get("fittings/sword_guard").image;
                        if(solid(guard,x,y)) {
                            require(!solid(bit,x,y)&&!shaft,"Blade or grip in "+base+" guard");
                            int level=CODES.indexOf(ROUTE.get(tool)[y].charAt(x))%8;
                            require(x-y==-4||level<=1,"Missing dark guard seam at "+x+","+y);
                        }
                    }
                }
                if(tool.equals("sword")) symmetric(base+" guard",sprites.get("fittings/sword_guard").image,axis);
            }
        }
        for(var icon:atlas.values()) {
            if(!icon.id.startsWith("core_")) continue;
            var p=cuts.getOrDefault(icon.id,icon);
            if(p!=icon) {
                connected(icon.id,icon.image);
                require(validate(icon.id,icon.mask,icon.image,true)>30,"Small loose blank "+icon.id);
            }
            var full=atlas.get("fitted_"+p.id.substring(5));
            validate(p.id,full.mask,p.image,false);
            for(int y=0;y<16;y++) for(int x=0;x<16;x++) {
                if(!solid(p.image,x,y)) continue;
                boolean clear=switch(p.id) {
                    case "core_bow" -> x+y<16;
                    case "core_crossbow" -> x+y<=13;
                    case "core_fishing_rod" -> y<10;
                    case "core_trident","core_brush" -> x>=y;
                    case "core_mace" -> x>=8||y<=7;
                    case "core_shears" -> y<=8;
                    default -> (!p.id.endsWith("_hoe")||y<=5)&&(!p.id.endsWith("_shovel")||x-y>=3);
                };
                require(clear,"Unexpected handle in "+p.id+" at "+x+","+y);
            }
            if(p.id.endsWith("_shovel")) symmetric(p.id,p.image,16);
            if(!p.id.endsWith("_boots")&&!p.id.endsWith("_shears")) connected(p.id,p.image);
        }
        System.out.println("Part cuts, guard seams and handle axes verified.");
    }

    // Hand-drawn or separately generated layers. Each pair of hex digits gives the left
    // and right bounds of one row. Track decoded ARGB too, including internal cutouts.
    // Never use a vanilla stencil for an original silhouette or write back these sources.
    private static void original(String id,String rows,int expectedArgb) throws IOException {
        String[] spans=rows.split(" ");
        require(spans.length==16,"Bad frame "+id);
        boolean[] pixels=new boolean[256];
        for(int y=0;y<16;y++) {
            if(spans[y].equals("--")) continue;
            int span=Integer.parseInt(spans[y],16);
            for(int x=span>>4;x<=(span&15);x++) pixels[y*16+x]=true;
        }
        var image=ImageIO.read(PNG.resolve(id+".png").toFile());
        var frame=id.startsWith("linings/") ? "lining" : id;
        layer(id,new Mask("original:"+frame,pixels),image);
        require(Arrays.hashCode(image.getRGB(0,0,16,16,null,0,16))==expectedArgb,
                "Changed original "+id+"; inspect artwork before updating its ARGB checksum");
    }

    private static void originalModel(String id,String... layers) throws IOException {
        model(id,layers.length==1?"generated":"handheld","",layers);
        String actual=Files.readString(MODELS.resolve(id+".json")).replaceAll("\\s+","");
        String expected=models.get(id).replaceAll("\\s+","");
        // The forging models put the GUI transform after the textures.
        int pose=expected.indexOf("\"display\":");
        if(pose>=0 && !actual.equals(expected)) {
            int refs=expected.indexOf("\"textures\":");
            expected=expected.substring(0,pose)+expected.substring(refs,expected.length()-1)
                    +","+expected.substring(pose,refs-1)+"}";
        }
        require(actual.equals(expected),"Unexpected model layers or GUI offset: "+id);
        originalModels.add(id);
    }

    private static void crests() throws IOException {
        original("ash_crest", "5a 3c 2d 1e 1e f f f f f f 1e 1e 2d 3c 5a", 0xe16a36a);
        originalModel("ash_crest","ash_crest");
        original("blackrock_crest", "5a 3c 2d 1e 1e f f f f f f 1e 1e 2d 3c 5a", 0x49467cf2);
        originalModel("blackrock_crest","blackrock_crest");
        original("bloodfang_crest", "5a 3c 2d 1e 1e f f f f f f 1e 1e 2d 3c 5a", 0x65eb396e);
        originalModel("bloodfang_crest","bloodfang_crest");
        original("furnace_crest", "5a 3c 2d 1e 1e f f f f f f 1e 1e 2d 3c 5a", 0x26afd058);
        originalModel("furnace_crest","furnace_crest");
        original("redgold_crest", "5a 3c 2d 1e 1e f f f f f f 1e 1e 2d 3c 5a", 0x9ebf252e);
        originalModel("redgold_crest","redgold_crest");
    }

    private static void originals() throws IOException {
        crests();
        expedition();
        atlasItems("delve", Map.of(
                "ring_basalt",0xe2613126,"bastion_lining",0xa80672a9,
                "censer_heart",0x33fcb3a7,"censer_short_grip",0x1d7ba52c,
                "folded_star",0x94997df0,"folded_star_charm",0xf42a00bf));
        atlasItems("realms", Map.of(
                "tide_pearl",0xebf032fe,"current_lining",0x1b7bae8e,
                "brand_core",0x9d2d058d,"brand_long_shaft",0x4112b68a,
                "veil_fin",0x7c73ae8a,"veil_anchor",0xcacb8103));
        original("forged/dagger_blade", "-- -- bd 9d 8d 7d 6c 5b 69 88 -- -- -- -- -- --", 0x05e9edd6);
        original("forged/dagger_tie", "-- -- -- -- -- -- -- 56 47 58 69 78 -- -- -- --", 0x0aa352bb);
        original("forged/grip", "-- -- -- -- -- -- -- 78 69 58 47 36 25 24 -- --", 0x77d43ef0);
        original("forged/long_shaft", "-- -- -- -- -- 9a 8b 7a 69 58 47 36 25 14 03 02", 0xa074e9c2);
        original("forged/short_grip", "-- -- -- -- -- -- -- -- 67 58 47 36 25 24 -- --", 0xc11349c0);
        original("forged/spear_head", "ef cf bf af 9e 9d ab -- -- -- -- -- -- -- -- --", 0x68583027);
        original("forged/spear_tie", "-- -- -- -- -- 9a 8b 7b 8b aa -- -- -- -- -- --", 0x095df5f3);
        original("herbal_dressing", "-- 9b 7c 5d 4e 3e 2e 1d 1c 1b 2d 2d 3c 48 56 --", 0x66a6cc60);
        original("linings/adaptive_lining", "-- 3c 2d 2d 2d 3c 3c 2d 2d 2d 2d 2d 2d 3c 4b --", 0x65f31dd8);
        original("linings/fur_lining", "-- 3c 2d 2d 2d 3c 3c 2d 2d 2d 2d 2d 2d 3c 4b --", 0x45636c69);
        original("linings/mesh_lining", "-- 3c 2d 2d 2d 3c 3c 2d 2d 2d 2d 2d 2d 2d 3c --", 0xa87efb8d);
        original("primitive/bark_cord", "-- 5a 3c 2d 2d 1e 1e 1e 1e 2d 2c 3c 2d 1d 1c --", 0x0a6e7b57);
        original("primitive/bark_strip", "-- ab 8c 8d 7d 6e 6e 5d 4c 4b 3a 29 18 17 26 --", 0xccf31e0f);
        original("primitive/dry_flask", "-- 5a 5b 5b 6a 5b 4c 3c 2d 2d 2d 2d 3c 4b 5a --", 0xa9e5b682);
        original("primitive/rough_axe_edge", "-- -- 7a 5b 4c 3d 3d 2c 2b 3a 39 48 57 66 -- --", 0xcf5470c0);
        original("primitive/rough_pick_edge", "-- -- 29 1b 2c 3d 5d 7e 8e 9e 9e ae ce dd -- --", 0x25deea22);
        original("splint", "-- ab 9e 8f 7f 6f 5e 4c 3c 2b 1a 19 28 37 46 --", 0xd1f895b0);
        original("tools/striker", "-- ad 9e 8e 7e 69 5c 4d 4e 5d 7c 8a -- -- -- --", 0x199eff24);
        original("tools/striker_grip", "-- -- -- -- -- -- -- -- -- 44 34 25 16 14 23 --", 0x205c23f4);
        original("tools/striker_tie", "-- -- -- -- -- -- -- -- -- -- 56 67 77 -- -- --", 0x8fbb124f);
        original("yarrow", "8e 6e 4e 4c 4e 6e 2d 2c 4e 1c 19 27 46 34 23 --", 0x3f317640);
        original("yarrow_seeds", "bc 9c 5b 4a 4c 5d 8d 3c 2a 2d 3e 6e 5d 58 67 --", 0x21c6b2a0);
        looseBlades();
        originalModel("modular_spear","forged/spear_head","forged/long_shaft","forged/spear_tie");
        originalModel("modular_dagger","forged/dagger_blade","forged/short_grip","forged/dagger_tie");
        originalModel("core_flint_and_steel","tools/striker");
        originalModel("fitted_flint_and_steel","tools/striker","tools/striker_grip","tools/striker_tie");
        for(String id:List.of("yarrow","yarrow_seeds","herbal_dressing","splint")) originalModel(id,id);
        for(String id:List.of("bark_strip","bark_cord","rough_axe_edge","rough_pick_edge","dry_flask"))
            originalModel(id,"primitive/"+id);
        for(String id:List.of("adaptive_lining","mesh_lining","fur_lining")) originalModel(id,"linings/"+id);
    }

    // Expedition art lives in the block atlas tree and is excluded from the flat-item CSV.
    private static void expedition() throws IOException {
        var textures=Map.ofEntries(
            Map.entry("chime_charm",0x3e0326e1),Map.entry("chime_gem",0x28aa392d),Map.entry("chime_ore",0x3283fa0a),
            Map.entry("pyre_charm",0xdd9410e5),Map.entry("pyre_gem",0xc97d784c),Map.entry("pyre_ore",0xa78f42f2),
            Map.entry("rime_charm",0xa43c4b3d),Map.entry("rime_gem",0xe3fa508f),Map.entry("rime_ore",0x323d01b3),
            Map.entry("echo_shard",0xbd7c166a),Map.entry("spire_charm",0x316b1b1a),Map.entry("spire_seal",0xbd75c5a0));
        atlasItems("expedition",textures);
    }

    private static void atlasItems(String folder,Map<String,Integer> textures) throws IOException {
        for(var entry:textures.entrySet()) {
            String id=entry.getKey();
            var image=ImageIO.read(ASSETS.resolve("textures/block/"+folder+"/"+id+".png").toFile());
            boolean ore=id.endsWith("_ore");
            boolean[] frame=new boolean[256];
            Arrays.fill(frame,true);
            validate(id,new Mask(id,frame),image,ore);
            require(Arrays.hashCode(image.getRGB(0,0,16,16,null,0,16))==entry.getValue(),"Changed "+folder+" art "+id);
            require(centerPart(id,image).display().isEmpty(),"Uncentered independent part "+id);
            String item=Files.readString(MODELS.resolve(id+".json")).replaceAll("\\s+","");
            String ref="the_ancient_souls:block/"+folder+"/"+id;
            if(ore) {
                require(item.equals("{\"parent\":\"the_ancient_souls:block/"+id+"\"}"),"Missing block link "+id);
                String block=Files.readString(ASSETS.resolve("models/block/"+id+".json")).replaceAll("\\s+","");
                require(block.equals("{\"parent\":\"minecraft:block/cube_all\",\"textures\":{\"all\":\""+ref+"\"}}"),
                        "Wrong ore texture "+id);
            } else {
                require(item.equals("{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\""+ref+"\"}}"),
                        "Wrong "+folder+" icon "+id);
                require(models.put(id,item)==null,"Repeated item model "+id);
                originalModels.add(id);
            }
        }
        System.out.println("Validated "+textures.size()+" separate "+folder+" textures.");
    }

    // The recipe's amethyst facets cradle a bright tear, between two emeralds and gold caps.
    static BufferedImage potentialCrystal() {
        int[] tones=ramp("191526 342956 543998 7958c5 aa88ee e6c9ff 734324 ca7a2b f5bb44 fff49b 12504b 168268 4cde92 bbffdb bbebff ffffff");
        String[] facets={
                "................",
                "......0000......",
                ".....098876.....",
                "....05688710....",
                "...0543663320...",
                "..05441ef13220..",
                ".0d534effe321c0.",
                ".0cba1fefe1abb0.",
                ".0ba21eeee12aa0.",
                "..02321ee12210..",
                "...0342113210...",
                "....03688710....",
                ".....098876.....",
                "......0770......",
                ".......00.......",
                "................"
        };
        var icon=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<16;y++) {
            require(facets[y].length()==16,"Potential crystal row "+y);
            for(int x=0;x<16;x++) {
                char c=facets[y].charAt(x);
                if(c!='.') icon.setRGB(x,y,tones[Character.digit(c,16)]);
            }
        }
        return icon;
    }

    private static void checkCrystal(Path kit) throws IOException {
        String id="potential_crystal";
        var expected=potentialCrystal();
        var icon=ImageIO.read(kit.resolve("textures/item/kit/"+id+".png").toFile());
        int count=validate(id,new Mask(id,occupancy(id,expected)),icon,true);
        for(int y=0;y<16;y++) for(int x=0;x<16;x++)
            require(icon.getRGB(x,y)==expected.getRGB(x,y),"Stale crystal facet at "+x+","+y);
        var model=Files.readString(kit.resolve("models/item/"+id+".json")).replaceAll("\\s+","");
        require(model.equals("{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"the_ancient_souls:item/kit/potential_crystal\"}}"),
                "Stale potential crystal model");
        System.out.println("Validated potential crystal model and "+count+" opaque kit pixels.");
    }

    // Independently drawn sprites and custom model overrides are read-only. Keep their
    // reviewed digests separate from the procedurally generated gear silhouettes.
    private static final Path DRAWN=Path.of("tools/gear-originals.tsv");

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException ex) { throw new AssertionError(ex); }
    }

    private static String inspectDrawn(String kind,String id,boolean register) throws IOException {
        require(id.matches("[a-z0-9_]+(?:/[a-z0-9_]+)*"),"Invalid art path "+id);
        if(kind.equals("model")) {
            String src=Files.readString(MODELS.resolve(id+".json")).replace("\r","");
            if(register) {
                require(models.putIfAbsent(id,src)==null,"Duplicate model "+id);
                originalModels.add(id);
            }
            return "model\t"+id+"\t"+digest(src.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        require(kind.equals("sprite"),"Invalid asset kind "+kind);
        var img=ImageIO.read(PNG.resolve(id+".png").toFile());
        var grid=new Mask("original:"+id,occupancy(id,img));
        int ink=validate(id,grid,img,true);
        if(register) layer(id,grid,img);
        var pixels=java.nio.ByteBuffer.allocate(256*4);
        for(int c:img.getRGB(0,0,16,16,null,0,16)) pixels.putInt(c);
        return "sprite\t"+id+"\t"+digest(pixels.array())+"\t"+ink;
    }

    private static void workshopPreview(String id) throws IOException {
        String folder=id.endsWith("shield")?"tools":"accessories";
        String key=folder+"/"+id;
        var image=ImageIO.read(PNG.resolve(key+".png").toFile());
        if(id.startsWith("fitted_")) {
            var rim=ImageIO.read(PNG.resolve(key+"_rim.png").toFile());
            var g=image.createGraphics();
            g.drawImage(rim,0,0,null);
            g.dispose();
        }
        show(id,new Mask("original:"+id,occupancy(id,image)),image,folder);
    }

    private static void drawn(boolean listNew) throws IOException {
        // GenerateWorkshopArt owns the shields and bags. Retain the composites for the review sheets.
        for(Path index:List.of(DRAWN,Path.of("tools/workshop-originals.tsv"))) {
            for(String row:Files.readAllLines(index)) {
                if(row.isBlank() || row.startsWith("#")) continue;
                String[] parts=row.split("\t");
                require(parts.length>=3 && inspectDrawn(parts[0],parts[1],true).equals(row),
                        "Unexpected change to reviewed art "+row);
                if(!index.equals(DRAWN) && parts[0].equals("model")) workshopPreview(parts[1]);
            }
        }
        if(!listNew) return;
        for(var dir:List.of(MODELS,PNG)) {
            boolean model=dir==MODELS;
            String suffix=model?".json":".png";
            try(var files=Files.walk(dir)) {
                for(var f:files.filter(p->p.toString().endsWith(suffix)).sorted().toList()) {
                    String path=dir.relativize(f).toString().replace('\\','/');
                    String id=path.substring(0,path.length()-suffix.length());
                    if(model ? models.containsKey(id)||BLOCKS.contains(id) : sprites.containsKey(id)) continue;
                    System.out.println(inspectDrawn(model?"model":"sprite",id,false));
                }
            }
        }
    }

    private static void inventory() throws IOException {
        // Cross-check top-level models against item translation keys. A deleted
        // generated model can be rebuilt, but a new item must first get an art rule.
        var ids=itemNames().keySet();
        var missing=new TreeSet<>(ids);
        missing.removeAll(models.keySet());
        // KitArt owns a second set of models. Check the actual generated files, never
        // ignore an entire name prefix (a missing part would otherwise go unnoticed).
        Path kit=Path.of("build/generated/kitArt/assets/the_ancient_souls");
        require(Files.isDirectory(kit),"Run gradlew generateKitArt before checking item art");
        checkCrystal(kit);
        try(var files=Files.newDirectoryStream(kit.resolve("models/item"),"*.json")) {
            for(Path file:files) {
                String name=file.getFileName().toString().replace(".json","");
                require(missing.remove(name),"Untranslated or duplicate kit model "+name);
                Path sprite=kit.resolve("textures/item/kit/"+name+".png");
                require(Files.isRegularFile(sprite),"Missing kit sprite "+name);
                if(name.startsWith("core_")) {
                    String pose=centerPart(name,ImageIO.read(sprite.toFile())).display();
                    String json=Files.readString(file).replace("\r","");
                    require(pose.isEmpty() ? !json.contains("\"gui\"") : json.contains(pose),
                            "Stale part position "+name+" (run gradlew generateKitArt)");
                }
            }
        }
        require(missing.isEmpty(),"Unmapped items: "+missing);
        for(String id:models.keySet()) {
            require(id.contains("/")||ids.contains(id),"Unknown root model: "+id);
        }
        var existing=new TreeSet<String>();
        try(var files=Files.walk(MODELS)) {
            files.filter(path -> path.getFileName().toString().endsWith(".json"))
                    .forEach(path -> existing.add(MODELS.relativize(path).toString()
                            .replace('\\','/').replace(".json","")));
        }
        require(existing.containsAll(BLOCKS),"Expected existing block models "+BLOCKS);
        existing.removeAll(BLOCKS);
        existing.removeAll(models.keySet());
        require(existing.isEmpty(),"Unmapped models: "+existing);
        System.out.println("Mapped "+ids.size()+" flat items, kept "+BLOCKS.size()+" block models.");
    }

    private static void writeText(Path path,String text) throws IOException {
        if(check) {
            require(Files.readString(path).replace("\r","").equals(text),"Stale "+path);
        } else {
            Files.createDirectories(path.getParent());
            Files.writeString(path,text);
        }
    }

    private static void save() throws IOException {
        var csv=new StringBuilder("texture,reference,opaque_pixels,overflow_pixels\n");
        for(String id:sprites.keySet()) {
            Sprite sprite=sprites.get(id);
            Path path=PNG.resolve(id+".png");
            if(!check && !sprite.mask.id.startsWith("original:")) {
                Files.createDirectories(path.getParent());
                require(ImageIO.write(sprite.image,"png",path.toFile()),"No PNG writer");
            }
            BufferedImage actual=ImageIO.read(path.toFile());
            int count=validate(id,sprite.mask,actual,false);
            for(int i=0;i<256;i++) {
                require(actual.getRGB(i%16,i/16)==sprite.image.getRGB(i%16,i/16),
                        id+" changed at "+i%16+","+i/16);
            }
            painted+=count;
            csv.append(id).append(',').append(sprite.mask.id).append(',').append(count).append(",0\n");
        }
        try(var files=Files.walk(PNG)) {
            files.filter(p->p.toString().endsWith(".png")).forEach(p->{
                String file=PNG.relativize(p).toString().replace('\\','/');
                require(sprites.containsKey(file.substring(0,file.length()-4)),"Unmapped texture "+p);
            });
        }
        for(var row:models.entrySet()) if(!originalModels.contains(row.getKey()))
            writeText(MODELS.resolve(row.getKey()+".json"),row.getValue());
        writeText(Path.of("docs/item-art.csv"),csv.toString());
        System.out.println((check?"Checked ":"Regenerated and checked ")+models.size()+" models, "+sprites.size()
                +" sprites, "+painted+" opaque pixels. No overdraw.");
        System.out.println("Read-only originals: "+originalModels.size()+" models, "+
                sprites.values().stream().filter(sprite->sprite.mask.id.startsWith("original:")).count()+" sprites.");
        System.out.println("Reference masks: "+sources.size()+", from local runtime: "+fallback.size());
        if(!fallback.isEmpty() && fallback.size()<sources.size()) System.out.println("Runtime: "+fallback);
    }


    private static final int CELL=114, ROW=96, COLUMNS=10;
    private static final int WIDTH=COLUMNS*CELL+48;
    private static void label(Graphics2D g,String title,int x,int y) {
        var font=new Font("Microsoft YaHei",Font.PLAIN,14);
        while(g.getFontMetrics(font).stringWidth(title)>CELL-6&&font.getSize()>11)
            font=font.deriveFont(font.getSize2D()-1);
        g.setFont(font);
        g.setColor(new Color(0x312e33));
        g.drawString(title,x+(CELL-g.getFontMetrics().stringWidth(title))/2,y+84);
    }

    private static List<Preview> group(String folder) {
        return atlas.values().stream().filter(p->p.category.equals(folder) && !p.id.startsWith("animated/"))
                .toList();
    }

    private static void preview() throws IOException {
        var names=itemNames();
        var groups=new LinkedHashMap<String,List<Preview>>();
        var packs=new ArrayList<>(group("accessories"));
        packs.addAll(group("materials"));
        groups.put("饰品、材料与补给",packs);
        var gear=new ArrayList<Preview>();
        for(String suffix:List.of("_sword_blade","_sword_guard","_axe_head","_pickaxe_head"))
            for(String mat:DISPLAY) gear.add(atlas.get(mat+suffix));
        groups.put("拆下的部件",gear);
        groups.put("矛头和短刃",group("forged"));
        groups.put("长杆与短柄",group("forged/loose"));
        groups.put("装配成品  /  剑、带剑格的剑、斧、双头斧与镐",
                atlas.values().stream().filter(p -> p.category.equals("assembled"))
                        .sorted(Comparator.comparingInt(p->{
                            String id=p.id;
                            int order=id.endsWith("sword")?0:id.endsWith("pickaxe")?4:2;
                            if(id.startsWith("fittings/")) order++;
                            String material=id.substring(id.indexOf('/')+1,id.lastIndexOf('_'));
                            return order*DISPLAY.size()+DISPLAY.indexOf(material);
                        })).toList());
        List<Preview> armor=group("armor");
        List<Preview> tools=group("tools");
        for(String form:List.of("fitted_","core_")) {
            boolean core=form.equals("core_");
            groups.put(core?"护甲坯件":"护甲",armor.stream().filter(p->p.id.startsWith(form)).toList());
            groups.put(core?"工具坯件":"工具",tools.stream().filter(p->p.id.startsWith(form)).toList());
        }
        groups.put("弓、弩与钓竿的动作帧",atlas.values().stream().filter(p->p.id.startsWith("animated/")).toList());
        int height=86;
        for(var list:groups.values()) height+=48+ROW*Math.ceilDiv(list.size(),COLUMNS);
        var page=new BufferedImage(WIDTH,height,BufferedImage.TYPE_INT_RGB);
        var g=page.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(0x252735));
        g.fillRect(0,0,WIDTH,height);
        g.setFont(new Font("Microsoft YaHei",Font.BOLD,26));
        g.setColor(Color.WHITE);
        g.drawString("远古之魂   /   物品图鉴",24,43);
        g.setFont(new Font("Microsoft YaHei",Font.PLAIN,16));
        String header="1.21.1     16 × 16 px      /      "+sprites.size()+" 张贴图     /     "+sources.size()+" 个轮廓来源";
        g.drawString(header,WIDTH-26-g.getFontMetrics().stringWidth(header),42);
        int y=62;
        for(var row:groups.entrySet()) {
            g.setColor(new Color(0xf4c570));
            g.setFont(new Font("Microsoft YaHei",Font.BOLD,17));
            g.drawString(row.getKey(),24,y+30);
            y+=48;
            int i=0;
            for(Preview p:row.getValue()){
                int x=24+(i%COLUMNS)*CELL,v=y+i/COLUMNS*ROW;
                g.setColor(new Color(0xd1d3d6));
                g.fillRect(x,v,CELL-2,ROW-2);
                var offset=centerPart(p.id,p.image);
                g.drawImage(p.image,x+(CELL-64)/2+Math.round(4*offset.x()),v+3-Math.round(4*offset.y()),64,64,null);
                String name=names.get(p.id);
                if(name==null && p.id.startsWith("animated/")) {
                    name=switch(p.id) {
                        case "animated/fishing_rod_cast" -> "抛竿";
                        case "animated/crossbow_arrow" -> "弩上箭";
                        case "animated/crossbow_firework" -> "弩装烟花";
                        default -> (p.id.startsWith("animated/bow")?"拉弓":"上弦")+" "+(1+Character.digit(p.id.charAt(p.id.length()-1),10));
                    };
                }
                if(name==null) {
                    boolean extra=p.id.startsWith("fittings/");
                    String type=p.id.substring(p.id.indexOf('/')+1);
                    String ref=type.endsWith("sword")?"_blade":"_head";
                    String material=names.get(type+ref);
                    name=material.substring(0,material.length()-2);
                    name+=type.endsWith("sword")?(extra?"剑＋剑格":"剑"):
                            type.endsWith("pickaxe")?"镐":extra?"双头斧":"斧";
                }
                label(g,name,x,v);
                i++;
            }
            y+=Math.ceilDiv(i,COLUMNS)*ROW;
        }
        g.dispose();
        require(ImageIO.write(page,"png",Path.of("docs/item-art.png").toFile()),"No PNG writer");
    }


    private record Detail(String text,BufferedImage image) {}

    private static void zoom() throws IOException {
        var details=new ArrayList<Detail>();
        var names=itemNames();
        for(String tool:List.of("pickaxe","sword","axe")) {
            boolean sword=tool.equals("sword");
            String id="iron_"+tool;
            String part=id+(sword?"_blade":"_head");
            var head=atlas.get(part);
            details.add(new Detail(names.get(part),head.image));
            var grip=sprites.get("gear/"+tool+"_grip");
            var cord=sprites.get("gear/"+tool+"_binding");
            var handle=paint(grip.mask,(x,y)->solid(grip.image,x,y)?tint(grip.image.getRGB(x,y),0xeda963):
                    solid(cord.image,x,y)?tint(cord.image.getRGB(x,y),0xfff1d9):0);
            details.add(new Detail("握把与绑带",handle));
            var whole=atlas.get("gear/"+id);
            if(tool.equals("pickaxe")) {
                details.add(new Detail("铁镐",whole.image));
                details.add(new Detail("木制镐",atlas.get("gear/wooden_pickaxe").image));
                details.add(new Detail("石镐",atlas.get("gear/stone_pickaxe").image));
                details.add(new Detail("赤炎钢镐",atlas.get("gear/ember_steel_pickaxe").image));
            } else {
                String optional="fittings/"+(sword?"sword_guard":"axe_rear");
                var extra=sprites.get(optional);
                var detail=sword?atlas.get("iron_sword_guard").image:extra.image;
                details.add(new Detail(sword?"铁剑格":"镜像铁副刃",detail));
                details.add(new Detail(sword?"铁剑":"铁斧",whole.image));
                details.add(new Detail(sword?"铁剑格装配":"双铁刃装配",atlas.get("fittings/"+id).image));
                var mixed=combine(id,atlas.get("fittings/"+id).mask,sword?EXTRA_TINTS[FINISHES.indexOf("ember_steel")]:0xffffff,
                        "fittings/"+id,"gear/"+tool+"_grip","gear/"+tool+"_binding",sword?optional:rearLayer("ember_steel"));
                details.add(new Detail(sword?"赤炎钢剑格":"赤炎钢副刃",mixed));
            }
        }
        for(String tool:List.of("iron_shovel","iron_hoe","trident","brush","shears","mace",
                                 "bow","crossbow","fishing_rod","shield","iron_chestplate","iron_helmet")) {
            for(String type:List.of("core_","fitted_")) {
                String id=type+tool;
                details.add(new Detail(names.get(id),atlas.get(id).image));
            }
        }
        int newMaterials=details.size();
        for (String mat:ALLOYS) {
            String name=names.get(mat+"_ingot");
            details.add(new Detail(name.replaceFirst("锭$","")+"双头斧",atlas.get("fittings/"+mat+"_axe").image));
        }
        for (String mat:TIMBERS) {
            details.add(new Detail(names.get(mat),atlas.get(mat).image));
            details.add(new Detail(names.get(mat)+"剑",atlas.get("fittings/"+mat+"_sword").image));
            for (String tool:List.of("hoe","shovel")) for(String type:List.of("core_","fitted_")) {
                String id=type+mat+"_"+tool;
                details.add(new Detail(names.get(id),atlas.get(id).image));
            }
        }
        int size=160,cell=188,height=205,pad=22;
        var sheet=new BufferedImage(pad*2+cell*6,pad*2+height*Math.ceilDiv(details.size(),6)+131,BufferedImage.TYPE_INT_RGB);
        var g=sheet.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(0x252735));
        g.fillRect(0,0,sheet.getWidth(),sheet.getHeight());
        g.setFont(new Font("Microsoft YaHei",Font.BOLD,21));
        g.setColor(new Color(0xf4c570));
        g.drawString("装配分层   /   原始坐标放大 10 倍",pad,pad+23);
        g.drawString("坯件与成品   /   每两格为一组",pad,pad+height*3+68);
        g.drawString("合金双头斧与木制工具",pad,pad+height*(newMaterials/6)+113);
        for(int i=0;i<details.size();i++) {
            var detail=details.get(i);
            int x=pad+i%6*cell,y=pad+i/6*height+(i<18?41:i<newMaterials?86:131);
            g.setColor(new Color(0xd1d3d6));
            g.fillRect(x,y,cell-3,height-3);
            int left=x+(cell-size)/2;
            for(int row=0;row<16;row++) for(int col=0;col<16;col++) {
                if((row+col)%2==0) {
                    g.setColor(new Color(0xc7c9ce));
                    g.fillRect(left+col*10,y+8+row*10,10,10);
                }
            }
            g.drawImage(detail.image,left,y+8,size,size,null);
            g.setFont(new Font("Microsoft YaHei",Font.PLAIN,16));
            g.setColor(new Color(0x252735));
            int width=g.getFontMetrics().stringWidth(detail.text);
            g.drawString(detail.text,x+(cell-width)/2,y+191);
        }
        g.dispose();
        require(ImageIO.write(sheet,"png",Path.of("docs/item-parts.png").toFile()),"No PNG writer");
    }

    /** Narrow generation for the new finish. Keep every existing override and all unrelated assets. */
    private static void saveFinish(String finish) throws IOException {
        checkParts();
        var report=Path.of("docs/item-art.csv");
        var lines=Files.readAllLines(report);
        String header=lines.removeFirst();
        var rows=new TreeMap<String,String>();
        for (var line:lines) rows.put(line.substring(0,line.indexOf(',')),line);
        for (var entry:sprites.entrySet()) if(entry.getKey().contains(finish) || entry.getKey().endsWith("_crest")) {
            var path=PNG.resolve(entry.getKey()+".png");
            Files.createDirectories(path.getParent());
            if (!entry.getKey().endsWith("_crest"))
                require(ImageIO.write(entry.getValue().image,"png",path.toFile()),"No PNG writer");
            var sprite=entry.getValue();
            int count=validate(entry.getKey(),sprite.mask,ImageIO.read(path.toFile()),false);
            rows.put(entry.getKey(),entry.getKey()+","+sprite.mask.id+","+count+",0");
        }
        for (var entry:models.entrySet()) {
            String id=entry.getKey();
            if (id.contains(finish) || List.of("modular_axe","modular_pickaxe","modular_sword").contains(id)) {
                var path=MODELS.resolve(id+".json");
                if (id.startsWith("modular_")) {
                    String old=Files.readString(path).replace("\r","");
                    var remaining=entry.getValue().lines().filter(line->!line.contains(finish)).toList();
                    require(old.equals(String.join("\n",remaining).replace(",\n  ]","\n  ]")+"\n")
                            || old.equals(entry.getValue()),"Refusing to replace custom "+path);
                }
                writeText(path,entry.getValue());
            }
        }
        writeText(report,header+"\n"+String.join("\n",rows.values())+"\n");
    }

    public static void main(String[] args) throws IOException {
        Path jar=null;
        String finish=null;
        boolean listNew=false;
        for(int i=0;i<args.length;i++) {
            switch(args[i]) {
                case "--check" -> check=true;
                case "--list-new" -> { check=true; listNew=true; }
                case "--royal", "--regal" -> finish=args[i].substring(2);
                case "--textures" -> supplied=Path.of(args[++i]);
                case "--jar" -> jar=Path.of(args[++i]);
                default -> throw new IllegalArgumentException("Unknown option: "+args[i]);
            }
        }
        Path artifacts=Path.of("build/moddev/artifacts");
        if(jar==null && Files.isDirectory(artifacts)) {
            try(var paths=Files.list(artifacts)) {
                jar=paths.filter(path->path.toString().endsWith("-minecraft-resources.jar"))
                        .sorted().findFirst().orElse(null);
            }
        }
        try(var archive=jar==null?null:new ZipFile(jar.toFile())) {
            resources=archive;
            weapons();
            if (finish!=null) {
                require(!check,"Use --check without a finish filter");
                materials();
                crests();
                saveFinish(finish);
                return;
            }
            armor();
            tools();
            materials();
            supplies();
            accessories();
            checkParts();
            originals();
            drawn(listNew);
            if(listNew) return;
            inventory();
            save();
            if(!check) {
                preview();
                zoom();
            }
        }
    }
}
