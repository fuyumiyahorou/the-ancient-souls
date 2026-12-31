package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.materials.Materials;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderItemInFrameEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Integrated JVM residency fixture. Register only for campsoak, never for the mod-free baseline. */
public final class CampSoak {
    private static final int SECONDS = Integer.parseInt(System.getenv().getOrDefault("TAS_CAMP_SECONDS","20"));
    private static final int ROUNDS = 3, ITEMS = 27, ALL = (1 << ITEMS) - 1;
    private static final BlockPos CAMP = new BlockPos(-184,196,264);
    private static final BlockPos CAMERA = CAMP.south(7);
    private static final AABB WALL = new AABB(CAMP.above(2)).inflate(5,2,1);
    private static final List<String> FINISHES = List.of("frost_iron","ember_steel","violet_steel",
            "dark_steel","white_gold","red_gold","violet_gold","dark_gold","ebony");
    private static final long SECOND = 1_000_000_000L;
    private enum Stage { START, SETUP, SETTLE, CHECK, SAMPLE, RELOAD, SAVE }
    private static Stage stage = Stage.START;
    private static CompletableFuture<Void> task;
    private static int round, drawn, events, settled, waiting;
    private static long reloadStart;
    private static String profile, settings, sprites;
    private static int[] reference;
    private static Window window; // client thread
    private static volatile Window sampling; // published to the integrated server, released via done

    private static final class Window {
        final LongArrayList frames = new LongArrayList(SECONDS*120);
        final LongArrayList ticks = new LongArrayList(SECONDS*21);
        final LongArrayList heap = new LongArrayList(SECONDS*21);
        final CompletableFuture<Integer> done = new CompletableFuture<>();
        final long gcCount = gc(false), gcTime = gc(true);
        final long start = System.nanoTime() + SECOND/4, end = start + SECONDS*SECOND;
        long lastFrame;
    }

    static int timeoutTicks() {
        expect(SECONDS>=1 && SECONDS<=3600,"TAS_CAMP_SECONDS should be 1..3600 per window");
        return 4200 + ROUNDS*SECONDS*30;
    }

    @SubscribeEvent
    public static void serverTick(ServerTickEvent.Post event) {
        var w = sampling;
        if (w==null) return;
        long now = System.nanoTime();
        if (now<w.start) return;
        var server = event.getServer();
        if (now>=w.end) {
            sampling = null;
            w.done.complete(server.overworld().getChunkSource().getLoadedChunksCount());
            return;
        }
        var costs = server.getTickTimesNanos();
        w.ticks.add(costs[server.getTickCount()%costs.length]);
        var jvm = Runtime.getRuntime();
        w.heap.add(jvm.totalMemory()-jvm.freeMemory());
    }

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Pre event) {
        if (window==null) return;
        long now = System.nanoTime();
        if (now<window.start || now>=window.end) return;
        if (window.lastFrame!=0) window.frames.add(now-window.lastFrame);
        window.lastFrame = now;
    }

    @SubscribeEvent
    public static void displayed(RenderItemInFrameEvent event) {
        if (events==ALL || event.getItemStack().isEmpty()) return;
        int i = index(event.getItemFrameEntity());
        if (i>=0) events |= 1 << i;
    }

    public static void observeFrame(ItemFrame frame) {
        if (drawn==ALL || frame.getItem().isEmpty()) return;
        int i = index(frame);
        if (i>=0) drawn |= 1 << i;
    }

    private static int index(ItemFrame frame) {
        var pos = frame.getPos();
        int col=pos.getX()-CAMP.getX()+4, row=pos.getY()-CAMP.getY()-1;
        return pos.getZ()==CAMP.getZ() && col>=0 && col<9 && row>=0 && row<3 ? row*9+col : -1;
    }

    private static ItemStack sample(int i) {
        var metal=FINISHES.get(i%9);
        var other=FINISHES.get((i+1)%9);
        if (i>=18) return Equipment.create("pickaxe",metal);
        var grip=new ItemStack(Items.BONE);
        var tie=Materials.PLANT_FIBER.toStack();
        if (i>=9) return EquipmentTemplate.SWORD.assemble(List.of(
                Equipment.parts(Equipment.create("sword",metal)).getFirst(),grip,Equipment.guard(other),tie));
        return EquipmentTemplate.DOUBLE_AXE.assemble(List.of(
                Equipment.parts(Equipment.create("axe",metal)).getFirst(),
                Equipment.parts(Equipment.create("axe",other)).getFirst(),grip,tie));
    }

    private static void build(ServerPlayer p) {
        var world=p.serverLevel();
        var server=world.getServer();
        p.setGameMode(GameType.CREATIVE);
        world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
        world.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false,server);
        world.setDayTime(6000);
        world.setWeatherParameters(6000,0,false,false);
        for (var pos : BlockPos.betweenClosed(CAMP.offset(-7,-1,-2),CAMP.offset(7,5,7))) {
            var block=pos.getY()<CAMP.getY() ? Blocks.STONE_BRICKS
                    : pos.getZ()==CAMP.getZ()-1 ? Blocks.SPRUCE_PLANKS : Blocks.AIR;
            world.setBlock(pos,block.defaultBlockState(),2);
        }
        world.setBlock(CAMP,Blocks.BARREL.defaultBlockState(),2);
        world.setBlock(CAMP.west(2),Materials.ASSEMBLY_TABLE.get().defaultBlockState(),2);
        world.setBlock(CAMP.east(2),Blocks.CRAFTING_TABLE.defaultBlockState(),2);
        world.setBlock(CAMP.east(4).south(3),Blocks.CAMPFIRE.defaultBlockState(),2);
        world.setBlock(CAMP.west(4).south(3),Blocks.LANTERN.defaultBlockState(),2);
        var barrel=(BarrelBlockEntity)world.getBlockEntity(CAMP);
        p.getInventory().clearContent();
        p.getInventory().selected=0;
        for (int i=0;i<ITEMS;i++) {
            var item=sample(i);
            expect(!item.isEmpty(),"empty display stack "+i);
            var frame=new ItemFrame(world,CAMP.offset(i%9-4,1+i/9,0),Direction.SOUTH);
            frame.setItem(item,false);
            expect(frame.survives() && world.addFreshEntity(frame),"cannot place frame "+i);
            barrel.setItem(i,item.copy());
            if (i<9) p.getInventory().setItem(i,item.copy());
        }
        barrel.setChanged();
        p.inventoryMenu.broadcastFullState();
        PlayerState.setSouls(p,271);
        p.teleportTo(world,CAMERA.getX()+.5,CAMERA.getY(),CAMERA.getZ()+.5,180,-7);
    }

    private static List<ItemFrame> verifyWall(Level world) {
        var frames=world.getEntitiesOfClass(ItemFrame.class,WALL);
        int seen=0;
        for (var frame:frames) {
            int i=index(frame);
            expect(i>=0 && frame.getDirection()==Direction.SOUTH && ItemStack.matches(frame.getItem(),sample(i)),
                    "frame position, orientation or parts changed "+i);
            seen |= 1 << i;
        }
        expect(frames.size()==ITEMS && seen==ALL,"incomplete display "+frames.size()+"/"+seen);
        return frames;
    }

    private static void verifyServer(ServerPlayer p,boolean flush) {
        var world=p.serverLevel();
        expect(p.blockPosition().equals(CAMERA) && PlayerState.souls(p)==271 && p.isCreative(),"camp player state");
        expect(world.getBlockState(CAMP.west(2)).is(Materials.ASSEMBLY_TABLE.get())
                && world.getBlockState(CAMP.east(4).south(3)).is(Blocks.CAMPFIRE),"camp blocks");
        verifyWall(world);
        expect(world.getBlockEntity(CAMP) instanceof BarrelBlockEntity,"missing camp barrel");
        var barrel=(BarrelBlockEntity)world.getBlockEntity(CAMP);
        for (int i=0;i<ITEMS;i++) {
            expect(ItemStack.matches(barrel.getItem(i),sample(i)),"stored equipment changed "+i);
            if (i<9) expect(ItemStack.matches(p.getInventory().getItem(i),barrel.getItem(i)),"hotbar changed "+i);
        }
        if (flush) expect(world.getServer().saveEverything(true,true,false),"camp save failed");
    }

    private static String configuration(Minecraft mc) {
        var options=mc.options;
        return "size="+mc.getWindow().getWidth()+"x"+mc.getWindow().getHeight()
                +" graphics="+options.graphicsMode().get()+" render="+options.renderDistance().get()
                +" simulation="+options.simulationDistance().get()+" mipmap="+options.mipmapLevels().get()
                +" fpsLimit="+options.framerateLimit().get()+" vsync="+options.enableVsync().get()
                +" fov="+options.fov().get()+" camera="+options.getCameraType()
                +" packs="+mc.getResourcePackRepository().getSelectedIds();
    }

    private static void verifyModels(Minecraft mc) {
        var layers=new TreeSet<String>();
        var random=RandomSource.create(77113);
        for (var frame:verifyWall(mc.level)) {
            int i=index(frame);
            var stack=frame.getItem();
            if (i<9) expect(ItemStack.matches(stack,mc.player.getInventory().getItem(i)),"client hotbar "+i);
            var model=mc.getItemRenderer().getModel(stack,mc.level,null,frame.getId());
            expect(model!=mc.getModelManager().getMissingModel(),"missing item model "+i);
            var faces=model.getQuads(null,null,random,ModelData.EMPTY,null);
            expect(!faces.isEmpty(),"empty baked model "+i);
            for (var face:faces) {
                var id=face.getSprite().contents().name();
                expect(!id.equals(MissingTextureAtlasSprite.getLocation()),"missing atlas sprite "+i);
                layers.add(i+":"+face.getTintIndex()+":"+id);
            }
            if (i<9) {
                expect(layers.contains(i+":0:the_ancient_souls:item/fittings/"+FINISHES.get(i)+"_axe")
                        && layers.contains(i+":3:the_ancient_souls:item/fittings/axe_rear_"+FINISHES.get((i+1)%9)),
                        "lost front or rear axe override "+i);
            }
        }
        for (var path:List.of("models/item/modular_axe.json","textures/item/fittings/axe_rear_ember_steel.png",
                "textures/item/gear/white_gold_pickaxe.png")) {
            var key=ResourceLocation.fromNamespaceAndPath("the_ancient_souls",path);
            expect(mc.getResourceManager().getResource(key).isPresent(),"missing camp asset "+path);
        }
        if (sprites==null) sprites=layers.toString();
        expect(sprites.equals(layers.toString()),"model layer identities changed across reload");
        expect(configuration(mc).equals(settings),"graphics or resource pack selection changed");
    }

    // Sample the central wall, away from the sky, hand, smoke and hotbar. Small lighting changes are fine.
    private static void picture(Minecraft mc,boolean reopen) {
        try (var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int[] pixels=new int[64*28*3];
            int low=255, high=0, delta=0;
            for (int i=0;i<pixels.length/3;i++) {
                int abgr=image.getPixelRGBA(image.getWidth()*(32+i%64)/128,image.getHeight()*(28+i/64)/84);
                for (int c=0;c<3;c++) {
                    int value=(abgr >> (8*c)) & 255;
                    pixels[i*3+c]=value;
                    low=Math.min(low,value);
                    high=Math.max(high,value);
                    if (reference!=null) delta+=Math.abs(value-reference[i*3+c]);
                }
            }
            // The fixed wall is seven blocks north of the camera, tilted up seven degrees.
            // Count the dark outline inside each frame, excluding the wooden border.
            double pitch=Math.toRadians(7);
            double focal=.5*image.getHeight()/Math.tan(Math.toRadians(mc.options.fov().get()*.5));
            for (int i=0;i<ITEMS;i++) {
                double y=1.5+i/9-1.62;
                double depth=7.4*Math.cos(pitch)+y*Math.sin(pitch);
                double unit=focal/depth;
                int cx=(int)(image.getWidth()*.5+(i%9-4)*unit);
                int cy=(int)(image.getHeight()*.5-(y*Math.cos(pitch)-7.4*Math.sin(pitch))*unit);
                int r=(int)(unit*.24),ink=0;
                expect(cx-r>=0 && cy-r>=0 && cx+r<image.getWidth() && cy+r<image.getHeight(),"frame outside picture");
                for(int v=cy-r;v<=cy+r;v++) for(int u=cx-r;u<=cx+r;u++) {
                    int c=image.getPixelRGBA(u,v);
                    if ((c&255)<60 && (c>>8&255)<60 && (c>>16&255)<60) ink++;
                }
                expect(ink>=r,"missing tool outline in display "+i+" count="+ink);
            }
            System.out.println("TAS_CAMP_WALL dispatch="+Integer.bitCount(drawn)+" events="+Integer.bitCount(events)+" outlines=27");
            String file="campsoak_"+profile+"_"+(reopen ? "reopen" : round)+".png";
            image.writeToFile(Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots")).resolve(file));
            System.out.printf(Locale.ROOT,"TAS_CAMP_VIEW %s frames=%d range=%d meanAbsDelta=%.2f file=%s%n",
                    profile,Integer.bitCount(drawn),high-low,(double)delta/pixels.length,file);
            expect(high-low>60 && delta<32*pixels.length,"blank or materially changed camp view "+file);
            if (reference==null) reference=pixels;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static long gc(boolean time) {
        long sum=0;
        for (var collector:ManagementFactory.getGarbageCollectorMXBeans()) {
            long value=time ? collector.getCollectionTime() : collector.getCollectionCount();
            if (value<0) return -1;
            sum+=value;
        }
        return sum;
    }

    private static double median(long[] sorted) {
        return .5*sorted[(sorted.length-1)/2]+.5*sorted[sorted.length/2];
    }

    private static long p95(long[] sorted) {
        return sorted[sorted.length-1-sorted.length/20];
    }

    private static void report(Window w) {
        long gcCount=gc(false), gcTime=gc(true);
        var frames=w.frames.toLongArray();
        var ticks=w.ticks.toLongArray();
        var heap=w.heap.toLongArray();
        expect(frames.length>=2 && ticks.length>=2 && drawn==ALL,"insufficient camp samples");
        long last=heap[heap.length-1];
        Arrays.sort(frames);
        Arrays.sort(ticks);
        Arrays.sort(heap);
        expect(frames[0]>0 && ticks[0]>0 && heap[0]>0,"invalid camp samples");
        System.out.printf(Locale.ROOT,"TAS_CAMP_WINDOW %s,%d,%d,%d,%d,%.3f,%.3f,%.3f,%.3f,%.1f,%.1f,%.1f,%.1f,%d,%d,%d%n",
                profile,round,SECONDS,frames.length,ticks.length,median(frames)/1e6,p95(frames)/1e6,
                median(ticks)/1e6,p95(ticks)/1e6,heap[0]/1048576.,median(heap)/1048576.,p95(heap)/1048576.,
                last/1048576.,w.gcCount<0 ? -1 : gcCount-w.gcCount,w.gcTime<0 ? -1 : gcTime-w.gcTime,w.done.join());
    }

    static boolean tick(Minecraft mc,boolean reopen) {
        if (task!=null) {
            if (!task.isDone()) return false;
            task.join();
            task=null;
        }
        var server=mc.getSingleplayerServer();
        var player=mc.player.getUUID();
        switch (stage) {
            case START -> {
                if (mc.screen!=null || mc.player.tickCount<25) return false;
                String mods=System.getProperty("the_ancient_souls.expectedMods","");
                for (var id:mods.split(",")) if (!id.isBlank()) expect(ModList.get().isLoaded(id),"missing "+id);
                profile=System.getProperty("tas.expectedRelease")+(mods.isBlank() ? "" : "+"+mods.replace(',','+'));
                settings=configuration(mc);
                System.out.println("TAS_CAMP_CONFIG "+profile+" reopen="+reopen+" "+settings);
                System.out.println("TAS_CAMP_COLUMNS profile,round,seconds,frames,ticks,frameMedianMs,frameP95Ms,"
                        +"tickMedianMs,tickP95Ms,heapMinMiB,heapMedianMiB,heapP95MiB,heapEndMiB,gcCount,gcMs,chunks");
                if (!reopen) task=server.submit(() -> build(server.getPlayerList().getPlayer(player)));
                stage=Stage.SETUP;
            }
            case SETUP, RELOAD -> {
                if (stage==Stage.RELOAD) System.out.printf(Locale.ROOT,"TAS_CAMP_RELOAD %s after=%d clientReadyMs=%.1f%n",
                        profile,round,(System.nanoTime()-reloadStart)/1e6);
                drawn=events=waiting=settled=0;
                stage=Stage.SETTLE;
            }
            case SETTLE -> {
                expect(++waiting<500,"wall not ready, dispatch="+Integer.bitCount(drawn)+" events="+Integer.bitCount(events)
                        +" pos="+mc.player.blockPosition()+" screen="+mc.screen);
                if (mc.screen!=null || !mc.player.blockPosition().equals(CAMERA) || drawn!=ALL || ++settled<60)
                    return false;
                verifyModels(mc);
                picture(mc,reopen);
                task=server.submit(() -> verifyServer(server.getPlayerList().getPlayer(player),false));
                stage=Stage.CHECK;
            }
            case CHECK -> {
                if (reopen) {
                    System.out.println("TAS_CAMP_REOPEN_OK frames=27 barrel=27 hotbar=9 souls=271");
                    return true;
                }
                ++round;
                drawn=0;
                sampling=window=new Window();
                stage=Stage.SAMPLE;
            }
            case SAMPLE -> {
                expect(mc.screen==null,"camp interrupted by "+mc.screen);
                if (!window.done.isDone()) return false;
                report(window);
                window=null;
                if (round==ROUNDS) {
                    verifyModels(mc);
                    picture(mc,false);
                    task=server.submit(() -> verifyServer(server.getPlayerList().getPlayer(player),true));
                    stage=Stage.SAVE;
                } else {
                    reloadStart=System.nanoTime();
                    task=mc.reloadResourcePacks();
                    stage=Stage.RELOAD;
                }
            }
            case SAVE -> {
                System.out.println("TAS_CAMP_SAVE_OK windows=3 reloads=2 frames=27 barrel=27 hotbar=9 souls=271");
                return true;
            }
        }
        return false;
    }
}
