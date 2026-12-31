package dev.theancientsouls.myth.wild;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import java.util.List;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

@EventBusSubscriber(modid=MOD_ID)
public final class MythDraught extends Item {
    private final int kind;
    MythDraught(int kind) { super(new Properties().stacksTo(16)); this.kind=kind; }

    static void purify(LivingEntity target) {
        for (var effect:List.of(MobEffects.POISON,MobEffects.WITHER,MobEffects.MOVEMENT_SLOWDOWN,
                MobEffects.DIG_SLOWDOWN,MobEffects.WEAKNESS)) target.removeEffect(effect);
    }
    @SubscribeEvent public static void material(LivingDropsEvent e) {
        if (!(e.getEntity() instanceof WildMyth mob) || mob.kind()==0 || mob.isBaby()
                || !(mob.level() instanceof ServerLevel level) || !e.isRecentlyHit()
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)
                || mob.getPersistentData().getBoolean(MOD_ID+":wild_material")) return;
        mob.getPersistentData().putBoolean(MOD_ID+":wild_material",true);
        var item=mob.kind()==1?WildMyths.IRIS.get():WildMyths.PINION.get();
        var drop=new ItemEntity(level,mob.getX(),mob.getY()+.25,mob.getZ(),new ItemStack(item));
        drop.setDefaultPickUpDelay();
        e.getDrops().add(drop);
    }

    @Override public InteractionResultHolder<ItemStack> use(Level world,Player p,InteractionHand hand) {
        return ItemUtils.startUsingInstantly(world,p,hand);
    }
    @Override public UseAnim getUseAnimation(ItemStack stack) { return UseAnim.DRINK; }
    @Override public int getUseDuration(ItemStack stack,LivingEntity entity) { return 24; }

    @Override public ItemStack finishUsingItem(ItemStack stack,Level level,LivingEntity entity) {
        if (stack.isEmpty() || !stack.is(this)) return stack;
        if (!level.isClientSide) {
            if (entity instanceof ServerPlayer p) {
                CriteriaTriggers.CONSUME_ITEM.trigger(p,stack);
                p.awardStat(Stats.ITEM_USED.get(this));
            }
            if (kind==0) purify(entity);
            if (kind==1) {
                entity.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,240));
                entity.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,240));
            }
            if (kind==2) entity.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING,1500));
        }
        if (entity instanceof Player p && p.hasInfiniteMaterials()) return stack;
        stack.shrink(1);
        var bottle=new ItemStack(Items.GLASS_BOTTLE);
        if (stack.isEmpty()) return bottle;
        if (!level.isClientSide && entity instanceof Player p && !p.getInventory().add(bottle)) p.drop(bottle,false);
        return stack;
    }

    @Override public void appendHoverText(ItemStack stack,TooltipContext context,List<Component> lines,TooltipFlag flag) {
        lines.add(Component.translatable(getDescriptionId()+".use"));
    }
}
