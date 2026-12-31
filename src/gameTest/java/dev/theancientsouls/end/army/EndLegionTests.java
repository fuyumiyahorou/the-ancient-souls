package dev.theancientsouls.end.army;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.end.army.EndLegion.Kind;
import dev.theancientsouls.end.army.EndLegion.Move;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.SoulSeals;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class EndLegionTests {
    private static final BlockPos CENTER=new BlockPos(9,2,9);

    private static EndLegion unit(GameTestHelper t,Kind kind) {
        var l=EndLegion.create(t.getLevel(),t.absolutePos(CENTER),kind.id);
        t.assertTrue(l!=null && l.kind==kind && Affinity.ENDER.matches(l),"native identity "+kind);
        return l;
    }

    private static void gaze(Player p,EndLegion m) {
        p.setPos(m.getEyePosition().add(0,-p.getEyeHeight(),-4));
        p.setYRot(0);
        p.setYHeadRot(0);
        p.setXRot(0);
    }

    @GameTest(template="den_site",batch="legion_sight")
    public static void gazeAndProvocationStayIndividual(GameTestHelper t) {
        var world=t.getLevel();
        var first=unit(t,Kind.SOLDIER);
        var second=unit(t,Kind.CONSTRUCT);
        second.setPos(first.position().add(3,0,0));
        var a=t.makeMockPlayer(GameType.SURVIVAL);
        var b=t.makeMockPlayer(GameType.SURVIVAL);
        gaze(a,first);
        gaze(b,second);
        a.setXRot(65);
        t.assertTrue(!first.gaze(a) && !second.gaze(a) && !first.canAttack(a),"neutrality");
        a.setXRot(0);
        t.assertTrue(first.gaze(a) && !second.gaze(a) && second.gaze(b) && !first.gaze(b),"gaze ray");
        first.provoke(a);
        t.assertTrue(first.getTarget()==a && second.getTarget()==null && !first.canAttack(b),"spread");
        second.hurt(world.damageSources().playerAttack(b),3);
        t.assertTrue(first.getTarget()==a && second.getTarget()==b && !second.canAttack(a),"independent hate");
        var loaded=Kind.SOLDIER.type().create(world);
        loaded.load(first.saveWithoutId(new CompoundTag()));
        t.assertTrue(loaded.canAttack(a) && !loaded.canAttack(b),"anger owner lost");
        var column=unit(t,Kind.SOLDIER);
        column.setPos(first.position().add(0,0,-2));
        t.assertTrue(world.addFreshEntity(column),"front soldier");
        try { t.assertTrue(!first.gaze(a) && column.gaze(a),"two targets in a file"); }
        finally { column.discard(); }
        t.assertTrue(!EndLegion.outer(new BlockPos(100,78,50)) && EndLegion.outer(new BlockPos(1100,70,0)),"patrol region");
        int roads=0;
        for(int i=0;i<512;i++) {
            var site=new BlockPos(2048+i*64,68,16);
            boolean road=EndLegion.road(149,site);
            if (road) roads++;
            t.assertTrue(road==EndLegion.road(149,site.offset(3,4,5)),"pair split");
        }
        t.assertTrue(roads>24 && roads<128,"patrol density "+roads);
        t.succeed();
    }

    @GameTest(template="den_site",batch="legion_blade")
    public static void pointBlankGuardAndRecovery(GameTestHelper t) {
        var king=unit(t,Kind.MONARCH);
        var world=t.getLevel();
        var a=t.makeMockPlayer(GameType.SURVIVAL);
        var b=t.makeMockPlayer(GameType.SURVIVAL);
        var origin=king.position();
        a.setPos(origin.add(0,0,.5));
        b.setPos(origin.add(0,0,-.5));
        king.pose(Move.RECOVER,12);
        float before=king.getHealth();
        for (var p:new Player[]{a,b}) {
            var arrow=new Arrow(world,p,new ItemStack(Items.ARROW),null);
            var trident=EntityType.TRIDENT.create(world);
            trident.setOwner(p);
            for (var hit:java.util.List.of(world.damageSources().arrow(arrow,p),
                    world.damageSources().trident(trident,p),world.damageSources().thrown(arrow,p)))
                t.assertTrue(!king.hurt(hit,1000) && king.getHealth()==before && !trident.isRemoved(),"ranged leak");
        }
        king.pose(Move.GUARD,1);
        king.sword.lock(king,a);
        t.assertTrue(king.hurt(world.damageSources().playerAttack(b),6),"guard covered rear");
        king.invulnerableTime=0;
        t.assertTrue(!king.hurt(world.damageSources().playerAttack(a),6) && king.move()==Move.RIPOSTE,"no counter");
        king.pose(Move.RECOVER,2);
        king.invulnerableTime=0;
        a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(Items.TRIDENT));
        t.assertTrue(king.hurt(world.damageSources().playerAttack(a),6),"melee trident blocked");
        t.succeed();
    }

    @GameTest(template="den_site",batch="legion_floor")
    public static void flankUsesSafeSurfaceAndHasRecovery(GameTestHelper t) {
        var king=unit(t,Kind.MONARCH);
        var a=t.makeMockPlayer(GameType.SURVIVAL);
        var origin=king.position();
        var dest=origin.add(3,0,0);
        t.assertTrue(!king.sword.land(king,dest),"void accepted");
        t.setBlock(CENTER.offset(3,-1,0),Blocks.END_STONE);
        t.setBlock(CENTER.offset(3,1,0),Blocks.OBSIDIAN);
        t.assertTrue(!king.sword.land(king,dest),"wall accepted");
        t.setBlock(CENTER.offset(3,1,0),Blocks.AIR);
        t.assertTrue(king.sword.land(king,dest) && king.position().distanceToSqr(dest)<.1,"safe surface missed");
        a.setPos(origin.add(0,0,6));
        king.sword.sequence=2;
        king.sword.step(king,a);
        for(int i=0;i<45;i++) {
            t.assertTrue(king.move()==Move.FLANK,"burst cut short "+i);
            king.sword.step(king,a);
        }
        t.assertTrue(king.move()==Move.RECOVER,"no opening");
        for(int i=0;i<24;i++) king.sword.step(king,a);
        king.sword.step(king,a);
        t.assertTrue(king.move()==Move.CUT && t.getLevel().getBlockState(t.absolutePos(CENTER.offset(3,-1,0)))
                .is(Blocks.END_STONE),"line cut or terrain");
        t.succeed();
    }

    @GameTest(template="empty",batch="legion_reward")
    public static void rangedDeniedAndRepeatEndSeals(GameTestHelper t) {
        var server=t.getLevel().getServer();
        var level=server.getLevel(Level.END);
        var pos=new BlockPos(1608,190,1608);
        var chunk=new net.minecraft.world.level.ChunkPos(pos);
        t.startSequence().thenWaitUntil(()->{
            level.getChunkSource().addRegionTicket(net.minecraft.server.level.TicketType.POST_TELEPORT,chunk,0,-1);
            level.getChunkAt(pos);
            t.assertTrue(level.areEntitiesLoaded(chunk.toLong()),"wait for distant End item index");
        }).thenExecute(()->award(t,level,pos)).thenSucceed();
    }

    private static void award(GameTestHelper t,net.minecraft.server.level.ServerLevel level,BlockPos pos) {
        var server=level.getServer();
        var region=new AABB(pos).inflate(10,300,10);
        var old=Set.copyOf(level.getEntitiesOfClass(ItemEntity.class,region));
        var rule=level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
        boolean previous=rule.get();
        var profile=new GameProfile(UUID.randomUUID(),"EndVisitor");
        var cookie=new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
        var conn=new Connection(PacketFlow.SERVERBOUND);
        var channel=new EmbeddedChannel(conn);
        NetworkRegistry.configureMockConnection(conn);
        var hunter=new ServerPlayer(server,server.overworld(),profile,cookie.clientInformation());
        server.getPlayerList().placeNewPlayer(conn,hunter,cookie);
        try(var ledger=new DelveBattlePressure(level)) {
            hunter.setGameMode(GameType.SURVIVAL);
            hunter.teleportTo(level,pos.getX()+.5,pos.getY(),pos.getZ()+1.5,0,0);
            hunter.hasChangedDimension();
            rule.set(true,server);
            for(int i=0;i<3;i++) {
                var king=EndLegion.create(level,pos,"end_monarch");
                t.assertTrue(level.addFreshEntity(king) && BossIdentities.of(king).apex(),"king spawn");
                var shot=new Arrow(level,hunter,new ItemStack(Items.ARROW),null);
                t.assertTrue(!king.hurt(level.damageSources().arrow(shot,hunter),10000),"arrow credited");
                king.hurt(i==0?level.damageSources().fall():level.damageSources().playerAttack(hunter),10000);
                var drops=level.getEntitiesOfClass(ItemEntity.class,region,e->!old.contains(e));
                long seals=drops.stream().filter(e->e.getItem().is(SoulSeals.forDimension(Level.END))).count();
                long shards=drops.stream().filter(e->e.getItem().is(LegionRelics.SHARD.get())).count();
                t.assertTrue(king.isDeadOrDying() && seals==(i==0?0:1) && shards==seals,
                        "credit "+i+" seals="+seals+" shards="+shards);
                drops.forEach(ItemEntity::discard);
                king.discard();
            }
        } finally {
            rule.set(previous,server);
            hunter.disconnect();
            hunter.serverLevel().getServer().getPlayerList().remove(hunter);
            channel.finishAndReleaseAll();
        }
    }
}
