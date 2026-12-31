package dev.theancientsouls.realms;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.delve.DelveBattle;
import dev.theancientsouls.delve.DelveBoss;
import dev.theancientsouls.delve.DelveProgress;
import dev.theancientsouls.delve.DelveSite;
import dev.theancientsouls.delve.RealmBattleStore;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.expedition.ThreatLedger;
import net.minecraft.world.item.Items;
import dev.theancientsouls.souls.SoulOrb;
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
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class RealmBattleTests {
    private static final String GUARD = MOD_ID + ":delve_guard";
    private RealmBattleTests() {}

    private static final class Visitor implements AutoCloseable {
        ServerPlayer player;
        final EmbeddedChannel channel;

        Visitor(ServerLevel level,String name) {
            this(level,new GameProfile(UUID.randomUUID(),name));
        }

        Visitor(ServerLevel level,GameProfile profile) {
            var cookie = new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
            var connection = new Connection(PacketFlow.SERVERBOUND);
            channel = new EmbeddedChannel(connection);
            NetworkRegistry.configureMockConnection(connection);
            player = new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
            level.getServer().getPlayerList().placeNewPlayer(connection,player,cookie);
            player.setGameMode(GameType.SURVIVAL);
        }

        void enter(ServerLevel level,BlockPos center) {
            if (level == player.level()) return;
            player.teleportTo(level,center.getX()+.5,center.getY(),center.getZ()+.5,0,0);
            player.hasChangedDimension();
        }

        @Override public void close() {
            player.disconnect();
            player.serverLevel().getServer().getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
    }

    private record Trial(ServerLevel level,RealmSite site) {
        void prepare(boolean load) {
            for (int i=0;i<4;i++) {
                var pos = site.node(i);
                level.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,new ChunkPos(pos),0,-1);
                if (load) level.getChunkAt(pos);
            }
        }

        void ready(GameTestHelper t) {
            for (int i=0;i<4;i++)
                t.assertTrue(level.areEntitiesLoaded(new ChunkPos(site.node(i)).toLong()),"waiting for realm " + site.kind());
        }

        boolean empty() {
            if (!level.getEntities(null,new AABB(site.center()).inflate(24,5,24)).isEmpty()) return false;
            for (int i=0;i<4;i++) {
                var node=site.node(i);
                int r=i==3?6:4;
                for (var pos:BlockPos.betweenClosed(node.offset(-r,0,-r),node.offset(r,5,r)))
                    if (!level.isEmptyBlock(pos)) return false;
            }
            return true;
        }

        List<Mob> guards(BlockPos node) {
            return level.getEntitiesOfClass(Mob.class,new AABB(node.above()).inflate(6,2,6),
                    mob -> mob.isAlive() && mob.getTags().contains(GUARD));
        }

        int drops(ItemStack expected) {
            return level.getEntitiesOfClass(ItemEntity.class,new AABB(site.center()).inflate(24,3,24))
                    .stream().filter(i -> ItemStack.isSameItemSameComponents(i.getItem(),expected))
                    .mapToInt(i -> i.getItem().getCount()).sum();
        }

        void assist(GameTestHelper t,Mob boss,ServerPlayer finisher,BlockPos node,boolean loot) {
            var server=level.getServer();
            var profile=new GameProfile(UUID.randomUUID(),"RealmFallen");
            try (var ally=new Visitor(server.overworld(),profile)) {
                ally.enter(level,node.above());
                var p=ally.player;
                p.setPos(node.above().getBottomCenter());
                p.getInventory().clearContent();
                t.assertTrue(boss.hurt(level.damageSources().playerAttack(p),5),"valid assisting hit rejected");
                boss.invulnerableTime=0;
                p.kill();
                t.assertTrue(p.isDeadOrDying(),"assistant survived death");
                ally.player=server.getPlayerList().respawn(p,false,net.minecraft.world.entity.Entity.RemovalReason.KILLED);
                var returned=ally.player;
                returned.connection.player=returned;
                t.assertTrue(returned.isAlive() && returned.level()==server.overworld(),"assistant did not respawn at home");
                if (site.kind()!=3 && loot) {
                    for (int i=0;i<36;i++) returned.getInventory().setItem(i,new ItemStack(Items.STONE,64));
                    boss.hurt(level.damageSources().playerAttack(finisher),10000);
                    t.assertTrue(boss.isDeadOrDying() && returned.getInventory().countItem(Items.EMERALD)==0
                            && drops(new ItemStack(Items.EMERALD))==0,"personal loot overflow");
                    returned.getInventory().clearContent();
                    assertClaim(t,returned,true);
                }
            }
            if (site.kind()==3 || !loot) {
                boss.hurt(level.damageSources().playerAttack(finisher),10000);
                t.assertTrue(boss.isDeadOrDying(),"offline finisher rejected");
                CompoundTag playerSave;
                try (var back=new Visitor(server.overworld(),profile)) {
                    assertClaim(t,back.player,loot);
                    playerSave=back.player.saveWithoutId(new CompoundTag());
                }
                // GameTestServer does not persist playerdata files between mock connections.
                try (var again=new Visitor(server.overworld(),profile)) {
                    again.player.load(playerSave);
                    t.assertTrue(again.player.getInventory().countItem(Items.EMERALD)==(loot ? site.kind()+1 : 0),
                            "personal loot not persisted on reconnect");
                    assertClaim(t,again.player,loot);
                }
            }
        }

        void assertClaim(GameTestHelper t,ServerPlayer p,boolean loot) {
            int count=loot ? site.kind()+1 : 0;
            ThreatLedger.claimRealm(p);
            t.assertTrue(p.getInventory().countItem(Items.EMERALD)==count,"missing personal realm loot " + site.kind());
            ThreatLedger.claimRealm(p);
            t.assertTrue(p.getInventory().countItem(Items.EMERALD)==count,"duplicate personal realm loot");
        }

        void play(GameTestHelper t,ServerPlayer a,ServerPlayer b,RealmBattleStore store,
                DelveBattlePressure pressure,boolean loot) {
            var area = new AABB(site.center()).inflate(24,5,24);
            var pads = new ArrayList<BlockPos>();
            Map<LevelChunk,CompoundTag> original = new HashMap<>();
            var rule = level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
            boolean old = rule.get();
            t.assertTrue(level.getEntities(null,area).stream().allMatch(e -> e instanceof ServerPlayer),"occupied test sky");
            try {
                rule.set(loot,level.getServer());
                for (int wing=0;wing<=3;wing++) {
                    var node = site.node(wing);
                    var chunk = level.getChunkAt(node);
                    var tag = new CompoundTag();
                    new RealmPiece(site).writeSite(tag);
                    original.put(chunk,chunk.setData(RealmStructure.SITE.get(),tag));
                    var points = new ArrayList<BlockPos>();
                    points.add(node);
                    for (var d : Direction.Plane.HORIZONTAL) points.add(node.relative(d,wing==3 ? 4 : 3));
                    for (var pos : points) {
                        t.assertTrue(level.isEmptyBlock(pos),"occupied pad");
                        level.setBlock(pos,(node.equals(pos) ? Blocks.LODESTONE : Blocks.STONE).defaultBlockState(),2);
                        pads.add(pos);
                    }
                }
                var center = site.center();
                a.setPos(center.getBottomCenter());
                t.assertTrue(DelveProgress.get(level).mask(site)==0,"shared coordinates "+site.kind());
                double before = WorldPressure.points(level);
                int paid=0;
                for (int wing:new int[]{3,2,0,1}) {
                    var node = site.node(wing);
                    a.setPos(node.above().getBottomCenter());
                    b.setPos(node.above().getBottomCenter());
                    a.setGameMode(GameType.CREATIVE);
                    t.assertTrue(!DelveBattle.activate(a,node),"creative start");
                    a.setGameMode(GameType.SURVIVAL);
                    t.assertTrue(DelveBattle.activate(a,node) && !DelveBattle.activate(b,node),
                            "start or duplicate " + site.kind() + "/" + wing);
                    var guards = guards(node);
                    t.assertTrue(!guards.isEmpty(),"no guards");
                    if (wing==3) {
                        var stale = guards.getFirst();
                        t.assertTrue(stale instanceof DelveBoss boss && boss.rank()==site.kind()+3
                                && DelveBattle.isLord(boss) && !DelveBattle.isLord(DelveBoss.create(level,site.kind()+3)),
                                "incorrect realm identity");
                        store.reload();
                        DelveBattle.fight(new EntityTickEvent.Pre(stale));
                        t.assertTrue(stale.isRemoved() && DelveBattle.activate(b,node),"failed restart");
                        guards = guards(node);
                        t.assertTrue(guards.size()==1,"invalid boss count");
                        var boss = guards.getFirst();
                        a.setPos(node.above().east(8).getBottomCenter());
                        t.assertTrue(!boss.hurt(level.damageSources().playerAttack(a),10000),"remote boss kill");
                        Consumer<LivingDeathEvent> cancel = event -> {
                            if (event.getEntity()==boss) {
                                event.setCanceled(true);
                                boss.setHealth(boss.getMaxHealth());
                            }
                        };
                        NeoForge.EVENT_BUS.addListener(LivingDeathEvent.class,cancel);
                        try {
                            boss.hurt(level.damageSources().playerAttack(b),10000);
                            t.assertTrue(DelveProgress.get(level).mask(site)==0 && DelveBattle.isLord(boss)
                                    && WorldPressure.points(level)==before,"cancelled death advanced");
                            boss.invulnerableTime = 0;
                        } finally { NeoForge.EVENT_BUS.unregister(cancel); }
                    }
                    for (var mob : guards) {
                        var source = level.damageSources().playerAttack(b);
                        if (wing==3) assist(t,mob,b,node,loot);
                        else mob.hurt(source,10000);
                        t.assertTrue(mob.isDeadOrDying(),"guard survived " + site.kind() + "/" + wing);
                        var replay = new LivingDropsEvent(mob,source,new ArrayList<>(),true);
                        DelveBattle.settle(replay);
                        t.assertTrue(replay.getDrops().isEmpty(),"duplicate reward");
                    }
                    store.reload();
                    paid |= 1<<wing;
                    if (wing==3) t.assertTrue(drops(RealmGear.material(site.kind(),1))==(loot?1:0),"realm boss share");
                    t.assertTrue(DelveProgress.get(level).mask(site)==paid && !DelveBattle.activate(b,node),
                            "incorrect clear " + site.kind() + "/" + wing);
                }
                int kind = site.kind();
                t.assertTrue(pressure.realmWeight(kind)==kind && !WorldPressure.record(level,"boss","realm_"+kind,kind)
                        && (loot ? WorldPressure.points(level)>before : WorldPressure.points(level)==before),
                        "pressure replay or weight " + kind);
                t.assertTrue(drops(RealmGear.material(kind,1))==(loot ? 2 : 0)
                        && drops(RealmRunes.book(level,kind))==(loot ? 1 : 0),"material or book " + kind);
                var altar=site.node(3);
                b.setPos(altar.above().getBottomCenter());
                b.setShiftKeyDown(true);
                t.assertTrue(!DelveBattle.activate(b,altar),"ignored saved cooldown "+kind);
                store.expire(site.center(),kind);
                double prior=WorldPressure.points(level);
                int emeralds=b.getInventory().countItem(Items.EMERALD);
                t.assertTrue(DelveBattle.activate(b,altar) && !DelveBattle.activate(b,altar)
                        && !DelveBattle.local(b).cleared() && DelveProgress.get(level).mask(site)==15,"parallel altar "+kind);
                var rematch=guards(altar).getFirst();
                t.assertTrue(DelveBattle.isLord(rematch),"missing awakened boss "+kind);
                rematch.hurt(level.damageSources().playerAttack(b),10000);
                store.reload();
                t.assertTrue(!DelveBattle.activate(b,altar) && DelveBattle.local(b).cleared()
                        && drops(RealmGear.material(kind,1))==(loot?3:0) && drops(RealmRunes.book(level,kind))==(loot?1:0)
                        && WorldPressure.points(level)==prior && b.getInventory().countItem(Items.EMERALD)==emeralds,
                        "rematch paid first-clear reward "+kind);
                b.setShiftKeyDown(false);
            } finally {
                rule.set(old,level.getServer());
                for (var entity : level.getEntities(null,area))
                    if (entity.getTags().contains(GUARD) || entity instanceof ItemEntity
                            || entity instanceof SoulOrb || entity instanceof ExperienceOrb) entity.discard();
                for (var pos : pads) level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
                original.forEach((chunk,tag) -> {
                    if (tag==null) chunk.removeData(RealmStructure.SITE.get());
                    else chunk.setData(RealmStructure.SITE.get(),tag);
                });
            }
        }
    }

    @GameTest(template="empty",batch="realm_battle",timeoutTicks=400)
    public static void sameCoordinatesAcrossRealms(GameTestHelper t) {
        var level = t.getLevel();
        var base = new BlockPos(8,164,8);
        var loading = new ArrayList<Trial>();
        for (int kind=1;kind<=3;kind++) {
            var site = new RealmSite(base,kind,kind,1234+kind,base.offset(-16,8,-16));
            loading.add(new Trial(level.getServer().getLevel(site.dimension()),site));
        }
        for (var trial : loading) trial.prepare(true);
        t.startSequence().thenWaitUntil(() -> {
            for (var trial : loading) trial.prepare(false);
            for (var trial : loading) trial.ready(t);
        }).thenExecute(() -> {
            // Several fixtures use (8,224,8). Pick only after entity sections have loaded;
            // preflight every dimension and the second End arena before changing any blocks.
            var trials=new ArrayList<Trial>();
            Trial extra=null;
            for (int y=164;y<=212;y+=12) {
                var candidate=base.atY(y);
                trials.clear();
                for (var source:loading) {
                    int kind=source.site.kind();
                    trials.add(new Trial(source.level,new RealmSite(candidate,kind,kind,1234+kind,candidate.offset(-16,8,-16))));
                }
                extra=new Trial(trials.getLast().level,new RealmSite(candidate.above(16),3,3,711L,candidate.offset(-16,24,-16)));
                if (extra.empty() && trials.stream().allMatch(Trial::empty)) break;
                extra=null;
            }
            t.assertTrue(extra!=null,"no unoccupied common realm altitude");
            var center=trials.getFirst().site.center();
            try (var store = new RealmBattleStore(level,center); var pressure = new DelveBattlePressure(level);
                    var first = new Visitor(level,"RealmFirst"); var second = new Visitor(level,"RealmAlly")) {
                for (var trial : trials) {
                    first.enter(trial.level,center);
                    second.enter(trial.level,center);
                    t.assertTrue(first.player.level()==trial.level && second.player.level()==trial.level,"transfer");
                    trial.play(t,first.player,second.player,store,pressure,true);
                }
                extra.play(t,first.player,second.player,store,pressure,false);
                store.reload();
                var old = new DelveSite(center,3,478L);
                var progress = DelveProgress.get(level);
                t.assertTrue(progress.mask(old,1)==15 && progress.mask(old,2)==3,"legacy delve overwritten");
                for (var trial : trials) t.assertTrue(progress.mask(trial.site)==15,"realm disappeared");
            }
        }).thenSucceed();
    }
}
