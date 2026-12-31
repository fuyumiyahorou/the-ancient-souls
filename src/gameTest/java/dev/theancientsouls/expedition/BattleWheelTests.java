package dev.theancientsouls.expedition;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.combat.BattleSight;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.monster.Stray;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class BattleWheelTests {
    @GameTest(template="den_site",batch="battle_wheel",skyAccess=true)
    public static void towerCutRecoveryAndRoomBoundary(GameTestHelper t) {
        var level=t.getLevel();
        var sample=t.absolutePos(new BlockPos(16,8,16));
        var chunk=level.getChunkAt(sample);
        var original=TrialSpire.record(chunk);
        var site=new CompoundTag();
        site.putInt("Y",sample.getY());
        site.putInt("Gates",3);
        site.putInt("Stage",2);
        chunk.setData(TrialSpire.SITE.get(),site);
        var base=TrialSpire.center(chunk);
        var floor=base.above(16);
        var center=floor.getBottomCenter();
        Stray lord=null;
        try {
            level.setBlock(floor.below(),Blocks.STONE.defaultBlockState(),2);
            for (int i=0;i<3;i++) level.setBlock(floor.above(i),Blocks.AIR.defaultBlockState(),2);
            var p=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"tas-wheel"));
            p.setGameMode(GameType.SURVIVAL);
            p.setPos(center.add(0,0,3));
            SpireBattle.enter(p,chunk);
            t.assertTrue(site.hasUUID("Defender"),"no deployed guardian");
            lord=(Stray)level.getEntity(site.getUUID("Defender"));
            t.assertTrue(lord!=null && CinderWheel.current(p,lord)==null,"hint before wheel began");
            CinderWheel.tick(level,lord,base,center,2);
            t.assertTrue(new BattleSight.Cast(BattleSight.Move.CROSS,87,88).equals(CinderWheel.current(p,lord)),"opening cross");
            p.setPos(center.add(0,-5,3));
            t.assertTrue(CinderWheel.current(p,lord)==null,"boss on another floor");
            p.setPos(center.add(0,0,3));
            for (int i=1;i<52;i++) CinderWheel.tick(level,lord,base,center,2);
            t.assertTrue(lord.isNoAi() && !lord.getPersistentData().getBoolean("Ring")
                    && CinderWheel.current(p,lord).left()==36,"first warning locks the visible cross");
            lord.setHealth(lord.getMaxHealth()*.4f);
            for (int i=52;i<88;i++) CinderWheel.tick(level,lord,base,center,2);
            t.assertTrue(!lord.getPersistentData().getBoolean("Ring"),"half-health must not move announced lanes");
            t.assertTrue(new BattleSight.Cast(BattleSight.Move.RECOVER,16,16).equals(CinderWheel.current(p,lord)),"recovery");
            for (int i=0;i<17;i++) CinderWheel.tick(level,lord,base,center,2);
            t.assertTrue(new BattleSight.Cast(BattleSight.Move.DIAGONAL,87,88).equals(CinderWheel.current(p,lord)),"next cut");
            for (int i=1;i<52;i++) CinderWheel.tick(level,lord,base,center,2);
            t.assertTrue(lord.getPersistentData().getBoolean("Ring") && CinderWheel.hit(1,true,2,0)
                    && !CinderWheel.hit(1,false,2,0)
                    && !CinderWheel.hit(1,true,4,0),"second-phase warning adds the inner circle");
            site.remove("Defender");
            t.assertTrue(CinderWheel.current(p,lord)==null,"orphan defender hint");
        } finally {
            if (lord!=null) lord.discard();
            if (original==null) chunk.removeData(TrialSpire.SITE.get());
            else chunk.setData(TrialSpire.SITE.get(),original);
        }
        t.succeed();
    }
}
