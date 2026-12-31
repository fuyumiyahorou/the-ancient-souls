package dev.theancientsouls.abyss.fragment;

import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class FragmentPrizes {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private static final String PENDING=MOD_ID+":pending_fragment";
    static final ResourceLocation CHARM=ResourceLocation.fromNamespaceAndPath(MOD_ID,"fragment_pendant");
    static final ResourceLocation RUNE=ResourceLocation.fromNamespaceAndPath(MOD_ID,"last_chord");
    static final Supplier<Item> PRISM=ITEMS.registerSimpleItem("soul_prism",new Item.Properties().fireResistant());
    static final Supplier<Item> PENDANT=ITEMS.registerItem(CHARM.getPath(),
            p->Accessories.neckCharm(p.fireResistant(),CHARM.getPath()));

    private FragmentPrizes() {}

    static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if (e.getTabKey()==CreativeModeTabs.INGREDIENTS) e.accept(PRISM.get());
            if (e.getTabKey()==CreativeModeTabs.TOOLS_AND_UTILITIES) e.accept(PENDANT.get());
        });
    }

    /** The gate already claimed this city and selected its living local contributors. */
    static void award(Mob mob,int kind,List<ServerPlayer> players) {
        if (kind!=8 || !(mob instanceof SoulFragment boss) || boss.level().dimension()!=AbyssGates.ABYSS
                || !boss.isDeadOrDying() || boss.paid) return;
        boss.paid=true;
        var recipients=new HashSet<UUID>();
        for (var p:players) if (p.level()==boss.level() && recipients.add(p.getUUID())) queue(p,1);
    }

    public static void queue(ServerPlayer p,int count) {
        var saved=PlayerState.permanent(p);
        var pending=saved.getCompound(PENDING);
        pending.putInt("Prisms",Math.clamp(Math.max(0,pending.getInt("Prisms"))+2L*count,0,Integer.MAX_VALUE));
        pending.putInt("Books",Math.clamp((long)Math.max(0,pending.getInt("Books"))+count,0,Integer.MAX_VALUE));
        saved.put(PENDING,pending);
        deliver(p);
        if (p.connection!=null && !pending.isEmpty()) {
            Item item=pending.contains("Prisms")?PRISM.get():net.minecraft.world.item.Items.ENCHANTED_BOOK;
            p.sendSystemMessage(Component.translatable("hero."+MOD_ID+".full",item.getDescription()));
        }
    }

    @SubscribeEvent public static void retry(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p && p.tickCount%40==0
                && PlayerState.permanent(p).contains(PENDING)) deliver(p);
    }

    static void deliver(ServerPlayer p) {
        if (!p.isAlive() || p.isRemoved() || p.isSpectator() || p.isCreative()) return;
        var saved=PlayerState.permanent(p);
        var pending=saved.getCompound(PENDING);
        int prisms=pending.getInt("Prisms");
        if (prisms>0) {
            var stack=new ItemStack(PRISM.get(),Math.min(2,prisms));
            int before=stack.getCount();
            p.getInventory().add(stack);
            prisms-=before-stack.getCount();
            if (prisms==0) pending.remove("Prisms");
            else pending.putInt("Prisms",prisms);
        }
        int books=pending.getInt("Books");
        if (books>0) p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(RUNE).ifPresent(h->{
            var book=EnchantedBookItem.createForEnchantment(new EnchantmentInstance(h,1));
            if (p.getInventory().add(book)) {
                if (books==1) pending.remove("Books");
                else pending.putInt("Books",books-1);
            }
        });
        if (pending.isEmpty()) saved.remove(PENDING);
    }

    @SubscribeEvent public static void ward(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && p.getHealth()<=p.getMaxHealth()/3
                && event.getAmount()>0 && event.getSource().getEntity() instanceof Enemy
                && Accessories.wearsNeck(p,CHARM)) event.setAmount(event.getAmount()*.66f);
    }

    @SubscribeEvent public static void finish(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof Mob other) || other.getHealth()>other.getMaxHealth()/3
                || !(event.getAmount()>0) || !event.getSource().is(DamageTypes.PLAYER_ATTACK)
                || !(event.getSource().getDirectEntity() instanceof ServerPlayer p)) return;
        var weapon=Combat.effectWeapon(p);
        if (!weapon.isEmpty() && !Equipment.broken(weapon) && p.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(RUNE).filter(h->weapon.getEnchantmentLevel(h)>0).isPresent())
            event.setAmount(event.getAmount()+4);
    }

    @SubscribeEvent public static void tooltip(ItemTooltipEvent event) {
        var enchants=EnchantmentHelper.getEnchantmentsForCrafting(event.getItemStack());
        for (var h:enchants.keySet()) if (h.is(RUNE)
                && event.getToolTip().contains(Enchantment.getFullname(h,enchants.getLevel(h))))
            event.getToolTip().add(Component.translatable("tooltip."+MOD_ID+"."+RUNE.getPath())
                    .withStyle(ChatFormatting.GOLD));
    }
}
