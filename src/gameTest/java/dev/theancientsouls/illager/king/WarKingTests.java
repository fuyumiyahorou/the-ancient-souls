package dev.theancientsouls.illager.king;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.illager.king.WarKing.Move;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WarKingTests {
    private static final String BATCH="war_king";

    private static Player target(GameTestHelper t,WarKing king,double offset) {
        var player=t.makeMockPlayer(GameType.SURVIVAL);
        player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        player.setHealth(100);
        player.setPos(king.position().add(offset,0,3));
        return player;
    }

    private static WarKing king(GameTestHelper t) {
        var home=t.absolutePos(new BlockPos(8,4,5));
        var king=(WarKing)WarKing.create(t.getLevel());
        t.assertTrue(!king.isAddedToLevel() && king.isPersistenceRequired(),"factory inserted or transient");
        WarKing.bind(king,home);
        king.setPos(home.getBottomCenter());
        king.setOnGround(true);
        return king;
    }

    @GameTest(template="site",batch=BATCH)
    public static void warKingCleaveAndReset(GameTestHelper t) {
        var king=king(t);
        var identity=BossIdentities.of(king);
        t.assertTrue(identity!=null && identity.id().equals("war_king") && identity.apex() && identity.weight()==5
                && identity.dimension()==Level.OVERWORLD && Affinity.ILLAGER.matches(king),"identity");
        var front=target(t,king,0);
        var side=target(t,king,.5);
        var party=List.of(front,side);
        t.assertTrue(!king.canAttack(target(t,king,16)) && king.canAttack(front),"palace limits");
        king.setTarget(front);
        king.battle.tick(king);
        t.assertTrue(king.move()==Move.CLEAVE && king.phase()==1,"expected heavy swing");
        king.battle.begin(king,front,Move.CLEAVE,party);
        side.setPos(king.position().add(2,0,3));
        for (int i=1;i<Move.CLEAVE.windup;i++) king.battle.advance(king,party);
        t.assertTrue(front.getHealth()==100,"early hit");
        king.battle.advance(king,party);
        t.assertTrue(front.getHealth()<100 && side.getHealth()==100,"heading followed dodging player");
        float after=front.getHealth();
        for (int i=0;i<19;i++) king.battle.advance(king,party);
        t.assertTrue(king.move()==Move.CLEAVE && front.getHealth()==after,"missing recovery or repeated strike");
        king.setHealth(king.getMaxHealth()*.6f);
        king.setTarget(null);
        for (int i=0;i<120;i++) king.battle.tick(king);
        var saved=king.saveWithoutId(new CompoundTag());
        var copy=(WarKing)WarKing.create(t.getLevel());
        copy.load(saved);
        t.assertTrue(copy.home().equals(king.home()) && copy.phase()==2 && copy.move()==Move.IDLE,"loaded state");
        for (int i=0;i<139;i++) copy.battle.tick(copy);
        t.assertTrue(copy.phase()==2,"premature reset");
        copy.battle.tick(copy);
        t.assertTrue(copy.getHealth()>copy.getMaxHealth()*.6f && copy.getHealth()<copy.getMaxHealth()*.63f,
                "withdrawal should start a small heal");
        for (int i=0;i<430;i++) copy.battle.tick(copy);
        t.assertTrue(copy.phase()==1 && copy.getHealth()==copy.getMaxHealth(),"withdrawal did not reset");
        var safe=copy.home().east(3);
        t.getLevel().setBlock(safe.below(),Blocks.STONE.defaultBlockState(),3);
        t.getLevel().setBlock(copy.home().below(),Blocks.AIR.defaultBlockState(),3);
        copy.setPos(copy.home().west(6).getBottomCenter());
        copy.tickCount=20;
        copy.battle.tick(copy);
        t.assertTrue(copy.blockPosition().equals(safe),"returned to a mined throne");
        t.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void warKingFakesVexAndFangLine(GameTestHelper t) {
        var king=king(t);
        var level=t.getLevel();
        var party=List.of(target(t,king,0));
        var box=new AABB(king.home()).inflate(6);
        var wall=king.home().south(5);
        level.setBlock(wall,Blocks.OAK_PLANKS.defaultBlockState(),3);
        for (int i=0;i<8;i++) level.setBlock(king.home().south(i).below(),Blocks.STONE.defaultBlockState(),3);
        king.setHealth(king.getMaxHealth()*.65f);
        king.setTarget(party.getFirst());
        king.battle.tick(king);
        t.assertTrue(king.phase()==2 && king.move()==Move.SUMMON,"no summon");
        for (int i=0;i<Move.SUMMON.windup;i++) king.battle.advance(king,party);
        var summons=level.getEntitiesOfClass(Vex.class,box);
        t.assertTrue(summons.size()==2 && summons.stream().allMatch(v->v.getOwner()==king
                && Affinity.ILLAGER.matches(v) && BossIdentities.of(v)==null),"vex allegiance");
        king.setHealth(king.getMaxHealth()*.4f);
        for (int i=0;i<29;i++) king.battle.tick(king);
        t.assertTrue(king.phase()==3 && king.move()==Move.FEINT,"late phase missing");
        var images=level.getEntitiesOfClass(KingMirage.class,box);
        t.assertTrue(images.size()==2,"no physical decoys");
        int drops=level.getEntitiesOfClass(ItemEntity.class,box).size();
        for (var image:images) {
            t.assertTrue(image.hurt(level.damageSources().playerAttack(party.getFirst()),1) && image.isRemoved(),
                    "decoy not dispelled");
        }
        t.assertTrue(level.getEntitiesOfClass(ItemEntity.class,box).size()==drops,"decoy dropped loot");
        for (int i=1;i<Move.FEINT.windup;i++) king.battle.advance(king,party);
        t.assertTrue(level.getEntitiesOfClass(EvokerFangs.class,box).isEmpty(),"decoys cast real fangs");
        king.battle.advance(king,party);
        var fangs=level.getEntitiesOfClass(EvokerFangs.class,box);
        t.assertTrue(fangs.size()==3 && fangs.stream().allMatch(f->f.getOwner()==king
                && f.blockPosition().getZ()<wall.getZ()) && level.getBlockState(wall).is(Blocks.OAK_PLANKS),
                "fang line crossed wall or wrong owner "+fangs.size());
        king.battle.cancel(king);
        t.assertTrue(summons.stream().allMatch(Vex::isRemoved) && fangs.stream().allMatch(EvokerFangs::isRemoved),
                "summons outlive encounter");
        t.succeed();
    }
}
