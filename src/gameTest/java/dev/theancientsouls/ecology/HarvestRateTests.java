package dev.theancientsouls.ecology;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Independent harvest callbacks on a cleared floor, with a second same-tick harvest as control. */
@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class HarvestRateTests {
    private static final int LANES=24, TICKS=100;
    private static final long SEED=77113L;

    @GameTest(template="site", batch="harvest_frequency", timeoutTicks=160)
    public static void independentHarvestWindows(GameTestHelper test) {
        var level=test.getLevel();
        var pos=test.absolutePos(new BlockPos(9,6,9));
        var area=new AABB(pos).inflate(4);
        var states=java.util.List.of(Blocks.IRON_ORE.defaultBlockState(),Blocks.OAK_LOG.defaultBlockState(),
                ((CropBlock)Blocks.WHEAT).getStateForAge(7));
        var species=new Ecology.Encounter[]{Ecology.Encounter.ORE,Ecology.Encounter.TREE,Ecology.Encounter.CROP};
        var denominators=new int[]{36,60,120};
        var players=new ServerPlayer[states.size()][LANES];
        var streams=new RandomSource[states.size()];
        var arrivals=new int[states.size()];
        var creatures=new int[states.size()];
        var rolls=new int[states.size()];
        for (var cell:BlockPos.betweenClosed(pos.offset(-2,-1,-2),pos.offset(2,3,2)))
            level.setBlock(cell,(cell.getY()<pos.getY()?Blocks.STONE:Blocks.AIR).defaultBlockState(),2);
        for(int k=0;k<states.size();k++) {
            streams[k]=RandomSource.create(SEED+k);
            test.assertTrue(Ecology.encounter(level,pos,states.get(k))==species[k],"wrong harvest source");
            for(int lane=0;lane<LANES;lane++) {
                int id=k*LANES+lane;
                var profile=new GameProfile(new UUID(SEED,id),"Survey"+id);
                var player=new ServerPlayer(level.getServer(),level,profile,CommonListenerCookie.createInitial(profile,false).clientInformation());
                player.setPos(pos.east(3).getBottomCenter());
                players[k][lane]=player;
            }
        }
        for(int n=0;n<TICKS;n++) {
            int tick=n;
            test.runAfterDelay(n+1,()->{
                var spawn=level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
                boolean original=spawn.get();
                try {
                    spawn.set(true,level.getServer());
                    for(int k=0;k<states.size();k++) {
                        level.setBlock(pos.below(),(k==2?Blocks.FARMLAND:k==1?Blocks.DIRT:Blocks.STONE).defaultBlockState(),2);
                        for(var player:players[k]) {
                            long seed=streams[k].nextLong();
                            var event=new BlockDropsEvent(level,pos,states.get(k),null,new ArrayList<>(),player,ItemStack.EMPTY);
                            test.assertTrue(Ecology.harvester(event)==player,"invalid harvest participant");
                            boolean rolled=RandomSource.create(seed).nextInt(denominators[k])==0;
                            if(rolled) rolls[k]++;
                            level.random.setSeed(seed);
                            Ecology.harvested(event);
                            var spawned=level.getEntitiesOfClass(Mob.class,area,m->m.getTarget()==player && m.isAlive());
                            if(!spawned.isEmpty()) {
                                test.assertTrue(rolled,"unexpected harvest RNG");
                                arrivals[k]++;
                                creatures[k]+=spawned.size();
                                spawned.forEach(Mob::discard);
                            }
                            // Replaying exactly the same winning seed must not bypass the per-tick limit.
                            level.random.setSeed(seed);
                            Ecology.harvested(event);
                            test.assertTrue(level.getEntitiesOfClass(Mob.class,area,m->m.getTarget()==player && m.isAlive()).isEmpty(),
                                    "duplicate encounter in a chain");
                        }
                    }
                } finally {
                    spawn.set(original,level.getServer());
                }
                if(tick==TICKS-1) {
                    for(int k=0;k<states.size();k++) {
                        System.out.println("TAS_HARVEST_RATE kind="+species[k]+" seed="+(SEED+k)+" attempts="+(LANES*TICKS)
                                +" rolls="+rolls[k]+" arrivals="+arrivals[k]+" entities="+creatures[k]+" repeatArrivals=0");
                        test.assertTrue(rolls[k]>0 && arrivals[k]==rolls[k],"lost encounter in open fixture "+species[k]);
                    }
                    test.succeed();
                }
            });
        }
    }
}
