package dev.theancientsouls.check;

import dev.theancientsouls.ecology.CopperTor;
import dev.theancientsouls.ecology.RockBeast;
import dev.theancientsouls.ecology.RockDen;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Survey only. This never supplies coordinates, equipment or entities to HuntingOpening. */
final class TorSurvey {
    private static final List<ChunkPos> places=new ArrayList<>();
    private static BlockPos origin, best;
    private static Direction opening;
    private static int cursor, found, phase, timer;
    private static CompletableFuture<Boolean> pending;

    static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            if (pending.join()) { phase++; timer=0; }
            pending=null;
        }
        if (phase==5) {
            if (!Boolean.getBoolean("tas.torPickup")) return true;
            if (++timer<12) return false;
            if (timer==12) OpeningCheck.pickupFixture(mc);
            expect(timer<400,"salvage timeout");
            if (HuntingOpening.ready(mc.player)) {
                expect(mc.level.isEmptyBlock(best) && mc.player.getInventory().countItem(HuntingOpening.shell())==2,
                        "pickup fixture did not actually mine the den");
                System.out.println("TAS_CHECK_TOR_PICKUP_OK shells=2 elapsed="+(timer-12));
                return true;
            }
            OpeningCheck.tick(mc);
            return false;
        }
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        mc.getToasts().clear();
        if (++timer<10) return false;
        if (phase==0) {
            mc.options.hideGui=true;
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.fov().set(66);
            mc.options.gamma().set(.84);
            mc.getWindow().setWindowed(1440,810);
            pending=server.submit(()->survey(server.getPlayerList().getPlayer(id)));
        } else if (phase==1) {
            if (timer>84 && mc.level.getChunkSource().hasChunk(best.getX()>>4,best.getZ()>>4)) shot(mc,"tor");
        } else if (phase==2) {
            pending=server.submit(()->{
                var p=server.getPlayerList().getPlayer(id);
                var start=best.relative(opening,5);
                p.teleportTo(p.serverLevel(),start.getX()+.5,start.getY()+1,start.getZ()+.5,opening.getOpposite().toYRot(),8);
                p.setGameMode(GameType.SURVIVAL);
                return true;
            });
        } else if (phase==3) {
            expect(timer<300,"no guard awakened at "+best);
            var guards=mc.level.getEntitiesOfClass(RockBeast.class,new AABB(best).inflate(6));
            if (guards.isEmpty()) return false;
            var guard=guards.getFirst();
            expect(mc.level.getBlockState(best).is(RockDen.BLOCK.get())
                && mc.level.getBlockState(best).getValue(BlockStateProperties.OCCUPIED),"unexpected wild Copperback");
            if (guard.distanceTo(mc.player)>4.1 && timer<280) return false;
            System.out.println("TAS_CHECK_TOR_AWAKE time="+mc.level.getGameTime()+" wait="+timer+" hp="+guard.getHealth());
            shot(mc,"guard");
        } else if (phase==4) {
            pending=server.submit(()->{
                var p=server.getPlayerList().getPlayer(id);
                var level=p.serverLevel();
                expect(level.getBlockState(best).getValue(BlockStateProperties.OCCUPIED)
                    && level.getEntitiesOfClass(RockBeast.class,new AABB(best).inflate(16)).size()==1,
                    "unexpected guard count");
                System.out.println("TAS_CHECK_TOR_OK seed="+level.getSeed()+" original="+origin+" tor="+best+" entry="+opening);
                if (Boolean.getBoolean("tas.torPickup")) {
                    // Reproduce the one-shell inventory without changing any loot table.
                    level.getEntitiesOfClass(RockBeast.class,new AABB(best).inflate(16)).getFirst().discard();
                    var at=best.relative(opening,3);
                    p.teleportTo(level,at.getX()+.5,at.getY()+1,at.getZ()+.5,opening.getOpposite().toYRot(),20);
                    p.getInventory().setItem(0,dev.theancientsouls.equipment.Equipment.create("pickaxe","stone"));
                    p.getInventory().setItem(1,HuntingOpening.shell().getDefaultInstance());
                    p.inventoryMenu.broadcastChanges();
                }
                return true;
            });
        }
        return false;
    }

    private static void shot(Minecraft mc,String view) {
        var ticket=new CompletableFuture<Boolean>();
        pending=ticket;
        String file="tor_"+System.getProperty("tas.seedNumber")+"_"+view+".png";
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),message->{
            if(message.getContents() instanceof TranslatableContents t && t.getKey().equals("screenshot.success"))
                ticket.complete(true);
            else ticket.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static boolean survey(ServerPlayer player) {
        var level=player.serverLevel();
        if (origin==null) {
            origin=player.blockPosition();
            player.setGameMode(GameType.SPECTATOR);
            var start=player.chunkPosition();
            for(int x=start.x-10;x<=start.x+10;x++) for(int z=start.z-10;z<=start.z+10;z++)
                if(CopperTor.candidate(level.getSeed(),x,z)) places.add(new ChunkPos(x,z));
        }
        int end=Math.min(cursor+2,places.size());
        for(;cursor<end;cursor++) {
            var chunkPos=places.get(cursor);
            var chunk=level.getChunk(chunkPos.x,chunkPos.z);
            var center=chunkPos.getBlockAt(8,0,8);
            for(var at:BlockPos.betweenClosed(center.offset(-3,level.getSeaLevel()-1,-3),center.offset(2,175,2))) {
                if(!chunk.getBlockState(at).is(RockDen.BLOCK.get())) continue;
                found++;
                if (best!=null && at.distSqr(origin)>=best.distSqr(origin)) continue;
                for(var outward:Direction.Plane.HORIZONTAL) {
                    boolean walkable=true;
                    for (int d=0;d<=5;d++) {
                        var feet=at.relative(outward,d).above();
                        if (!level.getBlockState(feet).getCollisionShape(level,feet).isEmpty()
                                || !level.getBlockState(feet.above()).getCollisionShape(level,feet.above()).isEmpty()) {
                            walkable=false; break;
                        }
                    }
                    if (walkable && !level.canSeeSky(at.above())) {
                        best=at.immutable();
                        opening=outward;
                        break;
                    }
                }
            }
        }
        if(cursor<places.size()) return false;
        System.out.println("TAS_CHECK_TOR_SAMPLE seed="+level.getSeed()+" region=441 candidates="+cursor
            +" dens="+found+" nearest="+best+" origin="+origin);
        expect(best!=null,"no reachable surface den in sample");
        var camera=best.relative(opening,10).relative(opening.getClockWise(),2);
        double dx=best.getX()-camera.getX(), dz=best.getZ()-camera.getZ();
        player.teleportTo(level,camera.getX()+.5,camera.getY()+3.5,camera.getZ()+.5,
            (float)Math.toDegrees(Math.atan2(-dx,dz)),14);
        return true;
    }
}
