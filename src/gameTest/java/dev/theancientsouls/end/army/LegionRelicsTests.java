package dev.theancientsouls.end.army;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.curse.host.HostRelics;
import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.equipment.Equipment;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class LegionRelicsTests {
    private static float incoming(FakePlayer target,String pendant,DamageSource source) {
        var charm=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,pendant));
        var empty=ItemStack.EMPTY;
        Accessories.replace(target,Accessories.encode(target,List.of(empty,empty,charm.getDefaultInstance(),empty,empty)));
        var hit=new LivingIncomingDamageEvent(target,new DamageContainer(source,20));
        HostRelics.protect(hit);
        LegionRelics.incoming(hit);
        return hit.getAmount();
    }

    @GameTest(template="empty",batch="legion_relics")
    public static void fourNeckSlotsAndCooldown(GameTestHelper t) {
        var level=t.getLevel();
        var p=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"Pendant"));
        var damage=level.damageSources();
        var attacker=EntityType.SKELETON.create(level);
        var bolt=new Arrow(level,attacker,new ItemStack(Items.ARROW),null);
        t.assertTrue(incoming(p,"blood_pendant",damage.onFire())==15,"blood fire guard");
        t.assertTrue(incoming(p,"hollow_plate_pendant",damage.explosion(attacker,attacker))==14,"blast guard");
        t.assertTrue(incoming(p,"lunar_pendant",damage.fall())==13,"fall guard");
        t.assertTrue(incoming(p,"parallax_pendant",damage.mobAttack(attacker))==20,"reduced melee");
        t.assertTrue(incoming(p,"parallax_pendant",damage.arrow(bolt,attacker))==10
                && p.hasEffect(MobEffects.MOVEMENT_SPEED),"parallax miss");
        t.assertTrue(incoming(p,"parallax_pendant",damage.arrow(bolt,attacker))==20,"cooldown reset on equip");
        t.succeed();
    }

    @GameTest(template="empty",batch="legion_runes")
    public static void fourDistinctWeaponRunes(GameTestHelper t) {
        var level=t.getLevel();
        var p=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"Fencer"));
        var runes=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        for (var id:List.of("parallax_edge","crimson_feast","hollow_blow","lunar_pursuit")) {
            var key=runes.getHolder(ResourceLocation.fromNamespaceAndPath(MOD_ID,id)).orElseThrow();
            t.assertTrue(RuneTiers.tier(key).equals(id.equals("parallax_edge")?RuneTiers.PINNACLE:RuneTiers.ADVANCED),"tier "+id);
            var axe=Equipment.create("axe","steel");
            axe.enchant(key,1);
            p.setItemInHand(InteractionHand.MAIN_HAND,axe);
            var cow=EntityType.COW.create(level);
            cow.setPos(t.absolutePos(new net.minecraft.core.BlockPos(2,1,2)).getBottomCenter());
            cow.setYRot(0);
            p.setPos(cow.position().add(0,0,-1));
            var source=level.damageSources().playerAttack(p);
            if (id.equals("parallax_edge")) {
                var hit=new LivingIncomingDamageEvent(cow,new DamageContainer(source,8));
                LegionRelics.incoming(hit);
                t.assertTrue(hit.getAmount()==10,"flank ignored");
                p.setPos(cow.position().add(0,0,1));
                hit=new LivingIncomingDamageEvent(cow,new DamageContainer(source,8));
                LegionRelics.incoming(hit);
                t.assertTrue(hit.getAmount()==8,"front boosted");
            } else {
                p.setSprinting(id.equals("lunar_pursuit"));
                cow.hurt(source,id.equals("crimson_feast")?100:2);
                t.assertTrue(switch(id) {
                    case "crimson_feast" -> p.hasEffect(MobEffects.REGENERATION);
                    case "hollow_blow" -> cow.hasEffect(MobEffects.MOVEMENT_SLOWDOWN);
                    default -> p.hasEffect(MobEffects.MOVEMENT_SPEED);
                },"missing rune "+id);
            }
        }
        t.succeed();
    }
}
