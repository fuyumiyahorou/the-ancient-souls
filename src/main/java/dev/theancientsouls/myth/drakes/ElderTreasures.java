package dev.theancientsouls.myth.drakes;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.myth.drakes.ElementalDrakes.*;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.expedition.SealDrop;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredItem;

@EventBusSubscriber(modid=MOD_ID)
public final class ElderTreasures {
    private ElderTreasures() {}
    public static final List<String> NAMES=List.of("cataclysm","permafrost","tempest");
    public static final List<DeferredItem<Item>> HEARTS=NAMES.stream().map(n->
            ITEMS.registerSimpleItem(n+"_heart",new Item.Properties().fireResistant())).toList();
    public static final List<DeferredItem<Item>> SIGILS=NAMES.stream().map(n->
            ITEMS.registerSimpleItem(n+"_sigil",new Item.Properties().fireResistant().stacksTo(1))).toList();
    public static final List<ResourceKey<Enchantment>> RUNES=NAMES.stream().map(n->
            ResourceKey.create(Registries.ENCHANTMENT,id(n+"_ward"))).toList();

    static void register() {
        if (HEARTS.size()!=ELDERS.size() || SIGILS.size()!=ELDERS.size() || RUNES.size()!=ELDERS.size())
            throw new IllegalStateException("Incomplete elder drake rewards");
    }
    static void creative(BuildCreativeModeTabContentsEvent e) {
        if (e.getTabKey()==CreativeModeTabs.INGREDIENTS) HEARTS.forEach(i->e.accept(i.get()));
        if (e.getTabKey()==CreativeModeTabs.COMBAT) SIGILS.forEach(i->e.accept(i.get()));
    }

    static void reward(Mob defeated,int before) {
        if (!(defeated instanceof ElementalDrake dragon) || !dragon.elder()
                || !(dragon.level() instanceof ServerLevel level)) return;
        int i=dragon.element();
        SealDrop.place(level,dragon,null,new ItemStack(HEARTS.get(i).get(),1+dragon.getRandom().nextInt(2)));
        if (dragon.getRandom().nextInt(100)<35)
            level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(RUNES.get(i))
                    .ifPresent(key->SealDrop.place(level,dragon,null,
                            EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,1))));
    }

    private static boolean ready(ServerPlayer player,String action,int cooldown) {
        String key=MOD_ID+":elder_"+action;
        var data=PlayerState.permanent(player);
        long now=player.serverLevel().getServer().overworld().getGameTime();
        if (data.getLong(key)>now) return false;
        data.putLong(key,now+cooldown);
        return true;
    }
    @SubscribeEvent public static void striking(LivingDamageEvent.Post e) {
        if (!(e.getNewDamage()>0) || !(e.getSource().getEntity() instanceof LivingEntity attacker)
                || e.getSource().getDirectEntity()!=attacker || attacker==e.getEntity()
                || attacker.isAlliedTo(e.getEntity())) return;
        var hit=e.getEntity();
        if (attacker instanceof ServerPlayer p && hit.isAlive()) {
            for (int i=0;i<3;i++) if (p.getOffhandItem().is(SIGILS.get(i).get()) && ready(p,"sigil",100)) {
                if (i==0) hit.igniteForSeconds(4);
                else hit.addEffect(new MobEffectInstance(i==1?MobEffects.MOVEMENT_SLOWDOWN:MobEffects.WEAKNESS,60,1),p);
                break;
            }
        }
        if (!(hit instanceof ServerPlayer p) || !p.isAlive()) return;
        var armor=p.getItemBySlot(EquipmentSlot.CHEST);
        if (armor.isEmpty() || Equipment.broken(armor)) return;
        var registry=p.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        for (int i=0;i<3;i++) {
            var holder=registry.getHolder(RUNES.get(i));
            if (holder.isEmpty() || armor.getEnchantmentLevel(holder.get())<=0 || !ready(p,"ward",240)) continue;
            var effect=i==0?MobEffects.FIRE_RESISTANCE:i==1?MobEffects.DAMAGE_RESISTANCE:MobEffects.MOVEMENT_SPEED;
            p.addEffect(new MobEffectInstance(effect,i==0?120:60,i==2?1:0),p);
            break;
        }
    }

    @SubscribeEvent public static void hint(ItemTooltipEvent e) {
        var stack=e.getItemStack();
        for (int i=0;i<3;i++) {
            if (stack.is(SIGILS.get(i).get()))
                e.getToolTip().add(Component.translatable("tooltip."+MOD_ID+"."+NAMES.get(i)+"_sigil"));
            var rune=RUNES.get(i);
            if (stack.getTagEnchantments().keySet().stream().anyMatch(key->key.is(rune))
                    || stack.getOrDefault(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,
                    net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY).keySet().stream().anyMatch(key->key.is(rune)))
                e.getToolTip().add(Component.translatable("tooltip."+MOD_ID+"."+NAMES.get(i)+"_ward"));
        }
    }
}
