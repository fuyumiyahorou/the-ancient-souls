import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

final class MarshalArt {
    private static final int[] PALETTE={
        0xff1a1125,0xff2f263a,0xff514052,0xff715965,0xff857582,0xffb49b8d,0xffddba87,0xffe3d3ac,
        0xfffff4ce,0xffed4136,0xff753029,0xffa14729,0xffc95c24,0xffea8133,0xffffbe52,0xffffe58f
    };

    static void generate(Path root) throws IOException {
        draw(root,"marshal_sigil",
            "................",
            "....00....00....",
            "...0EA0..0EA0...",
            "...0DB0000BA0...",
            "..0EED5554EEA0..",
            "..0BD6788765A0..",
            "..0A54233224B0..",
            "..052812218250..",
            "..042991199240..",
            "...0454114420...",
            "....0A3682B0....",
            "....0EA54ED0....",
            ".....0D10B0.....",
            ".....0B00A0.....",
            "......0..0......",
            "................");
        draw(root,"infernal_charm",
            "...00......00...",
            "..0DE0....0ED0..",
            "..0AB0....0BA0..",
            "...0ED0000DE0...",
            "....0BD77DB0....",
            "...00E5FF5E00...",
            "..0DE572278ED0..",
            ".0A5542894245B0.",
            ".0B4712FF3124A0.",
            "..0E52199324D0..",
            "..0A85323275A0..",
            "...0ED47865D0...",
            "....0AE75EA0....",
            ".....0CEF50.....",
            "......0BD0......",
            ".......00.......");
    }

    private static void draw(Path root,String id,String... grid) throws IOException {
        var image=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<16;y++) for(int x=0;x<16;x++) {
            char c=grid[y].charAt(x);
            if(c!='.') image.setRGB(x,y,PALETTE[Character.digit(c,16)]);
        }
        KitArt.png(root,"textures/item/kit/"+id+".png",image);
        KitArt.json(root,"models/item/"+id+".json",KitArt.partModel(id,image));
    }
}
