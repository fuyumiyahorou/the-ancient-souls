package dev.theancientsouls.curse.host;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.equipment.Equipment;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class HostRelics {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private static final ResourceLocation[] CHARMS=ids("blood_pendant","hollow_plate_pendant","lunar_pendant");
    private static final ResourceLocation[] RUNES=ids("crimson_feast","hollow_blow","lunar_pursuit");
    private HostRelics() {}

    private static ResourceLocation[] ids(String... names) {
        return java.util.Arrays.stream(names).map(n->ResourceLocation.fromNamespaceAndPath(MOD_ID,n))
                .toArray(ResourceLocation[]::new);
    }

    static void register(IEventBus bus) {
        for (var charm:CHARMS) ITEMS.registerItem(charm.getPath(),p->Accessories.neckCharm(p,charm.getPath()));
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.TOOLS_AND_UTILITIES) ITEMS.getEntries().forEach(item->event.accept(item.get()));
        });
    }

    static void award(CursedHost host) {
        host.spawnAtLocation(host.kind.prize());
        if (host.getRandom().nextFloat()<.35f) host.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(RUNES[host.kind.faction]).ifPresent(key->host.spawnAtLocation(
                        EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,1))));
    }

    @SubscribeEvent public static void protect(LivingIncomingDamageEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer player)) return;
        var src=e.getSource();
        if (src.is(DamageTypeTags.IS_FIRE) && Accessories.wearsNeck(player,CHARMS[0])) e.setAmount(e.getAmount()*.75f);
        else if (src.is(DamageTypeTags.IS_EXPLOSION) && Accessories.wearsNeck(player,CHARMS[1])) e.setAmount(e.getAmount()*.7f);
        else if (src.is(DamageTypeTags.IS_FALL) && Accessories.wearsNeck(player,CHARMS[2])) e.setAmount(e.getAmount()*.65f);
    }

    @SubscribeEvent public static void contact(LivingDamageEvent.Post e) {
        if (e.getNewDamage()<=0 || !e.getSource().is(DamageTypes.PLAYER_ATTACK)
                || !(e.getSource().getDirectEntity() instanceof ServerPlayer owner)) return;
        var held=Combat.effectWeapon(owner);
        if (held.isEmpty() || Equipment.broken(held)) return;
        var target=e.getEntity();
        var runes=owner.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        if (target.getHealth()<=0 && runes.getHolder(RUNES[0]).filter(k->held.getEnchantmentLevel(k)>0).isPresent())
            owner.addEffect(new MobEffectInstance(MobEffects.REGENERATION,70,0));
        if (runes.getHolder(RUNES[1]).filter(k->held.getEnchantmentLevel(k)>0).isPresent())
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,35,0),owner);
        if (owner.isSprinting() && runes.getHolder(RUNES[2]).filter(k->held.getEnchantmentLevel(k)>0).isPresent())
            owner.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,45,0));
    }
}
