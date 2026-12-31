package dev.theancientsouls.expedition.relics;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquippedRunes;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Equip in the off hand. Cooldowns belong to the item type, so swapping copies cannot refresh them. */
@EventBusSubscriber(modid=MOD_ID)
public final class BossRelics {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    static final ResourceKey<Enchantment> WARD=ResourceKey.create(Registries.ENCHANTMENT,
            ResourceLocation.fromNamespaceAndPath(MOD_ID,"acoustic_ward"));
    private static final String TIP="tooltip."+MOD_ID+".";

    private BossRelics() {}

    enum Form {
        FORK("warden_fork",18,SoundEvents.AMETHYST_BLOCK_CHIME),
        CASKET("marrow_casket",25,SoundEvents.BOTTLE_EMPTY),
        FAN("infernal_fan",32,SoundEvents.FIRE_EXTINGUISH),
        MIRROR("void_mirror",30,SoundEvents.ENDERMAN_TELEPORT);

        final int seconds;
        final SoundEvent sound;
        final DeferredItem<Relic> item;

        Form(String id,int seconds,SoundEvent sound) {
            this.seconds=seconds;
            this.sound=sound;
            item=ITEMS.registerItem(id,p->new Relic(this,p.stacksTo(1).fireResistant().rarity(Rarity.RARE)));
        }

        boolean activate(ServerLevel level,Player user) {
            switch (this) {
                case FORK -> {
                    var nearby=level.getEntitiesOfClass(Mob.class,user.getBoundingBox().inflate(12),
                            m->m instanceof Enemy && m.isAlive() && !m.isAlliedTo(user) && m.distanceToSqr(user)<=144);
                    for (var enemy:nearby) enemy.addEffect(new MobEffectInstance(MobEffects.GLOWING,100,0,false,false),user);
                }
                case CASKET -> {
                    boolean wither=user.removeEffect(MobEffects.WITHER);
                    boolean poison=user.removeEffect(MobEffects.POISON);
                    return wither || poison;
                }
                case FAN -> {
                    user.clearFire();
                    user.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE,160));
                }
                case MIRROR -> {
                    user.removeEffect(MobEffects.LEVITATION);
                    user.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING,120));
                    user.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,120,1));
                }
            }
            return true;
        }
    }

    static final class Relic extends Item implements Equipable {
        private final Form form;

        Relic(Form form,Properties properties) {
            super(properties);
            this.form=form;
        }

        @Override public EquipmentSlot getEquipmentSlot() { return EquipmentSlot.OFFHAND; }

        @Override public InteractionResultHolder<ItemStack> use(Level level,Player user,InteractionHand hand) {
            var stack=user.getItemInHand(hand);
            if (!stack.is(this) || !user.isAlive() || user.isSpectator() || user.getCooldowns().isOnCooldown(this))
                return InteractionResultHolder.fail(stack);
            if (hand==InteractionHand.MAIN_HAND) return swapWithEquipmentSlot(this,level,user,hand);
            if (level instanceof ServerLevel server) {
                if (!form.activate(server,user)) return InteractionResultHolder.pass(stack);
                user.getCooldowns().addCooldown(this,form.seconds*20);
                level.playSound(null,user.blockPosition(),form.sound,SoundSource.PLAYERS,.8f,1);
            }
            return InteractionResultHolder.sidedSuccess(stack,level.isClientSide);
        }

        @Override public void appendHoverText(ItemStack stack,TooltipContext context,List<Component> lines,TooltipFlag flags) {
            lines.add(Component.translatable(TIP+form.item.getId().getPath()).withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable(TIP+"relic_equip",Component.keybind("key.use"),form.seconds)
                    .withStyle(ChatFormatting.GRAY));
        }
    }

    public static void register(IEventBus bus) {
        var forms=Form.values();
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.COMBAT) for (var form:forms) event.accept(form.item.get());
        });
    }

    /** The compass owns the existing, validated warden payout. No separate death or seal hooks. */
    public static void wardenBook(Mob mob) {
        mob.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(WARD).ifPresent(holder->
                mob.spawnAtLocation(EnchantedBookItem.createForEnchantment(new EnchantmentInstance(holder,1))));
    }

    @SubscribeEvent public static void dampen(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof Player p) || p.level().isClientSide || !(event.getAmount()>0)) return;
        var source=event.getSource();
        if (!source.is(DamageTypes.SONIC_BOOM) && !source.is(DamageTypeTags.IS_EXPLOSION)) return;
        var chest=p.getItemBySlot(EquipmentSlot.CHEST);
        if (!chest.isEmpty() && !Equipment.broken(chest) && EquippedRunes.level(chest,WARD)>0)
            event.setAmount(event.getAmount()*.72f);
    }

    @SubscribeEvent public static void tooltip(ItemTooltipEvent event) {
        var enchants=EnchantmentHelper.getEnchantmentsForCrafting(event.getItemStack());
        for (var holder:enchants.keySet()) if (holder.is(WARD)
                && event.getToolTip().contains(Enchantment.getFullname(holder,enchants.getLevel(holder))))
            event.getToolTip().add(Component.translatable(TIP+WARD.location().getPath()).withStyle(ChatFormatting.GOLD));
    }
}
