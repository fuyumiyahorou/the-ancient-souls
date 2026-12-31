package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.exploration.SiteMaps;
import dev.theancientsouls.landmarks.WayfarerRuin;
import dev.theancientsouls.travel.Travel;
import dev.theancientsouls.travel.VillageWaystones;
import dev.theancientsouls.travel.WaystoneScreen;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.UUID;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.check.SaveCheck.expect;

/** A generated village, vanilla career trades, an explorer map and a round trip.
 * The disposable fixture supplies a novice, a workplace and currency, and moves the observer between sites. */
final class VillageRoute {
    private static final String TAG = "tas_village_trip";
    private static final List<ChunkPos> candidates = new ArrayList<>();
    private static int phase, ticks, cursor, entity, offer, pay, initial, fare;
    private static boolean ready;
    private static UUID seller;
    private static BlockPos village, barrel, outpost;
    private static Direction approach;
    private static CompletableFuture<?> pending;

    private static void run(Minecraft mc, Consumer<ServerPlayer> work) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        pending = server.submit(() -> work.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void workshop(ServerPlayer p) {
        var level = p.serverLevel();
        // Pin the late-chart lottery so the fixture exercises the second visit on every rerun.
        var novice = new Villager(EntityType.VILLAGER, level);
        novice.setUUID(UUID.fromString("4faac62d-a3f8-4b07-9ff2-1b63c70e7e29"));
        seller = novice.getUUID();
        expect((seller.hashCode() & 1) == 0, "not eligible for late chart");
        for (var feet : BlockPos.withinManhattan(village, 16, 4, 16)) {
            if (feet.distSqr(village) < 16 || !VillageSurvey.clear(level, feet)
                    || !level.getEntities(null, new AABB(feet)).isEmpty()) continue;
            for (var d : Direction.Plane.HORIZONTAL) {
                var desk = feet.relative(d);
                var buyer = feet.relative(d.getOpposite(), 2);
                if (!VillageSurvey.clear(level, desk) || !VillageSurvey.clear(level, buyer)
                        || !VillageSurvey.clear(level, feet.relative(d.getOpposite()))
                        || !level.getEntities(null, new AABB(desk)).isEmpty()) continue;
                level.setBlockAndUpdate(desk, Blocks.CARTOGRAPHY_TABLE.defaultBlockState());
                novice.moveTo(feet.getX()+.5, feet.getY(), feet.getZ()+.5, d.getOpposite().toYRot(), 0);
                expect(level.addFreshEntity(novice), "novice spawn");
                novice.getBrain().setMemory(MemoryModuleType.POTENTIAL_JOB_SITE, GlobalPos.of(level.dimension(), desk));
                entity = novice.getId();
                System.out.println("TAS_CHECK_VILLAGE_DESK fixture=novice local="+feet+" desk="+desk);
                break;
            }
            if (entity != 0) break;
        }
        expect(entity != 0, "no workplace");
        var inv=p.getInventory();
        expect(inv.isEmpty(),"fixture inventory not empty");
        inv.setItem(9,new ItemStack(Items.PAPER,60));
        inv.setItem(10,new ItemStack(Items.PAPER,60));
        inv.setItem(11,new ItemStack(Items.EMERALD,16));
        inv.setItem(12,new ItemStack(Items.COMPASS));
        p.inventoryMenu.broadcastChanges();
    }

    private static void trader(ServerPlayer p) {
        var level = p.serverLevel();
        var v=(Villager)level.getEntity(seller);
        expect(v!=null && v.isAlive(),"seller gone");
        if (v.getVillagerData().getProfession()!=VillagerProfession.CARTOGRAPHER) return;
        for (int r : new int[]{2,1,3}) for(var d:Direction.Plane.HORIZONTAL) {
            var at=v.blockPosition().relative(d,r);
            if(!VillageSurvey.clear(level,at)||!level.getEntities(p,new AABB(at)).isEmpty())continue;
            Vec3 look = v.getEyePosition().subtract(at.getCenter());
            p.teleportTo(level, at.getX()+.5,at.getY(),at.getZ()+.5,(float)Math.toDegrees(Math.atan2(-look.x,look.z)),0);
            if(!p.hasLineOfSight(v))continue;
            p.setGameMode(GameType.SURVIVAL);
            v.setNoAi(true);
            System.out.println("TAS_CHECK_VILLAGE_TRADER profession=cartographer level="+v.getVillagerData().getLevel()+" late_chart=true pos="+v.blockPosition());
            ready=true;
            return;
        }
    }

    private static void survey(ServerPlayer p) {
        var level=p.serverLevel();
        if(candidates.isEmpty()) {
            var start=new ChunkPos(village);
            for(int x=start.x-24;x<=start.x+24;x++) for(int z=start.z-24;z<=start.z+24;z++)
                if(WayfarerRuin.candidate(level.getSeed(),x,z)) candidates.add(new ChunkPos(x,z));
            candidates.sort(Comparator.comparingDouble(cp -> cp.getMiddleBlockPosition(village.getY()).distSqr(village)));
        }
        for(int limit=Math.min(candidates.size(),cursor+2); cursor<limit; cursor++) {
            var cp=candidates.get(cursor);
            var chunk=level.getChunk(cp.x,cp.z);
            for (var pos:chunk.getBlockEntitiesPos()) {
                if(!WayfarerRuin.isCache(chunk.getBlockEntity(pos)) || pos.distSqr(village)<128*128)continue;
                System.out.println("TAS_CHECK_VILLAGE_SURVEY candidate="+pos+" searched="+(cursor+1));
                ready=true;
                return;
            }
        }
        expect(cursor<candidates.size(),"no surveyable ruins around village");
    }

    private static void interact(Minecraft mc) {
        var v=mc.level.getEntity(entity);
        expect(v!=null && mc.player.distanceTo(v)<4 && mc.player.hasLineOfSight(v),"merchant moved");
        mc.gameMode.interact(mc.player,v,InteractionHand.MAIN_HAND);
    }

    private static void button(Minecraft mc,int x,int y) {
        var screen=mc.screen;
        expect(screen.mouseClicked(x,y,0),"control "+x+"/"+y);
        screen.mouseReleased(x,y,0);
    }

    private static void select(Minecraft mc, MerchantScreen screen,boolean map) {
        var offers=screen.getMenu().getOffers();
        for(int i=0;i<offers.size();i++) {
            var row=offers.get(i);
            if(map?SiteMaps.target(row.getResult())!=null:row.getCostA().is(Items.PAPER)) {
                offer=i;
                pay=row.getCostA().getCount();
                if(map)barrel=SiteMaps.target(row.getResult());
                button(mc,screen.getGuiLeft()+34,screen.getGuiTop()+27+20*i);
                return;
            }
        }
        throw new IllegalStateException("No "+(map?"chart":"paper")+" trade among "+offers.size()+" offers");
    }

    private static CompoundTag memory(ServerPlayer p,String key) {
        return PlayerState.permanent(p).getCompound(key).getCompound("minecraft:overworld");
    }

    private static void validateMap(ServerPlayer p) {
        var level=p.serverLevel();
        var v=(Villager)level.getEntity(seller);
        v.setNoAi(false);
        expect(v.getVillagerData().getLevel()>=2 && v.getOffers().get(offer).getUses()==1,"map uses");
        var inv=p.getInventory();
        var map=inv.items.stream().filter(s->barrel.equals(SiteMaps.target(s))).findFirst().orElseThrow();
        expect(inv.countItem(Items.COMPASS)==0 && inv.countItem(Items.FILLED_MAP)==1
                && inv.countItem(Items.EMERALD)==21-pay && MapItem.getSavedData(map,level)!=null,"map purchase, emeralds="+inv.countItem(Items.EMERALD)+" paid="+pay+" compass="+inv.countItem(Items.COMPASS));
        expect(memory(p,"waystones").size()==1 && memory(p,"waystones").contains(Long.toString(village.asLong())),"map granted route");
        var chunk=level.getChunkAt(barrel);
        expect(chunk.getBlockState(barrel).is(Blocks.BARREL),"no target");
        var stations=VillageSurvey.stones(level,barrel);
        outpost=stations.stream().min(Comparator.comparingDouble(pos -> pos.distSqr(barrel))).orElseThrow();
        System.out.println("TAS_CHECK_VILLAGE_BOUGHT paper=120 sales=5 emeralds="+pay+" compass=1 cache="+barrel+" stone="+outpost+" activations=1");
    }

    private static void stand(ServerPlayer p,BlockPos stone) {
        var level=p.serverLevel();
        expect(level.getBlockState(stone).is(Travel.WAYSTONE.get()),"missing waystone "+stone);
        for(var d:Direction.Plane.HORIZONTAL) {
            var feet=stone.relative(d);
            if(!VillageSurvey.clear(level,feet)||!level.getEntities(p,new AABB(feet),e->e instanceof net.minecraft.world.entity.LivingEntity).isEmpty()) continue;
            p.teleportTo(level,feet.getX()+.5,feet.getY(),feet.getZ()+.5,d.getOpposite().toYRot(),48);
            p.setGameMode(GameType.SURVIVAL);
            approach=d;
            return;
        }
        throw new IllegalStateException("blocked approach "+stone);
    }

    private static boolean use(Minecraft mc,BlockPos stone) {
        if(ticks<18 || !mc.player.onGround() || !mc.player.blockPosition().equals(stone.relative(approach))
                || !mc.level.getBlockState(stone).is(Travel.WAYSTONE.get()))return false;
        var hit=new BlockHitResult(stone.getCenter().relative(Direction.UP,.5),Direction.UP,stone,false);
        mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,hit);
        return true;
    }

    private static boolean loaded(Minecraft mc) {
        return mc.screen instanceof WaystoneScreen && mc.player.containerMenu.getSlot(20).getItem().is(Items.COMPASS);
    }

    private static void verify(ServerPlayer p,boolean back) {
        var target=back?outpost:village;
        expect(p.blockPosition().distSqr(target)<=1 && p.experienceLevel==initial-(back?2:1)*fare
                && PlayerState.souls(p)==27 && PlayerState.skill(p,"attack")==4,"travel balance or landing");
        expect(p.getInventory().items.stream().anyMatch(s->barrel.equals(SiteMaps.target(s))),"chart missing");
        var home=Long.toString(village.asLong());
        var away=Long.toString(outpost.asLong());
        expect(memory(p,"waystones").size()==2 && memory(p,"waystones").contains(home) && memory(p,"waystones").contains(away)
                && "village".equals(memory(p,"waystone_places").getString(home)),"wrong network");
        if(!back) {
            var level=p.serverLevel();
            expect(village.equals(VillageWaystones.locate(level.getChunkAt(village))) && VillageSurvey.stones(level,village).size()==1,
                    "lost or duplicate post after return");
        }
        System.out.println("TAS_CHECK_VILLAGE_ARRIVE home="+!back+" target="+target+" xp="+p.experienceLevel+" fare="+fare+" records=2 map=true souls=27");
    }

    private static void resume(ServerPlayer p) {
        var tag=p.getPersistentData().getCompound(TAG);
        expect(tag.contains("village"),"no saved village");
        village=BlockPos.of(tag.getLong("village"));
        outpost=BlockPos.of(tag.getLong("outpost"));
        barrel=BlockPos.of(tag.getLong("barrel"));
        initial=tag.getInt("initial");
        fare=Travel.cost(village,outpost);
        verify(p,false);
        stand(p,village);
    }

    static boolean tick(Minecraft mc,boolean audit,BlockPos start) {
        if(pending!=null) {
            if(!pending.isDone())return false;
            pending.join(); pending=null;
        }
        expect(++ticks<1000,"route timeout stage="+phase+" pos="+mc.player.blockPosition()+" screen="+mc.screen);
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if(ticks<5)return false;
        var p=mc.player;
        switch(phase) {
            case 0 -> {
                if(ticks<20 || mc.screen!=null)return false;
                if(audit) {
                    mc.getWindow().setWindowed(1280,720);
                    run(mc,VillageRoute::resume);
                    phase=20; ticks=0;
                    return false;
                }
                village=start;
                run(mc,user -> {stand(user,village);workshop(user);});
            }
            case 1 -> {if(!use(mc,village))return false;}
            case 2 -> {
                if(!loaded(mc))return false;
                expect(!p.containerMenu.getSlot(0).hasItem(),"already knows routes");
                mc.screen.onClose();
            }
            case 3 -> {
                if(!ready) {if(ticks%10==0)run(mc,VillageRoute::trader);return false;}
                ready=false;
            }
            case 4,12 -> {
                if(ticks<8||mc.level.getEntity(entity)==null)return false;
                interact(mc);
            }
            case 5,13 -> {
                if(!(mc.screen instanceof MerchantScreen m)||m.getMenu().getOffers().isEmpty())return false;
                select(mc,m,phase==13);
            }
            case 6,14 -> {
                if(!(p.containerMenu instanceof MerchantMenu m)||!m.getSlot(2).hasItem())return false;
                if(phase==14) {
                    expect(barrel.equals(SiteMaps.target(m.getSlot(2).getItem())),"wrong trade");
                    pending=VillageSurvey.capture(mc,"purchase");
                }
            }
            case 7,15 -> mc.gameMode.handleInventoryMouseClick(p.containerMenu.containerId,2,0,ClickType.QUICK_MOVE,p);
            case 8 -> {
                var m=(MerchantMenu)p.containerMenu;
                if(m.getOffers().get(offer).getUses()<5 && p.getInventory().countItem(Items.EMERALD)<21) {
                    phase=5;ticks=0;return false;
                }
                expect(p.getInventory().countItem(Items.EMERALD)==21,"paper trade");
                mc.screen.onClose();
                run(mc, user->((Villager)user.serverLevel().getEntity(seller)).setNoAi(false));
            }
            case 9 -> {
                if(ticks<70)return false;
                run(mc,user->{
                    var v=(Villager)user.serverLevel().getEntity(seller);
                    expect(v!=null && v.getVillagerData().getLevel()==2 && v.getVillagerXp()==10,"promotion");
                    System.out.println("TAS_CHECK_VILLAGE_APPRENTICE xp="+v.getVillagerXp()+" offers="+v.getOffers().size()
                        +" had_chart="+v.getOffers().stream().anyMatch(o->SiteMaps.target(o.getResult())!=null));
                });
            }
            case 10 -> {
                if(!ready){run(mc,VillageRoute::survey);return false;}
                ready=false;
            }
            case 11 -> {
                if(!ready){run(mc,VillageRoute::trader);return false;}
                ready=false;
            }
            case 16 -> {
                if(p.getInventory().countItem(Items.FILLED_MAP)!=1)return false;
                mc.screen.onClose();
                // Unspent emeralds return from the payment slot when the container closes.
            }
            case 17 -> {
                if(mc.screen!=null)return false;
                if(ticks<10)return false;
                run(mc,VillageRoute::validateMap);
                int slot=0;
                while(slot<9 && !p.getInventory().getItem(slot).is(Items.FILLED_MAP))++slot;
                expect(slot<9,"map not in hotbar");
                p.getInventory().selected=slot;
                p.setXRot(70);
            }
            case 18 -> {
                if(ticks<45 || MapItem.getSavedData(p.getMainHandItem(),mc.level)==null)return false;
                pending=VillageSurvey.capture(mc,"chart");
            }
            case 19 -> run(mc,user->{
                stand(user,outpost);
                user.setExperienceLevels(8);
                initial=user.experienceLevel;
                PlayerState.setSouls(user,27);
                PlayerState.setSkill(user,"attack",4);
                fare=Travel.cost(village,outpost);
                var data=new CompoundTag();
                data.putLong("village",village.asLong());
                data.putLong("outpost",outpost.asLong());
                data.putLong("barrel",barrel.asLong());
                data.putInt("initial",initial);
                user.getPersistentData().put(TAG,data);
            });
            case 20 -> {if(!use(mc,audit?village:outpost))return false;}
            case 21 -> {
                if(!loaded(mc))return false;
                var row=p.containerMenu.getSlot(0).getItem();
                var target=BlockPos.of(row.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getLong("position"));
                expect(row.is(Items.ENDER_PEARL)&&target.equals(audit?outpost:village),"wrong row "+target);
                button(mc,mc.screen.width/2,(mc.screen.height-237)/2+50);
            }
            case 22 -> {
                if(!loaded(mc)||!p.containerMenu.getSlot(22).getItem().is(Items.LIME_DYE))return false;
                pending=VillageSurvey.capture(mc,audit?"away":"home");
            }
            case 23 -> button(mc,mc.screen.width/2+95,(mc.screen.height-237)/2+217);
            case 24 -> {
                if(ticks<32||mc.screen!=null||p.blockPosition().distSqr(audit?outpost:village)>1)return false;
                run(mc,user->verify(user,audit));
            }
            case 25 -> {
                System.out.println("TAS_CHECK_VILLAGE_TRIP_OK audit="+audit+" seed="+Long.getLong("tas.seedNumber",77113L));
                return true;
            }
        }
        phase++;ticks=0;
        return false;
    }
}
