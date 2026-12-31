package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.theancientsouls.clienthud.ClientKeys;
import dev.theancientsouls.clienthud.GuideScreen;
import dev.theancientsouls.clientmap.MapRelief;
import dev.theancientsouls.clientmap.MapSurvey;
import dev.theancientsouls.clientmap.ParchmentScreen;
import dev.theancientsouls.expedition.ExpeditionOres;
import dev.theancientsouls.world.GreatRangesGenerator;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Real key mappings, screens, player tickets and framebuffers in the isolated save-check client. */
final class CartographyCheck {
    private static final String LANGUAGE=Boolean.getBoolean("tas.uiEnglish")?"en":"zh";
    private static final boolean WIDE=Boolean.getBoolean("tas.mapWide");
    private static final int[] BAYER={0,8,2,10,12,4,14,6,3,11,1,9,15,7,13,5};
    private static int step,age,frames;
    private static String capture;
    private static BlockPos site;
    private static CompletableFuture<Void> work;
    private static long releases;
    private static boolean changingDimension;
    private static int coastAttempt;
    private static final RandomSource COAST=RandomSource.create(77113);
    private static Screen parent;

    private static BlockPos mountain(ServerLevel world) {
        expect(world.getChunkSource().getGenerator() instanceof GreatRangesGenerator,"missing -Pranges");
        var random=RandomSource.create(77113);
        for (int i=0;i<8192;i++) {
            int x=(random.nextInt(50000)-25000 & ~15)+8, z=(random.nextInt(50000)-25000 & ~15)+8;
            if (!ExpeditionOres.Seam.RIME.habitat(world.getUncachedNoiseBiome(x>>2,40,z>>2))) continue;
            var chunk=world.getChunk(x>>4,z>>4);
            int surface=chunk.getHeight(Heightmap.Types.WORLD_SURFACE,8,8);
            if (surface<96 || surface>290) continue;
            var at=new BlockPos(x,surface+6,z);
            if (ExpeditionOres.Seam.RIME.habitat(world.getBiome(at)) && !world.isCloseToVillage(at,2)) return at;
        }
        throw new IllegalStateException("no isolated highland");
    }

    private static BlockPos basalt(ServerLevel world) {
        // A pool hidden under a second cave is not a shoreline on the chart. Find a sea-level
        // surface under the first open gallery at the basalt delta / wastes boundary instead.
        for (int i=0;i<24000;i++) {
            int x=COAST.nextInt(1600)*16-12800+8, z=COAST.nextInt(1600)*16-12800+8;
            var a=world.getUncachedNoiseBiome((x-40)>>2,12,z>>2);
            var b=world.getUncachedNoiseBiome((x+40)>>2,12,z>>2);
            if (!(a.is(Biomes.BASALT_DELTAS) && b.is(Biomes.NETHER_WASTES)
                    || b.is(Biomes.BASALT_DELTAS) && a.is(Biomes.NETHER_WASTES))) continue;
            // Discard solid candidate columns using generator noise before requesting a full chunk.
            var source=world.getChunkSource();
            var column=source.getGenerator().getBaseColumn(x,z,world,source.randomState());
            if (!column.getBlock(31).is(Blocks.LAVA) || !column.getBlock(36).isAir()) continue;
            var chunk=world.getChunk(x>>4,z>>4);
            var pos=new BlockPos.MutableBlockPos();
            if (!chunk.getBlockState(pos.set(x,31,z)).is(Blocks.LAVA)) continue;
            int air=0;
            for (int y=126;y>=31;y--) {
                var state=chunk.getBlockState(pos.set(x,y,z));
                if (state.isAir()) { air++; continue; }
                if (air>=3 && !state.is(Blocks.BEDROCK)) {
                    if (y==31 && air>=7) return new BlockPos(x,36,z);
                    break;
                }
                air=0;
            }
        }
        throw new IllegalStateException("no lava basin");
    }

    private static BlockPos outerIsland(ServerLevel world) {
        var random=RandomSource.create(4477113);
        for (int i=0;i<8000;i++) {
            int x=1240+random.nextInt(96)*16, z=random.nextInt(128)*16-1016;
            if (!world.getUncachedNoiseBiome(x>>2,16,z>>2).is(Biomes.END_BARRENS)) continue;
            for (int side:new int[]{-1,1}) {
                int inland=x+32*side, offshore=x-32*side;
                if (!world.getUncachedNoiseBiome(offshore>>2,16,z>>2).is(Biomes.SMALL_END_ISLANDS)) continue;
                var land=world.getChunk(inland>>4,z>>4);
                if (land.getHeight(Heightmap.Types.WORLD_SURFACE,8,8)<48) continue;
                var sea=world.getChunk(offshore>>4,z>>4);
                if (sea.getHeight(Heightmap.Types.WORLD_SURFACE,8,8)<world.getMinBuildHeight())
                    return new BlockPos(x,108,z);
            }
        }
        throw new IllegalStateException("no outer End cliff");
    }

    private static void move(Minecraft mc,ResourceKey<Level> dimension) {
        mc.setScreen(null);
        releases=MapSurvey.stats().releases();
        changingDimension=mc.level.dimension()!=dimension;
        if (dimension==Level.NETHER) coastAttempt++;
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        work=server.submit(()->{
            ServerPlayer p=server.getPlayerList().getPlayer(id);
            var world=server.getLevel(dimension);
            site=dimension==Level.OVERWORLD?mountain(world):dimension==Level.NETHER?basalt(world):
                    changingDimension?new BlockPos(76,104,8):outerIsland(world);
            world.getChunkAt(site);
            p.setGameMode(GameType.CREATIVE);
            p.teleportTo(world,site.getX()+.5,site.getY(),site.getZ()+.5,155,42);
            p.getAbilities().flying=true;
            p.onUpdateAbilities();
            p.resetFallDistance();
            System.out.println("TAS_CHART_SITE "+dimension.location()+" "+site.toShortString());
        });
    }

    private static boolean surveyed(Minecraft mc,ResourceKey<Level> dim) {
        if (mc.level.dimension()!=dim || !MapSurvey.ready() || mc.screen!=null || age<75 || mc.getOverlay()!=null)
            return false;
        if (mc.player.getBlockX()!=site.getX() || mc.player.getBlockZ()!=site.getZ()) return false;
        int count=0;
        for (int i=-70;i<=70;i+=4) for (int j=-70;j<=70;j+=4) {
            if (MapSurvey.explored(site.getX()+i,site.getZ()+j)) count++;
        }
        if (dim==Level.NETHER) {
            if (age<145 || age%10!=0) return false;
            int total=0,known=0,lava=0,ash=0,red=0;
            // Use a stable common rectangle inside both view sizes, away from the Bayer fringe.
            for (int i=-55;i<=55;i++) for (int j=-28;j<=28;j++) {
                if (Math.abs(i)<=7 && Math.abs(j)<=7) continue;
                total++;
                int x=site.getX()+i,z=site.getZ()+j;
                if (!MapSurvey.explored(x,z)) continue;
                known++;
                if (!MapSurvey.visible(x,z)) continue;
                switch (MapSurvey.rgb(x,z)) {
                    case 0xf4ac42 -> lava++;
                    case 0x585250 -> ash++;
                    case 0x934c3b -> red++;
                }
            }
            boolean good=known*100>=total*82 && lava>=400 && ash>=120 && red>=350;
            if (!good && age<210) return false;
            System.out.println("TAS_CHART_COAST attempt="+coastAttempt+" known="+known+"/"+total
                    +" lava="+lava+" basalt="+ash+" red="+red+" accepted="+good);
            if (!good) {
                expect(coastAttempt<6,"no fully surveyed coast with all three inks");
                move(mc,Level.NETHER);
                age=0;
                return false;
            }
        } else if (count<950 || dim==Level.END && (age<150 || count<1000)) return false;
        if (dim!=Level.OVERWORLD && changingDimension)
            expect(MapSurvey.stats().releases()>releases,"textures not released on travel");
        expect(MapSurvey.pins().isEmpty(),"pins leaked to "+dim.location());
        return true;
    }

    private static ParchmentScreen chart(Minecraft mc) {
        expect(mc.screen instanceof ParchmentScreen,"missing map step "+step+" screen="+mc.screen);
        return (ParchmentScreen)mc.screen;
    }

    private static void binding(InputConstants.Key key) {
        ClientKeys.MAP.setKey(key);
        KeyMapping.resetMapping();
        KeyMapping.click(key);
    }

    private static void click(Screen screen,int x,int y,int button) {
        expect(screen.mouseClicked(x,y,button),"blocked mouse "+button+" at "+x+","+y+" step "+step);
        screen.mouseReleased(x,y,button);
    }

    private static void entrance(Minecraft mc,Screen source) {
        String title=Component.translatable(source instanceof GuideScreen ? "key.the_ancient_souls.map" : "journal.the_ancient_souls.map").getString();
        var map=source.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.getMessage().getString().startsWith(title)
                        && b.getMessage().getString().contains(ClientKeys.map().getString()))
                .findFirst().orElseThrow(()->new IllegalStateException("missing bound map caption "+source));
        click(source,map.getX()+map.getWidth()/2,map.getY()+map.getHeight()/2,0);
        expect(chart(mc).keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0) && mc.screen==source,"parent not restored");
    }

    private static void tool(ParchmentScreen map,int offset) {
        click(map,map.mapX()+12+offset,map.mapY()+map.mapHeight()+27,0);
    }

    private static void navigate(ParchmentScreen map) {
        int x=map.centerX(), z=map.centerZ();
        int px=map.screenX(x+9),py=map.screenY(z-7);
        expect(map.mouseScrolled(px,py,0,1) && map.zoom()==4,"wheel zoom");
        expect(Math.abs(map.screenX(x+9)-px)<=2 && Math.abs(map.screenY(z-7)-py)<=2,"wheel drift");
        tool(map,44);
        expect(map.zoom()==2,"minus button");
        tool(map,22);
        expect(map.centerX()==x && map.centerZ()==z,"center button");
        expect(map.mouseClicked(px,py,0) && map.mouseDragged(px+26,py-14,0,26,-14)
                && map.mouseReleased(px+26,py-14,0),"pan gesture");
        expect(map.centerX()==x-13 && map.centerZ()==z+7,"drag projection");
        click(map,map.screenX(x),map.screenY(z),1);
        expect(map.centerX()==x && map.centerZ()==z,"right-click location");
        for (int i=0;i<4;i++) {
            tool(map,116+i*22);
            expect(!map.layer(i),"disable layer "+i);
            tool(map,116+i*22);
            expect(map.layer(i),"enable layer "+i);
        }
        tool(map,44);
        expect(map.zoom()==1,"base zoom");
        tool(map,0);
        expect(map.inking(),"quill");
        click(map,map.screenX(x+99),map.screenY(z),0);
        expect(!map.editing() && !MapSurvey.explored(x+99,z) && MapSurvey.pins().isEmpty(),"charted remote location");
        tool(map,0);
        tool(map,88);
    }

    private static void write(ParchmentScreen map,int i) {
        int x=map.centerX()+16*(i-2), z=map.centerZ()+(i%2==0?-16:16);
        tool(map,0);
        click(map,map.screenX(x),map.screenY(z),0);
        expect(map.editing(),"pin editor "+i);
        String name=LANGUAGE.equals("zh")?"山径 m"+i:"Camp m"+i;
        for (char c:name.toCharArray()) expect(map.charTyped(c,0),"rejected pin character "+c);
        click(map,map.width/2-48+i*24,map.height/2-1,0);
        click(map,map.width/2-66,map.height/2+37,0);
        expect(!map.editing() && MapSurvey.pins().size()==i+1,"pin save "+i);
        var pin=MapSurvey.pins().get(i);
        expect(pin.x()==x && pin.z()==z && pin.icon()==i && pin.name().equals(name),"pin data "+pin);
    }

    private static void editFirst(ParchmentScreen map) {
        var pin=MapSurvey.pins().getFirst();
        click(map,map.screenX(pin.x()),map.screenY(pin.z()),1);
        expect(map.editing(),"right-click edit");
    }

    static boolean tick(Minecraft mc) {
        // A fresh isolated profile otherwise keeps the infinite movement toast above the map header.
        mc.getToasts().clear();
        if (work!=null) {
            if (!work.isDone()) return false;
            work.join();
            work=null;
        }
        if (mc.getOverlay()!=null || mc.player.tickCount<20 || !mc.player.isAlive()) return false;
        expect(++age<900,"map timeout "+step+" "+mc.screen+" at "+mc.player.blockPosition()+" "+MapSurvey.stats());
        switch (step) {
            case 0 -> {
                if (mc.screen!=null) return false;
                NeoForge.EVENT_BUS.addListener(CartographyCheck::frame);
                move(mc,Level.OVERWORLD);
            }
            case 1 -> {
                if (!surveyed(mc,Level.OVERWORLD)) return false;
                expect(ClientKeys.MAP.matches(GLFW.GLFW_KEY_M,0),"map default");
                for (var key:mc.options.keyMappings) if (key!=ClientKeys.MAP)
                    expect(!ClientKeys.MAP.same(key),"mapping conflict "+key.getName());
                KeyMapping.click(ClientKeys.MAP.getKey());
            }
            case 2 -> {
                if (mc.screen==null) return false;
                expect(chart(mc).keyPressed(GLFW.GLFW_KEY_M,0,0) && mc.screen==null,"M close");
                binding(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_I));
            }
            case 3 -> {
                if (mc.screen==null) return false;
                expect(!chart(mc).keyPressed(GLFW.GLFW_KEY_M,0,0)
                        && chart(mc).keyPressed(GLFW.GLFW_KEY_I,0,0) && mc.screen==null,"keyboard rebind close");
                binding(InputConstants.Type.MOUSE.getOrCreate(3));
            }
            case 4 -> {
                if (mc.screen==null) return false;
                expect(!chart(mc).mouseClicked(0,0,4) && chart(mc).mouseClicked(0,0,3) && mc.screen==null,"side-button rebind close");
                KeyMapping.click(ClientKeys.STATUS.getKey());
            }
            case 5 -> {
                if (mc.screen==null) return false;
                parent=mc.screen;
                expect(parent.getClass().getSimpleName().equals("StatusScreen"),"H screen");
                click(parent,parent.width/2,parent.height/2+96,0);
                expect(mc.screen instanceof dev.theancientsouls.clienthud.JournalScreen,"journal");
                entrance(mc,mc.screen);
                mc.screen.onClose();
                expect(mc.screen==parent,"journal lost H");
                click(parent,(parent.width-304)/2+45,(parent.height-230)/2+211,0);
                expect(mc.screen instanceof GuideScreen,"guide");
                entrance(mc,mc.screen);
                parent=null;
                mc.setScreen(null);
                ClientKeys.MAP.setToDefault();
                KeyMapping.resetMapping();
                KeyMapping.click(ClientKeys.MAP.getKey());
            }
            case 6 -> {
                if (!(mc.screen instanceof ParchmentScreen map) || age<10) return false;
                expect(map.centerX()==site.getX() && map.centerZ()==site.getZ(),"wrong chart origin");
                shot("overworld");
            }
            case 7 -> {
                var map=chart(mc);
                tool(map,88);
                expect(map.zoom()==4,"zoom four");
                shot("nearest");
            }
            case 8 -> {
                var map=chart(mc);
                tool(map,44);
                navigate(map);
                for (int i=0;i<5;i++) write(map,i);
                shot("pins");
            }
            case 9 -> {
                var map=chart(mc);
                for (int i=0;i<=5;i++) {
                    click(map,map.mapX()+12+182,map.mapY()+map.mapHeight()+27,1);
                    expect(map.layer(3) && map.pinFilter()==(i==5?-1:i),"pin category "+i);
                }
                editFirst(map);
                shot("editor");
            }
            case 10 -> {
                var map=chart(mc);
                expect(map.charTyped('!',0) && map.keyPressed(GLFW.GLFW_KEY_ENTER,0,0)
                        && MapSurvey.pins().getFirst().name().endsWith("!"),"rename");
                for (int i=5;i>0;i--) {
                    editFirst(map);
                    click(map,map.width/2,map.height/2+37,0);
                    expect(map.editing() && MapSurvey.pins().size()==i,"deletion confirmation");
                    click(map,map.width/2,map.height/2+37,0);
                    expect(!map.editing() && MapSurvey.pins().size()==i-1,"remove");
                }
                tool(map,44);
                expect(map.zoom()==1,"zoom one");
                shot("bayer");
            }
            case 11 -> {
                if (!MapOverlayCheck.tick(mc)) return false;
                move(mc,Level.NETHER);
            }
            case 12 -> {
                if (!surveyed(mc,Level.NETHER)) return false;
                ParchmentScreen.open(null);
            }
            case 13 -> {
                if (age<10) return false;
                shot("nether");
            }
            case 14 -> move(mc,Level.END);
            case 15 -> {
                if (!surveyed(mc,Level.END)) return false;
                ParchmentScreen.open(null);
            }
            case 16 -> {
                if (age<10) return false;
                shot("end");
            }
            case 17 -> move(mc,Level.END);
            case 18 -> {
                if (!surveyed(mc,Level.END)) return false;
                ParchmentScreen.open(null);
            }
            case 19 -> {
                if (age<20) return false;
                shot("outer");
            }
            case 20 -> {
                chart(mc).onClose();
                System.out.println("TAS_CHART_OK language="+LANGUAGE+" keys=M,I,mouse4,Esc,H,J,guide pins=5 edits=1 deletes=5 "
                        +"layers=4 zoom=1,2,4 pan=true dimensions=3 outer=true releases="+MapSurvey.stats().releases());
                return true;
            }
            default -> throw new IllegalStateException("unexpected step "+step);
        }
        age=0;
        step++;
        return false;
    }

    private static void shot(String name) {
        work=new CompletableFuture<>();
        frames=0;
        capture=name;
    }

    private static void frame(RenderFrameEvent.Post event) {
        if (capture==null) return;
        var mc=Minecraft.getInstance();
        if (mc.getOverlay()!=null || ++frames<3) return;
        String name=capture;
        capture=null;
        try (var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            var map=chart(mc);
            expect(image.getWidth()==(WIDE?1280:640) && image.getHeight()==(WIDE?720:480)
                    && map.width*2==image.getWidth() && map.height*2==image.getHeight(),"map GUI size");
            var dir=Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots"));
            image.writeToFile(dir.resolve("cartography_"+LANGUAGE+"_"+name+".png"));
            if (!name.equals("editor") && !name.equals("pins")) checkPixels(image,map,name);
            work.complete(null);
        } catch (IOException|RuntimeException | AssertionError problem) {
            work.completeExceptionally(problem);
        }
    }

    private static int rgb(NativeImage image,int x,int y) {
        int abgr=image.getPixelRGBA(x,y);
        return (abgr&255)<<16 | abgr&0xff00 | abgr>>16&255;
    }

    private static boolean close(int rgb,int expected) {
        return Math.abs((rgb&255)-(expected&255))<=2
                && Math.abs((rgb>>8&255)-(expected>>8&255))<=2
                && Math.abs((rgb>>16)-(expected>>16))<=2;
    }

    private static int depth(int x,int z) {
        for (int d=1;d<=8;d++) for (int i=-d;i<=d;i++) {
            int j=d-Math.abs(i);
            if (!MapSurvey.explored(x+i,z+j) || !MapSurvey.explored(x+i,z-j)) return d;
        }
        return 9;
    }

    private static boolean nearest(NativeImage im,int x,int y,int zoom,int color) {
        // For 4× and GUI scale 2, one voxel must cover an exact 8×8 physical square.
        for (int i=0;i<zoom*2;i++) for (int j=0;j<zoom*2;j++)
            if (!close(rgb(im,x+i,y+j),color)) return false;
        return true;
    }

    private static boolean besideVoid(int x,int z) {
        return MapSurvey.rgb(x+1,z)==1 || MapSurvey.rgb(x-1,z)==1
                || MapSurvey.rgb(x,z+1)==1 || MapSurvey.rgb(x,z-1)==1;
    }

    private static void checkPixels(NativeImage image,ParchmentScreen map,String name) {
        int zoom=map.zoom();
        int[] bins=new int[5];
        int[] snowLight=new int[5];
        int terrain=0,matched=0,solid=0,edge=0,kept=0,holes=0,voids=0,stars=0,lava=0,snow=0;
        int ash=0,red=0,shore=0,cliffs=0,low=Integer.MAX_VALUE,high=Integer.MIN_VALUE;
        for (int dx=-72;dx<=72;dx++) for (int dz=-72;dz<=72;dz++) {
            int x=map.centerX()+dx,z=map.centerZ()+dz;
            int u=map.screenX(x)-zoom/2, v=map.screenY(z)-zoom/2;
            if (u<map.mapX()+2 || v<map.mapY()+2 || u+zoom>=map.mapX()+map.mapWidth()-2
                    || v+zoom>=map.mapY()+map.mapHeight()-2 || !MapSurvey.explored(x,z)) continue;
            if (u<map.mapX()+40 && v<map.mapY()+40 || Math.abs(dx*zoom)<=13 && Math.abs(dz*zoom)<=13) continue;
            int px=u*2,py=v*2;
            int color=rgb(image,px,py);
            int base=MapSurvey.rgb(x,z);
            if (base==1) {
                if (close(color,0x694955)) stars++;
                else if ((color>>16)>178 && (color>>8&255)>125) voids++;
                continue;
            }
            int h=MapSurvey.height(x,z),n=MapSurvey.height(x,z-1),w=MapSurvey.height(x-1,z);
            if (n==Integer.MIN_VALUE) n=h;
            if (w==Integer.MIN_VALUE) w=h;
            int expected=MapRelief.shade(base,h,n,w);
            if (name.equals("bayer")) {
                int distance=depth(x,z);
                if (distance<=8) {
                    edge++;
                    boolean visible=BAYER[(z&3)*4+(x&3)]<2*distance-1;
                    expect(visible==MapSurvey.visible(x,z),"incorrect Bayer phase "+x+"/"+z);
                    if (visible && close(color,expected)) kept++;
                    if (!visible && !close(color,expected) && color>>16>170 && (color>>8&255)>120) holes++;
                    continue;
                }
            }
            if (!MapSurvey.visible(x,z)) continue;
            terrain++;
            if (!close(color,expected)) continue;
            matched++;
            int rise=h+h-n-w;
            int bin=rise<=-3?0:rise<0?1:rise==0?2:rise<3?3:4;
            bins[bin]++;
            if (zoom==4 && nearest(image,px,py,zoom,expected)) solid++;
            if (base==0xf4ac42 && h<127) lava++;
            if (base==0x585250) ash++;
            if (base==0x934c3b) red++;
            if (base==0xd9cf9e) {
                if (besideVoid(x,z)) shore++;
                if (Math.abs(h-n)>=2 || Math.abs(h-w)>=2) cliffs++;
                low=Math.min(low,h);
                high=Math.max(high,h);
            }
            if (base==0xe0e3d4 && h>=96) {
                snow++;
                // Hold the material constant. A renderer returning unshaded source colours
                // would still match its own reference but cannot pass this ordered light test.
                snowLight[bin]=(color>>16)+(color>>8&255)+(color&255);
            }
        }
        System.out.println("TAS_CHART_FRAME "+LANGUAGE+" "+name+" "+image.getWidth()+"x"+image.getHeight()
                +" zoom="+zoom+" terrain="+terrain+" matched="+matched+" nearest="+solid
                +" relief="+Arrays.toString(bins)+" edge="+edge+" kept="+kept+" paper="+holes
                +" snow="+snow+" snowLight="+Arrays.toString(snowLight)+" lava="+lava+" basalt="+ash+" red="+red
                +" void="+voids+" stars="+stars+" coast="+shore+" cliffs="+cliffs+" heightSpan="+(high<low?0:high-low));
        expect(terrain>300 && matched*10>=terrain*9,"terrain differs from surveyed pixels "+name);
        switch (name) {
            case "overworld" -> {
                expect(snow>30 && Arrays.stream(bins).allMatch(n->n>0) && snowLight[0]>0,"missing snow or relief level");
                for (int i=1;i<5;i++) expect(snowLight[i]-snowLight[i-1]>=10,"low snow contrast at level "+i);
            }
            case "nearest" -> expect(solid*100>=matched*98,"blurred integer zoom");
            case "bayer" -> expect(edge>300 && kept>edge/4 && holes>edge/4 && (kept+holes)*10>=edge*9,
                    "chart edge is not interleaved paper and terrain");
            case "nether" -> expect(matched>=4500 && lava>=350 && ash>=100 && red>=300,
                    "missing Nether shore, basalt, red stone or lava");
            case "end" -> expect(voids>100 && stars>0,"void ink or parchment missing");
            case "outer" -> expect(map.centerX()>1024 && matched>=1000 && voids>=900 && stars>=3
                            && shore>=20 && cliffs>=15 && high-low>=12,
                    "outer island cliff, coastline, star ink or void paper missing");
        }
    }
}
