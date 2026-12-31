package dev.theancientsouls.golden;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.golden.GoldenSovereign.Move;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class GoldenSovereignTests {
    private static final String BATCH="golden_sovereign";

    private static ItemStack assemble(String core) {
        return Equipment.assemble(Fittings.core(core),new ItemStack(Items.STICK),new ItemStack(Items.STRING));
    }

    private static final class Arena {
        final GameTestHelper test;
        final GoldenSovereign boss;
        final SovereignCombat combat=new SovereignCombat();
        final BlockPos home;
        Arena(GameTestHelper test) {
            this.test=test;
            home=test.absolutePos(new BlockPos(8,4,8));
            boss=(GoldenSovereign)GoldenSovereign.create(test.getLevel());
            boss.setPos(home.getBottomCenter());
            boss.setOnGround(true);
        }
        Player player(double x,double z) {
            var p=test.makeMockPlayer(GameType.SURVIVAL);
            p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            p.setHealth(100);
            p.setPos(home.getBottomCenter().add(x,0,z));
            return p;
        }
        void advance(int ticks,Player... players) {
            var nearby=List.of(players);
            for (int i=0;i<ticks;i++) combat.advance(boss,nearby);
        }
        float damage(Player p,float amount) {
            boss.invulnerableTime=0;
            float before=boss.getHealth();
            test.assertTrue(boss.hurt(p.damageSources().playerAttack(p),amount),"valid player attack refused");
            return before-boss.getHealth();
        }
    }

    @GameTest(template="site",batch=BATCH)
    public static void sovereignFixedArmorAndIdentity(GameTestHelper test) {
        var level=test.getLevel();
        var courtLevel=level.getServer().getLevel(Level.NETHER);
        var nether=GoldenSovereign.create(courtLevel);
        var kind=BossIdentities.of(nether);
        test.assertTrue(kind!=null && kind.apex() && kind.weight()==5 && kind.dimension()==Level.NETHER
                && kind.id().equals(GoldenSovereign.ID) && Affinity.GOLD.matches(nether)
                && nether.isPersistenceRequired() && !nether.isAddedToLevel(),"court identity or factory");
        for (var slot:EquipmentSlot.values())
            test.assertTrue(nether.getItemBySlot(slot).isEmpty(),"wearable loot on the model");
        var a=new Arena(test);
        var p=a.player(0,2);
        p.setItemSlot(EquipmentSlot.HEAD,assemble("golden_helmet"));
        test.assertTrue(a.boss.canAttack(p) && !a.boss.canAttack(test.makeMockPlayer(GameType.CREATIVE)),
                "gold bypassed royal hostility or creative targeted");
        var blaze=EntityType.BLAZE.create(courtLevel);
        test.assertTrue(!nether.canAttack(blaze) && !nether.hurt(courtLevel.damageSources().mobAttack(blaze),1000),
                "army skirmish threatened a sovereign");
        var mace=assemble("mace");
        p.setItemInHand(InteractionHand.MAIN_HAND,mace);
        // An unrelated creature can still hit. This also applies the world health modifier to the
        // unadded factory instance before we measure any player damage.
        var zombie=EntityType.ZOMBIE.create(level);
        test.assertTrue(a.boss.hurt(level.damageSources().mobAttack(zombie),2),"unrelated creature blocked");
        // The skill floor preserves a quarter of both samples. At 2.5 and 5 incoming damage the
        // effective armor is still at the vanilla 20-point cap. Keep this case as a control.
        test.assertTrue(Equipment.deficit(p,mace)==10,"expected an untrained wielder");
        float novice=a.damage(p,10), noviceHeavy=a.damage(p,20);
        test.assertTrue(Math.abs(novice-.5)<.001 && Math.abs(noviceHeavy-1)<.001,
                "skill deficit control "+novice+"/"+noviceHeavy);
        PlayerState.setSkill(p,"attack",Equipment.requirement(mace,"attack"));
        test.assertTrue(Equipment.deficit(p,mace)==0,"mace skill penalty still active");
        float normal=a.damage(p,10);
        float heavy=a.damage(p,20);
        mace.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.BREACH),4);
        float piercing=a.damage(p,10);
        // 22 armor, 12 toughness: divisor 5. The two hits see 20 and 18 effective armor.
        // Breach IV removes 60 percentage points from the ordinary hit's 80% reduction.
        test.assertTrue(Math.abs(normal-2)<.001 && Math.abs(heavy-5.6f)<.001 && Math.abs(piercing-8)<.001,
                "armor response normal="+normal+" piercing="+piercing+" heavy="+heavy);
        p.setItemInHand(InteractionHand.MAIN_HAND,assemble("mace"));
        for (int i=0;i<8;i++)
            test.assertTrue(Math.abs(a.damage(p,10)-normal)<.001,"armor weakened after hit "+i);
        var restored=GoldenSovereign.create(level);
        restored.load(a.boss.saveWithoutId(new CompoundTag()));
        test.assertTrue(restored.getArmorValue()==22 && restored.getAttributeValue(Attributes.ARMOR_TOUGHNESS)==12
                && Math.abs(restored.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE)-.9)<.001,"armor drift after reload");
        test.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void sovereignLockedChargeAndMissedCleave(GameTestHelper test) {
        var a=new Arena(test);
        var p=a.player(0,6);
        var floor=a.home.south().below();
        test.getLevel().setBlock(floor,Blocks.GOLD_BLOCK.defaultBlockState(),2);
        a.combat.begin(a.boss,p,Move.CHARGE,List.of(p));
        p.setPos(a.home.east(3).getBottomCenter());
        a.advance(Move.CHARGE.windup,p);
        test.assertTrue(a.boss.getDeltaMovement().z>.7 && Math.abs(a.boss.getDeltaMovement().x)<.001,
                "charge followed a sidestep");
        a.boss.horizontalCollision=true;
        a.advance(1,p);
        test.assertTrue(a.boss.getDeltaMovement().horizontalDistanceSqr()==0 && p.getHealth()==100
                && test.getLevel().getBlockState(floor).is(Blocks.GOLD_BLOCK),"charge crossed wall or broke floor");
        var late=a.player(2,0);
        a.combat.begin(a.boss,p,Move.CLEAVE,List.of(p));
        p.setPos(a.home.south(2).getBottomCenter());
        a.advance(Move.CLEAVE.windup+30,p,late);
        test.assertTrue(a.boss.move()==Move.CLEAVE && p.getHealth()==100 && late.getHealth()==100,
                "short miss recovery, sideways hit or late arrival struck");
        a.advance(6,p,late);
        test.assertTrue(a.boss.move()==Move.IDLE,"recovery never ended");
        test.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void sovereignStompGrabAndCover(GameTestHelper test) {
        var a=new Arena(test);
        var p=a.player(0,3);
        var jumper=a.player(-3,0);
        var sheltered=a.player(3,0);
        var group=List.of(p,jumper,sheltered);
        a.combat.begin(a.boss,p,Move.STOMP,group);
        jumper.setPos(jumper.position().add(0,1,0));
        var wall=a.home.east();
        for (int y=0;y<4;y++) test.getLevel().setBlock(wall.above(y),Blocks.BLACKSTONE.defaultBlockState(),2);
        a.advance(Move.STOMP.windup-1,p,jumper,sheltered);
        test.assertTrue(p.getHealth()==100,"early stomp");
        a.advance(1,p,jumper,sheltered);
        test.assertTrue(p.getHealth()<100 && jumper.getHealth()==100 && sheltered.getHealth()==100
                && test.getLevel().getBlockState(wall.above()).is(Blocks.BLACKSTONE),"stomp bypassed cover or jump");
        p.invulnerableTime=0;
        var before=p.position();
        a.combat.begin(a.boss,p,Move.GRAB,group);
        a.advance(Move.GRAB.windup,p,jumper,sheltered);
        test.assertTrue(p.getDeltaMovement().z<-.4 && p.position().equals(before) && !p.isPassenger()
                && jumper.getHealth()==100 && sheltered.getHealth()==100,"grab pulled through wall or teleported");
        var copy=(GoldenSovereign)GoldenSovereign.create(test.getLevel());
        copy.load(a.boss.saveWithoutId(new CompoundTag()));
        test.assertTrue(copy.move()==Move.IDLE,"stale attack on reload");
        test.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void sovereignCleaveDisablesOnlyTheRaisedShield(GameTestHelper test) {
        var a=new Arena(test);
        var guard=a.player(0,2);
        guard.setYRot(180);
        guard.setYHeadRot(180);
        var shield=assemble("shield");
        guard.setItemInHand(InteractionHand.OFF_HAND,shield);
        guard.startUsingItem(InteractionHand.OFF_HAND);
        for (int i=0;i<7;i++) guard.tick();
        guard.setPos(a.home.south(2).getBottomCenter());
        guard.setYRot(180);
        guard.setYHeadRot(180);
        test.assertTrue(guard.isDamageSourceBlocked(a.boss.damageSources().mobAttack(a.boss)),
                "shield not raised "+guard.getUseItem()+" ticks="+guard.getTicksUsingItem());
        a.combat.begin(a.boss,guard,Move.CLEAVE,List.of(guard));
        a.advance(Move.CLEAVE.windup,guard);
        test.assertTrue(guard.getHealth()==100 && !guard.isBlocking() && guard.getCooldowns().isOnCooldown(shield.getItem())
                && a.boss.getArmorValue()==22,"failed to disable shield after a blocked blow");
        test.succeed();
    }
}
