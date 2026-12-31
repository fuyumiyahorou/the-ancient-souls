package dev.theancientsouls.clienthud;

import dev.theancientsouls.world.Climate;
import java.util.ArrayList;
import net.minecraft.client.gui.GuiGraphics;

/** Original 9-pixel HUD glyphs. Collapse adjacent pixels at load time and batch with the HUD background. */
enum HudGlyph {
    ANVIL("iwjpvz",new int[]{0x21192f,0xf9f4ff,0xd7c2ff,0xb18bf7,0x7752b3,0x503873},
            "iiiiiiiii","iwwwwwjji",".ijppppvi","..iivvvzi","...ijvvi.","...ijvvi.","..ijjppvi","..ivvvvzi","..iiiiiii"),
    CLOCK("klgowds",new int[]{0x201520,0xfff79a,0xffc32c,0xb45718,0xfffdf0,0x8286b4,0xd8e3fa},
            "..kkkkk..",".kllggok.","klwwkwsgk","kgwwkwsgk","kgwwkkkgk","kgwwsssgk","kogsssdok",".koogook.","..kkkkk.."),
    LEAF("kwlgsd",new int[]{0x112617,0xedff9b,0xb0ec40,0x62bf29,0x358629,0x23531b},
            ".....kkkk","...kkkwlk","..kwwllgk",".kwllgsgk",".kllgsgsk",".klgsgdk.",".ksgsdk..",".kdkkk...",".kk......"),
    SUN("kwlgod",new int[]{0x301c13,0xfffed1,0xfff064,0xffb715,0xf7740b,0xb84208},
            "...kkk...",".kkkgkkk.",".kgologk.","kklwwlokk","kglwllggk","kkolggokk",".kgodogk.",".kkkgkkk.","...kkk..."),
    FALL("kwlgod",new int[]{0x361816,0xfff198,0xffac30,0xf76a17,0xc03611,0x872714},
            "...kkk...","..kklkk..","kkklwlkkk","klklglkgk","kglggogok",".kogogok.","..kkodkk.","...kgk...","...kkk..."),
    SNOW("kwlig",new int[]{0x112035,0xffffff,0xaffaff,0x63d0ff,0x2976cd},
            "...kkk...",".kkkwkkk.",".klkwkik.","kkkwlwkkk","kwllwiiik","kkklilkkk",".kikikgk.",".kkkikkk.","...kkk..."),
    RAIN("kwlig",new int[]{0x141d37,0xf4fbff,0xb2d6f6,0x439dff,0x254eaa},
            "..kkkkk..",".kwwllkk.","kwwlllilk","klliiggik",".kkkkkkk.",".kik.kik.","klikkilk.","kikkkik..",".kk..kk.."),
    DAY("kwygods",new int[]{0x291a1a,0xfffbe6,0xffe15c,0xf59b19,0xa94f14,0x9b7566,0xe9cea2},
            ".kk...kk.","kwkkkkkyk","kwyggggok","koooooook","kwwwwwwsk","kwdsdsdsk","kwwwwwwsk","kssssssdk","kkkkkkkkk"),
    SOUL("kwligd",new int[]{0x0b192d,0xebffff,0x88fffe,0x19e8ea,0x0496c1,0x244589},
            "....kk...","...kik...","..klikkk.","kkkilkgk.","kgilwligk","kilwwligk","kgllligdk",".kigggdk.","..kkkkk.."),
    THERMAL("kwlgd",new int[]{0x171827,0xffffff,0xb5cadf,0x637995,0x3d4b69},
            "...kkk...","..kwlgk..","..kl.gkkk","..kl.gk..","..kl.gkkk",".kkl.gkk.",".kwl.lgk.",".klg.gdk.","..kkkkk.."),
    THIRST(0xffba61,0xb5672b,
            "....#....","...###...","...###*..","..#*###..",".#*##..+.",".##..##+.","...####+.",".+####+..","..++++..."),
    PARASITE(0xf99773,0xb03e45,
            "....++...","...#*##+.",".+.##+.+.",".#..+#...","..####...","...+###+.",".###+.#+.",".#+..+...","..+++...."),
    RELIEF(0x70ebd1,0x288575,
            ".........","...###...","...#*#...","..##*##..",".#*****#.",".++#*#++.","...###...","...+++...","........."),
    HUNT(0x96cfff,0x4f7db5,
            "......*..","..#..***.",".#+...*..",".#++.....","##++..#..","##*#..#+.",".#*####+.",".+####+..","..++++..."),
    TIDE(0xff9a48,0xb83924,
            "....+....","....#+...","...##+...","..+##+.++",".+###++#+",".##*####+",".#***##+.","..#**#+..","...+++..."),
    DRIFT(0xdd96ff,0x9253bf,
            "....+....","....#..#.","...##+...","..+#*##..","+##***##+","..##*#+..","...+##...",".#..#....","....+...."),
    WARN(0xffdc85,0xb17532,
            "....#....","...###...","...#+#...","..##+##..","..##+##..",".#######.",".###+###.","#########","+++++++++"),
    ACTIVE(0xff9988,0xa14c43,
            "##.....##",".#*...*#.","..#*.*#..","...#*#...",".+.###.+.","..#####..","..#+.+#..",".#.+.+.#.","+.......+"),
    GUARD(0xe8edfa,0x6091cb,
            "...###...",".##***##.",".#+++++#.",".#+*+++#.",".#+*+++#.",".#+++++#.","..#+++#..","...#+#...","....#...."),
    EMPTY(0xff9470,0xc8482b,
            "...####..","..##*#...",".##*#+...",".###+##..","#######..","...##+...","..##+....","..#+.....",".+.......");

    private record Span(int x,int y,int end,int color) {}
    private final Span[] spans;

    HudGlyph(int face,int shade,String... rows) {
        this("*#+",new int[]{0xffffff,face,shade},rows);
    }

    HudGlyph(String symbols,int[] colors,String... rows) {
        var lines = new ArrayList<Span>();
        for (int y=0;y<rows.length;y++) {
            var row=rows[y];
            for (int x=0;x<row.length();) {
                char pixel=row.charAt(x);
                int start=x++;
                while (x<row.length() && row.charAt(x)==pixel) x++;
                if (pixel!='.') lines.add(new Span(start,y,x,0xff000000 |
                        colors[symbols.indexOf(pixel)]));
            }
        }
        spans=lines.toArray(Span[]::new);
    }

    void draw(GuiGraphics g,int x,int y) {
        for (var line:spans) g.fill(x+line.x,y+line.y,x+line.end,y+line.y+1,line.color);
    }

    static HudGlyph season(Climate.Season season) {
        return switch (season) {
            case SPRING, THAW -> LEAF;
            case SUMMER, DRY, SHORT_SUMMER -> SUN;
            case AUTUMN -> FALL;
            case WINTER, LONG_WINTER -> SNOW;
            case WET -> RAIN;
            case NONE -> DAY;
        };
    }
}
