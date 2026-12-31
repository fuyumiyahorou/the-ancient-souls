package dev.theancientsouls.illager.rewards;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.PartGrades;
import dev.theancientsouls.realms.RealmRunes;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class IllagerRewardsTests {
    private static final class Fighter extends FakePlayer {
        Fighter(GameTestHelper t) {
            super(t.getLevel(),new GameProfile(UUID.randomUUID(),"RegalTest"));
            setGameMode(GameType.SURVIVAL);
            dev.theancientsouls.core.PlayerState.setSkill(this,"attack",32);
            dev.theancientsouls.core.PlayerState.setSkill(this,"gathering",32);
            setPos(t.absolutePos(new BlockPos(2,13,1)).getBottomCenter());
            setYRot(0);
            setXRot(16);
            setOnGround(true);
            tickCount=80;
            attackStrengthTicker=60;
        }
        List<EvokerFangs> fangs() {
            return level().getEntitiesOfClass(EvokerFangs.class,getBoundingBox().inflate(10),fang->fang.getOwner()==this);
        }
    }

    @GameTest(template="empty")
    public static void actualHeavyFangsSpareBystanders(GameTestHelper t) {
        var p=new Fighter(t);
        var axe=Equipment.create("axe","regal");
        p.setItemInHand(InteractionHand.MAIN_HAND,axe);
        axe.forEachModifier(EquipmentSlot.MAINHAND,(attr,mod)->p.getAttribute(attr).addOrUpdateTransientModifier(mod));
        for (int z=1;z<=6;z++) t.setBlock(new BlockPos(2,12,z),Blocks.STONE);
        var target=t.spawn(EntityType.HUSK,2,13,3);
        var second=t.spawn(EntityType.HUSK,2,13,5);
        var cow=t.spawn(EntityType.COW,2,13,5);
        float health=target.getHealth(),other=second.getHealth(),friend=cow.getHealth();
        Combat.action(p,0);
        var fangs=p.fangs();
        t.assertTrue(target.getHealth()<health && fangs.size()==3,"heavy strike fangs "+fangs.size());
        for (var fang:fangs) for (int i=0;i<18;i++) fang.tick();
        t.assertTrue(second.getHealth()<other && cow.getHealth()==friend,"fang bypassed guard or did no damage");
        fangs.forEach(EvokerFangs::discard);
        t.succeed();
    }

    @GameTest(template="empty")
    public static void covenantLearningAndSingleCast(GameTestHelper t) {
        var p=new Fighter(t);
        var other=new Fighter(t);
        var key=t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(IllagerRewards.COVENANT);
        var book=EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,1));
        t.assertTrue(RuneTiers.tier(key).equals(RuneTiers.PINNACLE) && !RealmRunes.candidate(p,key),"open pact");
        RealmRunes.observe(p,book);
        t.assertTrue(RealmRunes.candidate(p,key) && !RealmRunes.candidate(other,key),"shared pact");
        RealmRunes.observe(other,book);
        t.assertTrue(RealmRunes.candidate(other,key) && RealmRunes.candidate(p,key),"transfer lost learning");
        for (int z=1;z<=8;z++) t.setBlock(new BlockPos(2,12,z),Blocks.STONE);
        var target=t.spawn(EntityType.HUSK,2,13,3);
        var axe=Equipment.create("axe","regal");
        IllagerRewards.strike(p,target,axe,false);
        t.assertTrue(p.fangs().isEmpty(),"artifact triggered without heavy hit");
        axe.enchant(key,1);
        IllagerRewards.strike(p,target,axe,true);
        t.assertTrue(p.fangs().size()==5,"double cast or missing upgraded fangs "+p.fangs().size());
        p.fangs().forEach(EvokerFangs::discard);
        IllagerRewards.strike(p,target,axe,false);
        t.assertTrue(p.fangs().isEmpty(),"cooldown bypass");
        IllagerRewards.strike(other,target,axe,false);
        t.assertTrue(other.fangs().size()==1,"personal trigger");
        other.fangs().forEach(EvokerFangs::discard);
        t.setBlock(new BlockPos(2,13,4),Blocks.STONE);
        IllagerRewards.strike(p,target,axe,true);
        t.assertTrue(p.fangs().size()==1,"fang line pierced wall");
        p.fangs().forEach(EvokerFangs::discard);
        axe.setDamageValue(axe.getMaxDamage()-1);
        IllagerRewards.strike(p,target,axe,true);
        t.assertTrue(p.fangs().isEmpty(),"broken axe still cast");
        t.succeed();
    }

    @GameTest(template="empty")
    public static void regalArmorTierAndLoss(GameTestHelper t) {
        var p=new Fighter(t);
        int n=0;
        for (var slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET)) {
            var core=Fittings.core("regal_"+switch(slot) {
                case HEAD -> "helmet";
                case CHEST -> "chestplate";
                case LEGS -> "leggings";
                default -> "boots";
            });
            t.assertTrue(PartGrades.grade(core)==25,"grade "+slot);
            var piece=Equipment.assemble(core,new ItemStack(n%2==0?Items.STICK:Items.BONE),new ItemStack(Items.STRING));
            p.setItemSlot(slot,piece);
            int bonus=++n==4 ? 13 : n>=2 ? 6 : 0;
            t.assertTrue(ArmorSets.inspect(p).count("regal")==n && Arrays.stream(ArmorSets.temporary(p)).sum()==bonus,
                    "tier "+n+" "+piece);
        }
        t.assertTrue(ArmorSets.inspect(p).dodgeDelta()==-6,"agility tier replacement");
        var chest=p.getItemBySlot(EquipmentSlot.CHEST);
        chest.setDamageValue(chest.getMaxDamage()-1);
        t.assertTrue(ArmorSets.inspect(p).total()==6,"broken core kept full bonus");
        t.succeed();
    }
}
