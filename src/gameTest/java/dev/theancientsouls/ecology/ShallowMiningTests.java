package dev.theancientsouls.ecology;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.trauma.CareSession;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import dev.theancientsouls.TheAncientSouls;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ShallowMiningTests {
    private static final class Miner extends ServerPlayer {
        int warnings;
        String lastWarning="";
        Miner(ServerLevel level,GameProfile profile) {
            super(level.getServer(),level,profile,CommonListenerCookie.createInitial(profile,false).clientInformation());
        }
        @Override public void displayClientMessage(Component line,boolean overlay) {
            if (overlay && line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr
                    && tr.getKey().startsWith("mining."+TheAncientSouls.MOD_ID+".")) {
                warnings++;
                lastWarning=tr.getKey();
            }
        }
    }

    private static Miner miner(ServerLevel level,BlockPos seam) {
        var uuid=UUID.randomUUID();
        var profile=new GameProfile(uuid,"Miner"+uuid.toString().substring(0,8));
        var p=new Miner(level,profile);
        var connection=new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection,p,CommonListenerCookie.createInitial(profile,false));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(seam.east(3).getBottomCenter());
        return p;
    }

    private static BlockPos chamber(GameTestHelper test) {
        var pos=test.absolutePos(new BlockPos(12,6,12));
        var level=test.getLevel();
        // Keep the retreat endpoint dark too, so light cannot mask a missed distance reset.
        var exit=pos.east(9).south(9);
        for (var b:BlockPos.betweenClosed(exit.offset(-1,-1,-1),exit.offset(1,2,1)))
            if (!b.equals(exit) && !b.equals(exit.above())) level.setBlock(b,Blocks.STONE.defaultBlockState(),2);
        for (var b:BlockPos.betweenClosed(pos.offset(-5,-1,-5),pos.offset(5,6,5))) {
            if (b.getY()==pos.getY()-1 || b.getY()==pos.getY()+6 ||
                    Math.abs(b.getX()-pos.getX())==5 || Math.abs(b.getZ()-pos.getZ())==5)
                level.setBlock(b,Blocks.STONE.defaultBlockState(),2);
        }
        return pos;
    }

    private static void mine(Miner p,BlockPos at,boolean enabled) {
        var level=p.serverLevel();
        var rule=level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        boolean before=rule.get();
        try {
            rule.set(enabled,level.getServer());
            level.setBlock(at,Blocks.COAL_ORE.defaultBlockState(),2);
            var ore=level.getBlockState(at);
            level.setBlock(at,Blocks.AIR.defaultBlockState(),2);
            Ecology.harvested(new BlockDropsEvent(level,at,ore,null,new ArrayList<>(),p,new ItemStack(Items.STONE_PICKAXE)));
        } finally {
            rule.set(before,level.getServer());
        }
    }

    private static int nearby(Miner p,BlockPos pos) {
        return p.serverLevel().getEntitiesOfClass(Mob.class,new AABB(pos).inflate(4),
                m->m.isAlive() && (m instanceof Veinborer || m instanceof RockBeast)).size();
    }

    @GameTest(template="site",batch="shallow_mine",timeoutTicks=110)
    public static void shallowMiningWarnsBeforeBoundedEncounter(GameTestHelper test) {
        var level=test.getLevel();
        var pos=chamber(test);
        var p=miner(level,pos);
        var peer=miner(level,pos);
        test.runAfterDelay(10,()->{
            test.assertTrue(ShallowMining.shallow(level,pos),"shallow roof");
            mine(p,pos,true);
            mine(p,pos.north(),true);
            test.assertTrue(p.warnings==1 && nearby(p,pos)==0,"one alert per chain");
        });
        test.runAfterDelay(18,()->{
            mine(p,pos.north(),true);
            test.assertTrue(p.warnings==2 && nearby(p,pos)==0,"second warning");
        });
        test.runAfterDelay(22,()->{
            mine(p,pos.west(),true);
            test.assertTrue(nearby(p,pos)==0,"grace window");
        });
        test.runAfterDelay(58,()->{
            mine(p,pos.south(),true);
            int n=nearby(p,pos);
            test.assertTrue(n>0 && n<=2,"expected one rock beast or at most two borers, got "+n);
            test.assertTrue(level.getBlockState(pos.below()).is(Blocks.STONE) &&
                    level.getBlockState(pos.above(6)).is(Blocks.STONE),"damaged tunnel");
            mine(peer,pos.east(),true);
            test.assertTrue(peer.warnings==0 && nearby(peer,pos)==n,"shared seam cooldown");
        });
        test.runAfterDelay(60,()->{
            mine(p,pos,true);
            CareSession.leave(p);
            CareSession.leave(peer);
            test.assertTrue(p.warnings==2,"personal cooldown");
            test.succeed();
        });
    }

    @GameTest(template="site",batch="shallow_quiet",timeoutTicks=310)
    public static void shallowMiningLightSneakAndRetreat(GameTestHelper test) {
        var level=test.getLevel();
        var pos=chamber(test);
        var p=miner(level,pos);
        test.runAfterDelay(10,()->{
            mine(p,pos,false);
            test.assertTrue(p.warnings==0,"mob spawning disabled");
            mine(p,pos,true);
            test.assertTrue(p.warnings==1,"first dark ore");
        });
        test.runAfterDelay(14,()->{
            p.setShiftKeyDown(true);
            mine(p,pos.west(),true);
            test.assertTrue(p.warnings==1,"sneaking");
            p.setShiftKeyDown(false);
        });
        test.runAfterDelay(20,()->{
            mine(p,pos.north(),true);
            test.assertTrue(p.warnings==1,"repeating a first alert during its cooldown");
            p.setShiftKeyDown(true);
        });
        test.runAfterDelay(24,()->{
            mine(p,pos.west(),true);
            p.setShiftKeyDown(false);
        });
        // An interrupted seam resets danger immediately but is not allowed to spam its warning.
        test.runAfterDelay(92,()->{
            mine(p,pos.north(),true);
            test.assertTrue(p.warnings==2 && p.lastWarning.endsWith(".warning"),"resume from quiet");
            level.setBlock(pos.above(),Blocks.GLOWSTONE.defaultBlockState(),2);
        });
        test.runAfterDelay(106,()->{
            mine(p,pos.south(),true);
            test.assertTrue(p.warnings==2 && nearby(p,pos)==0,"lighting");
            level.setBlock(pos.above(),Blocks.AIR.defaultBlockState(),2);
        });
        test.runAfterDelay(174,()->{
            mine(p,pos,true);
            test.assertTrue(p.warnings==3 && p.lastWarning.endsWith(".warning"),"light cleared the earlier warning");
            var rule=level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
            boolean before=rule.get();
            int age=p.tickCount;
            try {
                rule.set(true,level.getServer());
                var exit=pos.east(9).south(9);
                test.assertTrue(ShallowMining.dark(level,exit),"retreat fixture must stay dark");
                p.setPos(exit.getBottomCenter());
                // The live sampler runs every ten player ticks. EmbeddedChannel does not
                // provide a normal connection tick. Exercise a full sampling interval.
                for (int i=1;i<=10;i++) {
                    p.tickCount=age+i;
                    ShallowMining.tick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p));
                }
            } finally {
                p.tickCount=age;
                p.setPos(pos.east(3).getBottomCenter());
                rule.set(before,level.getServer());
            }
        });
        test.runAfterDelay(256,()->{
            mine(p,pos.north(),true);
            mine(p,pos.south(),true);
            int count=nearby(p,pos);
            CareSession.leave(p);
            test.assertTrue(p.warnings==4 && p.lastWarning.endsWith(".warning") && count==0,
                    "reset after retreat: warnings="+p.warnings+", last="+p.lastWarning+", encounters="+count);
            test.succeed();
        });
    }
}
