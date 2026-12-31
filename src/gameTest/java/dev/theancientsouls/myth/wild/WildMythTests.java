package dev.theancientsouls.myth.wild;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.myth.wild.WildMyths.*;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.expedition.BossIdentities;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WildMythTests {
    private static final String BATCH="wild_myths";

    private static FakePlayer witness(GameTestHelper t) {
        var p=new FakePlayer(t.getLevel(),new GameProfile(UUID.randomUUID(),"WildWitness"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(t.absolutePos(new BlockPos(6,4,3)).getBottomCenter());
        p.setYRot(0);
        p.setYHeadRot(0);
        p.setXRot(0);
        return p;
    }

    @GameTest(template="site",batch=BATCH)
    public static void unicornExchangeAndSavedRest(GameTestHelper t) {
        var p=witness(t);
        var world=t.getLevel();
        var horse=UNICORN.get().create(world);
        horse.setPos(p.position().add(0,0,2));
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.GOLDEN_CARROT,3));
        p.addEffect(new MobEffectInstance(MobEffects.POISON,200));
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,200));
        horse.mobInteract(p,InteractionHand.MAIN_HAND);
        t.assertTrue(!p.hasEffect(MobEffects.POISON) && p.hasEffect(MobEffects.MOVEMENT_SPEED)
                && p.getInventory().countItem(PEARL.get())==1,"unicorn purity or exchange");
        var reloaded=UNICORN.get().create(world);
        reloaded.load(horse.saveWithoutId(new CompoundTag()));
        reloaded.mobInteract(p,InteractionHand.MAIN_HAND);
        t.assertTrue(p.getInventory().countItem(PEARL.get())==1 && p.getMainHandItem().getCount()==2,"saved gift cooldown");
        t.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void petrifyingGazeAndEscape(GameTestHelper t) {
        var p=witness(t);
        var bird=COCKATRICE.get().create(t.getLevel());
        bird.setPos(p.position().add(0,0,6));
        for (int i=0;i<27;i++) bird.watch(p);
        t.assertTrue(bird.charging() && !p.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"no gaze warning");
        p.setYRot(180);
        p.setYHeadRot(180);
        bird.watch(p);
        t.assertTrue(!bird.charging(),"back turned");
        p.setYRot(0);
        p.setYHeadRot(0);
        p.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.CARVED_PUMPKIN));
        t.assertTrue(!bird.eyeContact(p),"pumpkin failed");
        p.setItemSlot(EquipmentSlot.HEAD,ItemStack.EMPTY);
        for (int i=0;i<28;i++) bird.watch(p);
        t.assertTrue(p.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) && p.hasEffect(MobEffects.DIG_SLOWDOWN)
                && !bird.charging(),"gaze failed");
        t.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void committedWyvernHunt(GameTestHelper t) {
        var p=witness(t);
        var wing=WYVERN.get().create(t.getLevel());
        wing.setPos(p.position().add(0,0,8));
        for (int i=0;i<20;i++) {
            t.assertTrue(wing.hunt(p) && wing.airborne(),"takeoff "+i);
            wing.setPos(wing.position().add(wing.getDeltaMovement()));
        }
        t.assertTrue(wing.charging() && wing.getY()>p.getY()+5,"aim not telegraphed");
        p.setPos(p.position().add(4,0,0));
        for (int i=0;i<17;i++) wing.hunt(p);
        t.assertTrue(wing.getDeltaMovement().y<0 && Math.abs(wing.getDeltaMovement().x)<.001,"dive retargeted");
        t.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void mythsStayWildAndMaterials(GameTestHelper t) {
        var p=witness(t);
        var level=t.getLevel();
        for (var type:List.of(UNICORN.get(),COCKATRICE.get(),WYVERN.get())) {
            var mob=type.create(level);
            mob.setPos(p.position().add(0,0,2));
            mob.setBaby(true);
            var e=new LivingDropsEvent(mob,level.damageSources().playerAttack(p),new ArrayList<>(),true);
            MythDraught.material(e);
            t.assertTrue(e.getDrops().isEmpty() && !p.startRiding(mob),"juvenile harvested or ridden");
            var tag=mob.saveWithoutId(new CompoundTag());
            t.assertTrue(tag.getInt("MythGrowingTicks")==24000,"growth timer");
            var copy=type.create(level);
            copy.load(tag);
            t.assertTrue(copy.isBaby() && Affinity.MYTH.matches(copy),"baby lost");
            copy.setBaby(false);
            t.assertTrue(BossIdentities.of(copy)==null && !p.startRiding(copy),"wild adult became mount or boss");
            var event=new LivingDropsEvent(copy,level.damageSources().playerAttack(p),new ArrayList<>(),true);
            MythDraught.material(event);
            MythDraught.material(event);
            t.assertTrue(type==UNICORN.get()?event.getDrops().isEmpty():event.getDrops().size()==1 &&
                    event.getDrops().iterator().next().getItem().is(type==WYVERN.get()?PINION.get():IRIS.get()),"wild material");
        }
        for (String id:List.of("moonlit_dew","granite_tonic","updraft_tonic"))
            t.assertTrue(level.getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath(MOD_ID,"myth/"+id)).isPresent(),"missing "+id);
        var bottle=HIDE.get().finishUsingItem(new ItemStack(HIDE.get()),level,p);
        t.assertTrue(bottle.is(Items.GLASS_BOTTLE) && p.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)
                && p.hasEffect(MobEffects.DAMAGE_RESISTANCE),"tonic tradeoff");
        DEW.get().finishUsingItem(new ItemStack(DEW.get()),level,p);
        LIFT.get().finishUsingItem(new ItemStack(LIFT.get()),level,p);
        t.assertTrue(!p.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) && p.hasEffect(MobEffects.SLOW_FALLING),"dew or updraft");
        t.succeed();
    }
}
