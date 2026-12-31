package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.exploration.SiteMaps;
import dev.theancientsouls.landmarks.WayfarerRuin;
import dev.theancientsouls.travel.Travel;
import dev.theancientsouls.travel.WaystoneScreen;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import static dev.theancientsouls.check.SaveCheck.expect;

/** A site survey uses camera teleports. The independent ruin opening never calls this class. */
final class SiteSurvey {
    private static final boolean AUDIT = Boolean.getBoolean("tas.siteAudit");
    private static final boolean ONLY = Boolean.getBoolean("tas.siteSurveyOnly");
    private static final String TAG = "tas_site_survey";
    private static final List<ChunkPos> candidates = new ArrayList<>();
    private static final List<BlockPos> found = new ArrayList<>();
    private static CompletableFuture<?> pending;
    private static BlockPos spawn, a, b;
    private static int phase, ticks, cursor, fare, startingXP;
    private static boolean ready;

    private static void run(Minecraft mc,Consumer<ServerPlayer> action) {
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=server.submit(()->action.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void scan(ServerPlayer p) {
        var level=p.serverLevel();
        if (spawn==null) {
            spawn=p.blockPosition();
            p.setGameMode(GameType.SPECTATOR);
            var c=new ChunkPos(spawn);
            for (int x=c.x-26;x<=c.x+26;x++) for (int z=c.z-26;z<=c.z+26;z++)
                if (WayfarerRuin.candidate(level.getSeed(),x,z)) candidates.add(new ChunkPos(x,z));
            candidates.sort(Comparator.comparingDouble(cp->cp.getMiddleBlockPosition(spawn.getY()).distSqr(spawn)));
        }
        for(int stop=Math.min(cursor+2,candidates.size());cursor<stop;cursor++){
            var next=candidates.get(cursor);
            var chunk=level.getChunk(next.x,next.z);
            for(var pos:chunk.getBlockEntitiesPos()) {
                if(!WayfarerRuin.isCache(chunk.getBlockEntity(pos))) continue;
                var station=pos.west(6);
                expect(chunk.getBlockState(station).is(Travel.WAYSTONE.get()),"no stone "+station);
                expect(chunk.getBlockState(pos.north()).is(Blocks.FURNACE),"no furnace "+pos);
                expect(chunk.getBlockState(pos.offset(-3,7,-2)).is(Blocks.CYAN_GLAZED_TERRACOTTA),"no tower");
                System.out.println("TAS_CHECK_SITE_FOUND seed="+level.getSeed()+" cache="+pos+" biome="
                        +level.getBiome(pos).unwrapKey().orElseThrow().location()+" distance="+Math.round(Math.sqrt(spawn.distSqr(pos))));
                found.add(pos.immutable());
            }
        }
        if(cursor<candidates.size() && found.size()<(ONLY?1:2)) return;
        expect(found.size()>=(ONLY?1:2),"too few ruins in "+cursor+" candidate chunks");
        a=found.getFirst();
        if (!ONLY) b=found.get(1);
        var center=a.offset(-3,-1,-2);
        // View the open side of the structure. No structures or blocks are placed for the shot.
        p.teleportTo(level,center.getX()+6.5,center.getY()+6.3,center.getZ()+14.5,157,12);
        System.out.println("TAS_CHECK_SITE_SURVEY seed="+level.getSeed()+" candidates="+cursor+" found="+found.size()+" spawn="+spawn);
        ready=true;
    }

    // Open the generated loot only after photography. Confined to disposable survey worlds.
    private static void inspectSupplies(ServerPlayer p) {
        var level=p.serverLevel();
        var biome=level.getBiome(a).value();
        var expected=biome.getBaseTemperature()<=.25F || biome.coldEnoughToSnow(a) ? ExploringOpening.frostOre()
                : biome.getBaseTemperature()>=.9F ? Items.RAW_COPPER : Items.RAW_IRON;
        var barrel=(net.minecraft.world.level.block.entity.BarrelBlockEntity)level.getBlockEntity(a);
        expect(WayfarerRuin.isCache(barrel) && barrel.getLootTable()!=null,"missing untouched site barrel");
        int stock=0, fuel=0;
        for(int slot=0;slot<barrel.getContainerSize();slot++) {
            var stack=barrel.getItem(slot);
            if(stack.is(expected))stock+=stack.getCount();
            if(stack.is(Items.CHARCOAL))fuel+=stack.getCount();
        }
        expect(stock>=2 && stock<=3 && fuel==1 && WayfarerRuin.isCache(barrel),"wrong cache supplies");
        System.out.println("TAS_CHECK_SITE_SUPPLIES cache="+a+" metal="+net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(expected)
                +" count="+stock+" charcoal="+fuel);
    }

    private static void capture(Minecraft mc,String file) {
        var done=new CompletableFuture<Void>();
        pending=done;
        Screenshot.grab(mc.gameDirectory,"site_"+file+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey()))
                done.complete(null);
            else done.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static void stand(ServerPlayer p,BlockPos barrel) {
        var level=p.serverLevel();
        var stone=barrel.west(6);
        expect(WayfarerRuin.isCache(level.getBlockEntity(barrel)) && level.getBlockState(stone).is(Travel.WAYSTONE.get()),"missing station");
        var pos=stone.east(2);
        expect(level.isEmptyBlock(pos)&&level.isEmptyBlock(pos.above()),"stone blocked");
        p.teleportTo(level,pos.getX()+.5,pos.getY(),pos.getZ()+.5,90,34);
        p.setGameMode(GameType.SURVIVAL);
    }

    private static boolean activate(Minecraft mc,BlockPos barrel) {
        var stone=barrel.west(6);
        if(ticks<14 || !mc.player.onGround() || !mc.player.blockPosition().equals(stone.east(2))
                || !mc.level.getBlockState(stone).is(Travel.WAYSTONE.get())) return false;
        var hit=new BlockHitResult(stone.getCenter().relative(Direction.EAST,.5),Direction.EAST,stone,false);
        mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,hit);
        return true;
    }

    private static CompoundTag memory(ServerPlayer p,String key) {
        return PlayerState.permanent(p).getCompound(key).getCompound("minecraft:overworld");
    }

    private static void verify(ServerPlayer p,int xp,BlockPos destination) {
        var level=p.serverLevel();
        expect(p.experienceLevel==xp && PlayerState.souls(p)==27 && PlayerState.skill(p,"attack")==4,"charge or skill mismatch");
        expect(p.blockPosition().distSqr(destination.west(6))<=1,"wrong landing "+p.blockPosition());
        for (var cache:List.of(a,b)) {
            String key=Long.toString(cache.west(6).asLong());
            expect(memory(p,"waystones").getLong(key)==cache.west(6).asLong(),"lost activation "+cache);
            expect("wayfarer_ruin".equals(memory(p,"waystone_places").getString(key)),"lost name "+cache);
        }
        var data=p.getPersistentData().getCompound(TAG);
        var expected=BlockPos.of(data.getLong("target"));
        var map=p.getInventory().items.stream().filter(s->expected.equals(SiteMaps.target(s))).findFirst().orElseThrow();
        expect(MapItem.getSavedData(map,level)!=null,"map data lost");
        var be=level.getBlockEntity(expected);
        expect(WayfarerRuin.isCache(be)||be!=null && "snow_tomb".equals(be.getPersistentData().getString("the_ancient_souls:shrine")),
                "marker is not over a cache");
        System.out.println("TAS_CHECK_SITE_ARRIVAL audit="+AUDIT+" map="+expected+" xp="+xp+" souls=27 attack=4 pos="+p.blockPosition());
    }

    private static boolean loaded(Minecraft mc) {
        return ticks>=8 && mc.screen instanceof WaystoneScreen
                && mc.player.containerMenu.getSlot(20).getItem().is(Items.COMPASS);
    }

    static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        expect(++ticks<950,"site survey timeout "+phase+" "+mc.screen+" at "+mc.player.blockPosition());
        mc.getToasts().clear();
        switch(phase) {
            case 100 -> {return true;}
            case 0 -> {
                if (ticks<15) return false;
                if(AUDIT) {
                    run(mc,p->{
                        var data=p.getPersistentData().getCompound(TAG);
                        expect(data.contains("a") && data.contains("b"),"no trade data");
                        a=BlockPos.of(data.getLong("a")); b=BlockPos.of(data.getLong("b"));
                        fare=Travel.cost(a,b); startingXP=data.getInt("xp");
                        verify(p,startingXP-fare,a);
                        stand(p,a);
                    });
                    phase=7;ticks=0;return false;
                }
                mc.options.hideGui=true;
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.fov().set(62);
                if(!ready) {run(mc,SiteSurvey::scan);return false;}
            }
            case 1 -> {
                if(ticks<90 || !mc.level.getBlockState(a).is(Blocks.BARREL)) return false;
                capture(mc,System.getProperty("tas.seedNumber")+"_ruin");
            }
            case 2 -> {
                if(ONLY) {
                    run(mc,SiteSurvey::inspectSupplies);
                    phase=100;
                    return false;
                }
                run(mc,p->stand(p,a));
                SiteTradeCheck.start(a,a.west(6));
            }
            case 3 -> {
                if (ticks<42 || !SiteTradeCheck.tick(mc)) return false;
                run(mc,p->{
                    expect(memory(p,"waystones").isEmpty(),"trade activated a site");
                    stand(p,a);
                    p.giveExperienceLevels(7-p.experienceLevel);
                    startingXP=p.experienceLevel;
                    PlayerState.setSouls(p,27);
                    PlayerState.setSkill(p,"attack",4);
                    var data=new CompoundTag();
                    data.putLong("a",a.asLong()); data.putLong("b",b.asLong());
                    data.putLong("target",SiteTradeCheck.purchased().asLong());
                    data.putInt("xp",startingXP);p.getPersistentData().put(TAG,data);
                    fare=Travel.cost(a,b);
                });
            }
            case 4 -> {if(!activate(mc,a))return false;}
            case 5 -> {
                if(!loaded(mc)) return false;
                expect(mc.player.containerMenu.getSlot(0).getItem().isEmpty(),"map offered unpaid route");
                mc.screen.onClose();
            }
            case 6 -> {
                if(ticks<6 || mc.screen!=null)return false;
                run(mc,p->stand(p,b));
            }
            case 7 -> {if(!activate(mc,AUDIT?a:b))return false;}
            case 8 -> {
                if(!loaded(mc))return false;
                var icon=mc.player.containerMenu.getSlot(0).getItem();
                var target=BlockPos.of(icon.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getLong("position"));
                expect(target.equals((AUDIT?b:a).west(6)) && icon.is(Items.ENDER_PEARL),"wrong selectable destination "+target);
                var screen=mc.screen;
                int x=screen.width/2,y=(screen.height-237)/2+50;
                expect(screen.mouseClicked(x,y,0),"row click");screen.mouseReleased(x,y,0);
            }
            case 9 -> {
                if(!loaded(mc) || !mc.player.containerMenu.getSlot(22).getItem().is(Items.LIME_DYE))return false;
                capture(mc,AUDIT?"return":"depart");
            }
            case 10 -> {
                if(ticks<4)return false;
                var screen=mc.screen;int x=screen.width/2+95,y=(screen.height-237)/2+217;
                expect(screen.mouseClicked(x,y,0),"confirmation click");screen.mouseReleased(x,y,0);
            }
            case 11 -> {
                var target=AUDIT?b:a;
                if(ticks<24 || mc.screen!=null || mc.player.blockPosition().distSqr(target.west(6))>1)return false;
                run(mc,p->verify(p,startingXP-(AUDIT?2:1)*fare,target));
            }
            default -> {System.out.println("TAS_CHECK_SITE_OK audit="+AUDIT+" fare="+fare);return true;}
        }
        phase++;ticks=0;
        return false;
    }
}
