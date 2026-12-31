import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;

/** Original 16 px artwork. Run from the project root with Java 21, optionally --check. */
public final class GenerateWorkshopArt {
    static Path root=Path.of("src/main/resources/assets/the_ancient_souls");
    static boolean check;
    static final String NS="the_ancient_souls:";
    static final Map<String,BufferedImage> pictures=new LinkedHashMap<>();
    static final Map<String,String> models=new LinkedHashMap<>();
    static final Map<String,BufferedImage> sheet=new LinkedHashMap<>();

    static void require(boolean ok,String error) {
        if(!ok) throw new IllegalStateException(error);
    }
    static int[] palette(String colors) {
        return Arrays.stream(colors.split(" ")).mapToInt(c->0xff000000|Integer.parseInt(c,16)).toArray();
    }
    static int[] pixels(BufferedImage img) {
        require(img.getWidth()==16&&img.getHeight()==16,"Expected 16px");
        return img.getRGB(0,0,16,16,null,0,16);
    }
    static BufferedImage draw(String colors,String art) {
        var image=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        int[] ramp=palette(colors);
        String[] rows=art.strip().split("\\s+");
        require(rows.length==16,"Height "+rows.length);
        for(int y=0;y<16;y++){
            require(rows[y].length()==16,"Width "+rows[y]);
            for(int x=0;x<16;x++){
                char key=rows[y].charAt(x);
                if(key!='.') image.setRGB(x,y,ramp[Character.digit(key,16)]);
            }
        }
        return image;
    }
    static void sprite(String path,BufferedImage img) {
        require(pictures.putIfAbsent(path,img)==null,"Duplicate "+path);
        int ink=0;
        for(int c:pixels(img)){
            require(c==0||(c>>>24)==255,path+" alpha");
            if(c!=0)ink++;
        }
        require(path.startsWith("block/")?ink==256:ink>=12&&ink<256,path+" ink "+ink);
    }

    // Separate strata, natural fissures and chalk pits; no random per-pixel noise.
    static final BufferedImage STONE=draw("626262 707070 7d7d7d 898989 969696","""
        2112222333322223 3223333332221122 3323344222112223 2233222111223333
        2111222322233442 1112222333332222 2233332211222211 3344322112222222
        2222222233332333 2122333333222332 2223322211112222 3332211122222233
        3221122233333322 2222233332222112 2233332211122222 2332222212223332
        """);
    static final BufferedImage SLATE=draw("2f2f35 3a3a3f 46464b 505055 5b5b61","""
        3444332112333344 3322233211322333 2233332112221112 0111111000111000
        2233444332211233 1122333332112233 0112211121011221 2221000111222211
        3344332113444433 2223332102222333 1111221101222221 1000111000111111
        3343321233344333 2222331233322233 1122210112222211 0111110000111100
        """);
    static final BufferedImage NETHER=draw("381619 4d1e20 602626 732f2e 843a38 984642","""
        2211123332111223 3321233443223333 4432222333334332 3321001223212344
        1111011122101233 1211123322112321 2334443332233321 3345433233344322
        2233322123443321 1122221122333210 0133211233211100 1234322334432101
        3443321233332233 3432111122112344 3321012221112343 2221123343222332
        """);
    static final BufferedImage END=draw("a9aa79 bfc18b d6d799 dedfa5 ebebb7 f7f5c9","""
        3332223444333344 4431123332234443 3432122233333322 3333333444332212
        2213344554433112 2112334433322223 3223332222333344 4334421122233444
        3333432123333333 3223333344433222 1122344443322211 2123333333221112
        3333222233443333 4443211334455444 3333322333333344 2223333444333223
        """);

    // Each pocket is drawn from its lit lip through its mineral body to the recessed edge.
    // Geometry is identical for the two host-rock versions of a given ore.
    static void ore(String path,BufferedImage host,String colors,String... pockets) {
        int[] ramp=palette(colors);
        var img=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        img.setRGB(0,0,16,16,pixels(host),0,16);
        boolean[] used=new boolean[256];
        int count=0;
        for(String pattern:pockets){
            String[] parts=pattern.split(" ");
            int left=Integer.parseInt(parts[0]),top=Integer.parseInt(parts[1]);
            String[] grid=parts[2].split("/");
            for(int row=0;row<grid.length;row++)for(int col=0;col<grid[row].length();col++){
                char c=grid[row].charAt(col);
                if(c=='.')continue;
                int x=left+col,y=top+row;
                require(x>0&&y>0&&x<15&&y<15&&!used[x+16*y],path+" pocket "+pattern);
                used[x+16*y]=true;
                img.setRGB(x,y,ramp[Character.digit(c,16)]);
                count++;
            }
        }
        require(count>=30&&count<80,path+" density "+count);
        sprite("block/"+path,img);
        String id=path.substring(path.lastIndexOf('/')+1);
        if(host==STONE||id.startsWith("deepslate_"))
            models.put("block/"+id,"{\"parent\":\"minecraft:block/cube_all\",\"textures\":{\"all\":\""+NS+"block/"+path+"\"}}\n");
        sheet.put(id,img);
        System.out.printf("%-28s %2d mineral texels hash 0x%08x%n",id,count,Arrays.hashCode(pixels(img)));
    }
    static void minerals() {
        for(boolean deep:new boolean[]{false,true}){
            String prefix=deep?"deepslate_":"";
            var host=deep?SLATE:STONE;
            ore(prefix+"tin_ore",host,"473735 836d5b c4ac8a ebdabc fff7da",
                "2 2 .42./4321/3210/.10","10 2 .43/432/210/.0","6 7 43/20",
                "1 11 432/320/10","9 10 .42./4321/3210/.10");
            ore(prefix+"frost_iron_ore",host,"162c45 2d537e 5795c5 a4d7fb ebffff",
                "2 2 ...........43/..........432/.........4321/.......34310/......4320/.....4320/....4310/..34420/.43210/4320/210",
                "2 3 .32/421/10","11 10 .43/421/10");
        }
        ore("expedition/rime_ore",STONE,"244856 44859d 7fc1d1 a4eafb eaffff",
            "1 1 .3./.42/341/.20","8 2 .4../.32./4321/.21./.0","12 8 .42/321/.1",
            "4 9 .4../.32./3421/.21./.0","1 12 32/.1","9 13 42/1.");
        ore("deposits/skyheart_ore",STONE,"103934 177264 23b39e 60e6c9 b3ffee",
            "2 1 .43./4322/.211/..0","10 2 .3./432/210","6 6 .34./4322/2210/.1",
            "1 10 .43/321/.10","11 10 .43./4322/.210/..1");
        ore("deposits/ancient_vein",SLATE,"473027 855337 b07b4e e3ab67 f5dd98",
            "1 4 ..34322/432211./21.....","10 2 .4332/3211.","7 8 ...43/.4322/3211.",
            "1 11 .4322/3211.","10 13 43221/110..");
        ore("expedition/pyre_ore",NETHER,"541f24 a23627 e95a27 ff8a26 ffd478",
            "2 1 .3/.42/321/21","10 2 .4./.32/431/21.","6 6 4./32/321/.1",
            "1 10 .3/.42/321/.1","11 10 .4/.32/431/21");
        ore("deposits/inferno_ore",NETHER,"431529 8c1537 d72440 ff5260 ffa979",
            "1 2 43.../232../.131./..02","8 1 432/2211/..32/..10","12 6 32/12/.1",
            "3 8 43.../231../.232./..121/...10","9 11 432./.322/..11");
        ore("aether_ore",END,"143540 146267 24978b 6ae5d3 c4fff9",
            "3 1 .4/.32/421/31/.0","10 3 .43/.31/21./1.","6 7 .4./.32/431/21.",
            "1 10 ..3/.42/321/10","11 11 .4./.32/321/10");
        ore("expedition/chime_ore",END,"312449 5d357e 935ac8 b998f7 efe4ff",
            "1 2 432/211/.0","7 1 .43/321/10","12 5 .32/431/.1",
            "5 6 .43./4322/.211/..0","1 11 .32/431/21","9 12 4332/2110");
        ore("deposits/astral_ore",END,"2a1b42 4c295f 772583 b340ba fa91f7",
            "2 1 ..4../.332./43221/.211./..0","11 2 .3./432/.1",
            "8 7 ..4../.432./43221/.211./..0","1 10 .43/321/.10","5 13 42/.1");
    }
    static void bench() {
        String wood="241919 382323 563326 7e492b a56233 be8247 e5ac65 ffdb94 212332 383e50 5c6b77 93a5aa d4e5db fffee6 d79432 f7ca56";
        // Recessed steel work plate with a diagonal hammer and a brass square.
        var top=draw(wood,"""
            2221111111111222 2fe6665655566ef2 2e988888888889e2 159aaaa8bc889951
            159aaa98bdb88851 15989888abcb8851 14998883aabb8941 1599883648ba9951
            1598836488999951 1598364889999951 159264888998e951 159848899998f951
            15988888effff951 2e999999999999e2 2fe4443444344ef2 2221111111111222
            """);
        // Bolted cap, two timber posts, drawer and hanging long-handled tools.
        var side=draw(wood,"""
            9999999999999999 bcbbaabbbbaabbcb a8aaa999999aaa8a 1111111111111111
            4632555555552364 3522444ee4442253 3521111111111253 4530000000000354
            4530cbb000cc0354 3520baa00bca0253 4520050000a00254 3520050000400253
            3520040000400253 2221111111111222 9b944434444349b9 8982222222222898
            """);
        sprite("block/assembly_table_top",top);
        sprite("block/assembly_table_side",side);
        sheet.put("bench top",top);
        sheet.put("bench side",side);
        models.put("block/assembly_table","""
            {"parent":"minecraft:block/cube_bottom_top","textures":{"top":"the_ancient_souls:block/assembly_table_top","bottom":"minecraft:block/oak_planks","side":"the_ancient_souls:block/assembly_table_side"}}
            """);
    }

    static void single(String folder,String id,BufferedImage icon){
        sprite("item/"+folder+"/"+id,icon);
        models.put("item/"+id,"{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\""+NS+"item/"+folder+"/"+id+"\"}}\n");
    }
    static void bags(){
        String leather="231922 3d2122 5c3024 86462c ab6439 d08a50 f3b768 ffde98 0d2d32 1a4a49 26706a 439987 88cfa3 a66a22 f4b63c fff398";
        var pack=draw(leather,"""
            ......0000...... ..000033330000.. .0cb920bb02bbc0. .0bb920aa02aab0.
            .0aa920990299a0. ..000000000000.. ..065543344550.. .00554433444400.
            0540442ee2433050 0430202ff2023040 0430312332133040 0320530000343030
            0320455554442030 .00234444333200. ...0000000000... ................
            """);
        var belt=draw(leather,"""
            ................ ................ ................ ...0000000000...
            .00444433333300. 0543000000002340 0430........0230 0300000000000030
            065550feee055540 054440e23e044430 044340feee043330 024e42111123e320
            .03330....03330. ..000......000.. ................ ................
            """);
        single("accessories","travel_pack",pack);
        single("accessories","frame_pack",pack);
        single("accessories","pouch_belt",belt);
        sheet.put("pack",pack);sheet.put("belt",belt);
    }
    // Same ordered swatches as GearModels.FINISHES / ACCENTS. Only layer0 takes the material tint.
    static final String[] METALS=("iron stone flint copper bronze steel diamond gold netherite frost_iron ember_steel wooden "+
            "violet_steel dark_steel white_gold red_gold violet_gold dark_gold hardwood ebony royal regal").split(" ");
    static final int[] TINT=palette("efefe8 b7b3a6 bfb4d9 f7956a f4c570 b4cdd1 92f8e4 ffe55c 9c8193 7bcffa ff7729 cd8a4f a98eff 5296bf 94f5ed ff7390 ec91fc c78635 de8050 a97243 ffb548 83f5b6");
    static final String STEEL="24202a 413846 746978 a79ba2 c3c7ce e6ebee ffffff 1d1923 472726 803e28 c07332 f3b942 fff1a8 364050 667589 93a5ba";
    static int tint(int rgb,int tint){
        if(rgb==0)return 0;
        int out=0xff000000;
        for(int s=0;s<=16;s+=8)out|=(((rgb>>s)&255)*((tint>>s)&255)/255)<<s;
        return out;
    }
    static BufferedImage combine(BufferedImage plain,BufferedImage detail,int color){
        var out=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<16;y++)for(int x=0;x<16;x++){
            int v=detail.getRGB(x,y);
            out.setRGB(x,y,v==0?tint(plain.getRGB(x,y),color):v);
        }
        return out;
    }
    static void shield(String id,String rows,boolean core){
        // Only structural ornaments and the contour are on the second layer.
        var art=draw(STEEL,rows);
        var body=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        var trim=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        String pattern=rows.replaceAll("\\s+","");
        for(int i=0;i<256;i++){
            int x=i%16,y=i/16;
            char c=pattern.charAt(i);
            int v=art.getRGB(x,y);
            if(c=='.')continue;
            if(c>='7')trim.setRGB(x,y,v);
            else body.setRGB(x,y,v);
        }
        if(core) {
            for(int m=0;m<METALS.length;m++){
                String name=m==0?"core_shield":"core_"+METALS[m]+"_shield";
                var plate=combine(body,trim,TINT[m]);
                // An unfinished plate has no outer rim or handle. Joints, cut faces
                // and inset bosses remain readable even under a monochrome shader.
                String material=METALS[m];
                for (int y=3;y<=12;y++) for(int x=3;x<=12;x++) {
                    if(body.getRGB(x,y)==0) continue;
                    int u=Math.abs(2*x-15),v=Math.abs(2*y-15);
                    int shade=switch(material) {
                        case "wooden" -> x==6||x==10?1:x==7||x==11?5:0;
                        case "hardwood" -> x-y==2||x-y==-3?1:x-y==1||x-y==-4?6:0;
                        case "ebony" -> u==3?1:u==1?6:(x==4||x==11)&&y==6?5:0;
                        case "stone" -> x==y||y==7&&x>=7?1:x==y-1?5:0;
                        case "flint" -> x+y==14||x==8&&y>6?1:x+y<14?6:x-y>1?2:0;
                        case "royal","regal" -> (y==9&&u<=7||y==8&&u<=5||y==7&&u==1
                                ||u==7&&(y==6||y==7))?6:y==10&&u<=7?1:0;
                        case "gold","red_gold","white_gold","violet_gold","dark_gold" ->
                                u+v==8?6:u+v==6?1:u+v==2?5:0;
                        case "copper" -> (u==7&&(y==5||y==9))?6:
                                (u==7&&(y==6||y==10))?1:y==7?2:0;
                        case "bronze" -> y==6||y==9?1:y==5||y==8?6:0;
                        case "netherite" -> v==3&&u<7?1:v==1&&u==5?6:0;
                        case "diamond" -> u+v==6?6:u+v<6?2:0;
                        default -> u==1?(x==7?6:2):u==7&&(y==5||y==9)?5:0;
                    };
                    if(shade>0) {
                        int tint=TINT[m];
                        int red=(tint>>16)&255,green=(tint>>8)&255,blue=tint&255;
                        int light=shade==1?55:shade==2?95:shade==5?211:255;
                        int rgb=0xff000000|((red*light/255)<<16)|((green*light/255)<<8)|blue*light/255;
                        plate.setRGB(x,y,rgb);
                    }
                }
                single("tools",name,plate);
                if(m==0)sheet.put("plate",plate);
            }
            return;
        }
        sprite("item/tools/"+id,body);
        sprite("item/tools/"+id+"_rim",trim);
        models.put("item/"+id,"""
            {
              "parent": "minecraft:item/generated",
              "display": {
                "thirdperson_righthand": {"rotation":[35,0,0],"translation":[0,-2,1],"scale":[1,1,1]},
                "thirdperson_lefthand": {"rotation":[35,0,0],"translation":[0,-2,1],"scale":[1,1,1]}
              },
              "textures": {
                "layer0": "the_ancient_souls:item/tools/%s",
                "layer1": "the_ancient_souls:item/tools/%s_rim"
              }
            }
            """.formatted(id,id));
        sheet.put(id.replace("fitted_",""),combine(body,trim,TINT[0]));
    }
    static void shields(){
        shield("core_shield","""
            ................ ................ ....77777777.... ...7655555547...
            ..765444444327.. ..754433333327.. ..754433333327.. ..754433333327..
            ..754433333327.. ..744333332227.. ...7433332227... ....73332227....
            .....722227..... ......7777...... ................ ................
            """,true);
        shield("fitted_round_shield","""
            ................ .....777777..... ...77bcbbba77... ..7cb855448ab7..
            ..7b85443338a7.. .7b8544883338a7. .7c8448cb8328b7. .7b848c66a828a7.
            .7b848b54a828a7. .7b8338aa8228a7. .7a833388222897. ..7a8332222897..
            ..7ba822228997.. ...77a9999a77... .....777777..... ................
            """,false);
        shield("fitted_shield","""
            ......7777...... ....77bccb77.... ..77bb8ff8bb77.. .7cb865ff544ab7.
            .7b8554ff433897. .7b8544ee433897. .7a8444ee332897. ..7a843ee32897..
            ..7b833ee32897.. ...7a83ee2897... ...7a83dd2897... ....7a8dd897....
            .....7a8897..... ......7a97...... .......77....... ................
            """,false);
        shield("fitted_tower_shield","""
            ..777777777777.. .7ccbbbbbbbbba7. .7b8555544448a7. .7a8544ee433897.
            .7a8444ee433897. .7a8444ee333897. .7a8448bb833897. .7b888bcba888a7.
            .7a888baaa888a7. .7a8338aa822897. .7a8333dd222897. .7a8333dd222897.
            .7a8322dd222897. .7a822222211897. .7baaaaaaaaa997. ..777777777777..
            """,false);
    }
    static void verifyOrWrite() throws IOException {
        for(var entry:pictures.entrySet()){
            Path path=root.resolve("textures/"+entry.getKey()+".png");
            if(!check) {
                Files.createDirectories(path.getParent());
                require(ImageIO.write(entry.getValue(),"png",path.toFile()),"PNG encoder unavailable");
            }
            require(Arrays.equals(pixels(entry.getValue()),pixels(ImageIO.read(path.toFile()))),"Changed "+path);
        }
        for(var entry:models.entrySet()){
            Path path=root.resolve("models/"+entry.getKey()+".json");
            if(!check){
                Files.createDirectories(path.getParent());
                Files.writeString(path,entry.getValue());
            }
            require(Files.readString(path).replace("\r","").equals(entry.getValue()),"Changed "+path);
        }
    }
    static void preview(Path file) throws IOException {
        int columns=6, rows=(sheet.size()+columns-1)/columns;
        var out=new BufferedImage(168*columns,173*rows,BufferedImage.TYPE_INT_RGB);
        var g=out.createGraphics();
        g.setColor(new Color(0x242430));
        g.fillRect(0,0,out.getWidth(),out.getHeight());
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        int i=0;
        for(var entry:sheet.entrySet()){
            int x=(i%columns)*168+20,y=(i/columns)*173+10;
            g.setColor(new Color(0x9a9796));g.fillRect(x,y,128,128);
            g.drawImage(entry.getValue(),x,y,128,128,null);
            g.setColor(Color.WHITE);
            g.drawString(entry.getKey(),x+64-g.getFontMetrics().stringWidth(entry.getKey())/2,y+18+128);
            i++;
        }
        g.dispose();Files.createDirectories(file.toAbsolutePath().getParent());
        require(ImageIO.write(out,"png",file.toFile()),"No PNG");
    }
    // Companion records for GenerateGearArt. Refresh only after reviewing the contact sheet.
    static void writeIndex() throws IOException {
        try {
            var hash=java.security.MessageDigest.getInstance("SHA-256");
            var hex=HexFormat.of();
            var rows=new StringBuilder("# Reviewed workshop item art. java tools/GenerateWorkshopArt.java --index\n");
            for(var e:pictures.entrySet()) if(e.getKey().startsWith("item/")){
                int ink=0;
                var buf=java.nio.ByteBuffer.allocate(1024);
                for(int rgb:pixels(e.getValue())){
                    buf.putInt(rgb);
                    if(rgb!=0)ink++;
                }
                rows.append("sprite\t").append(e.getKey().substring(5)).append("\t")
                        .append(hex.formatHex(hash.digest(buf.array()))).append("\t").append(ink).append("\n");
            }
            for(var e:models.entrySet()) if(e.getKey().startsWith("item/")){
                rows.append("model\t").append(e.getKey().substring(5)).append("\t")
                        .append(hex.formatHex(hash.digest(e.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8)))).append("\n");
            }
            Files.writeString(Path.of("tools/workshop-originals.tsv"),rows);
        } catch(java.security.NoSuchAlgorithmException ex) { throw new AssertionError(ex); }
    }
    public static void main(String[] args) throws IOException {
        Path output=null;
        boolean aether=false,field=false,index=false;
        for(int i=0;i<args.length;i++)switch(args[i]){
            case "--check" -> check=true;
            case "--index" -> index=true;
            case "--assets" -> root=Path.of(args[++i]);
            case "--preview" -> output=Path.of(args[++i]);
            case "--aether" -> aether=true;
            case "--field" -> field=true;
            default -> throw new IllegalArgumentException(args[i]);
        }
        require(!index||(!aether&&!field&&!check&&root.equals(Path.of("src/main/resources/assets/the_ancient_souls"))),
                "Use --index only when rebuilding the complete source asset set");
        require(!aether||!field,"Choose one legacy ore group");
        minerals();
        if(aether){
            pictures.keySet().removeIf(k->!k.equals("block/aether_ore"));
            models.clear();
        }else if(field){
            pictures.keySet().removeIf(k->!k.startsWith("block/expedition/"));
            models.clear();
        }else{
            bench();bags();shields();
        }
        verifyOrWrite();
        if(index)writeIndex();
        if(output!=null)preview(output);
        System.out.printf("Workshop art %s, %d textures, %d models%n",check?"checked":"rebuilt",pictures.size(),models.size());
    }
}

