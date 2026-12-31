package dev.theancientsouls.check;

import dev.theancientsouls.ecology.RimeLurker;
import dev.theancientsouls.events.EventEncounters;
import dev.theancientsouls.events.EventKind;
import dev.theancientsouls.events.WorldEvents;
import dev.theancientsouls.expedition.ExpeditionOres;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

import static dev.theancientsouls.check.SaveCheck.expect;

final class EventLegacy {
    private static boolean seeded;

    static boolean alignment(Minecraft mc, boolean reopen) {
        expect(reopen != "0.41.0".equals(System.getProperty("tas.legacyRelease")), "invalid archive phase");
        if (!reopen && !seeded) {
            seeded = EventLegacySeed.tick(mc);
            return false;
        }
        return Upgrade.tick(mc);
    }

    static boolean tick(Minecraft mc, boolean reopen) {
        if ("0.40.0".equals(System.getProperty("tas.legacyRelease"))) {
            expect(!reopen,"refusing legacy seed over previous save");
            return EventLegacySeed.tick(mc);
        }
        expect(reopen,"missing 0.40 seed");
        return Upgrade.tick(mc);
    }

    /** This class alone resolves the event API, absent in the archive. */
    private static final class Upgrade {
        private static CompletableFuture<Boolean> work;
        private static BlockPos center;
        private static int stage,wait;

        static boolean tick(Minecraft mc) {
            if (work!=null) {
                if (!work.isDone()) return false;
                if (work.join()) return true;
                work=null;
            }
            if (mc.screen!=null || mc.player.tickCount<30 || !mc.player.isAlive()) return false;
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            work=server.submit(()->step(server.getPlayerList().getPlayer(id)));
            return false;
        }

        private static BlockPos mountain(ServerLevel world) {
            var rng=RandomSource.create(77113);
            for (int i=0;i<8192;i++) {
                int x=rng.nextInt(50000)-25000,z=rng.nextInt(50000)-25000;
                if (!ExpeditionOres.Seam.RIME.habitat(world.getUncachedNoiseBiome(x>>2,40,z>>2))) continue;
                world.getChunk(x>>4,z>>4);
                var pos=new BlockPos(x,Math.max(160,world.getHeight(Heightmap.Types.WORLD_SURFACE,x,z)+4),z);
                // A synchronous chunk request can precede getChunkNow visibility. The real
                // habitat check runs in start() after the player's tickets are ticking.
                if (!ExpeditionOres.Seam.RIME.habitat(world.getBiome(pos)) || world.isCloseToVillage(pos,2)) continue;
                for (var at:BlockPos.betweenClosed(pos.offset(-3,-1,-3),pos.offset(3,-1,3)))
                    world.setBlock(at,Blocks.SEA_LANTERN.defaultBlockState(),2);
                return pos;
            }
            throw new IllegalStateException("missing cold mountain");
        }

        private static boolean step(ServerPlayer p) {
            var world=p.serverLevel();
            var server=world.getServer();
            expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()) && world==server.overworld(),
                    "foreign legacy world");
            var data=p.getPersistentData().getCompound(EventLegacySeed.KEY);
            boolean replay=data.contains("receipt");
            if (stage==0) {
                EventLegacySeed.verify(p);
                if ("0.41.0".equals(EventLegacySeed.origin())) {
                    var guide=dev.theancientsouls.core.PlayerState.permanent(p);
                    if (!replay) {
                        expect("0.41.0".equals(System.getProperty("tas.expectedRelease")), "wrong guide origin");
                        var ids=dev.theancientsouls.guide.Milestone.values();
                        expect(ids.length==42 && !guide.contains("guide_extra"), "not the old guide");
                        for (var entry:ids) entry.mark(p);
                        guide.putLong("guide",guide.getLong("guide") | (1L<<56)); // reserved foreign flag
                    }
                    expect(guide.getLong("guide")==((1L<<42)-1 | (1L<<56)), "lost old guide bits");
                    System.out.println("TAS_ALIGN_GUIDE archive="+!replay+" legacy="+guide.getLong("guide")
                            +" extra="+guide.getLong("guide_extra")+" entries="+dev.theancientsouls.guide.Milestone.values().length);
                }
                if (replay) center=BlockPos.of(data.getLong("center"));
                else {
                    world.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true,server);
                    world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
                    world.setDayTime(15000);
                    center=mountain(world);
                    p.teleportTo(world,center.getX()+.5,center.getY(),center.getZ()+.5,0,0);
                }
                stage++;
                return false;
            }
            expect(++wait<240,"event world not ready");
            if (!world.isPositionEntityTicking(center) || !world.isNight()) return false;
            if (!replay && stage==1) {
                expect(WorldEvents.start(world,center,EventKind.HUNT),"cannot start hunt at "+center);
                var warning=WorldEvents.current(world);
                expect(warning!=null && WorldEvents.active(world,center)==null,"missing warning");
                // Only advance the test world's clock; leave deadlines and receipts to the real scheduler.
                server.getWorldData().overworldData().setGameTime(warning.start());
                stage++;
                return false;
            }
            var window=WorldEvents.active(world,p.blockPosition());
            expect(window!=null && window.kind()==EventKind.HUNT && window.center().equals(center),"lost active event");
            var reward=WorldEvents.rules().reward(window.kind());
            boolean oldClaim=replay && "0.41.0".equals(EventLegacySeed.origin());
            var payment=oldClaim ? net.minecraft.world.item.Items.LEATHER : reward.getItem();
            int before=p.getInventory().countItem(payment);
            int beforeNew=p.getInventory().countItem(reward.getItem());
            if (oldClaim) {
                expect(before==2, "lost legacy supply");
                if (wait<21) return false;
                var record=dev.theancientsouls.core.PlayerState.permanent(p);
                expect(dev.theancientsouls.guide.Milestone.HUNT.done(p) && dev.theancientsouls.guide.Milestone.SETS.done(p),
                        "live hunt and armor did not trigger their new entries");
                if (data.contains("upgradedExtra")) expect((record.getLong("guide_extra") & data.getLong("upgradedExtra"))
                        ==data.getLong("upgradedExtra"),"lost upgraded guide entries");
                data.putLong("upgradedExtra",record.getLong("guide_extra"));
                System.out.println("TAS_ALIGN_EXTRA bits="+record.getLong("guide_extra")+" sets=true hunt=true");
            }
            // Separate the normal hunting payout from the event receipt under examination.
            if (reward.is(dev.theancientsouls.expedition.ExpeditionItems.ECHO_SHARD.get()))
                dev.theancientsouls.core.PlayerState.permanent(p).putLong("hunt_echo_special",world.getGameTime());
            if (replay) expect(data.getLong("receipt")==window.id() && data.getLong("end")==window.end()
                    && data.getInt("paid")==before,"event or reward changed across save");
            var target=RimeLurker.TYPE.get().create(world);
            target.setPos(center.getBottomCenter());
            expect(EventEncounters.mark(target,MobSpawnType.NATURAL) && world.addFreshEntity(target)
                    && target.hurt(p.damageSources().playerAttack(p),500) && target.isDeadOrDying(),"hunt fixture kill");
            int after=p.getInventory().countItem(payment);
            if (oldClaim) expect(p.getInventory().countItem(reward.getItem())==beforeNew,"new pool replayed old claim");
            expect(after==before+(replay ? 0 : reward.getCount()) && !WorldEvents.claim(p,window.id()),
                    "receipt not conserved: "+before+" -> "+after);
            if (!replay) {
                data.putLong("receipt",window.id());
                data.putLong("end",window.end());
                data.putLong("center",center.asLong());
                data.putInt("paid",after);
            }
            System.out.println("TAS_EVENT_RECEIPT replay="+replay+" id="+window.id()+" end="+window.end()
                    +" center="+center+" paidItem="+payment+" currentReward="+reward+" before="+before+" after="+after+" duplicate=false");
            return true;
        }
    }
}
