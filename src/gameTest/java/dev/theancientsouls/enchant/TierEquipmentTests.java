package dev.theancientsouls.enchant;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class TierEquipmentTests {
    private TierEquipmentTests() {}
    private static Holder<Enchantment> key(GameTestHelper t,String family,int tier) {
        var id=tier==0 ? ResourceLocation.withDefaultNamespace(family) :
                ResourceLocation.fromNamespaceAndPath(MOD_ID,(tier==1 ? "advanced_" : "pinnacle_")+family);
        return t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(id).orElseThrow();
    }

    private static ItemStack gear(GameTestHelper t,String kind,String family,int tier) {
        var core=switch(kind) {
            case "sword","pickaxe" -> Equipment.parts(Equipment.create(kind,"diamond")).getFirst();
            default -> Fittings.core(kind);
        };
        if (tier>=0) {
            var rune=key(t,family,tier);
            t.assertTrue(Enchanting.put(core,rune,4)==4 && EnchantmentGrid.layout(core,core.getTagEnchantments()).containsKey(rune),
                    "part refused "+family+" "+tier+" on "+kind);
        }
        var stick=Items.STICK.getDefaultInstance();
        var tie=Items.STRING.getDefaultInstance();
        var result=kind.equals("sword") ? EquipmentTemplate.SWORD.assemble(List.of(core,stick,Equipment.guard("diamond"),tie))
                : Equipment.assemble(core,stick,tie);
        t.assertTrue(Equipment.isEquipment(result) && !Equipment.broken(result)
                && (tier<0 || result.getTagEnchantments().getLevel(key(t,family,tier))==4),
                "assembly lost "+family+" "+tier+" on "+kind);
        return result;
    }

    private static float damage(GameTestHelper t,int tier,boolean ranged) {
        var world=t.getLevel();
        var at=t.absolutePos(new BlockPos(5,5,5));
        var cow=EntityType.COW.create(world);
        cow.setPos(at.getBottomCenter());
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(80);
        cow.setHealth(80);
        t.assertTrue(world.addFreshEntity(cow),"cow spawn");
        try {
            if (!ranged) {
                // Neutral weapon users keep the absolute damage check independent of world pressure.
                var v=EntityType.FOX.create(world);
                v.setPos(at.north().getBottomCenter());
                v.setItemSlot(EquipmentSlot.MAINHAND,gear(t,"sword","sharpness",tier));
                t.assertTrue(v.doHurtTarget(cow),"melee miss");
            } else {
                var v=EntityType.SKELETON.create(world);
                v.setPos(at.north(2).getBottomCenter());
                v.setItemSlot(EquipmentSlot.MAINHAND,gear(t,"bow","power",tier));
                v.performRangedAttack(cow,1);
                var shots=world.getEntitiesOfClass(AbstractArrow.class,v.getBoundingBox().inflate(3),a -> a.getOwner()==v);
                t.assertTrue(shots.size()==1,"arrow not fired");
                var arrow=shots.getFirst();
                try {
                    arrow.setBaseDamage(2);
                    var shooter=EntityType.FOX.create(world);
                    shooter.setPos(v.position());
                    arrow.setOwner(shooter);
                    arrow.setCritArrow(false);
                    arrow.setNoGravity(true);
                    arrow.setPos(at.north(2).getCenter());
                    arrow.setDeltaMovement(0,0,3);
                    v.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);
                    arrow.tick();
                    t.assertTrue(cow.getHealth()<80,"arrow miss");
                } finally { arrow.discard(); }
            }
            return 80-cow.getHealth();
        } finally { cow.discard(); }
    }

    @GameTest(template="den_site",batch="tier_hits")
    public static void threeGradesOfSharpnessAndPower(GameTestHelper t) {
        float base=damage(t,-1,false);
        var plainArrow=damage(t,-1,true);
        t.assertTrue(base==2 && plainArrow==6,"unenchanted reference "+base+" / "+plainArrow);
        for (int n=0;n<3;n++) {
            var melee=damage(t,n,false);
            var shot=damage(t,n,true);
            var scale=1+.25*n;
            t.assertTrue(Math.abs(melee-base-2.5*scale)<.001 && shot==Math.ceil(6+6*scale),
                    "tier "+n+" sword "+melee+" base "+base+" bow "+shot);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="tier_hits")
    public static void toolSpeedAndMagicDamage(GameTestHelper t) {
        for (int n=0;n<3;n++) {
            var tool=gear(t,"pickaxe","efficiency",n);
            double[] bonus={0};
            tool.forEachModifier(EquipmentSlot.MAINHAND,(attr,mod) -> {
                if (attr.equals(Attributes.MINING_EFFICIENCY)) bonus[0]+=mod.amount();
            });
            t.assertTrue(bonus[0]==17+n*4,"mining efficiency "+bonus[0]+" tier "+n);
            var mob=EntityType.COW.create(t.getLevel());
            mob.setItemSlot(EquipmentSlot.CHEST,gear(t,"iron_chestplate","protection",n));
            var source=mob.damageSources().fall();
            var epf=EnchantmentHelper.getDamageProtection(t.getLevel(),mob,source);
            t.assertTrue(epf==4+n && EnchantmentHelper.getDamageProtection(t.getLevel(),mob,mob.damageSources().genericKill())==0,
                    "protection or bypass "+epf+" tier "+n);
            float before=mob.getHealth();
            t.assertTrue(mob.hurt(source,10) && Math.abs(before-mob.getHealth()-10*(1-epf/25))<.001,
                    "fall reduction "+(before-mob.getHealth())+" tier "+n);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="tier_hits")
    public static void binomialWearUsesArmorBranch(GameTestHelper t) {
        int samples=120000;
        for (int n=0;n<3;n++) for (var kind:List.of("pickaxe","iron_chestplate")) {
            var item=gear(t,kind,"unbreaking",n);
            double saved=1-EnchantmentHelper.processDurabilityChange(t.getLevel(),item,samples)/(double)samples;
            double expected=(4d+n)/(5+n)*(kind.equals("pickaxe") ? 1 : .4);
            t.assertTrue(Math.abs(saved-expected)<.009,"unbreaking "+kind+" tier "+n+" "+saved+" expected "+expected);
        }
        t.succeed();
    }
}
