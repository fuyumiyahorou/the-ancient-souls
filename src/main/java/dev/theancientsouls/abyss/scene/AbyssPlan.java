package dev.theancientsouls.abyss.scene;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Coordinates are relative to the city's arrival plane. Only the requested slice emits blocks. */
final class AbyssPlan {
    interface Sink {
        void place(int x,int y,int z,Block block);
        void tablet(int x,int y,int z,String name);
        void cache(int x,int z);
        void sentry(int x,int z,boolean cantor);
    }

    private final int x0,z0,hero;
    private final Sink out;

    private AbyssPlan(int dx,int dz,int hero,Sink sink) {
        this.x0=dx*16-8;
        this.z0=dz*16-8;
        this.hero=hero;
        this.out=sink;
    }

    static void draw(int dx,int dz,int hero,Sink sink) {
        if (Math.abs(dx)>2 || Math.abs(dz)>5 || hero<0 || hero>7) throw new IllegalArgumentException("Abyss slice");
        var plan=new AbyssPlan(dx,dz,hero,sink);
        plan.floor();
        plan.ruins();
        plan.portico();
        plan.cloisters();
        plan.courts();
        plan.rift();
        plan.procession();
    }

    private boolean here(int x,int z) { return x>=x0 && x<x0+16 && z>=z0 && z<z0+16; }

    private void put(int x,int y,int z,Block block) {
        if (here(x,z)) out.place(x,y,z,block);
    }

    private void pier(int x,int z,int height) {
        if (!here(x,z)) return;
        for (int y=0;y<height;y++) out.place(x,y,z,y==0 || y==height-1 ? Blocks.CHISELED_DEEPSLATE
                : (y==height-2 ? Blocks.SEA_LANTERN : Blocks.POLISHED_BLACKSTONE_BRICKS));
    }

    private void floor() {
        for (int x=x0;x<x0+16;x++) for (int z=z0;z<z0+16;z++) {
            int a=Math.abs(x),b=z<16 ? z+16 : z-48;
            int r=x*x+b*b;
            boolean dais=a<=18 && z>=-77 && z<=-57 && a<=91+z;
            boolean causeway=a<=14 && z>=-60 && z<=-40;
            boolean bridge=a<=16 && z>=9 && z<=23;
            if (!dais && !causeway && !bridge && r>36*36) continue;
            // The outer buttresses rise out of the void. The two inner discs stay completely level.
            boolean rim=r>34*34 && !dais && !causeway && !bridge || dais && (z==-77 || a==18 || a==91+z);
            int wear=Math.floorMod(193*x+47*z+x*z+hero,23);
            var tile=wear<2 ? Blocks.CRACKED_DEEPSLATE_TILES : wear<6 ? Blocks.DEEPSLATE_BRICKS : Blocks.DEEPSLATE_TILES;
            if (rim) tile=Blocks.CHISELED_DEEPSLATE;
            if (r<10 || Math.abs(r-14*14)<15 || Math.abs(r-24*24)<26)
                tile=z<16 ? Blocks.SMOOTH_BASALT : Blocks.PURPUR_BLOCK;
            if (a==3 || (b==0 && a<=24) || (a==Math.abs(b) && r<24*24)) tile=Blocks.POLISHED_BLACKSTONE;
            // Recessed lamps trace cardinal and diagonal bearings even when the arena is unlit.
            if ((a==3 && Math.floorMod(z,8)==0) || a==14 && b==0 || a==0 && Math.abs(b)==14
                    || a==Math.abs(b) && (a==10 || a==17) || a==24 && b==0
                    || a==21 && Math.abs(b)==12 || a==12 && Math.abs(b)==21)
                tile=Blocks.SEA_LANTERN;
            if (dais || causeway || bridge) {
                if (a==8 || a==13) tile=Blocks.POLISHED_DEEPSLATE;
                if (a==12 && (z==-54 || z==18) || x==-10 && z==-63) tile=Blocks.SEA_LANTERN;
                if (a<=2 && (z+a==-58 || z+a==-48 || z+a==10 || z+a==21)) tile=Blocks.CALCITE;
                if (a<=2 && Math.abs(z+70)<=1) tile=Blocks.REINFORCED_DEEPSLATE;
            }
            if (z<9 && x>=24 && x<=31 && Math.abs(b)<=1)
                tile=b==0 ? Blocks.POLISHED_BLACKSTONE : Blocks.CALCITE;
            if (z<9 && x>=26 && x<=30 && b==0 && x%2==0) tile=Blocks.SEA_LANTERN;
            out.place(x,-1,z,tile);
            // Taper the support ribs into the void. No writes outside this slice.
            if (rim || causeway && a==14 || bridge && a>=14 || a==3 && (causeway || bridge)
                    || r>27*27 && (a==Math.abs(b) || Math.abs(b)<=1)) {
                int depth=rim ? 2+wear%5 : 6-Math.abs(Math.floorMod(z,8)-4);
                for (int y=2;y<=depth;y++)
                    out.place(x,-y,z,y==depth ? Blocks.SMOOTH_BASALT : Blocks.DEEPSLATE_BRICKS);
            }
        }
    }

    private void ruins() {
        // Open return arch and the broken colonnades on either side of the approach.
        for (int side=-1;side<=1;side+=2) {
            pier(side*3,-70,6);
            for (int z=-75;z<=-45;z+=5) pier(side*14,z,z==-60 ? 9 : 3+Math.floorMod(z*side,5));
            for (int z=10;z<=22;z+=6) pier(side*14,z,7+(z-10)/3);
            for (int z=11;z<22;z++) if (z!=16) put(side*14,0,z,Blocks.POLISHED_BLACKSTONE_BRICKS);
            for (int i=1;i<=5;i++) {
                int rise=(5-i)/2;
                put(side*i,5+rise,-60,Blocks.DEEPSLATE_BRICKS);
                put(side*i,6+rise,-60,Blocks.CHISELED_DEEPSLATE);
                put(side*i,8+rise,16,Blocks.CRYING_OBSIDIAN);
                put(side*i,9+rise,16,Blocks.POLISHED_BLACKSTONE);
            }
            pier(side*6,-60,6);
            pier(side*6,16,9);
            for (int center=-16;center<=48;center+=64) {
                int[] widths={22,26,29,31,29,26,22};
                for (int i=0;i<widths.length;i++) {
                    int x=widths[i]*side,z=center+(i-3)*7;
                    int height=6+Math.floorMod(hero+i*5+side,9)+(center>0?4:0);
                    pier(x,z,height);
                    pier(x+side,z,height-2);
                    for (int k=1;k<=2;k++) {
                        put(x,0,z-k,Blocks.CHISELED_DEEPSLATE);
                        put(x,0,z+k,Blocks.CHISELED_DEEPSLATE);
                        put(x,height-k,z+k,center>0 ? Blocks.CRYING_OBSIDIAN : Blocks.DEEPSLATE_BRICKS);
                        put(x,height-k-1,z+k,Blocks.POLISHED_BLACKSTONE_BRICKS);
                    }
                }
            }
        }
        for (int i=-3;i<=3;i++) put(i,6,-70,Blocks.REINFORCED_DEEPSLATE);
        put(0,7,-60,Blocks.SEA_LANTERN);
        put(0,10,16,Blocks.SEA_LANTERN);
        // A tear in the sky behind the fragment. Leave the entire centre of both arenas open.
        for (int x=-9;x<=9;x++) {
            int h=18-Math.abs(x)+Math.floorMod(x,3);
            if (Math.abs(x)<=2) continue;
            pier(x,78,h);
            put(x,h,78,Blocks.CRYING_OBSIDIAN);
        }
    }

    private void post(int x,int z,int height,Block stone,Block light) {
        if (!here(x,z)) return;
        for (int y=0;y<height;y++) out.place(x,y,z,y==0 || y==height-1 ? Blocks.CHISELED_DEEPSLATE
                : y==height-2 ? light : stone);
    }

    // A split pediment above the original return frame. The central doorway
    // stays clear on both sides of the outbound teleport trigger.
    private void portico() {
        for (int side:new int[]{-1,1}) {
            for (int i=0;i<=4;i++) {
                int x=side*(4+i), h=12-i;
                post(x,-71,h,Blocks.POLISHED_BASALT,Blocks.SEA_LANTERN);
                if ((i&1)==0) post(x,-70,h-3,Blocks.POLISHED_BLACKSTONE_BRICKS,Blocks.SEA_LANTERN);
                for (int z=-74;z<=-72;z++) {
                    put(x,h-1+(z+72),z,Blocks.DEEPSLATE_TILES);
                    put(x,h-2+(z+72),z,Blocks.POLISHED_BLACKSTONE_SLAB);
                }
            }
            for (int z=-70;z<=-62;z++) {
                int h=9-Math.abs(z+66)/2;
                if (z%4==2 || z%4==-2) post(side*16,z,h,Blocks.POLISHED_BASALT,Blocks.SEA_LANTERN);
                put(side*16,h,z,Blocks.CHISELED_DEEPSLATE);
                put(side*15,h,z,Blocks.DEEPSLATE_TILE_SLAB);
                if (z!=-66) put(side*17,0,z,Blocks.DEEPSLATE_BRICK_SLAB);
            }
            // The two triangular flying braces frame the descent to the guards.
            for (int n=0;n<=6;n++) {
                int x=(7+n)*side;
                int h=8+Math.min(n,6-n);
                for (int z=-61;z<=-59;z++) {
                    put(x,h,z,Blocks.DEEPSLATE_TILES);
                    put(x,h-1,z,z==-60?Blocks.POLISHED_BASALT:Blocks.DEEPSLATE_TILE_SLAB);
                }
                if (n==3) {
                    put(x,h-2,-60,Blocks.CHAIN);
                    put(x,h-3,-60,Blocks.SEA_LANTERN);
                }
            }
        }
        for (int x=-3;x<=3;x++) {
            int h=8+(3-Math.abs(x));
            put(x,h,-70,Blocks.POLISHED_BLACKSTONE_BRICKS);
            put(x,h-1,-70,Math.abs(x)==3 ? Blocks.SEA_LANTERN : Blocks.CHISELED_DEEPSLATE);
        }
        put(0,9,-70,Blocks.SEA_LANTERN);
        put(0,8,-70,Blocks.CHAIN);
    }

    // Two roofed side paths give cover at the supply barrels and open back
    // onto the central approach. Keep the sentries and their lanes uncovered.
    private void cloisters() {
        for (int side:new int[]{-1,1}) for (int middle:new int[]{-53,16}) {
            boolean core=middle==16;
            var accent=core?Blocks.CRYING_OBSIDIAN:Blocks.OXIDIZED_COPPER;
            int length=core?6:5;
            for (int dz=-length;dz<=length;dz++) {
                int z=middle+dz;
                boolean end=Math.abs(dz)==length;
                if (end || dz==0) {
                    post(9*side,z,5,Blocks.POLISHED_BASALT,Blocks.SEA_LANTERN);
                    post(14*side,z,7,Blocks.POLISHED_BASALT,Blocks.SEA_LANTERN);
                } else if (dz%3!=0) {
                    put(14*side,0,z,Blocks.CHISELED_DEEPSLATE);
                    put(14*side,1,z,Blocks.DEEPSLATE_BRICK_SLAB);
                }
                for (int i=8;i<=14;i++) {
                    int h=5+(i-8)/3;
                    put(i*side,h,z,i==14?accent:Blocks.DEEPSLATE_TILES);
                    if (end || dz==0) put(i*side,h-1,z,Blocks.CHISELED_DEEPSLATE);
                    if (i==11 && (dz==0 || end)) put(i*side,h-2,z,Blocks.SEA_LANTERN);
                }
            }
            // An open double arch across the threshold of the fragment hall.
            if (core) for (int z:new int[]{13,19}) {
                post(side*6,z,7,Blocks.POLISHED_BASALT,Blocks.SEA_LANTERN);
                for (int i=0;i<6;i++) {
                    int h=7+(6-i)/2;
                    put(side*i,h,z,i==0?Blocks.SEA_LANTERN:accent);
                    put(side*i,h-1,z,Blocks.POLISHED_BLACKSTONE_BRICKS);
                }
                for (int dz=13;dz<=19;dz++) put(side*6,7,dz,Blocks.CHISELED_DEEPSLATE);
            }
        }
    }

    private void courts() {
        // Follow the seven bearings of the old pier line. Broken upper walkways
        // and tapering spires replace the row of disconnected rectangular posts.
        int[] line={22,26,29,31,29,26,22};
        for (int center:new int[]{-16,48}) for (int side:new int[]{-1,1}) {
            boolean core=center==48;
            var accent=core?Blocks.CRYING_OBSIDIAN:Blocks.OXIDIZED_COPPER;
            for (int n=0;n<6;n++) for (int d=0;d<=7;d++) {
                int z=center+(n-3)*7+d;
                int w=(line[n]*(7-d)+line[n+1]*d+3)/7;
                int height=(core?11:8)+Math.min(d,7-d);
                if (d==0 || d==7) {
                    int tip=height+3+Math.floorMod(hero+z*side,5);
                    post((w+1)*side,z,tip,Blocks.POLISHED_BASALT,Blocks.SEA_LANTERN);
                    put((w+1)*side,tip,z,accent);
                }
                if (d>=3 && d<=4 && Math.floorMod(n+side+hero,4)==0) continue;
                put(w*side,height,z,Blocks.DEEPSLATE_TILES);
                put(w*side,height-1,z,Blocks.CHISELED_DEEPSLATE);
                put((w+1)*side,height,z,accent);
                if (d==3) {
                    put(w*side,height-2,z,Blocks.CHAIN);
                    put(w*side,height-3,z,Blocks.SEA_LANTERN);
                }
            }
            // Lateral chapels open toward the court, with a raised rear screen,
            // two entries and seats under the eaves. Outside both combat discs.
            for (int dz=-5;dz<=5;dz++) {
                int z=center+dz;
                int h=9-Math.abs(dz)/2;
                for (int u=27;u<=34;u++) {
                    int x=u*side;
                    if (u==34 && Math.abs(dz)!=3) {
                        for (int y=0;y<h;y++) put(x,y,z,(y+Math.abs(dz))%4==0 ? accent : Blocks.DEEPSLATE_BRICKS);
                    }
                    if (u==27 && Math.abs(dz)==5) post(x,z,6,Blocks.POLISHED_BASALT,Blocks.SEA_LANTERN);
                    if (Math.abs(dz)==4 && u>=29 && u<=32) put(x,0,z,Blocks.DEEPSLATE_TILE_SLAB);
                    int roof=h-(34-u)/3;
                    put(x,roof,z,u==27?accent:Blocks.DEEPSLATE_TILES);
                    if (Math.abs(dz)==5) put(x,roof-1,z,Blocks.CHISELED_DEEPSLATE);
                }
            }
            if (core || side<0) continue;
            // Same pillar foot as 0.54.6. The interaction survives without
            // replacing a single block in a city built before the altar.
            put(31,0,center,Blocks.CHISELED_DEEPSLATE);
            put(31,1,center,Blocks.SEA_LANTERN);
            put(31,2,center,Blocks.CHISELED_DEEPSLATE);
            for (int dz:new int[]{-2,-1,1,2}) {
                int h=2+Math.abs(dz);
                post(31,center+dz,h,Blocks.POLISHED_BASALT,Blocks.SEA_LANTERN);
                put(31,h,center+dz,Blocks.AMETHYST_BLOCK);
            }
        }
    }

    private void rift() {
        // The fragment is backed by an open, fractured mandorla. Its lower
        // supports rise from the floor instead of floating over the void.
        for (int side:new int[]{-1,1}) {
            for (int i=0;i<=14;i++) {
                int w=14-i;
                int z=76-(w*w)/65;
                int h=4+i;
                if (w==14 || w==10) post(w*side,z,h,Blocks.POLISHED_BASALT,Blocks.SEA_LANTERN);
                if (w==6 || w==1 && side>0) continue;
                put(w*side,h,z,Blocks.CRYING_OBSIDIAN);
                put(w*side,h-1,z,Blocks.POLISHED_BLACKSTONE);
                put(w*side,h,z+1,Blocks.PURPUR_BLOCK);
                if (w%4==0) put(w*side,h-2,z,Blocks.SEA_LANTERN);
            }
        }
        for (int y=4;y<=12;y++) {
            int span=3-Math.abs(y-8)*3/4;
            for (int x=-span;x<=span;x++) put(x,y,77,
                    Math.abs(x)==span ? Blocks.AMETHYST_BLOCK : x==0 ? Blocks.SEA_LANTERN : Blocks.PURPUR_BLOCK);
        }
    }

    // The eight expedition emblems are stone mosaics. Each uses a separate, legible outline.
    private static final String[][] SEALS={
        {"#...#...#","#########","..#.#.#..","..#.#.#..","...###...","....#...."},
        {".#..#..#.","###.#.###","#.#.#.#.#","...###...","...#.#...","..#####.."},
        {"....#....",".#######.","###.#.###","#...#...#","....#....","....#...."},
        {"....#....","#..###..#","##..#..##",".#######.",".#.#.#.#.",".#######."},
        {"......#..",".....##..","...#.....","..##.#...",".#.##....","#...#...."},
        {"....#....",".#..#..#.","..#####..","#########","...###...","..#...#.."},
        {"..#####..",".#######.",".#..#..#.",".###.###.","..##.##..","...###..."},
        {"..#####..",".#.....#.",".#..#..#.",".#..#..#.",".#######.","#########"}
    };

    private void procession() {
        for (int x=-4;x<=4;x++) for (int y=0;y<7;y++) {
            var face=y==0 ? Blocks.CHISELED_DEEPSLATE
                    : SEALS[hero][6-y].charAt(x+4)=='#' ? Blocks.CALCITE : Blocks.POLISHED_BLACKSTONE;
            put(x-10,y,-61,face);
        }
        if (here(-9,-62)) out.tablet(-9,1,-62,"history."+hero);
        memorial(6,-62,"exodus");
        memorial(-7,11,"last");
        if (here(-12,-53)) out.cache(-12,-53);
        if (here(12,19)) out.cache(12,19);
        if (here(-7,-51)) out.sentry(-7,-51,false);
        if (here(7,-46)) out.sentry(7,-46,true);
        if (here(7,18)) out.sentry(7,18,false);
        if (here(-7,21)) out.sentry(-7,21,true);
    }

    private void memorial(int x,int z,String text) {
        pier(x,z+1,3);
        if (here(x,z)) out.tablet(x,1,z,text);
    }
}
