package dev.theancientsouls.delve;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.WorldPressure;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DelveBattleTests {
    private DelveBattleTests() {}

    private static final class Visitor implements AutoCloseable {
        final ServerPlayer player;
        final EmbeddedChannel channel;

        Visitor(ServerLevel level,String name) {
            var profile = new GameProfile(UUID.randomUUID(),name);
            var cookie = new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
            var connection = new Connection(PacketFlow.SERVERBOUND);
            channel = new EmbeddedChannel(connection);
            NetworkRegistry.configureMockConnection(connection);
            player = new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
            level.getServer().getPlayerList().placeNewPlayer(connection,player,cookie);
            player.setGameMode(GameType.SURVIVAL);
            player.getInventory().clearContent();
        }

        @Override public void close() {
            player.disconnect();
            player.serverLevel().getServer().getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
    }

    /** The actual 65-wide site exceeds the template. Use temporary pads in empty sky above this batch. */
    private static final class Plot implements AutoCloseable {
        final GameTestHelper test;
        final ServerLevel level;
        final DelveSite site;
        final DelveProgress old;
        final List<BlockPos> pads = new ArrayList<>();
        final Map<LevelChunk,CompoundTag> original = new HashMap<>();
        final AABB area;
        final java.util.Set<UUID> existing = new java.util.HashSet<>();

        Plot(GameTestHelper test,int stages) {
            this.test = test;
            level = test.getLevel();
            site = new DelveSite(test.absolutePos(new BlockPos(16,1,16)).atY(224),stages,711L);
            area = new AABB(site.center()).inflate(32,20,32);
            for (var entity : level.getEntities(null,area)) existing.add(entity.getUUID());
            old = DelveProgress.get(level);
            level.getDataStorage().set(DelveProgress.KEY,new DelveProgress());
        }

        void install() {
            install(new DelvePiece(site,site.center().offset(-24,20,-24)));
        }

        void install(DelvePiece piece) {
            for (int rank=1;rank<=site.stage();rank++) for (int wing=0;wing<=3;wing++) {
                var node = site.node(rank,wing);
                var chunk = level.getChunkAt(node);
                if (!original.containsKey(chunk)) {
                    original.put(chunk,chunk.getExistingDataOrNull(DelveStructure.SITE.get()));
                    var tag = new CompoundTag();
                    piece.writeSite(tag);
                    chunk.setData(DelveStructure.SITE.get(),tag);
                }
                pad(node,true);
                for (var direction : Direction.Plane.HORIZONTAL) {
                    var block = node.relative(direction,wing==3 ? 4 : 3);
                    for (int x : new int[]{-2,2}) for (int z : new int[]{-2,2}) level.getChunkAt(block.offset(x,0,z));
                    pad(block,false);
                }
            }
        }

        void pad(BlockPos pos,boolean node) {
            test.assertTrue(level.isEmptyBlock(pos),"test pad occupied " + pos);
            level.setBlock(pos,(node ? Blocks.LODESTONE : Blocks.STONE).defaultBlockState(),2);
            pads.add(pos);
        }

        List<Mob> guards(BlockPos node) {
            return level.getEntitiesOfClass(Mob.class,new AABB(node.above()).inflate(6,2,6),
                    mob -> mob.isAlive() && mob.getTags().contains(DelveBattle.GUARD));
        }

        int count(int rank) {
            var relic = DelveGear.material(rank,1);
            return level.getEntitiesOfClass(ItemEntity.class,new AABB(site.floor(rank)).inflate(31,3,31))
                    .stream().filter(i -> i.getItem().is(relic.getItem())).mapToInt(i -> i.getItem().getCount()).sum();
        }

        void reload() {
            var state = DelveProgress.get(level).save(new CompoundTag(),level.registryAccess());
            level.getDataStorage().set(DelveProgress.KEY,DelveProgress.load(state,level.registryAccess()));
        }

        @Override public void close() {
            for (var entity : level.getEntities(null,area))
                if (!existing.contains(entity.getUUID()) && (entity.getTags().contains(DelveBattle.GUARD)
                        || entity instanceof dev.theancientsouls.souls.SoulOrb || entity instanceof ItemEntity
                        || entity instanceof net.minecraft.world.entity.ExperienceOrb)) entity.discard();
            for (var pos : pads) level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
            original.forEach((chunk,tag) -> {
                if (tag == null) chunk.removeData(DelveStructure.SITE.get());
                else chunk.setData(DelveStructure.SITE.get(),tag);
            });
            level.getDataStorage().set(DelveProgress.KEY,old);
        }
    }

    private static void stand(ServerPlayer player,BlockPos node) {
        player.setPos(node.above().getBottomCenter());
    }

    private static void interrupt(Plot plot,ServerPlayer attacker,ServerPlayer ally) {
        var t = plot.test;
        var node = plot.site.node(1,0);
        stand(attacker,node);
        stand(ally,node);
        var copy = node.east();
        plot.pad(copy,true);
        var genuine = new BlockEvent.BreakEvent(plot.level,node,plot.level.getBlockState(node),attacker);
        var decoy = new BlockEvent.BreakEvent(plot.level,copy,plot.level.getBlockState(copy),attacker);
        DelveBattle.explainRemoval(genuine);
        DelveBattle.explainRemoval(decoy);
        t.assertTrue(!genuine.isCanceled() && !decoy.isCanceled() && !DelveBattle.activate(attacker,copy),
                "lodestone ownership or removal");
        plot.level.setBlock(node,Blocks.AIR.defaultBlockState(),2);
        t.assertTrue(!DelveBattle.activate(attacker,node),"missing node activated");
        plot.level.setBlock(node,Blocks.LODESTONE.defaultBlockState(),2);
        t.assertTrue(DelveBattle.activate(attacker,node),"first ward did not start");
        var stale = plot.guards(node).getFirst();
        plot.reload();
        DelveBattle.fight(new EntityTickEvent.Pre(stale));
        t.assertTrue(stale.isRemoved() && DelveBattle.activate(ally,node),"orphan survived restart");
        var guard = plot.guards(node).getFirst();
        stand(attacker,node.east(8));
        stand(ally,node.east(9));
        t.assertTrue(!guard.hurt(plot.level.damageSources().playerAttack(attacker),10000),"remote kill");
        for (int i=0;i<100;i++) DelveBattle.fight(new EntityTickEvent.Pre(guard));
        t.assertTrue(guard.isRemoved() && DelveProgress.get(plot.level).mask(plot.site,1)==0,"retreat unlocked room");
    }

    private static void cancel(Plot plot,Mob boss,ServerPlayer attacker) {
        Consumer<LivingDeathEvent> hook = event -> {
            if (event.getEntity() == boss) {
                event.setCanceled(true);
                boss.setHealth(boss.getMaxHealth());
            }
        };
        NeoForge.EVENT_BUS.addListener(LivingDeathEvent.class,hook);
        try {
            double points = WorldPressure.points(plot.level);
            boss.hurt(plot.level.damageSources().playerAttack(attacker),10000);
            plot.test.assertTrue(boss.isAlive() && DelveBattle.isLord(boss) && plot.count(1)==0
                    && DelveProgress.get(plot.level).mask(plot.site,1)==0
                    && WorldPressure.points(plot.level)==points,"cancelled boss death settled");
            boss.invulnerableTime = 0;
        } finally {
            NeoForge.EVENT_BUS.unregister(hook);
        }
    }

    private static void run(GameTestHelper t,int stages,boolean loot) {
        var level = t.getLevel();
        var rule = level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
        boolean previous = rule.get();
        try (var plot = new Plot(t,stages); var pressure = new DelveBattlePressure(level);
                var first = new Visitor(level,"DelveFirst"); var ally = new Visitor(level,"DelveAlly")) {
            rule.set(loot,level.getServer());
            plot.install();
            var site = plot.site;
            var a = first.player;
            var b = ally.player;
            if (loot) interrupt(plot,a,b);
            for (int rank=stages;rank>=1;rank--) {
                double before = WorldPressure.points(level);
                int paid=0;
                for (int wing:new int[]{3,0,1,2}) {
                    var node = site.node(rank,wing);
                    stand(a,node.east(10));
                    t.assertTrue(!DelveBattle.activate(a,node),"remote activation");
                    stand(a,node);
                    stand(b,node);
                    t.assertTrue(DelveBattle.activate(a,node) && !DelveBattle.activate(b,node),
                            "activation failed or stacked at " + rank + "/" + wing);
                    var guards = plot.guards(node);
                    t.assertTrue(guards.size()==(wing==2 ? 2 : 1),"wrong guard count at " + rank + "/" + wing);
                    if (wing==3) {
                        var boss = guards.getFirst();
                        t.assertTrue(DelveBattle.isLord(boss) && !DelveBattle.isLord(DelveBoss.create(level,rank))
                                && WorldPressure.points(level)==before,"forged boss or early pressure");
                        if (rank==1 && loot) cancel(plot,boss,a);
                    }
                    for (int i=0;i<guards.size();i++) {
                        var mob = guards.get(i);
                        var source = level.damageSources().playerAttack(i==0 ? b : a);
                        mob.hurt(source,10000);
                        t.assertTrue(mob.isDeadOrDying(),"guard survived at " + rank + "/" + wing);
                        if (i+1 < guards.size()) t.assertTrue(DelveProgress.get(level).mask(site,rank)==paid,"partial clear");
                        var replay = new LivingDropsEvent(mob,source,new ArrayList<>(),true);
                        DelveBattle.settle(replay);
                        t.assertTrue(replay.getDrops().isEmpty(),"duplicated loot");
                    }
                    plot.reload();
                    paid |= 1<<wing;
                    if (wing==3) t.assertTrue(plot.count(rank)==(loot?1:0),"boss share");
                    t.assertTrue(DelveProgress.get(level).mask(site,rank)==paid
                            && !DelveBattle.activate(b,node),"replay unlocked at " + rank + "/" + wing);
                }
                t.assertTrue(WorldPressure.points(level)>before && pressure.weight(rank)==rank
                        && plot.count(rank)==(loot ? 2 : 0),"incorrect material or pressure at " + rank);
            }
        } finally {
            rule.set(previous,level.getServer());
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch="delve_battle",skyAccess=true)
    public static void twelveRoomsShared(GameTestHelper test) { run(test,3,true); }

    @GameTest(template="empty",batch="delve_battle")
    public static void oldAltarUpgradesAndKeepsReceipts(GameTestHelper t) {
        var level=t.getLevel();
        var site=new DelveSite(new BlockPos(-16,50,240),1,728);
        var room=new DelveProgress.Room(site,1,3);
        var old=new CompoundTag();
        var records=new ListTag();
        var entry=new CompoundTag();
        entry.putLong("Center",site.center().asLong());
        entry.putInt("Cleared",9);
        records.add(entry);
        old.put("Sites",records);
        var data=DelveProgress.load(old,level.registryAccess());
        var high=DelveBoss.create(level,3);
        long now=level.getGameTime();
        t.assertTrue(!data.rematch(room,DelveBoss.create(level,5),now)
                && data.rematch(room,high,now) && !data.rematch(room,high,now)
                && data.bossRank(room)==3 && data.mask(site,1)==9,"wrong rematch");
        data.release(room);
        t.assertTrue(!data.defeat(room,high) && data.remainingCooldown(room,now)==0
                && data.rematch(room,high,now) && data.defeat(room,high) && !data.defeat(room,high),
                "invalid retry or duplicate receipt");
        data=DelveProgress.load(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        t.assertTrue(data.mask(site,1)==9 && !data.unlocked(room)
                && data.remainingCooldown(room,now)==24000 && !data.rematch(room,high,now+23999)
                && data.rematch(room,high,now+24000),"saved cooldown or first-clear flag lost");
        t.succeed();
    }

    @GameTest(template="den_site",batch="delve_battle",skyAccess=true)
    public static void earlyWingsAndSleepingArena(GameTestHelper t) {
        var level=t.getLevel();
        try (var plot=new Plot(t,1);var pressure=new DelveBattlePressure(level);
                var visitor=new Visitor(level,"FirstDelve")) {
            var site=plot.site;
            plot.install(new DelvePiece(site,site.center().offset(-24,10,-24),0,new DelveApproach(10,10)));
            var player=visitor.player;
            for (int wing=0;wing<2;wing++) {
                var node=site.node(1,wing);
                stand(player,node);
                var view=DelveBattle.local(player);
                t.assertTrue(view.locked() && !view.blocked() && DelveBattle.activate(player,node),
                        "first-age guard unavailable or entrance hint incorrect");
                var group=plot.guards(node);
                t.assertTrue(group.size()==1 && group.getFirst().getMaxHealth()==12+wing*2,
                        "first-age challenge not scaled");
                group.getFirst().hurt(level.damageSources().playerAttack(player),10000);
                t.assertTrue(!DelveBattle.activate(player,node),"duplicate beginner reward");
            }
            plot.reload();
            for (int wing=2;wing<=3;wing++) {
                var node=site.node(1,wing);
                stand(player,node);
                player.setShiftKeyDown(true);
                t.assertTrue(!DelveBattle.activate(player,node) && plot.guards(node).isEmpty()
                        && DelveBattle.local(player).blocked() && DelveBattle.local(player).locked(),"early rare reward or boss hint");
            }
            t.assertTrue(DelveProgress.get(level).mask(site,1)==3 && plot.count(1)==0
                    && pressure.weight(1)==0 && WorldPressure.stage(level)==0,"unearned first-age progression");
            WorldPressure.record(level,"boss","first_age_gate",3);
            t.assertTrue(WorldPressure.stage(level)==1,"first milestone not reached");
            player.setShiftKeyDown(false);
            for (int wing=2;wing<=3;wing++) {
                var node=site.node(1,wing);
                stand(player,node);
                t.assertTrue(!DelveBattle.local(player).locked() && !DelveBattle.local(player).blocked()
                        && DelveBattle.activate(player,node)
                        && !DelveBattle.activate(player,node),
                        "dormant wing failed to wake exactly once");
                var group=plot.guards(node);
                t.assertTrue(wing==2 ? group.size()==2 : group.size()==1
                        && group.getFirst() instanceof DelveBoss boss && boss.rank()==1,"wrong awakened encounter");
                for (var guard:group) guard.hurt(level.damageSources().playerAttack(player),10000);
            }
            t.assertTrue(DelveProgress.get(level).mask(site,1)==15 && pressure.weight(1)==1,
                    "prior training clears lost or first lord not credited");
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch="delve_battle",skyAccess=true)
    public static void awakenedLordOnLegacyFloor(GameTestHelper t) {
        var level=t.getLevel();
        try (var plot=new Plot(t,1);var pressure=new DelveBattlePressure(level);
                var visitor=new Visitor(level,"OldHall")) {
            plot.install();
            var p=visitor.player;
            var node=plot.site.node(1,3);
            stand(p,node);
            // This save predates cooldowns. Its only physical floor was already cleared.
            var old=new CompoundTag();
            var entries=new ListTag();
            var entry=new CompoundTag();
            entry.putLong("Center",plot.site.center().asLong());
            entry.putInt("Cleared",15);
            entries.add(entry);
            old.put("Sites",entries);
            level.getDataStorage().set(DelveProgress.KEY,DelveProgress.load(old,level.registryAccess()));
            for (int i=0;i<6;i++) WorldPressure.record(level,"boss","old_hall_"+i,3);
            t.assertTrue(WorldPressure.stage(level)==2 && !DelveBattle.activate(p,node),"advanced pressure or confirm");
            p.setShiftKeyDown(true);
            t.assertTrue(DelveBattle.activate(p,node) && !DelveBattle.activate(p,node),"old arena failed");
            var boss=(DelveBoss)plot.guards(node).getFirst();
            t.assertTrue(boss.rank()==2 && DelveBattle.isLord(boss) && !DelveBattle.local(p).cleared(),
                    "missing furnace priest");
            boss.hurt(level.damageSources().playerAttack(p),10000);
            plot.reload();
            t.assertTrue(DelveProgress.get(level).mask(plot.site,1)==15 && pressure.weight(2)==2
                    && plot.count(1)==0 && !DelveBattle.activate(p,node),"upgraded room advanced original floor");
            t.assertTrue(level.getEntitiesOfClass(ItemEntity.class,new AABB(node).inflate(6))
                    .stream().filter(i->i.getItem().is(DelveGear.material(2,1).getItem()))
                    .mapToInt(i->i.getItem().getCount()).sum()==1,"wrong advanced material");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="delve_battle")
    public static void legacyWingMaterialAndIndependentClears(GameTestHelper t) {
        var level=t.getLevel();
        var site=new DelveSite(new BlockPos(48,72,32),3,44);
        var old=new CompoundTag();
        var records=new ListTag();
        var entry=new CompoundTag();
        entry.putLong("Center",site.center().asLong());
        entry.putInt("Cleared",0x7f);
        records.add(entry);
        old.put("Sites",records);
        var data=DelveProgress.load(old,level.registryAccess());
        data=DelveProgress.load(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        var upper=new DelveProgress.Room(site,1,3);
        var middle=new DelveProgress.Room(site,2,3);
        var bottom=new DelveProgress.Room(site,3,3);
        t.assertTrue(!data.unlocked(upper) && data.unlocked(middle) && data.materialCount(middle)==2
                && data.unlocked(bottom) && data.materialCount(bottom)==1,"legacy boss debt or entrance");
        var boss=DelveBoss.create(level,3);
        t.assertTrue(data.start(bottom,List.of(boss)) && data.defeat(bottom,boss),"deep boss claim");
        data=DelveProgress.load(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        t.assertTrue(!data.unlocked(bottom) && data.mask(site,3)==8 && data.materialCount(middle)==2
                && data.unlocked(new DelveProgress.Room(site,3,0)),"reloaded deep claim or side room");
        var second=DelveBoss.create(level,2);
        t.assertTrue(data.start(middle,List.of(second)) && data.defeat(middle,second)
                && !data.defeat(middle,second) && data.materialCount(middle)==1,"double legacy claim");
        var fresh=new DelveProgress();
        var wing=new DelveProgress.Room(site,2,2);
        t.assertTrue(fresh.start(wing,List.of(second)) && fresh.defeat(wing,second),"fresh third wing");
        fresh=DelveProgress.load(fresh.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        t.assertTrue(fresh.materialCount(middle)==1 && fresh.mask(site,2)==4,"fresh wing paid twice");
        t.succeed();
    }

    @GameTest(template="den_site",batch="delve_battle_no_loot",skyAccess=true)
    public static void noLootStillAdvances(GameTestHelper test) { run(test,1,false); }
}
