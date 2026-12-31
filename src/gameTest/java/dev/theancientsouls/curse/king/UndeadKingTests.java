package dev.theancientsouls.curse.king;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.curse.king.UndeadKing.Move;
import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.realms.RealmRunes;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class UndeadKingTests {
    private static final String BATCH="undead_king";

    private static UndeadKing king(GameTestHelper t) {
        var king=(UndeadKing)UndeadKing.create(t.getLevel());
        var center=t.absolutePos(new BlockPos(8,5,6));
        UndeadKing.bind(king,center);
        king.setPos(center.getBottomCenter());
        king.setOnGround(true);
        return king;
    }

    private static Player victim(GameTestHelper t,UndeadKing king,double x,double z) {
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        p.setHealth(100);
        p.setPos(king.position().add(x,0,z));
        return p;
    }

    @GameTest(template="site",batch=BATCH)
    public static void cryptBeamBreaksOnCover(GameTestHelper t) {
        var level=t.getLevel();
        var king=king(t);
        king.setHealth(190);
        var player=victim(t,king,0,6);
        PlayerState.setSouls(player,437);
        king.setTarget(player);
        king.battle.tick(king);
        t.assertTrue(king.move()==Move.DRAIN,"expected drain opener");
        for (int i=0;i<20;i++) king.battle.advance(king,player,List.of(player));
        t.assertTrue(player.getHealth()<100 && king.getHealth()>190 && king.getHealth()<=192,"no limited drain");
        float health=player.getHealth();
        var post=king.home().south(3);
        for (int i=0;i<4;i++) level.setBlock(post.above(i),Blocks.STONE.defaultBlockState(),3);
        king.battle.advance(king,player,List.of(player));
        t.assertTrue(king.move()==Move.IDLE,"pillar did not break beam");
        for (int i=0;i<18;i++) king.battle.tick(king);
        t.assertTrue(health==player.getHealth() && PlayerState.souls(player)==437,"soul cost or residual drain");
        for (int i=0;i<4;i++) t.assertTrue(level.getBlockState(post.above(i)).is(Blocks.STONE),"pillar altered");
        t.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void cryptWaveGapAndTeleport(GameTestHelper t) {
        var king=king(t);
        var level=t.getLevel();
        var target=victim(t,king,0,2);
        var flank=king.home().south(2);
        for (int side:new int[]{-7,7}) level.setBlock(flank.offset(side,-1,0),Blocks.STONE.defaultBlockState(),3);
        king.battle.begin(king,target,Move.WAVE);
        t.assertTrue(Math.abs(king.getX()-target.getX())==7 && king.getZ()==target.getZ(),"no flank teleport");
        king.setPos(king.home().getBottomCenter());
        level.setBlock(flank.offset(-7,-1,0),Blocks.AIR.defaultBlockState(),3);
        level.setBlock(flank.offset(7,-1,0),Blocks.AIR.defaultBlockState(),3);
        king.battle.begin(king,target,Move.WAVE);
        t.assertTrue(king.blockPosition().equals(king.home()),"blink over empty floor");
        var gap=victim(t,king,3,3);
        var hit=victim(t,king,-3,3);
        var players=List.of(gap,hit);
        for (int i=0;i<22;i++) king.battle.advance(king,target,players);
        t.assertTrue(hit.getHealth()==100 && gap.getHealth()==100,"wave hit before reaching players");
        for (int i=0;i<26;i++) king.battle.advance(king,target,players);
        t.assertTrue(hit.getHealth()<100 && gap.getHealth()==100 && !gap.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),
                "missing gap or damage");
        var slow=hit.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        t.assertTrue(slow!=null && slow.getDuration()==50 && !slow.isInfiniteDuration(),"permanent curse");
        for (int i=0;i<51;i++) hit.tick();
        t.assertTrue(!hit.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"curse survived expiry");
        t.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void cryptArmyWithdrawAndRetry(GameTestHelper t) {
        var king=king(t);
        var player=victim(t,king,0,4);
        for (int side:new int[]{-3,3}) t.getLevel().setBlock(king.home().offset(side,-1,0),Blocks.STONE.defaultBlockState(),3);
        king.setHealth(king.getMaxHealth()*.4f);
        king.setTarget(player);
        king.battle.tick(king);
        t.assertTrue(king.phase()==3 && king.move()==Move.SUMMON,"missing late spell");
        for (int i=0;i<24;i++) king.battle.tick(king);
        var guards=t.getLevel().getEntitiesOfClass(Skeleton.class,new AABB(king.home()).inflate(4));
        t.assertTrue(guards.size()==2 && guards.stream().allMatch(g->g.getTarget()==player && king.isAlliedTo(g)
                && BossIdentities.of(g)==null),"wrong guard count or allegiance");
        king.setTarget(null);
        for (int i=0;i<259;i++) king.battle.tick(king);
        t.assertTrue(king.phase()==3,"early reset");
        var copy=(UndeadKing)UndeadKing.create(t.getLevel());
        copy.load(king.saveWithoutId(new CompoundTag()));
        copy.battle.tick(copy);
        king.battle.tick(king);
        t.assertTrue(copy.getHealth()>copy.getMaxHealth()*.4f && copy.getHealth()<copy.getMaxHealth()*.43f
                && king.getHealth()==copy.getHealth(),"rest clock lost or full reset on reload");
        for (int i=0;i<640;i++) {
            copy.battle.tick(copy);
            king.battle.tick(king);
        }
        t.assertTrue(guards.stream().allMatch(Skeleton::isRemoved) && copy.getHealth()==copy.getMaxHealth()
                && copy.home().equals(king.home()) && copy.phase()==1,"stale guards or failed retry");
        copy.setTarget(player);
        copy.battle.tick(copy);
        t.assertTrue(copy.move()==Move.DRAIN,"second challenge unavailable");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void cryptRewardsAndSiphon(GameTestHelper t) {
        var level=t.getLevel();
        var king=(UndeadKing)UndeadKing.create(level.getServer().getLevel(Level.NETHER));
        var id=BossIdentities.of(king);
        t.assertTrue(id!=null && id.id().equals("undead_king") && id.apex() && id.weight()==5
                && id.dimension()==Level.NETHER && Affinity.CURSE.matches(king),"royal tomb identity");
        var p=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"CryptBlade"));
        p.setGameMode(GameType.SURVIVAL);
        var key=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(KingRelics.SIPHON);
        t.assertTrue(RuneTiers.tier(key).equals(RuneTiers.PINNACLE) && !RealmRunes.candidate(p,key),"unearned rune");
        int books=0;
        king.getRandom().setSeed(3942);
        for (int i=0;i<32;i++) {
            var drops=new ArrayList<ItemEntity>();
            king.captureDrops(drops);
            KingRelics.reward(king,0);
            king.captureDrops(null);
            var first=drops.getFirst().getItem();
            t.assertTrue(first.is(KingRelics.INGOT.get()) && first.getCount()>=7 && first.getCount()<=9,"missing ingot");
            if (drops.size()>1) {
                var book=drops.getLast().getItem();
                t.assertTrue(drops.size()==2 && book.is(Items.ENCHANTED_BOOK),"unknown drop");
                RealmRunes.observe(p,book);
                books++;
            }
        }
        t.assertTrue(books>0 && books<32 && RealmRunes.candidate(p,key),"missing learned rune");
        var weapon=Equipment.create("sword","iron");
        weapon.enchant(key,1);
        var enemy=EntityType.HUSK.create(level);
        KingRelics.strike(p,EntityType.COW.create(level),weapon);
        t.assertTrue(!p.hasEffect(MobEffects.ABSORPTION),"passive animal granted shields");
        KingRelics.strike(p,enemy,weapon);
        var effect=p.getEffect(MobEffects.ABSORPTION);
        t.assertTrue(effect!=null && effect.getDuration()==80 && p.getAbsorptionAmount()==4,"missing shield");
        p.removeEffect(MobEffects.ABSORPTION);
        KingRelics.strike(p,enemy,weapon.copy());
        t.assertTrue(!p.hasEffect(MobEffects.ABSORPTION),"swap bypassed cooldown");
        t.succeed();
    }
}
