import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

/** Regenerate the committed 1:1 glyphs with java tools/GenerateKeyCaps.java from the project root.
 * FontManager merges font definition stacks. Only U+EF40 onward in the private use area is added.
 * A number of HUD paths use Component.getString(), so this also works after a Style is stripped.
 */
public final class GenerateKeyCaps {
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final String[] LETTERS = {
        "25755","65656","34443","65556","74647","74644","34553","55755","72227","11152",
        "55655","44447","57755","57775","25552","65644","25573","65655","34216","72222",
        "55557","55552","55775","55255","55222","71247",
        "75557","26227","61247","61216","55711","74616","34752","71122","75757","25716"
    };
    private static final String[] TAGS = {
        "SHIFT","CTRL","ALT","ESC","TAB","ENTER","SPACE","PGUP","PGDN","HOME","END","DEL","INS","BACK",
        "CAPS","CMD","WIN","LSHIFT","RSHIFT","LCTRL","RCTRL","LALT","RALT","NUM","UP","DN","LT","RT","ARROWS",
        "F1","F2","F3","F4","F5","F6","F7","F8","F9","F10","F11","F12","F13","F14","F15","F16","F17",
        "F18","F19","F20","F21","F22","F23","F24","F25","M4","M5","M6","M7","M8"
    };
    static final int CELL=30, HEIGHT=9, COLUMNS=8;
    private static final int INK=0xffffffff, EDGE=0xffe5e5e5, FACE=0xff242424, LOW=0xff9e9e9e;
    private static final BufferedImage SHEET=new BufferedImage(COLUMNS*CELL,13*HEIGHT,BufferedImage.TYPE_INT_ARGB);
    static void mark(int index,int x,int y,int c) {
        SHEET.setRGB(index%COLUMNS*CELL+x,index/COLUMNS*HEIGHT+y,c);
    }
    static void cap(int i,String name) {
        int w=4*name.length()+3;
        for(int x=0;x<w;x++) for(int y=0;y<HEIGHT;y++) {
            boolean side=x==0||x==w-1;
            if(side && (y==0||y==8)) continue;
            mark(i,x,y,y==8?LOW:y==0||side?EDGE:FACE);
        }
        for(int k=0;k<name.length();k++) {
            String rows=LETTERS[ALPHABET.indexOf(name.charAt(k))];
            for(int y=0;y<5;y++) for(int x=0;x<3;x++)
                if(((rows.charAt(y)-'0') & 4>>x)!=0) mark(i,2+k*4+x,2+y,INK);
        }
    }
    static void symbol(int i,String... pixels) {
        for(int y=0;y<pixels.length;y++) for(int x=0;x<pixels[y].length();x++)
            mark(i,x,y,switch(pixels[y].charAt(x)){case '#' -> INK;case '+' -> LOW;case '.' -> FACE;default -> 0;});
    }
    public static void main(String[] args) throws Exception {
        int i=0;
        for(int c=0;c<ALPHABET.length();c++) cap(i++,ALPHABET.substring(c,c+1));
        for(String name:TAGS) cap(i++,name);
        for(String buttons:List.of("###...+", "+...###", "+..#..+")) {
            String b2=buttons.equals("+..#..+")?"+.###.+":buttons;
            symbol(i++," +++++ ",buttons,b2,buttons,"+++++++","+.....+","+.....+"," +...+ ","  +++  ");
        }
        for(int arrows=0;arrows<3;arrows++) {
            boolean up=arrows!=2,down=arrows!=1;
            symbol(i++,up?"  #  ":"",up?" ### ":"",up?"#####":""," .#. "," .#. "," .#. ",
                    down?"#####":"",down?" ### ":"",down?"  #  ":"");
        }
        symbol(i++," +++++     ","###...+    ","###...+  # ","###...+   #","+++++++####","+.....+   #","+.....+  # "," +...+     ","  +++      ");
        symbol(i++," +++++ ","+.....+","+.#.#.+","+..#..+","+.#.#.+","+.....+","+.....+","+.....+"," +++++ ");
        symbol(i++,"   #   ","  ###  ","#  #  #","#######","#  #  #","  ###  ","   #   ","",""); 
        if(i!=104) throw new AssertionError("Atlas size "+i);
        Path assets=Path.of("src/main/resources/assets");
        Path out=assets.resolve("the_ancient_souls/textures/font/keycaps.png");
        Files.createDirectories(out.getParent());
        ImageIO.write(SHEET,"png",out.toFile());
        Path font=assets.resolve("minecraft/font/default.json");
        Files.createDirectories(font.getParent());
        StringBuilder json=new StringBuilder("""
                {
                  "providers": [
                    {
                      "type": "bitmap",
                      "file": "the_ancient_souls:font/keycaps.png",
                      "ascent": 8,
                      "height": 9,
                      "chars": [
                """);
        for(int j=0;j<i;j++) {
            if(j%COLUMNS==0) json.append("        \"");
            json.append(String.format("\\u%04x",0xef40+j));
            if(j%COLUMNS==COLUMNS-1) json.append(j+1<i?"\",\n":"\"\n");
        }
        Files.writeString(font,json+"      ]\n    }\n  ]\n}\n");
    }
}
