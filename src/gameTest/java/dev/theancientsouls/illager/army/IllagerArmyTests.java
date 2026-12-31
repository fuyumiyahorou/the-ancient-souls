package dev.theancientsouls.illager.army;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.illager.army.IllagerArmy.Unit;
import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Illusioner;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.illager.army.IllagerArmy.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class IllagerArmyTests {
    private static final BlockPos FIELD=new BlockPos(2,1,2);
    private static Mob soldier(GameTestHelper t,Unit unit) {
        var mob=create(t.getLevel(),t.absolutePos(FIELD),unit);
        t.assertTrue(mob!=null && unit(mob)==unit && mob.isPersistenceRequired(),"create "+unit);
        return mob;
    }

    @GameTest(template="empty",batch="army_muster")
    public static void stageMusterAndSubordinateIdentity(GameTestHelper t) {
        var random=RandomSource.create(76261);
        var possible=new HashSet<Unit>();
        int late=0;
        for (int i=0;i<1000;i++) {
            t.assertTrue(choose(0,random)==Unit.CAPTAIN,"first stage");
            for (int stage=1;stage<=4;stage++) possible.add(choose(stage,random));
            var unit=choose(5,random);
            if (unit==Unit.GENERAL) late++;
            t.assertTrue(unit!=Unit.CAPTAIN && unit!=Unit.KNIGHT,"retired leader");
        }
        t.assertTrue(late>550 && late<750 && possible.size()==5,"promotion");
        var ids=new HashSet<String>();
        for (int i=0;i<5;i++) {
            var roots=raid(t.getLevel(),t.absolutePos(FIELD),i);
            var chief=roots.getFirst();
            var u=unit(chief);
            var id=BossIdentities.of(chief);
            t.assertTrue(u.ordinal()==i && roots.size()==company(u).size()+1 && roots.size()<=24
                    && !id.apex() && ids.add(id.id()) && id.id().equals(u.encounterId()),"order or identity "+i);
            var registry=BuiltInRegistries.ENTITY_TYPE.getKey(chief.getType());
            t.assertTrue(registry.getNamespace().equals(MOD_ID) && registry.getPath().equals(u.id())
                    && (u==Unit.CAPTAIN ? u.id().equals("illager_captain") && id.id().equals("raid_captain")
                    : id.id().equals(u.id())),"registry versus legacy ledger "+u);
            t.assertTrue(chief.getItemBySlot(EquipmentSlot.HEAD).has(DataComponents.BANNER_PATTERNS)
                    && !chief.getMainHandItem().isEmpty() && Equipment.isHead(ArmySpoils.part(u)),"loadout "+u);
            for (var member:roots) {
                t.assertTrue(!member.isAddedToLevel() && member.isAlive() && !member.isPassenger()
                        && Affinity.ILLAGER.matches(member) && !EventHooks.canEntityGrief(t.getLevel(),member)
                        && (!(member instanceof Raider raider) || !raider.canJoinRaid()),"deployment "+unit(member));
                if (unit(member)==Unit.RIDER) t.assertTrue(member.getFirstPassenger() instanceof Mob archer
                        && unit(archer)==Unit.BOWMAN && archer.getMainHandItem().getItem() instanceof CrossbowItem,"rider");
                if (member!=chief && unit(member).officer())
                    t.assertTrue(ids.contains(BossIdentities.of(member).id()),"subordinate gained second identity");
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="army_offices")
    public static void troopsReloadAndMagic(GameTestHelper t) {
        var level=t.getLevel();
        for (var u:Unit.values()) {
            var mob=soldier(t,u);
            mob.setHealth(7);
            var saved=mob.saveWithoutId(new CompoundTag());
            var copy=(Mob)mob.getType().create(level);
            copy.load(saved);
            t.assertTrue(u==unit(copy) && copy.getHealth()==7 && Affinity.ILLAGER.matches(copy),"reload "+u);
            if (u==Unit.SHIELD) t.assertTrue(copy.getOffhandItem().getItem() instanceof ShieldItem,"missing shield");
            if (u==Unit.HEXER) t.assertTrue(copy instanceof Illusioner && !copy.getMainHandItem().isEmpty(),"hexer");
        }
        for (boolean advanced:new boolean[]{true,false})
            t.assertTrue(ArmySpoils.book(level,advanced).has(DataComponents.STORED_ENCHANTMENTS),"book "+advanced);
        t.assertTrue(!Affinity.ILLAGER.matches(EntityType.WOLF.create(level)),"wild wolf changed faction");
        var soldier=soldier(t,Unit.EVOKER);
        var vex=EntityType.VEX.create(level);
        vex.setOwner(soldier);
        vex.setPos(soldier.position());
        t.assertTrue(level.addFreshEntity(vex) && Affinity.ILLAGER.matches(vex),"owner faction");
        vex.discard();
        t.succeed();
    }

    @GameTest(template="empty",batch="army_officer_cast")
    public static void officersUseSurfaceAndBeasts(GameTestHelper t) {
        var level=t.getLevel();
        var p=t.absolutePos(FIELD);
        var beast=soldier(t,Unit.HOUND);
        var victim=EntityType.VILLAGER.create(level);
        victim.setPos(p.getBottomCenter());
        t.assertTrue(level.addFreshEntity(beast),"hound join");
        try {
            beast.setHealth(8);
            var tamer=(Officer)soldier(t,Unit.TAMER);
            tamer.cast(level,victim);
            t.assertTrue(beast.getHealth()==12 && beast.getTarget()==victim,"pack rally");
            var mage=(Officer)soldier(t,Unit.ARCHMAGE);
            t.setBlock(FIELD.below(),Blocks.STONE);
            mage.cast(level,victim);
            var fangs=level.getEntitiesOfClass(net.minecraft.world.entity.projectile.EvokerFangs.class,
                    victim.getBoundingBox().inflate(3),f->f.getOwner()==mage);
            t.assertTrue(!fangs.isEmpty() && level.getBlockState(p.below()).is(Blocks.STONE),"surface fangs");
            fangs.forEach(net.minecraft.world.entity.Entity::discard);
            t.assertTrue(mage.saveWithoutId(new CompoundTag()).getInt("ArmyRest")==115,"spell timer");
        } finally { beast.discard(); }
        t.succeed();
    }

    @GameTest(template="empty",batch="army_summons")
    public static void siegeSummonRestoresOnlyItsCaster(GameTestHelper t) {
        var level=t.getLevel();
        var mage=soldier(t,Unit.EVOKER);
        mage.addTag(MOD_ID+":siege");
        mage.getPersistentData().putUUID(MOD_ID+":siege",java.util.UUID.randomUUID());
        var vex=EntityType.VEX.create(level);
        vex.setOwner(mage);
        vex.setPos(mage.position());
        t.assertTrue(level.addFreshEntity(mage) && level.addFreshEntity(vex),"siege caster");
        try {
            var copy=EntityType.VEX.create(level);
            copy.load(vex.saveWithoutId(new CompoundTag()));
            copy.setOwner(null);
            var tick=new net.neoforged.neoforge.event.tick.EntityTickEvent.Pre(copy);
            ArmyTactics.summons(tick);
            t.assertTrue(copy.getOwner()==mage && !copy.isRemoved(),"caster lost on reload");
            mage.getPersistentData().putInt(MOD_ID+":siege_exit",140);
            ArmyTactics.summons(tick);
            t.assertTrue(copy.isRemoved(),"summon outlived battle");
            var wild=EntityType.VEX.create(level);
            ArmyTactics.summons(new net.neoforged.neoforge.event.tick.EntityTickEvent.Pre(wild));
            t.assertTrue(!wild.isRemoved(),"other summons affected");
        } finally {
            vex.discard();
            mage.discard();
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="army_shield")
    public static void shieldCoversOnlyFront(GameTestHelper t) {
        var guard=soldier(t,Unit.SHIELD);
        var flank=soldier(t,Unit.SHIELD);
        var attacker=EntityType.IRON_GOLEM.create(t.getLevel());
        attacker.setPos(guard.position().add(0,0,1));
        guard.setYRot(0);
        flank.setYRot(180);
        var incoming=t.getLevel().damageSources().mobAttack(attacker);
        guard.hurt(incoming,8);
        flank.hurt(incoming,8);
        // WorldPressure may expand the health pool on first contact.
        float front=guard.getMaxHealth()-guard.getHealth(),rear=flank.getMaxHealth()-flank.getHealth();
        t.assertTrue(front>0 && front<rear*.5 && rear>=7.9f,"shield absorption front="+front+" rear="+rear);
        var bowman=soldier(t,Unit.BOWMAN);
        float before=guard.getHealth();
        guard.invulnerableTime=0;
        guard.hurt(t.getLevel().damageSources().mobAttack(bowman),9);
        t.assertTrue(guard.getHealth()==before,"friendly fire");
        t.succeed();
    }
}
