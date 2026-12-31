package dev.theancientsouls.curse.king;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.expedition.BossRewards;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber(modid=MOD_ID)
public final class KingRelics {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> INGOT=ITEMS.registerSimpleItem("sepulchral_ingot",new Item.Properties().fireResistant());
    public static final ResourceKey<Enchantment> SIPHON=ResourceKey.create(Registries.ENCHANTMENT,
            ResourceLocation.fromNamespaceAndPath(MOD_ID,"death_siphon"));
    private static final String READY=MOD_ID+":siphon_ready";
    private KingRelics() {}

    static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.INGREDIENTS) event.accept(INGOT.get());
        });
        BossRewards.register(UndeadKing.ID,KingRelics::reward);
    }

    static void reward(Mob mob,int before) {
        if (!(mob instanceof UndeadKing king) || !(king.level() instanceof ServerLevel level)) return;
        king.spawnAtLocation(new ItemStack(INGOT.get(),7+king.getRandom().nextInt(3)));
        if (king.getRandom().nextInt(100)<35) level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(SIPHON).ifPresent(key->king.spawnAtLocation(
                        EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,1))));
    }

    /** Called only by Combat's accepted primary strike. Secondary sweeps and arrows cannot trigger it. */
    public static void strike(ServerPlayer player,LivingEntity target,ItemStack weapon) {
        if (!(target instanceof Enemy) || target.level()!=player.level() || !player.isAlive() || player.isSpectator()
                || player.isCreative() || target.isAlliedTo(player) || player.isAlliedTo(target)
                || player.hasEffect(MobEffects.ABSORPTION) || player.getAbsorptionAmount()>0 || Equipment.broken(weapon)) return;
        var level=player.serverLevel();
        var holder=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(SIPHON);
        if (holder.isEmpty() || weapon.getEnchantmentLevel(holder.get())<1) return;
        var data=PlayerState.permanent(player);
        long now=level.getServer().overworld().getGameTime();
        if (data.getLong(READY)>now) return;
        if (player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION,80,0),player)) data.putLong(READY,now+200);
    }

    @SubscribeEvent public static void hint(ItemTooltipEvent event) {
        var stack=event.getItemStack();
        if (stack.getTagEnchantments().keySet().stream().anyMatch(key->key.is(SIPHON))
                || stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS,ItemEnchantments.EMPTY)
                .keySet().stream().anyMatch(key->key.is(SIPHON)))
            event.getToolTip().add(Component.translatable("tooltip."+MOD_ID+".death_siphon"));
    }
}
