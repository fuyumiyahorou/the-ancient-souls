package dev.theancientsouls.check;

import dev.theancientsouls.cartography.MapMarkers;
import dev.theancientsouls.clientmap.MapSurvey;
import dev.theancientsouls.clientmap.ParchmentScreen;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.events.EventKind;
import dev.theancientsouls.events.WorldEvents;
import dev.theancientsouls.expedition.WorldPressure;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenshotEvent;
import net.neoforged.neoforge.common.NeoForge;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Actual server snapshots, marker query and framebuffer in an isolated mountain test world. */
final class MapOverlayCheck {
    private static final String ALIAS=Boolean.getBoolean("tas.uiEnglish") ? "Summit" : "雪峰驿站";
    private static final int[] DX={-30,-27,1,29}, DZ={-27,22,36,24};
    private static int stage,wait,x,z;
    private static BlockPos ridge;
    private static CompletableFuture<Void> pending;
    private static String capture;

    private static void prepare(ServerPlayer p) {
        var world=p.serverLevel();
        var rules=world.getGameRules();
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(true,world.getServer());
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false,world.getServer());
        world.setDayTime(15000);
        ridge=p.blockPosition();
        expect(WorldEvents.habitat(world,ridge,EventKind.HUNT),"map ridge "+ridge);
        WorldPressure.record(world,"boss","tas_map_ridge",3);
        p.setGameMode(GameType.SURVIVAL);
        p.getAbilities().mayfly=true;
        p.getAbilities().flying=true;
        p.getAbilities().invulnerable=true;
        p.onUpdateAbilities();
        // Leave the center behind so the default 96-block circumference crosses visited ground.
        x=ridge.getX()+48;
        z=ridge.getZ();
        p.teleportTo(world,x+.5,300,z+.5,0,0);
        var dimension=world.dimension().location().toString();
        var record=PlayerState.permanent(p);
        var remains=new ListTag();
        for (int i=0;i<4;i++) {
            int xx=x+DX[i],zz=z+DZ[i];
            var pos=new BlockPos(xx,world.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,xx,zz),zz);
            if (i!=0) world.setBlockAndUpdate(pos.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            if (i==0) {
                var id=Long.toString(pos.asLong());
                for (var field:new String[]{"waystones","waystone_names","waystone_pins"}) {
                    var network=new CompoundTag();
                    var local=new CompoundTag();
                    if (field.equals("waystones")) local.putLong(id,pos.asLong());
                    else if (field.equals("waystone_names")) local.putString(id,ALIAS);
                    else local.putBoolean(id,true);
                    network.put(dimension,local);
                    record.put(field,network);
                }
            } else {
                var tag=new CompoundTag();
                tag.putLong("Position",pos.asLong());
                tag.putString("Dimension",dimension);
                tag.putUUID("Owner",p.getUUID());
                tag.putBoolean("Exchanged",i==2);
                tag.putBoolean("Logout",i==3);
                tag.putInt("Souls",3);
                if (i==1) {
                    // A second, older grave at the same X/Z must not hide the newest state.
                    var older=tag.copy();
                    older.putLong("Position",pos.above(8).asLong());
                    older.putBoolean("Exchanged",true);
                    world.setBlockAndUpdate(pos.above(7),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                    remains.add(older);
                }
                remains.add(tag);
            }
        }
        p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).put("the_ancient_souls:remains",remains);
    }

    private static void cursor(Minecraft mc,int u,int v) {
        // Change only the isolated handler's two local fields. No cursor capture, movement or OS input.
        try {
            for (var name:new String[]{"xpos","ypos"}) {
                var field=mc.mouseHandler.getClass().getDeclaredField(name);
                field.setAccessible(true);
                field.setDouble(mc.mouseHandler,(name.equals("xpos")?u:v)*mc.getWindow().getGuiScale());
            }
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    private static void frame(RenderFrameEvent.Post e) {
        if (capture==null) return;
        var mc=Minecraft.getInstance();
        if (mc.getOverlay()!=null) return;
        var save=pending;
        String name="map_"+(Boolean.getBoolean("tas.uiEnglish")?"en":"zh")+"_"+capture+".png";
        Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents t && t.getKey().equals("screenshot.success"))
                save.complete(null);
            else save.completeExceptionally(new IllegalStateException(msg.getString()));
        });
        capture=null;
    }

    private static void pixels(ScreenshotEvent e) {
        if (capture==null) return;
        var mc=Minecraft.getInstance();
        var map=(ParchmentScreen)mc.screen;
        int scale=(int)mc.getWindow().getGuiScale();
        int arc=0, stripes=0;
        for (int i=map.mapX()+8;i<map.mapX()+map.mapWidth()-8;i++)
            for (int j=map.mapY()+8;j<map.mapY()+map.mapHeight()-8;j++) {
                int rgb=Integer.reverseBytes(e.getImage().getPixelRGBA(i*scale,j*scale))>>>8;
                if (rgb==0xffc44c && Math.abs(Math.hypot(i-map.screenX(ridge.getX()),j-map.screenY(z))-96)<1.6) {
                    expect(MapSurvey.explored(x+i-map.screenX(x),z+j-map.screenY(z)),"event drawn beyond exploration");
                    arc++;
                }
                if (rgb==0xffde87) for (int n=1;n<=3;n++)
                    if (Math.abs(i-map.screenX(x+DX[n]))<=8 && j==map.screenY(z+DZ[n])+6) stripes++;
            }
        expect(capture.equals("overlap") ? stripes>0 : arc>18 && stripes==6,"missing ink: "+capture+" arc="+arc+" grave marks="+stripes);
        System.out.println("TAS_MAP_OVERLAY_FRAME "+capture+" dash="+arc+" graveMarks="+stripes);
    }

    static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        expect(++wait<600,"overlay stage="+stage+" markers="+MapMarkers.visible()+" event="+PlayerState.event(mc.player));
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        var map=(ParchmentScreen)mc.screen;
        switch (stage) {
            case 0 -> {
                expect(map.zoom()==1 && map.layer(0) && map.layer(1) && map.layer(2),"overlay precondition");
                NeoForge.EVENT_BUS.addListener(MapOverlayCheck::frame);
                NeoForge.EVENT_BUS.addListener(MapOverlayCheck::pixels);
                pending=server.submit(()->prepare(server.getPlayerList().getPlayer(id)));
                stage++;
            }
            case 1 -> {
                if (mc.player.getBlockX()!=x || wait<10) return false;
                expect(map.mouseClicked(map.mapX()+34,map.mapY()+map.mapHeight()+27,0),"recenter");
                expect(map.centerX()==x && map.centerZ()==z,"lost player");
                pending=server.submit(()->{
                    var world=server.overworld();
                    expect(WorldEvents.start(world,ridge,EventKind.HUNT),"hunt unavailable at "+ridge);
                });
                MapMarkers.request();
                stage++;
            }
            case 2 -> {
                var tag=PlayerState.event(mc.player);
                var marks=MapMarkers.visible();
                if (marks.size()!=5 || !tag.contains("radius") || wait<97) return false;
                expect(tag.getInt("radius")==96 && tag.getBoolean("warning") && tag.getInt("centerX")==ridge.getX(),"wrong window");
                for (int i=0;i<4;i++) {
                    int k=i;
                    if (!MapSurvey.explored(x+DX[i],z+DZ[i])) return false;
                    expect(marks.stream().anyMatch(m->m.kind()==k && m.x()==x+DX[k] && m.z()==z+DZ[k]
                        && (k!=0 || m.pinned() && ALIAS.equals(m.alias()))),"missing marker "+k);
                }
                cursor(mc,0,0);
                pending=new CompletableFuture<>();
                capture="legends";
                stage++;
            }
            case 3 -> {
                cursor(mc,map.screenX(x+DX[0]),map.screenY(z+DZ[0]));
                pending=new CompletableFuture<>();
                capture="waystone";
                stage++;
            }
            case 4 -> {
                int xx=x+DX[1],zz=z+DZ[1];
                var column=MapMarkers.visible(xx,zz,xx,zz);
                expect(column.size()==1 && column.getFirst().count()==2 && column.getFirst().mark().kind()==1 &&
                        column.getFirst().other().kind()==2 &&
                        column.getFirst().mark().y()+8==column.getFirst().other().y(),"old grave obscures newer one");
                cursor(mc,map.screenX(xx),map.screenY(zz));
                pending=new CompletableFuture<>();
                capture="overlap";
                stage++;
            }
            case 5 -> {
                cursor(mc,0,0);
                pending=server.submit(()->{
                    expect(WorldEvents.stop(server.overworld()),"hunt not running");
                    server.overworld().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,server);
                    var p=server.getPlayerList().getPlayer(id);
                    p.setGameMode(GameType.CREATIVE);
                    p.getAbilities().flying=true;
                    p.onUpdateAbilities();
                });
                stage++;
            }
            case 6 -> {
                if (!PlayerState.event(mc.player).isEmpty()) return false;
                System.out.println("TAS_MAP_OVERLAY_OK radius=96 ownerMarks=5 overlap=2 alias="+ALIAS+" stop=cleared");
                return true;
            }
        }
        return false;
    }
}
