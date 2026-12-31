package dev.theancientsouls.check;

import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Real camera, real game blocks and light engine. Restricted to the disposable art47 save. */
public final class Art47Check {
    private static final String[] SHOTS={"art47_ores_day","art47_ores_torch","art47_bench_day","art47_bench_torch"};
    // Explicit order from left to right, top to bottom. Unqualified IDs are vanilla controls.
    private static final String[][] WALL={
        {"stone","iron_ore","@tin_ore","@frost_iron_ore","lapis_ore","@rime_ore","@skyheart_ore","diamond_ore","stone"},
        {"deepslate","deepslate_iron_ore","@deepslate_tin_ore","@deepslate_frost_iron_ore","deepslate_lapis_ore","@ancient_vein","deepslate_gold_ore","deepslate_diamond_ore","deepslate"},
        {"netherrack","nether_gold_ore","@pyre_ore","netherrack","@inferno_ore","netherrack","nether_quartz_ore","ancient_debris","netherrack"},
        {"end_stone","end_stone","@aether_ore","end_stone","@chime_ore","end_stone","@astral_ore","end_stone","end_stone"}
    };
    private static final String[] TOOLS={"target","fletching_table","@assembly_table","smithing_table","crafting_table"};
    private static int scene,delay;
    private static BlockPos base;
    private static CompletableFuture<Void> setup,save;

    private static Block block(String id) {
        var key=ResourceLocation.parse(id.replace("@","the_ancient_souls:"));
        expect(BuiltInRegistries.BLOCK.containsKey(key),"Unknown sample "+key);
        return BuiltInRegistries.BLOCK.get(key);
    }
    private static void put(ServerLevel world,int x,int y,int z,Block block) {
        world.setBlock(base.offset(x,y,z),block.defaultBlockState(),2);
    }
    private static void prepare(ServerPlayer p,int frame) {
        var world=p.serverLevel();
        boolean night=(frame&1)!=0, bench=frame>=2;
        if(frame==0) {
            p.setGameMode(GameType.SURVIVAL);
            p.getAbilities().invulnerable=true;
            p.onUpdateAbilities();
            world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,world.getServer());
            world.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,world.getServer());
            world.setWeatherParameters(8000,0,false,false);
            base=p.chunkPosition().getBlockAt(8,272,2);
            for(int x=-7;x<=7;x++)for(int z=-1;z<=12;z++) {
                put(world,x,-1,z,Blocks.POLISHED_ANDESITE);
                for(int y=0;y<=7;y++)put(world,x,y,z,Blocks.AIR);
            }
        }
        world.setDayTime(night?18000:6000);
        world.updateSkyBrightness();
        if(!night){
            for(int x=-6;x<=6;x++)for(int y=0;y<7;y++) {
                Block material=Blocks.SMOOTH_STONE;
                if(!bench&&Math.abs(x)<=4&&y<4)material=block(WALL[3-y][x+4]);
                put(world,x,y,0,material);
            }
            if(bench)for(int x=-2;x<=2;x++)put(world,x,0,3,block(TOOLS[x+2]));
        }
        // Side supports stay out of the subject area. The lights are real torches.
        for(int side:new int[]{-1,1}){
            put(world,5*side,0,2,Blocks.POLISHED_ANDESITE);
            put(world,5*side,1,2,night&&!bench?Blocks.TORCH:Blocks.AIR);
            put(world,3*side,0,3,night&&bench?Blocks.TORCH:Blocks.AIR);
        }
        if(bench)put(world,0,0,8,Blocks.POLISHED_ANDESITE);
        p.teleportTo(world,base.getX()+.5,base.getY()+(bench?1:0),base.getZ()+(bench?8.5:9.5),180,bench?23:-2.5f);
        p.fallDistance=0;
    }
    private static boolean loaded(Minecraft mc) {
        boolean bench=scene>=2,night=(scene&1)!=0;
        if(bench) {
            for(int x=-2;x<=2;x++) if(!mc.level.getBlockState(base.offset(x,0,3)).is(block(TOOLS[x+2])))return false;
        } else {
            for(int y=0;y<4;y++)for(int x=-4;x<=4;x++)
                if(!mc.level.getBlockState(base.offset(x,y,0)).is(block(WALL[3-y][x+4])))return false;
        }
        var lamp=base.offset(bench?3:5,bench?0:1,bench?3:2);
        if(mc.level.getBlockState(lamp).is(Blocks.TORCH)!=night||Math.abs(mc.level.getDayTime()%24000-(night?18000:6000))>600)return false;
        int min=15,max=0;
        for(int x=bench?-2:-4;x<=(bench?2:4);x++){
            var sample=base.offset(x,bench?0:1,bench?4:1);
            int v=mc.level.getBrightness(night?LightLayer.BLOCK:LightLayer.SKY,sample);
            min=Math.min(min,v);max=Math.max(max,v);
        }
        if(min<(night?8:15))return false;
        System.out.println("TAS_ART47 "+SHOTS[scene]+" base="+base+" "+(night?"torch":"sky")+"="+min+".."+max);
        return true;
    }
    public static boolean tick(Minecraft mc) {
        if(mc.level==null||mc.player==null||mc.getOverlay()!=null)return false;
        if(save!=null){
            if(!save.isDone())return false;
            save.join();
            save=setup=null;
            delay=0;
            if(++scene==SHOTS.length)return true;
        }
        if(setup==null){
            if(scene==0){
                if(++delay<20)return false;
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.hideGui=true;
                mc.options.gamma().set(.5);
                mc.options.fov().set(47);
                mc.getWindow().setWindowed(1440,900);
                mc.getToasts().clear();
            }
            int frame=scene;
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            setup=server.submit(()->prepare(server.getPlayerList().getPlayer(id),frame));
            delay=0;
            return false;
        }
        if(!setup.isDone())return false;
        setup.join();
        expect(++delay<300,"Art sample not synchronized "+SHOTS[scene]);
        if(delay<55||!loaded(mc))return false;
        var written=new CompletableFuture<Void>();
        save=written;
        Screenshot.grab(mc.gameDirectory,SHOTS[scene]+".png",mc.getMainRenderTarget(),msg->{
            if(msg.getContents() instanceof TranslatableContents t&&t.getKey().equals("screenshot.success"))written.complete(null);
            else written.completeExceptionally(new IllegalStateException(msg.getString()));
        });
        return false;
    }
}
