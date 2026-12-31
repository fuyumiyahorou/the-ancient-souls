package dev.theancientsouls.combat.javelin;

import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A disposable field weapon. Vanilla carries the one worn stack through impact, saves and pickup. */

public final class FieldJavelin extends Item {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<FieldJavelin> ITEM=ITEMS.register("field_javelin",FieldJavelin::new);
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    public static final Supplier<EntityType<JavelinProjectile>> PROJECTILE=TYPES.register("field_javelin",id->
            EntityType.Builder.<JavelinProjectile>of(JavelinProjectile::new,MobCategory.MISC)
                    .sized(.35f,.35f).clientTrackingRange(6).updateInterval(1).build(id.toString()));
    private static final int DRAW=10;

    private FieldJavelin() { super(new Item.Properties().durability(3).setNoRepair()); }

    public static void register(IEventBus bus) {
        ITEMS.register(bus); TYPES.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.COMBAT) event.accept(ITEM.get());
        });
    }

    @Override public int getUseDuration(ItemStack stack,LivingEntity user) { return 72000; }
    @Override public UseAnim getUseAnimation(ItemStack stack) { return UseAnim.SPEAR; }

    @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
        var stack=player.getItemInHand(hand);
        if (player.isSpectator() || stack.getCount()!=1 || stack.getDamageValue()>=stack.getMaxDamage()
                || player.getCooldowns().isOnCooldown(this))
            return InteractionResultHolder.fail(stack);
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override public void releaseUsing(ItemStack stack,Level level,LivingEntity user,int left) {
        if (!(level instanceof ServerLevel server) || !(user instanceof Player player)
                || !player.isAlive() || player.isSpectator() || stack.getCount()!=1
                || stack.getDamageValue()>=stack.getMaxDamage() || getUseDuration(stack,user)-left<DRAW
                || player.getCooldowns().isOnCooldown(this)
                || player.getItemInHand(player.getUsedItemHand())!=stack) return;
        boolean creative=player.hasInfiniteMaterials();
        var carried=stack.copy();
        if (!creative) carried.setDamageValue(stack.getDamageValue()+1);
        var shot=new JavelinProjectile(player,carried,creative);
        shot.shootFromRotation(player,player.getXRot(),player.getYRot(),0,1.9f,.6f);
        if (!server.addFreshEntity(shot)) return;
        if (!creative) stack.shrink(1);
        player.getCooldowns().addCooldown(this,DRAW);
        player.awardStat(Stats.ITEM_USED.get(this));
        server.playSound(null,player.getX(),player.getY(),player.getZ(),SoundEvents.ARROW_SHOOT,
                SoundSource.PLAYERS,.9f,1.15f);
    }

    @Override public void appendHoverText(ItemStack stack,TooltipContext context,List<Component> lines,TooltipFlag flag) {
        lines.add(Component.translatable("tooltip."+MOD_ID+".field_javelin").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("tooltip."+MOD_ID+".field_javelin.uses",
                stack.getMaxDamage()-stack.getDamageValue()).withStyle(ChatFormatting.GOLD));
    }
}
